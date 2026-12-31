package com.scriptcraft.registry;

import com.scriptcraft.script.parser.BlockDefinition;
import com.scriptcraft.script.parser.EntityDefinition;
import com.scriptcraft.script.parser.ItemDefinition;
import com.scriptcraft.script.parser.SkinDefinition;
import com.scriptcraft.script.parser.TabDefinition;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Текущая таблица define из скриптов: настоящие id (зарегистрированы при запуске, см.
 * {@link ScriptRegistries#registerReal}) и временные привязки "id из скрипта -> слот пула" вместе с описаниями.
 * Сервер выставляет её при старте мира и после /sc reload|enable|disable, клиент — из BindingsPacket.
 * Снимок неизменяемый и заменяется целиком (volatile), поэтому читать его можно из любого потока.
 */
public final class Bindings {
    private static volatile Snapshot current = Snapshot.EMPTY;

    private Bindings() {
    }

    public static Snapshot current() {
        return current;
    }

    public static void set(Snapshot snapshot) {
        current = snapshot;
        ScriptBlock.invalidateAllCaches();
    }

    /** Неизменяемый снимок привязок. */
    public static final class Snapshot {
        public static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of());
        /** Защита от мусорных пакетов. */
        private static final int MAX_TEXT = 4096;
        private static final int MAX_REAL = 32768;
        private static final int MAX_SNAPSHOT_COMPRESSED_BYTES = 960 * 1024;

        private final BlockDefinition[] blocks = new BlockDefinition[ScriptRegistries.BLOCK_SLOTS];
        private final ItemDefinition[] items = new ItemDefinition[ScriptRegistries.ITEM_SLOTS];
        /** id -> слот, в порядке слотов. */
        private final Map<String, Integer> blockSlots;
        private final Map<String, Integer> itemSlots;
        /** id из скрипта -> технический id ("example:ruby_block" -> "scriptcraft:dyn_block_3"). */
        private final Map<String, String> poolIds;
        /** Настоящие id -> описание, в порядке скриптов. */
        private final Map<String, BlockDefinition> realBlocks;
        private final Map<String, ItemDefinition> realItems;
        /** Кастомные 3D-сущности (define entity) -> синхронизируются клиентам для превью в GUI и Студии. */
        private final Map<String, EntityDefinition> entities;
        /** Кастомные вкладки творческого режима (define tab / tab &lt;id&gt;). */
        private final Map<String, TabDefinition> tabs;
        /** Кастомные пресеты скинов (define skin &lt;id&gt;:) -> синхронизируются клиентам и Студии. */
        private final Map<String, SkinDefinition> skins;
        private final boolean hasColoredLightBlocks;
        private final boolean hasColoredLightItems;

        public Snapshot(Map<Integer, BlockDefinition> blockDefs, Map<Integer, ItemDefinition> itemDefs) {
            this(blockDefs, itemDefs, Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        }

        public Snapshot(Map<Integer, BlockDefinition> blockDefs, Map<Integer, ItemDefinition> itemDefs,
                        Map<String, BlockDefinition> realBlockDefs, Map<String, ItemDefinition> realItemDefs) {
            this(blockDefs, itemDefs, realBlockDefs, realItemDefs, Map.of(), Map.of(), Map.of());
        }

        public Snapshot(Map<Integer, BlockDefinition> blockDefs, Map<Integer, ItemDefinition> itemDefs,
                        Map<String, BlockDefinition> realBlockDefs, Map<String, ItemDefinition> realItemDefs,
                        Map<String, EntityDefinition> entityDefs) {
            this(blockDefs, itemDefs, realBlockDefs, realItemDefs, entityDefs, Map.of(), Map.of());
        }

        public Snapshot(Map<Integer, BlockDefinition> blockDefs, Map<Integer, ItemDefinition> itemDefs,
                        Map<String, BlockDefinition> realBlockDefs, Map<String, ItemDefinition> realItemDefs,
                        Map<String, EntityDefinition> entityDefs, Map<String, TabDefinition> tabDefs) {
            this(blockDefs, itemDefs, realBlockDefs, realItemDefs, entityDefs, tabDefs, Map.of());
        }

        public Snapshot(Map<Integer, BlockDefinition> blockDefs, Map<Integer, ItemDefinition> itemDefs,
                        Map<String, BlockDefinition> realBlockDefs, Map<String, ItemDefinition> realItemDefs,
                        Map<String, EntityDefinition> entityDefs, Map<String, TabDefinition> tabDefs,
                        Map<String, SkinDefinition> skinDefs) {
            realBlocks = Collections.unmodifiableMap(new LinkedHashMap<>(realBlockDefs));
            realItems = Collections.unmodifiableMap(new LinkedHashMap<>(realItemDefs));
            entities = Collections.unmodifiableMap(new LinkedHashMap<>(entityDefs));
            tabs = Collections.unmodifiableMap(new LinkedHashMap<>(tabDefs));
            skins = Collections.unmodifiableMap(new LinkedHashMap<>(skinDefs));
            Map<String, Integer> b = new LinkedHashMap<>();
            new TreeMap<>(blockDefs).forEach((slot, def) -> {
                if (slot >= 0 && slot < blocks.length) {
                    blocks[slot] = def;
                    b.put(def.id(), slot);
                }
            });
            Map<String, Integer> i = new LinkedHashMap<>();
            new TreeMap<>(itemDefs).forEach((slot, def) -> {
                if (slot >= 0 && slot < items.length) {
                    items[slot] = def;
                    i.put(def.id(), slot);
                }
            });
            blockSlots = Collections.unmodifiableMap(b);
            itemSlots = Collections.unmodifiableMap(i);
            Map<String, String> ids = new LinkedHashMap<>();
            // Строки собираются из констант — без загрузки ScriptRegistries (и реестров Forge).
            b.forEach((id, slot) -> ids.put(id, com.scriptcraft.ScriptCraft.MODID + ":" + ScriptRegistries.BLOCK_PREFIX + slot));
            i.forEach((id, slot) -> ids.putIfAbsent(id, com.scriptcraft.ScriptCraft.MODID + ":" + ScriptRegistries.ITEM_PREFIX + slot));
            poolIds = Collections.unmodifiableMap(ids);

            boolean cBlocks = false;
            for (BlockDefinition bd : realBlocks.values()) {
                if (bd != null && bd.lightColor() != 0) { cBlocks = true; break; }
            }
            if (!cBlocks) {
                for (BlockDefinition bd : blocks) {
                    if (bd != null && bd.lightColor() != 0) { cBlocks = true; break; }
                }
            }
            boolean cItems = false;
            for (ItemDefinition idf : realItems.values()) {
                if (idf != null && idf.lightColor() != 0) { cItems = true; break; }
            }
            if (!cItems) {
                for (ItemDefinition idf : items) {
                    if (idf != null && idf.lightColor() != 0) { cItems = true; break; }
                }
            }
            hasColoredLightBlocks = cBlocks;
            hasColoredLightItems = cItems;
        }

        public boolean hasColoredLightBlocks() {
            return hasColoredLightBlocks;
        }

        public boolean hasColoredLightItems() {
            return hasColoredLightItems;
        }

        @Nullable
        public BlockDefinition block(int slot) {
            return slot >= 0 && slot < blocks.length ? blocks[slot] : null;
        }

        @Nullable
        public ItemDefinition item(int slot) {
            return slot >= 0 && slot < items.length ? items[slot] : null;
        }

        public Map<String, Integer> blockSlots() {
            return blockSlots;
        }

        public Map<String, Integer> itemSlots() {
            return itemSlots;
        }

        /** Описание настоящего блока (id из скрипта, зарегистрированный при запуске) или null. */
        @Nullable
        public BlockDefinition realBlock(String id) {
            return realBlocks.get(id);
        }

        @Nullable
        public ItemDefinition realItem(String id) {
            return realItems.get(id);
        }

        public Map<String, BlockDefinition> realBlocks() {
            return realBlocks;
        }

        public Map<String, ItemDefinition> realItems() {
            return realItems;
        }

        public Map<String, EntityDefinition> entities() {
            return entities;
        }

        public Map<String, TabDefinition> tabs() {
            return tabs;
        }

        public Map<String, SkinDefinition> skins() {
            return skins;
        }

        @Nullable
        public SkinDefinition skinById(String rawId) {
            if (rawId == null || rawId.isBlank()) return null;
            String key = rawId.strip().toLowerCase(java.util.Locale.ROOT);
            SkinDefinition direct = skins.get(key);
            if (direct != null) return direct;
            if (!key.contains(":")) {
                SkinDefinition sc = skins.get("scriptcraft:" + key);
                if (sc != null) return sc;
                String suffix = ":" + key;
                for (Map.Entry<String, SkinDefinition> e : skins.entrySet()) {
                    if (e.getKey().endsWith(suffix)) {
                        return e.getValue();
                    }
                }
            }
            return null;
        }

        @Nullable
        public TabDefinition tab(String id) {
            return tabs.get(id);
        }

        @Nullable
        public EntityDefinition entityById(String rawId) {
            if (rawId == null || rawId.isEmpty()) return null;
            String key = rawId.toLowerCase(java.util.Locale.ROOT);
            EntityDefinition direct = entities.get(key);
            if (direct != null) return direct;
            String suffix = ":" + (key.contains(":") ? key.substring(key.indexOf(':') + 1) : key);
            for (Map.Entry<String, EntityDefinition> e : entities.entrySet()) {
                if (e.getKey().endsWith(suffix)) {
                    return e.getValue();
                }
            }
            return null;
        }

        /** Описание блока по id из скрипта — настоящего или во временном слоте. */
        @Nullable
        public BlockDefinition blockById(String id) {
            BlockDefinition d = realBlocks.get(id);
            if (d != null) {
                return d;
            }
            Integer slot = blockSlots.get(id);
            return slot == null ? null : blocks[slot];
        }

        /** Описание предмета по id из скрипта — настоящего или во временном слоте. */
        @Nullable
        public ItemDefinition itemById(String id) {
            ItemDefinition d = realItems.get(id);
            if (d != null) {
                return d;
            }
            Integer slot = itemSlots.get(id);
            return slot == null ? null : items[slot];
        }

        /** Все id из скриптов: сначала настоящие, потом временные (в слотах). */
        public List<String> allIds() {
            List<String> all = new ArrayList<>(realBlocks.keySet());
            all.addAll(realItems.keySet());
            all.addAll(blockSlots.keySet());
            all.addAll(itemSlots.keySet());
            return all;
        }

        public boolean isEmpty() {
            return blockSlots.isEmpty() && itemSlots.isEmpty() && realBlocks.isEmpty() && realItems.isEmpty();
        }

        /** Предмет по полному id из скрипта: настоящий (example:ruby_block) или предмет слота, иначе null. */
        @Nullable
        public Item resolveItem(String fullId) {
            if (realBlocks.containsKey(fullId)) {
                Item real = ScriptRegistries.realBlockItem(fullId);
                if (real != null) {
                    return real;
                }
            }
            if (realItems.containsKey(fullId)) {
                Item real = ScriptRegistries.realItem(fullId);
                if (real != null) {
                    return real;
                }
            }
            Integer slot = blockSlots.get(fullId);
            if (slot != null) {
                return ScriptRegistries.blockItem(slot);
            }
            slot = itemSlots.get(fullId);
            return slot != null ? ScriptRegistries.item(slot) : null;
        }

        /** Предмет по короткому пути ("ruby" -> первый привязанный *:ruby) или null. */
        @Nullable
        public Item resolveByPath(String path) {
            String suffix = ":" + path;
            for (String id : allIds()) {
                if (id.endsWith(suffix)) {
                    return resolveItem(id);
                }
            }
            return null;
        }

        /** Блок по полному или короткому id из скрипта (настоящий, из слота пула или ванильный/модовый). */
        @Nullable
        public net.minecraft.world.level.block.Block resolveBlock(String inputId) {
            if (inputId == null || inputId.isEmpty()) return null;
            String rawId = inputId.strip().toLowerCase(java.util.Locale.ROOT);
            if (rawId.contains(":")) {
                if (realBlocks.containsKey(rawId)) {
                    var real = ScriptRegistries.realBlock(rawId);
                    if (real != null) return real;
                }
                Integer slot = blockSlots.get(rawId);
                if (slot != null) {
                    return ScriptRegistries.block(slot);
                }
                var rl = net.minecraft.resources.ResourceLocation.tryParse(rawId);
                if (rl != null && net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(rl)) {
                    return net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(rl);
                }
                return null;
            }
            var vanilla = net.minecraft.resources.ResourceLocation.tryParse("minecraft:" + rawId);
            if (vanilla != null && net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(vanilla)) {
                return net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(vanilla);
            }
            var own = net.minecraft.resources.ResourceLocation.tryParse(com.scriptcraft.ScriptCraft.MODID + ":" + rawId);
            if (own != null && net.minecraftforge.registries.ForgeRegistries.BLOCKS.containsKey(own)) {
                return net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(own);
            }
            String suffix = ":" + rawId;
            for (String id : realBlocks.keySet()) {
                if (id.endsWith(suffix)) {
                    var real = ScriptRegistries.realBlock(id);
                    if (real != null) return real;
                }
            }
            for (Map.Entry<String, Integer> e : blockSlots.entrySet()) {
                if (e.getKey().endsWith(suffix)) {
                    return ScriptRegistries.block(e.getValue());
                }
            }
            return null;
        }

        /** Логический id блока для скриптов: возвращает id из define ("example:ruby_block") даже для слота пула. */
        public static String logicalBlockId(net.minecraft.world.level.block.Block block) {
            if (block instanceof ScriptBlock sb) {
                BlockDefinition def = sb.definition();
                if (def != null) {
                    return def.id();
                }
            }
            var key = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(block);
            return key == null ? "minecraft:air" : key.toString();
        }

        /** Логический id предмета для скриптов: возвращает id из define ("example:ruby") даже для слота пула. */
        public static String logicalItemId(Item item) {
            if (item instanceof ScriptItem si) {
                ItemDefinition def = si.definition();
                if (def != null) {
                    return def.id();
                }
            }
            if (item instanceof ScriptBlockItem sbi) {
                BlockDefinition def = sbi.scriptBlock().definition();
                if (def != null) {
                    return def.id();
                }
            }
            var key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(item);
            return key == null ? "minecraft:air" : key.toString();
        }

        /**
         * Id в реестре для id из скрипта: сам id, если он настоящий; "scriptcraft:dyn_block_0", если во временном
         * слоте; null — неизвестен.
         */
        @Nullable
        public String registryId(String fullId) {
            if (realBlocks.containsKey(fullId) || realItems.containsKey(fullId)) {
                return fullId;
            }
            return poolIds.get(fullId);
        }

        /** Технический id слота для id из скрипта ("scriptcraft:dyn_block_0") или null (в т.ч. для настоящих id). */
        @Nullable
        public String poolId(String fullId) {
            return poolIds.get(fullId);
        }

        /** Все пары "id из скрипта -> технический id" ТОЛЬКО для временных слотов (для перезаписи команд). */
        public Map<String, String> poolIds() {
            return poolIds;
        }

        /** Совпадает ли раскладка id по слотам (от неё зависят модели на клиенте; свойства — нет). */
        public boolean sameLayout(Snapshot other) {
            return blockSlots.equals(other.blockSlots) && itemSlots.equals(other.itemSlots);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Snapshot s && Arrays.equals(blocks, s.blocks) && Arrays.equals(items, s.items)
                    && realBlocks.equals(s.realBlocks) && realItems.equals(s.realItems)
                    && entities.equals(s.entities) && tabs.equals(s.tabs) && skins.equals(s.skins);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * Arrays.hashCode(blocks) + Arrays.hashCode(items))
                    + realBlocks.hashCode() * 7 + realItems.hashCode() * 3 + entities.hashCode()
                    + tabs.hashCode() * 13 + skins.hashCode() * 17;
        }

        // ------------------------------------------------------------------ сеть

        public void encode(FriendlyByteBuf buf) {
            FriendlyByteBuf raw = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try {
                encodeRaw(raw);
                byte[] plain = new byte[raw.readableBytes()];
                raw.readBytes(plain);
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                try (java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(baos)) {
                    gz.write(plain);
                }
                buf.writeByteArray(baos.toByteArray());
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Failed to compress Bindings.Snapshot", e);
            } finally {
                raw.release();
            }
        }

        private void encodeRaw(FriendlyByteBuf buf) {
            buf.writeVarInt(blockSlots.size());
            for (int slot : blockSlots.values()) {
                buf.writeVarInt(slot);
                writeBlock(buf, blocks[slot]);
            }
            buf.writeVarInt(itemSlots.size());
            for (int slot : itemSlots.values()) {
                buf.writeVarInt(slot);
                writeItem(buf, items[slot]);
            }
            buf.writeVarInt(realBlocks.size());
            realBlocks.values().forEach(d -> writeBlock(buf, d));
            buf.writeVarInt(realItems.size());
            realItems.values().forEach(d -> writeItem(buf, d));
            buf.writeVarInt(entities.size());
            entities.values().forEach(d -> writeEntity(buf, d));
            buf.writeVarInt(tabs.size());
            tabs.values().forEach(t -> writeTab(buf, t));
            buf.writeVarInt(skins.size());
            skins.values().forEach(sk -> writeSkin(buf, sk));
        }

        public static Snapshot decode(FriendlyByteBuf outerBuf) {
            byte[] compressed = outerBuf.readByteArray(MAX_SNAPSHOT_COMPRESSED_BYTES);
            byte[] plain;
            try (java.util.zip.GZIPInputStream gz = new java.util.zip.GZIPInputStream(
                    new java.io.ByteArrayInputStream(compressed))) {
                plain = gz.readAllBytes();
            } catch (java.io.IOException e) {
                throw new IllegalArgumentException("Failed to decompress Bindings.Snapshot", e);
            }
            FriendlyByteBuf buf = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(plain));
            try {
                return decodeRaw(buf);
            } finally {
                buf.release();
            }
        }

        private static Snapshot decodeRaw(FriendlyByteBuf buf) {
            Map<Integer, BlockDefinition> b = new LinkedHashMap<>();
            int n = checkCount(buf.readVarInt(), ScriptRegistries.BLOCK_SLOTS);
            for (int k = 0; k < n; k++) {
                int slot = buf.readVarInt();
                b.put(slot, readBlock(buf));
            }
            Map<Integer, ItemDefinition> i = new LinkedHashMap<>();
            n = checkCount(buf.readVarInt(), ScriptRegistries.ITEM_SLOTS);
            for (int k = 0; k < n; k++) {
                int slot = buf.readVarInt();
                i.put(slot, readItem(buf));
            }
            Map<String, BlockDefinition> rb = new LinkedHashMap<>();
            n = checkCount(buf.readVarInt(), MAX_REAL);
            for (int k = 0; k < n; k++) {
                BlockDefinition d = readBlock(buf);
                rb.put(d.id(), d);
            }
            Map<String, ItemDefinition> ri = new LinkedHashMap<>();
            n = checkCount(buf.readVarInt(), MAX_REAL);
            for (int k = 0; k < n; k++) {
                ItemDefinition d = readItem(buf);
                ri.put(d.id(), d);
            }
            Map<String, EntityDefinition> ents = new LinkedHashMap<>();
            n = checkCount(buf.readVarInt(), MAX_REAL);
            for (int k = 0; k < n; k++) {
                EntityDefinition ed = readEntity(buf);
                ents.put(ed.id(), ed);
            }
            Map<String, TabDefinition> tabMap = new LinkedHashMap<>();
            n = checkCount(buf.readVarInt(), MAX_REAL);
            for (int k = 0; k < n; k++) {
                TabDefinition td = readTab(buf);
                tabMap.put(td.id(), td);
            }
            Map<String, SkinDefinition> skinMap = new LinkedHashMap<>();
            if (buf.isReadable()) {
                n = checkCount(buf.readVarInt(), MAX_REAL);
                for (int k = 0; k < n; k++) {
                    SkinDefinition sd = readSkin(buf);
                    skinMap.put(sd.id(), sd);
                }
            }
            return new Snapshot(b, i, rb, ri, ents, tabMap, skinMap);
        }

        private static void writeSkin(FriendlyByteBuf buf, SkinDefinition s) {
            buf.writeUtf(s.id());
            writeName(buf, s.displayName());
            buf.writeUtf(s.source());
            buf.writeUtf(s.model());
            buf.writeBoolean(s.translucent());
            buf.writeUtf(s.glow());
            buf.writeUtf(s.cape());
            buf.writeVarInt(s.layers().size());
            for (String l : s.layers()) {
                buf.writeUtf(l);
            }
            buf.writeVarInt(s.fps());
        }

        private static SkinDefinition readSkin(FriendlyByteBuf buf) {
            String id = buf.readUtf(MAX_TEXT);
            String name = readName(buf);
            String source = buf.readUtf(MAX_TEXT);
            String model = buf.readUtf(32);
            boolean translucent = buf.readBoolean();
            String glow = buf.readUtf(MAX_TEXT);
            String cape = buf.readUtf(MAX_TEXT);
            int lc = checkCount(buf.readVarInt(), 16);
            List<String> layers = new ArrayList<>(lc);
            for (int i = 0; i < lc; i++) {
                layers.add(buf.readUtf(MAX_TEXT));
            }
            int fps = buf.readVarInt();
            return new SkinDefinition(id, name, source, model, translucent, glow, cape, layers, fps);
        }

        private static void writeTab(FriendlyByteBuf buf, TabDefinition t) {
            buf.writeUtf(t.id());
            writeName(buf, t.displayName());
            writeName(buf, t.iconItem());
            buf.writeBoolean(t.searchBar());
        }

        private static TabDefinition readTab(FriendlyByteBuf buf) {
            return new TabDefinition(buf.readUtf(MAX_TEXT), readName(buf), readName(buf), buf.readBoolean());
        }

        private static void writeBlock(FriendlyByteBuf buf, BlockDefinition d) {
            buf.writeUtf(d.id());
            writeName(buf, d.displayName());
            buf.writeFloat(d.hardness());
            buf.writeFloat(d.resistance());
            buf.writeUtf(d.sound());
            buf.writeVarInt(d.lightLevel());
            buf.writeBoolean(d.requiresTool());
            buf.writeUtf(d.facing());
            buf.writeUtf(d.render());
            buf.writeByte(d.full() == null ? 0 : d.full() ? 2 : 1);
            buf.writeFloat(d.friction());
            buf.writeFloat(d.speed());
            buf.writeFloat(d.jump());
            buf.writeBoolean(d.gravity());
            buf.writeBoolean(d.collision());
            buf.writeVarInt(d.burn());
            buf.writeVarInt(d.spread());
            writeName(buf, d.geoModel());
            writeName(buf, d.geoTexture());
            writeName(buf, d.geoAnimation());
            writeName(buf, d.idleAnimation());
            buf.writeFloat(d.geoScale());
            writeName(buf, d.lore());
            buf.writeBoolean(d.glow());
            buf.writeUtf(d.shape());
            buf.writeVarInt(d.redstonePower());
            buf.writeBoolean(d.dynamic());
            buf.writeUtf(d.dynamicClick());
            writeName(buf, d.hitbox());
            writeName(buf, d.baseTexture());
            writeName(buf, d.creativeTab());
            buf.writeBoolean(d.roll());
            buf.writeInt(d.lightColor());
            buf.writeFloat(d.lightRadius());
            buf.writeFloat(d.lightIntensity());
            buf.writeBoolean(d.hitboxOnAnimate());
            buf.writeVarInt(d.lightBlock());
            buf.writeBoolean(d.dynamicFaces());
            buf.writeBoolean(d.dynamicReplace());
            buf.writeBoolean(d.dynamicSplit());
        }

        private static BlockDefinition readBlock(FriendlyByteBuf buf) {
            String id = buf.readUtf(MAX_TEXT);
            String name = readName(buf);
            float hardness = buf.readFloat();
            float resistance = buf.readFloat();
            String sound = buf.readUtf(MAX_TEXT);
            int light = buf.readVarInt();
            boolean requiresTool = buf.readBoolean();
            String facing = BlockDefinition.parseFacing(buf.readUtf(MAX_TEXT));
            String render = BlockDefinition.parseRender(buf.readUtf(MAX_TEXT));
            int fullByte = buf.readByte();
            Boolean full = fullByte == 2 ? Boolean.TRUE : fullByte == 1 ? Boolean.FALSE : null;
            float friction = buf.readFloat();
            float speed = buf.readFloat();
            float jump = buf.readFloat();
            boolean gravity = buf.readBoolean();
            boolean collision = buf.readBoolean();
            int burn = buf.readVarInt();
            int spread = buf.readVarInt();
            String geoModel = readName(buf);
            String geoTex = readName(buf);
            String geoAnim = readName(buf);
            String idleAnim = readName(buf);
            float geoScale = buf.readFloat();
            String lore = readName(buf);
            boolean glow = buf.readBoolean();
            String shape = BlockDefinition.parseShape(buf.readUtf(MAX_TEXT));
            int redstonePower = buf.readVarInt();
            boolean dynamic = buf.readBoolean();
            String dynamicClick = BlockDefinition.parseDynamicClick(buf.readUtf(MAX_TEXT));
            String hitbox = readName(buf);
            String baseTexture = readName(buf);
            String creativeTab = readName(buf);
            boolean roll = buf.readBoolean();
            int lightColor = buf.readInt();
            float lightRadius = buf.readFloat();
            float lightIntensity = buf.readFloat();
            boolean hitboxOnAnimate = buf.readBoolean();
            int lightBlock = buf.readableBytes() > 0 ? buf.readVarInt() : -1;
            boolean dynamicFaces = buf.readableBytes() <= 0 || buf.readBoolean();
            boolean dynamicReplace = buf.readableBytes() > 0 && buf.readBoolean();
            boolean dynamicSplit = buf.readableBytes() <= 0 || buf.readBoolean();
            return new BlockDefinition(id, name, hardness, resistance, sound, light, requiresTool,
                    facing == null ? BlockDefinition.FACING_NONE : facing,
                    render == null ? BlockDefinition.RENDER_SOLID : render, full,
                    friction, speed, jump, gravity, collision, burn, spread,
                    geoModel, geoTex, geoAnim, idleAnim, geoScale,
                    lore, glow,
                    shape == null ? BlockDefinition.SHAPE_CUBE : shape,
                    redstonePower, dynamic, dynamicClick, hitbox, baseTexture, creativeTab, roll,
                    0, null, lightColor, lightRadius, lightIntensity, hitboxOnAnimate, lightBlock,
                    dynamicFaces, dynamicReplace, dynamicSplit);
        }

        private static void writeItem(FriendlyByteBuf buf, ItemDefinition d) {
            buf.writeUtf(d.id());
            writeName(buf, d.displayName());
            buf.writeVarInt(d.stackSize());
            buf.writeBoolean(d.fireResistant());
            buf.writeUtf(d.rarity());
            buf.writeUtf(d.type());
            buf.writeVarInt(d.nutrition());
            buf.writeFloat(d.saturation());
            buf.writeBoolean(d.alwaysEat());
            buf.writeUtf(d.tier());
            buf.writeVarInt(d.durability());
            buf.writeVarInt(d.defense());
            buf.writeFloat(d.toughness());
            writeName(buf, d.geoModel());
            writeName(buf, d.geoTexture());
            writeName(buf, d.geoAnimation());
            writeName(buf, d.idleAnimation());
            buf.writeFloat(d.geoScale());
            writeName(buf, d.lore());
            buf.writeBoolean(d.glow());
            buf.writeFloat(d.customDamage());
            buf.writeVarInt(d.useDuration());
            writeName(buf, d.returnItem());
            buf.writeVarInt(d.cooldownTicks());
            buf.writeFloat(d.healAmount());
            writeName(buf, d.consumeEffects());
            buf.writeUtf(d.useAnim() == null ? "" : d.useAnim());
            buf.writeBoolean(d.hold());
            writeName(buf, d.holdGeoAnim());
            buf.writeUtf(d.holdGeoView() == null ? ItemDefinition.VIEW_ALL : d.holdGeoView());
            writeName(buf, d.holdPlayerAnim());
            buf.writeUtf(d.holdPlayerView() == null ? ItemDefinition.VIEW_THIRD_PERSON : d.holdPlayerView());
            writeName(buf, d.releaseGeoAnim());
            writeName(buf, d.releasePlayerAnim());
            writeName(buf, d.spawnEntity());
            buf.writeInt(d.eggPrimaryColor());
            buf.writeInt(d.eggSecondaryColor());
            writeName(buf, d.creativeTab());
            buf.writeInt(d.lightColor());
            buf.writeFloat(d.lightRadius());
            buf.writeFloat(d.lightIntensity());
        }

        private static ItemDefinition readItem(FriendlyByteBuf buf) {
            String id = buf.readUtf(MAX_TEXT);
            String name = readName(buf);
            int stack = buf.readVarInt();
            boolean fire = buf.readBoolean();
            String rarity = buf.readUtf(MAX_TEXT);
            return new ItemDefinition(id, name, stack, fire, rarity, buf.readUtf(MAX_TEXT), buf.readVarInt(),
                    buf.readFloat(), buf.readBoolean(), buf.readUtf(MAX_TEXT), buf.readVarInt(),
                    buf.readVarInt(), buf.readFloat(),
                    readName(buf), readName(buf), readName(buf), readName(buf), buf.readFloat(),
                    readName(buf), buf.readBoolean(), buf.readFloat(),
                    buf.readVarInt(), readName(buf), buf.readVarInt(),
                    buf.readFloat(), readName(buf),
                    buf.readUtf(MAX_TEXT), buf.readBoolean(),
                    readName(buf), buf.readUtf(MAX_TEXT),
                    readName(buf), buf.readUtf(MAX_TEXT),
                    readName(buf), readName(buf),
                    readName(buf), buf.readInt(), buf.readInt(),
                    readName(buf), buf.readInt(), buf.readFloat(), buf.readFloat());
        }

        private static void writeEntity(FriendlyByteBuf buf, EntityDefinition d) {
            buf.writeUtf(d.id());
            writeName(buf, d.displayName());
            buf.writeUtf(d.ai());
            writeName(buf, d.model());
            writeName(buf, d.texture());
            writeName(buf, d.animation());
            buf.writeUtf(d.idleAnimation() == null ? "idle" : d.idleAnimation());
            buf.writeUtf(d.walkAnimation() == null ? "walk" : d.walkAnimation());
            buf.writeUtf(d.attackAnimation() == null ? "attack" : d.attackAnimation());
            buf.writeUtf(d.deathAnimation() == null ? "death" : d.deathAnimation());
            writeName(buf, d.spawnAnimation());
            buf.writeFloat(d.health());
            buf.writeFloat(d.speed());
            buf.writeFloat(d.damage());
            buf.writeFloat(d.attackRange());
            buf.writeFloat(d.followRange());
            buf.writeFloat(d.width());
            buf.writeFloat(d.height());
            buf.writeFloat(d.scale());
            buf.writeBoolean(d.glow());
            buf.writeBoolean(d.nametag());
            buf.writeBoolean(d.pushable());
            buf.writeBoolean(d.invulnerable());
            buf.writeBoolean(d.gravity());
            Map<String, String> pb = d.particleBones() == null ? Map.of() : d.particleBones();
            buf.writeVarInt(pb.size());
            pb.forEach((bone, part) -> {
                buf.writeUtf(bone);
                buf.writeUtf(part);
            });
            buf.writeFloat(d.mountY());
            buf.writeUtf(EntityDefinition.encodeSeats(d.seats()));
            buf.writeUtf(d.vehicleType() == null ? EntityDefinition.VEHICLE_CAR : d.vehicleType());
            buf.writeFloat(d.maxSpeed());
            buf.writeFloat(d.reverseSpeed());
            buf.writeFloat(d.acceleration());
            buf.writeFloat(d.braking());
            buf.writeFloat(d.turnSpeed());
            buf.writeFloat(d.stepHeight());
            buf.writeBoolean(d.waterFloat());
        }

        private static EntityDefinition readEntity(FriendlyByteBuf buf) {
            String id = buf.readUtf(MAX_TEXT);
            String name = readName(buf);
            String ai = buf.readUtf(MAX_TEXT);
            String model = readName(buf);
            String tex = readName(buf);
            String anim = readName(buf);
            String idle = buf.readUtf(MAX_TEXT);
            String walk = buf.readUtf(MAX_TEXT);
            String attack = buf.readUtf(MAX_TEXT);
            String death = buf.readUtf(MAX_TEXT);
            String spawn = readName(buf);
            float health = buf.readFloat();
            float speed = buf.readFloat();
            float damage = buf.readFloat();
            float attackRange = buf.readFloat();
            float followRange = buf.readFloat();
            float width = buf.readFloat();
            float height = buf.readFloat();
            float scale = buf.readFloat();
            boolean glow = buf.readBoolean();
            boolean nametag = buf.readBoolean();
            boolean pushable = buf.readBoolean();
            boolean invuln = buf.readBoolean();
            boolean gravity = buf.readBoolean();
            int pbCount = checkCount(buf.readVarInt(), 64);
            Map<String, String> pb = new LinkedHashMap<>();
            for (int k = 0; k < pbCount; k++) {
                pb.put(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT));
            }
            float mountY = buf.readFloat();
            List<EntityDefinition.SeatDef> seats = EntityDefinition.decodeSeats(buf.readUtf(MAX_TEXT));
            String vehType = EntityDefinition.normalizeVehicleType(buf.readUtf(MAX_TEXT));
            float maxSpeed = buf.readFloat();
            float revSpeed = buf.readFloat();
            float accel = buf.readFloat();
            float braking = buf.readFloat();
            float turnSpeed = buf.readFloat();
            float stepHeight = buf.readFloat();
            boolean waterFloat = buf.readBoolean();
            return new EntityDefinition(id, name, ai, model, tex, anim, idle, walk, attack, death, spawn,
                    health, speed, damage, attackRange, followRange, width, height, scale,
                    glow, nametag, pushable, invuln, gravity, pb, mountY, seats, vehType,
                    maxSpeed, revSpeed, accel, braking, turnSpeed, stepHeight, waterFloat);
        }

        private static int checkCount(int n, int max) {
            if (n < 0 || n > max) {
                throw new IllegalArgumentException("Неверное число привязок: " + n);
            }
            return n;
        }

        private static void writeName(FriendlyByteBuf buf, @Nullable String name) {
            buf.writeBoolean(name != null);
            if (name != null) {
                buf.writeUtf(name);
            }
        }

        @Nullable
        private static String readName(FriendlyByteBuf buf) {
            return buf.readBoolean() ? buf.readUtf(MAX_TEXT) : null;
        }
    }
}
