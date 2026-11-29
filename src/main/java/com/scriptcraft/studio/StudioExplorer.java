package com.scriptcraft.studio;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.scriptcraft.ModPaths;
import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.lang.Feedback;
import com.scriptcraft.network.LogPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.ScriptListPacket;
import com.scriptcraft.network.StudioExplorerPacket;
import com.scriptcraft.resources.ResourceSync;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.ScriptPaths;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Серверный проводник 2.0 по всей папке scriptcraft/:
 * — Полное дерево проекта (TreeSnapshot), навигация, создание папок/файлов, перемещение, копирование;
 * — Персистентные блокировки файлов и папок (.studio_locks.json) с проверкой владельца и права scriptcraft.admin_unlock;
 * — Корзина Studio (.trash/) с восстановлением удалённых файлов и папок в 1 клик;
 * — Живое присутствие разработчиков и предпросмотр действий в реальном времени.
 */
public final class StudioExplorer {
    public static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_TREE_ITEMS = 3200;
    private static final int MAX_TRASH_ITEMS = 150;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final AtomicInteger TRASH_SEQ = new AtomicInteger(1);

    /** Какую папку сейчас просматривает каждый редактор (для авто-рассылки обновлений). */
    private static final Map<UUID, String> WATCHING_DIR = new ConcurrentHashMap<>();
    /** Живое присутствие и текущее действие каждого открывшего Studio разработчика. */
    private static final Map<UUID, StudioExplorerPacket.PeerPresence> PEER_PRESENCE = new ConcurrentHashMap<>();
    /** Буферы чанковой загрузки файлов C2S (ключ: uuid:relPath). */
    private static final Map<String, ByteArrayOutputStream> UPLOAD_CHUNKS = new ConcurrentHashMap<>();
    /** Персистентные блокировки файлов и папок (ключ: нормализованный путь относительно scriptcraft/). */
    private static final Map<String, StudioExplorerPacket.LockInfo> LOCKS = new LinkedHashMap<>();
    private static boolean locksLoaded = false;
    /** Элементы корзины .trash/ (ключ: trashId). */
    private static final Map<String, StudioExplorerPacket.TrashItem> TRASH = new LinkedHashMap<>();
    private static boolean trashLoaded = false;
    /** Анти-спам уведомлений об отказе редактирования заблокированного файла в Live Edit. */
    private static final Map<UUID, Long> LAST_LOCK_WARN_MS = new ConcurrentHashMap<>();
    /** Изменялись ли файлы в resources/ через студию с момента последней перезагрузки ресурсов. */
    private static volatile boolean resourcesDirty = false;

    private StudioExplorer() {
    }

    public static void onQuit(ServerPlayer player) {
        if (player != null) {
            WATCHING_DIR.remove(player.getUUID());
            LAST_LOCK_WARN_MS.remove(player.getUUID());
            boolean hadPresence = PEER_PRESENCE.remove(player.getUUID()) != null;
            String prefix = player.getUUID() + ":";
            UPLOAD_CHUNKS.keySet().removeIf(k -> k.startsWith(prefix));
            if (hadPresence && player.getServer() != null) {
                broadcastPresence(player.getServer());
            }
        }
    }

    public static void clear() {
        WATCHING_DIR.clear();
        PEER_PRESENCE.clear();
        UPLOAD_CHUNKS.clear();
        LAST_LOCK_WARN_MS.clear();
        synchronized (LOCKS) {
            LOCKS.clear();
            locksLoaded = false;
        }
        synchronized (TRASH) {
            TRASH.clear();
            trashLoaded = false;
        }
        resourcesDirty = false;
    }

    public static boolean isInternalMeta(String rel) {
        String n = normalizeRel(rel);
        if (n.isEmpty()) return false;
        return n.equals(".studio_locks.json")
                || n.equals(".trash") || n.startsWith(".trash/")
                || n.equals("cache") || n.startsWith("cache/");
    }

    // =========================================================================
    //  БЛОКИРОВКА ФАЙЛОВ И ПАПОК (.studio_locks.json)
    // =========================================================================

    private static Path locksFile() {
        return ModPaths.root().toAbsolutePath().normalize().resolve(".studio_locks.json");
    }

