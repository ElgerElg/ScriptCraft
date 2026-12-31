package com.scriptcraft.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: привязка / отвязка 3D-моделей (.geo.json, включая кадрирование костей и rigged-броню)
 * или предметов к костям игрока или NPC (Props).
 */
public record PropAttachPacket(
        byte action,
        UUID targetUuid,
        String slotId,
        String bone,
        boolean itemMode,
        String modelOrItem,
        String texture,
        String animation,
        float ox, float oy, float oz,
        float rx, float ry, float rz,
        float scale,
        String boneFilter,
        String rigMap,
        String animFile,
        float animSpeed,
        String animMode,
        boolean fullBright,
        String glowTexture,
        int tintColor
) {
    public static final byte ATTACH = 0;
    public static final byte DETACH = 1;
    public static final byte CLEAR_ENTITY = 2;
    public static final byte CLEAR_ALL = 3;

    public PropAttachPacket(byte action, UUID targetUuid, String slotId, String bone, boolean itemMode,
                            String modelOrItem, String texture, String animation,
                            float ox, float oy, float oz, float rx, float ry, float rz, float scale) {
        this(action, targetUuid, slotId, bone, itemMode, modelOrItem, texture, animation,
                ox, oy, oz, rx, ry, rz, scale, "", "", "", 1.0f, "auto", false, "", 0xFFFFFFFF);
    }

    public PropAttachPacket(byte action, UUID targetUuid, String slotId, String bone, boolean itemMode,
                            String modelOrItem, String texture, String animation,
                            float ox, float oy, float oz, float rx, float ry, float rz, float scale,
                            String boneFilter, String rigMap) {
        this(action, targetUuid, slotId, bone, itemMode, modelOrItem, texture, animation,
                ox, oy, oz, rx, ry, rz, scale, boneFilter, rigMap, "", 1.0f, "auto", false, "", 0xFFFFFFFF);
    }

    public PropAttachPacket {
        boneFilter = boneFilter == null ? "" : boneFilter;
        rigMap = rigMap == null ? "" : rigMap;
        animFile = animFile == null ? "" : animFile;
        animSpeed = Float.isFinite(animSpeed) ? Math.max(0f, Math.min(10f, animSpeed)) : 1.0f;
        animMode = (animMode == null || animMode.isBlank()) ? "auto" : animMode;
        glowTexture = glowTexture == null ? "" : glowTexture;
    }

    public static PropAttachPacket detach(UUID targetUuid, String slotId) {
        return new PropAttachPacket(DETACH, targetUuid, slotId, "", false, "", "", "", 0, 0, 0, 0, 0, 0, 1f, "", "", "", 1f, "auto", false, "", 0xFFFFFFFF);
    }

    public static PropAttachPacket clearEntity(UUID targetUuid) {
        return new PropAttachPacket(CLEAR_ENTITY, targetUuid, "", "", false, "", "", "", 0, 0, 0, 0, 0, 0, 1f, "", "", "", 1f, "auto", false, "", 0xFFFFFFFF);
    }

    public static PropAttachPacket clearAll() {
        return new PropAttachPacket(CLEAR_ALL, new UUID(0L, 0L), "", "", false, "", "", "", 0, 0, 0, 0, 0, 0, 1f, "", "", "", 1f, "auto", false, "", 0xFFFFFFFF);
    }

    public static void encode(PropAttachPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.action);
        if (p.action == CLEAR_ALL) {
            return;
        }
        buf.writeUUID(p.targetUuid);
        if (p.action == CLEAR_ENTITY) {
            return;
        }
        buf.writeUtf(p.slotId, 128);
        if (p.action == DETACH) {
            return;
        }
        buf.writeUtf(p.bone, 64);
        buf.writeBoolean(p.itemMode);
        buf.writeUtf(p.modelOrItem, 256);
        buf.writeUtf(p.texture, 256);
        buf.writeUtf(p.animation, 256);
        buf.writeFloat(p.ox);
        buf.writeFloat(p.oy);
        buf.writeFloat(p.oz);
        buf.writeFloat(p.rx);
        buf.writeFloat(p.ry);
        buf.writeFloat(p.rz);
        buf.writeFloat(p.scale);
        buf.writeUtf(p.boneFilter, 512);
        buf.writeUtf(p.rigMap, 1024);
        buf.writeUtf(p.animFile, 256);
        buf.writeFloat(p.animSpeed);
        buf.writeUtf(p.animMode, 32);
        buf.writeBoolean(p.fullBright);
        buf.writeUtf(p.glowTexture, 256);
        buf.writeInt(p.tintColor);
    }

    public static PropAttachPacket decode(FriendlyByteBuf buf) {
        byte action = buf.readByte();
        if (action == CLEAR_ALL) {
            return clearAll();
        }
        UUID uuid = buf.readUUID();
        if (action == CLEAR_ENTITY) {
            return clearEntity(uuid);
        }
        String slot = buf.readUtf(128);
        if (action == DETACH) {
            return detach(uuid, slot);
        }
        String bone = buf.readUtf(64);
        boolean itemMode = buf.readBoolean();
        String modelOrItem = buf.readUtf(256);
        String tex = buf.readUtf(256);
        String anim = buf.readUtf(256);
        float ox = buf.readFloat(), oy = buf.readFloat(), oz = buf.readFloat();
        float rx = buf.readFloat(), ry = buf.readFloat(), rz = buf.readFloat();
        float scale = buf.readFloat();
        String boneFilter = buf.readableBytes() > 0 ? buf.readUtf(512) : "";
        String rigMap = buf.readableBytes() > 0 ? buf.readUtf(1024) : "";
        String animFile = buf.readableBytes() > 0 ? buf.readUtf(256) : "";
        float animSpeed = buf.readableBytes() >= 4 ? buf.readFloat() : 1.0f;
        String animMode = buf.readableBytes() > 0 ? buf.readUtf(32) : "auto";
        boolean fullBright = buf.readableBytes() > 0 && buf.readBoolean();
        String glowTexture = buf.readableBytes() > 0 ? buf.readUtf(256) : "";
        int tintColor = buf.readableBytes() >= 4 ? buf.readInt() : 0xFFFFFFFF;
        return new PropAttachPacket(ATTACH, uuid, slot, bone, itemMode, modelOrItem, tex, anim,
                ox, oy, oz, rx, ry, rz, scale, boneFilter, rigMap,
                animFile, animSpeed, animMode, fullBright, glowTexture, tintColor);
    }

    public static void handle(PropAttachPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientPacketHandler.propAttach(packet)));
        ctx.get().setPacketHandled(true);
    }
}
