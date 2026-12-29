package com.scriptcraft.network;

import com.scriptcraft.client.ClientVanillaOverlays;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.VanillaOverlayManager.OverlayEntry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Сервер -> клиент: синхронизация кастомных GUI-оверлеев поверх ванильных меню (инвентарь, ESC, сундук и т.д.). */
public record VanillaOverlayPacket(Op op, String menu, String id, List<OverlayEntry> entries) {
    public enum Op {
        UPSERT, REMOVE, CLEAR_MENU, CLEAR_ALL, SYNC_ALL
    }

    public static VanillaOverlayPacket upsert(OverlayEntry e) {
        return new VanillaOverlayPacket(Op.UPSERT, e.menu(), e.id(), List.of(e));
    }

    public static VanillaOverlayPacket remove(String menu, String id) {
        return new VanillaOverlayPacket(Op.REMOVE, menu, id, List.of());
    }

    public static VanillaOverlayPacket clearMenu(String menu) {
        return new VanillaOverlayPacket(Op.CLEAR_MENU, menu, "", List.of());
    }

    public static VanillaOverlayPacket clearAll() {
        return new VanillaOverlayPacket(Op.CLEAR_ALL, "", "", List.of());
    }

    public static VanillaOverlayPacket syncAll(List<OverlayEntry> all) {
        return new VanillaOverlayPacket(Op.SYNC_ALL, "", "", all);
    }

    public static void encode(VanillaOverlayPacket msg, FriendlyByteBuf buf) {
        buf.writeEnum(msg.op);
        buf.writeUtf(msg.menu == null ? "" : msg.menu);
        buf.writeUtf(msg.id == null ? "" : msg.id);
        buf.writeVarInt(msg.entries.size());
        for (OverlayEntry e : msg.entries) {
            buf.writeUtf(e.id());
            buf.writeUtf(e.menu());
            buf.writeBoolean(e.persistent());
            buf.writeVarInt(e.elements().size());
            for (ScreenElement el : e.elements()) {
                ScreenElement.write(el, buf);
            }
        }
    }

    public static VanillaOverlayPacket decode(FriendlyByteBuf buf) {
        Op op = buf.readEnum(Op.class);
        String menu = buf.readUtf();
        String id = buf.readUtf();
        int n = Math.max(0, Math.min(256, buf.readVarInt()));
        List<OverlayEntry> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String eid = buf.readUtf();
            String emenu = buf.readUtf();
            boolean pers = buf.readBoolean();
            int en = Math.max(0, Math.min(512, buf.readVarInt()));
            List<ScreenElement> els = new ArrayList<>(en);
            for (int j = 0; j < en; j++) {
                els.add(ScreenElement.read(buf));
            }
            list.add(new OverlayEntry(eid, emenu, pers, els));
        }
        return new VanillaOverlayPacket(op, menu, id, list);
    }

    public static void handle(VanillaOverlayPacket msg, Supplier<NetworkEvent.Context> ctx) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientVanillaOverlays.handlePacket(msg));
        ctx.get().setPacketHandled(true);
    }
}
