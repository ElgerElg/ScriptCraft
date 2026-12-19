package com.scriptcraft.registry;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Все DeferredRegister мода.
 *
 * Почему пул, а не "по записи на каждый define":
 * реестры блоков/предметов Forge замораживаются после загрузки мода, а при входе на сервер Forge сверяет
 * реестры клиента и сервера (handshake). Раньше блоки регистрировались из скриптов НА ДИСКЕ каждой стороны
 * при запуске игры — новый define на сервере не мог появиться ни на сервере (реестр заморожен), ни на клиенте
 * (у клиента своих скриптов с этим define нет) без перезапуска обоих.
 *
 * Теперь при запуске на ОБЕИХ сторонах регистрируется одинаковый фиксированный пул технических записей:
 * scriptcraft:dyn_block_0..N-1 (блок + предмет-блок) и scriptcraft:dyn_item_0..M-1. Скрипты ничего не
 * регистрируют — сервер во время работы "привязывает" define к свободному слоту ({@link BindingStore}),
 * а свойства, имя, модель, текстура, лут и теги берутся из привязки ({@link Bindings}).
 *
 * Гибрид (0.1.9): define, которые сторона знает уже при запуске, регистрируются НАСТОЯЩИМИ записями со своим
 * id ({@link #registerReal}): сервер — из своих скриптов, клиент — из своих скриптов и кэша define серверов
 * ({@link com.scriptcraft.resources.DefineCache}). Пул остаётся для define, добавленных после запуска.
 * Forge при входе берёт набор записей СЕРВЕРА: лишние записи клиента на это время просто отключаются, а вот
 * если у клиента нет записи сервера — Forge не пустит ("missing registry entries"); клиент при этом запоминает
 * недостающие id в кэш, и после перезапуска клиента вход работает.
 *
 * Размер пула — константа, а не настройка конфига: конфиг Forge читается уже ПОСЛЕ регистрации, а число
 * записей обязано совпадать у клиента и сервера (иначе Forge не пустит на сервер).
 */
public final class ScriptRegistries {
    /** Слотов для блоков (каждый — блок + его предмет). Менять только вместе с версией мода: сломает миры. */
    public static final int BLOCK_SLOTS = 64;
    /** Слотов для простых предметов. */
    public static final int ITEM_SLOTS = 64;

    public static final String BLOCK_PREFIX = "dyn_block_";
    public static final String ITEM_PREFIX = "dyn_item_";

    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, ScriptCraft.MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ScriptCraft.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, ScriptCraft.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ScriptCraft.MODID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ScriptCraft.MODID);
    public static final DeferredRegister<net.minecraft.commands.synchronization.ArgumentTypeInfo<?, ?>> ARGUMENT_TYPES =
            DeferredRegister.create(Registries.COMMAND_ARGUMENT_TYPE, ScriptCraft.MODID);

    static {
        ARGUMENT_TYPES.register("unicode_text", () ->
                net.minecraft.commands.synchronization.ArgumentTypeInfos.registerByClass(
                        com.scriptcraft.command.UnicodeTextArgument.class,
                        net.minecraft.commands.synchronization.SingletonArgumentInfo.contextFree(
                                com.scriptcraft.command.UnicodeTextArgument::unicodeText)));
    }

    private static final List<RegistryObject<Block>> POOL_BLOCKS = new ArrayList<>();
    private static final List<RegistryObject<Item>> POOL_BLOCK_ITEMS = new ArrayList<>();
    private static final List<RegistryObject<Item>> POOL_ITEMS = new ArrayList<>();
    private static final Map<String, DeferredRegister<Block>> REAL_BLOCK_REGISTERS = new LinkedHashMap<>();
    private static final Map<String, DeferredRegister<Item>> REAL_ITEM_REGISTERS = new LinkedHashMap<>();
    private static final Map<String, RegistryObject<Block>> REAL_BLOCKS = new LinkedHashMap<>();
    private static final Map<String, RegistryObject<Item>> REAL_BLOCK_ITEMS = new LinkedHashMap<>();
    private static final Map<String, RegistryObject<Item>> REAL_ITEMS = new LinkedHashMap<>();
    private static final Map<String, Block> DYNAMIC_BLOCKS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, Item> DYNAMIC_BLOCK_ITEMS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, Item> DYNAMIC_ITEMS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, Attribute> DYNAMIC_ATTRIBUTES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Set<Attribute> DYNAMIC_ATTRIBUTE_INSTANCES = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    private static final Set<String> PENDING_TABS = new java.util.LinkedHashSet<>();
    private static final Map<String, CreativeModeTab> CUSTOM_TABS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<CreativeModeTab, String> CUSTOM_TAB_IDS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, CreativeModeTab> DYNAMIC_CUSTOM_TABS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<CreativeModeTab, String> DYNAMIC_TAB_IDS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<CreativeModeTab, ResourceLocation> DYNAMIC_TAB_LOCATIONS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<ResourceLocation, CreativeModeTab> DYNAMIC_TABS_BY_RL = new java.util.concurrent.ConcurrentHashMap<>();

    public static final RegistryObject<Block> GEO_COLLIDER =
            BLOCKS.register("geo_collider", ScriptGeoColliderBlock::new);
    public static final RegistryObject<BlockEntityType<ScriptGeoColliderEntity>> GEO_COLLIDER_ENTITY =
            BLOCK_ENTITIES.register("geo_collider",
                    () -> BlockEntityType.Builder.of(ScriptGeoColliderEntity::new, GEO_COLLIDER.get()).build(null));

    public static final RegistryObject<BlockEntityType<ScriptBlockEntity>> SCRIPT_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("script_block_entity", () -> new BlockEntityType<>(ScriptBlockEntity::new, Set.of(), null) {
                @Override
                public boolean isValid(net.minecraft.world.level.block.state.BlockState state) {
                    return state.getBlock() instanceof ScriptBlock;
                }
            });

    public static final RegistryObject<EntityType<ScriptGeoEntity>> GEO_ENTITY =
            ENTITIES.register("geo_entity", () -> EntityType.Builder.<ScriptGeoEntity>of(ScriptGeoEntity::new, MobCategory.MISC)
                    .sized(0.8f, 1.9f)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build("geo_entity"));

    public static final RegistryObject<EntityType<ScriptFakeNpcEntity>> FAKE_NPC =
            ENTITIES.register("fake_npc", () -> EntityType.Builder.<ScriptFakeNpcEntity>of(ScriptFakeNpcEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.8f)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build("fake_npc"));

    private static boolean legacyPoolRegistered = false;

    private static void initLegacyPoolIfEnabled() {
        if (legacyPoolRegistered || !com.scriptcraft.config.ScriptCraftConfig.registerRealIdsAtBoot()) {
            if (!legacyPoolRegistered && !com.scriptcraft.config.ScriptCraftConfig.registerRealIdsAtBoot()) {
                legacyPoolRegistered = true;
                for (int i = 0; i < BLOCK_SLOTS; i++) {
                    final int slot = i;
                    RegistryObject<Block> block = BLOCKS.register(BLOCK_PREFIX + i, () -> new PoolBlock(slot));
                    POOL_BLOCKS.add(block);
                    POOL_BLOCK_ITEMS.add(ITEMS.register(BLOCK_PREFIX + i, () -> new ScriptBlockItem((PoolBlock) block.get())));
                }
                for (int i = 0; i < ITEM_SLOTS; i++) {
                    final int slot = i;
                    POOL_ITEMS.add(ITEMS.register(ITEM_PREFIX + i, () -> new PoolItem(slot)));
                }
            }
        }
    }

    /**
     * Вкладка творческого режима: только привязанные сейчас настоящие блоки/предметы (никаких пустых слотов!).
     */
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("scripted", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.scriptcraft"))
            .icon(() -> new ItemStack(Items.WRITABLE_BOOK))
            .displayItems((params, output) -> populateTabItems(null, output))
            .build());

    private static void populateTabItems(@org.jetbrains.annotations.Nullable String targetTabId, CreativeModeTab.Output output) {
        Bindings.Snapshot b = Bindings.current();
        java.util.Set<Item> seen = new java.util.HashSet<>();
        b.realBlocks().forEach((id, def) -> {
            if (matchesTab(def.creativeTab(), targetTabId)) {
                Item item = realBlockItem(id);
                if (item != null && item != Items.AIR && seen.add(item)) {
                    output.accept(item);
                }
            }
        });
        if (hasLegacyPool()) {
            b.blockSlots().values().forEach(slot -> {
                var def = b.block(slot);
                if (def != null && matchesTab(def.creativeTab(), targetTabId)) {
                    Item bi = blockItem(slot);
                    if (bi != null && bi != Items.AIR && seen.add(bi)) output.accept(bi);
                }
            });
        }
        b.realItems().forEach((id, def) -> {
            if (matchesTab(def.creativeTab(), targetTabId)) {
                Item item = realItem(id);
                if (item != null && item != Items.AIR && seen.add(item)) {
                    output.accept(item);
                }
            }
        });
        if (hasLegacyPool()) {
            b.itemSlots().values().forEach(slot -> {
                var def = b.item(slot);
                if (def != null && matchesTab(def.creativeTab(), targetTabId)) {
                    Item it = item(slot);
                    if (it != null && it != Items.AIR && seen.add(it)) output.accept(it);
                }
            });
        }
    }

    private static boolean matchesTab(@org.jetbrains.annotations.Nullable String itemTab, @org.jetbrains.annotations.Nullable String targetTabId) {
        if ("none".equals(itemTab)) {
            return false;
        }
        if (targetTabId == null) {
            return itemTab == null || itemTab.isEmpty();
        }
        return targetTabId.equals(itemTab);
    }

    public static java.util.Collection<CreativeModeTab> allKnownCustomTabs() {
        java.util.List<CreativeModeTab> all = new java.util.ArrayList<>(CUSTOM_TABS.size() + DYNAMIC_CUSTOM_TABS.size());
        all.addAll(CUSTOM_TABS.values());
        all.addAll(DYNAMIC_CUSTOM_TABS.values());
        return all;
    }

    public static java.util.Collection<CreativeModeTab> customTabs() {
        java.util.List<CreativeModeTab> all = new java.util.ArrayList<>();
        for (var e : CUSTOM_TABS.entrySet()) {
            if (isTabIdActive(e.getKey())) {
                all.add(e.getValue());
            }
        }
        for (var e : DYNAMIC_CUSTOM_TABS.entrySet()) {
            if (isTabIdActive(e.getKey())) {
                all.add(e.getValue());
            }
        }
        return all;
    }

    /** Синхронизирует динамические вкладки креатива без перезапуска игры (создание/удаление/обновление иконки). */
    public static void syncDynamicCreativeTabs(Bindings.Snapshot snapshot) {
        java.util.Set<String> activeIds = collectActiveTabIds(snapshot);
        for (String tabId : activeIds) {
            if (CUSTOM_TABS.containsKey(tabId)) {
                continue;
            }
            ResourceLocation rl = ResourceLocation.tryParse(tabId);
            if (rl == null) continue;
            var def = snapshot.tab(tabId);
            boolean wantSearch = def != null && def.searchBar();
            CreativeModeTab existing = DYNAMIC_CUSTOM_TABS.get(tabId);
            if (existing != null && existing.hasSearchBar() == wantSearch) {
                DYNAMIC_TAB_IDS.put(existing, tabId);
                DYNAMIC_TAB_LOCATIONS.put(existing, rl);
                DYNAMIC_TABS_BY_RL.put(rl, existing);
                continue;
            }
            if (existing != null) {
                DYNAMIC_CUSTOM_TABS.remove(tabId);
                DYNAMIC_TAB_IDS.remove(existing);
                DYNAMIC_TAB_LOCATIONS.remove(existing);
                DYNAMIC_TABS_BY_RL.remove(rl);
            }
            CreativeModeTab built = buildCustomCreativeTab(tabId);
            DYNAMIC_CUSTOM_TABS.put(tabId, built);
            DYNAMIC_TAB_IDS.put(built, tabId);
            DYNAMIC_TAB_LOCATIONS.put(built, rl);
            DYNAMIC_TABS_BY_RL.put(rl, built);
        }
        var it = DYNAMIC_CUSTOM_TABS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!activeIds.contains(e.getKey())) {
                DYNAMIC_TAB_IDS.remove(e.getValue());
                ResourceLocation rl = DYNAMIC_TAB_LOCATIONS.remove(e.getValue());
                if (rl != null) {
                    DYNAMIC_TABS_BY_RL.remove(rl);
                }
                it.remove();
            }
        }
    }

    private static java.util.Set<String> collectActiveTabIds(Bindings.Snapshot snapshot) {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(snapshot.tabs().keySet());
        snapshot.realBlocks().values().forEach(d -> {
            String t = d.creativeTab();
            if (t != null && !t.isEmpty() && !"none".equals(t) && !"scriptcraft:scripted".equals(t)) ids.add(t);
        });
        snapshot.realItems().values().forEach(d -> {
            String t = d.creativeTab();
            if (t != null && !t.isEmpty() && !"none".equals(t) && !"scriptcraft:scripted".equals(t)) ids.add(t);
        });
        snapshot.blockSlots().values().forEach(slot -> {
            var d = snapshot.block(slot);
            if (d != null && d.creativeTab() != null && !d.creativeTab().isEmpty()
                    && !"none".equals(d.creativeTab()) && !"scriptcraft:scripted".equals(d.creativeTab())) {
                ids.add(d.creativeTab());
            }
        });
        snapshot.itemSlots().values().forEach(slot -> {
            var d = snapshot.item(slot);
            if (d != null && d.creativeTab() != null && !d.creativeTab().isEmpty()
                    && !"none".equals(d.creativeTab()) && !"scriptcraft:scripted".equals(d.creativeTab())) {
                ids.add(d.creativeTab());
            }
        });
        return ids;
    }

    public static boolean isTabIdActive(String tabId) {
        Bindings.Snapshot b = Bindings.current();
        if (b.tabs().containsKey(tabId)) {
            return true;
        }
        for (var d : b.realBlocks().values()) {
            if (tabId.equals(d.creativeTab())) return true;
        }
        for (var d : b.realItems().values()) {
            if (tabId.equals(d.creativeTab())) return true;
        }
        for (Integer slot : b.blockSlots().values()) {
            var d = b.block(slot);
            if (d != null && tabId.equals(d.creativeTab())) return true;
        }
        for (Integer slot : b.itemSlots().values()) {
            var d = b.item(slot);
            if (d != null && tabId.equals(d.creativeTab())) return true;
        }
        return false;
    }

    public static boolean isHiddenScriptTab(CreativeModeTab tab) {
        String id = CUSTOM_TAB_IDS.get(tab);
        if (id != null) {
            return !isTabIdActive(id);
        }
        String dynId = DYNAMIC_TAB_IDS.get(tab);
        return dynId != null && !isTabIdActive(dynId);
    }

    @org.jetbrains.annotations.Nullable
    public static ResourceLocation dynamicTabLocation(CreativeModeTab tab) {
        return DYNAMIC_TAB_LOCATIONS.get(tab);
    }

    @org.jetbrains.annotations.Nullable
    public static CreativeModeTab dynamicTabByLocation(ResourceLocation rl) {
        return rl == null ? null : DYNAMIC_TABS_BY_RL.get(rl);
    }

    /** Forge assigns page slots before checking shouldDisplay. Keep empty tabs in
     * the contents rebuild stream, but exclude them from the actual page layout. */
    public static java.util.List<CreativeModeTab> creativePageTabs(java.util.List<CreativeModeTab> original) {
        return mergeDynamicTabs(original).stream().filter(tab -> {
            boolean scripted = (TAB.isPresent() && tab == TAB.get())
                    || CUSTOM_TAB_IDS.containsKey(tab) || DYNAMIC_TAB_IDS.containsKey(tab);
            return !scripted || tab.shouldDisplay();
        }).toList();
    }

    public static java.util.List<CreativeModeTab> mergeDynamicTabs(java.util.List<CreativeModeTab> original) {
        java.util.List<CreativeModeTab> out = new java.util.ArrayList<>(original.size() + DYNAMIC_CUSTOM_TABS.size());
        for (CreativeModeTab tab : original) {
            if (!isHiddenScriptTab(tab)) {
                out.add(tab);
            }
        }
        for (var e : DYNAMIC_CUSTOM_TABS.entrySet()) {
            if (isTabIdActive(e.getKey()) && !out.contains(e.getValue())) {
                out.add(e.getValue());
            }
        }
        return java.util.Collections.unmodifiableList(out);
    }

    private static CreativeModeTab buildCustomCreativeTab(String tabId) {
        CreativeModeTab.Builder builder = CreativeModeTab.builder()
                .title(dynamicTabTitle(tabId))
                .icon(() -> resolveTabIcon(tabId))
                .displayItems((params, output) -> populateTabItems(tabId, output));
        var def = Bindings.current().tab(tabId);
        if (def != null && def.searchBar()) {
            builder.withSearchBar();
        }
        return builder.build();
    }

    private static Component dynamicTabTitle(String tabId) {
        return net.minecraft.network.chat.MutableComponent.create(new net.minecraft.network.chat.ComponentContents() {
            private Component resolve() {
                var def = Bindings.current().tab(tabId);
                String title = def != null ? def.effectiveTitle() : tabId;
                return com.scriptcraft.util.TextFormat.format(title);
            }

            @Override
            public <T> java.util.Optional<T> visit(net.minecraft.network.chat.FormattedText.ContentConsumer<T> consumer) {
                return resolve().visit(consumer);
            }

            @Override
            public <T> java.util.Optional<T> visit(net.minecraft.network.chat.FormattedText.StyledContentConsumer<T> consumer,
                                                   net.minecraft.network.chat.Style style) {
                return resolve().visit(consumer, style);
            }
        });
    }

    private static ItemStack resolveTabIcon(String tabId) {
        Bindings.Snapshot b = Bindings.current();
        var def = b.tab(tabId);
        if (def != null && def.iconItem() != null && !def.iconItem().isBlank()) {
            String raw = def.iconItem().strip().toLowerCase(java.util.Locale.ROOT);
            Item scripted = b.resolveItem(raw);
            if (scripted != null && scripted != Items.AIR) {
                return new ItemStack(scripted);
            }
            ResourceLocation rl = ResourceLocation.tryParse(raw.contains(":") ? raw : ("minecraft:" + raw));
            if (rl != null && ForgeRegistries.ITEMS.containsKey(rl)) {
                Item vanilla = ForgeRegistries.ITEMS.getValue(rl);
                if (vanilla != null && vanilla != Items.AIR) {
                    return new ItemStack(vanilla);
                }
            }
        }
        for (var e : b.realBlocks().entrySet()) {
            if (tabId.equals(e.getValue().creativeTab())) {
                Item bi = realBlockItem(e.getKey());
                if (bi != null && bi != Items.AIR) return new ItemStack(bi);
            }
        }
        for (var e : b.realItems().entrySet()) {
            if (tabId.equals(e.getValue().creativeTab())) {
                Item it = realItem(e.getKey());
                if (it != null && it != Items.AIR) return new ItemStack(it);
            }
        }
        return new ItemStack(Items.CHEST);
    }

    private ScriptRegistries() {
    }

    public static boolean hasLegacyPool() {
        return !POOL_BLOCKS.isEmpty() && !POOL_ITEMS.isEmpty();
    }

    @org.jetbrains.annotations.Nullable
    public static Block block(int slot) {
        return slot >= 0 && slot < POOL_BLOCKS.size() && POOL_BLOCKS.get(slot).isPresent() ? POOL_BLOCKS.get(slot).get() : null;
    }

    @org.jetbrains.annotations.Nullable
    public static Item blockItem(int slot) {
        return slot >= 0 && slot < POOL_BLOCK_ITEMS.size() && POOL_BLOCK_ITEMS.get(slot).isPresent() ? POOL_BLOCK_ITEMS.get(slot).get() : null;
    }

    @org.jetbrains.annotations.Nullable
    public static Item item(int slot) {
        return slot >= 0 && slot < POOL_ITEMS.size() && POOL_ITEMS.get(slot).isPresent() ? POOL_ITEMS.get(slot).get() : null;
    }

    /** Технический id слота блока: scriptcraft:dyn_block_3. */
    public static ResourceLocation blockSlotId(int slot) {
        return new ResourceLocation(ScriptCraft.MODID, BLOCK_PREFIX + slot);
    }

    /** Технический id слота предмета: scriptcraft:dyn_item_3. */
    public static ResourceLocation itemSlotId(int slot) {
        return new ResourceLocation(ScriptCraft.MODID, ITEM_PREFIX + slot);
    }

    /** "dyn_block_3" -> 3 (для префикса prefix и размера size), иначе -1. */
    public static int parseSlot(String path, String prefix, int size) {
        if (!path.startsWith(prefix)) {
            return -1;
        }
        try {
            int slot = Integer.parseInt(path.substring(prefix.length()));
            return slot >= 0 && slot < size ? slot : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ настоящие id

    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static boolean realRegistered = false;

    private static final Set<String> PENDING_REAL_BLOCKS = new java.util.LinkedHashSet<>();
    private static final Set<String> PENDING_REAL_ITEMS = new java.util.LinkedHashSet<>();
    private static final Set<String> PENDING_REAL_ATTRIBUTES = new java.util.LinkedHashSet<>();

    /**
     * Сохраняет настоящие id из скриптов для нативной регистрации в {@link net.minecraftforge.registries.RegisterEvent}
     * с приоритетом {@code LOWEST} (после всех других модов, чтобы не перезаписать чужие блоки/предметы).
     */
    public static synchronized void registerReal(Set<String> blockIds, Set<String> itemIds) {
        registerReal(blockIds, itemIds, Set.of(), Set.of());
    }

    public static synchronized void registerReal(Set<String> blockIds, Set<String> itemIds, Set<String> tabIds) {
        registerReal(blockIds, itemIds, tabIds, Set.of());
    }

    public static synchronized void registerReal(Set<String> blockIds, Set<String> itemIds, Set<String> tabIds, Set<String> attributeIds) {
        if (realRegistered) {
            return;
        }
        realRegistered = true;
        for (String id : blockIds) {
            if (validRealId(id)) {
                PENDING_REAL_BLOCKS.add(id);
            }
        }
        for (String id : itemIds) {
            if (validRealId(id) && !PENDING_REAL_BLOCKS.contains(id)) {
                PENDING_REAL_ITEMS.add(id);
            }
        }
        for (String id : tabIds) {
            if (validRealId(id) && !"scriptcraft:scripted".equals(id)) {
                PENDING_TABS.add(id);
            }
        }
        for (String id : attributeIds) {
            if (validRealId(id)) {
                PENDING_REAL_ATTRIBUTES.add(id);
            }
        }
    }

    /** Создаёт синхронизируемый RangedAttribute с широким диапазоном (персональные min/max задаются per-entity). */
    public static Attribute createScriptAttribute(ResourceLocation rl, double defaultValue) {
        double safeDefault = Double.isFinite(defaultValue)
                ? Math.max(-1_000_000_000.0, Math.min(1_000_000_000.0, defaultValue))
                : 0.0;
        return new RangedAttribute(
                "attribute.name." + rl.getNamespace() + "." + rl.getPath(),
                safeDefault, -1_000_000_000.0, 1_000_000_000.0
        ).setSyncable(true);
    }

    private static void onRegisterEvent(net.minecraftforge.registries.RegisterEvent event) {
        if (event.getRegistryKey().equals(ForgeRegistries.Keys.BLOCKS)) {
            net.minecraftforge.registries.IForgeRegistry<Block> reg = event.getForgeRegistry();
            for (String id : PENDING_REAL_BLOCKS) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null) continue;
                if (reg != null && reg.containsKey(rl)) {
                    ScriptCraft.LOGGER.warn("[ScriptCraft] define block '{}' пропущен при запуске: ID уже занят другим модом", id);
                    continue;
                }
                RealBlock block = new RealBlock(id);
                event.register(ForgeRegistries.Keys.BLOCKS, rl, () -> block);
                DYNAMIC_BLOCKS.put(id, block);
            }
        } else if (event.getRegistryKey().equals(ForgeRegistries.Keys.ITEMS)) {
            net.minecraftforge.registries.IForgeRegistry<Item> reg = event.getForgeRegistry();
            for (Map.Entry<String, Block> e : DYNAMIC_BLOCKS.entrySet()) {
                String id = e.getKey();
                if (!(e.getValue() instanceof ScriptBlock sb)) continue;
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null) continue;
                if (reg != null && reg.containsKey(rl)) {
                    ScriptCraft.LOGGER.warn("[ScriptCraft] Предмет блока '{}' пропущен при запуске: ID уже занят другим модом", id);
                    continue;
                }
                ScriptBlockItem bi = new ScriptBlockItem(sb);
                event.register(ForgeRegistries.Keys.ITEMS, rl, () -> bi);
                DYNAMIC_BLOCK_ITEMS.put(id, bi);
            }
            for (String id : PENDING_REAL_ITEMS) {
                if (DYNAMIC_BLOCKS.containsKey(id)) continue;
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null) continue;
                if (reg != null && reg.containsKey(rl)) {
                    ScriptCraft.LOGGER.warn("[ScriptCraft] define item '{}' пропущен при запуске: ID уже занят другим модом", id);
                    continue;
                }
                RealItem item = new RealItem(id);
                event.register(ForgeRegistries.Keys.ITEMS, rl, () -> item);
                DYNAMIC_ITEMS.put(id, item);
            }
            ScriptCraft.LOGGER.info("[ScriptCraft] Настоящие id при запуске: блоков {}, предметов {}",
                    DYNAMIC_BLOCKS.size(), DYNAMIC_ITEMS.size());
        } else if (event.getRegistryKey().equals(Registries.CREATIVE_MODE_TAB)) {
            for (String tabId : PENDING_TABS) {
                ResourceLocation rl = ResourceLocation.tryParse(tabId);
                if (rl == null) continue;
                CreativeModeTab built = buildCustomCreativeTab(tabId);
                event.register(Registries.CREATIVE_MODE_TAB, rl, () -> built);
                CUSTOM_TABS.put(tabId, built);
                CUSTOM_TAB_IDS.put(built, tabId);
            }
            if (!CUSTOM_TABS.isEmpty()) {
                ScriptCraft.LOGGER.info("[ScriptCraft] Кастомных вкладок креатива: {}", CUSTOM_TABS.size());
            }
        } else if (event.getRegistryKey().equals(ForgeRegistries.Keys.ATTRIBUTES)) {
            net.minecraftforge.registries.IForgeRegistry<Attribute> reg = event.getForgeRegistry();
            for (String id : PENDING_REAL_ATTRIBUTES) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl == null) continue;
                if (reg != null && reg.containsKey(rl)) {
                    ScriptCraft.LOGGER.warn("[ScriptCraft] define attribute '{}' пропущен при запуске: ID уже занят другим модом", id);
                    continue;
                }
                double initial = 0.0;
                var def = com.scriptcraft.script.runtime.ScriptAttributes.resolveDefinition(id);
                if (def != null) {
                    initial = def.initial();
                }
                Attribute attr = createScriptAttribute(rl, initial);
                event.register(ForgeRegistries.Keys.ATTRIBUTES, rl, () -> attr);
                DYNAMIC_ATTRIBUTES.put(id, attr);
                DYNAMIC_ATTRIBUTE_INSTANCES.add(attr);
            }
            if (!DYNAMIC_ATTRIBUTES.isEmpty()) {
                ScriptCraft.LOGGER.info("[ScriptCraft] Настоящих атрибутов при запуске: {}", DYNAMIC_ATTRIBUTES.size());
            }
        }
    }

    private static DeferredRegister<Item> realItems(String namespace) {
        return REAL_ITEM_REGISTERS.computeIfAbsent(namespace, ns -> DeferredRegister.create(ForgeRegistries.ITEMS, ns));
    }

    /** Не регистрируем мусор и id, совпадающие со слотами пула или зарезервированными namespace. */
    private static boolean validRealId(String id) {
        if (!ID.matcher(id).matches()) {
            return false;
        }
        String ns = id.substring(0, id.indexOf(':'));
        if (ns.equals("minecraft") || ns.equals("forge") || ns.equals("neoforge") || ns.equals("c")) {
            return false;
        }
        if (ns.equals(ScriptCraft.MODID)) {
            String path = id.substring(id.indexOf(':') + 1);
            if (path.startsWith(BLOCK_PREFIX) || path.startsWith(ITEM_PREFIX) || path.equals("dyn_unbound")) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] id {} совпадает со слотами пула — настоящая запись не создаётся", id);
                return false;
            }
        }
        return true;
    }

    public static boolean isValidDynamicRealId(String id) {
        return validRealId(id);
    }

    public static void recordDynamicRealBlock(String id, Block block, @org.jetbrains.annotations.Nullable Item blockItem) {
        DYNAMIC_BLOCKS.put(id, block);
        if (blockItem != null) {
            DYNAMIC_BLOCK_ITEMS.put(id, blockItem);
        }
    }

    public static void recordDynamicRealItem(String id, Item item) {
        DYNAMIC_ITEMS.put(id, item);
    }

    public static void recordDynamicRealAttribute(String id, Attribute attribute) {
        if (id != null && attribute != null) {
            DYNAMIC_ATTRIBUTES.put(id, attribute);
            DYNAMIC_ATTRIBUTE_INSTANCES.add(attribute);
        }
    }

    public static void removeDynamicClientAttribute(String id) {
        if (id == null) return;
        Attribute removed = DYNAMIC_ATTRIBUTES.remove(id);
        if (removed != null) {
            DYNAMIC_ATTRIBUTE_INSTANCES.remove(removed);
        }
    }

    public static boolean isRealAttribute(String id) {
        return id != null && DYNAMIC_ATTRIBUTES.containsKey(id);
    }

    public static boolean isDynamicAttributeInstance(@org.jetbrains.annotations.Nullable Attribute attribute) {
        return attribute != null && DYNAMIC_ATTRIBUTE_INSTANCES.contains(attribute);
    }

    @org.jetbrains.annotations.Nullable
    public static Attribute realAttribute(String id) {
        if (id == null) return null;
        Attribute direct = DYNAMIC_ATTRIBUTES.get(id);
        if (direct != null) return direct;
        String regId = com.scriptcraft.script.runtime.ScriptAttributes.registryId(id);
        return DYNAMIC_ATTRIBUTES.get(regId);
    }

    public static Set<String> realAttributeIds() {
        return Collections.unmodifiableSet(new java.util.LinkedHashSet<>(DYNAMIC_ATTRIBUTES.keySet()));
    }

    public static void removeDynamicClientEntry(String id) {
        DYNAMIC_BLOCKS.remove(id);
        DYNAMIC_BLOCK_ITEMS.remove(id);
        DYNAMIC_ITEMS.remove(id);
    }

    /** Зарегистрирован ли (при запуске или динамически через Mixin) настоящий блок с этим id. */
    public static boolean isRealBlock(String id) {
        return REAL_BLOCKS.containsKey(id) || DYNAMIC_BLOCKS.containsKey(id);
    }

    public static boolean isRealItem(String id) {
        return REAL_ITEMS.containsKey(id) || DYNAMIC_ITEMS.containsKey(id);
    }

    public static Set<String> realBlockIds() {
        if (DYNAMIC_BLOCKS.isEmpty()) {
            return Collections.unmodifiableSet(REAL_BLOCKS.keySet());
        }
        Set<String> all = new java.util.LinkedHashSet<>(REAL_BLOCKS.keySet());
        all.addAll(DYNAMIC_BLOCKS.keySet());
        return Collections.unmodifiableSet(all);
    }

    public static Set<String> realItemIds() {
        if (DYNAMIC_ITEMS.isEmpty()) {
            return Collections.unmodifiableSet(REAL_ITEMS.keySet());
        }
        Set<String> all = new java.util.LinkedHashSet<>(REAL_ITEMS.keySet());
        all.addAll(DYNAMIC_ITEMS.keySet());
        return Collections.unmodifiableSet(all);
    }

    @org.jetbrains.annotations.Nullable
    public static Block realBlock(String id) {
        Block dyn = DYNAMIC_BLOCKS.get(id);
        if (dyn != null) return dyn;
        RegistryObject<Block> o = REAL_BLOCKS.get(id);
        return o == null || !o.isPresent() ? null : o.get();
    }

    @org.jetbrains.annotations.Nullable
    public static Item realBlockItem(String id) {
        Item dyn = DYNAMIC_BLOCK_ITEMS.get(id);
        if (dyn != null) return dyn;
        RegistryObject<Item> o = REAL_BLOCK_ITEMS.get(id);
        return o == null || !o.isPresent() ? null : o.get();
    }

    @org.jetbrains.annotations.Nullable
    public static Item realItem(String id) {
        Item dyn = DYNAMIC_ITEMS.get(id);
        if (dyn != null) return dyn;
        RegistryObject<Item> o = REAL_ITEMS.get(id);
        return o == null || !o.isPresent() ? null : o.get();
    }

    /** Подключает DeferredRegister к шине событий мода (блоки Forge и так регистрирует раньше предметов). */
    public static void register(IEventBus modBus) {
        initLegacyPoolIfEnabled();
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        REAL_BLOCK_REGISTERS.values().forEach(dr -> dr.register(modBus));
        REAL_ITEM_REGISTERS.values().forEach(dr -> dr.register(modBus));
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        TABS.register(modBus);
        ARGUMENT_TYPES.register(modBus);
        modBus.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, ScriptRegistries::onRegisterEvent);
        modBus.addListener(ScriptRegistries::onBuildCreativeTabContents);
        modBus.addListener(ScriptRegistries::onEntityAttributes);
        modBus.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, ScriptRegistries::onModifyEntityAttributes);
    }

    private static void onBuildCreativeTabContents(net.minecraftforge.event.BuildCreativeModeTabContentsEvent event) {
        ResourceLocation key = event.getTabKey().location();
        if (key == null || ScriptCraft.MODID.equals(key.getNamespace())) {
            return;
        }
        String tabKey = key.toString();
        if (CUSTOM_TABS.containsKey(tabKey)) {
            return;
        }
        populateTabItems(tabKey, event);
    }

    private static void onEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(GEO_ENTITY.get(), ScriptGeoEntity.createAttributes().build());
        event.put(FAKE_NPC.get(), ScriptFakeNpcEntity.createAttributes().build());
    }

    /** Привязывает зарегистрированные скриптовые атрибуты ко всем живым сущностям (игрокам и мобам). */
    private static void onModifyEntityAttributes(net.minecraftforge.event.entity.EntityAttributeModificationEvent event) {
        if (DYNAMIC_ATTRIBUTES.isEmpty()) {
            return;
        }
        for (EntityType<? extends net.minecraft.world.entity.LivingEntity> type : event.getTypes()) {
            for (Attribute attr : DYNAMIC_ATTRIBUTES.values()) {
                if (!event.has(type, attr)) {
                    event.add(type, attr);
                }
            }
        }
    }

}
