package com.scriptcraft.client;

import com.scriptcraft.ScriptCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Аудиовизуальный отклик клавиш (keyboard_ux) при вводе текста и кода в Studio.
 * Громкость мягкая, комфортная и чётко слышимая; управляется тумблером в настройках Студии.
 */
@OnlyIn(Dist.CLIENT)
public final class StudioSoundFx {
    @SuppressWarnings("removal")
    private static final SoundEvent KEY_TYPE = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ScriptCraft.MODID, "studio.key_type"));
    @SuppressWarnings("removal")
    private static final SoundEvent KEY_SPACE = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ScriptCraft.MODID, "studio.key_space"));
    @SuppressWarnings("removal")
    private static final SoundEvent KEY_ENTER = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ScriptCraft.MODID, "studio.key_enter"));
    @SuppressWarnings("removal")
    private static final SoundEvent KEY_BACK = SoundEvent.createVariableRangeEvent(
            new ResourceLocation(ScriptCraft.MODID, "studio.key_back"));

    private static long lastPlayMs = 0L;

    private StudioSoundFx() {
    }

    public static void playType() {
        play(KEY_TYPE, 0.30f, 0.97f, 1.03f);
    }

    public static void playSpace() {
        play(KEY_SPACE, 0.34f, 0.98f, 1.02f);
    }

    public static void playEnter() {
        play(KEY_ENTER, 0.36f, 0.98f, 1.02f);
    }

    public static void playBackspace() {
        play(KEY_BACK, 0.32f, 0.97f, 1.03f);
    }

    private static void play(SoundEvent event, float volume, float minPitch, float maxPitch) {
        if (!ClientUiSettings.keyboardSounds()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastPlayMs < 18L) {
            return;
        }
        lastPlayMs = now;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.getSoundManager() == null) {
                return;
            }
            float pitch = minPitch + ThreadLocalRandom.current().nextFloat() * (maxPitch - minPitch);
            mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
        } catch (Throwable ignored) {
        }
    }
}
