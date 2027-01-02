package com.scriptcraft.script.runtime;

import com.scriptcraft.network.EntityVisibilityPacket;
import com.scriptcraft.network.ModNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Серверный менеджер видимости неймтегов (имён над головой) и теней сущностей/игроков (v1.5.9).
 * Поддерживает:
 * - глобальное скрытие/показ всех неймтегов или всех теней (или только игроков);
 * - скрытие/показ неймтега/тени конкретной сущности или игрока (глобально или только для выбранных зрителей);
 * - точечный возврат видимости (forceShow) поверх глобального скрытия;
 * - автоматическую синхронизацию при входе игрока и полный сброс при остановке сервера.
 */
public final class EntityVisibilityManager {
    private static boolean globalHideAllNametags = false;
    private static boolean globalHideAllPlayerNametags = false;
    private static boolean globalHideAllShadows = false;
    private static boolean globalHideAllPlayerShadows = false;

    private static final Set<UUID> globalHiddenNametags = new HashSet<>();
    private static final Set<UUID> globalShownNametags = new HashSet<>();
    private static final Set<UUID> globalHiddenShadows = new HashSet<>();
    private static final Set<UUID> globalShownShadows = new HashSet<>();

    private static final Map<UUID, ViewerRules> perViewer = new HashMap<>();

    private static final class ViewerRules {
        boolean hideAllNametags = false;
        boolean hideAllPlayerNametags = false;
        boolean hideAllShadows = false;
        boolean hideAllPlayerShadows = false;
        final Set<UUID> hiddenNametags = new HashSet<>();
        final Set<UUID> shownNametags = new HashSet<>();
        final Set<UUID> hiddenShadows = new HashSet<>();
        final Set<UUID> shownShadows = new HashSet<>();

        boolean isEmpty() {
            return !hideAllNametags && !hideAllPlayerNametags
                    && !hideAllShadows && !hideAllPlayerShadows
                    && hiddenNametags.isEmpty() && shownNametags.isEmpty()
                    && hiddenShadows.isEmpty() && shownShadows.isEmpty();
        }
    }

    private EntityVisibilityManager() {
    }

    private static ViewerRules rulesFor(UUID viewerId) {
        return perViewer.computeIfAbsent(viewerId, k -> new ViewerRules());
    }

    /**
     * Скрывает или показывает неймтег и/или тень конкретных сущностей/игроков.
     * Если {@code viewers == null}, правило действует глобально для всех зрителей.
     */
    public static void setTargetVisibility(MinecraftServer server, Collection<? extends Entity> targets,
                                           boolean nametag, boolean shadow, boolean hide,
                                           @Nullable Collection<ServerPlayer> viewers) {
        if (targets == null || targets.isEmpty() || (!nametag && !shadow)) return;
        if (viewers == null) {
            for (Entity e : targets) {
                if (e == null) continue;
                UUID id = e.getUUID();
                if (nametag) {
                    if (hide) {
                        globalHiddenNametags.add(id);
                        globalShownNametags.remove(id);
                    } else {
                        globalHiddenNametags.remove(id);
                        if (globalHideAllNametags || (globalHideAllPlayerNametags && e instanceof Player)) {
                            globalShownNametags.add(id);
                        } else {
                            globalShownNametags.remove(id);
                        }
                    }
                    for (ViewerRules vr : perViewer.values()) {
                        vr.hiddenNametags.remove(id);
                        vr.shownNametags.remove(id);
                    }
                }
                if (shadow) {
                    if (hide) {
                        globalHiddenShadows.add(id);
                        globalShownShadows.remove(id);
                    } else {
                        globalHiddenShadows.remove(id);
                        if (globalHideAllShadows || (globalHideAllPlayerShadows && e instanceof Player)) {
                            globalShownShadows.add(id);
                        } else {
                            globalShownShadows.remove(id);
                        }
                    }
                    for (ViewerRules vr : perViewer.values()) {
                        vr.hiddenShadows.remove(id);
                        vr.shownShadows.remove(id);
                    }
                }
            }
            syncToAll(server);
        } else {
            for (ServerPlayer viewer : viewers) {
                if (viewer == null) continue;
                ViewerRules vr = rulesFor(viewer.getUUID());
                for (Entity e : targets) {
                    if (e == null) continue;
                    UUID id = e.getUUID();
                    if (nametag) {
                        if (hide) {
                            vr.hiddenNametags.add(id);
                            vr.shownNametags.remove(id);
                        } else {
                            vr.hiddenNametags.remove(id);
                            vr.shownNametags.add(id);
                        }
                    }
                    if (shadow) {
                        if (hide) {
                            vr.hiddenShadows.add(id);
                            vr.shownShadows.remove(id);
                        } else {
                            vr.hiddenShadows.remove(id);
                            vr.shownShadows.add(id);
                        }
                    }
                }
                syncToPlayer(viewer);
            }
        }
    }

