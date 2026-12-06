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
        @Nullable String ownerScript
) {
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
        return new WorldScreenEntry(id, dim, x, y, z, yaw, pitch, ww, wh, rw, rh, dist, ds, list, null);
    }

    public WorldScreenEntry withElements(List<ScreenElement> newElements) {
        return new WorldScreenEntry(id, dimension, x, y, z, yaw, pitch,
                worldWidth, worldHeight, resWidth, resHeight, interactDistance, doubleSided, newElements, ownerScript);
    }
}
