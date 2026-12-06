package com.scriptcraft.screen;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** Полное описание экрана: заголовок + список элементов + затемнение + общие анимации экрана. */
public record ScreenDescription(String title, List<ScreenElement> elements, boolean dimBackground, ScreenAnim anim) {
    /** Защита от слишком больших пакетов. */
    public static final int MAX_ELEMENTS = 512;

    public ScreenDescription(String title, List<ScreenElement> elements) {
        this(title, elements, true, ScreenAnim.NONE);
    }

    public ScreenDescription(String title, List<ScreenElement> elements, boolean dimBackground) {
        this(title, elements, dimBackground, ScreenAnim.NONE);
    }

    public ScreenDescription {
        anim = anim == null ? ScreenAnim.NONE : anim;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(title);
        int count = Math.min(elements.size(), MAX_ELEMENTS);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            ScreenElement.write(elements.get(i), buf);
        }
        buf.writeBoolean(dimBackground);
        anim.write(buf);
    }

    public static ScreenDescription read(FriendlyByteBuf buf) {
        String title = buf.readUtf();
        int count = buf.readVarInt();
        if (count < 0 || count > MAX_ELEMENTS) {
            throw new IllegalArgumentException("Слишком много элементов экрана: " + count);
        }
        List<ScreenElement> elements = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            elements.add(ScreenElement.read(buf));
        }
        boolean dim = buf.readableBytes() <= 0 || buf.readBoolean();
        ScreenAnim anim = buf.readableBytes() > 0 ? ScreenAnim.read(buf) : ScreenAnim.NONE;
        return new ScreenDescription(title, elements, dim, anim);
    }
}
