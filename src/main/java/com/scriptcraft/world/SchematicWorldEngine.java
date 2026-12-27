package com.scriptcraft.world;

import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptGeoColliderEntity;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Быстрый движок массовых операций над блоками (fill) и схематик (save/paste schematic с поворотом 90/180/270 и зеркалированием).
 * Файлы схематик хранятся в сжатом GZIP NBT формате в scriptcraft/schematics/<name>.nbt.
 */
public final class SchematicWorldEngine {
    public static final int MAX_VOLUME = 2_000_000;
    private static final int FAST_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private record CachedSchematic(long lastModified, CompoundTag root) {
    }

    private static final Map<String, CachedSchematic> CACHE = new LinkedHashMap<>();

    private SchematicWorldEngine() {
    }

    public static Path schematicsDir() {
        return ModPaths.root().resolve("schematics");
    }

    public static Path resolveSchematicPath(String name) {
        String clean = name == null ? "unnamed" : name.strip().replace('\\', '/');
        if (clean.endsWith(".nbt")) {
            clean = clean.substring(0, clean.length() - 4);
        }
        clean = clean.replaceAll("[^a-zA-Z0-9_./-]", "_");
        while (clean.contains("..")) {
            clean = clean.replace("..", "_");
        }
        return schematicsDir().resolve(clean + ".nbt");
    }

    public record SchematicSummary(
            String name, int sizeX, int sizeY, int sizeZ,
            int nonAirBlocks, long fileSizeBytes, long lastModified
    ) {
    }

    /**
     * Облегчённые данные 3D-превью схематики для рендера в Studio:
     * каждый воксель упакован как {@code voxelPos[i] = (dx << 20) | (dy << 10) | dz}
     * (координаты 0..1023, для гигантских построек делятся на {@code stride})
     * и {@code voxelRgb[i]} — 24-битный RGB (+ бит {@code 0x01000000} для полупрозрачных блоков).
     */
    public record SchematicPreview(
            String name, int sizeX, int sizeY, int sizeZ,
            int nonAirBlocks, int stride,
            int[] voxelPos, int[] voxelRgb
    ) {
    }

    public static boolean schematicExists(String name) {
        return Files.isRegularFile(resolveSchematicPath(name));
    }

    /** Читает и кэширует GZIP NBT корень схематики с диска. */
    @Nullable
    private static CompoundTag loadCachedRoot(Path path) {
        if (!Files.isRegularFile(path)) return null;
        try {
            long mod = Files.getLastModifiedTime(path).toMillis();
            CachedSchematic cached = CACHE.get(path.toString());
            if (cached != null && cached.lastModified() == mod) {
                return cached.root();
            }
            CompoundTag root;
            try (InputStream in = Files.newInputStream(path)) {
                root = NbtIo.readCompressed(in);
            }
            if (CACHE.size() > 32) {
                CACHE.clear();
            }
            CACHE.put(path.toString(), new CachedSchematic(mod, root));
            return root;
        } catch (IOException e) {
            return null;
        }
    }

