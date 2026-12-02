package com.scriptcraft.client;

import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Единый клиентский движок плавных 60–240 FPS UI-анимаций для GUI (open screen), HUD (create hud)
 * и предпросмотра в Studio GUI Editor. Работает одинаково чисто и для Vanilla, и для NanoVG.
 */
@OnlyIn(Dist.CLIENT)
public final class UiAnimEngine {
    public static final List<String> HOVER_ANIMS = List.of(
            "none", "scale", "lift", "slide_right", "slide_left", "glow", "shimmer", "bounce", "shake", "tilt", "pulse", "underline"
    );
    public static final List<String> ENTER_ANIMS = List.of(
            "none", "fade", "pop", "slide_up", "slide_down", "slide_left", "slide_right"
    );
    public static final List<String> IDLE_ANIMS = List.of(
            "none", "float", "pulse", "glow", "shimmer", "sway"
    );
    public static final List<String> LIST_ANIMS = List.of(
            "none", "glide", "accent_bar", "wave", "shimmer", "pop"
    );

    private static final class HoverState {
        float t;
        boolean wasHovered;
        long enterMs;
        long lastFrameNs;
    }

    public static final class ListGlideState {
        public float curX;
        public float curY;
        public float curW;
        public float curH;
        public float alpha;
        public boolean initialized;
        public int lastHoveredIdx = -1;
        public long rowEnterMs;
        public long lastFrameNs;
        public final Map<Integer, Float> rowOffsets = new HashMap<>();
    }

    public record Transform(float dx, float dy, float scale, float rotDeg, float alpha, float hoverT, float hoverElapsedSec) {
        public static final Transform IDENTITY = new Transform(0f, 0f, 1f, 0f, 1f, 0f, 0f);

        public boolean hasMatrix() {
            return Math.abs(dx) > 0.02f || Math.abs(dy) > 0.02f
                    || Math.abs(scale - 1f) > 0.001f || Math.abs(rotDeg) > 0.02f;
        }
    }

    private static final Map<String, HoverState> HOVER_STATES = new HashMap<>();
    private static final Map<String, ListGlideState> LIST_STATES = new HashMap<>();
    private static final Map<String, Long> ENTER_TIMES = new HashMap<>();

    private UiAnimEngine() {
    }

