package com.scriptcraft.script.runtime;

import com.scriptcraft.network.ClientKeybindSyncPacket;
import com.scriptcraft.network.InputPacket;
import com.scriptcraft.network.KeybindDefsPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.script.ScriptLoader;
import com.scriptcraft.script.engine.ScriptProgram;
import com.scriptcraft.script.parser.EventHandler;
import com.scriptcraft.script.parser.KeybindDefinition;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Серверный менеджер пользовательских привязок клавиш ({@code define keybind}) и живой таблицы
 * всех клиентских биндов каждого игрока (ванильных, модовых и кастомных).
 */
public final class KeybindManager {
    public record KeyInfo(String id, String display, String shortName, String code) {}

    private static volatile List<KeybindDefsPacket.Entry> cachedEntries = List.of();
    private static volatile Set<String> watchPress = Set.of();
    private static volatile Set<String> watchRelease = Set.of();
    private static volatile Set<String> watchHold = Set.of();

    /** Живые бинды каждого игрока: UUID -> (exactLowerId -> KeyInfo). */
    private static final Map<UUID, Map<String, KeyInfo>> PLAYER_BINDS = new ConcurrentHashMap<>();
    /** Оригинальный упорядоченный список ID всех keybind-ов клиента (для all keybinds of player). */
    private static final Map<UUID, List<String>> PLAYER_BIND_IDS = new ConcurrentHashMap<>();
    /** Удерживаемые в данный момент кастомные keybind-ы (для проверки is pressing keybind). */
    private static final Map<UUID, Set<String>> HELD_KEYBINDS = new ConcurrentHashMap<>();

    private KeybindManager() {
    }

