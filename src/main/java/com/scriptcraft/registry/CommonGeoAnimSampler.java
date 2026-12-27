package com.scriptcraft.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.resources.ResourceIndex;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Общий (сервер + клиент) сэмплер Bedrock / GeckoLib анимаций (.animation.json) без зависимости от клиентских классов.
 * Используется для запекания реальных анимированных VoxelShape-хитбоксов блоков ({@code hitbox_on_animate: true}).
 */
public final class CommonGeoAnimSampler {
    public enum LoopType { ONCE, LOOP, HOLD }

    public record VecKey(float timeSec, float[] pre, float[] post, String lerp) {
    }

    public record BonePose(float rx, float ry, float rz, float px, float py, float pz, float sx, float sy, float sz) {
        public static final BonePose ZERO = new BonePose(0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f);
    }

    public record BoneTrack(List<VecKey> rotation, List<VecKey> position, List<VecKey> scale) {
        public BonePose sample(float tSec) {
            float[] r = sampleChannel(rotation, tSec, 0f);
            float[] p = sampleChannel(position, tSec, 0f);
            float[] s = sampleChannel(scale, tSec, 1f);
            return new BonePose(r[0], r[1], r[2], p[0], p[1], p[2], s[0], s[1], s[2]);
        }
    }

    public record AnimClip(String name, LoopType loop, float lengthSec, Map<String, BoneTrack> bones) {
        @Nullable
        public BoneTrack findBone(@Nullable String boneName) {
            if (boneName == null || bones.isEmpty()) return null;
            BoneTrack exact = bones.get(boneName);
            if (exact != null) return exact;
            for (var e : bones.entrySet()) {
                if (e.getKey().equalsIgnoreCase(boneName)) {
                    return e.getValue();
                }
            }
            return null;
        }

        public float effectiveTime(float rawSec) {
            if (lengthSec <= 0.0001f) return 0f;
            return switch (loop) {
                case LOOP -> {
                    float m = rawSec % lengthSec;
                    yield m < 0f ? m + lengthSec : m;
                }
                case HOLD, ONCE -> Mth.clamp(rawSec, 0f, lengthSec);
            };
        }
    }

    public record AnimFile(Map<String, AnimClip> clips) {
        @Nullable
        public AnimClip find(@Nullable String name) {
            if (name == null || name.isBlank() || clips.isEmpty()) return null;
            String want = name.strip().toLowerCase(Locale.ROOT);
            AnimClip exact = clips.get(want);
            if (exact != null) return exact;
            for (var e : clips.entrySet()) {
                if (e.getKey().endsWith("." + want) || e.getKey().endsWith(":" + want)) {
                    return e.getValue();
                }
            }
            return null;
        }
    }

    private static final Map<String, Optional<AnimFile>> FILE_CACHE = new ConcurrentHashMap<>();

    private CommonGeoAnimSampler() {
    }

    public static void invalidateCache() {
        FILE_CACHE.clear();
    }

    @Nullable
    public static AnimFile load(@Nullable String rawSpec) {
        if (rawSpec == null || rawSpec.isBlank()) return null;
        String key = rawSpec.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        Optional<AnimFile> cached = FILE_CACHE.get(key);
        if (cached != null) return cached.orElse(null);

        String text = readAnimJsonText(key);
        AnimFile parsed = null;
        if (text != null) {
            try {
                parsed = parseAnimJson(text);
            } catch (Exception e) {
                ScriptCraft.LOGGER.debug("[ScriptCraft] CommonGeoAnimSampler error for '{}': {}", rawSpec, e.getMessage());
            }
        }
        if (parsed != null || text == null) {
            FILE_CACHE.put(key, Optional.ofNullable(parsed));
        }
        return parsed;
    }

