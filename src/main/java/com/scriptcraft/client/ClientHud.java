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
    private static final LinkedHashMap<String, HudEntry> ENTRIES = new LinkedHashMap<>();
    private static List<HudEntry> sorted = List.of();
    private static boolean dirty = false;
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
    }

    private ClientHud() {
    }

    public static void captureWorldMatrices(Matrix4f modelView, Matrix4f projection, Vec3 camPos) {
        LAST_MODEL_VIEW.set(modelView);
        LAST_PROJECTION.set(projection);
        lastCamPos = camPos;
        hasWorldMatrices = true;
    }

    public static void apply(List<HudOp> ops) {
        long now = System.currentTimeMillis();
        for (HudOp op : ops) {
            if (op instanceof HudOp.Put put) {
                for (HudEntry e : put.entries()) {
                    ENTRIES.remove(e.id());
                    ENTRIES.put(e.id(), e);
                    ELEMENT_TWEENS.remove(e.id());
                    GROUP_TWEENS.remove(e.group());
                }
            } else if (op instanceof HudOp.Remove remove) {
                ENTRIES.remove(remove.id());
                ELEMENT_TWEENS.remove(remove.id());
            } else if (op instanceof HudOp.RemoveGroup group) {
                com.scriptcraft.screen.ScreenAnim ga = GROUP_ANIMS.get(group.group());
                List<HudEntry> removed = new ArrayList<>();
                ENTRIES.values().removeIf(e -> {
                    if (e.group().equals(group.group())) {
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
                ENTRIES.computeIfPresent(value.id(), (id, e) -> {
                    HudEntry updated = e.withValues(value.value(), value.max());
                    return updated != null ? updated : e;
                });
            } else if (op instanceof HudOp.Text text) {
                ENTRIES.computeIfPresent(text.id(), (id, e) -> {
                    HudEntry updated = e.withText(text.text());
                    return updated != null ? updated : e;
                });
            } else if (op instanceof HudOp.Visible visible) {
                ENTRIES.computeIfPresent(visible.id(), (id, e) -> e.withVisible(visible.visible()));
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

    public static boolean isHidden(ResourceLocation overlayId) {
        if (activeCrosshair != null && VanillaGuiOverlay.CROSSHAIR.id().equals(overlayId)) {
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
                renderVignette(graphics, width, height, activeVignette, now);
            }
            if (!WAYPOINTS.isEmpty() && hasWorldMatrices) {
                renderWaypoints(graphics, mc, width, height);
            }
        }

        if (!ENTRIES.isEmpty()) {
            if (dirty) {
                sorted = ElementRenderer.sortedByLayer(ENTRIES.values().stream().filter(HudEntry::visible).toList(),
                        e -> e.element().layout().layer());
                dirty = false;
            }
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

            boolean pushedShake = Math.abs(shakeX) > 0.01f || Math.abs(shakeY) > 0.01f;
            if (pushedShake) {
                graphics.pose().pushPose();
                graphics.pose().translate(shakeX, shakeY, 0f);
            }

            List<ScreenElement> activeHudElements = new ArrayList<>(sorted.size());
            for (HudEntry he : sorted) {
                activeHudElements.add(he.element());
            }
            float hudScale = ElementRenderer.computeResponsiveScale(mc.font, activeHudElements, width, height, true);
            int hudVw = hudScale == 1.0f ? width : Math.max(1, Math.round(width / hudScale));
            int hudVh = hudScale == 1.0f ? height : Math.max(1, Math.round(height / hudScale));
            boolean pushedHudScale = hudVw != width || hudVh != height;
            if (pushedHudScale) {
                graphics.pose().pushPose();
                graphics.pose().scale((float) width / (float) hudVw, (float) height / (float) hudVh, 1.0f);
            }

            long nowNs = System.nanoTime();
            float z = 0f;
            for (HudEntry entry : sorted) {
                boolean negative = entry.element().layout().layer() < 0;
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
                String enterAnim = uiCfg.enterAnim();
                String idleAnim = uiCfg.idleAnim();
                UiAnimEngine.Transform uiTr = UiAnimEngine.compute("hud:" + entry.id(), uiCfg, false, false, 0L, now, nowNs);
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
                float zStep = ElementRenderer.drawsItem(el) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP;
                z = Math.min(z + zStep, ElementRenderer.MAX_Z);
            }
            if (pushedHudScale) {
                graphics.pose().popPose();
            }
            if (pushedShake) {
                graphics.pose().popPose();
            }
            if (z > 0f) {
                graphics.flush();
                RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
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
                        boolean neg = he.element().layout().layer() < 0;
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

        // В верхнем слое рисуем прицел, индикаторы урона, хитмаркер и вспышку экрана
        if (!below) {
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

    // ------------------------------------------------------------------ 3D Waypoints (World-to-Screen)

    private static void renderWaypoints(GuiGraphics g, Minecraft mc, int sw, int sh) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();
        Font font = mc.font;

        for (HudOp.Waypoint wp : WAYPOINTS.values()) {
            if (!wp.dimension().isEmpty() && !wp.dimension().equals(curDim)) continue;
            double dx = wp.x() - p.getX();
            double dy = wp.y() - p.getEyeY();
            double dz = wp.z() - p.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (wp.maxDist() > 0 && dist > wp.maxDist()) continue;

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

            if (offscreen) {
                if (!wp.clampEdge()) continue;
                float cx = sw * 0.5f;
                float cy = sh * 0.5f;
                float vx = sx - cx;
                float vy = sy - cy;
                if (behind) {
                    vy = Math.abs(vy) + 20f;
                }
                float maxX = cx - margin;
                float maxY = cy - margin;
                float scale = Math.max(Math.abs(vx) / Math.max(1f, maxX), Math.abs(vy) / Math.max(1f, maxY));
                if (scale > 0.001f) {
                    sx = cx + vx / scale;
                    sy = cy + vy / scale;
                }
            }

            int px = Math.round(sx);
            int py = Math.round(sy);
            int col = (wp.color() >>> 24) == 0 ? (0xFF000000 | wp.color()) : wp.color();

            // Иконка предмета, текстура или стильный ромб-маркер
            boolean drewIcon = false;
            if (!wp.icon().isEmpty()) {
                String cleanIcon = wp.icon().strip().toLowerCase(java.util.Locale.ROOT);
                ResourceLocation rl = ResourceLocation.tryParse(cleanIcon.contains(":") ? cleanIcon : "minecraft:" + cleanIcon);
                if (rl != null) {
                    if (cleanIcon.endsWith(".png")) {
                        ClientResources.ensureGuiTexture(rl);
                        g.blit(rl, px - 6, py - 6, 12, 12, 0f, 0f, 1, 1, 1, 1);
                        drewIcon = true;
                    } else if (ForgeRegistries.ITEMS.containsKey(rl)) {
                        Item item = ForgeRegistries.ITEMS.getValue(rl);
                        if (item != null) {
                            g.pose().pushPose();
                            g.pose().translate(px, py, 0f);
                            g.pose().scale(0.75f, 0.75f, 1f);
                            g.renderItem(new ItemStack(item), -8, -8);
                            g.pose().popPose();
                            drewIcon = true;
                        }
                    }
                }
            }
            if (!drewIcon) {
                g.pose().pushPose();
                g.pose().translate(px, py, 0f);
                g.pose().mulPose(Axis.ZP.rotationDegrees(45f));
                g.fill(-5, -5, 5, 5, 0xCC0B101B);
                g.fill(-4, -4, 4, 4, col);
                g.fill(-2, -2, 2, 2, 0xFFFFFFFF);
                g.pose().popPose();
            }

            String distStr = dist < 10 ? String.format(Locale.ROOT, "%.1f", dist) : Integer.toString((int) Math.round(dist));
            String rawLbl = wp.label().isEmpty() ? (distStr + "m")
                    : ElementRenderer.placeholders(wp.label().replace("%%distance%%", "\u0000DIST\u0000")
                            .replace("%distance%", distStr).replace("\u0000DIST\u0000", "%distance%"), null, 0, 0)
                            .replace('&', '\u00a7');
            int tw = font.width(rawLbl);
            int lx = Mth.clamp(px - tw / 2, 4, sw - tw - 4);
            int ly = py + 8 > sh - 12 ? py - 16 : py + 8;
            g.fill(lx - 3, ly - 2, lx + tw + 3, ly + 9, 0xAA0A0E17);
            g.drawString(font, rawLbl, lx, ly, col, true);
        }
    }

    // ------------------------------------------------------------------ Виньетка, прицел, хитмаркер, дуга урона

    private static void renderVignette(GuiGraphics g, int w, int h, HudOp.OverlayFx fx, long now) {
        float pulse = fx.param1() > 0.01f
                ? (0.72f + 0.28f * Mth.sin((float) (now * 0.001 * fx.param1() * Math.PI * 2.0)))
                : 1.0f;
        int baseA = (fx.color() >>> 24) & 0xFF;
        if (baseA == 0) baseA = 150;
        int alpha = Mth.clamp(Math.round(baseA * Mth.clamp(fx.intensity(), 0.05f, 2.0f) * pulse), 0, 245);
        if (alpha <= 0) return;
        int rgb = fx.color() & 0x00FFFFFF;
        int edgeCol = (alpha << 24) | rgb;
        int bandH = Math.max(24, h / 3);
        int bandW = Math.max(24, w / 3);

        g.fillGradient(0, 0, w, bandH, edgeCol, rgb);
        g.fillGradient(0, h - bandH, w, h, rgb, edgeCol);

        Matrix4f mat = g.pose().last().pose();
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        int r = (rgb >> 16) & 0xFF, gr = (rgb >> 8) & 0xFF, b = rgb & 0xFF;

        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        // Левый градиент
        buf.vertex(mat, 0, 0, 0).color(r, gr, b, alpha).endVertex();
        buf.vertex(mat, 0, h, 0).color(r, gr, b, alpha).endVertex();
        buf.vertex(mat, bandW, h, 0).color(r, gr, b, 0).endVertex();
        buf.vertex(mat, bandW, 0, 0).color(r, gr, b, 0).endVertex();
        // Правый градиент
        buf.vertex(mat, w - bandW, 0, 0).color(r, gr, b, 0).endVertex();
        buf.vertex(mat, w - bandW, h, 0).color(r, gr, b, 0).endVertex();
        buf.vertex(mat, w, h, 0).color(r, gr, b, alpha).endVertex();
        buf.vertex(mat, w, 0, 0).color(r, gr, b, alpha).endVertex();
        tess.end();
        RenderSystem.disableBlend();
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
