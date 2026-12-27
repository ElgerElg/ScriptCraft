package com.scriptcraft.network;

import com.scriptcraft.studio.StudioAccess;
import com.scriptcraft.world.SchematicWorldEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Синхронизация схематик для визуального Редактора Studio (v1.5.2):
 * список файлов {@code scriptcraft/schematics/*.nbt}, 3D-превью поверхностных вокселей,
 * сохранение выделенной области, вставка с поворотом/зеркалом/ignore_air и удаление.
 */
public final class SchematicStudioPacket {
    public static final byte OP_LIST = 0;
    public static final byte OP_PREVIEW = 1;
    public static final byte OP_SAVE = 2;
    public static final byte OP_PASTE = 3;
    public static final byte OP_DELETE = 4;

    private static final int MAX_LIST = 512;
    private static final int MAX_VOXELS = 4200;

    private SchematicStudioPacket() {
    }

    public record Request(
            byte op,
            String name,
            String worldId,
            int x1, int y1, int z1,
            int x2, int y2, int z2,
            String originSpec,
            boolean usePlayerPos,
            int rotateDeg,
            String mirrorMode,
            boolean ignoreAir
    ) {
        public static Request list() {
            return new Request(OP_LIST, "", "", 0, 0, 0, 0, 0, 0, "", false, 0, "none", false);
        }

        public static Request preview(String name) {
            return new Request(OP_PREVIEW, name == null ? "" : name, "", 0, 0, 0, 0, 0, 0, "", false, 0, "none", false);
        }

        public static Request save(String name, String worldId,
                                   int x1, int y1, int z1, int x2, int y2, int z2,
                                   String originSpec) {
            return new Request(OP_SAVE, name == null ? "" : name, worldId == null ? "" : worldId,
                    x1, y1, z1, x2, y2, z2, originSpec == null ? "min" : originSpec, false, 0, "none", false);
        }

        public static Request paste(String name, String worldId,
                                    int tx, int ty, int tz, boolean usePlayerPos,
                                    int rotateDeg, String mirrorMode, boolean ignoreAir) {
            return new Request(OP_PASTE, name == null ? "" : name, worldId == null ? "" : worldId,
                    tx, ty, tz, 0, 0, 0, "", usePlayerPos, rotateDeg,
                    mirrorMode == null ? "none" : mirrorMode, ignoreAir);
        }

        public static Request delete(String name) {
            return new Request(OP_DELETE, name == null ? "" : name, "", 0, 0, 0, 0, 0, 0, "", false, 0, "none", false);
        }

        public static void encode(Request p, FriendlyByteBuf buf) {
            buf.writeByte(p.op);
            buf.writeUtf(p.name == null ? "" : p.name, 128);
            buf.writeUtf(p.worldId == null ? "" : p.worldId, 128);
            buf.writeInt(p.x1);
            buf.writeInt(p.y1);
            buf.writeInt(p.z1);
            buf.writeInt(p.x2);
            buf.writeInt(p.y2);
            buf.writeInt(p.z2);
            buf.writeUtf(p.originSpec == null ? "" : p.originSpec, 64);
            buf.writeBoolean(p.usePlayerPos);
            buf.writeVarInt(p.rotateDeg);
            buf.writeUtf(p.mirrorMode == null ? "none" : p.mirrorMode, 16);
            buf.writeBoolean(p.ignoreAir);
        }

        public static Request decode(FriendlyByteBuf buf) {
            return new Request(
                    buf.readByte(),
                    buf.readUtf(128),
                    buf.readUtf(128),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readUtf(64),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readUtf(16),
                    buf.readBoolean()
            );
        }

        public static void handle(Request p, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().setPacketHandled(true);
            if (player == null || !StudioAccess.allow(player)) {
                return;
            }
            String cleanName = p.name == null ? "" : p.name.strip();
            switch (p.op) {
                case OP_LIST -> ModNetwork.sendTo(player, new Response(
                        OP_LIST, true, "", SchematicWorldEngine.listSchematics(), null));
                case OP_PREVIEW -> {
                    SchematicWorldEngine.SchematicPreview prev = cleanName.isEmpty()
                            ? null : SchematicWorldEngine.buildPreviewData(cleanName, MAX_VOXELS);
                    ModNetwork.sendTo(player, new Response(
                            OP_PREVIEW, prev != null, prev != null ? "" : "err:not_found:" + cleanName,
                            List.of(), prev));
                }
                case OP_SAVE -> {
                    if (cleanName.isEmpty()) {
                        ModNetwork.sendTo(player, new Response(OP_SAVE, false, "err:empty_name", List.of(), null));
                        return;
                    }
                    ServerLevel level = resolveLevel(player, p.worldId);
                    BlockPos p1 = new BlockPos(p.x1, p.y1, p.z1);
                    BlockPos p2 = new BlockPos(p.x2, p.y2, p.z2);
                    BlockPos origin = resolveOrigin(p.originSpec, player);
                    boolean ok = SchematicWorldEngine.saveSchematic(level, cleanName, p1, p2, origin);
                    SchematicWorldEngine.SchematicPreview prev = ok
                            ? SchematicWorldEngine.buildPreviewData(cleanName, MAX_VOXELS) : null;
                    String msg = ok ? ("ok:save:" + cleanName) : ("err:save:" + cleanName);
                    ModNetwork.sendTo(player, new Response(
                            OP_SAVE, ok, msg, SchematicWorldEngine.listSchematics(), prev));
                }
                case OP_PASTE -> {
                    if (cleanName.isEmpty() || !SchematicWorldEngine.schematicExists(cleanName)) {
                        ModNetwork.sendTo(player, new Response(
                                OP_PASTE, false, "err:not_found:" + cleanName, List.of(), null));
                        return;
                    }
                    ServerLevel level = resolveLevel(player, p.worldId);
                    BlockPos target = p.usePlayerPos ? player.blockPosition() : new BlockPos(p.x1, p.y1, p.z1);
                    int placed = SchematicWorldEngine.pasteSchematic(
                            level, cleanName, target, p.rotateDeg, p.mirrorMode, p.ignoreAir);
                    String msg = placed > 0 ? ("ok:paste:" + placed) : ("err:paste:" + cleanName);
                    ModNetwork.sendTo(player, new Response(OP_PASTE, placed > 0, msg, List.of(), null));
                }
                case OP_DELETE -> {
                    boolean ok = !cleanName.isEmpty() && SchematicWorldEngine.deleteSchematic(cleanName);
                    String msg = ok ? ("ok:delete:" + cleanName) : ("err:delete:" + cleanName);
                    ModNetwork.sendTo(player, new Response(
                            OP_DELETE, ok, msg, SchematicWorldEngine.listSchematics(), null));
                }
                default -> {
                }
            }
        }

        private static ServerLevel resolveLevel(ServerPlayer player, @Nullable String worldId) {
            if (worldId == null || worldId.isBlank() || "current".equalsIgnoreCase(worldId.strip()) || "any".equalsIgnoreCase(worldId.strip())) {
                return player.serverLevel();
            }
            MinecraftServer server = player.getServer();
            if (server == null) return player.serverLevel();
            String raw = worldId.strip().toLowerCase(Locale.ROOT);
            ResourceLocation rl = raw.contains(":") ? ResourceLocation.tryParse(raw) : new ResourceLocation("minecraft", raw);
            if (rl != null) {
                ServerLevel found = server.getLevel(ResourceKey.create(Registries.DIMENSION, rl));
                if (found != null) return found;
            }
            return player.serverLevel();
        }

        @Nullable
        private static BlockPos resolveOrigin(@Nullable String spec, ServerPlayer player) {
            if (spec == null || spec.isBlank()) return null;
            String s = spec.strip().toLowerCase(Locale.ROOT);
            if ("min".equals(s) || "corner".equals(s) || "auto".equals(s)) return null;
            if ("player".equals(s)) return player.blockPosition();
            String[] parts = s.replace(",", " ").trim().split("\\s+");
            if (parts.length >= 3) {
                try {
                    return new BlockPos(
                            (int) Math.floor(Double.parseDouble(parts[0])),
                            (int) Math.floor(Double.parseDouble(parts[1])),
                            (int) Math.floor(Double.parseDouble(parts[2])));
                } catch (NumberFormatException ignored) {
                }
            }
            return null;
        }
    }

    public record Response(
            byte op,
            boolean ok,
            String status,
            List<SchematicWorldEngine.SchematicSummary> summaries,
            @Nullable SchematicWorldEngine.SchematicPreview preview
    ) {
        public static void encode(Response p, FriendlyByteBuf buf) {
            buf.writeByte(p.op);
            buf.writeBoolean(p.ok);
            buf.writeUtf(p.status == null ? "" : p.status, 256);
            int n = Math.min(p.summaries.size(), MAX_LIST);
            buf.writeVarInt(n);
            for (int i = 0; i < n; i++) {
                SchematicWorldEngine.SchematicSummary s = p.summaries.get(i);
                buf.writeUtf(s.name(), 128);
                buf.writeVarInt(s.sizeX());
                buf.writeVarInt(s.sizeY());
                buf.writeVarInt(s.sizeZ());
                buf.writeVarInt(s.nonAirBlocks());
                buf.writeVarLong(s.fileSizeBytes());
                buf.writeVarLong(s.lastModified());
            }
            boolean hasPrev = p.preview != null;
            buf.writeBoolean(hasPrev);
            if (hasPrev) {
                SchematicWorldEngine.SchematicPreview pv = p.preview;
                buf.writeUtf(pv.name(), 128);
                buf.writeVarInt(pv.sizeX());
                buf.writeVarInt(pv.sizeY());
                buf.writeVarInt(pv.sizeZ());
                buf.writeVarInt(pv.nonAirBlocks());
                buf.writeVarInt(pv.stride());
                int vc = Math.min(pv.voxelPos().length, MAX_VOXELS);
                buf.writeVarInt(vc);
                for (int i = 0; i < vc; i++) {
                    buf.writeInt(pv.voxelPos()[i]);
                    buf.writeInt(pv.voxelRgb()[i]);
                }
            }
        }

        public static Response decode(FriendlyByteBuf buf) {
            byte op = buf.readByte();
            boolean ok = buf.readBoolean();
            String status = buf.readUtf(256);
            int n = Math.max(0, Math.min(buf.readVarInt(), MAX_LIST));
            List<SchematicWorldEngine.SchematicSummary> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new SchematicWorldEngine.SchematicSummary(
                        buf.readUtf(128),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        buf.readVarInt(), buf.readVarLong(), buf.readVarLong()));
            }
            SchematicWorldEngine.SchematicPreview pv = null;
            if (buf.readBoolean()) {
                String nm = buf.readUtf(128);
                int sx = buf.readVarInt();
                int sy = buf.readVarInt();
                int sz = buf.readVarInt();
                int nonAir = buf.readVarInt();
                int stride = Math.max(1, buf.readVarInt());
                int vc = Math.max(0, Math.min(buf.readVarInt(), MAX_VOXELS));
                int[] vPos = new int[vc];
                int[] vRgb = new int[vc];
                for (int i = 0; i < vc; i++) {
                    vPos[i] = buf.readInt();
                    vRgb[i] = buf.readInt();
                }
                pv = new SchematicWorldEngine.SchematicPreview(nm, sx, sy, sz, nonAir, stride, vPos, vRgb);
            }
            return new Response(op, ok, status, list, pv);
        }

        public static void handle(Response p, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().setPacketHandled(true);
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    com.scriptcraft.client.StudioUniversalEditor.onSchematicPacket(p));
        }
    }
}
