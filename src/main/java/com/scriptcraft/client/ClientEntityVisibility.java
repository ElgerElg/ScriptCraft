package com.scriptcraft.client;

import com.scriptcraft.network.EntityVisibilityPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Клиентское хранилище правил скрытия неймтегов и теней игроков/сущностей (v1.5.9).
 * Используется в {@link ClientEvents#onRenderNameTag} и {@code EntityRenderDispatcherMixin}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientEntityVisibility {
    private static volatile boolean hideAllNametags = false;
    private static volatile boolean hideAllPlayerNametags = false;
    private static volatile boolean hideAllShadows = false;
    private static volatile boolean hideAllPlayerShadows = false;

    private static final Set<UUID> hiddenNametags = new HashSet<>();
    private static final Set<UUID> shownNametags = new HashSet<>();
    private static final Set<UUID> hiddenShadows = new HashSet<>();
    private static final Set<UUID> shownShadows = new HashSet<>();

    private ClientEntityVisibility() {
    }

    public static void applySnapshot(EntityVisibilityPacket pkt) {
        hideAllNametags = pkt.hideAllNametags();
        hideAllPlayerNametags = pkt.hideAllPlayerNametags();
        hideAllShadows = pkt.hideAllShadows();
        hideAllPlayerShadows = pkt.hideAllPlayerShadows();
        hiddenNametags.clear();
        hiddenNametags.addAll(pkt.hiddenNametags());
        shownNametags.clear();
        shownNametags.addAll(pkt.shownNametags());
        hiddenShadows.clear();
        hiddenShadows.addAll(pkt.hiddenShadows());
        shownShadows.clear();
        shownShadows.addAll(pkt.shownShadows());
    }

    public static void reset() {
        hideAllNametags = false;
        hideAllPlayerNametags = false;
        hideAllShadows = false;
        hideAllPlayerShadows = false;
        hiddenNametags.clear();
        shownNametags.clear();
        hiddenShadows.clear();
        shownShadows.clear();
    }

    public static boolean isNametagHidden(Entity entity) {
        if (entity == null) return false;
        if (!hideAllNametags && !hideAllPlayerNametags && hiddenNametags.isEmpty()) {
            return false;
        }
        UUID id = entity.getUUID();
        if (shownNametags.contains(id)) return false;
        if (hiddenNametags.contains(id)) return true;
        return hideAllNametags || (hideAllPlayerNametags && entity instanceof Player);
    }

    public static boolean isShadowHidden(Entity entity) {
        if (entity == null) return false;
        if (!hideAllShadows && !hideAllPlayerShadows && hiddenShadows.isEmpty()) {
            return false;
        }
        UUID id = entity.getUUID();
        if (shownShadows.contains(id)) return false;
        if (hiddenShadows.contains(id)) return true;
        return hideAllShadows || (hideAllPlayerShadows && entity instanceof Player);
    }
}
