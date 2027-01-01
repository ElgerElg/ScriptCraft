package com.scriptcraft.network;

import com.scriptcraft.studio.StudioAccess;
import com.scriptcraft.studio.StudioExplorer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Пакеты проводника студии (папка scriptcraft/, картинки, загрузка файлов, присутствие редакторов). */
public final class StudioExplorerPacket {
    private static final int C2S_CHUNK_BYTES = 20_000;
    private static final int S2C_CHUNK_BYTES = 512_000;
    private static final Map<String, ByteArrayOutputStream> CLIENT_FILE_CHUNKS = new ConcurrentHashMap<>();

    private StudioExplorerPacket() {
    }

    public static void clearClientBuffers() {
        CLIENT_FILE_CHUNKS.clear();
    }

    public static final int PERM_VIEW = 1;
    public static final int PERM_COPY = 2;
    public static final int PERM_EDIT = 4;
    public static final int PERM_EXPLORER = 8;
    public static final int PERM_ALL = PERM_VIEW | PERM_COPY | PERM_EDIT | PERM_EXPLORER;

    public enum Kind {
        LIST, MKDIR, DELETE, RENAME, TOGGLE_SCRIPT, READ_FILE, WRITE_FILE, WRITE_FILE_PART,
        MOVE_BATCH, COPY_BATCH, DELETE_BATCH,
        LOCK_TOGGLE, LOCK_PERMS, RANGE_LOCK_TOGGLE, TRASH_RESTORE, TRASH_DELETE, TREE_SYNC,
        SET_RESOURCE_PRIORITY
    }

    /** Безопасная отправка файла любого размера (до StudioExplorer.MAX_FILE_BYTES) с клиента на сервер кусками <= 20 КБ. */
    public static void sendWriteFileToServer(String path, String extra, byte[] data) {
        byte[] bytes = data == null ? new byte[0] : data;
        if (bytes.length <= C2S_CHUNK_BYTES) {
            ModNetwork.sendToServer(new Action(Kind.WRITE_FILE, path, extra, bytes));
            return;
        }
        int offset = 0;
        while (offset < bytes.length) {
            int end = Math.min(bytes.length, offset + C2S_CHUNK_BYTES);
            byte[] slice = Arrays.copyOfRange(bytes, offset, end);
            boolean last = (end >= bytes.length);
            if (last) {
                ModNetwork.sendToServer(new Action(Kind.WRITE_FILE, path, extra, slice));
            } else {
                String partTag = offset == 0 ? "$reset" : "";
                ModNetwork.sendToServer(new Action(Kind.WRITE_FILE_PART, path, partTag, slice));
            }
            offset = end;
        }
    }

    /** Безопасная отправка файла любого размера с сервера клиенту кусками <= 512 КБ. */
    public static void sendFileViewToClient(ServerPlayer player, String path, boolean binary, byte[] data, String renamedFrom) {
        if (player == null) return;
        byte[] bytes = data == null ? new byte[0] : data;
        if (bytes.length <= S2C_CHUNK_BYTES) {
            ModNetwork.sendTo(player, new FileView(path, binary, bytes, renamedFrom, 0, 1));
            return;
        }
        int total = (bytes.length + S2C_CHUNK_BYTES - 1) / S2C_CHUNK_BYTES;
        for (int i = 0; i < total; i++) {
            int from = i * S2C_CHUNK_BYTES;
            int to = Math.min(bytes.length, from + S2C_CHUNK_BYTES);
            byte[] slice = Arrays.copyOfRange(bytes, from, to);
            ModNetwork.sendTo(player, new FileView(path, binary, slice, renamedFrom, i, total));
        }
    }

    public record Entry(String name, boolean dir, long size) {
    }

    public record ActiveEditor(UUID id, String name, String path) {
    }

