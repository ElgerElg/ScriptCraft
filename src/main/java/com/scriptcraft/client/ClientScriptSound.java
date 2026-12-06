package com.scriptcraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Клиентский проигрыватель звуков ScriptCraft с:
 * - плавным затуханием по дистанции (работает одинаково плавно для mono и stereo .ogg);
 * - поддержкой минимальной громкости {@code minVolume};
 * - динамической привязкой к движущемуся игроку или энтити ({@code entityId >= 0}).
 */
public final class ClientScriptSound {
    private ClientScriptSound() {
    }

    public static void play(ResourceLocation soundId, double x, double y, double z,
                            int entityId, float volume, float pitch, float minVolume, boolean positional) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getSoundManager() == null) {
            return;
        }
        mc.getSoundManager().play(new ScriptSoundInstance(soundId, x, y, z, entityId, volume, pitch, minVolume, positional));
    }

    private static final class ScriptSoundInstance extends AbstractTickableSoundInstance {
        private final int entityId;
        private final float baseVolume;
        private final float peakVolume;
        private final float minVolume;
        private final double range;
        private final boolean positional;

        ScriptSoundInstance(ResourceLocation soundId, double x, double y, double z,
                            int entityId, float volume, float pitch, float minVolume, boolean positional) {
            super(SoundEvent.createVariableRangeEvent(soundId), SoundSource.MASTER, SoundInstance.createUnseededRandom());
            this.x = x;
            this.y = y;
            this.z = z;
            this.entityId = entityId;
            this.baseVolume = Math.max(0.0f, volume);
            this.peakVolume = Math.min(1.0f, this.baseVolume);
            this.minVolume = Math.max(0.0f, Math.min(1.0f, minVolume));
            this.pitch = Math.max(0.5f, Math.min(2.0f, pitch));
            this.positional = positional;
            this.range = Math.max(16.0, this.baseVolume * 16.0);
            this.relative = !positional;
            this.attenuation = Attenuation.NONE;
            this.looping = false;
            this.delay = 0;
            updatePositionAndVolume();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            updatePositionAndVolume();
        }

        private void updatePositionAndVolume() {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.level == null) {
                this.stop();
                return;
            }
            if (entityId >= 0) {
                Entity e = mc.level.getEntity(entityId);
                if (e != null) {
                    if (e.isRemoved()) {
                        this.stop();
                        return;
                    }
                    this.x = e.getX();
                    this.y = e.getY() + e.getBbHeight() * 0.5;
                    this.z = e.getZ();
                }
            }
            if (!positional) {
                this.volume = Math.max(minVolume, peakVolume);
                return;
            }
            Vec3 listener;
            if (mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null && mc.gameRenderer.getMainCamera().isInitialized()) {
                listener = mc.gameRenderer.getMainCamera().getPosition();
            } else if (mc.player != null) {
                listener = mc.player.getEyePosition();
            } else {
                this.volume = Math.max(minVolume, peakVolume);
                return;
            }
            double dx = this.x - listener.x;
            double dy = this.y - listener.y;
            double dz = this.z - listener.z;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist >= range) {
                this.volume = minVolume;
            } else {
                double t = Math.max(0.0, Math.min(1.0, 1.0 - (dist / range)));
                double curve = 0.5 * t + 0.5 * t * t;
                float target = (float) (minVolume + (peakVolume - minVolume) * curve);
                this.volume = Math.max(minVolume, Math.min(1.0f, target));
            }
        }
    }
}
