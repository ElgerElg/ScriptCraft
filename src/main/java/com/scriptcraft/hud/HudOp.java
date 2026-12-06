package com.scriptcraft.hud;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * Одна операция над HUD клиента. Пакет несёт пачку операций — так сервер отправляет только изменения
 * (новое значение полосы, новый текст, видимость), а не весь HUD заново.
 */
public sealed interface HudOp {
    /** Защита от слишком больших пакетов. */
    int MAX_ENTRIES = 256;

    Kind kind();

    void writeData(FriendlyByteBuf buf);

    /** Порядок важен для сети — новые операции добавлять в конец. */
    enum Kind {
        PUT, REMOVE, REMOVE_GROUP, CLEAR, VALUE, TEXT, VISIBLE, VANILLA,
        TWEEN, WAYPOINT, REMOVE_WAYPOINT, OVERLAY_FX, GROUP_ANIM
    }

    /** Добавить или заменить элементы (по id). */
    record Put(List<HudEntry> entries) implements HudOp {
        public Kind kind() {
            return Kind.PUT;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeVarInt(entries.size());
            for (HudEntry e : entries) {
                e.write(buf);
            }
        }
    }

    /** Удалить элемент по id. */
    record Remove(String id) implements HudOp {
        public Kind kind() {
            return Kind.REMOVE;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(id);
        }
    }

    /** Удалить все элементы группы. */
    record RemoveGroup(String group) implements HudOp {
        public Kind kind() {
            return Kind.REMOVE_GROUP;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(group);
        }
    }

    /** Удалить всё (кроме настроек ванильного HUD — они отдельной операцией). */
    record Clear() implements HudOp {
        public Kind kind() {
            return Kind.CLEAR;
        }

        public void writeData(FriendlyByteBuf buf) {
        }
    }

    /** Новые value/max полосы. */
    record Value(String id, String value, String max) implements HudOp {
        public Kind kind() {
            return Kind.VALUE;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(id);
            buf.writeUtf(value);
            buf.writeUtf(max);
        }
    }

    /** Новый текст (текстовый элемент, надпись на полосе, текстовый слот). */
    record Text(String id, String text) implements HudOp {
        public Kind kind() {
            return Kind.TEXT;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(id);
            buf.writeUtf(text);
        }
    }

    /** Показать/скрыть элемент. */
    record Visible(String id, boolean visible) implements HudOp {
        public Kind kind() {
            return Kind.VISIBLE;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(id);
            buf.writeBoolean(visible);
        }
    }

    /** Полная маска скрытых частей ванильного HUD ({@link VanillaHudPart}). */
    record Vanilla(int hiddenMask) implements HudOp {
        public Kind kind() {
            return Kind.VANILLA;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeVarInt(hiddenMask);
        }
    }

    /** Плавная клиентская анимация (tween) отдельного элемента или целой группы HUD. */
    record Tween(boolean groupMode, String id, boolean hasPos, int toX, int toY,
                 float toAlpha, float toScale, float toRot, int durationMs, String easing) implements HudOp {
        public Kind kind() {
            return Kind.TWEEN;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeBoolean(groupMode);
            buf.writeUtf(id);
            buf.writeBoolean(hasPos);
            buf.writeVarInt(toX);
            buf.writeVarInt(toY);
            buf.writeFloat(toAlpha);
            buf.writeFloat(toScale);
            buf.writeFloat(toRot);
            buf.writeVarInt(durationMs);
            buf.writeUtf(easing);
        }
    }

    /** 3D-маркер мира (World-to-Screen Waypoint) на экране игрока. */
    record Waypoint(String id, String dimension, double x, double y, double z,
                    String label, String icon, int color, boolean clampEdge, double maxDist) implements HudOp {
        public Kind kind() {
            return Kind.WAYPOINT;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(id);
            buf.writeUtf(dimension);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            buf.writeUtf(label);
            buf.writeUtf(icon);
            buf.writeInt(color);
            buf.writeBoolean(clampEdge);
            buf.writeDouble(maxDist);
        }
    }

    /** Удалить один 3D-маркер по id (или все маркеры, если id пустой). */
    record RemoveWaypoint(String id) implements HudOp {
        public Kind kind() {
            return Kind.REMOVE_WAYPOINT;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(id);
        }
    }

    /** Полноэкранные эффекты и шутерные/RPG-оверлеи (vignette, flash, shake, hitmarker, damage_arc, crosshair). */
    record OverlayFx(String fxKind, int color, float intensity, int durationMs,
                     float param1, double srcX, double srcZ, String style) implements HudOp {
        public Kind kind() {
            return Kind.OVERLAY_FX;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(fxKind);
            buf.writeInt(color);
            buf.writeFloat(intensity);
            buf.writeVarInt(durationMs);
            buf.writeFloat(param1);
            buf.writeDouble(srcX);
            buf.writeDouble(srcZ);
            buf.writeUtf(style);
        }
    }

    /** Общая анимация целой группы HUD (появление, цикл, закрытие). */
    record GroupAnim(String group, com.scriptcraft.screen.ScreenAnim anim) implements HudOp {
        public Kind kind() {
            return Kind.GROUP_ANIM;
        }

        public void writeData(FriendlyByteBuf buf) {
            buf.writeUtf(group);
            (anim == null ? com.scriptcraft.screen.ScreenAnim.NONE : anim).write(buf);
        }
    }

    static void write(HudOp op, FriendlyByteBuf buf) {
        buf.writeEnum(op.kind());
        op.writeData(buf);
    }

    static HudOp read(FriendlyByteBuf buf) {
        Kind kind = buf.readEnum(Kind.class);
        return switch (kind) {
            case PUT -> {
                int n = buf.readVarInt();
                if (n < 0 || n > MAX_ENTRIES) {
                    throw new IllegalArgumentException("Слишком много элементов HUD: " + n);
                }
                List<HudEntry> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    list.add(HudEntry.read(buf));
                }
                yield new Put(list);
            }
            case REMOVE -> new Remove(buf.readUtf());
            case REMOVE_GROUP -> new RemoveGroup(buf.readUtf());
            case CLEAR -> new Clear();
            case VALUE -> new Value(buf.readUtf(), buf.readUtf(), buf.readUtf());
            case TEXT -> new Text(buf.readUtf(), buf.readUtf());
            case VISIBLE -> new Visible(buf.readUtf(), buf.readBoolean());
            case VANILLA -> new Vanilla(buf.readVarInt());
            case TWEEN -> new Tween(buf.readBoolean(), buf.readUtf(), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readVarInt(), buf.readUtf());
            case WAYPOINT -> new Waypoint(buf.readUtf(), buf.readUtf(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readUtf(), buf.readUtf(), buf.readInt(), buf.readBoolean(), buf.readDouble());
            case REMOVE_WAYPOINT -> new RemoveWaypoint(buf.readUtf());
            case OVERLAY_FX -> new OverlayFx(buf.readUtf(), buf.readInt(), buf.readFloat(),
                    buf.readVarInt(), buf.readFloat(), buf.readDouble(), buf.readDouble(), buf.readUtf());
            case GROUP_ANIM -> new GroupAnim(buf.readUtf(), com.scriptcraft.screen.ScreenAnim.read(buf));
        };
    }
}
