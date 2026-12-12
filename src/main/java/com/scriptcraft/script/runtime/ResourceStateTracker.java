package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ResourceStatusPacket;
import com.scriptcraft.script.ScriptLoader;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный трекер состояния скачивания ресурсов ScriptCraft и перезагрузки ресурспаков Minecraft
 * по каждому игроку. Хранит живой прогресс для expression-ов и условий, а также запускает события:
 * {@code on resource download start/progress/finish} и {@code on resource reload start/progress/finish}.
 */
public final class ResourceStateTracker {
    public record Snapshot(
            boolean downloading,
            boolean reloading,
            boolean ready,
            double downloadPercent,
            int downloadedFiles,
            int totalFiles,
            long downloadedBytes,
            long totalBytes,
            String currentFile,
            double reloadPercent,
            String reloadSource
    ) {
        public static final Snapshot EMPTY = new Snapshot(
                false, false, false,
                0.0, 0, 0, 0L, 0L, "",
                0.0, ""
        );

        public int remainingFiles() {
            return Math.max(0, totalFiles - downloadedFiles);
        }

        public long remainingBytes() {
            return Math.max(0L, totalBytes - downloadedBytes);
        }

        public double downloadedMb() {
            return round2(downloadedBytes / (1024.0 * 1024.0));
        }

        public double totalMb() {
            return round2(totalBytes / (1024.0 * 1024.0));
        }

        public double remainingMb() {
            return round2(remainingBytes() / (1024.0 * 1024.0));
        }

        public String currentFileName() {
            if (currentFile == null || currentFile.isEmpty()) {
                return "";
            }
            String norm = currentFile.replace('\\', '/');
            int slash = norm.lastIndexOf('/');
            return slash >= 0 && slash + 1 < norm.length() ? norm.substring(slash + 1) : norm;
        }
    }

    private static final Map<UUID, Snapshot> STATES = new ConcurrentHashMap<>();

    private ResourceStateTracker() {
    }

    public static Snapshot get(UUID uuid) {
        if (uuid == null) {
            return Snapshot.EMPTY;
        }
        return STATES.getOrDefault(uuid, Snapshot.EMPTY);
    }

    public static void remove(UUID uuid) {
        if (uuid != null) {
            STATES.remove(uuid);
        }
    }

    public static void clear() {
        STATES.clear();
    }

    /**
     * Вызывается сервером сразу при получении ResourceRequestPacket, чтобы условие
     * {@code if player is downloading resources:} уже было true ещё до первого пакета телеметрии.
     */
    public static void onServerRequestStarted(ServerPlayer player, int fileCount, long totalBytes, String firstFile) {
        if (player == null || fileCount <= 0) {
            return;
        }
        Snapshot prev = get(player.getUUID());
        int totalF = prev.downloading() ? Math.max(prev.totalFiles(), fileCount) : fileCount;
        long totalB = prev.downloading() ? Math.max(prev.totalBytes(), totalBytes) : totalBytes;
        String file = (firstFile == null || firstFile.isBlank()) ? prev.currentFile() : firstFile;
        Snapshot next = new Snapshot(
                true,
                prev.reloading(),
                false,
                prev.downloading() ? prev.downloadPercent() : 0.0,
                prev.downloading() ? Math.min(prev.downloadedFiles(), totalF) : 0,
                totalF,
                prev.downloading() ? Math.min(prev.downloadedBytes(), totalB) : 0L,
                totalB,
                file,
                prev.reloadPercent(),
                prev.reloadSource()
        );
        STATES.put(player.getUUID(), next);
    }