    /**
     * Глобально (или для выбранных зрителей) скрывает/показывает все неймтеги и/или тени
     * всех сущностей (или только игроков при {@code playersOnly == true}).
     */
    public static void setBulkVisibility(MinecraftServer server, boolean playersOnly,
                                         boolean nametag, boolean shadow, boolean hide,
                                         @Nullable Collection<ServerPlayer> viewers) {
        if (!nametag && !shadow) return;
        if (viewers == null) {
            if (nametag) {
                if (hide) {
                    if (playersOnly) globalHideAllPlayerNametags = true;
                    else globalHideAllNametags = true;
                    globalShownNametags.clear();
                } else {
                    if (playersOnly) {
                        globalHideAllPlayerNametags = false;
                        globalHideAllNametags = false;
                    } else {
                        globalHideAllNametags = false;
                        globalHideAllPlayerNametags = false;
                    }
                    globalHiddenNametags.clear();
                    globalShownNametags.clear();
                }
                for (ViewerRules vr : perViewer.values()) {
                    if (!hide) {
                        vr.hideAllNametags = false;
                        vr.hideAllPlayerNametags = false;
                        vr.hiddenNametags.clear();
                        vr.shownNametags.clear();
                    }
                }
            }
            if (shadow) {
                if (hide) {
                    if (playersOnly) globalHideAllPlayerShadows = true;
                    else globalHideAllShadows = true;
                    globalShownShadows.clear();
                } else {
                    globalHideAllShadows = false;
                    globalHideAllPlayerShadows = false;
                    globalHiddenShadows.clear();
                    globalShownShadows.clear();
                }
                for (ViewerRules vr : perViewer.values()) {
                    if (!hide) {
                        vr.hideAllShadows = false;
                        vr.hideAllPlayerShadows = false;
                        vr.hiddenShadows.clear();
                        vr.shownShadows.clear();
                    }
                }
            }
            syncToAll(server);
        } else {
            for (ServerPlayer viewer : viewers) {
                if (viewer == null) continue;
                ViewerRules vr = rulesFor(viewer.getUUID());
                if (nametag) {
                    if (hide) {
                        if (playersOnly) vr.hideAllPlayerNametags = true;
                        else vr.hideAllNametags = true;
                        vr.shownNametags.clear();
                    } else {
                        vr.hideAllNametags = false;
                        vr.hideAllPlayerNametags = false;
                        vr.hiddenNametags.clear();
                        vr.shownNametags.clear();
                    }
                }
                if (shadow) {
                    if (hide) {
                        if (playersOnly) vr.hideAllPlayerShadows = true;
                        else vr.hideAllShadows = true;
                        vr.shownShadows.clear();
                    } else {
                        vr.hideAllShadows = false;
                        vr.hideAllPlayerShadows = false;
                        vr.hiddenShadows.clear();
                        vr.shownShadows.clear();
                    }
                }
                if (vr.isEmpty()) perViewer.remove(viewer.getUUID());
                syncToPlayer(viewer);
            }
        }
    }

    /** Сбрасывает правила видимости неймтегов/теней для конкретных целей или целиком. */
    public static void resetVisibility(MinecraftServer server, @Nullable Collection<? extends Entity> targets,
                                       boolean nametag, boolean shadow,
                                       @Nullable Collection<ServerPlayer> viewers) {
        if (targets == null) {
            setBulkVisibility(server, false, nametag, shadow, false, viewers);
            return;
        }
        if (viewers == null) {
            for (Entity e : targets) {
                if (e == null) continue;
                UUID id = e.getUUID();
                if (nametag) {
                    globalHiddenNametags.remove(id);
                    globalShownNametags.remove(id);
                    for (ViewerRules vr : perViewer.values()) {
                        vr.hiddenNametags.remove(id);
                        vr.shownNametags.remove(id);
                    }
                }
                if (shadow) {
                    globalHiddenShadows.remove(id);
                    globalShownShadows.remove(id);
                    for (ViewerRules vr : perViewer.values()) {
                        vr.hiddenShadows.remove(id);
                        vr.shownShadows.remove(id);
                    }
                }
            }
            syncToAll(server);
        } else {
            for (ServerPlayer viewer : viewers) {
                if (viewer == null) continue;
                ViewerRules vr = perViewer.get(viewer.getUUID());
                if (vr != null) {
                    for (Entity e : targets) {
                        if (e == null) continue;
                        UUID id = e.getUUID();
                        if (nametag) {
                            vr.hiddenNametags.remove(id);
                            vr.shownNametags.remove(id);
                        }
                        if (shadow) {
                            vr.hiddenShadows.remove(id);
                            vr.shownShadows.remove(id);
                        }
                    }
                    if (vr.isEmpty()) perViewer.remove(viewer.getUUID());
                }
                syncToPlayer(viewer);
            }
        }
    }

