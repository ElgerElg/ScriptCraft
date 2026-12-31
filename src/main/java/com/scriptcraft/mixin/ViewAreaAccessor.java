package com.scriptcraft.mixin;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * O(1) доступ к секции чанка в {@link ViewArea} для быстрого локального отбора чанков
 * во время внеэкранного PiP-рендера камер и зеркал (v1.5.7).
 */
@Mixin(ViewArea.class)
public interface ViewAreaAccessor {
    @Invoker("getRenderChunkAt")
    @Nullable
    ChunkRenderDispatcher.RenderChunk scriptcraft$getRenderChunkAt(BlockPos pos);
}
