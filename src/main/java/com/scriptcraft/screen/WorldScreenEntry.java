package com.scriptcraft.screen;

import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Описание мирового интерактивного 3D-экрана (In-World NanoVG Surface).
 * Отрисовывается прямо на 3D-плоскости в мире и принимает клики всех игроков по лучу взгляда.
 */
public record WorldScreenEntry(
        String id,
        String dimension,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        float worldWidth,
        float worldHeight,
        int resWidth,
        int resHeight,
        float interactDistance,
        boolean doubleSided,
        List<ScreenElement> elements,
        @Nullable String ownerScript,
        ScreenAnim anim,
        byte hologramMode,
        float spinSpeed
) {
    /** Фиксированная ориентация по yaw/pitch. */
    public static final byte HOLO_NONE = 0;
    /** Полная голограмма-биллборд: всегда поворачивается на месте лицом к камере игрока (Yaw + Pitch). */
    public static final byte HOLO_BILLBOARD = 1;
    /** Голограмма-вращение: сама непрерывно крутится на месте вокруг вертикальной оси Y. */
    public static final byte HOLO_SPIN = 2;
    /** Вертикальная голограмма: поворачивается на месте к игроку только по горизонтали (Yaw), сохраняя Pitch. */
    public static final byte HOLO_VERTICAL = 3;

    public WorldScreenEntry(
            String id, String dimension, double x, double y, double z,
            float yaw, float pitch, float worldWidth, float worldHeight,
            int resWidth, int resHeight, float interactDistance, boolean doubleSided,
            List<ScreenElement> elements, @Nullable String ownerScript) {
        this(id, dimension, x, y, z, yaw, pitch, worldWidth, worldHeight,
                resWidth, resHeight, interactDistance, doubleSided, elements, ownerScript,
                ScreenAnim.NONE, HOLO_NONE, 0f);
    }

    public WorldScreenEntry(
            String id, String dimension, double x, double y, double z,
            float yaw, float pitch, float worldWidth, float worldHeight,
            int resWidth, int resHeight, float interactDistance, boolean doubleSided,
            List<ScreenElement> elements, @Nullable String ownerScript, ScreenAnim anim) {
        this(id, dimension, x, y, z, yaw, pitch, worldWidth, worldHeight,
                resWidth, resHeight, interactDistance, doubleSided, elements, ownerScript,
                anim, HOLO_NONE, 0f);
    }

    public WorldScreenEntry {
        anim = anim == null ? ScreenAnim.NONE : anim;
    }

    public boolean effectiveDoubleSided() {
        return doubleSided || hologramMode != HOLO_NONE;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(id, 128);
        buf.writeUtf(dimension, 128);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeFloat(yaw);
        buf.writeFloat(pitch);
        buf.writeFloat(worldWidth);
        buf.writeFloat(worldHeight);
        buf.writeVarInt(resWidth);
        buf.writeVarInt(resHeight);
        buf.writeFloat(interactDistance);
        buf.writeBoolean(doubleSided);
        int count = Math.min(elements.size(), ScreenDescription.MAX_ELEMENTS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            ScreenElement.write(elements.get(i), buf);
        }
        anim.write(buf);
        buf.writeByte(hologramMode);
        buf.writeFloat(spinSpeed);
    }

    public static WorldScreenEntry read(FriendlyByteBuf buf) {
        String id = buf.readUtf(128);
        String dim = buf.readUtf(128);
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        float yaw = buf.readFloat();
        float pitch = buf.readFloat();
        float ww = buf.readFloat();
        float wh = buf.readFloat();
        int rw = buf.readVarInt();
        int rh = buf.readVarInt();
        float dist = buf.readFloat();
        boolean ds = buf.readBoolean();
        int count = Math.max(0, Math.min(ScreenDescription.MAX_ELEMENTS, buf.readVarInt()));
        List<ScreenElement> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(ScreenElement.read(buf));
        }
        ScreenAnim anim = buf.readableBytes() > 0 ? ScreenAnim.read(buf) : ScreenAnim.NONE;
        byte holoMode = buf.readableBytes() > 0 ? buf.readByte() : HOLO_NONE;
        float spinSpd = buf.readableBytes() >= 4 ? buf.readFloat() : 0f;
        return new WorldScreenEntry(id, dim, x, y, z, yaw, pitch, ww, wh, rw, rh, dist, ds, list, null, anim, holoMode, spinSpd);
    }

    public WorldScreenEntry withElements(List<ScreenElement> newElements) {
        return new WorldScreenEntry(id, dimension, x, y, z, yaw, pitch,
                worldWidth, worldHeight, resWidth, resHeight, interactDistance, doubleSided,
                newElements, ownerScript, anim, hologramMode, spinSpeed);
    }
}
