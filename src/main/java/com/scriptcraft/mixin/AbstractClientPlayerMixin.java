package com.scriptcraft.mixin;

import com.mojang.authlib.GameProfile;
import com.scriptcraft.client.ClientSkinManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerMixin extends Player {

    protected AbstractClientPlayerMixin(Level level, BlockPos pos, float yRot, GameProfile profile) {
        super(level, pos, yRot, profile);
    }

    @Inject(method = "getSkinTextureLocation", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideSkinTexture(CallbackInfoReturnable<ResourceLocation> cir) {
        if (ClientSkinManager.isInVanillaLookup()) {
            return;
        }
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        boolean vanillaSlim = "slim".equals(ClientSkinManager.getRawVanillaModel(self));
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(this.getUUID(), cir.getReturnValue(), vanillaSlim);
        if (res != null && res.texture() != null) {
            cir.setReturnValue(res.texture());
        }
    }

    @Inject(method = "getModelName", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideModelName(CallbackInfoReturnable<String> cir) {
        if (ClientSkinManager.isInVanillaLookup()) {
            return;
        }
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        ResourceLocation vanillaSkin = ClientSkinManager.getRawVanillaSkin(self);
        boolean vanillaSlim = "slim".equals(cir.getReturnValue());
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(this.getUUID(), vanillaSkin, vanillaSlim);
        if (res != null) {
            cir.setReturnValue(res.slim() ? "slim" : "default");
        }
    }

    @Inject(method = "isCapeLoaded", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideIsCapeLoaded(CallbackInfoReturnable<Boolean> cir) {
        if (ClientSkinManager.isInVanillaLookup() || Boolean.TRUE.equals(cir.getReturnValue())) {
            return;
        }
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(
                this.getUUID(), ClientSkinManager.getRawVanillaSkin(self), "slim".equals(ClientSkinManager.getRawVanillaModel(self)));
        if (res != null && res.capeTexture() != null) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getCloakTextureLocation", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideCapeTexture(CallbackInfoReturnable<ResourceLocation> cir) {
        if (ClientSkinManager.isInVanillaLookup()) {
            return;
        }
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(
                this.getUUID(), ClientSkinManager.getRawVanillaSkin(self), "slim".equals(ClientSkinManager.getRawVanillaModel(self)));
        if (res != null && res.capeTexture() != null) {
            cir.setReturnValue(res.capeTexture());
        }
    }

    @Inject(method = "getElytraTextureLocation", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideElytraTexture(CallbackInfoReturnable<ResourceLocation> cir) {
        if (ClientSkinManager.isInVanillaLookup()) {
            return;
        }
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(
                this.getUUID(), ClientSkinManager.getRawVanillaSkin(self), "slim".equals(ClientSkinManager.getRawVanillaModel(self)));
        if (res != null && res.capeTexture() != null) {
            cir.setReturnValue(res.capeTexture());
        }
    }
}
