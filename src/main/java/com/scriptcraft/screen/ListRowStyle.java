package com.scriptcraft.screen;

import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Индивидуальный визуал строки списка ({@link ListElement.Row}), боксов её колонок (Лево / Центр / Право)
 * и произвольных вложенных суб-элементов ({@link RowWidget}: боксы, текст, картинки, предметы,
 * вращающиеся 3D-игроки и мобы, прогресс-бары), упакованный в {@code extraTags} внутри {@code row.action()}.
 */
public record ListRowStyle(
        String midText,
        int rowGrad,
        int rowBorder,
        int rowRadius,
        int rowAccent,
        int rowHoverColor,
        String textAnim,
        float textSpeed,
        boolean textLoop,
        CellBox leftBox,
        CellBox midBox,
        CellBox rightBox,
        List<RowWidget> widgets
) {
    public static final int DEFAULT_BOX_BG = 0x551E293B;
    public static final int DEFAULT_BOX_BORDER = 0x9938BDF8;

    public static final CellBox EMPTY_CELL = new CellBox(false, 0, 0, 3, 4, 0, "");
    public static final ListRowStyle EMPTY = new ListRowStyle(
            "", 0, 0, -1, 0, 0, "", 0f, false, EMPTY_CELL, EMPTY_CELL, EMPTY_CELL, List.of());

    public ListRowStyle(String midText, int rowGrad, int rowBorder, int rowRadius, int rowAccent, int rowHoverColor,
                        String textAnim, float textSpeed, boolean textLoop,
                        CellBox leftBox, CellBox midBox, CellBox rightBox) {
        this(midText, rowGrad, rowBorder, rowRadius, rowAccent, rowHoverColor,
                textAnim, textSpeed, textLoop, leftBox, midBox, rightBox, List.of());
    }

    public ListRowStyle {
        widgets = widgets == null ? List.of() : List.copyOf(widgets);
    }

    /** Произвольный вложенный виджет внутри строки списка (координаты относительно верхнего левого угла строки). */
    public record RowWidget(
            String kind,      // box | text | image | item | player | entity | bar
            int x,
            int y,
            int w,
            int h,
            String value,     // текст / текстура / предмет / ник или скин / entity id / "val/max"
            int color,        // цвет заливки / текста / тинта / бара
            int border,       // цвет рамки (box) или фона (bar)
            int radius,       // скругление (box / bar)
            float scale,      // масштаб (text / player / entity / item)
            float spinSpeed,  // скорость вращения град/сек (player / entity)
            boolean lookCursor, // следить ли взглядом за курсором (player / entity)
            String textAnim   // опциональная текстовая анимация (text)
    ) {
        public RowWidget {
            kind = normalizeKind(kind);
            value = value == null ? "" : value;
            textAnim = textAnim == null ? "" : textAnim.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        }

        public static String normalizeKind(@Nullable String raw) {
            if (raw == null) return "box";
            return switch (raw.strip().toLowerCase(Locale.ROOT)) {
                case "box", "rect", "panel" -> "box";
                case "text", "label" -> "text";
                case "image", "img", "icon", "texture" -> "image";
                case "item", "slot" -> "item";
                case "player", "skin" -> "player";
                case "entity", "mob", "model" -> "entity";
                case "bar", "progress" -> "bar";
                default -> "box";
            };
        }

        public String encode() {
            String valB64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(value.getBytes(StandardCharsets.UTF_8));
            String ta = textAnim.replace(';', '_').replace(',', '_').replace('|', '_');
            return kind
                    + "," + x + "," + y + "," + w + "," + h
                    + "," + valB64
                    + "," + Integer.toHexString(color)
                    + "," + Integer.toHexString(border)
                    + "," + Math.max(0, Math.min(24, radius))
                    + "," + String.format(Locale.ROOT, "%.2f", scale <= 0f ? 1f : scale)
                    + "," + String.format(Locale.ROOT, "%.1f", spinSpeed)
                    + "," + (lookCursor ? "1" : "0")
                    + "," + ta;
        }

        @Nullable
        public static RowWidget decode(@Nullable String raw) {
            if (raw == null || raw.isEmpty()) return null;
            String[] p = raw.split(",", -1);
            if (p.length < 6) return null;
            String kind = normalizeKind(p[0]);
            int x = parseInt(p[1], 0);
            int y = parseInt(p[2], 0);
            int w = parseInt(p[3], 20);
            int h = parseInt(p[4], 16);
            String val = "";
            if (!p[5].isEmpty()) {
                try {
                    val = new String(Base64.getUrlDecoder().decode(p[5]), StandardCharsets.UTF_8);
                } catch (IllegalArgumentException ignored) {
                    val = p[5];
                }
            }
            int col = p.length > 6 ? parseHex(p[6], 0) : 0;
            int brd = p.length > 7 ? parseHex(p[7], 0) : 0;
            int rad = p.length > 8 ? parseInt(p[8], 0) : 0;
            float sc = p.length > 9 ? parseFloat(p[9], 1f) : 1f;
            float spin = p.length > 10 ? parseFloat(p[10], 0f) : 0f;
            boolean look = p.length > 11 && "1".equals(p[11]);
            String ta = p.length > 12 ? p[12].strip() : "";
            return new RowWidget(kind, x, y, w, h, val, col, brd, rad, sc <= 0f ? 1f : sc, spin, look, ta);
        }

        public RowWidget withValue(String nextVal) {
            return new RowWidget(kind, x, y, w, h, nextVal, color, border, radius, scale, spinSpeed, lookCursor, textAnim);
        }
    }

    public record CellBox(
            boolean enabled,
            int bg,
            int border,
            int radius,
            int padX,
            int textColor,
            String textAnim
    ) {
        public boolean isEmpty() {
            return !enabled && bg == 0 && border == 0 && textColor == 0
                    && (textAnim == null || textAnim.isEmpty());
        }

        public int effectiveBg() {
            return bg != 0 ? bg : DEFAULT_BOX_BG;
        }

        public int effectiveBorder() {
            if (border == -1) return 0; // явно отключённая рамка
            return border != 0 ? border : DEFAULT_BOX_BORDER;
        }

        public int effectiveRadius() {
            return Math.max(0, Math.min(16, radius));
        }

        public int effectivePadX() {
            return Math.max(1, Math.min(16, padX <= 0 ? 4 : padX));
        }

        public String encode() {
            if (isEmpty()) return "";
            String ta = textAnim == null ? "" : textAnim.strip().replace(';', '_').replace(',', '_');
            return (enabled ? "1" : "0")
                    + "," + Integer.toHexString(bg)
                    + "," + Integer.toHexString(border)
                    + "," + effectiveRadius()
                    + "," + effectivePadX()
                    + "," + Integer.toHexString(textColor)
                    + "," + ta;
        }

        public static CellBox decode(@Nullable String raw) {
            if (raw == null || raw.isEmpty()) return EMPTY_CELL;
            String[] p = raw.split(",", -1);
            boolean en = p.length > 0 && "1".equals(p[0]);
            int bg = p.length > 1 ? parseHex(p[1], 0) : 0;
            int brd = p.length > 2 ? parseHex(p[2], 0) : 0;
            int rad = p.length > 3 ? parseInt(p[3], 3) : 3;
            int pad = p.length > 4 ? parseInt(p[4], 4) : 4;
            int tCol = p.length > 5 ? parseHex(p[5], 0) : 0;
            String ta = p.length > 6 ? p[6].strip() : "";
            return new CellBox(en, bg, brd, Math.max(0, Math.min(16, rad)),
                    Math.max(1, Math.min(16, pad)), tCol, ta);
        }
    }

    public boolean isEmpty() {
        return (midText == null || midText.isEmpty())
                && rowGrad == 0 && rowBorder == 0 && rowRadius < 0
                && rowAccent == 0 && rowHoverColor == 0
                && (textAnim == null || textAnim.isEmpty())
                && textSpeed <= 0f && !textLoop
                && leftBox.isEmpty() && midBox.isEmpty() && rightBox.isEmpty()
                && widgets.isEmpty();
    }

    public static String encodeWidgets(List<RowWidget> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (RowWidget w : list) {
            if (w == null) continue;
            if (!sb.isEmpty()) sb.append('|');
            sb.append(w.encode());
        }
        return sb.toString();
    }

    public static List<RowWidget> decodeWidgets(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        List<RowWidget> out = new ArrayList<>();
        for (String part : raw.split("\\|")) {
            RowWidget w = RowWidget.decode(part);
            if (w != null) out.add(w);
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    /** Дописывает все непустые теги стиля в {@code StringBuilder extraTags} строки. */
    public void appendTags(StringBuilder sb) {
        if (midText != null && !midText.isEmpty()) {
            appendTag(sb, "rm=", encodeMid(midText));
        }
        if (rowGrad != 0) appendTag(sb, "rg=", Integer.toHexString(rowGrad));
        if (rowBorder != 0) appendTag(sb, "rb=", Integer.toHexString(rowBorder));
        if (rowRadius >= 0) appendTag(sb, "rd=", Integer.toString(Math.min(16, rowRadius)));
        if (rowAccent != 0) appendTag(sb, "ra=", Integer.toHexString(rowAccent));
        if (rowHoverColor != 0) appendTag(sb, "rh=", Integer.toHexString(rowHoverColor));
        if (textAnim != null && !textAnim.isEmpty()) {
            appendTag(sb, "rta=", textAnim.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(';', '_'));
        }
        if (textSpeed > 0f && Math.abs(textSpeed - 1.0f) >= 0.01f) {
            appendTag(sb, "rtsp=", String.format(Locale.ROOT, "%.2f", Math.max(0.1f, Math.min(5.0f, textSpeed))));
        }
        if (textLoop) appendTag(sb, "rtlp=", "1");
        if (!leftBox.isEmpty()) appendTag(sb, "cl=", leftBox.encode());
        if (!midBox.isEmpty()) appendTag(sb, "cm=", midBox.encode());
        if (!rightBox.isEmpty()) appendTag(sb, "cr=", rightBox.encode());
        if (!widgets.isEmpty()) appendTag(sb, "rw=", encodeWidgets(widgets));
    }

    public static ListRowStyle fromPacked(@Nullable String packedAction) {
        String extra = ScreenMeta.packedExtraTags(packedAction);
        if (extra.isEmpty()) return EMPTY;
        String mid = "";
        int rGrad = 0, rBorder = 0, rRadius = -1, rAccent = 0, rHover = 0;
        String tAnim = "";
        float tSpeed = 0f;
        boolean tLoop = false;
        CellBox lb = EMPTY_CELL, mb = EMPTY_CELL, rb = EMPTY_CELL;
        List<RowWidget> rw = List.of();
        boolean any = false;

        for (String tok : extra.split(";")) {
            if (tok.startsWith("rm=")) { mid = decodeMid(tok.substring(3)); any = true; }
            else if (tok.startsWith("rg=")) { rGrad = parseHex(tok.substring(3), 0); any = true; }
            else if (tok.startsWith("rb=")) { rBorder = parseHex(tok.substring(3), 0); any = true; }
            else if (tok.startsWith("rd=")) { rRadius = Math.max(0, Math.min(16, parseInt(tok.substring(3), -1))); any = true; }
            else if (tok.startsWith("ra=")) { rAccent = parseHex(tok.substring(3), 0); any = true; }
            else if (tok.startsWith("rh=")) { rHover = parseHex(tok.substring(3), 0); any = true; }
            else if (tok.startsWith("rta=")) { tAnim = tok.substring(4).strip(); any = true; }
            else if (tok.startsWith("rtsp=")) { tSpeed = parseFloat(tok.substring(5), 0f); any = true; }
            else if (tok.startsWith("rtlp=")) { tLoop = "1".equals(tok.substring(5)); any = true; }
            else if (tok.startsWith("cl=")) { lb = CellBox.decode(tok.substring(3)); any = true; }
            else if (tok.startsWith("cm=")) { mb = CellBox.decode(tok.substring(3)); any = true; }
            else if (tok.startsWith("cr=")) { rb = CellBox.decode(tok.substring(3)); any = true; }
            else if (tok.startsWith("rw=")) { rw = decodeWidgets(tok.substring(3)); any = true; }
        }
        return any ? new ListRowStyle(mid, rGrad, rBorder, rRadius, rAccent, rHover, tAnim, tSpeed, tLoop, lb, mb, rb, rw) : EMPTY;
    }

    /** Применяет форматтер плейсхолдеров (например %player%, %loop-value%) к midText и значениям вложенных виджетов. */
    public static String formatPacked(@Nullable String packedAction, UnaryOperator<String> formatter) {
        if (packedAction == null || packedAction.isEmpty()) return packedAction;
        String res = packedAction;
        String rawMid = ScreenMeta.tagValueOfPacked(res, "rm=");
        if (rawMid != null && !rawMid.isEmpty()) {
            String decoded = decodeMid(rawMid);
            String formatted = formatter.apply(decoded);
            if (!decoded.equals(formatted)) {
                res = ScreenMeta.upsertPackedTag(res, "rm=", encodeMid(formatted));
            }
        }
        String rawRw = ScreenMeta.tagValueOfPacked(res, "rw=");
        if (rawRw != null && !rawRw.isEmpty()) {
            List<RowWidget> parsed = decodeWidgets(rawRw);
            if (!parsed.isEmpty()) {
                boolean changed = false;
                List<RowWidget> next = new ArrayList<>(parsed.size());
                for (RowWidget w : parsed) {
                    String fv = w.value().isEmpty() ? "" : formatter.apply(w.value());
                    if (!fv.equals(w.value())) {
                        changed = true;
                        next.add(w.withValue(fv));
                    } else {
                        next.add(w);
                    }
                }
                if (changed) {
                    res = ScreenMeta.upsertPackedTag(res, "rw=", encodeWidgets(next));
                }
            }
        }
        return res;
    }

    private static void appendTag(StringBuilder sb, String prefix, String val) {
        if (val == null || val.isEmpty()) return;
        if (!sb.isEmpty()) sb.append(';');
        sb.append(prefix).append(val);
    }

    private static String encodeMid(String s) {
        return s.replace('\u0001', ' ').replace('\u0002', ' ').replace(';', '\u0003');
    }

    private static String decodeMid(String s) {
        return s.replace('\u0003', ';');
    }

    private static int parseHex(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return (int) Long.parseLong(s.strip(), 16);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float parseFloat(String s, float def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return Float.parseFloat(s.strip());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
