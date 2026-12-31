package com.scriptcraft.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.network.WorldScreenPacket;
import com.scriptcraft.screen.ButtonElement;
import com.scriptcraft.screen.ImageElement;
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
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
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
    private static final float WORLD_Z_SCALE = 0.0025f;
    private static final Map<String, WorldScreenEntry> SCREENS = new LinkedHashMap<>();
    private static final Map<String, ClosingScreen> CLOSING_SCREENS = new LinkedHashMap<>();
    private static final Map<String, Float> HOVER_PROGRESS = new HashMap<>();
    /** Прокрутка ListElement на 3D-экранах (ключ: screenId#elementIndex). */
    private static final Map<String, Integer> LIST_SCROLLS = new HashMap<>();
    @Nullable
    private static String dragScrollScreenKey = null;
    private static int dragScrollElIdx = -1;
    /** Кэш отсортированных по слоям индексов элементов — без аллокаций и сортировок на каждый кадр. */
    private static final Map<WorldScreenEntry, int[]> SORTED_ORDER_CACHE = new IdentityHashMap<>();
    /**
     * Выделенный лёгкий BufferSource исключительно для 3D-экранов:
     * вызовы flush() внутри NanoVG / слотов / сущностей НЕ сбрасывают 50+ батчей всего мира Minecraft!
     */
    private static final MultiBufferSource.BufferSource WORLD_SCREEN_BUFFERS =
            MultiBufferSource.immediate(new BufferBuilder(65536));

    private record ClosingScreen(WorldScreenEntry entry, long startedMs) {
    }

    public record Hit(WorldScreenEntry screen, float px, float py, double distance, int hoveredElementIndex, String sliderValue, boolean backSide) {
    }

    @Nullable
    private static Hit currentAimHit;

    private ClientWorldScreens() {
    }

    public static boolean isEmpty() {
        return SCREENS.isEmpty();
    }

    public static java.util.Collection<WorldScreenEntry> activeScreens() {
        return SCREENS.values();
    }

    public static void reset() {
        SCREENS.clear();
        CLOSING_SCREENS.clear();
        HOVER_PROGRESS.clear();
        LIST_SCROLLS.clear();
        dragScrollScreenKey = null;
        dragScrollElIdx = -1;
        SORTED_ORDER_CACHE.clear();
        UiAnimEngine.clearScreenStates("ws_root:");
        UiAnimEngine.clearScreenStates("ws_el:");
        ClientPiPCameraEngine.reset();
        currentAimHit = null;
    }

    public static void applySync(WorldScreenPacket.Sync pkt) {
        SORTED_ORDER_CACHE.clear();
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

    private static String listKey(String screenId, int idx) {
        return screenId.toLowerCase(Locale.ROOT) + "#" + idx;
    }

    private static int getListScroll(String screenId, int idx) {
        return Math.max(0, LIST_SCROLLS.getOrDefault(listKey(screenId, idx), 0));
    }

    private static void setListScroll(String screenId, int idx, int val, int maxScroll) {
        int clamped = Math.max(0, Math.min(Math.max(0, maxScroll), val));
        LIST_SCROLLS.put(listKey(screenId, idx), clamped);
    }

    /** Прокрутка списка (ListElement) на 3D-экране колёсиком мыши, когда игрок смотрит на него. */
    public static boolean handleMouseScroll(Minecraft mc, double scrollDelta) {
        if (mc.player == null || mc.level == null || mc.screen != null || SCREENS.isEmpty() || Math.abs(scrollDelta) < 1e-4) {
            return false;
        }
        Hit hit = raycastScreens(mc, 1.0f);
        if (hit == null) return false;
        int listIdx = findScrollableListAt(mc.font, hit.screen(), hit.px(), hit.py());
        if (listIdx < 0) return false;
        ListElement list = (ListElement) hit.screen().elements().get(listIdx);
        int maxSc = ElementRenderer.listMaxScroll(mc.font, list, hit.screen().resWidth(), hit.screen().resHeight());
        if (maxSc <= 0) return false;
        int step = Math.max(12, (list.rowHeight() > 0 ? list.rowHeight() : 16) * 2);
        int cur = getListScroll(hit.screen().id(), listIdx);
        int next = cur + (scrollDelta < 0 ? step : -step);
        setListScroll(hit.screen().id(), listIdx, next, maxSc);
        return true;
    }

    /** Перехватывает ЛКМ/ПКМ игрока, если взгляд направлен на скроллбар списка или кликабельный элемент 3D-экрана. */
    public static boolean handleMouseClick(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || SCREENS.isEmpty()) {
            return false;
        }
        Hit hit = raycastScreens(mc, 1.0f);
        if (hit == null) {
            return false;
        }
        // 1. Сначала проверяем клик по полосе прокрутки (слайдеру) любого ListElement под курсором!
        int listIdx = findScrollableListAt(mc.font, hit.screen(), hit.px(), hit.py());
        if (listIdx >= 0) {
            ListElement list = (ListElement) hit.screen().elements().get(listIdx);
            int dragVal = ElementRenderer.listScrollbarDrag(mc.font, list, hit.screen().resWidth(), hit.screen().resHeight(), hit.px(), hit.py(), false);
            if (dragVal >= 0) {
                int maxSc = ElementRenderer.listMaxScroll(mc.font, list, hit.screen().resWidth(), hit.screen().resHeight());
                setListScroll(hit.screen().id(), listIdx, dragVal, maxSc);
                dragScrollScreenKey = hit.screen().id().toLowerCase(Locale.ROOT);
                dragScrollElIdx = listIdx;
                return true;
            }
        }
        if (hit.hoveredElementIndex() < 0) {
            return false;
        }
        ScreenElement hitEl = hit.screen().elements().get(hit.hoveredElementIndex());
        playClickSound(mc, hit.screen().effectiveClickSound(hitEl));
        ModNetwork.sendToServer(new WorldScreenPacket.Interact(
                hit.screen().id(), hit.hoveredElementIndex(), hit.sliderValue()));
        return true;
    }

    private static void playClickSound(Minecraft mc, @Nullable String soundSpec) {
        String s = soundSpec == null ? "" : soundSpec.strip();
        if (s.equalsIgnoreCase("none") || s.equalsIgnoreCase("off") || s.equalsIgnoreCase("silent") || s.equalsIgnoreCase("false")) {
            return;
        }
        if (s.isEmpty() || s.equalsIgnoreCase("default")) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.05F));
            return;
        }
        net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(s.contains(":") ? s : ("minecraft:" + s));
        if (rl != null) {
            net.minecraft.sounds.SoundEvent se = net.minecraftforge.registries.ForgeRegistries.SOUND_EVENTS.getValue(rl);
            if (se == null) {
                se = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(rl);
            }
            mc.getSoundManager().play(SimpleSoundInstance.forUI(se, 1.0F));
        } else {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.05F));
        }
    }

    private static int findScrollableListAt(Font font, WorldScreenEntry screen, float px, float py) {
        int found = -1;
        int bestLayer = Integer.MIN_VALUE;
        List<ScreenElement> elems = screen.elements();
        for (int i = 0; i < elems.size(); i++) {
            ScreenElement el = elems.get(i);
            if (!(el instanceof ListElement) || ScreenMeta.isHidden(el)) continue;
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

    private static final long HOLO_EPOCH_NS = System.nanoTime();

    /**
     * Вычисляет эффективные углы [yaw, pitch] 3D-экрана с учётом режима голограммы:
     * HOLO_SPIN — непрерывный поворот на месте вокруг оси Y;
     * HOLO_BILLBOARD — всегда поворачивается лицом к камере (Yaw + Pitch);
     * HOLO_VERTICAL — поворачивается к камере только по горизонтали (Yaw).
     */
    public static float[] effectiveAngles(WorldScreenEntry s, Vec3 viewerPos, long nowNs) {
        byte mode = s.hologramMode();
        if (mode == WorldScreenEntry.HOLO_SPIN) {
            float spd = Math.abs(s.spinSpeed()) < 0.001f ? 45.0f : s.spinSpeed();
            double sec = (nowNs - HOLO_EPOCH_NS) * 1.0E-9D;
            float yaw = (float) ((s.yaw() + sec * spd) % 360.0D);
            return new float[]{yaw, s.pitch()};
        }
        if (mode == WorldScreenEntry.HOLO_BILLBOARD || mode == WorldScreenEntry.HOLO_VERTICAL) {
            double dx = viewerPos.x - s.x();
            double dy = viewerPos.y - s.y();
            double dz = viewerPos.z - s.z();
            double horiz = Math.sqrt(dx * dx + dz * dz);
            float yaw = horiz > 1.0E-5D ? (float) Math.toDegrees(Math.atan2(-dx, dz)) : s.yaw();
            float pitch = mode == WorldScreenEntry.HOLO_BILLBOARD
                    ? (float) Math.toDegrees(-Math.atan2(dy, Math.max(1.0E-5D, horiz)))
                    : s.pitch();
            return new float[]{yaw, pitch};
        }
        return new float[]{s.yaw(), s.pitch()};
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
        long nowNs = System.nanoTime();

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
            float[] ang = effectiveAngles(s, eye, nowNs);
            boolean dbl = s.effectiveDoubleSided();
            // Переводим луч в локальные координаты плоскости экрана: rotateX(-pitch) * rotateY(+yaw)
            float yawRad = ang[0] * Mth.DEG_TO_RAD;
            float pitchRad = ang[1] * Mth.DEG_TO_RAD;
            Vector3f relO = new Vector3f((float) dx, (float) dy, (float) dz);
            relO.rotateY(yawRad);
            relO.rotateX(-pitchRad);

            Vector3f relD = new Vector3f((float) look.x, (float) look.y, (float) look.z);
            relD.rotateY(yawRad);
            relD.rotateX(-pitchRad);

            if (Math.abs(relD.z) < 1.0E-5f) {
                continue;
            }
            if (!dbl && relO.z <= 0.0f) {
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
            boolean hitBackSide = dbl && relO.z < 0.0f;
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
                    int scroll = getListScroll(s.id(), hitIdx);
                    int rowIdx = ElementRenderer.findListRowIndex(mc.font, list, s.resWidth(), s.resHeight(), px, py, scroll);
                    sliderVal = rowIdx >= 0 ? ("row:" + rowIdx) : "";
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
            if (!screen.isElementClickable(el)) {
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

    private static boolean isInteractive(WorldScreenEntry screen, ScreenElement el) {
        return screen.isElementClickable(el);
    }

    private static int[] resolveBounds(Font font, int resW, int resH, ScreenElement el) {
        return ElementRenderer.elementBounds(font, el, resW, resH);
    }

    private static int[] sortedOrder(WorldScreenEntry screen) {
        int[] cached = SORTED_ORDER_CACHE.get(screen);
        if (cached != null) return cached;
        int n = screen.elements().size();
        Integer[] boxed = new Integer[n];
        for (int i = 0; i < n; i++) boxed[i] = i;
        java.util.Arrays.sort(boxed, Comparator.comparingInt(i -> screen.elements().get(i).layout().layer()));
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = boxed[i];
        SORTED_ORDER_CACHE.put(screen, out);
        return out;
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
        Vec3 camLook = mc.gameRenderer.getMainCamera().getLookVector() != null
                ? new Vec3(mc.gameRenderer.getMainCamera().getLookVector())
                : mc.player.getViewVector(partialTick);
        currentAimHit = raycastScreens(mc, partialTick);
        // Непрерывное перетаскивание ползунка (слайдера) списка на 3D-экране пока зажата ЛКМ или ПКМ!
        if (dragScrollScreenKey != null && dragScrollElIdx >= 0) {
            long win = mc.getWindow().getWindow();
            boolean held = org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS
                    || org.lwjgl.glfw.GLFW.glfwGetMouseButton(win, org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            if (!held || mc.screen != null) {
                dragScrollScreenKey = null;
                dragScrollElIdx = -1;
            } else if (currentAimHit != null && currentAimHit.screen().id().equalsIgnoreCase(dragScrollScreenKey)
                    && dragScrollElIdx < currentAimHit.screen().elements().size()
                    && currentAimHit.screen().elements().get(dragScrollElIdx) instanceof ListElement dragList) {
                int dragVal = ElementRenderer.listScrollbarDrag(mc.font, dragList,
                        currentAimHit.screen().resWidth(), currentAimHit.screen().resHeight(),
                        currentAimHit.px(), currentAimHit.py(), true);
                if (dragVal >= 0) {
                    int maxSc = ElementRenderer.listMaxScroll(mc.font, dragList,
                            currentAimHit.screen().resWidth(), currentAimHit.screen().resHeight());
                    setListScroll(dragScrollScreenKey, dragScrollElIdx, dragVal, maxSc);
                }
            }
        }

        record DrawItem(WorldScreenEntry entry, boolean exiting, long exitElapsedMs, double distSq) {}
        List<DrawItem> visible = new ArrayList<>();
        for (WorldScreenEntry s : SCREENS.values()) {
            if (!dim.equalsIgnoreCase(s.dimension())) continue;
            double dx = s.x() - camPos.x;
            double dy = s.y() - camPos.y;
            double dz = s.z() - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > 68.0 * 68.0) continue;
            // Быстрая отсечка экранов, которые полностью позади плоскости камеры
            double boundR = Math.hypot(s.worldWidth(), s.worldHeight()) * 0.6 + 0.5;
            if (dx * camLook.x + dy * camLook.y + dz * camLook.z < -boundR) continue;
            visible.add(new DrawItem(s, false, 0L, distSq));
        }
        for (ClosingScreen cs : CLOSING_SCREENS.values()) {
            WorldScreenEntry s = cs.entry();
            if (!dim.equalsIgnoreCase(s.dimension())) continue;
            double dx = s.x() - camPos.x;
            double dy = s.y() - camPos.y;
            double dz = s.z() - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > 68.0 * 68.0) continue;
            double boundR = Math.hypot(s.worldWidth(), s.worldHeight()) * 0.6 + 0.5;
            if (dx * camLook.x + dy * camLook.y + dz * camLook.z < -boundR) continue;
            visible.add(new DrawItem(s, true, Math.max(0L, nowMs - cs.startedMs()), distSq));
        }
        if (visible.isEmpty()) {
            return;
        }
        // Рисуем от дальних к ближним для корректного альфа-смешивания полупрозрачных панелей
        if (visible.size() > 1) {
            visible.sort((a, b) -> Double.compare(b.distSq(), a.distSq()));
        }

        GuiGraphics gg = new GuiGraphics(mc, WORLD_SCREEN_BUFFERS);
        RenderSystem.enableDepthTest();
        // Отключаем запись в буфер глубины для 2D-слоёв, оставляя проверку глубины — стены/игроки перекрывают экран,
        // а слои и текст внутри одного 3D-экрана НИКОГДА не мерцают и не Z-файтятся друг с другом.
        // 3D-слоты и 3D-сущности локально включают depthMask(true) и enableCull() только на время своей отрисовки.
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.polygonOffset(-1.5f, -1.5f);
        RenderSystem.enablePolygonOffset();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();

        try {
            for (DrawItem item : visible) {
                WorldScreenEntry screen = item.entry();
                String capId = ClientPiPCameraEngine.capturingScreenId();
                if (capId != null && capId.equalsIgnoreCase(screen.id())) {
                    continue;
                }
                float[] ang = effectiveAngles(screen, camPos, nowNs);
                // Вычисляем, с какой стороны экрана находится камера, и рисуем ТОЛЬКО видимую сторону
                Vector3f camRel = new Vector3f(
                        (float) (camPos.x - screen.x()),
                        (float) (camPos.y - screen.y()),
                        (float) (camPos.z - screen.z()));
                camRel.rotateY(ang[0] * Mth.DEG_TO_RAD);
                camRel.rotateX(-ang[1] * Mth.DEG_TO_RAD);
                boolean cameraOnBack = camRel.z < 0.0f;
                if (cameraOnBack && !screen.effectiveDoubleSided()) {
                    continue;
                }
                renderSingleScreen(mc, gg, levelPose, camPos, screen, ang[0], ang[1], cameraOnBack, item.exiting(), item.exitElapsedMs(), nowMs, nowNs);
            }
            gg.flush();
        } finally {
            ElementRenderer.endWorld3D();
            ElementRenderer.setAlphaMultiplier(1.0f);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            Lighting.setupLevel(levelPose.last().pose());
        }
    }

    private static void renderSingleScreen(Minecraft mc, GuiGraphics gg, PoseStack levelPose,
                                           Vec3 camPos, WorldScreenEntry screen, float effYaw, float effPitch,
                                           boolean backSide, boolean exiting, long exitElapsedMs, long nowMs, long nowNs) {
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

        ElementRenderer.beginWorld3D(scaleX, scaleY, WORLD_Z_SCALE);
        PoseStack pose = gg.pose();
        pose.pushPose();
        pose.last().pose().set(levelPose.last().pose());
        pose.translate(screen.x() - camPos.x, screen.y() - camPos.y, screen.z() - camPos.z);
        pose.mulPose(Axis.YP.rotationDegrees(-effYaw + (backSide ? 180.0f : 0.0f)));
        pose.mulPose(Axis.XP.rotationDegrees(backSide ? -effPitch : effPitch));
        // Сдвигаем начало (0, 0) в левый верхний угол 3D-полотна, ось Y направлена вниз
        pose.translate(-screen.worldWidth() * 0.5f, screen.worldHeight() * 0.5f, 0.006f);
        pose.scale(scaleX, -scaleY, WORLD_Z_SCALE);

        if (rootTr.hasMatrix()) {
            UiAnimEngine.applyMatrix(gg, rootTr, resW * 0.5f, resH * 0.5f);
        }
        float rootAlpha = rootTr.alpha();
        if (rootAlpha < 0.995f) {
            ElementRenderer.setAlphaMultiplier(rootAlpha);
            RenderSystem.setShaderColor(1f, 1f, 1f, rootAlpha);
        }

        int[] order = sortedOrder(screen);
        boolean isHitScreen = !exiting && currentAimHit != null && currentAimHit.screen().id().equalsIgnoreCase(screen.id());
        int hoveredIdx = isHitScreen ? currentAimHit.hoveredElementIndex() : -1;

        int mx = isHitScreen ? Math.round(currentAimHit.px()) : -9999;
        int my = isHitScreen ? Math.round(currentAimHit.py()) : -9999;

        int zStep = 0;
        for (int idx : order) {
            ScreenElement el = screen.elements().get(idx);
            if (ScreenMeta.isHidden(el)) {
                continue;
            }
            float nextHov = 0f;
            if (isInteractive(screen, el)) {
                boolean hovered = hoveredIdx == idx;
                String hKey = screen.id() + "#" + idx;
                float curHov = HOVER_PROGRESS.getOrDefault(hKey, 0f);
                if (hovered || curHov > 0.002f) {
                    nextHov = Mth.lerp(0.28f, curHov, hovered ? 1f : 0f);
                    if (!hovered && nextHov < 0.002f) {
                        HOVER_PROGRESS.remove(hKey);
                        nextHov = 0f;
                    } else {
                        HOVER_PROGRESS.put(hKey, nextHov);
                    }
                }
            }

            pose.pushPose();
            // Небольшой шаг по Z (0.35 * 0.0025 ≈ 0.9 мм) даёт чёткое разделение слоёв без вылета элементов вперёд!
            pose.translate(0f, 0f, (++zStep) * 0.35f);
            renderElement2D(mc, gg, screen, idx, resW, resH, el, nextHov, mx, my, nowMs, nowNs, rootAlpha);
            pose.popPose();
        }
        gg.flush();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        // Лазерный курсор на активной стороне 3D-экрана, когда игрок смотрит на него в пределах дистанции клика
        if (isHitScreen && backSide == currentAimHit.backSide()) {
            pose.pushPose();
            pose.translate(0f, 0f, (zStep + 2) * 0.35f);
            float cx = currentAimHit.px();
            float cy = currentAimHit.py();
            boolean overInteractive = hoveredIdx >= 0;
            int dotCol = overInteractive ? 0xFF34D399 : 0xDD38BDF8;
            NanoVgEngine.nvgFillRoundedSolid(gg, cx - 3.0f, cy - 3.0f, 6.0f, 6.0f, 3.0f, 0x55000000);
            pose.translate(0f, 0f, 0.2f);
            NanoVgEngine.nvgFillRoundedSolid(gg, cx - 2.2f, cy - 2.2f, 4.4f, 4.4f, 2.2f, dotCol);
            pose.popPose();
        }

        if (rootAlpha < 0.995f) {
            ElementRenderer.setAlphaMultiplier(1.0f);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        pose.popPose();
        ElementRenderer.endWorld3D();
    }

    private static void renderElement2D(Minecraft mc, GuiGraphics gg, WorldScreenEntry screen, int idx, int resW, int resH,
                                        ScreenElement el, float hover, int mx, int my, long nowMs, long nowNs, float rootAlpha) {
        String screenId = screen.id();
        Font font = mc.font;
        int[] b = resolveBounds(font, resW, resH, el);
        float x = b[0], y = b[1], w = b[2], h = b[3];

        UiAnimEngine.AnimConfig animCfg = UiAnimEngine.AnimConfig.from(el);
        String wsScope = "ws_el:" + screenId;
        String elId = ScreenMeta.elementId(el);
        UiAnimEngine.setActiveScope(wsScope);
        UiAnimEngine.Transform uiTr = UiAnimEngine.compute(
                wsScope + ":" + (elId.isEmpty() ? ("#" + idx) : elId),
                animCfg, hover > 0.5f, false, 0L, nowMs, nowNs);

        if (uiTr.hasMatrix()) {
            UiAnimEngine.applyMatrix(gg, uiTr, x + w * 0.5f, y + h * 0.5f);
        } else if (hover > 0.01f && isInteractive(screen, el)) {
            float scaleBoost = 1.0f + 0.035f * hover;
            float cx = x + w * 0.5f;
            float cy = y + h * 0.5f;
            gg.pose().translate(cx, cy - 0.8f * hover, 0f);
            gg.pose().scale(scaleBoost, scaleBoost, 1f);
            gg.pose().translate(-cx, -cy, 0f);
        }

        float effAlpha = rootAlpha * uiTr.alpha();
        if (effAlpha <= 0.005f) return;
        boolean changedAlpha = Math.abs(effAlpha - rootAlpha) > 0.003f;
        if (changedAlpha) {
            gg.flush();
            ElementRenderer.setAlphaMultiplier(effAlpha);
            RenderSystem.setShaderColor(1f, 1f, 1f, effAlpha);
        }

        // Все элементы 3D-экрана (Button, Toggle, Slider, Input, Slot, Box, Text, Bar, Image, List, Entity, Camera/Mirror)
        // рисуются единым движком ElementRenderer с учётом прокрутки списков и контекста PiP-камер!
        int listScroll = (el instanceof ListElement list)
                ? Math.min(getListScroll(screenId, idx), ElementRenderer.listMaxScroll(font, list, resW, resH))
                : 0;
        ClientPiPCameraEngine.setRenderContext(screenId, idx);
        try {
            ElementRenderer.render(gg, font, el, resW, resH, mx, my, listScroll);
        } finally {
            ClientPiPCameraEngine.clearRenderContext();
        }
        String hoverAnim = ScreenMeta.hoverAnim(el);
        String idleAnim = ScreenMeta.idleAnim(el);
        if (!hoverAnim.isEmpty() || !idleAnim.isEmpty()) {
            UiAnimEngine.drawPostOverlay(gg, hoverAnim, idleAnim, ScreenMeta.isNanoVg(el),
                    Math.round(x), Math.round(y), Math.round(w), Math.round(h), el.layout().color(), uiTr, nowNs, false);
        }

        if (changedAlpha) {
            gg.flush();
            ElementRenderer.setAlphaMultiplier(rootAlpha);
            RenderSystem.setShaderColor(1f, 1f, 1f, rootAlpha);
        }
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
