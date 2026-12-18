package com.scriptcraft.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.scriptcraft.ScriptCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.lwjgl.opengl.GL11;

import java.io.IOException;

/** Two separable passes. Never sample the render target currently bound for writing. */
final class ScreenEffects {
    private static ShaderInstance shader;
    private static TextureTarget horizontal;
    private static final long START = System.nanoTime();

    private ScreenEffects() {}

    static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(ScriptCraft.MODID, "atmosphere"), DefaultVertexFormat.POSITION_TEX),
                loaded -> shader = loaded);
    }

    static ShaderInstance shader() {
        return shader;
    }

    static void release() {
        if (horizontal != null) horizontal.destroyBuffers();
        horizontal = null;
    }

    static void render(float flash) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int w = main.width, h = main.height;
        if (w <= 0 || h <= 0) return;
        int previousTexture = RenderSystem.getShaderTexture(0);
        var previousShader = RenderSystem.getShader();
        try {
            if (horizontal == null || horizontal.width != w || horizontal.height != h) {
                release();
                horizontal = new TextureTarget(w, h, false, Minecraft.ON_OSX);
                horizontal.setFilterMode(GL11.GL_LINEAR);
            }
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            float time = (System.nanoTime() - START) * 1e-9f;
            horizontal.bindWrite(true);
            draw(main.getColorTextureId(), 0f, time, flash);
            main.bindWrite(true);
            draw(horizontal.getColorTextureId(), 1f, time, flash);
        } finally {
            main.bindWrite(true);
            restore(previousTexture, previousShader);
        }
    }

    static void vignette(int color, int alpha) {
        if (shader == null) return;
        int previousTexture = RenderSystem.getShaderTexture(0);
        var previousShader = RenderSystem.getShader();
        try {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            shader.safeGetUniform("Vignette").set(((color >> 16) & 255) / 255f,
                    ((color >> 8) & 255) / 255f, (color & 255) / 255f, alpha / 255f);
            draw(0, 2f, 0f, 0f);
        } finally {
            restore(previousTexture, previousShader);
        }
    }

    private static void restore(int texture, ShaderInstance previous) {
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(() -> previous);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static void draw(int texture, float pass, float time, float flash) {
        RenderSystem.setShader(() -> shader);
        RenderSystem.setShaderTexture(0, texture);
        shader.safeGetUniform("Frame").set(pass, time, flash);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.vertex(-1, -1, 0).uv(0, 0).endVertex();
        buf.vertex(1, -1, 0).uv(1, 0).endVertex();
        buf.vertex(1, 1, 0).uv(1, 1).endVertex();
        buf.vertex(-1, 1, 0).uv(0, 1).endVertex();
        BufferUploader.drawWithShader(buf.end());
    }
}
