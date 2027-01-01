package com.scriptcraft.client;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Внутренний мост для гарантированного восстановления списка видимых чанков
 * основного экрана после завершения внеэкранного PiP-рендера (v1.5.7).
 */
@OnlyIn(Dist.CLIENT)
public interface PiPLevelRendererBridge {
    void scriptcraft$restorePiPChunks();
}
