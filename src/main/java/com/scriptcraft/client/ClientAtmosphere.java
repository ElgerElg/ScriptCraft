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
    private static float shake, sway, pulse, wave;
    private static float curTintAlpha = 0f;
    private static float curTintR = 1f, curTintG = 1f, curTintB = 1f;
    private static float curAmbientLight = 1.0f;
    private static float curLightTintMix = 0f, curLightTintR = 1f, curLightTintG = 1f, curLightTintB = 1f;
    private static float curTimeDarkMix = 0f, curTimeDarkFactor = 0f;
    private static float stormFlashAlpha = 0f;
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
        shake = sway = pulse = wave = 0f;
        ScreenEffects.release();
        curAmbientLight = 1.0f; curLightTintMix = 0f; curTimeDarkMix = 0f; stormFlashAlpha = 0f;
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
                        p.vignette(), p.vignetteColor(), p.blur(), p.grain(), p.glitch(), p.shake(), p.sway(), p.pulse(), p.wave(),
                        p.colorTint(), p.tintAlpha(), curTransitionSec);
            }
        } else {
            regionTarget = new RegionDefinition.Atmosphere(
                    p.fogColor(), p.fogStart(), p.fogEnd(), p.skyColor(),
                    p.ambientLight(), p.lightTint(), p.weather(), p.visualTime(),
                    p.vignette(), p.vignetteColor(), p.blur(), p.grain(), p.glitch(), p.shake(), p.sway(), p.pulse(), p.wave(),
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

        // Локальная визуальная погода (пепел / снег / дождь / гроза) вокруг камеры игрока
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
            } else if ("rain".equals(w) || "storm".equals(w)) {
                int drops = "storm".equals(w) ? 26 : 16;
                for (int i = 0; i < drops; i++) {
                    double px = mc.player.getX() + (RNG.nextDouble() - 0.5) * 18.0;
                    double pz = mc.player.getZ() + (RNG.nextDouble() - 0.5) * 18.0;
                    double py = mc.player.getY() + 2.5 + RNG.nextDouble() * 8.0;
                    net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(px, py, pz);
                    if (!mc.level.canSeeSky(bp)) continue;
                    mc.level.addParticle(ParticleTypes.FALLING_WATER, px, py, pz, 0.0, -0.55, 0.0);
                    if (i % 4 == 0) {
                        int groundY = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bp.getX(), bp.getZ());
                        mc.level.addParticle(ParticleTypes.RAIN, px, groundY + 0.05, pz, 0.0, 0.0, 0.0);
                    }
                }
                if ("storm".equals(w) && RNG.nextFloat() < 0.015f) {
                    stormFlashAlpha = 0.55f + RNG.nextFloat() * 0.35f;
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
        shake = Mth.lerp(k, shake, Mth.clamp(t.shake(), 0f, 1f));
        sway = Mth.lerp(k, sway, Mth.clamp(t.sway(), 0f, 1f));
        pulse = Mth.lerp(k, pulse, Mth.clamp(t.pulse(), 0f, 1f));
        wave = Mth.lerp(k, wave, Mth.clamp(t.wave(), 0f, 1f));
        curTintAlpha = Mth.lerp(k, curTintAlpha, t.colorTint() != 0 ? Mth.clamp(t.tintAlpha(), 0f, 1f) : 0f);
        if (t.colorTint() != 0) {
            curTintR = Mth.lerp(k, curTintR, ((t.colorTint() >> 16) & 0xFF) / 255f);
            curTintG = Mth.lerp(k, curTintG, ((t.colorTint() >> 8) & 0xFF) / 255f);
            curTintB = Mth.lerp(k, curTintB, (t.colorTint() & 0xFF) / 255f);
        }
        float wantAmb = t.ambientLight() >= 0f ? Mth.clamp(t.ambientLight(), 0f, 1f) : 1.0f;
        curAmbientLight = Mth.lerp(k, curAmbientLight, wantAmb);

        boolean hasLightTint = t.lightTint() != 0;
        curLightTintMix = Mth.lerp(k, curLightTintMix, hasLightTint ? 1f : 0f);
        if (hasLightTint) {
            curLightTintR = Mth.lerp(k, curLightTintR, ((t.lightTint() >> 16) & 0xFF) / 255f);
            curLightTintG = Mth.lerp(k, curLightTintG, ((t.lightTint() >> 8) & 0xFF) / 255f);
            curLightTintB = Mth.lerp(k, curLightTintB, (t.lightTint() & 0xFF) / 255f);
        }

        boolean hasTime = t.visualTime() >= 0L;
        curTimeDarkMix = Mth.lerp(k, curTimeDarkMix, hasTime ? 1f : 0f);
        if (hasTime) {
            long tod = t.visualTime() % 24000L;
            float dark;
            if (tod < 12000L) dark = 0f;
            else if (tod < 13500L) dark = (tod - 12000L) / 1500f * 0.78f;
            else if (tod <= 22500L) dark = 0.78f;
            else dark = (24000L - tod) / 1500f * 0.78f;
            curTimeDarkFactor = Mth.lerp(k, curTimeDarkFactor, dark);
        }
        if (stormFlashAlpha > 0f) {
            stormFlashAlpha = Math.max(0f, stormFlashAlpha - dt * 2.8f);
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
        if (curTimeDarkMix > 0.01f && curTimeDarkFactor > 0.01f) {
            float mul = 1.0f - Mth.clamp(curTimeDarkMix * curTimeDarkFactor * 0.72f, 0f, 0.78f);
            event.setRed(event.getRed() * mul);
            event.setGreen(event.getGreen() * mul);
            event.setBlue(event.getBlue() * mul);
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

    public static void renderPostFx(ForgeGui gui, GuiGraphics g, float partialTick, int screenW, int screenH) {
        if (curTintAlpha <= 0.004f && curBlur <= 0.004f && curVignette <= 0.004f
                && curGrain <= 0.004f && curGlitch <= 0.004f
                && shake <= 0.004f && sway <= 0.004f && pulse <= 0.004f && wave <= 0.004f
                && curAmbientLight >= 0.99f && curLightTintMix <= 0.004f && stormFlashAlpha <= 0.004f) return;

        var shader = ScreenEffects.shader();
        if (shader == null) return;
        g.flush();
        shader.safeGetUniform("Effects").set(curBlur, curGrain, curGlitch, curAmbientLight);
        shader.safeGetUniform("Motion").set(shake, sway, pulse, wave);
        shader.safeGetUniform("Vignette").set(curVigR, curVigG, curVigB, curVignette);
        shader.safeGetUniform("LightTint").set(curLightTintR, curLightTintG, curLightTintB, curLightTintMix);
        shader.safeGetUniform("Tint").set(curTintR, curTintG, curTintB, curTintAlpha);
        ScreenEffects.render(stormFlashAlpha);
    }
}
