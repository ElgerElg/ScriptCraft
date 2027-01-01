package com.scriptcraft.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Сервер -> клиент:
 * - плавный пролёт камеры / катсцена по точкам сплайна (Catmull-Rom);
 * - удалённые CCTV-камеры в дальних чанках (v1.5.5);
 * - закреплённая камера от 3-го лица / орбиты вокруг игрока или сущности с блокировкой F5
 *   и плавным скриптовым поворотом камеры в любой момент (v1.5.7).
 */
public record CameraPathPacket(
        byte mode,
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
        boolean allowInteract,
        boolean lockPerspective,
        boolean followMode,
        int followEntityId,
        float orbitDistance,
        float orbitHeight,
        float orbitShoulder,
        float orbitYaw,
        float orbitPitch,
        boolean orbitRelativeYaw,
        boolean orbitClipWalls,
        int updateFlags,
        boolean freezeHitbox
) {
    public static final byte MODE_PLAY = 0;
    public static final byte MODE_STOP = 1;
    public static final byte MODE_UPDATE = 2;

    /** Клавиатура свободна (работают ванильные клавиши и on key скрипта; WASD-ходьба всё равно зависит от lockInput). */
    public static final byte KEYS_FREE = 0;
    /** Заблокированы ванильные клавиши (E/Q/F/1-9/T/TAB/F5), но on key скрипта работают (удобно для переключения CCTV). */
    public static final byte KEYS_LOCK_VANILLA = 1;
    /** Заблокированы и ванильные клавиши, и on key скрипта (кроме ESC и хоткея Studio для операторов). */
    public static final byte KEYS_LOCK_ALL = 2;

    // Битовые флаги для MODE_UPDATE (плавное изменение параметров активной камеры)
    public static final int UPD_YAW = 1;
    public static final int UPD_PITCH = 1 << 1;
    public static final int UPD_DISTANCE = 1 << 2;
    public static final int UPD_HEIGHT = 1 << 3;
    public static final int UPD_SHOULDER = 1 << 4;
    public static final int UPD_RELATIVE_YAW = 1 << 5;
    public static final int UPD_CLIP_WALLS = 1 << 6;
    public static final int UPD_DELTA = 1 << 7;
    public static final int UPD_SET_LOOK = 1 << 8;
    public static final int UPD_CLEAR_LOOK = 1 << 9;
    public static final int UPD_LOCK_PERSPECTIVE = 1 << 10;

    public record Waypoint(double x, double y, double z, float yaw, float pitch, boolean hasAngles) {
    }

    public boolean stop() {
        return mode == MODE_STOP;
    }

    public static CameraPathPacket stopCutscene() {
        return new CameraPathPacket(MODE_STOP, List.of(), 0, false, 0, 0, 0, -1,
                false, false, false, false, KEYS_FREE, false, false,
                false, false, -1, 0f, 0f, 0f, 0f, 0f, true, true, 0, false);
    }

    public static CameraPathPacket updateCamera(
            int durationTicks, int updateFlags,
            float yaw, float pitch, float distance, float height, float shoulder,
            boolean relativeYaw, boolean clipWalls, boolean lockPerspective,
            boolean hasLookTarget, double lookX, double lookY, double lookZ, int lookEntityId
    ) {
        return new CameraPathPacket(MODE_UPDATE, List.of(), durationTicks,
                hasLookTarget, lookX, lookY, lookZ, lookEntityId,
                false, false, false, false, KEYS_FREE, false, false,
                lockPerspective, false, -1, distance, height, shoulder, yaw, pitch,
                relativeYaw, clipWalls, updateFlags, false);
    }

    public static void encode(CameraPathPacket p, FriendlyByteBuf buf) {
        buf.writeByte(p.mode);
        if (p.mode == MODE_STOP) {
            return;
        }
        if (p.mode == MODE_UPDATE) {
            buf.writeVarInt(p.durationTicks);
            buf.writeVarInt(p.updateFlags);
            buf.writeFloat(p.orbitYaw);
            buf.writeFloat(p.orbitPitch);
            buf.writeFloat(p.orbitDistance);
            buf.writeFloat(p.orbitHeight);
            buf.writeFloat(p.orbitShoulder);
            buf.writeBoolean(p.orbitRelativeYaw);
            buf.writeBoolean(p.orbitClipWalls);
            buf.writeBoolean(p.lockPerspective);
            buf.writeBoolean(p.hasLookTarget);
            if (p.hasLookTarget) {
                buf.writeDouble(p.lookX);
                buf.writeDouble(p.lookY);
                buf.writeDouble(p.lookZ);
                buf.writeVarInt(p.lookEntityId);
            }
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
        buf.writeBoolean(p.lockPerspective);
        buf.writeBoolean(p.freezeHitbox);
        buf.writeBoolean(p.followMode);
        if (p.followMode) {
            buf.writeVarInt(p.followEntityId);
            buf.writeFloat(p.orbitDistance);
            buf.writeFloat(p.orbitHeight);
            buf.writeFloat(p.orbitShoulder);
            buf.writeFloat(p.orbitYaw);
            buf.writeFloat(p.orbitPitch);
            buf.writeBoolean(p.orbitRelativeYaw);
            buf.writeBoolean(p.orbitClipWalls);
        }
    }

    public static CameraPathPacket decode(FriendlyByteBuf buf) {
        byte mode = buf.readByte();
        if (mode == MODE_STOP) {
            return stopCutscene();
        }
        if (mode == MODE_UPDATE) {
            int dur = buf.readVarInt();
            int flags = buf.readVarInt();
            float yaw = buf.readFloat();
            float pitch = buf.readFloat();
            float dist = buf.readFloat();
            float height = buf.readFloat();
            float shoulder = buf.readFloat();
            boolean relYaw = buf.readBoolean();
            boolean clipWalls = buf.readBoolean();
            boolean lockPersp = buf.readBoolean();
            boolean hasLook = buf.readBoolean();
            double lx = 0, ly = 0, lz = 0;
            int entId = -1;
            if (hasLook) {
                lx = buf.readDouble();
                ly = buf.readDouble();
                lz = buf.readDouble();
                entId = buf.readVarInt();
            }
            return updateCamera(dur, flags, yaw, pitch, dist, height, shoulder,
                    relYaw, clipWalls, lockPersp, hasLook, lx, ly, lz, entId);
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
        boolean lockPersp = buf.readBoolean();
        boolean freezeHitbox = buf.readBoolean();
        boolean followMode = buf.readBoolean();
        int followEntId = -1;
        float dist = 3.5f, height = 1.65f, shoulder = 0f, yaw = 0f, pitch = 12f;
        boolean relYaw = true, clipWalls = true;
        if (followMode) {
            followEntId = buf.readVarInt();
            dist = buf.readFloat();
            height = buf.readFloat();
            shoulder = buf.readFloat();
            yaw = buf.readFloat();
            pitch = buf.readFloat();
            relYaw = buf.readBoolean();
            clipWalls = buf.readBoolean();
        }
        return new CameraPathPacket(MODE_PLAY, pts, dur, hasLook, lx, ly, lz, entId,
                lock, lockLook, hideHand, infinite, keyLockMode, remoteView, allowInteract,
                lockPersp, followMode, followEntId, dist, height, shoulder, yaw, pitch,
                relYaw, clipWalls, 0, freezeHitbox);
    }

    public static void handle(CameraPathPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                com.scriptcraft.client.ClientPacketHandler.cameraPath(packet)));
        ctx.get().setPacketHandled(true);
    }
}
