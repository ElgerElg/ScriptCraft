package com.scriptcraft.mixin;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.Set;

/** Доступ к реестрам ванильного KeyMapping для динамического добавления/удаления define keybind на лету. */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
    @Accessor("ALL")
    static Map<String, KeyMapping> scriptcraft$getAll() {
        throw new AssertionError();
    }

    @Accessor("CATEGORIES")
    static Set<String> scriptcraft$getCategories() {
        throw new AssertionError();
    }

    @Accessor("CATEGORY_SORT_ORDER")
    static Map<String, Integer> scriptcraft$getCategorySortOrder() {
        throw new AssertionError();
    }
}