    /** Обрабатывает пакет телеметрии клиента и запускает соответствующее событие скрипта. */
    public static void handleClientStatus(ServerPlayer player, ResourceStatusPacket pkt) {
        if (player == null || pkt == null) {
            return;
        }
        Snapshot prev = get(player.getUUID());
        double pct = clampPercent(pkt.percent());
        int totalF = Math.max(0, pkt.totalFiles());
        int doneF = totalF > 0 ? Math.max(0, Math.min(totalF, pkt.doneFiles())) : Math.max(0, pkt.doneFiles());
        long totalB = Math.max(0L, pkt.totalBytes());
        long doneB = totalB > 0L ? Math.max(0L, Math.min(totalB, pkt.doneBytes())) : Math.max(0L, pkt.doneBytes());
        String file = pkt.currentFile() == null ? "" : pkt.currentFile().strip();
        String src = normalizeSource(pkt.source());

        switch (pkt.action()) {
            case ResourceStatusPacket.DOWNLOAD_START -> {
                Snapshot next = new Snapshot(
                        true,
                        prev.reloading(),
                        false,
                        pct,
                        doneF,
                        totalF,
                        doneB,
                        totalB,
                        file,
                        prev.reloadPercent(),
                        prev.reloadSource()
                );
                STATES.put(player.getUUID(), next);
                ScriptLoader.fireEvent(ScriptEvent.RESOURCE_DOWNLOAD_START, player, placeholders(next, false));
            }
            case ResourceStatusPacket.DOWNLOAD_PROGRESS -> {
                Snapshot next = new Snapshot(
                        true,
                        prev.reloading(),
                        false,
                        pct,
                        doneF,
                        Math.max(totalF, doneF),
                        doneB,
                        Math.max(totalB, doneB),
                        file.isEmpty() ? prev.currentFile() : file,
                        prev.reloadPercent(),
                        prev.reloadSource()
                );
                STATES.put(player.getUUID(), next);
                ScriptLoader.fireEvent(ScriptEvent.RESOURCE_DOWNLOAD_PROGRESS, player, placeholders(next, false));
            }
            case ResourceStatusPacket.DOWNLOAD_FINISH -> {
                int finalTotalF = Math.max(totalF, Math.max(doneF, prev.totalFiles()));
                long finalTotalB = Math.max(totalB, Math.max(doneB, prev.totalBytes()));
                Snapshot next = new Snapshot(
                        false,
                        prev.reloading(),
                        !prev.reloading(),
                        100.0,
                        finalTotalF,
                        finalTotalF,
                        finalTotalB,
                        finalTotalB,
                        file.isEmpty() ? prev.currentFile() : file,
                        prev.reloadPercent(),
                        prev.reloadSource()
                );
                STATES.put(player.getUUID(), next);
                ScriptLoader.fireEvent(ScriptEvent.RESOURCE_DOWNLOAD_FINISH, player, placeholders(next, false));
            }
            case ResourceStatusPacket.CACHE_UP_TO_DATE -> {
                Snapshot next = new Snapshot(
                        false,
                        prev.reloading(),
                        !prev.reloading(),
                        100.0,
                        0,
                        0,
                        0L,
                        0L,
                        "",
                        prev.reloadPercent(),
                        prev.reloadSource()
                );
                STATES.put(player.getUUID(), next);
            }
            case ResourceStatusPacket.RELOAD_START -> {
                String effSrc = src.isEmpty() ? "vanilla" : src;
                Snapshot next = new Snapshot(
                        prev.downloading(),
                        true,
                        false,
                        prev.downloadPercent(),
                        prev.downloadedFiles(),
                        prev.totalFiles(),
                        prev.downloadedBytes(),
                        prev.totalBytes(),
                        prev.currentFile(),
                        pct,
                        effSrc
                );
                STATES.put(player.getUUID(), next);
                ScriptLoader.fireEvent(ScriptEvent.RESOURCE_RELOAD_START, player, placeholders(next, true));
            }
            case ResourceStatusPacket.RELOAD_PROGRESS -> {
                String effSrc = src.isEmpty() ? (prev.reloadSource().isEmpty() ? "vanilla" : prev.reloadSource()) : src;
                Snapshot next = new Snapshot(
                        prev.downloading(),
                        true,
                        false,
                        prev.downloadPercent(),
                        prev.downloadedFiles(),
                        prev.totalFiles(),
                        prev.downloadedBytes(),
                        prev.totalBytes(),
                        prev.currentFile(),
                        pct,
                        effSrc
                );
                STATES.put(player.getUUID(), next);
                ScriptLoader.fireEvent(ScriptEvent.RESOURCE_RELOAD_PROGRESS, player, placeholders(next, true));
            }
            case ResourceStatusPacket.RELOAD_FINISH -> {
                String effSrc = src.isEmpty() ? (prev.reloadSource().isEmpty() ? "vanilla" : prev.reloadSource()) : src;
                Snapshot next = new Snapshot(
                        prev.downloading(),
                        false,
                        !prev.downloading(),
                        prev.downloadPercent(),
                        prev.downloadedFiles(),
                        prev.totalFiles(),
                        prev.downloadedBytes(),
                        prev.totalBytes(),
                        prev.currentFile(),
                        100.0,
                        effSrc
                );
                STATES.put(player.getUUID(), next);
                ScriptLoader.fireEvent(ScriptEvent.RESOURCE_RELOAD_FINISH, player, placeholders(next, true));
            }
            default -> {
            }
        }
    }

    private static Map<String, String> placeholders(Snapshot s, boolean reloadEvent) {
        Map<String, String> m = new LinkedHashMap<>();
        String mainPct = Expression.toText(reloadEvent ? s.reloadPercent() : s.downloadPercent());
        m.put("percent", mainPct);
        m.put("progress", mainPct);
        m.put("download_percent", Expression.toText(s.downloadPercent()));
        m.put("downloaded", Integer.toString(s.downloadedFiles()));
        m.put("downloaded_files", Integer.toString(s.downloadedFiles()));
        m.put("remaining", Integer.toString(s.remainingFiles()));
        m.put("remaining_files", Integer.toString(s.remainingFiles()));
        m.put("total", Integer.toString(s.totalFiles()));
        m.put("total_files", Integer.toString(s.totalFiles()));
        m.put("downloaded_bytes", Long.toString(s.downloadedBytes()));
        m.put("total_bytes", Long.toString(s.totalBytes()));
        m.put("remaining_bytes", Long.toString(s.remainingBytes()));
        m.put("downloaded_mb", Expression.toText(s.downloadedMb()));
        m.put("total_mb", Expression.toText(s.totalMb()));
        m.put("remaining_mb", Expression.toText(s.remainingMb()));
        m.put("file", s.currentFile());
        m.put("current_file", s.currentFile());
        m.put("file_name", s.currentFileName());
        m.put("reload_percent", Expression.toText(s.reloadPercent()));
        m.put("reload_source", s.reloadSource());
        m.put("source", s.reloadSource());
        return m;
    }

    private static double clampPercent(float raw) {
        if (!Float.isFinite(raw)) {
            return 0.0;
        }
        double clamped = Math.max(0.0, Math.min(100.0, raw));
        return Math.round(clamped * 10.0) / 10.0;
    }

    private static String normalizeSource(String src) {
        if (src == null) return "";
        String low = src.strip().toLowerCase(java.util.Locale.ROOT);
        if (low.equals("scriptcraft") || low.equals("vanilla")) {
            return low;
        }
        return low.length() <= 32 ? low : low.substring(0, 32);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
