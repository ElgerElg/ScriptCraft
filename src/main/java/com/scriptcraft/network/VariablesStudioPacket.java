package com.scriptcraft.network;

import com.scriptcraft.studio.StudioAccess;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Живая синхронизация менеджера переменных Studio (v1.4.3) с RAM сервера ({@link VariableStore}):
 * просмотр постоянных и временных переменных, редактирование/смена типа, удаление веток {@code prefix::*},
 * ручное сохранение на диск, список и откат резервных копий {@code variables-*.json}.
 */
public final class VariablesStudioPacket {
    public static final byte OP_LIST = 0;
    public static final byte OP_SET = 1;
    public static final byte OP_DELETE = 2;
    public static final byte OP_DELETE_TREE = 3;
    public static final byte OP_RENAME = 4;
    public static final byte OP_SAVE_DISK = 5;
    public static final byte OP_CREATE_BACKUP = 6;
    public static final byte OP_RESTORE_BACKUP = 7;

    private VariablesStudioPacket() {
    }

    public static void sendSnapshot(ServerPlayer player, String status) {
        List<VariableStore.VarEntry> entries = VariableStore.snapshot();
        List<VariableStore.BackupEntry> backups = VariableStore.listBackups();
        ModNetwork.sendTo(player, new Response(
                entries, backups, status == null ? "" : status,
                VariableStore.persistentSize(), VariableStore.temporarySize()));
    }

    public record Request(byte op, String key, String arg1, String arg2) {
        public static void encode(Request p, FriendlyByteBuf buf) {
            buf.writeByte(p.op);
            buf.writeUtf(p.key == null ? "" : p.key, 512);
            buf.writeUtf(p.arg1 == null ? "" : p.arg1, 512);
            buf.writeUtf(p.arg2 == null ? "" : p.arg2, 32767);
        }

        public static Request decode(FriendlyByteBuf buf) {
            return new Request(buf.readByte(), buf.readUtf(512), buf.readUtf(512), buf.readUtf(32767));
        }

        public static void handle(Request p, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            ctx.get().setPacketHandled(true);
            if (player == null || !StudioAccess.allow(player)) {
                return;
            }
            String status = "";
            switch (p.op) {
                case OP_LIST -> status = "";
                case OP_SET -> {
                    VariableStore.setTyped(p.key, p.arg1, p.arg2);
                    status = "ok:set:" + p.key;
                }
                case OP_DELETE -> {
                    VariableStore.delete(p.key);
                    status = "ok:del:" + p.key;
                }
                case OP_DELETE_TREE -> {
                    int n = VariableStore.deleteSubtree(p.key);
                    status = "ok:tree:" + n;
                }
                case OP_RENAME -> {
                    boolean ok = VariableStore.rename(p.key, p.arg1);
                    status = ok ? ("ok:ren:" + p.arg1) : "err:rename";
                }
                case OP_SAVE_DISK -> {
                    VariableStore.save();
                    status = "ok:saved";
                }
                case OP_CREATE_BACKUP -> {
                    String name = VariableStore.createBackupNow();
                    status = name != null ? ("ok:backup:" + name) : "err:backup";
                }
                case OP_RESTORE_BACKUP -> {
                    int count = VariableStore.restoreBackup(p.key);
                    status = count >= 0 ? ("ok:restore:" + count) : "err:restore";
                }
                default -> {
                    return;
                }
            }
            sendSnapshot(player, status);
        }
    }

    public record Response(List<VariableStore.VarEntry> entries,
                           List<VariableStore.BackupEntry> backups,
                           String status,
                           int persistentCount,
                           int temporaryCount) {
        public static void encode(Response p, FriendlyByteBuf buf) {
            int maxEntries = Math.min(p.entries.size(), 12000);
            buf.writeVarInt(maxEntries);
            for (int i = 0; i < maxEntries; i++) {
                VariableStore.VarEntry e = p.entries.get(i);
                buf.writeUtf(e.name(), 512);
                buf.writeUtf(e.type(), 16);
                String v = e.value();
                if (v.length() > 8192) v = v.substring(0, 8192);
                buf.writeUtf(v, 8192);
                buf.writeBoolean(e.temporary());
            }
            int maxB = Math.min(p.backups.size(), 64);
            buf.writeVarInt(maxB);
            for (int i = 0; i < maxB; i++) {
                VariableStore.BackupEntry b = p.backups.get(i);
                buf.writeUtf(b.filename(), 128);
                buf.writeVarLong(b.sizeBytes());
                buf.writeVarInt(b.entryCount());
            }
            buf.writeUtf(p.status == null ? "" : p.status, 256);
            buf.writeVarInt(p.persistentCount);
            buf.writeVarInt(p.temporaryCount);
        }

        public static Response decode(FriendlyByteBuf buf) {
            int n = Math.max(0, Math.min(buf.readVarInt(), 12000));
            List<VariableStore.VarEntry> entries = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                entries.add(new VariableStore.VarEntry(
                        buf.readUtf(512), buf.readUtf(16), buf.readUtf(8192), buf.readBoolean()));
            }
            int bn = Math.max(0, Math.min(buf.readVarInt(), 64));
            List<VariableStore.BackupEntry> backups = new ArrayList<>(bn);
            for (int i = 0; i < bn; i++) {
                backups.add(new VariableStore.BackupEntry(
                        buf.readUtf(128), buf.readVarLong(), buf.readVarInt()));
            }
            String status = buf.readUtf(256);
            int pCnt = buf.readVarInt();
            int tCnt = buf.readVarInt();
            return new Response(entries, backups, status, pCnt, tCnt);
        }

        public static void handle(Response p, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().setPacketHandled(true);
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                    com.scriptcraft.client.StudioVariablesEditor.onServerSnapshot(p));
        }
    }
}
