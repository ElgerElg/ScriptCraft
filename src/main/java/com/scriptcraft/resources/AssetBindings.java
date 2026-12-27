package com.scriptcraft.resources;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptRegistries;
import com.scriptcraft.script.parser.BlockDefinition;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Клиент: какие модели подставлять слотам пула (слот -> id из скрипта) и генерация этих JSON "на лету"
 * для скрытого ресурспака (см. {@link GeneratedAssetsPack}).
 *
 * Таблица сохраняется в scriptcraft/cache/bindings.json и читается при запуске игры: при повторном входе
 * на тот же сервер модели уже правильные — перезагрузка ресурсов не нужна.
 *
 * Что генерируется (assets/scriptcraft/...):
 * - blockstates/dyn_block_N.json — модель блока из ресурсов скрипта (assets/ns/blockstates/path.json
 *   из кэша, первый вариант; иначе модель ns:block/path; нет и её — куб с текстурой ns:block/path);
 * - models/item/dyn_block_N.json — модель ns:item/path, если есть, иначе модель блока;
 * - models/item/dyn_item_N.json — модель ns:item/path, иначе плоская иконка с текстурой ns:item/path;
 * - свободные слоты — "пустая" модель (чёрно-фиолетовый куб / иконка барьера).
 *
 * Поворот (define block ... facing: horizontal|all): blockstate слота получает варианты facing=north..down
 * с поворотом выбранной модели (x/y), как у печи и раздатчика. Вид поворота каждого id тоже хранится в файле.
 * Свой blockstate автора без ключей facing= поворачивается так же. Если ключи facing= уже написаны — файл не трогаем.
 *
 * Прозрачность (render: cutout | translucent) пишется в модель как render_type. У сгенерированного куба — сразу,
 * у модели автора — дописывается, если своего render_type в файле нет.
 *
 * Настоящие id (example:ruby_block, зарегистрированы при запуске): если в ресурсах скрипта нет своего
 * blockstate / модели блока / модели предмета, они генерируются в namespace самого id по тем же правилам.
 */
public final class AssetBindings {
    private static final String UNBOUND_BLOCK_MODEL = ScriptCraft.MODID + ":block/dyn_unbound";

    /** слот -> "ns:path". Заменяются целиком. */
    private static volatile Map<Integer, String> blocks = Map.of();
    private static volatile Map<Integer, String> items = Map.of();
    /** id блока -> вид поворота (none | horizontal | all). */
    private static volatile Map<String, String> facings = Map.of();
    /** id блока -> слой текстуры (solid | cutout | translucent). */
    private static volatile Map<String, String> renders = Map.of();
    /** id 3D Geo-блоков и 3D Geo-предметов: получают parent builtin/entity для кастомного 3D-рендера. */
    private static volatile Set<String> geoBlocks = Set.of();
    private static volatile Set<String> geoItems = Set.of();
    /** Кастомные пути 2D-текстур предметов (если в define item указан texture: "..." отличный от ns:item/path). */
    private static volatile Map<String, String> customItemTextures = Map.of();
    /** Кастомные не-Geo JSON-модели предметов и блоков (model: "ns:item/..." или "ns:block/..."). */
    private static volatile Map<String, String> customItemModels = Map.of();
    private static volatile Map<String, String> customBlockModels = Map.of();
    /** v1.2.0: формы блоков (slab, stairs, vertical_slab, pane, slope), базовые текстуры и яйца призыва. */
    private static volatile Map<String, String> shapes = Map.of();
    private static volatile Map<String, String> baseTextures = Map.of();
    private static volatile Set<String> spawnEggItems = Set.of();
    private static volatile Set<String> realIdSignature = Set.of();
    private static boolean loaded = false;

    private AssetBindings() {
    }

