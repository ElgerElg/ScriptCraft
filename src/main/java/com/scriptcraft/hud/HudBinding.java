package com.scriptcraft.hud;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.script.runtime.ExecutionContext;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Какие поля элемента HUD следят за переменными или кастомными атрибутами.
 * В строке уже подставлены статические плейсхолдеры игрока ({coins::%player%} -> {coins::Steve}),
 * а сами {переменные} и выражения с attribute остаются живыми шаблонами: при изменении они мгновенно пересчитываются.
 * null — это поле не следит (число, клиентский источник health/food или статический текст).
 */
public record HudBinding(String id, @Nullable String text, @Nullable String value, @Nullable String max) {
    private static final Pattern VARIABLE = Pattern.compile("%\\{([^{}]+)}%|\\{([^{}]+)}");
    private static final Pattern ATTR_REF = Pattern.compile(
            "(?i)\\b(?:(?:max|maximum|min|minimum)\\s+(?:of\\s+)?)?attribute(?:_(?:max|min)|-(?:max|min))?\\s+(?:\"([^\"]+)\"|([a-z0-9_.:-]+))");

    public static boolean containsAttributeRef(@Nullable String text) {
        return text != null && !text.isEmpty() && ATTR_REF.matcher(text).find();
    }

    public boolean isEmpty() {
        return text == null && value == null && max == null;
    }

    /** Имена переменных, от которых зависит элемент. */
    public void collectNames(Set<String> out) {
        collect(text, out);
        collect(value, out);
        collect(max, out);
    }

    /** ID кастомных атрибутов (define attribute), от которых зависит элемент. */
    public void collectAttributes(Set<String> out) {
        collectAttr(text, out);
        collectAttr(value, out);
        collectAttr(max, out);
    }

    /** Шаблон из сырого элемента. Без переменных/атрибутов — null. */
    public static HudBinding capture(HudEntry raw, ExecutionContext ctx) {
        ScreenElement element = raw.element();
        if (element instanceof TextElement t) {
            return new HudBinding(raw.id(), live(t.text(), ctx, false), null, null);
        }
        if (element instanceof BarElement b) {
            return new HudBinding(raw.id(), live(b.text(), ctx, false), live(b.value(), ctx, true), live(b.max(), ctx, true));
        }
        if (element instanceof SlotElement s && s.content() == SlotElement.Content.TEXT) {
            return new HudBinding(raw.id(), live(s.value(), ctx, false), null, null);
        }
        return new HudBinding(raw.id(), null, null, null);
    }

    @Nullable
    private static String live(String raw, ExecutionContext ctx, boolean bar) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        if (bar && raw.startsWith(BarElement.EXPR_PREFIX)) {
            String exprBody = raw.substring(1);
            boolean hasVar = exprBody.contains("{");
            boolean hasAttr = ATTR_REF.matcher(exprBody).find();
            if (!hasVar && !hasAttr) {
                return null;
            }
            // Подставляем плейсхолдеры внутри имён переменных ({mana::%player%} -> {mana::Steve}), сохраняя остальное выражение.
            String expanded = hasVar ? expandVarsInExpr(exprBody, ctx) : exprBody;
            return BarElement.EXPR_PREFIX + expanded;
        }
        boolean hasVar = raw.contains("{");
        boolean hasAttr = ATTR_REF.matcher(raw).find();
        if (!hasVar && !hasAttr) {
            return null;
        }
        String expanded = hasAttr ? ctx.expandPlaceholdersKeepAttributes(raw) : ctx.expandPlaceholders(raw);
        if (hasAttr && ATTR_REF.matcher(expanded).find()) {
            return expanded;
        }
        if (expanded.contains("%{")) {
            return expanded;
        }
        return bar && expanded.contains("{") ? expanded : null;
    }

    private static String expandVarsInExpr(String expr, ExecutionContext ctx) {
        Matcher m = Pattern.compile("\\{([^{}]+)}").matcher(expr);
        StringBuffer sb = new StringBuffer(expr.length());
        while (m.find()) {
            String varName = ctx.variableName(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement("{" + varName + "}"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static void collect(@Nullable String template, Set<String> out) {
        if (template == null) {
            return;
        }
        Matcher m = VARIABLE.matcher(template);
        while (m.find()) {
            String name = m.group(1) != null ? m.group(1) : m.group(2);
            out.add(name.strip());
        }
    }

    private static void collectAttr(@Nullable String template, Set<String> out) {
        if (template == null) {
            return;
        }
        Matcher m = ATTR_REF.matcher(template);
        String scPrefix = ScriptCraft.MODID + ":";
        while (m.find()) {
            String id = m.group(1) != null ? m.group(1) : m.group(2);
            if (id != null && !id.isBlank()) {
                String clean = id.strip().toLowerCase(Locale.ROOT);
                out.add(clean);
                if (clean.startsWith(scPrefix)) {
                    out.add(clean.substring(scPrefix.length()));
                } else if (clean.indexOf(':') < 0) {
                    out.add(scPrefix + clean);
                }
            }
        }
    }
}
