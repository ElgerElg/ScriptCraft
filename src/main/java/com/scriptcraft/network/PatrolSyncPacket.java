package com.scriptcraft.network;

import com.scriptcraft.client.ClientRegionCamera;
import com.scriptcraft.script.parser.PatrolDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Сервер -> клиент: синхронизация маршрутов патрулирования для 3D-визуализации в Studio. */
public record PatrolSyncPacket(List<PatrolDefinition> patrols) {

    public static void encode(PatrolSyncPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.patrols.size());
        for (PatrolDefinition p : msg.patrols) {
            buf.writeUtf(p.id());
            buf.writeUtf(p.world());
            buf.writeUtf(p.mode());
            buf.writeDouble(p.speed());
            buf.writeVarInt(p.points().size());
            for (PatrolDefinition.Waypoint wp : p.points()) {
                buf.writeDouble(wp.x());
                buf.writeDouble(wp.y());
                buf.writeDouble(wp.z());
                buf.writeVarInt(wp.waitTicks());
                buf.writeFloat(wp.lookYaw());
                buf.writeFloat(wp.lookPitch());
                buf.writeBoolean(wp.hasLook());
            }
        }
    }

    public static PatrolSyncPacket decode(FriendlyByteBuf buf) {
        int n = Math.max(0, Math.min(512, buf.readVarInt()));
        List<PatrolDefinition> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String id = buf.readUtf();
            String world = buf.readUtf();
            String mode = buf.readUtf();
            double speed = buf.readDouble();
            int wn = Math.max(0, Math.min(512, buf.readVarInt()));
            List<PatrolDefinition.Waypoint> pts = new ArrayList<>(wn);
            for (int j = 0; j < wn; j++) {
                pts.add(new PatrolDefinition.Waypoint(
                        buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readBoolean()
                ));
            }
            list.add(new PatrolDefinition(id, world, mode, speed, pts));
        }
        return new PatrolSyncPacket(list);
    }

    public static void handle(PatrolSyncPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientRegionCamera.setServerPatrols(msg.patrols));
        ctx.get().setPacketHandled(true);
    }
}
