package com.scriptcraft.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.script.parser.BlockDefinition;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Извлекает точный VoxelShape-хитбокс из обычных Minecraft JSON-моделей блоков (elements + rotation + parent).
 * Поддерживает модели, выходящие за границы одного блока (-16..32 в Blockbench), и поворот по facing блока.
 */
public final class JsonModelHitboxExtractor {
    private static final int MAX_PARENT_DEPTH = 8;
    private static final Map<String, GeoHitboxExtractor.ModelLayout> CACHE = new ConcurrentHashMap<>();

    private JsonModelHitboxExtractor() {
    }

    public static void invalidateCache() {
        CACHE.clear();
    }

    public static GeoHitboxExtractor.ModelLayout layoutFor(@Nullable BlockDefinition def, Direction facing) {
        return layoutFor(def, facing, 0);
    }

    public static GeoHitboxExtractor.ModelLayout layoutFor(@Nullable BlockDefinition def, Direction facing, int roll) {
        if (def == null || def.isGeo()) {
            return GeoHitboxExtractor.ModelLayout.FULL_BLOCK;
        }
        String modelRef = !def.customModel().isEmpty()
                ? def.customModel()
                : (def.namespace() + ":block/" + def.path());
        Direction dir = def.rotatable() ? facing : Direction.NORTH;
        int r = Math.floorMod(roll, 4);
        String key = modelRef + "|" + dir.getName() + "|" + r;
        return CACHE.computeIfAbsent(key, k -> computeLayout(modelRef, dir, r));
    }

    private static GeoHitboxExtractor.ModelLayout computeLayout(String modelRef, Direction facing, int roll) {
        JsonArray elements = resolveElements(modelRef, 0);
        if (elements == null || elements.isEmpty()) {
            return GeoHitboxExtractor.ModelLayout.FULL_BLOCK;
        }
        boolean hasUnrotated = false;
        for (JsonElement el : elements) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            float angle = 0f;
            if (obj.has("rotation") && obj.get("rotation").isJsonObject()) {
                JsonObject rot = obj.getAsJsonObject("rotation");
                angle = rot.has("angle") ? rot.get("angle").getAsFloat() : 0f;
            }
            if (Math.abs(angle) <= 1e-4f) {
                hasUnrotated = true;
                break;
            }
        }

        List<AABB> worldBoxes = new ArrayList<>();
        for (JsonElement el : elements) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            float[] from = vec3(obj.get("from"), 0f);
            float[] to = vec3(obj.get("to"), 16f);

            float rawDx = Math.abs(to[0] - from[0]);
            float rawDy = Math.abs(to[1] - from[1]);
            float rawDz = Math.abs(to[2] - from[2]);
            float minRawDim = Math.min(rawDx, Math.min(rawDy, rawDz));

            float x1 = Math.min(from[0], to[0]) / 16f;
            float y1 = Math.min(from[1], to[1]) / 16f;
            float z1 = Math.min(from[2], to[2]) / 16f;
            float x2 = Math.max(from[0], to[0]) / 16f;
            float y2 = Math.max(from[1], to[1]) / 16f;
            float z2 = Math.max(from[2], to[2]) / 16f;