    private static void ensureLocksLoaded() {
        synchronized (LOCKS) {
            if (locksLoaded) return;
            locksLoaded = true;
            LOCKS.clear();
            Path file = locksFile();
            if (!Files.isRegularFile(file)) return;
            try {
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement el = JsonParser.parseString(raw);
                if (!el.isJsonArray()) return;
                for (JsonElement item : el.getAsJsonArray()) {
                    if (!item.isJsonObject()) continue;
                    JsonObject obj = item.getAsJsonObject();
                    String path = normalizeRel(obj.has("path") ? obj.get("path").getAsString() : "");
                    if (path.isEmpty() || !obj.has("ownerId")) continue;
                    UUID ownerId = UUID.fromString(obj.get("ownerId").getAsString());
                    String ownerName = obj.has("ownerName") ? obj.get("ownerName").getAsString() : "Developer";
                    long at = obj.has("lockedAt") ? obj.get("lockedAt").getAsLong() : 0L;
                    LOCKS.put(path, new StudioExplorerPacket.LockInfo(path, ownerId, ownerName, at));
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void saveLocks() {
        synchronized (LOCKS) {
            Path file = locksFile();
            try {
                if (LOCKS.isEmpty()) {
                    Files.deleteIfExists(file);
                    return;
                }
                JsonArray arr = new JsonArray();
                for (StudioExplorerPacket.LockInfo lk : LOCKS.values()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("path", lk.path());
                    o.addProperty("ownerId", lk.ownerId().toString());
                    o.addProperty("ownerName", lk.ownerName());
                    o.addProperty("lockedAt", lk.lockedAt());
                    arr.add(o);
                }
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(arr), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Ищет чужую блокировку, защищающую {@code rawPath} (сам путь, любая родительская папка,
     * а при {@code checkDescendants == true} — и любой вложенный файл/подпапка).
     */
    public static StudioExplorerPacket.LockInfo findBlockingLock(String rawPath, UUID actorId, boolean checkDescendants) {
        ensureLocksLoaded();
        String norm = normalizeRel(rawPath);
        synchronized (LOCKS) {
            if (LOCKS.isEmpty()) return null;
            String cur = norm;
            while (!cur.isEmpty()) {
                StudioExplorerPacket.LockInfo lk = LOCKS.get(cur);
                if (lk != null && (actorId == null || !lk.ownerId().equals(actorId))) {
                    return lk;
                }
                int sl = cur.lastIndexOf('/');
                cur = sl < 0 ? "" : cur.substring(0, sl);
            }
            if (checkDescendants) {
                String prefix = norm.isEmpty() ? "" : norm + "/";
                for (StudioExplorerPacket.LockInfo lk : LOCKS.values()) {
                    if ((prefix.isEmpty() || lk.path().startsWith(prefix))
                            && (actorId == null || !lk.ownerId().equals(actorId))) {
                        return lk;
                    }
                }
            }
        }
        return null;
    }

    /** Проверяет, разрешено ли игроку менять {@code relPath}; при отказе отправляет уведомление (с защитой от спама). */
    public static boolean checkWriteAllowed(ServerPlayer player, String relPath, boolean checkDescendants) {
        if (player == null) return false;
        StudioExplorerPacket.LockInfo blk = findBlockingLock(relPath, player.getUUID(), checkDescendants);
        if (blk == null) {
            return true;
        }
        long now = System.currentTimeMillis();
        Long prev = LAST_LOCK_WARN_MS.get(player.getUUID());
        if (prev == null || (now - prev) > 1200L) {
            LAST_LOCK_WARN_MS.put(player.getUUID(), now);
            Feedback.toPlayer(player, "studio.lock.denied", blk.ownerName());
        }
        return false;
    }

    private static void remapLocksOnRename(String oldPath, String newPath) {
        ensureLocksLoaded();
        String oldNorm = normalizeRel(oldPath);
        String newNorm = normalizeRel(newPath);
        if (oldNorm.isEmpty()) return;
        synchronized (LOCKS) {
            List<StudioExplorerPacket.LockInfo> snapshot = new ArrayList<>(LOCKS.values());
            boolean changed = false;
            for (StudioExplorerPacket.LockInfo lk : snapshot) {
                if (lk.path().equals(oldNorm) || lk.path().startsWith(oldNorm + "/")) {
                    LOCKS.remove(lk.path());
                    changed = true;
                    if (!newNorm.isEmpty()) {
                        String tail = lk.path().substring(oldNorm.length());
                        String mapped = newNorm + tail;
                        LOCKS.put(mapped, new StudioExplorerPacket.LockInfo(mapped, lk.ownerId(), lk.ownerName(), lk.lockedAt()));
                    }
                }
            }
            if (changed) {
                saveLocks();
            }
        }
    }

    private static void handleLockToggle(MinecraftServer server, ServerPlayer player, String rawPath) {
        ensureLocksLoaded();
        String norm = normalizeRel(rawPath);
        if (norm.isEmpty() || isInternalMeta(norm)) {
            Feedback.toPlayer(player, "studio.bad_name", rawPath);
            return;
        }
        Path target = resolveSafe(norm);
        if (target == null) {
            Feedback.toPlayer(player, "studio.bad_name", norm);
            return;
        }
        synchronized (LOCKS) {
            StudioExplorerPacket.LockInfo direct = LOCKS.get(norm);
            if (direct != null) {
                boolean isOwner = direct.ownerId().equals(player.getUUID());
                boolean isAdmin = StudioAccess.hasAdminUnlock(player);
                if (!isOwner && !isAdmin) {
                    Feedback.toPlayer(player, "studio.lock.unlock_denied", direct.ownerName());
                    return;
                }
                LOCKS.remove(norm);
                saveLocks();
                Feedback.toPlayer(player, "studio.lock.unlocked_ok", norm);
                broadcastDirs(server);
                return;
            }
            // Если сам путь не имеет прямого замка, но заблокирована его родительская папка чужим разработчиком:
            StudioExplorerPacket.LockInfo parentLock = findBlockingLock(norm, player.getUUID(), false);
            if (parentLock != null) {
                if (StudioAccess.hasAdminUnlock(player)) {
                    // Админ с правом scriptcraft.admin_unlock снимает родительский замок при клике разблокировки
                    LOCKS.remove(parentLock.path());
                    saveLocks();
                    Feedback.toPlayer(player, "studio.lock.unlocked_ok", parentLock.path());
                    broadcastDirs(server);
                } else {
                    Feedback.toPlayer(player, "studio.lock.unlock_denied", parentLock.ownerName());
                }
                return;
            }
            StudioExplorerPacket.LockInfo childLock = findBlockingLock(norm, player.getUUID(), true);
            if (childLock != null) {
                Feedback.toPlayer(player, "studio.lock.denied", childLock.ownerName());
                return;
            }
            if (!Files.exists(target)) {
                Feedback.toPlayer(player, "studio.bad_name", norm);
                return;
            }
            LOCKS.put(norm, new StudioExplorerPacket.LockInfo(
                    norm, player.getUUID(), player.getGameProfile().getName(), System.currentTimeMillis()));
            saveLocks();
        }
        Feedback.toPlayer(player, "studio.lock.locked_ok", norm);
        broadcastDirs(server);
    }

    // =========================================================================
    //  КОРЗИНА STUDIO (.trash/ + .trash/index.json)
    // =========================================================================

    private static Path trashDir() {
        return ModPaths.root().toAbsolutePath().normalize().resolve(".trash");
    }

    private static Path trashIndexFile() {
        return trashDir().resolve("index.json");
    }

    private static void ensureTrashLoaded() {
        synchronized (TRASH) {
            if (trashLoaded) return;
            trashLoaded = true;
            TRASH.clear();
            Path idx = trashIndexFile();
            if (!Files.isRegularFile(idx)) return;
            try {
                String raw = Files.readString(idx, StandardCharsets.UTF_8);
                JsonElement el = JsonParser.parseString(raw);
                if (!el.isJsonArray()) return;
                for (JsonElement item : el.getAsJsonArray()) {
                    if (!item.isJsonObject()) continue;
                    JsonObject o = item.getAsJsonObject();
                    String id = o.has("id") ? o.get("id").getAsString() : "";
                    String orig = normalizeRel(o.has("origPath") ? o.get("origPath").getAsString() : "");
                    if (id.isEmpty() || orig.isEmpty()) continue;
                    if (!Files.exists(trashDir().resolve(id))) continue;
                    boolean dir = o.has("dir") && o.get("dir").getAsBoolean();
                    long at = o.has("deletedAt") ? o.get("deletedAt").getAsLong() : 0L;
                    String by = o.has("deletedBy") ? o.get("deletedBy").getAsString() : "";
                    long sz = o.has("size") ? o.get("size").getAsLong() : 0L;
                    TRASH.put(id, new StudioExplorerPacket.TrashItem(id, orig, dir, at, by, sz));
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void saveTrashIndex() {
        synchronized (TRASH) {
            try {
                Path dir = trashDir();
                if (TRASH.isEmpty()) {
                    Files.deleteIfExists(trashIndexFile());
                    return;
                }
                Files.createDirectories(dir);
                JsonArray arr = new JsonArray();
                for (StudioExplorerPacket.TrashItem tr : TRASH.values()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", tr.id());
                    o.addProperty("origPath", tr.origPath());
                    o.addProperty("dir", tr.dir());
                    o.addProperty("deletedAt", tr.deletedAt());
                    o.addProperty("deletedBy", tr.deletedBy());
                    o.addProperty("size", tr.size());
                    arr.add(o);
                }
                Files.writeString(trashIndexFile(), GSON.toJson(arr), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
            }
        }
    }

    /** Перемещает удаляемый файл или папку в .trash/ вместо безвозвратного стирания. */
    public static boolean moveToTrash(MinecraftServer server, ServerPlayer player, String rawRel) throws IOException {
        ensureTrashLoaded();
        String norm = normalizeRel(rawRel);
        if (norm.isEmpty() || isInternalMeta(norm)) return false;
        Path target = resolveSafe(norm);
        Path root = ModPaths.root().toAbsolutePath().normalize();
        if (target == null || target.equals(root) || !Files.exists(target)) return false;

        boolean isDir = Files.isDirectory(target);
        long totalSize = computeSizeRecursively(target);
        String base = target.getFileName().toString().replaceAll("[^A-Za-z0-9._-]", "_");
        String id = System.currentTimeMillis() + "_" + TRASH_SEQ.getAndIncrement() + "_" + base;
        Path tDir = trashDir();
        Files.createDirectories(tDir);
        Path stored = tDir.resolve(id).normalize();
        if (!stored.startsWith(tDir)) return false;

        Files.move(target, stored, StandardCopyOption.REPLACE_EXISTING);
        remapLocksOnRename(norm, "");

        synchronized (TRASH) {
            TRASH.put(id, new StudioExplorerPacket.TrashItem(
                    id, norm, isDir, System.currentTimeMillis(),
                    player != null ? player.getGameProfile().getName() : "Server", totalSize));
            while (TRASH.size() > MAX_TRASH_ITEMS) {
                String oldestKey = TRASH.keySet().iterator().next();
                TRASH.remove(oldestKey);
                try {
                    deleteRecursively(tDir.resolve(oldestKey));
                } catch (IOException ignored) {
                }
            }
            saveTrashIndex();
        }
        return true;
    }

    private static void handleTrashRestore(MinecraftServer server, ServerPlayer player, String trashId) {
        ensureTrashLoaded();
        StudioExplorerPacket.TrashItem item;
        synchronized (TRASH) {
            item = TRASH.get(trashId);
        }
        if (item == null) return;
        if (!checkWriteAllowed(player, item.origPath(), false)) {
            return;
        }
        Path stored = trashDir().resolve(item.id()).normalize();
        if (!stored.startsWith(trashDir()) || !Files.exists(stored)) {
            synchronized (TRASH) {
                TRASH.remove(trashId);
                saveTrashIndex();
            }
            broadcastDirs(server);
            return;
        }
        Path root = ModPaths.root().toAbsolutePath().normalize();
        Path desired = resolveSafe(item.origPath());
        if (desired == null) return;
        try {
            Path parent = desired.getParent() != null ? desired.getParent() : root;
            Files.createDirectories(parent);
            Path finalDst = Files.exists(desired)
                    ? uniqueTarget(parent, desired.getFileName().toString(), false)
                    : desired;
            Files.move(stored, finalDst);
            String finalRel = root.relativize(finalDst).toString().replace('\\', '/');
            synchronized (TRASH) {
                TRASH.remove(trashId);
                saveTrashIndex();
            }
            if (finalRel.startsWith("scripts/")) {
                ScriptLoader.reloadAll(player.createCommandSourceStack());
                broadcastScriptsAndLog(server);
            } else if (finalRel.startsWith("resources/")) {
                markResourcesDirty(server);
            }
            Feedback.toPlayer(player, "studio.trash.restored", finalRel);
            broadcastDirs(server);
        } catch (IOException e) {
            Feedback.toPlayer(player, "studio.save_failed", safeMsg(e));
        }
    }

    private static void handleTrashDelete(MinecraftServer server, ServerPlayer player, String trashId) {
        ensureTrashLoaded();
        Path tDir = trashDir();
        synchronized (TRASH) {
            if ("$all".equals(trashId)) {
                for (String id : new ArrayList<>(TRASH.keySet())) {
                    Path p = tDir.resolve(id).normalize();
                    if (p.startsWith(tDir)) {
                        try {
                            deleteRecursively(p);
                        } catch (IOException ignored) {
                        }
                    }
                }
                TRASH.clear();
                saveTrashIndex();
            } else {
                StudioExplorerPacket.TrashItem removed = TRASH.remove(trashId);
                if (removed != null) {
                    Path p = tDir.resolve(removed.id()).normalize();
                    if (p.startsWith(tDir)) {
                        try {
                            deleteRecursively(p);
                        } catch (IOException ignored) {
                        }
                    }
                    saveTrashIndex();
                }
            }
        }
        broadcastDirs(server);
    }

    // =========================================================================
    //  ПРИСУТСТВИЕ И РЕСУРСЫ
    // =========================================================================

    public static void updatePresence(ServerPlayer player, StudioExplorerPacket.PresenceUpdate pkt) {
        if (player == null) return;
        MinecraftServer server = player.getServer();
        if (!pkt.active()) {
            if (PEER_PRESENCE.remove(player.getUUID()) != null && server != null) {
                broadcastPresence(server);
            }
            return;
        }
        String normDir = normalizeRel(pkt.currentDir());
        WATCHING_DIR.put(player.getUUID(), normDir);
        StudioExplorerPacket.PeerPresence next = new StudioExplorerPacket.PeerPresence(
                player.getUUID(),
                player.getGameProfile().getName(),
                pkt.color(),
                normDir,
                normalizeRel(pkt.activeFile()),
                pkt.selectedCsv() == null ? "" : pkt.selectedCsv(),
                pkt.intentKind() == null ? "" : pkt.intentKind(),
                pkt.intentSource() == null ? "" : pkt.intentSource(),
                pkt.intentTarget() == null ? "" : pkt.intentTarget()
        );
        StudioExplorerPacket.PeerPresence prev = PEER_PRESENCE.put(player.getUUID(), next);
        if (!next.equals(prev) && server != null) {
            broadcastPresence(server);
        }
    }

    public static void broadcastPresence(MinecraftServer server) {
        if (server == null) return;
        StudioExplorerPacket.PresenceList msg = new StudioExplorerPacket.PresenceList(List.copyOf(PEER_PRESENCE.values()));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (StudioAccess.may(p)) {
                ModNetwork.sendTo(p, msg);
            }
        }
    }

    public static void markResourcesDirty(MinecraftServer server) {
        resourcesDirty = true;
        broadcastResourcesDirty(server);
    }

    public static void clearResourcesDirty(MinecraftServer server) {
        resourcesDirty = false;
        broadcastResourcesDirty(server);
    }

    private static void broadcastResourcesDirty(MinecraftServer server) {
        if (server == null) return;
        StudioExplorerPacket.FileView notice = new StudioExplorerPacket.FileView(
                resourcesDirty ? "1" : "0", false, new byte[0], "$res_dirty");
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (StudioAccess.may(p)) {
                ModNetwork.sendTo(p, notice);
            }
        }
    }

    public static String normalizeRel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String s = raw.replace('\\', '/').trim();
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public static Path resolveSafe(String rel) {
        Path root = ModPaths.root().toAbsolutePath().normalize();
        String norm = normalizeRel(rel);
        Path target = norm.isEmpty() ? root : root.resolve(norm).normalize();
        if (!target.startsWith(root)) {
            return null;
        }
        return target;
    }

    public static boolean isImageName(String path) {
        String low = path.toLowerCase(Locale.ROOT);
        return low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg");
    }

    public static boolean isAudioName(String path) {
        return path.toLowerCase(Locale.ROOT).endsWith(".ogg");
    }

    // =========================================================================
    //  ОБРАБОТКА ДЕЙСТВИЙ ПРОВОДНИКА
    // =========================================================================

    public static void handle(ServerPlayer player, StudioExplorerPacket.Action action) {
        MinecraftServer server = player.getServer();
        String path = normalizeRel(action.path());
        switch (action.kind()) {
            case LIST -> {
                if ("$animations".equals(action.path())) {
                    sendAnimationsList(player);
                    return;
                }
                WATCHING_DIR.put(player.getUUID(), path);
                sendDir(player, path);
            }
            case TREE_SYNC -> sendTreeSnapshot(player);
            case LOCK_TOGGLE -> handleLockToggle(server, player, path);
            case TRASH_RESTORE -> handleTrashRestore(server, player, action.path() == null ? "" : action.path().trim());
            case TRASH_DELETE -> handleTrashDelete(server, player, action.path() == null ? "" : action.path().trim());
            case MKDIR -> {
                Path target = resolveSafe(path);
                if (target == null || path.isEmpty() || isInternalMeta(path)) {
                    Feedback.toPlayer(player, "studio.bad_name", path);
                    return;
                }
                if (!checkWriteAllowed(player, path, false)) {
                    return;
                }
                try {
                    Files.createDirectories(target);
                    broadcastDirs(server);
                } catch (IOException e) {
                    Feedback.toPlayer(player, "studio.save_failed", safeMsg(e));
                }
            }
            case DELETE -> {
                Path target = resolveSafe(path);
                if (target == null || path.isEmpty() || isInternalMeta(path)
                        || target.equals(ModPaths.root().toAbsolutePath().normalize())) {
                    Feedback.toPlayer(player, "studio.bad_name", path);
                    return;
                }
                if (!checkWriteAllowed(player, path, true)) {
                    return;
                }
                try {
                    boolean underScripts = path.startsWith("scripts/");
                    String scriptRel = underScripts ? path.substring("scripts/".length()) : null;
                    moveToTrash(server, player, path);
                    if (scriptRel != null) {
                        StudioRooms.forget(server, scriptRel, player.getUUID());
                        ScriptLoader.reloadAll(player.createCommandSourceStack());
                        broadcastScriptsAndLog(server);
                    } else if (path.startsWith("resources/")) {
                        if ("$anim_del".equals(action.extra()) && server != null) {
                            ResourceSync.reloadAndPush(server);
                            clearResourcesDirty(server);
                            sendAnimationsList(player);
                        } else {
                            markResourcesDirty(server);
                        }
                    }
                    Feedback.toPlayer(player, "studio.trash.moved", path);
                    broadcastRename(server, path, "");
                    broadcastDirs(server);
                } catch (IOException e) {
                    Feedback.toPlayer(player, "studio.delete_failed", safeMsg(e));
                }
            }
            case RENAME -> {
                String dst = normalizeRel(action.extra());
                Path srcPath = resolveSafe(path);
                Path dstPath = resolveSafe(dst);
                if (srcPath == null || dstPath == null || path.isEmpty() || dst.isEmpty()
                        || isInternalMeta(path) || isInternalMeta(dst) || !Files.exists(srcPath)
                        || (Files.isDirectory(srcPath) && dstPath.startsWith(srcPath))) {
                    Feedback.toPlayer(player, "studio.bad_name", dst);
                    return;
                }
                if (!checkWriteAllowed(player, path, true) || !checkWriteAllowed(player, dst, false)) {
                    return;
                }
                try {
                    if (dstPath.getParent() != null) {
                        Files.createDirectories(dstPath.getParent());
                    }
                    Files.move(srcPath, dstPath);
                    remapLocksOnRename(path, dst);
                    onPathRenamed(server, player, path, dst);
                } catch (IOException e) {
                    Feedback.toPlayer(player, "studio.save_failed", safeMsg(e));
                }
            }
            case MOVE_BATCH -> handleBatchMoveOrCopy(server, player, action.path(), action.extra(), true);
            case COPY_BATCH -> handleBatchMoveOrCopy(server, player, action.path(), action.extra(), false);
            case DELETE_BATCH -> handleBatchDelete(server, player, action.path());
            case TOGGLE_SCRIPT -> {
                if (!path.startsWith("scripts/") || !path.endsWith(".sc")) {
                    return;
                }
                if (!checkWriteAllowed(player, path, false)) {
                    return;
                }
                Path srcPath = resolveSafe(path);
                if (srcPath == null || !Files.isRegularFile(srcPath)) {
                    return;
                }
                int slash = path.lastIndexOf('/');
                String dir = path.substring(0, slash + 1);
                String file = path.substring(slash + 1);
                String nextFile = file.startsWith("-") ? file.substring(1) : "-" + file;
                String dst = dir + nextFile;
                Path dstPath = resolveSafe(dst);
                if (dstPath == null || Files.exists(dstPath)) {
                    Feedback.toPlayer(player, "studio.bad_name", dst);
                    return;
                }
                try {
                    Files.move(srcPath, dstPath);
                    remapLocksOnRename(path, dst);
                    onPathRenamed(server, player, path, dst);
                } catch (IOException e) {
                    Feedback.toPlayer(player, "studio.save_failed", safeMsg(e));
                }
            }
            case READ_FILE -> {
                Path target = resolveSafe(path);
                if (target == null || isInternalMeta(path) || !Files.isRegularFile(target)) {
                    Feedback.toPlayer(player, "studio.read_failed", path);
                    ModNetwork.sendTo(player, new StudioExplorerPacket.FileView(path, false, new byte[0], "$read_error"));
                    return;
                }
                try {
                    long size = Files.size(target);
                    if (size > MAX_FILE_BYTES) {
                        Feedback.toPlayer(player, "studio.too_large", path, MAX_FILE_BYTES / (1024 * 1024));
                        ModNetwork.sendTo(player, new StudioExplorerPacket.FileView(path, false, new byte[0], "$read_error"));
                        return;
                    }
                    byte[] bytes = Files.readAllBytes(target);
                    boolean bin = isImageName(path) || isAudioName(path);
                    String tag = "$anim_open".equals(action.extra()) ? "$anim_open"
                            : ("$inline_audio".equals(action.extra()) ? "$inline_audio" : "");
                    StudioExplorerPacket.sendFileViewToClient(player, path, bin, bytes, tag);
                } catch (Throwable e) {
                    Feedback.toPlayer(player, "studio.read_failed", path);
                    ModNetwork.sendTo(player, new StudioExplorerPacket.FileView(path, false, new byte[0], "$read_error"));
                }
            }
            case WRITE_FILE_PART -> {
                Path target = resolveSafe(path);
                String upKey = player.getUUID() + ":" + path;
                if (target == null || path.isEmpty() || isInternalMeta(path)) {
                    UPLOAD_CHUNKS.remove(upKey);
                    return;
                }
                if (!checkWriteAllowed(player, path, false)) {
                    UPLOAD_CHUNKS.remove(upKey);
                    return;
                }
                if ("$reset".equals(action.extra())) {
                    UPLOAD_CHUNKS.put(upKey, new ByteArrayOutputStream(Math.max(4096, action.data().length * 2)));
                }
                ByteArrayOutputStream baos = UPLOAD_CHUNKS.computeIfAbsent(upKey,
                        k -> new ByteArrayOutputStream(Math.max(4096, action.data().length * 2)));
                if (baos.size() + action.data().length > MAX_FILE_BYTES) {
                    UPLOAD_CHUNKS.remove(upKey);
                    Feedback.toPlayer(player, "studio.too_large", path, MAX_FILE_BYTES / (1024 * 1024));
                    return;
                }
                baos.write(action.data(), 0, action.data().length);
            }
            case WRITE_FILE -> {
                String upKey = player.getUUID() + ":" + path;
                ByteArrayOutputStream prefix = UPLOAD_CHUNKS.remove(upKey);
                if (!checkWriteAllowed(player, path, false)) {
                    return;
                }
                byte[] fullBytes;
                if (prefix != null && prefix.size() > 0) {
                    if (prefix.size() + action.data().length > MAX_FILE_BYTES) {
                        Feedback.toPlayer(player, "studio.too_large", path, MAX_FILE_BYTES / (1024 * 1024));
                        return;
                    }
                    prefix.write(action.data(), 0, action.data().length);
                    fullBytes = prefix.toByteArray();
                } else {
                    fullBytes = action.data();
                }
                Path target = resolveSafe(path);
                if (target == null || path.isEmpty() || isInternalMeta(path)) {
                    Feedback.toPlayer(player, "studio.bad_name", path);
                    return;
                }
                if (fullBytes.length > MAX_FILE_BYTES) {
                    Feedback.toPlayer(player, "studio.too_large", path, MAX_FILE_BYTES / (1024 * 1024));
                    return;
                }
                try {
                    if (target.getParent() != null) {
                        Files.createDirectories(target.getParent());
                    }
                    Files.write(target, fullBytes);
                    if (path.equals("config.toml")) {
                        ScriptCraftConfig.reloadFromDisk();
                        StudioRooms.onConfigChange(server);
                    } else if (path.startsWith("scripts/") && path.endsWith(".sc")) {
                        String scriptName = path.substring("scripts/".length());
                        if (!ScriptPaths.isDisabled(scriptName)) {
                            ScriptLoader.reloadOne(player.createCommandSourceStack(), scriptName);
                        }
                        broadcastScriptsAndLog(server);
                    } else if (path.startsWith("resources/") && server != null) {
                        if ("$anim_save".equals(action.extra())) {
                            ResourceSync.reloadAndPush(server);
                            clearResourcesDirty(server);
                            sendAnimationsList(player);
                        } else {
                            markResourcesDirty(server);
                        }
                    }
                    broadcastDirs(server);
                } catch (IOException e) {
                    Feedback.toPlayer(player, "studio.save_failed", safeMsg(e));
                }
            }
        }
    }

    private static void onPathRenamed(MinecraftServer server, ServerPlayer player, String oldPath, String newPath) {
        boolean oldInScripts = oldPath.startsWith("scripts/");
        boolean newInScripts = newPath.startsWith("scripts/");
        if (oldInScripts && newInScripts) {
            String oldSc = oldPath.substring("scripts/".length());
            String newSc = newPath.substring("scripts/".length());
            StudioRooms.renameRoom(oldSc, newSc);
            ScriptLoader.reloadAll(player.createCommandSourceStack());
            broadcastScriptsAndLog(server);
        } else if (oldInScripts || newInScripts) {
            if (oldInScripts) {
                StudioRooms.forget(server, oldPath.substring("scripts/".length()), player.getUUID());
            }
            ScriptLoader.reloadAll(player.createCommandSourceStack());
            broadcastScriptsAndLog(server);
        }
        if (oldPath.startsWith("resources/") || newPath.startsWith("resources/")) {
            markResourcesDirty(server);
        }
        broadcastRename(server, oldPath, newPath);
        broadcastDirs(server);
    }

    private static void handleBatchMoveOrCopy(MinecraftServer server, ServerPlayer player, String rawList, String rawDstDir, boolean move) {
        if (rawList == null || rawList.isBlank()) return;
        String dstDir = normalizeRel(rawDstDir);
        if (isInternalMeta(dstDir)) {
            Feedback.toPlayer(player, "studio.bad_name", dstDir);
            return;
        }
        if (!checkWriteAllowed(player, dstDir, false)) {
            return;
        }
        Path dstDirPath = resolveSafe(dstDir);
        if (dstDirPath == null) {
            Feedback.toPlayer(player, "studio.bad_name", dstDir);
            return;
        }
        Path root = ModPaths.root().toAbsolutePath().normalize();
        boolean scriptsTouched = false;
        boolean resourcesTouched = false;
        boolean anyChanged = false;
        try {
            Files.createDirectories(dstDirPath);
            for (String item : rawList.split("\n")) {
                String srcRel = normalizeRel(item);
                if (srcRel.isEmpty() || isInternalMeta(srcRel)) continue;
                if (move && !checkWriteAllowed(player, srcRel, true)) {
                    continue;
                }
                Path srcPath = resolveSafe(srcRel);
                if (srcPath == null || srcPath.equals(root) || !Files.exists(srcPath)) continue;
                String baseName = srcPath.getFileName().toString();
                String candidateRel = dstDir.isEmpty() ? baseName : dstDir + "/" + baseName;
                if (move && candidateRel.equals(srcRel)) {
                    continue;
                }
                if (Files.isDirectory(srcPath) && dstDirPath.startsWith(srcPath)) {
                    Feedback.toPlayer(player, "studio.bad_name", candidateRel);
                    continue;
                }
                Path finalDst = uniqueTarget(dstDirPath, baseName, !move && candidateRel.equals(srcRel));
                String finalRel = root.relativize(finalDst).toString().replace('\\', '/');
                if (move) {
                    Files.move(srcPath, finalDst);
                    remapLocksOnRename(srcRel, finalRel);
                    if (srcRel.startsWith("scripts/") && finalRel.startsWith("scripts/")) {
                        StudioRooms.renameRoom(srcRel.substring("scripts/".length()), finalRel.substring("scripts/".length()));
                    } else if (srcRel.startsWith("scripts/")) {
                        StudioRooms.forget(server, srcRel.substring("scripts/".length()), player.getUUID());
                    }
                    broadcastRename(server, srcRel, finalRel);
                } else {
                    copyRecursively(srcPath, finalDst);
                }
                scriptsTouched |= srcRel.startsWith("scripts/") || finalRel.startsWith("scripts/");
                resourcesTouched |= srcRel.startsWith("resources/") || finalRel.startsWith("resources/");
                anyChanged = true;
            }
            if (scriptsTouched) {
                ScriptLoader.reloadAll(player.createCommandSourceStack());
                broadcastScriptsAndLog(server);
            }
            if (resourcesTouched) {
                markResourcesDirty(server);
            }
            if (anyChanged) {
                broadcastDirs(server);
            }
        } catch (IOException e) {
            Feedback.toPlayer(player, "studio.save_failed", safeMsg(e));
        }
    }

    private static void handleBatchDelete(MinecraftServer server, ServerPlayer player, String rawList) {
        if (rawList == null || rawList.isBlank()) return;
        Path root = ModPaths.root().toAbsolutePath().normalize();
        boolean scriptsTouched = false;
        boolean resourcesTouched = false;
        boolean anyDeleted = false;
        try {
            for (String item : rawList.split("\n")) {
                String rel = normalizeRel(item);
                if (rel.isEmpty() || isInternalMeta(rel)) continue;
                if (!checkWriteAllowed(player, rel, true)) {
                    continue;
                }
                Path target = resolveSafe(rel);
                if (target == null || target.equals(root) || !Files.exists(target)) continue;
                if (!moveToTrash(server, player, rel)) continue;
                if (rel.startsWith("scripts/")) {
                    StudioRooms.forget(server, rel.substring("scripts/".length()), player.getUUID());
                    scriptsTouched = true;
                }
                if (rel.startsWith("resources/")) {
                    resourcesTouched = true;
                }
                broadcastRename(server, rel, "");
                anyDeleted = true;
            }
            if (scriptsTouched) {
                ScriptLoader.reloadAll(player.createCommandSourceStack());
                broadcastScriptsAndLog(server);
            }
            if (resourcesTouched) {
                markResourcesDirty(server);
            }
            if (anyDeleted) {
                broadcastDirs(server);
            }
        } catch (IOException e) {
            Feedback.toPlayer(player, "studio.delete_failed", safeMsg(e));
        }
    }

    private static Path uniqueTarget(Path dstDir, String baseName, boolean forceCopySuffix) {
        Path direct = dstDir.resolve(baseName).normalize();
        if (!forceCopySuffix && !Files.exists(direct)) {
            return direct;
        }
        int dot = baseName.lastIndexOf('.');
        String stem = dot > 0 ? baseName.substring(0, dot) : baseName;
        String ext = dot > 0 ? baseName.substring(dot) : "";
        for (int i = 1; i < 500; i++) {
            String suffix = i == 1 && forceCopySuffix ? "_copy" : "_" + (i + 1);
            Path cand = dstDir.resolve(stem + suffix + ext).normalize();
            if (!Files.exists(cand)) {
                return cand;
            }
        }
        return dstDir.resolve(stem + "_" + System.currentTimeMillis() + ext).normalize();
    }

    private static void copyRecursively(Path src, Path dst) throws IOException {
        if (Files.isDirectory(src)) {
            try (Stream<Path> walk = Files.walk(src)) {
                for (Path p : walk.toList()) {
                    Path rel = src.relativize(p);
                    Path target = dst.resolve(rel);
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(target);
                    } else {
                        if (target.getParent() != null) Files.createDirectories(target.getParent());
                        Files.copy(p, target);
                    }
                }
            }
        } else {
            if (dst.getParent() != null) Files.createDirectories(dst.getParent());
            Files.copy(src, dst);
        }
    }

    // =========================================================================
    //  СЛЕПОК ПРОЕКТА (TreeSnapshot) И СИНХРОНИЗАЦИЯ ПАПОК
    // =========================================================================

    private static List<StudioExplorerPacket.TreeItem> collectProjectTreeItems() {
        Path root = ModPaths.root().toAbsolutePath().normalize();
        List<StudioExplorerPacket.TreeItem> out = new ArrayList<>();
        if (!Files.isDirectory(root)) return out;
        try (Stream<Path> walk = Files.walk(root, 12)) {
            List<Path> sorted = walk.filter(p -> !p.equals(root)).toList();
            for (Path p : sorted) {
                if (out.size() >= MAX_TREE_ITEMS) break;
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (isInternalMeta(rel)) continue;
                boolean isDir = Files.isDirectory(p);
                long sz = isDir ? 0L : safeSize(p);
                long mod = safeModified(p);
                out.add(new StudioExplorerPacket.TreeItem(rel, isDir, sz, mod));
            }
        } catch (IOException ignored) {
        }
        out.sort(Comparator.comparing(it -> it.path().toLowerCase(Locale.ROOT)));
        return out;
    }

    public static void sendTreeSnapshot(ServerPlayer player) {
        if (player == null) return;
        ensureLocksLoaded();
        ensureTrashLoaded();
        List<StudioExplorerPacket.TreeItem> items = collectProjectTreeItems();
        List<StudioExplorerPacket.LockInfo> locks;
        synchronized (LOCKS) {
            locks = new ArrayList<>(LOCKS.values());
        }
        List<StudioExplorerPacket.TrashItem> trash;
        synchronized (TRASH) {
            trash = new ArrayList<>(TRASH.values());
        }
        trash.sort(Comparator.comparingLong(StudioExplorerPacket.TrashItem::deletedAt).reversed());
        boolean adminUnlock = StudioAccess.hasAdminUnlock(player);
        ModNetwork.sendTo(player, new StudioExplorerPacket.TreeSnapshot(items, locks, trash, adminUnlock));
    }

    public static void sendDir(ServerPlayer player, String dir) {
        String norm = normalizeRel(dir);
        if (isInternalMeta(norm)) norm = "";
        Path target = resolveSafe(norm);
        if (target == null || !Files.isDirectory(target)) {
            norm = "";
            target = ModPaths.root().toAbsolutePath().normalize();
        }
        Path root = ModPaths.root().toAbsolutePath().normalize();
        List<StudioExplorerPacket.Entry> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.list(target)) {
            List<Path> sorted = stream.sorted(Comparator
                    .comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
            for (Path p : sorted) {
                if (entries.size() >= 250) break;
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (isInternalMeta(rel)) continue;
                String name = p.getFileName().toString();
                boolean isDir = Files.isDirectory(p);
                long size = isDir ? 0L : safeSize(p);
                entries.add(new StudioExplorerPacket.Entry(name, isDir, size));
            }
        } catch (IOException ignored) {
        }
        ModNetwork.sendTo(player, new StudioExplorerPacket.DirView(norm, entries, StudioRooms.activeEditors()));
        sendTreeSnapshot(player);
        if (!PEER_PRESENCE.isEmpty()) {
            ModNetwork.sendTo(player, new StudioExplorerPacket.PresenceList(List.copyOf(PEER_PRESENCE.values())));
        }
        if (resourcesDirty) {
            ModNetwork.sendTo(player, new StudioExplorerPacket.FileView("1", false, new byte[0], "$res_dirty"));
        }
    }

    /** Собирает все .json файлы анимаций игрока из resources/assets/<ns>/player_animation(s)/ для редактора анимаций. */
    public static void sendAnimationsList(ServerPlayer player) {
        Path root = ModPaths.root().toAbsolutePath().normalize();
        Path assetsRoot = ModPaths.resources().resolve("assets").toAbsolutePath().normalize();
        List<StudioExplorerPacket.Entry> entries = new ArrayList<>();
        if (Files.isDirectory(assetsRoot)) {
            try (Stream<Path> nsStream = Files.list(assetsRoot)) {
                List<Path> namespaces = nsStream.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                        .toList();
                for (Path nsDir : namespaces) {
                    for (String sub : List.of("player_animation", "player_animations")) {
                        Path animDir = nsDir.resolve(sub);
                        if (!Files.isDirectory(animDir)) continue;
                        try (Stream<Path> walk = Files.walk(animDir, 4)) {
                            List<Path> files = walk.filter(Files::isRegularFile)
                                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                                    .sorted(Comparator.comparing(p -> p.toString().toLowerCase(Locale.ROOT)))
                                    .toList();
                            for (Path f : files) {
                                if (entries.size() >= 250) break;
                                String rel = root.relativize(f).toString().replace('\\', '/');
                                entries.add(new StudioExplorerPacket.Entry(rel, false, safeSize(f)));
                            }
                        } catch (IOException ignored) {
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }
        ModNetwork.sendTo(player, new StudioExplorerPacket.DirView("$animations", entries, List.of()));
    }

    /** Рассылает свежее содержимое дерева, блокировок, корзины и активных редакторов всем студийцам онлайн. */
    public static void broadcastDirs(MinecraftServer server) {
        if (server == null) return;
        ensureLocksLoaded();
        ensureTrashLoaded();
        List<StudioExplorerPacket.TreeItem> treeItems = collectProjectTreeItems();
        List<StudioExplorerPacket.LockInfo> locks;
        synchronized (LOCKS) {
            locks = new ArrayList<>(LOCKS.values());
        }
        List<StudioExplorerPacket.TrashItem> trash;
        synchronized (TRASH) {
            trash = new ArrayList<>(TRASH.values());
        }
        trash.sort(Comparator.comparingLong(StudioExplorerPacket.TrashItem::deletedAt).reversed());

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (StudioAccess.may(p)) {
                String dir = WATCHING_DIR.getOrDefault(p.getUUID(), "scripts");
                sendDirWithoutTree(p, dir);
                ModNetwork.sendTo(p, new StudioExplorerPacket.TreeSnapshot(
                        treeItems, locks, trash, StudioAccess.hasAdminUnlock(p)));
            }
        }
    }

    private static void sendDirWithoutTree(ServerPlayer player, String dir) {
        String norm = normalizeRel(dir);
        if (isInternalMeta(norm)) norm = "";
        Path target = resolveSafe(norm);
        if (target == null || !Files.isDirectory(target)) {
            norm = "";
            target = ModPaths.root().toAbsolutePath().normalize();
        }
        Path root = ModPaths.root().toAbsolutePath().normalize();
        List<StudioExplorerPacket.Entry> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.list(target)) {
            List<Path> sorted = stream.sorted(Comparator
                    .comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
            for (Path p : sorted) {
                if (entries.size() >= 250) break;
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (isInternalMeta(rel)) continue;
                String name = p.getFileName().toString();
                boolean isDir = Files.isDirectory(p);
                long size = isDir ? 0L : safeSize(p);
                entries.add(new StudioExplorerPacket.Entry(name, isDir, size));
            }
        } catch (IOException ignored) {
        }
        ModNetwork.sendTo(player, new StudioExplorerPacket.DirView(norm, entries, StudioRooms.activeEditors()));
    }

    public static void broadcastRename(MinecraftServer server, String oldPath, String newPath) {
        if (server == null) return;
        StudioExplorerPacket.FileView notice = new StudioExplorerPacket.FileView(newPath, false, new byte[0], oldPath);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (StudioAccess.may(p)) {
                ModNetwork.sendTo(p, notice);
            }
        }
    }

    public static void broadcastScriptsAndLog(MinecraftServer server) {
        if (server == null) return;
        ScriptListPacket list = ScriptListPacket.ofServer();
        LogPacket log = LogPacket.from(ScriptLoader.journal(), false);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (StudioAccess.may(p)) {
                ModNetwork.sendTo(p, list);
                ModNetwork.sendTo(p, log);
            }
        }
    }

    private static void deleteRecursively(Path target) throws IOException {
        if (!Files.exists(target)) return;
        if (Files.isDirectory(target)) {
            try (Stream<Path> walk = Files.walk(target)) {
                List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
                for (Path p : paths) {
                    Files.deleteIfExists(p);
                }
            }
        } else {
            Files.deleteIfExists(target);
        }
    }

    private static long computeSizeRecursively(Path target) {
        if (!Files.exists(target)) return 0L;
        if (!Files.isDirectory(target)) return safeSize(target);
        long sum = 0L;
        try (Stream<Path> walk = Files.walk(target, 6)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                sum += safeSize(p);
            }
        } catch (IOException ignored) {
        }
        return sum;
    }

    private static long safeSize(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0L;
        }
    }

    private static long safeModified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static String safeMsg(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
