package com.scriptcraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.WorldScreenPacket;
import com.scriptcraft.screen.BarElement;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.ImageElement;
import com.scriptcraft.screen.InputElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ListElement;
import com.scriptcraft.screen.ScreenAnim;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.SliderElement;
import com.scriptcraft.screen.SlotElement;
import com.scriptcraft.screen.TextElement;
import com.scriptcraft.screen.ToggleElement;
import com.scriptcraft.screen.WorldScreenEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Клиентский рендерер и рейкастер мировых интерактивных 3D-экранов (In-World NanoVG Surfaces).
 * Рисует сглаженные NanoVG-панели, текст, кнопки, прогресс-бары, тумблеры, ползунки и иконки предметов
 * прямо на 3D-плоскостях в мире с проекцией луча взгляда в пиксельные координаты экрана.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientWorldScreens {
    private static final Map<String, WorldScreenEntry> SCREENS = new LinkedHashMap<>();
    private static final Map<String, ClosingScreen> CLOSING_SCREENS = new LinkedHashMap<>();
    private static final Map<String, Float> HOVER_PROGRESS = new HashMap<>();

    private record ClosingScreen(WorldScreenEntry entry, long startedMs) {
    }

    public record Hit(WorldScreenEntry screen, float px, float py, double distance, int hoveredElementIndex, String sliderValue, boolean backSide) {
    }

    @Nullable
    private static Hit currentAimHit;

    private ClientWorldScreens() {
    }

    public static void reset() {
        SCREENS.clear();
        CLOSING_SCREENS.clear();
        HOVER_PROGRESS.clear();
        UiAnimEngine.clearScreenStates("ws_root:");
        UiAnimEngine.clearScreenStates("ws_el:");
        currentAimHit = null;
    }

    public static void applySync(WorldScreenPacket.Sync pkt) {
        switch (pkt.mode()) {
            case WorldScreenPacket.Sync.REPLACE_ALL -> {
                SCREENS.clear();
                CLOSING_SCREENS.clear();
                for (WorldScreenEntry e : pkt.entries()) {
                    SCREENS.put(e.id().toLowerCase(Locale.ROOT), e);
                }
            }
            case WorldScreenPacket.Sync.UPSERT -> {
                for (WorldScreenEntry e : pkt.entries()) {
                    String k = e.id().toLowerCase(Locale.ROOT);
                    boolean isNew = !SCREENS.containsKey(k);
                    CLOSING_SCREENS.remove(k);
                    SCREENS.put(k, e);
                    if (isNew) {
                        UiAnimEngine.resetEnterTime("ws_root:" + k);
                    }
                }
            }
            case WorldScreenPacket.Sync.REMOVE -> {
                String k = pkt.targetId().toLowerCase(Locale.ROOT);
                WorldScreenEntry removed = SCREENS.remove(k);
                if (removed != null && !removed.anim().exitAnim().isEmpty()) {
                    CLOSING_SCREENS.put(k, new ClosingScreen(removed, System.currentTimeMillis()));
                }
            }
            case WorldScreenPacket.Sync.CLEAR_ALL -> {
                SCREENS.clear();
                CLOSING_SCREENS.clear();
            }
            default -> {
            }
        }
    }

    /** Перехватывает ЛКМ/ПКМ игрока, если взгляд направлен на интерактивный элемент 3D-экрана. */
    public static boolean handleMouseClick(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || SCREENS.isEmpty()) {
            return false;
        }
        Hit hit = raycastScreens(mc, 1.0f);
        if (hit == null || hit.hoveredElementIndex() < 0) {
            return false;
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.05F));
        ModNetwork.sendToServer(new WorldScreenPacket.Interact(
                hit.screen().id(), hit.hoveredElementIndex(), hit.sliderValue()));
        return true;
    }

    /** Точное пересечение луча взгляда игрока со всеми 3D-экранами в текущем измерении. */
    @Nullable
    public static Hit raycastScreens(Minecraft mc, float partialTick) {
        if (mc.player == null || mc.level == null || SCREENS.isEmpty()) {
            return null;
        }
        String dim = mc.level.dimension().location().toString();
        Vec3 eye = mc.player.getEyePosition(partialTick);
        Vec3 look = mc.player.getViewVector(partialTick);

        Hit best = null;
        for (WorldScreenEntry s : SCREENS.values()) {
            if (!dim.equalsIgnoreCase(s.dimension())) {
                continue;
            }
            double maxDist = Math.max(1.5, s.interactDistance());
            double dx = eye.x - s.x();
            double dy = eye.y - s.y();
            double dz = eye.z - s.z();
            if (dx * dx + dy * dy + dz * dz > (maxDist + s.worldWidth() + s.worldHeight()) * (maxDist + s.worldWidth() + s.worldHeight())) {
                continue;
            }
            // Переводим луч в локальные координаты плоскости экрана: rotateX(-pitch) * rotateY(+yaw)
            float yawRad = s.yaw() * Mth.DEG_TO_RAD;
            float pitchRad = s.pitch() * Mth.DEG_TO_RAD;
            Vector3f relO = new Vector3f((float) dx, (float) dy, (float) dz);
            relO.rotateY(yawRad);
            relO.rotateX(-pitchRad);

            Vector3f relD = new Vector3f((float) look.x, (float) look.y, (float) look.z);
            relD.rotateY(yawRad);
            relD.rotateX(-pitchRad);

            if (Math.abs(relD.z) < 1.0E-5f) {
                continue;
            }
            if (!s.doubleSided() && relO.z <= 0.0f) {
                continue;
            }
            float t = -relO.z / relD.z;
            if (t < 0.05f || t > maxDist) {
                continue;
            }
            if (best != null && t >= best.distance()) {
                continue;
            }
            float localX = relO.x + relD.x * t;
            float localY = relO.y + relD.y * t;
            // При взгляде с обратной стороны двустороннего экрана зеркалим X, чтобы кнопки совпадали
            boolean hitBackSide = s.doubleSided() && relO.z < 0.0f;
            if (hitBackSide) {
                localX = -localX;
            }
            float halfW = s.worldWidth() * 0.5f;
            float halfH = s.worldHeight() * 0.5f;
            if (localX < -halfW || localX > halfW || localY < -halfH || localY > halfH) {
                continue;
            }
            float px = (localX / s.worldWidth() + 0.5f) * s.resWidth();
            float py = (0.5f - localY / s.worldHeight()) * s.resHeight();

            int hitIdx = findInteractiveElementAt(mc.font, s, px, py);
            String sliderVal = "";
            if (hitIdx >= 0) {
                ScreenElement hitEl = s.elements().get(hitIdx);
                if (hitEl instanceof SliderElement sl) {
                    int[] box = resolveBounds(mc.font, s.resWidth(), s.resHeight(), sl);
                    float ratio = Mth.clamp((px - box[0]) / Math.max(1f, (float) box[2]), 0f, 1f);
                    double val = sl.min() + ratio * (sl.max() - sl.min());
                    if (sl.step() > 0) {
                        val = Math.round(val / sl.step()) * sl.step();
                    }
                    sliderVal = String.format(Locale.ROOT, "%.3f", Mth.clamp(val, sl.min(), sl.max()));
                } else if (hitEl instanceof ListElement list) {
                    int[] box = resolveBounds(mc.font, s.resWidth(), s.resHeight(), list);
                    int rowH = Math.max(10, list.rowHeight() > 0 ? list.rowHeight() : 16);
                    int rowIdx = Math.max(0, Math.min(list.rows().size() - 1, (int) ((py - box[1]) / (float) rowH)));
                    sliderVal = "row:" + rowIdx;
                }
            }
            best = new Hit(s, px, py, t, hitIdx, sliderVal, hitBackSide);
        }
        return best;
    }

    private static int findInteractiveElementAt(Font font, WorldScreenEntry screen, float px, float py) {
        int found = -1;
        int bestLayer = Integer.MIN_VALUE;
        List<ScreenElement> elems = screen.elements();
        for (int i = 0; i < elems.size(); i++) {
            ScreenElement el = elems.get(i);
            if (!isInteractive(el)) {
                continue;
            }
            int[] b = resolveBounds(font, screen.resWidth(), screen.resHeight(), el);
            if (px >= b[0] && px <= b[0] + b[2] && py >= b[1] && py <= b[1] + b[3]) {
                if (el.layout().layer() >= bestLayer) {
                    bestLayer = el.layout().layer();
                    found = i;
                }
            }
        }
        return found;
    }

    private static boolean isInteractive(ScreenElement el) {
        if (el instanceof ButtonElement || el instanceof ToggleElement || el instanceof SliderElement
                || el instanceof ListElement) {
            return true;
        }
        if (el instanceof TextElement t) return !ScreenMeta.rawAction(t.action()).isEmpty();
        if (el instanceof ImageElement img) return !ScreenMeta.rawAction(img.action()).isEmpty();
        if (el instanceof SlotElement s) return !ScreenMeta.rawAction(s.action()).isEmpty();
        return false;
    }

    private static int[] resolveBounds(Font font, int resW, int resH, ScreenElement el) {
        Layout l = el.layout();
        int w = l.width();
        int h = l.height();
        if (el instanceof TextElement t) {
            if (w <= 0) w = Math.max(8, font.width(t.text()));
            if (h <= 0) h = 10;
        } else if (el instanceof SlotElement) {
            if (w <= 0) w = 16;
            if (h <= 0) h = 16;
        } else {
            if (w <= 0) w = 80;
            if (h <= 0) h = 20;
        }
        int x = l.anchor().resolveX(resW, w, l.x());
        int y = l.anchor().resolveY(resH, h, l.y());
        return new int[]{x, y, w, h};
    }

    /** Отрисовка всех мировых 3D-экранов в текущем измерении (вызывается из RenderLevelStageEvent). */
    public static void renderWorld(PoseStack levelPose, Vec3 camPos, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || (SCREENS.isEmpty() && CLOSING_SCREENS.isEmpty())) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        CLOSING_SCREENS.values().removeIf(cs -> (nowMs - cs.startedMs()) >= cs.entry().anim().outMs());

        String dim = mc.level.dimension().location().toString();
        currentAimHit = raycastScreens(mc, partialTick);

        record DrawItem(WorldScreenEntry entry, boolean exiting, long exitElapsedMs) {}
        List<DrawItem> visible = new ArrayList<>();
        for (WorldScreenEntry s : SCREENS.values()) {
            if (!dim.equalsIgnoreCase(s.dimension())) continue;
            double dx = s.x() - camPos.x;
            double dy = s.y() - camPos.y;
            double dz = s.z() - camPos.z;
            if (dx * dx + dy * dy + dz * dz <= 68.0 * 68.0) {
                visible.add(new DrawItem(s, false, 0L));
            }
        }
        for (ClosingScreen cs : CLOSING_SCREENS.values()) {
            WorldScreenEntry s = cs.entry();
            if (!dim.equalsIgnoreCase(s.dimension())) continue;
            double dx = s.x() - camPos.x;
            double dy = s.y() - camPos.y;
            double dz = s.z() - camPos.z;
            if (dx * dx + dy * dy + dz * dz <= 68.0 * 68.0) {
                visible.add(new DrawItem(s, true, Math.max(0L, nowMs - cs.startedMs())));
            }
        }
        if (visible.isEmpty()) {
            return;
        }
        // Рисуем от дальних к ближним для корректного альфа-смешивания полупрозрачных панелей
        visible.sort(Comparator.comparingDouble((DrawItem d) -> {
            WorldScreenEntry s = d.entry();
            return -((s.x() - camPos.x) * (s.x() - camPos.x) + (s.y() - camPos.y) * (s.y() - camPos.y) + (s.z() - camPos.z) * (s.z() - camPos.z));
        }));

        GuiGraphics gg = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        RenderSystem.enableDepthTest();
        // Отключаем запись в буфер глубины, оставляя проверку глубины — стены/игроки перекрывают экран,
        // но слои и текст внутри одного 3D-экрана НИКОГДА не мерцают и не Z-файтятся друг с другом!
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.polygonOffset(-1.5f, -1.5f);
        RenderSystem.enablePolygonOffset();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        try {
            for (DrawItem item : visible) {
                WorldScreenEntry screen = item.entry();
                // Вычисляем, с какой стороны экрана находится камера, и рисуем ТОЛЬКО видимую сторону
                Vector3f camRel = new Vector3f(
                        (float) (camPos.x - screen.x()),
                        (float) (camPos.y - screen.y()),
                        (float) (camPos.z - screen.z()));
                camRel.rotateY(screen.yaw() * Mth.DEG_TO_RAD);
                camRel.rotateX(-screen.pitch() * Mth.DEG_TO_RAD);
                boolean cameraOnBack = camRel.z < 0.0f;
                if (cameraOnBack && !screen.doubleSided()) {
                    continue;
                }
                renderSingleScreen(mc, gg, levelPose, camPos, screen, cameraOnBack, item.exiting(), item.exitElapsedMs(), nowMs, nowNs);
            }
            gg.flush();
        } finally {
            ElementRenderer.setAlphaMultiplier(1.0f);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static void renderSingleScreen(Minecraft mc, GuiGraphics gg, PoseStack levelPose,
                                           Vec3 camPos, WorldScreenEntry screen, boolean backSide,
                                           boolean exiting, long exitElapsedMs, long nowMs, long nowNs) {
        int resW = Math.max(32, screen.resWidth());
        int resH = Math.max(32, screen.resHeight());
        float scaleX = screen.worldWidth() / (float) resW;
        float scaleY = screen.worldHeight() / (float) resH;

        ScreenAnim sa = screen.anim();
        UiAnimEngine.Transform rootTr = UiAnimEngine.Transform.IDENTITY;
        if (sa != null && !sa.isEmpty()) {
            UiAnimEngine.AnimConfig rootCfg = new UiAnimEngine.AnimConfig(
                    "", sa.enterAnim(), sa.exitAnim(), sa.idleAnim(),
                    sa.inMs(), sa.outMs(), 130, 0, sa.amp(), sa.ease());
            rootTr = UiAnimEngine.compute("ws_root:" + screen.id().toLowerCase(Locale.ROOT),
                    rootCfg, false, exiting, exitElapsedMs, nowMs, nowNs);
            if (rootTr.alpha() <= 0.005f) {
                return;
            }
        }

        PoseStack pose = gg.pose();
        pose.pushPose();
        pose.last().pose().set(levelPose.last().pose());
        pose.translate(screen.x() - camPos.x, screen.y() - camPos.y, screen.z() - camPos.z);
        pose.mulPose(Axis.YP.rotationDegrees(-screen.yaw() + (backSide ? 180.0f : 0.0f)));
        pose.mulPose(Axis.XP.rotationDegrees(backSide ? -screen.pitch() : screen.pitch()));
        // Сдвигаем начало (0, 0) в левый верхний угол 3D-полотна, ось Y направлена вниз
        pose.translate(-screen.worldWidth() * 0.5f, screen.worldHeight() * 0.5f, 0.006f);
        pose.scale(scaleX, -scaleY, 0.0025f);

        if (rootTr.hasMatrix()) {
            UiAnimEngine.applyMatrix(gg, rootTr, resW * 0.5f, resH * 0.5f);
        }
        float rootAlpha = rootTr.alpha();
        if (rootAlpha < 0.995f) {
            ElementRenderer.setAlphaMultiplier(rootAlpha);
            RenderSystem.setShaderColor(1f, 1f, 1f, rootAlpha);
        }

        List<Integer> order = new ArrayList<>(screen.elements().size());
        for (int i = 0; i < screen.elements().size(); i++) order.add(i);
        order.sort(Comparator.comparingInt(i -> screen.elements().get(i).layout().layer()));

        boolean isHitScreen = !exiting && currentAimHit != null && currentAimHit.screen().id().equalsIgnoreCase(screen.id());

        int mx = isHitScreen ? Math.round(currentAimHit.px()) : -9999;
        int my = isHitScreen ? Math.round(currentAimHit.py()) : -9999;

        int zStep = 0;
        for (int idx : order) {
            ScreenElement el = screen.elements().get(idx);
            if (ScreenMeta.isHidden(el)) {
                continue;
            }
            boolean hovered = isHitScreen && currentAimHit.hoveredElementIndex() == idx;
            String hKey = screen.id() + "#" + idx;
            float curHov = HOVER_PROGRESS.getOrDefault(hKey, 0f);
            float nextHov = Mth.lerp(0.28f, curHov, hovered ? 1f : 0f);
            HOVER_PROGRESS.put(hKey, nextHov);

            pose.pushPose();
            // Чёткое разделение по Z для каждого слоя + depthMask(false) полностью убирают Z-fighting!
            pose.translate(0f, 0f, (++zStep) * 0.8f);
            renderElement2D(mc, gg, screen.id(), idx, resW, resH, el, nextHov, mx, my, nowMs, nowNs, rootAlpha);
            gg.flush();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            pose.popPose();
        }

        // Лазерный курсор на активной стороне 3D-экрана, когда игрок смотрит на него в пределах дистанции клика
        if (isHitScreen && backSide == currentAimHit.backSide()) {
            pose.pushPose();
            pose.translate(0f, 0f, (zStep + 2) * 0.8f);
            float cx = currentAimHit.px();
            float cy = currentAimHit.py();
            boolean overInteractive = currentAimHit.hoveredElementIndex() >= 0;
            int dotCol = overInteractive ? 0xFF34D399 : 0xDD38BDF8;
            NanoVgEngine.nvgFillRoundedSolid(gg, cx - 3.0f, cy - 3.0f, 6.0f, 6.0f, 3.0f, 0x55000000);
            pose.translate(0f, 0f, 0.25f);
            NanoVgEngine.nvgFillRoundedSolid(gg, cx - 2.2f, cy - 2.2f, 4.4f, 4.4f, 2.2f, dotCol);
            gg.flush();
            RenderSystem.depthMask(false);
            pose.popPose();
        }

        if (rootAlpha < 0.995f) {
            ElementRenderer.setAlphaMultiplier(1.0f);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        pose.popPose();
    }

    private static void renderElement2D(Minecraft mc, GuiGraphics gg, String screenId, int idx, int resW, int resH,
                                        ScreenElement el, float hover, int mx, int my, long nowMs, long nowNs, float rootAlpha) {
        Font font = mc.font;
        int[] b = resolveBounds(font, resW, resH, el);
        float x = b[0], y = b[1], w = b[2], h = b[3];

        UiAnimEngine.AnimConfig animCfg = UiAnimEngine.AnimConfig.from(el);
        UiAnimEngine.Transform uiTr = animCfg.isEmpty()
                ? UiAnimEngine.Transform.IDENTITY
                : UiAnimEngine.compute(
                        "ws_el:" + screenId + ":" + idx + "_" + ScreenMeta.elementId(el),
                        animCfg, hover > 0.5f, false, 0L, nowMs, nowNs);

        if (uiTr.hasMatrix()) {
            UiAnimEngine.applyMatrix(gg, uiTr, x + w * 0.5f, y + h * 0.5f);
        } else if (hover > 0.01f && isInteractive(el)) {
            float scaleBoost = 1.0f + 0.035f * hover;
            float cx = x + w * 0.5f;
            float cy = y + h * 0.5f;
            gg.pose().translate(cx, cy - 0.8f * hover, 0f);
            gg.pose().scale(scaleBoost, scaleBoost, 1f);
            gg.pose().translate(-cx, -cy, 0f);
        }

        float effAlpha = rootAlpha * uiTr.alpha();
        if (effAlpha <= 0.005f) return;
        if (effAlpha < 0.995f) {
            ElementRenderer.setAlphaMultiplier(effAlpha);
            RenderSystem.setShaderColor(1f, 1f, 1f, effAlpha);
        }

        if (el instanceof ButtonElement btn) {
            ScreenMeta.BoxStyle bs = ScreenMeta.boxStyle(btn);
            boolean isNvg = ScreenMeta.isNanoVg(btn);
            int baseCol = el.layout().color();
            if ((baseCol >>> 24) == 0) baseCol = 0xEE1E293B;
            if (isNvg) {
                NanoVgEngine.drawNanoButton(gg, Math.round(x), Math.round(y), Math.round(w), Math.round(h), baseCol, bs, hover > 0.45f, false);
            } else if (bs != null) {
                ElementRenderer.renderBoxStyle(gg, bs, Math.round(x), Math.round(y), Math.round(w), Math.round(h), baseCol, hover > 0.45f);
            } else {
                int fillCol = hover > 0.05f ? brighten(baseCol, 0.16f * hover) : baseCol;
                int borderCol = hover > 0.05f ? 0xFF38BDF8 : 0x6694A3B8;
                NanoVgEngine.nvgFillRoundedSolid(gg, x, y, w, h, 5f, fillCol);
                gg.pose().translate(0f, 0f, 0.15f);
                NanoVgEngine.nvgStrokeRoundedRect(gg, x, y, w, h, 5f, 1.0f, borderCol, borderCol);
            }
            gg.pose().translate(0f, 0f, 0.35f);
            String btnFont = ScreenMeta.fontName(btn);
            int fSize = ScreenMeta.fontSize(btn);
            int tw = NanoVgEngine.measureWidth(font, btnFont, fSize, btn.label());
            int lh = NanoVgEngine.lineHeight(font, btnFont, fSize);
            NanoVgEngine.drawTextLine(gg, font, btnFont, fSize, btn.label(),
                    Math.round(x + (w - tw) * 0.5f), Math.round(y + (h - lh) * 0.5f), 0xFFFFFFFF, true);
            return;
        }

        if (el instanceof ToggleElement tg) {
            int pillCol = tg.value() ? 0xFF10B981 : 0xFF334155;
            NanoVgEngine.nvgFillRoundedSolid(gg, x, y + (h - 12f) * 0.5f, 24f, 12f, 6f, pillCol);
            gg.pose().translate(0f, 0f, 0.25f);
            float knobX = tg.value() ? (x + 13f) : (x + 2f);
            NanoVgEngine.nvgFillRoundedSolid(gg, knobX, y + (h - 8f) * 0.5f, 8f, 8f, 4f, 0xFFFFFFFF);
            if (!tg.label().isEmpty()) {
                gg.drawString(font, tg.label(), Math.round(x + 29f), Math.round(y + (h - 8f) * 0.5f), 0xFFFFFFFF, true);
            }
            return;
        }

        if (el instanceof SliderElement sl) {
            NanoVgEngine.nvgFillRoundedSolid(gg, x, y + h * 0.5f - 3f, w, 6f, 3f, 0xFF1E293B);
            float ratio = (float) Mth.clamp((sl.value() - sl.min()) / Math.max(0.0001, sl.max() - sl.min()), 0.0, 1.0);
            int fillCol = el.layout().color() != 0 ? el.layout().color() : 0xFF38BDF8;
            gg.pose().translate(0f, 0f, 0.15f);
            if (ratio > 0.01f) {
                NanoVgEngine.nvgFillRoundedSolid(gg, x, y + h * 0.5f - 3f, w * ratio, 6f, 3f, fillCol);
            }
            gg.pose().translate(0f, 0f, 0.20f);
            NanoVgEngine.nvgFillRoundedSolid(gg, x + w * ratio - 4f, y + h * 0.5f - 6f, 8f, 12f, 4f, 0xFFFFFFFF);
            if (!sl.label().isEmpty()) {
                gg.drawString(font, sl.label(), Math.round(x), Math.round(y - 9f), 0xFFE2E8F0, true);
            }
            return;
        }

        if (el instanceof InputElement in) {
            NanoVgEngine.nvgFillRoundedSolid(gg, x, y, w, h, 4f, 0xDD0F172A);
            gg.pose().translate(0f, 0f, 0.15f);
            NanoVgEngine.nvgStrokeRoundedRect(gg, x, y, w, h, 4f, 1.0f, 0xFF475569, 0xFF475569);
            gg.pose().translate(0f, 0f, 0.25f);
            String shown = in.value().isEmpty() ? in.placeholder() : in.value();
            int col = in.value().isEmpty() ? 0xFF64748B : 0xFFF1F5F9;
            String inFont = ScreenMeta.fontName(in);
            int effSize = ScreenMeta.fontSize(in);
            byte ha = ScreenMeta.hAlign(in) == ScreenMeta.ALIGN_AUTO ? ScreenMeta.ALIGN_LEFT : ScreenMeta.hAlign(in);
            byte va = ScreenMeta.vAlign(in) == ScreenMeta.VALIGN_AUTO ? ScreenMeta.VALIGN_MIDDLE : ScreenMeta.vAlign(in);
            NanoVgEngine.drawAlignedText(gg, font, inFont, effSize, shown, Math.round(x + 5f), Math.round(y),
                    Math.max(4, Math.round(w - 10f)), Math.round(h), ha, va, ScreenMeta.wrapWidth(in), col, false);
            return;
        }

        if (el instanceof SlotElement slot) {
            ResourceLocation rl = ResourceLocation.tryParse(slot.value());
            if (rl != null) {
                Item item = ForgeRegistries.ITEMS.getValue(rl);
                if (item != null) {
                    gg.renderItem(new ItemStack(item, Math.max(1, slot.count())), Math.round(x), Math.round(y));
                }
            }
            return;
        }

        // Все остальные элементы (NanoVG box с градиентами/тенями/скруглением, Text со шрифтами, Bar, Image, List, Entity)
        // рисуются единым движком ElementRenderer!
        ElementRenderer.render(gg, font, el, resW, resH, mx, my);
    }

    private static float parseFloatSafe(String s, float fallback) {
        if (s == null || s.isEmpty()) return fallback;
        try {
            return Float.parseFloat(s.strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int brighten(int argb, float amount) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, Math.round(((argb >> 16) & 0xFF) + 255f * amount));
        int g = Math.min(255, Math.round(((argb >> 8) & 0xFF) + 255f * amount));
        int b = Math.min(255, Math.round((argb & 0xFF) + 255f * amount));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
