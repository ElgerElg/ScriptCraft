package com.scriptcraft.screen;

import org.jetbrains.annotations.Nullable;

/**
 * Упаковка дополнительных свойств элемента экрана (id, keep open, горячая клавиша, скрытость, tooltip, extraTags)
 * внутрь строкового поля элемента.
 *
 * Формат: "\u0001id\u0002keep(0/1)\u0002key\u0002hidden(0/1)\u0002tooltip[\u0002extraTags]\u0001rawAction"
 */
public record ScreenMeta(String id, boolean keepOpen, String hotkey, boolean hidden, String tooltip, String rawAction) {
    private static final char MARK = '\u0001';
    private static final char SEP = '\u0002';

    public static String pack(@Nullable String id, boolean keepOpen, @Nullable String hotkey, boolean hidden, @Nullable String rawAction) {
        return pack(id, keepOpen, hotkey, hidden, "", rawAction);
    }

    public static String pack(@Nullable String id, boolean keepOpen, @Nullable String hotkey, boolean hidden,
                              @Nullable String tooltip, @Nullable String rawAction) {
        return pack(id, keepOpen, hotkey, hidden, tooltip, "", rawAction);
    }

    public static String pack(@Nullable String id, boolean keepOpen, @Nullable String hotkey, boolean hidden,
                              @Nullable String tooltip, @Nullable String extraTags, @Nullable String rawAction) {
        String cleanId = id == null ? "" : id.strip();
        String cleanKey = hotkey == null ? "" : hotkey.strip().toLowerCase(java.util.Locale.ROOT);
        String cleanTip = tooltip == null ? "" : tooltip.replace(MARK, ' ').replace(SEP, ' ');
        String cleanExtra = extraTags == null ? "" : extraTags.replace(MARK, ' ').replace(SEP, ' ').strip();
        String cleanAct = rawAction == null ? "" : rawAction;
        if (cleanId.isEmpty() && !keepOpen && cleanKey.isEmpty() && !hidden && cleanTip.isEmpty() && cleanExtra.isEmpty()) {
            return cleanAct;
        }
        if (cleanExtra.isEmpty()) {
            return MARK + cleanId + SEP + (keepOpen ? '1' : '0') + SEP + cleanKey + SEP + (hidden ? '1' : '0') + SEP + cleanTip + MARK + cleanAct;
        }
        return MARK + cleanId + SEP + (keepOpen ? '1' : '0') + SEP + cleanKey + SEP + (hidden ? '1' : '0') + SEP + cleanTip + SEP + cleanExtra + MARK + cleanAct;
    }

    public static ScreenMeta unpack(@Nullable String packed) {
        if (packed == null || packed.isEmpty()) {
            return new ScreenMeta("", false, "", false, "", "");
        }
        if (packed.charAt(0) != MARK) {
            return new ScreenMeta("", false, "", false, "", packed);
        }
        int end = packed.indexOf(MARK, 1);
        if (end < 0) {
            return new ScreenMeta("", false, "", false, "", packed);
        }
        String header = packed.substring(1, end);
        String raw = packed.substring(end + 1);
        String[] parts = header.split(String.valueOf(SEP), -1);
        String id = parts.length > 0 ? parts[0] : "";
        boolean keep = parts.length > 1 && "1".equals(parts[1]);
        String key = parts.length > 2 ? parts[2] : "";
        boolean hid = parts.length > 3 && "1".equals(parts[3]);
        String tip = parts.length > 4 ? parts[4] : "";
        return new ScreenMeta(id, keep, key, hid, tip, raw);
    }

    public static String rawAction(@Nullable String packed) {
        return unpack(packed).rawAction();
    }

    public static String elementId(ScreenElement e) {
        if (e instanceof ButtonElement b) return unpack(b.action()).id();
        if (e instanceof TextElement t) return unpack(t.action()).id();
        if (e instanceof ImageElement i) return unpack(i.action()).id();
        if (e instanceof SlotElement s) return unpack(s.action()).id();
        if (e instanceof BarElement bar) return unpackBarId(bar.id());
        if (e instanceof ListElement list) return unpack(list.header()).id();
        if (e instanceof VariableListElement v) return unpack(v.header()).id();
        if (e instanceof InputElement in) return unpack(in.action()).id();
        if (e instanceof SliderElement sl) return unpack(sl.action()).id();
        if (e instanceof ToggleElement tg) return unpack(tg.action()).id();
        if (e instanceof EntityElement ent) return unpack(ent.action()).id();
        if (e instanceof CameraElement cam) return unpack(cam.action()).id();
        return "";
    }

    public static String elementTooltip(ScreenElement e) {
        if (e instanceof ButtonElement b) return unpack(b.action()).tooltip();
        if (e instanceof TextElement t) return unpack(t.action()).tooltip();
        if (e instanceof ImageElement i) return unpack(i.action()).tooltip();
        if (e instanceof SlotElement s) return unpack(s.action()).tooltip();
        if (e instanceof BarElement bar) return unpackBarTooltip(bar.id());
        if (e instanceof ListElement list) return unpack(list.header()).tooltip();
        if (e instanceof VariableListElement v) return unpack(v.header()).tooltip();
        if (e instanceof InputElement in) return unpack(in.action()).tooltip();
        if (e instanceof SliderElement sl) return unpack(sl.action()).tooltip();
        if (e instanceof ToggleElement tg) return unpack(tg.action()).tooltip();
        if (e instanceof EntityElement ent) return unpack(ent.action()).tooltip();
        if (e instanceof CameraElement cam) return unpack(cam.action()).tooltip();
        return "";
    }

    public static String elementPackedAction(ScreenElement e) {
        if (e instanceof ButtonElement b) return b.action();
        if (e instanceof TextElement t) return t.action();
        if (e instanceof ImageElement i) return i.action();
        if (e instanceof SlotElement s) return s.action();
        if (e instanceof InputElement in) return in.action();
        if (e instanceof SliderElement sl) return sl.action();
        if (e instanceof ToggleElement tg) return tg.action();
        if (e instanceof EntityElement ent) return ent.action();
        if (e instanceof CameraElement cam) return cam.action();
        return "";
    }

    public static boolean isHidden(ScreenElement e) {
        if (e instanceof ButtonElement b) return unpack(b.action()).hidden();
        if (e instanceof TextElement t) return unpack(t.action()).hidden();
        if (e instanceof ImageElement i) return unpack(i.action()).hidden();
        if (e instanceof SlotElement s) return unpack(s.action()).hidden();
        if (e instanceof BarElement bar) return isBarHidden(bar.id());
        if (e instanceof ListElement list) return unpack(list.header()).hidden();
        if (e instanceof VariableListElement v) return unpack(v.header()).hidden();
        if (e instanceof InputElement in) return unpack(in.action()).hidden();
        if (e instanceof SliderElement sl) return unpack(sl.action()).hidden();
        if (e instanceof ToggleElement tg) return unpack(tg.action()).hidden();
        if (e instanceof EntityElement ent) return unpack(ent.action()).hidden();
        if (e instanceof CameraElement cam) return unpack(cam.action()).hidden();
        return false;
    }

    private static String extraTagsOf(ScreenElement e) {
        if (e instanceof BarElement bar) {
            String raw = bar.id();
            if (raw == null || raw.isEmpty() || raw.charAt(0) != MARK) return "";
            int end = raw.indexOf(MARK, 1);
            if (end < 0) return "";
            String[] parts = raw.substring(1, end).split(String.valueOf(SEP), -1);
            return parts.length > 2 ? parts[2] : "";
        }
        String packed = (e instanceof ListElement list) ? list.header()
                : (e instanceof VariableListElement v ? v.header() : elementPackedAction(e));
        if (packed == null || packed.isEmpty() || packed.charAt(0) != MARK) {
            return "";
        }
        int end = packed.indexOf(MARK, 1);
        if (end < 0) {
            return "";
        }
        String[] parts = packed.substring(1, end).split(String.valueOf(SEP), -1);
        return parts.length > 5 ? parts[5] : "";
    }