    public static AnimFile parseAnimJson(String jsonText) {
        JsonObject root = JsonParser.parseString(jsonText).getAsJsonObject();
        JsonObject animsObj = root.getAsJsonObject("animations");
        if (animsObj == null || animsObj.size() == 0) {
            return new AnimFile(Map.of());
        }
        Map<String, AnimClip> map = new LinkedHashMap<>();
        for (var e : animsObj.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject ao = e.getValue().getAsJsonObject();
            String name = e.getKey();
            LoopType loop = LoopType.ONCE;
            if (ao.has("loop")) {
                JsonElement le = ao.get("loop");
                if (le.isJsonPrimitive()) {
                    if (le.getAsJsonPrimitive().isBoolean()) {
                        loop = le.getAsBoolean() ? LoopType.LOOP : LoopType.ONCE;
                    } else {
                        String ls = le.getAsString().strip().toLowerCase(Locale.ROOT);
                        if ("hold_on_last_frame".equals(ls) || "hold".equals(ls)) loop = LoopType.HOLD;
                        else if ("true".equals(ls) || "loop".equals(ls)) loop = LoopType.LOOP;
                    }
                }
            }
            float maxKeyTime = 0f;
            Map<String, BoneTrack> bones = new LinkedHashMap<>();
            if (ao.has("bones") && ao.get("bones").isJsonObject()) {
                for (var be : ao.getAsJsonObject("bones").entrySet()) {
                    if (!be.getValue().isJsonObject()) continue;
                    JsonObject bo = be.getValue().getAsJsonObject();
                    List<VecKey> rot = parseChannel(bo.get("rotation"), 0f);
                    List<VecKey> pos = parseChannel(bo.get("position"), 0f);
                    List<VecKey> scl = parseChannel(bo.get("scale"), 1f);
                    if (!rot.isEmpty()) maxKeyTime = Math.max(maxKeyTime, rot.get(rot.size() - 1).timeSec());
                    if (!pos.isEmpty()) maxKeyTime = Math.max(maxKeyTime, pos.get(pos.size() - 1).timeSec());
                    if (!scl.isEmpty()) maxKeyTime = Math.max(maxKeyTime, scl.get(scl.size() - 1).timeSec());
                    bones.put(be.getKey(), new BoneTrack(rot, pos, scl));
                }
            }
            float length = ao.has("animation_length") && ao.get("animation_length").isJsonPrimitive()
                    ? Math.max(0f, ao.get("animation_length").getAsFloat())
                    : maxKeyTime;
            if (length < maxKeyTime) length = maxKeyTime;
            map.put(name.toLowerCase(Locale.ROOT), new AnimClip(name, loop, length, Collections.unmodifiableMap(bones)));
        }
        return new AnimFile(Collections.unmodifiableMap(map));
    }

    private static List<VecKey> parseChannel(@Nullable JsonElement el, float defVal) {
        if (el == null) return List.of();
        if (el.isJsonArray() || el.isJsonPrimitive()) {
            float[] v = parseVec3(el, defVal);
            return List.of(new VecKey(0f, v, v, "linear"));
        }
        if (!el.isJsonObject()) return List.of();
        JsonObject obj = el.getAsJsonObject();
        // Иногда Bedrock записывает { "vector": [...] } прямо без таймстемпов
        if (obj.has("vector") && obj.size() <= 2) {
            float[] v = parseVec3(obj.get("vector"), defVal);
            return List.of(new VecKey(0f, v, v, "linear"));
        }
        List<VecKey> keys = new ArrayList<>();
        for (var e : obj.entrySet()) {
            float t;
            try {
                t = Float.parseFloat(e.getKey().strip());
            } catch (NumberFormatException ignored) {
                continue;
            }
            JsonElement val = e.getValue();
            if (val.isJsonArray() || val.isJsonPrimitive()) {
                float[] v = parseVec3(val, defVal);
                keys.add(new VecKey(t, v, v, "linear"));
            } else if (val.isJsonObject()) {
                JsonObject ko = val.getAsJsonObject();
                String lerp = ko.has("lerp_mode") && ko.get("lerp_mode").isJsonPrimitive()
                        ? ko.get("lerp_mode").getAsString().strip().toLowerCase(Locale.ROOT)
                        : "linear";
                float[] post = ko.has("post") ? parseVec3(ko.get("post"), defVal)
                        : (ko.has("vector") ? parseVec3(ko.get("vector"), defVal) : new float[]{defVal, defVal, defVal});
                float[] pre = ko.has("pre") ? parseVec3(ko.get("pre"), defVal) : post;
                keys.add(new VecKey(t, pre, post, lerp));
            }
        }
        keys.sort(Comparator.comparingDouble(VecKey::timeSec));
        return keys;
    }