    public static boolean isNametagHidden(Entity target, @Nullable ServerPlayer viewer) {
        if (target == null) return false;
        UUID id = target.getUUID();
        boolean isPlayer = target instanceof Player;
        if (viewer != null) {
            ViewerRules vr = perViewer.get(viewer.getUUID());
            if (vr != null) {
                if (vr.shownNametags.contains(id)) return false;
                if (vr.hiddenNametags.contains(id)) return true;
                if (vr.hideAllNametags || (vr.hideAllPlayerNametags && isPlayer)) return true;
            }
        }
        if (globalShownNametags.contains(id)) return false;
        if (globalHiddenNametags.contains(id)) return true;
        return globalHideAllNametags || (globalHideAllPlayerNametags && isPlayer);
    }

    public static boolean isShadowHidden(Entity target, @Nullable ServerPlayer viewer) {
        if (target == null) return false;
        UUID id = target.getUUID();
        boolean isPlayer = target instanceof Player;
        if (viewer != null) {
            ViewerRules vr = perViewer.get(viewer.getUUID());
            if (vr != null) {
                if (vr.shownShadows.contains(id)) return false;
                if (vr.hiddenShadows.contains(id)) return true;
                if (vr.hideAllShadows || (vr.hideAllPlayerShadows && isPlayer)) return true;
            }
        }
        if (globalShownShadows.contains(id)) return false;
        if (globalHiddenShadows.contains(id)) return true;
        return globalHideAllShadows || (globalHideAllPlayerShadows && isPlayer);
    }

    public static void onLogin(ServerPlayer player) {
        syncToPlayer(player);
    }

    public static void syncToPlayer(ServerPlayer viewer) {
        if (viewer == null || viewer.connection == null) return;
        ViewerRules vr = perViewer.get(viewer.getUUID());
        boolean hideAllNt = globalHideAllNametags || (vr != null && vr.hideAllNametags);
        boolean hideAllPlNt = globalHideAllPlayerNametags || (vr != null && vr.hideAllPlayerNametags);
        boolean hideAllSh = globalHideAllShadows || (vr != null && vr.hideAllShadows);
        boolean hideAllPlSh = globalHideAllPlayerShadows || (vr != null && vr.hideAllPlayerShadows);

        Set<UUID> hidNt = new HashSet<>(globalHiddenNametags);
        Set<UUID> shwNt = new HashSet<>(globalShownNametags);
        Set<UUID> hidSh = new HashSet<>(globalHiddenShadows);
        Set<UUID> shwSh = new HashSet<>(globalShownShadows);
        if (vr != null) {
            hidNt.addAll(vr.hiddenNametags);
            shwNt.removeAll(vr.hiddenNametags);
            shwNt.addAll(vr.shownNametags);
            hidNt.removeAll(vr.shownNametags);

            hidSh.addAll(vr.hiddenShadows);
            shwSh.removeAll(vr.hiddenShadows);
            shwSh.addAll(vr.shownShadows);
            hidSh.removeAll(vr.shownShadows);
        }
        ModNetwork.sendTo(viewer, new EntityVisibilityPacket(
                hideAllNt, hideAllPlNt, hideAllSh, hideAllPlSh,
                hidNt, shwNt, hidSh, shwSh));
    }

    public static void syncToAll(@Nullable MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            syncToPlayer(sp);
        }
    }

    public static void onServerStopped() {
        globalHideAllNametags = false;
        globalHideAllPlayerNametags = false;
        globalHideAllShadows = false;
        globalHideAllPlayerShadows = false;
        globalHiddenNametags.clear();
        globalShownNametags.clear();
        globalHiddenShadows.clear();
        globalShownShadows.clear();
        perViewer.clear();
    }
}
