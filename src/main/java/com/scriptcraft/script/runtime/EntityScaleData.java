package com.scriptcraft.script.runtime;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Параметры масштаба, отдельного визуального размера, кастомного хитбокса и высоты глаз сущности/игрока.
 * - baseScale: общий множитель (по умолчанию 1.0f).
 * - visualScale: отдельный множитель визуальной 3D-модели (<= 0 означает использовать baseScale).
 * - hitboxWidth / hitboxHeight: явный размер хитбокса в блоках (<= 0 означает масштабировать стандартный хитбокс на baseScale).
 * - eyeHeight: явная высота глаз камеры в блоках (<= 0 означает рассчитывать пропорционально высоте хитбокса/baseScale).
 */
public record EntityScaleData(
        float baseScale,
        float visualScale,
        float hitboxWidth,
        float hitboxHeight,
        float eyeHeight
) {
    public static final EntityScaleData DEFAULT = new EntityScaleData(1.0f, -1.0f, -1.0f, -1.0f, -1.0f);

    public boolean isDefault() {
        return Math.abs(baseScale - 1.0f) < 0.001f
                && visualScale <= 0f
                && hitboxWidth <= 0f
                && hitboxHeight <= 0f
                && eyeHeight <= 0f;
    }

    public float effectiveVisualScale() {
        return visualScale > 0f ? visualScale : baseScale;
    }

    public EntityScaleData withVisualScale(float vs) {
        return new EntityScaleData(baseScale, vs, hitboxWidth, hitboxHeight, eyeHeight);
    }

    public EntityScaleData withHitbox(float hw, float hh, float eh) {
        return new EntityScaleData(baseScale, visualScale, hw, hh, eh);
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeFloat(baseScale);
        buf.writeFloat(visualScale);
        buf.writeFloat(hitboxWidth);
        buf.writeFloat(hitboxHeight);
        buf.writeFloat(eyeHeight);
    }

    public static EntityScaleData read(FriendlyByteBuf buf) {
        return new EntityScaleData(
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat()
        );
    }
}