    public static void sync(MinecraftServer server) {
        ScriptProgram program = ScriptLoader.getProgram();
        Map<String, KeybindDefinition> defs = program.keybinds();

        Set<String> wp = new HashSet<>();
        Set<String> wr = new HashSet<>();
        Set<String> wh = new HashSet<>();
        collectWatch(program.eventHandlers(ScriptEvent.KEYBIND_PRESS), wp);
        collectWatch(program.eventHandlers(ScriptEvent.KEYBIND_RELEASE), wr);
        collectWatch(program.eventHandlers(ScriptEvent.KEYBIND_HOLD), wh);

        watchPress = Set.copyOf(wp);
        watchRelease = Set.copyOf(wr);
        watchHold = Set.copyOf(wh);

        boolean anyPress = wp.contains("any") || wp.contains("*");
        boolean anyRel = wr.contains("any") || wr.contains("*");
        boolean anyHold = wh.contains("any") || wh.contains("*");

        List<KeybindDefsPacket.Entry> list = new ArrayList<>(defs.size());
        for (KeybindDefinition d : defs.values()) {
            String low = d.id().toLowerCase(Locale.ROOT);
            list.add(new KeybindDefsPacket.Entry(
                    d.id(),
                    d.name(),
                    d.category(),
                    d.defaultKey(),
                    d.allowInGui(),
                    anyPress || wp.contains(low),
                    anyRel || wr.contains(low),
                    anyHold || wh.contains(low)
            ));
        }
        cachedEntries = List.copyOf(list);
        KeybindDefsPacket pkt = new KeybindDefsPacket(cachedEntries);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ModNetwork.sendTo(p, pkt);
        }
    }

    private static void collectWatch(List<EventHandler> handlers, Set<String> out) {
        for (EventHandler h : handlers) {
            if (h.filter() == null || h.filter().isBlank()) {
                out.add("any");
            } else {
                String f = h.filter().strip().toLowerCase(Locale.ROOT);
                int at = f.indexOf('@');
                out.add(at >= 0 ? f.substring(0, at) : f);
            }
        }
    }

    public static void onLogin(ServerPlayer player) {
        if (player != null) {
            ModNetwork.sendTo(player, new KeybindDefsPacket(cachedEntries));
        }
    }

    public static void onQuit(UUID uuid) {
        if (uuid != null) {
            PLAYER_BINDS.remove(uuid);
            PLAYER_BIND_IDS.remove(uuid);
            HELD_KEYBINDS.remove(uuid);
        }
    }

    public static void onServerStopped() {
        cachedEntries = List.of();
        watchPress = Set.of();
        watchRelease = Set.of();
        watchHold = Set.of();
        PLAYER_BINDS.clear();
        PLAYER_BIND_IDS.clear();
        HELD_KEYBINDS.clear();
    }

    public static void updatePlayerKeybinds(ServerPlayer player, List<ClientKeybindSyncPacket.Entry> entries) {
        if (player == null || entries == null) return;
        Map<String, KeyInfo> byLower = new LinkedHashMap<>(entries.size() * 2);
        List<String> ids = new ArrayList<>(entries.size());
        for (ClientKeybindSyncPacket.Entry e : entries) {
            if (e.id() == null || e.id().isBlank()) continue;
            KeyInfo info = new KeyInfo(e.id(), e.display(), e.shortName(), e.code());
            byLower.put(e.id().toLowerCase(Locale.ROOT), info);
            ids.add(e.id());
        }
        PLAYER_BINDS.put(player.getUUID(), Collections.unmodifiableMap(byLower));
        PLAYER_BIND_IDS.put(player.getUUID(), List.copyOf(ids));
    }

    public static void handleKeybindPacket(ServerPlayer player, byte kind, String payload, String screenVal) {
        if (player == null || payload == null || payload.isEmpty()) return;
        String[] parts = payload.split("\0", 4);
        String id = parts[0].strip().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) return;
        String display = parts.length > 1 ? parts[1] : "";
        String shortName = parts.length > 2 ? parts[2] : display;
        String code = parts.length > 3 ? parts[3] : "";

        Set<String> held = HELD_KEYBINDS.computeIfAbsent(player.getUUID(), k -> ConcurrentHashMap.newKeySet());
        if (kind == InputPacket.KEYBIND_PRESS) {
            held.add(id);
            if (watches(watchPress, id)) {
                ScriptLoader.fireEvent(ScriptEvent.KEYBIND_PRESS, player, buildEventVars(id, display, shortName, code, screenVal));
            }
        } else if (kind == InputPacket.KEYBIND_RELEASE) {
            held.remove(id);
            if (watches(watchRelease, id)) {
                ScriptLoader.fireEvent(ScriptEvent.KEYBIND_RELEASE, player, buildEventVars(id, display, shortName, code, screenVal));
            }
        } else if (kind == InputPacket.KEYBIND_HOLD) {
            held.add(id);
            if (watches(watchHold, id)) {
                ScriptLoader.fireEvent(ScriptEvent.KEYBIND_HOLD, player, buildEventVars(id, display, shortName, code, screenVal));
            }
        }
    }

    private static Map<String, String> buildEventVars(String id, String display, String shortName, String code, String screenVal) {
        Map<String, String> m = new HashMap<>(8);
        m.put("keybind", id);
        m.put("key", display);
        m.put("key_short", shortName);
        m.put("key_code", code);
        m.put("screen", screenVal);
        return m;
    }

    private static boolean watches(Set<String> set, String id) {
        return set.contains("any") || set.contains("*") || set.contains(id);
    }

    public static boolean isPressed(@Nullable ServerPlayer player, String rawId) {
        if (player == null || rawId == null || rawId.isBlank()) return false;
        Set<String> held = HELD_KEYBINDS.get(player.getUUID());
        if (held == null || held.isEmpty()) return false;
        String clean = KeybindDefinition.normalizeId(rawId);
        if (held.contains(clean)) return true;
        if (clean.startsWith("key.scriptcraft.")) {
            String tail = clean.substring("key.scriptcraft.".length());
            if (held.contains(tail) || held.contains(tail.replace('.', ':'))) return true;
        }
        return false;
    }

    @Nullable
    public static KeyInfo lookup(@Nullable ServerPlayer player, String rawId) {
        if (player == null || rawId == null || rawId.isBlank()) return null;
        Map<String, KeyInfo> map = PLAYER_BINDS.get(player.getUUID());
        if (map == null || map.isEmpty()) return null;
        String clean = rawId.strip();
        if (clean.length() >= 2 && ((clean.startsWith("\"") && clean.endsWith("\""))
                || (clean.startsWith("'") && clean.endsWith("'")))) {
            clean = clean.substring(1, clean.length() - 1).strip();
        }
        String low = clean.toLowerCase(Locale.ROOT);
        KeyInfo exact = map.get(low);
        if (exact != null) return exact;

        String customName = KeybindDefinition.mappingName(low);
        KeyInfo custom = map.get(customName);
        if (custom != null) return custom;

        if (!low.startsWith("key.")) {
            KeyInfo withKey = map.get("key." + low);
            if (withKey != null) return withKey;
        }

        String dotSuffix = "." + low;
        String colonSuffix = ":" + low;
        for (Map.Entry<String, KeyInfo> e : map.entrySet()) {
            String k = e.getKey();
            if (k.endsWith(dotSuffix) || k.endsWith(colonSuffix)) {
                return e.getValue();
            }
        }
        return null;
    }

    public static String display(@Nullable ServerPlayer player, String rawId) {
        KeyInfo info = lookup(player, rawId);
        return info != null ? info.display() : "-";
    }

    public static String shortName(@Nullable ServerPlayer player, String rawId) {
        KeyInfo info = lookup(player, rawId);
        return info != null ? info.shortName() : "-";
    }

    public static String code(@Nullable ServerPlayer player, String rawId) {
        KeyInfo info = lookup(player, rawId);
        return info != null ? info.code() : "";
    }

    public static List<String> allIds(@Nullable ServerPlayer player) {
        if (player == null) return List.of();
        return PLAYER_BIND_IDS.getOrDefault(player.getUUID(), List.of());
    }

    /** Серверная подстановка %keybind:id%, %keybind_short:id%, %keybind_code:id%, %key:id% (для send/чата/title). */
    @Nullable
    public static String resolvePlaceholder(@Nullable ServerPlayer player, String rawInner) {
        if (rawInner == null) return null;
        String low = rawInner.strip().toLowerCase(Locale.ROOT);
        if (low.startsWith("keybind_short:") || low.startsWith("keybind-short:")) {
            String id = rawInner.substring(rawInner.indexOf(':') + 1).strip();
            return shortName(player, id);
        }
        if (low.startsWith("keybind_code:") || low.startsWith("keybind-code:")) {
            String id = rawInner.substring(rawInner.indexOf(':') + 1).strip();
            return code(player, id);
        }
        if (low.startsWith("keybind:")) {
            String id = rawInner.substring(rawInner.indexOf(':') + 1).strip();
            return display(player, id);
        }
        if (low.startsWith("key:")) {
            String id = rawInner.substring(rawInner.indexOf(':') + 1).strip();
            return display(player, id);
        }
        return null;
    }
}
