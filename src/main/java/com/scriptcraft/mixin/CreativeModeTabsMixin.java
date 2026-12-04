package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptRegistries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.stream.Stream;

@Mixin(CreativeModeTabs.class)
public abstract class CreativeModeTabsMixin {

    @Inject(method = "allTabs", at = @At("RETURN"), cancellable = true)
    private static void scriptcraft$allTabs(CallbackInfoReturnable<List<CreativeModeTab>> cir) {
        cir.setReturnValue(ScriptRegistries.mergeDynamicTabs(cir.getReturnValue()));
    }

    @Inject(method = "tabs", at = @At("RETURN"), cancellable = true)
    private static void scriptcraft$tabs(CallbackInfoReturnable<List<CreativeModeTab>> cir) {
        cir.setReturnValue(ScriptRegistries.mergeDynamicTabs(cir.getReturnValue()));
    }

    @Inject(method = "streamAllTabs", at = @At("RETURN"), cancellable = true)
    private static void scriptcraft$streamAllTabs(CallbackInfoReturnable<Stream<CreativeModeTab>> cir) {
        cir.setReturnValue(ScriptRegistries.mergeDynamicTabs(cir.getReturnValue().toList()).stream());
    }
}
