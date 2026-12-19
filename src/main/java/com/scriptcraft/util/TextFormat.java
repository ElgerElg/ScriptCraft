package com.scriptcraft.util;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Общий (сервер + клиент) конвертер цветов и форматирования для GUI, HUD, 3D-экранов, предметов, блоков, lore и чата:
 * поддерживает коды &0..&9, &a..&f, &k..&o, &r, секции §, HEX (&#RRGGBB, §#RRGGBB, <#RRGGBB>, &x&R&R&G&G&B&B)
 * и RGB (<rgb(R,G,B)>, &rgb(R,G,B), §rgb(R,G,B)). Сами теги при рендере невидимы и меняют цвет текста после себя.
 */
public final class TextFormat {
    private TextFormat() {
    }

    /** Один цветной/стилизованный фрагмент текста (для кастомных .ttf/.otf шрифтов NanoVG и текстовых анимаций). */
    public record ColorSegment(String text, int rgb, boolean bold, boolean italic,
                               boolean underline, boolean strikethrough, boolean obfuscated) {
        public ColorSegment(String text, int rgb, boolean bold, boolean italic,
                            boolean underline, boolean strikethrough) {
            this(text, rgb, bold, italic, underline, strikethrough, false);
        }
    }

    /** Результат разбора одного цветового/стилевого тега в позиции i: длина тега и действие. */
    public record TagMatch(int length, boolean reset, int rgb, @Nullable ChatFormatting format) {
        public boolean hasRgb() {
            return rgb >= 0;
        }
    }

    /** Проверяет, есть ли в строке цветовые коды '&' (включая HEX и RGB). */
    public static boolean containsAmpersandCodes(@Nullable String raw) {
        if (raw == null || raw.length() < 2) {
            return false;
        }
        for (int i = 0; i < raw.length() - 1; i++) {
            char ch = raw.charAt(i);
            if (ch == '&') {
                char c = Character.toLowerCase(raw.charAt(i + 1));
                if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                        || (c >= 'k' && c <= 'o') || c == 'r' || c == '#' || c == 'x') {
                    return true;
                }
            }
            if (matchTag(raw, i) != null) {
                return true;
            }
        }
        return false;
    }

    /** Быстрая проверка: есть ли HEX, RGB или '&'-коды, требующие форматирования через TextFormat. */
    public static boolean hasRichColors(@Nullable String raw) {
        if (raw == null || raw.length() < 2) {
            return false;
        }
        return raw.indexOf('&') >= 0 || raw.indexOf("<#") >= 0 || raw.indexOf("§k") >= 0 || raw.indexOf("§K") >= 0 || raw.indexOf("§#") >= 0
                || raw.indexOf("§x") >= 0 || raw.indexOf("§X") >= 0
                || raw.indexOf("<rgb(") >= 0 || raw.indexOf("<RGB(") >= 0
                || raw.indexOf("§rgb(") >= 0 || raw.indexOf("§RGB(") >= 0;
    }

    /** Форматирует текст (для имён мобов, NPC, сообщений и заголовков). */
    public static MutableComponent format(@Nullable String raw) {
        return parseInternal(raw, Style.EMPTY);
    }

    /** Форматирует текст с заданным базовым стилем (например, с кастомным ванильным шрифтом). */
    public static MutableComponent format(@Nullable String raw, Style baseStyle) {
        return parseInternal(raw, baseStyle == null ? Style.EMPTY : baseStyle);
    }

    /**
     * Форматирует имя кастомного предмета или блока:
     * по умолчанию выключает ванильный курсив переименованных предметов (если явно не указан &o).
     */
    public static MutableComponent formatItemName(@Nullable String raw) {
        return parseInternal(raw, Style.EMPTY.withItalic(false));
    }

    /**
     * Разбирает многострочный lore предмета/блока (разделители: \n, \\n, %nl%)
     * с серым цветом по умолчанию и без принудительного курсива.
     */
    public static List<Component> formatLore(@Nullable String rawLore) {
        if (rawLore == null || rawLore.isBlank()) {
            return List.of();
        }
        String normalized = rawLore
                .replace("\\n", "\n")
                .replace("%nl%", "\n");
        String[] parts = normalized.split("\n", -1);
        List<Component> lines = new ArrayList<>(parts.length);
        Style baseLoreStyle = Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(false);
        for (String line : parts) {
            lines.add(parseInternal(line, baseLoreStyle));
        }
        return lines;
    }

    /** Убирает из строки все теги цветов и стилей (&, §, &#RRGGBB, <#RRGGBB>, <rgb(...)>, &rgb(...), &x...). */
    public static String stripAllFormatting(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        int len = raw.length();
        for (int i = 0; i < len; ) {
            TagMatch tm = matchTag(raw, i);
            if (tm != null) {
                i += tm.length;
                continue;
            }
            sb.append(raw.charAt(i));
            i++;
        }
        return sb.toString();
    }

    /**
     * Разбивает строку на цветные и стилизованные сегменты для рендера в кастомных шрифтах (.ttf/.otf).
     * {@code defaultRgb} — базовый 24-битный цвет (0xRRGGBB) из палитры элемента.
     */
    public static List<ColorSegment> parseSegments(@Nullable String raw, int defaultRgb) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        int baseRgb = defaultRgb & 0x00FFFFFF;
        List<ColorSegment> out = new ArrayList<>();
        StringBuilder seg = new StringBuilder();
        int curRgb = baseRgb;
        boolean bold = false, italic = false, underline = false, strike = false, obf = false;
        int len = raw.length();

        for (int i = 0; i < len; ) {
            TagMatch tm = matchTag(raw, i);
            if (tm != null) {
                if (seg.length() > 0) {
                    out.add(new ColorSegment(seg.toString(), curRgb, bold, italic, underline, strike, obf));
                    seg.setLength(0);
                }
                if (tm.reset) {
                    curRgb = baseRgb;
                    bold = italic = underline = strike = obf = false;
                } else if (tm.hasRgb()) {
                    curRgb = tm.rgb & 0x00FFFFFF;
                    bold = italic = underline = strike = obf = false;
                } else if (tm.format != null) {
                    if (tm.format.isColor()) {
                        Integer c = tm.format.getColor();
                        curRgb = c != null ? (c & 0x00FFFFFF) : baseRgb;
                        bold = italic = underline = strike = obf = false;
                    } else {
                        switch (tm.format) {
                            case BOLD -> bold = true;
                            case ITALIC -> italic = true;
                            case UNDERLINE -> underline = true;
                            case STRIKETHROUGH -> strike = true;
                            case OBFUSCATED -> obf = true;
                            default -> {
                            }
                        }
                    }
                }
                i += tm.length;
                continue;
            }
            seg.append(raw.charAt(i));
            i++;
        }
        if (seg.length() > 0) {
            out.add(new ColorSegment(seg.toString(), curRgb, bold, italic, underline, strike, obf));
        }
        return out;
    }

    /** Распознаёт цветовой или стилевой тег, начинающийся строго в индексе {@code i}, иначе {@code null}. */
    @Nullable
    public static TagMatch matchTag(String raw, int i) {
        int len = raw.length();
        if (i < 0 || i + 1 >= len) {
            return null;
        }
        char ch = raw.charAt(i);
        // 1) <#RRGGBB> или <rgb(R,G,B)>
        if (ch == '<') {
            // <#RRGGBB>
            if (i + 8 < len && raw.charAt(i + 1) == '#' && raw.charAt(i + 8) == '>') {
                int rgb = parseHex6(raw, i + 2);
                if (rgb >= 0) {
                    return new TagMatch(9, false, rgb, null);
                }
            }
            // <rgb(R, G, B)>
            if (i + 10 < len && matchesIgnoreCase(raw, i + 1, "rgb(")) {
                int[] res = parseRgbArgs(raw, i + 5, '>');
                if (res != null) {
                    return new TagMatch(res[1] - i, false, res[0], null);
                }
            }
            return null;
        }
        if (ch == '&' || ch == '\u00a7') {
            char next = raw.charAt(i + 1);
            // 2) &#RRGGBB / §#RRGGBB
            if (next == '#' && i + 7 < len) {
                int rgb = parseHex6(raw, i + 2);
                if (rgb >= 0) {
                    return new TagMatch(8, false, rgb, null);
                }
            }
            // 3) &rgb(R, G, B) / §rgb(R, G, B)
            if ((next == 'r' || next == 'R') && i + 9 < len && matchesIgnoreCase(raw, i + 1, "rgb(")) {
                int[] res = parseRgbArgs(raw, i + 5, '\0');
                if (res != null) {
                    return new TagMatch(res[1] - i, false, res[0], null);
                }
            }
            // 4) &x&R&R&G&G&B&B (Spigot/Bungee hex)
            if ((next == 'x' || next == 'X') && i + 13 < len) {
                int rgb = parseBungeeHex(raw, i + 2);
                if (rgb >= 0) {
                    return new TagMatch(14, false, rgb, null);
                }
            }
            // 5) Стандартные коды 0-9, a-f, k-o, r
            ChatFormatting fmt = ChatFormatting.getByCode(Character.toLowerCase(next));
            if (fmt != null) {
                return new TagMatch(2, fmt == ChatFormatting.RESET, -1, fmt);
            }
        }
        return null;
    }

    private static MutableComponent parseInternal(@Nullable String raw, Style baseStyle) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty().withStyle(baseStyle);
        }
        MutableComponent root = Component.empty().withStyle(baseStyle);
        StringBuilder seg = new StringBuilder();
        Style current = baseStyle;
        int len = raw.length();

        for (int i = 0; i < len; ) {
            TagMatch tm = matchTag(raw, i);
            if (tm != null) {
                flushSegment(root, seg, current);
                if (tm.reset) {
                    current = baseStyle;
                } else if (tm.hasRgb()) {
                    current = baseStyle.withColor(TextColor.fromRgb(tm.rgb));
                } else if (tm.format != null) {
                    if (tm.format.isColor()) {
                        current = baseStyle.withColor(tm.format);
                    } else {
                        current = applyFormatting(current, tm.format);
                    }
                }
                i += tm.length;
                continue;
            }
            seg.append(raw.charAt(i));
            i++;
        }
        flushSegment(root, seg, current);
        return root;
    }

    private static void flushSegment(MutableComponent root, StringBuilder seg, Style style) {
        if (seg.length() > 0) {
            root.append(Component.literal(seg.toString()).withStyle(style));
            seg.setLength(0);
        }
    }

    private static Style applyFormatting(Style style, ChatFormatting fmt) {
        return switch (fmt) {
            case BOLD -> style.withBold(true);
            case ITALIC -> style.withItalic(true);
            case UNDERLINE -> style.withUnderlined(true);
            case STRIKETHROUGH -> style.withStrikethrough(true);
            case OBFUSCATED -> style.withObfuscated(true);
            default -> style.applyFormat(fmt);
        };
    }

    private static boolean matchesIgnoreCase(String s, int offset, String target) {
        if (offset + target.length() > s.length()) return false;
        for (int k = 0; k < target.length(); k++) {
            if (Character.toLowerCase(s.charAt(offset + k)) != target.charAt(k)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Парсит "R, G, B)" (и опциональный закрывающий символ {@code trailingChar}, например '>').
     * Возвращает {@code int[]{rgb, endExclusive}} или {@code null}.
     */
    @Nullable
    private static int[] parseRgbArgs(String s, int from, char trailingChar) {
        int closeParen = s.indexOf(')', from);
        if (closeParen < 0 || closeParen - from > 20) return null;
        int endExclusive = closeParen + 1;
        if (trailingChar != '\0') {
            if (endExclusive >= s.length() || s.charAt(endExclusive) != trailingChar) {
                return null;
            }
            endExclusive++;
        }
        String inner = s.substring(from, closeParen);
        String[] parts = inner.split(",", -1);
        if (parts.length != 3) return null;
        try {
            int r = Integer.parseInt(parts[0].strip());
            int g = Integer.parseInt(parts[1].strip());
            int b = Integer.parseInt(parts[2].strip());
            if (r < 0 || r > 255 || g < 0 || g > 255 || b < 0 || b > 255) return null;
            return new int[]{(r << 16) | (g << 8) | b, endExclusive};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseHex6(String s, int start) {
        int val = 0;
        for (int k = 0; k < 6; k++) {
            int d = Character.digit(s.charAt(start + k), 16);
            if (d < 0) {
                return -1;
            }
            val = (val << 4) | d;
        }
        return val;
    }

    private static int parseBungeeHex(String s, int start) {
        int val = 0;
        for (int k = 0; k < 6; k++) {
            char marker = s.charAt(start + k * 2);
            if (marker != '&' && marker != '\u00a7') {
                return -1;
            }
            int d = Character.digit(s.charAt(start + k * 2 + 1), 16);
            if (d < 0) {
                return -1;
            }
            val = (val << 4) | d;
        }
        return val;
    }
}