    public static boolean isFullscreen(ScreenElement e) {
        return "1".equals(tagValue(e, "fs="));
    }

    /** Переопределение кликабельности элемента на 3D-экране (null = наследовать правило экрана, TRUE = кликабелен, FALSE = нельзя нажать). */
    @Nullable
    public static Boolean clickOverride(ScreenElement e) {
        String v = tagValue(e, "cl=");
        if ("1".equals(v)) return Boolean.TRUE;
        if ("0".equals(v)) return Boolean.FALSE;
        return null;
    }

    public static ScreenElement withClickOverride(ScreenElement e, @Nullable Boolean clickable) {
        String val = clickable == null ? "" : (clickable ? "1" : "0");
        return withExtraTag(e, "cl=", val);
    }

    /** Индивидуальный звук клика элемента на 3D-экране ("" = по умолчанию экрана, "none" = без звука, либо ID звука). */
    public static String clickSound(ScreenElement e) {
        String v = tagValue(e, "cs=");
        return v == null ? "" : v;
    }

    public static ScreenElement withClickSound(ScreenElement e, @Nullable String sound) {
        String clean = sound == null ? "" : sound.strip().replace(';', '_');
        return withExtraTag(e, "cs=", clean);
    }

    /** Имя логической группы элемента (из {@code group "name"} или редактора Слоёв). */
    public static String groupId(ScreenElement e) {
        String v = tagValue(e, "grp=");
        return v == null ? "" : v;
    }

    public static ScreenElement withGroupId(ScreenElement e, @Nullable String group) {
        String clean = group == null ? "" : group.strip().replace(';', '_').replace('\u0001', ' ').replace('\u0002', ' ');
        return withExtraTag(e, "grp=", clean);
    }

    /** Можно ли игроку перетаскивать элемент или всю его группу мышью на экране ({@code draggable}). */
    public static boolean isDraggable(ScreenElement e) {
        return "1".equals(tagValue(e, "drg="));
    }

    public static ScreenElement withDraggable(ScreenElement e, boolean draggable) {
        return withExtraTag(e, "drg=", draggable ? "1" : "");
    }

    /** Является ли элемент ручкой перетаскивания группы ({@code drag_handle}). */
    public static boolean isDragHandle(ScreenElement e) {
        return "1".equals(tagValue(e, "dh="));
    }

    public static ScreenElement withDragHandle(ScreenElement e, boolean dragHandle) {
        return withExtraTag(e, "dh=", dragHandle ? "1" : "");
    }

    /** Смещает позицию элемента на (dx, dy) виртуальных пикселей с сохранением якоря. */
    public static ScreenElement offsetBy(ScreenElement e, int dx, int dy) {
        if (dx == 0 && dy == 0) return e;
        Layout l = e.layout();
        return withPosition(e, l.x() + dx, l.y() + dy);
    }

    @Nullable
    private static String tagValue(ScreenElement e, String prefix) {
        String extra = extraTagsOf(e);
        if (extra.isEmpty()) return null;
        for (String tok : extra.split(";")) {
            if (tok.startsWith(prefix)) {
                return tok.substring(prefix.length());
            }
        }
        return null;
    }

    private static String upsertTag(String extra, String prefix, String newVal) {
        StringBuilder sb = new StringBuilder();
        if (extra != null && !extra.isEmpty()) {
            for (String tok : extra.split(";")) {
                if (tok.isEmpty() || tok.startsWith(prefix)) continue;
                if (!sb.isEmpty()) sb.append(';');
                sb.append(tok);
            }
        }
        if (newVal != null && !newVal.isEmpty()) {
            if (!sb.isEmpty()) sb.append(';');
            sb.append(prefix).append(newVal);
        }
        return sb.toString();
    }

    public static final byte ALIGN_AUTO = -1;
    public static final byte ALIGN_LEFT = 0;
    public static final byte ALIGN_CENTER = 1;
    public static final byte ALIGN_RIGHT = 2;

    public static final byte VALIGN_AUTO = -1;
    public static final byte VALIGN_TOP = 0;
    public static final byte VALIGN_MIDDLE = 1;
    public static final byte VALIGN_BOTTOM = 2;

    public static String design(ScreenElement e) {
        String v = tagValue(e, "dsn=");
        return "nanovg".equalsIgnoreCase(v) ? "nanovg" : "vanilla";
    }

    public static boolean isNanoVg(ScreenElement e) {
        return "nanovg".equals(design(e));
    }

    public static ScreenElement withDesign(ScreenElement e, @Nullable String design) {
        String val = "nanovg".equalsIgnoreCase(design) ? "nanovg" : "";
        return withExtraTag(e, "dsn=", val);
    }

    public static String fontName(ScreenElement e) {
        String v = tagValue(e, "fnt=");
        return v == null ? "" : v;
    }

    public static ScreenElement withFontName(ScreenElement e, @Nullable String fontName) {
        String clean = fontName == null ? "" : fontName.strip().replace(';', '_');
        if ("default".equalsIgnoreCase(clean) || "minecraft:default".equalsIgnoreCase(clean)) {
            clean = "";
        }
        return withExtraTag(e, "fnt=", clean);
    }

    public static byte hAlign(ScreenElement e) {
        String v = tagValue(e, "ha=");
        if ("l".equals(v)) return ALIGN_LEFT;
        if ("c".equals(v)) return ALIGN_CENTER;
        if ("r".equals(v)) return ALIGN_RIGHT;
        return ALIGN_AUTO;
    }

    public static ScreenElement withHAlign(ScreenElement e, byte align) {
        String val = switch (align) {
            case ALIGN_LEFT -> "l";
            case ALIGN_CENTER -> "c";
            case ALIGN_RIGHT -> "r";
            default -> "";
        };
        return withExtraTag(e, "ha=", val);
    }

    public static byte vAlign(ScreenElement e) {
        String v = tagValue(e, "va=");
        if ("t".equals(v)) return VALIGN_TOP;
        if ("m".equals(v)) return VALIGN_MIDDLE;
        if ("b".equals(v)) return VALIGN_BOTTOM;
        return VALIGN_AUTO;
    }

    public static ScreenElement withVAlign(ScreenElement e, byte align) {
        String val = switch (align) {
            case VALIGN_TOP -> "t";
            case VALIGN_MIDDLE -> "m";
            case VALIGN_BOTTOM -> "b";
            default -> "";
        };
        return withExtraTag(e, "va=", val);
    }

    public static int wrapWidth(ScreenElement e) {
        String v = tagValue(e, "ww=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(2000, parseIntSafe(v, 0)));
    }

    public static Boolean skinTranslucentOverride(ScreenElement e) {
        String v = tagValue(e, "sktr=");
        if (v == null || v.isEmpty()) return null;
        return !"0".equals(v) && !"false".equalsIgnoreCase(v);
    }

    public static String skinGlow(ScreenElement e) {
        String v = tagValue(e, "skgl=");
        return v == null ? "" : v.replace('\u0003', ';');
    }

    public static String skinCape(ScreenElement e) {
        String v = tagValue(e, "skcp=");
        return v == null ? "" : v.replace('\u0003', ';');
    }

    public static String skinLayers(ScreenElement e) {
        String v = tagValue(e, "skly=");
        return v == null ? "" : v.replace('\u0003', ';');
    }

    public static int skinFps(ScreenElement e) {
        String v = tagValue(e, "skfp=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(60, parseIntSafe(v, 0)));
    }

    public static ScreenElement withWrapWidth(ScreenElement e, int width) {
        return withExtraTag(e, "ww=", width > 0 ? Integer.toString(Math.min(2000, width)) : "");
    }

    public static int fontSize(ScreenElement e) {
        String v = tagValue(e, "fsz=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(72, parseIntSafe(v, 0)));
    }

    public static ScreenElement withFontSize(ScreenElement e, int size) {
        return withExtraTag(e, "fsz=", size > 0 ? Integer.toString(Math.max(6, Math.min(72, size))) : "");
    }

    public static String hoverAnim(ScreenElement e) {
        String v = tagValue(e, "ha_a=");
        return v == null ? "" : v;
    }

    public static ScreenElement withHoverAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("none".equals(clean) || "off".equals(clean)) clean = "";
        return withExtraTag(e, "ha_a=", clean);
    }

    public static String enterAnim(ScreenElement e) {
        String v = tagValue(e, "en_a=");
        return v == null ? "" : v;
    }

    public static ScreenElement withEnterAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("none".equals(clean) || "off".equals(clean)) clean = "";
        return withExtraTag(e, "en_a=", clean);
    }

    public static String idleAnim(ScreenElement e) {
        String v = tagValue(e, "id_a=");
        return v == null ? "" : v;
    }

    public static ScreenElement withIdleAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("none".equals(clean) || "off".equals(clean)) clean = "";
        return withExtraTag(e, "id_a=", clean);
    }

