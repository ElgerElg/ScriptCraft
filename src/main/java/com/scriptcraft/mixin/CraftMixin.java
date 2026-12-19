package com.scriptcraft.mixin;

import com.scriptcraft.event.ServerEvents;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ResultSlot;

@Mixin(AbstractContainerMenu.class)
public abstract class CraftMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$beforeCraft(int index, int button, ClickType type, Player who, CallbackInfo ci) {
        if (!(who instanceof ServerPlayer player) || index < 0 || type == ClickType.CLONE
                || type == ClickType.QUICK_CRAFT || type == ClickType.PICKUP_ALL) return;
        AbstractContainerMenu menu = (AbstractContainerMenu)(Object)this;
        if (index >= menu.slots.size() || !(menu.getSlot(index) instanceof ResultSlot slot)
                || !slot.hasItem() || !slot.mayPickup(player)) return;
        if (ServerEvents.cancelItemAction(ScriptEvent.CRAFT, player, slot.getItem())) {
            ci.cancel();
            menu.sendAllDataToRemote();
        }
    }
}
