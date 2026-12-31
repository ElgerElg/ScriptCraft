package com.scriptcraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.scriptcraft.hud.HudEntry;
import com.scriptcraft.hud.HudOp;
import com.scriptcraft.hud.VanillaHudPart;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.registries.ForgeRegistries;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HUD и полноэкранные оверлеи 1.1.0 на клиенте:
 * - слои "hud_below" (layer < 0) и "hud" (layer >= 0);
 * - плавные 60-240 FPS клиентские tween-анимации элементов и целых групп (x, y, alpha, scale, rotate, кривые easing);
 * - 3D-маркеры мира (World-to-Screen Waypoints) с проекцией камеры, %distance% и прижатием к краям экрана;
 * - полноэкранная виньетка (с пульсацией), вспышки экрана (flash), тряска HUD (shake);
 * - кастомный динамический прицел, анимированные хитмаркеры и дуги направления урона.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientHud {
    /** Элементы HUD со слоем >= 100 рисуются поверх LoadingOverlay (красного экрана перезагрузки Minecraft) и экранов! */
    public static final int TOP_OVERLAY_LAYER = 100;

    private static final LinkedHashMap<String, HudEntry> ENTRIES = new LinkedHashMap<>();
    private static List<HudEntry> sorted = List.of();
    private static boolean dirty = false;
    private static boolean hasBelowEntries = false;
    private static boolean hasAboveEntries = false;
    private static int entriesRev = 0;
    private static int cachedScaleRev = -1;
    private static int cachedScaleW = -1;
    private static int cachedScaleH = -1;
    private static float cachedHudScale = 1.0f;
    private static int cachedHudVw = 0;
    private static int cachedHudVh = 0;
    private static int hiddenMask = 0;

    // --- Плавные Tween-анимации элементов и групп ---
    private static final class ActiveTween {
        float fromX, fromY, toX, toY;
        boolean hasPos;
        float fromAlpha = 1f, toAlpha = 1f;
        float fromScale = 1f, toScale = 1f;
        float fromRot = 0f, toRot = 0f;
        long startMs;
        int durationMs;
        String easing = "ease_out";

        float progress(long now) {
            if (durationMs <= 0) return 1f;
            float t = Mth.clamp((float) (now - startMs) / (float) durationMs, 0f, 1f);
            return switch (easing) {
                case "linear" -> t;
                case "ease_in" -> t * t * t;
                case "ease_in_out" -> t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
                case "bounce" -> {
                    float c1 = 1.70158f;
                    float c3 = c1 + 1f;
                    yield 1f + c3 * (float) Math.pow(t - 1f, 3) + c1 * (float) Math.pow(t - 1f, 2);
                }
                default -> { // ease_out
                    float inv = 1f - t;
                    yield 1f - inv * inv * inv;
                }
            };
        }

        float curX(long now) { return Mth.lerp(progress(now), fromX, toX); }
        float curY(long now) { return Mth.lerp(progress(now), fromY, toY); }
        float curAlpha(long now) { return Mth.clamp(Mth.lerp(progress(now), fromAlpha, toAlpha), 0f, 1f); }
        float curScale(long now) { return Math.max(0.05f, Mth.lerp(progress(now), fromScale, toScale)); }
        float curRot(long now) { return Mth.lerp(progress(now), fromRot, toRot); }
    }

    private static final Map<String, ActiveTween> ELEMENT_TWEENS = new HashMap<>();
    private static final Map<String, ActiveTween> GROUP_TWEENS = new HashMap<>();
    private static final Map<String, com.scriptcraft.screen.ScreenAnim> GROUP_ANIMS = new HashMap<>();
    private static final Map<String, ClosingHudGroup> CLOSING_HUD_GROUPS = new LinkedHashMap<>();

    private record ClosingHudGroup(String group, List<HudEntry> entries, com.scriptcraft.screen.ScreenAnim anim, long startedMs) {
    }

    // --- 3D World-to-Screen Waypoints ---
    private static final Map<String, HudOp.Waypoint> WAYPOINTS = new LinkedHashMap<>();
    private static final Matrix4f LAST_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LAST_PROJECTION = new Matrix4f();
    private static Vec3 lastCamPos = Vec3.ZERO;
    private static boolean hasWorldMatrices = false;

    // --- Оверлеи: виньетка, вспышка, тряска, хитмаркер, индикаторы урона, прицел ---
    private static HudOp.OverlayFx activeVignette = null;
    private static HudOp.OverlayFx activeCrosshair = null;

    private static int flashColor = 0;
    private static long flashStartMs = 0L;
    private static int flashDurMs = 0;

    private static float shakeIntensity = 0f;
    private static long shakeStartMs = 0L;
    private static int shakeDurMs = 0;

    private static int hitmarkerColor = 0xFFFFFFFF;
    private static boolean hitmarkerCrit = false;
    private static long hitmarkerStartMs = 0L;
    private static int hitmarkerDurMs = 0;

    private record DamageArc(int color, float fixedAngleDeg, double srcX, double srcZ, long startMs, int durMs) {
    }
    private static final List<DamageArc> DAMAGE_ARCS = new ArrayList<>();

    private static final Map<ResourceLocation, VanillaHudPart> VANILLA = new HashMap<>();

    static {
        VANILLA.put(VanillaGuiOverlay.HOTBAR.id(), VanillaHudPart.HOTBAR);
        VANILLA.put(VanillaGuiOverlay.PLAYER_HEALTH.id(), VanillaHudPart.HEALTH);
        VANILLA.put(VanillaGuiOverlay.FOOD_LEVEL.id(), VanillaHudPart.FOOD);
        VANILLA.put(VanillaGuiOverlay.ARMOR_LEVEL.id(), VanillaHudPart.ARMOR);
        VANILLA.put(VanillaGuiOverlay.AIR_LEVEL.id(), VanillaHudPart.AIR);
        VANILLA.put(VanillaGuiOverlay.EXPERIENCE_BAR.id(), VanillaHudPart.EXPERIENCE);
        VANILLA.put(VanillaGuiOverlay.MOUNT_HEALTH.id(), VanillaHudPart.MOUNT_HEALTH);
        VANILLA.put(VanillaGuiOverlay.JUMP_BAR.id(), VanillaHudPart.JUMP_BAR);
        VANILLA.put(VanillaGuiOverlay.CROSSHAIR.id(), VanillaHudPart.CROSSHAIR);
        VANILLA.put(VanillaGuiOverlay.POTION_ICONS.id(), VanillaHudPart.EFFECTS);
        VANILLA.put(VanillaGuiOverlay.ITEM_NAME.id(), VanillaHudPart.ITEM_NAME);
        VANILLA.put(VanillaGuiOverlay.SCOREBOARD.id(), VanillaHudPart.SCOREBOARD);
        VANILLA.put(VanillaGuiOverlay.BOSS_EVENT_PROGRESS.id(), VanillaHudPart.BOSSBAR);
        VANILLA.put(VanillaGuiOverlay.PLAYER_LIST.id(), VanillaHudPart.PLAYER_LIST);
        VANILLA.put(VanillaGuiOverlay.CHAT_PANEL.id(), VanillaHudPart.CHAT);
        VANILLA.put(VanillaGuiOverlay.DEBUG_TEXT.id(), VanillaHudPart.DEBUG);
        VANILLA.put(VanillaGuiOverlay.SLEEP_FADE.id(), VanillaHudPart.SLEEP_FADE);
        VANILLA.put(VanillaGuiOverlay.PORTAL.id(), VanillaHudPart.PORTAL);
        VANILLA.put(VanillaGuiOverlay.VIGNETTE.id(), VanillaHudPart.VIGNETTE);
        VANILLA.put(VanillaGuiOverlay.SPYGLASS.id(), VanillaHudPart.SPYGLASS);
        VANILLA.put(VanillaGuiOverlay.HELMET.id(), VanillaHudPart.HELMET);
        VANILLA.put(VanillaGuiOverlay.FROSTBITE.id(), VanillaHudPart.FROSTBITE);
    }

    private ClientHud() {
    }

    public static void captureWorldMatrices(Matrix4f modelView, Matrix4f projection, Vec3 camPos) {
        LAST_MODEL_VIEW.set(modelView);
        LAST_PROJECTION.set(projection);
        lastCamPos = camPos;
        hasWorldMatrices = true;
    }

    /** Проецирует 3D-координаты мира в 2D-экранные координаты [sx, sy] (или null, если точка за камерой). */
    public static float @org.jetbrains.annotations.Nullable [] projectWorldToScreen(double wx, double wy, double wz, int sw, int sh) {
        if (!hasWorldMatrices) return null;
        Vector4f v = new Vector4f(
                (float) (wx - lastCamPos.x),
                (float) (wy - lastCamPos.y),
                (float) (wz - lastCamPos.z),
                1.0f);
        v.mul(LAST_MODEL_VIEW);
        v.mul(LAST_PROJECTION);
        if (v.w <= 0.001f) return null;
        float invW = 1.0f / v.w;
        float sx = (v.x * invW * 0.5f + 0.5f) * sw;
        float sy = (0.5f - v.y * invW * 0.5f) * sh;
        return new float[]{sx, sy};
    }

    private static String findEntryKey(String id) {
        if (id == null || id.isEmpty()) return null;
        if (ENTRIES.containsKey(id)) return id;
        for (String k : ENTRIES.keySet()) {
            if (k.equalsIgnoreCase(id)) return k;
        }
        return null;
    }

    public static void apply(List<HudOp> ops) {
        long now = System.currentTimeMillis();
        for (HudOp op : ops) {
            if (op instanceof HudOp.Put put) {
                for (HudEntry e : put.entries()) {
                    // Updating in place preserves draw order and running HUD animations.
                    String dupKey = findEntryKey(e.id());
                    if (dupKey != null && !dupKey.equals(e.id())) {
                        ENTRIES.remove(dupKey);
                        ELEMENT_TWEENS.remove(dupKey);
                    }
                    HudEntry old = ENTRIES.put(e.id(), e);
                    if (old != null && !old.group().equalsIgnoreCase(e.group())) ELEMENT_TWEENS.remove(e.id());
                    if (!CLOSING_HUD_GROUPS.isEmpty() && !e.group().isEmpty()) {
                        CLOSING_HUD_GROUPS.remove(e.group());
                    }
                }
            } else if (op instanceof HudOp.Remove remove) {
                if (ENTRIES.remove(remove.id()) == null) {
                    ENTRIES.keySet().removeIf(k -> k.equalsIgnoreCase(remove.id()));
                }
                ELEMENT_TWEENS.remove(remove.id());
            } else if (op instanceof HudOp.RemoveGroup group) {
                com.scriptcraft.screen.ScreenAnim ga = GROUP_ANIMS.get(group.group());
                List<HudEntry> removed = new ArrayList<>();
                ENTRIES.values().removeIf(e -> {
                    if (e.group().equalsIgnoreCase(group.group())) {
                        ELEMENT_TWEENS.remove(e.id());
                        if (ga != null && !ga.exitAnim().isEmpty() && e.visible()) {
                            removed.add(e);
                        }
                        return true;
                    }
                    return false;
                });
                if (!removed.isEmpty() && ga != null) {
                    CLOSING_HUD_GROUPS.put(group.group(), new ClosingHudGroup(group.group(), removed, ga, now));
                }
                GROUP_TWEENS.remove(group.group());
            } else if (op instanceof HudOp.GroupAnim ga) {
                CLOSING_HUD_GROUPS.remove(ga.group());
                if (ga.anim() == null || ga.anim().isEmpty()) {
                    GROUP_ANIMS.remove(ga.group());
                } else {
                    GROUP_ANIMS.put(ga.group(), ga.anim());
                    UiAnimEngine.resetEnterTime("hud_grp:" + ga.group());
                }
            } else if (op instanceof HudOp.Clear) {
                ENTRIES.clear();
                sorted = List.of();
                ELEMENT_TWEENS.clear();
                GROUP_TWEENS.clear();
                GROUP_ANIMS.clear();
                CLOSING_HUD_GROUPS.clear();
                WAYPOINTS.clear();
                DAMAGE_ARCS.clear();
                ElementRenderer.clearBarAnims();
                activeVignette = null;
                activeCrosshair = null;
                flashDurMs = 0;
                shakeDurMs = 0;
                hitmarkerDurMs = 0;
                hiddenMask = 0;
            } else if (op instanceof HudOp.Value value) {
                String k = findEntryKey(value.id());
                if (k != null) {
                    ENTRIES.computeIfPresent(k, (id, e) -> {
                        HudEntry updated = e.withValues(value.value(), value.max());
                        return updated != null ? updated : e;
                    });
                }
            } else if (op instanceof HudOp.Text text) {
                String k = findEntryKey(text.id());
                if (k != null) {
                    ENTRIES.computeIfPresent(k, (id, e) -> {
                        HudEntry updated = e.withText(text.text());
                        return updated != null ? updated : e;
                    });
                }
            } else if (op instanceof HudOp.Visible visible) {
                String k = findEntryKey(visible.id());
                if (k != null) {
                    ENTRIES.computeIfPresent(k, (id, e) -> e.withVisible(visible.visible()));
                }
            } else if (op instanceof HudOp.Vanilla vanilla) {
                hiddenMask = vanilla.hiddenMask();
            } else if (op instanceof HudOp.Tween tw) {
                applyTween(tw, now);
            } else if (op instanceof HudOp.Waypoint wp) {
                WAYPOINTS.put(wp.id(), wp);
            } else if (op instanceof HudOp.RemoveWaypoint rwp) {
                if (rwp.id().isEmpty()) WAYPOINTS.clear();
                else WAYPOINTS.remove(rwp.id());
            } else if (op instanceof HudOp.OverlayFx fx) {
                applyOverlayFx(fx, now);
            }
        }
        dirty = true;
    }

    private static void applyTween(HudOp.Tween tw, long now) {
        boolean isGroup = tw.groupMode();
        if (!isGroup && !ENTRIES.containsKey(tw.id())) {
            for (HudEntry e : ENTRIES.values()) {
                if (e.group().equals(tw.id())) {
                    isGroup = true;
                    break;
                }
            }
        }
        Map<String, ActiveTween> map = isGroup ? GROUP_TWEENS : ELEMENT_TWEENS;
        ActiveTween prev = map.get(tw.id());
        ActiveTween next = new ActiveTween();
        next.startMs = now;
        next.durationMs = Math.max(0, tw.durationMs());
        next.easing = (tw.easing() == null || tw.easing().isEmpty()) ? "ease_out" : tw.easing();

        float startX = 0f, startY = 0f;
        if (prev != null) {
            startX = prev.curX(now);
            startY = prev.curY(now);
            next.fromAlpha = prev.curAlpha(now);
            next.fromScale = prev.curScale(now);
            next.fromRot = prev.curRot(now);
        } else if (!isGroup) {
            HudEntry e = ENTRIES.get(tw.id());
            if (e != null) {
                startX = e.element().layout().x();
                startY = e.element().layout().y();
            }
        }
        next.hasPos = tw.hasPos() || (prev != null && prev.hasPos);
        next.fromX = startX;
        next.fromY = startY;
        next.toX = tw.hasPos() ? tw.toX() : startX;
        next.toY = tw.hasPos() ? tw.toY() : startY;
        next.toAlpha = tw.toAlpha() >= 0f ? tw.toAlpha() : next.fromAlpha;
        next.toScale = tw.toScale() > 0f ? tw.toScale() : next.fromScale;
        next.toRot = !Float.isNaN(tw.toRot()) ? tw.toRot() : next.fromRot;

        if (!isGroup && tw.hasPos()) {
            HudEntry existing = ENTRIES.get(tw.id());
            if (existing != null) {
                ENTRIES.put(tw.id(), existing.withElement(ScreenMeta.withPosition(existing.element(), tw.toX(), tw.toY())));
            }
        }
        map.put(tw.id(), next);
    }

    private static void applyOverlayFx(HudOp.OverlayFx fx, long now) {
        switch (fx.fxKind()) {
            case "vignette" -> activeVignette = fx;
            case "clear_vignette" -> activeVignette = null;
            case "flash" -> {
                flashColor = fx.color() == 0 ? 0xCCFFFFFF : fx.color();
                flashStartMs = now;
                flashDurMs = Math.max(50, fx.durationMs());
            }
            case "shake" -> {
                shakeIntensity = Math.max(0.5f, fx.intensity());
                shakeStartMs = now;
                shakeDurMs = Math.max(50, fx.durationMs());
            }
            case "hitmarker" -> {
                hitmarkerColor = fx.color() == 0 ? 0xFFFFFFFF : fx.color();
                hitmarkerCrit = "crit".equalsIgnoreCase(fx.style());
                hitmarkerStartMs = now;
                hitmarkerDurMs = Math.max(80, fx.durationMs());
            }
            case "damage_arc" -> {
                if (DAMAGE_ARCS.size() >= 12) DAMAGE_ARCS.remove(0);
                DAMAGE_ARCS.add(new DamageArc(fx.color() == 0 ? 0xDDFF3333 : fx.color(),
                        fx.param1(), fx.srcX(), fx.srcZ(), now, Math.max(150, fx.durationMs())));
            }
            case "crosshair" -> {
                if ("off".equalsIgnoreCase(fx.style()) || "none".equalsIgnoreCase(fx.style())) {
                    activeCrosshair = null;
                } else {
                    activeCrosshair = fx;
                }
            }
            case "reset_crosshair" -> activeCrosshair = null;
        }
    }

    public static void reset() {
        ENTRIES.clear();
        sorted = List.of();
        dirty = false;
        hasBelowEntries = false;
        hasAboveEntries = false;
        entriesRev++;
        cachedScaleRev = -1;
        ELEMENT_TWEENS.clear();
        GROUP_TWEENS.clear();
        GROUP_ANIMS.clear();
        CLOSING_HUD_GROUPS.clear();
        WAYPOINTS.clear();
        DAMAGE_ARCS.clear();
        ElementRenderer.clearBarAnims();
        UiAnimEngine.clearScreenStates("hud:");
        UiAnimEngine.clearScreenStates("hud_grp:");
        activeVignette = null;
        activeCrosshair = null;
        flashDurMs = 0;
        shakeDurMs = 0;
        hitmarkerDurMs = 0;
        hasWorldMatrices = false;
        sorted = List.of();
        dirty = false;
        hiddenMask = 0;
    }

    public static boolean isResourceOverlayHidden() {
        return (hiddenMask & VanillaHudPart.RESOURCE_OVERLAY.bit()) != 0;
    }

    /** Есть ли активный или плавно закрывающийся HUD верхнего слоя ({@code layer >= 100}). */
    public static boolean hasTopMostHud() {
        for (HudEntry entry : ENTRIES.values()) {
            if (entry.visible() && entry.element().layout().layer() >= TOP_OVERLAY_LAYER) {
                return true;
            }
        }
        long now = System.currentTimeMillis();
        for (ClosingHudGroup cg : CLOSING_HUD_GROUPS.values()) {
            if ((now - cg.startedMs()) < cg.anim().outMs()) {
                for (HudEntry he : cg.entries()) {
                    if (he.element().layout().layer() >= TOP_OVERLAY_LAYER) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Подавлять ли ванильный красный экран перезагрузки Mojang ({@code LoadingOverlay}),
     * чтобы он не мелькал ни в начале, ни во время, ни в конце при кастомных экранах загрузки/перезагрузки.
     */
    public static boolean shouldSuppressVanillaLoadingOverlay() {
        return isResourceOverlayHidden() || hasTopMostHud();
    }

    public static boolean isHidden(ResourceLocation overlayId) {
        if ((activeCrosshair != null || ClientRegionCamera.isActive()) && VanillaGuiOverlay.CROSSHAIR.id().equals(overlayId)) {
            return true;
        }
        if (VanillaGuiOverlay.PLAYER_LIST.id().equals(overlayId) && ClientInput.cancels("tab")) {
            return true;
        }
        if (hiddenMask == 0) {
            return false;
        }
        VanillaHudPart part = VANILLA.get(overlayId);
        return part != null && (hiddenMask & part.bit()) != 0;
    }

    public static void renderBelow(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        render(graphics, width, height, true);
    }

    public static void renderAbove(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        render(graphics, width, height, false);
        if (ClientRegionCamera.isActive()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                ClientRegionCamera.renderHudOverlay(graphics, mc.font, width, height);
            }
        }
    }

    /**
     * Отрисовка HUD-элементов верхнего оверлея ({@code layer >= 100}) прямо поверх
     * {@link net.minecraft.client.gui.screens.LoadingOverlay} и любых экранов — позволяет делать
     * полноценные кастомные экраны загрузки и перезагрузки ресурсов из .sc-скриптов!
     */
    public static void renderTopMost(Minecraft mc, net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers, float partialTick) {
        if (mc == null || mc.player == null) {
            return;
        }
        if (dirty && !ENTRIES.isEmpty()) {
            sorted = ElementRenderer.sortedByLayer(ENTRIES.values().stream().filter(HudEntry::visible).toList(),
                    e -> e.element().layout().layer());
            dirty = false;
        }
        List<HudEntry> topEntries = null;
        for (HudEntry entry : sorted) {
            if (entry.element().layout().layer() >= TOP_OVERLAY_LAYER) {
                if (topEntries == null) topEntries = new ArrayList<>();
                topEntries.add(entry);
            }
        }
        long now = System.currentTimeMillis();
        if (!CLOSING_HUD_GROUPS.isEmpty()) {
            CLOSING_HUD_GROUPS.values().removeIf(cg -> (now - cg.startedMs()) >= cg.anim().outMs());
        }
        boolean hasClosingTop = false;
        for (ClosingHudGroup cg : CLOSING_HUD_GROUPS.values()) {
            for (HudEntry he : cg.entries()) {
                if (he.element().layout().layer() >= TOP_OVERLAY_LAYER) {
                    hasClosingTop = true;
                    break;
                }
            }
            if (hasClosingTop) break;
        }
        if (topEntries == null && !hasClosingTop) {
            return;
        }

        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        GuiGraphics graphics = new GuiGraphics(mc, buffers);
        graphics.pose().pushPose();
        graphics.pose().translate(0.0f, 0.0f, 700.0f);
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        long nowNs = System.nanoTime();
        try {
            if (topEntries != null) {
                List<ScreenElement> elems = new ArrayList<>(topEntries.size());
                for (HudEntry he : topEntries) {
                    elems.add(he.element());
                }
                float hudScale = ElementRenderer.computeResponsiveScale(mc.font, elems, width, height, true);
                int hudVw = hudScale == 1.0f ? width : Math.max(1, Math.round(width / hudScale));
                int hudVh = hudScale == 1.0f ? height : Math.max(1, Math.round(height / hudScale));
                boolean pushedScale = hudVw != width || hudVh != height;
                if (pushedScale) {
                    graphics.pose().pushPose();
                    graphics.pose().scale((float) width / (float) hudVw, (float) height / (float) hudVh, 1.0f);
                }
                float z = 0f;
                for (HudEntry entry : topEntries) {
                    ScreenElement el = entry.element();
                    ActiveTween elTw = ELEMENT_TWEENS.get(entry.id());
                    ActiveTween grTw = GROUP_TWEENS.get(entry.group());
                    float alpha = 1f;
                    float extraScale = 1f;
                    float extraRot = 0f;
                    float grpDx = 0f, grpDy = 0f;

                    UiAnimEngine.AnimConfig uiCfg = UiAnimEngine.AnimConfig.from(el);
                    String idleAnim = uiCfg.idleAnim();
                    String elId = ScreenMeta.elementId(el);
                    String hudScope = "hud:" + entry.group();
                    UiAnimEngine.setActiveScope(hudScope);
                    UiAnimEngine.Transform uiTr = UiAnimEngine.compute(hudScope + ":" + (elId.isEmpty() ? entry.id() : elId), uiCfg, false, false, 0L, now, nowNs);
                    alpha *= uiTr.alpha();
                    extraScale *= uiTr.scale();
                    extraRot += uiTr.rotDeg();
                    grpDx += uiTr.dx();
                    grpDy += uiTr.dy();

                    com.scriptcraft.screen.ScreenAnim grpAnim = GROUP_ANIMS.get(entry.group());
                    if (grpAnim != null && !grpAnim.isEmpty()) {
                        UiAnimEngine.AnimConfig gaCfg = new UiAnimEngine.AnimConfig(
                                "", grpAnim.enterAnim(), grpAnim.exitAnim(), grpAnim.idleAnim(),
                                grpAnim.inMs(), grpAnim.outMs(), 130, 0, grpAnim.amp(), grpAnim.ease());
                        UiAnimEngine.Transform gaTr = UiAnimEngine.compute("hud_grp:" + entry.group(), gaCfg, false, false, 0L, now, nowNs);
                        alpha *= gaTr.alpha();
                        extraScale *= gaTr.scale();
                        extraRot += gaTr.rotDeg();
                        grpDx += gaTr.dx();
                        grpDy += gaTr.dy();
                    }
                    if (elTw != null) {
                        if (elTw.hasPos) el = ScreenMeta.withPosition(el, Math.round(elTw.curX(now)), Math.round(elTw.curY(now)));
                        alpha *= elTw.curAlpha(now);
                        extraScale *= elTw.curScale(now);
                        extraRot += elTw.curRot(now);
                    }
                    if (grTw != null) {
                        if (grTw.hasPos) {
                            grpDx += grTw.curX(now);
                            grpDy += grTw.curY(now);
                        }
                        alpha *= grTw.curAlpha(now);
                        extraScale *= grTw.curScale(now);
                        extraRot += grTw.curRot(now);
                    }
                    if (alpha <= 0.005f) continue;

                    graphics.pose().pushPose();
                    graphics.pose().translate(grpDx, grpDy, z);
                    Layout l = el.layout();
                    int[] eb = ElementRenderer.elementBounds(mc.font, el, hudVw, hudVh);
                    int ex = eb[0], ey = eb[1], ew = eb[2], eh = eb[3];
                    float sx = extraScale * uiTr.scaleX();
                    float sy = extraScale * uiTr.scaleY();
                    if (Math.abs(sx - 1f) > 0.001f || Math.abs(sy - 1f) > 0.001f || Math.abs(extraRot) > 0.01f) {
                        float cx = ex + ew * 0.5f;
                        float cy = ey + eh * 0.5f;
                        graphics.pose().translate(cx, cy, 0f);
                        if (Math.abs(extraRot) > 0.01f) graphics.pose().mulPose(Axis.ZP.rotationDegrees(extraRot));
                        if (Math.abs(sx - 1f) > 0.001f || Math.abs(sy - 1f) > 0.001f) graphics.pose().scale(sx, sy, 1f);
                        graphics.pose().translate(-cx, -cy, 0f);
                    }
                    if (alpha < 0.995f) {
                        ElementRenderer.setAlphaMultiplier(alpha);
                        RenderSystem.enableBlend();
                        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
                    }
                    try {
                        ElementRenderer.render(graphics, mc.font, el, hudVw, hudVh, -1, -1);
                        if (!idleAnim.isEmpty()) {
                            UiAnimEngine.drawPostOverlay(graphics, "", idleAnim, ScreenMeta.isNanoVg(el),
                                    ex, ey, ew, eh, l.color(), uiTr, nowNs, ElementRenderer.drawsItem(el));
                        }
                    } finally {
                        graphics.flush();
                        if (alpha < 0.995f) {
                            ElementRenderer.setAlphaMultiplier(1f);
                            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                        }
                    }
                    graphics.pose().popPose();
                    z = Math.min(z + 0.5f, 80.0f);
                }
                if (pushedScale) {
                    graphics.pose().popPose();
                }
            }

            if (hasClosingTop) {
                for (ClosingHudGroup cg : CLOSING_HUD_GROUPS.values()) {
                    List<HudEntry> cgTop = null;
                    for (HudEntry he : cg.entries()) {
                        if (he.element().layout().layer() >= TOP_OVERLAY_LAYER) {
                            if (cgTop == null) cgTop = new ArrayList<>();
                            cgTop.add(he);
                        }
                    }
                    if (cgTop == null) continue;
                    long exitEl = Math.max(0L, now - cg.startedMs());
                    com.scriptcraft.screen.ScreenAnim sa = cg.anim();
                    UiAnimEngine.AnimConfig cfg = new UiAnimEngine.AnimConfig(
                            "", sa.enterAnim(), sa.exitAnim(), sa.idleAnim(),
                            sa.inMs(), sa.outMs(), 130, 0, sa.amp(), sa.ease());
                    UiAnimEngine.Transform tr = UiAnimEngine.compute("hud_grp_exit:" + cg.group(), cfg, false, true, exitEl, now, nowNs);
                    if (tr.alpha() <= 0.005f) continue;

                    List<ScreenElement> elems = new ArrayList<>(cgTop.size());
                    for (HudEntry he : cgTop) elems.add(he.element());
                    float hudScale = ElementRenderer.computeResponsiveScale(mc.font, elems, width, height, true);
                    int hudVw = hudScale == 1.0f ? width : Math.max(1, Math.round(width / hudScale));
                    int hudVh = hudScale == 1.0f ? height : Math.max(1, Math.round(height / hudScale));
                    graphics.pose().pushPose();
                    if (hudVw != width || hudVh != height) {
                        graphics.pose().scale((float) width / (float) hudVw, (float) height / (float) hudVh, 1.0f);
                    }
                    UiAnimEngine.applyMatrix(graphics, tr, hudVw * 0.5f, hudVh * 0.5f);
                    if (tr.alpha() < 0.995f) {
                        ElementRenderer.setAlphaMultiplier(tr.alpha());
                        RenderSystem.enableBlend();
                        RenderSystem.setShaderColor(1f, 1f, 1f, tr.alpha());
                    }
                    try {
                        float cz = 0f;
                        for (HudEntry he : cgTop) {
                            graphics.pose().pushPose();
                            graphics.pose().translate(0f, 0f, cz);
                            ElementRenderer.render(graphics, mc.font, he.element(), hudVw, hudVh, -1, -1);
                            graphics.flush();
                            graphics.pose().popPose();
                            cz = Math.min(cz + 0.5f, 80.0f);
                        }
                    } finally {
                        if (tr.alpha() < 0.995f) {
                            ElementRenderer.setAlphaMultiplier(1f);
                            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                        }
                        graphics.pose().popPose();
                    }
                }
            }
        } finally {
            graphics.flush();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            graphics.pose().popPose();
        }
    }

    private static void render(GuiGraphics graphics, int width, int height, boolean below) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        long now = System.currentTimeMillis();

        // В нижнем слое рисуем полноэкранную виньетку и 3D-маркеры мира
        if (below) {
            if (activeVignette != null) {
                renderVignette(graphics, activeVignette, now);
            }
            if (!WAYPOINTS.isEmpty() && hasWorldMatrices) {
                renderWaypoints(graphics, mc, width, height);
            }
        }

        if (!ENTRIES.isEmpty()) {
            if (dirty) {
                sorted = ElementRenderer.sortedByLayer(ENTRIES.values().stream().filter(HudEntry::visible).toList(),
                        e -> e.element().layout().layer());
                boolean anyBelow = false, anyAbove = false;
                for (HudEntry he : sorted) {
                    int lyr = he.element().layout().layer();
                    if (lyr >= TOP_OVERLAY_LAYER) continue;
                    if (lyr < 0) anyBelow = true;
                    else anyAbove = true;
                }
                hasBelowEntries = anyBelow;
                hasAboveEntries = anyAbove;
                entriesRev++;
                dirty = false;
            }
            if ((below && hasBelowEntries) || (!below && hasAboveEntries)) {
                float shakeX = 0f, shakeY = 0f;
                if (shakeDurMs > 0 && now - shakeStartMs < shakeDurMs) {
                    float rem = 1f - (float) (now - shakeStartMs) / (float) shakeDurMs;
                    float amp = shakeIntensity * rem * rem;
                    double t = now * 0.065;
                    shakeX = (float) (Math.sin(t * 1.7) * amp);
                    shakeY = (float) (Math.cos(t * 2.3) * amp);
                } else {
                    shakeDurMs = 0;
                }

                if (cachedScaleRev != entriesRev || cachedScaleW != width || cachedScaleH != height) {
                    List<ScreenElement> activeHudElements = new ArrayList<>(sorted.size());
                    for (HudEntry he : sorted) {
                        if (he.element().layout().layer() < TOP_OVERLAY_LAYER) {
                            activeHudElements.add(he.element());
                        }
                    }
                    cachedHudScale = ElementRenderer.computeResponsiveScale(mc.font, activeHudElements, width, height, true);
                    cachedHudVw = cachedHudScale == 1.0f ? width : Math.max(1, Math.round(width / cachedHudScale));
                    cachedHudVh = cachedHudScale == 1.0f ? height : Math.max(1, Math.round(height / cachedHudScale));
                    cachedScaleRev = entriesRev;
                    cachedScaleW = width;
                    cachedScaleH = height;
                }
                int hudVw = cachedHudVw;
                int hudVh = cachedHudVh;

                boolean pushedShake = Math.abs(shakeX) > 0.01f || Math.abs(shakeY) > 0.01f;
                if (pushedShake) {
                    graphics.pose().pushPose();
                    graphics.pose().translate(shakeX, shakeY, 0f);
                }
                boolean pushedHudScale = hudVw != width || hudVh != height;
                if (pushedHudScale) {
                    graphics.pose().pushPose();
                    graphics.pose().scale((float) width / (float) hudVw, (float) height / (float) hudVh, 1.0f);
                }

                // Сбрасываем GL-состояние перед 2D HUD, чтобы трещины/частицы ломания блоков не Z-файтились с HUD.
                RenderSystem.disableDepthTest();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

                long nowNs = System.nanoTime();
                float z = 0f;
                boolean drewAny3D = false;
                boolean needFinalFlush = false;
                try {
                    for (HudEntry entry : sorted) {
                        int layer = entry.element().layout().layer();
                        if (layer >= TOP_OVERLAY_LAYER) {
                            continue; // рисуется в renderTopMost поверх LoadingOverlay
                        }
                        boolean negative = layer < 0;
                        if (negative != below) {
                            continue;
                        }
                        ScreenElement el = entry.element();
                        ActiveTween elTw = ELEMENT_TWEENS.get(entry.id());
                        ActiveTween grTw = GROUP_TWEENS.get(entry.group());
                        float alpha = 1f;
                        float extraScale = 1f;
                        float extraRot = 0f;
                        float grpDx = 0f, grpDy = 0f;

                        UiAnimEngine.AnimConfig uiCfg = UiAnimEngine.AnimConfig.from(el);
                        String idleAnim = uiCfg.idleAnim();
                        String elId = ScreenMeta.elementId(el);
                        String hudScope = "hud:" + entry.group();
                        UiAnimEngine.setActiveScope(hudScope);
                        UiAnimEngine.Transform uiTr = UiAnimEngine.compute(hudScope + ":" + (elId.isEmpty() ? entry.id() : elId), uiCfg, false, false, 0L, now, nowNs);
                        alpha *= uiTr.alpha();
                        extraScale *= uiTr.scale();
                        extraRot += uiTr.rotDeg();
                        grpDx += uiTr.dx();
                        grpDy += uiTr.dy();

                        com.scriptcraft.screen.ScreenAnim grpAnim = GROUP_ANIMS.get(entry.group());
                        if (grpAnim != null && !grpAnim.isEmpty()) {
                            UiAnimEngine.AnimConfig gaCfg = new UiAnimEngine.AnimConfig(
                                    "", grpAnim.enterAnim(), grpAnim.exitAnim(), grpAnim.idleAnim(),
                                    grpAnim.inMs(), grpAnim.outMs(), 130, 0, grpAnim.amp(), grpAnim.ease());
                            UiAnimEngine.Transform gaTr = UiAnimEngine.compute("hud_grp:" + entry.group(), gaCfg, false, false, 0L, now, nowNs);
                            alpha *= gaTr.alpha();
                            extraScale *= gaTr.scale();
                            extraRot += gaTr.rotDeg();
                            grpDx += gaTr.dx();
                            grpDy += gaTr.dy();
                        }

                        if (elTw != null) {
                            if (elTw.hasPos) {
                                el = ScreenMeta.withPosition(el, Math.round(elTw.curX(now)), Math.round(elTw.curY(now)));
                            }
                            alpha *= elTw.curAlpha(now);
                            extraScale *= elTw.curScale(now);
                            extraRot += elTw.curRot(now);
                        }
                        if (grTw != null) {
                            if (grTw.hasPos) {
                                grpDx += grTw.curX(now);
                                grpDy += grTw.curY(now);
                            }
                            alpha *= grTw.curAlpha(now);
                            extraScale *= grTw.curScale(now);
                            extraRot += grTw.curRot(now);
                        }
                        if (alpha <= 0.005f) {
                            continue;
                        }

                        boolean is3D = ElementRenderer.drawsItem(el);
                        boolean isNvg = ScreenMeta.isNanoVg(el);
                        boolean customAlpha = alpha < 0.995f;
                        if (is3D || isNvg || customAlpha) {
                            if (needFinalFlush) {
                                graphics.flush();
                                needFinalFlush = false;
                            }
                        }

                        graphics.pose().pushPose();
                        graphics.pose().translate(grpDx, grpDy, z);
                        Layout l = el.layout();
                        int[] eb = ElementRenderer.elementBounds(mc.font, el, hudVw, hudVh);
                        int ex = eb[0];
                        int ey = eb[1];
                        int ew = eb[2];
                        int eh = eb[3];
                        float sx = extraScale * uiTr.scaleX();
                        float sy = extraScale * uiTr.scaleY();
                        if (Math.abs(sx - 1f) > 0.001f || Math.abs(sy - 1f) > 0.001f || Math.abs(extraRot) > 0.01f) {
                            float cx = ex + ew * 0.5f;
                            float cy = ey + eh * 0.5f;
                            graphics.pose().translate(cx, cy, 0f);
                            if (Math.abs(extraRot) > 0.01f) {
                                graphics.pose().mulPose(Axis.ZP.rotationDegrees(extraRot));
                            }
                            if (Math.abs(sx - 1f) > 0.001f || Math.abs(sy - 1f) > 0.001f) {
                                graphics.pose().scale(sx, sy, 1f);
                            }
                            graphics.pose().translate(-cx, -cy, 0f);
                        }
                        if (is3D) {
                            RenderSystem.enableDepthTest();
                            drewAny3D = true;
                        }
                        if (customAlpha) {
                            ElementRenderer.setAlphaMultiplier(alpha);
                            RenderSystem.enableBlend();
                            RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
                        }
                        try {
                            ElementRenderer.render(graphics, mc.font, el, hudVw, hudVh, -1, -1);
                            if (!idleAnim.isEmpty()) {
                                UiAnimEngine.drawPostOverlay(graphics, "", idleAnim, isNvg,
                                        ex, ey, ew, eh, l.color(), uiTr, nowNs, is3D);
                            }
                        } finally {
                            if (is3D || isNvg || customAlpha) {
                                graphics.flush();
                                needFinalFlush = false;
                            } else {
                                needFinalFlush = true;
                            }
                            if (customAlpha) {
                                ElementRenderer.setAlphaMultiplier(1f);
                                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                            }
                            if (is3D) {
                                RenderSystem.disableDepthTest();
                            }
                            if (isNvg) {
                                RenderSystem.disableDepthTest();
                                RenderSystem.enableBlend();
                                RenderSystem.defaultBlendFunc();
                                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                            }
                        }
                        graphics.pose().popPose();
                        float zStep = is3D ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP;
                        z = Math.min(z + zStep, ElementRenderer.MAX_Z);
                    }
                } finally {
                    if (needFinalFlush) {
                        graphics.flush();
                    }
                    if (pushedHudScale) {
                        graphics.pose().popPose();
                    }
                    if (pushedShake) {
                        graphics.pose().popPose();
                    }
                    RenderSystem.enableDepthTest();
                    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                    if (drewAny3D) {
                        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
                    }
                }
            }
        }

        if (!CLOSING_HUD_GROUPS.isEmpty()) {
            long nowNs = System.nanoTime();
            CLOSING_HUD_GROUPS.values().removeIf(cg -> (now - cg.startedMs()) >= cg.anim().outMs());
            for (ClosingHudGroup cg : CLOSING_HUD_GROUPS.values()) {
                long exitEl = Math.max(0L, now - cg.startedMs());
                com.scriptcraft.screen.ScreenAnim sa = cg.anim();
                UiAnimEngine.AnimConfig cfg = new UiAnimEngine.AnimConfig(
                        "", sa.enterAnim(), sa.exitAnim(), sa.idleAnim(),
                        sa.inMs(), sa.outMs(), 130, 0, sa.amp(), sa.ease());
                UiAnimEngine.Transform tr = UiAnimEngine.compute("hud_grp_exit:" + cg.group(), cfg, false, true, exitEl, now, nowNs);
                if (tr.alpha() <= 0.005f) continue;
                graphics.pose().pushPose();
                UiAnimEngine.applyMatrix(graphics, tr, width * 0.5f, height * 0.5f);
                if (tr.alpha() < 0.995f) {
                    ElementRenderer.setAlphaMultiplier(tr.alpha());
                    RenderSystem.enableBlend();
                    RenderSystem.setShaderColor(1f, 1f, 1f, tr.alpha());
                }
                try {
                    float cz = 0f;
                    for (HudEntry he : cg.entries()) {
                        int hl = he.element().layout().layer();
                        if (hl >= TOP_OVERLAY_LAYER) continue;
                        boolean neg = hl < 0;
                        if (neg != below) continue;
                        graphics.pose().pushPose();
                        graphics.pose().translate(0f, 0f, cz);
                        ElementRenderer.render(graphics, mc.font, he.element(), width, height, -1, -1);
                        graphics.flush();
                        graphics.pose().popPose();
                        cz = Math.min(cz + (ElementRenderer.drawsItem(he.element()) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP), ElementRenderer.MAX_Z);
                    }
                } finally {
                    if (tr.alpha() < 0.995f) {
                        ElementRenderer.setAlphaMultiplier(1f);
                        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                    }
                    graphics.pose().popPose();
                }
            }
        }

        // В верхнем слое рисуем Look-HUD прицела, прицел, индикаторы урона, хитмаркер и вспышку экрана
        if (!below) {
            ClientLookTracker.renderLookHuds(graphics, mc.font, width, height);
            if (activeCrosshair != null && mc.screen == null) {
                renderCustomCrosshair(graphics, mc, width, height, activeCrosshair);
            }
            if (!DAMAGE_ARCS.isEmpty()) {
                renderDamageArcs(graphics, mc.player, width, height, now);
            }
            if (hitmarkerDurMs > 0 && now - hitmarkerStartMs < hitmarkerDurMs) {
                renderHitmarker(graphics, width, height, now);
            } else {
                hitmarkerDurMs = 0;
            }
            if (flashDurMs > 0 && now - flashStartMs < flashDurMs) {
                float t = 1f - (float) (now - flashStartMs) / (float) flashDurMs;
                int baseA = (flashColor >>> 24) & 0xFF;
                if (baseA == 0) baseA = 200;
                int a = Mth.clamp(Math.round(baseA * t * t), 0, 255);
                if (a > 0) {
                    graphics.fill(0, 0, width, height, (a << 24) | (flashColor & 0x00FFFFFF));
                }
            } else {
                flashDurMs = 0;
            }
        }
    }

    // ------------------------------------------------------------------ 3D Waypoints (World-to-Screen + 3D Beams)

    private static int applyWaypointAlpha(int argb, float alphaMul) {
        if (argb == 0) return 0;
        int a = (argb >>> 24) & 0xFF;
        if (a == 0) a = 255;
        int na = Mth.clamp(Math.round(a * alphaMul), 0, 255);
        return (na << 24) | (argb & 0x00FFFFFF);
    }

    /** 3D световые лучи-маяки для вейпоинтов с флагом {@code beam}. */
    public static void renderWaypointBeams(com.mojang.blaze3d.vertex.PoseStack poseStack, Vec3 camPos) {
        if (WAYPOINTS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();
        double nowSec = System.currentTimeMillis() * 0.001D;

        boolean started = false;
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        for (HudOp.Waypoint wp : WAYPOINTS.values()) {
            if (!wp.beam()) continue;
            if (!wp.dimension().isEmpty() && !wp.dimension().equals(curDim)) continue;
            double dx = wp.x() - mc.player.getX();
            double dy = wp.y() - mc.player.getEyeY();
            double dz = wp.z() - mc.player.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (wp.maxDist() > 0 && dist > wp.maxDist()) continue;
            if (wp.minDist() > 0 && dist < wp.minDist()) continue;

            if (!started) {
                started = true;
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
                RenderSystem.depthMask(false);
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            }

            float pulse = 0.85f + 0.15f * Mth.sin((float) (nowSec * 3.0));
            int col = wp.beamColor() != 0 ? wp.beamColor() : wp.color();
            int r = (col >> 16) & 0xFF;
            int gr = (col >> 8) & 0xFF;
            int b = col & 0xFF;

            float bx = (float) (wp.x() - camPos.x);
            float by = (float) (wp.y() - camPos.y);
            float bz = (float) (wp.z() - camPos.z);
            float h = 110.0f;
            Matrix4f mat = poseStack.last().pose();

            // Двойной столб: яркое ядро + мягкое внешнее свечение
            float[] radii = {0.14f, 0.30f};
            int[] alphas = {Math.round(135 * pulse), Math.round(52 * pulse)};
            for (int layer = 0; layer < 2; layer++) {
                float rad = radii[layer];
                int aBot = alphas[layer];
                int aTop = 0;
                float[][] faces = {
                        {bx - rad, bz - rad, bx + rad, bz - rad},
                        {bx + rad, bz - rad, bx + rad, bz + rad},
                        {bx + rad, bz + rad, bx - rad, bz + rad},
                        {bx - rad, bz + rad, bx - rad, bz - rad}
                };
                for (float[] f : faces) {
                    buf.vertex(mat, f[0], by, f[1]).color(r, gr, b, aBot).endVertex();
                    buf.vertex(mat, f[2], by, f[3]).color(r, gr, b, aBot).endVertex();
                    buf.vertex(mat, f[2], by + h, f[3]).color(r, gr, b, aTop).endVertex();
                    buf.vertex(mat, f[0], by + h, f[1]).color(r, gr, b, aTop).endVertex();
                }
            }
        }
        if (started) {
            tess.end();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static void renderWaypoints(GuiGraphics g, Minecraft mc, int sw, int sh) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();
        Font font = mc.font;
        double nowSec = System.currentTimeMillis() * 0.001D;

        for (HudOp.Waypoint wp : WAYPOINTS.values()) {
            if (!wp.dimension().isEmpty() && !wp.dimension().equals(curDim)) continue;
            double dx = wp.x() - p.getX();
            double dy = wp.y() - p.getEyeY();
            double dz = wp.z() - p.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (wp.maxDist() > 0 && dist > wp.maxDist()) continue;
            if (wp.minDist() > 0 && dist < wp.minDist()) continue;

            // Плавное затухание прозрачности у границ дистанции (fade_distance + near_fade при подходе)
            float alpha = computeWaypointAlpha(wp, dist);
            if (alpha <= 0.02f) continue;

            Vector4f v = new Vector4f(
                    (float) (wp.x() - lastCamPos.x),
                    (float) (wp.y() - lastCamPos.y),
                    (float) (wp.z() - lastCamPos.z),
                    1.0f);
            v.mul(LAST_MODEL_VIEW);
            v.mul(LAST_PROJECTION);

            boolean behind = v.w <= 0.001f;
            float invW = 1.0f / Math.max(0.001f, Math.abs(v.w));
            float ndcX = v.x * invW;
            float ndcY = v.y * invW;
            if (behind) {
                ndcX = -ndcX;
                ndcY = -ndcY;
            }

            float sx = (ndcX * 0.5f + 0.5f) * sw;
            float sy = (0.5f - ndcY * 0.5f) * sh;
            int margin = 22;
            boolean offscreen = behind || sx < margin || sx > sw - margin || sy < margin || sy > sh - margin;
            float edgeAngleDeg = 0f;

            if (offscreen) {
                if (!wp.clampEdge()) continue;
                float cx = sw * 0.5f;
                float cy = sh * 0.5f;
                float vx = sx - cx;
                float vy = sy - cy;
                if (behind) {
                    vy = Math.abs(vy) + 20f;
                }
                edgeAngleDeg = (float) (Math.atan2(vy, vx) * (180.0 / Math.PI)) + 90f;
                float maxX = cx - margin;
                float maxY = cy - margin;
                float scale = Math.max(Math.abs(vx) / Math.max(1f, maxX), Math.abs(vy) / Math.max(1f, maxY));
                if (scale > 0.001f) {
                    sx = cx + vx / scale;
                    sy = cy + vy / scale;
                }
            }

            drawWaypointVisual(g, font, wp, sx, sy, sw, sh, dist, alpha, offscreen, edgeAngleDeg, nowSec);
        }
    }

    /** Вычисляет прозрачность вейпоинта с учётом {@code min_distance}, {@code max_distance}, {@code fade_distance} и {@code near_fade}. */
    public static float computeWaypointAlpha(HudOp.Waypoint wp, double dist) {
        if (wp.maxDist() > 0 && dist > wp.maxDist()) return 0f;
        if (wp.minDist() > 0 && dist < wp.minDist()) return 0f;
        float alpha = 1.0f;
        if (wp.fadeDist() > 0.01) {
            if (wp.maxDist() > 0 && dist > wp.maxDist() - wp.fadeDist()) {
                alpha = Math.min(alpha, (float) Mth.clamp((wp.maxDist() - dist) / wp.fadeDist(), 0.0, 1.0));
            }
            if (wp.minDist() > 0 && dist < wp.minDist() + wp.fadeDist()) {
                alpha = Math.min(alpha, (float) Mth.clamp((dist - wp.minDist()) / wp.fadeDist(), 0.0, 1.0));
            }
        }
        if (wp.nearFadeDist() > 0.01) {
            double start = wp.minDist() + wp.nearFadeDist();
            if (dist < start) {
                alpha = Math.min(alpha, (float) Mth.clamp((dist - wp.minDist()) / wp.nearFadeDist(), 0.0, 1.0));
            }
        }
        return alpha;
    }

    /** Живой 1-в-1 предпросмотр вейпоинта (иконка PNG/предмет/маркер, шрифт, анимация, затухание, 3D-луч) для Редактора Studio. */
    public static void renderWaypointPreview(GuiGraphics g, Font font, HudOp.Waypoint wp,
                                             int areaX, int areaY, int areaW, int areaH, double simDist) {
        double nowSec = System.currentTimeMillis() * 0.001D;
        float alpha = computeWaypointAlpha(wp, simDist);
        int cx = areaX + areaW / 2;
        int cy = areaY + areaH / 2 - 4;

        // Симуляция вертикального луча (beam + beam_color)
        if (wp.beam() && alpha > 0.02f) {
            float pulse = 0.85f + 0.15f * Mth.sin((float) (nowSec * 3.0));
            int bCol = (wp.beamColor() != 0 ? wp.beamColor() : wp.color()) & 0x00FFFFFF;
            int outerA = Math.round(70 * pulse * alpha);
            int innerA = Math.round(165 * pulse * alpha);
            int topY = areaY + 4;
            int botY = areaY + areaH - 6;
            g.fillGradient(cx - 7, topY, cx + 7, botY, bCol, (outerA << 24) | bCol);
            g.fillGradient(cx - 3, topY, cx + 3, botY, bCol, (innerA << 24) | bCol);
        }

        if (alpha <= 0.02f) {
            String hid = "ru".equals(com.scriptcraft.lang.Messages.language())
                    ? "Скрыт на этой дистанции (" + String.format(Locale.ROOT, "%.1f", simDist) + " м)"
                    : "Hidden at this distance (" + String.format(Locale.ROOT, "%.1f", simDist) + " m)";
            g.drawString(font, hid, cx - font.width(hid) / 2, cy - 4, 0xFF8A96AA, false);
            return;
        }
        drawWaypointVisual(g, font, wp, cx, cy, areaX + areaW, areaY + areaH, simDist, alpha, false, 0f, nowSec);
    }

    private static void drawWaypointVisual(GuiGraphics g, Font font, HudOp.Waypoint wp,
                                           float sx, float sy, int sw, int sh,
                                           double dist, float alpha, boolean offscreen, float edgeAngleDeg, double nowSec) {
        {
            // Расширенная анимация маркера (bob / float / bounce / pulse / heartbeat / spin / shake / glow / neon_border / shimmer / scanline)
            float spd = Mth.clamp(wp.animSpeed() <= 0f ? 1.0f : wp.animSpeed(), 0.1f, 5.0f);
            float str = Mth.clamp(wp.animStrength() <= 0f ? 1.0f : wp.animStrength(), 0.1f, 3.0f);
            double tAnim = nowSec * spd;
            double phase = (wp.id().hashCode() & 0xFF) * 0.13;
            float bobX = 0f;
            float bobY = 0f;
            float animScale = 1.0f;
            float iconRotDeg = 0f;
            String animKind = wp.anim() == null ? "" : wp.anim().toLowerCase(Locale.ROOT);
            switch (animKind) {
                case "bob" -> bobY = Mth.sin((float) (tAnim * 3.0 + phase)) * 3.2f * str;
                case "float" -> {
                    bobX = Mth.sin((float) (tAnim * 1.9 + phase)) * 2.6f * str;
                    bobY = Mth.sin((float) (tAnim * 3.8 + phase)) * 2.2f * str;
                }
                case "bounce" -> bobY = -Math.abs(Mth.sin((float) (tAnim * 4.0 + phase))) * 5.0f * str;
                case "pulse" -> animScale = 1.0f + Mth.sin((float) (tAnim * 4.5 + phase)) * 0.14f * str;
                case "heartbeat" -> {
                    float cyc = (float) ((tAnim * 1.25 + phase) % 1.0);
                    float beat = cyc < 0.14f
                            ? Mth.sin((cyc / 0.14f) * (float) Math.PI)
                            : (cyc >= 0.22f && cyc < 0.36f
                            ? 0.72f * Mth.sin(((cyc - 0.22f) / 0.14f) * (float) Math.PI)
                            : 0f);
                    animScale = 1.0f + beat * 0.20f * str;
                }
                case "spin" -> iconRotDeg = (float) ((tAnim * 115.0) % 360.0);
                case "shake", "alert", "jitter" -> {
                    bobX = Mth.sin((float) (tAnim * 31.0 + phase)) * 1.6f * str;
                    bobY = Mth.cos((float) (tAnim * 27.0 + phase)) * 1.2f * str;
                }
            }
            float dScale = wp.distScale() ? (float) Mth.clamp(1.18 - dist / 65.0, 0.62, 1.15) : 1.0f;
            float totalIconScale = Math.max(0.25f, animScale * dScale);
            float totalTextScale = Mth.clamp(wp.textScale() * dScale, 0.25f, 4.0f);

            int px = Math.round(sx + bobX);
            int py = Math.round(sy + bobY);
            int baseCol = (wp.color() >>> 24) == 0 ? (0xFF000000 | wp.color()) : wp.color();
            int col = applyWaypointAlpha(baseCol, alpha);
            int icoCol = wp.iconColor() != 0 ? applyWaypointAlpha(wp.iconColor(), alpha) : col;

            int baseIcoW = wp.iconW() > 0 ? wp.iconW() : 14;
            int baseIcoH = wp.iconH() > 0 ? wp.iconH() : 14;
            int drawW = Math.max(4, Math.round(baseIcoW * totalIconScale));
            int drawH = Math.max(4, Math.round(baseIcoH * totalIconScale));

            // 1. Отрисовка иконки: none / PNG с произвольным разрешением / предмет / векторный маркер
            String cleanIcon = wp.icon() == null ? "" : wp.icon().strip().toLowerCase(Locale.ROOT);
            boolean hideIcon = "none".equals(cleanIcon) || "off".equals(cleanIcon);
            if (!hideIcon && "glow".equals(animKind)) {
                float glowPulse = 0.55f + 0.45f * Mth.sin((float) (tAnim * 3.6 + phase));
                float auraR = Math.max(drawW, drawH) * (0.68f + 0.16f * glowPulse * str);
                int auraA = Mth.clamp(Math.round(95f * glowPulse * alpha * Math.min(1.5f, str)), 0, 190);
                if (auraA > 3) {
                    int auraCol = (auraA << 24) | (icoCol & 0x00FFFFFF);
                    NanoVgEngine.nvgFillCircle(g, px, py, auraR, auraCol, icoCol & 0x00FFFFFF);
                }
            }
            if (!hideIcon && Math.abs(iconRotDeg) > 0.01f) {
                g.pose().pushPose();
                g.pose().translate(px, py, 0f);
                g.pose().mulPose(Axis.ZP.rotationDegrees(iconRotDeg));
                g.pose().translate(-px, -py, 0f);
            }
            boolean drewIcon = hideIcon;
            if (!hideIcon && !cleanIcon.isEmpty()) {
                if ("pin".equals(cleanIcon)) {
                    float rad = Math.max(3f, Math.min(drawW, drawH) * 0.42f);
                    NanoVgEngine.nvgFillCircle(g, px, py - rad * 0.3f, rad + 1.2f, applyWaypointAlpha(0xCC0B101B, alpha), applyWaypointAlpha(0xCC0B101B, alpha));
                    NanoVgEngine.nvgFillCircle(g, px, py - rad * 0.3f, rad, icoCol, icoCol);
                    NanoVgEngine.nvgFillCircle(g, px, py - rad * 0.3f, rad * 0.38f, applyWaypointAlpha(0xFFFFFFFF, alpha), applyWaypointAlpha(0xFFFFFFFF, alpha));
                    g.fill(px - 1, py + Math.round(rad * 0.55f), px + 1, py + Math.round(rad * 1.15f), icoCol);
                    drewIcon = true;
                } else if ("star".equals(cleanIcon) || "exclamation".equals(cleanIcon) || "flag".equals(cleanIcon) || "skull".equals(cleanIcon)) {
                    float rad = Math.max(4f, Math.min(drawW, drawH) * 0.5f);
                    NanoVgEngine.nvgFillCircle(g, px, py, rad + 1.0f, applyWaypointAlpha(0xCC0B101B, alpha), applyWaypointAlpha(0xCC0B101B, alpha));
                    NanoVgEngine.nvgFillCircle(g, px, py, rad, icoCol, icoCol);
                    String sym = switch (cleanIcon) {
                        case "star" -> "★";
                        case "flag" -> "⚑";
                        case "skull" -> "☠";
                        default -> "!";
                    };
                    g.drawString(font, sym, px - font.width(sym) / 2, py - 4, applyWaypointAlpha(0xFFFFFFFF, alpha), true);
                    drewIcon = true;
                } else if (!"diamond".equals(cleanIcon)) {
                    ResourceLocation rl = ResourceLocation.tryParse(cleanIcon.contains(":") ? cleanIcon : "minecraft:" + cleanIcon);
                    if (rl != null) {
                        if (cleanIcon.endsWith(".png")) {
                            ClientResources.ensureGuiTexture(rl);
                            RenderSystem.enableBlend();
                            RenderSystem.defaultBlendFunc();
                            if (wp.iconColor() != 0) {
                                float r = ((wp.iconColor() >> 16) & 0xFF) / 255f;
                                float gr = ((wp.iconColor() >> 8) & 0xFF) / 255f;
                                float b = (wp.iconColor() & 0xFF) / 255f;
                                RenderSystem.setShaderColor(r, gr, b, alpha);
                            } else {
                                RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
                            }
                            g.blit(rl, px - drawW / 2, py - drawH / 2, drawW, drawH, 0f, 0f, 1, 1, 1, 1);
                            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                            drewIcon = true;
                        } else if (ForgeRegistries.ITEMS.containsKey(rl)) {
                            Item item = ForgeRegistries.ITEMS.getValue(rl);
                            if (item != null) {
                                g.pose().pushPose();
                                g.pose().translate(px, py, 0f);
                                g.pose().scale(drawW / 16.0f, drawH / 16.0f, 1f);
                                g.renderItem(new ItemStack(item), -8, -8);
                                g.pose().popPose();
                                drewIcon = true;
                            }
                        }
                    }
                }
            }
            if (!drewIcon) {
                float half = Math.max(4f, Math.min(drawW, drawH) * 0.38f);
                int hi = Math.round(half);
                int hiIn = Math.max(2, hi - 1);
                int hiCore = Math.max(1, hi / 2);
                g.pose().pushPose();
                g.pose().translate(px, py, 0f);
                g.pose().mulPose(Axis.ZP.rotationDegrees(45f));
                g.fill(-hi, -hi, hi, hi, applyWaypointAlpha(0xCC0B101B, alpha));
                g.fill(-hiIn, -hiIn, hiIn, hiIn, icoCol);
                g.fill(-hiCore, -hiCore, hiCore, hiCore, applyWaypointAlpha(0xFFFFFFFF, alpha));
                g.pose().popPose();
            }
            if (!hideIcon && Math.abs(iconRotDeg) > 0.01f) {
                g.pose().popPose();
            }

            // Направленная стрелка на краю экрана, когда маркер прилип к границе
            if (offscreen && wp.clampEdge()) {
                g.pose().pushPose();
                g.pose().translate(px, py, 0f);
                g.pose().mulPose(Axis.ZP.rotationDegrees(edgeAngleDeg));
                int arrowOff = (drawH / 2) + 6;
                g.drawString(font, "▲", -font.width("▲") / 2, -arrowOff - 4, col, true);
                g.pose().popPose();
            }

            // 2. Многострочный текст + кастомный шрифт + размер текста + скруглённая плашка NanoVG
            String distStr = dist < 10 ? String.format(Locale.ROOT, "%.1f", dist) : Integer.toString((int) Math.round(dist));
            String distIntStr = Integer.toString((int) Math.round(dist));
            String baseText = wp.label();
            boolean hasDistPlaceholder = baseText != null && (baseText.contains("%distance%") || baseText.contains("%distance_int%"));
            if (baseText == null || baseText.isEmpty()) {
                baseText = (wp.distanceFormat() != null && !wp.distanceFormat().isEmpty())
                        ? wp.distanceFormat()
                        : (distStr + "m");
            } else if (wp.showDistance() && !hasDistPlaceholder) {
                String fmt = (wp.distanceFormat() != null && !wp.distanceFormat().isEmpty())
                        ? wp.distanceFormat()
                        : "&7%distance%m";
                baseText = baseText + "\n" + fmt;
            }

            String[] rawLines = baseText.split("\n", -1);
            List<String> lines = new ArrayList<>(rawLines.length);
            for (String rl0 : rawLines) {
                String sub = rl0
                        .replace("%%distance%%", "\u0000DIST\u0000")
                        .replace("%distance%", distStr)
                        .replace("%distance_int%", distIntStr)
                        .replace("%x%", Integer.toString((int) Math.floor(wp.x())))
                        .replace("%y%", Integer.toString((int) Math.floor(wp.y())))
                        .replace("%z%", Integer.toString((int) Math.floor(wp.z())))
                        .replace("\u0000DIST\u0000", "%distance%");
                sub = ElementRenderer.placeholders(sub, null, 0, 0).replace('&', '\u00a7');
                lines.add(sub);
            }

            String fnt = wp.font() == null ? "" : wp.font();
            int fntSz = wp.fontSize();
            int lineH = Math.max(7, NanoVgEngine.lineHeight(font, fnt, fntSz));
            int lineGap = Math.max(0, wp.lineSpacing());
            int maxLineW = 0;
            int[] lineWidths = new int[lines.size()];
            for (int i = 0; i < lines.size(); i++) {
                int w = NanoVgEngine.measureWidth(font, fnt, fntSz, lines.get(i));
                lineWidths[i] = w;
                if (w > maxLineW) maxLineW = w;
            }
            int rawBlockH = lines.size() * lineH + Math.max(0, lines.size() - 1) * lineGap;
            int pad = Math.max(0, wp.pad());
            int scaledBlockW = Math.round(maxLineW * totalTextScale);
            int scaledBlockH = Math.round(rawBlockH * totalTextScale);
            int boxW = scaledBlockW + pad * 2;
            int boxH = scaledBlockH + pad * 2;

            int anchorOffY = hideIcon ? (-boxH / 2) : (drawH / 2 + 4);
            int boxX = Mth.clamp(px - boxW / 2 + wp.textOffsetX(), 4, Math.max(4, sw - boxW - 4));
            int prefY = py + anchorOffY + wp.textOffsetY();
            int boxY = (prefY + boxH > sh - 4) ? Math.max(4, py - (drawH / 2) - boxH - 4 + wp.textOffsetY()) : Math.max(4, prefY);

            int bgA = (wp.bgColor() >>> 24) & 0xFF;
            int brdA = (wp.borderColor() >>> 24) & 0xFF;
            float rad = Math.max(0, wp.radius());
            if (wp.bgColor() != 0 && bgA > 0) {
                int bgCol = applyWaypointAlpha(wp.bgColor(), alpha);
                if (rad > 0.5f) {
                    NanoVgEngine.nvgFillRoundedSolid(g, boxX, boxY, boxW, boxH, rad, bgCol);
                } else {
                    g.fill(boxX, boxY, boxX + boxW, boxY + boxH, bgCol);
                }
            }
            if (wp.borderColor() != 0 && brdA > 0) {
                int brdCol = applyWaypointAlpha(wp.borderColor(), alpha);
                NanoVgEngine.nvgStrokeRoundedRect(g, boxX, boxY, boxW, boxH, rad, 1.0f, brdCol, brdCol);
            }
            // NanoVG пост-эффекты плашки вейпоинта (glow / neon_border / shimmer / scanline)
            if ("glow".equals(animKind)) {
                float gp = 0.55f + 0.45f * Mth.sin((float) (tAnim * 3.6 + phase));
                int ga = Mth.clamp(Math.round(145f * gp * alpha * Math.min(1.4f, str)), 0, 230);
                if (ga > 4) {
                    int gCol = (ga << 24) | (baseCol & 0x00FFFFFF);
                    NanoVgEngine.nvgStrokeRoundedRect(g, boxX - 1f, boxY - 1f, boxW + 2f, boxH + 2f, rad + 1f, 1.8f, gCol, gCol);
                }
            } else if ("neon_border".equals(animKind) || "neon".equals(animKind)) {
                float hue = (float) ((tAnim * 0.32) % 1.0);
                int c1 = java.awt.Color.HSBtoRGB(hue, 0.88f, 1.0f) & 0x00FFFFFF;
                int c2 = java.awt.Color.HSBtoRGB((hue + 0.30f) % 1.0f, 0.88f, 1.0f) & 0x00FFFFFF;
                int na = Mth.clamp(Math.round(220f * alpha * Math.min(1.3f, str)), 0, 255);
                if (na > 4) {
                    NanoVgEngine.nvgStrokeRoundedRect(g, boxX - 1f, boxY - 1f, boxW + 2f, boxH + 2f, rad + 1f, 1.7f, (na << 24) | c1, (na << 24) | c2);
                }
            } else if ("shimmer".equals(animKind)) {
                float prog = (float) ((tAnim * 0.55) % 1.35);
                if (prog <= 1.0f) {
                    UiAnimEngine.drawShimmerSweep(g, boxX, boxY, boxW, boxH, prog, alpha * Math.min(1.3f, str));
                }
            } else if ("scanline".equals(animKind)) {
                float prog = (float) ((tAnim * 0.65) % 1.0);
                UiAnimEngine.drawScanline(g, boxX, boxY, boxW, boxH, prog, baseCol, alpha * Math.min(1.25f, str));
            }

            g.pose().pushPose();
            g.pose().translate(boxX + pad, boxY + pad, 0f);
            if (Math.abs(totalTextScale - 1.0f) > 0.01f) {
                g.pose().scale(totalTextScale, totalTextScale, 1f);
            }
            String tAnimMode = wp.textAnim() == null ? "" : wp.textAnim().strip();
            if (!tAnimMode.isEmpty()) {
                UiAnimEngine.drawAnimatedLines(g, font, fnt, fntSz, lines, lineWidths, maxLineW, lineH, lineGap,
                        wp.align(), col, wp.shadow(), "wp:" + wp.id(), tAnimMode, spd, wp.textAnimLoop(), str);
            } else {
                int ly = 0;
                for (int i = 0; i < lines.size(); i++) {
                    int lx = switch (wp.align()) {
                        case 0 -> 0;
                        case 2 -> maxLineW - lineWidths[i];
                        default -> (maxLineW - lineWidths[i]) / 2;
                    };
                    NanoVgEngine.drawTextLine(g, font, fnt, fntSz, lines.get(i), lx, ly, col, wp.shadow());
                    ly += lineH + lineGap;
                }
            }
            g.pose().popPose();
        }
    }

    // ------------------------------------------------------------------ Виньетка, прицел, хитмаркер, дуга урона

    private static void renderVignette(GuiGraphics g, HudOp.OverlayFx fx, long now) {
        float pulse = fx.param1() > 0.01f
                ? (0.72f + 0.28f * (float) Math.sin(now * 0.001 * fx.param1() * Math.PI * 2.0))
                : 1.0f;
        int baseA = (fx.color() >>> 24) & 0xFF;
        if (baseA == 0) baseA = 150;
        int alpha = Mth.clamp(Math.round(baseA * Mth.clamp(fx.intensity(), 0.05f, 2.0f) * pulse), 0, 245);
        if (alpha <= 0) return;
        g.flush();
        ScreenEffects.vignette(fx.color(), alpha);
    }

    private static void renderCustomCrosshair(GuiGraphics g, Minecraft mc, int sw, int sh, HudOp.OverlayFx fx) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        int cx = sw / 2;
        int cy = sh / 2;
        int col = (fx.color() >>> 24) == 0 ? (0xEE000000 | fx.color()) : fx.color();
        int size = Math.max(1, Math.round(fx.intensity() > 0 ? fx.intensity() : 5f));
        float baseGap = fx.param1() >= 0 ? fx.param1() : 3f;
        boolean dynamic = fx.durationMs() != 0; // durationMs=1 -> dynamic spread
        float spread = 0f;
        if (dynamic) {
            spread += (float) Math.min(8.0, p.getDeltaMovement().horizontalDistance() * 28.0);
            if (!p.onGround()) spread += 4.0f;
            if (p.isSprinting()) spread += 2.5f;
            if (p.isShiftKeyDown()) spread *= 0.45f;
            spread += p.getAttackAnim(mc.getFrameTime()) * 5.0f;
        }
        int gap = Math.round(baseGap + spread);
        String style = fx.style().toLowerCase(Locale.ROOT);

        switch (style) {
            case "dot" -> {
                g.fill(cx - 2, cy - 2, cx + 2, cy + 2, 0x88000000);
                g.fill(cx - 1, cy - 1, cx + 1, cy + 1, col);
            }
            case "circle" -> {
                int rad = Math.max(3, gap + size / 2);
                int segs = 28;
                for (int i = 0; i < segs; i++) {
                    double a = (Math.PI * 2.0 * i) / segs;
                    int px = cx + Math.round((float) Math.cos(a) * rad);
                    int py = cy + Math.round((float) Math.sin(a) * rad);
                    g.fill(px, py, px + 1, py + 1, col);
                }
                g.fill(cx, cy, cx + 1, cy + 1, col);
            }
            default -> { // cross / tactical
                g.fill(cx - gap - size, cy, cx - gap, cy + 1, col);
                g.fill(cx + gap + 1, cy, cx + gap + 1 + size, cy + 1, col);
                if (!"tactical".equals(style)) {
                    g.fill(cx, cy - gap - size, cx + 1, cy - gap, col);
                }
                g.fill(cx, cy + gap + 1, cx + 1, cy + gap + 1 + size, col);
                if ("tactical".equals(style)) {
                    g.fill(cx, cy, cx + 1, cy + 1, col);
                }
            }
        }
    }

    private static void renderHitmarker(GuiGraphics g, int sw, int sh, long now) {
        float t = Mth.clamp((float) (now - hitmarkerStartMs) / (float) hitmarkerDurMs, 0f, 1f);
        float alpha = 1f - t * t;
        int a = Mth.clamp(Math.round(alpha * 255f), 0, 255);
        if (a <= 2) return;
        int col = (a << 24) | (hitmarkerColor & 0x00FFFFFF);
        float cx = sw * 0.5f;
        float cy = sh * 0.5f;
        float gap = 3.5f + t * 3.0f;
        float len = hitmarkerCrit ? 6.5f : 4.5f;

        for (int i = 0; i < 4; i++) {
            g.pose().pushPose();
            g.pose().translate(cx, cy, 0f);
            g.pose().mulPose(Axis.ZP.rotationDegrees(45f + i * 90f));
            g.fill(Math.round(gap), -1, Math.round(gap + len), 1, col);
            if (hitmarkerCrit) {
                g.fill(Math.round(gap + 2f), -2, Math.round(gap + len + 1f), -1, (a << 24) | 0xFF5555);
            }
            g.pose().popPose();
        }
    }

    private static void renderDamageArcs(GuiGraphics g, LocalPlayer p, int sw, int sh, long now) {
        float cx = sw * 0.5f;
        float cy = sh * 0.5f;
        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        Iterator<DamageArc> it = DAMAGE_ARCS.iterator();
        while (it.hasNext()) {
            DamageArc arc = it.next();
            long elapsed = now - arc.startMs;
            if (elapsed >= arc.durMs) {
                it.remove();
                continue;
            }
            float t = (float) elapsed / (float) arc.durMs;
            int baseA = (arc.color >>> 24) & 0xFF;
            if (baseA == 0) baseA = 220;
            int a = Mth.clamp(Math.round(baseA * (1f - t)), 0, 255);
            int r = (arc.color >> 16) & 0xFF;
            int gr = (arc.color >> 8) & 0xFF;
            int b = arc.color & 0xFF;

            float relDeg;
            if (!Double.isNaN(arc.srcX) && !Double.isNaN(arc.srcZ)) {
                double dx = arc.srcX - p.getX();
                double dz = arc.srcZ - p.getZ();
                float worldYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                relDeg = Mth.wrapDegrees(worldYaw - p.getYRot());
            } else {
                relDeg = arc.fixedAngleDeg;
            }
            double centerRad = Math.toRadians(relDeg - 90.0);
            double span = Math.toRadians(38.0);
            float rIn = 28f;
            float rOut = 34f;
            int steps = 14;
            buf.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
            for (int s = 0; s <= steps; s++) {
                double u = (double) s / steps;
                double ang = centerRad - span * 0.5 + span * u;
                int edgeA = Math.round(a * Mth.sin((float) (u * Math.PI)));
                float cos = (float) Math.cos(ang);
                float sin = (float) Math.sin(ang);
                buf.vertex(mat, cx + cos * rOut, cy + sin * rOut, 0f).color(r, gr, b, edgeA).endVertex();
                buf.vertex(mat, cx + cos * rIn, cy + sin * rIn, 0f).color(r, gr, b, edgeA).endVertex();
            }
            tess.end();
        }
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }
}
