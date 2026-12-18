package com.scriptcraft.network;

import com.scriptcraft.script.parser.ParticleDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сетевой пакет кастомных VFX-частиц и привязанных эмиттеров ({@code define particle}, v1.4.4).
 */
public record ParticlePacket(
        int action, // 0=BURST, 1=ATTACH_ENTITY, 2=DETACH_ENTITY, 3=ATTACH_BLOCK, 4=DETACH_BLOCK, 5=CLEAR
        String id,
        String dimension,
        double x, double y, double z,
        boolean hasUuid,
        UUID targetUuid,
        int overrideCount,
        String bone,
        ParticleDefinition def
) {
    public static final int BURST = 0;
    public static final int ATTACH_ENTITY = 1;
    public static final int DETACH_ENTITY = 2;
    public static final int ATTACH_BLOCK = 3;
    public static final int DETACH_BLOCK = 4;
    public static final int CLEAR = 5;

    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    public static ParticlePacket burst(String dim, double x, double y, double z, int count, ParticleDefinition def) {
        return new ParticlePacket(BURST, def.id(), dim, x, y, z, false, ZERO_UUID, count, def.attachBone(), def);
    }

    public static ParticlePacket attachEntity(UUID uuid, String bone, ParticleDefinition def) {
        return new ParticlePacket(ATTACH_ENTITY, def.id(), "", 0, 0, 0, true, uuid, def.count(), bone == null ? def.attachBone() : bone, def);
    }

    public static ParticlePacket detachEntity(UUID uuid, String id) {
        return new ParticlePacket(DETACH_ENTITY, id, "", 0, 0, 0, true, uuid, 0, "", null);
    }

    public static ParticlePacket clear() {
        return new ParticlePacket(CLEAR, "", "", 0, 0, 0, false, ZERO_UUID, 0, "", null);
    }

    public static void encode(ParticlePacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.action);
        buf.writeUtf(p.id == null ? "" : p.id, 128);
        if (p.action == CLEAR) return;
        buf.writeUtf(p.dimension == null ? "" : p.dimension, 128);
        buf.writeDouble(p.x); buf.writeDouble(p.y); buf.writeDouble(p.z);
        buf.writeBoolean(p.hasUuid);
        if (p.hasUuid) buf.writeUUID(p.targetUuid);
        buf.writeVarInt(p.overrideCount);
        buf.writeUtf(p.bone == null ? "" : p.bone, 64);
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
        }
    }

    public static ParticlePacket decode(FriendlyByteBuf buf) {
        int action = buf.readByte();
        String id = buf.readUtf(128);
        if (action == CLEAR) return clear();
        String dim = buf.readUtf(128);
        double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
        boolean hasUuid = buf.readBoolean();
        UUID uuid = hasUuid ? buf.readUUID() : ZERO_UUID;
        int cnt = buf.readVarInt();
        String bone = buf.readUtf(64);
        ParticleDefinition def = null;
        if (buf.readBoolean()) {
            def = new ParticleDefinition(
                    buf.readUtf(128), buf.readUtf(24), buf.readUtf(192),
                    buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readInt(), buf.readInt(), buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readFloat(),
                    buf.readUtf(64));
        }
        return new ParticlePacket(action, id, dim, x, y, z, hasUuid, uuid, cnt, bone, def);
    }

    public static void handle(ParticlePacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().setPacketHandled(true);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientParticleSystem.onPacket(p));
    }
}
