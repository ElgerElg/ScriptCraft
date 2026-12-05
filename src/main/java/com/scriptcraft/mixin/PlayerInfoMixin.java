package com.scriptcraft.mixin;

import com.mojang.authlib.GameProfile;
import com.scriptcraft.client.ClientSkinManager;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    @Shadow
    @Final
    private GameProfile profile;

    @Inject(method = "getSkinLocation", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideTabSkinLocation(CallbackInfoReturnable<ResourceLocation> cir) {
        if (ClientSkinManager.isInVanillaLookup() || this.profile == null || this.profile.getId() == null) {
            return;
        }
        PlayerInfo self = (PlayerInfo) (Object) this;
        boolean vanillaSlim = "slim".equals(ClientSkinManager.getRawVanillaModel(self));
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(this.profile.getId(), cir.getReturnValue(), vanillaSlim);
        if (res != null && res.texture() != null) {
            cir.setReturnValue(res.texture());
        }
    }

    @Inject(method = "getModelName", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideTabModelName(CallbackInfoReturnable<String> cir) {
        if (ClientSkinManager.isInVanillaLookup() || this.profile == null || this.profile.getId() == null) {
            return;
        }
        PlayerInfo self = (PlayerInfo) (Object) this;
        ResourceLocation vanillaSkin = ClientSkinManager.getRawVanillaSkin(self);
        boolean vanillaSlim = "slim".equals(cir.getReturnValue());
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(this.profile.getId(), vanillaSkin, vanillaSlim);
        if (res != null) {
            cir.setReturnValue(res.slim() ? "slim" : "default");
        }
    }

    @Inject(method = "getCapeLocation", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideTabCapeLocation(CallbackInfoReturnable<ResourceLocation> cir) {
        if (ClientSkinManager.isInVanillaLookup() || this.profile == null || this.profile.getId() == null) {
            return;
        }
        PlayerInfo self = (PlayerInfo) (Object) this;
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(
                this.profile.getId(), ClientSkinManager.getRawVanillaSkin(self), "slim".equals(ClientSkinManager.getRawVanillaModel(self)));
        if (res != null && res.capeTexture() != null) {
            cir.setReturnValue(res.capeTexture());
        }
    }

    @Inject(method = "getElytraLocation", at = @At("RETURN"), cancellable = true)
    private void scriptcraft$overrideTabElytraLocation(CallbackInfoReturnable<ResourceLocation> cir) {
        if (ClientSkinManager.isInVanillaLookup() || this.profile == null || this.profile.getId() == null) {
            return;
        }
        PlayerInfo self = (PlayerInfo) (Object) this;
        ClientSkinManager.ResolvedSkin res = ClientSkinManager.resolveForPlayer(
                this.profile.getId(), ClientSkinManager.getRawVanillaSkin(self), "slim".equals(ClientSkinManager.getRawVanillaModel(self)));
        if (res != null && res.capeTexture() != null) {
            cir.setReturnValue(res.capeTexture());
        }
    }
}
