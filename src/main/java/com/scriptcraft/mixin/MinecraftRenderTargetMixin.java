package com.scriptcraft.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Позволяет безопасно подменять mainRenderTarget на внеэкранный TextureTarget (FBO)
 * на время рендера живых 3D-мониторов, камер наблюдения и зеркал (PiP Render-to-Texture).
 */
@Mixin(Minecraft.class)
public interface MinecraftRenderTargetMixin {
    @Mutable
    @Accessor("mainRenderTarget")
    void scriptcraft$setMainRenderTarget(RenderTarget target);
}
