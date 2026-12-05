package com.scriptcraft.network;

import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.ScriptPaths;
import com.scriptcraft.studio.StudioAccess;
import com.scriptcraft.studio.StudioRooms;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Удалить скрипт на сервере. Без права студии — уведомление. */
public record ScriptDeletePacket(String name) {
    public static void encode(ScriptDeletePacket packet, FriendlyByteBuf buf) {
        buf.writeUtf(packet.name, 200);
    }

    public static ScriptDeletePacket decode(FriendlyByteBuf buf) {
        return new ScriptDeletePacket(buf.readUtf(200));
    }

    public static void handle(ScriptDeletePacket packet, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (player == null || !StudioAccess.allow(player) || !ScriptPaths.contained(packet.name)) {
                return;
            }
            String rel = "scripts/" + com.scriptcraft.studio.StudioExplorer.normalizeRel(packet.name);
            if (!com.scriptcraft.studio.StudioExplorer.checkExplorerAllowed(player, rel, true)) {
                return;
            }
            try {
                if (com.scriptcraft.studio.StudioExplorer.moveToTrash(player.getServer(), player, rel)) {
                    StudioRooms.forget(player.getServer(), packet.name, player.getUUID());
                    ScriptLoader.reloadAll(player.createCommandSourceStack());
                    com.scriptcraft.lang.Feedback.toPlayer(player, "studio.trash.moved", rel);
                }
            } catch (java.io.IOException e) {
                if (ScriptLoader.removeScript(player.createCommandSourceStack(), packet.name) != 0) {
                    StudioRooms.forget(player.getServer(), packet.name, player.getUUID());
                }
            }
            com.scriptcraft.studio.StudioExplorer.broadcastScriptsAndLog(player.getServer());
            com.scriptcraft.studio.StudioExplorer.broadcastDirs(player.getServer());
        });
        ctx.get().setPacketHandled(true);
    }
}
