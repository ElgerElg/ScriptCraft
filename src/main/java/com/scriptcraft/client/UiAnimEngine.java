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
            "none", "scale", "lift", "press", "slide_right", "slide_left", "slide_up", "slide_down",
            "glow", "border_glow", "neon_border", "shimmer", "scanline", "bounce", "heartbeat",
            "shake", "tilt", "pulse", "underline", "rubber", "wobble", "flash"
    );
    public static final List<String> ENTER_ANIMS = List.of(
            "none", "fade", "pop", "slide_up", "slide_down", "slide_left", "slide_right",
            "drop_in", "rise_in", "swing_in", "glitch_in",
            "zoom_in", "zoom_out", "bounce_in", "flip_in", "rotate_in", "expand_x", "expand_y"
    );
    public static final List<String> EXIT_ANIMS = List.of(
            "none", "fade_out", "shrink", "fly_up", "fly_down", "fly_left", "fly_right",
            "zoom_out", "rotate_out", "collapse"
    );
    public static final List<String> IDLE_ANIMS = List.of(
            "none", "float", "bob", "pulse", "heartbeat", "glow", "neon_border", "shimmer",
            "scanline", "stripes", "sway", "tilt_wave", "breathe", "blink", "spin", "jitter"
    );
    public static final List<String> LIST_ANIMS = List.of(
            "none", "glide", "accent_bar", "wave", "shimmer", "scanline", "pop",
            "slide_indent", "glow_row", "cascade", "stagger_pop"
    );
    public static final List<String> TEXT_ANIMS = List.of(
            "none", "typewriter", "typewriter_cursor", "decode", "wave",
            "rainbow", "glitch", "flicker", "fade_chars"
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
            String ease,
            float hoverAmp,
            float enterAmp,
            float exitAmp,
            float idleAmp,
            float animSpeed,
            float hoverSpeed,
            float idleSpeed,
            int hoverDelayMs,
            int exitDelayMs,
            int idleDelayMs,
            int animColor
    ) {
        public AnimConfig(String hoverAnim, String enterAnim, String exitAnim, String idleAnim,
                          int inMs, int outMs, int hoverMs, int delayMs, float amp, String ease) {
            this(hoverAnim, enterAnim, exitAnim, idleAnim, inMs, outMs, hoverMs, delayMs, amp, ease,
                    0f, 0f, 0f, 0f, 1.0f, 0f, 0f, -1, -1, -1, 0);
        }

        public AnimConfig(String hoverAnim, String enterAnim, String exitAnim, String idleAnim,
                          int inMs, int outMs, int hoverMs, int delayMs, float amp, String ease,
                          float hoverAmp, float enterAmp, float exitAmp, float idleAmp) {
            this(hoverAnim, enterAnim, exitAnim, idleAnim, inMs, outMs, hoverMs, delayMs, amp, ease,
                    hoverAmp, enterAmp, exitAmp, idleAmp, 1.0f, 0f, 0f, -1, -1, -1, 0);
        }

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
                    ScreenMeta.animEase(el),
                    ScreenMeta.hoverAnimAmp(el),
                    ScreenMeta.enterAnimAmp(el),
                    ScreenMeta.exitAnimAmp(el),
                    ScreenMeta.idleAnimAmp(el),
                    ScreenMeta.animSpeed(el),
                    ScreenMeta.hoverAnimSpeed(el),
                    ScreenMeta.idleAnimSpeed(el),
                    ScreenMeta.hoverAnimDelayMs(el),
                    ScreenMeta.exitAnimDelayMs(el),
                    ScreenMeta.idleAnimDelayMs(el),
                    ScreenMeta.animColor(el)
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
            float amp,
            float hoverAmp,
            float idleAmp,
            float hoverSpeed,
            float idleSpeed,
            boolean idleActive,
            int animColor
    ) {
        public static final Transform IDENTITY = new Transform(0f, 0f, 1f, 1f, 1f, 0f, 1f, 0f, 1f, 0f, 1f, 1f, 1f, 1f, 1f, true, 0);

        public Transform(float dx, float dy, float scale, float scaleX, float scaleY, float rotDeg, float alpha,
                         float hoverT, float enterT, float idlePhase, float amp) {
            this(dx, dy, scale, scaleX, scaleY, rotDeg, alpha, hoverT, enterT, idlePhase, amp, amp, amp, 1f, 1f, true, 0);
        }

        public Transform(float dx, float dy, float scale, float rotDeg, float alpha,
                         float hoverT, float enterT, float idlePhase) {
            this(dx, dy, scale, 1f, 1f, rotDeg, alpha, hoverT, enterT, idlePhase, 1f, 1f, 1f, 1f, 1f, true, 0);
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
        public long listOpenMs;
        public long lastSeenNs;
        public final Map<Integer, Float> rowOffsets = new ConcurrentHashMap<>();
    }

    private static final class TextAnimState {
        String lastText = "";
        long startMs;
        long lastSeenNs;
    }

    private static final Map<String, ElemState> ELEM_STATES = new ConcurrentHashMap<>();
    private static final Map<String, ListGlideState> LIST_STATES = new ConcurrentHashMap<>();
    private static final Map<String, TextAnimState> TEXT_STATES = new ConcurrentHashMap<>();

    public static void resetEnterTime(String key) {
        ElemState st = ELEM_STATES.get(key);
        if (st != null) {
            st.enterStartMs = System.currentTimeMillis();
        }
        TEXT_STATES.keySet().removeIf(k -> k.startsWith(key));
        LIST_STATES.keySet().removeIf(k -> k.startsWith("lst:") && k.contains(key));
    }

    public static void resetAllTextAnims() {
        TEXT_STATES.clear();
        for (ListGlideState st : LIST_STATES.values()) {
            st.listOpenMs = System.currentTimeMillis();
        }
    }

    public static void clearScreenStates(String prefix) {
        ELEM_STATES.keySet().removeIf(k -> k.startsWith(prefix));
        LIST_STATES.keySet().removeIf(k -> k.startsWith(prefix));
        TEXT_STATES.keySet().removeIf(k -> k.startsWith(prefix));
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

    public static String normalizeTextAnim(String raw) {
        if (raw == null) return "";
        String s = raw.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        if ("off".equals(s) || "none".equals(s) || s.isEmpty()) return "";
        s = switch (s) {
            case "typing", "type", "print" -> "typewriter";
            case "cursor", "terminal", "typing_cursor" -> "typewriter_cursor";
            case "matrix", "decrypt", "scramble", "cipher" -> "decode";
            case "neon", "neon_flicker" -> "flicker";
            case "drop_chars", "char_fade", "chars" -> "fade_chars";
            default -> s;
        };
        return TEXT_ANIMS.contains(s) ? s : "";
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
                cfg.hoverAmp(), cfg.enterAmp(), cfg.exitAmp(), cfg.idleAmp(),
                cfg.animSpeed(), cfg.hoverSpeed(), cfg.idleSpeed(),
                cfg.hoverDelayMs(), cfg.exitDelayMs(), cfg.idleDelayMs(), cfg.animColor(),
                nowMs, nowNs);
    }

    public static Transform compute(String key,
                                    String hoverAnim, String enterAnim, String exitAnim, String idleAnim,
                                    boolean hovered, boolean exiting, long elapsedExitMs,
                                    int inMs, int outMs, int hoverMs, int delayMs, float rawAmp, String ease,
                                    long nowMs, long nowNs) {
        return compute(key, hoverAnim, enterAnim, exitAnim, idleAnim,
                hovered, exiting, elapsedExitMs, inMs, outMs, hoverMs, delayMs, rawAmp, ease,
                0f, 0f, 0f, 0f, 1.0f, 0f, 0f, -1, -1, -1, 0, nowMs, nowNs);
    }

    public static Transform compute(String key,
                                    String hoverAnim, String enterAnim, String exitAnim, String idleAnim,
                                    boolean hovered, boolean exiting, long elapsedExitMs,
                                    int inMs, int outMs, int hoverMs, int delayMs, float rawAmp, String ease,
                                    float hoverAmpRaw, float enterAmpRaw, float exitAmpRaw, float idleAmpRaw,
                                    long nowMs, long nowNs) {
        return compute(key, hoverAnim, enterAnim, exitAnim, idleAnim,
                hovered, exiting, elapsedExitMs, inMs, outMs, hoverMs, delayMs, rawAmp, ease,
                hoverAmpRaw, enterAmpRaw, exitAmpRaw, idleAmpRaw,
                1.0f, 0f, 0f, -1, -1, -1, 0, nowMs, nowNs);
    }

    public static Transform compute(String key,
                                    String hoverAnim, String enterAnim, String exitAnim, String idleAnim,
                                    boolean hovered, boolean exiting, long elapsedExitMs,
                                    int inMs, int outMs, int hoverMs, int delayMs, float rawAmp, String ease,
                                    float hoverAmpRaw, float enterAmpRaw, float exitAmpRaw, float idleAmpRaw,
                                    float animSpeedRaw, float hoverSpeedRaw, float idleSpeedRaw,
                                    int hoverDelayRaw, int exitDelayRaw, int idleDelayRaw, int animColor,
                                    long nowMs, long nowNs) {
        boolean hasHover = hoverAnim != null && !hoverAnim.isEmpty();
        boolean hasEnter = enterAnim != null && !enterAnim.isEmpty();
        boolean hasExit = exiting && exitAnim != null && !exitAnim.isEmpty();
        boolean hasIdle = idleAnim != null && !idleAnim.isEmpty();
        float amp = clamp01Range(rawAmp <= 0f ? 1f : rawAmp, 0.1f, 3.0f);
        float hAmp = hoverAmpRaw > 0.01f ? clamp01Range(hoverAmpRaw, 0.1f, 3.0f) : amp;
        float enAmp = enterAmpRaw > 0.01f ? clamp01Range(enterAmpRaw, 0.1f, 3.0f) : amp;
        float exAmp = exitAmpRaw > 0.01f ? clamp01Range(exitAmpRaw, 0.1f, 3.0f) : amp;
        float idAmp = idleAmpRaw > 0.01f ? clamp01Range(idleAmpRaw, 0.1f, 3.0f) : amp;
        float baseSpd = clamp01Range(animSpeedRaw <= 0f ? 1f : animSpeedRaw, 0.1f, 5.0f);
        float hSpd = hoverSpeedRaw > 0.01f ? clamp01Range(hoverSpeedRaw, 0.1f, 5.0f) : baseSpd;
        float iSpd = idleSpeedRaw > 0.01f ? clamp01Range(idleSpeedRaw, 0.1f, 5.0f) : baseSpd;
        int effHoverDelay = hoverDelayRaw >= 0 ? Math.min(5000, hoverDelayRaw) : 0;
        int effExitDelay = exitDelayRaw >= 0 ? Math.min(5000, exitDelayRaw) : 0;
        int effIdleDelay = idleDelayRaw >= 0 ? Math.min(5000, idleDelayRaw) : Math.max(0, delayMs);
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

        boolean hoverReady = hovered && hasHover && !exiting
                && (effHoverDelay <= 0 || (nowMs - st.hoverStartedMs) >= effHoverDelay);
        float effHoverMs = Math.max(15f, (hoverMs > 0 ? hoverMs : DEFAULT_HOVER_MS) / hSpd);
        float hoverRate = 1000f / effHoverMs;
        float hoverTarget = hoverReady ? 1f : 0f;
        st.hoverT = stepExp(st.hoverT, hoverTarget, dt, hoverRate);
        float ht = st.hoverT;
        float easedHt = applyEase(ht, ease);

        float dx = 0f, dy = 0f, scale = 1f, scaleX = 1f, scaleY = 1f, rot = 0f, alpha = 1f;

        // 1. Hover transform
        if (hasHover && ht > 0.001f) {
            float hoverElapsed = Math.max(0f, (nowMs - st.hoverStartedMs - effHoverDelay) / 1000f) * hSpd;
            switch (hoverAnim) {
                case "scale" -> scale += 0.07f * hAmp * easedHt;
                case "lift" -> {
                    dy -= 2.5f * hAmp * easedHt;
                    scale += 0.025f * hAmp * easedHt;
                }
                case "press" -> {
                    dy += 1.6f * hAmp * easedHt;
                    scale -= 0.045f * hAmp * easedHt;
                }
                case "heartbeat" -> {
                    float ph = (hoverElapsed * 1.4f) % 1.0f;
                    float beat = ph < 0.18f ? (float) Math.sin((ph / 0.18f) * Math.PI)
                            : (ph >= 0.24f && ph < 0.42f ? (float) Math.sin(((ph - 0.24f) / 0.18f) * Math.PI) * 0.72f : 0f);
                    scale += 0.085f * hAmp * beat * ht;
                }
                case "slide_right" -> dx += 4.5f * hAmp * easedHt;
                case "slide_left" -> dx -= 4.5f * hAmp * easedHt;
                case "slide_up" -> dy -= 3.5f * hAmp * easedHt;
                case "slide_down" -> dy += 3.5f * hAmp * easedHt;
                case "bounce" -> {
                    float w = (float) Math.abs(Math.sin(hoverElapsed * 7.2)) * ht;
                    dy -= 4.5f * hAmp * w;
                    scale += 0.03f * hAmp * w;
                }
                case "shake" -> {
                    float decay = Math.max(0f, 1f - hoverElapsed * 1.9f) * ht;
                    dx += (float) Math.sin(hoverElapsed * 44f) * 3.5f * hAmp * decay;
                }
                case "tilt" -> rot += 3.2f * hAmp * easedHt;
                case "pulse" -> {
                    float p = 0.5f + 0.5f * (float) Math.sin(hoverElapsed * 5.8f);
                    scale += (0.04f + 0.045f * p) * hAmp * ht;
                }
                case "rubber" -> {
                    float t = Math.min(1f, hoverElapsed * 1.6f);
                    float w = (float) Math.sin(t * Math.PI * 3.0) * (1f - t) * ht;
                    scaleX += 0.14f * hAmp * w;
                    scaleY -= 0.10f * hAmp * w;
                }
                case "wobble" -> {
                    float t = Math.min(1f, hoverElapsed * 1.8f);
                    float w = (float) Math.sin(t * Math.PI * 3.5) * (1f - t) * ht;
                    rot += 5.0f * hAmp * w;
                    dx += 3.0f * hAmp * w;
                }
                case "glow", "border_glow", "neon_border", "shimmer", "scanline", "underline", "flash" -> scale += 0.02f * hAmp * easedHt;
            }
        }

        // 2. Entrance animation
        float enterT = 1f;
        long sinceStart = Math.max(0L, nowMs - st.enterStartMs);
        if (hasEnter && delayMs > 0 && sinceStart < delayMs) {
            enterT = 0f;
            alpha = 0f;
        } else if (!hasEnter && !hasIdle && delayMs > 0 && sinceStart < delayMs) {
            enterT = 0f;
            alpha = 0f;
        } else if (hasEnter) {
            float dur = Math.max(20f, (inMs > 0 ? inMs : DEFAULT_IN_MS) / baseSpd);
            float raw = Math.min(1f, Math.max(0f, (sinceStart - Math.max(0, delayMs)) / dur));
            enterT = raw;
            if (raw < 1f) {
                float e = applyEase(raw, ease);
                float inv = 1f - e;
                switch (enterAnim) {
                    case "fade" -> alpha *= clamp01(e);
                    case "pop" -> {
                        float sp = easeOutBack(raw);
                        alpha *= Math.min(1f, raw * 2.5f);
                        scale *= Math.max(0.05f, 1f - 0.28f * enAmp + 0.28f * enAmp * sp);
                    }
                    case "slide_up" -> {
                        alpha *= clamp01(e);
                        dy += 18f * enAmp * inv;
                    }
                    case "slide_down" -> {
                        alpha *= clamp01(e);
                        dy -= 18f * enAmp * inv;
                    }
                    case "slide_left" -> {
                        alpha *= clamp01(e);
                        dx += 24f * enAmp * inv;
                    }
                    case "slide_right" -> {
                        alpha *= clamp01(e);
                        dx -= 24f * enAmp * inv;
                    }
                    case "zoom_in" -> {
                        alpha *= clamp01(e);
                        scale *= Math.max(0.05f, 1f - 0.65f * Math.min(1.45f, enAmp) * inv);
                    }
                    case "zoom_out" -> {
                        alpha *= clamp01(e);
                        scale *= (1f + 0.55f * enAmp * inv);
                    }
                    case "bounce_in" -> {
                        float b = easeOutBounce(raw);
                        alpha *= Math.min(1f, raw * 2.8f);
                        float dScale = Math.min(0.92f, 0.55f * enAmp);
                        scale *= Math.max(0.08f, (1f - dScale) + dScale * b);
                    }
                    case "flip_in" -> {
                        alpha *= Math.min(1f, raw * 2.4f);
                        scaleX *= Math.max(0.05f, 1f - Math.min(0.95f, 0.95f * enAmp) * inv);
                    }
                    case "rotate_in" -> {
                        alpha *= clamp01(e);
                        scale *= Math.max(0.1f, 1f - Math.min(0.85f, 0.4f * enAmp) * inv);
                        rot -= 22f * enAmp * inv;
                    }
                    case "expand_x" -> {
                        alpha *= Math.min(1f, raw * 2.6f);
                        scaleX *= Math.max(0.04f, 1f - Math.min(0.96f, 0.96f * enAmp) * inv);
                    }
                    case "expand_y" -> {
                        alpha *= Math.min(1f, raw * 2.6f);
                        scaleY *= Math.max(0.04f, 1f - Math.min(0.96f, 0.96f * enAmp) * inv);
                    }
                    case "drop_in" -> {
                        float b = easeOutBounce(raw);
                        alpha *= Math.min(1f, raw * 2.8f);
                        dy -= 26f * enAmp * (1f - b);
                    }
                    case "rise_in" -> {
                        float sp = easeOutBack(raw);
                        alpha *= Math.min(1f, raw * 2.4f);
                        dy += 20f * enAmp * (1f - sp);
                        scale *= (0.85f + 0.15f * clamp01(e));
                    }
                    case "swing_in" -> {
                        alpha *= clamp01(e);
                        dx -= 22f * enAmp * inv;
                        rot -= 16f * enAmp * inv;
                    }
                    case "glitch_in" -> {
                        alpha *= raw < 0.18f ? 0.35f : clamp01(raw * 1.4f);
                        float gWave = (float) Math.sin(raw * 48.0) * (1f - raw);
                        dx += gWave * 6.5f * enAmp;
                        scaleX *= (1f + gWave * 0.18f * enAmp);
                    }
                }
            }
        }

        // 3. Exit / Fly-out animation
        if (hasExit && elapsedExitMs >= effExitDelay) {
            float durOut = Math.max(20f, (outMs > 0 ? outMs : DEFAULT_OUT_MS) / baseSpd);
            float rawOut = Math.min(1f, Math.max(0f, (elapsedExitMs - effExitDelay) / durOut));
            float p = applyEase(rawOut, ease);
            switch (exitAnim) {
                case "fade_out" -> alpha *= clamp01(1f - p);
                case "shrink" -> {
                    alpha *= clamp01(1f - p * 1.05f);
                    scale *= Math.max(0.05f, 1f - 0.72f * Math.min(1.3f, exAmp) * p);
                }
                case "fly_up" -> {
                    alpha *= clamp01(1f - p);
                    dy -= 24f * exAmp * p;
                }
                case "fly_down" -> {
                    alpha *= clamp01(1f - p);
                    dy += 24f * exAmp * p;
                }
                case "fly_left" -> {
                    alpha *= clamp01(1f - p);
                    dx -= 30f * exAmp * p;
                }
                case "fly_right" -> {
                    alpha *= clamp01(1f - p);
                    dx += 30f * exAmp * p;
                }
                case "zoom_out" -> {
                    alpha *= clamp01(1f - p);
                    scale *= (1f + 0.55f * exAmp * p);
                }
                case "rotate_out" -> {
                    alpha *= clamp01(1f - p);
                    scale *= Math.max(0.1f, 1f - 0.5f * Math.min(1.6f, exAmp) * p);
                    rot += 24f * exAmp * p;
                }
                case "collapse" -> {
                    alpha *= clamp01(1f - p * 1.15f);
                    scaleY *= Math.max(0.02f, 1f - Math.min(0.98f, 0.98f * exAmp) * p);
                }
            }
        }

        // 4. Continuous idle loop (учитывает idleSpeed/animSpeed и idleDelayMs/delayMs!)
        boolean idleActive = hasIdle && !exiting && sinceStart >= effIdleDelay;
        float idlePhase = idleActive ? (float) (((sinceStart - effIdleDelay) / 1000.0) * iSpd) : 0f;
        if (idleActive) {
            switch (idleAnim) {
                case "float" -> dy += (float) Math.sin(idlePhase * 2.4) * 2.2f * idAmp;
                case "bob" -> dy -= (float) Math.abs(Math.sin(idlePhase * 3.2)) * 3.4f * idAmp;
                case "pulse" -> {
                    float s = 0.5f + 0.5f * (float) Math.sin(idlePhase * 3.1);
                    scale += s * 0.045f * idAmp;
                }
                case "heartbeat" -> {
                    float ph = (idlePhase * 0.95f) % 1.0f;
                    float beat = ph < 0.14f ? (float) Math.sin((ph / 0.14f) * Math.PI)
                            : (ph >= 0.20f && ph < 0.34f ? (float) Math.sin(((ph - 0.20f) / 0.14f) * Math.PI) * 0.68f : 0f);
                    scale += beat * 0.075f * idAmp;
                }
                case "sway" -> rot += (float) Math.sin(idlePhase * 1.9) * 2.4f * idAmp;
                case "tilt_wave" -> {
                    rot += (float) Math.sin(idlePhase * 2.3) * 3.4f * idAmp;
                    scale += (float) Math.cos(idlePhase * 2.3) * 0.025f * idAmp;
                }
                case "breathe" -> {
                    float s = 0.5f + 0.5f * (float) Math.sin(idlePhase * 1.8);
                    scale += s * 0.035f * idAmp;
                    float depth = Math.min(0.55f, 0.16f * idAmp);
                    alpha *= ((1f - depth) + depth * s);
                }
                case "blink" -> {
                    float s = 0.5f + 0.5f * (float) Math.sin(idlePhase * 5.0);
                    float depth = Math.min(0.92f, 0.65f * idAmp);
                    alpha *= ((1f - depth) + depth * s);
                }
                case "spin" -> rot += (idlePhase * 70f * idAmp) % 360f;
                case "jitter" -> {
                    dx += (float) Math.sin(idlePhase * 37.0) * 1.1f * idAmp;
                    dy += (float) Math.cos(idlePhase * 43.0) * 1.1f * idAmp;
                }
                default -> {
                }
            }
        }

        return new Transform(dx, dy, scale, scaleX, scaleY, rot, Math.max(0f, Math.min(1f, alpha)),
                ht, enterT, idlePhase, amp, hAmp, idAmp, hSpd, iSpd, idleActive, animColor);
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
        boolean hasCustomColor = tr.animColor != 0;
        int customAlpha = hasCustomColor ? ((tr.animColor >>> 24) & 0xFF) : 255;
        float customAlphaMul = hasCustomColor && customAlpha > 0 ? (customAlpha / 255f) : 1.0f;
        int rgb = hasCustomColor
                ? (tr.animColor & 0x00FFFFFF)
                : ((color == 0 || color == 0xFFFFFFFF) ? 0x38BDF8 : (color & 0x00FFFFFF));
        int shimmerRgb = hasCustomColor ? (tr.animColor & 0x00FFFFFF) : 0xFFFFFF;
        float hSpd = Math.max(0.1f, tr.hoverSpeed <= 0f ? 1f : tr.hoverSpeed);
        float iSpd = Math.max(0.1f, tr.idleSpeed <= 0f ? 1f : tr.idleSpeed);
        float hAmp = Math.max(0.1f, tr.hoverAmp <= 0f ? tr.amp : tr.hoverAmp);
        float iAmp = Math.max(0.1f, tr.idleAmp <= 0f ? tr.amp : tr.idleAmp);
        boolean idleOn = tr.idleActive;

        // Поднимаем пост-оверлей чуть выше по Z (над текстом +0.03f и над 3D-предметами/сущностями +210f),
        // чтобы shimmer / flash / glow / underline ВСЕГДА были видны поверх любых элементов!
        g.pose().pushPose();
        g.pose().translate(0f, 0f, draws3DOrItem ? 215.0f : 0.4f);
        try {
            float glowA = 0f;
            float glowAmp = 1f;
            if ("glow".equals(hoverAnim) || "pulse".equals(hoverAnim) || "border_glow".equals(hoverAnim)) {
                glowA = Math.max(glowA, tr.hoverT);
                glowAmp = hAmp;
            }
            if ("glow".equals(idleAnim) && idleOn) {
                float pulse = 0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(tr.idlePhase * 3.0));
                if (pulse > glowA) {
                    glowA = pulse;
                    glowAmp = iAmp;
                }
            }
            if (glowA > 0.02f) {
                boolean strongBorder = "border_glow".equals(hoverAnim);
                int a = Math.min(255, Math.round(glowA * tr.alpha * customAlphaMul * (strongBorder ? 225f : 170f) * Math.min(1.5f, glowAmp)));
                float strokeW = (strongBorder ? 2.1f : 1.5f) * Math.max(0.6f, Math.min(2.2f, glowAmp));
                if (nanoVg) {
                    NanoVgEngine.nvgStrokeRoundedRect(g, x - 1f, y - 1f, w + 2f, h + 2f,
                            Math.min(6f, h * 0.35f), strokeW,
                            (a << 24) | rgb, ((a / 2) << 24) | shimmerRgb);
                } else {
                    int c = (a << 24) | rgb;
                    g.fill(x - 1, y - 1, x + w + 1, y, c);
                    g.fill(x - 1, y + h, x + w + 1, y + h + 1, c);
                    g.fill(x - 1, y, x, y + h, c);
                    g.fill(x + w, y, x + w + 1, y + h, c);
                }
            }

            if ("flash".equals(hoverAnim) && tr.hoverT > 0.05f) {
                int fa = Math.min(210, Math.round(tr.hoverT * (1f - Math.abs(tr.hoverT - 0.5f)) * 120f * hAmp * tr.alpha * customAlphaMul));
                if (fa > 3) {
                    g.fill(x, y, x + w, y + h, (fa << 24) | shimmerRgb);
                }
            }

            if ("lift".equals(hoverAnim) && tr.hoverT > 0.05f) {
                int sa = Math.min(160, Math.round(tr.hoverT * 95f * Math.min(1.6f, hAmp) * tr.alpha));
                if (nanoVg) {
                    NanoVgEngine.nvgFillRoundedSolid(g, x + 2f, y + h + 1f, Math.max(2f, w - 4f), 3f, 1.5f, sa << 24);
                } else {
                    g.fill(x + 2, y + h + 1, x + w - 2, y + h + 3, sa << 24);
                }
            }

            if ("underline".equals(hoverAnim) && tr.hoverT > 0.02f) {
                int lw = Math.max(2, Math.round(w * easeOutCubic(tr.hoverT)));
                int lx = x + (w - lw) / 2;
                int a = Math.min(255, Math.round(tr.hoverT * 235f * tr.alpha * customAlphaMul));
                float thick = Math.max(1.2f, Math.min(5f, 2f * hAmp));
                int c = (a << 24) | rgb;
                if (nanoVg) {
                    NanoVgEngine.nvgFillRoundedSolid(g, lx, y + h - thick + 0.5f, lw, thick, thick * 0.5f, c);
                } else {
                    int ti = Math.max(1, Math.round(thick));
                    g.fill(lx, y + h - ti + 1, lx + lw, y + h + 1, c);
                }
            }

            if ("shimmer".equals(hoverAnim) && tr.hoverT > 0.1f) {
                long period = Math.max(180L, Math.round(900.0 / hSpd));
                float cycle = ((nowNs / 1_000_000L) % period) / (float) period;
                if (cycle <= 0.72f) {
                    drawShimmerSweep(g, x, y, w, h, cycle / 0.72f,
                            tr.alpha * customAlphaMul * Math.min(1.6f, tr.hoverT * 1.4f * hAmp), shimmerRgb);
                }
            } else if ("shimmer".equals(idleAnim) && idleOn) {
                long period = Math.max(300L, Math.round(2100.0 / iSpd));
                float cycle = ((nowNs / 1_000_000L) % period) / (float) period;
                if (cycle <= 0.45f) {
                    drawShimmerSweep(g, x, y, w, h, cycle / 0.45f,
                            tr.alpha * customAlphaMul * Math.min(1.6f, iAmp), shimmerRgb);
                }
            }

            if (("scanline".equals(hoverAnim) && tr.hoverT > 0.08f) || ("scanline".equals(idleAnim) && idleOn)) {
                boolean byHover = "scanline".equals(hoverAnim) && tr.hoverT > 0.08f;
                float mul = byHover ? Math.min(1.5f, tr.hoverT * 1.2f * hAmp) : Math.min(1.5f, iAmp);
                float spd = byHover ? hSpd : iSpd;
                long period = Math.max(220L, Math.round(1600.0 / spd));
                float prog = ((nowNs / 1_000_000L) % period) / (float) period;
                drawScanline(g, x, y, w, h, prog, rgb, tr.alpha * customAlphaMul * mul);
            }

            if (("neon_border".equals(hoverAnim) && tr.hoverT > 0.05f) || ("neon_border".equals(idleAnim) && idleOn)) {
                boolean byHover = "neon_border".equals(hoverAnim) && tr.hoverT > 0.05f;
                float mul = byHover ? (tr.hoverT * Math.min(1.4f, hAmp)) : Math.min(1.4f, iAmp);
                float spd = byHover ? hSpd : iSpd;
                long period = Math.max(350L, Math.round(3200.0 / spd));
                float phase = ((nowNs / 1_000_000L) % period) / (float) period;
                int neonRgb, neonRgb2;
                if (hasCustomColor) {
                    float[] hsb = java.awt.Color.RGBtoHSB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, null);
                    float wave = (float) Math.sin(phase * Math.PI * 2.0);
                    float h1 = (hsb[0] + wave * 0.06f + 1.0f) % 1.0f;
                    float h2 = (hsb[0] - wave * 0.08f + 1.0f) % 1.0f;
                    neonRgb = java.awt.Color.HSBtoRGB(h1, Math.max(0.55f, hsb[1]), Math.max(0.75f, hsb[2])) & 0x00FFFFFF;
                    neonRgb2 = java.awt.Color.HSBtoRGB(h2, Math.max(0.35f, hsb[1] * 0.7f), 1.0f) & 0x00FFFFFF;
                } else {
                    neonRgb = java.awt.Color.HSBtoRGB(phase, 0.85f, 1.0f) & 0x00FFFFFF;
                    neonRgb2 = java.awt.Color.HSBtoRGB((phase + 0.28f) % 1.0f, 0.85f, 1.0f) & 0x00FFFFFF;
                }
                int na = Math.min(255, Math.round(215f * tr.alpha * customAlphaMul * mul));
                if (na > 4) {
                    if (nanoVg) {
                        NanoVgEngine.nvgStrokeRoundedRect(g, x - 1f, y - 1f, w + 2f, h + 2f,
                                Math.min(6f, h * 0.35f), 1.8f, (na << 24) | neonRgb, (na << 24) | neonRgb2);
                    } else {
                        int c1 = (na << 24) | neonRgb;
                        int c2 = (na << 24) | neonRgb2;
                        g.fill(x - 1, y - 1, x + w + 1, y, c1);
                        g.fill(x - 1, y + h, x + w + 1, y + h + 1, c2);
                        g.fill(x - 1, y, x, y + h, c1);
                        g.fill(x + w, y, x + w + 1, y + h, c2);
                    }
                }
            }

            if ("stripes".equals(idleAnim) && idleOn) {
                drawAnimatedStripes(g, x, y, w, h, nowNs / 1_000_000L, tr.alpha * customAlphaMul * Math.min(0.65f, 0.24f * iAmp), iSpd, shimmerRgb);
            }
        } finally {
            g.pose().popPose();
        }
    }

    public static void drawShimmerSweep(GuiGraphics g, int x, int y, int w, int h, float progress01) {
        drawShimmerSweep(g, x, y, w, h, progress01, 1.0f, 0xFFFFFF);
    }

    public static void drawShimmerSweep(GuiGraphics g, int x, int y, int w, int h, float progress01, float alphaMul) {
        drawShimmerSweep(g, x, y, w, h, progress01, alphaMul, 0xFFFFFF);
    }

    /**
     * Рисует плавный световой блик {@code shimmer} без {@code enableScissor} —
     * отсекая полосы математически в локальных координатах {@code [x, x + w]}.
     * Благодаря этому shimmer безупречно работает на масштабированном холсте GUI-редактора,
     * в HUD, в авто-масштабируемых экранах, при повороте элемента и на 3D World Screens!
     */
    public static void drawShimmerSweep(GuiGraphics g, int x, int y, int w, int h, float progress01, float alphaMul, int rgb) {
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

        int cleanRgb = rgb & 0x00FFFFFF;
        int edgeA = Math.min(255, Math.round(0x28 * alphaMul));
        int coreA = Math.min(255, Math.round(0x5A * alphaMul));
        if (edgeA > 2) {
            fillClippedX(g, s1, y, s2, y + h, minX, maxX, (edgeA << 24) | cleanRgb);
            fillClippedX(g, s3, y, s4, y + h, minX, maxX, (edgeA << 24) | cleanRgb);
        }
        if (coreA > 2) {
            fillClippedX(g, s2, y, s3, y + h, minX, maxX, (coreA << 24) | cleanRgb);
        }
    }

    private static void fillClippedX(GuiGraphics g, int x1, int y1, int x2, int y2, int minX, int maxX, int color) {
        int cx1 = Math.max(minX, x1);
        int cx2 = Math.min(maxX, x2);
        if (cx2 > cx1 && y2 > y1) {
            g.fill(cx1, y1, cx2, y2, color);
        }
    }

    /** Бегущий горизонтальный сканирующий луч (scanline) без scissor — работает в 2D, HUD и 3D World Screens. */
    public static void drawScanline(GuiGraphics g, int x, int y, int w, int h, float prog01, int rgb, float alphaMul) {
        if (w <= 2 || h <= 2 || alphaMul <= 0.02f) return;
        int sy = y + Math.round(clamp01(prog01) * Math.max(1, h - 1));
        int coreA = Math.min(255, Math.round(160f * alphaMul));
        int glowA = Math.min(255, Math.round(52f * alphaMul));
        if (glowA > 2) {
            if (sy - 2 >= y) g.fill(x, sy - 2, x + w, sy, (glowA << 24) | (rgb & 0x00FFFFFF));
            if (sy + 1 < y + h) g.fill(x, sy + 1, x + w, Math.min(y + h, sy + 3), (glowA << 24) | (rgb & 0x00FFFFFF));
        }
        if (coreA > 2 && sy >= y && sy < y + h) {
            g.fill(x, sy, x + w, sy + 1, (coreA << 24) | 0xFFFFFF);
        }
    }

    /** Мягкие бегущие вертикальные/диагональные световые полосы (идеально для прогресс-баров и панелей). */
    public static void drawAnimatedStripes(GuiGraphics g, int x, int y, int w, int h, long nowMs, float alphaMul) {
        drawAnimatedStripes(g, x, y, w, h, nowMs, alphaMul, 1.0f, 0xFFFFFF);
    }

    public static void drawAnimatedStripes(GuiGraphics g, int x, int y, int w, int h, long nowMs, float alphaMul,
                                           float speedMult, int rgb) {
        if (w <= 4 || h <= 2 || alphaMul <= 0.02f) return;
        int a = Math.min(255, Math.round(255f * alphaMul));
        if (a <= 2) return;
        int col = (a << 24) | (rgb & 0x00FFFFFF);
        int pitch = 14;
        int stripeW = 5;
        float effSpd = Math.max(0.1f, Math.min(5.0f, speedMult <= 0f ? 1f : speedMult));
        int shift = (int) (Math.floor((nowMs * effSpd) / 45.0) % pitch);
        for (int sx = x - pitch + shift; sx < x + w; sx += pitch) {
            fillClippedX(g, sx, y, sx + stripeW, y + h, x, x + w, col);
        }
    }

    // =========================================================================
    // Текстовые анимации (typewriter, typewriter_cursor, decode, wave, rainbow, glitch, flicker, fade_chars)
    // Полностью поддерживают цвета &, &#HEX, <rgb(...)> и кастомные .ttf/.otf шрифты!
    // =========================================================================

    private static final char[] DECODE_GLYPHS = "#%&@$01/\\<>[]*+=~?".toCharArray();

    private static long textElapsedMs(String key, String text, boolean resetOnChange, long nowMs, long nowNs) {
        TextAnimState st = TEXT_STATES.computeIfAbsent(key, k -> {
            TextAnimState s = new TextAnimState();
            s.lastText = text;
            s.startMs = nowMs;
            s.lastSeenNs = nowNs;
            return s;
        });
        if ((st.lastSeenNs != 0L && (nowNs - st.lastSeenNs) > 450_000_000L)
                || (resetOnChange && !text.equals(st.lastText))) {
            st.lastText = text;
            st.startMs = nowMs;
        }
        st.lastSeenNs = nowNs;
        return Math.max(0L, nowMs - st.startMs);
    }

    /** Рисует выровненный многострочный текст с текстовой анимацией. */
    public static void drawAnimatedAlignedText(GuiGraphics g, net.minecraft.client.gui.Font mcFont,
                                               @org.jetbrains.annotations.Nullable String fontId, int fontSize,
                                               String text, int x, int y, int boxW, int boxH,
                                               byte hAlign, byte vAlign, int wrapW, int argb, boolean shadow,
                                               String animKey, String rawTextAnim, float speed, boolean loop, float amp) {
        drawAnimatedAlignedText(g, mcFont, fontId, fontSize, text, x, y, boxW, boxH, hAlign, vAlign, wrapW, argb, shadow,
                animKey, rawTextAnim, speed, loop, amp, 0, 0);
    }

    public static void drawAnimatedAlignedText(GuiGraphics g, net.minecraft.client.gui.Font mcFont,
                                               @org.jetbrains.annotations.Nullable String fontId, int fontSize,
                                               String text, int x, int y, int boxW, int boxH,
                                               byte hAlign, byte vAlign, int wrapW, int argb, boolean shadow,
                                               String animKey, String rawTextAnim, float speed, boolean loop, float amp,
                                               int delayMs, int animColor) {
        if (text == null || text.isEmpty()) return;
        String anim = normalizeTextAnim(rawTextAnim);
        if (anim.isEmpty()) {
            NanoVgEngine.drawAlignedText(g, mcFont, fontId, fontSize, text, x, y, boxW, boxH, hAlign, vAlign, wrapW, argb, shadow);
            return;
        }
        List<String> lines = NanoVgEngine.wrapLines(mcFont, fontId, fontSize, text, wrapW > 0 ? wrapW : 0);
        int lh = NanoVgEngine.lineHeight(mcFont, fontId, fontSize);
        int step = lh + 2;
        int totalH = Math.max(lh, lines.size() * step - 2);
        int startY = switch (vAlign) {
            case ScreenMeta.VALIGN_BOTTOM -> y + Math.max(0, boxH - totalH);
            case ScreenMeta.VALIGN_MIDDLE -> y + (boxH - totalH) / 2;
            default -> y;
        };
        // Для посимвольных вступительных анимаций (typewriter/decode/fade_chars) считаем единый прогресс на все строки
        int totalChars = 0;
        int[] lineCharCounts = new int[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            int cnt = com.scriptcraft.util.TextFormat.stripAllFormatting(lines.get(i)).length();
            lineCharCounts[i] = cnt;
            totalChars += cnt;
        }
        int charOffset = 0;
        for (int i = 0; i < lines.size(); i++) {
            String ln = lines.get(i);
            int lw = NanoVgEngine.measureWidth(mcFont, fontId, fontSize, ln);
            int lx = switch (hAlign) {
                case ScreenMeta.ALIGN_RIGHT -> x + Math.max(0, boxW - lw);
                case ScreenMeta.ALIGN_CENTER -> x + (boxW - lw) / 2;
                default -> x;
            };
            drawAnimatedTextLineInternal(g, mcFont, fontId, fontSize, ln, lx, startY + i * step, argb, shadow,
                    animKey, text, anim, speed, loop, amp, delayMs, animColor, charOffset, Math.max(1, totalChars));
            charOffset += lineCharCounts[i];
        }
    }

    /** Рисует заранее разбитые строки с произвольным межстрочным интервалом и единым прогрессом текстовой анимации. */
    public static void drawAnimatedLines(GuiGraphics g, net.minecraft.client.gui.Font mcFont,
                                         @org.jetbrains.annotations.Nullable String fontId, int fontSize,
                                         List<String> lines, int[] lineWidths, int maxLineW, int lineH, int lineGap,
                                         byte align, int argb, boolean shadow,
                                         String animKey, String rawTextAnim, float speed, boolean loop, float amp) {
        if (lines == null || lines.isEmpty()) return;
        String anim = normalizeTextAnim(rawTextAnim);
        int ly = 0;
        if (anim.isEmpty()) {
            for (int i = 0; i < lines.size(); i++) {
                int lx = switch (align) {
                    case 0 -> 0;
                    case 2 -> maxLineW - lineWidths[i];
                    default -> (maxLineW - lineWidths[i]) / 2;
                };
                NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, lines.get(i), lx, ly, argb, shadow);
                ly += lineH + lineGap;
            }
            return;
        }
        String wholeText = String.join("\n", lines);
        int totalChars = 0;
        int[] counts = new int[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            int cnt = com.scriptcraft.util.TextFormat.stripAllFormatting(lines.get(i)).length();
            counts[i] = cnt;
            totalChars += cnt;
        }
        int charOffset = 0;
        for (int i = 0; i < lines.size(); i++) {
            int lx = switch (align) {
                case 0 -> 0;
                case 2 -> maxLineW - lineWidths[i];
                default -> (maxLineW - lineWidths[i]) / 2;
            };
            drawAnimatedTextLineInternal(g, mcFont, fontId, fontSize, lines.get(i), lx, ly, argb, shadow,
                    animKey, wholeText, anim, speed, loop, amp, 0, 0, charOffset, Math.max(1, totalChars));
            charOffset += counts[i];
            ly += lineH + lineGap;
        }
    }

    /** Рисует одну строку текста с текстовой анимацией (используется для text, button, bar, list row и превью). */
    public static void drawAnimatedTextLine(GuiGraphics g, net.minecraft.client.gui.Font mcFont,
                                            @org.jetbrains.annotations.Nullable String fontId, int fontSize,
                                            String text, int x, int y, int argb, boolean shadow,
                                            String animKey, String rawTextAnim, float speed, boolean loop, float amp) {
        drawAnimatedTextLine(g, mcFont, fontId, fontSize, text, x, y, argb, shadow, animKey, rawTextAnim, speed, loop, amp, 0, 0);
    }

    public static void drawAnimatedTextLine(GuiGraphics g, net.minecraft.client.gui.Font mcFont,
                                            @org.jetbrains.annotations.Nullable String fontId, int fontSize,
                                            String text, int x, int y, int argb, boolean shadow,
                                            String animKey, String rawTextAnim, float speed, boolean loop, float amp,
                                            int delayMs, int animColor) {
        if (text == null || text.isEmpty()) return;
        String anim = normalizeTextAnim(rawTextAnim);
        if (anim.isEmpty()) {
            NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, text, x, y, argb, shadow);
            return;
        }
        int totalChars = Math.max(1, com.scriptcraft.util.TextFormat.stripAllFormatting(text).length());
        drawAnimatedTextLineInternal(g, mcFont, fontId, fontSize, text, x, y, argb, shadow,
                animKey, text, anim, speed, loop, amp, delayMs, animColor, 0, totalChars);
    }

    private static void drawAnimatedTextLineInternal(GuiGraphics g, net.minecraft.client.gui.Font mcFont,
                                                     @org.jetbrains.annotations.Nullable String fontId, int fontSize,
                                                     String line, int x, int y, int argb, boolean shadow,
                                                     String animKey, String wholeText, String anim,
                                                     float rawSpeed, boolean loop, float rawAmp,
                                                     int delayMs, int animColor,
                                                     int globalCharOffset, int totalGlobalChars) {
        float spd = clamp01Range(rawSpeed <= 0f ? 1.0f : rawSpeed, 0.1f, 5.0f);
        float amp = clamp01Range(rawAmp <= 0f ? 1.0f : rawAmp, 0.1f, 3.0f);
        int effDelay = Math.max(0, delayMs);
        int accentRgb = animColor != 0 ? (animColor & 0x00FFFFFF) : 0x38BDF8;
        long nowMs = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        int baseA = (argb >>> 24) & 0xFF;
        if (baseA == 0) baseA = 255;
        int baseRgb = argb & 0x00FFFFFF;

        boolean isReveal = "typewriter".equals(anim) || "typewriter_cursor".equals(anim)
                || "decode".equals(anim) || "fade_chars".equals(anim);
        long rawElapsed = (isReveal || effDelay > 0) ? textElapsedMs(animKey, wholeText, isReveal, nowMs, nowNs) : 0L;
        if (effDelay > 0 && rawElapsed < effDelay) {
            if (!isReveal) {
                NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, line, x, y, (baseA << 24) | baseRgb, shadow);
            }
            return;
        }
        long elapsed = Math.max(0L, rawElapsed - effDelay);

        if ("flicker".equals(anim)) {
            float t = (nowMs / 1000f) * spd;
            float wave = (float) (Math.sin(t * 17.3) * Math.sin(t * 7.1) + Math.sin(t * 31.7) * 0.4);
            float dip = Math.min(0.85f, 0.60f * amp);
            float mul = wave < -0.55f ? ((1f - dip) + 0.25f * (wave + 1.4f)) : (0.88f + 0.12f * Math.max(0f, wave));
            int a = Math.max(18, Math.min(255, Math.round(baseA * clamp01(mul))));
            int drawCol = (animColor != 0 && wave < -0.55f) ? accentRgb : baseRgb;
            NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, line, x, y, (a << 24) | drawCol, shadow);
            return;
        }

        List<com.scriptcraft.util.TextFormat.ColorSegment> segs =
                com.scriptcraft.util.TextFormat.parseSegments(line, baseRgb);
        if (segs.isEmpty()) return;

        if ("typewriter".equals(anim) || "typewriter_cursor".equals(anim)) {
            float charsPerSec = 22f * spd;
            float revealDurMs = (totalGlobalChars / charsPerSec) * 1000f;
            float effMs = elapsed;
            if (loop) {
                float cycle = Math.max(600f, revealDurMs + 1350f);
                effMs = elapsed % cycle;
            }
            int shownGlobal = Math.min(totalGlobalChars, (int) Math.floor((effMs / 1000f) * charsPerSec));
            int curIdx = globalCharOffset;
            int curX = x;
            for (var seg : segs) {
                String st = seg.text();
                int remain = shownGlobal - curIdx;
                if (remain <= 0) break;
                String part = remain >= st.length() ? st : st.substring(0, remain);
                String styled = applySegCodes(part, seg);
                NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, styled, curX, y, (baseA << 24) | seg.rgb(), shadow);
                curX += NanoVgEngine.measureWidth(mcFont, fontId, fontSize, styled);
                curIdx += part.length();
                if (remain < st.length()) break;
            }
            if ("typewriter_cursor".equals(anim)) {
                boolean lineOwnsCursor = shownGlobal >= globalCharOffset
                        && (shownGlobal < globalCharOffset + com.scriptcraft.util.TextFormat.stripAllFormatting(line).length()
                        || (shownGlobal >= totalGlobalChars && globalCharOffset + com.scriptcraft.util.TextFormat.stripAllFormatting(line).length() >= totalGlobalChars));
                long blinkMs = Math.max(120L, Math.round(380.0 / spd));
                if (lineOwnsCursor && ((nowMs / blinkMs) % 2L == 0L)) {
                    int cursorCol = animColor != 0 ? accentRgb : baseRgb;
                    NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, "▌", curX + 1, y, (baseA << 24) | cursorCol, shadow);
                }
            }
            return;
        }

        if ("decode".equals(anim)) {
            float charsPerSec = 20f * spd;
            float revealDurMs = (totalGlobalChars / charsPerSec) * 1000f;
            float effMs = elapsed;
            if (loop) {
                float cycle = Math.max(800f, revealDurMs + 1500f);
                effMs = elapsed % cycle;
            }
            int locked = Math.min(totalGlobalChars, (int) Math.floor((effMs / 1000f) * charsPerSec));
            int scrambleTail = Math.max(2, Math.round(5f * amp));
            long seedStep = nowMs / Math.max(18L, Math.round(55.0 / spd));
            int curIdx = globalCharOffset;
            int curX = x;
            for (var seg : segs) {
                String st = seg.text();
                for (int i = 0; i < st.length(); i++) {
                    char c = st.charAt(i);
                    int gIdx = curIdx++;
                    if (gIdx > locked + scrambleTail) break;
                    boolean resolved = gIdx < locked || Character.isWhitespace(c);
                    char outCh = resolved ? c
                            : DECODE_GLYPHS[Math.floorMod((int) (seedStep * 31 + gIdx * 17 + c), DECODE_GLYPHS.length)];
                    int colRgb = resolved ? seg.rgb() : accentRgb;
                    String chStr = applySegCodes(String.valueOf(outCh), seg);
                    NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, chStr, curX, y, (baseA << 24) | colRgb, shadow);
                    curX += NanoVgEngine.measureWidth(mcFont, fontId, fontSize, chStr);
                }
            }
            return;
        }

        if ("fade_chars".equals(anim)) {
            float staggerMs = Math.max(15f, 45f / spd);
            float charDurMs = Math.max(80f, 240f / spd);
            float totalDur = totalGlobalChars * staggerMs + charDurMs;
            float effMs = loop ? (elapsed % Math.max(700f, totalDur + 1200f)) : elapsed;
            int curIdx = globalCharOffset;
            int curX = x;
            for (var seg : segs) {
                String st = seg.text();
                for (int i = 0; i < st.length(); i++) {
                    char c = st.charAt(i);
                    int gIdx = curIdx++;
                    float p = clamp01((effMs - gIdx * staggerMs) / charDurMs);
                    String chStr = applySegCodes(String.valueOf(c), seg);
                    int cw = NanoVgEngine.measureWidth(mcFont, fontId, fontSize, chStr);
                    if (p > 0.03f) {
                        float e = easeOutCubic(p);
                        int dy = Math.round(-(1f - e) * 4.5f * amp);
                        int a = Math.max(12, Math.min(255, Math.round(baseA * e)));
                        NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, chStr, curX, y + dy, (a << 24) | seg.rgb(), shadow);
                    }
                    curX += cw;
                }
            }
            return;
        }

        // Непрерывные посимвольные анимации: wave, rainbow, glitch
        float tSec = (nowMs % 60000L) / 1000f;
        boolean glitchBurst = "glitch".equals(anim) && ((nowMs % Math.max(400L, Math.round(1800L / spd))) < Math.max(90L, Math.round(180L * amp)));
        long gSeed = nowMs / Math.max(15L, Math.round(40.0 / spd));
        int curIdx = globalCharOffset;
        int curX = x;
        for (var seg : segs) {
            String st = seg.text();
            for (int i = 0; i < st.length(); i++) {
                char c = st.charAt(i);
                int gIdx = curIdx++;
                String rawChar = String.valueOf(c);
                int drawRgb = seg.rgb();
                int dx = 0;
                int dy = 0;

                if ("wave".equals(anim)) {
                    dy = Math.round((float) Math.sin(tSec * 5.2f * spd + gIdx * 0.58f) * 2.2f * amp);
                } else if ("rainbow".equals(anim)) {
                    float hue = (tSec * 0.42f * spd + gIdx * 0.065f) % 1.0f;
                    drawRgb = java.awt.Color.HSBtoRGB(hue, Math.min(1.0f, 0.82f * Math.max(0.5f, amp)), 1.0f) & 0x00FFFFFF;
                } else if ("glitch".equals(anim) && glitchBurst && !Character.isWhitespace(c)) {
                    int h = Math.floorMod((int) (gSeed * 37 + gIdx * 13), 11);
                    if (h < 3) {
                        rawChar = String.valueOf(DECODE_GLYPHS[Math.floorMod((int) (gSeed + gIdx * 7), DECODE_GLYPHS.length)]);
                        dx = (h == 0 ? 1 : -1) * Math.max(1, Math.round(amp));
                        drawRgb = (h == 1) ? 0xFF3864 : accentRgb;
                    }
                }
                String chStr = applySegCodes(rawChar, seg);
                int cw = NanoVgEngine.measureWidth(mcFont, fontId, fontSize, chStr);
                if ("glitch".equals(anim) && glitchBurst && dx != 0) {
                    int ga = Math.max(24, Math.round(baseA * 0.45f));
                    int ghostCol = animColor != 0 ? accentRgb : 0xFF3864;
                    NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, chStr, curX - dx, y, (ga << 24) | ghostCol, false);
                }
                NanoVgEngine.drawTextLine(g, mcFont, fontId, fontSize, chStr, curX + dx, y + dy, (baseA << 24) | drawRgb, shadow);
                curX += cw;
            }
        }
    }

    private static String applySegCodes(String plain, com.scriptcraft.util.TextFormat.ColorSegment seg) {
        if (!seg.bold() && !seg.italic() && !seg.underline() && !seg.strikethrough() && !seg.obfuscated()) {
            return plain;
        }
        StringBuilder sb = new StringBuilder(plain.length() + 10);
        if (seg.bold()) sb.append("§l");
        if (seg.italic()) sb.append("§o");
        if (seg.underline()) sb.append("§n");
        if (seg.strikethrough()) sb.append("§m");
        if (seg.obfuscated()) sb.append("§k");
        sb.append(plain);
        return sb.toString();
    }

    public static ListGlideState updateListGlide(String listKey, int hoveredIdx,
                                                 float targetX, float targetY, float targetW, float targetH,
                                                 long nowMs, long nowNs) {
        return updateListGlide(listKey, hoveredIdx, targetX, targetY, targetW, targetH, 1.0f, nowMs, nowNs);
    }

    public static ListGlideState updateListGlide(String listKey, int hoveredIdx,
                                                 float targetX, float targetY, float targetW, float targetH,
                                                 float speedMult, long nowMs, long nowNs) {
        ListGlideState st = LIST_STATES.computeIfAbsent(listKey, k -> {
            ListGlideState s = new ListGlideState();
            s.listOpenMs = nowMs;
            s.lastSeenNs = nowNs;
            return s;
        });
        if (st.lastSeenNs != 0L && (nowNs - st.lastSeenNs) > 450_000_000L) {
            st.listOpenMs = nowMs;
        }
        float dt = st.lastSeenNs == 0L ? 0.016f
                : Math.max(0.001f, Math.min(0.06f, (nowNs - st.lastSeenNs) / 1_000_000_000f));
        st.lastSeenNs = nowNs;
        float spd = clamp01Range(speedMult <= 0f ? 1f : speedMult, 0.1f, 5.0f);

        if (hoveredIdx >= 0 && targetW > 0f && targetH > 0f) {
            if (!st.initialized || st.alpha < 0.02f) {
                st.curX = targetX;
                st.curY = targetY;
                st.curW = targetW;
                st.curH = targetH;
                st.initialized = true;
            } else {
                st.curX = stepExp(st.curX, targetX, dt, 18f * spd);
                st.curY = stepExp(st.curY, targetY, dt, 18f * spd);
                st.curW = stepExp(st.curW, targetW, dt, 18f * spd);
                st.curH = stepExp(st.curH, targetH, dt, 18f * spd);
            }
            if (hoveredIdx != st.hoveredIdx) {
                st.rowEnterMs = nowMs;
            }
            st.alpha = stepExp(st.alpha, 1f, dt, 14f * spd);
        } else {
            st.alpha = stepExp(st.alpha, 0f, dt, 12f * spd);
            if (st.alpha < 0.01f) st.initialized = false;
        }
        st.hoveredIdx = hoveredIdx;
        return st;
    }

    public static float stepRowOffset(ListGlideState st, int rowIdx, float targetOffset, float dt) {
        return stepRowOffset(st, rowIdx, targetOffset, dt, 1.0f);
    }

    public static float stepRowOffset(ListGlideState st, int rowIdx, float targetOffset, float dt, float speedMult) {
        if (st == null) return 0f;
        float spd = clamp01Range(speedMult <= 0f ? 1f : speedMult, 0.1f, 5.0f);
        float cur = st.rowOffsets.getOrDefault(rowIdx, 0f);
        float next = stepExp(cur, targetOffset, dt, 14f * spd);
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
