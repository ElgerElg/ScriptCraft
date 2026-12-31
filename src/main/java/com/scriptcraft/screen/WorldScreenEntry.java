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
        float spinSpeed,
        String clickMode,
        String clickSound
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
                ScreenAnim.NONE, HOLO_NONE, 0f, "", "");
    }

    public WorldScreenEntry(
            String id, String dimension, double x, double y, double z,
            float yaw, float pitch, float worldWidth, float worldHeight,
            int resWidth, int resHeight, float interactDistance, boolean doubleSided,
            List<ScreenElement> elements, @Nullable String ownerScript, ScreenAnim anim) {
        this(id, dimension, x, y, z, yaw, pitch, worldWidth, worldHeight,
                resWidth, resHeight, interactDistance, doubleSided, elements, ownerScript,
                anim, HOLO_NONE, 0f, "", "");
    }

    public WorldScreenEntry(
            String id, String dimension, double x, double y, double z,
            float yaw, float pitch, float worldWidth, float worldHeight,
            int resWidth, int resHeight, float interactDistance, boolean doubleSided,
            List<ScreenElement> elements, @Nullable String ownerScript, ScreenAnim anim,
            byte hologramMode, float spinSpeed) {
        this(id, dimension, x, y, z, yaw, pitch, worldWidth, worldHeight,
                resWidth, resHeight, interactDistance, doubleSided, elements, ownerScript,
                anim, hologramMode, spinSpeed, "", "");
    }

    public WorldScreenEntry {
        anim = anim == null ? ScreenAnim.NONE : anim;
        clickMode = clickMode == null ? "" : clickMode.strip();
        clickSound = clickSound == null ? "" : clickSound.strip();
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
        buf.writeUtf(clickMode, 256);
        buf.writeUtf(clickSound, 256);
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
        String cMode = buf.readableBytes() > 0 ? buf.readUtf(256) : "";
        String cSound = buf.readableBytes() > 0 ? buf.readUtf(256) : "";
        return new WorldScreenEntry(id, dim, x, y, z, yaw, pitch, ww, wh, rw, rh, dist, ds, list, null, anim, holoMode, spinSpd, cMode, cSound);
    }

    public WorldScreenEntry withElements(List<ScreenElement> newElements) {
        return new WorldScreenEntry(id, dimension, x, y, z, yaw, pitch,
                worldWidth, worldHeight, resWidth, resHeight, interactDistance, doubleSided,
                newElements, ownerScript, anim, hologramMode, spinSpeed, clickMode, clickSound);
    }

    /** Проверяет, кликабелен ли элемент с учётом индивидуального флага элемента и глобального clickMode экрана. */
    public boolean isElementClickable(ScreenElement el) {
        if (el == null || ScreenMeta.isHidden(el) || ScreenMeta.isDisabled(el)) return false;
        Boolean ov = ScreenMeta.clickOverride(el);
        if (ov != null) return ov;
        String mode = clickMode.toLowerCase(java.util.Locale.ROOT);
        if (mode.equals("none") || mode.equals("off") || mode.equals("false")) return false;
        if (mode.equals("all") || mode.equals("*")) return true;
        if (!mode.isEmpty() && !mode.equals("auto") && !mode.equals("interactive") && !mode.equals("default")) {
            String kind = elementKindKey(el);
            for (String tok : mode.split("[,;\\s]+")) {
                String t = tok.strip();
                if (t.isEmpty()) continue;
                if (t.equals("all") || t.equals("*")) return true;
                if (t.equals(kind)) return true;
                if (t.equals("buttons") && kind.equals("button")) return true;
                if (t.equals("lists") && kind.equals("list")) return true;
                if (t.equals("sliders") && kind.equals("slider")) return true;
                if (t.equals("toggles") && kind.equals("toggle")) return true;
                if (t.equals("slots") && kind.equals("slot")) return true;
                if (t.equals("images") && kind.equals("image")) return true;
                if (t.equals("texts") && kind.equals("text")) return true;
                if (t.equals("boxes") && kind.equals("box")) return true;
                if (t.equals("bars") && kind.equals("bar")) return true;
                if ((t.equals("entities") || t.equals("player") || t.equals("players")) && kind.equals("entity")) return true;
                if ((t.equals("camera") || t.equals("cameras") || t.equals("mirror") || t.equals("mirrors")) && kind.equals("camera")) return true;
            }
            return false;
        }
        // Режим auto/interactive по умолчанию: интерактивные контролы + любые элементы с привязанным action
        if (el instanceof ButtonElement || el instanceof ToggleElement || el instanceof SliderElement
                || el instanceof ListElement) {
            return true;
        }
        if (el instanceof TextElement t) return !ScreenMeta.rawAction(t.action()).isEmpty();
        if (el instanceof ImageElement img) return !ScreenMeta.rawAction(img.action()).isEmpty();
        if (el instanceof SlotElement s) return !ScreenMeta.rawAction(s.action()).isEmpty();
        if (el instanceof EntityElement ent) return !ScreenMeta.rawAction(ent.action()).isEmpty();
        if (el instanceof CameraElement cam) return !ScreenMeta.rawAction(cam.action()).isEmpty();
        return false;
    }

    public static String elementKindKey(ScreenElement el) {
        if (el instanceof ButtonElement) return "button";
        if (el instanceof ToggleElement) return "toggle";
        if (el instanceof SliderElement) return "slider";
        if (el instanceof ListElement) return "list";
        if (el instanceof InputElement) return "input";
        if (el instanceof ImageElement) return "image";
        if (el instanceof SlotElement) return "slot";
        if (el instanceof BarElement) return "bar";
        if (el instanceof EntityElement) return "entity";
        if (el instanceof CameraElement) return "camera";
        if (el instanceof TextElement t) {
            return (t.text().isEmpty() && ScreenMeta.boxStyle(t) != null) ? "box" : "text";
        }
        return "other";
    }

    /** Возвращает эффективный звук клика: индивидуальный у элемента -> глобальный у экрана -> "" (стандартный клик). */
    public String effectiveClickSound(ScreenElement el) {
        String elSnd = el == null ? "" : ScreenMeta.clickSound(el);
        if (!elSnd.isEmpty()) return elSnd;
        return clickSound;
    }
}
