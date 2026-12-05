package com.scriptcraft.mixin;

import com.scriptcraft.registry.ScriptRegistries;
import net.minecraft.ChatFormatting;
import net.minecraft.client.searchtree.FullTextSearchTree;
import net.minecraft.client.searchtree.IdSearchTree;
import net.minecraft.client.searchtree.SearchRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.client.CreativeModeTabSearchRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Mixin(SearchRegistry.class)
public abstract class SearchRegistryMixin {

    @Shadow
    @Final
    private Map<SearchRegistry.Key<?>, ?> searchTrees;

    @Shadow
    public abstract <T> void register(SearchRegistry.Key<T> key, SearchRegistry.TreeBuilderSupplier<T> supplier);

    @Shadow
    public abstract <T> void populate(SearchRegistry.Key<T> key, List<T> values);

    @Unique
    @SuppressWarnings("unchecked")
    public boolean scriptcraft$hasKey(SearchRegistry.Key<?> key) {
        return key != null && this.searchTrees.containsKey(key);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Inject(method = "getSupplier", at = @At("HEAD"))
    private void scriptcraft$ensureTreeRegistered(SearchRegistry.Key<?> key, CallbackInfoReturnable<?> cir) {
        if (key == null || this.searchTrees.containsKey(key)) {
            return;
        }
        CreativeModeTab matchedTab = null;
        boolean isTagTree = false;
        for (CreativeModeTab tab : ScriptRegistries.allKnownCustomTabs()) {
            if (!tab.hasSearchBar()) continue;
            if (key == CreativeModeTabSearchRegistry.getTagSearchKey(tab)) {
                matchedTab = tab;
                isTagTree = true;
                break;
            }
            if (key == CreativeModeTabSearchRegistry.getNameSearchKey(tab)) {
                matchedTab = tab;
                break;
            }
        }
        SearchRegistry.Key<ItemStack> itemKey = (SearchRegistry.Key<ItemStack>) key;
        if (isTagTree) {
            this.register(itemKey, list -> new IdSearchTree<>(
                    stack -> stack.getTags().map(TagKey::location),
                    list
            ));
        } else {
            this.register(itemKey, list -> new FullTextSearchTree<>(
                    stack -> stack.getTooltipLines(null, TooltipFlag.Default.NORMAL.asCreative()).stream()
                            .map(c -> ChatFormatting.stripFormatting(c.getString()).trim())
                            .filter(s -> !s.isEmpty()),
                    stack -> Stream.of(BuiltInRegistries.ITEM.getKey(stack.getItem())),
                    list
            ));
        }
        if (matchedTab != null && !matchedTab.getSearchTabDisplayItems().isEmpty()) {
            this.populate(itemKey, new ArrayList<>(matchedTab.getSearchTabDisplayItems()));
        }
    }
}
