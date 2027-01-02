package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.lighting.SkyLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Разделяет непрозрачность {@link ScriptBlock} для небесного ({@link SkyLightEngine}) и блочного света:
 * неполные 3D-модели, клинья, ступени и плиты с {@code block_light: true} полностью блокируют дневной/небесный свет
 * (opacity = 15), но пропускают ламповый блочный свет в собственную ячейку (opacity = 1), благодаря чему
 * их внутренние и ступенчатые грани не чернеют внутри освещённых помещений.
 * Полноразмерные кубы (обычные блоки и {@code texture_block}) по-прежнему блокируют оба вида света (15 / 15).
 */
@Mixin(LightEngine.class)
public abstract class LightEngineMixin {

    @Inject(method = "getOpacity", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$getOpacity(BlockState state, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if (state.getBlock() instanceof ScriptBlock sb) {
            int lb = ((Object) this instanceof SkyLightEngine)
                    ? sb.effectiveSkyLightBlock(state)
                    : sb.effectiveBlockLightBlock(state);
            cir.setReturnValue(Math.max(1, Math.min(15, lb)));
        }
    }
}
