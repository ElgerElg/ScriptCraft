package com.scriptcraft.client;

import com.scriptcraft.network.RegionAtmospherePacket;
import com.scriptcraft.script.parser.RegionDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;

import java.util.Random;

/**
 * Клиентский движок атмосферы и пост-обработки экрана для регионов ({@code define region}, v1.4.4)
 * и динамических фильтров ({@code set screen filter for <player> ...}):
 * - плавные переходы цвета и дальности тумана (fog_color / fog_start / fog_end);
 * - цвет неба/освещения, локальная погода (snow / ash / rain / clear);
 * - экранные эффекты пост-обработки: виньетка, мягкое размытие (blur), зерно плёнки/радиации (grain),
 *   RGB-глитч (glitch) и цветокоррекция (color_tint).
 */
@OnlyIn(Dist.CLIENT)
public final class ClientAtmosphere {
    private static RegionDefinition.Atmosphere regionTarget = RegionDefinition.Atmosphere.NONE;
    private static RegionDefinition.Atmosphere overrideTarget = null;

    // Текущие плавно интерполируемые значения
    private static float curFogMix = 0f, curFogR = 0.5f, curFogG = 0.6f, curFogB = 0.7f;
    private static float curFogDistMix = 0f, curFogStart = 12f, curFogEnd = 96f;
    private static float curSkyMix = 0f, curSkyR = 0.4f, curSkyG = 0.6f, curSkyB = 0.9f;
    private static float curVignette = 0f;
    private static float curVigR = 0f, curVigG = 0f, curVigB = 0f;
    private static float curBlur = 0f;
    private static float curGrain = 0f;
    private static float curGlitch = 0f;
    private static float curTintAlpha = 0f;
    private static float curTintR = 1f, curTintG = 1f, curTintB = 1f;
    private static float curTransitionSec = 1.5f;
    private static long lastNs = System.nanoTime();
    private static final Random RNG = new Random();
    private static int weatherTick = 0;

    private ClientAtmosphere() {
    }

    public static void reset() {
        regionTarget = RegionDefinition.Atmosphere.NONE;
        overrideTarget = null;
        curFogMix = 0f; curFogDistMix = 0f; curSkyMix = 0f;
        curVignette = 0f; curBlur = 0f; curGrain = 0f; curGlitch = 0f; curTintAlpha = 0f;
        lastNs = System.nanoTime();
    }

    public static void onPacket(RegionAtmospherePacket p) {
        if (p == null) return;
        curTransitionSec = Math.max(0.08f, p.transitionSec());
        if (p.isOverrideFilter()) {
            if (p.clearOverride()) {
                overrideTarget = null;
            } else {
                overrideTarget = new RegionDefinition.Atmosphere(
                        p.fogColor(), p.fogStart(), p.fogEnd(), p.skyColor(),
                        p.ambientLight(), p.lightTint(), p.weather(), p.visualTime(),
                        p.vignette(), p.vignetteColor(), p.blur(), p.grain(), p.glitch(),
                        p.colorTint(), p.tintAlpha(), curTransitionSec);
            }
        } else {
            regionTarget = new RegionDefinition.Atmosphere(
                    p.fogColor(), p.fogStart(), p.fogEnd(), p.skyColor(),
                    p.ambientLight(), p.lightTint(), p.weather(), p.visualTime(),
                    p.vignette(), p.vignetteColor(), p.blur(), p.grain(), p.glitch(),
                    p.colorTint(), p.tintAlpha(), curTransitionSec);
        }
    }

    private static RegionDefinition.Atmosphere effective() {
        return overrideTarget != null ? overrideTarget : regionTarget;
    }

    public static void clientTick(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null) return;
        RegionDefinition.Atmosphere tgt = effective();
        if (tgt == null) return;

