package com.scriptcraft.resources;

import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import org.jetbrains.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Защищённое хранилище клиентского кэша ресурсов (v1.5.3):
 * <ul>
 *   <li><b>encrypted</b> (по умолчанию на сервере): файлы хранятся на диске в {@code vault/<hmac>.scv}
 *       в зашифрованном виде (AES-256-GCM + обезличенные HMAC-SHA256 имена без папок и расширений).
 *       Ключ генерируется на сервере ({@code scriptcraft/.vault.key}), передаётся клиенту только в RAM
 *       на время сессии и никогда не записывается на диск клиента. Расшифровка происходит на лету в памяти.
 *       Ранее скачанные открытые файлы кэша автоматически шифруются на месте без повторного скачивания,
 *       а открытые копии сразу удаляются.</li>
 *   <li><b>memory</b>: ресурсы вообще не записываются на диск клиента (только RAM, стираются при выходе).</li>
 *   <li><b>plain</b>: классическое открытое хранение в {@code scriptcraft/cache/servers/<ip>/assets/}.</li>
 * </ul>
 * Класс не зависит от клиентских классов Minecraft, поэтому безопасно вызывается и из общих/ресурсных пакетов.
 */
public final class ClientResourceVault {
    public static final String MODE_ENCRYPTED = "encrypted";
    public static final String MODE_PLAIN = "plain";
    public static final String MODE_MEMORY = "memory";

    private static final byte[] MAGIC = new byte[]{'S', 'C', 'V', '1'};
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int KEY_LEN = 32; // AES-256
    private static final String VAULT_DIR_NAME = "vault";
    private static final String INDEX_FILE_NAME = ".idx.scv";
    private static final String INDEX_AAD = "__SC_VAULT_IDX_V1__";
    private static final String SERVER_KEY_FILE = ".vault.key";

    /** Ограниченный LRU-кэш расшифрованных мелких файлов в RAM (макс. 16 МБ) для мгновенного повторного чтения. */
    private static final long LRU_MAX_BYTES = 16L * 1024L * 1024L;
    private static final int LRU_MAX_SINGLE = 512 * 1024;

    private static final SecureRandom RNG = new SecureRandom();

    // ── Серверный постоянный ключ (лежит ТОЛЬКО на сервере в scriptcraft/.vault.key) ──
    private static volatile byte[] serverKeyBytes = null;

    // ── Клиентское состояние текущей сессии (ТОЛЬКО в RAM, очищается при выходе) ──
    private static volatile String activeMode = MODE_PLAIN;
    private static volatile boolean sessionConfigured = false;
    private static volatile byte[] sessionKeyRaw = null;
    private static volatile SecretKey sessionAesKey = null;
    private static volatile SecretKey sessionHmacKey = null;
    private static volatile Path activeServerCacheDir = null;

    /** Карта lowercase-путь -> канонический путь из манифеста (для регистронезависимого доступа). */
    private static final Map<String, String> ACTIVE_PATHS = new ConcurrentHashMap<>();
    /** Хранилище для режима memory (lowercase-путь -> сырые байты). */
    private static final Map<String, byte[]> MEMORY_STORE = new ConcurrentHashMap<>();
    /** Хэши файлов в режиме memory (lowercase-путь -> sha1). */
    private static final Map<String, String> MEMORY_SHA = new ConcurrentHashMap<>();

    private record VaultIndexEntry(String canonicalPath, int origSize, String sha1, long diskMtime) {
    }

    /** Зашифрованный индекс vault (расшифрован только в RAM): lowercase-путь -> метаданные. */
    private static final Map<String, VaultIndexEntry> VAULT_INDEX = new ConcurrentHashMap<>();
    private static volatile boolean vaultIndexDirty = false;

    private static final Object LRU_LOCK = new Object();
    private static final LinkedHashMap<String, byte[]> DECRYPT_LRU = new LinkedHashMap<>(64, 0.75f, true);
    private static long lruBytes = 0L;

    private ClientResourceVault() {
    }

