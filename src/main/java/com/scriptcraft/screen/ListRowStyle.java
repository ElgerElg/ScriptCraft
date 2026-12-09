package com.scriptcraft.screen;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Индивидуальный визуал строки списка ({@link ListElement.Row}) и боксов её колонок (Лево / Центр / Право),
 * упакованный в {@code extraTags} внутри {@code row.action()} через {@link ScreenMeta}.
 *
 * Поддерживает:
 * - центральную колонку {@code midText} (с плейсхолдерами %player%, %loop-value%, %{var}%);
 * - индивидуальный стиль самой строки: градиент ({@code rowGrad}), рамку ({@code rowBorder}),
 *   скругление ({@code rowRadius}), левую акцентную полосу ({@code rowAccent}), hover-фон ({@code rowHoverColor});
 * - индивидуальную текстовую анимацию строки ({@code textAnim}, {@code textSpeed}, {@code textLoop});
 * - независимые визуальные боксы/бейджи ({@link CellBox}) для левой, центральной и правой колонок!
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
        CellBox rightBox
) {
    public static final int DEFAULT_BOX_BG = 0x551E293B;
    public static final int DEFAULT_BOX_BORDER = 0x9938BDF8;

    public static final CellBox EMPTY_CELL = new CellBox(false, 0, 0, 3, 4, 0, "");
    public static final ListRowStyle EMPTY = new ListRowStyle(
            "", 0, 0, -1, 0, 0, "", 0f, false, EMPTY_CELL, EMPTY_CELL, EMPTY_CELL);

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
                && leftBox.isEmpty() && midBox.isEmpty() && rightBox.isEmpty();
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
        }
        return any ? new ListRowStyle(mid, rGrad, rBorder, rRadius, rAccent, rHover, tAnim, tSpeed, tLoop, lb, mb, rb) : EMPTY;
    }

    /** Применяет форматтер плейсхолдеров (например %player%, %loop-value%) к midText внутри packed action. */
    public static String formatPacked(@Nullable String packedAction, UnaryOperator<String> formatter) {
        if (packedAction == null || packedAction.isEmpty()) return packedAction;
        String rawMid = ScreenMeta.tagValueOfPacked(packedAction, "rm=");
        if (rawMid == null || rawMid.isEmpty()) return packedAction;
        String decoded = decodeMid(rawMid);
        String formatted = formatter.apply(decoded);
        if (decoded.equals(formatted)) return packedAction;
        return ScreenMeta.upsertPackedTag(packedAction, "rm=", encodeMid(formatted));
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
