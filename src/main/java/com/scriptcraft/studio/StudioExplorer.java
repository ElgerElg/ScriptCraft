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
    /** Персистентные блокировки файлов и папок (ключ: нормализованный путь относительно scriptcraft/, либо "*" для корня). */
    private static final Map<String, StudioExplorerPacket.LockInfo> LOCKS = new LinkedHashMap<>();
    /** Персистентные блокировки диапазонов строк внутри скриптов/текстовых файлов. */
    private static final List<ServerRangeLock> RANGE_LOCKS = new ArrayList<>();
    private static final AtomicInteger RANGE_SEQ = new AtomicInteger(1);
    private static boolean locksLoaded = false;
    /** Авторизованные эталонные слепки заблокированных файлов и папок для защиты от локальных правок на диске сервера. */
    private static final Map<String, DiskFileSnap> LOCKED_FILE_SNAPS = new ConcurrentHashMap<>();
    private static final Map<String, java.util.Set<String>> LOCKED_DIR_MEMBERS = new ConcurrentHashMap<>();
    private static final Map<String, RangeDiskSnap> RANGE_FILE_SNAPS = new ConcurrentHashMap<>();
    private static int diskGuardTickCounter = 0;

    private record DiskFileSnap(byte[] bytes, long mtime) {
    }

    private record RangeDiskSnap(String validText, long mtime) {
    }

    private static final class ServerRangeLock {
        final String id;
        String path;
        int startLine;
        int endLine;
        final UUID ownerId;
        final String ownerName;
        final long lockedAt;
        List<String> lockedLines;

        ServerRangeLock(String id, String path, int startLine, int endLine,
                        UUID ownerId, String ownerName, long lockedAt, List<String> lockedLines) {
            this.id = id;
            this.path = path;
            this.startLine = startLine;
            this.endLine = endLine;
            this.ownerId = ownerId;
            this.ownerName = ownerName;
            this.lockedAt = lockedAt;
            this.lockedLines = new ArrayList<>(lockedLines);
        }

        StudioExplorerPacket.RangeLockInfo toPacket() {
            return new StudioExplorerPacket.RangeLockInfo(id, path, startLine, endLine, ownerId, ownerName, lockedAt);
        }
    }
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
            RANGE_LOCKS.clear();
            LOCKED_FILE_SNAPS.clear();
            LOCKED_DIR_MEMBERS.clear();
            RANGE_FILE_SNAPS.clear();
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
                || n.equals(com.scriptcraft.resources.ResourcePriorities.FILE_NAME)
                || n.equals(".vault.key")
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
            RANGE_LOCKS.clear();
            Path file = locksFile();
            if (!Files.isRegularFile(file)) return;
            try {
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement el = JsonParser.parseString(raw);
                JsonArray fileLocksArr = null;
                JsonArray rangeLocksArr = null;
                if (el.isJsonArray()) {
                    fileLocksArr = el.getAsJsonArray();
                } else if (el.isJsonObject()) {
                    JsonObject rootObj = el.getAsJsonObject();
                    if (rootObj.has("locks") && rootObj.get("locks").isJsonArray()) {
                        fileLocksArr = rootObj.getAsJsonArray("locks");
                    }
                    if (rootObj.has("rangeLocks") && rootObj.get("rangeLocks").isJsonArray()) {
                        rangeLocksArr = rootObj.getAsJsonArray("rangeLocks");
                    }
                }
                if (fileLocksArr != null) {
                    for (JsonElement item : fileLocksArr) {
                        if (!item.isJsonObject()) continue;
                        JsonObject obj = item.getAsJsonObject();
                        String rawP = obj.has("path") ? obj.get("path").getAsString() : "";
                        String path = "*".equals(rawP.trim()) ? "*" : normalizeRel(rawP);
                        if (path.isEmpty() || !obj.has("ownerId")) continue;
                        UUID ownerId = UUID.fromString(obj.get("ownerId").getAsString());
                        String ownerName = obj.has("ownerName") ? obj.get("ownerName").getAsString() : "Developer";
                        long at = obj.has("lockedAt") ? obj.get("lockedAt").getAsLong() : 0L;
                        int perms = obj.has("perms") ? (obj.get("perms").getAsInt() & StudioExplorerPacket.PERM_ALL) : 0;
                        LOCKS.put(path, new StudioExplorerPacket.LockInfo(path, ownerId, ownerName, at, perms));
                    }
                }
                if (rangeLocksArr != null) {
                    for (JsonElement item : rangeLocksArr) {
                        if (!item.isJsonObject()) continue;
                        JsonObject obj = item.getAsJsonObject();
                        String path = normalizeRel(obj.has("path") ? obj.get("path").getAsString() : "");
                        if (path.isEmpty() || !obj.has("ownerId")) continue;
                        String id = obj.has("id") ? obj.get("id").getAsString() : ("rl_" + RANGE_SEQ.getAndIncrement());
                        int sLine = Math.max(0, obj.has("startLine") ? obj.get("startLine").getAsInt() : 0);
                        int eLine = Math.max(sLine, obj.has("endLine") ? obj.get("endLine").getAsInt() : sLine);
                        UUID ownerId = UUID.fromString(obj.get("ownerId").getAsString());
                        String ownerName = obj.has("ownerName") ? obj.get("ownerName").getAsString() : "Developer";
                        long at = obj.has("lockedAt") ? obj.get("lockedAt").getAsLong() : 0L;
                        List<String> lines = new ArrayList<>();
                        if (obj.has("lines") && obj.get("lines").isJsonArray()) {
                            for (JsonElement le : obj.getAsJsonArray("lines")) {
                                lines.add(le.getAsString());
                            }
                        }
                        RANGE_LOCKS.add(new ServerRangeLock(id, path, sLine, eLine, ownerId, ownerName, at, lines));
                    }
                }
            } catch (Exception ignored) {
            }
            refreshAuthorizedDiskSnapshots();
        }
    }

    private static void saveLocks() {
        synchronized (LOCKS) {
            Path file = locksFile();
            try {
                if (LOCKS.isEmpty() && RANGE_LOCKS.isEmpty()) {
                    Files.deleteIfExists(file);
                    return;
                }
                JsonObject rootObj = new JsonObject();
                JsonArray arr = new JsonArray();
                for (StudioExplorerPacket.LockInfo lk : LOCKS.values()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("path", lk.path());
                    o.addProperty("ownerId", lk.ownerId().toString());
                    o.addProperty("ownerName", lk.ownerName());
                    o.addProperty("lockedAt", lk.lockedAt());
                    o.addProperty("perms", lk.perms());
                    arr.add(o);
                }
                rootObj.add("locks", arr);
                JsonArray rArr = new JsonArray();
                for (ServerRangeLock rl : RANGE_LOCKS) {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", rl.id);
                    o.addProperty("path", rl.path);
                    o.addProperty("startLine", rl.startLine);
                    o.addProperty("endLine", rl.endLine);
                    o.addProperty("ownerId", rl.ownerId.toString());
                    o.addProperty("ownerName", rl.ownerName);
                    o.addProperty("lockedAt", rl.lockedAt);
                    JsonArray lArr = new JsonArray();
                    for (String ln : rl.lockedLines) {
                        lArr.add(ln);
                    }
                    o.add("lines", lArr);
                    rArr.add(o);
                }
                rootObj.add("rangeLocks", rArr);
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(rootObj), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Обновляет эталонные слепки заблокированных файлов, папок и полей после авторизованной записи через Studio.
     * Любые локальные изменения на диске сервера в обход этих слепков автоматически откатываются.
     */
    public static void refreshAuthorizedDiskSnapshots() {
        ensureLocksLoaded();
        synchronized (LOCKS) {
            LOCKED_FILE_SNAPS.clear();
            LOCKED_DIR_MEMBERS.clear();
            RANGE_FILE_SNAPS.clear();
            Path root = ModPaths.root().toAbsolutePath().normalize();
            for (StudioExplorerPacket.LockInfo lk : LOCKS.values()) {
                String p = lk.path();
                Path target = "*".equals(p) ? root : resolveSafe(p);
                if (target == null || !Files.exists(target)) continue;
                if (Files.isDirectory(target)) {
                    java.util.Set<String> members = new java.util.LinkedHashSet<>();
                    try (Stream<Path> walk = Files.walk(target, 12)) {
                        for (Path child : walk.toList()) {
                            if (child.equals(target) || child.equals(root)) continue;
                            String rel = root.relativize(child).toString().replace('\\', '/');
                            if (isInternalMeta(rel)) continue;
                            members.add(rel);
                            if (Files.isRegularFile(child) && safeSize(child) <= MAX_FILE_BYTES) {
                                try {
                                    LOCKED_FILE_SNAPS.put(rel, new DiskFileSnap(Files.readAllBytes(child), safeModified(child)));
                                } catch (IOException ignored) {
                                }
                            }
                        }
                    } catch (IOException ignored) {
                    }
                    LOCKED_DIR_MEMBERS.put(p, members);
                } else if (Files.isRegularFile(target) && safeSize(target) <= MAX_FILE_BYTES) {
                    try {
                        LOCKED_FILE_SNAPS.put(p, new DiskFileSnap(Files.readAllBytes(target), safeModified(target)));
                    } catch (IOException ignored) {
                    }
                }
            }
            for (ServerRangeLock rl : RANGE_LOCKS) {
                if (LOCKED_FILE_SNAPS.containsKey(rl.path) || RANGE_FILE_SNAPS.containsKey(rl.path)) continue;
                Path target = resolveSafe(rl.path);
                if (target != null && Files.isRegularFile(target) && safeSize(target) <= MAX_FILE_BYTES) {
                    try {
                        String txt = Files.readString(target, StandardCharsets.UTF_8)
                                .replace("\r\n", "\n").replace('\r', '\n');
                        if (rl.lockedLines.isEmpty()) {
                            List<String> all = splitLines(txt);
                            if (!all.isEmpty()) {
                                int s = Math.max(0, Math.min(rl.startLine, all.size() - 1));
                                int e = Math.max(s, Math.min(rl.endLine, all.size() - 1));
                                rl.startLine = s;
                                rl.endLine = e;
                                rl.lockedLines = new ArrayList<>(all.subList(s, e + 1));
                            }
                        }
                        RANGE_FILE_SNAPS.put(rl.path, new RangeDiskSnap(txt, safeModified(target)));
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    /** Вызывается каждый серверный тик (проверяет диск раз в 20 тиков = 1 сек). */
    public static void tickDiskGuard(MinecraftServer server) {
        if (++diskGuardTickCounter < 20) return;
        diskGuardTickCounter = 0;
        enforceDiskLocks(server);
    }

    /**
     * Защищает заблокированные файлы, папки и диапазоны строк от несанкционированных локальных правок на диске сервера.
     * Если кто-то изменил/удалил заблокированный файл или вписал текст в заблокированное поле через проводник ОС/блокнот,
     * сервер немедленно восстанавливает эталонную копию владельца блокировки.
     */
    public static void enforceDiskLocks(MinecraftServer server) {
        ensureLocksLoaded();
        boolean broadcastTree = false;
        List<String> externalUnlockedScripts = new ArrayList<>();
        Map<String, String> externalTexts = new java.util.HashMap<>();
        synchronized (LOCKS) {
            if (LOCKS.isEmpty() && RANGE_LOCKS.isEmpty()) return;
            Path root = ModPaths.root().toAbsolutePath().normalize();

            // 1. Защита заблокированных папок: удаляем чужие локально добавленные файлы/подпапки и возвращаем удалённые папки
            for (Map.Entry<String, java.util.Set<String>> dirEntry : LOCKED_DIR_MEMBERS.entrySet()) {
                String dirKey = dirEntry.getKey();
                Path dirTarget = "*".equals(dirKey) ? root : resolveSafe(dirKey);
                if (dirTarget == null) continue;
                try {
                    if (!Files.isDirectory(dirTarget)) {
                        Files.createDirectories(dirTarget);
                    }
                    java.util.Set<String> allowed = dirEntry.getValue();
                    try (Stream<Path> walk = Files.walk(dirTarget, 12)) {
                        List<Path> extra = new ArrayList<>();
                        for (Path child : walk.toList()) {
                            if (child.equals(dirTarget) || child.equals(root)) continue;
                            String rel = root.relativize(child).toString().replace('\\', '/');
                            if (isInternalMeta(rel)) continue;
                            if (!allowed.contains(rel)) {
                                extra.add(child);
                            }
                        }
                        extra.sort(Comparator.reverseOrder());
                        for (Path p : extra) {
                            try {
                                Files.deleteIfExists(p);
                            } catch (IOException ignored) {
                            }
                        }
                    }
                    for (String memberRel : allowed) {
                        if (!LOCKED_FILE_SNAPS.containsKey(memberRel)) {
                            Path subDir = resolveSafe(memberRel);
                            if (subDir != null && !Files.exists(subDir)) {
                                Files.createDirectories(subDir);
                            }
                        }
                    }
                } catch (IOException ignored) {
                }
            }

            // 2. Защита заблокированных файлов (и всех файлов внутри заблокированных папок)
            for (Map.Entry<String, DiskFileSnap> entry : new ArrayList<>(LOCKED_FILE_SNAPS.entrySet())) {
                String rel = entry.getKey();
                DiskFileSnap snap = entry.getValue();
                Path p = resolveSafe(rel);
                if (p == null) continue;
                try {
                    if (!Files.isRegularFile(p)) {
                        if (p.getParent() != null) Files.createDirectories(p.getParent());
                        Files.write(p, snap.bytes());
                        LOCKED_FILE_SNAPS.put(rel, new DiskFileSnap(snap.bytes(), safeModified(p)));
                    } else {
                        long curMod = safeModified(p);
                        long curSz = safeSize(p);
                        if (curMod != snap.mtime() || curSz != snap.bytes().length) {
                            byte[] curBytes = Files.readAllBytes(p);
                            if (!java.util.Arrays.equals(curBytes, snap.bytes())) {
                                Files.write(p, snap.bytes());
                            }
                            LOCKED_FILE_SNAPS.put(rel, new DiskFileSnap(snap.bytes(), safeModified(p)));
                        }
                    }
                } catch (IOException ignored) {
                }
            }

            // 3. Защита заблокированных диапазонов строк (полей) в незаблокированных целиком файлах
            for (Map.Entry<String, RangeDiskSnap> entry : new ArrayList<>(RANGE_FILE_SNAPS.entrySet())) {
                String rel = entry.getKey();
                if (LOCKED_FILE_SNAPS.containsKey(rel)) continue;
                RangeDiskSnap rSnap = entry.getValue();
                Path p = resolveSafe(rel);
                if (p == null) continue;
                try {
                    if (!Files.isRegularFile(p)) {
                        if (p.getParent() != null) Files.createDirectories(p.getParent());
                        Files.writeString(p, rSnap.validText(), StandardCharsets.UTF_8);
                        RANGE_FILE_SNAPS.put(rel, new RangeDiskSnap(rSnap.validText(), safeModified(p)));
                        continue;
                    }
                    long curMod = safeModified(p);
                    if (curMod == rSnap.mtime()) continue;
                    String diskTxt = Files.readString(p, StandardCharsets.UTF_8)
                            .replace("\r\n", "\n").replace('\r', '\n');
                    if (diskTxt.equals(rSnap.validText())) {
                        RANGE_FILE_SNAPS.put(rel, new RangeDiskSnap(rSnap.validText(), curMod));
                        continue;
                    }
                    List<ServerRangeLock> fileRanges = rangeLocksForLockedSync(rel);
                    if (fileRanges.isEmpty()) {
                        RANGE_FILE_SNAPS.remove(rel);
                        continue;
                    }
                    List<String> oldLines = splitLines(rSnap.validText());
                    List<String> newLines = splitLines(diskTxt);
                    int[] shifted = matchAllRangesStrictly(fileRanges, oldLines, newLines);
                    if (shifted == null) {
                        // Затронуто заблокированное поле локально на диске -> откатываем к эталонному состоянию!
                        Files.writeString(p, rSnap.validText(), StandardCharsets.UTF_8);
                        RANGE_FILE_SNAPS.put(rel, new RangeDiskSnap(rSnap.validText(), safeModified(p)));
                    } else {
                        boolean anyPosChanged = false;
                        for (int i = 0; i < fileRanges.size(); i++) {
                            ServerRangeLock rl = fileRanges.get(i);
                            int ns = shifted[i * 2];
                            int ne = shifted[i * 2 + 1];
                            if (rl.startLine != ns || rl.endLine != ne) {
                                rl.startLine = ns;
                                rl.endLine = ne;
                                anyPosChanged = true;
                            }
                        }
                        if (anyPosChanged) {
                            saveLocks();
                            broadcastTree = true;
                        }
                        RANGE_FILE_SNAPS.put(rel, new RangeDiskSnap(diskTxt, curMod));
                        if (rel.startsWith("scripts/") && rel.endsWith(".sc")) {
                            String scName = rel.substring("scripts/".length());
                            externalUnlockedScripts.add(scName);
                            externalTexts.put(scName, diskTxt);
                        }
                    }
                } catch (IOException ignored) {
                }
            }
        }
        for (String scName : externalUnlockedScripts) {
            StudioRooms.onExternalUnlockedDiskChange(server, scName, externalTexts.get(scName));
        }
        if (broadcastTree && server != null) {
            broadcastDirs(server);
        }
    }

    /**
     * Ищет чужую блокировку, защищающую {@code rawPath} (сам путь, любая родительская папка, корень "*",
     * а при {@code checkDescendants == true} — и любой вложенный файл/подпапка/поле).
     */
    public static StudioExplorerPacket.LockInfo findBlockingLock(String rawPath, UUID actorId, boolean checkDescendants) {
        return findBlockingLock(rawPath, actorId, checkDescendants, StudioExplorerPacket.PERM_EDIT);
    }

    /**
     * Ищет чужую блокировку, запрещающую указанное действие {@code requiredPerm} для {@code rawPath}
     * (сам путь, ближайшая родительская папка, корень "*", а при {@code checkDescendants == true} — вложенные элементы).
     */
    public static StudioExplorerPacket.LockInfo findBlockingLock(String rawPath, UUID actorId, boolean checkDescendants, int requiredPerm) {
        ensureLocksLoaded();
        String norm = "*".equals(rawPath) ? "*" : normalizeRel(rawPath);
        synchronized (LOCKS) {
            if (!LOCKS.isEmpty()) {
                String cur = "*".equals(norm) ? "" : norm;
                while (!cur.isEmpty()) {
                    StudioExplorerPacket.LockInfo lk = LOCKS.get(cur);
                    if (lk != null) {
                        if (actorId != null && lk.ownerId().equals(actorId)) {
                            break;
                        }
                        if (!lk.hasPerm(requiredPerm)) {
                            return lk;
                        }
                        break;
                    }
                    int sl = cur.lastIndexOf('/');
                    cur = sl < 0 ? "" : cur.substring(0, sl);
                }
                if (cur.isEmpty()) {
                    StudioExplorerPacket.LockInfo rootLk = LOCKS.get("*");
                    if (rootLk != null && (actorId == null || !rootLk.ownerId().equals(actorId)) && !rootLk.hasPerm(requiredPerm)) {
                        return rootLk;
                    }
                }
                if (checkDescendants) {
                    String prefix = (norm.isEmpty() || "*".equals(norm)) ? "" : norm + "/";
                    for (StudioExplorerPacket.LockInfo lk : LOCKS.values()) {
                        if ((prefix.isEmpty() || lk.path().equals(norm) || lk.path().startsWith(prefix))
                                && (actorId == null || !lk.ownerId().equals(actorId))
                                && !lk.hasPerm(requiredPerm)) {
                            return lk;
                        }
                    }
                }
            }
            if (checkDescendants && !RANGE_LOCKS.isEmpty()
                    && (requiredPerm == StudioExplorerPacket.PERM_EDIT || requiredPerm == StudioExplorerPacket.PERM_EXPLORER)) {
                String prefix = (norm.isEmpty() || "*".equals(norm)) ? "" : norm + "/";
                for (ServerRangeLock rl : RANGE_LOCKS) {
                    boolean under = prefix.isEmpty() || rl.path.equals(norm) || rl.path.startsWith(prefix);
                    if (under && (actorId == null || !rl.ownerId.equals(actorId))) {
                        return new StudioExplorerPacket.LockInfo(rl.path, rl.ownerId, rl.ownerName, rl.lockedAt);
                    }
                }
            }
        }
        return null;
    }

    /** Проверяет, разрешено ли игроку менять {@code relPath}; при отказе отправляет уведомление (с защитой от спама). */
    public static boolean checkWriteAllowed(ServerPlayer player, String relPath, boolean checkDescendants) {
        if (player == null) return false;
        StudioExplorerPacket.LockInfo blk = findBlockingLock(relPath, player.getUUID(), checkDescendants, StudioExplorerPacket.PERM_EDIT);
        if (blk == null) {
            return true;
        }
        warnLockThrottled(player, () -> Feedback.toPlayer(player, "studio.lock.denied", blk.ownerName()));
        return false;
    }

    /** Проверяет, разрешён ли просмотр содержимого {@code relPath}. */
    public static boolean checkViewAllowed(ServerPlayer player, String relPath, boolean checkDescendants) {
        if (player == null) return false;
        StudioExplorerPacket.LockInfo blk = findBlockingLock(relPath, player.getUUID(), checkDescendants, StudioExplorerPacket.PERM_VIEW);
        if (blk == null) {
            return true;
        }
        String label = (relPath == null || relPath.isEmpty()) ? "scriptcraft/" : relPath;
        warnLockThrottled(player, () -> Feedback.toPlayer(player, "studio.lock.view_denied", label, blk.ownerName()));
        return false;
    }

    /** Проверяет, разрешено ли копирование (Ctrl+C / дубликат) из {@code relPath}. */
    public static boolean checkCopyAllowed(ServerPlayer player, String relPath, boolean checkDescendants) {
        if (player == null) return false;
        StudioExplorerPacket.LockInfo blk = findBlockingLock(relPath, player.getUUID(), checkDescendants, StudioExplorerPacket.PERM_COPY);
        if (blk == null) {
            return true;
        }
        String label = (relPath == null || relPath.isEmpty()) ? "scriptcraft/" : relPath;
        warnLockThrottled(player, () -> Feedback.toPlayer(player, "studio.lock.copy_denied", label, blk.ownerName()));
        return false;
    }

    /** Проверяет, разрешены ли операции в проводнике (перемещение, ПКМ, вырезка, удаление, создание) для {@code relPath}. */
    public static boolean checkExplorerAllowed(ServerPlayer player, String relPath, boolean checkDescendants) {
        if (player == null) return false;
        StudioExplorerPacket.LockInfo blk = findBlockingLock(relPath, player.getUUID(), checkDescendants, StudioExplorerPacket.PERM_EXPLORER);
        if (blk == null) {
            return true;
        }
        String label = (relPath == null || relPath.isEmpty()) ? "scriptcraft/" : relPath;
        warnLockThrottled(player, () -> Feedback.toPlayer(player, "studio.lock.explorer_denied", label, blk.ownerName()));
        return false;
    }

    private static void warnLockThrottled(ServerPlayer player, Runnable send) {
        long now = System.currentTimeMillis();
        Long prev = LAST_LOCK_WARN_MS.get(player.getUUID());
        if (prev == null || (now - prev) > 1100L) {
            LAST_LOCK_WARN_MS.put(player.getUUID(), now);
            send.run();
        }
    }

    private static List<ServerRangeLock> rangeLocksForLockedSync(String normPath) {
        List<ServerRangeLock> list = new ArrayList<>();
        for (ServerRangeLock rl : RANGE_LOCKS) {
            if (rl.path.equals(normPath)) {
                list.add(rl);
            }
        }
        list.sort(Comparator.comparingInt((ServerRangeLock r) -> r.startLine).thenComparingInt(r -> r.endLine));
        return list;
    }

    private static List<String> splitLines(String text) {
        if (text == null || text.isEmpty()) {
            List<String> single = new ArrayList<>(1);
            single.add("");
            return single;
        }
        String norm = text.replace("\r\n", "\n").replace('\r', '\n');
        return new ArrayList<>(java.util.Arrays.asList(norm.split("\n", -1)));
    }

    /**
     * Проверяет, что все переданные диапазоны строк сохранились в {@code newLines} без малейших изменений,
     * и возвращает массив новых координат {@code [start0, end0, start1, end1, ...]} либо {@code null}, если хотя бы один затронут.
     */
    private static int[] matchAllRangesStrictly(List<ServerRangeLock> ranges, List<String> oldLines, List<String> newLines) {
        int pref = 0;
        int minLen = Math.min(oldLines.size(), newLines.size());
        while (pref < minLen && oldLines.get(pref).equals(newLines.get(pref))) {
            pref++;
        }
        int suf = 0;
        while (suf < (minLen - pref)
                && oldLines.get(oldLines.size() - 1 - suf).equals(newLines.get(newLines.size() - 1 - suf))) {
            suf++;
        }
        int delta = newLines.size() - oldLines.size();
        int oldEditEnd = oldLines.size() - suf - 1;

        int[] result = new int[ranges.size() * 2];
        int minSearchFrom = 0;
        for (int i = 0; i < ranges.size(); i++) {
            ServerRangeLock rl = ranges.get(i);
            List<String> needle = rl.lockedLines;
            if (needle.isEmpty()) {
                int cl = Math.max(0, Math.min(rl.startLine, newLines.size() - 1));
                result[i * 2] = cl;
                result[i * 2 + 1] = cl;
                continue;
            }
            if (rl.endLine < pref && rl.endLine < newLines.size()) {
                result[i * 2] = rl.startLine;
                result[i * 2 + 1] = rl.endLine;
                minSearchFrom = Math.max(minSearchFrom, rl.endLine + 1);
                continue;
            }
            if (rl.startLine > oldEditEnd) {
                int ns = rl.startLine + delta;
                int ne = rl.endLine + delta;
                if (ns >= minSearchFrom && ne < newLines.size() && sublistMatchesAt(newLines, needle, ns)) {
                    result[i * 2] = ns;
                    result[i * 2 + 1] = ne;
                    minSearchFrom = Math.max(minSearchFrom, ne + 1);
                    continue;
                }
            }
            // Если правка в oldLines напрямую пересекает сам диапазон чужого замка — проверяем, не изменились ли его строки
            int expected = rl.startLine > oldEditEnd ? Math.max(0, rl.startLine + delta) : rl.startLine;
            if (pref <= rl.endLine && oldEditEnd >= rl.startLine) {
                // Допускается только в случае 3-way слияния, где сам блок остался нетронутым; если одиночная правка внутри блока — отказ!
                int found = findSublistClosest(newLines, needle, minSearchFrom, expected);
                if (found < 0) return null;
                // Защита от удаления/замены при наличии дублирующегося куска кода в другом месте файла:
                int countOld = countSublistOccurrences(oldLines, needle);
                int countNew = countSublistOccurrences(newLines, needle);
                if (countNew < countOld) return null;
                result[i * 2] = found;
                result[i * 2 + 1] = found + needle.size() - 1;
                minSearchFrom = found + needle.size();
            } else {
                int found = findSublistClosest(newLines, needle, minSearchFrom, expected);
                if (found < 0) return null;
                result[i * 2] = found;
                result[i * 2 + 1] = found + needle.size() - 1;
                minSearchFrom = found + needle.size();
            }
        }
        return result;
    }

    private static boolean sublistMatchesAt(List<String> hay, List<String> needle, int pos) {
        if (pos < 0 || pos + needle.size() > hay.size()) return false;
        for (int j = 0; j < needle.size(); j++) {
            if (!hay.get(pos + j).equals(needle.get(j))) return false;
        }
        return true;
    }

    private static int findSublistClosest(List<String> hay, List<String> needle, int minStart, int expectedStart) {
        if (needle.isEmpty() || hay.size() < needle.size()) return -1;
        int maxStart = hay.size() - needle.size();
        int best = -1;
        int bestDist = Integer.MAX_VALUE;
        for (int pos = Math.max(0, minStart); pos <= maxStart; pos++) {
            if (sublistMatchesAt(hay, needle, pos)) {
                int d = Math.abs(pos - expectedStart);
                if (d < bestDist) {
                    bestDist = d;
                    best = pos;
                }
            }
        }
        return best;
    }

    private static int countSublistOccurrences(List<String> hay, List<String> needle) {
        if (needle.isEmpty() || hay.size() < needle.size()) return 0;
        int count = 0;
        int pos = 0;
        while (pos <= hay.size() - needle.size()) {
            if (sublistMatchesAt(hay, needle, pos)) {
                count++;
                pos += needle.size();
            } else {
                pos++;
            }
        }
        return count;
    }

    /**
     * Проверяет и обновляет блокировки полей (диапазонов строк) при правке или сохранении текста игроком в Studio.
     *
     * @return {@code true}, если правка разрешена; {@code false}, если затронуто чужое заблокированное поле.
     */
    public static boolean validateAndApplyTextChange(MinecraftServer server, ServerPlayer actor,
                                                     String rawPath, String oldText, String newText,
                                                     boolean savedToDisk) {
        if (actor == null) return false;
        String norm = normalizeRel(rawPath);
        if (!checkWriteAllowed(actor, norm, false)) {
            return false;
        }
        boolean broadcastTree = false;
        ServerRangeLock violated = null;
        synchronized (LOCKS) {
            List<ServerRangeLock> fileRanges = rangeLocksForLockedSync(norm);
            if (!fileRanges.isEmpty()) {
                List<String> oldLines = splitLines(oldText);
                List<String> newLines = splitLines(newText);

                List<ServerRangeLock> foreign = new ArrayList<>();
                List<ServerRangeLock> own = new ArrayList<>();
                for (ServerRangeLock rl : fileRanges) {
                    if (rl.ownerId.equals(actor.getUUID())) {
                        own.add(rl);
                    } else {
                        foreign.add(rl);
                    }
                }

                int[] foreignPos = foreign.isEmpty() ? new int[0] : matchAllRangesStrictly(foreign, oldLines, newLines);
                if (foreignPos == null) {
                    // Определяем конкретное чужое заблокированное поле, которое было нарушено
                    int pref = 0;
                    int minLen = Math.min(oldLines.size(), newLines.size());
                    while (pref < minLen && oldLines.get(pref).equals(newLines.get(pref))) pref++;
                    int suf = 0;
                    while (suf < (minLen - pref)
                            && oldLines.get(oldLines.size() - 1 - suf).equals(newLines.get(newLines.size() - 1 - suf))) suf++;
                    int oldEditEnd = oldLines.size() - suf - 1;
                    for (ServerRangeLock rl : foreign) {
                        if (pref <= rl.endLine && oldEditEnd >= rl.startLine) {
                            violated = rl;
                            break;
                        }
                    }
                    if (violated == null && !foreign.isEmpty()) {
                        violated = foreign.get(0);
                    }
                } else {
                    boolean changedMeta = false;
                    for (int i = 0; i < foreign.size(); i++) {
                        ServerRangeLock rl = foreign.get(i);
                        int ns = foreignPos[i * 2];
                        int ne = foreignPos[i * 2 + 1];
                        if (rl.startLine != ns || rl.endLine != ne) {
                            rl.startLine = ns;
                            rl.endLine = ne;
                            changedMeta = true;
                            broadcastTree = true;
                        }
                    }

                    // Обновляем собственные заблокированные поля автора правки (он может свободно править внутри них!)
                    if (!own.isEmpty()) {
                        int pref = 0;
                        int minLen = Math.min(oldLines.size(), newLines.size());
                        while (pref < minLen && oldLines.get(pref).equals(newLines.get(pref))) pref++;
                        int suf = 0;
                        while (suf < (minLen - pref)
                                && oldLines.get(oldLines.size() - 1 - suf).equals(newLines.get(newLines.size() - 1 - suf))) suf++;
                        int delta = newLines.size() - oldLines.size();
                        int oldEditEnd = oldLines.size() - suf - 1;
                        for (ServerRangeLock rl : own) {
                            int ns;
                            int ne;
                            if (rl.endLine < pref && rl.endLine < newLines.size()) {
                                ns = rl.startLine;
                                ne = rl.endLine;
                            } else if (rl.startLine > oldEditEnd) {
                                ns = Math.max(0, Math.min(newLines.size() - 1, rl.startLine + delta));
                                ne = Math.max(ns, Math.min(newLines.size() - 1, rl.endLine + delta));
                            } else {
                                ns = Math.max(0, Math.min(newLines.size() - 1, rl.startLine));
                                ne = Math.max(ns, Math.min(newLines.size() - 1, rl.endLine + delta));
                            }
                            List<String> updatedSlice = new ArrayList<>(newLines.subList(ns, ne + 1));
                            if (rl.startLine != ns || rl.endLine != ne) {
                                broadcastTree = true;
                            }
                            if (rl.startLine != ns || rl.endLine != ne || !rl.lockedLines.equals(updatedSlice)) {
                                rl.startLine = ns;
                                rl.endLine = ne;
                                rl.lockedLines = updatedSlice;
                                changedMeta = true;
                            }
                        }
                    }
                    if (changedMeta) {
                        saveLocks();
                    }
                }
            }
        }
        if (violated != null) {
            final ServerRangeLock v = violated;
            warnLockThrottled(actor, () -> Feedback.toPlayer(actor, "studio.lock.range_denied",
                    v.startLine + 1, v.endLine + 1, v.ownerName));
            return false;
        }
        if (savedToDisk) {
            refreshAuthorizedDiskSnapshots();
        }
        if (broadcastTree && server != null) {
            broadcastTreeOnly(server);
        }
        return true;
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
                        LOCKS.put(mapped, new StudioExplorerPacket.LockInfo(mapped, lk.ownerId(), lk.ownerName(), lk.lockedAt(), lk.perms()));
                    }
                }
            }
            java.util.Iterator<ServerRangeLock> it = RANGE_LOCKS.iterator();
            while (it.hasNext()) {
                ServerRangeLock rl = it.next();
                if (rl.path.equals(oldNorm) || rl.path.startsWith(oldNorm + "/")) {
                    changed = true;
                    if (newNorm.isEmpty()) {
                        it.remove();
                    } else {
                        rl.path = newNorm + rl.path.substring(oldNorm.length());
                    }
                }
            }
            if (changed) {
                saveLocks();
            }
            refreshAuthorizedDiskSnapshots();
        }
    }

    private static void handleLockToggle(MinecraftServer server, ServerPlayer player, String rawPath, String extra) {
        ensureLocksLoaded();
        boolean isRoot = "*".equals(rawPath == null ? "" : rawPath.trim());
        String norm = isRoot ? "*" : normalizeRel(rawPath);
        if (norm.isEmpty()) {
            norm = "*";
            isRoot = true;
        }
        if (!isRoot && isInternalMeta(norm)) {
            Feedback.toPlayer(player, "studio.bad_name", rawPath);
            return;
        }
        Path target = isRoot ? ModPaths.root().toAbsolutePath().normalize() : resolveSafe(norm);
        if (target == null) {
            Feedback.toPlayer(player, "studio.bad_name", norm);
            return;
        }
        String displayLabel = isRoot ? "scriptcraft/" : norm;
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
                refreshAuthorizedDiskSnapshots();
                Feedback.toPlayer(player, "studio.lock.unlocked_ok", displayLabel);
                broadcastDirs(server);
                return;
            }
            // Если сам путь не имеет прямого замка, но заблокирована его родительская папка чужим разработчиком:
            StudioExplorerPacket.LockInfo parentLock = findBlockingLock(norm, player.getUUID(), false, StudioExplorerPacket.PERM_EDIT);
            if (parentLock == null) {
                parentLock = findBlockingLock(norm, player.getUUID(), false, StudioExplorerPacket.PERM_VIEW);
            }
            if (parentLock != null) {
                if (StudioAccess.hasAdminUnlock(player)) {
                    LOCKS.remove(parentLock.path());
                    saveLocks();
                    refreshAuthorizedDiskSnapshots();
                    Feedback.toPlayer(player, "studio.lock.unlocked_ok",
                            "*".equals(parentLock.path()) ? "scriptcraft/" : parentLock.path());
                    broadcastDirs(server);
                } else {
                    Feedback.toPlayer(player, "studio.lock.unlock_denied", parentLock.ownerName());
                }
                return;
            }
            StudioExplorerPacket.LockInfo childLock = findBlockingLock(norm, player.getUUID(), true, StudioExplorerPacket.PERM_EDIT);
            if (childLock == null) {
                childLock = findBlockingLock(norm, player.getUUID(), true, StudioExplorerPacket.PERM_VIEW);
            }
            if (childLock != null) {
                Feedback.toPlayer(player, "studio.lock.denied", childLock.ownerName());
                return;
            }
            if (!Files.exists(target)) {
                Feedback.toPlayer(player, "studio.bad_name", displayLabel);
                return;
            }
            int initPerms = 0;
            if (extra != null && !extra.isBlank()) {
                try {
                    initPerms = Integer.parseInt(extra.trim()) & StudioExplorerPacket.PERM_ALL;
                } catch (NumberFormatException ignored) {
                }
            }
            LOCKS.put(norm, new StudioExplorerPacket.LockInfo(
                    norm, player.getUUID(), player.getGameProfile().getName(), System.currentTimeMillis(), initPerms));
            saveLocks();
            refreshAuthorizedDiskSnapshots();
        }
        Feedback.toPlayer(player, "studio.lock.locked_ok", displayLabel);
        broadcastDirs(server);
    }

    private static void handleLockPerms(MinecraftServer server, ServerPlayer player, String rawPath, String extra) {
        ensureLocksLoaded();
        boolean isRoot = "*".equals(rawPath == null ? "" : rawPath.trim());
        String norm = isRoot ? "*" : normalizeRel(rawPath);
        if (norm.isEmpty()) {
            norm = "*";
            isRoot = true;
        }
        if (!isRoot && isInternalMeta(norm)) {
            Feedback.toPlayer(player, "studio.bad_name", rawPath);
            return;
        }
        Path target = isRoot ? ModPaths.root().toAbsolutePath().normalize() : resolveSafe(norm);
        if (target == null) {
            Feedback.toPlayer(player, "studio.bad_name", norm);
            return;
        }
        String displayLabel = isRoot ? "scriptcraft/" : norm;
        if ("unlock".equalsIgnoreCase(extra == null ? "" : extra.trim())) {
            handleLockToggle(server, player, norm, "");
            return;
        }
        int perms;
        try {
            perms = Integer.parseInt(extra == null ? "0" : extra.trim()) & StudioExplorerPacket.PERM_ALL;
        } catch (NumberFormatException e) {
            return;
        }
        synchronized (LOCKS) {
            StudioExplorerPacket.LockInfo direct = LOCKS.get(norm);
            boolean isAdmin = StudioAccess.hasAdminUnlock(player);
            if (direct != null) {
                if (!direct.ownerId().equals(player.getUUID()) && !isAdmin) {
                    Feedback.toPlayer(player, "studio.lock.unlock_denied", direct.ownerName());
                    return;
                }
                LOCKS.put(norm, new StudioExplorerPacket.LockInfo(
                        norm, direct.ownerId(), direct.ownerName(), direct.lockedAt(), perms));
            } else {
                StudioExplorerPacket.LockInfo parentLock = findBlockingLock(norm, player.getUUID(), false, StudioExplorerPacket.PERM_EDIT);
                if (parentLock == null) {
                    parentLock = findBlockingLock(norm, player.getUUID(), false, StudioExplorerPacket.PERM_VIEW);
                }
                if (parentLock != null && !isAdmin) {
                    Feedback.toPlayer(player, "studio.lock.unlock_denied", parentLock.ownerName());
                    return;
                }
                StudioExplorerPacket.LockInfo childLock = findBlockingLock(norm, player.getUUID(), true, StudioExplorerPacket.PERM_EDIT);
                if (childLock == null) {
                    childLock = findBlockingLock(norm, player.getUUID(), true, StudioExplorerPacket.PERM_VIEW);
                }
                if (childLock != null) {
                    Feedback.toPlayer(player, "studio.lock.denied", childLock.ownerName());
                    return;
                }
                if (!Files.exists(target)) {
                    Feedback.toPlayer(player, "studio.bad_name", displayLabel);
                    return;
                }
                LOCKS.put(norm, new StudioExplorerPacket.LockInfo(
                        norm, player.getUUID(), player.getGameProfile().getName(), System.currentTimeMillis(), perms));
            }
            saveLocks();
            refreshAuthorizedDiskSnapshots();
        }
        Feedback.toPlayer(player, "studio.lock.perms_updated", displayLabel);
        broadcastDirs(server);
    }

    private static void handleRangeLockToggle(MinecraftServer server, ServerPlayer player, String rawPath, String extra) {
        ensureLocksLoaded();
        String norm = normalizeRel(rawPath);
        if (norm.isEmpty() || isInternalMeta(norm)) {
            Feedback.toPlayer(player, "studio.bad_name", rawPath);
            return;
        }
        Path target = resolveSafe(norm);
        if (target == null || !Files.isRegularFile(target)) {
            Feedback.toPlayer(player, "studio.bad_name", norm);
            return;
        }
        int reqStart = 0;
        int reqEnd = 0;
        if (extra != null && !extra.isBlank()) {
            int colon = extra.indexOf(':');
            try {
                if (colon >= 0) {
                    reqStart = Math.max(0, Integer.parseInt(extra.substring(0, colon).trim()));
                    reqEnd = Math.max(reqStart, Integer.parseInt(extra.substring(colon + 1).trim()));
                } else {
                    reqStart = reqEnd = Math.max(0, Integer.parseInt(extra.trim()));
                }
            } catch (NumberFormatException ignored) {
                return;
            }
        }

        synchronized (LOCKS) {
            List<ServerRangeLock> overlapping = new ArrayList<>();
            for (ServerRangeLock rl : RANGE_LOCKS) {
                if (rl.path.equals(norm) && reqStart <= rl.endLine && reqEnd >= rl.startLine) {
                    overlapping.add(rl);
                }
            }
            if (!overlapping.isEmpty()) {
                boolean isAdmin = StudioAccess.hasAdminUnlock(player);
                for (ServerRangeLock rl : overlapping) {
                    if (!rl.ownerId.equals(player.getUUID()) && !isAdmin) {
                        Feedback.toPlayer(player, "studio.lock.unlock_denied", rl.ownerName);
                        return;
                    }
                }
                int minL = Integer.MAX_VALUE;
                int maxL = 0;
                for (ServerRangeLock rl : overlapping) {
                    minL = Math.min(minL, rl.startLine + 1);
                    maxL = Math.max(maxL, rl.endLine + 1);
                    RANGE_LOCKS.remove(rl);
                }
                saveLocks();
                refreshAuthorizedDiskSnapshots();
                Feedback.toPlayer(player, "studio.lock.range_unlocked_ok", norm, minL, maxL);
                broadcastTreeOnly(server);
                return;
            }

            if (!checkWriteAllowed(player, norm, false)) {
                return;
            }

            String curText = null;
            if (norm.startsWith("scripts/") && norm.endsWith(".sc")) {
                curText = StudioRooms.currentTextOrNull(norm.substring("scripts/".length()));
            }
            if (curText == null) {
                try {
                    curText = Files.readString(target, StandardCharsets.UTF_8)
                            .replace("\r\n", "\n").replace('\r', '\n');
                } catch (IOException e) {
                    Feedback.toPlayer(player, "studio.read_failed", norm);
                    return;
                }
            }
            List<String> lines = splitLines(curText);
            if (lines.isEmpty()) lines.add("");
            int s = Math.max(0, Math.min(reqStart, lines.size() - 1));
            int e = Math.max(s, Math.min(reqEnd, lines.size() - 1));
            List<String> slice = new ArrayList<>(lines.subList(s, e + 1));
            String id = "rl_" + System.currentTimeMillis() + "_" + RANGE_SEQ.getAndIncrement();
            RANGE_LOCKS.add(new ServerRangeLock(
                    id, norm, s, e, player.getUUID(), player.getGameProfile().getName(), System.currentTimeMillis(), slice));
            saveLocks();
            refreshAuthorizedDiskSnapshots();
            Feedback.toPlayer(player, "studio.lock.range_locked_ok", norm, s + 1, e + 1);
        }
        broadcastTreeOnly(server);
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

    public static void remapLocksExternal(String oldPath, String newPath) {
        remapLocksOnRename(oldPath, newPath);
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
            refreshAuthorizedDiskSnapshots();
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
                enforceDiskLocks(server);
                if ("$animations".equals(action.path())) {
                    sendAnimationsList(player);
                    return;
                }
                if ("$anim_stop_all".equals(action.path()) && server != null) {
                    com.scriptcraft.script.runtime.AnimationStateTracker.onPlayerStop(player.getUUID());
                    com.scriptcraft.script.runtime.PlayerAnimHitboxManager.clearServer(player);
                    var stopPkt = com.scriptcraft.network.PlayerAnimPacket.stop(player.getUUID(), 3);
                    for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                        ModNetwork.sendTo(sp, stopPkt);
                    }
                    return;
                }
                WATCHING_DIR.put(player.getUUID(), path);
                sendDir(player, path);
            }
            case TREE_SYNC -> {
                enforceDiskLocks(server);
                sendTreeSnapshot(player);
            }
            case LOCK_TOGGLE -> handleLockToggle(server, player, action.path(), action.extra());
            case LOCK_PERMS -> handleLockPerms(server, player, action.path(), action.extra());
            case RANGE_LOCK_TOGGLE -> handleRangeLockToggle(server, player, path, action.extra());
            case TRASH_RESTORE -> handleTrashRestore(server, player, action.path() == null ? "" : action.path().trim());
            case TRASH_DELETE -> handleTrashDelete(server, player, action.path() == null ? "" : action.path().trim());
            case SET_RESOURCE_PRIORITY -> handleSetResourcePriority(server, player, path, action.extra());
            case MKDIR -> {
                Path target = resolveSafe(path);
                if (target == null || path.isEmpty() || isInternalMeta(path)) {
                    Feedback.toPlayer(player, "studio.bad_name", path);
                    return;
                }
                if (!checkExplorerAllowed(player, path, false)) {
                    return;
                }
                try {
                    Files.createDirectories(target);
                    refreshAuthorizedDiskSnapshots();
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
                if (!checkExplorerAllowed(player, path, true)) {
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
                if (!checkExplorerAllowed(player, path, true) || !checkExplorerAllowed(player, dst, false)) {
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
                enforceDiskLocks(server);
                if (!checkViewAllowed(player, path, false)) {
                    ModNetwork.sendTo(player, new StudioExplorerPacket.FileView(path, false, new byte[0], "$read_error"));
                    return;
                }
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
                    boolean isBinary = isImageName(path) || isAudioName(path);
                    if (!isBinary && Files.isRegularFile(target)) {
                        String oldTxt = Files.readString(target, StandardCharsets.UTF_8)
                                .replace("\r\n", "\n").replace('\r', '\n');
                        String newTxt = new String(fullBytes, StandardCharsets.UTF_8)
                                .replace("\r\n", "\n").replace('\r', '\n');
                        if (!validateAndApplyTextChange(server, player, path, oldTxt, newTxt, false)) {
                            byte[] curBytes = oldTxt.getBytes(StandardCharsets.UTF_8);
                            StudioExplorerPacket.sendFileViewToClient(player, path, false, curBytes, "");
                            return;
                        }
                    }
                    if (target.getParent() != null) {
                        Files.createDirectories(target.getParent());
                    }
                    Files.write(target, fullBytes);
                    refreshAuthorizedDiskSnapshots();
                    if (path.equals("config.toml")) {
                        ScriptCraftConfig.reloadFromDisk();
                        StudioRooms.onConfigChange(server);
                    } else if (path.equalsIgnoreCase("variables/variables.json")) {
                        int reloaded = com.scriptcraft.script.variables.VariableStore.reloadPersistentFromDisk();
                        if (reloaded >= 0) {
                            com.scriptcraft.network.VariablesStudioPacket.sendSnapshot(player,
                                    "RAM synced (" + reloaded + ")");
                        }
                    } else if (path.startsWith("scripts/") && path.endsWith(".sc")) {
                        String scriptName = path.substring("scripts/".length());
                        if (!ScriptPaths.isDisabled(scriptName)) {
                            ScriptLoader.reloadOne(player.createCommandSourceStack(), scriptName);
                        }
                        broadcastScriptsAndLog(server);
                    } else if (path.startsWith("resources/") && server != null) {
                        String ex = action.extra() == null ? "" : action.extra();
                        if ("$anim_save".equals(ex)) {
                            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.invalidateCache();
                            ResourceSync.reloadAndPush(server);
                            clearResourcesDirty(server);
                            sendAnimationsList(player);
                        } else if (ex.startsWith("$anim_test:")) {
                            com.scriptcraft.script.runtime.PlayerAnimHitboxManager.invalidateCache();
                            ResourceSync.reloadAndPush(server);
                            clearResourcesDirty(server);
                            sendAnimationsList(player);
                            String[] parts = ex.split(":");
                            int viewMode = parts.length > 1 ? parseSafeInt(parts[1], 1) : 1;
                            float speed = parts.length > 2 ? parseSafeFloat(parts[2], 1.0f) : 1.0f;
                            String animId = relPathToAnimIdServer(path);
                            if (!animId.isEmpty()) {
                                com.scriptcraft.script.runtime.AnimationStateTracker.onPlayerPlay(player, animId, speed);
                                com.scriptcraft.script.runtime.PlayerAnimHitboxManager.onServerPlay(player, animId, speed);
                                var pkt = com.scriptcraft.network.PlayerAnimPacket.playWithMode(
                                        player.getUUID(), animId, viewMode, speed, 4);
                                for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
                                    ModNetwork.sendTo(sp, pkt);
                                }
                            }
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
            if ((oldPath.contains("/player_animation/") || newPath.contains("/player_animation/")) && server != null) {
                ResourceSync.reloadAndPush(server);
                clearResourcesDirty(server);
                sendAnimationsList(player);
            } else {
                markResourcesDirty(server);
            }
        }
        broadcastRename(server, oldPath, newPath);
        broadcastDirs(server);
    }

    private static int parseSafeInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static float parseSafeFloat(String s, float def) {
        try {
            return Float.parseFloat(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String relPathToAnimIdServer(String relPath) {
        if (relPath == null || relPath.isBlank()) return "";
        String norm = relPath.replace('\\', '/');
        String[] segs = norm.split("/");
        if (segs.length >= 5 && "resources".equals(segs[0]) && "assets".equals(segs[1])) {
            String ns = segs[2];
            StringBuilder sb = new StringBuilder();
            for (int i = 4; i < segs.length; i++) {
                if (!sb.isEmpty()) sb.append('/');
                sb.append(segs[i]);
            }
            String fn = sb.toString();
            if (fn.toLowerCase(Locale.ROOT).endsWith(".json")) {
                fn = fn.substring(0, fn.length() - 5);
            }
            return fn.isEmpty() ? "" : (ns + ":" + fn);
        }
        return "";
    }

    private static void handleBatchMoveOrCopy(MinecraftServer server, ServerPlayer player, String rawList, String rawDstDir, boolean move) {
        if (rawList == null || rawList.isBlank()) return;
        String dstDir = normalizeRel(rawDstDir);
        if (isInternalMeta(dstDir)) {
            Feedback.toPlayer(player, "studio.bad_name", dstDir);
            return;
        }
        if (!checkExplorerAllowed(player, dstDir, false)) {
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
                if (move) {
                    if (!checkExplorerAllowed(player, srcRel, true)) {
                        continue;
                    }
                } else {
                    if (!checkExplorerAllowed(player, srcRel, true)
                            || !checkViewAllowed(player, srcRel, true)
                            || !checkCopyAllowed(player, srcRel, true)) {
                        continue;
                    }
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
                refreshAuthorizedDiskSnapshots();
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
                if (!checkExplorerAllowed(player, rel, true)) {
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
        List<StudioExplorerPacket.RangeLockInfo> rangeLocks;
        synchronized (LOCKS) {
            locks = new ArrayList<>(LOCKS.values());
            rangeLocks = new ArrayList<>(RANGE_LOCKS.size());
            for (ServerRangeLock rl : RANGE_LOCKS) {
                rangeLocks.add(rl.toPacket());
            }
        }
        List<StudioExplorerPacket.TrashItem> trash;
        synchronized (TRASH) {
            trash = new ArrayList<>(TRASH.values());
        }
        trash.sort(Comparator.comparingLong(StudioExplorerPacket.TrashItem::deletedAt).reversed());
        boolean adminUnlock = StudioAccess.hasAdminUnlock(player);
        ModNetwork.sendTo(player, new StudioExplorerPacket.TreeSnapshot(
                items, locks, rangeLocks, trash, adminUnlock,
                com.scriptcraft.resources.ResourcePriorities.explorerPrioritiesMap()));
    }

    private static void handleSetResourcePriority(MinecraftServer server, ServerPlayer player, String relPath, String rawVal) {
        if (!com.scriptcraft.resources.ResourcePriorities.isEligibleExplorerPath(relPath)) {
            Feedback.toPlayer(player, "studio.bad_name", relPath);
            return;
        }
        int prio = 0;
        if (rawVal != null && !rawVal.isBlank()) {
            try {
                prio = Integer.parseInt(rawVal.strip());
            } catch (NumberFormatException ignored) {
                prio = 0;
            }
        }
        int applied = com.scriptcraft.resources.ResourcePriorities.setPriority(relPath, prio);
        com.scriptcraft.resources.ResourceIndex.rescan();
        broadcastTreeOnly(server);
        String ru = "ru".equals(com.scriptcraft.lang.Messages.language()) ? "ru" : "en";
        String msg = applied > 0
                ? ("ru".equals(ru) ? "§6★ Приоритет загрузки " + applied + ": §f" + relPath : "§6★ Download priority " + applied + ": §f" + relPath)
                : ("ru".equals(ru) ? "§7Приоритет загрузки сброшен: §f" + relPath : "§7Download priority cleared: §f" + relPath);
        ModNetwork.sendTo(player, new com.scriptcraft.network.NotifyPacket(msg));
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
        List<StudioExplorerPacket.RangeLockInfo> rangeLocks;
        synchronized (LOCKS) {
            locks = new ArrayList<>(LOCKS.values());
            rangeLocks = new ArrayList<>(RANGE_LOCKS.size());
            for (ServerRangeLock rl : RANGE_LOCKS) {
                rangeLocks.add(rl.toPacket());
            }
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
                        treeItems, locks, rangeLocks, trash, StudioAccess.hasAdminUnlock(p),
                        com.scriptcraft.resources.ResourcePriorities.explorerPrioritiesMap()));
            }
        }
    }

    /** Быстрая рассылка обновлённого слепка блокировок и диапазонов строк всем студийцам без лишнего пересканирования папок. */
    public static void broadcastTreeOnly(MinecraftServer server) {
        if (server == null) return;
        ensureLocksLoaded();
        ensureTrashLoaded();
        List<StudioExplorerPacket.TreeItem> treeItems = collectProjectTreeItems();
        List<StudioExplorerPacket.LockInfo> locks;
        List<StudioExplorerPacket.RangeLockInfo> rangeLocks;
        synchronized (LOCKS) {
            locks = new ArrayList<>(LOCKS.values());
            rangeLocks = new ArrayList<>(RANGE_LOCKS.size());
            for (ServerRangeLock rl : RANGE_LOCKS) {
                rangeLocks.add(rl.toPacket());
            }
        }
        List<StudioExplorerPacket.TrashItem> trash;
        synchronized (TRASH) {
            trash = new ArrayList<>(TRASH.values());
        }
        trash.sort(Comparator.comparingLong(StudioExplorerPacket.TrashItem::deletedAt).reversed());
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (StudioAccess.may(p)) {
                ModNetwork.sendTo(p, new StudioExplorerPacket.TreeSnapshot(
                        treeItems, locks, rangeLocks, trash, StudioAccess.hasAdminUnlock(p),
                        com.scriptcraft.resources.ResourcePriorities.explorerPrioritiesMap()));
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
