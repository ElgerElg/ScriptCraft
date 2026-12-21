package com.scriptcraft.script.variables;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.hud.HudManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.TreeMap;

/**
 * Хранилище переменных скриптов ({name}).
 *
 * Где лежат: ОДИН общий файл <папка игры>/scriptcraft/variables/variables.json (не зависит от мира).
 * Так все данные мода в одной папке, и их удобно переносить и бэкапить. Минус: в одиночной игре
 * все миры видят одни и те же переменные (если нужно разделять — добавляйте имя мира в имя переменной).
 * При каждом старте сервера делается резервная копия variables-ГГГГММДД-ЧЧММСС.json,
 * хранятся последние variableBackups штук.
 * Миграция: если общего файла ещё нет, а в мире лежит старый <мир>/scriptcraft/variables.json (v0.1) — он копируется.
 *
 * Когда сохраняются: раз в variablesSaveIntervalSeconds (если что-то менялось) и при остановке сервера.
 * Временные переменные (имя начинается с '-', например {-var} или {--var}) при enableTemporaryVariables=true
 * живут только в памяти и очищаются при старте и остановке сервера.
 *
 * Значения: число (Double), текст (String) или логическое (Boolean).
 * Все методы вызываются из главного потока сервера, поэтому синхронизация не нужна.
 */
