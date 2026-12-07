package com.scriptcraft.client;

import com.mojang.math.Axis;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Централизованный клиентский движок плавных анимаций для GUI-экранов и HUD-элементов (v1.2.3).
 * Работает поверх любого рендерера (Vanilla и NanoVG): вычисляет плавный matrix-трансформ
 * (смещение, масштаб, поворот, альфа) и рисует пост-эффекты (свечение, блик, рамку, подчёркивание, тень).
 */
public final class UiAnimEngine {

    private UiAnimEngine() {
    }

    public static final int DEFAULT_IN_MS = 320;
    public static final int DEFAULT_OUT_MS = 260;
    public static final int DEFAULT_HOVER_MS = 130;

    public static final List<String> HOVER_ANIMS = List.of(
            "none", "scale", "lift", "slide_right", "slide_left", "slide_up", "slide_down",
            "glow", "border_glow", "shimmer", "bounce", "shake", "tilt", "pulse",
            "underline", "rubber", "wobble", "flash"
    );
    public static final List<String> ENTER_ANIMS = List.of(
            "none", "fade", "pop", "slide_up", "slide_down", "slide_left", "slide_right",
            "zoom_in", "zoom_out", "bounce_in", "flip_in", "rotate_in", "expand_x", "expand_y"
    );
    public static final List<String> EXIT_ANIMS = List.of(
            "none", "fade_out", "shrink", "fly_up", "fly_down", "fly_left", "fly_right",
            "zoom_out", "rotate_out", "collapse"
    );
    public static final List<String> IDLE_ANIMS = List.of(
            "none", "float", "pulse", "glow", "shimmer", "sway", "breathe", "spin", "jitter"
    );
    public static final List<String> LIST_ANIMS = List.of(
            "none", "glide", "accent_bar", "wave", "shimmer", "pop", "slide_indent", "glow_row"
    );
    public static final List<String> EASINGS = List.of(
            "ease_out", "spring", "smooth", "bounce", "linear"
    );

    public record AnimConfig(
            String hoverAnim,
            String enterAnim,
            String exitAnim,
            String idleAnim,
            int inMs,
            int outMs,
            int hoverMs,
            int delayMs,
            float amp,
            String ease
    ) {
        public static AnimConfig from(ScreenElement el) {
            return new AnimConfig(
                    ScreenMeta.hoverAnim(el),
                    ScreenMeta.enterAnim(el),
                    ScreenMeta.exitAnim(el),
                    ScreenMeta.idleAnim(el),
                    ScreenMeta.animInMs(el),
                    ScreenMeta.animOutMs(el),
                    ScreenMeta.animHoverMs(el),
                    ScreenMeta.animDelayMs(el),
                    ScreenMeta.animAmp(el),
                    ScreenMeta.animEase(el)
            );
        }

        public boolean isEmpty() {
            return (hoverAnim == null || hoverAnim.isEmpty())
                    && (enterAnim == null || enterAnim.isEmpty())
                    && (exitAnim == null || exitAnim.isEmpty())
                    && (idleAnim == null || idleAnim.isEmpty())
                    && delayMs <= 0;
        }
    }

    public record Transform(
            float dx,
            float dy,
            float scale,
            float scaleX,
            float scaleY,
            float rotDeg,
            float alpha,
            float hoverT,
            float enterT,
            float idlePhase,
            float amp
    ) {
        public static final Transform IDENTITY = new Transform(0f, 0f, 1f, 1f, 1f, 0f, 1f, 0f, 1f, 0f, 1f);

        public Transform(float dx, float dy, float scale, float rotDeg, float alpha,
                         float hoverT, float enterT, float idlePhase) {
            this(dx, dy, scale, 1f, 1f, rotDeg, alpha, hoverT, enterT, idlePhase, 1f);
        }

        public boolean hasMatrix() {
            return Math.abs(dx) > 0.01f || Math.abs(dy) > 0.01f
                    || Math.abs(scale - 1f) > 0.001f
                    || Math.abs(scaleX - 1f) > 0.001f
                    || Math.abs(scaleY - 1f) > 0.001f
                    || Math.abs(rotDeg) > 0.01f;
        }
    }

    private static final class ElemState {
        float hoverT;
        long hoverStartedMs;
        boolean wasHovered;
        long enterStartMs;
        long lastSeenNs;
    }

