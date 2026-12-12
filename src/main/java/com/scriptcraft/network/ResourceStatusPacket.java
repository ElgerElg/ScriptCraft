package com.scriptcraft.network;

import com.scriptcraft.script.runtime.ResourceStateTracker;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Клиент -> сервер: телеметрия скачивания ресурсов ScriptCraft и перезагрузки ресурспаков Minecraft.
 * Обновляет {@link ResourceStateTracker} и запускает события скриптов:
 * {@code on resource download start/progress/finish} и {@code on resource reload start/progress/finish}.
 */
public record ResourceStatusPacket(
        byte action,
        float percent,
        int doneFiles,
        int totalFiles,
        long doneBytes,
        long totalBytes,
        String currentFile,
        String source
) {
    public static final byte DOWNLOAD_START = 1;
    public static final byte DOWNLOAD_PROGRESS = 2;
    public static final byte DOWNLOAD_FINISH = 3;
    public static final byte CACHE_UP_TO_DATE = 4;
    public static final byte RELOAD_START = 5;
    public static final byte RELOAD_PROGRESS = 6;
    public static final byte RELOAD_FINISH = 7;

    public static final int MAX_STR = 256;

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(action);
        buf.writeFloat(percent);
        buf.writeVarInt(Math.max(0, doneFiles));
        buf.writeVarInt(Math.max(0, totalFiles));
        buf.writeVarLong(Math.max(0L, doneBytes));
        buf.writeVarLong(Math.max(0L, totalBytes));
        buf.writeUtf(currentFile == null ? "" : truncate(currentFile, MAX_STR), MAX_STR);
        buf.writeUtf(source == null ? "" : truncate(source, 32), 32);
    }

    public static ResourceStatusPacket decode(FriendlyByteBuf buf) {
        byte act = buf.readByte();
        float pct = buf.readFloat();
        int done = Math.max(0, buf.readVarInt());
        int total = Math.max(0, buf.readVarInt());
        long dBytes = Math.max(0L, buf.readVarLong());
        long tBytes = Math.max(0L, buf.readVarLong());
        String file = buf.readUtf(MAX_STR);
        String src = buf.readUtf(32);
        return new ResourceStatusPacket(act, pct, done, total, dBytes, tBytes, file, src);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            ResourceStateTracker.handleClientStatus(player, this);
        }
        ctx.get().setPacketHandled(true);
    }
}