public final class VariableStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final Map<String, Object> PERSISTENT = new HashMap<>();
    private static final Map<String, Object> TEMPORARY = new HashMap<>();

    @Nullable
    private static Path file;
    private static boolean dirty;
    private static int ticksSinceSave;

    private VariableStore() {
    }

    /** Временная ли переменная (только память). */
    public static boolean isTemporary(String name) {
        return name.startsWith("-") && ScriptCraftConfig.temporaryVariablesEnabled();
    }

    @Nullable
    public static Object get(String name) {
        return isTemporary(name) ? TEMPORARY.get(name) : PERSISTENT.get(name);
    }

    public static void set(String name, Object value) {
        boolean temporary = isTemporary(name);
        Map<String, Object> map = temporary ? TEMPORARY : PERSISTENT;
        if (Objects.equals(map.get(name), value)) {
            return;
        }
        map.put(name, value);
        if (!temporary) {
            dirty = true;
        }
        // HUD, открытые GUI и мировые 3D-экраны с {этой переменной} обновляются здесь же. Нет подписчиков — один поиск в таблице и выход.
        HudManager.onVariable(name);
        com.scriptcraft.screen.ScreenManager.onVariable(name);
        com.scriptcraft.screen.WorldScreenManager.onVariable(name);
    }

    /**
     * Прямые индексы {prefix::*}. Ключ prefix::minecraft:diamond даёт индекс minecraft:diamond.
     * Глубже (ещё один ::) не входит. prefix без хвостовых ::.
     */
    public static List<Map.Entry<String, Object>> children(String prefix) {
        String head = prefix.endsWith("::") ? prefix : prefix + "::";
        List<Map.Entry<String, Object>> out = new ArrayList<>();
        collectChildren(PERSISTENT, head, out);
        collectChildren(TEMPORARY, head, out);
        out.sort((a, b) -> compareKeys(a.getKey(), b.getKey()));
        return out;
    }

    private static int compareKeys(String a, String b) {
        Long na = tryParseLong(a);
        Long nb = tryParseLong(b);
        if (na != null && nb != null) {
            return Long.compare(na, nb);
        }
        return a.compareTo(b);
    }

    @Nullable
    private static Long tryParseLong(String s) {
        if (s == null || s.isEmpty() || s.length() > 18) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (i == 0 && c == '-' && s.length() > 1) continue;
            if (c < '0' || c > '9') return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Удаляет прямые индексы {prefix::*}. */
    public static void deleteChildren(String prefix) {
        String head = prefix.endsWith("::") ? prefix : prefix + "::";
        List<String> keys = new ArrayList<>();
        for (String key : PERSISTENT.keySet()) {
            if (isChild(key, head)) {
                keys.add(key);
            }
        }
        for (String key : TEMPORARY.keySet()) {
            if (isChild(key, head)) {
                keys.add(key);
            }
        }
        for (String key : keys) {
            delete(key);
        }
        if (!keys.isEmpty()) {
            HudManager.onVariable(head + "*");
            com.scriptcraft.screen.ScreenManager.onVariable(head + "*");
            com.scriptcraft.screen.WorldScreenManager.onVariable(head + "*");
        }
    }

    /** Прямые индексы локального списка {_prefix::*} из кадра вызова ExecutionContext. */
    public static List<Map.Entry<String, Object>> childrenFromMap(Map<String, Object> map, String prefix) {
        String head = prefix.endsWith("::") ? prefix : prefix + "::";
        List<Map.Entry<String, Object>> out = new ArrayList<>();
        collectChildren(map, head, out);
        out.sort((a, b) -> compareKeys(a.getKey(), b.getKey()));
        return out;
    }

    /** Удаляет прямые индексы локального списка {_prefix::*} в кадре вызова ExecutionContext. */
    public static void deleteChildrenFromMap(Map<String, Object> map, String prefix) {
        String head = prefix.endsWith("::") ? prefix : prefix + "::";
        map.keySet().removeIf(k -> isChild(k, head));
    }

    private static void collectChildren(Map<String, Object> map, String head, List<Map.Entry<String, Object>> out) {
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (isChild(entry.getKey(), head)) {
                out.add(Map.entry(entry.getKey().substring(head.length()), entry.getValue()));
            }
        }
    }

    private static boolean isChild(String key, String head) {
        if (!key.startsWith(head)) {
            return false;
        }
        String rest = key.substring(head.length());
        return !rest.isEmpty() && !rest.contains("::");
    }

    public static void delete(String name) {
        boolean temporary = isTemporary(name);
        Object removed = temporary ? TEMPORARY.remove(name) : PERSISTENT.remove(name);
        if (removed == null) {
            return;
        }
        if (!temporary) {
            dirty = true;
        }
        HudManager.onVariable(name);
        com.scriptcraft.screen.ScreenManager.onVariable(name);
        com.scriptcraft.screen.WorldScreenManager.onVariable(name);
    }

    public static int size() {
        return PERSISTENT.size() + TEMPORARY.size();
    }

    // ------------------------------------------------------------------ Live Studio Inspector API (v1.4.3)

    public record VarEntry(String name, String type, String value, boolean temporary) {
    }

    public record BackupEntry(String filename, long sizeBytes, int entryCount) {
    }

    public static int persistentSize() {
        return PERSISTENT.size();
    }

    public static int temporarySize() {
        return TEMPORARY.size();
    }

    /** Снимок всех постоянных и временных переменных из RAM (отсортирован по ключу). */
    public static List<VarEntry> snapshot() {
        List<VarEntry> out = new ArrayList<>(PERSISTENT.size() + TEMPORARY.size());
        for (Map.Entry<String, Object> e : new TreeMap<>(PERSISTENT).entrySet()) {
            out.add(toEntry(e.getKey(), e.getValue(), false));
        }
        for (Map.Entry<String, Object> e : new TreeMap<>(TEMPORARY).entrySet()) {
            out.add(toEntry(e.getKey(), e.getValue(), true));
        }
        out.sort(Comparator.comparing(VarEntry::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static VarEntry toEntry(String name, Object val, boolean temp) {
        if (val instanceof Boolean b) {
            return new VarEntry(name, "boolean", Boolean.toString(b), temp);
        }
        if (val instanceof Number n) {
            double d = n.doubleValue();
            String s = (Math.floor(d) == d && Math.abs(d) < 1e15)
                    ? Long.toString((long) d)
                    : Double.toString(d);
            return new VarEntry(name, "number", s, temp);
        }
        return new VarEntry(name, "string", val == null ? "" : String.valueOf(val), temp);
    }

    /** Устанавливает переменную с явным типом (string | number | boolean) и мгновенно обновляет HUD/3D-экраны. */
    public static void setTyped(String rawName, String rawType, String rawValue) {
        if (rawName == null || rawName.isBlank()) return;
        String name = rawName.strip();
        String type = rawType == null ? "string" : rawType.strip().toLowerCase(java.util.Locale.ROOT);
        String val = rawValue == null ? "" : rawValue;
        Object parsed;
        switch (type) {
            case "boolean", "bool" -> parsed = "true".equalsIgnoreCase(val.strip()) || "1".equals(val.strip());
            case "number", "num", "double", "int", "integer" -> {
                try {
                    parsed = Double.parseDouble(val.strip().replace(',', '.'));
                } catch (NumberFormatException e) {
                    parsed = 0.0;
                }
            }
            default -> parsed = val;
        }
        set(name, parsed);
    }

    /** Переименовывает ключ в RAM (сохраняя значение и уведомляя HUD/3D-экраны). */
    public static boolean rename(String oldName, String newName) {
        if (oldName == null || newName == null || oldName.isBlank() || newName.isBlank() || oldName.equals(newName)) {
            return false;
        }
        Object cur = get(oldName);
        if (cur == null) return false;
        delete(oldName);
        set(newName.strip(), cur);
        return true;
    }

    /** Удаляет всю ветку переменных: сам ключ {@code prefix} и все ключи, начинающиеся с {@code prefix::}. */
    public static int deleteSubtree(String prefix) {
        if (prefix == null || prefix.isBlank()) return 0;
        String clean = prefix.endsWith("::") ? prefix.substring(0, prefix.length() - 2) : prefix;
        String head = clean + "::";
        List<String> toDelete = new ArrayList<>();
        for (String k : PERSISTENT.keySet()) {
            if (k.equals(clean) || k.startsWith(head)) toDelete.add(k);
        }
        for (String k : TEMPORARY.keySet()) {
            if (k.equals(clean) || k.startsWith(head)) toDelete.add(k);
        }
        for (String k : toDelete) {
            delete(k);
        }
        return toDelete.size();
    }

    /** Список резервных копий variables-*.json (от новых к старым). */
    public static List<BackupEntry> listBackups() {
        Path dir = file != null ? file.getParent() : ModPaths.variables();
        if (dir == null || !Files.isDirectory(dir)) return List.of();
        List<BackupEntry> out = new ArrayList<>();
        try (Stream<Path> list = Files.list(dir)) {
            List<Path> files = list.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith("variables-") && n.endsWith(".json");
            }).sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed()).toList();
            for (Path p : files) {
                long sz = 0L;
                int cnt = 0;
                try {
                    sz = Files.size(p);
                    try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                        JsonElement el = JsonParser.parseReader(r);
                        if (el != null && el.isJsonObject()) cnt = el.getAsJsonObject().size();
                    }
                } catch (Exception ignored) {
                }
                out.add(new BackupEntry(p.getFileName().toString(), sz, cnt));
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    /** Создаёт ручную резервную копию текущих переменных прямо сейчас. */
    @Nullable
    public static String createBackupNow() {
        save();
        Path target = file != null ? file : ModPaths.variables().resolve("variables.json");
        if (!Files.isRegularFile(target)) return null;
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String name = "variables-" + stamp + ".json";
        try {
            Files.createDirectories(target.getParent());
            Files.copy(target, target.resolveSibling(name), StandardCopyOption.REPLACE_EXISTING);
            return name;
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось создать бэкап переменных: {}", e.toString());
            return null;
        }
    }

    /** Откатывает постоянные переменные из указанного файла бэкапа в RAM и сразу сохраняет на диск. */
    public static int restoreBackup(String filename) {
        if (filename == null || !filename.matches("variables-[A-Za-z0-9_-]+\\.json")) return -1;
        Path dir = file != null ? file.getParent() : ModPaths.variables();
        if (dir == null) return -1;
        Path src = dir.resolve(filename).normalize();
        if (!src.startsWith(dir.normalize()) || !Files.isRegularFile(src)) return -1;
        createBackupNow();
        try (Reader reader = Files.newBufferedReader(src, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            if (root == null || !root.isJsonObject()) return -1;
            java.util.Set<String> touched = new java.util.HashSet<>(PERSISTENT.keySet());
            PERSISTENT.clear();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                Object val = fromJson(e.getValue());
                if (val == null || isTemporary(e.getKey())) continue;
                PERSISTENT.put(e.getKey(), val);
                touched.add(e.getKey());
            }
            dirty = true;
            save();
            for (String k : touched) {
                HudManager.onVariable(k);
                com.scriptcraft.screen.ScreenManager.onVariable(k);
                com.scriptcraft.screen.WorldScreenManager.onVariable(k);
            }
            return PERSISTENT.size();
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка восстановления бэкапа '{}': {}", filename, e.toString());
            return -1;
        }
    }

    /**
     * Перечитывает постоянные переменные с диска в RAM (вызывается при сохранении variables.json в Studio
     * в режиме сырого JSON, чтобы автосохранение не затёрло ручные правки!).
     */
    public static int reloadPersistentFromDisk() {
        Path target = file != null ? file : ModPaths.variables().resolve("variables.json");
        if (!Files.isRegularFile(target)) return 0;
        try (Reader reader = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            if (root == null || !root.isJsonObject()) return -1;
            java.util.Set<String> touched = new java.util.HashSet<>(PERSISTENT.keySet());
            PERSISTENT.clear();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                Object val = fromJson(e.getValue());
                if (val == null || isTemporary(e.getKey())) continue;
                PERSISTENT.put(e.getKey(), val);
                touched.add(e.getKey());
            }
            dirty = false;
            for (String k : touched) {
                HudManager.onVariable(k);
                com.scriptcraft.screen.ScreenManager.onVariable(k);
                com.scriptcraft.screen.WorldScreenManager.onVariable(k);
            }
            ScriptCraft.LOGGER.info("[ScriptCraft] Переменные перечитаны с диска в RAM: {}", PERSISTENT.size());
            return PERSISTENT.size();
        } catch (Exception e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось перечитать variables.json: {}", e.toString());
            return -1;
        }
    }

    // ------------------------------------------------------------------ жизненный цикл

    /** Старт сервера: очищаем всё, делаем резервную копию и читаем общий файл переменных. */
    public static void load(MinecraftServer server) {
        PERSISTENT.clear();
        TEMPORARY.clear();
        dirty = false;
        ticksSinceSave = 0;
        file = ModPaths.variables().resolve("variables.json");
        migrateFromWorld(server);
        if (!Files.isRegularFile(file)) {
            return;
        }
        backup();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            if (root.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                    Object value = fromJson(e.getValue());
                    if (value == null) {
                        continue;
                    }
                    // Если временные переменные выключены, '-'-переменные из файла тоже загружаются как обычные.
                    if (isTemporary(e.getKey())) {
                        continue;
                    }
                    PERSISTENT.put(e.getKey(), value);
                }
            }
            ScriptCraft.LOGGER.info("[ScriptCraft] Загружено переменных: {} ({})", PERSISTENT.size(), file);
        } catch (IOException | RuntimeException e) {
            ScriptCraft.LOGGER.error("[ScriptCraft] Не удалось прочитать переменные из {}", file, e);
        }
    }

    /** Старый файл v0.1 из папки мира -> общий файл (только если общего ещё нет). */
    private static void migrateFromWorld(MinecraftServer server) {
        Path old = server.getWorldPath(LevelResource.ROOT).resolve("scriptcraft").resolve("variables.json");
        if (file == null || Files.exists(file) || !Files.isRegularFile(old)) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Files.copy(old, file);
            ScriptCraft.LOGGER.info("[ScriptCraft] Переменные перенесены из {} в {}", old, file);
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось перенести переменные из {}", old, e);
        }
    }

    /** Резервная копия текущего файла + удаление старых копий сверх лимита variableBackups. */
    private static void backup() {
        int keep = ScriptCraftConfig.variableBackups();
        if (keep <= 0 || file == null) {
            return;
        }
        Path dir = file.getParent();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        try {
            Files.copy(file, dir.resolve("variables-" + stamp + ".json"), StandardCopyOption.REPLACE_EXISTING);
            List<Path> backups;
            try (Stream<Path> list = Files.list(dir)) {
                // Имена с датой сортируются по алфавиту в хронологическом порядке.
                backups = list.filter(p -> {
                    String n = p.getFileName().toString();
                    return n.startsWith("variables-") && n.endsWith(".json");
                }).sorted().toList();
            }
            for (int i = 0; i < backups.size() - keep; i++) {
                Files.deleteIfExists(backups.get(i));
            }
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сделать резервную копию переменных", e);
        }
    }

    /** Вызывается каждый тик сервера: периодическое сохранение. */
    public static void tick() {
        if (++ticksSinceSave >= ScriptCraftConfig.variablesSaveIntervalSeconds() * 20) {
            ticksSinceSave = 0;
            if (dirty) {
                save();
            }
        }
    }

    /** Остановка сервера: сохраняем и очищаем память (важно для одиночной игры — следующий мир начнёт с чистого листа). */
    public static void shutdown() {
        save();
        PERSISTENT.clear();
        TEMPORARY.clear();
        file = null;
        dirty = false;
    }

    /** Сохраняет постоянные переменные. Пишем во временный файл и переименовываем, чтобы не испортить файл при сбое. */
    public static void save() {
        if (file == null) {
            return;
        }
        JsonObject root = new JsonObject();
        new TreeMap<>(PERSISTENT).forEach((name, value) -> root.add(name, toJson(value)));
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("variables.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            ScriptCraft.LOGGER.error("[ScriptCraft] Не удалось сохранить переменные в {}", file, e);
        }
    }

    private static JsonElement toJson(Object value) {
        if (value instanceof Number n) {
            return new JsonPrimitive(n.doubleValue());
        }
        if (value instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        return new JsonPrimitive(String.valueOf(value));
    }

    @Nullable
    private static Object fromJson(JsonElement e) {
        if (!e.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean();
        }
        if (p.isNumber()) {
            return p.getAsDouble();
        }
        return p.getAsString();
    }
}
