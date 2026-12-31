package com.scriptcraft.network;

import com.scriptcraft.client.ClientLookTracker;
import com.scriptcraft.hud.HudEntry;
import com.scriptcraft.hud.LookFilter;
import com.scriptcraft.screen.ScreenAnim;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: синхронизация правил клиентского Look-HUD и отслеживания прицела (v1.5.4).
 */
public record LookSyncPacket(
        byte op,
        boolean trackEvents,
        double eventRange,
        List<LookFilter> locationHotspots,
        List<ClientRule> rules,
        String groupId,
        List<HudEntry> updatedEntries,
        String targetFingerprint
) {
    public static final byte OP_CONFIG = 0;
    public static final byte OP_UPDATE_GROUP = 1;
    public static final byte OP_REMOVE_GROUP = 2;

    public record ClientRule(
            String groupId,
            LookFilter filter,
            List<HudEntry> entries,
            @Nullable ScreenAnim groupAnim,
            boolean needsServerRefresh
    ) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(groupId);
            filter.write(buf);
            buf.writeVarInt(entries.size());
            for (HudEntry e : entries) e.write(buf);
            buf.writeBoolean(groupAnim != null && !groupAnim.isEmpty());
            if (groupAnim != null && !groupAnim.isEmpty()) groupAnim.write(buf);
            buf.writeBoolean(needsServerRefresh);
        }

        public static ClientRule read(FriendlyByteBuf buf) {
            String gid = buf.readUtf();
            LookFilter f = LookFilter.read(buf);
            int n = Math.max(0, Math.min(256, buf.readVarInt()));
            List<HudEntry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(HudEntry.read(buf));
            ScreenAnim anim = buf.readBoolean() ? ScreenAnim.read(buf) : null;
            boolean srv = buf.readBoolean();
            return new ClientRule(gid, f, list, anim, srv);
        }
    }

    public static LookSyncPacket config(boolean trackEvents, double eventRange,
                                        List<LookFilter> hotspots, List<ClientRule> rules) {
        return new LookSyncPacket(OP_CONFIG, trackEvents, eventRange,
                hotspots == null ? List.of() : List.copyOf(hotspots),
                rules == null ? List.of() : List.copyOf(rules), "", List.of(), "");
    }

    public static LookSyncPacket updateGroup(String groupId, List<HudEntry> entries, String targetFingerprint) {
        return new LookSyncPacket(OP_UPDATE_GROUP, false, 0, List.of(), List.of(),
                groupId, entries == null ? List.of() : List.copyOf(entries),
                targetFingerprint == null ? "" : targetFingerprint);
    }

    public static LookSyncPacket removeGroup(String groupId) {
        return new LookSyncPacket(OP_REMOVE_GROUP, false, 0, List.of(), List.of(), groupId, List.of(), "");
    }

    public static void encode(LookSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeByte(msg.op);
        if (msg.op == OP_CONFIG) {
            buf.writeBoolean(msg.trackEvents);
            buf.writeDouble(msg.eventRange);
            buf.writeVarInt(msg.locationHotspots.size());
            for (LookFilter lf : msg.locationHotspots) lf.write(buf);
            buf.writeVarInt(msg.rules.size());
            for (ClientRule r : msg.rules) r.write(buf);
        } else if (msg.op == OP_UPDATE_GROUP) {
            buf.writeUtf(msg.groupId);
            buf.writeUtf(msg.targetFingerprint == null ? "" : msg.targetFingerprint, 128);
            buf.writeVarInt(msg.updatedEntries.size());
            for (HudEntry e : msg.updatedEntries) e.write(buf);
        } else if (msg.op == OP_REMOVE_GROUP) {
            buf.writeUtf(msg.groupId);
        }
    }

    public static LookSyncPacket decode(FriendlyByteBuf buf) {
        byte op = buf.readByte();
        if (op == OP_CONFIG) {
            boolean track = buf.readBoolean();
            double range = buf.readDouble();
            int hn = Math.max(0, Math.min(256, buf.readVarInt()));
            List<LookFilter> hotspots = new ArrayList<>(hn);
            for (int i = 0; i < hn; i++) hotspots.add(LookFilter.read(buf));
            int rn = Math.max(0, Math.min(128, buf.readVarInt()));
            List<ClientRule> rules = new ArrayList<>(rn);
            for (int i = 0; i < rn; i++) rules.add(ClientRule.read(buf));
            return config(track, range, hotspots, rules);
        }
        if (op == OP_UPDATE_GROUP) {
            String gid = buf.readUtf();
            String fp = buf.readUtf(128);
            int n = Math.max(0, Math.min(256, buf.readVarInt()));
            List<HudEntry> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(HudEntry.read(buf));
            return updateGroup(gid, list, fp);
        }
        String gid = buf.readUtf();
        return removeGroup(gid);
    }

    public static void handle(LookSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientLookTracker.onSync(msg)));
        ctx.get().setPacketHandled(true);
    }
}
