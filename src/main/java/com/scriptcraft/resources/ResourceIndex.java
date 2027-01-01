package com.scriptcraft.resources;

import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.network.ResourceManifestPacket;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Серверный индекс ресурсов: каждый файл из scriptcraft/resources/assets/** — путь + SHA-1 + байты.
 * Строится при старте сервера и по /sc reload resources. Байты держим в памяти (размер ограничен
 * maxResourceSizeMb), чтобы раздача кусков не трогала диск.
 *
 * Поддерживает любой регистр имён файлов/папок на диске (например MyIcon.png / Sound_1.ogg):
 * при индексации путь внутри assets/** автоматически канонизируется в нижний регистр
 * (требование Minecraft ResourceLocation), а шрифты .ttf/.otf сохраняют исходное имя для читаемости.
 */
public final class ResourceIndex {
    /** Канонический путь для клиента: assets/<namespace>/<путь> в нижнем регистре (как в ResourceLocation). */
    private static final Pattern SAFE_PATH = Pattern.compile("assets/[a-z0-9_.-]+/[a-z0-9_.\\-/]+");
    /** Исходный путь на диске (допускает заглавные буквы A-Z — они канонизируются в нижний регистр при индексации). */
    private static final Pattern RAW_ASSET_PATH = Pattern.compile("assets/[A-Za-z0-9_.-]+/[A-Za-z0-9_.\\-/]+");
    /** Для шрифтов (.ttf/.otf) допускаются заглавные буквы и папка fonts/, т.к. они загружаются напрямую через STBTruetype. */
    private static final Pattern SAFE_FONT_PATH = Pattern.compile("(?:assets|fonts)/[A-Za-z0-9_.\\-/]+\\.(?i:ttf|otf)");

    public record Entry(String path, String sha1, byte[] data, int priority) {
        public Entry(String path, String sha1, byte[] data) {
            this(path, sha1, data, 0);
        }
    }

    private static volatile Map<String, Entry> entries = Map.of();
    private static volatile long totalBytes = 0;

    private ResourceIndex() {
    }

    /**
     * Безопасен ли путь (и на сервере, и на клиенте перед записью в кэш):
     * без "..", без пустых сегментов, только a-z0-9_.-/ — как в ResourceLocation.
     */
    public static boolean isSafePath(String path) {
        return path != null
                && path.length() <= ResourceManifestPacket.MAX_PATH
                && (SAFE_PATH.matcher(path).matches() || SAFE_FONT_PATH.matcher(path).matches())
                && !path.contains("..") && !path.contains("//") && !path.endsWith("/");
    }

    /**
     * Канонизирует путь ресурса с диска:
     * - шрифты (.ttf/.otf) сохраняют регистр имени;
     * - все остальные файлы внутри assets/** приводятся к нижнему регистру для совместимости с Minecraft ResourceLocation.
     * Возвращает null, если путь небезопасен (содержит пробелы, кириллицу, "..", пустые сегменты и т.д.).
     */
    @org.jetbrains.annotations.Nullable
    public static String canonicalizeDiskPath(String rel) {
        if (rel == null || rel.isEmpty() || rel.length() > ResourceManifestPacket.MAX_PATH
                || rel.contains("..") || rel.contains("//") || rel.endsWith("/")) {
            return null;
        }
        if (SAFE_FONT_PATH.matcher(rel).matches()) {
            return rel;
        }
        if (RAW_ASSET_PATH.matcher(rel).matches()) {
            return rel.toLowerCase(Locale.ROOT);
        }
        return null;
    }

