package com.scriptcraft.script.parser;

import java.util.Locale;

/**
 * Описание переиспользуемого 3D-пропа/аттача из {@code define prop <id>:} (v1.4.4).
 * Создаётся и точно позиционируется мышью прямо в 3D-редакторе Prop Gizmo в ScriptCraft Studio!
 */
public record PropDefinition(
        String id,
        String bone,
        boolean itemMode,
        String modelOrItem,
        String texture,
        String animation,
        float ox, float oy, float oz,
        float rx, float ry, float rz,
        float scale
) {
    public PropDefinition {
        id = id == null ? "" : id.strip().toLowerCase(Locale.ROOT);
        bone = com.scriptcraft.script.runtime.PropManager.normalizeBone(bone);
        modelOrItem = modelOrItem == null ? "" : modelOrItem.strip();
        texture = texture == null ? "" : texture.strip();
        animation = animation == null ? "" : animation.strip();
        scale = Math.max(0.05f, Math.min(8f, scale));
    }
}
