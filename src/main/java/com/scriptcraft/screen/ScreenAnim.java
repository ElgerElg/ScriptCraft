package com.scriptcraft.screen;

import net.minecraft.network.FriendlyByteBuf;

import java.util.Locale;

/**
 * Настройки анимации всего экрана / HUD / 3D-экрана целиком:
 * появление (enter), цикл (idle), закрытие (exit), длительности (inMs/outMs), амплитуда и кривая плавности (ease).
 */
public record ScreenAnim(
        String enterAnim,
        String idleAnim,
        String exitAnim,
        int inMs,
        int outMs,
        float amp,
        String ease
) {
    public static final int DEFAULT_IN_MS = 320;
    public static final int DEFAULT_OUT_MS = 260;

    public static final ScreenAnim NONE = new ScreenAnim("", "", "", DEFAULT_IN_MS, DEFAULT_OUT_MS, 1.0f, "");

    public ScreenAnim {
        enterAnim = norm(enterAnim);
        idleAnim = norm(idleAnim);
        exitAnim = norm(exitAnim);
        inMs = inMs <= 0 ? DEFAULT_IN_MS : Math.max(40, Math.min(5000, inMs));
        outMs = outMs <= 0 ? DEFAULT_OUT_MS : Math.max(40, Math.min(5000, outMs));
        amp = amp <= 0.01f ? 1.0f : Math.max(0.1f, Math.min(5.0f, amp));
        ease = norm(ease);
    }

    private static String norm(String s) {
        if (s == null) return "";
        String c = s.strip().toLowerCase(Locale.ROOT).replace('-', '_');
        return ("none".equals(c) || "off".equals(c)) ? "" : c;
    }

    public boolean isEmpty() {
        return enterAnim.isEmpty() && idleAnim.isEmpty() && exitAnim.isEmpty();
    }

    public void write(FriendlyByteBuf buf) {
        boolean empty = isEmpty();
        buf.writeBoolean(!empty);
        if (!empty) {
            buf.writeUtf(enterAnim, 32);
            buf.writeUtf(idleAnim, 32);
            buf.writeUtf(exitAnim, 32);
            buf.writeVarInt(inMs);
            buf.writeVarInt(outMs);
            buf.writeFloat(amp);
            buf.writeUtf(ease, 32);
        }
    }

    public static ScreenAnim read(FriendlyByteBuf buf) {
        if (buf.readableBytes() <= 0 || !buf.readBoolean()) {
            return NONE;
        }
        String en = buf.readUtf(32);
        String id = buf.readUtf(32);
        String ex = buf.readUtf(32);
        int in = buf.readVarInt();
        int out = buf.readVarInt();
        float am = buf.readFloat();
        String ea = buf.readUtf(32);
        return new ScreenAnim(en, id, ex, in, out, am, ea);
    }
}
