package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptRegistries;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * Позволяет динамически зарегистрированным кастомным атрибутам ScriptCraft
 * (добавленным после запуска через /sc reload или при входе на сервер)
 * работать с живыми сущностями, ванильным /attribute, NBT и модификаторами предметов без перезапуска.
 */
@Mixin(AttributeMap.class)
public abstract class AttributeMapMixin {

    @Shadow
    @Final
    private Map<Attribute, AttributeInstance> attributes;

    @Shadow
    @Final
    private AttributeSupplier supplier;

    @Shadow
    private void onAttributeModified(AttributeInstance instance) {
        throw new AssertionError();
    }

    @Shadow
    public abstract AttributeInstance getInstance(Attribute attribute);

    @Inject(method = "getInstance(Lnet/minecraft/world/entity/ai/attributes/Attribute;)Lnet/minecraft/world/entity/ai/attributes/AttributeInstance;",
            at = @At("RETURN"), cancellable = true)
    private void scriptcraft$fallbackDynamicAttribute(Attribute attribute, CallbackInfoReturnable<AttributeInstance> cir) {
        if (cir.getReturnValue() == null && attribute != null && ScriptRegistries.isDynamicAttributeInstance(attribute)) {
            AttributeInstance created = new AttributeInstance(attribute, this::onAttributeModified);
            this.attributes.put(attribute, created);
            cir.setReturnValue(created);
        }
    }

    @Inject(method = "hasAttribute(Lnet/minecraft/world/entity/ai/attributes/Attribute;)Z",
            at = @At("RETURN"), cancellable = true)
    private void scriptcraft$hasDynamicAttribute(Attribute attribute, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && attribute != null && ScriptRegistries.isDynamicAttributeInstance(attribute)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getValue(Lnet/minecraft/world/entity/ai/attributes/Attribute;)D",
            at = @At("HEAD"), cancellable = true)
    private void scriptcraft$getValueDynamic(Attribute attribute, CallbackInfoReturnable<Double> cir) {
        if (attribute != null && !this.attributes.containsKey(attribute) && !this.supplier.hasAttribute(attribute)
                && ScriptRegistries.isDynamicAttributeInstance(attribute)) {
            AttributeInstance inst = this.getInstance(attribute);
            cir.setReturnValue(inst != null ? inst.getValue() : attribute.getDefaultValue());
        }
    }

    @Inject(method = "getBaseValue(Lnet/minecraft/world/entity/ai/attributes/Attribute;)D",
            at = @At("HEAD"), cancellable = true)
    private void scriptcraft$getBaseValueDynamic(Attribute attribute, CallbackInfoReturnable<Double> cir) {
        if (attribute != null && !this.attributes.containsKey(attribute) && !this.supplier.hasAttribute(attribute)
                && ScriptRegistries.isDynamicAttributeInstance(attribute)) {
            AttributeInstance inst = this.getInstance(attribute);
            cir.setReturnValue(inst != null ? inst.getBaseValue() : attribute.getDefaultValue());
        }
    }
}
