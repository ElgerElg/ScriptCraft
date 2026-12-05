package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptRegistries;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Optional;

@Mixin(CreativeModeTab.class)
public abstract class CreativeModeTabMixin {

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(
            method = "buildContents",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/Registry;getResourceKey(Ljava/lang/Object;)Ljava/util/Optional;"
            )
    )
    private Optional<ResourceKey<CreativeModeTab>> scriptcraft$resolveDynamicTabKey(Registry registry, Object value) {
        Optional<ResourceKey<CreativeModeTab>> orig = registry.getResourceKey(value);
        if (orig.isPresent()) {
            return orig;
        }
        if (value instanceof CreativeModeTab tab) {
            ResourceLocation dynLoc = ScriptRegistries.dynamicTabLocation(tab);
            if (dynLoc != null) {
                return Optional.of(ResourceKey.create(Registries.CREATIVE_MODE_TAB, dynLoc));
            }
        }
        return orig;
    }
}