    /**
     * Безопасный регистронезависимый поиск файла по относительному пути (через '/') внутри базовой папки.
     * На Windows срабатывает мгновенно через прямое Files.isRegularFile, на Linux/macOS находит файл
     * даже если его имя или папки на диске содержат заглавные буквы.
     */
    @org.jetbrains.annotations.Nullable
    public static Path resolveCaseInsensitive(Path root, String relativeForwardPath) {
        if (root == null || relativeForwardPath == null || relativeForwardPath.isBlank()) {
            return null;
        }
        String clean = relativeForwardPath.replace('\\', '/').strip();
        while (clean.startsWith("/")) clean = clean.substring(1);
        if (clean.isEmpty() || clean.contains("..")) {
            return null;
        }
        Path normRoot = root.toAbsolutePath().normalize();
        Path direct = normRoot.resolve(clean).normalize();
        if (direct.startsWith(normRoot) && Files.isRegularFile(direct)) {
            return direct;
        }
        if (!Files.isDirectory(normRoot)) {
            return null;
        }
        Path cur = normRoot;
        String[] segments = clean.split("/");
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i];
            if (seg.isEmpty() || ".".equals(seg)) continue;
            Path exact = cur.resolve(seg);
            if (Files.exists(exact)) {
                cur = exact;
                continue;
            }
            if (!Files.isDirectory(cur)) {
                return null;
            }
            Path matched = null;
            try (Stream<Path> list = Files.list(cur)) {
                List<Path> children = list.toList();
                for (Path child : children) {
                    if (child.getFileName().toString().equalsIgnoreCase(seg)) {
                        matched = child;
                        break;
                    }
                }
            } catch (IOException ignored) {
                return null;
            }
            if (matched == null) {
                return null;
            }
            cur = matched;
        }
        Path normCur = cur.toAbsolutePath().normalize();
        return normCur.startsWith(normRoot) && Files.isRegularFile(normCur) ? normCur : null;
    }

    /** Проверяет, есть ли в серверном индексе путь (сначала точный, затем без учёта регистра). */
    public static boolean containsPathIgnoreCase(String path) {
        if (path == null || path.isEmpty()) return false;
        Map<String, Entry> cur = entries;
        if (cur.containsKey(path)) return true;
        String low = path.toLowerCase(Locale.ROOT);
        if (cur.containsKey(low)) return true;
        for (String key : cur.keySet()) {
            if (key.equalsIgnoreCase(path)) return true;
        }
        return false;
    }

    /** Ищет кастомный .ogg звук по короткому имени (без namespace) среди всех проиндексированных namespace. */
    @org.jetbrains.annotations.Nullable
    public static String findSoundNamespace(String soundPath) {
        if (soundPath == null || soundPath.isBlank()) return null;
        String clean = soundPath.strip().toLowerCase(Locale.ROOT);
        if (clean.endsWith(".ogg")) clean = clean.substring(0, clean.length() - 4);
        String directSuffix = "/sounds/" + clean + ".ogg";
        String slashSuffix = "/sounds/" + clean.replace('.', '/') + ".ogg";
        // Сначала предпочитаем namespace scriptcraft
        Map<String, Entry> cur = entries;
        if (cur.containsKey("assets/" + ScriptCraft.MODID + directSuffix)
                || cur.containsKey("assets/" + ScriptCraft.MODID + slashSuffix)) {
            return ScriptCraft.MODID;
        }
        for (String key : cur.keySet()) {
            if (key.startsWith("assets/") && (key.endsWith(directSuffix) || key.endsWith(slashSuffix))) {
                int sl = key.indexOf('/', "assets/".length());
                if (sl > "assets/".length()) {
                    return key.substring("assets/".length(), sl);
                }
            }
        }
        return null;
    }

    /**
     * Перечитывает папку scriptcraft/resources/assets (и fonts/).
     * @return null при успехе или текст ошибки (тогда индекс пуст и ничего не раздаётся)
     */
    public static synchronized String rescan() {
        ResourcePriorities.reload();
        Path root = ModPaths.resources();
        Map<String, Entry> rawMap = new LinkedHashMap<>();
        long total = 0;
        long limit = ScriptCraftConfig.maxResourceSizeMb() * 1024L * 1024L;
        for (Path dir : new Path[]{root.resolve("assets"), root.resolve("fonts")}) {
            if (!Files.isDirectory(dir)) continue;
            List<Path> files;
            try (Stream<Path> walk = Files.walk(dir)) {
                files = walk.filter(Files::isRegularFile).sorted().toList();
            } catch (IOException e) {
                entries = Map.of();
                totalBytes = 0;
                ScriptCraft.LOGGER.error("[ScriptCraft] Не удалось прочитать {}", dir, e);
                return e.toString();
            }
            for (Path file : files) {
                String rel = root.relativize(file).toString().replace('\\', '/');
                String canonical = canonicalizeDiskPath(rel);
                if (canonical == null) {
                    // Например, пробелы или кириллица — Minecraft такой файл не загрузит.
                    ScriptCraft.LOGGER.warn("[ScriptCraft] Ресурс пропущен (недопустимые символы в имени, нужны латиница/цифры/_.-): {}", rel);
                    continue;
                }
                if (rawMap.containsKey(canonical)) {
                    // При коллизии регистра на Linux приоритет у уже лежащего точного lowercase-файла
                    if (!rel.equals(canonical)) {
                        ScriptCraft.LOGGER.warn("[ScriptCraft] Ресурс '{}' пропущен: уже есть файл с тем же именем в нижнем регистре '{}'", rel, canonical);
                        continue;
                    }
                    Entry prev = rawMap.get(canonical);
                    total -= prev.data().length;
                }
                if (rawMap.size() >= ResourceManifestPacket.MAX_ENTRIES) {
                    return fail("too many files (max " + ResourceManifestPacket.MAX_ENTRIES + ")");
                }
                try {
                    byte[] data = Files.readAllBytes(file);
                    total += data.length;
                    if (total > limit) {
                        return fail("assets > maxResourceSizeMb (" + ScriptCraftConfig.maxResourceSizeMb() + " MB)");
                    }
                    int prio = ResourcePriorities.priorityFor(canonical);
                    rawMap.put(canonical, new Entry(canonical, sha1(data), data, prio));
                } catch (IOException e) {
                    ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать ресурс {}: {}", rel, e.toString());
                }
            }
        }
        // Сортируем по убыванию приоритета скачивания, затем по пути (приоритетные файлы уходят клиентам первыми!)
        List<Entry> sorted = new ArrayList<>(rawMap.values());
        sorted.sort((a, b) -> {
            int cmp = Integer.compare(b.priority(), a.priority());
            return cmp != 0 ? cmp : a.path().compareTo(b.path());
        });
        Map<String, Entry> map = new LinkedHashMap<>(sorted.size() * 2);
        int priorityCount = 0;
        for (Entry e : sorted) {
            map.put(e.path(), e);
            if (e.priority() > 0) priorityCount++;
        }
        entries = Collections.unmodifiableMap(map);
        totalBytes = total;
        ScriptCraft.LOGGER.info("[ScriptCraft] Ресурсы для клиентов: {} файлов ({} с приоритетом), {} КБ", map.size(), priorityCount, total / 1024);
        return null;
    }

    private static String fail(String reason) {
        entries = Map.of();
        totalBytes = 0;
        ScriptCraft.LOGGER.error("[ScriptCraft] Синхронизация ресурсов отключена: {}", reason);
        return reason;
    }

    public static Map<String, Entry> entries() {
        return entries;
    }

    public static long totalBytes() {
        return totalBytes;
    }

    public static List<ResourceManifestPacket.Entry> manifestEntries() {
        List<ResourceManifestPacket.Entry> list = new ArrayList<>(entries.size());
        for (Entry e : entries.values()) {
            list.add(new ResourceManifestPacket.Entry(e.path(), e.sha1(), e.data().length, e.priority()));
        }
        return list;
    }

    public static ResourceManifestPacket manifest() {
        return new ResourceManifestPacket(manifestEntries());
    }

    public static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-1 есть в любой JVM
        }
    }
}
