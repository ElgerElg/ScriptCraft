package com.scriptcraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.parser.SkinDefinition;
import com.scriptcraft.skin.PlayerSkinData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Единый клиентский движок кастомных скинов ScriptCraft (v1.2.4):
 * <ul>
 *     <li>Источники: пресеты {@code define skin <id>:}, файлы из {@code scriptcraft/resources/}, прямые HTTP/HTTPS ссылки и ники игроков;</li>
 *     <li>Полная поддержка HD-скинов (128×128, 256×256, 512×512, 1024×1024, 2048×2048) и авто-конвертация старых 2:1 скинов (64×32, 128×64...);</li>
 *     <li>Полупрозрачные и прозрачные скины (сохранение полного alpha-канала на обоих слоях без зачистки ваниллы);</li>
 *     <li>Многослойные скины-конструкторы ({@code layers}) — наложение одежды/формы/крови поверх базового скина игрока;</li>
 *     <li>Светящийся в темноте слой ({@code glow}), кастомные плащи и элитры ({@code cape}), покадровые анимированные скины ({@code fps});</li>
 *     <li>Дисковое кэширование скачанных скинов и профилей в {@code scriptcraft/cache/skins/}.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class ClientSkinManager {
    private static final int MAX_DOWNLOAD_BYTES = 8 * 1024 * 1024;
    private static final int MAX_COMPOSITE_DIM = 2048;
    private static final long NICK_CACHE_TTL_MS = 24L * 3600L * 1000L;

    public record ResolvedSkin(
            ResourceLocation texture,
            boolean slim,
            boolean translucent,
            @Nullable ResourceLocation glowTexture,
            @Nullable ResourceLocation capeTexture,
            boolean ready
    ) {
    }

    private static final class RawImageEntry {
        volatile byte[] pngBytes;
        volatile boolean slimHint;
        volatile String capeUrl = "";
        volatile boolean ready;
        volatile boolean loading;
        volatile long retryAfterMs;
    }

    private static final class UploadedFrames {
        final List<ResourceLocation> frames;
        final boolean slim;
        final boolean hasSemiAlpha;

        UploadedFrames(List<ResourceLocation> frames, boolean slim, boolean hasSemiAlpha) {
            this.frames = frames;
            this.slim = slim;
            this.hasSemiAlpha = hasSemiAlpha;
        }

        ResourceLocation frameAt(int fps) {
            if (frames.isEmpty()) return DefaultPlayerSkin.getDefaultSkin();
            if (frames.size() == 1 || fps <= 0) return frames.get(0);
            int idx = (int) ((System.currentTimeMillis() * Math.max(1, fps) / 1000L) % frames.size());
            return frames.get(Math.max(0, idx));
        }
    }

    private static final ExecutorService IO_POOL = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "ScriptCraft-SkinEngine");
        t.setDaemon(true);
        return t;
    });

    /** Синхронизированные с сервера скины игроков (UUID -> PlayerSkinData). */
    private static final Map<UUID, PlayerSkinData> PLAYER_SKINS = new ConcurrentHashMap<>();
    /** Кэш сырых PNG-байтов по нормализованному источнику (res/url/nick). */
    private static final Map<String, RawImageEntry> RAW_CACHE = new ConcurrentHashMap<>();
    /** Кэш загруженных в GPU текстур (включая склеенные композиты слоёв и нарезанные кадры анимации). */
    private static final Map<String, UploadedFrames> GPU_CACHE = new ConcurrentHashMap<>();
    /** Кэш загруженных плащей. */
    private static final Map<String, ResourceLocation> CAPE_GPU_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> FAILED_SPECS = ConcurrentHashMap.newKeySet();

    private static final ThreadLocal<Boolean> IN_VANILLA_LOOKUP = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile boolean guiPreviewTranslucentOverride = false;
    private static volatile ResourceLocation guiPreviewGlowOverride = null;
    private static int texSeq = 0;

    private ClientSkinManager() {
    }

    public static void setGuiPreviewOverrides(boolean translucent, @Nullable ResourceLocation glow) {
        guiPreviewTranslucentOverride = translucent;
        guiPreviewGlowOverride = glow;
    }

    public static void clearGuiPreviewOverrides() {
        guiPreviewTranslucentOverride = false;
        guiPreviewGlowOverride = null;
    }

    public static boolean isInVanillaLookup() {
        return Boolean.TRUE.equals(IN_VANILLA_LOOKUP.get());
    }

    public static void onSyncPacket(boolean fullSnapshot, Map<UUID, PlayerSkinData> updated, List<UUID> removed) {
        if (fullSnapshot) {
            PLAYER_SKINS.clear();
        }
        if (removed != null) {
            for (UUID id : removed) {
                PLAYER_SKINS.remove(id);
            }
        }
        if (updated != null) {
            for (Map.Entry<UUID, PlayerSkinData> e : updated.entrySet()) {
                if (e.getValue() == null || e.getValue().isEmpty()) {
                    PLAYER_SKINS.remove(e.getKey());
                } else {
                    PLAYER_SKINS.put(e.getKey(), e.getValue());
                }
            }
        }
    }

    public static void resetSession() {
        PLAYER_SKINS.clear();
    }

    public static void invalidateResourceCaches() {
        GPU_CACHE.clear();
        CAPE_GPU_CACHE.clear();
        RAW_CACHE.entrySet().removeIf(e -> e.getKey().startsWith("res:") || e.getKey().startsWith("vanilla:"));
        FAILED_SPECS.clear();
    }

    @Nullable
    public static SkinDefinition findPreset(String rawId) {
        if (rawId == null || rawId.isBlank()) return null;
        SkinDefinition fromSnap = Bindings.current().skinById(rawId);
        if (fromSnap != null) return fromSnap;
        return ScriptLoader.getProgram().skin(rawId);
    }

    @Nullable
    public static PlayerSkinData getEffectivePlayerData(UUID uuid) {
        if (uuid == null) return null;
        PlayerSkinData raw = PLAYER_SKINS.get(uuid);
        if (raw == null || raw.isEmpty()) return null;
        SkinDefinition preset = !raw.source().isEmpty() ? findPreset(raw.source()) : null;
        return preset != null ? raw.resolveWithPreset(preset) : raw;
    }

    /** Разрешает конфигурацию скина для реального игрока по его UUID (используется в Mixin игрока и Tab-листа). */
    @Nullable
    public static ResolvedSkin resolveForPlayer(UUID uuid, @Nullable ResourceLocation vanillaBaseSkin, boolean vanillaSlim) {
        if (isInVanillaLookup()) return null;
        PlayerSkinData data = getEffectivePlayerData(uuid);
        if (data == null || data.isEmpty()) return null;
        return resolveData(data, uuid, vanillaBaseSkin, vanillaSlim);
    }

    /** Разрешает произвольную спецификацию скина (для NPC, GUI/HUD виджета player, 2D голов в списках и превью Studio). */
    public static ResolvedSkin resolveSpec(
            String rawSource,
            String modelOverride,
            Boolean translucentOverride,
            String glowSpec,
            String capeSpec,
            List<String> extraLayers,
            int fpsOverride
    ) {
        Minecraft mc = Minecraft.getInstance();
        String src = rawSource == null ? "" : rawSource.strip();
        if (src.isEmpty() || "self".equalsIgnoreCase(src) || "player".equalsIgnoreCase(src)
                || "%player%".equalsIgnoreCase(src) || "%p%".equalsIgnoreCase(src)) {
            if (mc.player != null) {
                UUID myId = mc.player.getUUID();
                ResourceLocation baseLoc = getRawVanillaSkin(mc.player);
                boolean baseSlim = "slim".equals(getRawVanillaModel(mc.player));
                PlayerSkinData active = getEffectivePlayerData(myId);
                PlayerSkinData merged = active != null ? active : PlayerSkinData.EMPTY;
                if (modelOverride != null && !"auto".equalsIgnoreCase(modelOverride) && !modelOverride.isBlank()) {
                    merged = merged.withModel(modelOverride);
                }
                if (translucentOverride != null) {
                    merged = merged.withTranslucent(translucentOverride);
                }
                if (glowSpec != null && !glowSpec.isBlank()) {
                    merged = merged.withGlow(glowSpec);
                }
                if (capeSpec != null && !capeSpec.isBlank()) {
                    merged = merged.withCape(capeSpec);
                }
                if (extraLayers != null && !extraLayers.isEmpty()) {
                    for (String l : extraLayers) merged = merged.withAddedLayer(l);
                }
                if (fpsOverride > 0) {
                    merged = merged.withFps(fpsOverride);
                }
                if (!merged.isEmpty()) {
                    ResolvedSkin res = resolveData(merged, myId, baseLoc, baseSlim);
                    if (res != null) return res;
                }
                return new ResolvedSkin(
                        mc.player.getSkinTextureLocation(),
                        "slim".equals(mc.player.getModelName()),
                        false,
                        null,
                        mc.player.getCloakTextureLocation(),
                        true
                );
            }
            return new ResolvedSkin(DefaultPlayerSkin.getDefaultSkin(), false, false, null, null, true);
        }

        if (containsUnexpandedPlaceholder(src)) {
            UUID fb = UUID.nameUUIDFromBytes(("OfflinePlayer:" + src).getBytes(StandardCharsets.UTF_8));
            boolean slim = chooseSlim(modelOverride, "slim".equals(DefaultPlayerSkin.getSkinModelName(fb)));
            return new ResolvedSkin(DefaultPlayerSkin.getDefaultSkin(fb), slim, false, null, null, true);
        }

        // Проверяем, не является ли src именем онлайн-игрока с кастомным скином на этом сервере
        if (!src.contains("/") && !src.contains(":") && !src.endsWith(".png") && findPreset(src) == null && mc.getConnection() != null) {
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                if (info.getProfile() != null && src.equalsIgnoreCase(info.getProfile().getName())) {
                    UUID pid = info.getProfile().getId();
                    PlayerSkinData pData = getEffectivePlayerData(pid);
                    if (pData != null || (extraLayers != null && !extraLayers.isEmpty())
                            || (glowSpec != null && !glowSpec.isBlank()) || (capeSpec != null && !capeSpec.isBlank())) {
                        PlayerSkinData merged = pData != null ? pData : PlayerSkinData.EMPTY;
                        if (modelOverride != null && !"auto".equalsIgnoreCase(modelOverride) && !modelOverride.isBlank()) {
                            merged = merged.withModel(modelOverride);
                        }
                        if (translucentOverride != null) merged = merged.withTranslucent(translucentOverride);
                        if (glowSpec != null && !glowSpec.isBlank()) merged = merged.withGlow(glowSpec);
                        if (capeSpec != null && !capeSpec.isBlank()) merged = merged.withCape(capeSpec);
                        if (extraLayers != null) {
                            for (String l : extraLayers) merged = merged.withAddedLayer(l);
                        }
                        if (fpsOverride > 0) merged = merged.withFps(fpsOverride);
                        ResourceLocation vSkin = getRawVanillaSkin(info);
                        boolean vSlim = "slim".equals(getRawVanillaModel(info));
                        ResolvedSkin r = resolveData(merged, pid, vSkin, vSlim);
                        if (r != null) return r;
                    }
                    boolean slim = chooseSlim(modelOverride, "slim".equals(info.getModelName()));
                    return new ResolvedSkin(info.getSkinLocation(), slim, Boolean.TRUE.equals(translucentOverride),
                            resolveGlowTexture(glowSpec, fpsOverride), resolveCapeTexture(capeSpec, null), true);
                }
            }
        }

        PlayerSkinData base = new PlayerSkinData(
                src,
                modelOverride == null || modelOverride.isBlank() ? "auto" : modelOverride,
                translucentOverride == null || translucentOverride,
                glowSpec == null ? "" : glowSpec,
                capeSpec == null ? "" : capeSpec,
                extraLayers == null ? List.of() : extraLayers,
                fpsOverride
        );
        SkinDefinition preset = findPreset(src);
        if (preset != null) {
            base = base.resolveWithPreset(preset);
        }
        UUID fallbackUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + src).getBytes(StandardCharsets.UTF_8));
        boolean defSlim = "slim".equals(DefaultPlayerSkin.getSkinModelName(fallbackUuid));
        ResolvedSkin resolved = resolveData(base, fallbackUuid, DefaultPlayerSkin.getDefaultSkin(fallbackUuid), defSlim);
        if (resolved != null) {
            return resolved;
        }
        return new ResolvedSkin(DefaultPlayerSkin.getDefaultSkin(fallbackUuid), chooseSlim(base.model(), defSlim), false, null, null, false);
    }

    public static boolean shouldRenderTranslucent(LivingEntity entity) {
        if (guiPreviewTranslucentOverride) {
            return true;
        }
        if (entity instanceof AbstractClientPlayer player) {
            PlayerSkinData data = getEffectivePlayerData(player.getUUID());
            return data != null && data.translucent();
        }
        if (entity instanceof ScriptFakeNpcEntity npc) {
            if (npc.isSkinTranslucent()) return true;
            SkinDefinition preset = findPreset(npc.getSkinSource());
            return preset != null && preset.translucent();
        }
        return false;
    }

    @Nullable
    public static ResourceLocation resolveEntityGlow(LivingEntity entity) {
        if (guiPreviewGlowOverride != null) {
            return guiPreviewGlowOverride;
        }
        if (entity instanceof AbstractClientPlayer player) {
            PlayerSkinData data = getEffectivePlayerData(player.getUUID());
            if (data != null && !data.glow().isEmpty()) {
                return resolveGlowTexture(data.glow(), data.fps());
            }
            return null;
        }
        if (entity instanceof ScriptFakeNpcEntity npc) {
            String g = npc.getSkinGlow();
            int fps = npc.getSkinFps();
            if (g.isEmpty()) {
                SkinDefinition preset = findPreset(npc.getSkinSource());
                if (preset != null) {
                    g = preset.glow();
                    if (fps <= 0) fps = preset.fps();
                }
            }
            return g.isEmpty() ? null : resolveGlowTexture(g, fps);
        }
        return null;
    }

    @Nullable
    private static ResolvedSkin resolveData(
            PlayerSkinData data,
            @Nullable UUID ownerUuid,
            @Nullable ResourceLocation vanillaBaseSkin,
            boolean vanillaSlim
    ) {
        Minecraft mc = Minecraft.getInstance();
        String src = data.source();
        List<String> layers = data.layers();
        int fps = data.fps();

        RawImageEntry baseEntry = null;
        boolean baseReady = true;
        boolean detectedSlim = vanillaSlim;
        String nickCapeUrl = null;

        if (!src.isEmpty()) {
            baseEntry = getOrLoadRawEntry(mc, src, false);
            baseReady = baseEntry.ready && baseEntry.pngBytes != null;
            if (baseReady) {
                detectedSlim = baseEntry.slimHint;
                if (!baseEntry.capeUrl.isEmpty()) {
                    nickCapeUrl = baseEntry.capeUrl;
                }
            }
        }

        // Подготавливаем слои одежды
        List<RawImageEntry> layerEntries = new ArrayList<>(layers.size());
        boolean allLayersReady = true;
        for (String layerSpec : layers) {
            SkinDefinition layerPreset = findPreset(layerSpec);
            String actualSpec = layerPreset != null && !layerPreset.source().isEmpty() ? layerPreset.source() : layerSpec;
            RawImageEntry le = getOrLoadRawEntry(mc, actualSpec, false);
            if (!le.ready || le.pngBytes == null) {
                allLayersReady = false;
            } else {
                layerEntries.add(le);
            }
        }

        ResourceLocation glowLoc = resolveGlowTexture(data.glow(), fps);
        ResourceLocation capeLoc = resolveCapeTexture(data.cape(), nickCapeUrl);

        // Случай 1: нет ни своего source, ни готовых слоёв -> оставляем ванильный скин (но применяем model/cape/glow!)
        if (src.isEmpty() && layerEntries.isEmpty()) {
            ResourceLocation tex = vanillaBaseSkin != null ? vanillaBaseSkin : DefaultPlayerSkin.getDefaultSkin();
            boolean slim = chooseSlim(data.model(), vanillaSlim);
            return new ResolvedSkin(tex, slim, data.translucent() && !allLayersReady, glowLoc, capeLoc, allLayersReady);
        }

        // Случай 2: основной скин ещё качается по сети -> временно отдаём ванильный/дефолтный скин без фризов
        if (!src.isEmpty() && !baseReady) {
            ResourceLocation fb = vanillaBaseSkin != null ? vanillaBaseSkin : DefaultPlayerSkin.getDefaultSkin();
            return new ResolvedSkin(fb, chooseSlim(data.model(), vanillaSlim), false, glowLoc, capeLoc, false);
        }

        // Строим ключ GPU-кэша (база + готовые слои + fps)
        StringBuilder gpuKey = new StringBuilder(128);
        if (!src.isEmpty()) {
            gpuKey.append("src=").append(normalizeKey(src));
        } else {
            gpuKey.append("van=").append(vanillaBaseSkin != null ? vanillaBaseSkin.toString() : "default");
        }
        for (int i = 0; i < layers.size(); i++) {
            gpuKey.append("|L=").append(normalizeKey(layers.get(i)));
        }
        if (!allLayersReady) {
            gpuKey.append("|partial=").append(layerEntries.size());
        }
        gpuKey.append("|fps=").append(fps);

        String cacheKey = gpuKey.toString();
        UploadedFrames uploaded = GPU_CACHE.get(cacheKey);
        if (uploaded == null) {
            uploaded = buildAndUploadSkin(mc, cacheKey, baseEntry, vanillaBaseSkin, vanillaSlim, layerEntries, fps);
            if (uploaded != null) {
                GPU_CACHE.put(cacheKey, uploaded);
            }
        }

        if (uploaded == null) {
            ResourceLocation fb = vanillaBaseSkin != null ? vanillaBaseSkin : DefaultPlayerSkin.getDefaultSkin();
            return new ResolvedSkin(fb, chooseSlim(data.model(), vanillaSlim), false, glowLoc, capeLoc, false);
        }

        boolean finalSlim = chooseSlim(data.model(), !src.isEmpty() && baseEntry.slimHint ? true : uploaded.slim);
        boolean finalTrans = data.translucent();
        return new ResolvedSkin(uploaded.frameAt(fps), finalSlim, finalTrans, glowLoc, capeLoc, baseReady && allLayersReady);
    }

    @Nullable
    public static ResourceLocation resolveGlowTexture(String glowSpec, int fps) {
        if (glowSpec == null || glowSpec.isBlank() || containsUnexpandedPlaceholder(glowSpec)) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        RawImageEntry entry = getOrLoadRawEntry(mc, glowSpec.strip(), false);
        if (!entry.ready || entry.pngBytes == null) {
            return null;
        }
        String key = "glow:" + normalizeKey(glowSpec) + "|fps=" + fps;
        UploadedFrames uploaded = GPU_CACHE.get(key);
        if (uploaded == null) {
            uploaded = buildAndUploadSkin(mc, key, entry, null, false, List.of(), fps);
            if (uploaded != null) {
                GPU_CACHE.put(key, uploaded);
            }
        }
        return uploaded != null ? uploaded.frameAt(fps) : null;
    }

    @Nullable
    public static ResourceLocation resolveCapeTexture(String capeSpec, @Nullable String fallbackNickCapeUrl) {
        String effective = (capeSpec != null && !capeSpec.isBlank()) ? capeSpec.strip() : (fallbackNickCapeUrl != null ? fallbackNickCapeUrl : "");
        if (effective.isEmpty() || containsUnexpandedPlaceholder(effective)) {
            return null;
        }
        String key = "cape:" + normalizeKey(effective);
        ResourceLocation cached = CAPE_GPU_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Minecraft mc = Minecraft.getInstance();
        RawImageEntry entry = getOrLoadRawEntry(mc, effective, true);
        if (!entry.ready || entry.pngBytes == null) {
            return null;
        }
        try {
            NativeImage img = NativeImage.read(new ByteArrayInputStream(entry.pngBytes));
            NativeImage padded = normalizeCapeImage(img);
            @SuppressWarnings("removal")
            ResourceLocation id = new ResourceLocation(ScriptCraft.MODID, "custom_cape/" + sha256Short(key) + "_" + (++texSeq));
            mc.getTextureManager().register(id, new DynamicTexture(padded));
            CAPE_GPU_CACHE.put(key, id);
            return id;
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static UploadedFrames buildAndUploadSkin(
            Minecraft mc,
            String cacheKey,
            @Nullable RawImageEntry baseEntry,
            @Nullable ResourceLocation vanillaBaseLoc,
            boolean vanillaSlim,
            List<RawImageEntry> layerEntries,
            int fps
    ) {
        try {
            NativeImage baseImg = null;
            boolean slim = vanillaSlim;
            if (baseEntry != null && baseEntry.pngBytes != null) {
                baseImg = NativeImage.read(new ByteArrayInputStream(baseEntry.pngBytes));
                slim = baseEntry.slimHint;
            } else if (vanillaBaseLoc != null) {
                baseImg = readVanillaSkinImage(mc, vanillaBaseLoc);
            }
            if (baseImg == null) {
                return null;
            }

            // Проверяем, не вертикальная ли это лента кадров анимации (H = W * frames, frames > 1 при fps > 0)
            int bw = baseImg.getWidth();
            int bh = baseImg.getHeight();
            List<NativeImage> frames = new ArrayList<>();
            if (fps > 0 && bw >= 64 && bh > bw && (bh % bw == 0) && (bh / bw) <= 64) {
                int count = bh / bw;
                for (int f = 0; f < count; f++) {
                    NativeImage slice = new NativeImage(bw, bw, true);
                    for (int y = 0; y < bw; y++) {
                        for (int x = 0; x < bw; x++) {
                            slice.setPixelRGBA(x, y, baseImg.getPixelRGBA(x, f * bw + y));
                        }
                    }
                    frames.add(slice);
                }
                baseImg.close();
            } else {
                frames.add(normalizeSkinImage(baseImg));
            }

            if (baseEntry != null && !baseEntry.slimHint && !frames.isEmpty()) {
                slim = detectSlimFromImage(frames.get(0));
            }

            // Читаем и нормализуем слои одежды
            List<NativeImage> layerImages = new ArrayList<>(layerEntries.size());
            int maxLayerDim = 0;
            for (RawImageEntry le : layerEntries) {
                if (le.pngBytes == null) continue;
                try {
                    NativeImage li = normalizeSkinImage(NativeImage.read(new ByteArrayInputStream(le.pngBytes)));
                    maxLayerDim = Math.max(maxLayerDim, Math.max(li.getWidth(), li.getHeight()));
                    layerImages.add(li);
                } catch (Exception ignored) {
                }
            }

            List<ResourceLocation> frameIds = new ArrayList<>(frames.size());
            boolean anySemiAlpha = false;
            String hash = sha256Short(cacheKey);
            int seqBase = ++texSeq;

            for (int f = 0; f < frames.size(); f++) {
                NativeImage frame = frames.get(f);
                if (!layerImages.isEmpty()) {
                    int targetDim = Math.min(MAX_COMPOSITE_DIM, Math.max(frame.getWidth(), maxLayerDim));
                    if (frame.getWidth() != targetDim || frame.getHeight() != targetDim) {
                        NativeImage scaled = scaleNearest(frame, targetDim, targetDim);
                        frame.close();
                        frame = scaled;
                    }
                    for (NativeImage li : layerImages) {
                        compositeOverlay(frame, li);
                    }
                }
                if (!anySemiAlpha && hasCustomAlpha(frame)) {
                    anySemiAlpha = true;
                }
                @SuppressWarnings("removal")
                ResourceLocation rl = new ResourceLocation(ScriptCraft.MODID, "custom_skin/" + hash + "_" + seqBase + "_" + f);
                mc.getTextureManager().register(rl, new DynamicTexture(frame));
                frameIds.add(rl);
            }

            for (NativeImage li : layerImages) {
                li.close();
            }
            return new UploadedFrames(frameIds, slim, anySemiAlpha);
        } catch (Exception e) {
            ScriptCraft.LOGGER.debug("[ScriptCraft] Ошибка сборки скина {}: {}", cacheKey, e.toString());
            return null;
        }
    }

    /** Альфа-композитинг слоя одежды/крови поверх базового скина (с nearest-neighbor масштабированием при разных HD-размерах). */
    private static void compositeOverlay(NativeImage dst, NativeImage src) {
        int dw = dst.getWidth();
        int dh = dst.getHeight();
        int sw = src.getWidth();
        int sh = src.getHeight();
        for (int y = 0; y < dh; y++) {
            int sy = (y * sh) / dh;
            for (int x = 0; x < dw; x++) {
                int sx = (x * sw) / dw;
                int fg = src.getPixelRGBA(sx, sy);
                int fa = (fg >>> 24) & 0xFF;
                if (fa == 0) continue;
                if (fa == 255) {
                    dst.setPixelRGBA(x, y, fg);
                    continue;
                }
                int bg = dst.getPixelRGBA(x, y);
                int ba = (bg >>> 24) & 0xFF;
                float srcA = fa / 255.0f;
                float dstA = (ba / 255.0f) * (1.0f - srcA);
                float outA = srcA + dstA;
                if (outA <= 0.001f) {
                    dst.setPixelRGBA(x, y, 0);
                    continue;
                }
                int fr = fg & 0xFF, fgCh = (fg >>> 8) & 0xFF, fb = (fg >>> 16) & 0xFF;
                int br = bg & 0xFF, bgCh = (bg >>> 8) & 0xFF, bb = (bg >>> 16) & 0xFF;
                int or = Math.min(255, Math.round((fr * srcA + br * dstA) / outA));
                int og = Math.min(255, Math.round((fgCh * srcA + bgCh * dstA) / outA));
                int ob = Math.min(255, Math.round((fb * srcA + bb * dstA) / outA));
                int oa = Math.min(255, Math.round(outA * 255.0f));
                dst.setPixelRGBA(x, y, (oa << 24) | (ob << 16) | (og << 8) | or);
            }
        }
    }

    private static NativeImage scaleNearest(NativeImage src, int tw, int th) {
        NativeImage out = new NativeImage(tw, th, true);
        int sw = src.getWidth();
        int sh = src.getHeight();
        for (int y = 0; y < th; y++) {
            int sy = (y * sh) / th;
            for (int x = 0; x < tw; x++) {
                int sx = (x * sw) / tw;
                out.setPixelRGBA(x, y, src.getPixelRGBA(sx, sy));
            }
        }
        return out;
    }

    /**
     * Пропорционально конвертирует скины формата 2:1 (64×32, 128×64, 256×128, 512×256...) в квадратный формат N×N
     * БЕЗ зачистки альфа-канала и БЕЗ урезания HD-разрешения!
     */
    public static NativeImage normalizeSkinImage(NativeImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        if (w >= 64 && w == h * 2 && (h % 32 == 0)) {
            int k = h / 32;
            NativeImage dst = new NativeImage(w, w, true);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    dst.setPixelRGBA(x, y, img.getPixelRGBA(x, y));
                }
            }
            dst.copyRect(4 * k, 16 * k, 16 * k, 32 * k, 4 * k, 4 * k, true, false);
            dst.copyRect(8 * k, 16 * k, 16 * k, 32 * k, 4 * k, 4 * k, true, false);
            dst.copyRect(0, 20 * k, 24 * k, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(4 * k, 20 * k, 16 * k, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(8 * k, 20 * k, 8 * k, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(12 * k, 20 * k, 16 * k, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(44 * k, 16 * k, -8 * k, 32 * k, 4 * k, 4 * k, true, false);
            dst.copyRect(48 * k, 16 * k, -8 * k, 32 * k, 4 * k, 4 * k, true, false);
            dst.copyRect(40 * k, 20 * k, 0, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(44 * k, 20 * k, -8 * k, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(48 * k, 20 * k, -16 * k, 32 * k, 4 * k, 12 * k, true, false);
            dst.copyRect(52 * k, 20 * k, -8 * k, 32 * k, 4 * k, 12 * k, true, false);
            img.close();
            return dst;
        }
        return img;
    }

    /** Приводит плащ произвольного размера (например 22×17 OptiFine или HD) к холсту 2:1 (64×32, 128×64...). */
    private static NativeImage normalizeCapeImage(NativeImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int targetW = 64;
        int targetH = 32;
        while (targetW < w || targetH < h) {
            targetW *= 2;
            targetH *= 2;
        }
        if (w == targetW && h == targetH) {
            return src;
        }
        NativeImage padded = new NativeImage(targetW, targetH, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                padded.setPixelRGBA(x, y, src.getPixelRGBA(x, y));
            }
        }
        src.close();
        return padded;
    }

    private static boolean hasCustomAlpha(NativeImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        for (int y = 0; y < h; y += Math.max(1, h / 64)) {
            for (int x = 0; x < w; x += Math.max(1, w / 64)) {
                int a = (img.getPixelRGBA(x, y) >>> 24) & 0xFF;
                if (a > 0 && a < 255) return true;
            }
        }
        return false;
    }

    public static boolean detectSlimFromImage(NativeImage img) {
        return GuiEntityRenderer.detectSlimFromImage(img);
    }

    private static RawImageEntry getOrLoadRawEntry(Minecraft mc, String rawSpec, boolean forCape) {
        String clean = rawSpec.strip();
        boolean isUrl = clean.startsWith("http://") || clean.startsWith("https://");
        boolean isResource = !isUrl && (clean.contains(":") || clean.contains("/") || clean.endsWith(".png"));
        String cacheKey = (forCape ? "cape_" : "") + (isUrl ? "url:" + clean : (isResource ? "res:" : "nick:") + clean.toLowerCase(Locale.ROOT));

        RawImageEntry existing = RAW_CACHE.get(cacheKey);
        long now = System.currentTimeMillis();
        if (existing != null && (existing.ready || existing.loading || now < existing.retryAfterMs)) {
            return existing;
        }

        if (isResource) {
            RawImageEntry resEntry = existing != null ? existing : new RawImageEntry();
            byte[] bytes = readResourceBytes(mc, clean);
            if (bytes != null) {
                resEntry.pngBytes = bytes;
                resEntry.ready = true;
            } else {
                resEntry.retryAfterMs = now + 2000L;
            }
            RAW_CACHE.put(cacheKey, resEntry);
            return resEntry;
        }

        RawImageEntry asyncEntry = existing != null ? existing : new RawImageEntry();
        asyncEntry.loading = true;
        asyncEntry.retryAfterMs = now + 15000L;
        RAW_CACHE.put(cacheKey, asyncEntry);

        IO_POOL.submit(() -> {
            try {
                if (isUrl) {
                    byte[] bytes = loadOrDownloadUrlCached(clean);
                    if (isValidPng(bytes)) {
                        asyncEntry.pngBytes = bytes;
                        asyncEntry.ready = true;
                    }
                } else {
                    loadNicknameCached(clean, asyncEntry, forCape);
                }
            } catch (Exception e) {
                ScriptCraft.LOGGER.debug("[ScriptCraft] Не удалось загрузить скин '{}': {}", clean, e.toString());
            } finally {
                asyncEntry.loading = false;
                asyncEntry.retryAfterMs = System.currentTimeMillis() + 15000L;
            }
        });
        return asyncEntry;
    }

    @Nullable
    private static byte[] readResourceBytes(Minecraft mc, String rawPath) {
        String clean = rawPath.replace('\\', '/').strip();
        if (clean.startsWith("resources/")) {
            clean = clean.substring("resources/".length());
        }
        if (clean.startsWith("assets/")) {
            clean = clean.substring("assets/".length());
            int sl = clean.indexOf('/');
            if (sl > 0) {
                clean = clean.substring(0, sl) + ":" + clean.substring(sl + 1);
            }
        }
        String ns = ScriptCraft.MODID;
        String path = clean;
        int colon = clean.indexOf(':');
        if (colon >= 0) {
            ns = clean.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            path = clean.substring(colon + 1).strip().toLowerCase(Locale.ROOT);
        } else {
            path = path.toLowerCase(Locale.ROOT);
        }
        if (ns.isEmpty() || !ns.matches("[a-z0-9_.-]+") || path.contains(":") || path.contains("..")
                || containsUnexpandedPlaceholder(path)) {
            return null;
        }
        if (!path.endsWith(".png")) {
            path = path + ".png";
        }

        String[] candidates = path.startsWith("textures/")
                ? new String[]{path}
                : new String[]{
                        path,
                        "textures/" + path,
                        "textures/skins/" + path,
                        "textures/capes/" + path,
                        "textures/outfits/" + path,
                        "textures/gui/" + path,
                        "textures/entity/" + path
                };

        if (com.scriptcraft.resources.ClientResourceVault.isProtectedMode()) {
            for (String cand : candidates) {
                byte[] b = com.scriptcraft.resources.ClientResourceVault.readBytes("assets/" + ns + "/" + cand);
                if (b != null && b.length > 0) return b;
            }
        }
        Path[] roots = ClientResources.isRemoteMultiplayer()
                ? new Path[]{ModPaths.cache()}
                : new Path[]{ModPaths.cache(), ModPaths.resources()};
        for (Path root : roots) {
            for (String cand : candidates) {
                try {
                    Path file = com.scriptcraft.resources.ResourceIndex.resolveCaseInsensitive(root, "assets/" + ns + "/" + cand);
                    if (file != null && Files.isRegularFile(file)) {
                        return Files.readAllBytes(file);
                    }
                } catch (Exception ignored) {
                }
            }
        }

        if (mc != null && mc.getResourceManager() != null) {
            for (String cand : candidates) {
                ResourceLocation rl = ResourceLocation.tryBuild(ns, cand);
                if (rl == null) continue;
                Optional<Resource> res = mc.getResourceManager().getResource(rl);
                if (res.isPresent()) {
                    try (InputStream in = res.get().open()) {
                        return in.readAllBytes();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return null;
    }

    private static Path skinCacheDir() {
        return ModPaths.cacheRoot().resolve("skins");
    }

    private static byte[] loadOrDownloadUrlCached(String url) throws Exception {
        String hash = sha256Full(url);
        Path dir = skinCacheDir();
        Path cachedFile = dir.resolve("url_" + hash + ".png");
        if (Files.isRegularFile(cachedFile)) {
            byte[] disk = Files.readAllBytes(cachedFile);
            if (isValidPng(disk)) {
                return disk;
            }
        }
        byte[] fresh = downloadSafeBytes(url, MAX_DOWNLOAD_BYTES);
        if (!isValidPng(fresh)) {
            throw new IllegalStateException("Downloaded file is not a valid PNG");
        }
        try {
            Files.createDirectories(dir);
            Path tmp = cachedFile.resolveSibling(cachedFile.getFileName() + ".tmp");
            Files.write(tmp, fresh);
            Files.move(tmp, cachedFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
        return fresh;
    }

    private static void loadNicknameCached(String rawNick, RawImageEntry target, boolean wantCape) throws Exception {
        String cleanNick = rawNick.replaceAll("[^A-Za-z0-9_]", "");
        if (cleanNick.isEmpty() || cleanNick.length() > 16) {
            return;
        }
        Path dir = skinCacheDir();
        Path metaFile = dir.resolve("nick_" + cleanNick.toLowerCase(Locale.ROOT) + ".json");

        String skinUrl = null;
        String capeUrl = "";
        boolean slim = false;

        if (Files.isRegularFile(metaFile)) {
            try {
                long age = System.currentTimeMillis() - Files.getLastModifiedTime(metaFile).toMillis();
                if (age < NICK_CACHE_TTL_MS) {
                    JsonObject cached = JsonParser.parseString(Files.readString(metaFile, StandardCharsets.UTF_8)).getAsJsonObject();
                    skinUrl = cached.has("skinUrl") ? cached.get("skinUrl").getAsString() : null;
                    capeUrl = cached.has("capeUrl") ? cached.get("capeUrl").getAsString() : "";
                    slim = cached.has("slim") && cached.get("slim").getAsBoolean();
                }
            } catch (Exception ignored) {
            }
        }

        if (skinUrl == null || skinUrl.isEmpty()) {
            try {
                String profileResp = new String(downloadSafeBytes(
                        "https://api.mojang.com/users/profiles/minecraft/" + cleanNick, 65536), StandardCharsets.UTF_8);
                JsonObject idObj = JsonParser.parseString(profileResp).getAsJsonObject();
                if (idObj.has("id")) {
                    String uuidHex = idObj.get("id").getAsString();
                    String sessionResp = new String(downloadSafeBytes(
                            "https://sessionserver.mojang.com/session/minecraft/profile/" + uuidHex, 131072), StandardCharsets.UTF_8);
                    JsonObject sessionObj = JsonParser.parseString(sessionResp).getAsJsonObject();
                    if (sessionObj.has("properties")) {
                        for (var el : sessionObj.getAsJsonArray("properties")) {
                            JsonObject prop = el.getAsJsonObject();
                            if ("textures".equals(prop.get("name").getAsString())) {
                                String decoded = new String(Base64.getMimeDecoder().decode(prop.get("value").getAsString()), StandardCharsets.UTF_8);
                                JsonObject texRoot = JsonParser.parseString(decoded).getAsJsonObject().getAsJsonObject("textures");
                                if (texRoot != null) {
                                    if (texRoot.has("SKIN")) {
                                        JsonObject sObj = texRoot.getAsJsonObject("SKIN");
                                        skinUrl = sObj.get("url").getAsString();
                                        slim = sObj.has("metadata")
                                                && sObj.getAsJsonObject("metadata").has("model")
                                                && "slim".equalsIgnoreCase(sObj.getAsJsonObject("metadata").get("model").getAsString());
                                    }
                                    if (texRoot.has("CAPE")) {
                                        capeUrl = texRoot.getAsJsonObject("CAPE").get("url").getAsString();
                                    }
                                }
                                break;
                            }
                        }
                    }
                    if (skinUrl != null && !skinUrl.isEmpty()) {
                        Files.createDirectories(dir);
                        JsonObject save = new JsonObject();
                        save.addProperty("skinUrl", skinUrl);
                        save.addProperty("capeUrl", capeUrl);
                        save.addProperty("slim", slim);
                        Files.writeString(metaFile, save.toString(), StandardCharsets.UTF_8);
                    }
                }
            } catch (Exception netEx) {
                // Фолбэк на устаревший кэш при недоступности Mojang API
                if (Files.isRegularFile(metaFile)) {
                    JsonObject cached = JsonParser.parseString(Files.readString(metaFile, StandardCharsets.UTF_8)).getAsJsonObject();
                    skinUrl = cached.has("skinUrl") ? cached.get("skinUrl").getAsString() : null;
                    capeUrl = cached.has("capeUrl") ? cached.get("capeUrl").getAsString() : "";
                    slim = cached.has("slim") && cached.get("slim").getAsBoolean();
                }
            }
        }

        if (wantCape) {
            if (capeUrl != null && !capeUrl.isEmpty()) {
                byte[] capeBytes = loadOrDownloadUrlCached(capeUrl);
                if (isValidPng(capeBytes)) {
                    target.pngBytes = capeBytes;
                    target.ready = true;
                }
            }
            return;
        }

        if (skinUrl != null && !skinUrl.isEmpty()) {
            byte[] png = loadOrDownloadUrlCached(skinUrl);
            if (isValidPng(png)) {
                target.pngBytes = png;
                target.slimHint = slim;
                target.capeUrl = capeUrl == null ? "" : capeUrl;
                target.ready = true;
            }
        }
    }

    @Nullable
    private static NativeImage readVanillaSkinImage(Minecraft mc, ResourceLocation loc) {
        try {
            AbstractTexture tex = mc.getTextureManager().getTexture(loc, null);
            if (tex instanceof DynamicTexture dyn && dyn.getPixels() != null) {
                NativeImage src = dyn.getPixels();
                NativeImage copy = new NativeImage(src.getWidth(), src.getHeight(), true);
                copy.copyFrom(src);
                return normalizeSkinImage(copy);
            }
            if (tex instanceof net.minecraft.client.renderer.texture.HttpTexture httpTex) {
                for (java.lang.reflect.Field f : net.minecraft.client.renderer.texture.HttpTexture.class.getDeclaredFields()) {
                    if (f.getType() == java.io.File.class) {
                        f.setAccessible(true);
                        java.io.File cacheFile = (java.io.File) f.get(httpTex);
                        if (cacheFile != null && cacheFile.isFile()) {
                            try (InputStream in = Files.newInputStream(cacheFile.toPath())) {
                                return normalizeSkinImage(NativeImage.read(in));
                            }
                        }
                    }
                }
            }
            Optional<Resource> res = mc.getResourceManager().getResource(loc);
            if (res.isPresent()) {
                try (InputStream in = res.get().open()) {
                    return normalizeSkinImage(NativeImage.read(in));
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static ResourceLocation getRawVanillaSkin(AbstractClientPlayer player) {
        IN_VANILLA_LOOKUP.set(Boolean.TRUE);
        try {
            return player.getSkinTextureLocation();
        } finally {
            IN_VANILLA_LOOKUP.set(Boolean.FALSE);
        }
    }

    public static String getRawVanillaModel(AbstractClientPlayer player) {
        IN_VANILLA_LOOKUP.set(Boolean.TRUE);
        try {
            return player.getModelName();
        } finally {
            IN_VANILLA_LOOKUP.set(Boolean.FALSE);
        }
    }

    public static ResourceLocation getRawVanillaSkin(PlayerInfo info) {
        IN_VANILLA_LOOKUP.set(Boolean.TRUE);
        try {
            return info.getSkinLocation();
        } finally {
            IN_VANILLA_LOOKUP.set(Boolean.FALSE);
        }
    }

    public static String getRawVanillaModel(PlayerInfo info) {
        IN_VANILLA_LOOKUP.set(Boolean.TRUE);
        try {
            return info.getModelName();
        } finally {
            IN_VANILLA_LOOKUP.set(Boolean.FALSE);
        }
    }

    private static boolean chooseSlim(String modelSpec, boolean autoSlim) {
        if (modelSpec == null) return autoSlim;
        return switch (modelSpec.strip().toLowerCase(Locale.ROOT)) {
            case "slim", "alex", "thin" -> true;
            case "wide", "steve", "classic", "default" -> false;
            default -> autoSlim;
        };
    }

    private static byte[] downloadSafeBytes(String address, int maxBytes) throws Exception {
        URL url = new URL(address);
        String proto = url.getProtocol().toLowerCase(Locale.ROOT);
        if (!"https".equals(proto) && !"http".equals(proto)) {
            throw new IllegalArgumentException("Unsupported URL protocol: " + proto);
        }
        String host = url.getHost();
        if (host == null || host.isEmpty()) {
            throw new IllegalArgumentException("Missing host");
        }
        InetAddress addr = InetAddress.getByName(host);
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()) {
            throw new SecurityException("Blocked private/local address for skin URL");
        }
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "ScriptCraft/1.2.4");
        try (InputStream in = conn.getInputStream()) {
            byte[] data = in.readNBytes(maxBytes + 1);
            if (data.length > maxBytes) {
                throw new IllegalStateException("Skin exceeds max size limit");
            }
            return data;
        } finally {
            conn.disconnect();
        }
    }

    private static boolean isValidPng(byte[] b) {
        return b != null && b.length > 24
                && (b[0] & 0xFF) == 0x89
                && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A;
    }

    public static boolean containsUnexpandedPlaceholder(String s) {
        if (s == null || s.isEmpty()) return false;
        if (s.startsWith("http://") || s.startsWith("https://")) {
            return s.indexOf('%') >= 0 && (s.contains("%{") || s.matches(".*%[A-Za-z_][A-Za-z0-9_.-]*%.*"));
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' || c == '{' || c == '}' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
                return true;
            }
        }
        return false;
    }

    private static String normalizeKey(String s) {
        if (s == null) return "";
        String t = s.strip();
        return (t.startsWith("http://") || t.startsWith("https://")) ? t : t.toLowerCase(Locale.ROOT);
    }

    private static String sha256Full(String input) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static String sha256Short(String input) {
        String full = sha256Full(input);
        return full.length() > 14 ? full.substring(0, 14) : full;
    }
}
