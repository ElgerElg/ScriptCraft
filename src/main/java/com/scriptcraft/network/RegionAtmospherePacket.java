package com.scriptcraft.network;

import com.scriptcraft.script.parser.RegionDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Пакет атмосферы и пост-обработки экрана для регионов ({@code define region}, v1.4.4)
 * и динамического эффекта {@code set screen filter for <player> ...}.
 */
public record RegionAtmospherePacket(
        boolean isOverrideFilter,
        boolean clearOverride,
        int fogColor,
        float fogStart,
        float fogEnd,
        int skyColor,
        float ambientLight,
        int lightTint,
        String weather,
        long visualTime,
        float vignette,
        int vignetteColor,
        float blur,
        float grain,
        float glitch,
        float shake, float sway, float pulse, float wave,
        int colorTint,
        float tintAlpha,
        float transitionSec
) {
    public static RegionAtmospherePacket fromRegion(RegionDefinition.Atmosphere a) {
        RegionDefinition.Atmosphere eff = a == null ? RegionDefinition.Atmosphere.NONE : a;
        return new RegionAtmospherePacket(false, false,
                eff.fogColor(), eff.fogStart(), eff.fogEnd(),
                eff.skyColor(), eff.ambientLight(), eff.lightTint(),
                eff.weather() == null ? "inherit" : eff.weather(),
                eff.visualTime(), eff.vignette(), eff.vignetteColor(),
                eff.blur(), eff.grain(), eff.glitch(),
                eff.shake(), eff.sway(), eff.pulse(), eff.wave(),
                eff.colorTint(), eff.tintAlpha(), eff.transitionSec());
    }

    public static RegionAtmospherePacket clearFilter(float transitionSec) {
        return new RegionAtmospherePacket(true, true, 0, -1f, -1f, 0, -1f, 0, "inherit", -1L,
                0f, 0, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0, 0f, Math.max(0.05f, transitionSec));
    }

    public static void encode(RegionAtmospherePacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.isOverrideFilter);
        buf.writeBoolean(p.clearOverride);
        buf.writeInt(p.fogColor);
        buf.writeFloat(p.fogStart);
        buf.writeFloat(p.fogEnd);
        buf.writeInt(p.skyColor);
        buf.writeFloat(p.ambientLight);
        buf.writeInt(p.lightTint);
        buf.writeUtf(p.weather == null ? "inherit" : p.weather, 16);
        buf.writeVarLong(p.visualTime);
        buf.writeFloat(p.vignette);
        buf.writeInt(p.vignetteColor);
        buf.writeFloat(p.blur);
        buf.writeFloat(p.grain);
        buf.writeFloat(p.glitch);
        buf.writeFloat(p.shake);
        buf.writeFloat(p.sway);
        buf.writeFloat(p.pulse);
        buf.writeFloat(p.wave);
        buf.writeInt(p.colorTint);
        buf.writeFloat(p.tintAlpha);
        buf.writeFloat(p.transitionSec);
    }

    public static RegionAtmospherePacket decode(FriendlyByteBuf buf) {
        return new RegionAtmospherePacket(
                buf.readBoolean(), buf.readBoolean(),
                buf.readInt(), buf.readFloat(), buf.readFloat(),
                buf.readInt(), buf.readFloat(), buf.readInt(),
                buf.readUtf(16), buf.readVarLong(),
                buf.readFloat(), buf.readInt(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                buf.readInt(), buf.readFloat(), buf.readFloat());
    }

    public static void handle(RegionAtmospherePacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().setPacketHandled(true);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientAtmosphere.onPacket(p));
    }
}