            AABB box;
            if (obj.has("rotation") && obj.get("rotation").isJsonObject()) {
                JsonObject rot = obj.getAsJsonObject("rotation");
                float angle = rot.has("angle") ? rot.get("angle").getAsFloat() : 0f;
                if (Math.abs(angle) > 1e-4f) {
                    // Тонкие облицовочные пластины под углом (например 45° в треугольных блоках) не раздуваем в гигантский AABB,
                    // если в модели уже есть осевые элементы основы/ступенек.
                    if (hasUnrotated && minRawDim <= 1.0f) {
                        continue;
                    }
                    if (x2 - x1 < 0.004f) { float mid = 0.5f * (x1 + x2); x1 = mid - 0.015f; x2 = mid + 0.015f; }
                    if (y2 - y1 < 0.004f) { float mid = 0.5f * (y1 + y2); y1 = mid - 0.015f; y2 = mid + 0.015f; }
                    if (z2 - z1 < 0.004f) { float mid = 0.5f * (z1 + z2); z1 = mid - 0.015f; z2 = mid + 0.015f; }
                    float[] origin = vec3(rot.get("origin"), 8f);
                    String axis = rot.has("axis") ? rot.get("axis").getAsString().toLowerCase(Locale.ROOT) : "y";
                    box = rotateElementBox(x1, y1, z1, x2, y2, z2,
                            origin[0] / 16f, origin[1] / 16f, origin[2] / 16f, axis, angle);
                } else {
                    if (x2 - x1 < 0.004f) { float mid = 0.5f * (x1 + x2); x1 = mid - 0.015f; x2 = mid + 0.015f; }
                    if (y2 - y1 < 0.004f) { float mid = 0.5f * (y1 + y2); y1 = mid - 0.015f; y2 = mid + 0.015f; }
                    if (z2 - z1 < 0.004f) { float mid = 0.5f * (z1 + z2); z1 = mid - 0.015f; z2 = mid + 0.015f; }
                    box = new AABB(x1, y1, z1, x2, y2, z2);
                }
            } else {
                if (x2 - x1 < 0.004f) { float mid = 0.5f * (x1 + x2); x1 = mid - 0.015f; x2 = mid + 0.015f; }
                if (y2 - y1 < 0.004f) { float mid = 0.5f * (y1 + y2); y1 = mid - 0.015f; y2 = mid + 0.015f; }
                if (z2 - z1 < 0.004f) { float mid = 0.5f * (z1 + z2); z1 = mid - 0.015f; z2 = mid + 0.015f; }
                box = new AABB(x1, y1, z1, x2, y2, z2);
            }