    public static void clearScreenStates(String prefix) {
        HOVER_STATES.keySet().removeIf(k -> k.startsWith(prefix));
        LIST_STATES.keySet().removeIf(k -> k.startsWith(prefix));
        ENTER_TIMES.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static void resetEnterTime(String prefix) {
        ENTER_TIMES.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static String normalizeHover(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if (s.equals("off") || s.equals("none")) return "";
        return HOVER_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeEnter(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if (s.equals("off") || s.equals("none")) return "";
        return ENTER_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeIdle(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if (s.equals("off") || s.equals("none")) return "";
        return IDLE_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeList(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if (s.equals("off") || s.equals("none")) return "";
        return LIST_ANIMS.contains(s) ? s : "";
    }

    public static String nextIn(List<String> list, String current) {
        String cur = (current == null || current.isEmpty()) ? "none" : current;
        int idx = list.indexOf(cur);
        String next = list.get((idx + 1) % list.size());
        return "none".equals(next) ? "" : next;
    }

    public static Transform compute(String key, String hoverAnim, String enterAnim, String idleAnim,
                                    boolean hovered, long nowMs, long nowNs) {
        boolean hasHover = hoverAnim != null && !hoverAnim.isEmpty();
        boolean hasEnter = enterAnim != null && !enterAnim.isEmpty();
        boolean hasIdle = idleAnim != null && !idleAnim.isEmpty();
        if (!hasHover && !hasEnter && !hasIdle) {
            return Transform.IDENTITY;
        }

        float dx = 0f, dy = 0f, scale = 1f, rot = 0f, alpha = 1f;
        float hoverT = 0f;
        float hoverSec = 0f;

        if (hasHover) {
            HoverState st = HOVER_STATES.computeIfAbsent(key, k -> new HoverState());
            float dt = st.lastFrameNs == 0L ? 0.016f : Math.max(0.001f, Math.min(0.08f, (nowNs - st.lastFrameNs) * 1e-9f));
            st.lastFrameNs = nowNs;
            if (hovered && !st.wasHovered) {
                st.enterMs = nowMs;
            }
            st.wasHovered = hovered;
            float target = hovered ? 1f : 0f;
            float factor = 1f - (float) Math.exp(-16.0 * dt);
            st.t += (target - st.t) * factor;
            if (Math.abs(st.t - target) < 0.002f) st.t = target;
            hoverT = st.t;
            hoverSec = Math.max(0f, (nowMs - st.enterMs) / 1000f);

            switch (hoverAnim) {
                case "scale" -> scale *= 1f + 0.06f * hoverT;
                case "lift" -> dy -= 3.2f * hoverT;
                case "slide_right" -> dx += 4.5f * hoverT;
                case "slide_left" -> dx -= 4.5f * hoverT;
                case "bounce" -> {
                    if (hoverT > 0.01f) {
                        float osc = (float) (Math.sin(hoverSec * 15.0) * Math.exp(-hoverSec * 4.8));
                        scale *= 1f + 0.04f * hoverT + 0.09f * osc * hoverT;
                    }
                }
                case "shake" -> {
                    if (hovered && hoverSec < 0.45f) {
                        dx += (float) (Math.sin(hoverSec * 52.0) * 2.6 * Math.exp(-hoverSec * 7.5));
                    }
                }
                case "tilt" -> {
                    rot += 2.5f * hoverT;
                    scale *= 1f + 0.035f * hoverT;
                }
                case "pulse" -> {
                    if (hoverT > 0.01f) {
                        float p = (float) Math.sin(hoverSec * 5.2);
                        scale *= 1f + (0.03f + 0.025f * p) * hoverT;
                    }
                }
                default -> {
                    // glow, shimmer, underline рисуются поверх в drawPostOverlay
                }
            }
        }

        if (hasEnter) {
            long startMs = ENTER_TIMES.computeIfAbsent(key, k -> nowMs);
            float p = Math.max(0f, Math.min(1f, (nowMs - startMs) / 300f));
            if (p < 1f) {
                float easeOut = 1f - (1f - p) * (1f - p) * (1f - p);
                switch (enterAnim) {
                    case "fade" -> alpha *= easeOut;
                    case "pop" -> {
                        float c1 = 1.70158f;
                        float c3 = c1 + 1f;
                        float back = 1f + c3 * (float) Math.pow(p - 1f, 3) + c1 * (float) Math.pow(p - 1f, 2);
                        scale *= 0.78f + 0.22f * back;
                        alpha *= Math.min(1f, p * 2.2f);
                    }
                    case "slide_up" -> {
                        dy += (1f - easeOut) * 18f;
                        alpha *= easeOut;
                    }
                    case "slide_down" -> {
                        dy -= (1f - easeOut) * 18f;
                        alpha *= easeOut;
                    }
                    case "slide_left" -> {
                        dx += (1f - easeOut) * 24f;
                        alpha *= easeOut;
                    }
                    case "slide_right" -> {
                        dx -= (1f - easeOut) * 24f;
                        alpha *= easeOut;
                    }
                }
            }
        }

        if (hasIdle) {
            double sec = nowNs * 1e-9;
            switch (idleAnim) {
                case "float" -> dy += (float) Math.sin(sec * 2.6) * 2.4f;
                case "pulse" -> scale *= 1f + (float) Math.sin(sec * 3.0) * 0.028f;
                case "sway" -> rot += (float) Math.sin(sec * 2.2) * 2.1f;
                default -> {
                    // glow, shimmer рисуются в drawPostOverlay
                }
            }
        }

        return new Transform(dx, dy, scale, rot, Math.max(0f, Math.min(1f, alpha)), hoverT, hoverSec);
    }

    public static void applyMatrix(GuiGraphics g, Transform tr, float cx, float cy) {
        if (!tr.hasMatrix()) return;
        g.pose().translate(cx + tr.dx, cy + tr.dy, 0f);
        if (Math.abs(tr.rotDeg) > 0.02f) {
            g.pose().mulPose(Axis.ZP.rotationDegrees(tr.rotDeg));
        }
        if (Math.abs(tr.scale - 1f) > 0.001f) {
            g.pose().scale(tr.scale, tr.scale, 1f);
        }
        g.pose().translate(-cx, -cy, 0f);
    }

    /** Поверхностные эффекты анимаций (glow / shimmer / underline / lift shadow) — работают для Vanilla и NanoVG. */
    public static void drawPostOverlay(GuiGraphics g, String hoverAnim, String idleAnim, boolean nano,
                                       int x, int y, int w, int h, int accentColor,
                                       Transform tr, long nowNs) {
        if (w <= 2 || h <= 2) return;
        int accentRgb = (accentColor == 0 || (accentColor & 0x00FFFFFF) == 0x00FFFFFF || (accentColor & 0x00FFFFFF) == 0)
                ? 0x38BDF8 : (accentColor & 0x00FFFFFF);

        // 1. Glow (при наведении или idle glow)
        float glowAlpha = 0f;
        if ("glow".equals(hoverAnim) || "pulse".equals(hoverAnim)) {
            float wave = 0.72f + 0.28f * (float) Math.sin(nowNs * 4.5e-9);
            glowAlpha = Math.max(glowAlpha, tr.hoverT * wave);
        }
        if ("glow".equals(idleAnim)) {
            float wave = 0.35f + 0.45f * (0.5f + 0.5f * (float) Math.sin(nowNs * 2.8e-9));
            glowAlpha = Math.max(glowAlpha, wave);
        }
        if (glowAlpha > 0.02f) {
            int aOuter = Math.min(255, Math.round(glowAlpha * 95f));
            int aInner = Math.min(255, Math.round(glowAlpha * 210f));
            if (nano) {
                NanoVgEngine.nvgStrokeRoundedRect(g, x - 1.5f, y - 1.5f, w + 3f, h + 3f, 6f, 2.0f,
                        (aOuter << 24) | accentRgb, (aOuter << 24) | accentRgb);
                NanoVgEngine.nvgStrokeRoundedRect(g, x - 0.5f, y - 0.5f, w + 1f, h + 1f, 5f, 1.1f,
                        (aInner << 24) | accentRgb, (aInner << 24) | 0xFFFFFF);
            } else {
                int colOut = (aOuter << 24) | accentRgb;
                int colIn = (aInner << 24) | accentRgb;
                drawRectBorder(g, x - 1, y - 1, w + 2, h + 2, colOut);
                drawRectBorder(g, x, y, w, h, colIn);
            }
        }

        // 2. Lift shadow
        if ("lift".equals(hoverAnim) && tr.hoverT > 0.05f) {
            int sa = Math.min(140, Math.round(tr.hoverT * 110f));
            if (nano) {
                NanoVgEngine.nvgFillRoundedSolid(g, x + 2f, y + h + 1f, Math.max(2f, w - 4f), 3f, 1.5f, (sa << 24));
            } else {
                g.fill(x + 2, y + h + 1, x + w - 2, y + h + 3, sa << 24);
            }
        }

        // 3. Underline (выдвигающаяся снизу акцентная линия)
        if ("underline".equals(hoverAnim) && tr.hoverT > 0.02f) {
            int barW = Math.max(2, Math.round(w * tr.hoverT));
            int bx = x + (w - barW) / 2;
            int col = (Math.min(255, Math.round(tr.hoverT * 240f)) << 24) | accentRgb;
            if (nano) {
                NanoVgEngine.nvgFillRoundedSolid(g, bx, y + h - 2f, barW, 2f, 1f, col);
            } else {
                g.fill(bx, y + h - 2, bx + barW, y + h, col);
            }
        }

        // 4. Shimmer (блик света, пробегающий по элементу)
        float shimmerPos = -1f;
        if ("shimmer".equals(hoverAnim) && tr.hoverT > 0.1f) {
            float p = tr.hoverElapsedSec / 0.55f;
            if (p >= 0f && p <= 1.0f) {
                shimmerPos = p;
            }
        } else if ("shimmer".equals(idleAnim)) {
            double cyc = (nowNs * 1e-9) % 2.8;
            if (cyc < 0.65) {
                shimmerPos = (float) (cyc / 0.65);
            }
        }
        if (shimmerPos >= 0f && shimmerPos <= 1f) {
            drawShimmerSweep(g, x, y, w, h, shimmerPos);
        }
    }

    public static void drawShimmerSweep(GuiGraphics g, int x, int y, int w, int h, float progress01) {
        int bandW = Math.max(10, Math.min(36, w / 4));
        int cx = x - bandW + Math.round((w + bandW * 2) * progress01);
        int x1 = Math.max(x, cx);
        int x2 = Math.min(x + w, cx + bandW);
        if (x2 <= x1) return;
        int mid = (x1 + x2) / 2;
        g.fill(x1, y + 1, x2, y + h - 1, 0x22FFFFFF);
        if (mid + 2 <= x2) {
            g.fill(Math.max(x1, mid - 2), y + 1, Math.min(x2, mid + 2), y + h - 1, 0x38FFFFFF);
        }
    }

    private static void drawRectBorder(GuiGraphics g, int x, int y, int w, int h, int col) {
        g.fill(x, y, x + w, y + 1, col);
        g.fill(x, y + h - 1, x + w, y + h, col);
        g.fill(x, y, x + 1, y + h, col);
        g.fill(x + w - 1, y, x + w, y + h, col);
    }

    /** Обновляет плавно скользящий индикатор наведения для элемента list. */
    public static ListGlideState updateListGlide(String listKey, int hoveredIdx,
                                                 float targetX, float targetY, float targetW, float targetH,
                                                 long nowMs, long nowNs) {
        ListGlideState st = LIST_STATES.computeIfAbsent(listKey, k -> new ListGlideState());
        float dt = st.lastFrameNs == 0L ? 0.016f : Math.max(0.001f, Math.min(0.08f, (nowNs - st.lastFrameNs) * 1e-9f));
        st.lastFrameNs = nowNs;
        float k = 1f - (float) Math.exp(-18.0 * dt);

        if (hoveredIdx >= 0) {
            if (!st.initialized || st.alpha < 0.04f) {
                st.curX = targetX;
                st.curY = targetY;
                st.curW = targetW;
                st.curH = targetH;
                st.initialized = true;
            } else {
                st.curX += (targetX - st.curX) * k;
                st.curY += (targetY - st.curY) * k;
                st.curW += (targetW - st.curW) * k;
                st.curH += (targetH - st.curH) * k;
            }
            if (hoveredIdx != st.lastHoveredIdx) {
                st.lastHoveredIdx = hoveredIdx;
                st.rowEnterMs = nowMs;
            }
            st.alpha += (1f - st.alpha) * k;
        } else {
            st.lastHoveredIdx = -1;
            st.alpha += (0f - st.alpha) * k;
            if (st.alpha < 0.01f) st.alpha = 0f;
        }
        return st;
    }

    public static float stepRowOffset(ListGlideState st, int rowIdx, float targetPx, float dt) {
        float cur = st.rowOffsets.getOrDefault(rowIdx, 0f);
        float k = 1f - (float) Math.exp(-16.0 * dt);
        cur += (targetPx - cur) * k;
        if (Math.abs(cur) < 0.05f && targetPx == 0f) {
            st.rowOffsets.remove(rowIdx);
            return 0f;
        }
        st.rowOffsets.put(rowIdx, cur);
        return cur;
    }
}