        // Локальная визуальная погода (пепел / снег) вокруг камеры игрока
        if (++weatherTick >= 2) {
            weatherTick = 0;
            String w = tgt.weather() == null ? "inherit" : tgt.weather().toLowerCase();
            if ("ash".equals(w) || "snow".equals(w)) {
                int count = "ash".equals(w) ? 8 : 10;
                for (int i = 0; i < count; i++) {
                    double px = mc.player.getX() + (RNG.nextDouble() - 0.5) * 20.0;
                    double py = mc.player.getY() + 1.5 + RNG.nextDouble() * 8.0;
                    double pz = mc.player.getZ() + (RNG.nextDouble() - 0.5) * 20.0;
                    mc.level.addParticle("ash".equals(w) ? ParticleTypes.ASH : ParticleTypes.SNOWFLAKE,
                            px, py, pz, (RNG.nextDouble() - 0.5) * 0.02, -0.05, (RNG.nextDouble() - 0.5) * 0.02);
                }
            }
        }
    }

    private static void stepLerp() {
        long now = System.nanoTime();
        float dt = Mth.clamp((now - lastNs) * 1e-9f, 0.001f, 0.1f);
        lastNs = now;
        float k = Mth.clamp(dt / Math.max(0.08f, curTransitionSec * 0.35f), 0f, 1f);

        RegionDefinition.Atmosphere t = effective();
        boolean hasFogCol = t.fogColor() != 0;
        curFogMix = Mth.lerp(k, curFogMix, hasFogCol ? 1f : 0f);
        if (hasFogCol) {
            curFogR = Mth.lerp(k, curFogR, ((t.fogColor() >> 16) & 0xFF) / 255f);
            curFogG = Mth.lerp(k, curFogG, ((t.fogColor() >> 8) & 0xFF) / 255f);
            curFogB = Mth.lerp(k, curFogB, (t.fogColor() & 0xFF) / 255f);
        }
        boolean hasFogDist = t.fogStart() >= 0f || t.fogEnd() >= 0f;
        curFogDistMix = Mth.lerp(k, curFogDistMix, hasFogDist ? 1f : 0f);
        if (hasFogDist) {
            float wantS = t.fogStart() >= 0f ? t.fogStart() : 4f;
            float wantE = t.fogEnd() >= 0f ? Math.max(wantS + 2f, t.fogEnd()) : 64f;
            curFogStart = Mth.lerp(k, curFogStart, wantS);
            curFogEnd = Mth.lerp(k, curFogEnd, wantE);
        }
        boolean hasSky = t.skyColor() != 0;
        curSkyMix = Mth.lerp(k, curSkyMix, hasSky ? 1f : 0f);
        if (hasSky) {
            curSkyR = Mth.lerp(k, curSkyR, ((t.skyColor() >> 16) & 0xFF) / 255f);
            curSkyG = Mth.lerp(k, curSkyG, ((t.skyColor() >> 8) & 0xFF) / 255f);
            curSkyB = Mth.lerp(k, curSkyB, (t.skyColor() & 0xFF) / 255f);
        }
        curVignette = Mth.lerp(k, curVignette, Mth.clamp(t.vignette(), 0f, 1f));
        curVigR = Mth.lerp(k, curVigR, ((t.vignetteColor() >> 16) & 0xFF) / 255f);
        curVigG = Mth.lerp(k, curVigG, ((t.vignetteColor() >> 8) & 0xFF) / 255f);
        curVigB = Mth.lerp(k, curVigB, (t.vignetteColor() & 0xFF) / 255f);
        curBlur = Mth.lerp(k, curBlur, Mth.clamp(t.blur(), 0f, 1f));
        curGrain = Mth.lerp(k, curGrain, Mth.clamp(t.grain(), 0f, 1f));
        curGlitch = Mth.lerp(k, curGlitch, Mth.clamp(t.glitch(), 0f, 1f));
        curTintAlpha = Mth.lerp(k, curTintAlpha, t.colorTint() != 0 ? Mth.clamp(t.tintAlpha(), 0f, 1f) : 0f);
        if (t.colorTint() != 0) {
            curTintR = Mth.lerp(k, curTintR, ((t.colorTint() >> 16) & 0xFF) / 255f);
            curTintG = Mth.lerp(k, curTintG, ((t.colorTint() >> 8) & 0xFF) / 255f);
            curTintB = Mth.lerp(k, curTintB, (t.colorTint() & 0xFF) / 255f);
        }
    }

    public static void applyFogColor(ViewportEvent.ComputeFogColor event) {
        stepLerp();
        if (curFogMix > 0.005f) {
            event.setRed(Mth.lerp(curFogMix, event.getRed(), curFogR));
            event.setGreen(Mth.lerp(curFogMix, event.getGreen(), curFogG));
            event.setBlue(Mth.lerp(curFogMix, event.getBlue(), curFogB));
        } else if (curSkyMix > 0.005f) {
            event.setRed(Mth.lerp(curSkyMix * 0.65f, event.getRed(), curSkyR));
            event.setGreen(Mth.lerp(curSkyMix * 0.65f, event.getGreen(), curSkyG));
            event.setBlue(Mth.lerp(curSkyMix * 0.65f, event.getBlue(), curSkyB));
        }
    }

    public static void applyFogDistance(ViewportEvent.RenderFog event) {
        if (curFogDistMix <= 0.005f) return;
        float vanS = event.getNearPlaneDistance();
        float vanE = event.getFarPlaneDistance();
        event.setNearPlaneDistance(Mth.lerp(curFogDistMix, vanS, curFogStart));
        event.setFarPlaneDistance(Mth.lerp(curFogDistMix, vanE, curFogEnd));
        event.setCanceled(true);
    }

    /** Рендер пост-обработки экрана (цветокоррекция, размытие-завеса, виньетка, зерно, RGB-глитч) поверх мира, но под меню. */
    public static void renderPostFx(ForgeGui gui, GuiGraphics g, float partialTick, int screenW, int screenH) {
        if (curTintAlpha <= 0.004f && curBlur <= 0.004f && curVignette <= 0.004f
                && curGrain <= 0.004f && curGlitch <= 0.004f) {
            return;
        }
        // 1. Цветокоррекция / оттенок атмосферы
        if (curTintAlpha > 0.004f) {
            int a = Math.min(200, Math.round(curTintAlpha * 165f));
            int col = (a << 24)
                    | (Math.round(curTintR * 255f) << 16)
                    | (Math.round(curTintG * 255f) << 8)
                    | Math.round(curTintB * 255f);
            g.fill(0, 0, screenW, screenH, col);
        }

        // 2. Мягкое размытие / туманная дымка по краям и центру (быстрый многослойный NanoVG-эффект без дорогого FBO blur)
        if (curBlur > 0.004f) {
            int a = Math.min(180, Math.round(curBlur * 135f));
            g.fill(0, 0, screenW, screenH, (a << 24) | 0xD8E2F0);
            int edge = Math.round(Math.min(screenW, screenH) * 0.24f * curBlur);
            if (edge > 2) {
                g.fillGradient(0, 0, screenW, edge, (Math.round(a * 0.7f) << 24) | 0x101824, 0x00101824);
                g.fillGradient(0, screenH - edge, screenW, screenH, 0x00101824, (Math.round(a * 0.7f) << 24) | 0x101824);
            }
        }

        // 3. Виньетка (гладкие градиенты со всех 4 сторон)
        if (curVignette > 0.004f) {
            int vr = Math.round(curVigR * 255f);
            int vg = Math.round(curVigG * 255f);
            int vb = Math.round(curVigB * 255f);
            int vRgb = (vr << 16) | (vg << 8) | vb;
            int maxA = Math.min(245, Math.round(curVignette * 215f));
            int bandY = Math.max(24, Math.round(screenH * (0.20f + 0.18f * curVignette)));
            int bandX = Math.max(24, Math.round(screenW * (0.16f + 0.16f * curVignette)));
            g.fillGradient(0, 0, screenW, bandY, (maxA << 24) | vRgb, vRgb);
            g.fillGradient(0, screenH - bandY, screenW, screenH, vRgb, (maxA << 24) | vRgb);
            int strips = 8;
            for (int i = 0; i < strips; i++) {
                float t = 1f - (i / (float) strips);
                int sa = Math.round(maxA * t * t * 0.75f);
                if (sa <= 1) continue;
                int w = Math.max(1, bandX / strips);
                int c = (sa << 24) | vRgb;
                g.fill(i * w, 0, i * w + w, screenH, c);
                g.fill(screenW - (i + 1) * w, 0, screenW - i * w, screenH, c);
            }
        }

        // 4. Зерно плёнки / радиации (лёгкий мерцающий шум без нагрузки на GPU)
        if (curGrain > 0.004f) {
            int specks = Math.min(220, Math.round(55 + curGrain * 165));
            int maxGa = Math.min(110, Math.round(curGrain * 92f));
            for (int i = 0; i < specks; i++) {
                int sx = RNG.nextInt(Math.max(1, screenW));
                int sy = RNG.nextInt(Math.max(1, screenH));
                int sz = 1 + RNG.nextInt(2);
                boolean light = RNG.nextBoolean();
                int ga = RNG.nextInt(Math.max(2, maxGa));
                g.fill(sx, sy, sx + sz, sy + sz, (ga << 24) | (light ? 0xFFFFFF : 0x000000));
            }
        }

        // 5. RGB-глитч полосы и горизонтальный сдвиг
        if (curGlitch > 0.004f) {
            long frameBucket = System.currentTimeMillis() / 60L;
            Random gr = new Random(frameBucket * 31L);
            int bars = 1 + Math.round(curGlitch * 6);
            for (int i = 0; i < bars; i++) {
                if (gr.nextFloat() > curGlitch * 0.85f) continue;
                int by = gr.nextInt(Math.max(1, screenH));
                int bh = 1 + gr.nextInt(Math.max(2, Math.round(3 + curGlitch * 10)));
                int bx = gr.nextInt(Math.max(1, screenW / 2));
                int bw = 24 + gr.nextInt(Math.max(25, screenW / 2));
                int a = Math.min(130, Math.round(curGlitch * 105f));
                int col = (a << 24) | (gr.nextBoolean() ? 0xFF2B5A : 0x00F0FF);
                g.fill(bx, by, Math.min(screenW, bx + bw), Math.min(screenH, by + bh), col);
            }
            // Едва заметные CRT-линии сканирования
            int scanA = Math.min(55, Math.round(curGlitch * 42f));
            if (scanA > 2) {
                int scanCol = scanA << 24;
                for (int y = 0; y < screenH; y += 3) {
                    g.fill(0, y, screenW, y + 1, scanCol);
                }
            }
        }
    }
}
