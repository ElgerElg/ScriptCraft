package com.scriptcraft.network;

import com.scriptcraft.client.ClientDecals;
import com.scriptcraft.script.runtime.DecalManager.DecalEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Сервер -> клиент: синхронизация мировых декалей / наклеек на поверхности блоков. */
public record DecalPacket(Op op, String id, List<DecalEntry> entries) {
    public enum Op {
        UPSERT, REMOVE, CLEAR_ALL, SYNC_ALL
    }

    public static DecalPacket upsert(DecalEntry entry) {
        return new DecalPacket(Op.UPSERT, entry.id(), List.of(entry));
    }

    public static DecalPacket remove(String id) {
        return new DecalPacket(Op.REMOVE, id, List.of());
    }

    public static DecalPacket clearAll() {
        return new DecalPacket(Op.CLEAR_ALL, "", List.of());
    }

    public static DecalPacket syncAll(List<DecalEntry> all) {
        return new DecalPacket(Op.SYNC_ALL, "", all);
    }

    public static void encode(DecalPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.op);
        buf.writeUtf(msg.id == null ? "" : msg.id);
        buf.writeVarInt(msg.entries.size());
        long now = System.currentTimeMillis();
        for (DecalEntry e : msg.entries) {
            buf.writeUtf(e.id());
            buf.writeUtf(e.worldKey());
            buf.writeDouble(e.x());
            buf.writeDouble(e.y());
            buf.writeDouble(e.z());
            buf.writeByte(e.face());
            buf.writeUtf(e.texture());
            buf.writeFloat(e.width());
            buf.writeFloat(e.height());
            buf.writeFloat(e.rotation());
            buf.writeInt(e.colorRgb());
            buf.writeFloat(e.alpha());
            buf.writeBoolean(e.emissive());
            // Передаём оставшееся время (мс), чтобы рассинхрон часов сервера/клиента не ломал fade-out!
            long rem = e.expireAtMs() > 0L ? Math.max(1L, e.expireAtMs() - now) : 0L;
            buf.writeVarLong(rem);
            buf.writeBoolean(e.persistent());
            buf.writeUtf(e.viewerUuid() == null ? "" : e.viewerUuid());
        }
    }

    public static DecalPacket decode(FriendlyByteBuf buf) {
        Op op = buf.readEnum(Op.class);
        String id = buf.readUtf();
        int n = Math.max(0, Math.min(4096, buf.readVarInt()));
        long now = System.currentTimeMillis();
        List<DecalEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String did = buf.readUtf();
            String wk = buf.readUtf();
            double x = buf.readDouble();
            double y = buf.readDouble();
            double z = buf.readDouble();
            byte face = buf.readByte();
            String tex = buf.readUtf();
            float w = buf.readFloat();
            float h = buf.readFloat();
            float rot = buf.readFloat();
            int rgb = buf.readInt();
            float alpha = buf.readFloat();
            boolean emissive = buf.readBoolean();
            long rem = buf.readVarLong();
            long expAt = rem > 0L ? (now + rem) : 0L;
            boolean persistent = buf.readBoolean();
            String viewer = buf.readUtf();
            list.add(new DecalEntry(did, wk, x, y, z, face, tex, w, h, rot, rgb, alpha, emissive, expAt, persistent, viewer));
        }
        return new DecalPacket(op, id, list);
    }

    public static void handle(DecalPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientDecals.handlePacket(msg));
        ctx.get().setPacketHandled(true);
    }
}
