package com.scriptcraft.client.geo;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scriptcraft.client.ClientSkinManager;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Полнояркий (fullbright / emissive) светящийся слой кастомного скина игрока и Fake NPC:
 * рендерит маску свечения ({@code glow}) с яркостью {@link LightTexture#FULL_BRIGHT} поверх основного тела и 2-го слоя!
 */
@OnlyIn(Dist.CLIENT)
public class PlayerSkinGlowLayer<T extends LivingEntity, M extends PlayerModel<T>> extends RenderLayer<T, M> {

    public PlayerSkinGlowLayer(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight, T entity,
                       float limbSwing, float limbSwingAmount, float partialTicks,
                       float ageInTicks, float netHeadYaw, float headPitch) {
        if (entity.isInvisible()) {
            return;
        }
        ResourceLocation glowTex = ClientSkinManager.resolveEntityGlow(entity);
        if (glowTex == null) {
            return;
        }
        M model = this.getParentModel();
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucentEmissive(glowTex));
        model.renderToBuffer(poseStack, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
    }
}
