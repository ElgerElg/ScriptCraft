package com.scriptcraft.hud;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.screen.VariableListElement;
import com.scriptcraft.script.runtime.ExecutionContext;
import com.scriptcraft.script.runtime.Expression;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Какие поля/элементы HUD следят за переменными, кастомными атрибутами или любыми живыми выражениями
 * (%prefix%, %suffix%, %group%, %online%, %tps%, %world%, %region ...%, %round(...)%, list from {x::*}, bar value ...).
 *
 * Одноразовые контекстные значения (%arg-1%, %message%, %{_local}%, параметры функций) запекаются при создании HUD,
 * а живые выражения пересчитываются в реальном времени (пакет клиенту уходит только если результат изменился).
 */
public record HudBinding(
        String id,
        @Nullable String text,
        @Nullable String value,
        @Nullable String max,
        @Nullable Expression valueExpr,
        @Nullable Expression maxExpr,
        @Nullable ScreenElement elementTemplate,
        boolean hasLiveExpr,
        Set<String> extraVars,
        Set<String> extraAttrs
) {
    private static final Pattern VARIABLE = Pattern.compile("%\\{([^{}]+)}%|\\{([^{}]+)}");
    private static final Pattern ATTR_REF = Pattern.compile(
            "(?i)\\b(?:(?:max|maximum|min|minimum)\\s+(?:of\\s+)?)?attribute(?:_(?:max|min)|-(?:max|min))?\\s+(?:\"([^\"]+)\"|([a-z0-9_.:-]+))");

    public HudBinding(String id, @Nullable String text, @Nullable String value, @Nullable String max) {
        this(id, text, value, max, null, null, null, false, Set.of(), Set.of());
    }

    public static boolean containsAttributeRef(@Nullable String text) {
        return text != null && !text.isEmpty() && ATTR_REF.matcher(text).find();
    }

    public boolean isEmpty() {
        return text == null && value == null && max == null
                && valueExpr == null && maxExpr == null
                && elementTemplate == null && !hasLiveExpr
                && extraVars.isEmpty() && extraAttrs.isEmpty();
    }

    /** Имена переменных, от которых зависит элемент. */
    public void collectNames(Set<String> out) {
        collect(text, out);
        collect(value, out);
        collect(max, out);
        out.addAll(extraVars);
    }

    /** ID кастомных атрибутов (define attribute), от которых зависит элемент. */
    public void collectAttributes(Set<String> out) {
        collectAttr(text, out);
        collectAttr(value, out);
        collectAttr(max, out);
        out.addAll(extraAttrs);
    }

    /** Шаблон для set text of hud. */
    public static ExecutionContext.HudTemplate captureTextTemplate(@Nullable String raw, ExecutionContext ctx) {
        if (raw == null || raw.isEmpty()) {
            return new ExecutionContext.HudTemplate("", false, false, false);
        }
        return ctx.expandForHud(raw, false);
    }

    /** Шаблон из сырого элемента HUD (до format). Без динамических данных — пустой binding. */
    public static HudBinding capture(HudEntry raw, ExecutionContext ctx) {
        return captureScreenElement(raw.id(), raw.element(), ctx);
    }

    /**
     * Шаблон из сырого элемента HUD или GUI (до format).
     * Поддерживает TextElement, BarElement, SlotElement, VariableListElement, ButtonElement,
     * SliderElement, ToggleElement, ListElement, ImageElement, EntityElement.
     * Для InputElement не перетирает value, если там нет динамики (чтобы не сбивать ввод пользователя).
     */
    public static HudBinding captureScreenElement(String id, ScreenElement element, ExecutionContext ctx) {
        if (element instanceof TextElement t) {
            var cap = ctx.expandForHud(t.text(), false);
            if (!cap.isDynamic()) return empty(id);
            return new HudBinding(id, cap.template(), null, null, null, null, null, cap.hasLiveExpr(), Set.of(), Set.of());
        }
        if (element instanceof BarElement b) {
            var capText = ctx.expandForHud(b.text(), false);
            var capVal = captureBarField(b.value(), ctx);
            var capMax = captureBarField(b.max(), ctx);
            String txt = capText.isDynamic() ? capText.template() : null;
            String val = capVal.isDynamic() ? capVal.template() : null;
            String mx = capMax.isDynamic() ? capMax.template() : null;
            boolean live = capText.hasLiveExpr() || capVal.hasLiveExpr() || capMax.hasLiveExpr();
            if (txt == null && val == null && mx == null) return empty(id);
            return new HudBinding(id, txt, val, mx, null, null, null, live, Set.of(), Set.of());
        }
        if (element instanceof SlotElement s && s.content() == SlotElement.Content.TEXT) {
            var cap = ctx.expandForHud(s.value(), false);
            if (!cap.isDynamic()) return empty(id);
            return new HudBinding(id, cap.template(), null, null, null, null, null, cap.hasLiveExpr(), Set.of(), Set.of());
        }
        if (element instanceof com.scriptcraft.screen.InputElement) {
            // Не перетираем ввод пользователя автообновлением InputElement
            return empty(id);
        }
        if (element instanceof VariableListElement vl) {
            return captureVariableList(id, vl, ctx);
        }
        return captureGenericElement(id, element, ctx);
    }

    private static HudBinding empty(String id) {
        return new HudBinding(id, null, null, null, null, null, null, false, Set.of(), Set.of());
    }

    private static ExecutionContext.HudTemplate captureBarField(@Nullable String raw, ExecutionContext ctx) {
        if (raw == null || raw.isEmpty()) {
            return new ExecutionContext.HudTemplate("", false, false, false);
        }
        if (raw.startsWith(BarElement.EXPR_PREFIX)) {
            return ctx.expandBarExprForHud(raw.substring(1));
        }
        String trimmed = raw.strip();
        if (trimmed.startsWith("{") && trimmed.endsWith("}") && trimmed.length() > 2 && trimmed.indexOf('}', 1) == trimmed.length() - 1) {
            String resolved = ctx.variableName(trimmed.substring(1, trimmed.length() - 1));
            if (ExecutionContext.isCallLocal(resolved)) {
                return new ExecutionContext.HudTemplate("", false, false, false);
            }
            return new ExecutionContext.HudTemplate("{" + resolved + "}", true, false, false);
        }
        return ctx.expandForHud(raw, false);
    }

    private static HudBinding captureVariableList(String id, VariableListElement vl, ExecutionContext ctx) {
        String resolvedPattern = ctx.variableName(vl.pattern());
        if (ExecutionContext.isCallLocal(resolvedPattern)) {
            return empty(id);
        }
        Set<String> vars = new LinkedHashSet<>();
        Set<String> attrs = new LinkedHashSet<>();
        boolean[] live = {false};
        vars.add(resolvedPattern);

        String hdr = captureFieldString(vl.header(), ctx, true, vars, attrs, live);
        String emp = captureFieldString(vl.emptyText(), ctx, true, vars, attrs, live);
        String rawBar = captureFieldString(vl.rawBarExpr(), ctx, true, vars, attrs, live);
        ListElement.Row tplRow = vl.templateRow().format(s -> captureFieldString(s, ctx, true, vars, attrs, live));

        VariableListElement baked = new VariableListElement(
                vl.layout(), hdr, vl.horizontal(), vl.select(), vl.disabled(),
                vl.rowHeight(), vl.spacing(), vl.rowScale(), vl.align(),
                vl.bgColor(), vl.borderColor(), emp, vl.columnWidths(),
                resolvedPattern, tplRow, rawBar
        );
        return new HudBinding(id, null, null, null, null, null, baked, live[0], Set.copyOf(vars), Set.copyOf(attrs));
    }

    private static HudBinding captureGenericElement(String id, ScreenElement element, ExecutionContext ctx) {
        Set<String> vars = new LinkedHashSet<>();
        Set<String> attrs = new LinkedHashSet<>();
        boolean[] anyDynamic = {false};
        boolean[] anyLive = {false};
        String listHeader = (element instanceof ListElement le) ? le.header() : null;
        ScreenElement baked = element.format(s -> {
            if (s == null || s.isEmpty()) {
                return s == null ? "" : s;
            }
            // У ListElement поле header() хранит видимый заголовок в rawAction — сохраняем его живые выражения!
            if (listHeader != null && s.equals(listHeader) && s.charAt(0) == '\u0001') {
                com.scriptcraft.screen.ScreenMeta m = com.scriptcraft.screen.ScreenMeta.unpack(s);
                String extra = com.scriptcraft.screen.ScreenMeta.packedExtraTags(s);
                String fmtId = ctx.format(m.id());
                String fmtTip = ctx.format(m.tooltip());
                String rawTitle = m.rawAction();
                String bakedTitle = rawTitle;
                if (rawTitle.indexOf('%') >= 0) {
                    var cap = ctx.expandForHud(rawTitle, false);
                    if (cap.isDynamic()) {
                        anyDynamic[0] = true;
                        if (cap.hasLiveExpr()) anyLive[0] = true;
                        collect(cap.template(), vars);
                        collectAttr(cap.template(), attrs);
                    }
                    bakedTitle = cap.template();
                }
                return com.scriptcraft.screen.ScreenMeta.pack(fmtId, m.keepOpen(), m.hotkey(), m.hidden(), fmtTip, extra, bakedTitle);
            }
            // Упакованные метаданные (id, group, run action) запекаем через formatScreenAction,
            // чтобы не ломать id/fn:... при повторном пересчёте!
            if (s.charAt(0) == '\u0001' || s.startsWith("fn:")) {
                return ctx.formatScreenAction(s, false);
            }
            if (s.indexOf('%') < 0) {
                return s;
            }
            var cap = ctx.expandForHud(s, false);
            if (cap.isDynamic()) {
                anyDynamic[0] = true;
                if (cap.hasLiveExpr()) anyLive[0] = true;
                collect(cap.template(), vars);
                collectAttr(cap.template(), attrs);
            }
            return cap.template();
        });
        if (!anyDynamic[0]) {
            return empty(id);
        }
        return new HudBinding(id, null, null, null, null, null, baked, anyLive[0], Set.copyOf(vars), Set.copyOf(attrs));
    }

    private static String captureFieldString(@Nullable String s, ExecutionContext ctx, boolean preserveLoop,
                                             Set<String> vars, Set<String> attrs, boolean[] live) {
        if (s == null || s.isEmpty() || s.indexOf('%') < 0) {
            return s == null ? "" : s;
        }
        var cap = ctx.expandForHud(s, preserveLoop);
        if (cap.isDynamic()) {
            if (cap.hasLiveExpr()) live[0] = true;
            collect(cap.template(), vars);
            collectAttr(cap.template(), attrs);
        }
        return cap.template();
    }

    private static void collect(@Nullable String template, Set<String> out) {
        if (template == null) {
            return;
        }
        Matcher m = VARIABLE.matcher(template);
        while (m.find()) {
            String name = m.group(1) != null ? m.group(1) : m.group(2);
            if (name != null && !name.isBlank()) {
                out.add(name.strip());
            }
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
