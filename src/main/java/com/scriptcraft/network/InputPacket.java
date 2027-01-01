package com.scriptcraft.network;

import com.scriptcraft.script.InputSync;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.runtime.ScriptEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.function.Supplier;

/** Клиент -> сервер: нажата слушаемая клавиша, открывается ванильное меню, перехвачен прыжок или вызвана функция кнопки экрана. */
public record InputPacket(byte kind, String name) {
    public static final byte KEY = 0;
    public static final byte OPEN = 1;
    public static final byte FUNC = 2;
    public static final byte KEY_RELEASE = 3;
    public static final byte KEY_HOLD = 4;
    public static final byte SCREEN_CLOSE = 5;
    public static final byte GUI_INPUT = 6;
    public static final byte GUI_SLIDER = 7;
    public static final byte GUI_TOGGLE = 8;
    public static final byte LEFT_CLICK = 9;
    public static final byte CLOSE = 10;
    public static final byte RIGHT_CLICK = 11;
    public static final byte GUI_DRAG_START = 12;
    public static final byte GUI_DRAG = 13;
    public static final byte GUI_DRAG_END = 14;
    public static final byte KEYBIND_PRESS = 15;
    public static final byte KEYBIND_RELEASE = 16;
    public static final byte KEYBIND_HOLD = 17;

    public static void encode(InputPacket packet, FriendlyByteBuf buf) {
        buf.writeByte(packet.kind);
        buf.writeUtf(packet.name, 1024);
    }

    public static InputPacket decode(FriendlyByteBuf buf) {
        return new InputPacket(buf.readByte(), buf.readUtf(1024));
    }

    public static void handle(InputPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        ctx.get().enqueueWork(() -> {
            if (player == null) {
                return;
            }
            String activeScreen = com.scriptcraft.screen.ScreenManager.activeScreen(player);
            String screenVal = activeScreen == null ? "none" : activeScreen;
            if (packet.kind == KEY && InputSync.watchesKey(packet.name)) {
                ScriptLoader.fireEvent(ScriptEvent.KEY, player, Map.of("key", packet.name, "screen", screenVal));
            } else if (packet.kind == KEY_RELEASE && InputSync.watchesRelease(packet.name)) {
                ScriptLoader.fireEvent(ScriptEvent.KEY_RELEASE, player, Map.of("key", packet.name, "screen", screenVal));
            } else if (packet.kind == KEY_HOLD && InputSync.watchesHold(packet.name)) {
                ScriptLoader.fireEvent(ScriptEvent.KEY_HOLD, player, Map.of("key", packet.name, "screen", screenVal));
            } else if (packet.kind == KEYBIND_PRESS || packet.kind == KEYBIND_RELEASE || packet.kind == KEYBIND_HOLD) {
                com.scriptcraft.script.runtime.KeybindManager.handleKeybindPacket(player, packet.kind, packet.name, screenVal);
            } else if (packet.kind == SCREEN_CLOSE) {
                com.scriptcraft.screen.ScreenManager.onClientClosed(player, packet.name);
            } else if (packet.kind == GUI_INPUT || packet.kind == GUI_SLIDER || packet.kind == GUI_TOGGLE) {
                if (com.scriptcraft.screen.ScreenManager.activeScreen(player) != null) {
                    com.scriptcraft.screen.ScreenManager.onClientControl(player, packet.kind, packet.name);
                } else {
                    // Элемент управления на оверлее поверх ванильного меню: "id\0val\0overlayId"
                    String[] parts = packet.name.split("\0", 3);
                    if (parts.length >= 2) {
                        String elId = parts[0];
                        String elVal = parts[1];
                        String ovId = parts.length >= 3 ? parts[2] : "vanilla_overlay";
                        ScriptLoader.fireEvent(ScriptEvent.GUI_CHANGE, player,
                                Map.of("element", elId, "value", elVal, "screen", ovId));
                    }
                }
            } else if (packet.kind == GUI_DRAG_START || packet.kind == GUI_DRAG || packet.kind == GUI_DRAG_END) {
                com.scriptcraft.screen.ScreenManager.onClientDrag(player, packet.kind, packet.name);
            } else if (packet.kind == OPEN && packet.name.startsWith("$") && !InputSync.watchesMenu(packet.name)) {
                com.scriptcraft.script.InputPolicy.attempted(player, packet.name);
            } else if (packet.kind == OPEN) {
                com.scriptcraft.screen.VanillaOverlayManager.onVanillaMenuOpened(player, packet.name);
                if (InputSync.watchesMenu(packet.name)) {
                    ScriptLoader.fireEvent(ScriptEvent.OPEN, player, Map.of("menu", packet.name));
                }
            } else if (packet.kind == CLOSE) {
                com.scriptcraft.screen.VanillaOverlayManager.onVanillaMenuClosed(player, packet.name);
                if (InputSync.watchesClose(packet.name)) {
                    ScriptLoader.fireEvent(ScriptEvent.CLOSE, player, Map.of("menu", packet.name));
                }
            } else if (packet.kind == LEFT_CLICK && InputSync.watchesMenu(InputSync.LEFT_CLICK_TOKEN)) {
                com.scriptcraft.event.ServerEvents.handleClientLeftClick(player, packet.name);
            } else if (packet.kind == RIGHT_CLICK && InputSync.watchesMenu(InputSync.RIGHT_CLICK_TOKEN)) {
                com.scriptcraft.event.ServerEvents.handleClientRightClick(player, packet.name);
            } else if (packet.kind == FUNC && InputSync.mayRunScreenFunc(player, packet.name)) {
                ScriptLoader.runScreenFunction(player, packet.name);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
