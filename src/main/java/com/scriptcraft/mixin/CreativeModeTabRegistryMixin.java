package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.common.CreativeModeTabRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = CreativeModeTabRegistry.class, remap = false)
public abstract class CreativeModeTabRegistryMixin {

    @Inject(method = "getSortedCreativeModeTabs", at = @At("RETURN"), cancellable = true)
    private static void scriptcraft$getSortedCreativeModeTabs(CallbackInfoReturnable<List<CreativeModeTab>> cir) {
        cir.setReturnValue(ScriptRegistries.mergeDynamicTabs(cir.getReturnValue()));
    }

    @Inject(method = "getTab", at = @At("RETURN"), cancellable = true)
    private static void scriptcraft$getTab(ResourceLocation name, CallbackInfoReturnable<CreativeModeTab> cir) {
        if (cir.getReturnValue() == null && name != null) {
            CreativeModeTab dyn = ScriptRegistries.dynamicTabByLocation(name);
            if (dyn != null) {
                cir.setReturnValue(dyn);
            }
        }
    }

    @Inject(method = "getName", at = @At("RETURN"), cancellable = true)
    private static void scriptcraft$getName(CreativeModeTab tab, CallbackInfoReturnable<ResourceLocation> cir) {
        if (cir.getReturnValue() == null) {
            ResourceLocation loc = ScriptRegistries.dynamicTabLocation(tab);
            if (loc != null) {
                cir.setReturnValue(loc);
            }
        }
    }
}
