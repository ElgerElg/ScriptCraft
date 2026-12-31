package com.scriptcraft.network;

import com.scriptcraft.script.parser.ParticleDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сетевой пакет кастомных VFX-частиц и эмиттеров ({@code define particle}, v1.4.4 / v1.5.6):
 * поддерживает воспроизведение как у анимаций ({@code once}, {@code loop}, {@code burst}),
 * длительность, смещение точки спавна, цель полёта ({@code to <dest|entity>}) и именованные ID для {@code stop vfx}.
 */
public record ParticlePacket(
        int action, // 0=PLAY_WORLD, 1=ATTACH_ENTITY, 2=DETACH_ENTITY, 3=ATTACH_BLOCK, 4=DETACH_BLOCK, 5=CLEAR, 6=STOP_INSTANCE
        String id,
        String instanceId,
        String dimension,
        double x, double y, double z,
        boolean hasUuid,
        UUID targetUuid,
        int overrideCount,
        String bone,
        byte playMode,       // 0=AUTO (from def), 1=BURST, 2=ONCE, 3=LOOP
        float durationSec,   // < 0 = from def, >= 0 = explicit override
        float offX, float offY, float offZ,
        boolean hasTarget,
        double tx, double ty, double tz,
        boolean hasTargetUuid,
        UUID destEntityUuid,
        float speedMul,
        @Nullable ParticleDefinition def
) {
    public static final int BURST = 0;
    public static final int PLAY_WORLD = 0;
    public static final int ATTACH_ENTITY = 1;
    public static final int DETACH_ENTITY = 2;
    public static final int ATTACH_BLOCK = 3;
    public static final int DETACH_BLOCK = 4;
    public static final int CLEAR = 5;
    public static final int STOP_INSTANCE = 6;

    public static final byte MODE_AUTO = 0;
    public static final byte MODE_BURST = 1;
    public static final byte MODE_ONCE = 2;
    public static final byte MODE_LOOP = 3;

    public static final UUID ZERO_UUID = new UUID(0L, 0L);

    public static ParticlePacket burst(String dim, double x, double y, double z, int count, ParticleDefinition def) {
        return new ParticlePacket(PLAY_WORLD, def.id(), "", dim, x, y, z, false, ZERO_UUID, count, def.attachBone(),
                MODE_AUTO, -1f, 0f, 0f, 0f, false, 0, 0, 0, false, ZERO_UUID, 1.0f, def);
    }

    public static ParticlePacket attachEntity(UUID uuid, String bone, ParticleDefinition def) {
        return new ParticlePacket(ATTACH_ENTITY, def.id(), "", "", 0, 0, 0, true, uuid, def.count(),
                bone == null ? def.attachBone() : bone, MODE_LOOP, -1f, 0f, 0f, 0f,
                false, 0, 0, 0, false, ZERO_UUID, 1.0f, def);
    }

    public static ParticlePacket detachEntity(UUID uuid, String id) {
        return new ParticlePacket(DETACH_ENTITY, id, "", "", 0, 0, 0, true, uuid, 0, "",
                MODE_AUTO, -1f, 0f, 0f, 0f, false, 0, 0, 0, false, ZERO_UUID, 1.0f, null);
    }

    public static ParticlePacket stopInstance(String idOrInstance) {
        return new ParticlePacket(STOP_INSTANCE, idOrInstance, idOrInstance, "", 0, 0, 0, false, ZERO_UUID, 0, "",
                MODE_AUTO, -1f, 0f, 0f, 0f, false, 0, 0, 0, false, ZERO_UUID, 1.0f, null);
    }

    public static ParticlePacket clear() {
        return new ParticlePacket(CLEAR, "", "", "", 0, 0, 0, false, ZERO_UUID, 0, "",
                MODE_AUTO, -1f, 0f, 0f, 0f, false, 0, 0, 0, false, ZERO_UUID, 1.0f, null);
    }

    public static void encode(ParticlePacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.action);
        buf.writeUtf(p.id == null ? "" : p.id, 128);
        buf.writeUtf(p.instanceId == null ? "" : p.instanceId, 128);
        if (p.action == CLEAR || p.action == STOP_INSTANCE) return;
        buf.writeUtf(p.dimension == null ? "" : p.dimension, 128);
        buf.writeDouble(p.x); buf.writeDouble(p.y); buf.writeDouble(p.z);
        buf.writeBoolean(p.hasUuid);
        if (p.hasUuid) buf.writeUUID(p.targetUuid);
        buf.writeVarInt(p.overrideCount);
        buf.writeUtf(p.bone == null ? "" : p.bone, 64);
        buf.writeByte(p.playMode);
        buf.writeFloat(p.durationSec);
        buf.writeFloat(p.offX); buf.writeFloat(p.offY); buf.writeFloat(p.offZ);
        buf.writeBoolean(p.hasTarget);
        if (p.hasTarget) {
            buf.writeDouble(p.tx); buf.writeDouble(p.ty); buf.writeDouble(p.tz);
        }
        buf.writeBoolean(p.hasTargetUuid);
        if (p.hasTargetUuid) buf.writeUUID(p.destEntityUuid);
        buf.writeFloat(p.speedMul);
        buf.writeBoolean(p.def != null);
        if (p.def != null) {
            ParticleDefinition d = p.def;
            buf.writeUtf(d.id(), 128);
            buf.writeUtf(d.shape(), 24);
            buf.writeUtf(d.sprite(), 192);
            buf.writeVarInt(d.count());
            buf.writeFloat(d.rate());
            buf.writeFloat(d.lifetime());
            buf.writeFloat(d.radius());
            buf.writeFloat(d.spread());
            buf.writeInt(d.colorStart());
            buf.writeInt(d.colorEnd());
            buf.writeFloat(d.alphaStart());
            buf.writeFloat(d.alphaEnd());
            buf.writeFloat(d.sizeStart());
            buf.writeFloat(d.sizeEnd());
            buf.writeFloat(d.velX()); buf.writeFloat(d.velY()); buf.writeFloat(d.velZ());
            buf.writeFloat(d.gravity());
            buf.writeFloat(d.drag());
            buf.writeBoolean(d.glow());
            buf.writeFloat(d.spin());
            buf.writeUtf(d.attachBone(), 64);
            buf.writeUtf(d.playMode(), 16);
            buf.writeFloat(d.duration());
            buf.writeFloat(d.offX()); buf.writeFloat(d.offY()); buf.writeFloat(d.offZ());
            buf.writeBoolean(d.localSpace());
        }
    }

    public static ParticlePacket decode(FriendlyByteBuf buf) {
        int action = buf.readByte();
        String id = buf.readUtf(128);
        String instId = buf.readUtf(128);
        if (action == CLEAR) return clear();
        if (action == STOP_INSTANCE) return stopInstance(instId.isEmpty() ? id : instId);
        String dim = buf.readUtf(128);
        double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
        boolean hasUuid = buf.readBoolean();
        UUID uuid = hasUuid ? buf.readUUID() : ZERO_UUID;
        int cnt = buf.readVarInt();
        String bone = buf.readUtf(64);
        byte playMode = buf.readByte();
        float durationSec = buf.readFloat();
        float offX = buf.readFloat(), offY = buf.readFloat(), offZ = buf.readFloat();
        boolean hasTarget = buf.readBoolean();
        double tx = 0, ty = 0, tz = 0;
        if (hasTarget) {
            tx = buf.readDouble(); ty = buf.readDouble(); tz = buf.readDouble();
        }
        boolean hasTargetUuid = buf.readBoolean();
        UUID destUuid = hasTargetUuid ? buf.readUUID() : ZERO_UUID;
        float speedMul = buf.readFloat();
        ParticleDefinition def = null;
        if (buf.readBoolean()) {
            def = new ParticleDefinition(
                    buf.readUtf(128), buf.readUtf(24), buf.readUtf(192),
                    buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readInt(), buf.readInt(), buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readFloat(),
                    buf.readUtf(64),
                    buf.readUtf(16), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readBoolean());
        }
        return new ParticlePacket(action, id, instId, dim, x, y, z, hasUuid, uuid, cnt, bone,
                playMode, durationSec, offX, offY, offZ, hasTarget, tx, ty, tz, hasTargetUuid, destUuid, speedMul, def);
    }

    public static void handle(ParticlePacket p, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientParticleSystem.onPacket(p)));
        context.setPacketHandled(true);
    }
}
