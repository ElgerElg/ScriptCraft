package com.scriptcraft.mixin;

/**
 * Внутренний мост для гарантированного восстановления списка видимых чанков
 * основного экрана после завершения внеэкранного PiP-рендера (v1.5.7).
 */
public interface PiPLevelRendererBridge {
    void scriptcraft$restorePiPChunks();
}
