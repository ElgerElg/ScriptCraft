package com.scriptcraft.world;

import com.scriptcraft.network.CameraPathPacket;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер удалённых CCTV-камер и катсцен в дальних чанках (v1.5.5):
 * - удерживает чанки вокруг удалённой камеры тикающими через {@link TicketType} ({@code CCTV_TICKET}),
 *   а также сохраняет чанк тела самого игрока загруженным;
 * - совместно с {@code ChunkMapMixin} и {@code ChunkMapTrackedEntityMixin} переводит нативную стриминг-область
 *   чанков, обновлений блоков и трекинга всех сущностей/мобов/игроков на позицию CCTV-камеры;
 * - совместно с {@code PlayerListMixin} пересылает все 3D-звуки и события мира (двери, шаги, мобы, .ogg)
 *   в радиусе слышимости CCTV-камеры зрителю;
 * - по {@code stop cutscene}, истечению таймера, смене мира или выходу игрока мгновенно возвращает чанки обратно к игроку!
 */
public final class RemoteCameraManager {
    private static final TicketType<ChunkPos> CCTV_TICKET =
            TicketType.create("scriptcraft_cctv", Comparator.comparingLong(ChunkPos::toLong));

    private static final class RemoteSession {
        final UUID playerId;
        final ServerLevel level;
        final List<CameraPathPacket.Waypoint> waypoints;
        final int startTick;
        final int durationTicks; // <= 0 => infinite until stop cutscene
        final int ticketRadius;
        final boolean freezeMovement;
        final ChunkPos playerAnchorChunk;

        double curX, curY, curZ;
        @Nullable ChunkPos activeTicketChunk;
        int chunkShiftTick;

        RemoteSession(UUID playerId, ServerLevel level, List<CameraPathPacket.Waypoint> waypoints,
                      int startTick, int durationTicks, int ticketRadius, boolean freezeMovement,
                      ChunkPos playerAnchorChunk, double x, double y, double z) {
            this.playerId = playerId;
            this.level = level;
            this.waypoints = waypoints;
            this.startTick = startTick;
            this.durationTicks = durationTicks;
            this.ticketRadius = ticketRadius;
            this.freezeMovement = freezeMovement;
            this.playerAnchorChunk = playerAnchorChunk;
            this.curX = x;
            this.curY = y;
            this.curZ = z;
        }
    }

    private static final class FrozenHitboxSession {
        final UUID playerId;
        final ServerLevel level;
        final double x, y, z;
        final boolean prevNoGravity;
        final int endTick; // <= 0 => infinite until stop cutscene

        FrozenHitboxSession(UUID playerId, ServerLevel level, double x, double y, double z, boolean prevNoGravity, int endTick) {
            this.playerId = playerId;
            this.level = level;
            this.x = x;
            this.y = y;
            this.z = z;
            this.prevNoGravity = prevNoGravity;
            this.endTick = endTick;
        }
    }

    private static final Map<UUID, RemoteSession> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, FrozenHitboxSession> FROZEN_HITBOX = new ConcurrentHashMap<>();

    private RemoteCameraManager() {
    }

    public static boolean hasAny() {
        return !SESSIONS.isEmpty() || !FROZEN_HITBOX.isEmpty();
    }

    public static boolean isActive(@Nullable ServerPlayer player) {
        return player != null && (SESSIONS.containsKey(player.getUUID()) || FROZEN_HITBOX.containsKey(player.getUUID()));
    }

    public static boolean isHitboxFrozen(@Nullable ServerPlayer player) {
        return player != null && !FROZEN_HITBOX.isEmpty() && FROZEN_HITBOX.containsKey(player.getUUID());
    }

    public static boolean shouldFreezeMovement(@Nullable ServerPlayer player) {
        if (player == null) return false;
        if (!FROZEN_HITBOX.isEmpty() && FROZEN_HITBOX.containsKey(player.getUUID())) return true;
        if (SESSIONS.isEmpty()) return false;
        RemoteSession s = SESSIONS.get(player.getUUID());
        return s != null && s.freezeMovement;
    }

