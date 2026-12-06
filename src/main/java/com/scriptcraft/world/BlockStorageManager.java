package com.scriptcraft.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.Bindings;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Привязка произвольных данных (block data) и полноценных инвентарей (1..6 рядов) к координатам блоков
 * (как кастомных define block с опцией inventory: N, так и любых ванильных координат).
 * Автоматически выбрасывает предметы и очищает данные при разрушении или взрыве блока!
 */
public final class BlockStorageManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final class Entry {
        final Map<String, Object> data = new LinkedHashMap<>();
        @Nullable
        SimpleContainer container;
        int rows;
        String title = "";

        boolean isEmpty() {
            if (!data.isEmpty()) return false;
            if (container == null) return true;
            for (int i = 0; i < container.getContainerSize(); i++) {
                if (!container.getItem(i).isEmpty()) return false;
            }
            return true;
        }
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static boolean dirty = false;
    private static int ticks = 0;

    private BlockStorageManager() {
    }

    private static String posKey(Level level, BlockPos pos) {
        return level.dimension().location().toString() + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private static Entry getOrCreate(Level level, BlockPos pos) {
        return ENTRIES.computeIfAbsent(posKey(level, pos), k -> new Entry());
    }

    @Nullable
    public static Object getData(Level level, BlockPos pos, String key) {
        if (level == null || pos == null || key == null) return null;
        Entry e = ENTRIES.get(posKey(level, pos));
        return e == null ? null : e.data.get(key.strip().toLowerCase(Locale.ROOT));
    }

    public static boolean hasData(Level level, BlockPos pos, @Nullable String key) {
        if (level == null || pos == null) return false;
        Entry e = ENTRIES.get(posKey(level, pos));
        if (e == null || e.data.isEmpty()) return false;
        if (key == null || key.isBlank()) return true;
        return e.data.containsKey(key.strip().toLowerCase(Locale.ROOT));
    }

    public static void setData(Level level, BlockPos pos, String key, @Nullable Object value) {
        if (level == null || pos == null || key == null || key.isBlank()) return;
        String normK = key.strip().toLowerCase(Locale.ROOT);
        if (value == null) {
            deleteData(level, pos, normK);
            return;
        }
        Entry e = getOrCreate(level, pos);
        e.data.put(normK, value);
        dirty = true;
    }

    public static void deleteData(Level level, BlockPos pos, @Nullable String key) {
        if (level == null || pos == null) return;
        String pk = posKey(level, pos);
        Entry e = ENTRIES.get(pk);
        if (e == null) return;
        if (key == null || key.isBlank() || "*".equals(key.strip())) {
            e.data.clear();
        } else {
            e.data.remove(key.strip().toLowerCase(Locale.ROOT));
        }
        if (e.isEmpty()) {
            ENTRIES.remove(pk);
        }
        dirty = true;
    }

    public static SimpleContainer ensureInventory(Level level, BlockPos pos, int rows, @Nullable String title) {
        int clampedRows = Math.max(1, Math.min(6, rows));
        int targetSize = clampedRows * 9;
        Entry e = getOrCreate(level, pos);
        if (title != null && !title.isBlank()) {
            e.title = title;
        }
        if (e.container == null) {
            e.rows = clampedRows;
            e.container = new SimpleContainer(targetSize);
            e.container.addListener(c -> dirty = true);
        } else if (e.container.getContainerSize() != targetSize) {
            SimpleContainer resized = new SimpleContainer(targetSize);
            int copyCount = Math.min(e.container.getContainerSize(), targetSize);
            for (int i = 0; i < copyCount; i++) {
                resized.setItem(i, e.container.getItem(i));
            }
            resized.addListener(c -> dirty = true);
            e.container = resized;
            e.rows = clampedRows;
        }
        dirty = true;
        return e.container;
    }

    public static void openInventory(ServerPlayer player, Level level, BlockPos pos, int rows, @Nullable String title) {
        int clampedRows = Math.max(1, Math.min(6, rows));
        SimpleContainer inv = ensureInventory(level, pos, clampedRows, title);
        Entry e = ENTRIES.get(posKey(level, pos));
        String dispTitle = (title != null && !title.isBlank()) ? title
                : (e != null && !e.title.isEmpty() ? e.title : "Хранилище блока");
        Component comp = com.scriptcraft.util.TextFormat.format(dispTitle);
        MenuType<ChestMenu> menuType = switch (clampedRows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
        final int rFinal = clampedRows;
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInv, p) -> new ChestMenu(menuType, syncId, playerInv, inv, rFinal),
                comp
        ));
    }

    public static void setSlot(Level level, BlockPos pos, int slot, ItemStack stack) {
        int rowsNeeded = Math.max(3, Math.min(6, (slot / 9) + 1));
        SimpleContainer inv = ensureInventory(level, pos, rowsNeeded, null);
        if (slot >= 0 && slot < inv.getContainerSize()) {
            inv.setItem(slot, stack == null ? ItemStack.EMPTY : stack.copy());
            dirty = true;
        }
    }

    public static String getSlotItemId(Level level, BlockPos pos, int slot) {
        Entry e = ENTRIES.get(posKey(level, pos));
        if (e == null || e.container == null || slot < 0 || slot >= e.container.getContainerSize()) {
            return "minecraft:air";
        }
        ItemStack st = e.container.getItem(slot);
        return st.isEmpty() ? "minecraft:air" : Bindings.Snapshot.logicalItemId(st.getItem());
    }

    public static void clearInventory(Level level, BlockPos pos) {
        String pk = posKey(level, pos);
        Entry e = ENTRIES.get(pk);
        if (e == null || e.container == null) return;
        e.container.clearContent();
        if (e.isEmpty()) {
            ENTRIES.remove(pk);
        }
        dirty = true;
    }

    /** Вызывается при поломке, взрыве или замене блока: выбрасывает содержимое инвентаря и стирает данные. */
    public static void onBlockReplaced(Level level, BlockPos pos, boolean dropItems) {
        if (level == null || level.isClientSide() || pos == null || ENTRIES.isEmpty()) {
            return;
        }
        Entry removed = ENTRIES.remove(posKey(level, pos));
        if (removed == null) {
            return;
        }
        if (dropItems && removed.container != null) {
            Containers.dropContents(level, pos, removed.container);
        }
        dirty = true;
    }

    private static Path storageFile() {
        return ModPaths.variables().resolve("block_storage.json");
    }

    public static void load() {
        ENTRIES.clear();
        dirty = false;
        ticks = 0;
        Path f = storageFile();
        if (!Files.isRegularFile(f)) {
            return;
        }
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            JsonElement rootEl = JsonParser.parseReader(r);
            if (!rootEl.isJsonObject()) return;
            for (Map.Entry<String, JsonElement> mapEntry : rootEl.getAsJsonObject().entrySet()) {
                if (!mapEntry.getValue().isJsonObject()) continue;
                JsonObject obj = mapEntry.getValue().getAsJsonObject();
                Entry entry = new Entry();
                if (obj.has("data") && obj.get("data").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> de : obj.getAsJsonObject("data").entrySet()) {
                        JsonElement val = de.getValue();
                        if (val.isJsonPrimitive()) {
                            var prim = val.getAsJsonPrimitive();
                            if (prim.isBoolean()) entry.data.put(de.getKey(), prim.getAsBoolean());
                            else if (prim.isNumber()) entry.data.put(de.getKey(), prim.getAsDouble());
                            else entry.data.put(de.getKey(), prim.getAsString());
                        }
                    }
                }
                if (obj.has("rows")) {
                    int rows = Math.max(1, Math.min(6, obj.get("rows").getAsInt()));
                    entry.rows = rows;
                    entry.title = obj.has("title") ? obj.get("title").getAsString() : "";
                    SimpleContainer inv = new SimpleContainer(rows * 9);
                    if (obj.has("items") && obj.get("items").isJsonArray()) {
                        for (JsonElement ie : obj.getAsJsonArray("items")) {
                            if (!ie.isJsonObject()) continue;
                            JsonObject io = ie.getAsJsonObject();
                            int slot = io.get("slot").getAsInt();
                            String snbt = io.get("nbt").getAsString();
                            try {
                                CompoundTag tag = TagParser.parseTag(snbt);
                                ItemStack st = ItemStack.of(tag);
                                if (slot >= 0 && slot < inv.getContainerSize()) {
                                    inv.setItem(slot, st);
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }
                    inv.addListener(c -> dirty = true);
                    entry.container = inv;
                }
                if (!entry.isEmpty()) {
                    ENTRIES.put(mapEntry.getKey(), entry);
                }
            }
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка чтения block_storage.json: {}", e.toString());
        }
    }

    public static void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        try {
            Files.createDirectories(ModPaths.variables());
            JsonObject root = new JsonObject();
            for (Map.Entry<String, Entry> me : ENTRIES.entrySet()) {
                Entry e = me.getValue();
                if (e.isEmpty()) continue;
                JsonObject obj = new JsonObject();
                if (!e.data.isEmpty()) {
                    JsonObject dObj = new JsonObject();
                    for (Map.Entry<String, Object> de : e.data.entrySet()) {
                        Object v = de.getValue();
                        if (v instanceof Boolean b) dObj.addProperty(de.getKey(), b);
                        else if (v instanceof Number n) dObj.addProperty(de.getKey(), n);
                        else if (v != null) dObj.addProperty(de.getKey(), v.toString());
                    }
                    obj.add("data", dObj);
                }
                if (e.container != null) {
                    obj.addProperty("rows", Math.max(1, e.rows));
                    if (!e.title.isEmpty()) obj.addProperty("title", e.title);
                    JsonArray arr = new JsonArray();
                    for (int i = 0; i < e.container.getContainerSize(); i++) {
                        ItemStack st = e.container.getItem(i);
                        if (!st.isEmpty()) {
                            CompoundTag tag = new CompoundTag();
                            st.save(tag);
                            JsonObject io = new JsonObject();
                            io.addProperty("slot", i);
                            io.addProperty("nbt", tag.toString());
                            arr.add(io);
                        }
                    }
                    obj.add("items", arr);
                }
                root.add(me.getKey(), obj);
            }
            try (Writer w = Files.newBufferedWriter(storageFile(), StandardCharsets.UTF_8)) {
                GSON.toJson(root, w);
            }
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка сохранения block_storage.json: {}", e.toString());
        }
    }

    public static void tick() {
        if (++ticks >= 600) {
            ticks = 0;
            save();
        }
    }

    public static void shutdown() {
        save();
        ENTRIES.clear();
        dirty = false;
    }
}