            if (box != null) {
                AABB rotated = rotateFromNorth(box, facing);
                if (rotated.getXsize() > 1e-4 && rotated.getYsize() > 1e-4 && rotated.getZsize() > 1e-4) {
                    worldBoxes.add(rotated);
                }
            }
        }
        if (worldBoxes.isEmpty()) {
            return GeoHitboxExtractor.ModelLayout.FULL_BLOCK;
        }
        if (roll != 0) {
            Direction.Axis axis = facing.getAxis().isVertical() ? Direction.Axis.Y : facing.getAxis();
            List<AABB> rolled = new ArrayList<>(worldBoxes.size());
            for (AABB b : worldBoxes) {
                AABB cur = b;
                for (int i = 0; i < roll; i++) {
                    cur = ScriptBlockShapes.rollBoxOnce(cur, axis);
                }
                rolled.add(cur);
            }
            worldBoxes = rolled;
        }
        return GeoHitboxExtractor.sliceBoxesIntoLayout(worldBoxes);
    }

    @Nullable
    public static JsonArray resolveElements(String modelRef, int depth) {
        if (depth >= MAX_PARENT_DEPTH || modelRef == null || modelRef.isBlank()) {
            return null;
        }
        String text = readModelJsonText(modelRef);
        if (text == null) {
            return null;
        }
        try {
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            if (root.has("elements") && root.get("elements").isJsonArray()) {
                return root.getAsJsonArray("elements");
            }
            if (root.has("parent") && root.get("parent").isJsonPrimitive()) {
                String parent = root.get("parent").getAsString();
                if (!parent.startsWith("minecraft:") && !parent.startsWith("block/")) {
                    return resolveElements(parent, depth + 1);
                }
            }
        } catch (Exception e) {
            ScriptCraft.LOGGER.debug("[ScriptCraft] JsonModelHitboxExtractor error for '{}': {}", modelRef, e.getMessage());
        }
        return null;
    }

    @Nullable
    private static AABB rotateElementBox(float x1, float y1, float z1, float x2, float y2, float z2,
                                         float ox, float oy, float oz, String axis, float angleDeg) {
        Matrix4f m = new Matrix4f().identity().translate(ox, oy, oz);
        float rad = (float) Math.toRadians(angleDeg);
        switch (axis) {
            case "x" -> m.rotateX(rad);
            case "z" -> m.rotateZ(rad);
            default -> m.rotateY(rad);
        }
        m.translate(-ox, -oy, -oz);

        float[] xs = {x1, x2};
        float[] ys = {y1, y2};
        float[] zs = {z1, z2};
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        Vector4f v = new Vector4f();
        for (float x : xs) {
            for (float y : ys) {
                for (float z : zs) {
                    v.set(x, y, z, 1f).mul(m);
                    if (v.x < minX) minX = v.x;
                    if (v.y < minY) minY = v.y;
                    if (v.z < minZ) minZ = v.z;
                    if (v.x > maxX) maxX = v.x;
                    if (v.y > maxY) maxY = v.y;
                    if (v.z > maxZ) maxZ = v.z;
                }
            }
        }
        if (maxX <= minX || maxY <= minY || maxZ <= minZ) {
            return null;
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static AABB rotateFromNorth(AABB b, Direction dir) {
        return switch (dir) {
            case NORTH -> b;
            case SOUTH -> new AABB(1.0 - b.maxX, b.minY, 1.0 - b.maxZ, 1.0 - b.minX, b.maxY, 1.0 - b.minZ);
            case EAST -> new AABB(1.0 - b.maxZ, b.minY, b.minX, 1.0 - b.minZ, b.maxY, b.maxX);
            case WEST -> new AABB(b.minZ, b.minY, 1.0 - b.maxX, b.maxZ, b.maxY, 1.0 - b.minX);
            case UP -> new AABB(b.minX, 1.0 - b.maxZ, b.minY, b.maxX, 1.0 - b.minZ, b.maxY);
            case DOWN -> new AABB(b.minX, b.minZ, 1.0 - b.maxY, b.maxX, b.maxZ, 1.0 - b.minY);
        };
    }

    private static float[] vec3(@Nullable JsonElement el, float defVal) {
        if (el == null || !el.isJsonArray()) {
            return new float[]{defVal, defVal, defVal};
        }
        JsonArray arr = el.getAsJsonArray();
        return new float[]{
                arr.size() > 0 && arr.get(0).isJsonPrimitive() ? arr.get(0).getAsFloat() : defVal,
                arr.size() > 1 && arr.get(1).isJsonPrimitive() ? arr.get(1).getAsFloat() : defVal,
                arr.size() > 2 && arr.get(2).isJsonPrimitive() ? arr.get(2).getAsFloat() : defVal
        };
    }

    @Nullable
    private static String readModelJsonText(String rawRef) {
        String key = rawRef.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        String ns = ScriptCraft.MODID;
        String body = key;
        int colon = key.indexOf(':');
        if (colon >= 0) {
            ns = key.substring(0, colon).strip();
            body = key.substring(colon + 1).strip();
        }
        if ("minecraft".equals(ns)) {
            return null;
        }
        if (body.startsWith("models/")) body = body.substring("models/".length());
        if (body.endsWith(".json")) body = body.substring(0, body.length() - 5);
        if (!body.contains("/")) body = "block/" + body;

        String rel = "models/" + body + ".json";
        for (Path root : new Path[]{ModPaths.resources().resolve("assets"), ModPaths.cacheAssets()}) {
            Path p = root.resolve(ns).resolve(rel);
            if (Files.isRegularFile(p)) {
                try {
                    return Files.readString(p, StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
        }
        String cp = "/scriptcraft_defaults/resources/assets/" + ns + "/" + rel;
        try (InputStream is = ScriptCraft.class.getResourceAsStream(cp)) {
            if (is != null) {
                return new String(is.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
