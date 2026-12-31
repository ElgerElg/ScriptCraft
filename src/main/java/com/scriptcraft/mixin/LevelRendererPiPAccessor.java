package com.scriptcraft.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.PostChain;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Временное отключение Fabulous transparencyChain и entityEffect во время внеэкранного PiP-рендера,
 * чтобы рендер камер и зеркал работал стабильно на любом уровне графики (Fast, Fancy и Fabulous).
 */
@Mixin(LevelRenderer.class)
public interface LevelRendererPiPAccessor {
    @Accessor("transparencyChain")
    @Nullable
    PostChain scriptcraft$getTransparencyChain();

    @Accessor("transparencyChain")
    void scriptcraft$setTransparencyChain(@Nullable PostChain chain);

    @Accessor("entityEffect")
    @Nullable
    PostChain scriptcraft$getEntityEffect();

    @Accessor("entityEffect")
    void scriptcraft$setEntityEffect(@Nullable PostChain chain);
}
