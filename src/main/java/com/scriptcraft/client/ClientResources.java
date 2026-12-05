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
 * - assets/<ns>/textures/gui/**.png — регистрируются сразу через DynamicTexture (без перезагрузки);
 * - всё остальное (модели, blockstates, текстуры блоков/предметов, lang) попадает в атлас/модели только
 *   при перезагрузке ресурсов, поэтому делается ОДНА Minecraft.reloadResourcePacks() — и только если
 *   такие файлы действительно изменились.
 * Устаревшие файлы из кэша не удаляются (чтобы при переходе между серверами не перекачивать и не
 * перезагружать лишний раз); кэш можно очистить вручную, удалив папку scriptcraft/cache.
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
    private static int totalBatchFiles = 0;
    private static long totalBatchBytes = 0L;
    private static long finishedBatchBytes = 0L;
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

    public static void markExpectingServerManifest() {
        awaitingInitialManifest = true;
        awaitingManifestDeadlineMs = System.currentTimeMillis() + 5000L;
    }

    /** Приём одной сетевой части манифеста с сервера и сборка полного списка. */
    public static void onManifestPart(int partIndex, int partTotal, List<ResourceManifestPacket.Entry> partEntries) {
        awaitingInitialManifest = false;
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
        long limit = ScriptCraftConfig.maxResourceSizeMb() * 1024L * 1024L;
        if (total > limit) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ресурсы сервера ({} КБ) больше лимита maxResourceSizeMb, не скачиваю", total / 1024);
            ClientToasts.push(Messages.toast("resources.too_big", total / 1024 / 1024, ScriptCraftConfig.maxResourceSizeMb()));
            return;
        }
        Path cache = ModPaths.cache();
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
            if (!isUpToDate(file, e)) {
                PENDING.put(e.path(), e);
                request.add(e.path());
            }
        }
        if (request.isEmpty()) {
            ScriptCraft.LOGGER.info("[ScriptCraft] Кэш ресурсов актуален ({} файлов), скачивать нечего", entries.size());
            apply(); // вдруг остались применённые не до конца файлы от прерванной передачи
            ClientLoadScreenRenderer.onManifestUpToDate();
            return;
        }
        totalBatchFiles = request.size();
        for (ResourceManifestPacket.Entry pe : PENDING.values()) {
            totalBatchBytes += Math.max(1L, pe.size());
        }
        ClientLoadScreenRenderer.onPlayDownloadProgress(0, totalBatchFiles, 0.0f, request.get(0));
        ScriptCraft.LOGGER.info("[ScriptCraft] Запрашиваю у сервера {} файлов ресурсов", request.size());
        ResourceRequestPacket.sendChunkedToServer(request);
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
            float prog = totalBatchBytes > 0L ? (float) (finishedBatchBytes + inFlight) / (float) totalBatchBytes : 0f;
            int doneCount = Math.max(0, totalBatchFiles - PENDING.size());
            ClientLoadScreenRenderer.onPlayDownloadProgress(doneCount, totalBatchFiles, prog, p.path());
            return;
        }
        PENDING.remove(p.path());
        BUFFERS.remove(p.path());
        RECEIVED.remove(p.path());
        finishedBatchBytes += Math.max(1L, p.total());
        if (!ResourceIndex.sha1(buffer).equals(expected.sha1())) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ресурс {} пришёл повреждённым (SHA-1 не совпал)", p.path());
        } else {
            try {
                Path file = ModPaths.cache().resolve(p.path());
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.write(tmp, buffer);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                recordShaStat(p.path(), file, p.total(), expected.sha1());
                CHANGED.add(p.path());
            } catch (IOException e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось записать ресурс {} в кэш: {}", p.path(), e.toString());
            }
        }
        int remaining = PENDING.size();
        int doneCount = Math.max(0, totalBatchFiles - remaining);
        long inFlight = 0L;
        for (int r : RECEIVED.values()) inFlight += r;
        float prog = remaining == 0 ? 1.0f : (totalBatchBytes > 0L
                ? (float) (finishedBatchBytes + inFlight) / (float) totalBatchBytes
                : (float) doneCount / (float) Math.max(1, totalBatchFiles));
        String nextOrLastFile = remaining > 0 ? PENDING.keySet().iterator().next() : p.path();
        ClientLoadScreenRenderer.onPlayDownloadProgress(doneCount, totalBatchFiles, prog, nextOrLastFile);
        if (PENDING.isEmpty()) {
            apply();
            ClientLoadScreenRenderer.onAllDownloadsComplete();
        }
    }

    /** Выход из мира: забываем недокачанное (уже записанные файлы остаются в кэше). */
    public static void reset() {
        flushShaCacheIfNeeded(true);
        MANIFEST_ACCUM.clear();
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
    }

    /**
     * Вызывается перед отрисовкой GUI-картинки HUD/экрана. Чинит случай, когда текстура не подхватилась:
     * - картинку уже пытались нарисовать до докачки -> под id лежит "missing" (фиолетово-чёрная клетка);
     * - кэш был актуален уже при входе, а ресурспак-кэш ещё не знает этот namespace -> текстуры нет вовсе.
     * Если файл есть в scriptcraft/cache, он регистрируется как DynamicTexture — без перезахода и перезагрузки.
     * Нет файла — повторная проверка не чаще раза в секунду (он может ещё докачиваться).
     */
    public static void ensureGuiTexture(ResourceLocation id) {
        if (READY.contains(id)) {
            return;
        }
        String path = "assets/" + id.getNamespace() + "/" + id.getPath();
        if (!isGuiTexture(path)) {
            READY.add(id); // не наша забота: атлас блоков/предметов и ванильные картинки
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
        if (Files.isRegularFile(ModPaths.cache().resolve(path)) && registerDynamic(path)) {
            READY.add(id);
            RETRY_AT.remove(id);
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
        synchronized (CHANGED) {
            CHANGED.add(path);
        }
    }

    public static void onBindings(boolean layoutChanged) {
        if (layoutChanged) {
            bindingsReload = true;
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

        if (deferredReloadPending && !inReceivingTerrain && !reloadOverlayActive && mc.getOverlay() == null) {
            deferredReloadPending = false;
            postReloadWorldRefreshPending = true;
            ClientLoadScreenRenderer.markScriptCraftReload();
            mc.reloadResourcePacks();
            return;
        }

        if (postReloadWorldRefreshPending && !reloadOverlayActive && mc.getOverlay() == null) {
            postReloadWorldRefreshPending = false;
            ClientBindings.ensureCustomTabSearchTrees();
            if (mc.level != null && mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        }
    }

    private static void apply() {
        if (CHANGED.isEmpty() && !bindingsReload) {
            return;
        }
        boolean needReload = bindingsReload;
        bindingsReload = false;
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
        }
        if (hasAnim && net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
            PlayerAnimBridge.invalidateCache();
        }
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

    /** assets/<ns>/textures/gui|skins|capes|outfits/... .png — картинки и скины (без перезагрузки ресурспаков). */
    private static boolean isGuiTexture(String path) {
        String[] parts = path.split("/", 4);
        if (!path.endsWith(".png")) return false;
        if (parts.length == 4 && parts[2].equals("textures")
                && (parts[3].startsWith("gui/") || parts[3].startsWith("skins/")
                || parts[3].startsWith("capes/") || parts[3].startsWith("outfits/"))) {
            return true;
        }
        return parts.length == 4 && (parts[2].equals("skins") || parts[2].equals("capes"));
    }

    /** assets/<ns>/player_animation(s)/... .json — анимации PlayerAnimator. */
    private static boolean isPlayerAnimation(String path) {
        String[] parts = path.split("/", 4);
        return parts.length == 4 && (parts[2].equals("player_animation") || parts[2].equals("player_animations"))
                && path.endsWith(".json");
    }

    /**
     * 3D-модели .geo.json, анимации .animation.json и текстуры мобов/брони/свечения загружаются напрямую
     * из scriptcraft/cache/ классом GeoRenderer через DynamicTexture — полная перезагрузка ресурспаков не нужна!
     */
    private static boolean isDynamicGeoAsset(String path) {
        if (path.endsWith(".geo.json") || path.endsWith(".animation.json") || path.endsWith("_glowmask.png")) {
            return true;
        }
        String[] parts = path.split("/", 4);
        if (parts.length == 4 && parts[2].equals("textures") && path.endsWith(".png")) {
            return parts[3].startsWith("entity/") || parts[3].startsWith("armor/");
        }
        return false;
    }

    /** Регистрирует картинку как DynamicTexture под её обычным id (ns:textures/gui/...png). */
    private static boolean registerDynamic(String path) {
        String[] parts = path.split("/", 3); // assets, ns, остальное
        ResourceLocation id = ResourceLocation.tryBuild(parts[1], parts[2]);
        if (id == null) {
            return false;
        }
        try (java.io.InputStream in = Files.newInputStream(ModPaths.cache().resolve(path))) {
            // NativeImage.read(InputStream) читает через off-heap буфер и не переполняет 64 КБ LWJGL MemoryStack на больших PNG!
            NativeImage image = NativeImage.read(in);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
            return true;
        } catch (Throwable e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось загрузить картинку {}: {}", path, e.toString());
            return false;
        }
    }

    private static boolean isUpToDate(Path file, ResourceManifestPacket.Entry e) {
        ensureShaCacheLoaded();
        try {
            if (!Files.isRegularFile(file)) {
                return false;
            }
            var attrs = Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class);
            long size = attrs.size();
            if (size != e.size()) {
                return false;
            }
            long mtime = attrs.lastModifiedTime().toMillis();
            CachedShaStat stat = SHA_CACHE.get(e.path());
            if (stat != null && stat.size() == size && stat.mtimeMillis() == mtime) {
                return stat.sha1().equals(e.sha1());
            }
            String actualSha = ResourceIndex.sha1(Files.readAllBytes(file));
            SHA_CACHE.put(e.path(), new CachedShaStat(size, mtime, actualSha));
            shaCacheDirty = true;
            return actualSha.equals(e.sha1());
        } catch (IOException ex) {
            return false;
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