    public static final class ListGlideState {
        public int hoveredIdx = -1;
        public float curX, curY, curW, curH, alpha;
        public boolean initialized;
        public long rowEnterMs;
        public long lastSeenNs;
        public final Map<Integer, Float> rowOffsets = new ConcurrentHashMap<>();
    }

    private static final Map<String, ElemState> ELEM_STATES = new ConcurrentHashMap<>();
    private static final Map<String, ListGlideState> LIST_STATES = new ConcurrentHashMap<>();

    public static void resetEnterTime(String key) {
        ElemState st = ELEM_STATES.get(key);
        if (st != null) {
            st.enterStartMs = System.currentTimeMillis();
        }
    }

    public static void clearScreenStates(String prefix) {
        ELEM_STATES.keySet().removeIf(k -> k.startsWith(prefix));
        LIST_STATES.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static String normalizeHover(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("off".equals(s) || "none".equals(s)) return "";
        return HOVER_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeEnter(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("off".equals(s) || "none".equals(s)) return "";
        return ENTER_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeExit(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("off".equals(s) || "none".equals(s)) return "";
        return EXIT_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeIdle(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("off".equals(s) || "none".equals(s)) return "";
        return IDLE_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeList(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("off".equals(s) || "none".equals(s)) return "";
        return LIST_ANIMS.contains(s) ? s : "";
    }

    public static String normalizeEase(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("default".equals(s) || "ease_out".equals(s) || s.isEmpty()) return "";
        return EASINGS.contains(s) ? s : "";
    }

    public static Transform compute(String key, String hoverAnim, String enterAnim, String idleAnim,
                                    boolean hovered, long nowMs, long nowNs) {
        return compute(key, hoverAnim, enterAnim, "", idleAnim, hovered,
                false, 0L, DEFAULT_IN_MS, DEFAULT_OUT_MS, DEFAULT_HOVER_MS, 0, 1.0f, "",
                nowMs, nowNs);
    }

    public static Transform compute(String key, AnimConfig cfg, boolean hovered,
                                    boolean exiting, long elapsedExitMs, long nowMs, long nowNs) {
        return compute(key, cfg.hoverAnim(), cfg.enterAnim(), cfg.exitAnim(), cfg.idleAnim(),
                hovered, exiting, elapsedExitMs,
                cfg.inMs(), cfg.outMs(), cfg.hoverMs(), cfg.delayMs(), cfg.amp(), cfg.ease(),
                nowMs, nowNs);
    }

    public static Transform compute(String key,
                                    String hoverAnim, String enterAnim, String exitAnim, String idleAnim,
                                    boolean hovered, boolean exiting, long elapsedExitMs,
                                    int inMs, int outMs, int hoverMs, int delayMs, float rawAmp, String ease,
                                    long nowMs, long nowNs) {
        boolean hasHover = hoverAnim != null && !hoverAnim.isEmpty();
        boolean hasEnter = enterAnim != null && !enterAnim.isEmpty();
        boolean hasExit = exiting && exitAnim != null && !exitAnim.isEmpty();
        boolean hasIdle = idleAnim != null && !idleAnim.isEmpty();
        float amp = clamp01Range(rawAmp <= 0f ? 1f : rawAmp, 0.1f, 3.0f);
        if (!hasHover && !hasEnter && !hasExit && !hasIdle && delayMs <= 0) {
            return Transform.IDENTITY;
        }

        ElemState st = ELEM_STATES.computeIfAbsent(key, k -> {
            ElemState s = new ElemState();
            s.enterStartMs = nowMs;
            s.lastSeenNs = nowNs;
            return s;
        });

        float dt = st.lastSeenNs == 0L ? 0.016f
                : Math.max(0.001f, Math.min(0.06f, (nowNs - st.lastSeenNs) / 1_000_000_000f));
        if ((nowNs - st.lastSeenNs) > 400_000_000L && st.lastSeenNs != 0L) {
            st.enterStartMs = nowMs;
            st.hoverT = 0f;
        }
        st.lastSeenNs = nowNs;

        if (hovered && !st.wasHovered) {
            st.hoverStartedMs = nowMs;
        }
        st.wasHovered = hovered;

        float hoverRate = 1000f / Math.max(20, hoverMs > 0 ? hoverMs : DEFAULT_HOVER_MS);
        float hoverTarget = (hovered && hasHover && !exiting) ? 1f : 0f;
        st.hoverT = stepExp(st.hoverT, hoverTarget, dt, hoverRate);
        float ht = st.hoverT;
        float easedHt = applyEase(ht, ease);

        float dx = 0f, dy = 0f, scale = 1f, scaleX = 1f, scaleY = 1f, rot = 0f, alpha = 1f;

        // 1. Hover transform
        if (hasHover && ht > 0.001f) {
            float hoverElapsed = (nowMs - st.hoverStartedMs) / 1000f;
            switch (hoverAnim) {
                case "scale" -> scale += 0.07f * amp * easedHt;
                case "lift" -> {
                    dy -= 2.5f * amp * easedHt;
                    scale += 0.025f * amp * easedHt;
                }
                case "slide_right" -> dx += 4.5f * amp * easedHt;
                case "slide_left" -> dx -= 4.5f * amp * easedHt;
                case "slide_up" -> dy -= 3.5f * amp * easedHt;
                case "slide_down" -> dy += 3.5f * amp * easedHt;
                case "bounce" -> {
                    float w = (float) Math.abs(Math.sin(hoverElapsed * 7.2)) * ht;
                    dy -= 4.5f * amp * w;
                    scale += 0.03f * amp * w;
                }
                case "shake" -> {
                    float decay = Math.max(0f, 1f - hoverElapsed * 1.9f) * ht;
                    dx += (float) Math.sin(hoverElapsed * 44f) * 3.5f * amp * decay;
                }
                case "tilt" -> rot += 3.2f * amp * easedHt;
                case "pulse" -> {
                    float p = 0.5f + 0.5f * (float) Math.sin(nowMs / 170.0);
                    scale += (0.04f + 0.045f * p) * amp * ht;
                }
                case "rubber" -> {
                    float t = Math.min(1f, hoverElapsed * 1.6f);
                    float w = (float) Math.sin(t * Math.PI * 3.0) * (1f - t) * ht;
                    scaleX += 0.14f * amp * w;
                    scaleY -= 0.10f * amp * w;
                }
                case "wobble" -> {
                    float t = Math.min(1f, hoverElapsed * 1.8f);
                    float w = (float) Math.sin(t * Math.PI * 3.5) * (1f - t) * ht;
                    rot += 5.0f * amp * w;
                    dx += 3.0f * amp * w;
                }
                case "glow", "border_glow", "shimmer", "underline", "flash" -> scale += 0.02f * amp * easedHt;
            }
        }

        // 2. Entrance animation
        float enterT = 1f;
        long sinceStart = nowMs - st.enterStartMs;
        if (delayMs > 0 && sinceStart < delayMs) {
            enterT = 0f;
            alpha = 0f;
        } else if (hasEnter) {
            float dur = Math.max(40f, inMs > 0 ? inMs : DEFAULT_IN_MS);
            float raw = Math.min(1f, Math.max(0f, (sinceStart - delayMs) / dur));
            enterT = raw;
            if (raw < 1f) {
                float e = applyEase(raw, ease);
                float inv = 1f - e;
                switch (enterAnim) {
                    case "fade" -> alpha *= clamp01(e);
                    case "pop" -> {
                        float sp = easeOutBack(raw);
                        alpha *= Math.min(1f, raw * 2.5f);
                        scale *= (0.72f + 0.28f * sp);
                    }
                    case "slide_up" -> {
                        alpha *= clamp01(e);
                        dy += 18f * amp * inv;
                    }
                    case "slide_down" -> {
                        alpha *= clamp01(e);
                        dy -= 18f * amp * inv;
                    }
                    case "slide_left" -> {
                        alpha *= clamp01(e);
                        dx += 24f * amp * inv;
                    }
                    case "slide_right" -> {
                        alpha *= clamp01(e);
                        dx -= 24f * amp * inv;
                    }
                    case "zoom_in" -> {
                        alpha *= clamp01(e);
                        scale *= Math.max(0.05f, 1f - 0.65f * inv);
                    }
                    case "zoom_out" -> {
                        alpha *= clamp01(e);
                        scale *= (1f + 0.55f * amp * inv);
                    }
                    case "bounce_in" -> {
                        float b = easeOutBounce(raw);
                        alpha *= Math.min(1f, raw * 2.8f);
                        scale *= (0.45f + 0.55f * b);
                    }
                    case "flip_in" -> {
                        alpha *= Math.min(1f, raw * 2.4f);
                        scaleX *= Math.max(0.05f, e);
                    }
                    case "rotate_in" -> {
                        alpha *= clamp01(e);
                        scale *= (0.6f + 0.4f * e);
                        rot -= 22f * amp * inv;
                    }
                    case "expand_x" -> {
                        alpha *= Math.min(1f, raw * 2.6f);
                        scaleX *= Math.max(0.04f, e);
                    }
                    case "expand_y" -> {
                        alpha *= Math.min(1f, raw * 2.6f);
                        scaleY *= Math.max(0.04f, e);
                    }
                }
            }
        }

        // 3. Exit / Fly-out animation
        if (hasExit) {
            float durOut = Math.max(40f, outMs > 0 ? outMs : DEFAULT_OUT_MS);
            float rawOut = Math.min(1f, Math.max(0f, elapsedExitMs / durOut));
            float p = applyEase(rawOut, ease);
            switch (exitAnim) {
                case "fade_out" -> alpha *= clamp01(1f - p);
                case "shrink" -> {
                    alpha *= clamp01(1f - p * 1.05f);
                    scale *= Math.max(0.05f, 1f - 0.72f * p);
                }
                case "fly_up" -> {
                    alpha *= clamp01(1f - p);
                    dy -= 24f * amp * p;
                }
                case "fly_down" -> {
                    alpha *= clamp01(1f - p);
                    dy += 24f * amp * p;
                }
                case "fly_left" -> {
                    alpha *= clamp01(1f - p);
                    dx -= 30f * amp * p;
                }
                case "fly_right" -> {
                    alpha *= clamp01(1f - p);
                    dx += 30f * amp * p;
                }
                case "zoom_out" -> {
                    alpha *= clamp01(1f - p);
                    scale *= (1f + 0.55f * amp * p);
                }
                case "rotate_out" -> {
                    alpha *= clamp01(1f - p);
                    scale *= Math.max(0.1f, 1f - 0.5f * p);
                    rot += 24f * amp * p;
                }
                case "collapse" -> {
                    alpha *= clamp01(1f - p * 1.15f);
                    scaleY *= Math.max(0.02f, 1f - p);
                }
            }
        }

        // 4. Continuous idle loop
        float idlePhase = (float) ((nowMs % 60000L) / 1000.0);
        if (hasIdle && !exiting) {
            switch (idleAnim) {
                case "float" -> dy += (float) Math.sin(idlePhase * 2.4) * 2.2f * amp;
                case "pulse" -> {
                    float s = 0.5f + 0.5f * (float) Math.sin(idlePhase * 3.1);
                    scale += s * 0.045f * amp;
                }
                case "sway" -> rot += (float) Math.sin(idlePhase * 1.9) * 2.4f * amp;
                case "breathe" -> {
                    float s = 0.5f + 0.5f * (float) Math.sin(idlePhase * 1.8);
                    scale += s * 0.035f * amp;
                    alpha *= (0.84f + 0.16f * s);
                }
                case "spin" -> rot += (idlePhase * 70f * amp) % 360f;
                case "jitter" -> {
                    dx += (float) Math.sin(idlePhase * 37.0) * 1.1f * amp;
                    dy += (float) Math.cos(idlePhase * 43.0) * 1.1f * amp;
                }
                default -> {
                }
            }
        }

        return new Transform(dx, dy, scale, scaleX, scaleY, rot, Math.max(0f, Math.min(1f, alpha)), ht, enterT, idlePhase, amp);
    }

    /** Генерирует плавный зацикленный Transform для всплывающего окна превью в редакторе. */
    public static Transform previewTransform(String cat, String animName, float ampRaw, String ease,
                                             int inMs, int outMs, int hoverMs, long nowMs) {
        if (animName == null || animName.isEmpty() || "none".equals(animName)) {
            return Transform.IDENTITY;
        }
        float amp = clamp01Range(ampRaw <= 0f ? 1f : ampRaw, 0.1f, 3.0f);
        if ("ease".equals(cat)) {
            long period = 1200L;
            long mod = nowMs % period;
            float raw = Math.min(1f, mod / 850f);
            float e = applyEase(raw, animName);
            return new Transform(-16f + 32f * e, 0f, 1f, 1f, 1f, 0f, 1f, 1f, e, raw, amp);
        }
        if ("hover".equals(cat)) {
            long dur = Math.max(200L, hoverMs > 0 ? hoverMs : 130);
            long period = Math.max(1150L, dur * 2 + 500L);
            long mod = nowMs % period;
            boolean active = mod > 220L && mod < (period - 240L);
            return compute("pv:hover:" + animName, animName, "", "", "", active,
                    false, 0L, inMs, outMs, hoverMs, 0, amp, ease, nowMs, nowMs * 1_000_000L);
        }
        if ("enter".equals(cat)) {
            int effIn = Math.max(120, Math.min(2000, inMs > 0 ? inMs : DEFAULT_IN_MS));
            long period = effIn + 650L;
            long mod = nowMs % period;
            String key = "pv:enter:" + animName;
            ElemState st = ELEM_STATES.get(key);
            if (st == null || mod < 45L || (nowMs - st.enterStartMs) >= period) {
                if (st == null) {
                    compute(key, "", animName, "", "", false, false, 0L, effIn, outMs, hoverMs, 0, amp, ease, nowMs, nowMs * 1_000_000L);
                    st = ELEM_STATES.get(key);
                }
                if (st != null) st.enterStartMs = nowMs - mod;
            }
            return compute(key, "", animName, "", "", false, false, 0L, effIn, outMs, hoverMs, 0, amp, ease, nowMs, nowMs * 1_000_000L);
        }
        if ("exit".equals(cat)) {
            int effOut = Math.max(120, Math.min(2000, outMs > 0 ? outMs : DEFAULT_OUT_MS));
            long period = effOut + 650L;
            long mod = nowMs % period;
            if (mod < 300L) {
                return Transform.IDENTITY;
            }
            return compute("pv:exit:" + animName, "", "", animName, "", false,
                    true, mod - 300L, inMs, effOut, hoverMs, 0, amp, ease, nowMs, nowMs * 1_000_000L);
        }
        if ("idle".equals(cat)) {
            return compute("pv:idle:" + animName, "", "", "", animName, false,
                    false, 0L, inMs, outMs, hoverMs, 0, amp, ease, nowMs, nowMs * 1_000_000L);
        }
        return Transform.IDENTITY;
    }

    public static void applyMatrix(GuiGraphics g, Transform tr, float cx, float cy) {
        if (tr == null || !tr.hasMatrix()) return;
        g.pose().translate(cx + tr.dx, cy + tr.dy, 0f);
        if (Math.abs(tr.rotDeg) > 0.01f) {
            g.pose().mulPose(Axis.ZP.rotationDegrees(tr.rotDeg));
        }
        float sx = tr.scale * tr.scaleX;
        float sy = tr.scale * tr.scaleY;
        if (Math.abs(sx - 1f) > 0.001f || Math.abs(sy - 1f) > 0.001f) {
            g.pose().scale(sx, sy, 1f);
        }
        g.pose().translate(-cx, -cy, 0f);
    }

    public static void drawPostOverlay(GuiGraphics g, String hoverAnim, String idleAnim, boolean nanoVg,
                                       int x, int y, int w, int h, int color, Transform tr, long nowNs) {
        drawPostOverlay(g, hoverAnim, idleAnim, nanoVg, x, y, w, h, color, tr, nowNs, false);
    }

    public static void drawPostOverlay(GuiGraphics g, String hoverAnim, String idleAnim, boolean nanoVg,
                                       int x, int y, int w, int h, int color, Transform tr, long nowNs,
                                       boolean draws3DOrItem) {
        if (tr == null || w <= 0 || h <= 0) return;
        int rgb = (color == 0 || color == 0xFFFFFFFF) ? 0x38BDF8 : (color & 0x00FFFFFF);

        // Поднимаем пост-оверлей чуть выше по Z (над текстом +0.03f и над 3D-предметами/сущностями +210f),
        // чтобы shimmer / flash / glow / underline ВСЕГДА были видны поверх любых элементов!
        g.pose().pushPose();
        g.pose().translate(0f, 0f, draws3DOrItem ? 215.0f : 0.4f);
        try {
            float glowA = 0f;
            if ("glow".equals(hoverAnim) || "pulse".equals(hoverAnim) || "border_glow".equals(hoverAnim)) {
                glowA = Math.max(glowA, tr.hoverT);
            }
            if ("glow".equals(idleAnim)) {
                float pulse = 0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(tr.idlePhase * 3.0));
                glowA = Math.max(glowA, pulse);
            }
            if (glowA > 0.02f) {
                boolean strongBorder = "border_glow".equals(hoverAnim);
                int a = Math.min(255, Math.round(glowA * tr.alpha * (strongBorder ? 225f : 170f)));
                if (nanoVg) {
                    NanoVgEngine.nvgStrokeRoundedRect(g, x - 1f, y - 1f, w + 2f, h + 2f,
                            Math.min(6f, h * 0.35f), strongBorder ? 2.1f : 1.5f,
                            (a << 24) | rgb, ((a / 2) << 24) | 0xFFFFFF);
                } else {
                    int c = (a << 24) | rgb;
                    g.fill(x - 1, y - 1, x + w + 1, y, c);
                    g.fill(x - 1, y + h, x + w + 1, y + h + 1, c);
                    g.fill(x - 1, y, x, y + h, c);
                    g.fill(x + w, y, x + w + 1, y + h, c);
                }
            }

            if ("flash".equals(hoverAnim) && tr.hoverT > 0.05f) {
                int fa = Math.min(180, Math.round(tr.hoverT * (1f - Math.abs(tr.hoverT - 0.5f)) * 120f * tr.alpha));
                if (fa > 3) {
                    g.fill(x, y, x + w, y + h, (fa << 24) | 0xFFFFFF);
                }
            }

            if ("lift".equals(hoverAnim) && tr.hoverT > 0.05f) {
                int sa = Math.min(140, Math.round(tr.hoverT * 95f * tr.alpha));
                if (nanoVg) {
                    NanoVgEngine.nvgFillRoundedSolid(g, x + 2f, y + h + 1f, Math.max(2f, w - 4f), 3f, 1.5f, sa << 24);
                } else {
                    g.fill(x + 2, y + h + 1, x + w - 2, y + h + 3, sa << 24);
                }
            }

            if ("underline".equals(hoverAnim) && tr.hoverT > 0.02f) {
                int lw = Math.max(2, Math.round(w * easeOutCubic(tr.hoverT)));
                int lx = x + (w - lw) / 2;
                int a = Math.min(255, Math.round(tr.hoverT * 235f * tr.alpha));
                int c = (a << 24) | rgb;
                if (nanoVg) {
                    NanoVgEngine.nvgFillRoundedSolid(g, lx, y + h - 1.5f, lw, 2f, 1f, c);
                } else {
                    g.fill(lx, y + h - 1, lx + lw, y + h + 1, c);
                }
            }

            if ("shimmer".equals(hoverAnim) && tr.hoverT > 0.1f) {
                float cycle = ((nowNs / 1_000_000L) % 900L) / 900f;
                if (cycle <= 0.72f) {
                    drawShimmerSweep(g, x, y, w, h, cycle / 0.72f, tr.alpha * Math.min(1f, tr.hoverT * 1.4f));
                }
            } else if ("shimmer".equals(idleAnim)) {
                float cycle = ((nowNs / 1_000_000L) % 2100L) / 2100f;
                if (cycle <= 0.45f) {
                    drawShimmerSweep(g, x, y, w, h, cycle / 0.45f, tr.alpha);
                }
            }
        } finally {
            g.pose().popPose();
        }
    }

    public static void drawShimmerSweep(GuiGraphics g, int x, int y, int w, int h, float progress01) {
        drawShimmerSweep(g, x, y, w, h, progress01, 1.0f);
    }

    /**
     * Рисует плавный световой блик {@code shimmer} без {@code enableScissor} —
     * отсекая полосы математически в локальных координатах {@code [x, x + w]}.
     * Благодаря этому shimmer безупречно работает на масштабированном холсте GUI-редактора,
     * в HUD, в авто-масштабируемых экранах, при повороте элемента и на 3D World Screens!
     */
    public static void drawShimmerSweep(GuiGraphics g, int x, int y, int w, int h, float progress01, float alphaMul) {
        if (w <= 3 || h <= 3 || progress01 < 0f || progress01 > 1f || alphaMul <= 0.02f) return;
        int minX = x;
        int maxX = x + w;
        int bandW = Math.max(8, Math.min(34, w / 2));
        int sx = x - bandW + Math.round((w + bandW * 2) * progress01);

        // 3 мягкие полосы (край -> яркий центр -> край) — создают плавный световой градиент
        int s1 = sx;
        int s2 = sx + Math.max(2, bandW / 4);
        int s3 = sx + Math.max(4, (bandW * 3) / 4);
        int s4 = sx + bandW;

        int edgeA = Math.min(255, Math.round(0x28 * alphaMul));
        int coreA = Math.min(255, Math.round(0x5A * alphaMul));
        if (edgeA > 2) {
            fillClippedX(g, s1, y, s2, y + h, minX, maxX, (edgeA << 24) | 0xFFFFFF);
            fillClippedX(g, s3, y, s4, y + h, minX, maxX, (edgeA << 24) | 0xFFFFFF);
        }
        if (coreA > 2) {
            fillClippedX(g, s2, y, s3, y + h, minX, maxX, (coreA << 24) | 0xFFFFFF);
        }
    }

    private static void fillClippedX(GuiGraphics g, int x1, int y1, int x2, int y2, int minX, int maxX, int color) {
        int cx1 = Math.max(minX, x1);
        int cx2 = Math.min(maxX, x2);
        if (cx2 > cx1 && y2 > y1) {
            g.fill(cx1, y1, cx2, y2, color);
        }
    }

    public static ListGlideState updateListGlide(String listKey, int hoveredIdx,
                                                 float targetX, float targetY, float targetW, float targetH,
                                                 long nowMs, long nowNs) {
        ListGlideState st = LIST_STATES.computeIfAbsent(listKey, k -> {
            ListGlideState s = new ListGlideState();
            s.lastSeenNs = nowNs;
            return s;
        });
        float dt = st.lastSeenNs == 0L ? 0.016f
                : Math.max(0.001f, Math.min(0.06f, (nowNs - st.lastSeenNs) / 1_000_000_000f));
        st.lastSeenNs = nowNs;

        if (hoveredIdx >= 0 && targetW > 0f && targetH > 0f) {
            if (!st.initialized || st.alpha < 0.02f) {
                st.curX = targetX;
                st.curY = targetY;
                st.curW = targetW;
                st.curH = targetH;
                st.initialized = true;
            } else {
                st.curX = stepExp(st.curX, targetX, dt, 18f);
                st.curY = stepExp(st.curY, targetY, dt, 18f);
                st.curW = stepExp(st.curW, targetW, dt, 18f);
                st.curH = stepExp(st.curH, targetH, dt, 18f);
            }
            if (hoveredIdx != st.hoveredIdx) {
                st.rowEnterMs = nowMs;
            }
            st.alpha = stepExp(st.alpha, 1f, dt, 14f);
        } else {
            st.alpha = stepExp(st.alpha, 0f, dt, 12f);
            if (st.alpha < 0.01f) st.initialized = false;
        }
        st.hoveredIdx = hoveredIdx;
        return st;
    }

    public static float stepRowOffset(ListGlideState st, int rowIdx, float targetOffset, float dt) {
        if (st == null) return 0f;
        float cur = st.rowOffsets.getOrDefault(rowIdx, 0f);
        float next = stepExp(cur, targetOffset, dt, 14f);
        if (Math.abs(next) < 0.04f && Math.abs(targetOffset) < 0.01f) {
            st.rowOffsets.remove(rowIdx);
            return 0f;
        }
        st.rowOffsets.put(rowIdx, next);
        return next;
    }

    private static float stepExp(float cur, float target, float dt, float rate) {
        float k = 1f - (float) Math.exp(-rate * dt);
        return cur + (target - cur) * k;
    }

    public static float applyEase(float t, String ease) {
        t = clamp01(t);
        if (ease == null || ease.isEmpty() || "ease_out".equals(ease)) {
            return easeOutCubic(t);
        }
        return switch (ease) {
            case "linear" -> t;
            case "smooth" -> t * t * (3f - 2f * t);
            case "spring" -> easeOutBack(t);
            case "bounce" -> easeOutBounce(t);
            default -> easeOutCubic(t);
        };
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float clamp01Range(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float easeOutCubic(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    private static float easeOutBack(float t) {
        float u = clamp01(t) - 1f;
        float s = 1.70158f;
        return 1f + (s + 1f) * u * u * u + s * u * u;
    }

    private static float easeOutBounce(float x) {
        x = clamp01(x);
        float n1 = 7.5625f;
        float d1 = 2.75f;
        if (x < 1f / d1) {
            return n1 * x * x;
        } else if (x < 2f / d1) {
            x -= 1.5f / d1;
            return n1 * x * x + 0.75f;
        } else if (x < 2.5f / d1) {
            x -= 2.25f / d1;
            return n1 * x * x + 0.9375f;
        } else {
            x -= 2.625f / d1;
            return n1 * x * x + 0.984375f;
        }
    }
}
