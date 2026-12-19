package com.scriptcraft.mixin;

import com.scriptcraft.client.StudioScreen;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Автоматически масштабирует координаты {@link GuiGraphics#enableScissor(int, int, int, int)},
 * когда активно глобальное масштабирование Studio (20%–200%), чтобы клиппинг списков,
 * редакторов и 3D-вьюпортов совпадал с масштабированной матрицей рендера пиксель-в-пиксель.
 */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsScissorMixin {

    @ModifyVariable(method = "enableScissor(IIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int scriptcraft$scaleScissorMinX(int minX) {
        float s = StudioScreen.activeScissorScale();
        return s == 1.0f ? minX : (int) Math.floor(minX * s);
    }

    @ModifyVariable(method = "enableScissor(IIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int scriptcraft$scaleScissorMinY(int minY) {
        float s = StudioScreen.activeScissorScale();
        return s == 1.0f ? minY : (int) Math.floor(minY * s);
    }

    @ModifyVariable(method = "enableScissor(IIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private int scriptcraft$scaleScissorMaxX(int maxX) {
        float s = StudioScreen.activeScissorScale();
        return s == 1.0f ? maxX : (int) Math.ceil(maxX * s);
    }

    @ModifyVariable(method = "enableScissor(IIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private int scriptcraft$scaleScissorMaxY(int maxY) {
        float s = StudioScreen.activeScissorScale();
        return s == 1.0f ? maxY : (int) Math.ceil(maxY * s);
    }
}