    /** Жёстко фиксирует хитбокс и позицию игрока на месте во время катсцены (без сдвига гравитацией, водой или толчками). */
    public static void freezeHitbox(@Nullable ServerPlayer player, int durationTicks, boolean infinite) {
        if (player == null || player.getServer() == null) return;
        UUID id = player.getUUID();
        FrozenHitboxSession existing = FROZEN_HITBOX.get(id);
        boolean prevNoGrav = existing != null ? existing.prevNoGravity : player.isNoGravity();
        double ax = existing != null && existing.level == player.serverLevel() ? existing.x : player.getX();
        double ay = existing != null && existing.level == player.serverLevel() ? existing.y : player.getY();
        double az = existing != null && existing.level == player.serverLevel() ? existing.z : player.getZ();
        int endTick = infinite || durationTicks <= 0 ? 0 : (player.getServer().getTickCount() + durationTicks + 2);
        FROZEN_HITBOX.put(id, new FrozenHitboxSession(id, player.serverLevel(), ax, ay, az, prevNoGrav, endTick));
        player.setNoGravity(true);
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0f;
        player.hurtMarked = false;
    }

    public static void unfreezeHitbox(@Nullable ServerPlayer player) {
        if (player == null) return;
        FrozenHitboxSession old = FROZEN_HITBOX.remove(player.getUUID());
        if (old != null && !player.hasDisconnected()) {
            player.setNoGravity(old.prevNoGravity);
            player.fallDistance = 0f;
        }
    }

    /** Проверяет заранее, нужен ли режим удалённой прогрузки чанков (чтобы отправить CameraPathPacket ДО chunkMap.move). */
    public static boolean willUseRemoteView(@Nullable ServerPlayer player, List<CameraPathPacket.Waypoint> waypoints,
                                            boolean loadChunks, boolean forceCctv) {
        if (player == null || waypoints == null || waypoints.isEmpty() || !loadChunks) return false;
        if (forceCctv) return true;
        for (CameraPathPacket.Waypoint w : waypoints) {
            double dx = w.x() - player.getX();
            double dy = w.y() - player.getY();
            double dz = w.z() - player.getZ();
            if (dx * dx + dy * dy + dz * dz >= 20.0 * 20.0) return true;
        }
        return false;
    }

    /**
     * Активирует серверную прогрузку чанков, сущностей и звуков вокруг удалённой камеры/катсцены.
     * Вызывается автоматически, если камера дальше 20 блоков от игрока или указан флаг {@code cctv} / {@code load_chunks}.
     *
     * @return {@code true}, если включён режим удалённой прогрузки чанков (remoteView).
     */
    public static boolean activate(ServerPlayer player, List<CameraPathPacket.Waypoint> waypoints,
                                   int durationTicks, boolean infinite,
                                   boolean loadChunks, boolean forceCctv, int requestedRadius,
                                   boolean lockInput) {
        if (player == null || waypoints == null || waypoints.isEmpty()) return false;
        ServerLevel level = player.serverLevel();
        MinecraftServer server = player.getServer();
        if (server == null) return false;

        if (!willUseRemoteView(player, waypoints, loadChunks, forceCctv)) {
            deactivate(player);
            return false;
        }

        // Сначала аккуратно снимаем старые тикеты, если игрок уже смотрел в другую камеру
        releaseTicketsOnly(player.getUUID());

        int srvView = Math.max(2, server.getPlayerList().getViewDistance());
        int rad = Math.max(2, Math.min(requestedRadius > 0 ? requestedRadius : 5, Math.min(8, srvView)));
        CameraPathPacket.Waypoint first = waypoints.get(0);
        ChunkPos camChunk = new ChunkPos(Mth.floor(first.x()) >> 4, Mth.floor(first.z()) >> 4);
        ChunkPos playerChunk = player.chunkPosition();

        RemoteSession s = new RemoteSession(
                player.getUUID(), level, List.copyOf(waypoints),
                server.getTickCount(), infinite ? 0 : Math.max(1, durationTicks),
                rad, lockInput, playerChunk,
                first.x(), first.y(), first.z()
        );
        s.activeTicketChunk = camChunk;
        s.chunkShiftTick = server.getTickCount();
        SESSIONS.put(player.getUUID(), s);

        // Вешаем тикеты загрузки чанков: вокруг камеры + 2-чанковый якорь на реальном теле игрока
        level.getChunkSource().addRegionTicket(CCTV_TICKET, camChunk, rad, camChunk);
        level.getChunkSource().addRegionTicket(CCTV_TICKET, playerChunk, 2, playerChunk);

        // Мгновенно переключаем центр чанков и трекер сущностей ChunkMap на точку CCTV-камеры!
        try {
            level.getChunkSource().chunkMap.move(player);
        } catch (Throwable ignored) {
        }
        return true;
    }

