package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientHud;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Полностью подавляет отрисовку ванильного красного экрана перезагрузки Mojang ({@link LoadingOverlay}),
 * когда игрок находится в мире и активен кастомный загрузочный HUD ({@code layer >= 100}) или скрыт
 * {@code resource_overlay} ({@code hide vanilla resource_overlay}).
 *
 * Сохраняет полный жизненный цикл {@link ReloadInstance} ({@code checkExceptions}, {@code onFinish},
 * {@code screen.init}) и снимает оверлей сразу после завершения перезагрузки без 2-секундного красного fade-out,
 * поэтому красный фон Mojang не мелькает ни в начале, ни в середине, ни в конце перезагрузки.
 */
@Mixin(value = LoadingOverlay.class, priority = 1500)
public abstract class LoadingOverlayMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private ReloadInstance reload;

    @Shadow
    @Final
    private Consumer<Optional<Throwable>> onFinish;

    @Shadow
    private float currentProgress;

    @Shadow
    private long fadeOutStart;

    @Shadow
    private long fadeInStart;

    /** Залипает на весь срок жизни данного LoadingOverlay, чтобы красный фон не вылез при закрытии кастомного HUD. */
    @Unique
    private boolean scriptcraft$suppressed = false;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$suppressVanillaRedReload(
            GuiGraphics guiGraphics,
            int mouseX,
            int mouseY,
            float partialTick,
            CallbackInfo ci
    ) {
        // Стартовый экран запуска клиента и выход в главное меню (level == null) никогда не трогаем
        if (this.minecraft == null || this.minecraft.level == null) {
            return;
        }
        if (!this.scriptcraft$suppressed && ClientHud.shouldSuppressVanillaLoadingOverlay()) {
            this.scriptcraft$suppressed = true;
        }
        if (!this.scriptcraft$suppressed) {
            return;
        }

        long now = Util.getMillis();
        if (this.fadeInStart == -1L) {
            this.fadeInStart = now;
        }

        // Если поверх мира был открыт экран (например, чат/меню во время F3+T), продолжаем его рисовать без красного фона
        if (this.minecraft.screen != null) {
            this.minecraft.screen.render(guiGraphics, mouseX, mouseY, partialTick);
        }

        float raw = this.reload.getActualProgress();
        this.currentProgress = Mth.clamp(this.currentProgress * 0.95f + raw * 0.050000012f, 0.0f, 1.0f);

        if (this.fadeOutStart == -1L && this.reload.isDone()) {
            this.fadeOutStart = now;
            try {
                this.reload.checkExceptions();
                this.onFinish.accept(Optional.empty());
            } catch (Throwable t) {
                this.onFinish.accept(Optional.of(t));
            }
            if (this.minecraft.screen != null) {
                this.minecraft.screen.init(this.minecraft, guiGraphics.guiWidth(), guiGraphics.guiHeight());
            }
        }

        // Снимаем LoadingOverlay спустя 1 тик (~60 мс), чтобы ClientResources.clientTick отправил RELOAD_FINISH,
        // без 2-секундной задержки красного fade-out ваниллы!
        if (this.fadeOutStart > -1L && (now - this.fadeOutStart) >= 60L) {
            this.minecraft.setOverlay(null);
        }

        ci.cancel();
    }
}
