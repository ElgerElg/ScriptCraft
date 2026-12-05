package com.scriptcraft.mixin;

import net.minecraft.client.searchtree.SearchRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(SearchRegistry.class)
public interface SearchRegistryAccessor {
    @Accessor("searchTrees")
    Map<SearchRegistry.Key<?>, ?> scriptcraft$getSearchTrees();
}