    public static String normalizeMode(@Nullable String raw) {
        if (raw == null) return MODE_ENCRYPTED;
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case MODE_PLAIN -> MODE_PLAIN;
            case MODE_MEMORY -> MODE_MEMORY;
            default -> MODE_ENCRYPTED;
        };
    }

    public static String normalizeRelPath(@Nullable String path) {
        if (path == null) return "";
        String p = path.replace('\\', '/').strip();
        while (p.startsWith("/")) p = p.substring(1);
        return p;
    }

    // =========================================================================
    // 1. СЕРВЕРНЫЙ КЛЮЧ ШИФРОВАНИЯ (хранится только на сервере)
    // =========================================================================

    /** Возвращает 32-байтный AES-256 ключ этого сервера (автогенерирует {@code scriptcraft/.vault.key} при первом запуске). */
    public static synchronized byte[] serverVaultKey() {
        if (serverKeyBytes != null && serverKeyBytes.length == KEY_LEN) {
            return serverKeyBytes.clone();
        }
        Path keyFile = ModPaths.root().resolve(SERVER_KEY_FILE);
        if (Files.isRegularFile(keyFile)) {
            try {
                String txt = Files.readString(keyFile, StandardCharsets.UTF_8).strip();
                byte[] parsed = fromHex(txt);
                if (parsed != null && parsed.length == KEY_LEN) {
                    serverKeyBytes = parsed;
                    return parsed.clone();
                }
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать {}: {} — создаю новый ключ", SERVER_KEY_FILE, e.toString());
            }
        }
        byte[] fresh = new byte[KEY_LEN];
        RNG.nextBytes(fresh);
        try {
            Files.createDirectories(keyFile.getParent());
            Files.writeString(keyFile, toHex(fresh) + "\n", StandardCharsets.UTF_8);
            ScriptCraft.LOGGER.info("[ScriptCraft] Сгенерирован уникальный AES-256 ключ защиты кэша ресурсов: {}", keyFile.getFileName());
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить {}: {}", SERVER_KEY_FILE, e.toString());
        }
        serverKeyBytes = fresh;
        return fresh.clone();
    }

    /** Перечитывает серверный ключ с диска (например, если админ удалил .vault.key для ротации). */
    public static synchronized void invalidateServerKey() {
        serverKeyBytes = null;
    }

    // =========================================================================
    // 2. УПРАВЛЕНИЕ КЛИЕНТСКОЙ СЕССИЕЙ
    // =========================================================================

    public static String activeMode() {
        return activeMode;
    }

    /** True, если клиент сейчас работает в защищённом режиме ({@code encrypted} или {@code memory}). */
    public static boolean isProtectedMode() {
        return sessionConfigured && (MODE_ENCRYPTED.equals(activeMode) || MODE_MEMORY.equals(activeMode));
    }

    public static boolean isEncryptedMode() {
        return sessionConfigured && MODE_ENCRYPTED.equals(activeMode) && sessionAesKey != null;
    }

    public static boolean isMemoryMode() {
        return sessionConfigured && MODE_MEMORY.equals(activeMode);
    }

    /**
     * Настраивает клиентскую сессию хранилища при получении манифеста с сервера.
     * В режиме {@code encrypted} ключ хранится строго в RAM и никогда не записывается на диск.
     */
    public static synchronized void configureSession(String mode, @Nullable byte[] keyBytes,
                                                     Path serverCacheDir, Set<String> expectedPaths) {
        String normMode = normalizeMode(mode);
        if (MODE_ENCRYPTED.equals(normMode) && (keyBytes == null || keyBytes.length != KEY_LEN)) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Режим encrypted запрошен без корректного ключа — откат к memory");
            normMode = MODE_MEMORY;
        }

        boolean keyOrDirChanged = !normMode.equals(activeMode)
                || activeServerCacheDir == null
                || !activeServerCacheDir.equals(serverCacheDir)
                || (MODE_ENCRYPTED.equals(normMode) && (sessionKeyRaw == null || !Arrays.equals(sessionKeyRaw, keyBytes)));

        activeMode = normMode;
        activeServerCacheDir = serverCacheDir;
        sessionConfigured = true;

        if (keyOrDirChanged) {
            clearDecryptLru();
            VAULT_INDEX.clear();
            vaultIndexDirty = false;
            if (!MODE_MEMORY.equals(normMode)) {
                MEMORY_STORE.clear();
                MEMORY_SHA.clear();
            }
            wipeKeyInRam();
            if (MODE_ENCRYPTED.equals(normMode) && keyBytes != null) {
                sessionKeyRaw = keyBytes.clone();
                sessionAesKey = new SecretKeySpec(sessionKeyRaw, "AES");
                sessionHmacKey = new SecretKeySpec(sessionKeyRaw, "HmacSHA256");
                loadEncryptedIndex(serverCacheDir);
            }
        }

        ACTIVE_PATHS.clear();
        for (String p : expectedPaths) {
            String norm = normalizeRelPath(p);
            if (!norm.isEmpty()) {
                ACTIVE_PATHS.put(norm.toLowerCase(Locale.ROOT), norm);
            }
        }
    }

    /** Полная очистка клиентской сессии при выходе с сервера: зануляет ключ в RAM и стирает кэш памяти. */
    public static synchronized void clearSession() {
        if (isEncryptedMode() && activeServerCacheDir != null) {
            flushEncryptedIndex(true);
        }
        wipeKeyInRam();
        sessionConfigured = false;
        activeMode = MODE_PLAIN;
        activeServerCacheDir = null;
        ACTIVE_PATHS.clear();
        MEMORY_STORE.clear();
        MEMORY_SHA.clear();
        VAULT_INDEX.clear();
        vaultIndexDirty = false;
        clearDecryptLru();
    }

    private static void wipeKeyInRam() {
        if (sessionKeyRaw != null) {
            Arrays.fill(sessionKeyRaw, (byte) 0);
            sessionKeyRaw = null;
        }
        sessionAesKey = null;
        sessionHmacKey = null;
    }

    private static void clearDecryptLru() {
        synchronized (LRU_LOCK) {
            DECRYPT_LRU.clear();
            lruBytes = 0L;
        }
    }

    // =========================================================================
    // 3. ЗАПИСЬ, ПРОВЕРКА, АВТО-МИГРАЦИЯ И ОЧИСТКА
    // =========================================================================

    /** Проверяет, актуален ли файл в текущем режиме хранилища (без повторной скачки). */
    public static boolean isUpToDate(String relPath, String expectedSha1, int expectedSize) {
        String norm = normalizeRelPath(relPath);
        String low = norm.toLowerCase(Locale.ROOT);
        if (isMemoryMode()) {
            byte[] b = MEMORY_STORE.get(low);
            return b != null && b.length == expectedSize && expectedSha1.equals(MEMORY_SHA.get(low));
        }
        if (isEncryptedMode()) {
            Path vFile = vaultFileFor(low);
            if (vFile == null || !Files.isRegularFile(vFile)) {
                return false;
            }
            try {
                long mtime = Files.getLastModifiedTime(vFile).toMillis();
                VaultIndexEntry idx = VAULT_INDEX.get(low);
                if (idx != null && idx.origSize() == expectedSize && idx.diskMtime() == mtime) {
                    return expectedSha1.equals(idx.sha1());
                }
                // Файл есть на диске, но нет в индексе (например, обновился mtime): расшифруем один раз и проверим SHA-1
                byte[] plain = decryptFile(vFile, low);
                if (plain == null || plain.length != expectedSize) {
                    return false;
                }
                String actualSha = ResourceIndex.sha1(plain);
                VAULT_INDEX.put(low, new VaultIndexEntry(norm, plain.length, actualSha, mtime));
                vaultIndexDirty = true;
                return expectedSha1.equals(actualSha);
            } catch (IOException e) {
                return false;
            }
        }
        return false;
    }

    /**
     * Автоматическая локальная миграция уже скачанного до обновления открытого файла в шифрованный vault
     * (0 байт по сети!) с немедленным удалением исходного открытого файла.
     */
    public static boolean migratePlainFileToVault(@Nullable Path plainFile, String relPath,
                                                  String expectedSha1, int expectedSize,
                                                  boolean deletePlainAfterMigrate) {
        if (!isEncryptedMode() || plainFile == null || !Files.isRegularFile(plainFile)) {
            return false;
        }
        try {
            if (Files.size(plainFile) != expectedSize) {
                return false;
            }
            byte[] bytes = Files.readAllBytes(plainFile);
            if (!ResourceIndex.sha1(bytes).equals(expectedSha1)) {
                return false;
            }
            if (!putAsset(relPath, expectedSha1, bytes)) {
                return false;
            }
            if (deletePlainAfterMigrate) {
                try {
                    Files.deleteIfExists(plainFile);
                } catch (IOException ignored) {
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Сохраняет ресурс в активном режиме (encrypted -> AES-256-GCM .scv, memory -> RAM, plain -> файл на диске). */
    public static boolean putAsset(String relPath, String sha1, byte[] plainBytes) {
        String norm = normalizeRelPath(relPath);
        String low = norm.toLowerCase(Locale.ROOT);
        if (norm.isEmpty() || plainBytes == null) return false;
        ACTIVE_PATHS.put(low, norm);

        if (isMemoryMode()) {
            MEMORY_STORE.put(low, plainBytes.clone());
            MEMORY_SHA.put(low, sha1 == null ? ResourceIndex.sha1(plainBytes) : sha1);
            return true;
        }

        if (isEncryptedMode()) {
            Path vFile = vaultFileFor(low);
            if (vFile == null) return false;
            try {
                byte[] encrypted = encryptPayload(plainBytes, low, sessionAesKey);
                Files.createDirectories(vFile.getParent());
                writeBytesAtomic(vFile, encrypted);
                long mtime = Files.getLastModifiedTime(vFile).toMillis();
                String actualSha = (sha1 != null && !sha1.isEmpty()) ? sha1 : ResourceIndex.sha1(plainBytes);
                VAULT_INDEX.put(low, new VaultIndexEntry(norm, plainBytes.length, actualSha, mtime));
                vaultIndexDirty = true;
                putDecryptLru(low, plainBytes);
                return true;
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось зашифровать ресурс {} в vault: {}", norm, e.toString());
                return false;
            }
        }

        // MODE_PLAIN
        try {
            Path target = ModPaths.cache().resolve(norm);
            Files.createDirectories(target.getParent());
            writeBytesAtomic(target, plainBytes);
            return true;
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось записать ресурс {}: {}", norm, e.toString());
            return false;
        }
    }

    /** Удаляет устаревшие .scv файлы в vault, которых больше нет в манифесте сервера. */
    public static int pruneVault(Path serverCacheDir, Set<String> expectedPaths) {
        if (!isEncryptedMode() || serverCacheDir == null) return 0;
        Path vaultDir = serverCacheDir.resolve(VAULT_DIR_NAME);
        if (!Files.isDirectory(vaultDir)) return 0;

        Set<String> expectedFileNames = new HashSet<>(expectedPaths.size() * 2 + 2);
        expectedFileNames.add(INDEX_FILE_NAME);
        Set<String> expectedLow = new HashSet<>(expectedPaths.size() * 2);
        for (String p : expectedPaths) {
            String low = normalizeRelPath(p).toLowerCase(Locale.ROOT);
            expectedLow.add(low);
            String fn = vaultFileNameFor(low);
            if (fn != null) expectedFileNames.add(fn);
        }

        int deleted = 0;
        try (var stream = Files.list(vaultDir)) {
            for (Path f : stream.toList()) {
                if (!Files.isRegularFile(f)) continue;
                String name = f.getFileName().toString();
                if (!expectedFileNames.contains(name)) {
                    try {
                        if (Files.deleteIfExists(f)) deleted++;
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (IOException ignored) {
        }

        if (VAULT_INDEX.keySet().removeIf(k -> !expectedLow.contains(k))) {
            vaultIndexDirty = true;
        }
        flushEncryptedIndex(true);
        return deleted;
    }

    /** Удаляет все открытые файлы (assets/, fonts/, .sha1_cache.tsv) из папки кэша этого сервера. */
    public static int purgePlaintextCache(Path serverCacheDir) {
        if (serverCacheDir == null) return 0;
        int deleted = 0;
        deleted += deleteTree(serverCacheDir.resolve("assets"));
        deleted += deleteTree(serverCacheDir.resolve("fonts"));
        try {
            if (Files.deleteIfExists(serverCacheDir.resolve(".sha1_cache.tsv"))) deleted++;
            Files.deleteIfExists(serverCacheDir.resolve(".sha1_cache.tsv.tmp"));
        } catch (IOException ignored) {
        }
        return deleted;
    }

    /** Удаляет шифрованный vault (при переключении сервера на plain или memory). */
    public static int purgeVaultDir(Path serverCacheDir) {
        if (serverCacheDir == null) return 0;
        return deleteTree(serverCacheDir.resolve(VAULT_DIR_NAME));
    }

    /** Удаляет ВСЁ с диска в папке кэша этого сервера (режим memory). */
    public static int purgeAllDiskCache(Path serverCacheDir) {
        return purgePlaintextCache(serverCacheDir) + purgeVaultDir(serverCacheDir);
    }

    /** Сохраняет зашифрованный индекс vault/.idx.scv на диск. */
    public static synchronized void flushEncryptedIndex(boolean force) {
        if (!vaultIndexDirty || !isEncryptedMode() || activeServerCacheDir == null || sessionAesKey == null) {
            return;
        }
        vaultIndexDirty = false;
        try {
            StringBuilder sb = new StringBuilder(VAULT_INDEX.size() * 96);
            for (VaultIndexEntry e : VAULT_INDEX.values()) {
                sb.append(e.canonicalPath()).append('\t')
                        .append(e.origSize()).append('\t')
                        .append(e.sha1()).append('\t')
                        .append(e.diskMtime()).append('\n');
            }
            byte[] encrypted = encryptPayload(sb.toString().getBytes(StandardCharsets.UTF_8), INDEX_AAD, sessionAesKey);
            Path idxFile = activeServerCacheDir.resolve(VAULT_DIR_NAME).resolve(INDEX_FILE_NAME);
            Files.createDirectories(idxFile.getParent());
            writeBytesAtomic(idxFile, encrypted);
        } catch (Exception e) {
            ScriptCraft.LOGGER.debug("[ScriptCraft] Не удалось сохранить индекс vault: {}", e.toString());
        }
    }

    private static void loadEncryptedIndex(Path serverCacheDir) {
        VAULT_INDEX.clear();
        vaultIndexDirty = false;
        if (serverCacheDir == null || sessionAesKey == null) return;
        Path idxFile = serverCacheDir.resolve(VAULT_DIR_NAME).resolve(INDEX_FILE_NAME);
        if (!Files.isRegularFile(idxFile)) return;
        byte[] plain = decryptFile(idxFile, INDEX_AAD);
        if (plain == null) {
            // Ключ сервера сменился или индекс повреждён — просто пересоберём чисто
            return;
        }
        String text = new String(plain, StandardCharsets.UTF_8);
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            String[] p = line.split("\t", 4);
            if (p.length == 4) {
                try {
                    String canon = normalizeRelPath(p[0]);
                    int sz = Integer.parseInt(p[1]);
                    String sha = p[2];
                    long mt = Long.parseLong(p[3]);
                    VAULT_INDEX.put(canon.toLowerCase(Locale.ROOT), new VaultIndexEntry(canon, sz, sha, mt));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    // =========================================================================
    // 4. ЕДИНОЕ ЧТЕНИЕ И ЛИСТИНГ ДЛЯ ВСЕХ ПОДСИСТЕМ МОДА (РАСШИФРОВКА В RAM!)
    // =========================================================================

    /** Есть ли ресурс в активном кэше (работает в encrypted, memory и plain без полной расшифровки). */
    public static boolean exists(@Nullable String relPath) {
        if (!sessionConfigured) return false;
        String norm = normalizeRelPath(relPath);
        if (norm.isEmpty()) return false;
        String low = norm.toLowerCase(Locale.ROOT);
        if (isMemoryMode()) {
            return MEMORY_STORE.containsKey(low);
        }
        if (isEncryptedMode()) {
            if (VAULT_INDEX.containsKey(low)) {
                Path vf = vaultFileFor(low);
                return vf != null && Files.isRegularFile(vf);
            }
            if (ACTIVE_PATHS.containsKey(low)) {
                Path vf = vaultFileFor(low);
                return vf != null && Files.isRegularFile(vf);
            }
            return false;
        }
        Path plain = ResourceIndex.resolveCaseInsensitive(ModPaths.cache(), norm);
        return plain != null && Files.isRegularFile(plain);
    }

    /** Есть ли ресурс внутри {@code assets/<relUnderAssets>}. */
    public static boolean existsUnderAssets(@Nullable String relUnderAssets) {
        String sub = normalizeRelPath(relUnderAssets);
        if (sub.isEmpty()) return false;
        return exists(sub.startsWith("assets/") ? sub : ("assets/" + sub));
    }

    /**
     * Читает ресурс как массив байтов (в {@code encrypted} — расшифровывает в RAM на лету,
     * в {@code memory} — берёт из RAM, в {@code plain} — читает с диска).
     */
    @Nullable
    public static byte[] readBytes(@Nullable String relPath) {
        if (!sessionConfigured) return null;
        String norm = normalizeRelPath(relPath);
        if (norm.isEmpty()) return null;
        String low = norm.toLowerCase(Locale.ROOT);

        if (isMemoryMode()) {
            return MEMORY_STORE.get(low);
        }
        if (isEncryptedMode()) {
            byte[] cached = getDecryptLru(low);
            if (cached != null) return cached;
            Path vf = vaultFileFor(low);
            if (vf == null || !Files.isRegularFile(vf)) return null;
            byte[] plain = decryptFile(vf, low);
            if (plain != null) {
                putDecryptLru(low, plain);
            }
            return plain;
        }
        Path plain = ResourceIndex.resolveCaseInsensitive(ModPaths.cache(), norm);
        if (plain == null || !Files.isRegularFile(plain)) return null;
        try {
            return Files.readAllBytes(plain);
        } catch (IOException e) {
            return null;
        }
    }

    /** Удобное чтение ресурса из-под {@code assets/}, например {@code ns/geo/mob.geo.json}. */
    @Nullable
    public static byte[] readBytesUnderAssets(@Nullable String relUnderAssets) {
        String sub = normalizeRelPath(relUnderAssets);
        if (sub.isEmpty()) return null;
        return readBytes(sub.startsWith("assets/") ? sub : ("assets/" + sub));
    }

    @Nullable
    public static String readString(@Nullable String relPath) {
        byte[] b = readBytes(relPath);
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    @Nullable
    public static String readStringUnderAssets(@Nullable String relUnderAssets) {
        byte[] b = readBytesUnderAssets(relUnderAssets);
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    /** Все namespace из {@code assets/<ns>/...}, доступные в защищённом кэше текущей сессии. */
    public static Set<String> listNamespaces() {
        Set<String> out = new HashSet<>();
        for (String low : ACTIVE_PATHS.keySet()) {
            if (!low.startsWith("assets/")) continue;
            int sl = low.indexOf('/', 7);
            if (sl > 7) {
                out.add(low.substring(7, sl));
            }
        }
        return out;
    }

    /** Все канонические относительные пути (например {@code assets/...}, {@code fonts/...}) в активной сессии. */
    public static List<String> listAllPaths() {
        return new ArrayList<>(ACTIVE_PATHS.values());
    }

    /**
     * Все пути внутри {@code assets/<namespace>/}, начинающиеся с {@code subPrefix}
     * (возвращаются относительными к {@code assets/<namespace>/}, в нижнем регистре для ResourceLocation).
     */
    public static List<String> listAssetPaths(String namespace, String subPrefix) {
        if (namespace == null || namespace.isEmpty()) return List.of();
        String nsPrefix = "assets/" + namespace.toLowerCase(Locale.ROOT) + "/";
        String cleanSub = normalizeRelPath(subPrefix).toLowerCase(Locale.ROOT);
        if (!cleanSub.isEmpty() && !cleanSub.endsWith("/")) {
            cleanSub = cleanSub + "/";
        }
        String fullPrefix = nsPrefix + cleanSub;
        List<String> out = new ArrayList<>();
        for (String low : ACTIVE_PATHS.keySet()) {
            if (low.startsWith(fullPrefix)) {
                out.add(low.substring(nsPrefix.length()));
            }
        }
        return out;
    }

    /** Поиск первого совпадения пути по суффиксу/имени файла (например для поиска шрифта {@code myfont.ttf}). */
    @Nullable
    public static String findPathByFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) return null;
        String target = fileName.strip().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> en : ACTIVE_PATHS.entrySet()) {
            String low = en.getKey();
            int sl = low.lastIndexOf('/');
            String base = sl >= 0 ? low.substring(sl + 1) : low;
            if (base.equals(target) || low.equals(target) || low.endsWith("/" + target)) {
                return en.getValue();
            }
        }
        return null;
    }

    // =========================================================================
    // 5. КРИПТОГРАФИЯ (AES-256-GCM + HMAC-SHA256)
    // =========================================================================

    @Nullable
    private static Path vaultFileFor(String lowerRelPath) {
        Path base = activeServerCacheDir != null ? activeServerCacheDir : ModPaths.cache();
        String fn = vaultFileNameFor(lowerRelPath);
        if (base == null || fn == null) return null;
        return base.resolve(VAULT_DIR_NAME).resolve(fn);
    }

    @Nullable
    static String vaultFileNameFor(String lowerRelPath) {
        SecretKey hk = sessionHmacKey;
        if (hk == null) return null;
        return hmacHex(hk, lowerRelPath) + ".scv";
    }

    static byte[] encryptPayload(byte[] plain, String aadText, SecretKey aesKey) throws Exception {
        byte[] iv = new byte[GCM_IV_LEN];
        RNG.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
        cipher.updateAAD(aadText.getBytes(StandardCharsets.UTF_8));
        byte[] ct = cipher.doFinal(plain);
        byte[] out = new byte[MAGIC.length + GCM_IV_LEN + ct.length];
        System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
        System.arraycopy(iv, 0, out, MAGIC.length, GCM_IV_LEN);
        System.arraycopy(ct, 0, out, MAGIC.length + GCM_IV_LEN, ct.length);
        return out;
    }

    @Nullable
    static byte[] decryptPayload(byte[] enc, String aadText, SecretKey aesKey) {
        if (enc == null || enc.length < MAGIC.length + GCM_IV_LEN + 16) return null;
        for (int i = 0; i < MAGIC.length; i++) {
            if (enc[i] != MAGIC[i]) return null;
        }
        try {
            byte[] iv = Arrays.copyOfRange(enc, MAGIC.length, MAGIC.length + GCM_IV_LEN);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aadText.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(enc, MAGIC.length + GCM_IV_LEN, enc.length - MAGIC.length - GCM_IV_LEN);
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static byte[] decryptFile(Path file, String aadText) {
        SecretKey key = sessionAesKey;
        if (key == null) return null;
        try {
            return decryptPayload(Files.readAllBytes(file), aadText, key);
        } catch (IOException e) {
            return null;
        }
    }

    private static String hmacHex(SecretKey hmacKey, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(hmacKey);
            byte[] digest = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            // 16 байт (128 бит = 32 hex-символа) — ноль коллизий и компактные имена файлов на Windows
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                sb.append(Character.forDigit((digest[i] >>> 4) & 0xF, 16));
                sb.append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return ResourceIndex.sha1(data.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Nullable
    private static byte[] getDecryptLru(String low) {
        synchronized (LRU_LOCK) {
            return DECRYPT_LRU.get(low);
        }
    }

    private static void putDecryptLru(String low, byte[] plain) {
        if (plain.length > LRU_MAX_SINGLE) return;
        synchronized (LRU_LOCK) {
            byte[] prev = DECRYPT_LRU.put(low, plain);
            if (prev != null) lruBytes -= prev.length;
            lruBytes += plain.length;
            var it = DECRYPT_LRU.entrySet().iterator();
            while (lruBytes > LRU_MAX_BYTES && it.hasNext()) {
                var e = it.next();
                lruBytes -= e.getValue().length;
                it.remove();
            }
        }
    }

    private static void writeBytesAtomic(Path file, byte[] data) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.write(tmp, data);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException moveErr) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
            }
            Files.write(file, data);
        }
    }

    private static int deleteTree(Path dir) {
        if (dir == null || !Files.exists(dir)) return 0;
        int deleted = 0;
        try (var walk = Files.walk(dir)) {
            List<Path> items = walk.sorted((a, b) -> Integer.compare(b.getNameCount(), a.getNameCount())).toList();
            for (Path p : items) {
                try {
                    if (Files.isRegularFile(p)) {
                        if (Files.deleteIfExists(p)) deleted++;
                    } else {
                        Files.deleteIfExists(p);
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
        return deleted;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    @Nullable
    private static byte[] fromHex(String hex) {
        if (hex == null || (hex.length() & 1) != 0) return null;
        int len = hex.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
