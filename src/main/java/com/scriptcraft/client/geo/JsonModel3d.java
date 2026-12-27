package com.scriptcraft.client.geo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.scriptcraft.ModPaths;
import com.scriptcraft.client.ClientResources;
import com.scriptcraft.resources.ResourceIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Классификатор JSON-ассетов и полноценный 3D-рендерер обычных Minecraft / Blockbench JSON-моделей
 * ({@code models/block/*.json}, {@code models/item/*.json}) для Studio 3D Preview:
 * - поддерживает {@code elements} (from/to/rotation/faces/uv/rotation UV), цепочки {@code parent}
 *   (включая ванильные и модовые родители через {@code ResourceManager}) и плоские {@code item/generated};
 * - резолвит {@code #key} текстуры из кэша сервера, {@code resources/} и ванильных текстур Minecraft;
 * - точно классифицирует JSON-файлы на: GeckoLib Geo, GeckoLib Animation, Minecraft JSON Model,
 *   PlayerAnimator JSON и обычные JSON (sounds.json, lang, blockstates, recipes, variables.json и др.).
 */
@OnlyIn(Dist.CLIENT)
public final class JsonModel3d {

    public enum JsonKind {
        NONE,
        GEO_MODEL,
        GEO_ANIM,
        MC_MODEL,
        PLAYER_ANIM
    }

    public enum FaceDir {
        NORTH, SOUTH, EAST, WEST, UP, DOWN;

        @Nullable
        public static FaceDir parse(String name) {
            if (name == null) return null;
            return switch (name.strip().toLowerCase(Locale.ROOT)) {
                case "north" -> NORTH;
                case "south" -> SOUTH;
                case "east" -> EAST;
                case "west" -> WEST;
                case "up" -> UP;
                case "down" -> DOWN;
                default -> null;
            };
        }
    }

    public record FaceData(String textureRef, float[] uv, int uvRotation) {
    }

    public record ElementCube(
            String name,
            float[] from, // [0..16] Blockbench coords
            float[] to,
            @Nullable float[] rotOrigin,
            String rotAxis,
            float rotAngle,
            boolean rotRescale,
            Map<FaceDir, FaceData> faces
    ) {
    }

    public record ParsedMcModel(
            String modelSpec,
            String parentSpec,
            int texWidth,
            int texHeight,
            Map<String, String> textures,
            List<ElementCube> elements,
            float visibleBoundsHeight
    ) {
    }

    public record CubeBoundsHit(
            int index,
            String name,
            float sx1, float sy1, float sx2, float sy2, float depthZ,
            float bx1, float by1, float bz1, float bx2, float by2, float bz2
    ) {
    }

    private record CachedKind(String stamp, JsonKind kind) {
    }

    private record CachedMcModel(@Nullable ParsedMcModel model, long loadedAtMs) {
    }

    private static final int MAX_PARENT_DEPTH = 10;
    private static final long NEGATIVE_CACHE_TTL_MS = 1500L;
    private static final ResourceLocation MISSING_FALLBACK_TEX =
            new ResourceLocation("minecraft", "textures/block/white_concrete.png");
    private static final Map<String, CachedKind> KIND_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> RESOLVED_TEX_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CachedMcModel> MC_MODEL_CACHE = new ConcurrentHashMap<>();

    private JsonModel3d() {
    }

    public static void invalidateCache() {
        KIND_CACHE.clear();
        RESOLVED_TEX_CACHE.clear();
        MC_MODEL_CACHE.clear();
    }

    /** Сбрасывает только отрицательные записи кэша (после правки поля model/texture в Студии). */
    public static void invalidateNegativeCache() {
        MC_MODEL_CACHE.entrySet().removeIf(e -> e.getValue() == null || e.getValue().model() == null);
    }

    // =========================================================================
    // 1. Точная классификация JSON (по содержимому и с кэшем по пути/mtime)
    // =========================================================================

    public static boolean is3dModelKind(JsonKind k) {
        return k == JsonKind.GEO_MODEL || k == JsonKind.GEO_ANIM || k == JsonKind.MC_MODEL;
    }

    public static boolean isPlayerAnimKind(JsonKind k) {
        return k == JsonKind.PLAYER_ANIM;
    }

    /** Классификация по уже загруженному тексту документа (кэшируется по docName + editStamp). */
    public static JsonKind classifyDocument(@Nullable String docName, int editStamp, @Nullable String text) {
        if (docName == null || !docName.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return JsonKind.NONE;
        }
        String key = "doc:" + docName;
        String stamp = Integer.toString(editStamp);
        CachedKind cached = KIND_CACHE.get(key);
        if (cached != null && stamp.equals(cached.stamp)) {
            return cached.kind;
        }
        JsonKind kind = classifyContent(docName, text);
        KIND_CACHE.put(key, new CachedKind(stamp, kind));
        return kind;
    }

    /**
     * Классификация файла в проводнике:
     * 1) если документ уже открыт — берём его реальное содержимое;
     * 2) если файл доступен локально в cache/resources — читаем и кэшируем по mtime;
     * 3) иначе — строгая эвристика только по известным папкам/суффиксам (без ложных срабатываний на произвольных .json).
     */
    public static JsonKind classifyExplorerPath(@Nullable String relPath,
                                                @Nullable com.scriptcraft.client.ScriptDocument openDoc) {
        if (relPath == null || !relPath.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return JsonKind.NONE;
        }
        if (openDoc != null && openDoc.loaded && !openDoc.isImage && !openDoc.isAudio) {
            return classifyDocument(openDoc.name, openDoc.editStamp, openDoc.text());
        }
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            String norm = relPath.replace('\\', '/');
            if (norm.startsWith("@")) norm = norm.substring(1);
            if (norm.startsWith("resources/")) norm = norm.substring("resources/".length());
            if (norm.startsWith("assets/") && com.scriptcraft.resources.ClientResourceVault.exists(norm)) {
                String key = "vault:" + norm.toLowerCase(Locale.ROOT);
                CachedKind cached = KIND_CACHE.get(key);
                if (cached != null) return cached.kind;
                String txt = com.scriptcraft.resources.ClientResourceVault.readString(norm);
                if (txt != null) {
                    JsonKind k = classifyContent(relPath, txt);
                    KIND_CACHE.put(key, new CachedKind("v1", k));
                    return k;
                }
            }
        }
        Path disk = resolveLocalResourceFile(relPath);
        if (disk != null && Files.isRegularFile(disk)) {
            try {
                long mtime = Files.getLastModifiedTime(disk).toMillis();
                long size = Files.size(disk);
                String key = "disk:" + relPath.toLowerCase(Locale.ROOT);
                String stamp = mtime + ":" + size;
                CachedKind cached = KIND_CACHE.get(key);
                if (cached != null && stamp.equals(cached.stamp)) {
                    return cached.kind;
                }
                if (size > 4L * 1024L * 1024L) {
                    JsonKind k = classifyByPathOnly(relPath);
                    KIND_CACHE.put(key, new CachedKind(stamp, k));
                    return k;
                }
                String txt = Files.readString(disk, StandardCharsets.UTF_8);
                JsonKind k = classifyContent(relPath, txt);
                KIND_CACHE.put(key, new CachedKind(stamp, k));
                return k;
            } catch (Exception ignored) {
            }
        }
        return classifyByPathOnly(relPath);
    }

    public static JsonKind classifyByPathOnly(String relPath) {
        String low = relPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!low.endsWith(".json")) return JsonKind.NONE;
        if (low.endsWith(".geo.json") || low.contains("/geo/")) return JsonKind.GEO_MODEL;
        if (low.endsWith(".animation.json") || low.contains("/animations/")) return JsonKind.GEO_ANIM;
        if (low.contains("/player_animation/") || low.contains("/player_animations/")) return JsonKind.PLAYER_ANIM;
        if (low.contains("/models/") && !low.contains("/blockstates/")) return JsonKind.MC_MODEL;
        return JsonKind.NONE;
    }

    /** Точная классификация по реальному JSON-содержимому. */
    public static JsonKind classifyContent(@Nullable String relPath, @Nullable String text) {
        if (text == null || text.isBlank()) {
            return JsonKind.NONE;
        }
        String lowPath = relPath == null ? "" : relPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        boolean inPlayerAnimDir = lowPath.contains("/player_animation/") || lowPath.contains("/player_animations/");
        try {
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) {
                return JsonKind.NONE;
            }
            JsonObject root = parsed.getAsJsonObject();

            // 1. PlayerAnimator / Emotecraft формат: { "emote": { "moves": [...], "endTick": ... } }
            if (root.has("emote") && root.get("emote").isJsonObject()) {
                JsonObject em = root.getAsJsonObject("emote");
                if (em.has("moves") || em.has("endTick") || em.has("beginTick") || em.has("stopTick")) {
                    return JsonKind.PLAYER_ANIM;
                }
            }
            // 2. Канальный формат анимации игрока (formatVersion / bones + lengthTicks/endTick)
            if (root.has("bones") && root.get("bones").isJsonObject()
                    && !root.has("minecraft:geometry") && !root.has("elements")
                    && (root.has("lengthTicks") || root.has("endTick") || root.has("beginTick") || root.has("formatVersion"))) {
                return JsonKind.PLAYER_ANIM;
            }
            // 3. GeckoLib / Bedrock Geometry (.geo.json)
            if (root.has("minecraft:geometry") && (root.get("minecraft:geometry").isJsonArray() || root.get("minecraft:geometry").isJsonObject())) {
                return JsonKind.GEO_MODEL;
            }
            for (String key : root.keySet()) {
                if (key.startsWith("geometry.") && root.get(key).isJsonObject()) {
                    JsonObject gObj = root.getAsJsonObject(key);
                    if (gObj.has("bones") && gObj.get("bones").isJsonArray()) {
                        return JsonKind.GEO_MODEL;
                    }
                }
            }
            // 4. Bedrock / GeckoLib Animation ({ "animations": { "<name>": { "bones": ..., "animation_length": ... } } })
            if (root.has("animations") && root.get("animations").isJsonObject()) {
                JsonObject anims = root.getAsJsonObject("animations");
                boolean looksLikeAnimClips = false;
                boolean hasPlayerCamelBones = false;
                for (Map.Entry<String, JsonElement> e : anims.entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        JsonObject ao = e.getValue().getAsJsonObject();
                        if (ao.has("bones") || ao.has("animation_length") || ao.has("loop")) {
                            looksLikeAnimClips = true;
                        }
                        if (ao.has("bones") && ao.get("bones").isJsonObject()) {
                            JsonObject bones = ao.getAsJsonObject("bones");
                            if (bones.has("torso") || bones.has("rightArm") || bones.has("leftArm")
                                    || bones.has("rightLeg") || bones.has("leftLeg")
                                    || bones.has("rightItem") || bones.has("leftItem")) {
                                hasPlayerCamelBones = true;
                            }
                        }
                    }
                }
                if (looksLikeAnimClips) {
                    return (inPlayerAnimDir || hasPlayerCamelBones) ? JsonKind.PLAYER_ANIM : JsonKind.GEO_ANIM;
                }
            }
            // 5. Обычная Minecraft / Blockbench JSON-модель: "elements": [ { "from": [...], "to": [...] } ]
            if (root.has("elements") && root.get("elements").isJsonArray()) {
                JsonArray els = root.getAsJsonArray("elements");
                for (JsonElement el : els) {
                    if (el.isJsonObject()) {
                        JsonObject eo = el.getAsJsonObject();
                        if (eo.has("from") && eo.has("to")) {
                            return JsonKind.MC_MODEL;
                        }
                    }
                }
            }
            // 6. Наследующая Minecraft JSON-модель: "parent": "block/cube_all" | "item/generated" | "ns:block/..."
            if (root.has("parent") && root.get("parent").isJsonPrimitive()
                    && !root.has("variants") && !root.has("multipart") && !root.has("type")) {
                String parent = root.get("parent").getAsString().strip();
                if (!parent.isEmpty() && (root.has("textures") || root.has("display")
                        || parent.contains("block/") || parent.contains("item/") || parent.contains("builtin/")
                        || lowPath.contains("/models/"))) {
                    return JsonKind.MC_MODEL;
                }
            }
        } catch (Exception ignored) {
        }
        return JsonKind.NONE;
    }

    @Nullable
    private static Path resolveLocalResourceFile(String relPath) {
        String norm = relPath.replace('\\', '/');
        if (norm.startsWith("@")) norm = norm.substring(1);
        if (norm.startsWith("resources/")) {
            norm = norm.substring("resources/".length());
        }
        if (!norm.startsWith("assets/") && !norm.startsWith("fonts/")) {
            return null;
        }
        Path cacheRoot = ModPaths.cache();
        if (cacheRoot != null) {
            Path p = ResourceIndex.resolveCaseInsensitive(cacheRoot, norm);
            if (p != null) return p;
        }
        if (!ClientResources.isRemoteMultiplayer()) {
            Path resRoot = ModPaths.resources();
            if (resRoot != null) {
                Path p = ResourceIndex.resolveCaseInsensitive(resRoot, norm);
                if (p != null) return p;
            }
        }
        return null;
    }

    // =========================================================================
    // 2. Парсинг Minecraft / Blockbench JSON-модели с наследованием parent
    // =========================================================================

    @Nullable
    public static ParsedMcModel parseMcModel(String relPath, String jsonText) {
        if (jsonText == null || jsonText.isBlank()) return null;
        JsonElement parsed = JsonParser.parseString(jsonText);
        if (!parsed.isJsonObject()) return null;
        JsonObject root = parsed.getAsJsonObject();

        String modelSpec = deriveModelSpec(relPath);
        Map<String, String> mergedTextures = new LinkedHashMap<>();
        int[] texSize = {16, 16};
        List<JsonObject> chain = new ArrayList<>();
        chain.add(root);

        String directParent = root.has("parent") && root.get("parent").isJsonPrimitive()
                ? root.get("parent").getAsString().strip() : "";
        String curParent = directParent;
        int depth = 0;
        boolean isGeneratedItem = false;
        String builtinShape = null;

        while (!curParent.isEmpty() && depth < MAX_PARENT_DEPTH) {
            String lp = curParent.toLowerCase(Locale.ROOT);
            if (lp.equals("item/generated") || lp.equals("minecraft:item/generated")
                    || lp.equals("item/handheld") || lp.equals("minecraft:item/handheld")
                    || lp.equals("builtin/generated") || lp.equals("minecraft:builtin/generated")) {
                isGeneratedItem = true;
                break;
            }
            String parentText = readModelJsonText(curParent);
            if (parentText == null) {
                builtinShape = lp;
                break;
            }
            try {
                JsonElement pe = JsonParser.parseString(parentText);
                if (!pe.isJsonObject()) break;
                JsonObject po = pe.getAsJsonObject();
                chain.add(po);
                curParent = po.has("parent") && po.get("parent").isJsonPrimitive()
                        ? po.get("parent").getAsString().strip() : "";
            } catch (Exception e) {
                break;
            }
            depth++;
        }

        // Собираем текстуры и texture_size от самого дальнего родителя к дочерней модели (дочерняя переопределяет)
        JsonArray elementsArr = null;
        for (int i = chain.size() - 1; i >= 0; i--) {
            JsonObject obj = chain.get(i);
            if (obj.has("texture_size") && obj.get("texture_size").isJsonArray()) {
                JsonArray ts = obj.getAsJsonArray("texture_size");
                if (ts.size() >= 2) {
                    texSize[0] = Math.max(1, ts.get(0).getAsInt());
                    texSize[1] = Math.max(1, ts.get(1).getAsInt());
                }
            }
            if (obj.has("textures") && obj.get("textures").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("textures").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        mergedTextures.put(e.getKey(), e.getValue().getAsString().strip());
                    }
                }
            }
            if (obj.has("elements") && obj.get("elements").isJsonArray()) {
                elementsArr = obj.getAsJsonArray("elements");
            }
        }

        List<ElementCube> cubes = new ArrayList<>();
        if (elementsArr != null && !elementsArr.isEmpty()) {
            int idx = 0;
            for (JsonElement el : elementsArr) {
                if (!el.isJsonObject()) continue;
                JsonObject eo = el.getAsJsonObject();
                if (!eo.has("from") || !eo.has("to")) continue;
                String name = eo.has("name") && eo.get("name").isJsonPrimitive()
                        ? eo.get("name").getAsString() : ("cube_" + idx);
                float[] from = vec3(eo.get("from"), 0f);
                float[] to = vec3(eo.get("to"), 16f);
                float[] rotOrigin = null;
                String rotAxis = "y";
                float rotAngle = 0f;
                boolean rotRescale = false;
                if (eo.has("rotation") && eo.get("rotation").isJsonObject()) {
                    JsonObject ro = eo.getAsJsonObject("rotation");
                    rotAngle = ro.has("angle") && ro.get("angle").isJsonPrimitive() ? ro.get("angle").getAsFloat() : 0f;
                    rotAxis = ro.has("axis") && ro.get("axis").isJsonPrimitive()
                            ? ro.get("axis").getAsString().toLowerCase(Locale.ROOT) : "y";
                    rotOrigin = vec3(ro.get("origin"), 8f);
                    rotRescale = ro.has("rescale") && ro.get("rescale").isJsonPrimitive() && ro.get("rescale").getAsBoolean();
                }
                Map<FaceDir, FaceData> faces = new EnumMap<>(FaceDir.class);
                if (eo.has("faces") && eo.get("faces").isJsonObject()) {
                    JsonObject fo = eo.getAsJsonObject("faces");
                    for (Map.Entry<String, JsonElement> fe : fo.entrySet()) {
                        FaceDir dir = FaceDir.parse(fe.getKey());
                        if (dir == null || !fe.getValue().isJsonObject()) continue;
                        JsonObject fObj = fe.getValue().getAsJsonObject();
                        String tRef = fObj.has("texture") && fObj.get("texture").isJsonPrimitive()
                                ? fObj.get("texture").getAsString().strip() : "";
                        float[] uv = null;
                        if (fObj.has("uv") && fObj.get("uv").isJsonArray()) {
                            JsonArray ua = fObj.getAsJsonArray("uv");
                            if (ua.size() >= 4) {
                                uv = new float[]{
                                        ua.get(0).getAsFloat(), ua.get(1).getAsFloat(),
                                        ua.get(2).getAsFloat(), ua.get(3).getAsFloat()
                                };
                            }
                        }
                        if (uv == null) {
                            uv = defaultFaceUv(dir, from, to);
                        }
                        int uvRot = fObj.has("rotation") && fObj.get("rotation").isJsonPrimitive()
                                ? Math.floorMod(fObj.get("rotation").getAsInt(), 360) : 0;
                        faces.put(dir, new FaceData(tRef, uv, uvRot));
                    }
                }
                cubes.add(new ElementCube(name, from, to, rotOrigin, rotAxis, rotAngle, rotRescale, faces));
                idx++;
            }
        } else if (isGeneratedItem) {
            // Плоский предмет с layer0..layer2
            String layerTex = mergedTextures.containsKey("layer0") ? "#layer0"
                    : (mergedTextures.isEmpty() ? "" : "#" + mergedTextures.keySet().iterator().next());
            Map<FaceDir, FaceData> faces = new EnumMap<>(FaceDir.class);
            faces.put(FaceDir.NORTH, new FaceData(layerTex, new float[]{16f, 0f, 0f, 16f}, 0));
            faces.put(FaceDir.SOUTH, new FaceData(layerTex, new float[]{0f, 0f, 16f, 16f}, 0));
            cubes.add(new ElementCube("item_layer0", new float[]{0f, 0f, 7.6f}, new float[]{16f, 16f, 8.4f},
                    null, "y", 0f, false, faces));
        } else if (!mergedTextures.isEmpty() || builtinShape != null) {
            // Запасной полноразмерный куб для простых cube_all / cube_column / orientable без доступного родителя
            String anyKey = "#" + (mergedTextures.containsKey("all") ? "all"
                    : (mergedTextures.containsKey("side") ? "side"
                    : (mergedTextures.isEmpty() ? "all" : mergedTextures.keySet().iterator().next())));
            String topKey = mergedTextures.containsKey("top") ? "#top"
                    : (mergedTextures.containsKey("up") ? "#up"
                    : (mergedTextures.containsKey("end") ? "#end" : anyKey));
            String botKey = mergedTextures.containsKey("bottom") ? "#bottom"
                    : (mergedTextures.containsKey("down") ? "#down"
                    : (mergedTextures.containsKey("end") ? "#end" : topKey));
            String frontKey = mergedTextures.containsKey("front") ? "#front"
                    : (mergedTextures.containsKey("north") ? "#north" : anyKey);
            Map<FaceDir, FaceData> faces = new EnumMap<>(FaceDir.class);
            faces.put(FaceDir.NORTH, new FaceData(frontKey, new float[]{0, 0, 16, 16}, 0));
            faces.put(FaceDir.SOUTH, new FaceData(mergedTextures.containsKey("south") ? "#south" : anyKey, new float[]{0, 0, 16, 16}, 0));
            faces.put(FaceDir.EAST, new FaceData(mergedTextures.containsKey("east") ? "#east" : anyKey, new float[]{0, 0, 16, 16}, 0));
            faces.put(FaceDir.WEST, new FaceData(mergedTextures.containsKey("west") ? "#west" : anyKey, new float[]{0, 0, 16, 16}, 0));
            faces.put(FaceDir.UP, new FaceData(topKey, new float[]{0, 0, 16, 16}, 0));
            faces.put(FaceDir.DOWN, new FaceData(botKey, new float[]{0, 0, 16, 16}, 0));
            cubes.add(new ElementCube("cube", new float[]{0f, 0f, 0f}, new float[]{16f, 16f, 16f},
                    null, "y", 0f, false, faces));
        }

        if (cubes.isEmpty()) {
            return null;
        }
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (ElementCube c : cubes) {
            minX = Math.min(minX, Math.min(c.from[0], c.to[0]) / 16f);
            maxX = Math.max(maxX, Math.max(c.from[0], c.to[0]) / 16f);
            minY = Math.min(minY, Math.min(c.from[1], c.to[1]) / 16f);
            maxY = Math.max(maxY, Math.max(c.from[1], c.to[1]) / 16f);
            minZ = Math.min(minZ, Math.min(c.from[2], c.to[2]) / 16f);
            maxZ = Math.max(maxZ, Math.max(c.from[2], c.to[2]) / 16f);
        }
        float span = Math.max(1.0f, Math.max(maxY - Math.min(0f, minY), Math.max(maxX - minX, maxZ - minZ)));
        return new ParsedMcModel(modelSpec, directParent, texSize[0], texSize[1], mergedTextures, cubes, span);
    }

    /** Загружает и кэширует Minecraft / Blockbench JSON-модель по её spec (например {@code ns:block/chair} или {@code models/item/card.json}). */
    @Nullable
    public static ParsedMcModel resolveMcModel(@Nullable String rawSpec, String defaultFolder) {
        return resolveMcModel(rawSpec, defaultFolder, null);
    }

    /**
     * Загружает Minecraft / Blockbench JSON-модель с учётом {@code defaultNs} из директивы {@code namespace} скрипта.
     * Поддерживает полные пути {@code assets/<ns>/models/...}, {@code <ns>:models/block/...json},
     * {@code <ns>:block/...}, {@code <ns>:custom/...}, короткие имена без namespace и ванильные модели.
     */
    @Nullable
    public static ParsedMcModel resolveMcModel(@Nullable String rawSpec, String defaultFolder, @Nullable String defaultNs) {
        if (rawSpec == null || rawSpec.isBlank()) return null;
        String clean = normalizeModelInput(rawSpec);
        if (clean.isEmpty() || clean.endsWith(".geo.json")) return null;
        String effNs = (defaultNs == null || defaultNs.isBlank()) ? "scriptcraft" : defaultNs.strip().toLowerCase(Locale.ROOT);
        String cacheKey = clean + "|" + defaultFolder + "|" + effNs;
        long now = System.currentTimeMillis();
        CachedMcModel cached = MC_MODEL_CACHE.get(cacheKey);
        if (cached != null) {
            if (cached.model() != null || (now - cached.loadedAtMs()) < NEGATIVE_CACHE_TTL_MS) {
                return cached.model();
            }
        }

        List<String> candidates = new ArrayList<>();
        if (clean.contains(":")) {
            int c = clean.indexOf(':');
            String ns = clean.substring(0, c);
            String p = stripModelPrefixSuffix(clean.substring(c + 1));
            addUnique(candidates, ns + ":" + p);
            addUnique(candidates, ns + ":" + defaultFolder + "/" + p);
            addUnique(candidates, ns + ":block/" + p);
            addUnique(candidates, ns + ":custom/" + p);
            addUnique(candidates, ns + ":item/" + p);
        } else {
            String p = stripModelPrefixSuffix(clean);
            addUnique(candidates, effNs + ":" + p);
            addUnique(candidates, effNs + ":" + defaultFolder + "/" + p);
            addUnique(candidates, effNs + ":block/" + p);
            addUnique(candidates, effNs + ":custom/" + p);
            if (!"scriptcraft".equals(effNs)) {
                addUnique(candidates, "scriptcraft:" + p);
                addUnique(candidates, "scriptcraft:" + defaultFolder + "/" + p);
                addUnique(candidates, "scriptcraft:custom/" + p);
            }
            addUnique(candidates, "minecraft:" + p);
            addUnique(candidates, "minecraft:" + defaultFolder + "/" + p);
        }
        ParsedMcModel found = null;
        for (String cand : candidates) {
            String text = readModelJsonText(cand);
            if (text != null) {
                try {
                    ParsedMcModel parsed = parseMcModel(cand, text);
                    if (parsed != null && !parsed.elements().isEmpty()) {
                        found = parsed;
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        MC_MODEL_CACHE.put(cacheKey, new CachedMcModel(found, now));
        return found;
    }

    /**
     * Разрешает обычную (не-Geo) Minecraft JSON-модель блока так же, как это делает игра:
     * 1) если задан явный {@code explicitModelSpec} — грузит его (или его blockstate);
     * 2) иначе ищет {@code assets/<ns>/models/block/<path>.json}, {@code blockstates/<path>.json} (variants / multipart),
     *    {@code models/custom/<path>.json} и {@code models/<path>.json}.
     */
    @Nullable
    public static ParsedMcModel resolveBlockMcModel(@Nullable String fullBlockId, @Nullable String explicitModelSpec,
                                                    @Nullable String defaultNs) {
        String effNs = (defaultNs == null || defaultNs.isBlank()) ? "scriptcraft" : defaultNs.strip().toLowerCase(Locale.ROOT);
        if (explicitModelSpec != null && !explicitModelSpec.isBlank()) {
            ParsedMcModel explicit = resolveMcModel(explicitModelSpec, "block", effNs);
            if (explicit != null) return explicit;
            // Возможно, указан ID блока, у которого модель задана через blockstates/<id>.json
            String normExp = normalizeModelInput(explicitModelSpec);
            String bNs = effNs;
            String bPath = normExp;
            int col = normExp.indexOf(':');
            if (col > 0) {
                bNs = normExp.substring(0, col);
                bPath = normExp.substring(col + 1);
            }
            return resolveBlockstateModel(bNs, stripModelPrefixSuffix(bPath));
        }
        if (fullBlockId == null || fullBlockId.isBlank()) return null;
        String cleanId = fullBlockId.strip().toLowerCase(Locale.ROOT);
        String ns = effNs;
        String path = cleanId;
        int col = cleanId.indexOf(':');
        if (col > 0) {
            ns = cleanId.substring(0, col);
            path = cleanId.substring(col + 1);
        }
        String cacheKey = "blkauto:" + ns + ":" + path;
        long now = System.currentTimeMillis();
        CachedMcModel cached = MC_MODEL_CACHE.get(cacheKey);
        if (cached != null) {
            if (cached.model() != null || (now - cached.loadedAtMs()) < NEGATIVE_CACHE_TTL_MS) {
                return cached.model();
            }
        }
        // 1) Прямая модель assets/<ns>/models/block/<path>.json
        ParsedMcModel found = loadParsedDirect(ns + ":block/" + path);
        // 2) Blockstate assets/<ns>/blockstates/<path>.json (как в JsonModelHitboxExtractor!)
        if (found == null) {
            found = resolveBlockstateModel(ns, path);
        }
        // 3) Кастомная папка assets/<ns>/models/custom/<path>.json или models/<path>.json
        if (found == null) {
            found = loadParsedDirect(ns + ":custom/" + path);
        }
        if (found == null) {
            found = loadParsedDirect(ns + ":" + path);
        }
        MC_MODEL_CACHE.put(cacheKey, new CachedMcModel(found, now));
        return found;
    }

    @Nullable
    private static ParsedMcModel loadParsedDirect(String modelRef) {
        String text = readModelJsonText(modelRef);
        if (text == null) return null;
        try {
            ParsedMcModel parsed = parseMcModel(modelRef, text);
            if (parsed != null && !parsed.elements().isEmpty()) {
                return parsed;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @Nullable
    private static ParsedMcModel resolveBlockstateModel(String ns, String path) {
        if (ns == null || ns.isBlank() || path == null || path.isBlank()) return null;
        String bsText = readBlockstateJsonText(ns, path);
        if (bsText == null) return null;
        try {
            JsonObject root = JsonParser.parseString(bsText).getAsJsonObject();
            JsonObject chosen = null;
            if (root.has("variants") && root.get("variants").isJsonObject()) {
                JsonObject vars = root.getAsJsonObject("variants");
                for (String k : new String[]{"facing=north", "", "facing=north,part=0"}) {
                    if (vars.has(k)) {
                        chosen = firstVariantObject(vars.get(k));
                        if (chosen != null) break;
                    }
                }
                if (chosen == null) {
                    for (Map.Entry<String, JsonElement> e : vars.entrySet()) {
                        if (e.getKey().contains("facing=north") || !e.getKey().contains("facing=")) {
                            chosen = firstVariantObject(e.getValue());
                            if (chosen != null) break;
                        }
                    }
                }
                if (chosen == null) {
                    for (Map.Entry<String, JsonElement> e : vars.entrySet()) {
                        chosen = firstVariantObject(e.getValue());
                        if (chosen != null) break;
                    }
                }
            } else if (root.has("multipart") && root.get("multipart").isJsonArray()) {
                JsonArray mp = root.getAsJsonArray("multipart");
                if (!mp.isEmpty() && mp.get(0).isJsonObject()) {
                    JsonObject part0 = mp.get(0).getAsJsonObject();
                    if (part0.has("apply")) {
                        chosen = firstVariantObject(part0.get("apply"));
                    }
                }
            }
            if (chosen != null && chosen.has("model") && chosen.get("model").isJsonPrimitive()) {
                String ref = chosen.get("model").getAsString().strip();
                return resolveMcModel(ref, "block", ns);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @Nullable
    private static JsonObject firstVariantObject(@Nullable JsonElement el) {
        if (el == null) return null;
        if (el.isJsonObject()) return el.getAsJsonObject();
        if (el.isJsonArray()) {
            JsonArray arr = el.getAsJsonArray();
            if (!arr.isEmpty() && arr.get(0).isJsonObject()) {
                return arr.get(0).getAsJsonObject();
            }
        }
        return null;
    }

    /**
     * Подбирает реальную текстуру обычного блока (учитывая {@code texture:}, namespace скрипта и
     * автоматический путь {@code assets/<ns>/textures/block/<path>.png}), чтобы превью не падало в камень.
     */
    @Nullable
    public static String resolveBlockTextureSpec(@Nullable String fullBlockId, @Nullable String explicitTexSpec,
                                                 @Nullable String defaultNs) {
        String effNs = (defaultNs == null || defaultNs.isBlank()) ? "scriptcraft" : defaultNs.strip().toLowerCase(Locale.ROOT);
        if (explicitTexSpec != null && !explicitTexSpec.isBlank()) {
            String norm = normalizeTextureInput(explicitTexSpec, effNs, "block");
            if (!norm.isEmpty()) return norm;
        }
        if (fullBlockId == null || fullBlockId.isBlank()) return null;
        String cleanId = fullBlockId.strip().toLowerCase(Locale.ROOT);
        String ns = effNs;
        String path = cleanId;
        int col = cleanId.indexOf(':');
        if (col > 0) {
            ns = cleanId.substring(0, col);
            path = cleanId.substring(col + 1);
        }
        String candidate = ns + ":block/" + path;
        if (hasTextureAsset(ns, "block/" + path) || hasTextureAsset(ns, path)) {
            return candidate;
        }
        return null;
    }

    /** Создаёт копию модели с переопределённой базовой текстурой (для {@code texture:} на стандартных кубах). */
    public static ParsedMcModel withTextureOverride(ParsedMcModel base, String textureRef) {
        if (base == null || textureRef == null || textureRef.isBlank()) return base;
        Map<String, String> nextTex = new LinkedHashMap<>(base.textures());
        nextTex.put("all", textureRef);
        if (nextTex.containsKey("particle")) nextTex.put("particle", textureRef);
        return new ParsedMcModel(base.modelSpec(), base.parentSpec(), base.texWidth(), base.texHeight(),
                nextTex, base.elements(), base.visibleBoundsHeight());
    }

    /**
     * Вычисляет реальные 3D-хитбоксы всех элементов JSON-модели в координатах вьюпорта
     * ({@code X/Z: -0.5..0.5, Y: 0..1}) — для точного отображения {@code hitbox: auto} в редакторе блоков.
     */
    public static List<float[]> computeModelHitboxes(@Nullable ParsedMcModel model) {
        List<float[]> out = new ArrayList<>();
        if (model == null || model.elements() == null || model.elements().isEmpty()) return out;
        Vector4f vModel = new Vector4f();
        for (ElementCube c : model.elements()) {
            float x1 = Math.min(c.from()[0], c.to()[0]) / 16f - 0.5f;
            float y1 = Math.min(c.from()[1], c.to()[1]) / 16f;
            float z1 = Math.min(c.from()[2], c.to()[2]) / 16f - 0.5f;
            float x2 = Math.max(c.from()[0], c.to()[0]) / 16f - 0.5f;
            float y2 = Math.max(c.from()[1], c.to()[1]) / 16f;
            float z2 = Math.max(c.from()[2], c.to()[2]) / 16f - 0.5f;

            if (c.rotOrigin() != null && Math.abs(c.rotAngle()) > 1e-4f) {
                Matrix4f localMat = new Matrix4f().identity();
                float ox = c.rotOrigin()[0] / 16f - 0.5f;
                float oy = c.rotOrigin()[1] / 16f;
                float oz = c.rotOrigin()[2] / 16f - 0.5f;
                localMat.translate(ox, oy, oz);
                float rad = (float) Math.toRadians(c.rotAngle());
                switch (c.rotAxis()) {
                    case "x" -> localMat.rotateX(rad);
                    case "z" -> localMat.rotateZ(rad);
                    default -> localMat.rotateY(rad);
                }
                if (c.rotRescale()) {
                    float absA = Math.abs(c.rotAngle());
                    float sc = Math.abs(absA - 22.5f) < 1f ? (float) (1.0 / Math.cos(Math.toRadians(22.5)))
                            : (Math.abs(absA - 45f) < 1f ? (float) Math.sqrt(2.0) : 1f);
                    if (sc != 1f) {
                        switch (c.rotAxis()) {
                            case "x" -> localMat.scale(1f, sc, sc);
                            case "z" -> localMat.scale(sc, sc, 1f);
                            default -> localMat.scale(sc, 1f, sc);
                        }
                    }
                }
                localMat.translate(-ox, -oy, -oz);

                float bx1 = Float.POSITIVE_INFINITY, by1 = Float.POSITIVE_INFINITY, bz1 = Float.POSITIVE_INFINITY;
                float bx2 = Float.NEGATIVE_INFINITY, by2 = Float.NEGATIVE_INFINITY, bz2 = Float.NEGATIVE_INFINITY;
                float[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
                for (float vx : xs) {
                    for (float vy : ys) {
                        for (float vz : zs) {
                            vModel.set(vx, vy, vz, 1f).mul(localMat);
                            if (vModel.x < bx1) bx1 = vModel.x;
                            if (vModel.y < by1) by1 = vModel.y;
                            if (vModel.z < bz1) bz1 = vModel.z;
                            if (vModel.x > bx2) bx2 = vModel.x;
                            if (vModel.y > by2) by2 = vModel.y;
                            if (vModel.z > bz2) bz2 = vModel.z;
                        }
                    }
                }
                if (bx1 <= bx2 && by1 <= by2 && bz1 <= bz2) {
                    out.add(new float[]{bx1, by1, bz1, bx2, by2, bz2});
                }
            } else {
                out.add(new float[]{x1, y1, z1, x2, y2, z2});
            }
        }
        return out;
    }

    private static String normalizeModelInput(String raw) {
        String s = raw.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (s.startsWith("@")) s = s.substring(1);
        if (s.startsWith("resources/")) s = s.substring("resources/".length());
        if (s.startsWith("assets/")) {
            String rest = s.substring("assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                s = rest.substring(0, sl) + ":" + rest.substring(sl + 1);
            }
        }
        return s;
    }

    private static String stripModelPrefixSuffix(String p) {
        String s = p;
        if (s.startsWith("models/")) s = s.substring("models/".length());
        if (s.endsWith(".json")) s = s.substring(0, s.length() - 5);
        return s;
    }

    private static String normalizeTextureInput(String raw, String defaultNs, String defaultFolder) {
        String s = raw.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (s.startsWith("@")) s = s.substring(1);
        if (s.startsWith("resources/")) s = s.substring("resources/".length());
        if (s.startsWith("assets/")) {
            String rest = s.substring("assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                s = rest.substring(0, sl) + ":" + rest.substring(sl + 1);
            }
        }
        String ns = defaultNs;
        String body = s;
        int col = s.indexOf(':');
        if (col > 0) {
            ns = s.substring(0, col);
            body = s.substring(col + 1);
        }
        if (body.startsWith("textures/")) body = body.substring("textures/".length());
        if (body.endsWith(".png")) body = body.substring(0, body.length() - 4);
        if (body.isEmpty()) return "";
        if (!body.contains("/")) {
            if (hasTextureAsset(ns, defaultFolder + "/" + body)) return ns + ":" + defaultFolder + "/" + body;
            if (hasTextureAsset(ns, body)) return ns + ":" + body;
            return ns + ":" + defaultFolder + "/" + body;
        }
        return ns + ":" + body;
    }

    private static boolean hasTextureAsset(String ns, String subPath) {
        String rel = "assets/" + ns + "/textures/" + subPath + ".png";
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()
                && com.scriptcraft.resources.ClientResourceVault.exists(rel)) {
            return true;
        }
        Path cacheRoot = ModPaths.cache();
        if (cacheRoot != null && ResourceIndex.resolveCaseInsensitive(cacheRoot, rel) != null) {
            return true;
        }
        if (!ClientResources.isRemoteMultiplayer()) {
            Path resRoot = ModPaths.resources();
            if (resRoot != null && ResourceIndex.resolveCaseInsensitive(resRoot, rel) != null) {
                return true;
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getResourceManager() != null) {
            ResourceLocation rl = ResourceLocation.tryParse(ns + ":textures/" + subPath + ".png");
            if (rl != null && mc.getResourceManager().getResource(rl).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private static void addUnique(List<String> list, String v) {
        if (v != null && !v.isBlank() && !list.contains(v)) {
            list.add(v);
        }
    }

    /** Создаёт 3D-модель стандартной формы блока ({@code cube/slab/vertical_slab/stairs/pane/slope}) с указанной текстурой. */
    public static ParsedMcModel syntheticBlockShape(String shape, @Nullable String textureRef) {
        String tex = (textureRef == null || textureRef.isBlank()) ? "minecraft:block/stone" : textureRef.strip();
        Map<String, String> textures = new LinkedHashMap<>();
        textures.put("all", tex);
        List<ElementCube> cubes = new ArrayList<>();
        String sh = shape == null ? "cube" : shape.strip().toLowerCase(Locale.ROOT);
        switch (sh) {
            case "slab" -> cubes.add(makeBoxCube("slab", 0, 0, 0, 16, 8, 16));
            case "vertical_slab" -> cubes.add(makeBoxCube("vertical_slab", 0, 0, 0, 8, 16, 16));
            case "pane" -> cubes.add(makeBoxCube("pane", 7, 0, 0, 9, 16, 16));
            case "stairs" -> {
                cubes.add(makeBoxCube("base", 0, 0, 0, 16, 8, 16));
                cubes.add(makeBoxCube("step", 0, 8, 8, 16, 16, 16));
            }
            case "slope" -> {
                cubes.add(makeBoxCube("s1", 0, 0, 0, 16, 4, 16));
                cubes.add(makeBoxCube("s2", 0, 4, 4, 16, 8, 16));
                cubes.add(makeBoxCube("s3", 0, 8, 8, 16, 12, 16));
                cubes.add(makeBoxCube("s4", 0, 12, 12, 16, 16, 16));
            }
            default -> cubes.add(makeBoxCube("cube", 0, 0, 0, 16, 16, 16));
        }
        return new ParsedMcModel("synthetic:" + sh, "block/cube_all", 16, 16, textures, cubes, 1.0f);
    }

    private static ElementCube makeBoxCube(String name, float x1, float y1, float z1, float x2, float y2, float z2) {
        Map<FaceDir, FaceData> faces = new EnumMap<>(FaceDir.class);
        faces.put(FaceDir.NORTH, new FaceData("#all", new float[]{16 - x2, 16 - y2, 16 - x1, 16 - y1}, 0));
        faces.put(FaceDir.SOUTH, new FaceData("#all", new float[]{x1, 16 - y2, x2, 16 - y1}, 0));
        faces.put(FaceDir.WEST, new FaceData("#all", new float[]{z1, 16 - y2, z2, 16 - y1}, 0));
        faces.put(FaceDir.EAST, new FaceData("#all", new float[]{16 - z2, 16 - y2, 16 - z1, 16 - y1}, 0));
        faces.put(FaceDir.UP, new FaceData("#all", new float[]{x1, z1, x2, z2}, 0));
        faces.put(FaceDir.DOWN, new FaceData("#all", new float[]{x1, 16 - z2, x2, 16 - z1}, 0));
        return new ElementCube(name, new float[]{x1, y1, z1}, new float[]{x2, y2, z2}, null, "y", 0f, false, faces);
    }

    public static String deriveModelSpec(String relPath) {
        String p = relPath.replace('\\', '/');
        if (p.startsWith("@")) p = p.substring(1);
        if (p.startsWith("resources/assets/")) {
            String rest = p.substring("resources/assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) {
                String ns = rest.substring(0, sl).toLowerCase(Locale.ROOT);
                String sub = rest.substring(sl + 1).toLowerCase(Locale.ROOT);
                if (sub.startsWith("models/")) sub = sub.substring("models/".length());
                if (sub.endsWith(".json")) sub = sub.substring(0, sub.length() - 5);
                return ns + ":" + sub;
            }
        }
        return "scriptcraft:model";
    }

    @Nullable
    private static String readBlockstateJsonText(String ns, String path) {
        String relAsset = "assets/" + ns + "/blockstates/" + path + ".json";
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            String txt = com.scriptcraft.resources.ClientResourceVault.readString(relAsset);
            if (txt != null) return txt;
        }
        Path cacheRoot = ModPaths.cache();
        if (cacheRoot != null) {
            Path p = ResourceIndex.resolveCaseInsensitive(cacheRoot, relAsset);
            if (p != null) {
                try { return Files.readString(p, StandardCharsets.UTF_8); } catch (Exception ignored) {}
            }
        }
        if (!ClientResources.isRemoteMultiplayer()) {
            Path resRoot = ModPaths.resources();
            if (resRoot != null) {
                Path p = ResourceIndex.resolveCaseInsensitive(resRoot, relAsset);
                if (p != null) {
                    try { return Files.readString(p, StandardCharsets.UTF_8); } catch (Exception ignored) {}
                }
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getResourceManager() != null) {
            ResourceLocation rl = ResourceLocation.tryParse(ns + ":blockstates/" + path + ".json");
            if (rl != null) {
                Optional<Resource> opt = mc.getResourceManager().getResource(rl);
                if (opt.isPresent()) {
                    try (InputStream is = opt.get().open()) {
                        return new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private static String readModelJsonText(String modelRef) {
        if (modelRef == null || modelRef.isBlank()) return null;
        String clean = normalizeModelInput(modelRef);
        String ns = "minecraft";
        String path = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            ns = clean.substring(0, colon);
            path = clean.substring(colon + 1);
        }
        if (path.startsWith("models/")) path = path.substring("models/".length());
        if (path.endsWith(".json")) path = path.substring(0, path.length() - 5);

        String relAsset = "assets/" + ns + "/models/" + path + ".json";
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            String txt = com.scriptcraft.resources.ClientResourceVault.readString(relAsset);
            if (txt != null) return txt;
        }
        // 1) Клиентский кэш сервера (всегда приоритетнее)
        Path cacheRoot = ModPaths.cache();
        if (cacheRoot != null) {
            Path p = ResourceIndex.resolveCaseInsensitive(cacheRoot, relAsset);
            if (p != null) {
                try { return Files.readString(p, StandardCharsets.UTF_8); } catch (Exception ignored) {}
            }
        }
        // 2) Локальные resources/ (в одиночной игре)
        if (!ClientResources.isRemoteMultiplayer()) {
            Path resRoot = ModPaths.resources();
            if (resRoot != null) {
                Path p = ResourceIndex.resolveCaseInsensitive(resRoot, relAsset);
                if (p != null) {
                    try { return Files.readString(p, StandardCharsets.UTF_8); } catch (Exception ignored) {}
                }
            }
        }
        // 3) Встроенные ресурсы Minecraft и установленных модов
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getResourceManager() != null) {
            ResourceLocation rl = ResourceLocation.tryParse(ns + ":models/" + path + ".json");
            if (rl != null) {
                Optional<Resource> opt = mc.getResourceManager().getResource(rl);
                if (opt.isPresent()) {
                    try (InputStream is = opt.get().open()) {
                        return new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return null;
    }

    public static ResourceLocation resolveTextureRef(ParsedMcModel model, String rawRef) {
        String resolved = rawRef == null ? "" : rawRef.strip();
        int guard = 0;
        while (resolved.startsWith("#") && guard < 8) {
            String key = resolved.substring(1);
            String next = model.textures.get(key);
            if (next == null || next.isBlank()) {
                resolved = "";
                break;
            }
            resolved = next.strip();
            guard++;
        }
        if (resolved.isEmpty()) {
            return MISSING_FALLBACK_TEX;
        }
        String modelNs = "";
        if (model != null && model.modelSpec != null && model.modelSpec.contains(":")) {
            String candidateNs = model.modelSpec.substring(0, model.modelSpec.indexOf(':')).toLowerCase(Locale.ROOT);
            if (!candidateNs.isEmpty() && !"synthetic".equals(candidateNs) && !"minecraft".equals(candidateNs)) {
                modelNs = candidateNs;
            }
        }
        String clean = normalizeModelInput(resolved);
        String cacheKey = clean + "|" + modelNs;
        ResourceLocation cached = RESOLVED_TEX_CACHE.get(cacheKey);
        if (cached != null) return cached;

        List<String> nsToTry = new ArrayList<>();
        String path = clean;
        int colon = clean.indexOf(':');
        if (colon > 0) {
            nsToTry.add(clean.substring(0, colon));
            path = clean.substring(colon + 1);
        } else {
            if (!modelNs.isEmpty()) nsToTry.add(modelNs);
            nsToTry.add("minecraft");
            if (!"scriptcraft".equals(modelNs)) nsToTry.add("scriptcraft");
        }
        if (path.startsWith("textures/")) path = path.substring("textures/".length());
        if (path.endsWith(".png")) path = path.substring(0, path.length() - 4);

        for (String ns : nsToTry) {
            String[] relCandidates = path.contains("/")
                    ? new String[]{
                            "assets/" + ns + "/textures/" + path + ".png",
                            "assets/" + ns + "/textures/block/" + path + ".png",
                            "assets/" + ns + "/textures/item/" + path + ".png"
                    }
                    : new String[]{
                            "assets/" + ns + "/textures/block/" + path + ".png",
                            "assets/" + ns + "/textures/item/" + path + ".png",
                            "assets/" + ns + "/textures/" + path + ".png"
                    };
            for (String relTex : relCandidates) {
                ResourceLocation dyn = ClientResources.ensureDynamicTextureFromPath(relTex, null);
                if (dyn != null) {
                    RESOLVED_TEX_CACHE.put(cacheKey, dyn);
                    return dyn;
                }
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getResourceManager() != null) {
            for (String ns : nsToTry) {
                String[] vanCandidates = path.contains("/")
                        ? new String[]{ns + ":textures/" + path + ".png", ns + ":textures/block/" + path + ".png", ns + ":textures/item/" + path + ".png"}
                        : new String[]{ns + ":textures/block/" + path + ".png", ns + ":textures/item/" + path + ".png", ns + ":textures/" + path + ".png"};
                for (String vc : vanCandidates) {
                    ResourceLocation vanilla = ResourceLocation.tryParse(vc);
                    if (vanilla != null && mc.getResourceManager().getResource(vanilla).isPresent()) {
                        RESOLVED_TEX_CACHE.put(cacheKey, vanilla);
                        return vanilla;
                    }
                }
            }
        }
        return MISSING_FALLBACK_TEX;
    }

    // =========================================================================
    // 3. 3D-рендеринг Minecraft JSON-модели + сбор экранных AABB для клика/hitbox
    // =========================================================================

    public static void renderMcModel(ParsedMcModel model, PoseStack pose, MultiBufferSource buffers,
                                     int light, int overlay, @Nullable List<CubeBoundsHit> outHits) {
        renderMcModel(model, pose, buffers, light, overlay, outHits, 1f, 1f, 1f);
    }

    public static void renderMcModel(ParsedMcModel model, PoseStack pose, MultiBufferSource buffers,
                                     int light, int overlay, @Nullable List<CubeBoundsHit> outHits,
                                     float rTint, float gTint, float bTint) {
        if (model == null || model.elements == null || model.elements.isEmpty()) return;
        Map<ResourceLocation, List<Runnable>> batchedByTex = new LinkedHashMap<>();
        Matrix4f baseScreenMat = outHits != null ? new Matrix4f(pose.last().pose()) : null;
        Vector4f vModel = outHits != null ? new Vector4f() : null;
        Vector4f vScreen = outHits != null ? new Vector4f() : null;

        for (int ci = 0; ci < model.elements.size(); ci++) {
            ElementCube c = model.elements.get(ci);

            // Преобразуем Blockbench [0..16] в центрированные координаты вьюпорта [-0.5..0.5, 0..1, -0.5..0.5]
            // (ось X в Minecraft JSON: 0=West (-0.5), 16=East (+0.5); Y: 0..1; Z: 0=North (-0.5), 16=South (+0.5))
            float x1 = Math.min(c.from[0], c.to[0]) / 16f - 0.5f;
            float y1 = Math.min(c.from[1], c.to[1]) / 16f;
            float z1 = Math.min(c.from[2], c.to[2]) / 16f - 0.5f;
            float x2 = Math.max(c.from[0], c.to[0]) / 16f - 0.5f;
            float y2 = Math.max(c.from[1], c.to[1]) / 16f;
            float z2 = Math.max(c.from[2], c.to[2]) / 16f - 0.5f;

            Matrix4f localMat = new Matrix4f().identity();
            if (c.rotOrigin != null && Math.abs(c.rotAngle) > 1e-4f) {
                float ox = c.rotOrigin[0] / 16f - 0.5f;
                float oy = c.rotOrigin[1] / 16f;
                float oz = c.rotOrigin[2] / 16f - 0.5f;
                localMat.translate(ox, oy, oz);
                float rad = (float) Math.toRadians(c.rotAngle);
                switch (c.rotAxis) {
                    case "x" -> localMat.rotateX(rad);
                    case "z" -> localMat.rotateZ(rad);
                    default -> localMat.rotateY(rad);
                }
                if (c.rotRescale) {
                    float absA = Math.abs(c.rotAngle);
                    float sc = Math.abs(absA - 22.5f) < 1f ? (float) (1.0 / Math.cos(Math.toRadians(22.5)))
                            : (Math.abs(absA - 45f) < 1f ? (float) Math.sqrt(2.0) : 1f);
                    if (sc != 1f) {
                        switch (c.rotAxis) {
                            case "x" -> localMat.scale(1f, sc, sc);
                            case "z" -> localMat.scale(sc, sc, 1f);
                            default -> localMat.scale(sc, 1f, sc);
                        }
                    }
                }
                localMat.translate(-ox, -oy, -oz);
            }

            // Собираем AABB и экранный bbox куба для 3D-пикинга и hitbox (только если outHits передан)
            if (outHits != null) {
                float bx1 = Float.POSITIVE_INFINITY, by1 = Float.POSITIVE_INFINITY, bz1 = Float.POSITIVE_INFINITY;
                float bx2 = Float.NEGATIVE_INFINITY, by2 = Float.NEGATIVE_INFINITY, bz2 = Float.NEGATIVE_INFINITY;
                float sx1 = Float.POSITIVE_INFINITY, sy1 = Float.POSITIVE_INFINITY;
                float sx2 = Float.NEGATIVE_INFINITY, sy2 = Float.NEGATIVE_INFINITY;
                float depthSum = 0f;
                float[] xs = {x1, x2}, ys = {y1, y2}, zs = {z1, z2};
                for (float vx : xs) {
                    for (float vy : ys) {
                        for (float vz : zs) {
                            vModel.set(vx, vy, vz, 1f).mul(localMat);
                            if (vModel.x < bx1) bx1 = vModel.x;
                            if (vModel.y < by1) by1 = vModel.y;
                            if (vModel.z < bz1) bz1 = vModel.z;
                            if (vModel.x > bx2) bx2 = vModel.x;
                            if (vModel.y > by2) by2 = vModel.y;
                            if (vModel.z > bz2) bz2 = vModel.z;

                            vScreen.set(vModel).mul(baseScreenMat);
                            if (vScreen.x < sx1) sx1 = vScreen.x;
                            if (vScreen.y < sy1) sy1 = vScreen.y;
                            if (vScreen.x > sx2) sx2 = vScreen.x;
                            if (vScreen.y > sy2) sy2 = vScreen.y;
                            depthSum += vScreen.z;
                        }
                    }
                }
                outHits.add(new CubeBoundsHit(ci, c.name, sx1, sy1, sx2, sy2, depthSum / 8f,
                        bx1, by1, bz1, bx2, by2, bz2));
            }

            // Регистрируем отрисовку каждой грани с группировкой по текстуре
            final Matrix4f cubeMat = new Matrix4f(pose.last().pose()).mul(localMat);
            final Matrix3f cubeNorm = new Matrix3f(pose.last().normal()).mul(new Matrix3f(localMat));
            for (Map.Entry<FaceDir, FaceData> fe : c.faces.entrySet()) {
                FaceDir dir = fe.getKey();
                FaceData fd = fe.getValue();
                ResourceLocation tex = resolveTextureRef(model, fd.textureRef);
                float[] uv = fd.uv;
                int uvRot = fd.uvRotation;
                batchedByTex.computeIfAbsent(tex, k -> new ArrayList<>()).add(() -> {
                    VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(tex));
                    emitFace(vc, cubeMat, cubeNorm, dir, x1, y1, z1, x2, y2, z2, uv, uvRot, light, overlay, rTint, gTint, bTint);
                });
            }
        }

        for (List<Runnable> draws : batchedByTex.values()) {
            for (Runnable r : draws) {
                r.run();
            }
        }
    }

    private static void emitFace(VertexConsumer vc, Matrix4f mat, Matrix3f normMat, FaceDir dir,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float[] uv, int uvRot, int light, int overlay,
                                 float rTint, float gTint, float bTint) {
        // 4 вершины грани в порядке: top-left, bottom-left, bottom-right, top-right (глядя снаружи на грань)
        float[][] pts;
        float nx, ny, nz;
        float shade;
        switch (dir) {
            case NORTH -> { // -Z
                pts = new float[][]{{x2, y2, z1}, {x2, y1, z1}, {x1, y1, z1}, {x1, y2, z1}};
                nx = 0; ny = 0; nz = -1; shade = 0.85f;
            }
            case SOUTH -> { // +Z
                pts = new float[][]{{x1, y2, z2}, {x1, y1, z2}, {x2, y1, z2}, {x2, y2, z2}};
                nx = 0; ny = 0; nz = 1; shade = 0.85f;
            }
            case WEST -> { // -X
                pts = new float[][]{{x1, y2, z1}, {x1, y1, z1}, {x1, y1, z2}, {x1, y2, z2}};
                nx = -1; ny = 0; nz = 0; shade = 0.72f;
            }
            case EAST -> { // +X
                pts = new float[][]{{x2, y2, z2}, {x2, y1, z2}, {x2, y1, z1}, {x2, y2, z1}};
                nx = 1; ny = 0; nz = 0; shade = 0.72f;
            }
            case UP -> { // +Y
                pts = new float[][]{{x1, y2, z1}, {x1, y2, z2}, {x2, y2, z2}, {x2, y2, z1}};
                nx = 0; ny = 1; nz = 0; shade = 1.0f;
            }
            case DOWN -> { // -Y
                pts = new float[][]{{x1, y1, z2}, {x1, y1, z1}, {x2, y1, z1}, {x2, y1, z2}};
                nx = 0; ny = -1; nz = 0; shade = 0.58f;
            }
            default -> {
                return;
            }
        }
        float u0 = uv[0] / 16f;
        float v0 = uv[1] / 16f;
        float u1 = uv[2] / 16f;
        float v1 = uv[3] / 16f;
        float[][] uvs = {{u0, v0}, {u0, v1}, {u1, v1}, {u1, v0}};
        int rotSteps = Math.floorMod(uvRot / 90, 4);

        Vector3f nVec = new Vector3f(nx, ny, nz).mul(normMat);
        if (nVec.lengthSquared() > 1e-6f) nVec.normalize();
        Vector4f pVec = new Vector4f();

        for (int i = 0; i < 4; i++) {
            float[] p = pts[i];
            float[] t = uvs[(i + rotSteps) & 3];
            pVec.set(p[0], p[1], p[2], 1f).mul(mat);
            vc.vertex(pVec.x, pVec.y, pVec.z)
                    .color(Math.min(1f, shade * rTint), Math.min(1f, shade * gTint), Math.min(1f, shade * bTint), 1f)
                    .uv(t[0], t[1])
                    .overlayCoords(overlay)
                    .uv2(light)
                    .normal(nVec.x, nVec.y, nVec.z)
                    .endVertex();
        }
    }

    private static float[] defaultFaceUv(FaceDir dir, float[] from, float[] to) {
        return switch (dir) {
            case NORTH -> new float[]{16f - to[0], 16f - to[1], 16f - from[0], 16f - from[1]};
            case SOUTH -> new float[]{from[0], 16f - to[1], to[0], 16f - from[1]};
            case WEST -> new float[]{from[2], 16f - to[1], to[2], 16f - from[1]};
            case EAST -> new float[]{16f - to[2], 16f - to[1], 16f - from[2], 16f - from[1]};
            case UP -> new float[]{from[0], from[2], to[0], to[2]};
            case DOWN -> new float[]{from[0], 16f - to[2], to[0], 16f - from[2]};
        };
    }

    private static float[] vec3(@Nullable JsonElement el, float def) {
        if (el != null && el.isJsonArray()) {
            JsonArray a = el.getAsJsonArray();
            if (a.size() >= 3) {
                return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
            }
        }
        return new float[]{def, def, def};
    }
}