    private static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            blocks = read(root.getAsJsonObject("blocks"), ScriptRegistries.BLOCK_SLOTS);
            items = read(root.getAsJsonObject("items"), ScriptRegistries.ITEM_SLOTS);
            JsonObject f = root.getAsJsonObject("facing");
            if (f != null) {
                Map<String, String> map = new HashMap<>();
                for (Map.Entry<String, JsonElement> e : f.entrySet()) {
                    String kind = BlockDefinition.parseFacing(e.getValue().getAsString());
                    if (isId(e.getKey()) && kind != null) {
                        map.put(e.getKey(), kind);
                    }
                }
                facings = Map.copyOf(map);
            }
            renders = readRenders(root.getAsJsonObject("render"));
            geoBlocks = readIdSet(root.getAsJsonArray("geo_blocks"));
            geoItems = readIdSet(root.getAsJsonArray("geo_items"));
            customItemTextures = readStringMap(root.getAsJsonObject("item_textures"));
            customItemModels = readStringMap(root.getAsJsonObject("item_models"));
            customBlockModels = readStringMap(root.getAsJsonObject("block_models"));
            shapes = readStringMap(root.getAsJsonObject("shapes"));
            baseTextures = readStringMap(root.getAsJsonObject("base_textures"));
            spawnEggItems = readIdSet(root.getAsJsonArray("spawn_eggs"));
        } catch (IOException | RuntimeException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать {}: {}", file, e.getMessage());
        }
    }

    private static Map<Integer, String> read(@Nullable JsonObject obj, int size) {
        Map<Integer, String> map = new HashMap<>();
        if (obj != null) {
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                try {
                    int slot = Integer.parseInt(e.getKey());
                    if (slot >= 0 && slot < size && isId(e.getValue().getAsString())) {
                        map.put(slot, e.getValue().getAsString());
                    }
                } catch (RuntimeException ignored) {
                    // мусорная запись — пропускаем
                }
            }
        }
        return Map.copyOf(map);
    }

    private static Map<String, String> readStringMap(@Nullable JsonObject obj) {
        if (obj == null) return Map.of();
        Map<String, String> map = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            if (isId(e.getKey()) && e.getValue().isJsonPrimitive()) {
                map.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return Map.copyOf(map);
    }

    private static Set<String> readIdSet(@Nullable com.google.gson.JsonArray arr) {
        if (arr == null) return Set.of();
        Set<String> set = new HashSet<>();
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive() && isId(el.getAsString())) {
                set.add(el.getAsString());
            }
        }
        return Set.copyOf(set);
    }

    private static Map<String, String> readRenders(@Nullable JsonObject obj) {
        Map<String, String> map = new HashMap<>();
        if (obj != null) {
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                String kind = BlockDefinition.parseRender(e.getValue().getAsString());
                if (isId(e.getKey()) && kind != null) {
                    map.put(e.getKey(), kind);
                }
            }
        }
        return Map.copyOf(map);
    }

    private static boolean isId(String id) {
        return id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    private static Path file() {
        return ModPaths.cacheRoot().resolve("bindings.json");
    }

    /**
     * Новая таблица с сервера. Возвращает true, если раскладка моделей изменилась (нужна одна перезагрузка
     * ресурсов, чтобы модели "запеклись"); тогда же таблица сохраняется на диск.
     */
    public static synchronized boolean update(Bindings.Snapshot snapshot) {
        ensureLoaded();
        Map<Integer, String> b = new HashMap<>();
        snapshot.blockSlots().forEach((id, slot) -> b.put(slot, id));
        Map<Integer, String> i = new HashMap<>();
        snapshot.itemSlots().forEach((id, slot) -> i.put(slot, id));
        Map<String, String> f = new HashMap<>();
        snapshot.realBlocks().forEach((id, def) -> f.put(id, def.facing()));
        snapshot.blockSlots().keySet().forEach(id -> {
            BlockDefinition def = snapshot.blockById(id);
            if (def != null) {
                f.put(id, def.facing());
            }
        });
        Map<String, String> r = new HashMap<>();
        snapshot.realBlocks().forEach((id, def) -> r.put(id, def.render()));
        snapshot.blockSlots().keySet().forEach(id -> {
            BlockDefinition def = snapshot.blockById(id);
            if (def != null) {
                r.put(id, def.render());
            }
        });
        // Таблица строится строго из актуального снапшота текущего сервера (без устаревших записей с других серверов).
        Map<String, String> mergedFacings = f;
        Map<String, String> mergedRenders = r;

        Set<String> gb = new HashSet<>();
        Map<String, String> cbm = new HashMap<>();
        Map<String, String> sh = new HashMap<>();
        Map<String, String> btex = new HashMap<>();
        snapshot.realBlocks().forEach((id, def) -> {
            if (def.isGeo()) gb.add(id);
            else if (!def.customModel().isEmpty()) cbm.put(id, def.customModel());
            sh.put(id, def.shape());
            btex.put(id, def.effectiveBaseTexture());
        });
        snapshot.blockSlots().keySet().forEach(id -> {
            BlockDefinition def = snapshot.blockById(id);
            if (def != null) {
                if (def.isGeo()) gb.add(id);
                else if (!def.customModel().isEmpty()) cbm.put(id, def.customModel());
                sh.put(id, def.shape());
                btex.put(id, def.effectiveBaseTexture());
            }
        });
        Set<String> gi = new HashSet<>();
        Set<String> eggs = new HashSet<>();
        Map<String, String> cit = new HashMap<>();
        Map<String, String> cim = new HashMap<>();
        snapshot.realItems().forEach((id, def) -> {
            if (def.spawnEgg()) eggs.add(id);
            if (def.isGeo()) {
                gi.add(id);
            } else {
                if (!def.customModel().isEmpty()) cim.put(id, def.customModel());
                if (def.geoTexture() != null && !def.geoTexture().isBlank()) {
                    cit.put(id, textureRef(ns(id), def.geoTexture()));
                }
            }
        });
        snapshot.itemSlots().keySet().forEach(id -> {
            var def = snapshot.itemById(id);
            if (def != null) {
                if (def.spawnEgg()) eggs.add(id);
                if (def.isGeo()) {
                    gi.add(id);
                } else {
                    if (!def.customModel().isEmpty()) cim.put(id, def.customModel());
                    if (def.geoTexture() != null && !def.geoTexture().isBlank()) {
                        cit.put(id, textureRef(ns(id), def.geoTexture()));
                    }
                }
            }
        });

        Set<String> newRealSig = new HashSet<>(snapshot.realBlocks().keySet());
        newRealSig.addAll(snapshot.realItems().keySet());

        if (b.equals(blocks) && i.equals(items) && mergedFacings.equals(facings) && mergedRenders.equals(renders)
                && gb.equals(geoBlocks) && gi.equals(geoItems) && cit.equals(customItemTextures)
                && cim.equals(customItemModels) && cbm.equals(customBlockModels)
                && sh.equals(shapes) && btex.equals(baseTextures) && eggs.equals(spawnEggItems)
                && newRealSig.equals(realIdSignature)) {
            return false;
        }
        realIdSignature = Set.copyOf(newRealSig);
        blocks = Map.copyOf(b);
        items = Map.copyOf(i);
        facings = Map.copyOf(mergedFacings);
        renders = Map.copyOf(mergedRenders);
        geoBlocks = Set.copyOf(gb);
        geoItems = Set.copyOf(gi);
        customItemTextures = Map.copyOf(cit);
        customItemModels = Map.copyOf(cim);
        customBlockModels = Map.copyOf(cbm);
        shapes = Map.copyOf(sh);
        baseTextures = Map.copyOf(btex);
        spawnEggItems = Set.copyOf(eggs);
        JsonObject root = new JsonObject();
        JsonObject jb = new JsonObject();
        b.forEach((slot, id) -> jb.addProperty(Integer.toString(slot), id));
        JsonObject ji = new JsonObject();
        i.forEach((slot, id) -> ji.addProperty(Integer.toString(slot), id));
        root.add("blocks", jb);
        root.add("items", ji);
        JsonObject jf = new JsonObject();
        mergedFacings.forEach(jf::addProperty);
        root.add("facing", jf);
        JsonObject jr = new JsonObject();
        mergedRenders.forEach(jr::addProperty);
        root.add("render", jr);
        com.google.gson.JsonArray jgb = new com.google.gson.JsonArray();
        gb.forEach(jgb::add);
        root.add("geo_blocks", jgb);
        com.google.gson.JsonArray jgi = new com.google.gson.JsonArray();
        gi.forEach(jgi::add);
        root.add("geo_items", jgi);
        JsonObject jcit = new JsonObject();
        cit.forEach(jcit::addProperty);
        root.add("item_textures", jcit);
        JsonObject jcim = new JsonObject();
        cim.forEach(jcim::addProperty);
        root.add("item_models", jcim);
        JsonObject jcbm = new JsonObject();
        cbm.forEach(jcbm::addProperty);
        root.add("block_models", jcbm);
        JsonObject jsh = new JsonObject();
        sh.forEach(jsh::addProperty);
        root.add("shapes", jsh);
        JsonObject jbtex = new JsonObject();
        btex.forEach(jbtex::addProperty);
        root.add("base_textures", jbtex);
        com.google.gson.JsonArray jeggs = new com.google.gson.JsonArray();
        eggs.forEach(jeggs::add);
        root.add("spawn_eggs", jeggs);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), root.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось записать {}: {}", file(), e.getMessage());
        }
        return true;
    }

    // ------------------------------------------------------------------ генерация JSON

    /** Все пути (внутри assets/scriptcraft/), которые генерирует пак. */
    static List<String> generatedPaths() {
        List<String> paths = new ArrayList<>();
        paths.add("models/block/dyn_unbound.json");
        for (int s = 0; s < ScriptRegistries.BLOCK_SLOTS; s++) {
            paths.add("blockstates/" + ScriptRegistries.BLOCK_PREFIX + s + ".json");
            paths.add("models/block/" + ScriptRegistries.BLOCK_PREFIX + s + ".json");
            paths.add("models/block/" + ScriptRegistries.BLOCK_PREFIX + s + "_sc_top.json");
            paths.add("models/block/" + ScriptRegistries.BLOCK_PREFIX + s + "_sc_double.json");
            paths.add("models/block/" + ScriptRegistries.BLOCK_PREFIX + s + "_sc_inner.json");
            paths.add("models/block/" + ScriptRegistries.BLOCK_PREFIX + s + "_sc_outer.json");
            paths.add("models/item/" + ScriptRegistries.BLOCK_PREFIX + s + ".json");
        }
        for (int s = 0; s < ScriptRegistries.ITEM_SLOTS; s++) {
            paths.add("models/item/" + ScriptRegistries.ITEM_PREFIX + s + ".json");
        }
        return paths;
    }

    /** JSON для пути внутри assets/scriptcraft/ или null, если путь не наш. */
    @Nullable
    static byte[] generate(String path) {
        ensureLoaded();
        if (!path.endsWith(".json")) {
            return null;
        }
        String json;
        if (path.equals("models/block/dyn_unbound.json")) {
            json = "{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"minecraft:missingno\"}}";
        } else if (path.startsWith("blockstates/")) {
            int slot = slot(path, "blockstates/", ScriptRegistries.BLOCK_PREFIX, ScriptRegistries.BLOCK_SLOTS);
            if (slot < 0) {
                return null;
            }
            json = blockstate(slot);
        } else if (path.startsWith("models/block/")) {
            String suffix = "";
            String checkPath = path;
            for (String sfx : List.of("_sc_top", "_sc_double", "_sc_inner", "_sc_outer")) {
                if (path.endsWith(sfx + ".json")) {
                    suffix = sfx;
                    checkPath = path.substring(0, path.length() - (sfx + ".json").length()) + ".json";
                    break;
                }
            }
            int slot = slot(checkPath, "models/block/", ScriptRegistries.BLOCK_PREFIX, ScriptRegistries.BLOCK_SLOTS);
            if (slot < 0) {
                return null;
            }
            String id = blocks.get(slot);
            if (id != null && !suffix.isEmpty()) {
                String authorVariant = authorShapeVariantModel(id, suffix);
                if (authorVariant != null) {
                    return ("{\"parent\":\"" + authorVariant + "\"}").getBytes(StandardCharsets.UTF_8);
                }
            }
            if (id != null && suffix.isEmpty() && hasAsset(id, "models/block/")) {
                return ("{\"parent\":\"" + ns(id) + ":block/" + path(id) + "\"}").getBytes(StandardCharsets.UTF_8);
            }
            String texture = id == null ? "minecraft:missingno" : baseTextures.getOrDefault(id, ns(id) + ":block/" + path(id));
            String shape = id == null ? BlockDefinition.SHAPE_CUBE : shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE);
            json = shapedBlockModel(shape, suffix, texture, renderOf(id));
        } else if (path.startsWith("models/item/" + ScriptRegistries.BLOCK_PREFIX)) {
            int slot = slot(path, "models/item/", ScriptRegistries.BLOCK_PREFIX, ScriptRegistries.BLOCK_SLOTS);
            if (slot < 0) {
                return null;
            }
            String id = blocks.get(slot);
            String shape = id == null ? BlockDefinition.SHAPE_CUBE : shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE);
            if (id != null && geoBlocks.contains(id) && !hasAsset(id, "models/item/")) {
                json = "{\"parent\":\"builtin/entity\"}";
            } else if (id != null && BlockDefinition.SHAPE_PANE.equals(shape) && !hasAsset(id, "models/item/")) {
                String tex = baseTextures.getOrDefault(id, ns(id) + ":block/" + path(id));
                json = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"" + tex + "\"}}";
            } else {
                String parent = id == null ? UNBOUND_BLOCK_MODEL
                        : hasAsset(id, "models/item/") ? ns(id) + ":item/" + path(id) : blockModel(slot, id);
                json = "{\"parent\":\"" + parent + "\"}";
            }
        } else if (path.startsWith("models/item/" + ScriptRegistries.ITEM_PREFIX)) {
            int slot = slot(path, "models/item/", ScriptRegistries.ITEM_PREFIX, ScriptRegistries.ITEM_SLOTS);
            if (slot < 0) {
                return null;
            }
            String id = items.get(slot);
            if (id == null) {
                json = "{\"parent\":\"minecraft:item/barrier\"}";
            } else if (customItemModels.containsKey(id)) {
                json = "{\"parent\":\"" + customItemModels.get(id) + "\"}";
            } else if (hasAsset(id, "models/item/")) {
                json = "{\"parent\":\"" + ns(id) + ":item/" + path(id) + "\"}";
            } else if (geoItems.contains(id)) {
                json = "{\"parent\":\"builtin/entity\"}";
            } else if (spawnEggItems.contains(id)) {
                json = "{\"parent\":\"minecraft:item/template_spawn_egg\"}";
            } else {
                String itemTex = customItemTextures.getOrDefault(id, ns(id) + ":item/" + path(id));
                json = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"" + itemTex + "\"}}";
            }
        } else {
            return null;
        }
        return json.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Блок-слот: один вариант "" (подходит ко всем состояниям, в т.ч. к любому light), поворот facing=...,
     * либо мульти-состояния для slab / stairs / vertical_slab / pane / slope.
     */
    private static String blockstate(int slot) {
        String id = blocks.get(slot);
        if (id == null) {
            return variant("{\"model\":\"" + UNBOUND_BLOCK_MODEL + "\"}");
        }
        String shape = shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE);
        if (!BlockDefinition.SHAPE_CUBE.equals(shape) && !geoBlocks.contains(id)) {
            String baseModel = ScriptCraft.MODID + ":block/" + ScriptRegistries.BLOCK_PREFIX + slot;
            return shapedBlockstate(shape, baseModel);
        }
        Path file = assetFile(id, "blockstates/");
        if (Files.isRegularFile(file)) {
            try {
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonObject variants = root.getAsJsonObject("variants");
                if (variants != null && !variants.entrySet().isEmpty()) {
                    // Варианты автора (facing=east и т.п.) не переносим: берём "" (или facing=north, или первый)
                    // и поворачиваем сами — так работает любой blockstate.
                    JsonElement chosen = variants.has("") ? variants.get("")
                            : variants.has("facing=north") ? variants.get("facing=north")
                            : variants.entrySet().iterator().next().getValue();
                    return rotated(chosen, facings.getOrDefault(id, BlockDefinition.FACING_NONE));
                }
            } catch (IOException | RuntimeException e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать {}: {}", file, e.getMessage());
            }
        }
        return rotated(JsonParser.parseString("{\"model\":\"" + blockModel(slot, id) + "\"}"),
                facings.getOrDefault(id, BlockDefinition.FACING_NONE));
    }

    private static String variant(String value) {
        return "{\"variants\":{\"\":" + value + "}}";
    }

    /** Направление -> поворот модели {x, y}, как у ванильных печи/раздатчика (модель смотрит на север). */
    private static final String[][] FACING_ROTATIONS = {
            {"north", "0", "0"}, {"east", "0", "90"}, {"south", "0", "180"}, {"west", "0", "270"},
            {"up", "270", "0"}, {"down", "90", "0"}};

    /** blockstate из одного варианта: без поворота — "", иначе 6 вариантов facing=... (horizontal: up/down как north). */
    static String rotated(JsonElement model, String kind) {
        if (BlockDefinition.FACING_NONE.equals(kind)) {
            return variant(model.toString());
        }
        JsonObject variants = new JsonObject();
        for (String[] r : FACING_ROTATIONS) {
            boolean vertical = r[0].equals("up") || r[0].equals("down");
            int x = vertical && BlockDefinition.FACING_HORIZONTAL.equals(kind) ? 0 : Integer.parseInt(r[1]);
            int y = Integer.parseInt(r[2]);
            variants.add("facing=" + r[0], rotate(model, x, y));
        }
        JsonObject root = new JsonObject();
        root.add("variants", variants);
        return root.toString();
    }

    /** Добавляет x/y к варианту (объект или массив случайных вариантов), складывая с уже заданными. */
    private static JsonElement rotate(JsonElement model, int x, int y) {
        if (model.isJsonArray()) {
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            model.getAsJsonArray().forEach(e -> arr.add(rotate(e, x, y)));
            return arr;
        }
        JsonObject o = model.getAsJsonObject().deepCopy();
        int nx = (o.has("x") ? o.get("x").getAsInt() : 0) + x;
        int ny = (o.has("y") ? o.get("y").getAsInt() : 0) + y;
        o.remove("x");
        o.remove("y");
        if (nx % 360 != 0) {
            o.addProperty("x", ((nx % 360) + 360) % 360);
        }
        if (ny % 360 != 0) {
            o.addProperty("y", ((ny % 360) + 360) % 360);
        }
        return o;
    }

    // ------------------------------------------------------------------ настоящие id

    /** Есть ли активные привязки блоков/предметов/настоящих ID от текущего сервера. */
    public static boolean hasActiveBindings() {
        return !blocks.isEmpty() || !items.isEmpty() || !geoBlocks.isEmpty() || !geoItems.isEmpty()
                || !realNamespaces().isEmpty();
    }

    /** Namespace настоящих id клиента (для пака: ему нужно объявить их). */
    static Set<String> realNamespaces() {
        Set<String> out = new HashSet<>();
        ScriptRegistries.realBlockIds().forEach(id -> out.add(ns(id)));
        ScriptRegistries.realItemIds().forEach(id -> out.add(ns(id)));
        return out;
    }

    private static Path[] soundAssetBases() {
        boolean remote = false;
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            try {
                remote = com.scriptcraft.client.ClientResources.isRemoteMultiplayer();
            } catch (Throwable ignored) {
            }
        }
        return remote
                ? new Path[]{ModPaths.cacheAssets()}
                : new Path[]{ModPaths.cacheAssets(), ModPaths.resources().resolve("assets")};
    }

    /** Все namespace, у которых в кэше ресурсов есть папка sounds/ с кастомными .ogg звуками. */
    static Set<String> soundNamespaces() {
        Set<String> out = new HashSet<>();
        if (ClientResourceVault.isProtectedMode()) {
            for (String p : ClientResourceVault.listAllPaths()) {
                String low = p.toLowerCase(java.util.Locale.ROOT);
                if (!low.startsWith("assets/") || !low.endsWith(".ogg")) continue;
                int sl = low.indexOf('/', 7);
                if (sl > 7 && low.startsWith("sounds/", sl + 1)) {
                    out.add(low.substring(7, sl));
                }
            }
        }
        for (Path base : soundAssetBases()) {
            if (!Files.isDirectory(base)) continue;
            try (var stream = Files.list(base)) {
                stream.filter(Files::isDirectory).forEach(nsDir -> {
                    if (Files.isDirectory(nsDir.resolve("sounds"))) {
                        out.add(nsDir.getFileName().toString().toLowerCase(java.util.Locale.ROOT));
                    }
                });
            } catch (IOException ignored) {
            }
        }
        return out;
    }

    /**
     * Авто-регистрация кастомных звуков .ogg без ручного sounds.json:
     * сканирует assets/<namespace>/sounds/**.ogg и дополняет (или создаёт с нуля) sounds.json!
     * Также нормализует ключи и ссылки на звуки в нижний регистр, если в ручном sounds.json были заглавные буквы.
     */
    @Nullable
    static byte[] generateOrMergeSoundsJson(String namespace, @Nullable byte[] existingAuthorBytes) {
        List<String> oggRelPaths = new ArrayList<>();
        if (ClientResourceVault.isProtectedMode()) {
            for (String relUnderNs : ClientResourceVault.listAssetPaths(namespace, "sounds")) {
                if (relUnderNs.endsWith(".ogg") && relUnderNs.startsWith("sounds/")) {
                    String clean = relUnderNs.substring("sounds/".length(), relUnderNs.length() - 4);
                    if (!clean.isEmpty() && !oggRelPaths.contains(clean)) {
                        oggRelPaths.add(clean);
                    }
                }
            }
        }
        for (Path base : soundAssetBases()) {
            Path soundsDir = base.resolve(namespace).resolve("sounds");
            if (!Files.isDirectory(soundsDir)) continue;
            try (var walk = Files.walk(soundsDir, 6)) {
                walk.filter(Files::isRegularFile).forEach(f -> {
                    String rel = soundsDir.relativize(f).toString().replace('\\', '/');
                    if (rel.toLowerCase(java.util.Locale.ROOT).endsWith(".ogg")) {
                        String clean = rel.substring(0, rel.length() - 4).toLowerCase(java.util.Locale.ROOT);
                        if (!oggRelPaths.contains(clean)) {
                            oggRelPaths.add(clean);
                        }
                    }
                });
            } catch (IOException ignored) {
            }
        }
        if (oggRelPaths.isEmpty() && (existingAuthorBytes == null || existingAuthorBytes.length == 0)) {
            return existingAuthorBytes;
        }
        JsonObject root = new JsonObject();
        boolean authorChanged = false;
        if (existingAuthorBytes != null && existingAuthorBytes.length > 0) {
            try {
                JsonElement parsed = JsonParser.parseString(new String(existingAuthorBytes, StandardCharsets.UTF_8));
                if (parsed.isJsonObject()) {
                    JsonObject rawObj = parsed.getAsJsonObject();
                    for (Map.Entry<String, JsonElement> e : rawObj.entrySet()) {
                        String key = e.getKey().toLowerCase(java.util.Locale.ROOT);
                        if (!key.equals(e.getKey())) authorChanged = true;
                        JsonElement val = normalizeSoundEntry(e.getValue());
                        if (val != e.getValue()) authorChanged = true;
                        root.add(key, val);
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        if (oggRelPaths.isEmpty()) {
            return authorChanged ? root.toString().getBytes(StandardCharsets.UTF_8) : existingAuthorBytes;
        }
        for (String rel : oggRelPaths) {
            String streamRef = namespace + ":" + rel;
            addSoundEntryIfAbsent(root, rel, streamRef);
            if (rel.contains("/")) {
                addSoundEntryIfAbsent(root, rel.replace('/', '.'), streamRef);
            }
        }
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static JsonElement normalizeSoundEntry(JsonElement el) {
        if (el == null || !el.isJsonObject()) return el;
        JsonObject obj = el.getAsJsonObject();
        JsonElement soundsEl = obj.get("sounds");
        if (soundsEl == null || !soundsEl.isJsonArray()) return el;
        boolean changed = false;
        com.google.gson.JsonArray arr = soundsEl.getAsJsonArray();
        com.google.gson.JsonArray fixed = new com.google.gson.JsonArray();
        for (JsonElement item : arr) {
            if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                String s = item.getAsString();
                String low = s.toLowerCase(java.util.Locale.ROOT);
                if (!low.equals(s)) changed = true;
                fixed.add(low);
            } else if (item.isJsonObject()) {
                JsonObject so = item.getAsJsonObject();
                if (so.has("name") && so.get("name").isJsonPrimitive() && so.get("name").getAsJsonPrimitive().isString()) {
                    String s = so.get("name").getAsString();
                    String low = s.toLowerCase(java.util.Locale.ROOT);
                    if (!low.equals(s)) {
                        JsonObject copy = so.deepCopy();
                        copy.addProperty("name", low);
                        fixed.add(copy);
                        changed = true;
                        continue;
                    }
                }
                fixed.add(item);
            } else {
                fixed.add(item);
            }
        }
        if (!changed) return el;
        JsonObject copy = obj.deepCopy();
        copy.add("sounds", fixed);
        return copy;
    }

    private static void addSoundEntryIfAbsent(JsonObject root, String eventKey, String streamRef) {
        if (root.has(eventKey)) return;
        JsonObject entry = new JsonObject();
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        arr.add(streamRef);
        entry.add("sounds", arr);
        root.add(eventKey, entry);
    }

    /** Пути (внутри assets/<namespace>/), которые генерируются для настоящих id: только отсутствующие в кэше. */
    static List<String> generatedRealPaths(String namespace) {
        List<String> paths = new ArrayList<>();
        for (String id : ScriptRegistries.realBlockIds()) {
            if (ns(id).equals(namespace)) {
                for (String folder : List.of("blockstates/", "models/block/", "models/item/")) {
                    if (!hasAsset(id, folder)) {
                        paths.add(folder + path(id) + ".json");
                    }
                }
                String shape = shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE);
                if (!BlockDefinition.SHAPE_CUBE.equals(shape) && !geoBlocks.contains(id)) {
                    for (String sfx : List.of("_sc_top", "_sc_double", "_sc_inner", "_sc_outer")) {
                        paths.add("models/block/" + path(id) + sfx + ".json");
                    }
                }
            }
        }
        for (String id : ScriptRegistries.realItemIds()) {
            if (ns(id).equals(namespace) && !hasAsset(id, "models/item/")) {
                paths.add("models/item/" + path(id) + ".json");
            }
        }
        return paths;
    }

    /** JSON для настоящего id (assets/<namespace>/<path>) или null — не наш путь или файл автора есть в кэше. */
    @Nullable
    static byte[] generateReal(String namespace, String path) {
        ensureLoaded();
        if (!path.endsWith(".json")) {
            return null;
        }
        if (path.startsWith("models/block/")) {
            for (String sfx : List.of("_sc_top", "_sc_double", "_sc_inner", "_sc_outer")) {
                if (path.endsWith(sfx + ".json")) {
                    String baseName = path.substring("models/block/".length(), path.length() - (sfx + ".json").length());
                    String id = namespace + ":" + baseName;
                    if (!ScriptRegistries.isRealBlock(id)) return null;
                    String authorVariant = authorShapeVariantModel(id, sfx);
                    if (authorVariant != null) {
                        return ("{\"parent\":\"" + authorVariant + "\"}").getBytes(StandardCharsets.UTF_8);
                    }
                    String shape = shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE);
                    String tex = baseTextures.getOrDefault(id, namespace + ":block/" + baseName);
                    return shapedBlockModel(shape, sfx, tex, renderOf(id)).getBytes(StandardCharsets.UTF_8);
                }
            }
        }
        String json = null;
        for (String folder : List.of("blockstates/", "models/block/", "models/item/")) {
            if (!path.startsWith(folder)) {
                continue;
            }
            String id = namespace + ":" + path.substring(folder.length(), path.length() - ".json".length());
            boolean block = ScriptRegistries.isRealBlock(id);
            boolean item = ScriptRegistries.isRealItem(id);
            if ((!block && !item) || hasAsset(id, folder)) {
                return null;
            }
            String shape = block ? shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE) : BlockDefinition.SHAPE_CUBE;
            String texture = block
                    ? baseTextures.getOrDefault(id, namespace + ":block/" + path(id))
                    : (namespace + ":item/" + path(id));
            if (folder.equals("blockstates/") && block) {
                if (!BlockDefinition.SHAPE_CUBE.equals(shape) && !geoBlocks.contains(id)) {
                    json = shapedBlockstate(shape, namespace + ":block/" + path(id));
                } else {
                    String customBm = customBlockModels.get(id);
                    String model = customBm != null ? customBm : (namespace + ":block/" + path(id));
                    json = rotated(JsonParser.parseString("{\"model\":\"" + model + "\"}"),
                            facings.getOrDefault(id, BlockDefinition.FACING_NONE));
                }
            } else if (folder.equals("models/block/") && block) {
                json = shapedBlockModel(shape, "", texture, renderOf(id));
            } else if (folder.equals("models/item/")) {
                if ((block && geoBlocks.contains(id)) || (item && geoItems.contains(id))) {
                    json = "{\"parent\":\"builtin/entity\"}";
                } else if (item && spawnEggItems.contains(id)) {
                    json = "{\"parent\":\"minecraft:item/template_spawn_egg\"}";
                } else if (item && customItemModels.containsKey(id)) {
                    json = "{\"parent\":\"" + customItemModels.get(id) + "\"}";
                } else if (block && customBlockModels.containsKey(id)) {
                    json = "{\"parent\":\"" + customBlockModels.get(id) + "\"}";
                } else if (block && BlockDefinition.SHAPE_PANE.equals(shape)) {
                    json = "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"" + texture + "\"}}";
                } else {
                    String itemTex = customItemTextures.getOrDefault(id, texture);
                    json = block ? "{\"parent\":\"" + namespace + ":block/" + path(id) + "\"}"
                            : "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"" + itemTex + "\"}}";
                }
            }
        }
        return json == null ? null : json.getBytes(StandardCharsets.UTF_8);
    }

    /** Слой текстуры для модели или null, если куб обычный непрозрачный. */
    @Nullable
    private static String renderOf(@Nullable String id) {
        if (id == null) {
            return null;
        }
        String render = renders.get(id);
        return render == null || BlockDefinition.RENDER_SOLID.equals(render) ? null : render;
    }

    private static String cube(String texture, @Nullable String render) {
        String extra = render == null ? "" : ",\"render_type\":\"" + render + "\"";
        return "{\"parent\":\"minecraft:block/cube_all\"" + extra + ",\"textures\":{\"all\":\"" + texture + "\"}}";
    }

    private static String shapedBlockModel(String shape, String suffix, String texture, @Nullable String render) {
        String extra = render == null ? "" : ",\"render_type\":\"" + render + "\"";
        if ("_sc_double".equals(suffix)) {
            return cube(texture, render);
        }
        return switch (shape) {
            case BlockDefinition.SHAPE_SLAB -> {
                String parent = "_sc_top".equals(suffix) ? "minecraft:block/slab_top" : "minecraft:block/slab";
                yield "{\"parent\":\"" + parent + "\"" + extra
                        + ",\"textures\":{\"bottom\":\"" + texture + "\",\"top\":\"" + texture + "\",\"side\":\"" + texture + "\"}}";
            }
            case BlockDefinition.SHAPE_STAIRS -> {
                String parent = "_sc_inner".equals(suffix) ? "minecraft:block/inner_stairs"
                        : "_sc_outer".equals(suffix) ? "minecraft:block/outer_stairs" : "minecraft:block/stairs";
                yield "{\"parent\":\"" + parent + "\"" + extra
                        + ",\"textures\":{\"bottom\":\"" + texture + "\",\"top\":\"" + texture + "\",\"side\":\"" + texture + "\"}}";
            }
            case BlockDefinition.SHAPE_VERTICAL_SLAB ->
                    "{\"parent\":\"minecraft:block/block\"" + extra + ",\"textures\":{\"tex\":\"" + texture + "\",\"particle\":\"" + texture + "\"},"
                            + "\"elements\":[{\"from\":[0,0,8],\"to\":[16,16,16],\"faces\":{"
                            + "\"north\":{\"uv\":[0,0,16,16],\"texture\":\"#tex\"},"
                            + "\"south\":{\"uv\":[0,0,16,16],\"texture\":\"#tex\",\"cullface\":\"south\"},"
                            + "\"west\":{\"uv\":[8,0,16,16],\"texture\":\"#tex\",\"cullface\":\"west\"},"
                            + "\"east\":{\"uv\":[0,0,8,16],\"texture\":\"#tex\",\"cullface\":\"east\"},"
                            + "\"up\":{\"uv\":[0,8,16,16],\"texture\":\"#tex\",\"cullface\":\"up\"},"
                            + "\"down\":{\"uv\":[0,0,16,8],\"texture\":\"#tex\",\"cullface\":\"down\"}"
                            + "}}]}";
            case BlockDefinition.SHAPE_PANE -> {
                String pExtra = render == null ? ",\"render_type\":\"cutout\"" : extra;
                yield "{\"parent\":\"minecraft:block/block\"" + pExtra + ",\"textures\":{\"tex\":\"" + texture + "\",\"particle\":\"" + texture + "\"},"
                        + "\"elements\":[{\"from\":[0,0,7],\"to\":[16,16,9],\"faces\":{"
                        + "\"north\":{\"uv\":[0,0,16,16],\"texture\":\"#tex\"},"
                        + "\"south\":{\"uv\":[0,0,16,16],\"texture\":\"#tex\"},"
                        + "\"west\":{\"uv\":[7,0,9,16],\"texture\":\"#tex\"},"
                        + "\"east\":{\"uv\":[7,0,9,16],\"texture\":\"#tex\"},"
                        + "\"up\":{\"uv\":[0,7,16,9],\"texture\":\"#tex\"},"
                        + "\"down\":{\"uv\":[0,7,16,9],\"texture\":\"#tex\"}"
                        + "}}]}";
            }
            case BlockDefinition.SHAPE_SLOPE -> {
                StringBuilder els = new StringBuilder();
                for (int i = 0; i < 8; i++) {
                    if (i > 0) els.append(',');
                    int y1 = i * 2, y2 = y1 + 2, z1 = i * 2;
                    els.append("{\"from\":[0,").append(y1).append(',').append(z1).append("],\"to\":[16,").append(y2).append(",16],\"faces\":{")
                            .append("\"north\":{\"uv\":[0,").append(16 - y2).append(",16,").append(16 - y1).append("],\"texture\":\"#tex\"},")
                            .append("\"south\":{\"uv\":[0,").append(16 - y2).append(",16,").append(16 - y1).append("],\"texture\":\"#tex\"},")
                            .append("\"west\":{\"uv\":[").append(z1).append(',').append(16 - y2).append(",16,").append(16 - y1).append("],\"texture\":\"#tex\"},")
                            .append("\"east\":{\"uv\":[0,").append(16 - y2).append(',').append(16 - z1).append(',').append(16 - y1).append("],\"texture\":\"#tex\"},")
                            .append("\"up\":{\"uv\":[0,").append(z1).append(",16,16],\"texture\":\"#tex\"}")
                            .append(i == 0 ? ",\"down\":{\"uv\":[0,0,16,16],\"texture\":\"#tex\"}" : "")
                            .append("}}");
                }
                yield "{\"parent\":\"minecraft:block/block\"" + extra + ",\"textures\":{\"tex\":\"" + texture + "\",\"particle\":\"" + texture + "\"},\"elements\":[" + els + "]}";
            }
            default -> cube(texture, render);
        };
    }

    private static String shapedBlockstate(String shape, String baseModel) {
        JsonObject variants = new JsonObject();
        switch (shape) {
            case BlockDefinition.SHAPE_SLAB -> {
                variants.add("part=0", modelEntry(baseModel, 0, 0, false));
                variants.add("part=1", modelEntry(baseModel + "_sc_top", 0, 0, false));
                variants.add("part=2", modelEntry(baseModel + "_sc_double", 0, 0, false));
                for (int p = 3; p <= 9; p++) {
                    variants.add("part=" + p, modelEntry(baseModel, 0, 0, false));
                }
            }
            case BlockDefinition.SHAPE_VERTICAL_SLAB -> {
                String[][] fRot = {{"north", "0"}, {"east", "90"}, {"south", "180"}, {"west", "270"}, {"up", "0"}, {"down", "0"}};
                for (String[] fr : fRot) {
                    int y = Integer.parseInt(fr[1]);
                    for (int p = 0; p <= 9; p++) {
                        if (p == 2) {
                            variants.add("facing=" + fr[0] + ",part=2", modelEntry(baseModel + "_sc_double", 0, 0, false));
                        } else {
                            variants.add("facing=" + fr[0] + ",part=" + p, modelEntry(baseModel, 0, y, true));
                        }
                    }
                }
            }
            case BlockDefinition.SHAPE_STAIRS -> {
                String[][] hDirs = {{"north", "0"}, {"east", "90"}, {"south", "180"}, {"west", "270"}, {"up", "0"}, {"down", "0"}};
                for (String[] hd : hDirs) {
                    int addY = Integer.parseInt(hd[1]);
                    // part 0 = bottom straight (vanilla y=90 при facing=north), part 1 = top straight (x=180, y=90)
                    variants.add("facing=" + hd[0] + ",part=0", modelEntry(baseModel, 0, (90 + addY) % 360, true));
                    variants.add("facing=" + hd[0] + ",part=1", modelEntry(baseModel, 180, (90 + addY) % 360, true));
                    // bottom inner_left (2), inner_right (3), outer_left (4), outer_right (5)
                    variants.add("facing=" + hd[0] + ",part=2", modelEntry(baseModel + "_sc_inner", 0, addY % 360, true));
                    variants.add("facing=" + hd[0] + ",part=3", modelEntry(baseModel + "_sc_inner", 0, (90 + addY) % 360, true));
                    variants.add("facing=" + hd[0] + ",part=4", modelEntry(baseModel + "_sc_outer", 0, addY % 360, true));
                    variants.add("facing=" + hd[0] + ",part=5", modelEntry(baseModel + "_sc_outer", 0, (90 + addY) % 360, true));
                    // top inner_left (6), inner_right (7), outer_left (8), outer_right (9)
                    variants.add("facing=" + hd[0] + ",part=6", modelEntry(baseModel + "_sc_inner", 180, (90 + addY) % 360, true));
                    variants.add("facing=" + hd[0] + ",part=7", modelEntry(baseModel + "_sc_inner", 180, (180 + addY) % 360, true));
                    variants.add("facing=" + hd[0] + ",part=8", modelEntry(baseModel + "_sc_outer", 180, (90 + addY) % 360, true));
                    variants.add("facing=" + hd[0] + ",part=9", modelEntry(baseModel + "_sc_outer", 180, (180 + addY) % 360, true));
                }
            }
            case BlockDefinition.SHAPE_SLOPE -> {
                String[][] hDirs = {{"north", "0"}, {"east", "90"}, {"south", "180"}, {"west", "270"}, {"up", "0"}, {"down", "0"}};
                for (String[] hd : hDirs) {
                    int y = Integer.parseInt(hd[1]);
                    for (int p = 0; p <= 9; p++) {
                        variants.add("facing=" + hd[0] + ",part=" + p, modelEntry(baseModel, p == 1 ? 180 : 0, y, false));
                    }
                }
            }
            default -> variants.add("", modelEntry(baseModel, 0, 0, false));
        }
        JsonObject root = new JsonObject();
        root.add("variants", variants);
        return root.toString();
    }

    private static JsonObject modelEntry(String model, int x, int y, boolean uvlock) {
        JsonObject o = new JsonObject();
        o.addProperty("model", model);
        if (x != 0) o.addProperty("x", x);
        if (y != 0) o.addProperty("y", y);
        if (uvlock && (x != 0 || y != 0)) o.addProperty("uvlock", true);
        return o;
    }

    /**
     * Файл автора, который надо отдать иначе, чем он лежит на диске.
     * Blockstate без ключей facing= поворачивается сам. Для slab/stairs/vertical_slab/pane/slope без part= генерируется наш blockstate.
     */
    @Nullable
    static byte[] patchAuthor(String namespace, String path) {
        ensureLoaded();
        if (!path.endsWith(".json")) {
            return null;
        }
        boolean blockstate = path.startsWith("blockstates/");
        boolean model = path.startsWith("models/block/");
        if (!blockstate && !model) {
            return null;
        }
        String folder = blockstate ? "blockstates/" : "models/block/";
        String name = path.substring(folder.length(), path.length() - ".json".length());
        String id = namespace + ":" + name;
        String shape = shapes.getOrDefault(id, BlockDefinition.SHAPE_CUBE);
        if (blockstate && !BlockDefinition.SHAPE_CUBE.equals(shape) && !geoBlocks.contains(id)) {
            String text = readCacheAssetText(namespace, path);
            if (text != null && !text.contains("part=")) {
                return shapedBlockstate(shape, namespace + ":block/" + name).getBytes(StandardCharsets.UTF_8);
            }
        }
        String renderFromCustomModel = null;
        if (model && !renders.containsKey(id)) {
            String modelRef = namespace + ":block/" + name;
            for (Map.Entry<String, String> cm : customBlockModels.entrySet()) {
                if (modelRef.equalsIgnoreCase(cm.getValue())) {
                    String r = renderOf(cm.getKey());
                    if (r != null) {
                        renderFromCustomModel = r;
                        break;
                    }
                }
            }
        }
        if ((!isId(id) || (!facings.containsKey(id) && !renders.containsKey(id))) && renderFromCustomModel == null) {
            return null;
        }
        String text = readCacheAssetText(namespace, path);
        if (text == null) {
            return null;
        }
        try {
            String facing = facings.getOrDefault(id, BlockDefinition.FACING_NONE);
            String render = renderFromCustomModel != null ? renderFromCustomModel : renderOf(id);
            boolean rewriteFacing = blockstate && !BlockDefinition.FACING_NONE.equals(facing) && !text.contains("facing=");
            boolean rewriteRender = model && render != null && !text.contains("\"render_type\"");
            if (!rewriteFacing && !rewriteRender) {
                return null;
            }
            if (rewriteFacing) {
                JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                JsonObject variants = root.getAsJsonObject("variants");
                if (variants == null || variants.entrySet().isEmpty()) {
                    return null;
                }
                JsonElement chosen = variants.has("") ? variants.get("")
                        : variants.has("facing=north") ? variants.get("facing=north")
                        : variants.entrySet().iterator().next().getValue();
                return rotated(chosen, facing).getBytes(StandardCharsets.UTF_8);
            }
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            root.addProperty("render_type", render);
            return root.toString().getBytes(StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось поправить {}/{}: {}", namespace, path, e.getMessage());
            return null;
        }
    }

    @Nullable
    private static String readCacheAssetText(String namespace, String relPath) {
        if (ClientResourceVault.isProtectedMode()) {
            return ClientResourceVault.readString("assets/" + namespace + "/" + relPath);
        }
        Path file = ModPaths.cacheAssets().resolve(namespace).resolve(relPath);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return null;
        }
    }

    /** Модель блока: кастомная из define block (если указана), своя ns:block/path из кэша, иначе сгенерированный куб. */
    private static String blockModel(int slot, String id) {
        String customBm = id == null ? null : customBlockModels.get(id);
        if (customBm != null && !customBm.isEmpty()) {
            return customBm;
        }
        return hasAsset(id, "models/block/") ? ns(id) + ":block/" + path(id)
                : ScriptCraft.MODID + ":block/" + ScriptRegistries.BLOCK_PREFIX + slot;
    }

    private static boolean hasAsset(String id, String folder) {
        if (ClientResourceVault.isProtectedMode()) {
            return ClientResourceVault.exists("assets/" + ns(id) + "/" + folder + path(id) + ".json");
        }
        return Files.isRegularFile(assetFile(id, folder));
    }

    @Nullable
    private static String authorShapeVariantModel(String id, String scSuffix) {
        String[] candidates = switch (scSuffix) {
            case "_sc_top" -> new String[]{"_top"};
            case "_sc_double" -> new String[]{"_full", "_double"};
            case "_sc_inner" -> new String[]{"_inner"};
            case "_sc_outer" -> new String[]{"_outer"};
            default -> new String[0];
        };
        for (String c : candidates) {
            String cid = id + c;
            if (hasAsset(cid, "models/block/")) {
                return ns(cid) + ":block/" + path(cid);
            }
        }
        return null;
    }

    private static Path assetFile(String id, String folder) {
        return ModPaths.cacheAssets().resolve(ns(id)).resolve(folder + path(id) + ".json");
    }

    private static int slot(String path, String folder, String prefix, int size) {
        String name = path.substring(folder.length(), path.length() - ".json".length());
        return ScriptRegistries.parseSlot(name, prefix, size);
    }

    private static String ns(String id) {
        return id.substring(0, id.indexOf(':'));
    }

    private static String path(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    /**
     * Blockbench пишет текстуру как {@code textures/block/имя} без namespace.
     * Minecraft тогда ищет {@code minecraft:textures/block/имя} и рисует отсутствующую текстуру.
     * Здесь путь приводится к {@code namespace:block/имя}.
     */
    static byte[] dressTextures(String namespace, String path, byte[] data) {
        if (data == null || !path.startsWith("models/") || !path.endsWith(".json")) {
            return data;
        }
        try {
            JsonElement parsed = JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return data;
            }
            JsonObject root = parsed.getAsJsonObject();
            boolean changed = false;
            if (root.has("parent") && root.get("parent").isJsonPrimitive() && root.get("parent").getAsJsonPrimitive().isString()) {
                String p = root.get("parent").getAsString();
                String lowP = p.toLowerCase(java.util.Locale.ROOT);
                if (!lowP.equals(p)) {
                    root.addProperty("parent", lowP);
                    changed = true;
                }
            }
            JsonObject textures = root.getAsJsonObject("textures");
            if (textures != null) {
                for (String key : new ArrayList<>(textures.keySet())) {
                    JsonElement value = textures.get(key);
                    if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                        continue;
                    }
                    String fixed = textureRef(namespace, value.getAsString());
                    if (!fixed.equals(value.getAsString())) {
                        textures.addProperty(key, fixed);
                        changed = true;
                    }
                }
            }
            return changed ? parsed.toString().getBytes(StandardCharsets.UTF_8) : data;
        } catch (RuntimeException e) {
            return data;
        }
    }

    /**
     * Дополняет авторский {@code blockstates/<id>.json} для блоков ScriptCraft недостающими вариантами
     * ({@code facing=up}, {@code facing=down}, {@code part=0..9}, {@code light=0..15}), чтобы {@code ModelBakery}
     * не спамил сотнями предупреждений «missing model for variant» на каждую 3D-модель с 4 горизонтальными сторонами.
     */
    public static byte[] completeBlockstateVariants(String namespace, String path, byte[] data) {
        if (data == null || data.length == 0 || !path.startsWith("blockstates/") || !path.endsWith(".json")) {
            return data;
        }
        ensureLoaded();
        String name = path.substring("blockstates/".length(), path.length() - ".json".length());
        String id = namespace.toLowerCase(java.util.Locale.ROOT) + ":" + name.toLowerCase(java.util.Locale.ROOT);
        boolean isScriptBlock = blocks.containsValue(id)
                || facings.containsKey(id)
                || shapes.containsKey(id)
                || geoBlocks.contains(id)
                || customBlockModels.containsKey(id);
        if (!isScriptBlock && !"minecraft".equalsIgnoreCase(namespace)) {
            try {
                if (ScriptRegistries.isRealBlock(id)) {
                    isScriptBlock = true;
                } else {
                    net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(id);
                    if (rl != null && net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(rl) instanceof com.scriptcraft.registry.ScriptBlock) {
                        isScriptBlock = true;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (!isScriptBlock) {
            return data;
        }
        try {
            JsonElement parsed = JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return data;
            }
            JsonObject root = parsed.getAsJsonObject();
            if (!root.has("variants") || !root.get("variants").isJsonObject()) {
                return data;
            }
            JsonObject variants = root.getAsJsonObject("variants");
            if (variants.entrySet().isEmpty() || variants.has("")) {
                return data;
            }

            JsonElement fallback = variants.has("facing=north")
                    ? variants.get("facing=north")
                    : variants.entrySet().iterator().next().getValue();

            boolean hasFacingKey = false;
            boolean hasPartKey = false;
            boolean hasLightKey = false;
            boolean hasCompound = false;
            boolean hasAnyValidKey = false;
            Set<String> existingKeys = new HashSet<>(variants.keySet());
            for (String k : existingKeys) {
                if (k.contains(",")) hasCompound = true;
                boolean keyOk = true;
                for (String seg : k.split(",")) {
                    int eq = seg.indexOf('=');
                    String prop = eq > 0 ? seg.substring(0, eq).strip() : "";
                    if ("facing".equals(prop)) hasFacingKey = true;
                    else if ("part".equals(prop)) hasPartKey = true;
                    else if ("light".equals(prop)) hasLightKey = true;
                    else keyOk = false;
                }
                if (keyOk) hasAnyValidKey = true;
            }

            if (!hasAnyValidKey) {
                // Авторский blockstate использует свойства другого мода — заменяем на "" чтобы убрать спам ошибок.
                JsonObject cleanVariants = new JsonObject();
                cleanVariants.add("", fallback.deepCopy());
                root.add("variants", cleanVariants);
                return root.toString().getBytes(StandardCharsets.UTF_8);
            }

            boolean changed = false;
            String facingKind = facings.getOrDefault(id, BlockDefinition.FACING_HORIZONTAL);
            if (hasFacingKey) {
                if (!hasCompound && !hasPartKey && !hasLightKey) {
                    // Частый случай (Blockbench / горизонтальные двери и мебель): заданы north/east/south/west без up/down.
                    for (String[] r : FACING_ROTATIONS) {
                        String key = "facing=" + r[0];
                        if (!variants.has(key)) {
                            boolean vertical = r[0].equals("up") || r[0].equals("down");
                            int rx = vertical && BlockDefinition.FACING_ALL.equals(facingKind) ? Integer.parseInt(r[1]) : 0;
                            int ry = vertical ? 0 : Integer.parseInt(r[2]);
                            variants.add(key, (rx != 0 || ry != 0) ? rotate(fallback, rx, ry) : fallback.deepCopy());
                            changed = true;
                        }
                    }
                } else {
                    // Составные ключи (например facing=north,part=0): дополняем отсутствующие направления и части.
                    for (String[] r : FACING_ROTATIONS) {
                        String dir = r[0];
                        String token = "facing=" + dir;
                        boolean dirPresent = false;
                        Set<Integer> partsForDir = new HashSet<>();
                        for (String k : existingKeys) {
                            if (matchesKeyProp(k, "facing", dir)) {
                                dirPresent = true;
                                int pVal = extractIntProp(k, "part");
                                if (pVal >= 0) partsForDir.add(pVal);
                            }
                        }
                        if (!dirPresent) {
                            variants.add(token, fallback.deepCopy());
                            changed = true;
                        } else if (hasPartKey && !hasLightKey && !partsForDir.isEmpty() && partsForDir.size() < 10) {
                            for (int p = 0; p <= 9; p++) {
                                if (!partsForDir.contains(p)) {
                                    variants.add(token + ",part=" + p, fallback.deepCopy());
                                    changed = true;
                                }
                            }
                        }
                    }
                }
            } else if (hasPartKey && !hasLightKey) {
                for (int p = 0; p <= 9; p++) {
                    String key = "part=" + p;
                    if (!variants.has(key)) {
                        variants.add(key, fallback.deepCopy());
                        changed = true;
                    }
                }
            } else if (hasLightKey && !hasPartKey) {
                for (int l = 0; l <= 15; l++) {
                    String key = "light=" + l;
                    if (!variants.has(key)) {
                        variants.add(key, fallback.deepCopy());
                        changed = true;
                    }
                }
            }

            return changed ? root.toString().getBytes(StandardCharsets.UTF_8) : data;
        } catch (RuntimeException e) {
            return data;
        }
    }

    private static boolean matchesKeyProp(String key, String prop, String value) {
        String target = prop + "=" + value;
        for (String seg : key.split(",")) {
            if (target.equals(seg.strip())) return true;
        }
        return false;
    }

    private static int extractIntProp(String key, String prop) {
        String pref = prop + "=";
        for (String seg : key.split(",")) {
            String s = seg.strip();
            if (s.startsWith(pref)) {
                try {
                    return Integer.parseInt(s.substring(pref.length()));
                } catch (NumberFormatException ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static String textureRef(String namespace, String value) {
        if (value.startsWith("#")) {
            return value;
        }
        String clean = value.replace('\\', '/').strip();
        String ns = namespace.toLowerCase(java.util.Locale.ROOT);
        String body = clean;
        int colon = clean.indexOf(':');
        if (colon >= 0) {
            ns = clean.substring(0, colon).strip().toLowerCase(java.util.Locale.ROOT);
            body = clean.substring(colon + 1).strip();
        }
        body = body.toLowerCase(java.util.Locale.ROOT);
        if (body.startsWith("textures/")) {
            body = body.substring("textures/".length());
        }
        if (body.endsWith(".png")) {
            body = body.substring(0, body.length() - 4);
        }
        if (ns.isEmpty()) {
            ns = namespace.toLowerCase(java.util.Locale.ROOT);
        }
        return ns + ":" + body;
    }

    /**
     * Защищает клиент от падения PlayerAnimationRegistry.resourceLoaderCallback:
     * 1) если в Emotecraft JSON поле "name" содержит кириллицу/пробелы/верхний регистр — заменяет "name" на
     *    безопасный slug файла ([a-z0-9/._-]), сохраняя оригинал в "title";
     * 2) если файл в канальном формате (типа tablurseat.json: formatVersion / bones.*.channels.*) — на лету
     *    преобразует его в валидный Emotecraft v3 JSON для PlayerAnimator;
     * 3) если файл пустой или битый JSON во время редактирования — отдаёт безопасную заглушку вместо краша игры.
     */
    static byte[] sanitizePlayerAnimation(String namespace, String path, byte[] data) {
        String fileSlug = animSlugFromPath(path);
        if (data == null || data.length == 0) {
            return fallbackEmoteJson(fileSlug);
        }
        try {
            String text = new String(data, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) {
                return fallbackEmoteJson(fileSlug);
            }
            JsonObject root = parsed.getAsJsonObject();
            if (root.has("emote") && root.get("emote").isJsonObject()) {
                boolean changed = false;
                String curName = root.has("name") && root.get("name").isJsonPrimitive()
                        ? root.get("name").getAsString() : "";
                if (curName.isEmpty() || !isSafeRlPath(curName)) {
                    if (!curName.isEmpty() && !root.has("title")) {
                        root.addProperty("title", curName);
                    }
                    root.addProperty("name", fileSlug);
                    changed = true;
                }
                if (root.has("version") && root.get("version").isJsonPrimitive()
                        && root.get("version").getAsNumber().intValue() > 3) {
                    root.addProperty("version", 3);
                    changed = true;
                }
                return changed ? root.toString().getBytes(StandardCharsets.UTF_8) : data;
            }
            if (root.has("bones") && root.get("bones").isJsonObject() && !root.has("animations")) {
                return convertChannelsToEmoteBytes(root, fileSlug);
            }
            if (root.has("animations") && root.get("animations").isJsonObject()) {
                JsonObject anims = root.getAsJsonObject("animations");
                boolean changed = false;
                JsonObject fixed = new JsonObject();
                int idx = 0;
                for (Map.Entry<String, JsonElement> e : anims.entrySet()) {
                    String k = e.getKey();
                    if (!isSafeRlPath(k)) {
                        k = idx == 0 ? fileSlug : fileSlug + "_" + idx;
                        changed = true;
                    }
                    fixed.add(k, e.getValue());
                    idx++;
                }
                if (changed) {
                    root.add("animations", fixed);
                    return root.toString().getBytes(StandardCharsets.UTF_8);
                }
                return data;
            }
            return fallbackEmoteJson(fileSlug);
        } catch (RuntimeException e) {
            return fallbackEmoteJson(fileSlug);
        }
    }

    private static String animSlugFromPath(String path) {
        String p = path;
        if (p.startsWith("player_animation/")) p = p.substring("player_animation/".length());
        else if (p.startsWith("player_animations/")) p = p.substring("player_animations/".length());
        if (p.endsWith(".json")) p = p.substring(0, p.length() - 5);
        p = p.toLowerCase( java.util.Locale.ROOT ).replaceAll("[^a-z0-9/._-]", "_");
        return p.isEmpty() ? "anim" : p;
    }

    private static boolean isSafeRlPath(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '/' || c == '.' || c == '_' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    private static byte[] fallbackEmoteJson(String slug) {
        String s = "{\"name\":\"" + slug + "\",\"author\":\"ScriptCraft\",\"version\":3,"
                + "\"emote\":{\"beginTick\":0,\"endTick\":1,\"stopTick\":2,\"isLoop\":false,\"returnTick\":0,"
                + "\"nsfw\":false,\"degrees\":true,\"moves\":[]}}";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] convertChannelsToEmoteBytes(JsonObject src, String fileSlug) {
        JsonObject out = new JsonObject();
        out.addProperty("name", fileSlug);
        if (src.has("displayName") && src.get("displayName").isJsonPrimitive()) {
            out.addProperty("title", src.get("displayName").getAsString());
        }
        out.addProperty("author", src.has("author") && src.get("author").isJsonPrimitive()
                ? src.get("author").getAsString() : "ScriptCraft");
        out.addProperty("version", 3);

        boolean degrees = src.has("degrees") && src.get("degrees").isJsonPrimitive() && src.get("degrees").getAsBoolean();
        int endTick = src.has("lengthTicks") && src.get("lengthTicks").isJsonPrimitive()
                ? Math.max(1, src.get("lengthTicks").getAsInt()) : 40;
        int beginTick = src.has("beginTick") && src.get("beginTick").isJsonPrimitive()
                ? Math.max(0, src.get("beginTick").getAsInt()) : 0;
        boolean isLoop = false;
        int returnTick = 0;
        if (src.has("loop") && src.get("loop").isJsonPrimitive()) {
            var lp = src.get("loop").getAsJsonPrimitive();
            if (lp.isBoolean()) {
                isLoop = lp.getAsBoolean();
            } else if (lp.isString()) {
                String m = lp.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                if (m.equals("hold_last") || m.equals("hold_on_last_frame") || m.equals("hold")) {
                    isLoop = true;
                    returnTick = endTick;
                } else if (m.equals("true") || m.equals("loop") || m.equals("repeat")) {
                    isLoop = true;
                }
            }
        }

        com.google.gson.JsonArray moves = new com.google.gson.JsonArray();
        int maxTickSeen = endTick;
        JsonObject bones = src.getAsJsonObject("bones");
        for (Map.Entry<String, JsonElement> be : bones.entrySet()) {
            String partKey = mapBonePartKey(be.getKey());
            if (partKey == null || !be.getValue().isJsonObject()) continue;
            JsonObject bo = be.getValue().getAsJsonObject();
            JsonObject chs = bo.has("channels") && bo.get("channels").isJsonObject() ? bo.getAsJsonObject("channels") : bo;
            for (Map.Entry<String, JsonElement> ce : chs.entrySet()) {
                String jsonCh = mapChannelJsonKey(ce.getKey());
                if (jsonCh == null || !ce.getValue().isJsonArray()) continue;
                for (JsonElement kfe : ce.getValue().getAsJsonArray()) {
                    if (!kfe.isJsonObject()) continue;
                    JsonObject kf = kfe.getAsJsonObject();
                    int t = kf.has("t") ? Math.max(0, Math.round(kf.get("t").getAsFloat()))
                            : (kf.has("tick") ? Math.max(0, Math.round(kf.get("tick").getAsFloat())) : 0);
                    float v = kf.has("v") ? kf.get("v").getAsFloat()
                            : (kf.has("value") ? kf.get("value").getAsFloat() : 0f);
                    String ease = kf.has("ease") && kf.get("ease").isJsonPrimitive() ? kf.get("ease").getAsString()
                            : (kf.has("easing") && kf.get("easing").isJsonPrimitive() ? kf.get("easing").getAsString() : "INOUTSINE");
                    if (t > maxTickSeen) maxTickSeen = t;
                    JsonObject move = new JsonObject();
                    move.addProperty("tick", t);
                    move.addProperty("easing", ease);
                    move.addProperty("turn", 0);
                    JsonObject po = new JsonObject();
                    po.addProperty(jsonCh, v);
                    move.add(partKey, po);
                    moves.add(move);
                }
            }
        }
        if (returnTick == endTick && maxTickSeen > endTick) {
            returnTick = maxTickSeen;
        }
        endTick = maxTickSeen;

        JsonObject emote = new JsonObject();
        emote.addProperty("beginTick", beginTick);
        emote.addProperty("endTick", endTick);
        emote.addProperty("stopTick", endTick + 5);
        emote.addProperty("isLoop", isLoop);
        emote.addProperty("returnTick", Math.max(0, Math.min(endTick, returnTick)));
        emote.addProperty("nsfw", false);
        emote.addProperty("degrees", degrees);
        emote.add("moves", moves);
        out.add("emote", emote);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Nullable
    private static String mapBonePartKey(String raw) {
        if (raw == null) return null;
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT).replace("_", "").replace("-", "")) {
            case "body" -> "body";
            case "torso" -> "torso";
            case "head" -> "head";
            case "rightarm" -> "rightArm";
            case "leftarm" -> "leftArm";
            case "rightleg" -> "rightLeg";
            case "leftleg" -> "leftLeg";
            case "rightitem" -> "rightItem";
            case "leftitem" -> "leftItem";
            default -> null;
        };
    }

    @Nullable
    private static String mapChannelJsonKey(String raw) {
        if (raw == null) return null;
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "pitch", "rot_x", "rotx", "rx" -> "pitch";
            case "yaw", "rot_y", "roty", "ry" -> "yaw";
            case "roll", "rot_z", "rotz", "rz" -> "roll";
            case "x", "pos_x", "posx", "px" -> "x";
            case "y", "pos_y", "posy", "py" -> "y";
            case "z", "pos_z", "posz", "pz" -> "z";
            case "axis", "bend_dir", "benddir", "bend_direction", "bend_axis" -> "axis";
            case "bend", "bend_ang", "bendang", "bend_angle" -> "bend";
            default -> null;
        };
    }
}
