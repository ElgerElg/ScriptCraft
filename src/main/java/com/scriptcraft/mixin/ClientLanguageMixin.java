package com.scriptcraft.mixin;

import com.scriptcraft.client.ClientKeybinds;
import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Подставляет динамические названия и категории пользовательских привязок {@code define keybind}
 * в меню «Настройки → Управление → Назначение клавиш» без перезапуска и без языкового ресурспака.
 */
@Mixin(ClientLanguage.class)
public abstract class ClientLanguageMixin {
    @Inject(method = "getOrDefault(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$dynamicKeybindTranslation(String key, String defaultVal, CallbackInfoReturnable<String> cir) {
        String custom = ClientKeybinds.translation(key);
        if (custom != null) {
            cir.setReturnValue(custom);
        }
    }

    @Inject(method = "has(Ljava/lang/String;)Z", at = @At("HEAD"), cancellable = true)
    private void scriptcraft$hasDynamicKeybindTranslation(String key, CallbackInfoReturnable<Boolean> cir) {
        if (ClientKeybinds.translation(key) != null) {
            cir.setReturnValue(true);
        }
    }
}
