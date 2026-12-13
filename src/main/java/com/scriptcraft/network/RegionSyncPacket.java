package com.scriptcraft.network;

import com.scriptcraft.script.parser.RegionDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Синхронизация границ регионов ({@code define region}) с сервера на клиент (v1.4.3)
 * для 3D-визуализации границ в мире и режима свободной 3D-камеры выделения в Studio.
 */
public record RegionSyncPacket(List<RegionVisual> regions, boolean showAll, String focusRegionId) {

    public record RegionVisual(
            String id,
            String displayName,
            String world,
            String shape,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            double centerX, double centerY, double centerZ,
            double radius,
            int color,
            int priority
    ) {
        public static RegionVisual from(RegionDefinition d) {
            return new RegionVisual(
                    d.id(), d.displayName(), d.world(), d.shape(),
                    d.minX(), d.minY(), d.minZ(), d.maxX(), d.maxY(), d.maxZ(),
                    d.centerX(), d.centerY(), d.centerZ(), d.radius(),
                    d.color(), d.priority());
        }

        public RegionDefinition toDef() {
            return new RegionDefinition(
                    id, displayName, world, shape,
                    minX, minY, minZ, maxX, maxY, maxZ,
                    centerX, centerY, centerZ, radius,
                    priority, color, Map.of(), "", "", "", "");
        }
    }

    public static void encode(RegionSyncPacket p, FriendlyByteBuf buf) {
        int n = Math.min(p.regions.size(), 2000);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            RegionVisual r = p.regions.get(i);
            buf.writeUtf(r.id(), 128);
            buf.writeUtf(r.displayName(), 128);
            buf.writeUtf(r.world(), 128);
            buf.writeUtf(r.shape(), 16);
            buf.writeDouble(r.minX());
            buf.writeDouble(r.minY());
            buf.writeDouble(r.minZ());
            buf.writeDouble(r.maxX());
            buf.writeDouble(r.maxY());
            buf.writeDouble(r.maxZ());
            buf.writeDouble(r.centerX());
            buf.writeDouble(r.centerY());
            buf.writeDouble(r.centerZ());
            buf.writeDouble(r.radius());
            buf.writeInt(r.color());
            buf.writeVarInt(r.priority());
        }
        buf.writeBoolean(p.showAll);
        buf.writeUtf(p.focusRegionId == null ? "" : p.focusRegionId, 128);
    }

    public static RegionSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.max(0, Math.min(buf.readVarInt(), 2000));
        List<RegionVisual> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            list.add(new RegionVisual(
                    buf.readUtf(128), buf.readUtf(128), buf.readUtf(128), buf.readUtf(16),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readInt(), buf.readVarInt()));
        }
        boolean showAll = buf.readBoolean();
        String focus = buf.readUtf(128);
        return new RegionSyncPacket(list, showAll, focus);
    }

    public static void handle(RegionSyncPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().setPacketHandled(true);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientRegionCamera.onServerRegions(p));
    }
}
