package com.scriptcraft.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сервер -> клиент: плавный пролёт камеры / катсцена по точкам сплайна (Catmull-Rom)
 * и удалённые CCTV-камеры в дальних чанках (v1.5.5).
 */
public record CameraPathPacket(
        boolean stop,
        List<Waypoint> waypoints,
        int durationTicks,
        boolean hasLookTarget,
        double lookX,
        double lookY,
        double lookZ,
        int lookEntityId,
        boolean lockInput,
        boolean lockLook,
        boolean hideHand,
        boolean infinite,
        byte keyLockMode,
        boolean remoteView,
        boolean allowInteract
) {
    /** Клавиатура свободна (работают ванильные клавиши и on key скрипта; WASD-ходьба всё равно зависит от lockInput). */
    public static final byte KEYS_FREE = 0;
    /** Заблокированы ванильные клавиши (E/Q/F/1-9/T/TAB/F5), но on key скрипта работают (удобно для переключения CCTV). */
    public static final byte KEYS_LOCK_VANILLA = 1;
    /** Заблокированы и ванильные клавиши, и on key скрипта (кроме ESC и хоткея Studio для операторов). */
    public static final byte KEYS_LOCK_ALL = 2;

    public record Waypoint(double x, double y, double z, float yaw, float pitch, boolean hasAngles) {
    }

    public static CameraPathPacket stopCutscene() {
        return new CameraPathPacket(true, List.of(), 0, false, 0, 0, 0, -1, false, false, false, false, KEYS_FREE, false, false);
    }

    public static void encode(CameraPathPacket p, FriendlyByteBuf buf) {
        buf.writeBoolean(p.stop);
        if (p.stop) {
            return;
        }
        int count = Math.min(128, p.waypoints.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Waypoint w = p.waypoints.get(i);
            buf.writeDouble(w.x);
            buf.writeDouble(w.y);
            buf.writeDouble(w.z);
            buf.writeFloat(w.yaw);
            buf.writeFloat(w.pitch);
            buf.writeBoolean(w.hasAngles);
        }
        buf.writeVarInt(p.durationTicks);
        buf.writeBoolean(p.hasLookTarget);
        if (p.hasLookTarget) {
            buf.writeDouble(p.lookX);
            buf.writeDouble(p.lookY);
            buf.writeDouble(p.lookZ);
            buf.writeVarInt(p.lookEntityId);
        }
        buf.writeBoolean(p.lockInput);
        buf.writeBoolean(p.lockLook);
        buf.writeBoolean(p.hideHand);
        buf.writeBoolean(p.infinite);
        buf.writeByte(p.keyLockMode);
        buf.writeBoolean(p.remoteView);
        buf.writeBoolean(p.allowInteract);
    }

    public static CameraPathPacket decode(FriendlyByteBuf buf) {
        boolean stop = buf.readBoolean();
        if (stop) {
            return stopCutscene();
        }
        int count = Math.max(0, Math.min(128, buf.readVarInt()));
        List<Waypoint> pts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            pts.add(new Waypoint(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean()));
        }
        int dur = buf.readVarInt();
        boolean hasLook = buf.readBoolean();
        double lx = 0, ly = 0, lz = 0;
        int entId = -1;
        if (hasLook) {
            lx = buf.readDouble();
            ly = buf.readDouble();
            lz = buf.readDouble();
            entId = buf.readVarInt();
        }
        boolean lock = buf.readBoolean();
        boolean lockLook = buf.readBoolean();
        boolean hideHand = buf.readBoolean();
        boolean infinite = buf.readBoolean();
        byte keyLockMode = buf.readByte();
        boolean remoteView = buf.readBoolean();
        boolean allowInteract = buf.readBoolean();
        return new CameraPathPacket(false, pts, dur, hasLook, lx, ly, lz, entId,
                lock, lockLook, hideHand, infinite, keyLockMode, remoteView, allowInteract);
    }

    public static void handle(CameraPathPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientPacketHandler.cameraPath(packet)));
        ctx.get().setPacketHandled(true);
    }
}
