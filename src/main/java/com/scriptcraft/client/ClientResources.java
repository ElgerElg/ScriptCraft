package com.scriptcraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.ResourceChunkPacket;
import com.scriptcraft.network.ResourceManifestPacket;
import com.scriptcraft.network.ResourceRequestPacket;
import com.scriptcraft.network.ResourceStatusPacket;
import com.scriptcraft.resources.ClientResourceVault;
import com.scriptcraft.resources.ResourceIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Клиентская часть синхронизации ресурсов.
 *
 * Кэш: scriptcraft/cache/assets/... — он же содержимое скрытого встроенного ресурспака мода
 * ({@link com.scriptcraft.resources.ResourcePacks}), который подключается ещё при запуске игры.
 * Поэтому если кэш уже актуален, при входе на сервер ничего не скачивается и ничего не перезагружается.
 *
 * Применение изменений:
 * - assets/<ns>/textures/gui|ui|hud|icons|skins|capes|outfits/**.png — регистрируются сразу через DynamicTexture;
 * - всё остальное (модели, blockstates, текстуры блоков/предметов, звуки, lang) попадает в атлас/модели
 *   при перезагрузке ресурсов (ОДНА Minecraft.reloadResourcePacks(), только если такие файлы изменились или удалены).
 * При входе на сервер устаревшие файлы в scriptcraft/cache/assets и scriptcraft/cache/fonts, которых нет
 * в манифесте текущего сервера, автоматически удаляются вместе с пустыми папками и кэшами в памяти.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientResources {
    /** Ожидаемые файлы: путь -> запись манифеста. */
    private static final Map<String, ResourceManifestPacket.Entry> PENDING = new HashMap<>();
    /** Собираемые файлы. */
    private static final Map<String, byte[]> BUFFERS = new HashMap<>();
    private static final Map<String, Integer> RECEIVED = new HashMap<>();
    /** Изменённые в кэше файлы, которые ещё не применены. */
    private static final Set<String> CHANGED = new LinkedHashSet<>();
    /** GUI-картинки, которые уже точно есть в TextureManager (проверять больше не нужно). */
    private static final Set<ResourceLocation> READY = new HashSet<>();
    /** Когда снова проверить картинку, которой пока нет ни в ресурсах, ни в кэше (мс). */
    private static final Map<ResourceLocation, Long> RETRY_AT = new HashMap<>();
    /** Актуальные пути из последнего манифеста текущего сервера. */
    private static volatile Set<String> ACTIVE_MANIFEST_PATHS = Set.of();
    private static volatile boolean manifestReceived = false;
    private static volatile int serverMaxResourceSizeMb = 0;
    private static volatile String pendingServerCacheMode = ClientResourceVault.MODE_ENCRYPTED;
    private static volatile byte[] pendingServerVaultKey = new byte[0];
    private static volatile boolean stalePrunedReload = false;
    /**
     * Нужна перезагрузка ресурсов из-за новой раскладки слотов пула. Не сбрасывается при выходе: таблица уже
     * сохранена, и если перезагрузка не успела пройти, она выполнится при следующем входе.
     */
    private static volatile boolean bindingsReload = false;
    private static volatile boolean manifestReceivingParts = false;
    private static volatile boolean awaitingInitialManifest = false;
    private static volatile long awaitingManifestDeadlineMs = 0L;
    private static volatile boolean deferredReloadPending = false;
    private static volatile boolean postReloadWorldRefreshPending = false;
    /** Загружены ли в текущем ResourceManager/TextureManager запечённые серверные ресурсы (включая замены minecraft:*). */
    private static volatile boolean bakedResourcesApplied = false;
    /** Нужно ли после выхода с сервера вернуть ресурспаки Minecraft обратно к ванильным. */
    private static volatile boolean disconnectReloadPending = false;
    /** Все DynamicTexture, зарегистрированные в TextureManager за сессию (освобождаются при выходе). */
    private static final Set<ResourceLocation> REGISTERED_DYNAMIC_TEXTURES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static int totalBatchFiles = 0;
    private static long totalBatchBytes = 0L;
    private static long finishedBatchBytes = 0L;
    private static volatile double liveDownloadPct = 0.0;
    private static volatile int liveDownloadedFilesVal = 0;
    private static volatile int liveTotalFilesVal = 0;
    private static volatile String liveCurrentFilePath = "";
    private static volatile double liveReloadPct = 0.0;
    private static volatile boolean liveReloadActive = false;
    private static long lastDownloadTelemetryMs = 0L;
    private static float lastDownloadTelemetryPct = -1.0f;
    private static boolean telemetryReloadActive = false;
    private static boolean telemetryReloadFinishSent = false;
    private static String telemetryReloadSource = "vanilla";
    private static long lastReloadTelemetryMs = 0L;
    private static float lastReloadTelemetryPct = -1.0f;
    /** Накопитель многочастного манифеста (если файлов > 3000). */
    private static final List<ResourceManifestPacket.Entry> MANIFEST_ACCUM = new ArrayList<>();

    private record CachedShaStat(long size, long mtimeMillis, String sha1) {
    }

    private static final Map<String, CachedShaStat> SHA_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean shaCacheLoaded = false;
    private static volatile boolean shaCacheDirty = false;
    private static long lastShaCacheFlushMs = 0L;

    private ClientResources() {
    }

    /** True, если клиент подключён к удалённому (выделенному) серверу, а не к одиночной игре. */
    public static boolean isRemoteMultiplayer() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.getSingleplayerServer() == null && mc.getConnection() != null;
    }

    /** Получен ли уже манифест ресурсов текущего сервера в этой сессии. */
    public static boolean hasServerManifest() {
        return manifestReceived;
    }

    /** Множество путей из последнего манифеста текущего сервера. */
    public static Set<String> activeManifestPaths() {
        return ACTIVE_MANIFEST_PATHS;
    }

    public static double liveDownloadPercent() { return liveDownloadPct; }
    public static int liveDownloadedFiles() { return liveDownloadedFilesVal; }
    public static int liveRemainingFiles() { return Math.max(0, liveTotalFilesVal - liveDownloadedFilesVal); }
    public static int liveTotalFiles() { return liveTotalFilesVal; }
    public static String liveCurrentFile() { return liveCurrentFilePath; }
    public static String liveCurrentFileName() {
        String s = liveCurrentFilePath;
        if (s == null || s.isEmpty()) return "";
        int sl = s.lastIndexOf('/');
        return sl >= 0 && sl + 1 < s.length() ? s.substring(sl + 1) : s;
    }
    public static double liveReloadPercent() { return liveReloadPct; }
    public static double liveLoadingPercent() { return liveReloadActive ? liveReloadPct : liveDownloadPct; }

    public static void onClientLoggingIn() {
        selectActiveServerCache();
    }

    public static void markExpectingServerManifest() {
        selectActiveServerCache();
        awaitingInitialManifest = true;
        disconnectReloadPending = false;
        awaitingManifestDeadlineMs = System.currentTimeMillis() + 5000L;
    }

    /**
     * Выбирает изолированную папку кэша для текущего сервера ({@code scriptcraft/cache/servers/<ip>/})
     * или одиночной игры ({@code scriptcraft/cache/servers/singleplayer/}), чтобы заход в одиночку или
     * на другой сервер никогда не стирали кэш основного сервера.
     */
    public static synchronized void selectActiveServerCache() {
        String key = resolveCurrentServerCacheKey();
        if (key == null || key.isBlank()) {
            return;
        }
        String prevKey = ModPaths.activeClientCacheKey();
        if (!key.equals(prevKey)) {
            flushShaCacheIfNeeded(true);
            ModPaths.setActiveClientCacheKey(key);
            SHA_CACHE.clear();
            shaCacheLoaded = false;
            shaCacheDirty = false;
            try {
                Files.createDirectories(ModPaths.cache());
            } catch (IOException ignored) {
            }
        }
    }

    @org.jetbrains.annotations.Nullable
    private static String resolveCurrentServerCacheKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return null;
        }
        if (mc.getSingleplayerServer() != null) {
            return "singleplayer";
        }
        var data = mc.getCurrentServer();
        if (data != null && data.ip != null && !data.ip.isBlank()) {
            return ModPaths.sanitizeServerKey(data.ip);
        }
        if (mc.getConnection() != null && mc.getConnection().getConnection() != null
                && mc.getConnection().getConnection().getRemoteAddress() != null) {
            return ModPaths.sanitizeServerKey(mc.getConnection().getConnection().getRemoteAddress().toString());
        }
        return ModPaths.activeClientCacheKey();
    }

    /** Активирует скрытый пак серверных ресурсов (вызывается при login-синхронизации или получении манифеста). */
    public static void activateServerPack() {
        disconnectReloadPending = false;
        com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE = true;
    }

    /** Приём одной сетевой части манифеста с сервера и сборка полного списка. */
    public static void onManifestPart(int partIndex, int partTotal, List<ResourceManifestPacket.Entry> partEntries) {
        onManifestPart(partIndex, partTotal, partEntries, 0);
    }

    /** Приём одной сетевой части манифеста с сервера (включая серверный лимит maxResourceSizeMb). */
    public static void onManifestPart(int partIndex, int partTotal, List<ResourceManifestPacket.Entry> partEntries, int serverMaxMb) {
        onManifestPart(partIndex, partTotal, partEntries, serverMaxMb, ClientResourceVault.MODE_PLAIN, new byte[0]);
    }

    /** Приём одной сетевой части манифеста с сервера (лимит размера + режим защиты кэша + ключ сессии). */
    public static void onManifestPart(int partIndex, int partTotal, List<ResourceManifestPacket.Entry> partEntries,
                                      int serverMaxMb, String cacheMode, byte[] vaultKey) {
        awaitingInitialManifest = false;
        if (serverMaxMb > 0) {
            serverMaxResourceSizeMb = Math.min(2048, serverMaxMb);
        }
        if (partIndex <= 0) {
            pendingServerCacheMode = ClientResourceVault.normalizeMode(cacheMode);
            pendingServerVaultKey = vaultKey == null ? new byte[0] : vaultKey.clone();
        }
        if (partTotal <= 1) {
            manifestReceivingParts = false;
            MANIFEST_ACCUM.clear();
            onManifest(partEntries);
            return;
        }
        if (partIndex <= 0) {
            MANIFEST_ACCUM.clear();
        }
        manifestReceivingParts = (partIndex + 1 < partTotal);
        if (MANIFEST_ACCUM.size() + partEntries.size() <= ResourceManifestPacket.MAX_ENTRIES) {
            MANIFEST_ACCUM.addAll(partEntries);
        }
        if (partIndex + 1 >= partTotal) {
            manifestReceivingParts = false;
            List<ResourceManifestPacket.Entry> full = new ArrayList<>(MANIFEST_ACCUM);
            MANIFEST_ACCUM.clear();
            onManifest(full);
        }
    }

    /** Манифест с сервера: сравниваем с кэшем и запрашиваем недостающее. */
    public static void onManifest(List<ResourceManifestPacket.Entry> entries) {
        // Недокачанное по старому манифесту забываем; уже записанные, но не применённые файлы (CHANGED) — нет.
        PENDING.clear();
        BUFFERS.clear();
        RECEIVED.clear();
        totalBatchFiles = 0;
        totalBatchBytes = 0L;
        finishedBatchBytes = 0L;
        long total = 0;
        for (ResourceManifestPacket.Entry e : entries) {
            total += Math.max(0, e.size());
        }
        int effectiveMaxMb = serverMaxResourceSizeMb > 0
                ? serverMaxResourceSizeMb
                : ScriptCraftConfig.maxResourceSizeMb();
        long limit = effectiveMaxMb * 1024L * 1024L;
        if (total > limit) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ресурсы сервера ({} КБ) больше лимита сервера maxResourceSizeMb ({} МБ), не скачиваю",
                    total / 1024, effectiveMaxMb);
            ClientToasts.push(Messages.toast("resources.too_big", total / 1024 / 1024, effectiveMaxMb));
            return;
        }
        selectActiveServerCache();
        Path cache = ModPaths.cache();
        Set<String> expectedPaths = new HashSet<>(entries.size() * 2);
        List<String> request = new ArrayList<>();
        for (ResourceManifestPacket.Entry e : entries) {
            if (!ResourceIndex.isSafePath(e.path()) || e.size() < 0) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Сервер прислал недопустимый путь ресурса, пропущен: {}", e.path());
                continue;
            }
            Path file = cache.resolve(e.path());
            if (!file.normalize().startsWith(cache.normalize())) {
                continue; // защита от выхода за пределы кэша
            }
            expectedPaths.add(e.path());
        }
        ACTIVE_MANIFEST_PATHS = Set.copyOf(expectedPaths);
        manifestReceived = true;
        disconnectReloadPending = false;

        // Настраиваем режим хранения кэша (encrypted / memory / plain) по серверной политике!
        String cacheMode = ClientResourceVault.normalizeMode(pendingServerCacheMode);
        ClientResourceVault.configureSession(cacheMode, pendingServerVaultKey, cache, expectedPaths);
        // Ключ больше не нужен во временном буфере
        if (pendingServerVaultKey.length > 0) {
            java.util.Arrays.fill(pendingServerVaultKey, (byte) 0);
            pendingServerVaultKey = new byte[0];
        }

        if (ClientResourceVault.isMemoryMode()) {
            // Строгий режим памяти: очищаем любые оставшиеся файлы кэша этого сервера с диска
            int wiped = ClientResourceVault.purgeAllDiskCache(cache);
            if (wiped > 0) {
                ScriptCraft.LOGGER.info("[ScriptCraft] Режим кэша 'memory': удалено {} старых файлов с диска", wiped);
            }
        } else if (ClientResourceVault.isEncryptedMode()) {
            if (!expectedPaths.isEmpty()) {
                int prunedVault = ClientResourceVault.pruneVault(cache, expectedPaths);
                if (prunedVault > 0) {
                    stalePrunedReload = true;
                    ScriptCraft.LOGGER.info("[ScriptCraft] Очистка vault от устаревших файлов: удалено {}", prunedVault);
                }
            }
        } else {
            // MODE_PLAIN: удаляем старый vault (если сервер переключили обратно на plain) и чистим чужой кэш
            ClientResourceVault.purgeVaultDir(cache);
            if (!expectedPaths.isEmpty()) {
                pruneStaleCache(cache, expectedPaths);
            }
        }
        NanoVgEngine.invalidateFontList();
        ClientResourceCatalog.invalidate();

        boolean wasPackActive = com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE;
        boolean hasBakedInManifest = false;
        for (String p : expectedPaths) {
            if (requiresResourcePackReload(p)) {
                hasBakedInManifest = true;
                break;
            }
        }
        boolean hasBindings = com.scriptcraft.resources.AssetBindings.hasActiveBindings();

        if (!expectedPaths.isEmpty() || hasBindings) {
            com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE = true;
            if ((!wasPackActive || !bakedResourcesApplied) && (hasBakedInManifest || hasBindings)) {
                // После выхода с сервера или старта игры пак был выключен -> запекаем кэш 1 перезагрузкой без повторной скачки!
                stalePrunedReload = true;
                bakedResourcesApplied = true;
            }
            // Если в кэше уже лежат GUI-текстуры, заменяющие minecraft:*, зарегистрируем их при входе, даже если кэш актуален.
            for (String p : expectedPaths) {
                if (isGuiTexture(p) && p.toLowerCase(java.util.Locale.ROOT).startsWith("assets/minecraft/")) {
                    CHANGED.add(p);
                }
            }
        } else if (wasPackActive) {
            com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE = false;
            if (bakedResourcesApplied) {
                stalePrunedReload = true;
                bakedResourcesApplied = false;
            }
        }

        int migratedCount = 0;
        int encryptedMigratedCount = 0;
        Path legacyRoot = ModPaths.cacheRoot();
        boolean canMigrateLegacy = !cache.toAbsolutePath().normalize().equals(legacyRoot.toAbsolutePath().normalize());
        for (ResourceManifestPacket.Entry e : entries) {
            if (!expectedPaths.contains(e.path())) {
                continue;
            }
            if (ClientResourceVault.isEncryptedMode()) {
                if (ClientResourceVault.isUpToDate(e.path(), e.sha1(), e.size())) {
                    continue;
                }
                // Авто-миграция уже скачанных до обновления открытых файлов прямо в шифрованный vault (0 байт по сети!)
                Path existingPlain = ResourceIndex.resolveCaseInsensitive(cache, e.path());
                if (existingPlain != null && ClientResourceVault.migratePlainFileToVault(existingPlain, e.path(), e.sha1(), e.size(), true)) {
                    encryptedMigratedCount++;
                    continue;
                }
                if (canMigrateLegacy) {
                    Path legacyPlain = ResourceIndex.resolveCaseInsensitive(legacyRoot, e.path());
                    if (legacyPlain != null && ClientResourceVault.migratePlainFileToVault(legacyPlain, e.path(), e.sha1(), e.size(), true)) {
                        encryptedMigratedCount++;
                        continue;
                    }
                }
                PENDING.put(e.path(), e);
                request.add(e.path());
            } else if (ClientResourceVault.isMemoryMode()) {
                if (ClientResourceVault.isUpToDate(e.path(), e.sha1(), e.size())) {
                    continue;
                }
                PENDING.put(e.path(), e);
                request.add(e.path());
            } else {
                Path file = cache.resolve(e.path());
                if (!isUpToDate(file, e)) {
                    if (canMigrateLegacy && tryReuseFromLegacyCache(legacyRoot, file, e)) {
                        migratedCount++;
                        continue;
                    }
                    PENDING.put(e.path(), e);
                    request.add(e.path());
                }
            }
        }
        if (ClientResourceVault.isEncryptedMode()) {
            // После миграции подчищаем ВСЕ оставшиеся открытые файлы/папки и .sha1_cache.tsv, чтобы на диске не осталось ни одного открытого ресурса!
            int purgedPlain = ClientResourceVault.purgePlaintextCache(cache);
            ClientResourceVault.flushEncryptedIndex(true);
            if (encryptedMigratedCount > 0 || purgedPlain > 0) {
                ScriptCraft.LOGGER.info("[ScriptCraft] Защищённый кэш (AES-256-GCM): автоматически зашифровано {} файлов из старого кэша (0 байт по сети), очищено {} открытых остатков",
                        encryptedMigratedCount, purgedPlain);
            }
        } else if (migratedCount > 0) {
            flushShaCacheIfNeeded(true);
            ScriptCraft.LOGGER.info("[ScriptCraft] Локально перенесено {} файлов из общего кэша в кэш сервера (0 байт по сети)", migratedCount);
        }
        if (request.isEmpty()) {
            ScriptCraft.LOGGER.info("[ScriptCraft] Кэш ресурсов актуален ({} файлов), скачивать нечего", entries.size());
            liveDownloadPct = 100.0;
            liveDownloadedFilesVal = 0;
            liveTotalFilesVal = 0;
            liveCurrentFilePath = "";
            apply(); // вдруг остались применённые не до конца файлы или удалённый устаревший кэш
            ClientLoadScreenRenderer.onManifestUpToDate();
            sendResourceStatus(ResourceStatusPacket.CACHE_UP_TO_DATE, 100.0f, 0, 0, 0L, 0L, "", "");
            return;
        }
        totalBatchFiles = request.size();
        for (ResourceManifestPacket.Entry pe : PENDING.values()) {
            totalBatchBytes += Math.max(1L, pe.size());
        }
        liveDownloadPct = 0.0;
        liveDownloadedFilesVal = 0;
        liveTotalFilesVal = totalBatchFiles;
        liveCurrentFilePath = request.get(0);
        lastDownloadTelemetryMs = System.currentTimeMillis();
        lastDownloadTelemetryPct = 0.0f;
        ClientLoadScreenRenderer.onPlayDownloadProgress(0, totalBatchFiles, 0.0f, request.get(0));
        sendResourceStatus(ResourceStatusPacket.DOWNLOAD_START, 0.0f, 0, totalBatchFiles, 0L, totalBatchBytes, request.get(0), "");
        ScriptCraft.LOGGER.info("[ScriptCraft] Запрашиваю у сервера {} файлов ресурсов", request.size());
        ResourceRequestPacket.sendChunkedToServer(request);
    }

    /**
     * Удаляет из scriptcraft/cache/assets и scriptcraft/cache/fonts все файлы, которых нет
     * в манифесте текущего сервера, чистит пустые папки и сбрасывает затронутые кэши в памяти.
     */
    private static void pruneStaleCache(Path cache, Set<String> expectedPaths) {
        ensureShaCacheLoaded();
        int deleted = 0;
        boolean prunedFont = false;
        boolean prunedAnim = false;
        boolean prunedBaked = false;
        Path normCache = cache.toAbsolutePath().normalize();
        Set<String> expectedLower = new HashSet<>(expectedPaths.size() * 2);
        for (String p : expectedPaths) {
            expectedLower.add(p.toLowerCase(java.util.Locale.ROOT));
        }

        for (String subDir : new String[]{"assets", "fonts"}) {
            Path root = normCache.resolve(subDir);
            if (!Files.isDirectory(root)) continue;
            List<Path> files;
            try (var walk = Files.walk(root)) {
                files = walk.filter(Files::isRegularFile).toList();
            } catch (IOException e) {
                continue;
            }
            for (Path file : files) {
                String rel = normCache.relativize(file).toString().replace('\\', '/');
                String relLow = rel.toLowerCase(java.util.Locale.ROOT);
                // Регистронезависимое сравнение критично на Windows NTFS: папки с заглавными буквами
                // (например Textures/ или Models/) не должны вызывать ложное удаление кэша при каждом входе!
                if (expectedPaths.contains(rel) || expectedLower.contains(relLow)) {
                    continue;
                }
                try {
                    if (Files.deleteIfExists(file)) {
                        deleted++;
                        SHA_CACHE.remove(rel);
                        CHANGED.remove(rel);
                        shaCacheDirty = true;
                        String low = rel.toLowerCase(java.util.Locale.ROOT);
                        if (low.endsWith(".ttf") || low.endsWith(".otf")) {
                            prunedFont = true;
                        } else if (isPlayerAnimation(rel)) {
                            prunedAnim = true;
                        } else if (!isGuiTexture(rel) && !isDynamicGeoAsset(rel)) {
                            prunedBaked = true;
                        }
                    }
                } catch (IOException ex) {
                    ScriptCraft.LOGGER.debug("[ScriptCraft] Не удалось удалить устаревший файл кэша {}: {}", rel, ex.toString());
                }
            }
            // Удаляем опустевшие подпапки (снизу вверх), сохраняя сами корни assets/ и fonts/
            try (var walk = Files.walk(root)) {
                List<Path> dirs = walk.filter(Files::isDirectory)
                        .filter(d -> !d.equals(root))
                        .sorted((a, b) -> Integer.compare(b.getNameCount(), a.getNameCount()))
                        .toList();
                for (Path d : dirs) {
                    try (var s = Files.list(d)) {
                        if (s.findAny().isEmpty()) {
                            Files.deleteIfExists(d);
                        }
                    } catch (IOException ignored) {
                    }
                }
            } catch (IOException ignored) {
            }
        }

        // Чистим индекс SHA-1 от записей удалённых/чужих файлов
        if (SHA_CACHE.keySet().removeIf(k -> !expectedPaths.contains(k))) {
            shaCacheDirty = true;
        }

        if (deleted > 0) {
            ScriptCraft.LOGGER.info("[ScriptCraft] Очистка кэша с других серверов: удалено {} устаревших файлов", deleted);
            READY.clear();
            RETRY_AT.clear();
            ElementRenderer.clearTextureCache();
            ClientDecals.invalidateTextures();
            TexturePreview.clearCache();
            if (prunedFont) {
                NanoVgEngine.clearFontCache();
            }
            if (prunedAnim && net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
                PlayerAnimBridge.invalidateCache();
            }
            com.scriptcraft.client.geo.GeoRenderer.invalidateCaches();
            com.scriptcraft.client.geo.JsonModel3d.invalidateCache();
            com.scriptcraft.registry.GeoHitboxExtractor.invalidateCache();
            com.scriptcraft.client.geo.ScriptFakeNpcRenderer.invalidateCache();
            GuiEntityRenderer.invalidateCache();
            ClientSkinManager.invalidateResourceCaches();
            ClientResourceCatalog.invalidate();
            if (prunedBaked) {
                stalePrunedReload = true;
            }
            flushShaCacheIfNeeded(true);
        }
    }

    /** Кусок файла: собираем, проверяем SHA-1, пишем в кэш. */
    public static void onChunk(ResourceChunkPacket p) {
        ResourceManifestPacket.Entry expected = PENDING.get(p.path());
        if (expected == null || !expected.sha1().equals(p.sha1()) || p.total() != expected.size()
                || p.offset() < 0 || p.offset() + p.data().length > p.total()) {
            return; // не запрашивали или устаревший кусок
        }
        byte[] buffer = BUFFERS.computeIfAbsent(p.path(), k -> new byte[p.total()]);
        System.arraycopy(p.data(), 0, buffer, p.offset(), p.data().length);
        int received = RECEIVED.merge(p.path(), p.data().length, Integer::sum);
        if (received < p.total()) {
            long inFlight = 0L;
            for (int r : RECEIVED.values()) inFlight += r;
            long doneBytesNow = Math.min(totalBatchBytes, finishedBatchBytes + inFlight);
            float prog = totalBatchBytes > 0L ? (float) doneBytesNow / (float) totalBatchBytes : 0f;
            int doneCount = Math.max(0, totalBatchFiles - PENDING.size());
            liveDownloadPct = Math.round(Math.max(0.0, Math.min(100.0, prog * 100.0)) * 10.0) / 10.0;
            liveDownloadedFilesVal = doneCount;
            liveTotalFilesVal = totalBatchFiles;
            liveCurrentFilePath = p.path();
            ClientLoadScreenRenderer.onPlayDownloadProgress(doneCount, totalBatchFiles, prog, p.path());
            maybeSendDownloadProgressTelemetry(prog * 100.0f, doneCount, totalBatchFiles, doneBytesNow, totalBatchBytes, p.path());
            return;
        }
        PENDING.remove(p.path());
        BUFFERS.remove(p.path());
        RECEIVED.remove(p.path());
        finishedBatchBytes += Math.max(1L, p.total());
        boolean okWrite = false;
        if (!ResourceIndex.sha1(buffer).equals(expected.sha1())) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ресурс {} пришёл повреждённым (SHA-1 не совпал)", p.path());
        } else if (ClientResourceVault.isProtectedMode()) {
            if (ClientResourceVault.putAsset(p.path(), expected.sha1(), buffer)) {
                CHANGED.add(p.path());
                okWrite = true;
            }
        } else {
            try {
                Path file = ModPaths.cache().resolve(p.path());
                Files.createDirectories(file.getParent());
                writeBytesSafely(file, buffer);
                recordShaStat(p.path(), file, p.total(), expected.sha1());
                CHANGED.add(p.path());
                okWrite = true;
            } catch (IOException e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось записать ресурс {} в кэш: {}", p.path(), e.toString());
            }
        }
        // Горячая моментальная активация приоритетных текстур/шрифтов (и GUI-текстур) прямо в процессе докачки —
        // чтобы кастомные экраны загрузки сразу показывали картинку без фиолетово-чёрного квадрата!
        if (okWrite && (expected.priority() > 0 || isGuiTexture(p.path()))) {
            String lowPath = p.path().toLowerCase(java.util.Locale.ROOT);
            if (lowPath.endsWith(".png") && lowPath.startsWith("assets/")) {
                String[] parts = p.path().split("/", 3);
                if (parts.length == 3) {
                    ResourceLocation id = ResourceLocation.tryBuild(parts[1], parts[2]);
                    if (id != null && registerDynamicFromBytes(id, buffer, p.path())) {
                        READY.add(id);
                        RETRY_AT.remove(id);
                        ElementRenderer.clearTextureCache();
                    }
                }
            } else if (lowPath.endsWith(".ttf") || lowPath.endsWith(".otf")) {
                NanoVgEngine.clearFontCache();
            }
        }
        int remaining = PENDING.size();
        int doneCount = Math.max(0, totalBatchFiles - remaining);
        long inFlight = 0L;
        for (int r : RECEIVED.values()) inFlight += r;
        long doneBytesNow = remaining == 0 ? totalBatchBytes : Math.min(totalBatchBytes, finishedBatchBytes + inFlight);
        float prog = remaining == 0 ? 1.0f : (totalBatchBytes > 0L
                ? (float) doneBytesNow / (float) totalBatchBytes
                : (float) doneCount / (float) Math.max(1, totalBatchFiles));
        String nextOrLastFile = remaining > 0 ? PENDING.keySet().iterator().next() : p.path();
        liveDownloadPct = remaining == 0 ? 100.0 : Math.round(Math.max(0.0, Math.min(100.0, prog * 100.0)) * 10.0) / 10.0;
        liveDownloadedFilesVal = doneCount;
        liveTotalFilesVal = totalBatchFiles;
        liveCurrentFilePath = nextOrLastFile;
        ClientLoadScreenRenderer.onPlayDownloadProgress(doneCount, totalBatchFiles, prog, nextOrLastFile);
        if (PENDING.isEmpty()) {
            if (ClientResourceVault.isEncryptedMode()) {
                ClientResourceVault.flushEncryptedIndex(true);
            }
            sendResourceStatus(ResourceStatusPacket.DOWNLOAD_FINISH, 100.0f, totalBatchFiles, totalBatchFiles,
                    totalBatchBytes, totalBatchBytes, p.path(), "");
            apply();
            ClientLoadScreenRenderer.onAllDownloadsComplete();
        } else {
            maybeSendDownloadProgressTelemetry(prog * 100.0f, doneCount, totalBatchFiles, doneBytesNow, totalBatchBytes, nextOrLastFile);
        }
    }

    /**
     * Выход с сервера / из мира: выключаем скрытый серверный ресурспак (не удаляя кэш на диске!),
     * освобождаем все зарегистрированные DynamicTexture (включая замены minecraft:*) и планируем
     * возврат ресурспаков Minecraft обратно в ванильное состояние.
     */
    public static void reset() {
        flushShaCacheIfNeeded(true);
        ClientResourceVault.clearSession();
        pendingServerCacheMode = ClientResourceVault.MODE_ENCRYPTED;
        if (pendingServerVaultKey.length > 0) {
            java.util.Arrays.fill(pendingServerVaultKey, (byte) 0);
            pendingServerVaultKey = new byte[0];
        }
        ModPaths.setActiveClientCacheKey(null);
        SHA_CACHE.clear();
        shaCacheLoaded = false;
        shaCacheDirty = false;
        telemetryReloadActive = false;
        telemetryReloadFinishSent = false;
        telemetryReloadSource = "vanilla";
        liveDownloadPct = 0.0;
        liveDownloadedFilesVal = 0;
        liveTotalFilesVal = 0;
        liveCurrentFilePath = "";
        liveReloadPct = 0.0;
        liveReloadActive = false;
        lastDownloadTelemetryMs = 0L;
        lastDownloadTelemetryPct = -1.0f;
        lastReloadTelemetryMs = 0L;
        lastReloadTelemetryPct = -1.0f;
        boolean hadDynamicMinecraft = false;
        for (ResourceLocation id : REGISTERED_DYNAMIC_TEXTURES) {
            if ("minecraft".equals(id.getNamespace())) {
                hadDynamicMinecraft = true;
                break;
            }
        }
        boolean needVanillaRestore = com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE
                || bakedResourcesApplied
                || hadDynamicMinecraft;

        // Сначала выключаем скрытый пак, чтобы при reloadResourcePacks() он был полностью пустым!
        com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE = false;
        bakedResourcesApplied = false;

        MANIFEST_ACCUM.clear();
        ACTIVE_MANIFEST_PATHS = Set.of();
        manifestReceived = false;
        serverMaxResourceSizeMb = 0;
        stalePrunedReload = false;
        bindingsReload = false;
        manifestReceivingParts = false;
        awaitingInitialManifest = false;
        deferredReloadPending = false;
        postReloadWorldRefreshPending = false;
        PENDING.clear();
        BUFFERS.clear();
        RECEIVED.clear();
        totalBatchFiles = 0;
        totalBatchBytes = 0L;
        finishedBatchBytes = 0L;
        CHANGED.clear();
        READY.clear();
        RETRY_AT.clear();

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null && !REGISTERED_DYNAMIC_TEXTURES.isEmpty()) {
            for (ResourceLocation id : List.copyOf(REGISTERED_DYNAMIC_TEXTURES)) {
                try {
                    mc.getTextureManager().release(id);
                } catch (Throwable ignored) {
                }
            }
        }
        REGISTERED_DYNAMIC_TEXTURES.clear();

        NanoVgEngine.clearFontCache();
        ElementRenderer.clearTextureCache();
        ClientDecals.invalidateTextures();
        TexturePreview.clearCache();
        ClientResourceCatalog.invalidate();
        com.scriptcraft.client.geo.GeoRenderer.invalidateCaches();
        com.scriptcraft.client.geo.JsonModel3d.invalidateCache();
        ClientSkinManager.invalidateResourceCaches();
        if (net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.invalidateCache();
        }
        if (needVanillaRestore) {
            disconnectReloadPending = true;
            ScriptCraft.LOGGER.info("[ScriptCraft] Выход с сервера: выгружаю серверные ресурсы обратно в обычные ванильные.");
        }
    }

    /**
     * Вызывается перед отрисовкой GUI-картинки HUD/экрана. Чинит случай, когда текстура не подхватилась:
     * - картинку уже пытались нарисовать до докачки -> под id лежит "missing" (фиолетово-чёрная клетка);
     * - кэш был актуален уже при входе, а ресурспак-кэш ещё не знает этот namespace -> текстуры нет вовсе.
     * Если файл есть в scriptcraft/cache, он регистрируется как DynamicTexture — без перезахода и перезагрузки.
     * Нет файла — повторная проверка не чаще раза в секунду (он может ещё докачиваться).
     */
    /** Регистрирует динамическую текстуру для произвольного пути {@code assets/<ns>/textures/...png}, если файл есть в кэше/ресурсах. */
    @org.jetbrains.annotations.Nullable
    public static ResourceLocation ensureDynamicTextureFromPath(String relAssetPath, @org.jetbrains.annotations.Nullable Path explicitFile) {
        if (relAssetPath == null || !relAssetPath.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
            return null;
        }
        String norm = relAssetPath.replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
        if (!norm.startsWith("assets/")) return null;
        String rest = norm.substring("assets/".length());
        int sl = rest.indexOf('/');
        if (sl <= 0 || sl >= rest.length() - 1) return null;
        ResourceLocation id = ResourceLocation.tryParse(rest.substring(0, sl) + ":" + rest.substring(sl + 1));
        if (id == null) return null;
        if (READY.contains(id)) return id;
        if (explicitFile == null && ClientResourceVault.isProtectedMode()) {
            byte[] raw = ClientResourceVault.readBytes(norm);
            if (raw != null && registerDynamicFromBytes(id, raw, norm)) {
                READY.add(id);
                RETRY_AT.remove(id);
                return id;
            }
        }
        Path file = explicitFile != null ? explicitFile : ResourceIndex.resolveCaseInsensitive(ModPaths.cache(), norm);
        if (file == null && !isRemoteMultiplayer()) {
            file = ResourceIndex.resolveCaseInsensitive(ModPaths.resources(), norm);
        }
        if (file != null && registerDynamicFromFile(id, file)) {
            READY.add(id);
            RETRY_AT.remove(id);
            return id;
        }
        return null;
    }

    /**
     * True, если эта картинка прямо сейчас стоит в очереди докачки с сервера и ещё не загружена в TextureManager.
     * Позволяет ElementRenderer не рисовать фиолетово-чёрную клетку «missing texture» на кастомном экране загрузки
     * в первые доли секунды, пока приоритетный PNG летит по сети!
     */
    public static boolean isTexturePendingDownload(ResourceLocation id) {
        if (id == null || READY.contains(id) || PENDING.isEmpty()) {
            return false;
        }
        String path = ("assets/" + id.getNamespace() + "/" + id.getPath()).toLowerCase(java.util.Locale.ROOT);
        if (PENDING.containsKey(path)) {
            return true;
        }
        for (String key : PENDING.keySet()) {
            if (key.equalsIgnoreCase(path)) {
                return true;
            }
        }
        return false;
    }

    public static void ensureGuiTexture(ResourceLocation id) {
        if (READY.contains(id)) {
            return;
        }
        String path = "assets/" + id.getNamespace() + "/" + id.getPath();
        if (!path.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
            READY.add(id);
            return;
        }
        long now = System.currentTimeMillis();
        Long retry = RETRY_AT.get(id);
        if (retry != null && now < retry) {
            return;
        }
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        // Версия getTexture с запасным значением НЕ загружает текстуру, только смотрит, что зарегистрировано.
        AbstractTexture current = textures.getTexture(id, null);
        if (current != null && current != MissingTextureAtlasSprite.getTexture()) {
            READY.add(id);
            return;
        }
        if ((com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE || manifestReceived)
                && ClientResourceVault.isProtectedMode()) {
            byte[] raw = ClientResourceVault.readBytes(path);
            if (raw != null && registerDynamicFromBytes(id, raw, path)) {
                READY.add(id);
                RETRY_AT.remove(id);
                return;
            }
        }
        Path found = (com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE || manifestReceived)
                ? ResourceIndex.resolveCaseInsensitive(ModPaths.cache(), path)
                : null;
        if (found == null && !isRemoteMultiplayer()) {
            found = ResourceIndex.resolveCaseInsensitive(ModPaths.resources(), path);
        }
        if (found != null && registerDynamicFromFile(id, found)) {
            READY.add(id);
            RETRY_AT.remove(id);
        } else if (!isGuiTexture(path)) {
            READY.add(id); // ванильная/модовая текстура из ResourceManager
        } else {
            // Пусть пока рисуется как есть (ресурспак или "missing"); проверим ещё раз позже.
            RETRY_AT.put(id, now + 1000L);
        }
    }

    /**
     * Пришла таблица привязок. layoutChanged — модели слотов пула указывают на другие id: их нужно "запечь"
     * перезагрузкой ресурсов. Если файлы ещё докачиваются — перезагрузка будет одна, после докачки.
     */
    public static void markLoginBakePending() {
        bindingsReload = true;
    }

    public static void recordLoginCachedFile(String path) {
        activateServerPack();
        synchronized (CHANGED) {
            CHANGED.add(path);
        }
    }

    public static void onBindings(boolean layoutChanged) {
        boolean hasBindings = com.scriptcraft.resources.AssetBindings.hasActiveBindings();
        if (hasBindings) {
            boolean wasActive = com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE;
            com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE = true;
            disconnectReloadPending = false;
            if (!wasActive || !bakedResourcesApplied) {
                layoutChanged = true;
            }
        }
        if (layoutChanged) {
            bindingsReload = true;
            bakedResourcesApplied = true;
        }
        if (bindingsReload && PENDING.isEmpty() && !manifestReceivingParts && !awaitingInitialManifest) {
            apply();
        }
    }

    /**
     * Клиентский тик: безопасно выполняет отложенную перезагрузку ресурсов ПОСЛЕ закрытия ReceivingLevelScreen
     * и завершения предыдущего LoadingOverlay, а после окончания перезагрузки принудительно обновляет чанки мира
     * ({@code levelRenderer.allChanged()}), устраняя баг пропавших чанков и невидимых игроков!
     */
    public static void clientTick(Minecraft mc) {
        if (mc == null) return;
        flushShaCacheIfNeeded(false);

        if (awaitingInitialManifest && System.currentTimeMillis() >= awaitingManifestDeadlineMs) {
            awaitingInitialManifest = false;
            if (bindingsReload && PENDING.isEmpty() && !manifestReceivingParts) {
                apply();
            }
        }

        boolean inReceivingTerrain = mc.screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen;
        boolean reloadOverlayActive = mc.getOverlay() instanceof net.minecraft.client.gui.screens.LoadingOverlay;

        trackReloadTelemetry(mc, reloadOverlayActive);

        if (disconnectReloadPending && mc.level == null && !reloadOverlayActive && mc.getOverlay() == null) {
            disconnectReloadPending = false;
            mc.reloadResourcePacks();
            return;
        }

        if (deferredReloadPending && !inReceivingTerrain && !reloadOverlayActive && mc.getOverlay() == null) {
            deferredReloadPending = false;
            postReloadWorldRefreshPending = true;
            ClientLoadScreenRenderer.markScriptCraftReload();
            mc.reloadResourcePacks();
            return;
        }

        if (postReloadWorldRefreshPending && !reloadOverlayActive && mc.getOverlay() == null) {
            postReloadWorldRefreshPending = false;
            com.scriptcraft.registry.ScriptBlock.invalidateAllCaches();
            ClientBindings.ensureCustomTabSearchTrees();
            if (mc.level != null && mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        }
    }

    private static void apply() {
        if (CHANGED.isEmpty() && !bindingsReload && !stalePrunedReload) {
            return;
        }
        boolean needReload = bindingsReload || stalePrunedReload;
        bindingsReload = false;
        stalePrunedReload = false;
        int gui = 0;
        boolean hasAnim = false;
        boolean hasFont = false;
        for (String path : CHANGED) {
            if (isGuiTexture(path)) {
                if (registerDynamic(path)) {
                    String[] parts = path.split("/", 3);
                    ResourceLocation id = ResourceLocation.tryBuild(parts[1], parts[2]);
                    if (id != null) {
                        READY.add(id);
                        RETRY_AT.remove(id);
                    }
                    gui++;
                    continue;
                }
            }
            if (isPlayerAnimation(path)) {
                hasAnim = true;
                continue;
            }
            if (isDynamicGeoAsset(path)) {
                continue;
            }
            String lowPath = path.toLowerCase(java.util.Locale.ROOT);
            if (lowPath.endsWith(".ttf") || lowPath.endsWith(".otf")) {
                hasFont = true;
                continue;
            }
            needReload = true;
        }
        if (hasFont) {
            NanoVgEngine.clearFontCache();
        } else {
            NanoVgEngine.invalidateFontList();
        }
        if (hasAnim && net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.invalidateCache();
        }
        ElementRenderer.clearTextureCache();
        ClientDecals.invalidateTextures();
        TexturePreview.clearCache();
        com.scriptcraft.client.geo.GeoRenderer.invalidateCaches();
        com.scriptcraft.registry.GeoHitboxExtractor.invalidateCache();
        com.scriptcraft.client.geo.ScriptFakeNpcRenderer.invalidateCache();
        GuiEntityRenderer.invalidateCache();
        ClientSkinManager.invalidateResourceCaches();
        ClientResourceCatalog.invalidate();
        flushShaCacheIfNeeded(true);
        ScriptCraft.LOGGER.info("[ScriptCraft] Ресурсы обновлены: {} файлов, GUI-картинок без перезагрузки: {}", CHANGED.size(), gui);
        CHANGED.clear();
        if (needReload) {
            if (com.scriptcraft.resources.GeneratedAssetsPack.ACTIVE) {
                bakedResourcesApplied = true;
            }
            // Безопасная перезагрузка: если сейчас идёт «Загрузка территории» (ReceivingLevelScreen) или уже активен
            // LoadingOverlay (когда повторный reloadResourcePacks() проглатывается ваниллой!), откладываем до clientTick,
            // а сразу после завершения перезагрузки вызываем levelRenderer.allChanged() для перерисовки всех чанков и игроков.
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen
                    || mc.getOverlay() != null) {
                deferredReloadPending = true;
            } else {
                postReloadWorldRefreshPending = true;
                ClientLoadScreenRenderer.markScriptCraftReload();
                mc.reloadResourcePacks();
            }
        }
    }

    /** Нужна ли перезагрузка ресурспаков Minecraft (модели, blockstates, звуки, lang, текстуры блоков/предметов, шрифты json). */
    private static boolean requiresResourcePackReload(String path) {
        String low = path.toLowerCase(java.util.Locale.ROOT);
        if (low.endsWith(".ttf") || low.endsWith(".otf")) return false;
        if (isGuiTexture(path)) return false;
        if (isPlayerAnimation(path)) return false;
        if (isDynamicGeoAsset(path)) return false;
        return true;
    }

    /** assets/<ns>/textures/gui|ui|hud|icons|skins|capes|outfits/... .png — картинки и скины (без перезагрузки ресурспаков). */
    private static boolean isGuiTexture(String path) {
        String low = path.toLowerCase(java.util.Locale.ROOT);
        if (!low.endsWith(".png")) return false;
        String[] parts = low.split("/", 4);
        if (parts.length == 4 && parts[2].equals("textures")
                && (parts[3].startsWith("gui/") || parts[3].startsWith("ui/")
                || parts[3].startsWith("hud/") || parts[3].startsWith("icons/")
                || parts[3].startsWith("skins/") || parts[3].startsWith("capes/")
                || parts[3].startsWith("outfits/"))) {
            return true;
        }
        return parts.length == 4 && (parts[2].equals("skins") || parts[2].equals("capes"));
    }

    /** assets/<ns>/player_animation(s)/... .json — анимации PlayerAnimator. */
    private static boolean isPlayerAnimation(String path) {
        String low = path.toLowerCase(java.util.Locale.ROOT);
        String[] parts = low.split("/", 4);
        return parts.length == 4 && (parts[2].equals("player_animation") || parts[2].equals("player_animations"))
                && low.endsWith(".json");
    }

    /**
     * 3D-модели .geo.json, анимации .animation.json и текстуры мобов/брони/свечения загружаются напрямую
     * из scriptcraft/cache/ классом GeoRenderer через DynamicTexture — полная перезагрузка ресурспаков не нужна!
     */
    private static boolean isDynamicGeoAsset(String path) {
        String low = path.toLowerCase(java.util.Locale.ROOT);
        if (low.endsWith(".geo.json") || low.endsWith(".animation.json") || low.endsWith("_glowmask.png")) {
            return true;
        }
        String[] parts = low.split("/", 4);
        if (parts.length == 4 && parts[2].equals("textures") && low.endsWith(".png")) {
            return parts[3].startsWith("entity/") || parts[3].startsWith("armor/");
        }
        return false;
    }

    /** Регистрирует картинку как DynamicTexture под её обычным id (ns:textures/gui/...png). */
    private static boolean registerDynamic(String path) {
        String[] parts = path.toLowerCase(java.util.Locale.ROOT).split("/", 3); // assets, ns, остальное
        if (parts.length < 3) return false;
        ResourceLocation id = ResourceLocation.tryBuild(parts[1], parts[2]);
        if (id == null) {
            return false;
        }
        if (ClientResourceVault.isProtectedMode()) {
            byte[] raw = ClientResourceVault.readBytes(path);
            return raw != null && registerDynamicFromBytes(id, raw, path);
        }
        Path file = ResourceIndex.resolveCaseInsensitive(ModPaths.cache(), path);
        return file != null && registerDynamicFromFile(id, file);
    }

    private static boolean registerDynamicFromBytes(ResourceLocation id, byte[] raw, String label) {
        try (java.io.InputStream in = new java.io.ByteArrayInputStream(raw)) {
            NativeImage image = NativeImage.read(in);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
            REGISTERED_DYNAMIC_TEXTURES.add(id);
            if ("minecraft".equals(id.getNamespace())) {
                bakedResourcesApplied = true;
            }
            return true;
        } catch (Throwable e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось загрузить защищённую картинку {}: {}", label, e.toString());
            return false;
        }
    }

    private static boolean registerDynamicFromFile(ResourceLocation id, Path file) {
        try (java.io.InputStream in = Files.newInputStream(file)) {
            // NativeImage.read(InputStream) читает через off-heap буфер и не переполняет 64 КБ LWJGL MemoryStack на больших PNG!
            NativeImage image = NativeImage.read(in);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
            REGISTERED_DYNAMIC_TEXTURES.add(id);
            if ("minecraft".equals(id.getNamespace())) {
                bakedResourcesApplied = true;
            }
            return true;
        } catch (Throwable e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось загрузить картинку {}: {}", file, e.toString());
            return false;
        }
    }

    private static boolean isUpToDate(Path file, ResourceManifestPacket.Entry e) {
        ensureShaCacheLoaded();
        try {
            Path resolved = Files.isRegularFile(file)
                    ? file
                    : ResourceIndex.resolveCaseInsensitive(ModPaths.cache(), e.path());
            if (resolved == null || !Files.isRegularFile(resolved)) {
                return false;
            }
            var attrs = Files.readAttributes(resolved, java.nio.file.attribute.BasicFileAttributes.class);
            long size = attrs.size();
            if (size != e.size()) {
                return false;
            }
            long mtime = attrs.lastModifiedTime().toMillis();
            CachedShaStat stat = SHA_CACHE.get(e.path());
            if (stat != null && stat.size() == size && stat.mtimeMillis() == mtime) {
                return stat.sha1().equals(e.sha1());
            }
            String actualSha = ResourceIndex.sha1(Files.readAllBytes(resolved));
            SHA_CACHE.put(e.path(), new CachedShaStat(size, mtime, actualSha));
            shaCacheDirty = true;
            return actualSha.equals(e.sha1());
        } catch (IOException ex) {
            return false;
        }
    }

    /** Переносит совпадающий по SHA-1 файл из старого общего scriptcraft/cache/ в кэш сервера без скачивания по сети. */
    private static boolean tryReuseFromLegacyCache(Path legacyRoot, Path targetFile, ResourceManifestPacket.Entry e) {
        try {
            Path legacyFile = ResourceIndex.resolveCaseInsensitive(legacyRoot, e.path());
            if (legacyFile == null || !Files.isRegularFile(legacyFile)) {
                return false;
            }
            if (Files.size(legacyFile) != e.size()) {
                return false;
            }
            byte[] bytes = Files.readAllBytes(legacyFile);
            if (!ResourceIndex.sha1(bytes).equals(e.sha1())) {
                return false;
            }
            Files.createDirectories(targetFile.getParent());
            writeBytesSafely(targetFile, bytes);
            recordShaStat(e.path(), targetFile, bytes.length, e.sha1());
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    /** Атомарная запись через .tmp с безопасным откатом на прямую запись при блокировке файла на Windows. */
    private static void writeBytesSafely(Path file, byte[] data) throws IOException {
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

    private static void maybeSendDownloadProgressTelemetry(
            float pct, int doneFiles, int totalFiles, long doneBytes, long totalBytes, String filePath
    ) {
        long now = System.currentTimeMillis();
        if (now - lastDownloadTelemetryMs < 100L && Math.abs(pct - lastDownloadTelemetryPct) < 1.5f) {
            return;
        }
        lastDownloadTelemetryMs = now;
        lastDownloadTelemetryPct = pct;
        sendResourceStatus(ResourceStatusPacket.DOWNLOAD_PROGRESS, pct, doneFiles, totalFiles, doneBytes, totalBytes, filePath, "");
    }

    private static void trackReloadTelemetry(Minecraft mc, boolean reloadOverlayActive) {
        if (mc == null || mc.player == null || mc.level == null || mc.getConnection() == null) {
            telemetryReloadActive = false;
            telemetryReloadFinishSent = false;
            return;
        }
        if (reloadOverlayActive) {
            var lo = (net.minecraft.client.gui.screens.LoadingOverlay) mc.getOverlay();
            var reload = ((com.scriptcraft.mixin.LoadingOverlayAccessor) lo).scriptcraft$getReload();
            long fadeOutStart = ((com.scriptcraft.mixin.LoadingOverlayAccessor) lo).scriptcraft$getFadeOutStart();
            float rawProg = reload != null ? reload.getActualProgress() : 0.5f;
            float pct = Math.max(0.0f, Math.min(100.0f, rawProg * 100.0f));
            boolean reloadDone = fadeOutStart > -1L || (reload != null && reload.isDone());
            liveReloadActive = true;
            liveReloadPct = reloadDone ? 100.0 : Math.round(pct * 10.0) / 10.0;
            if (!telemetryReloadActive) {
                telemetryReloadActive = true;
                telemetryReloadFinishSent = false;
                telemetryReloadSource = ClientLoadScreenRenderer.isScriptCraftReloadActive() ? "scriptcraft" : "vanilla";
                lastReloadTelemetryMs = System.currentTimeMillis();
                lastReloadTelemetryPct = pct;
                sendResourceStatus(ResourceStatusPacket.RELOAD_START, pct, 0, 0, 0L, 0L, "", telemetryReloadSource);
            }
            if (reloadDone) {
                if (!telemetryReloadFinishSent) {
                    telemetryReloadFinishSent = true;
                    sendResourceStatus(ResourceStatusPacket.RELOAD_FINISH, 100.0f, 0, 0, 0L, 0L, "", telemetryReloadSource);
                }
            } else {
                long now = System.currentTimeMillis();
                if (now - lastReloadTelemetryMs >= 125L || Math.abs(pct - lastReloadTelemetryPct) >= 2.0f) {
                    lastReloadTelemetryMs = now;
                    lastReloadTelemetryPct = pct;
                    sendResourceStatus(ResourceStatusPacket.RELOAD_PROGRESS, pct, 0, 0, 0L, 0L, "", telemetryReloadSource);
                }
            }
        } else if (telemetryReloadActive) {
            liveReloadActive = false;
            liveReloadPct = 100.0;
            if (!telemetryReloadFinishSent) {
                sendResourceStatus(ResourceStatusPacket.RELOAD_FINISH, 100.0f, 0, 0, 0L, 0L, "", telemetryReloadSource);
            }
            telemetryReloadActive = false;
            telemetryReloadFinishSent = false;
        }
    }

    private static void sendResourceStatus(
            byte action, float percent, int doneFiles, int totalFiles,
            long doneBytes, long totalBytes, String currentFile, String source
    ) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.getConnection() == null || mc.player == null) {
                return;
            }
            ModNetwork.sendToServer(new ResourceStatusPacket(
                    action, percent, doneFiles, totalFiles, doneBytes, totalBytes,
                    currentFile == null ? "" : currentFile, source == null ? "" : source
            ));
        } catch (Throwable ignored) {
        }
    }

    private static void recordShaStat(String relPath, Path file, long size, String sha1) {
        ensureShaCacheLoaded();
        try {
            long mtime = Files.getLastModifiedTime(file).toMillis();
            SHA_CACHE.put(relPath, new CachedShaStat(size, mtime, sha1));
            shaCacheDirty = true;
        } catch (IOException ignored) {
        }
    }

    private static synchronized void ensureShaCacheLoaded() {
        if (shaCacheLoaded) return;
        shaCacheLoaded = true;
        Path idxFile = ModPaths.cache().resolve(".sha1_cache.tsv");
        if (!Files.isRegularFile(idxFile)) return;
        try {
            for (String line : Files.readAllLines(idxFile, java.nio.charset.StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", 4);
                if (p.length == 4) {
                    long sz = Long.parseLong(p[1]);
                    long mt = Long.parseLong(p[2]);
                    SHA_CACHE.put(p[0], new CachedShaStat(sz, mt, p[3]));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void flushShaCacheIfNeeded(boolean force) {
        if (!shaCacheDirty) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastShaCacheFlushMs < 3000L) return;
        shaCacheDirty = false;
        lastShaCacheFlushMs = now;
        try {
            Path idxFile = ModPaths.cache().resolve(".sha1_cache.tsv");
            Files.createDirectories(idxFile.getParent());
            StringBuilder sb = new StringBuilder(SHA_CACHE.size() * 80);
            for (Map.Entry<String, CachedShaStat> en : SHA_CACHE.entrySet()) {
                CachedShaStat st = en.getValue();
                sb.append(en.getKey()).append('\t')
                        .append(st.size()).append('\t')
                        .append(st.mtimeMillis()).append('\t')
                        .append(st.sha1()).append('\n');
            }
            Path tmp = idxFile.resolveSibling(".sha1_cache.tsv.tmp");
            Files.writeString(tmp, sb.toString(), java.nio.charset.StandardCharsets.UTF_8);
            Files.move(tmp, idxFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
    }

}
