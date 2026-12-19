package com.scriptcraft.client;

import com.scriptcraft.network.StudioLivePacket;
import com.scriptcraft.screen.ScreenDescription;
import com.scriptcraft.script.ScriptLog;
import net.minecraft.client.Minecraft;

import java.util.List;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Клиентская обработка пакетов. Этот пакет (com.scriptcraft.client) используется ТОЛЬКО на клиенте. */
@OnlyIn(Dist.CLIENT)
public final class ClientPacketHandler {
    private ClientPacketHandler() {
    }

    public static void openScreen(ScreenDescription description) {
        Minecraft mc = Minecraft.getInstance();
        String title = description.title();
        if (com.scriptcraft.screen.ScreenManager.CLOSE_TOKEN.equals(title)) {
            if (mc.screen instanceof ScriptScreen current) {
                current.markServerClosed();
                mc.setScreen(null);
            }
            return;
        }
        if (title.startsWith(com.scriptcraft.screen.ScreenManager.DELTA_PREFIX)) {
            if (mc.screen instanceof ScriptScreen current) {
                current.applyDelta(description.elements(), description.dimBackground());
            }
            return;
        }
        if (title.startsWith(com.scriptcraft.screen.ScreenManager.PATCH_PREFIX)) {
            String realTitle = title.substring(com.scriptcraft.screen.ScreenManager.PATCH_PREFIX.length());
            ScreenDescription clean = new ScreenDescription(realTitle, description.elements(), description.dimBackground());
            if (mc.screen instanceof ScriptScreen current) {
                current.applyUpdate(clean);
            } else {
                mc.setScreen(new ScriptScreen(clean));
            }
            return;
        }
        if (mc.screen instanceof ScriptScreen current) {
            if (current.titleText().equals(title)) {
                current.applyUpdate(description);
                return;
            }
            // Сервер заменяет один экран другим — не отправляем устаревший SCREEN_CLOSE для старого экрана
            current.markServerClosed();
        }
        mc.setScreen(new ScriptScreen(description));
    }

    public static void openLog(List<ScriptLog.Issue> issues, List<ScriptLog.Slice> files, boolean open) {
        StudioSession.journal(issues, files);
        if (!open) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.screen instanceof StudioScreen)) {
            try {
                minecraft.setScreen(new StudioScreen());
            } catch (Throwable t) {
                com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] Failed to open StudioScreen; resetting visual state and retrying", t);
                StudioSession.guiEditorMode = false;
                StudioSession.active = StudioSession.HOME;
                StudioUniversalEditor.resetTransientUi();
                try {
                    minecraft.setScreen(new StudioScreen());
                    ClientToasts.push(("ru".equals(com.scriptcraft.lang.Messages.language())
                            ? "&cСтудия восстановлена после ошибки визуального редактора: &f"
                            : "&cStudio recovered from a visual editor error: &f")
                            + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
                } catch (Throwable retryErr) {
                    com.scriptcraft.ScriptCraft.LOGGER.error("[ScriptCraft] StudioScreen fallback open failed", retryErr);
                }
            }
        }
    }

    public static void studioCatalog(List<String> names, String lpPresence) {
        StudioSession.catalog(names, lpPresence);
    }

    public static void studioText(String name, String text, long revision, int flags) {
        StudioSession.acceptText(name, text, revision, flags);
    }

    public static void studioLive(StudioLivePacket.View view) {
        StudioSync.onView(view);
    }

    public static void studioExplorerDir(com.scriptcraft.network.StudioExplorerPacket.DirView view) {
        StudioSession.acceptExplorerDir(view);
    }

    public static void studioExplorerFile(com.scriptcraft.network.StudioExplorerPacket.FileView view) {
        StudioSession.acceptExplorerFile(view);
    }

    public static void studioExplorerPresence(com.scriptcraft.network.StudioExplorerPacket.PresenceList list) {
        StudioSession.acceptExplorerPresence(list);
    }

    public static void studioExplorerTree(com.scriptcraft.network.StudioExplorerPacket.TreeSnapshot snap) {
        StudioSession.acceptExplorerTree(snap);
    }

    public static void toast(String text) {
        ClientToasts.push(text);
    }

    public static void cameraEffect(com.scriptcraft.network.CameraEffectPacket packet) {
        ClientCameraEffects.apply(packet);
    }

    public static void playerAnim(com.scriptcraft.network.PlayerAnimPacket packet) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) {
            return;
        }
        if (packet.stop()) {
            PlayerAnimBridge.stop(packet.targetUuid(), packet.fadeTicks());
        } else {
            PlayerAnimBridge.play(packet.targetUuid(), packet.animationId(),
                    packet.viewMode(), packet.speed(), packet.fadeTicks());
        }
    }

    public static void profilerData(com.scriptcraft.network.ProfilerPacket.Data data) {
        StudioSession.acceptProfiler(data);
    }

    public static void historyList(com.scriptcraft.network.ScriptHistoryPacket.ListView view) {
        StudioSession.acceptHistoryList(view);
    }

    public static void historyPreview(com.scriptcraft.network.ScriptHistoryPacket.PreviewView view) {
        StudioSession.acceptHistoryPreview(view);
    }

    public static void geoSync(com.scriptcraft.network.GeoSyncPacket packet) {
        if (packet.kind() == com.scriptcraft.network.GeoSyncPacket.ITEM_ANIM) {
            com.scriptcraft.client.geo.ScriptGeoItemRenderer.triggerItemAnim(
                    packet.targetUuid(), packet.offhand(), packet.animName(), packet.loopMode(), packet.speed(), packet.viewMode());
        } else if (packet.kind() == com.scriptcraft.network.GeoSyncPacket.BLOCK_ANIM) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.level.getBlockEntity(packet.blockPos()) instanceof com.scriptcraft.registry.ScriptBlockEntity sbe) {
                sbe.applyClientSync(packet.animName(), packet.loopMode(), packet.speed());
            }
        }
    }

    public static void propAttach(com.scriptcraft.network.PropAttachPacket packet) {
        com.scriptcraft.client.geo.PlayerPropLayer.handlePacket(packet);
    }

    public static void cameraPath(com.scriptcraft.network.CameraPathPacket packet) {
        ClientCameraEffects.applyPath(packet);
    }

    public static void hotRegistry(com.scriptcraft.network.HotRegistryPacket packet) {
        boolean anyNew = com.scriptcraft.registry.DynamicRegistryManager.applyHotEntriesOnClient(packet.entries());
        ClientBindings.applyHot(packet.snapshot(), anyNew);
    }
}
