package com.scriptcraft.world;

import com.scriptcraft.registry.Bindings;
import com.scriptcraft.script.parser.LootTableDefinition;
import com.scriptcraft.util.TextFormat;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Серверный менеджер таблиц лута ({@code define loot <id>:}, v1.4.3):
 * выдаёт предметы игроку, роняет в мире или заполняет сундук/контейнер по весам, шансам и числу бросков.
 */
public final class LootTableManager {
    private static final Map<String, LootTableDefinition> TABLES = new LinkedHashMap<>();
    private static final Random RNG = new Random();

    private LootTableManager() {
    }

    public static void apply(Collection<LootTableDefinition> defs) {
        TABLES.clear();
        for (LootTableDefinition d : defs) {
            TABLES.put(d.id(), d);
        }
    }

    public static void clear() {
        TABLES.clear();
    }

    public static Collection<LootTableDefinition> all() {
        return TABLES.values();
    }

    @Nullable
    public static LootTableDefinition byId(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.strip().toLowerCase(Locale.ROOT);
        LootTableDefinition direct = TABLES.get(clean);
        if (direct != null) return direct;
        if (!clean.contains(":")) {
            LootTableDefinition sc = TABLES.get("scriptcraft:" + clean);
            if (sc != null) return sc;
            String suf = ":" + clean;
            for (var e : TABLES.entrySet()) {
                if (e.getKey().endsWith(suf)) return e.getValue();
            }
        }
        return null;
    }

    /** Генерирует список ItemStack по правилам таблицы лута (rolls + bonus_rolls + weight + chance). */
    public static List<ItemStack> roll(LootTableDefinition def) {
        if (def == null || def.entries().isEmpty()) return List.of();
        int totalWeight = 0;
        for (LootTableDefinition.Entry e : def.entries()) {
            totalWeight += Math.max(1, e.weight());
        }
        if (totalWeight <= 0) return List.of();

        int rolls = def.rollsMin() + (def.rollsMax() > def.rollsMin()
                ? RNG.nextInt(def.rollsMax() - def.rollsMin() + 1) : 0);
        if (def.bonusRolls() > 0) {
            rolls += RNG.nextInt(def.bonusRolls() + 1);
        }

        List<ItemStack> out = new ArrayList<>();
        for (int r = 0; r < rolls; r++) {
            int pick = RNG.nextInt(totalWeight);
            int acc = 0;
            LootTableDefinition.Entry chosen = null;
            for (LootTableDefinition.Entry e : def.entries()) {
                acc += Math.max(1, e.weight());
                if (pick < acc) {
                    chosen = e;
                    break;
                }
            }
            if (chosen == null) continue;
            if (chosen.chance() < 0.9999f && RNG.nextFloat() > chosen.chance()) continue;

            ItemStack stack = buildStack(chosen);
            if (!stack.isEmpty()) out.add(stack);
        }
        return out;
    }

    public static int giveToPlayer(ServerPlayer player, String tableId) {
        LootTableDefinition def = byId(tableId);
        if (def == null || player == null) return 0;
        List<ItemStack> drops = roll(def);
        for (ItemStack s : drops) {
            if (!player.getInventory().add(s)) {
                player.drop(s, false);
            }
        }
        return drops.size();
    }

    public static int dropAt(ServerLevel level, double x, double y, double z, String tableId) {
        LootTableDefinition def = byId(tableId);
        if (def == null || level == null) return 0;
        List<ItemStack> drops = roll(def);
        for (ItemStack s : drops) {
            ItemEntity ent = new ItemEntity(level, x, y, z, s);
            level.addFreshEntity(ent);
        }
        return drops.size();
    }

    public static int fillContainer(ServerLevel level, BlockPos pos, String tableId, boolean clearFirst) {
        LootTableDefinition def = byId(tableId);
        if (def == null || level == null) return 0;
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof Container container)) return 0;
        if (clearFirst) container.clearContent();
        List<ItemStack> drops = roll(def);
        List<Integer> freeSlots = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            if (container.getItem(i).isEmpty()) freeSlots.add(i);
        }
        Collections.shuffle(freeSlots, RNG);
        int placed = 0;
        for (ItemStack s : drops) {
            if (placed >= freeSlots.size()) break;
            container.setItem(freeSlots.get(placed++), s);
        }
        container.setChanged();
        return placed;
    }

    public static ItemStack resolveItemStack(String rawItemId, int count, String customName, String lore) {
        if (rawItemId == null || rawItemId.isBlank()) return ItemStack.EMPTY;
        String clean = rawItemId.strip().toLowerCase(Locale.ROOT);
        Item item = Bindings.current().resolveItem(clean);
        if (item == null) {
            ResourceLocation rl = ResourceLocation.tryParse(clean.contains(":") ? clean : "minecraft:" + clean);
            if (rl != null && ForgeRegistries.ITEMS.containsKey(rl)) {
                item = ForgeRegistries.ITEMS.getValue(rl);
            }
        }
        if (item == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item, Math.max(1, Math.min(64, count)));
        if (customName != null && !customName.isBlank()) {
            stack.setHoverName(TextFormat.formatItemName(customName));
        }
        if (lore != null && !lore.isBlank()) {
            CompoundTag display = stack.getOrCreateTagElement("display");
            ListTag loreList = new ListTag();
            for (String line : lore.split("\\|")) {
                String cl = line.strip();
                if (!cl.isEmpty()) {
                    loreList.add(StringTag.valueOf(Component.Serializer.toJson(TextFormat.formatItemName(cl))));
                }
            }
            if (!loreList.isEmpty()) display.put("Lore", loreList);
        }
        return stack;
    }

    private static ItemStack buildStack(LootTableDefinition.Entry e) {
        int cnt = e.minCount() + (e.maxCount() > e.minCount() ? RNG.nextInt(e.maxCount() - e.minCount() + 1) : 0);
        return resolveItemStack(e.item(), cnt, e.customName(), e.lore());
    }
}
