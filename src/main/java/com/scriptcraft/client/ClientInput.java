package com.scriptcraft.client;

import com.scriptcraft.network.InputSyncPacket;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.HashSet;
import java.util.Set;

/** Что клиент должен присылать на сервер. Пусто, пока не пришёл пакет и после выхода. */
@OnlyIn(Dist.CLIENT)
public final class ClientInput {
    private static Set<String> keys = Set.of();
    private static Set<String> releaseKeys = Set.of();
    private static Set<String> holdKeys = Set.of();
    private static Set<String> menus = Set.of();
    private static Set<String> cancel = Set.of();

    private static final java.util.Map<Integer,String> held = new java.util.HashMap<>();

    public static void track(int key, String name, boolean down) {
        if (down && watchesHold(name)) held.put(key, name);
        else held.remove(key);
    }

    public static void tickHeld(net.minecraft.client.Minecraft mc) {
        if (mc.player == null || mc.screen != null || !mc.isWindowActive()) {
            held.clear();
            return;
        }
        held.entrySet().removeIf(e -> !watchesHold(e.getValue()) ||
                !com.mojang.blaze3d.platform.InputConstants.isKeyDown(mc.getWindow().getWindow(), e.getKey()));
        for (String name : held.values())
            com.scriptcraft.network.ModNetwork.sendToServer(new com.scriptcraft.network.InputPacket(
                    com.scriptcraft.network.InputPacket.KEY_HOLD, name));
    }

    private static final java.util.Map<String,Integer> lastAttempt = new java.util.HashMap<>();

    public static void attempt(String token) {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        if (p == null || !cancel.contains(token)) return;
        Integer last = lastAttempt.get(token);
        if (last != null && p.tickCount >= last && p.tickCount - last < 5) return;
        lastAttempt.put(token, p.tickCount);
        com.scriptcraft.network.ModNetwork.sendToServer(new com.scriptcraft.network.InputPacket(
                com.scriptcraft.network.InputPacket.OPEN, token));
    }

    public static boolean suppress(net.minecraft.client.KeyMapping mapping) {
        if (net.minecraft.client.Minecraft.getInstance().screen != null) return false;
        if (ClientCameraEffects.shouldSuppressVanillaKey(mapping)) return true;
        if (cancel.isEmpty()) return false;
        var key = mapping.getKey();
        if (key.getType() != com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM) return false;
        String name = ClientKeys.name(key.getValue());
        return name != null && cancel.contains("$key:" + name);
    }

    private ClientInput() {
    }

    public static void apply(InputSyncPacket packet) {
        Set<String> press = new HashSet<>();
        Set<String> rel = new HashSet<>();
        Set<String> hold = new HashSet<>();
        for (String k : packet.keys()) {
            if (k.startsWith("^")) {
                rel.add(k.substring(1));
            } else if (k.startsWith("~")) {
                hold.add(k.substring(1));
            } else {
                press.add(k);
            }
        }
        keys = Set.copyOf(press);
        releaseKeys = Set.copyOf(rel);
        holdKeys = Set.copyOf(hold);
        menus = new HashSet<>(packet.menus());
        cancel = new HashSet<>(packet.cancel());
        var p = net.minecraft.client.Minecraft.getInstance().player;
        if ((cancel.remove("$stopSprint") || cancels("$sprint")) && p != null && p.isSprinting()) p.setSprinting(false);
    }

    public static void reset() {
        lastAttempt.clear();
        held.clear();
        keys = Set.of();
        releaseKeys = Set.of();
        holdKeys = Set.of();
        menus = Set.of();
        cancel = Set.of();
    }

    public static boolean watchesKey(String name) {
        return keys.contains(name) || keys.contains("any");
    }

    public static boolean watchesRelease(String name) {
        return releaseKeys.contains(name) || releaseKeys.contains("any");
    }

    public static boolean watchesHold(String name) {
        return holdKeys.contains(name) || holdKeys.contains("any");
    }

    public static boolean watchesMenu(String name) {
        return menus.contains(name);
    }

    public static boolean cancels(String name) {
        return cancel.contains(name);
    }
}
