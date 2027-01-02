package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Динамическая окклюзия и световое отсечение для {@link ScriptBlock}:
 * в ванильном Minecraft 1.20.1 поля {@code canOcclude} и {@code useShapeForLightOcclusion}
 * замораживаются один раз в конструкторе {@link BlockBehaviour.BlockStateBase} ещё до загрузки скриптов,
 * из-за чего все {@code ScriptBlock} всегда считались прозрачными ({@code canOcclude = false},
 * {@code isSolidRender = false}), ломая Ambient Occlusion, отсечение граней и небесный свет.
 * Этот миксин динамически делегирует оба свойства в кэшируемую O(1)-мету {@link ScriptBlock}.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {
    @Shadow
    public abstract Block getBlock();

    @Shadow
    protected abstract BlockState asState();

    @Inject(method = "canOcclude", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$canOcclude(CallbackInfoReturnable<Boolean> cir) {
        if (this.getBlock() instanceof ScriptBlock sb) {
            cir.setReturnValue(sb.canOccludeDynamic(this.asState()));
        }
    }

    @Inject(method = "useShapeForLightOcclusion", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$useShapeForLightOcclusion(CallbackInfoReturnable<Boolean> cir) {
        if (this.getBlock() instanceof ScriptBlock sb) {
            cir.setReturnValue(sb.useShapeForLightOcclusion(this.asState()));
        }
    }
}
