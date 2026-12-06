package com.scriptcraft.world;

import com.scriptcraft.ModPaths;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.registry.Bindings;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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

    public static boolean schematicExists(String name) {
        return Files.isRegularFile(resolveSchematicPath(name));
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
                copy.remove("_rx");
                copy.remove("_ry");
                copy.remove("_rz");
                be.load(copy);
                be.setChanged();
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