    /**
     * Живое присутствие и намерение разработчика в проводнике Studio:
     * в какой папке сидит, какой файл открыт, что выделил и что прямо сейчас тянет/перемещает/переименовывает.
     */
    public record PeerPresence(
            UUID id,
            String name,
            int color,
            String currentDir,
            String activeFile,
            String selectedCsv,
            String intentKind,
            String intentSource,
            String intentTarget
    ) {
    }

    /** Клиент -> сервер: обновление живого состояния проводника (или active == false при закрытии Studio). */
    public record PresenceUpdate(
            boolean active,
            int color,
            String currentDir,
            String activeFile,
            String selectedCsv,
            String intentKind,
            String intentSource,
            String intentTarget
    ) {
        public static void encode(PresenceUpdate p, FriendlyByteBuf buf) {
            buf.writeBoolean(p.active);
            buf.writeInt(p.color);
            buf.writeUtf(p.currentDir == null ? "" : p.currentDir, 256);
            buf.writeUtf(p.activeFile == null ? "" : p.activeFile, 256);
            buf.writeUtf(p.selectedCsv == null ? "" : p.selectedCsv, 1024);
            buf.writeUtf(p.intentKind == null ? "" : p.intentKind, 32);
            buf.writeUtf(p.intentSource == null ? "" : p.intentSource, 256);
            buf.writeUtf(p.intentTarget == null ? "" : p.intentTarget, 256);
        }

        public static PresenceUpdate decode(FriendlyByteBuf buf) {
            return new PresenceUpdate(
                    buf.readBoolean(),
                    buf.readInt(),
                    buf.readUtf(256),
                    buf.readUtf(256),
                    buf.readUtf(1024),
                    buf.readUtf(32),
                    buf.readUtf(256),
                    buf.readUtf(256)
            );
        }

        public static void handle(PresenceUpdate packet, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (player == null || !StudioAccess.may(player)) {
                    return;
                }
                StudioExplorer.updatePresence(player, packet);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /** Сервер -> клиент: список всех разработчиков в Studio и их действий в проводнике в реальном времени. */
    public record PresenceList(List<PeerPresence> peers) {
        public static void encode(PresenceList p, FriendlyByteBuf buf) {
            buf.writeVarInt(p.peers.size());
            for (PeerPresence pr : p.peers) {
                buf.writeUUID(pr.id);
                buf.writeUtf(pr.name == null ? "" : pr.name, 64);
                buf.writeInt(pr.color);
                buf.writeUtf(pr.currentDir == null ? "" : pr.currentDir, 256);
                buf.writeUtf(pr.activeFile == null ? "" : pr.activeFile, 256);
                buf.writeUtf(pr.selectedCsv == null ? "" : pr.selectedCsv, 1024);
                buf.writeUtf(pr.intentKind == null ? "" : pr.intentKind, 32);
                buf.writeUtf(pr.intentSource == null ? "" : pr.intentSource, 256);
                buf.writeUtf(pr.intentTarget == null ? "" : pr.intentTarget, 256);
            }
        }

        public static PresenceList decode(FriendlyByteBuf buf) {
            int n = Math.min(64, Math.max(0, buf.readVarInt()));
            List<PeerPresence> list = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new PeerPresence(
                        buf.readUUID(),
                        buf.readUtf(64),
                        buf.readInt(),
                        buf.readUtf(256),
                        buf.readUtf(256),
                        buf.readUtf(1024),
                        buf.readUtf(32),
                        buf.readUtf(256),
                        buf.readUtf(256)
                ));
            }
            return new PresenceList(list);
        }

        public static void handle(PresenceList packet, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() ->
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                            com.scriptcraft.client.ClientPacketHandler.studioExplorerPresence(packet)));
            ctx.get().setPacketHandled(true);
        }
    }

    public record TreeItem(String path, boolean dir, long size, long modifiedMs) {
    }

    public record LockInfo(String path, UUID ownerId, String ownerName, long lockedAt, int perms) {
        public LockInfo(String path, UUID ownerId, String ownerName, long lockedAt) {
            this(path, ownerId, ownerName, lockedAt, 0);
        }

        public boolean hasPerm(int perm) {
            return (perms & perm) != 0;
        }

        public boolean canView() {
            return hasPerm(PERM_VIEW);
        }

        public boolean canCopy() {
            return hasPerm(PERM_COPY);
        }

        public boolean canEdit() {
            return hasPerm(PERM_EDIT);
        }

        public boolean canExplorer() {
            return hasPerm(PERM_EXPLORER);
        }
    }

    public record RangeLockInfo(String id, String path, int startLine, int endLine, UUID ownerId, String ownerName, long lockedAt) {
    }

    public record TrashItem(String id, String origPath, boolean dir, long deletedAt, String deletedBy, long size) {
    }

    /** Сервер -> клиент: полный слепок дерева проекта scriptcraft/, блокировок (файлов, папок и полей), корзины (.trash/) и приоритетов ресурсов. */
    public record TreeSnapshot(List<TreeItem> items, List<LockInfo> locks, List<RangeLockInfo> rangeLocks,
                               List<TrashItem> trash, boolean canAdminUnlock, Map<String, Integer> resourcePriorities) {
        public TreeSnapshot(List<TreeItem> items, List<LockInfo> locks, List<RangeLockInfo> rangeLocks,
                            List<TrashItem> trash, boolean canAdminUnlock) {
            this(items, locks, rangeLocks, trash, canAdminUnlock, Map.of());
        }

        public TreeSnapshot(List<TreeItem> items, List<LockInfo> locks, List<TrashItem> trash, boolean canAdminUnlock) {
            this(items, locks, List.of(), trash, canAdminUnlock, Map.of());
        }

        public static void encode(TreeSnapshot p, FriendlyByteBuf buf) {
            buf.writeVarInt(p.items.size());
            for (TreeItem it : p.items) {
                buf.writeUtf(it.path == null ? "" : it.path, 300);
                buf.writeBoolean(it.dir);
                buf.writeVarLong(Math.max(0L, it.size));
                buf.writeLong(it.modifiedMs);
            }
            buf.writeVarInt(p.locks.size());
            for (LockInfo lk : p.locks) {
                buf.writeUtf(lk.path == null ? "" : lk.path, 300);
                buf.writeUUID(lk.ownerId);
                buf.writeUtf(lk.ownerName == null ? "" : lk.ownerName, 64);
                buf.writeLong(lk.lockedAt);
                buf.writeVarInt(lk.perms);
            }
            List<RangeLockInfo> rLocks = p.rangeLocks == null ? List.of() : p.rangeLocks;
            buf.writeVarInt(rLocks.size());
            for (RangeLockInfo rl : rLocks) {
                buf.writeUtf(rl.id == null ? "" : rl.id, 64);
                buf.writeUtf(rl.path == null ? "" : rl.path, 300);
                buf.writeVarInt(Math.max(0, rl.startLine));
                buf.writeVarInt(Math.max(0, rl.endLine));
                buf.writeUUID(rl.ownerId);
                buf.writeUtf(rl.ownerName == null ? "" : rl.ownerName, 64);
                buf.writeLong(rl.lockedAt);
            }
            buf.writeVarInt(p.trash.size());
            for (TrashItem tr : p.trash) {
                buf.writeUtf(tr.id == null ? "" : tr.id, 120);
                buf.writeUtf(tr.origPath == null ? "" : tr.origPath, 300);
                buf.writeBoolean(tr.dir);
                buf.writeLong(tr.deletedAt);
                buf.writeUtf(tr.deletedBy == null ? "" : tr.deletedBy, 64);
                buf.writeVarLong(Math.max(0L, tr.size));
            }
            buf.writeBoolean(p.canAdminUnlock);
            Map<String, Integer> prios = p.resourcePriorities == null ? Map.of() : p.resourcePriorities;
            buf.writeVarInt(prios.size());
            for (Map.Entry<String, Integer> pe : prios.entrySet()) {
                buf.writeUtf(pe.getKey() == null ? "" : pe.getKey(), 300);
                buf.writeVarInt(pe.getValue() == null ? 0 : Math.max(0, pe.getValue()));
            }
        }

        public static TreeSnapshot decode(FriendlyByteBuf buf) {
            int nItems = Math.min(4000, Math.max(0, buf.readVarInt()));
            List<TreeItem> items = new ArrayList<>(nItems);
            for (int i = 0; i < nItems; i++) {
                items.add(new TreeItem(buf.readUtf(300), buf.readBoolean(), buf.readVarLong(), buf.readLong()));
            }
            int nLocks = Math.min(500, Math.max(0, buf.readVarInt()));
            List<LockInfo> locks = new ArrayList<>(nLocks);
            for (int i = 0; i < nLocks; i++) {
                locks.add(new LockInfo(buf.readUtf(300), buf.readUUID(), buf.readUtf(64), buf.readLong(), buf.readVarInt()));
            }
            int nRanges = Math.min(1000, Math.max(0, buf.readVarInt()));
            List<RangeLockInfo> rangeLocks = new ArrayList<>(nRanges);
            for (int i = 0; i < nRanges; i++) {
                rangeLocks.add(new RangeLockInfo(
                        buf.readUtf(64), buf.readUtf(300),
                        buf.readVarInt(), buf.readVarInt(),
                        buf.readUUID(), buf.readUtf(64), buf.readLong()));
            }
            int nTrash = Math.min(500, Math.max(0, buf.readVarInt()));
            List<TrashItem> trash = new ArrayList<>(nTrash);
            for (int i = 0; i < nTrash; i++) {
                trash.add(new TrashItem(buf.readUtf(120), buf.readUtf(300), buf.readBoolean(),
                        buf.readLong(), buf.readUtf(64), buf.readVarLong()));
            }
            boolean adminUnlock = buf.readBoolean();
            Map<String, Integer> prios = new java.util.LinkedHashMap<>();
            if (buf.isReadable()) {
                int nPrios = Math.min(2000, Math.max(0, buf.readVarInt()));
                for (int i = 0; i < nPrios; i++) {
                    String pk = buf.readUtf(300);
                    int pv = buf.readVarInt();
                    if (!pk.isEmpty() && pv > 0) {
                        prios.put(pk, pv);
                    }
                }
            }
            return new TreeSnapshot(items, locks, rangeLocks, trash, adminUnlock, prios);
        }

        public static void handle(TreeSnapshot packet, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() ->
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                            com.scriptcraft.client.ClientPacketHandler.studioExplorerTree(packet)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** Клиент -> сервер: действие в проводнике. */
    public record Action(Kind kind, String path, String extra, byte[] data) {
        public Action(Kind kind, String path, String extra) {
            this(kind, path, extra, new byte[0]);
        }

        public static void encode(Action p, FriendlyByteBuf buf) {
            buf.writeEnum(p.kind);
            buf.writeUtf(p.path == null ? "" : p.path, 32767);
            buf.writeUtf(p.extra == null ? "" : p.extra, 32767);
            byte[] bytes = p.data == null ? new byte[0] : p.data;
            buf.writeByteArray(bytes);
        }

        public static Action decode(FriendlyByteBuf buf) {
            return new Action(buf.readEnum(Kind.class), buf.readUtf(32767), buf.readUtf(32767),
                    buf.readByteArray(StudioExplorer.MAX_FILE_BYTES + 1024));
        }

        public static void handle(Action packet, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().enqueueWork(() -> {
                if (player == null) {
                    return;
                }
                if (!StudioAccess.allow(player)) {
                    if (packet.kind == Kind.READ_FILE) {
                        ModNetwork.sendTo(player, new FileView(packet.path, false, new byte[0], "$read_error", 0, 1));
                    }
                    return;
                }
                StudioExplorer.handle(player, packet);
            });
            ctx.get().setPacketHandled(true);
        }
    }

    /** Сервер -> клиент: список файлов текущей папки + кто какой файл сейчас правит. */
    public record DirView(String dir, List<Entry> entries, List<ActiveEditor> editors) {
        public static void encode(DirView p, FriendlyByteBuf buf) {
            buf.writeUtf(p.dir == null ? "" : p.dir, 300);
            buf.writeVarInt(p.entries.size());
            for (Entry e : p.entries) {
                buf.writeUtf(e.name, 200);
                buf.writeBoolean(e.dir);
                buf.writeLong(e.size);
            }
            buf.writeVarInt(p.editors.size());
            for (ActiveEditor ed : p.editors) {
                buf.writeUUID(ed.id);
                buf.writeUtf(ed.name, 64);
                buf.writeUtf(ed.path, 300);
            }
        }

        public static DirView decode(FriendlyByteBuf buf) {
            String dir = buf.readUtf(300);
            int ec = buf.readVarInt();
            List<Entry> entries = new ArrayList<>();
            for (int i = 0; i < ec && i < 500; i++) {
                entries.add(new Entry(buf.readUtf(200), buf.readBoolean(), buf.readLong()));
            }
            int pc = buf.readVarInt();
            List<ActiveEditor> editors = new ArrayList<>();
            for (int i = 0; i < pc && i < 64; i++) {
                editors.add(new ActiveEditor(buf.readUUID(), buf.readUtf(64), buf.readUtf(300)));
            }
            return new DirView(dir, entries, editors);
        }

        public static void handle(DirView packet, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() ->
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                            com.scriptcraft.client.ClientPacketHandler.studioExplorerDir(packet)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** Сервер -> клиент: содержимое файла (текст или картинка) либо уведомление о переименовании/удалении. */
    public record FileView(String path, boolean binary, byte[] data, String renamedFrom, int partIndex, int partTotal) {
        public FileView(String path, boolean binary, byte[] data, String renamedFrom) {
            this(path, binary, data, renamedFrom, 0, 1);
        }

        public static void encode(FileView p, FriendlyByteBuf buf) {
            buf.writeUtf(p.path == null ? "" : p.path, 300);
            buf.writeBoolean(p.binary);
            buf.writeByteArray(p.data == null ? new byte[0] : p.data);
            buf.writeUtf(p.renamedFrom == null ? "" : p.renamedFrom, 300);
            buf.writeVarInt(p.partIndex);
            buf.writeVarInt(p.partTotal);
        }

        public static FileView decode(FriendlyByteBuf buf) {
            return new FileView(buf.readUtf(300), buf.readBoolean(),
                    buf.readByteArray(StudioExplorer.MAX_FILE_BYTES + 1024), buf.readUtf(300),
                    buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(FileView packet, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() ->
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                        int total = Math.max(1, packet.partTotal);
                        String key = (packet.renamedFrom == null ? "" : packet.renamedFrom) + ":" + packet.path;
                        if (total > 1) {
                            if (packet.partIndex <= 0) {
                                CLIENT_FILE_CHUNKS.put(key, new ByteArrayOutputStream(packet.data.length * Math.min(total, 8)));
                            }
                            ByteArrayOutputStream baos = CLIENT_FILE_CHUNKS.get(key);
                            if (baos == null) {
                                return;
                            }
                            if (baos.size() + packet.data.length <= StudioExplorer.MAX_FILE_BYTES) {
                                baos.write(packet.data, 0, packet.data.length);
                            } else {
                                CLIENT_FILE_CHUNKS.remove(key);
                                return;
                            }
                            if (packet.partIndex + 1 < total) {
                                return;
                            }
                            CLIENT_FILE_CHUNKS.remove(key);
                            FileView assembled = new FileView(packet.path, packet.binary, baos.toByteArray(), packet.renamedFrom, 0, 1);
                            com.scriptcraft.client.ClientPacketHandler.studioExplorerFile(assembled);
                            return;
                        }
                        CLIENT_FILE_CHUNKS.remove(key);
                        com.scriptcraft.client.ClientPacketHandler.studioExplorerFile(packet);
                    }));
            ctx.get().setPacketHandled(true);
        }
    }
}