    private static float[] parseVec3(@Nullable JsonElement el, float defVal) {
        if (el == null) return new float[]{defVal, defVal, defVal};
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("vector")) return parseVec3(o.get("vector"), defVal);
            return new float[]{defVal, defVal, defVal};
        }
        if (el.isJsonPrimitive()) {
            float v = parseScalar(el, defVal);
            return new float[]{v, v, v};
        }
        if (el.isJsonArray()) {
            JsonArray arr = el.getAsJsonArray();
            return new float[]{
                    arr.size() > 0 ? parseScalar(arr.get(0), defVal) : defVal,
                    arr.size() > 1 ? parseScalar(arr.get(1), defVal) : defVal,
                    arr.size() > 2 ? parseScalar(arr.get(2), defVal) : defVal
            };
        }
        return new float[]{defVal, defVal, defVal};
    }

    private static float parseScalar(@Nullable JsonElement el, float defVal) {
        if (el == null || !el.isJsonPrimitive()) return defVal;
        if (el.getAsJsonPrimitive().isNumber()) return el.getAsFloat();
        if (el.getAsJsonPrimitive().isString()) {
            String s = el.getAsString().strip();
            try {
                return Float.parseFloat(s);
            } catch (NumberFormatException ignored) {
                return evalSimpleConst(s, defVal);
            }
        }
        return defVal;
    }

    /** Безопасный фолбэк для простых константных выражений Molang (например "-90", "1+2", "0.5*16"). */
    private static float evalSimpleConst(String expr, float defVal) {
        try {
            String clean = expr.replace(" ", "");
            if (clean.matches("[+-]?[0-9.]+")) return Float.parseFloat(clean);
            if (clean.matches("[+-]?[0-9.]+\\*[+-]?[0-9.]+")) {
                String[] p = clean.split("\\*");
                return Float.parseFloat(p[0]) * Float.parseFloat(p[1]);
            }
        } catch (Exception ignored) {
        }
        return defVal;
    }

    private static float[] sampleChannel(List<VecKey> keys, float tSec, float defVal) {
        if (keys == null || keys.isEmpty()) {
            return new float[]{defVal, defVal, defVal};
        }
        if (keys.size() == 1 || tSec <= keys.get(0).timeSec()) {
            return keys.get(0).post();
        }
        int last = keys.size() - 1;
        if (tSec >= keys.get(last).timeSec()) {
            return keys.get(last).pre();
        }
        int idx = 0;
        while (idx + 1 < keys.size() && keys.get(idx + 1).timeSec() < tSec) {
            idx++;
        }
        VecKey k0 = keys.get(idx);
        VecKey k1 = keys.get(idx + 1);
        float span = Math.max(1e-5f, k1.timeSec() - k0.timeSec());
        float alpha = Mth.clamp((tSec - k0.timeSec()) / span, 0f, 1f);
        float[] a = k0.post();
        float[] b = k1.pre();
        if ("step".equals(k0.lerp())) return a;
        if ("catmullrom".equals(k0.lerp()) || "catmullrom".equals(k1.lerp())) {
            float[] p0 = idx > 0 ? keys.get(idx - 1).post() : a;
            float[] p3 = idx + 2 < keys.size() ? keys.get(idx + 2).pre() : b;
            return new float[]{
                    catmullRom(alpha, p0[0], a[0], b[0], p3[0]),
                    catmullRom(alpha, p0[1], a[1], b[1], p3[1]),
                    catmullRom(alpha, p0[2], a[2], b[2], p3[2])
            };
        }
        return new float[]{
                Mth.lerp(alpha, a[0], b[0]),
                Mth.lerp(alpha, a[1], b[1]),
                Mth.lerp(alpha, a[2], b[2])
        };
    }

    private static float catmullRom(float t, float p0, float p1, float p2, float p3) {
        float t2 = t * t;
        float t3 = t2 * t;
        return 0.5f * ((2f * p1)
                + (-p0 + p2) * t
                + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2
                + (-p0 + 3f * p1 - 3f * p2 + p3) * t3);
    }

    @Nullable
    private static String readAnimJsonText(String rawSpec) {
        String s = rawSpec.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
        if (s.startsWith("resources/")) s = s.substring("resources/".length());
        if (s.startsWith("assets/")) {
            String rest = s.substring("assets/".length());
            int sl = rest.indexOf('/');
            if (sl > 0) s = rest.substring(0, sl) + ":" + rest.substring(sl + 1);
        }
        String ns = ScriptCraft.MODID;
        String body = s;
        int colon = s.indexOf(':');
        if (colon >= 0) {
            ns = s.substring(0, colon).strip();
            body = s.substring(colon + 1).strip();
        }
        if (body.endsWith(".geo.json")) body = body.substring(0, body.length() - ".geo.json".length());
        if (body.endsWith(".animation.json")) body = body.substring(0, body.length() - ".animation.json".length());
        if (body.endsWith(".json")) body = body.substring(0, body.length() - 5);
        if (body.startsWith("animations/")) body = body.substring("animations/".length());
        if (body.startsWith("geo/")) body = body.substring("geo/".length());

        String[] candidates = {
                "animations/" + body + ".animation.json",
                "animations/block/" + body + ".animation.json",
                "animations/entity/" + body + ".animation.json",
                "animations/item/" + body + ".animation.json",
                "animations/" + body + ".json",
                body + ".animation.json"
        };
        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String cand : candidates) {
                String txt = com.scriptcraft.resources.ClientResourceVault.readStringUnderAssets(ns + "/" + cand);
                if (txt != null) return txt;
            }
        }
        for (Path root : new Path[]{ModPaths.cacheAssets(), ModPaths.resources().resolve("assets")}) {
            if (root == null) continue;
            for (String cand : candidates) {
                Path p = ResourceIndex.resolveCaseInsensitive(root, ns + "/" + cand);
                if (p != null && Files.isRegularFile(p)) {
                    try { return Files.readString(p, StandardCharsets.UTF_8); } catch (Exception ignored) {}
                }
            }
        }
        for (String cand : candidates) {
            String cp = "/scriptcraft_defaults/resources/assets/" + ns + "/" + cand;
            try (InputStream is = ScriptCraft.class.getResourceAsStream(cp)) {
                if (is != null) return new String(is.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        return null;
    }
}
