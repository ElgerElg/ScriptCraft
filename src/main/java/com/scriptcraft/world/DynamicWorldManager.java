package com.scriptcraft.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.mixin.MinecraftServerAccessor;
import com.scriptcraft.network.DimensionSyncPacket;
import com.scriptcraft.network.ModNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Динамическое создание, выгрузка и удаление измерений (ServerLevel) на лету без перезапуска сервера!
 * Поддерживает типы: void (пустота), flat (суперплоский), normal (обычный мир), nether (ад), end (край).
 */
public final class DynamicWorldManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record WorldSpec(String id, String type, long seed) {
    }

    private static final Map<String, WorldSpec> PERSISTED = new LinkedHashMap<>();

    private DynamicWorldManager() {
    }

    public static ResourceLocation normalizeWorldId(String raw) {
        String clean = raw == null ? "custom" : raw.strip().toLowerCase(Locale.ROOT).replace(' ', '_');
        if (clean.contains(":")) {
            ResourceLocation parsed = ResourceLocation.tryParse(clean);
            if (parsed != null) return parsed;
        }
        return new ResourceLocation(ScriptCraft.MODID, clean.replaceAll("[^a-z0-9_./-]", "_"));
    }

    public static void onServerStarting(MinecraftServer server) {
        PERSISTED.clear();
        Path f = worldsFile();
        if (Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                Map<String, WorldSpec> loaded = GSON.fromJson(r, new TypeToken<Map<String, WorldSpec>>() {}.getType());
                if (loaded != null) {
                    PERSISTED.putAll(loaded);
                }
            } catch (Exception e) {
                ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось прочитать worlds.json: {}", e.toString());
            }
        }
        for (WorldSpec spec : List.copyOf(PERSISTED.values())) {
            createOrGet(server, spec.id(), spec.type(), spec.seed(), false);
        }
    }

    public static void onLogin(ServerPlayer player) {
        if (player == null || PERSISTED.isEmpty()) {
            return;
        }
        for (String idStr : PERSISTED.keySet()) {
            ResourceLocation rl = ResourceLocation.tryParse(idStr);
            if (rl != null) {
                ModNetwork.sendTo(player, new DimensionSyncPacket(rl, true));
            }
        }
    }

    @Nullable
    public static ServerLevel createOrGet(MinecraftServer server, String rawName, String rawType, @Nullable Long customSeed, boolean saveMeta) {
        if (server == null) {
            return null;
        }
        ResourceLocation id = normalizeWorldId(rawName);
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        ServerLevel existing = server.getLevel(key);
        if (existing != null) {
            return existing;
        }
        String type = rawType == null ? "void" : rawType.strip().toLowerCase(Locale.ROOT);
        long seed = customSeed != null ? customSeed : server.getWorldData().worldGenOptions().seed();

        try {
            MinecraftServerAccessor acc = (MinecraftServerAccessor) server;
            RegistryAccess reg = server.registryAccess();
            var dimTypes = reg.registryOrThrow(Registries.DIMENSION_TYPE);
            var biomes = reg.registryOrThrow(Registries.BIOME);
            var noiseSettings = reg.registryOrThrow(Registries.NOISE_SETTINGS);

            Holder<DimensionType> dimHolder = switch (type) {
                case "nether", "hell" -> dimTypes.getHolderOrThrow(BuiltinDimensionTypes.NETHER);
                case "end", "the_end" -> dimTypes.getHolderOrThrow(BuiltinDimensionTypes.END);
                default -> dimTypes.getHolderOrThrow(BuiltinDimensionTypes.OVERWORLD);
            };

            ChunkGenerator generator = buildGenerator(reg, biomes, noiseSettings, type);
            DerivedLevelData derivedData = new DerivedLevelData(server.getWorldData(), server.getWorldData().overworldData());
            LevelStem stem = new LevelStem(dimHolder, generator);

            ServerLevel level = new ServerLevel(
                    server,
                    acc.scriptcraft$getExecutor(),
                    acc.scriptcraft$getStorageSource(),
                    derivedData,
                    key,
                    stem,
                    NO_OP_PROGRESS,
                    false,
                    seed,
                    List.of(),
                    false,
                    null
            );

            // В void-мире при первом создании ставим стартовый опорный блок на 0, 64, 0, если там пусто
            if ("void".equals(type) || "empty".equals(type)) {
                BlockPos origin = new BlockPos(0, 64, 0);
                if (level.getBlockState(origin).isAir()) {
                    level.setBlock(origin, Blocks.SMOOTH_STONE.defaultBlockState(), 2);
                }
            }

            acc.scriptcraft$getLevels().put(key, level);
            server.markWorldsDirty();
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));

            if (saveMeta) {
                PERSISTED.put(id.toString(), new WorldSpec(id.toString(), type, seed));
                saveMetaToDisk();
            }
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                ModNetwork.sendTo(sp, new DimensionSyncPacket(id, true));
            }
            return level;
        } catch (Exception e) {
            ScriptCraft.LOGGER.error("[ScriptCraft] Не удалось создать мир '{}': {}", id, e.toString(), e);
            return null;
        }
    }

    public static boolean unloadWorld(MinecraftServer server, String rawName, boolean deleteFiles) {
        if (server == null) {
            return false;
        }
        ResourceLocation id = normalizeWorldId(rawName);
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        if (Level.OVERWORLD.equals(key) || Level.NETHER.equals(key) || Level.END.equals(key)) {
            return false; // Ванильные измерения выгружать нельзя
        }
        ServerLevel level = server.getLevel(key);
        if (level != null) {
            ServerLevel overworld = server.overworld();
            BlockPos spawn = overworld.getSharedSpawnPos();
            for (ServerPlayer sp : List.copyOf(level.players())) {
                sp.teleportTo(overworld, spawn.getX() + 0.5D, spawn.getY() + 0.1D, spawn.getZ() + 0.5D, sp.getYRot(), sp.getXRot());
            }
            try {
                if (!deleteFiles) {
                    level.save(null, true, false);
                }
                MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(level));
                level.close();
            } catch (IOException ignored) {
            }
            ((MinecraftServerAccessor) server).scriptcraft$getLevels().remove(key);
            server.markWorldsDirty();
            for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                ModNetwork.sendTo(sp, new DimensionSyncPacket(id, false));
            }
        }
        PERSISTED.remove(id.toString());
        saveMetaToDisk();

        if (deleteFiles) {
            Path dimDir = ((MinecraftServerAccessor) server).scriptcraft$getStorageSource().getDimensionPath(key);
            if (Files.exists(dimDir)) {
                try (Stream<Path> walk = Files.walk(dimDir)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
                } catch (IOException ignored) {
                }
            }
        }
        return level != null || deleteFiles;
    }

    public static boolean worldExists(MinecraftServer server, String rawName) {
        if (server == null || rawName == null || rawName.isBlank()) return false;
        ResourceLocation direct = ResourceLocation.tryParse(rawName.strip().toLowerCase(Locale.ROOT));
        if (direct != null && server.getLevel(ResourceKey.create(Registries.DIMENSION, direct)) != null) {
            return true;
        }
        ResourceLocation norm = normalizeWorldId(rawName);
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, norm)) != null;
    }

    private static ChunkGenerator buildGenerator(
            RegistryAccess reg,
            net.minecraft.core.Registry<Biome> biomes,
            net.minecraft.core.Registry<NoiseGeneratorSettings> noiseSettings,
            String type
    ) {
        return switch (type) {
            case "flat", "superflat" -> {
                Holder<Biome> plains = biomes.getHolderOrThrow(Biomes.PLAINS);
                FlatLevelGeneratorSettings flat = new FlatLevelGeneratorSettings(Optional.empty(), plains, List.of());
                flat.getLayersInfo().add(new FlatLayerInfo(1, Blocks.BEDROCK));
                flat.getLayersInfo().add(new FlatLayerInfo(2, Blocks.DIRT));
                flat.getLayersInfo().add(new FlatLayerInfo(1, Blocks.GRASS_BLOCK));
                flat.updateLayers();
                yield new FlatLevelSource(flat);
            }
            case "normal", "overworld", "default" -> {
                var paramLists = reg.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
                var overworldParams = paramLists.getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
                yield new NoiseBasedChunkGenerator(
                        MultiNoiseBiomeSource.createFromPreset(overworldParams),
                        noiseSettings.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD));
            }
            case "nether", "hell" -> {
                var paramLists = reg.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
                var netherParams = paramLists.getHolderOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER);
                yield new NoiseBasedChunkGenerator(
                        MultiNoiseBiomeSource.createFromPreset(netherParams),
                        noiseSettings.getHolderOrThrow(NoiseGeneratorSettings.NETHER));
            }
            case "end", "the_end" -> new NoiseBasedChunkGenerator(
                    TheEndBiomeSource.create(reg.lookupOrThrow(Registries.BIOME)),
                    noiseSettings.getHolderOrThrow(NoiseGeneratorSettings.END));
            default -> {
                // "void": 0 слоёв — абсолютно чистая пустота с мгновенной генерацией чанков
                Holder<Biome> voidBiome = biomes.getHolder(Biomes.THE_VOID).orElseGet(() -> biomes.getHolderOrThrow(Biomes.PLAINS));
                FlatLevelGeneratorSettings empty = new FlatLevelGeneratorSettings(Optional.empty(), voidBiome, List.of());
                empty.updateLayers();
                yield new FlatLevelSource(empty);
            }
        };
    }

    private static Path worldsFile() {
        return ModPaths.root().resolve("worlds.json");
    }

    private static void saveMetaToDisk() {
        try {
            Files.createDirectories(ModPaths.root());
            try (Writer w = Files.newBufferedWriter(worldsFile(), StandardCharsets.UTF_8)) {
                GSON.toJson(PERSISTED, w);
            }
        } catch (IOException ignored) {
        }
    }

    private static final ChunkProgressListener NO_OP_PROGRESS = new ChunkProgressListener() {
        @Override public void updateSpawnPos(ChunkPos pos) {}
        @Override public void onStatusChange(ChunkPos pos, @Nullable ChunkStatus status) {}
        @Override public void start() {}
        @Override public void stop() {}
    };
}
