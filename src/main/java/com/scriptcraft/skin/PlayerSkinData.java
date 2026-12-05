package com.scriptcraft.skin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.scriptcraft.script.parser.SkinDefinition;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Полная конфигурация кастомного скина игрока, NPC или 3D-виджета в GUI/HUD.
 * Безопасна и на выделенном сервере, и на клиенте.
 */
public record PlayerSkinData(
        String source,
        String model,
        boolean translucent,
        String glow,
        String cape,
        List<String> layers,
        int fps
) {
    public static final int MAX_STR = 1024;
    public static final int MAX_LAYERS = 16;

    public static final PlayerSkinData EMPTY = new PlayerSkinData("", "auto", true, "", "", List.of(), 0);

    public PlayerSkinData {
        source = source == null ? "" : source.strip();
        model = SkinDefinition.normalizeModel(model);
        glow = glow == null ? "" : glow.strip();
        cape = cape == null ? "" : cape.strip();
        if (layers == null || layers.isEmpty()) {
            layers = List.of();
        } else {
            List<String> clean = new ArrayList<>(Math.min(MAX_LAYERS, layers.size()));
            for (String l : layers) {
                if (l != null && !l.isBlank() && clean.size() < MAX_LAYERS) {
                    clean.add(l.strip());
                }
            }
            layers = Collections.unmodifiableList(clean);
        }
        fps = Math.max(0, Math.min(60, fps));
    }

    public boolean isEmpty() {
        return source.isEmpty()
                && "auto".equals(model)
                && glow.isEmpty()
                && cape.isEmpty()
                && layers.isEmpty()
                && fps <= 0;
    }

    public PlayerSkinData withSource(String nextSource) {
        return new PlayerSkinData(nextSource, model, translucent, glow, cape, layers, fps);
    }

    public PlayerSkinData withModel(String nextModel) {
        return new PlayerSkinData(source, nextModel, translucent, glow, cape, layers, fps);
    }

    public PlayerSkinData withTranslucent(boolean nextTranslucent) {
        return new PlayerSkinData(source, model, nextTranslucent, glow, cape, layers, fps);
    }

    public PlayerSkinData withGlow(String nextGlow) {
        return new PlayerSkinData(source, model, translucent, nextGlow, cape, layers, fps);
    }

    public PlayerSkinData withCape(String nextCape) {
        return new PlayerSkinData(source, model, translucent, glow, nextCape, layers, fps);
    }

    public PlayerSkinData withFps(int nextFps) {
        return new PlayerSkinData(source, model, translucent, glow, cape, layers, nextFps);
    }

    public PlayerSkinData withAddedLayer(String layer) {
        if (layer == null || layer.isBlank()) return this;
        String clean = layer.strip();
        List<String> next = new ArrayList<>(layers);
        if (!next.contains(clean) && next.size() < MAX_LAYERS) {
            next.add(clean);
        }
        return new PlayerSkinData(source, model, translucent, glow, cape, next, fps);
    }

    public PlayerSkinData withRemovedLayer(String layer) {
        if (layer == null || layer.isBlank() || layers.isEmpty()) return this;
        String clean = layer.strip();
        List<String> next = new ArrayList<>(layers);
        next.removeIf(s -> s.equalsIgnoreCase(clean));
        return new PlayerSkinData(source, model, translucent, glow, cape, next, fps);
    }

    public PlayerSkinData withClearedLayers() {
        return new PlayerSkinData(source, model, translucent, glow, cape, List.of(), fps);
    }

    /** Применяет пресет {@link SkinDefinition}, сохраняя уже надетые поверх игрока слои одежды, если нужно. */
    public static PlayerSkinData fromPreset(SkinDefinition def) {
        if (def == null) return EMPTY;
        return new PlayerSkinData(
                def.source(),
                def.model(),
                def.translucent(),
                def.glow(),
                def.cape(),
                def.layers(),
                def.fps()
        );
    }

    /** Если {@code source} указывает на {@code define skin}, разворачивает поля пресета с учётом переопределений игрока. */
    public PlayerSkinData resolveWithPreset(SkinDefinition preset) {
        if (preset == null) return this;
        String effSource = !preset.source().isEmpty() ? preset.source() : "";
        String effModel = !"auto".equals(model) ? model : preset.model();
        boolean effTrans = translucent && preset.translucent();
        String effGlow = !glow.isEmpty() ? glow : preset.glow();
        String effCape = !cape.isEmpty() ? cape : preset.cape();
        int effFps = fps > 0 ? fps : preset.fps();
        List<String> effLayers;
        if (preset.layers().isEmpty()) {
            effLayers = layers;
        } else if (layers.isEmpty()) {
            effLayers = preset.layers();
        } else {
            effLayers = new ArrayList<>(preset.layers());
            for (String l : layers) {
                if (!effLayers.contains(l) && effLayers.size() < MAX_LAYERS) {
                    effLayers.add(l);
                }
            }
        }
        return new PlayerSkinData(effSource, effModel, effTrans, effGlow, effCape, effLayers, effFps);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(source, MAX_STR);
        buf.writeUtf(model, 16);
        buf.writeBoolean(translucent);
        buf.writeUtf(glow, MAX_STR);
        buf.writeUtf(cape, MAX_STR);
        buf.writeVarInt(layers.size());
        for (String l : layers) {
            buf.writeUtf(l, MAX_STR);
        }
        buf.writeVarInt(fps);
    }

    public static PlayerSkinData decode(FriendlyByteBuf buf) {
        String source = buf.readUtf(MAX_STR);
        String model = buf.readUtf(16);
        boolean translucent = buf.readBoolean();
        String glow = buf.readUtf(MAX_STR);
        String cape = buf.readUtf(MAX_STR);
        int count = Math.max(0, Math.min(MAX_LAYERS, buf.readVarInt()));
        List<String> layers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            layers.add(buf.readUtf(MAX_STR));
        }
        int fps = buf.readVarInt();
        return new PlayerSkinData(source, model, translucent, glow, cape, layers, fps);
    }

    public JsonObject toJson() {
        JsonObject obj = new JsonObject();
        if (!source.isEmpty()) obj.addProperty("source", source);
        if (!"auto".equals(model)) obj.addProperty("model", model);
        obj.addProperty("translucent", translucent);
        if (!glow.isEmpty()) obj.addProperty("glow", glow);
        if (!cape.isEmpty()) obj.addProperty("cape", cape);
        if (!layers.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (String l : layers) arr.add(l);
            obj.add("layers", arr);
        }
        if (fps > 0) obj.addProperty("fps", fps);
        return obj;
    }

    public static PlayerSkinData fromJson(JsonObject obj) {
        if (obj == null) return EMPTY;
        String source = obj.has("source") ? obj.get("source").getAsString() : "";
        String model = obj.has("model") ? obj.get("model").getAsString() : "auto";
        boolean translucent = !obj.has("translucent") || obj.get("translucent").getAsBoolean();
        String glow = obj.has("glow") ? obj.get("glow").getAsString() : "";
        String cape = obj.has("cape") ? obj.get("cape").getAsString() : "";
        List<String> layers = new ArrayList<>();
        if (obj.has("layers") && obj.get("layers").isJsonArray()) {
            for (JsonElement el : obj.getAsJsonArray("layers")) {
                if (el.isJsonPrimitive()) {
                    layers.add(el.getAsString());
                }
            }
        }
        int fps = obj.has("fps") ? obj.get("fps").getAsInt() : 0;
        return new PlayerSkinData(source, model, translucent, glow, cape, layers, fps);
    }

    public static List<String> parseLayersSpec(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String[] split = raw.split("[,;]");
        List<String> out = new ArrayList<>(split.length);
        for (String s : split) {
            String t = s.strip();
            if (!t.isEmpty() && out.size() < MAX_LAYERS) {
                out.add(t);
            }
        }
        return out;
    }
}
