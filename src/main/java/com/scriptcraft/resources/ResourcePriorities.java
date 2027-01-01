package com.scriptcraft.resources;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Серверное хранилище приоритетов очередности скачивания ресурсов (v1.5.8).
 *
 * По умолчанию у всех файлов приоритет {@code 0} (обычная очередь).
 * В проводнике ScriptCraft Studio можно задать приоритет (1..1000, например 100 — критический
 * для фонов/иконок/шрифтов экранов загрузки) для любого файла или папки внутри
 * {@code resources/assets/} и {@code resources/fonts/}.
 * Файлы с более высоким приоритетом отправляются клиентам первыми и сразу горячо подгружаются
 * в {@code TextureManager} / {@code NanoVgEngine} до завершения скачивания остальных ресурсов.
 */
public final class ResourcePriorities {
    public static final String FILE_NAME = ".resource_priorities.json";
    public static final int MAX_PRIORITY = 1000;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Ключ: нормализованный путь относительно scriptcraft/resources/ (например "assets/ns/textures/gui/bg.png" или папка). */
    private static final Map<String, Integer> PRIORITIES = new LinkedHashMap<>();
    private static volatile boolean loaded = false;

    private ResourcePriorities() {
    }

    public static Path storePath() {
        return ModPaths.root().resolve(FILE_NAME);
    }

    public static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        PRIORITIES.clear();
        Path file = storePath();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(raw);
            if (parsed != null && parsed.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : parsed.getAsJsonObject().entrySet()) {
                    if (e.getValue() != null && e.getValue().isJsonPrimitive()) {
                        String key = normalizeAssetKey(e.getKey());
                        int val = clampPriority(e.getValue().getAsInt());
                        if (!key.isEmpty() && val > 0) {
                            PRIORITIES.put(key, val);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать {}: {}", FILE_NAME, t.toString());
        }
    }

    private static void saveLocked() {
        Path file = storePath();
        try {
            Files.createDirectories(file.getParent());
            JsonObject obj = new JsonObject();
            for (Map.Entry<String, Integer> e : PRIORITIES.entrySet()) {
                if (e.getValue() != null && e.getValue() > 0) {
                    obj.addProperty(e.getKey(), e.getValue());
                }
            }
            Files.writeString(file, GSON.toJson(obj), StandardCharsets.UTF_8);
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить {}: {}", FILE_NAME, e.toString());
        }
    }

    /** Приводит путь из проводника ("resources/assets/...") или манифеста ("assets/...") к единому ключу. */
    public static String normalizeAssetKey(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.replace('\\', '/').strip();
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.startsWith("resources/")) {
            s = s.substring("resources/".length());
        }
        if (s.isEmpty() || s.contains("..")) return "";
        String low = s.toLowerCase(Locale.ROOT);
        if (low.startsWith("assets/") || low.equals("assets")) {
            return low;
        }
        if (low.startsWith("fonts/") || low.equals("fonts")) {
            return low;
        }
        return "";
    }

    public static boolean isEligibleExplorerPath(String explorerRelPath) {
        return !normalizeAssetKey(explorerRelPath).isEmpty();
    }

    private static int clampPriority(int p) {
        return Math.max(0, Math.min(MAX_PRIORITY, p));
    }

    /** Эффективный приоритет канонического пути ресурса (точный файл или ближайшая родительская папка). */
    public static synchronized int priorityFor(String canonicalAssetPath) {
        ensureLoaded();
        if (PRIORITIES.isEmpty() || canonicalAssetPath == null || canonicalAssetPath.isBlank()) {
            return 0;
        }
        String key = normalizeAssetKey(canonicalAssetPath);
        if (key.isEmpty()) return 0;
        String cur = key;
        while (!cur.isEmpty()) {
            Integer v = PRIORITIES.get(cur);
            if (v != null && v > 0) {
                return v;
            }
            int sl = cur.lastIndexOf('/');
            if (sl <= 0) break;
            cur = cur.substring(0, sl);
        }
        return 0;
    }

    public static synchronized boolean hasAnyPriority() {
        ensureLoaded();
        return !PRIORITIES.isEmpty();
    }

    /** Задаёт приоритет файлу или папке (0 = сбросить). Возвращает итоговое значение. */
    public static synchronized int setPriority(String explorerRelPath, int priority) {
        ensureLoaded();
        String key = normalizeAssetKey(explorerRelPath);
        if (key.isEmpty()) return 0;
        int clamped = clampPriority(priority);
        if (clamped <= 0) {
            PRIORITIES.remove(key);
        } else {
            PRIORITIES.put(key, clamped);
        }
        saveLocked();
        return clamped;
    }

    /** Карта прямых приоритетов с путями относительно корня scriptcraft/ ("resources/...") для Studio TreeSnapshot. */
    public static synchronized Map<String, Integer> explorerPrioritiesMap() {
        ensureLoaded();
        if (PRIORITIES.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> out = new LinkedHashMap<>(PRIORITIES.size());
        for (Map.Entry<String, Integer> e : PRIORITIES.entrySet()) {
            if (e.getValue() != null && e.getValue() > 0) {
                out.put("resources/" + e.getKey(), e.getValue());
            }
        }
        return Collections.unmodifiableMap(out);
    }

    public static synchronized void reload() {
        loaded = false;
        ensureLoaded();
    }
}
