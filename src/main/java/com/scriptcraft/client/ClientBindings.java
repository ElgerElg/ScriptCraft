package com.scriptcraft.client;

import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptRegistries;
import com.scriptcraft.resources.AssetBindings;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.resources.DefineCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Клиент: таблица привязок с сервера (BindingsPacket).
 * Свойства и имена блоков/предметов применяются сразу; если поменялась раскладка моделей по слотам —
 * одна перезагрузка ресурсов (после докачки ресурсов сервера, чтобы не перезагружать дважды).
 * Блоки во временных слотах — сообщение "перезапустите клиент": после перезапуска клиента (и сервера) они
 * получат настоящие id.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientBindings {
    private ClientBindings() {
    }

    /** id, о которых уже сказали "перезапустите клиент" в этой сессии игры. */
    private static final Set<String> TOLD = new HashSet<>();

    public static void apply(Bindings.Snapshot snapshot) {
        boolean injectedOnHandshake = com.scriptcraft.registry.DynamicRegistryManager.consumeClientInjectedFlag();
        applyInternal(snapshot, injectedOnHandshake, false);
    }

    public static void applyHot(Bindings.Snapshot snapshot, boolean anyNewRegistered) {
        applyInternal(snapshot, anyNewRegistered, true);
    }

    private static void applyInternal(Bindings.Snapshot snapshot, boolean forceModelBake, boolean hotOnline) {
        Bindings.set(snapshot);
        com.scriptcraft.registry.GeoHitboxExtractor.invalidateCache();
        ScriptRegistries.syncDynamicCreativeTabs(snapshot);
        ElementRenderer.clearItemCache(); // слоты экранов/HUD ("item example:ruby") — заново через привязки
        GuiEntityRenderer.invalidateCache(); // обновляем 3D-превью кастомных сущностей в экранах и Студии
        ClientSkinManager.invalidateResourceCaches();
        boolean newlyShaped = registerDynamicItemModels();
        boolean layoutChanged = AssetBindings.update(snapshot);
        boolean mustBake = layoutChanged || forceModelBake || newlyShaped;
        if (mustBake) {
            boolean ru = !"en".equalsIgnoreCase(ClientUiSettings.language());
            ClientLoadScreenRenderer.setReloadReason(
                    hotOnline ? "Горячая регистрация и запекание новых modid:item / modid:block..."
                            : "Запекание моделей кастомных предметов и блоков сервера...",
                    hotOnline ? "Hot-registering & baking new modid:item / modid:block..."
                            : "Baking custom server block & item models..."
            );
        }
        ClientResources.onBindings(mustBake);
        rebuildCreativeTab();
        if (Minecraft.getInstance().levelRenderer != null && (mustBake || !snapshot.realBlocks().isEmpty() || !snapshot.blockSlots().isEmpty())) {
            Minecraft.getInstance().levelRenderer.allChanged();
        }
        rememberIds(snapshot);
    }

    /**
     * Регистрирует все настоящие скриптовые предметы и предметы-блоки в {@link net.minecraft.client.renderer.ItemModelShaper}
     * (ForgeItemModelShaper заполняется только один раз в конструкторе ItemRenderer при старте игры, поэтому без
     * явной регистрации динамически созданные modid:item рендерились бы чёрно-фиолетовыми кубами MissingModel!).
     */
    public static boolean registerDynamicItemModels() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getItemRenderer() == null) {
            return false;
        }
        var shaper = mc.getItemRenderer().getItemModelShaper();
        var missing = shaper.getModelManager().getMissingModel();
        boolean anyMissingBefore = false;

        for (String id : ScriptRegistries.realBlockIds()) {
            net.minecraft.world.item.Item bi = ScriptRegistries.realBlockItem(id);
            net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (bi != null && rl != null) {
                var cur = shaper.getItemModel(bi);
                if (cur == null || cur == missing) {
                    anyMissingBefore = true;
                }
                shaper.register(bi, new net.minecraft.client.resources.model.ModelResourceLocation(rl, "inventory"));
            }
        }
        for (String id : ScriptRegistries.realItemIds()) {
            net.minecraft.world.item.Item it = ScriptRegistries.realItem(id);
            net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (it != null && rl != null) {
                var cur = shaper.getItemModel(it);
                if (cur == null || cur == missing) {
                    anyMissingBefore = true;
                }
                shaper.register(it, new net.minecraft.client.resources.model.ModelResourceLocation(rl, "inventory"));
                if (it instanceof com.scriptcraft.registry.ScriptItem && mc.getItemColors() != null) {
                    mc.getItemColors().register((stack, tintIndex) -> {
                        if (stack.getItem() instanceof com.scriptcraft.registry.ScriptItem si) {
                            var def = si.definition();
                            if (def != null && def.spawnEgg()) {
                                return tintIndex == 0 ? def.eggPrimaryColor() : def.eggSecondaryColor();
                            }
                        }
                        return -1;
                    }, it);
                }
            }
        }
        shaper.rebuildCache();
        return anyMissingBefore;
    }

    /**
     * Сохраняет известные id в локальный список кэша. Никакого перезапуска игры больше не требуется:
     * все настоящие modid:id прописываются на лету через Mixin при входе и по /sc reload!
     */
    private static void rememberIds(Bindings.Snapshot snapshot) {
        List<String> blocks = new ArrayList<>(snapshot.realBlocks().keySet());
        blocks.addAll(snapshot.blockSlots().keySet());
        List<String> items = new ArrayList<>(snapshot.realItems().keySet());
        items.addAll(snapshot.itemSlots().keySet());
        List<String> tabs = new ArrayList<>(snapshot.tabs().keySet());
        List<String> attrs = new ArrayList<>(ScriptRegistries.realAttributeIds());
        if (Minecraft.getInstance().getSingleplayerServer() == null) {
            DefineCache.replace(blocks, items, tabs, attrs.isEmpty() ? null : attrs);
        } else {
            DefineCache.add(blocks, items, tabs, attrs);
        }
    }

    /** Вкладки творческого режима: дефолтная "ScriptCraft" + все кастомные вкладки из скриптов. */
    public static void ensureCustomTabSearchTrees() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        var searchReg = ((com.scriptcraft.mixin.MinecraftSearchAccessor) mc).scriptcraft$getSearchRegistry();
        if (searchReg == null) {
            return;
        }
        var trees = ((com.scriptcraft.mixin.SearchRegistryAccessor) searchReg).scriptcraft$getSearchTrees();
        for (CreativeModeTab tab : ScriptRegistries.allKnownCustomTabs()) {
            if (!tab.hasSearchBar()) {
                continue;
            }
            var nameKey = net.minecraftforge.client.CreativeModeTabSearchRegistry.getNameSearchKey(tab);
            var tagKey = net.minecraftforge.client.CreativeModeTabSearchRegistry.getTagSearchKey(tab);
            if (nameKey != null && !trees.containsKey(nameKey)) {
                searchReg.register(nameKey, list -> new net.minecraft.client.searchtree.FullTextSearchTree<>(
                        stack -> stack.getTooltipLines(null, net.minecraft.world.item.TooltipFlag.Default.NORMAL.asCreative()).stream()
                                .map(c -> net.minecraft.ChatFormatting.stripFormatting(c.getString()).trim())
                                .filter(s -> !s.isEmpty()),
                        stack -> java.util.stream.Stream.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem())),
                        list
                ));
            }
            if (tagKey != null && !trees.containsKey(tagKey)) {
                searchReg.register(tagKey, list -> new net.minecraft.client.searchtree.IdSearchTree<>(
                        stack -> stack.getTags().map(net.minecraft.tags.TagKey::location),
                        list
                ));
            }
            if (nameKey != null && tagKey != null) {
                tab.setSearchTreeBuilder(list -> {
                    mc.populateSearchTree(nameKey, list);
                    mc.populateSearchTree(tagKey, list);
                });
            }
        }
    }

    private static void rebuildCreativeTab() {
        ensureCustomTabSearchTrees();
        com.scriptcraft.mixin.CreativeModeTabsAccessor.scriptcraft$setCachedParameters(null);
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.connection == null || player.level() == null) {
            return;
        }
        boolean op = mc.options.operatorItemsTab().get() && player.canUseGameMasterBlocks();
        var params = new CreativeModeTab.ItemDisplayParameters(player.connection.enabledFeatures(), op,
                player.level().registryAccess());
        try {
            net.minecraft.world.item.CreativeModeTabs.tryRebuildTabContents(
                    player.connection.enabledFeatures(), op, player.level().registryAccess());
        } catch (Throwable t) {
            com.scriptcraft.ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка tryRebuildTabContents: {}", t.toString());
        }
        try {
            ScriptRegistries.TAB.get().buildContents(params);
        } catch (Throwable ignored) {
        }
        for (CreativeModeTab customTab : ScriptRegistries.customTabs()) {
            try {
                customTab.buildContents(params);
            } catch (Throwable t) {
                com.scriptcraft.ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось наполнить вкладку {}: {}",
                        customTab.getDisplayName().getString(), t.toString());
            }
        }
    }

    /** Выход с удалённого сервера: привязки этого сервера больше не действуют (в одиночной игре их сбросит сервер). */
    public static void onLoggingOut() {
        if (Minecraft.getInstance().getSingleplayerServer() == null) {
            Bindings.set(Bindings.Snapshot.EMPTY);
        }
        com.scriptcraft.resources.AssetBindings.update(Bindings.Snapshot.EMPTY);
        ElementRenderer.clearItemCache();
        ClientLoadScreenRenderer.resetJoinState();
    }
}
