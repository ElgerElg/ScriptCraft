package com.scriptcraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Единый современный компонент правых контекстных меню (ПКМ) для всей Studio (v1.5.2):
 * <ul>
 *   <li>NanoVG-карточка с градиентом активной темы ({@link StudioTheme}), мягкой тенью и верхним бликом;</li>
 *   <li>плавная анимация появления и наведения (hover-пилюля + цветной левый акцентный индикатор);</li>
 *   <li>векторные иконки ({@link StudioIcons}), секционные разделители и бейджи горячих клавиш справа;</li>
 *   <li>единый расчёт геометрии ({@link Layout}) для рендера и точного hit-test кликов.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class StudioContextMenu {
    public static final int ROW_H = 19;
    public static final int SEP_H = 7;
    public static final int PAD_Y = 5;
    public static final int ICON_COL_W = 19;
    public static final int MIN_W = 166;
    public static final int MAX_W = 264;

    public enum Tone {
        NORMAL,
        ACCENT,
        GOLD,
        GREEN,
        DANGER
    }

    public enum Icon {
        NONE,
        OPEN,
        MODEL_3D,
        ANIM,
        CUT,
        COPY,
        PASTE,
        SELECT_ALL,
        LOCK,
        UNLOCK,
        PIN,
        MOVE_UP,
        RENAME,
        DELETE,
        NEW_FOLDER,
        SEARCH,
        TOOLS,
        EDIT
    }

    public record Entry(boolean separator, String id, String label, String shortcut, Icon icon, Tone tone) {
        public static Entry item(String id, String label, String shortcut, Icon icon, Tone tone) {
            return new Entry(false, id, label == null ? "" : label, shortcut == null ? "" : shortcut,
                    icon == null ? Icon.NONE : icon, tone == null ? Tone.NORMAL : tone);
        }

        public static Entry sep() {
            return new Entry(true, "", "", "", Icon.NONE, Tone.NORMAL);
        }
    }

    public record Layout(int x, int y, int w, int h, int[] itemY) {
        public boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private static final Map<String, Float> hoverMap = new HashMap<>();
    private static long lastFrameNs = System.nanoTime();

    private StudioContextMenu() {
    }

    /** Убирает лишние ведущие/хвостовые/двойные разделители, чтобы меню всегда было аккуратным. */
    public static List<Entry> normalize(List<Entry> raw) {
        List<Entry> out = new ArrayList<>(raw.size());
        boolean prevSep = true;
        for (Entry e : raw) {
            if (e == null) continue;
            if (e.separator()) {
                if (!prevSep) {
                    out.add(e);
                    prevSep = true;
                }
            } else {
                out.add(e);
                prevSep = false;
            }
        }
        while (!out.isEmpty() && out.get(out.size() - 1).separator()) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    /** Рассчитывает точные размеры, координаты (с привязкой к границам окна) и Y-координаты всех пунктов. */
    public static Layout computeLayout(Font font, List<Entry> items,
                                       int anchorX, int anchorY,
                                       int minX, int minY, int maxX, int maxY) {
        int maxRowW = MIN_W;
        int totalH = PAD_Y * 2;
        int[] itemY = new int[items.size()];

        for (int i = 0; i < items.size(); i++) {
            Entry e = items.get(i);
            itemY[i] = totalH - PAD_Y;
            if (e.separator()) {
                totalH += SEP_H;
            } else {
                totalH += ROW_H;
                int lblW = font.width(e.label());
                int scW = e.shortcut().isEmpty() ? 0 : (font.width(e.shortcut()) + 16);
                int rowW = 10 + ICON_COL_W + lblW + scW + 14;
                if (rowW > maxRowW) maxRowW = rowW;
            }
        }

        int w = Math.max(MIN_W, Math.min(MAX_W, maxRowW));
        int h = Math.max(24, totalH);

        int x = anchorX;
        if (x + w > maxX - 4) {
            x = Math.max(minX + 4, anchorX - w);
        }
        x = Math.max(minX + 4, Math.min(x, Math.max(minX + 4, maxX - w - 4)));

        int y = anchorY;
        if (y + h > maxY - 4) {
            y = Math.max(minY + 4, anchorY - h);
        }
        y = Math.max(minY + 4, Math.min(y, Math.max(minY + 4, maxY - h - 4)));

        for (int i = 0; i < itemY.length; i++) {
            itemY[i] = y + PAD_Y + itemY[i];
        }
        return new Layout(x, y, w, h, itemY);
    }

    /** Возвращает ID пункта под курсором или {@code null}, если курсор вне активных строк. */
    @Nullable
    public static String hitTest(Layout layout, List<Entry> items, int mx, int my) {
        if (!layout.contains(mx, my)) return null;
        for (int i = 0; i < items.size(); i++) {
            Entry e = items.get(i);
            if (e.separator()) continue;
            int iy = layout.itemY()[i];
            if (mx >= layout.x() + 3 && mx < layout.x() + layout.w() - 3 && my >= iy && my < iy + ROW_H) {
                return e.id();
            }
        }
        return null;
    }

    /** Рендерит контекстное меню с темой Studio, векторными иконками, бейджами хоткеев и анимациями. */
    public static void render(GuiGraphics g, Font font, String menuKey, List<Entry> items,
                              Layout layout, long openedAtMs, int mx, int my) {
        if (items.isEmpty()) return;

        long nowNs = System.nanoTime();
        float dt = (float) Math.min(0.05, Math.max(0.001, (nowNs - lastFrameNs) * 1e-9));
        lastFrameNs = nowNs;

        float rawT = Mth.clamp((System.currentTimeMillis() - openedAtMs) / 130f, 0f, 1f);
        float ease = easeOutCubic(rawT);
        int slideY = Math.round((1f - ease) * -5f);

        int x = layout.x();
        int y = layout.y() + slideY;
        int w = layout.w();
        int fullH = layout.h();
        int animH = Math.max(12, Math.round(fullH * (0.72f + 0.28f * ease)));

        int panelTop = scaleAlpha(StudioTheme.panelTop(), ease);
        int panelBot = scaleAlpha(StudioTheme.panelBot(), ease);
        int edgeTop = scaleAlpha(StudioTheme.edgeHot(), ease);
        int edgeBot = scaleAlpha(StudioTheme.edge(), ease);
        int accent = StudioTheme.accent();
        int gold = StudioTheme.gold();
        int green = StudioTheme.green();
        int red = StudioTheme.red();
        int text = StudioTheme.text();
        int muted = StudioTheme.muted();

        // Мягкая двухслойная тень + стеклянная подложка с градиентом темы
        NanoVgEngine.nvgDropShadow(g, x, y, w, animH, 8.0f, 11.0f, 3.5f, scaleAlpha(0x88000000, ease));
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, animH, 8.0f, panelTop, panelBot, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, animH, 8.0f, 1.05f, edgeTop, edgeBot);
        // Тонкий верхний specular-блик внутри рамки
        if (ease > 0.25f) {
            NanoVgEngine.nvgFillRoundedSolid(g, x + 8, y + 1, Math.max(4, w - 16), 1, 0.5f, scaleAlpha(0x30FFFFFF, ease));
        }

        g.enableScissor(x, y, x + w, y + animH);
        for (int i = 0; i < items.size(); i++) {
            Entry e = items.get(i);
            int iy = layout.itemY()[i] + slideY;
            if (e.separator()) {
                int sy = iy + SEP_H / 2;
                g.fill(x + 9, sy, x + w - 9, sy + 1, scaleAlpha(withRgbAlpha(StudioTheme.edge(), 0xAA), ease));
                continue;
            }

            boolean hot = rawT > 0.35f && mx >= x + 3 && mx < x + w - 3 && my >= iy && my < iy + ROW_H;
            float ht = animHover(menuKey + ":" + e.id() + ":" + i, hot, dt);

            int toneCol = switch (e.tone()) {
                case ACCENT -> accent;
                case GOLD -> gold;
                case GREEN -> green;
                case DANGER -> red;
                default -> accent;
            };

            if (ht > 0.015f) {
                int pillTop = e.tone() == Tone.DANGER
                        ? withRgbAlpha(red, Math.round(0x3E * ht * ease))
                        : withRgbAlpha(StudioTheme.rowHot(), Math.round(0xEC * ht * ease));
                int pillBot = e.tone() == Tone.DANGER
                        ? withRgbAlpha(red, Math.round(0x26 * ht * ease))
                        : withRgbAlpha(StudioTheme.row(), Math.round(0xD8 * ht * ease));
                NanoVgEngine.nvgFillRoundedGradient(g, x + 4, iy + 1, w - 8, ROW_H - 2, 5.0f, pillTop, pillBot, false);
                NanoVgEngine.nvgStrokeRoundedRect(g, x + 4, iy + 1, w - 8, ROW_H - 2, 5.0f, 0.8f,
                        withRgbAlpha(toneCol, Math.round(0x66 * ht * ease)),
                        withRgbAlpha(toneCol, Math.round(0x28 * ht * ease)));
                // Левый акцентный индикатор
                NanoVgEngine.nvgFillRoundedSolid(g, x + 5, iy + 4, 2.4f, ROW_H - 8, 1.2f,
                        withRgbAlpha(toneCol, Math.round(0xFF * ht * ease)));
            }

            // Векторная иконка слева
            int baseIconCol = switch (e.tone()) {
                case ACCENT -> accent;
                case GOLD -> gold;
                case GREEN -> green;
                case DANGER -> red;
                default -> muted;
            };
            int hotIconCol = switch (e.tone()) {
                case DANGER -> 0xFFFF9A9E;
                case GOLD -> 0xFFFFE58F;
                case GREEN -> 0xFF7CF2B8;
                case ACCENT -> 0xFF93C5FD;
                default -> toneCol;
            };
            int iconCol = scaleAlpha(lerpColor(baseIconCol, hotIconCol, ht), ease);
            drawEntryIcon(g, e.icon(), x + 15.5f, iy + ROW_H * 0.5f, iconCol);

            // Бейдж горячей клавиши справа (если есть)
            int scReserve = 0;
            if (!e.shortcut().isEmpty()) {
                int scTw = font.width(e.shortcut());
                int pillW = scTw + 8;
                int pillH = 12;
                int pillX = x + w - pillW - 7;
                int pillY = iy + (ROW_H - pillH) / 2;
                int pillBg = scaleAlpha(lerpColor(0x55090D16, 0x88090D16, ht), ease);
                int pillBrd = scaleAlpha(lerpColor(withRgbAlpha(StudioTheme.edge(), 0xAA),
                        withRgbAlpha(toneCol, 0x99), ht), ease);
                NanoVgEngine.nvgFillRoundedSolid(g, pillX, pillY, pillW, pillH, 3.2f, pillBg);
                NanoVgEngine.nvgStrokeRoundedRect(g, pillX, pillY, pillW, pillH, 3.2f, 0.75f, pillBrd, pillBrd);
                int scCol = scaleAlpha(lerpColor(muted, text, ht * 0.85f), ease);
                g.drawString(font, e.shortcut(), pillX + 4, pillY + 2, scCol, false);
                scReserve = pillW + 8;
            }

            // Текст пункта
            int baseLblCol = switch (e.tone()) {
                case DANGER -> red;
                case GOLD -> lerpColor(text, gold, 0.45f);
                case GREEN -> lerpColor(text, green, 0.40f);
                case ACCENT -> lerpColor(text, accent, 0.30f);
                default -> text;
            };
            int hotLblCol = e.tone() == Tone.DANGER ? 0xFFFFA8AC : 0xFFFFFFFF;
            int lblCol = scaleAlpha(lerpColor(baseLblCol, hotLblCol, ht), ease);
            int lblX = x + 8 + ICON_COL_W;
            int maxLblW = Math.max(24, w - (lblX - x) - scReserve - 8);
            g.drawString(font, trimWidth(font, e.label(), maxLblW), lblX, iy + 5, lblCol, false);
        }
        g.disableScissor();
    }

    private static void drawEntryIcon(GuiGraphics g, Icon icon, float cx, float cy, int col) {
        switch (icon) {
            case OPEN -> StudioIcons.drawFolder(g, cx, cy, 9.5f, col);
            case MODEL_3D -> StudioIcons.drawCube(g, cx, cy, 10.0f, col);
            case ANIM -> {
                // Треугольник Play в стиле NanoVG
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 3.2f, cy - 3.6f, 2.2f, 7.2f, 0.8f, col);
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 1.0f, cy - 2.3f, 2.2f, 4.6f, 0.8f, col);
                NanoVgEngine.nvgFillRoundedSolid(g, cx + 1.2f, cy - 1.1f, 2.0f, 2.2f, 0.8f, col);
            }
            case CUT -> StudioIcons.drawCut(g, cx, cy, 9.5f, col);
            case COPY -> StudioIcons.drawCopy(g, cx, cy, 9.5f, col);
            case PASTE -> StudioIcons.drawPaste(g, cx, cy, 9.5f, col);
            case SELECT_ALL -> StudioIcons.drawGrid(g, cx, cy, 9.0f, col);
            case LOCK -> StudioIcons.drawLock(g, cx, cy, 9.5f, true, col);
            case UNLOCK -> StudioIcons.drawLock(g, cx, cy, 9.5f, false, col);
            case PIN -> {
                // Звезда / закладка (ромб + крест)
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 1.0f, cy - 4.0f, 2.0f, 8.0f, 0.9f, col);
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 4.0f, cy - 1.0f, 8.0f, 2.0f, 0.9f, col);
                NanoVgEngine.nvgFillRoundedSolid(g, cx - 2.4f, cy - 2.4f, 4.8f, 4.8f, 1.4f, col);
            }
            case MOVE_UP -> StudioIcons.drawArrowUD(g, cx, cy, 9.5f, true, col);
            case RENAME, EDIT -> StudioIcons.drawRename(g, cx, cy, 9.5f, col);
            case DELETE -> StudioIcons.drawTrash(g, cx, cy, 9.5f, col);
            case NEW_FOLDER -> StudioIcons.drawNewFolder(g, cx, cy, 9.5f, col);
            case SEARCH -> StudioIcons.drawSearch(g, cx, cy, 9.5f, col);
            case TOOLS -> StudioIcons.drawOutline(g, cx, cy, 9.5f, col);
            case NONE -> {
            }
        }
    }

    private static float animHover(String key, boolean hot, float dt) {
        float cur = hoverMap.getOrDefault(key, 0f);
        float target = hot ? 1f : 0f;
        float next = cur + (target - cur) * Math.min(1f, dt * 18f);
        if (Math.abs(next - target) < 0.005f) next = target;
        if (next <= 0f) hoverMap.remove(key);
        else hoverMap.put(key, next);
        return next;
    }

    private static float easeOutCubic(float t) {
        float c = Mth.clamp(t, 0f, 1f);
        float inv = 1f - c;
        return 1f - inv * inv * inv;
    }

    private static int withRgbAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static int scaleAlpha(int argb, float mul) {
        int a = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(mul, 0f, 1f))));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int lerpColor(int a, int b, float t) {
        float c = Mth.clamp(t, 0f, 1f);
        int aA = (a >>> 24) & 0xFF, aR = (a >> 16) & 0xFF, aG = (a >> 8) & 0xFF, aB = a & 0xFF;
        int bA = (b >>> 24) & 0xFF, bR = (b >> 16) & 0xFF, bG = (b >> 8) & 0xFF, bB = b & 0xFF;
        return (Math.round(aA + (bA - aA) * c) << 24)
                | (Math.round(aR + (bR - aR) * c) << 16)
                | (Math.round(aG + (bG - aG) * c) << 8)
                | Math.round(aB + (bB - aB) * c);
    }

    private static String trimWidth(Font font, String s, int maxW) {
        if (s == null || font.width(s) <= maxW) return s == null ? "" : s;
        int ew = font.width("…");
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end)) + ew > maxW) end--;
        return end <= 0 ? "…" : s.substring(0, end) + "…";
    }
}