    public static void deactivate(@Nullable ServerPlayer player) {
        if (player == null) return;
        unfreezeHitbox(player);
        RemoteSession old = SESSIONS.remove(player.getUUID());
        if (old == null) return;
        releaseTickets(old);
        if (!player.hasDisconnected() && player.connection != null) {
            try {
                player.serverLevel().getChunkSource().chunkMap.move(player);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void onLogout(@Nullable ServerPlayer player) {
        if (player == null) return;
        unfreezeHitbox(player);
        RemoteSession old = SESSIONS.remove(player.getUUID());
        if (old != null) releaseTickets(old);
    }

    public static void onServerStopped() {
        FROZEN_HITBOX.clear();
        for (RemoteSession s : SESSIONS.values()) {
            releaseTickets(s);
        }
        SESSIONS.clear();
    }

    private static void releaseTicketsOnly(UUID playerId) {
        RemoteSession old = SESSIONS.remove(playerId);
        if (old != null) releaseTickets(old);
    }

    private static void releaseTickets(RemoteSession s) {
        try {
            if (s.activeTicketChunk != null) {
                s.level.getChunkSource().removeRegionTicket(CCTV_TICKET, s.activeTicketChunk, s.ticketRadius, s.activeTicketChunk);
            }
            s.level.getChunkSource().removeRegionTicket(CCTV_TICKET, s.playerAnchorChunk, 2, s.playerAnchorChunk);
        } catch (Throwable ignored) {
        }
    }

    public static void tick(@Nullable MinecraftServer server) {
        if (server == null) return;
        int nowTick = server.getTickCount();

        // Удерживаем замороженные хитбоксы игроков во время катсцен (работает и для локальных, и для CCTV-катсцен!)
        if (!FROZEN_HITBOX.isEmpty()) {
            for (FrozenHitboxSession fs : new ArrayList<>(FROZEN_HITBOX.values())) {
                ServerPlayer p = server.getPlayerList().getPlayer(fs.playerId);
                if (p == null || p.hasDisconnected() || !p.isAlive() || p.serverLevel() != fs.level) {
                    FROZEN_HITBOX.remove(fs.playerId);
                    if (p != null && !p.hasDisconnected()) {
                        p.setNoGravity(fs.prevNoGravity);
                    }
                    continue;
                }
                if (fs.endTick > 0 && nowTick >= fs.endTick) {
                    unfreezeHitbox(p);
                    continue;
                }
                if (Math.abs(p.getX() - fs.x) > 1e-4 || Math.abs(p.getY() - fs.y) > 1e-4 || Math.abs(p.getZ() - fs.z) > 1e-4) {
                    p.setPos(fs.x, fs.y, fs.z);
                }
                p.xo = p.xOld = fs.x;
                p.yo = p.yOld = fs.y;
                p.zo = p.zOld = fs.z;
                p.setDeltaMovement(Vec3.ZERO);
                p.fallDistance = 0f;
                p.hurtMarked = false;
                if (!p.isNoGravity()) {
                    p.setNoGravity(true);
                }
            }
        }

        if (SESSIONS.isEmpty()) return;
        List<ServerPlayer> toEnd = null;

        for (RemoteSession s : SESSIONS.values()) {
            ServerPlayer p = server.getPlayerList().getPlayer(s.playerId);
            if (p == null || p.hasDisconnected() || p.serverLevel() != s.level) {
                releaseTicketsOnly(s.playerId);
                continue;
            }
            if (s.durationTicks > 0 && nowTick >= s.startTick + s.durationTicks + 2) {
                if (toEnd == null) toEnd = new ArrayList<>(2);
                toEnd.add(p);
                continue;
            }
            // Если это пролёт по сплайну — двигаем серверную позицию камеры синхронно с клиентом!
            if (s.waypoints.size() > 1 && s.durationTicks > 0) {
                float rawU = Mth.clamp((nowTick - s.startTick) / (float) s.durationTicks, 0f, 1f);
                float smooth = rawU * rawU * (3f - 2f * rawU);
                float u = Mth.lerp(0.35f, rawU, smooth);
                int n = s.waypoints.size();
                float scaled = u * (n - 1);
                int idx = Math.min(n - 2, (int) Math.floor(scaled));
                float segT = scaled - idx;
                CameraPathPacket.Waypoint p0 = s.waypoints.get(Math.max(0, idx - 1));
                CameraPathPacket.Waypoint p1 = s.waypoints.get(idx);
                CameraPathPacket.Waypoint p2 = s.waypoints.get(idx + 1);
                CameraPathPacket.Waypoint p3 = s.waypoints.get(Math.min(n - 1, idx + 2));
                s.curX = catmullRom(segT, p0.x(), p1.x(), p2.x(), p3.x());
                s.curY = catmullRom(segT, p0.y(), p1.y(), p2.y(), p3.y());
                s.curZ = catmullRom(segT, p0.z(), p1.z(), p2.z(), p3.z());
            }

            ChunkPos nextChunk = new ChunkPos(Mth.floor(s.curX) >> 4, Mth.floor(s.curZ) >> 4);
            int sinceShift = nowTick - s.chunkShiftTick;
            if (!nextChunk.equals(s.activeTicketChunk)) {
                if (s.activeTicketChunk != null) {
                    s.level.getChunkSource().removeRegionTicket(CCTV_TICKET, s.activeTicketChunk, s.ticketRadius, s.activeTicketChunk);
                }
                s.activeTicketChunk = nextChunk;
                s.chunkShiftTick = nowTick;
                s.level.getChunkSource().addRegionTicket(CCTV_TICKET, nextChunk, s.ticketRadius, nextChunk);
                try {
                    s.level.getChunkSource().chunkMap.move(p);
                } catch (Throwable ignored) {
                }
            } else if (sinceShift == 2 || sinceShift == 6 || sinceShift == 12 || sinceShift == 20 || (nowTick % 10) == 0) {
                // Досылаем подгрузившиеся с диска чанки и новых сущностей в зоне видимости CCTV-камеры
                try {
                    s.level.getChunkSource().chunkMap.move(p);
                } catch (Throwable ignored) {
                }
            }
        }

        if (toEnd != null) {
            for (ServerPlayer p : toEnd) {
                deactivate(p);
            }
        }
    }

    private static double catmullRom(float t, double p0, double p1, double p2, double p3) {
        double t2 = (double) t * t;
        double t3 = t2 * t;
        return 0.5 * ((2.0 * p1)
                + (-p0 + p2) * t
                + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
                + (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3);
    }

    // ==================== Хуки для Mixin (быстрый путь 0 аллокаций при пустом SESSIONS) ====================

    public static SectionPos effectiveSectionPos(ServerPlayer player) {
        if (!SESSIONS.isEmpty()) {
            RemoteSession s = SESSIONS.get(player.getUUID());
            if (s != null && s.level == player.serverLevel()) {
                return SectionPos.of(Mth.floor(s.curX) >> 4, Mth.floor(s.curY) >> 4, Mth.floor(s.curZ) >> 4);
            }
        }
        return SectionPos.of(player);
    }

    public static int effectiveBlockX(ServerPlayer player) {
        if (!SESSIONS.isEmpty()) {
            RemoteSession s = SESSIONS.get(player.getUUID());
            if (s != null && s.level == player.serverLevel()) {
                return Mth.floor(s.curX);
            }
        }
        return player.getBlockX();
    }

    public static int effectiveBlockZ(ServerPlayer player) {
        if (!SESSIONS.isEmpty()) {
            RemoteSession s = SESSIONS.get(player.getUUID());
            if (s != null && s.level == player.serverLevel()) {
                return Mth.floor(s.curZ);
            }
        }
        return player.getBlockZ();
    }

    public static Vec3 effectivePosition(ServerPlayer player) {
        if (!SESSIONS.isEmpty()) {
            RemoteSession s = SESSIONS.get(player.getUUID());
            if (s != null && s.level == player.serverLevel()) {
                return new Vec3(s.curX, s.curY, s.curZ);
            }
        }
        return player.position();
    }

    /**
     * Пересылает 3D-звуки и события уровня из {@link PlayerList#broadcast} всем игрокам,
     * чья удалённая CCTV-камера находится в радиусе слышимости (без дублирования, если игрок уже рядом телом).
     */
    public static void forwardBroadcast(PlayerList list, @Nullable Player except,
                                        double x, double y, double z, double radius,
                                        ResourceKey<Level> dim, Packet<?> packet) {
        if (SESSIONS.isEmpty() || list == null || packet == null) return;
        double r2 = radius * radius;
        for (RemoteSession s : SESSIONS.values()) {
            if (s.level.dimension() != dim) continue;
            ServerPlayer viewer = list.getPlayer(s.playerId);
            if (viewer == null || viewer == except || viewer.hasDisconnected() || viewer.connection == null) continue;
            if (viewer.level().dimension() != dim) continue;
            // Если тело игрока уже было в радиусе — ванильный PlayerList.broadcast уже отправил пакет
            double pdx = x - viewer.getX();
            double pdy = y - viewer.getY();
            double pdz = z - viewer.getZ();
            if (pdx * pdx + pdy * pdy + pdz * pdz < r2) continue;
            // Проверяем расстояние от CCTV-камеры до источника звука!
            double cdx = x - s.curX;
            double cdy = y - s.curY;
            double cdz = z - s.curZ;
            if (cdx * cdx + cdy * cdy + cdz * cdz < r2) {
                viewer.connection.send(packet);
            }
        }
    }
}