    public static String listAnim(ScreenElement e) {
        String v = tagValue(e, "ls_a=");
        return v == null ? "" : v;
    }

    public static ScreenElement withListAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("none".equals(clean) || "off".equals(clean)) clean = "";
        return withExtraTag(e, "ls_a=", clean);
    }

    public static String exitAnim(ScreenElement e) {
        String v = tagValue(e, "ex_a=");
        return v == null ? "" : v;
    }

    public static ScreenElement withExitAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("none".equals(clean) || "off".equals(clean)) clean = "";
        return withExtraTag(e, "ex_a=", clean);
    }

    public static String textAnim(ScreenElement e) {
        String v = tagValue(e, "tx_a=");
        return v == null ? "" : v;
    }

    public static ScreenElement withTextAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("none".equals(clean) || "off".equals(clean)) clean = "";
        return withExtraTag(e, "tx_a=", clean);
    }

    public static float textAnimSpeed(ScreenElement e) {
        String v = tagValue(e, "tx_sp=");
        if (v == null || v.isEmpty()) return 1.0f;
        try {
            return Math.max(0.1f, Math.min(5.0f, Float.parseFloat(v)));
        } catch (NumberFormatException ignored) {
            return 1.0f;
        }
    }

    public static ScreenElement withTextAnimSpeed(ScreenElement e, float speed) {
        float clamped = Math.max(0.1f, Math.min(5.0f, speed <= 0f ? 1.0f : speed));
        return withExtraTag(e, "tx_sp=", Math.abs(clamped - 1.0f) >= 0.01f
                ? String.format(java.util.Locale.ROOT, "%.2f", clamped) : "");
    }

    public static boolean textAnimLoop(ScreenElement e) {
        return "1".equals(tagValue(e, "tx_lp="));
    }

    public static ScreenElement withTextAnimLoop(ScreenElement e, boolean loop) {
        return withExtraTag(e, "tx_lp=", loop ? "1" : "");
    }

    public static String packedExtraTags(@Nullable String packed) {
        if (packed == null || packed.isEmpty() || packed.charAt(0) != MARK) {
            return "";
        }
        int end = packed.indexOf(MARK, 1);
        if (end < 0) return "";
        String[] parts = packed.substring(1, end).split(String.valueOf(SEP), -1);
        return parts.length > 5 ? parts[5] : "";
    }

    @Nullable
    public static String tagValueOfPacked(@Nullable String packed, String prefix) {
        String extra = packedExtraTags(packed);
        if (extra.isEmpty()) return null;
        for (String tok : extra.split(";")) {
            if (tok.startsWith(prefix)) {
                return tok.substring(prefix.length());
            }
        }
        return null;
    }

    public static String upsertPackedTag(@Nullable String packed, String prefix, String newVal) {
        ScreenMeta m = unpack(packed);
        String nextExtra = upsertTag(packedExtraTags(packed), prefix, newVal);
        return pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(), m.tooltip(), nextExtra, m.rawAction());
    }

    public static int animInMs(ScreenElement e) {
        String v = tagValue(e, "ai=");
        if (v == null || v.isEmpty()) return 320;
        return Math.max(40, Math.min(5000, parseIntSafe(v, 320)));
    }

    public static ScreenElement withAnimInMs(ScreenElement e, int ms) {
        return withExtraTag(e, "ai=", ms > 0 && ms != 320 ? Integer.toString(Math.max(40, Math.min(5000, ms))) : "");
    }

    public static int animOutMs(ScreenElement e) {
        String v = tagValue(e, "ao=");
        if (v == null || v.isEmpty()) return 260;
        return Math.max(40, Math.min(5000, parseIntSafe(v, 260)));
    }

    public static ScreenElement withAnimOutMs(ScreenElement e, int ms) {
        return withExtraTag(e, "ao=", ms > 0 && ms != 260 ? Integer.toString(Math.max(40, Math.min(5000, ms))) : "");
    }

    public static int animHoverMs(ScreenElement e) {
        String v = tagValue(e, "ah=");
        if (v == null || v.isEmpty()) return 130;
        return Math.max(20, Math.min(3000, parseIntSafe(v, 130)));
    }

    public static ScreenElement withAnimHoverMs(ScreenElement e, int ms) {
        return withExtraTag(e, "ah=", ms > 0 && ms != 130 ? Integer.toString(Math.max(20, Math.min(3000, ms))) : "");
    }

    public static int animDelayMs(ScreenElement e) {
        String v = tagValue(e, "ad=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(-5000, Math.min(15000, parseIntSafe(v, 0)));
    }

    public static ScreenElement withAnimDelayMs(ScreenElement e, int ms) {
        return withExtraTag(e, "ad=", ms != 0 ? Integer.toString(Math.max(-5000, Math.min(15000, ms))) : "");
    }

    /** ID (или id:enter | id:text | id:exit) элемента, после завершения анимации которого стартует этот элемент (v1.5.4). */
    public static String animAfter(ScreenElement e) {
        String v = tagValue(e, "af=");
        return v == null ? "" : v.strip();
    }

    public static ScreenElement withAnimAfter(ScreenElement e, @Nullable String afterSpec) {
        String clean = afterSpec == null ? "" : afterSpec.strip().replace(';', '_').replace('\u0001', '_').replace('\u0002', '_');
        if ("none".equalsIgnoreCase(clean) || "off".equalsIgnoreCase(clean)) clean = "";
        return withExtraTag(e, "af=", clean);
    }

    /** Клиентское время удержания на экране (мс) перед авто-вылетом и скрытием без таймеров сервера (v1.5.4). */
    public static int animStayMs(ScreenElement e) {
        String v = tagValue(e, "sty=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(600000, parseIntSafe(v, 0)));
    }

    public static ScreenElement withAnimStayMs(ScreenElement e, int ms) {
        return withExtraTag(e, "sty=", ms > 0 ? Integer.toString(Math.min(600000, ms)) : "");
    }

    /** Клиентский каскадный шаг задержки (мс) между элементами внутри группы/экрана (v1.5.4). */
    public static int animStaggerMs(ScreenElement e) {
        String v = tagValue(e, "stg=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(5000, parseIntSafe(v, 0)));
    }

    public static ScreenElement withAnimStaggerMs(ScreenElement e, int ms) {
        return withExtraTag(e, "stg=", ms > 0 ? Integer.toString(Math.min(5000, ms)) : "");
    }

    public static float animAmp(ScreenElement e) {
        String v = tagValue(e, "aa=");
        if (v == null || v.isEmpty()) return 1.0f;
        try {
            return Math.max(0.1f, Math.min(3.0f, Float.parseFloat(v)));
        } catch (NumberFormatException ignored) {
            return 1.0f;
        }
    }

    public static ScreenElement withAnimAmp(ScreenElement e, float amp) {
        float c = Math.max(0.1f, Math.min(3.0f, amp));
        String val = Math.abs(c - 1.0f) < 0.01f ? "" : String.format(java.util.Locale.ROOT, "%.2f", c);
        return withExtraTag(e, "aa=", val);
    }

    private static float parseOptionalAmp(ScreenElement e, String tag) {
        String v = tagValue(e, tag);
        if (v == null || v.isEmpty()) return 0f;
        try {
            float f = Float.parseFloat(v);
            return f <= 0.01f ? 0f : Math.max(0.1f, Math.min(3.0f, f));
        } catch (NumberFormatException ignored) {
            return 0f;
        }
    }

    private static ScreenElement withOptionalAmp(ScreenElement e, String tag, float amp) {
        String val = amp <= 0.01f ? "" : String.format(java.util.Locale.ROOT, "%.2f", Math.max(0.1f, Math.min(3.0f, amp)));
        return withExtraTag(e, tag, val);
    }

    public static float hoverAnimAmp(ScreenElement e) {
        return parseOptionalAmp(e, "haa=");
    }

    public static ScreenElement withHoverAnimAmp(ScreenElement e, float amp) {
        return withOptionalAmp(e, "haa=", amp);
    }

    public static float enterAnimAmp(ScreenElement e) {
        return parseOptionalAmp(e, "ena=");
    }

    public static ScreenElement withEnterAnimAmp(ScreenElement e, float amp) {
        return withOptionalAmp(e, "ena=", amp);
    }

    public static float exitAnimAmp(ScreenElement e) {
        return parseOptionalAmp(e, "exa=");
    }

    public static ScreenElement withExitAnimAmp(ScreenElement e, float amp) {
        return withOptionalAmp(e, "exa=", amp);
    }

    public static float idleAnimAmp(ScreenElement e) {
        return parseOptionalAmp(e, "ida=");
    }

    public static ScreenElement withIdleAnimAmp(ScreenElement e, float amp) {
        return withOptionalAmp(e, "ida=", amp);
    }

    public static float textAnimAmp(ScreenElement e) {
        return parseOptionalAmp(e, "txa=");
    }

    public static ScreenElement withTextAnimAmp(ScreenElement e, float amp) {
        return withOptionalAmp(e, "txa=", amp);
    }

    public static float listAnimAmp(ScreenElement e) {
        return parseOptionalAmp(e, "lsa=");
    }

    public static ScreenElement withListAnimAmp(ScreenElement e, float amp) {
        return withOptionalAmp(e, "lsa=", amp);
    }

    public static float animSpeed(ScreenElement e) {
        String v = tagValue(e, "asp=");
        if (v == null || v.isEmpty()) return 1.0f;
        try {
            return Math.max(0.1f, Math.min(5.0f, Float.parseFloat(v)));
        } catch (NumberFormatException ignored) {
            return 1.0f;
        }
    }

    public static ScreenElement withAnimSpeed(ScreenElement e, float speed) {
        float c = Math.max(0.1f, Math.min(5.0f, speed));
        String val = Math.abs(c - 1.0f) < 0.01f ? "" : String.format(java.util.Locale.ROOT, "%.2f", c);
        return withExtraTag(e, "asp=", val);
    }

    private static float parseOptionalSpeed(ScreenElement e, String tag) {
        String v = tagValue(e, tag);
        if (v == null || v.isEmpty()) return 0f;
        try {
            float f = Float.parseFloat(v);
            return f <= 0.01f ? 0f : Math.max(0.1f, Math.min(5.0f, f));
        } catch (NumberFormatException ignored) {
            return 0f;
        }
    }

    private static ScreenElement withOptionalSpeed(ScreenElement e, String tag, float spd) {
        String val = spd <= 0.01f ? "" : String.format(java.util.Locale.ROOT, "%.2f", Math.max(0.1f, Math.min(5.0f, spd)));
        return withExtraTag(e, tag, val);
    }

    public static float hoverAnimSpeed(ScreenElement e) {
        return parseOptionalSpeed(e, "hsp=");
    }

    public static ScreenElement withHoverAnimSpeed(ScreenElement e, float spd) {
        return withOptionalSpeed(e, "hsp=", spd);
    }

    public static float idleAnimSpeed(ScreenElement e) {
        return parseOptionalSpeed(e, "isp=");
    }

    public static ScreenElement withIdleAnimSpeed(ScreenElement e, float spd) {
        return withOptionalSpeed(e, "isp=", spd);
    }

    public static float listAnimSpeed(ScreenElement e) {
        return parseOptionalSpeed(e, "lsp=");
    }

    public static ScreenElement withListAnimSpeed(ScreenElement e, float spd) {
        return withOptionalSpeed(e, "lsp=", spd);
    }

    private static int parseOptionalDelay(ScreenElement e, String tag) {
        String v = tagValue(e, tag);
        if (v == null || v.isEmpty()) return -1;
        return Math.max(0, Math.min(5000, parseIntSafe(v, -1)));
    }

    private static ScreenElement withOptionalDelay(ScreenElement e, String tag, int ms) {
        return withExtraTag(e, tag, ms >= 0 ? Integer.toString(Math.min(5000, ms)) : "");
    }

    public static int hoverAnimDelayMs(ScreenElement e) {
        return parseOptionalDelay(e, "hdly=");
    }

    public static ScreenElement withHoverAnimDelayMs(ScreenElement e, int ms) {
        return withOptionalDelay(e, "hdly=", ms);
    }

    public static int exitAnimDelayMs(ScreenElement e) {
        return parseOptionalDelay(e, "xdly=");
    }

    public static ScreenElement withExitAnimDelayMs(ScreenElement e, int ms) {
        return withOptionalDelay(e, "xdly=", ms);
    }

    public static int idleAnimDelayMs(ScreenElement e) {
        return parseOptionalDelay(e, "idly=");
    }

    public static ScreenElement withIdleAnimDelayMs(ScreenElement e, int ms) {
        return withOptionalDelay(e, "idly=", ms);
    }

    public static int textAnimDelayMs(ScreenElement e) {
        return parseOptionalDelay(e, "tdly=");
    }

    public static ScreenElement withTextAnimDelayMs(ScreenElement e, int ms) {
        return withOptionalDelay(e, "tdly=", ms);
    }

    public static int listAnimDelayMs(ScreenElement e) {
        return parseOptionalDelay(e, "ldly=");
    }

    public static ScreenElement withListAnimDelayMs(ScreenElement e, int ms) {
        return withOptionalDelay(e, "ldly=", ms);
    }

    public static int animColor(ScreenElement e) {
        String v = tagValue(e, "ac=");
        if (v == null || v.isEmpty()) return 0;
        try {
            return (int) Long.parseLong(v, 16);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static ScreenElement withAnimColor(ScreenElement e, int argb) {
        return withExtraTag(e, "ac=", argb == 0 ? "" : String.format(java.util.Locale.ROOT, "%08X", argb));
    }

    public static String animEase(ScreenElement e) {
        String v = tagValue(e, "ae=");
        return v == null ? "" : v;
    }

    public static ScreenElement withAnimEase(ScreenElement e, @Nullable String ease) {
        String clean = ease == null ? "" : ease.strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if ("ease_out".equals(clean) || "default".equals(clean)) clean = "";
        return withExtraTag(e, "ae=", clean);
    }

    public static byte parseHAlign(@Nullable String raw, byte fallback) {
        if (raw == null) return fallback;
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT)) {
            case "left", "l", "start" -> ALIGN_LEFT;
            case "center", "centre", "c", "mid", "middle" -> ALIGN_CENTER;
            case "right", "r", "end" -> ALIGN_RIGHT;
            case "auto" -> ALIGN_AUTO;
            default -> fallback;
        };
    }

    public static byte parseVAlign(@Nullable String raw, byte fallback) {
        if (raw == null) return fallback;
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT)) {
            case "top", "t", "up" -> VALIGN_TOP;
            case "middle", "mid", "center", "centre", "m", "c" -> VALIGN_MIDDLE;
            case "bottom", "b", "down" -> VALIGN_BOTTOM;
            case "auto" -> VALIGN_AUTO;
            default -> fallback;
        };
    }

    public static String formatHAlign(byte a) {
        return switch (a) {
            case ALIGN_LEFT -> "left";
            case ALIGN_CENTER -> "center";
            case ALIGN_RIGHT -> "right";
            default -> "auto";
        };
    }

    public static String formatVAlign(byte a) {
        return switch (a) {
            case VALIGN_TOP -> "top";
            case VALIGN_MIDDLE -> "middle";
            case VALIGN_BOTTOM -> "bottom";
            default -> "auto";
        };
    }

    public static boolean isDisabled(ScreenElement e) {
        if (e instanceof ListElement list) {
            return list.disabled() || "1".equals(tagValue(list, "dis"));
        }
        if (e instanceof VariableListElement v) {
            return v.disabled() || "1".equals(tagValue(v, "dis"));
        }
        return "1".equals(tagValue(e, "dis"));
    }

    public static ScreenElement withDisabled(ScreenElement e, boolean disabled) {
        if (e instanceof ListElement list) {
            return list.withDisabled(disabled);
        }
        if (e instanceof VariableListElement v) {
            return v.withDisabled(disabled);
        }
        return withExtraTag(e, "dis", disabled ? "1" : "");
    }

    public record BoxStyle(int bg, int grad, int border, boolean horiz, int borderW, int radius, boolean shadow, boolean blur) {
        public String toSpec() {
            return "box:" + (grad == 0 ? "0" : Integer.toHexString(grad))
                    + ":" + (border == 0 ? "0" : Integer.toHexString(border))
                    + ":" + (horiz ? "h" : "v") + ":" + borderW
                    + ":" + radius + ":" + (shadow ? "1" : "0") + ":" + (blur ? "1" : "0");
        }

        public String toExtraTag() {
            return Integer.toHexString(bg) + "," + Integer.toHexString(grad) + "," + Integer.toHexString(border)
                    + "," + (horiz ? "1" : "0") + "," + borderW + "," + radius
                    + "," + (shadow ? "1" : "0") + "," + (blur ? "1" : "0");
        }
    }

    @Nullable
    public static BoxStyle boxStyle(ScreenElement e) {
        String v = tagValue(e, "bx");
        if (v == null || v.isEmpty()) return null;
        String[] p = v.split(",", -1);
        if (p.length < 8) return null;
        return new BoxStyle(
                parseHex(p[0], 0),
                parseHex(p[1], 0),
                parseHex(p[2], 0),
                "1".equals(p[3]),
                parseIntSafe(p[4], 1),
                parseIntSafe(p[5], 0),
                "1".equals(p[6]),
                "1".equals(p[7])
        );
    }

    private static int parseHex(String s, int def) {
        if (s == null || s.isEmpty() || "0".equals(s)) return 0;
        try {
            return (int) Long.parseLong(s, 16);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int parseIntSafe(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static String entityAnim(ScreenElement e) {
        String v = tagValue(e, "pa");
        return v == null ? "" : v;
    }

    public static ScreenElement withEntityAnim(ScreenElement e, @Nullable String anim) {
        String clean = anim == null ? "" : anim.strip().replace(';', ' ');
        if ("none".equalsIgnoreCase(clean) || "stop".equalsIgnoreCase(clean) || "off".equalsIgnoreCase(clean)) {
            clean = "";
        }
        return withExtraTag(e, "pa", clean);
    }

    public static boolean barSmooth(ScreenElement e) {
        return "1".equals(tagValue(e, "bsm"));
    }

    public static boolean barTrail(ScreenElement e) {
        return "1".equals(tagValue(e, "btr"));
    }

    public static String barStyle(ScreenElement e) {
        String v = tagValue(e, "bst=");
        return v == null ? "" : v;
    }

    public static int barSegments(ScreenElement e) {
        String v = tagValue(e, "bseg=");
        if (v == null || v.isEmpty()) return 10;
        return Math.max(2, Math.min(32, parseIntSafe(v, 10)));
    }

    public static int barThickness(ScreenElement e) {
        String v = tagValue(e, "bth=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(64, parseIntSafe(v, 0)));
    }

    public static int barColor2(ScreenElement e) {
        return parseHex(tagValue(e, "bc2="), 0);
    }

    public static int barBorder(ScreenElement e) {
        return parseHex(tagValue(e, "bbrd="), 0);
    }

    public static int barBorderWidth(ScreenElement e) {
        String v = tagValue(e, "bbw=");
        if (v == null || v.isEmpty()) return 1;
        return Math.max(0, Math.min(8, parseIntSafe(v, 1)));
    }

    public static int barRadius(ScreenElement e) {
        String v = tagValue(e, "brad=");
        if (v == null || v.isEmpty()) return -1;
        return Math.max(0, Math.min(32, parseIntSafe(v, -1)));
    }

    public static int barTrailColor(ScreenElement e) {
        return parseHex(tagValue(e, "btrc="), 0);
    }

    public static boolean barShimmer(ScreenElement e) {
        return "1".equals(tagValue(e, "bsh="));
    }

    public static boolean barStripes(ScreenElement e) {
        return "1".equals(tagValue(e, "bstr="));
    }

    public static boolean barPulseLow(ScreenElement e) {
        return "1".equals(tagValue(e, "bpl="));
    }

    public static boolean barGlow(ScreenElement e) {
        return "1".equals(tagValue(e, "bgl="));
    }

    public static String sliderStyle(ScreenElement e) {
        String v = tagValue(e, "sst=");
        return v == null ? "" : v;
    }

    public static boolean sliderShowValue(ScreenElement e) {
        return !"0".equals(tagValue(e, "shv="));
    }

    public static String toggleStyle(ScreenElement e) {
        String v = tagValue(e, "tst=");
        return v == null ? "" : v;
    }

    public static String inputStyle(ScreenElement e) {
        String v = tagValue(e, "ist=");
        return v == null ? "" : v;
    }

    public static String buttonStyle(ScreenElement e) {
        String v = tagValue(e, "btnst=");
        return v == null ? "" : v;
    }

    public static int knobColor(ScreenElement e) {
        return parseHex(tagValue(e, "skc="), 0);
    }

    public static int trackColor(ScreenElement e) {
        return parseHex(tagValue(e, "stc="), 0);
    }

    public static int focusColor(ScreenElement e) {
        return parseHex(tagValue(e, "ifc="), 0);
    }

    public static boolean isAutofocus(ScreenElement e) {
        return "1".equals(tagValue(e, "af="));
    }

    public static String normalizeBarStyle(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_')) {
            case "rect", "default", "flat", "normal", "box" -> "";
            case "pill", "capsule", "rounded" -> "pill";
            case "segmented", "segments", "blocks", "cells", "rpg" -> "segmented";
            case "chevron", "skew", "slant", "angled", "scifi", "sci_fi" -> "chevron";
            case "ring", "donut", "circle_ring" -> "ring";
            case "radial", "pie", "circle", "cooldown" -> "radial";
            case "arc", "gauge", "semi", "semicircle", "speedometer" -> "arc";
            case "framed", "bevel", "classic", "border" -> "framed";
            default -> "";
        };
    }

    public static String normalizeSliderStyle(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_')) {
            case "default", "card", "rect", "normal" -> "";
            case "pill", "capsule", "modern" -> "pill";
            case "thin", "line", "minimal", "slim" -> "thin";
            case "neon", "glow", "cyber" -> "neon";
            case "ticked", "ticks", "stepped", "notch" -> "ticked";
            default -> "";
        };
    }

    public static String normalizeToggleStyle(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_')) {
            case "switch", "default", "ios", "normal" -> "";
            case "checkbox", "check", "box", "square" -> "checkbox";
            case "pill", "button", "chip" -> "pill";
            case "led", "dot", "lamp", "status" -> "led";
            default -> "";
        };
    }

    public static String normalizeInputStyle(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_')) {
            case "default", "box", "normal" -> "";
            case "underline", "line", "bottom" -> "underline";
            case "pill", "capsule", "search" -> "pill";
            case "flat", "minimal", "clean" -> "flat";
            default -> "";
        };
    }

    public static String normalizeButtonStyle(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.replace("\"", "").strip().toLowerCase(java.util.Locale.ROOT).replace('-', '_')) {
            case "default", "solid", "normal" -> "";
            case "outline", "bordered", "wire" -> "outline";
            case "ghost", "transparent", "flat", "text" -> "ghost";
            case "neon", "glow", "cyber" -> "neon";
            case "pill", "capsule" -> "pill";
            default -> "";
        };
    }

    public static int textMarqueeSpeed(ScreenElement e) {
        String v = tagValue(e, "mq");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(400, parseIntSafe(v, 0)));
    }

    public static int tweenMs(ScreenElement e) {
        String v = tagValue(e, "tw");
        if (v == null) return 0;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static float elementScale(ScreenElement e) {
        if (e instanceof EntityElement ent) {
            return ent.scale();
        }
        String v = tagValue(e, "sc");
        if (v == null) return 1f;
        try {
            return Math.max(0.1f, Math.min(10f, Float.parseFloat(v)));
        } catch (NumberFormatException ignored) {
            return 1f;
        }
    }

    public static float elementHoverScale(ScreenElement e) {
        String v = tagValue(e, "hs");
        if (v == null) return 1f;
        try {
            return Math.max(0.1f, Math.min(10f, Float.parseFloat(v)));
        } catch (NumberFormatException ignored) {
            return 1f;
        }
    }

    public static float elementRotation(ScreenElement e) {
        if (e instanceof EntityElement ent) {
            return ent.yaw();
        }
        String v = tagValue(e, "rt");
        if (v == null) return 0f;
        try {
            return Float.parseFloat(v);
        } catch (NumberFormatException ignored) {
            return 0f;
        }
    }

    /** Количество кадров спрайтшита (>1 означает анимацию на клиенте). */
    public static int spriteFrames(ScreenElement e) {
        String v = tagValue(e, "fr");
        if (v == null) return 1;
        int x = v.indexOf('x');
        try {
            return Math.max(1, Integer.parseInt(x > 0 ? v.substring(0, x) : v));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    public static int spriteFps(ScreenElement e) {
        String v = tagValue(e, "fr");
        if (v == null) return 8;
        int x = v.indexOf('x');
        if (x < 0) return 8;
        try {
            return Math.max(1, Math.min(60, Integer.parseInt(v.substring(x + 1))));
        } catch (NumberFormatException ignored) {
            return 8;
        }
    }

    /** Элемент следует за курсором мыши на экране (follow cursor). */
    public static boolean followsCursor(ScreenElement e) {
        return "1".equals(tagValue(e, "fc"));
    }

    /** Радиус круга, который рисуется вокруг элемента при наведении (hover_circle N). 0 = выключен. */
    public static int hoverCircleRadius(ScreenElement e) {
        String v = tagValue(e, "hc");
        if (v == null) return 0;
        int sep = v.indexOf('x');
        try {
            return Math.max(0, Integer.parseInt(sep >= 0 ? v.substring(0, sep) : v));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /** Цвет круга при наведении (RGB, по умолчанию #38BDF8). */
    public static int hoverCircleColor(ScreenElement e) {
        String v = tagValue(e, "hc");
        if (v == null) return 0x38BDF8;
        int sep = v.indexOf('x');
        if (sep < 0 || sep + 1 >= v.length()) return 0x38BDF8;
        try {
            return (int) Long.parseLong(v.substring(sep + 1), 16) & 0x00FFFFFF;
        } catch (NumberFormatException ignored) {
            return 0x38BDF8;
        }
    }

    /** Дописывает теги звука при наведении (hsnd=) и действия при наведении (hact=) в строку extraTags. */
    public static String appendHoverTags(@Nullable String baseExtra,
                                         @Nullable String hoverSound, float hoverVol, float hoverPitch,
                                         @Nullable String hoverAction) {
        String res = baseExtra == null ? "" : baseExtra;
        if (hoverSound != null && !hoverSound.isBlank()) {
            String cleanSnd = hoverSound.strip().replace(';', '_').replace('@', '_');
            String spec = cleanSnd + "@"
                    + String.format(java.util.Locale.ROOT, "%.2f", Math.max(0.01f, Math.min(4f, hoverVol))) + "@"
                    + String.format(java.util.Locale.ROOT, "%.2f", Math.max(0.1f, Math.min(3f, hoverPitch)));
            res = upsertTag(res, "hsnd=", spec);
        }
        if (hoverAction != null && !hoverAction.isBlank()) {
            String escaped = hoverAction.strip().replace(';', '\u0003');
            res = upsertTag(res, "hact=", escaped);
        }
        return res;
    }

    private static String extraTagsOfPacked(@Nullable String packed) {
        if (packed == null || packed.isEmpty() || packed.charAt(0) != MARK) {
            return "";
        }
        int end = packed.indexOf(MARK, 1);
        if (end < 0) {
            return "";
        }
        String[] parts = packed.substring(1, end).split(String.valueOf(SEP), -1);
        return parts.length > 5 ? parts[5] : "";
    }

    @Nullable
    private static String tagValueInExtra(String extra, String prefix) {
        if (extra == null || extra.isEmpty()) return null;
        for (String tok : extra.split(";")) {
            if (tok.startsWith(prefix)) {
                return tok.substring(prefix.length());
            }
        }
        return null;
    }

    public static String hoverSoundOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "hsnd=");
        if (v == null || v.isEmpty()) return "";
        int at = v.indexOf('@');
        return at >= 0 ? v.substring(0, at) : v;
    }

    public static float hoverVolumeOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "hsnd=");
        if (v == null || v.isEmpty()) return 0.45f;
        String[] parts = v.split("@");
        if (parts.length < 2) return 0.45f;
        try {
            return Math.max(0.01f, Math.min(4f, Float.parseFloat(parts[1])));
        } catch (NumberFormatException ignored) {
            return 0.45f;
        }
    }

    public static float hoverPitchOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "hsnd=");
        if (v == null || v.isEmpty()) return 1.0f;
        String[] parts = v.split("@");
        if (parts.length < 3) return 1.0f;
        try {
            return Math.max(0.1f, Math.min(3f, Float.parseFloat(parts[2])));
        } catch (NumberFormatException ignored) {
            return 1.0f;
        }
    }

    public static String hoverActionOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "hact=");
        if (v == null || v.isEmpty()) return "";
        return v.replace('\u0003', ';');
    }

    public static String appendDynamicBarTag(@Nullable String baseExtra, @Nullable String rawBarExpr) {
        String res = baseExtra == null ? "" : baseExtra;
        if (rawBarExpr != null && !rawBarExpr.isBlank() && (rawBarExpr.contains("%") || rawBarExpr.contains("{"))) {
            res = upsertTag(res, "dbar=", rawBarExpr.strip().replace(';', '_'));
        }
        return res;
    }

    public static String dynamicBarExprOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "dbar=");
        return v == null ? "" : v;
    }

    public static String fontNameOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "fnt=");
        return v == null ? "" : v;
    }

    public static int fontSizeOfPacked(@Nullable String packed) {
        String v = tagValueInExtra(extraTagsOfPacked(packed), "fsz=");
        if (v == null || v.isEmpty()) return 0;
        return Math.max(0, Math.min(72, parseIntSafe(v, 0)));
    }

    public static String hoverSound(ScreenElement e) {
        String v = tagValue(e, "hsnd=");
        if (v == null || v.isEmpty()) return "";
        int at = v.indexOf('@');
        return at >= 0 ? v.substring(0, at) : v;
    }

    public static float hoverVolume(ScreenElement e) {
        String v = tagValue(e, "hsnd=");
        if (v == null || v.isEmpty()) return 0.45f;
        String[] parts = v.split("@");
        if (parts.length < 2) return 0.45f;
        try {
            return Math.max(0.01f, Math.min(4f, Float.parseFloat(parts[1])));
        } catch (NumberFormatException ignored) {
            return 0.45f;
        }
    }

    public static float hoverPitch(ScreenElement e) {
        String v = tagValue(e, "hsnd=");
        if (v == null || v.isEmpty()) return 1.0f;
        String[] parts = v.split("@");
        if (parts.length < 3) return 1.0f;
        try {
            return Math.max(0.1f, Math.min(3f, Float.parseFloat(parts[2])));
        } catch (NumberFormatException ignored) {
            return 1.0f;
        }
    }

    public static String hoverAction(ScreenElement e) {
        String v = tagValue(e, "hact=");
        if (v == null || v.isEmpty()) return "";
        return v.replace('\u0003', ';');
    }

    public static ScreenElement withHoverCircle(ScreenElement e, int radius, int rgb) {
        if (radius <= 0) {
            return withExtraTag(e, "hc", "");
        }
        String val = radius + "x" + Integer.toHexString(rgb & 0x00FFFFFF);
        return withExtraTag(e, "hc", val);
    }

    public static ScreenElement withExtraTag(ScreenElement e, String prefix, String val) {
        String nextExtra = upsertTag(extraTagsOf(e), prefix, val);
        if (e instanceof BarElement bar) {
            String nextId = packBarId(bar.id(), isBarHidden(bar.id()), unpackBarTooltip(bar.id()), nextExtra);
            return new BarElement(bar.layout(), nextId, bar.value(), bar.max(), bar.direction(),
                    bar.backgroundColor(), bar.fillTexture(), bar.backgroundTexture(), bar.textureWidth(), bar.textureHeight(), bar.text(), bar.shadow());
        }
        if (e instanceof ListElement list) {
            ScreenMeta m = unpack(list.header());
            String nextHdr = pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(), m.tooltip(), nextExtra, m.rawAction());
            return list.withHeader(nextHdr);
        }
        if (e instanceof VariableListElement v) {
            ScreenMeta m = unpack(v.header());
            String nextHdr = pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(), m.tooltip(), nextExtra, m.rawAction());
            return v.withHeader(nextHdr);
        }
        String packed = elementPackedAction(e);
        if (packed == null) {
            return e;
        }
        ScreenMeta m = unpack(packed);
        String nextPacked = pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(), m.tooltip(), nextExtra, m.rawAction());
        if (e instanceof ButtonElement b) return new ButtonElement(b.layout(), b.label(), nextPacked);
        if (e instanceof TextElement t) return new TextElement(t.layout(), t.text(), t.shadow(), nextPacked);
        if (e instanceof ImageElement i) return new ImageElement(i.layout(), i.texture(), i.textureWidth(), i.textureHeight(), nextPacked);
        if (e instanceof SlotElement s) return new SlotElement(s.layout(), s.content(), s.value(), s.count(), s.frame(), nextPacked);
        if (e instanceof InputElement in) return new InputElement(in.layout(), in.value(), in.placeholder(), in.maxLength(), nextPacked);
        if (e instanceof SliderElement sl) return new SliderElement(sl.layout(), sl.label(), sl.min(), sl.max(), sl.value(), sl.step(), nextPacked);
        if (e instanceof ToggleElement tg) return new ToggleElement(tg.layout(), tg.label(), tg.value(), nextPacked);
        if (e instanceof EntityElement ent) return ent.withAction(nextPacked);
        if (e instanceof CameraElement cam) return cam.withAction(nextPacked);
        return e;
    }

    public static ScreenElement withTween(ScreenElement e, int durationMs) {
        if (durationMs <= 0) {
            return e;
        }
        return withExtraTag(e, "tw", Integer.toString(durationMs));
    }

    public static ScreenElement withScale(ScreenElement e, float scale) {
        if (e instanceof EntityElement ent) {
            return ent.withScaleVal(scale);
        }
        return withExtraTag(e, "sc", String.format(java.util.Locale.ROOT, "%.3f", Math.max(0.1f, Math.min(10f, scale))));
    }

    public static ScreenElement withRotation(ScreenElement e, float degrees) {
        if (e instanceof EntityElement ent) {
            return ent.withYawVal(degrees);
        }
        return withExtraTag(e, "rt", String.format(java.util.Locale.ROOT, "%.2f", degrees));
    }

    public static boolean hasListScrollbar(ListElement list) {
        return !"noslider".equals(unpack(list.header()).hotkey());
    }

    public static String packBarId(String id, boolean hidden) {
        return packBarId(id, hidden, "", "");
    }

    public static String packBarId(String id, boolean hidden, @Nullable String tooltip) {
        return packBarId(id, hidden, tooltip, "");
    }

    public static String packBarId(String id, boolean hidden, @Nullable String tooltip, @Nullable String extraTags) {
        String clean = unpackBarId(id);
        String tip = tooltip == null ? "" : tooltip.replace(MARK, ' ').replace(SEP, ' ');
        String extra = extraTags == null ? "" : extraTags.replace(MARK, ' ').replace(SEP, ' ').strip();
        if (!hidden && tip.isEmpty() && extra.isEmpty()) {
            return clean;
        }
        if (extra.isEmpty()) {
            return MARK + (hidden ? "H" : "V") + SEP + tip + MARK + clean;
        }
        return MARK + (hidden ? "H" : "V") + SEP + tip + SEP + extra + MARK + clean;
    }

    public static String unpackBarId(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        if (raw.startsWith(MARK + "H" + MARK)) {
            return raw.substring(3);
        }
        if (!raw.isEmpty() && raw.charAt(0) == MARK) {
            int end = raw.indexOf(MARK, 1);
            if (end >= 0) {
                return raw.substring(end + 1);
            }
        }
        return raw;
    }

    public static boolean isBarHidden(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        if (raw.startsWith(MARK + "H" + MARK)) {
            return true;
        }
        return raw.startsWith(MARK + "H" + SEP);
    }

    public static String unpackBarTooltip(@Nullable String raw) {
        if (raw == null || raw.isEmpty() || raw.charAt(0) != MARK) {
            return "";
        }
        int end = raw.indexOf(MARK, 1);
        if (end < 0) {
            return "";
        }
        String[] parts = raw.substring(1, end).split(String.valueOf(SEP), -1);
        return parts.length > 1 ? parts[1] : "";
    }

    public static String unpackBarExtraTags(@Nullable String raw) {
        if (raw == null || raw.isEmpty() || raw.charAt(0) != MARK) {
            return "";
        }
        int end = raw.indexOf(MARK, 1);
        if (end < 0) {
            return "";
        }
        String[] parts = raw.substring(1, end).split(String.valueOf(SEP), -1);
        return parts.length > 2 ? parts[2] : "";
    }

    /** true, если строка упакована через {@link #packBarId} (1..3 поля: H|V, tooltip, extraTags), а не через 5..6-польный {@link #pack}. */
    public static boolean isBarPacked(@Nullable String raw) {
        if (raw == null || raw.length() < 3 || raw.charAt(0) != MARK) {
            return false;
        }
        int end = raw.indexOf(MARK, 1);
        if (end < 0) {
            return false;
        }
        String[] parts = raw.substring(1, end).split(String.valueOf(SEP), -1);
        return parts.length >= 1 && parts.length <= 3 && ("V".equals(parts[0]) || "H".equals(parts[0]));
    }

    private static String repackAction(String packed, @Nullable Boolean newHidden) {
        ScreenMeta m = unpack(packed);
        String extra = "";
        if (packed != null && !packed.isEmpty() && packed.charAt(0) == MARK) {
            int end = packed.indexOf(MARK, 1);
            if (end > 0) {
                String[] parts = packed.substring(1, end).split(String.valueOf(SEP), -1);
                if (parts.length > 5) {
                    extra = parts[5];
                }
            }
        }
        return pack(m.id(), m.keepOpen(), m.hotkey(), newHidden != null ? newHidden : m.hidden(), m.tooltip(), extra, m.rawAction());
    }

    public static ScreenElement withHidden(ScreenElement e, boolean hidden) {
        if (e instanceof ButtonElement b) return new ButtonElement(b.layout(), b.label(), repackAction(b.action(), hidden));
        if (e instanceof TextElement t) return new TextElement(t.layout(), t.text(), t.shadow(), repackAction(t.action(), hidden));
        if (e instanceof ImageElement i) return new ImageElement(i.layout(), i.texture(), i.textureWidth(), i.textureHeight(), repackAction(i.action(), hidden));
        if (e instanceof SlotElement s) return new SlotElement(s.layout(), s.content(), s.value(), s.count(), s.frame(), repackAction(s.action(), hidden));
        if (e instanceof BarElement bar) {
            return new BarElement(bar.layout(), packBarId(bar.id(), hidden, unpackBarTooltip(bar.id()), extraTagsOf(bar)), bar.value(), bar.max(), bar.direction(),
                    bar.backgroundColor(), bar.fillTexture(), bar.backgroundTexture(), bar.textureWidth(), bar.textureHeight(), bar.text(), bar.shadow());
        }
        if (e instanceof ListElement list) {
            return list.withHeader(repackAction(list.header(), hidden));
        }
        if (e instanceof VariableListElement v) {
            return v.withHeader(repackAction(v.header(), hidden));
        }
        if (e instanceof InputElement in) return new InputElement(in.layout(), in.value(), in.placeholder(), in.maxLength(), repackAction(in.action(), hidden));
        if (e instanceof SliderElement sl) return new SliderElement(sl.layout(), sl.label(), sl.min(), sl.max(), sl.value(), sl.step(), repackAction(sl.action(), hidden));
        if (e instanceof ToggleElement tg) return new ToggleElement(tg.layout(), tg.label(), tg.value(), repackAction(tg.action(), hidden));
        if (e instanceof EntityElement ent) return ent.withAction(repackAction(ent.action(), hidden));
        if (e instanceof CameraElement cam) return cam.withAction(repackAction(cam.action(), hidden));
        return e;
    }

    public static ScreenElement withPosition(ScreenElement e, int x, int y) {
        Layout old = e.layout();
        Layout next = new Layout(x, y, old.width(), old.height(), old.anchor(), old.color(), old.layer());
        return withLayout(e, next);
    }

    public static ScreenElement withSize(ScreenElement e, int w, int h) {
        Layout old = e.layout();
        Layout next = new Layout(old.x(), old.y(), Math.max(1, w), Math.max(1, h), old.anchor(), old.color(), old.layer());
        return withLayout(e, next);
    }

    public static ScreenElement withColor(ScreenElement e, int color) {
        Layout old = e.layout();
        Layout next = new Layout(old.x(), old.y(), old.width(), old.height(), old.anchor(), color, old.layer());
        return withLayout(e, next);
    }

    public static ScreenElement withLayout(ScreenElement e, Layout next) {
        if (e instanceof ButtonElement b) return new ButtonElement(next, b.label(), b.action());
        if (e instanceof TextElement t) return new TextElement(next, t.text(), t.shadow(), t.action());
        if (e instanceof ImageElement i) return new ImageElement(next, i.texture(), i.textureWidth(), i.textureHeight(), i.action());
        if (e instanceof SlotElement s) return new SlotElement(next, s.content(), s.value(), s.count(), s.frame(), s.action());
        if (e instanceof BarElement bar) {
            return new BarElement(next, bar.id(), bar.value(), bar.max(), bar.direction(),
                    bar.backgroundColor(), bar.fillTexture(), bar.backgroundTexture(), bar.textureWidth(), bar.textureHeight(), bar.text(), bar.shadow());
        }
        if (e instanceof ListElement list) {
            return list.withLayout(next);
        }
        if (e instanceof VariableListElement v) {
            return v.withLayout(next);
        }
        if (e instanceof InputElement in) return new InputElement(next, in.value(), in.placeholder(), in.maxLength(), in.action());
        if (e instanceof SliderElement sl) return new SliderElement(next, sl.label(), sl.min(), sl.max(), sl.value(), sl.step(), sl.action());
        if (e instanceof ToggleElement tg) return new ToggleElement(next, tg.label(), tg.value(), tg.action());
        if (e instanceof EntityElement ent) return ent.withLayout(next);
        if (e instanceof CameraElement cam) return cam.withLayout(next);
        return e;
    }

    public static ScreenElement withText(ScreenElement e, String text) {
        if (e instanceof TextElement t) return t.withText(text);
        if (e instanceof ButtonElement b) return new ButtonElement(b.layout(), text, b.action());
        if (e instanceof BarElement bar) return bar.withText(text);
        if (e instanceof SlotElement s && s.content() == SlotElement.Content.TEXT) return s.withValue(text);
        if (e instanceof InputElement in) return in.withValue(text);
        if (e instanceof SliderElement sl) return new SliderElement(sl.layout(), text, sl.min(), sl.max(), sl.value(), sl.step(), sl.action());
        if (e instanceof ToggleElement tg) return new ToggleElement(tg.layout(), text, tg.value(), tg.action());
        if (e instanceof ListElement list) {
            ScreenMeta m = unpack(list.header());
            return list.withHeader(pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(), m.tooltip(), extraTagsOf(list), text));
        }
        if (e instanceof VariableListElement v) {
            ScreenMeta m = unpack(v.header());
            return v.withHeader(pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(), m.tooltip(), extraTagsOf(v), text));
        }
        if (e instanceof EntityElement ent) {
            return ent.withTarget(text, ent.playerMode());
        }
        if (e instanceof CameraElement cam) {
            return cam.withLabel(text);
        }
        return e;
    }

    public static ScreenElement withControlValue(ScreenElement e, Object rawVal) {
        if (e instanceof InputElement in) {
            return in.withValue(rawVal == null ? "" : com.scriptcraft.script.runtime.Expression.toText(rawVal));
        }
        if (e instanceof SliderElement sl) {
            Double n = com.scriptcraft.script.runtime.Expression.toNumber(rawVal);
            return n != null ? sl.withValue(n) : sl;
        }
        if (e instanceof ToggleElement tg) {
            boolean b = rawVal instanceof Boolean bl ? bl : "true".equalsIgnoreCase(String.valueOf(rawVal).strip());
            return tg.withValue(b);
        }
        if (e instanceof BarElement bar) {
            return bar.withValues(com.scriptcraft.script.runtime.Expression.toText(rawVal), null);
        }
        return e;
    }

    public static ScreenElement withTexture(ScreenElement e, String texture) {
        if (e instanceof ImageElement i) return new ImageElement(i.layout(), texture, i.textureWidth(), i.textureHeight(), i.action());
        if (e instanceof SlotElement s && s.content() == SlotElement.Content.IMAGE) return s.withValue(texture);
        if (e instanceof EntityElement ent) return ent.withSkin(texture);
        return e;
    }

    public static ScreenElement withSlotItem(ScreenElement e, String item, int count) {
        if (e instanceof SlotElement s) {
            return new SlotElement(s.layout(), SlotElement.Content.ITEM, item, Math.max(1, count), s.frame(), s.action());
        }
        if (e instanceof EntityElement ent) {
            return ent.withEquipmentSlot("mainhand", item);
        }
        return e;
    }

    public static ScreenElement withBorderColor(ScreenElement e, int borderArgb) {
        if (e instanceof ImageElement img && img.texture() != null && img.texture().startsWith("box:")) {
            String[] parts = img.texture().substring(4).split(":", -1);
            String grad = parts.length > 0 ? parts[0] : "0";
            String dir = parts.length > 2 ? parts[2] : "v";
            String bw = parts.length > 3 ? parts[3] : "1";
            String rad = parts.length > 4 ? parts[4] : "0";
            String sh = parts.length > 5 ? parts[5] : "0";
            String bl = parts.length > 6 ? parts[6] : "0";
            String nextSpec = "box:" + grad + ":" + (borderArgb == 0 ? "0" : Integer.toHexString(borderArgb))
                    + ":" + dir + ":" + bw + ":" + rad + ":" + sh + ":" + bl;
            return new ImageElement(img.layout(), nextSpec, img.textureWidth(), img.textureHeight(), img.action());
        }
        BoxStyle bs = boxStyle(e);
        if (bs != null) {
            BoxStyle nextBs = new BoxStyle(bs.bg(), bs.grad(), borderArgb, bs.horiz(),
                    Math.max(1, bs.borderW()), bs.radius(), bs.shadow(), bs.blur());
            return withExtraTag(e, "bx", nextBs.toExtraTag());
        }
        return withColor(e, borderArgb);
    }
}