    /** Возвращает список всех схематик в {@code scriptcraft/schematics/**\/*.nbt}. */
    public static List<SchematicSummary> listSchematics() {
        Path base = schematicsDir().toAbsolutePath().normalize();
        if (!Files.isDirectory(base)) {
            return List.of();
        }
        List<SchematicSummary> out = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(base, 4)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".nbt"))
                    .forEach(p -> {
                        try {
                            String rel = base.relativize(p.toAbsolutePath().normalize()).toString().replace('\\', '/');
                            if (rel.toLowerCase(Locale.ROOT).endsWith(".nbt")) {
                                rel = rel.substring(0, rel.length() - 4);
                            }
                            long sizeBytes = Files.size(p);
                            long mod = Files.getLastModifiedTime(p).toMillis();
                            CompoundTag root = loadCachedRoot(p);
                            int sx = 0, sy = 0, sz = 0, nonAir = 0;
                            if (root != null) {
                                sx = root.getInt("SizeX");
                                sy = root.getInt("SizeY");
                                sz = root.getInt("SizeZ");
                                nonAir = countNonAir(root);
                            }
                            out.add(new SchematicSummary(rel, sx, sy, sz, nonAir, sizeBytes, mod));
                        } catch (Exception ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
        out.sort(Comparator.comparing(SchematicSummary::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** Удаляет файл схематики из {@code scriptcraft/schematics/}. */
    public static boolean deleteSchematic(String name) {
        Path base = schematicsDir().toAbsolutePath().normalize();
        Path target = resolveSchematicPath(name).toAbsolutePath().normalize();
        if (!target.startsWith(base) || !Files.isRegularFile(target)) {
            return false;
        }
        try {
            CACHE.remove(target.toString());
            return Files.deleteIfExists(target);
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось удалить схематику '{}': {}", name, e.toString());
            return false;
        }
    }

    /** Строит облегчённый 3D-массив поверхностных вокселей для предпросмотра схематики в Studio. */
    @Nullable
    public static SchematicPreview buildPreviewData(String name, int maxVoxels) {
        Path path = resolveSchematicPath(name);
        CompoundTag root = loadCachedRoot(path);
        if (root == null) return null;

        int sx = root.getInt("SizeX");
        int sy = root.getInt("SizeY");
        int sz = root.getInt("SizeZ");
        int[] indices = root.getIntArray("Blocks");
        if (sx <= 0 || sy <= 0 || sz <= 0 || indices.length < sx * sy * sz) {
            return new SchematicPreview(name, sx, sy, sz, 0, 1, new int[0], new int[0]);
        }

        ListTag palTag = root.getList("Palette", Tag.TAG_COMPOUND);
        int palSize = palTag.size();
        boolean[] isAir = new boolean[palSize];
        boolean[] isTrans = new boolean[palSize];
        int[] palRgb = new int[palSize];
        for (int i = 0; i < palSize; i++) {
            String blockName = palTag.getCompound(i).getString("Name").toLowerCase(Locale.ROOT);
            isAir[i] = isAirBlockName(blockName);
            isTrans[i] = isAir[i] || isTranslucentBlockName(blockName);
            palRgb[i] = isAir[i] ? 0 : resolvePreviewRgb(blockName, isTrans[i]);
        }

        int nonAir = 0;
        for (int idx : indices) {
            if (idx >= 0 && idx < palSize && !isAir[idx]) {
                nonAir++;
            }
        }

        // Если схематика огромная (>1023 по оси или очень много блоков), выбираем шаг прореживания
        int maxAxis = Math.max(sx, Math.max(sy, sz));
        int stride = Math.max(1, (maxAxis + 1022) / 1023);
        int cap = Math.max(256, Math.min(maxVoxels, 4500));

        // Сначала собираем только видимые (поверхностные) воксели — внутренние закрытые отбрасываем
        int est = Math.min(nonAir, 16384);
        int[] tmpPos = new int[Math.max(16, est)];
        int[] tmpRgb = new int[Math.max(16, est)];
        int surfCount = 0;

        for (int dy = 0; dy < sy; dy += stride) {
            for (int dz = 0; dz < sz; dz += stride) {
                for (int dx = 0; dx < sx; dx += stride) {
                    int pIdx = indices[(dy * sz + dz) * sx + dx];
                    if (pIdx < 0 || pIdx >= palSize || isAir[pIdx]) continue;
                    if (!isTrans[pIdx] && isOccluded(indices, palSize, isTrans, sx, sy, sz, dx, dy, dz)) {
                        continue;
                    }
                    if (surfCount >= tmpPos.length) {
                        int nextLen = Math.min(nonAir, tmpPos.length * 2);
                        if (nextLen <= tmpPos.length) nextLen = tmpPos.length + 1024;
                        tmpPos = java.util.Arrays.copyOf(tmpPos, nextLen);
                        tmpRgb = java.util.Arrays.copyOf(tmpRgb, nextLen);
                    }
                    int gx = Math.min(1023, dx / stride);
                    int gy = Math.min(1023, dy / stride);
                    int gz = Math.min(1023, dz / stride);
                    tmpPos[surfCount] = (gx << 20) | (gy << 10) | gz;
                    tmpRgb[surfCount] = palRgb[pIdx] | (isTrans[pIdx] ? 0x01000000 : 0);
                    surfCount++;
                }
            }
        }

        if (surfCount <= cap) {
            return new SchematicPreview(name, sx, sy, sz, nonAir, stride,
                    java.util.Arrays.copyOf(tmpPos, surfCount),
                    java.util.Arrays.copyOf(tmpRgb, surfCount));
        }

        // Равномерное прореживание поверхностных вокселей до лимита cap
        int[] outPos = new int[cap];
        int[] outRgb = new int[cap];
        double step = (double) surfCount / (double) cap;
        for (int i = 0; i < cap; i++) {
            int src = Math.min(surfCount - 1, (int) Math.floor(i * step));
            outPos[i] = tmpPos[src];
            outRgb[i] = tmpRgb[src];
        }
        return new SchematicPreview(name, sx, sy, sz, nonAir, stride, outPos, outRgb);
    }

    private static boolean isOccluded(int[] indices, int palSize, boolean[] isTrans,
                                      int sx, int sy, int sz, int x, int y, int z) {
        if (x == 0 || x == sx - 1 || y == 0 || y == sy - 1 || z == 0 || z == sz - 1) {
            return false;
        }
        int base = (y * sz + z) * sx + x;
        int n1 = indices[base - 1];
        int n2 = indices[base + 1];
        int n3 = indices[base - sx];
        int n4 = indices[base + sx];
        int n5 = indices[base - sx * sz];
        int n6 = indices[base + sx * sz];
        return isOpaqueIdx(n1, palSize, isTrans)
                && isOpaqueIdx(n2, palSize, isTrans)
                && isOpaqueIdx(n3, palSize, isTrans)
                && isOpaqueIdx(n4, palSize, isTrans)
                && isOpaqueIdx(n5, palSize, isTrans)
                && isOpaqueIdx(n6, palSize, isTrans);
    }

    private static boolean isOpaqueIdx(int idx, int palSize, boolean[] isTrans) {
        return idx >= 0 && idx < palSize && !isTrans[idx];
    }

    private static int countNonAir(CompoundTag root) {
        int[] indices = root.getIntArray("Blocks");
        ListTag palTag = root.getList("Palette", Tag.TAG_COMPOUND);
        int palSize = palTag.size();
        boolean[] isAir = new boolean[palSize];
        for (int i = 0; i < palSize; i++) {
            isAir[i] = isAirBlockName(palTag.getCompound(i).getString("Name").toLowerCase(Locale.ROOT));
        }
        int count = 0;
        for (int idx : indices) {
            if (idx >= 0 && idx < palSize && !isAir[idx]) count++;
        }
        return count;
    }

    private static boolean isAirBlockName(String name) {
        return name.isEmpty()
                || name.equals("minecraft:air")
                || name.equals("minecraft:cave_air")
                || name.equals("minecraft:void_air")
                || name.equals("scriptcraft:geo_collider")
                || name.equals("scriptcraft:colored_light");
    }

    private static boolean isTranslucentBlockName(String name) {
        return name.contains("glass")
                || name.contains("water")
                || name.contains("ice")
                || name.contains("leaves")
                || name.contains("vine")
                || name.contains("barrier")
                || name.contains("fence")
                || name.contains("bars")
                || name.contains("torch")
                || name.contains("lantern");
    }

    private static int resolvePreviewRgb(String blockName, boolean translucent) {
        ResourceLocation rl = ResourceLocation.tryParse(blockName);
        if (rl != null) {
            Block b = ForgeRegistries.BLOCKS.getValue(rl);
            if (b != null && b != Blocks.AIR) {
                int mcCol = b.defaultMapColor().col;
                if (mcCol != 0) {
                    return mcCol & 0x00FFFFFF;
                }
            }
        }
        // Читаемые эвристики цветов для блоков без mapColor (стекло, кастомные блоки и т.д.)
        if (blockName.contains("glass")) return 0x8ED8F8;
        if (blockName.contains("water")) return 0x3A7BD5;
        if (blockName.contains("lava") || blockName.contains("glow") || blockName.contains("lamp") || blockName.contains("lantern")) return 0xF5B942;
        if (blockName.contains("leaves") || blockName.contains("grass") || blockName.contains("moss")) return 0x4EA352;
        if (blockName.contains("oak") || blockName.contains("spruce") || blockName.contains("wood") || blockName.contains("plank") || blockName.contains("log")) return 0x9E784B;
        if (blockName.contains("stone") || blockName.contains("cobble") || blockName.contains("andesite") || blockName.contains("brick")) return 0x8C939E;
        if (blockName.contains("deepslate") || blockName.contains("blackstone") || blockName.contains("obsidian")) return 0x3D424D;
        if (blockName.contains("sand") || blockName.contains("quartz") || blockName.contains("snow") || blockName.contains("white")) return 0xDFDCD2;
        if (blockName.contains("red") || blockName.contains("nether")) return 0xB84A4A;
        if (blockName.contains("gold") || blockName.contains("yellow")) return 0xE5C158;
        if (blockName.contains("diamond") || blockName.contains("cyan") || blockName.contains("prismarine")) return 0x4CC9D0;
        if (blockName.contains("emerald") || blockName.contains("green")) return 0x3EC47C;
        if (blockName.contains("iron") || blockName.contains("metal")) return 0xC2C7D0;
        // Детерминированный пастельный цвет по хэшу ID для кастомных блоков
        int h = blockName.hashCode();
        int r = 100 + ((h >>> 16) & 0x6F);
        int g = 100 + ((h >>> 8) & 0x6F);
        int bl = 100 + (h & 0x6F);
        return translucent ? 0x99CFE8 : ((r << 16) | (g << 8) | bl);
    }

    public static BlockState parseBlockState(ServerLevel level, String rawSpec) {
        if (rawSpec == null || rawSpec.isBlank()) {
            return Blocks.AIR.defaultBlockState();
        }
        String spec = rawSpec.strip();
        int bracket = spec.indexOf('[');
        String idPart = bracket >= 0 ? spec.substring(0, bracket) : spec;
        String propsPart = bracket >= 0 ? spec.substring(bracket) : "";

        Block resolved = Bindings.current().resolveBlock(idPart);
        if (resolved == null) {
            ResourceLocation rl = idPart.contains(":")
                    ? ResourceLocation.tryParse(idPart.toLowerCase(Locale.ROOT))
                    : new ResourceLocation("minecraft", idPart.toLowerCase(Locale.ROOT));
            if (rl != null) {
                resolved = ForgeRegistries.BLOCKS.getValue(rl);
            }
        }
        if (resolved == null) {
            return Blocks.AIR.defaultBlockState();
        }
        if (!propsPart.isEmpty()) {
            ResourceLocation actualKey = ForgeRegistries.BLOCKS.getKey(resolved);
            if (actualKey != null) {
                try {
                    return BlockStateParser.parseForBlock(
                            level.holderLookup(Registries.BLOCK), actualKey + propsPart, false).blockState();
                } catch (Exception ignored) {
                }
            }
        }
        return resolved.defaultBlockState();
    }

    /**
     * Массовая заливка или замена блоков (fill from X1 Y1 Z1 to X2 Y2 Z2 with <block> [replacing <filter>] [hollow|outline]).
     * mode: "solid", "hollow" (оболочка + воздух внутри), "outline" (рамка/оболочка без очистки внутри).
     */
    public static int fillBlocks(ServerLevel level, BlockPos p1, BlockPos p2,
                                 BlockState fillState, @Nullable String replacingBlockFilter, String mode) {
        int minX = Math.min(p1.getX(), p2.getX());
        int minY = Math.max(level.getMinBuildHeight(), Math.min(p1.getY(), p2.getY()));
        int minZ = Math.min(p1.getZ(), p2.getZ());
        int maxX = Math.max(p1.getX(), p2.getX());
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Math.max(p1.getY(), p2.getY()));
        int maxZ = Math.max(p1.getZ(), p2.getZ());

        long vol = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (vol <= 0 || vol > MAX_VOLUME) {
            return 0;
        }

        String filterNorm = replacingBlockFilter == null || replacingBlockFilter.isBlank()
                ? null : replacingBlockFilter.strip().toLowerCase(Locale.ROOT);
        boolean hollow = "hollow".equalsIgnoreCase(mode);
        boolean outline = "outline".equalsIgnoreCase(mode);

        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        int changed = 0;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    boolean border = (x == minX || x == maxX || y == minY || y == maxY || z == minZ || z == maxZ);
                    if (outline && !border) {
                        continue;
                    }
                    BlockState desired = (hollow && !border) ? Blocks.AIR.defaultBlockState() : fillState;
                    mpos.set(x, y, z);
                    BlockState cur = level.getBlockState(mpos);
                    if (filterNorm != null && !matchesFilter(cur, filterNorm)) {
                        continue;
                    }
                    if (cur == desired) {
                        continue;
                    }
                    BlockStorageManager.onBlockReplaced(level, mpos.immutable(), false);
                    if (level.getBlockEntity(mpos) != null) {
                        level.removeBlockEntity(mpos);
                    }
                    if (level.setBlock(mpos, desired, FAST_FLAGS)) {
                        changed++;
                    }
                }
            }
        }
        return changed;
    }

    private static boolean matchesFilter(BlockState cur, String filterNorm) {
        String logical = Bindings.Snapshot.logicalBlockId(cur.getBlock()).toLowerCase(Locale.ROOT);
        if (logical.equals(filterNorm)) return true;
        if (!filterNorm.contains(":")) {
            int col = logical.indexOf(':');
            return (col >= 0 ? logical.substring(col + 1) : logical).equals(filterNorm);
        }
        return false;
    }

    /** Сохраняет область мира в scriptcraft/schematics/<name>.nbt. */
    public static boolean saveSchematic(ServerLevel level, String name, BlockPos p1, BlockPos p2, @Nullable BlockPos origin) {
        int minX = Math.min(p1.getX(), p2.getX());
        int minY = Math.max(level.getMinBuildHeight(), Math.min(p1.getY(), p2.getY()));
        int minZ = Math.min(p1.getZ(), p2.getZ());
        int maxX = Math.max(p1.getX(), p2.getX());
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Math.max(p1.getY(), p2.getY()));
        int maxZ = Math.max(p1.getZ(), p2.getZ());

        int sx = maxX - minX + 1;
        int sy = maxY - minY + 1;
        int sz = maxZ - minZ + 1;
        long vol = (long) sx * sy * sz;
        if (vol <= 0 || vol > MAX_VOLUME) {
            return false;
        }

        BlockPos anchor = origin != null ? origin : new BlockPos(minX, minY, minZ);
        int ox = minX - anchor.getX();
        int oy = minY - anchor.getY();
        int oz = minZ - anchor.getZ();

        Map<BlockState, Integer> paletteIndex = new LinkedHashMap<>();
        List<BlockState> paletteList = new ArrayList<>();
        int[] indices = new int[(int) vol];
        ListTag tileList = new ListTag();

        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        int ptr = 0;
        for (int dy = 0; dy < sy; dy++) {
            for (int dz = 0; dz < sz; dz++) {
                for (int dx = 0; dx < sx; dx++) {
                    mpos.set(minX + dx, minY + dy, minZ + dz);
                    BlockState st = level.getBlockState(mpos);
                    Integer pIdx = paletteIndex.get(st);
                    if (pIdx == null) {
                        pIdx = paletteList.size();
                        paletteIndex.put(st, pIdx);
                        paletteList.add(st);
                    }
                    indices[ptr++] = pIdx;

                    BlockEntity be = level.getBlockEntity(mpos);
                    if (be != null) {
                        CompoundTag beTag = be.saveWithoutMetadata();
                        beTag.putInt("_rx", dx);
                        beTag.putInt("_ry", dy);
                        beTag.putInt("_rz", dz);
                        if (be instanceof ScriptGeoColliderEntity gce && gce.parentPos() != null) {
                            BlockPos pPos = gce.parentPos();
                            beTag.putInt("_prx", pPos.getX() - mpos.getX());
                            beTag.putInt("_pry", pPos.getY() - mpos.getY());
                            beTag.putInt("_prz", pPos.getZ() - mpos.getZ());
                        }
                        tileList.add(beTag);
                    }
                }
            }
        }

        ListTag palTag = new ListTag();
        for (BlockState st : paletteList) {
            palTag.add(NbtUtils.writeBlockState(st));
        }

        CompoundTag root = new CompoundTag();
        root.putInt("SizeX", sx);
        root.putInt("SizeY", sy);
        root.putInt("SizeZ", sz);
        root.putInt("OffsetX", ox);
        root.putInt("OffsetY", oy);
        root.putInt("OffsetZ", oz);
        root.put("Palette", palTag);
        root.put("Blocks", new IntArrayTag(indices));
        root.put("TileEntities", tileList);

        Path outPath = resolveSchematicPath(name);
        try {
            Files.createDirectories(outPath.getParent());
            try (OutputStream out = Files.newOutputStream(outPath)) {
                NbtIo.writeCompressed(root, out);
            }
            CACHE.put(outPath.toString(), new CachedSchematic(Files.getLastModifiedTime(outPath).toMillis(), root));
            return true;
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Не удалось сохранить схематику '{}': {}", name, e.toString());
            return false;
        }
    }

    /** Вставляет схематику из scriptcraft/schematics/<name>.nbt с поддержкой поворота (0/90/180/270) и зеркалирования (x/z). */
    public static int pasteSchematic(ServerLevel level, String name, BlockPos targetPos,
                                     int rotationDeg, String mirrorMode, boolean ignoreAir) {
        Path path = resolveSchematicPath(name);
        if (!Files.isRegularFile(path)) {
            return 0;
        }
        CompoundTag root;
        try {
            long mod = Files.getLastModifiedTime(path).toMillis();
            CachedSchematic cached = CACHE.get(path.toString());
            if (cached != null && cached.lastModified() == mod) {
                root = cached.root();
            } else {
                try (InputStream in = Files.newInputStream(path)) {
                    root = NbtIo.readCompressed(in);
                }
                if (CACHE.size() > 32) {
                    CACHE.clear();
                }
                CACHE.put(path.toString(), new CachedSchematic(mod, root));
            }
        } catch (IOException e) {
            ScriptCraft.LOGGER.warn("[ScriptCraft] Ошибка чтения схематики '{}': {}", name, e.toString());
            return 0;
        }

        int sx = root.getInt("SizeX");
        int sy = root.getInt("SizeY");
        int sz = root.getInt("SizeZ");
        int ox = root.getInt("OffsetX");
        int oy = root.getInt("OffsetY");
        int oz = root.getInt("OffsetZ");
        int[] indices = root.getIntArray("Blocks");
        if (sx <= 0 || sy <= 0 || sz <= 0 || indices.length < sx * sy * sz) {
            return 0;
        }

        Rotation rot = switch (((rotationDeg % 360) + 360) % 360) {
            case 90 -> Rotation.CLOCKWISE_90;
            case 180 -> Rotation.CLOCKWISE_180;
            case 270 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
        Mirror mir = switch (mirrorMode == null ? "" : mirrorMode.strip().toLowerCase(Locale.ROOT)) {
            case "x", "left_right", "leftright" -> Mirror.LEFT_RIGHT;
            case "z", "front_back", "frontback" -> Mirror.FRONT_BACK;
            default -> Mirror.NONE;
        };

        ListTag palTag = root.getList("Palette", Tag.TAG_COMPOUND);
        var blockLookup = level.holderLookup(Registries.BLOCK);
        List<BlockState> transformedPalette = new ArrayList<>(palTag.size());
        for (int i = 0; i < palTag.size(); i++) {
            BlockState raw = NbtUtils.readBlockState(blockLookup, palTag.getCompound(i));
            transformedPalette.add(raw.mirror(mir).rotate(rot));
        }

        int placed = 0;
        int ptr = 0;
        for (int dy = 0; dy < sy; dy++) {
            for (int dz = 0; dz < sz; dz++) {
                for (int dx = 0; dx < sx; dx++) {
                    int pIdx = indices[ptr++];
                    if (pIdx < 0 || pIdx >= transformedPalette.size()) continue;
                    BlockState state = transformedPalette.get(pIdx);
                    if (ignoreAir && state.isAir()) {
                        continue;
                    }
                    BlockPos rel = transformOffset(ox + dx, oy + dy, oz + dz, mir, rot);
                    BlockPos worldPos = targetPos.offset(rel);
                    if (worldPos.getY() < level.getMinBuildHeight() || worldPos.getY() >= level.getMaxBuildHeight()) {
                        continue;
                    }
                    BlockStorageManager.onBlockReplaced(level, worldPos, false);
                    if (level.getBlockEntity(worldPos) != null) {
                        level.removeBlockEntity(worldPos);
                    }
                    if (level.setBlock(worldPos, state, FAST_FLAGS)) {
                        placed++;
                    }
                }
            }
        }

        ListTag tileList = root.getList("TileEntities", Tag.TAG_COMPOUND);
        for (int i = 0; i < tileList.size(); i++) {
            CompoundTag beSrc = tileList.getCompound(i);
            int dx = beSrc.getInt("_rx");
            int dy = beSrc.getInt("_ry");
            int dz = beSrc.getInt("_rz");
            BlockPos rel = transformOffset(ox + dx, oy + dy, oz + dz, mir, rot);
            BlockPos worldPos = targetPos.offset(rel);
            BlockEntity be = level.getBlockEntity(worldPos);
            if (be != null) {
                CompoundTag copy = beSrc.copy();
                boolean hasRelParent = copy.contains("_prx") && copy.contains("_pry") && copy.contains("_prz");
                int prx = copy.getInt("_prx");
                int pry = copy.getInt("_pry");
                int prz = copy.getInt("_prz");
                copy.remove("_rx");
                copy.remove("_ry");
                copy.remove("_rz");
                copy.remove("_prx");
                copy.remove("_pry");
                copy.remove("_prz");
                if (be instanceof ScriptGeoColliderEntity && hasRelParent) {
                    BlockPos newParent = worldPos.offset(transformOffset(prx, pry, prz, mir, rot));
                    copy.put(ScriptGeoColliderEntity.TAG_PARENT_POS, NbtUtils.writeBlockPos(newParent));
                    copy.putInt(ScriptGeoColliderEntity.TAG_PARENT_X, newParent.getX());
                    copy.putInt(ScriptGeoColliderEntity.TAG_PARENT_Y, newParent.getY());
                    copy.putInt(ScriptGeoColliderEntity.TAG_PARENT_Z, newParent.getZ());
                    if (copy.contains(ScriptGeoColliderEntity.TAG_PARENT_FACING)) {
                        Direction oldFace = Direction.byName(copy.getString(ScriptGeoColliderEntity.TAG_PARENT_FACING));
                        if (oldFace != null) {
                            Direction newFace = rot.rotate(mir.mirror(oldFace));
                            copy.putString(ScriptGeoColliderEntity.TAG_PARENT_FACING, newFace.getSerializedName());
                        }
                    }
                }
                be.load(copy);
                be.setChanged();
                BlockState curSt = level.getBlockState(worldPos);
                level.sendBlockUpdated(worldPos, curSt, curSt, Block.UPDATE_CLIENTS);
            }
        }
        return placed;
    }

    private static BlockPos transformOffset(int rx, int ry, int rz, Mirror mir, Rotation rot) {
        int x = rx;
        int z = rz;
        if (mir == Mirror.LEFT_RIGHT) z = -z;
        else if (mir == Mirror.FRONT_BACK) x = -x;
        return switch (rot) {
            case CLOCKWISE_90 -> new BlockPos(-z, ry, x);
            case CLOCKWISE_180 -> new BlockPos(-x, ry, -z);
            case COUNTERCLOCKWISE_90 -> new BlockPos(z, ry, -x);
            default -> new BlockPos(x, ry, z);
        };
    }
}
