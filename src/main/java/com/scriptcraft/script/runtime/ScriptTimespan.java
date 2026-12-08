package com.scriptcraft.script.runtime;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Интервал времени (Skript timespan): хранится как строка {@code ts <миллисекунды>}.
 * В числе ({@link Expression#toNumber}) даёт секунды (double), в тексте ({@link Expression#toText}) —
 * читаемый вид вроде {@code 10 minutes}, {@code 1 day 2 hours 30 minutes}, {@code 0 seconds}.
 */
public final class ScriptTimespan {
    public static final String PREFIX = "ts ";

    private static final Pattern CHUNK = Pattern.compile(
            "([+-]?\\d+(?:\\.\\d+)?)\\s*([a-zA-Zа-яА-ЯёЁ]+)",
            Pattern.UNICODE_CHARACTER_CLASS
    );

    private ScriptTimespan() {
    }

    public static String encode(long millis) {
        return PREFIX + millis;
    }

    public static boolean isTimespan(@Nullable Object value) {
        return decodeMillis(value) != null;
    }

    @Nullable
    public static Long decodeMillis(@Nullable Object value) {
        if (!(value instanceof String text) || !text.startsWith(PREFIX)) {
            return null;
        }
        String rest = text.substring(PREFIX.length()).strip();
        if (rest.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(rest);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Миллисекунды в одной единице времени для {@code parsed as timespan} (включая короткие s/m/h/d/t и русские единицы).
     * Возвращает -1, если слово не является единицей времени.
     */
    public static double unitMillis(String rawUnit) {
        if (rawUnit == null || rawUnit.isEmpty()) {
            return -1.0;
        }
        return switch (rawUnit.toLowerCase(Locale.ROOT)) {
            case "ms", "msec", "msecs", "millis", "millisecond", "milliseconds", "мс" -> 1.0;
            case "t", "tick", "ticks", "тик", "тика", "тиков" -> 50.0;
            case "s", "sec", "secs", "second", "seconds", "сек", "секунда", "секунды", "секунд" -> 1_000.0;
            case "m", "min", "mins", "minute", "minutes", "мин", "минута", "минуты", "минут" -> 60_000.0;
            case "h", "hr", "hrs", "hour", "hours", "ч", "час", "часа", "часов" -> 3_600_000.0;
            case "d", "day", "days", "д", "дн", "день", "дня", "дней" -> 86_400_000.0;
            case "w", "wk", "wks", "week", "weeks", "нед", "неделя", "недели", "недель" -> 604_800_000.0;
            case "mo", "mon", "month", "months", "мес", "месяц", "месяца", "месяцев" -> 2_592_000_000.0;
            case "y", "yr", "yrs", "year", "years", "г", "год", "года", "лет" -> 31_536_000_000.0;
            default -> -1.0;
        };
    }

    /**
     * Безопасные многобуквенные единицы времени для выражений без кавычек в скрипте:
     * {@code 10 seconds}, {@code 5 minutes}, {@code 1 day}, {@code 20 ticks}.
     * Однобуквенные s/m/h/d/t намеренно исключены из голых выражений, чтобы не путаться с именами параметров.
     */
    public static double literalUnitMillis(String rawUnit) {
        if (rawUnit == null || rawUnit.isEmpty()) {
            return -1.0;
        }
        return switch (rawUnit.toLowerCase(Locale.ROOT)) {
            case "ms", "msec", "msecs", "millis", "millisecond", "milliseconds" -> 1.0;
            case "tick", "ticks" -> 50.0;
            case "sec", "secs", "second", "seconds" -> 1_000.0;
            case "min", "mins", "minute", "minutes" -> 60_000.0;
            case "hr", "hrs", "hour", "hours" -> 3_600_000.0;
            case "day", "days" -> 86_400_000.0;
            case "wk", "wks", "week", "weeks" -> 604_800_000.0;
            case "month", "months" -> 2_592_000_000.0;
            case "year", "years" -> 31_536_000_000.0;
            default -> -1.0;
        };
    }

    /**
     * Разбирает текст интервала времени: {@code "10 minutes"}, {@code "1d 2h 30m 15s"}, {@code "1d2h"},
     * {@code "1 day and 2 hours"}, {@code "40 ticks"}, {@code "a minute"}, {@code "1.5 hours"}.
     * Возвращает {@code null}, если строка не распознана как интервал времени.
     */
    @Nullable
    public static Long parseText(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.strip();
        if (s.isEmpty() || s.equals("<none>")) {
            return null;
        }
        Long already = decodeMillis(s);
        if (already != null) {
            return already;
        }
        String norm = s.toLowerCase(Locale.ROOT)
                .replace(',', ' ')
                .replaceAll("\\band\\b", " ")
                .replaceAll("\\bи\\b", " ")
                .replaceAll("\\ba\\s+(?=[a-z]+)", "1 ")
                .replaceAll("\\ban\\s+(?=[a-z]+)", "1 ")
                .strip();
        if (norm.isEmpty()) {
            return null;
        }
        Matcher m = CHUNK.matcher(norm);
        int cursor = 0;
        double totalMs = 0.0;
        int matched = 0;
        while (m.find()) {
            String gap = norm.substring(cursor, m.start()).strip();
            if (!gap.isEmpty()) {
                return null;
            }
            double amount;
            try {
                amount = Double.parseDouble(m.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
            double unitMs = unitMillis(m.group(2));
            if (unitMs < 0) {
                return null;
            }
            totalMs += amount * unitMs;
            cursor = m.end();
            matched++;
        }
        if (matched == 0 || !norm.substring(cursor).strip().isEmpty()) {
            return null;
        }
        if (!Double.isFinite(totalMs)) {
            return null;
        }
        return Math.round(totalMs);
    }

    /** Человекочитаемое представление для чата и плейсхолдеров (как в Skript). */
    public static String format(long millis) {
        if (millis == 0L) {
            return "0 seconds";
        }
        boolean negative = millis < 0L;
        long abs = negative ? (millis == Long.MIN_VALUE ? Long.MAX_VALUE : -millis) : millis;
        long days = abs / 86_400_000L;
        abs %= 86_400_000L;
        long hours = abs / 3_600_000L;
        abs %= 3_600_000L;
        long minutes = abs / 60_000L;
        abs %= 60_000L;
        long seconds = abs / 1_000L;
        long remMs = abs % 1_000L;

        StringBuilder sb = new StringBuilder();
        if (negative) {
            sb.append('-');
        }
        appendPart(sb, days, "day", "days");
        appendPart(sb, hours, "hour", "hours");
        appendPart(sb, minutes, "minute", "minutes");
        if (remMs != 0L) {
            double secDec = seconds + remMs / 1000.0;
            String numStr = formatDecimal(secDec);
            if (sb.length() > (negative ? 1 : 0)) {
                sb.append(' ');
            }
            sb.append(numStr).append(secDec == 1.0 ? " second" : " seconds");
        } else if (seconds > 0L || sb.length() == (negative ? 1 : 0)) {
            appendPart(sb, seconds, "second", "seconds");
        }
        return sb.toString();
    }

    private static void appendPart(StringBuilder sb, long count, String singular, String plural) {
        if (count <= 0L) {
            return;
        }
        if (!sb.isEmpty() && sb.charAt(sb.length() - 1) != '-') {
            sb.append(' ');
        }
        sb.append(count).append(' ').append(count == 1L ? singular : plural);
    }

    private static String formatDecimal(double v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        while (s.endsWith("0")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
