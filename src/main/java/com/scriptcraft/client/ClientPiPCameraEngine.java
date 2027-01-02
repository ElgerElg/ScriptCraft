package com.scriptcraft.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.scriptcraft.ScriptCraft;
import com.scriptcraft.mixin.LevelRendererPiPAccessor;
import com.scriptcraft.mixin.MinecraftRenderTargetMixin;
import com.scriptcraft.screen.CameraElement;
import com.scriptcraft.screen.Layout;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import com.scriptcraft.screen.WorldScreenEntry;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Движок Render-to-Texture (Picture-in-Picture) для живых камер наблюдения, мониторов и
 * физически точных плоских зеркал на 3D-экранах в мире ({@code create world screen ... camera / mirror}, v1.5.6–1.5.7).
 *
 * Архитектура (v1.5.7):
 * - **Настоящее плоское зеркало (Off-Axis Perspective Frustum)**: виртуальная отражённая камера
 *   размещается за плоскостью зеркала ({@code C = E - 2·d·N}), смотрит строго перпендикулярно наружу
 *   вдоль нормали экрана {@code +N}, а несимметричная пирамида отсечения (frustum) точно совпадает с 4 углами
 *   зеркала, причём ближняя плоскость отсечения ({@code zNear = d + 0.03}) автоматически срезает стену позади зеркала!
 * - **Защита от лагов**: максимум 1 захват за кадр, адаптивный бюджет по времени кадра (если захват занял T мс,
 *   следующий откладывается на 2·T), ограничение дистанции прорисовки (48–80 блоков) через {@code GameRendererMixin},
 *   сохранение {@code smartCull = true} везде, где камера не внутри твёрдой стены, автоснижение FPS по дистанции
 *   и для неподвижного наблюдателя, батч-отрисовка CRT/NV-сканлайнов в 1 draw call и корректная работа в F5.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientPiPCameraEngine {
    private static final int MAX_CAPTURES_PER_FRAME = 2;
    private static final long IDLE_EVICT_NS = 10_000_000_000L; // 10 сек
    private static final int MAX_FBO_SLOTS = 24;
    private static final float MIRROR_RENDER_DIST = 56.0f;
    private static final float CAMERA_RENDER_DIST = 80.0f;
    private static final String STUDIO_PREVIEW_KEY = "__studio_preview__";

    private static final Map<String, FeedSlot> FEEDS = new HashMap<>();
    private static boolean renderingPiP = false;
    private static volatile boolean studioLivePreview = true;
    @Nullable
    private static volatile CameraElement pendingStudioCam = null;
    private static volatile long lastStudioReqNs = 0L;
    private static double mirrorF5CrouchComp = 0.0;
    private static double activeCamX = 0.0;
    private static double activeCamY = 64.0;
    private static double activeCamZ = 0.0;
    private static float activeYaw = 0f;
    private static float activePitch = 0f;
    private static float activeFov = 70f;
    private static float activeRenderDist = CAMERA_RENDER_DIST;
    @Nullable
    private static Matrix4f activeProjMatrix = null;
    @Nullable
    private static String capturingScreenId = null;

    private static PiPCameraEntity cameraAnchor = null;
    private static long lastCleanupNs = 0L;
    private static long lastErrorLogMs = 0L;
    private static long nextCaptureAllowedNs = 0L;

    @Nullable
    private static String renderScreenId = null;
    private static int renderElementIndex = -1;

    private static final class FeedSlot {
        @Nullable
        TextureTarget fbo;
        int width;
        int height;
        long lastCaptureNs;
        long lastTouchedNs;
        boolean hasFrame;
        double lastViewerX = Double.NaN, lastViewerY, lastViewerZ;

        void ensureSize(int w, int h) {
            if (fbo != null && width == w && height == h) {
                return;
            }
            destroy();
            fbo = new TextureTarget(w, h, true, Minecraft.ON_OSX);
            width = w;
            height = h;
            hasFrame = false;
        }

        void destroy() {
            if (fbo != null) {
                try {
                    fbo.destroyBuffers();
                } catch (Throwable ignored) {
                }
                fbo = null;
            }
            hasFrame = false;
        }
    }

    private static final class PiPCameraEntity extends Entity {
        PiPCameraEntity(Level level) {
            super(EntityType.ITEM_DISPLAY, level);
            this.noPhysics = true;
            this.setInvisible(true);
            this.refreshDimensions();
        }

        @Override
        protected float getEyeHeight(Pose pose, EntityDimensions dimensions) {
            return 0.0F;
        }

        @Override
        public boolean isPickable() {
            return false;
        }

        @Override
        public boolean isAttackable() {
            return false;
        }

        @Override
        protected void defineSynchedData() {
        }

        @Override
        protected void readAdditionalSaveData(CompoundTag tag) {
        }

        @Override
        protected void addAdditionalSaveData(CompoundTag tag) {
        }

        @Override
        public Packet<ClientGamePacketListener> getAddEntityPacket() {
            throw new UnsupportedOperationException("Client-only PiP camera anchor");
        }
    }

    private ClientPiPCameraEngine() {
    }

    public static boolean isRenderingPiP() {
        return renderingPiP;
    }

    public static double activeCamX() {
        return activeCamX;
    }

    public static double activeCamY() {
        return activeCamY;
    }

    public static double activeCamZ() {
        return activeCamZ;
    }

    public static float activeYaw() {
        return activeYaw;
    }

    public static float activePitch() {
        return activePitch;
    }

    public static float activeFov() {
        return activeFov;
    }

    public static float activeRenderDistance() {
        return activeRenderDist;
    }

    @Nullable
    public static Matrix4f activeProjectionMatrix() {
        return activeProjMatrix;
    }

    @Nullable
    public static String capturingScreenId() {
        return capturingScreenId;
    }

    public static void setRenderContext(@Nullable String screenId, int elementIndex) {
        renderScreenId = screenId;
        renderElementIndex = elementIndex;
    }

    public static void clearRenderContext() {
        renderScreenId = null;
        renderElementIndex = -1;
    }

    public static String feedKey(String screenId, int elementIndex) {
        return (screenId == null ? "" : screenId.toLowerCase(Locale.ROOT)) + "#" + elementIndex;
    }

    public static boolean isStudioLivePreview() {
        return studioLivePreview;
    }

    public static void setStudioLivePreview(boolean enabled) {
        studioLivePreview = enabled;
        if (!enabled) {
            pendingStudioCam = null;
        }
    }

    public static void requestStudioPreview(@Nullable CameraElement cam) {
        if (!studioLivePreview || cam == null) return;
        pendingStudioCam = cam;
        lastStudioReqNs = System.nanoTime();
    }

    public static void reset() {
        for (FeedSlot slot : FEEDS.values()) {
            slot.destroy();
        }
        FEEDS.clear();
        cameraAnchor = null;
        renderingPiP = false;
        activeProjMatrix = null;
        capturingScreenId = null;
        renderScreenId = null;
        renderElementIndex = -1;
        nextCaptureAllowedNs = 0L;
        pendingStudioCam = null;
        lastStudioReqNs = 0L;
        mirrorF5CrouchComp = 0.0;
    }

    private record PendingCapture(String key, WorldScreenEntry screen, int elIndex, CameraElement cam,
                                  FeedSlot slot, long ageNs) {
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || renderingPiP) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.gameRenderer == null || mc.levelRenderer == null) {
            return;
        }
        if (mc.isPaused() || mc.noRender) {
            return;
        }
        // Не мешаем окну загрузки ресурсов и экранам меню (кроме свободного просмотра)
        if (mc.getOverlay() != null) {
            return;
        }

        long nowNs = System.nanoTime();
        if (nowNs - lastCleanupNs > 2_000_000_000L) {
            lastCleanupNs = nowNs;
            evictUnused(nowNs);
        }

        // Живое превью элемента «Перспектива» прямо внутри редактора GUI/HUD/3D Studio!
        CameraElement stCam = pendingStudioCam;
        if (studioLivePreview && stCam != null && (mc.screen instanceof StudioScreen)
                && (nowNs - lastStudioReqNs < 350_000_000L)) {
            FeedSlot stSlot = FEEDS.computeIfAbsent(STUDIO_PREVIEW_KEY, k -> new FeedSlot());
            stSlot.lastTouchedNs = nowNs;
            int stFps = Math.max(1, Math.min(20, stCam.fps()));
            long stInterval = 1_000_000_000L / stFps;
            if (!stSlot.hasFrame || (nowNs - stSlot.lastCaptureNs) >= stInterval) {
                captureStudioPreviewFeed(mc, stCam, stSlot, event.renderTickTime, nowNs);
            }
            return;
        }

        if (ClientWorldScreens.isEmpty()) {
            return;
        }
        // Адаптивный ограничитель только при реально тяжёлых кадрах (>10 мс), не душим высокий FPS зеркал!
        if (nowNs < nextCaptureAllowedNs) {
            return;
        }

        String dim = mc.level.dimension().location().toString();
        Vec3 playerEye = getViewerCameraPosition(mc, event.renderTickTime);
        Vec3 playerLook = mc.player.getViewVector(event.renderTickTime);

        List<PendingCapture> due = null;
        for (WorldScreenEntry screen : ClientWorldScreens.activeScreens()) {
            if (!dim.equalsIgnoreCase(screen.dimension())) {
                continue;
            }
            List<ScreenElement> elems = screen.elements();
            boolean hasAnyCamera = false;
            for (int i = 0; i < elems.size(); i++) {
                if (elems.get(i) instanceof CameraElement) {
                    hasAnyCamera = true;
                    break;
                }
            }
            if (!hasAnyCamera) {
                continue;
            }
            double dx = screen.x() - playerEye.x;
            double dy = screen.y() - playerEye.y;
            double dz = screen.z() - playerEye.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > 64.0 * 64.0) {
                continue;
            }
            // Не рендерим экраны, которые полностью за спиной игрока
            double boundR = Math.hypot(screen.worldWidth(), screen.worldHeight()) * 0.75 + 1.0;
            if (dx * playerLook.x + dy * playerLook.y + dz * playerLook.z < -boundR) {
                continue;
            }

            for (int i = 0; i < elems.size(); i++) {
                ScreenElement el = elems.get(i);
                if (!(el instanceof CameraElement cam) || ScreenMeta.isHidden(cam)) {
                    continue;
                }
                double maxD = Math.min(64.0, Math.max(4.0, cam.maxDist()));
                if (distSq > maxD * maxD) {
                    continue;
                }
                String key = feedKey(screen.id(), i);
                FeedSlot slot = FEEDS.get(key);
                if (slot == null) {
                    if (FEEDS.size() >= MAX_FBO_SLOTS) {
                        evictOldest();
                    }
                    slot = new FeedSlot();
                    FEEDS.put(key, slot);
                }
                slot.lastTouchedNs = nowNs;

                // Уважаем заданный пользователем FPS (до 60 FPS вблизи/средней дистанции!) и мягко снижаем лишь на большой дальности
                int effFps = Math.max(1, Math.min(60, cam.fps()));
                if (distSq > 44.0 * 44.0) {
                    effFps = Math.min(effFps, 8);
                } else if (distSq > 28.0 * 28.0) {
                    effFps = Math.min(effFps, 15);
                }

                long intervalNs = 1_000_000_000L / Math.max(1, effFps);
                long ageNs = nowNs - slot.lastCaptureNs;
                if (!slot.hasFrame || ageNs >= intervalNs) {
                    if (due == null) due = new ArrayList<>(4);
                    // Приоритет: зеркало вблизи или кадры без первого рендера, затем самые устаревшие
                    long priorityAge = !slot.hasFrame ? Long.MAX_VALUE : (cam.isMirror() && distSq < 64.0 ? ageNs * 2L : ageNs);
                    due.add(new PendingCapture(key, screen, i, cam, slot, priorityAge));
                }
            }
        }

        if (due == null || due.isEmpty()) {
            return;
        }
        if (due.size() > 1) {
            due.sort(Comparator.comparingLong(PendingCapture::ageNs).reversed());
        }

        int count = Math.min(MAX_CAPTURES_PER_FRAME, due.size());
        long capStart = System.nanoTime();
        for (int i = 0; i < count; i++) {
            captureFeed(mc, due.get(i), event.renderTickTime, nowNs);
        }
        long elapsedNs = System.nanoTime() - capStart;
        // Даём короткую передышку только если захват реально тяжёлый (> 10 мс), чтобы не душить 30–60 FPS зеркала
        if (elapsedNs > 10_000_000L) {
            long cooldown = Math.min(30_000_000L, elapsedNs);
            nextCaptureAllowedNs = System.nanoTime() + cooldown;
        }
    }

    private static Vec3 getViewerCameraPosition(Minecraft mc, float partialTick) {
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON && mc.gameRenderer != null) {
            Vec3 mainCamPos = mc.gameRenderer.getMainCamera().getPosition();
            if (mainCamPos != null && mainCamPos.lengthSqr() > 1.0e-4) {
                return mainCamPos;
            }
        }
        return mc.player.getEyePosition(partialTick);
    }

    /**
     * Позиция глаз для расчёта отражения плоского зеркала:
     * при приседании (Shift / {@code Pose.CROUCHING}) НЕ опускает виртуальную камеру зеркала вниз,
     * чтобы сам игрок реалистично приседал в кадре, а не «приседала камера зеркала».
     */
    private static Vec3 getMirrorViewerPosition(Minecraft mc, float partialTick) {
        if (mc.player == null) return Vec3.ZERO;
        boolean crouching = mc.player.getPose() == Pose.CROUCHING;
        double standEye = mc.player.getEyeHeight(Pose.STANDING);
        double curEye = mc.player.getEyeHeight(mc.player.getPose());
        double targetComp = crouching ? Math.max(0.0, standEye - curEye) : 0.0;

        if (mc.options.getCameraType() != CameraType.FIRST_PERSON && mc.gameRenderer != null) {
            Vec3 mainCamPos = mc.gameRenderer.getMainCamera().getPosition();
            if (mainCamPos != null && mainCamPos.lengthSqr() > 1.0e-4) {
                mirrorF5CrouchComp += (targetComp - mirrorF5CrouchComp) * 0.35;
                if (Math.abs(mirrorF5CrouchComp) < 0.001) mirrorF5CrouchComp = 0.0;
                return new Vec3(mainCamPos.x, mainCamPos.y + mirrorF5CrouchComp, mainCamPos.z);
            }
        }
        mirrorF5CrouchComp = 0.0;
        if (crouching) {
            double px = Mth.lerp(partialTick, mc.player.xo, mc.player.getX());
            double py = Mth.lerp(partialTick, mc.player.yo, mc.player.getY());
            double pz = Mth.lerp(partialTick, mc.player.zo, mc.player.getZ());
            return new Vec3(px, py + standEye, pz);
        }
        return mc.player.getEyePosition(partialTick);
    }

    private static void evictUnused(long nowNs) {
        Iterator<Map.Entry<String, FeedSlot>> it = FEEDS.entrySet().iterator();
        while (it.hasNext()) {
            FeedSlot slot = it.next().getValue();
            if (nowNs - slot.lastTouchedNs > IDLE_EVICT_NS) {
                slot.destroy();
                it.remove();
            }
        }
    }

    private static void evictOldest() {
        String oldestKey = null;
        long oldestNs = Long.MAX_VALUE;
        for (Map.Entry<String, FeedSlot> e : FEEDS.entrySet()) {
            if (e.getValue().lastTouchedNs < oldestNs) {
                oldestNs = e.getValue().lastTouchedNs;
                oldestKey = e.getKey();
            }
        }
        if (oldestKey != null) {
            FeedSlot removed = FEEDS.remove(oldestKey);
            if (removed != null) removed.destroy();
        }
    }

    private static void captureFeed(Minecraft mc, PendingCapture cap, float partialTick, long nowNs) {
        CameraElement cam = cap.cam();
        WorldScreenEntry screen = cap.screen();
        FeedSlot slot = cap.slot();

        int fboW = cam.resW();
        int fboH = cam.resH();
        double cx, cy, cz;
        float yaw, pitch;
        Matrix4f projMatrix;
        float renderDistLimit;
        boolean forceDisableSmartCull = false;

        if (cam.isMirror()) {
            // === ФИЗИЧЕСКИ ТОЧНОЕ ПЛОСКОЕ ЗЕРКАЛО (Виртуальный отражённый глаз + Off-Axis Frustum) ===
            Vec3 viewerEye = getMirrorViewerPosition(mc, partialTick);
            float[] ang = ClientWorldScreens.effectiveAngles(screen, viewerEye, nowNs);
            float effYaw = ang[0];
            float effPitch = ang[1];

            Vector3f camRel = new Vector3f(
                    (float) (viewerEye.x - screen.x()),
                    (float) (viewerEye.y - screen.y()),
                    (float) (viewerEye.z - screen.z()));
            camRel.rotateY(effYaw * Mth.DEG_TO_RAD);
            camRel.rotateX(-effPitch * Mth.DEG_TO_RAD);
            boolean viewerOnBack = camRel.z < 0.0f;
            if (viewerOnBack && !screen.effectiveDoubleSided()) {
                return;
            }

            // Точные углы видимой стороны экрана (совпадают с ClientWorldScreens.renderSingleScreen и Camera.setRotation!)
            float frontYaw = effYaw + (viewerOnBack ? 180.0f : 0.0f);
            float frontPitch = viewerOnBack ? -effPitch : effPitch;
            float fyRad = frontYaw * Mth.DEG_TO_RAD;
            float fpRad = frontPitch * Mth.DEG_TO_RAD;

            // Ортонормированный базис плоскости зеркала: R = RotY(-frontYaw) * RotX(frontPitch)
            Vector3f rightV = new Vector3f(1f, 0f, 0f).rotateX(fpRad).rotateY(-fyRad);
            Vector3f upV = new Vector3f(0f, 1f, 0f).rotateX(fpRad).rotateY(-fyRad);
            Vector3f normV = new Vector3f(0f, 0f, 1f).rotateX(fpRad).rotateY(-fyRad);

            Vec3 screenRight = new Vec3(rightV.x, rightV.y, rightV.z).normalize();
            Vec3 screenUp = new Vec3(upV.x, upV.y, upV.z).normalize();
            Vec3 normal = new Vec3(normV.x, normV.y, normV.z).normalize();

            // Реальные мировые границы и центр элемента зеркала на полотне 3D-экрана
            int resW = Math.max(32, screen.resWidth());
            int resH = Math.max(32, screen.resHeight());
            int[] bounds = ElementRenderer.elementBounds(mc.font, cam, resW, resH);
            float uCenter = (bounds[0] + bounds[2] * 0.5f) / (float) resW - 0.5f;
            float vCenter = 0.5f - (bounds[1] + bounds[3] * 0.5f) / (float) resH;
            float hw = Math.max(0.05f, (bounds[2] / (float) resW) * screen.worldWidth() * 0.5f);
            float hh = Math.max(0.05f, (bounds[3] / (float) resH) * screen.worldHeight() * 0.5f);

            Vec3 mirrorCenter = new Vec3(screen.x(), screen.y(), screen.z())
                    .add(screenRight.scale(uCenter * screen.worldWidth()))
                    .add(screenUp.scale(vCenter * screen.worldHeight()));

            String mSrc = cam.camSource();
            boolean explicitWorldPos = CameraElement.MIRROR_POS_SRC.equals(mSrc)
                    || mSrc.startsWith(CameraElement.MIRROR_ENT_PREFIX);
            boolean localOffsetMode = CameraElement.MIRROR_OFFSET_SRC.equals(mSrc);
            boolean customAim = cam.hasAngles() || cam.hasLook() || !cam.lookTarget().isEmpty();

            if (explicitWorldPos) {
                // Явная точка камеры зеркала (mirror at X Y Z | mirror camera at {loc} | mirror from npc/player/self)
                cx = cam.camX();
                cy = cam.camY();
                cz = cam.camZ();
                yaw = cam.hasAngles() ? cam.yaw() : frontYaw;
                pitch = cam.hasAngles() ? cam.pitch() : frontPitch;
                if (mSrc.startsWith(CameraElement.MIRROR_ENT_PREFIX)) {
                    Entity srcEnt = findEntitySpec(mc, mSrc.substring(CameraElement.MIRROR_ENT_PREFIX.length()));
                    if (srcEnt != null) {
                        Vec3 ep = srcEnt.getEyePosition(partialTick);
                        Vec3 look = srcEnt.getViewVector(partialTick);
                        cx = ep.x + look.x * 0.35;
                        cy = ep.y + look.y * 0.35;
                        cz = ep.z + look.z * 0.35;
                        if (!cam.hasAngles()) {
                            yaw = srcEnt.getViewYRot(partialTick);
                            pitch = srcEnt.getViewXRot(partialTick);
                        }
                    }
                }
                if (!cam.lookTarget().isEmpty()) {
                    Entity targetEnt = findEntitySpec(mc, cam.lookTarget());
                    if (targetEnt != null) {
                        double tx = Mth.lerp(partialTick, targetEnt.xo, targetEnt.getX());
                        double ty = Mth.lerp(partialTick, targetEnt.yo, targetEnt.getY()) + targetEnt.getBbHeight() * 0.72;
                        double tz = Mth.lerp(partialTick, targetEnt.zo, targetEnt.getZ());
                        double dx = tx - cx, dy = ty - cy, dz = tz - cz;
                        double horiz = Math.sqrt(dx * dx + dz * dz);
                        if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                            yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                            pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                        }
                    }
                } else if (cam.hasLook()) {
                    double dx = cam.lookX() - cx, dy = cam.lookY() - cy, dz = cam.lookZ() - cz;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                        yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                        pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                    }
                }
                float aspect = (float) fboW / (float) Math.max(1, fboH);
                float fovRad = Mth.clamp(cam.fov(), 25.0f, 120.0f) * Mth.DEG_TO_RAD;
                renderDistLimit = MIRROR_RENDER_DIST;
                projMatrix = new Matrix4f().setPerspective(fovRad, aspect, 0.05f, renderDistLimit * 1.8f);
                BlockPos eyePos = BlockPos.containing(cx, cy, cz);
                if (mc.level.isLoaded(eyePos) && mc.level.getBlockState(eyePos).isSolidRender(mc.level, eyePos)) {
                    forceDisableSmartCull = true;
                }
            } else {
                // Смещение точки/плоскости зеркала в локальных осях экрана (dx=вправо, dy=вверх, dz=вперёд из зеркала)
                Vec3 worldOffset = localOffsetMode
                        ? screenRight.scale(cam.camX()).add(screenUp.scale(cam.camY())).add(normal.scale(cam.camZ()))
                        : Vec3.ZERO;
                Vec3 activeCenter = mirrorCenter.add(worldOffset);
                double d = viewerEye.subtract(activeCenter).dot(normal);

                if (customAim || (localOffsetMode && d <= 0.08)) {
                    // Фиксированная зеркальная камера от смещённой точки (когда заданы yaw/pitch/looking или наблюдатель за смещённой плоскостью)
                    Vec3 camOrigin = localOffsetMode ? activeCenter : mirrorCenter.add(normal.scale(0.05));
                    cx = camOrigin.x;
                    cy = camOrigin.y;
                    cz = camOrigin.z;
                    yaw = cam.hasAngles() ? cam.yaw() : frontYaw;
                    pitch = cam.hasAngles() ? cam.pitch() : frontPitch;
                    if (!cam.lookTarget().isEmpty()) {
                        Entity targetEnt = findEntitySpec(mc, cam.lookTarget());
                        if (targetEnt != null) {
                            double tx = Mth.lerp(partialTick, targetEnt.xo, targetEnt.getX());
                            double ty = Mth.lerp(partialTick, targetEnt.yo, targetEnt.getY()) + targetEnt.getBbHeight() * 0.72;
                            double tz = Mth.lerp(partialTick, targetEnt.zo, targetEnt.getZ());
                            double dx = tx - cx, dy = ty - cy, dz = tz - cz;
                            double horiz = Math.sqrt(dx * dx + dz * dz);
                            if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                                yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                                pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                            }
                        }
                    } else if (cam.hasLook()) {
                        double dx = cam.lookX() - cx, dy = cam.lookY() - cy, dz = cam.lookZ() - cz;
                        double horiz = Math.sqrt(dx * dx + dz * dz);
                        if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                            yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                            pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                        }
                    }
                    float aspect = (float) fboW / (float) Math.max(1, fboH);
                    float fovRad = Mth.clamp(cam.fov(), 25.0f, 120.0f) * Mth.DEG_TO_RAD;
                    renderDistLimit = MIRROR_RENDER_DIST;
                    projMatrix = new Matrix4f().setPerspective(fovRad, aspect, 0.05f, renderDistLimit * 1.8f);
                    BlockPos eyePos = BlockPos.containing(cx, cy, cz);
                    if (mc.level.isLoaded(eyePos) && mc.level.getBlockState(eyePos).isSolidRender(mc.level, eyePos)) {
                        forceDisableSmartCull = true;
                    }
                } else {
                    // Расстояние от глаз наблюдателя до плоскости зеркала (только со стороны отражения)
                    if (d <= 0.04) {
                        return;
                    }
                    // Предотвращаем экстремальный рыбий глаз, если игрок уткнулся лицом в стекло (< 12 см),
                    // сохраняя точное расстояние effD от виртуального глаза до плоскости зеркала
                    double effD = Math.max(0.12, d);

                    // Виртуальный глаз строго за зеркалом: при d >= 0.12 это ровно C = E - 2 * d * N
                    Vec3 virtualEye = viewerEye.subtract(normal.scale(d + effD));
                    cx = virtualEye.x;
                    cy = virtualEye.y;
                    cz = virtualEye.z;

                    // Камера смотрит строго перпендикулярно ИЗ зеркала (+N), базис камеры в OpenGL:
                    // viewX = -screenRight, viewY = screenUp, viewForward = +N -> exact yaw = frontYaw, pitch = frontPitch!
                    yaw = frontYaw;
                    pitch = frontPitch;

                    // Несимметричная (off-axis) пирамида отсечения точно по 4 углам зеркала на ближней плоскости zNear = effD + 0.025!
                    // Все блоки стены ПОЗАДИ зеркала (z < effD) гарантированно отсекаются ближней плоскостью OpenGL!
                    Vec3 toMirror = activeCenter.subtract(virtualEye);
                    float offX = (float) (-toMirror.dot(screenRight));
                    float offY = (float) (toMirror.dot(screenUp));
                    float near = (float) (effD + 0.025);
                    float far = Math.max(near + 24.0f, MIRROR_RENDER_DIST * 1.5f);
                    float k = near / (float) effD;

                    float left = (offX - hw) * k;
                    float right = (offX + hw) * k;
                    float bottom = (offY - hh) * k;
                    float top = (offY + hh) * k;
                    projMatrix = new Matrix4f().setFrustum(left, right, bottom, top, near, far);
                    renderDistLimit = MIRROR_RENDER_DIST;

                    // Для сторонних рендереров (Embeddium/Sodium) отключаем smartCull у зеркала,
                    // чтобы стена позади виртуального глаза не отсекала комнату перед зеркалом;
                    // на ванильном Forge LevelRendererPiPMixin вообще обходит setupRender без пересборки графа чанков!
                    forceDisableSmartCull = true;
                }
            }
            slot.lastViewerX = viewerEye.x;
            slot.lastViewerY = viewerEye.y;
            slot.lastViewerZ = viewerEye.z;
        } else {
            // === РЕЖИМ КАМЕРЫ НАБЛЮДЕНИЯ (CCTV / Монитор) ===
            cx = cam.camX();
            cy = cam.camY();
            cz = cam.camZ();
            yaw = cam.yaw();
            pitch = cam.pitch();

            if (!cam.camSource().isEmpty()) {
                Entity srcEnt = findEntitySpec(mc, cam.camSource());
                if (srcEnt != null) {
                    Vec3 ep = srcEnt.getEyePosition(partialTick);
                    Vec3 look = srcEnt.getViewVector(partialTick);
                    cx = ep.x + look.x * 0.35;
                    cy = ep.y + look.y * 0.35;
                    cz = ep.z + look.z * 0.35;
                    if (!cam.hasAngles()) {
                        yaw = srcEnt.getViewYRot(partialTick);
                        pitch = srcEnt.getViewXRot(partialTick);
                    }
                }
            }

            if (!cam.lookTarget().isEmpty()) {
                Entity targetEnt = findEntitySpec(mc, cam.lookTarget());
                if (targetEnt != null) {
                    double tx = Mth.lerp(partialTick, targetEnt.xo, targetEnt.getX());
                    double ty = Mth.lerp(partialTick, targetEnt.yo, targetEnt.getY()) + targetEnt.getBbHeight() * 0.72;
                    double tz = Mth.lerp(partialTick, targetEnt.zo, targetEnt.getZ());
                    double dx = tx - cx;
                    double dy = ty - cy;
                    double dz = tz - cz;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                        yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                        pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                    }
                }
            } else if (cam.hasLook()) {
                double dx = cam.lookX() - cx;
                double dy = cam.lookY() - cy;
                double dz = cam.lookZ() - cz;
                double horiz = Math.sqrt(dx * dx + dz * dz);
                if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                    yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                    pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                }
            }

            float aspect = (float) fboW / (float) Math.max(1, fboH);
            float fovRad = Mth.clamp(cam.fov(), 25.0f, 120.0f) * Mth.DEG_TO_RAD;
            renderDistLimit = CAMERA_RENDER_DIST;
            projMatrix = new Matrix4f().setPerspective(fovRad, aspect, 0.05f, renderDistLimit * 1.8f);

            BlockPos eyePos = BlockPos.containing(cx, cy, cz);
            if (mc.level.isLoaded(eyePos) && mc.level.getBlockState(eyePos).isSolidRender(mc.level, eyePos)) {
                forceDisableSmartCull = true;
            }
        }

        if (cameraAnchor == null || cameraAnchor.level() != mc.level) {
            cameraAnchor = new PiPCameraEntity(mc.level);
        }
        cameraAnchor.xo = cx;
        cameraAnchor.yo = cy;
        cameraAnchor.zo = cz;
        cameraAnchor.setPosRaw(cx, cy, cz);
        cameraAnchor.setYRot(yaw);
        cameraAnchor.yRotO = yaw;
        cameraAnchor.setXRot(pitch);
        cameraAnchor.xRotO = pitch;

        slot.ensureSize(fboW, fboH);
        TextureTarget fbo = slot.fbo;
        if (fbo == null) {
            return;
        }

        RenderTarget prevTarget = mc.getMainRenderTarget();
        Entity prevCamera = mc.getCameraEntity();
        CameraType prevCameraType = mc.options.getCameraType();
        boolean prevSmartCull = mc.smartCull;
        HitResult prevHit = mc.hitResult;
        int prevWinW = mc.getWindow().getWidth();
        int prevWinH = mc.getWindow().getHeight();
        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting prevSort = RenderSystem.getVertexSorting();

        LevelRendererPiPAccessor lrAcc = (mc.levelRenderer instanceof LevelRendererPiPAccessor acc) ? acc : null;
        PostChain prevTransChain = lrAcc != null ? lrAcc.scriptcraft$getTransparencyChain() : null;
        PostChain prevEntEffect = lrAcc != null ? lrAcc.scriptcraft$getEntityEffect() : null;

        renderingPiP = true;
        activeCamX = cx;
        activeCamY = cy;
        activeCamZ = cz;
        activeYaw = yaw;
        activePitch = pitch;
        activeFov = cam.fov();
        activeRenderDist = renderDistLimit;
        activeProjMatrix = projMatrix;
        capturingScreenId = cam.isMirror() ? screen.id() : null;

        try {
            if (lrAcc != null) {
                lrAcc.scriptcraft$setTransparencyChain(null);
                lrAcc.scriptcraft$setEntityEffect(null);
            }
            if (prevCameraType != CameraType.FIRST_PERSON) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            ((MinecraftRenderTargetMixin) (Object) mc).scriptcraft$setMainRenderTarget(fbo);
            mc.getWindow().setWidth(fbo.width);
            mc.getWindow().setHeight(fbo.height);
            mc.setCameraEntity(cameraAnchor);
            mc.smartCull = !forceDisableSmartCull;
            mc.hitResult = null;
            mc.gameRenderer.setRenderHand(false);

            fbo.setClearColor(0.04f, 0.06f, 0.10f, 1.0f);
            fbo.clear(Minecraft.ON_OSX);
            fbo.bindWrite(true);

            mc.gameRenderer.renderLevel(partialTick, System.nanoTime(), new PoseStack());

            slot.hasFrame = true;
            slot.lastCaptureNs = nowNs;
        } catch (Throwable t) {
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastErrorLogMs > 5000L) {
                lastErrorLogMs = nowMs;
                ScriptCraft.LOGGER.warn("[ScriptCraft] PiP camera capture error ({}): {}", cap.key(), t.getMessage());
            }
        } finally {
            if (mc.levelRenderer instanceof PiPLevelRendererBridge bridge) {
                bridge.scriptcraft$restorePiPChunks();
            }
            renderingPiP = false;
            activeProjMatrix = null;
            capturingScreenId = null;
            mc.gameRenderer.setRenderHand(true);
            mc.hitResult = prevHit;
            mc.smartCull = prevSmartCull;
            mc.setCameraEntity(prevCamera);
            if (mc.options.getCameraType() != prevCameraType) {
                mc.options.setCameraType(prevCameraType);
            }
            mc.getWindow().setWidth(prevWinW);
            mc.getWindow().setHeight(prevWinH);
            ((MinecraftRenderTargetMixin) (Object) mc).scriptcraft$setMainRenderTarget(prevTarget);
            if (lrAcc != null) {
                lrAcc.scriptcraft$setTransparencyChain(prevTransChain);
                lrAcc.scriptcraft$setEntityEffect(prevEntEffect);
            }
            prevTarget.bindWrite(true);
            RenderSystem.setProjectionMatrix(prevProj, prevSort);
            RenderSystem.getModelViewStack().setIdentity();
            RenderSystem.applyModelViewMatrix();
        }
    }

    @Nullable
    private static Entity findEntitySpec(Minecraft mc, String spec) {
        if (mc.level == null || spec == null || spec.isBlank()) return null;
        String s = spec.strip();
        String low = s.toLowerCase(Locale.ROOT);
        if (low.equals("self") || low.equals("player") || low.equals("@s")) {
            return mc.player;
        }
        if (low.startsWith("player:")) {
            String name = s.substring("player:".length()).strip();
            if (name.isEmpty() || name.equalsIgnoreCase("self")) return mc.player;
            for (AbstractClientPlayer p : mc.level.players()) {
                if (p.getName().getString().equalsIgnoreCase(name)) return p;
            }
            return null;
        }
        if (low.startsWith("npc:") || low.startsWith("entity:")) {
            String name = s.substring(s.indexOf(':') + 1).strip();
            if (name.isEmpty()) return null;
            Entity best = null;
            double bestDistSq = Double.MAX_VALUE;
            Vec3 origin = mc.player != null ? mc.player.position() : Vec3.ZERO;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e == cameraAnchor) continue;
                boolean match = false;
                if (e.hasCustomName() && e.getCustomName() != null) {
                    String cn = net.minecraft.ChatFormatting.stripFormatting(e.getCustomName().getString());
                    if (cn != null && (cn.equalsIgnoreCase(name) || cn.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT)))) {
                        match = true;
                    }
                }
                if (!match && e.getName().getString().equalsIgnoreCase(name)) {
                    match = true;
                }
                if (!match) {
                    var key = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
                    if (key != null && (key.toString().equalsIgnoreCase(name) || key.getPath().equalsIgnoreCase(name))) {
                        match = true;
                    }
                }
                if (match) {
                    double d2 = e.position().distanceToSqr(origin);
                    if (d2 < bestDistSq) {
                        bestDistSq = d2;
                        best = e;
                    }
                }
            }
            return best;
        }
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p.getName().getString().equalsIgnoreCase(s)) return p;
        }
        return null;
    }

    /**
     * Рисует захваченную FBO-текстуру камеры или зеркала внутри {@link ElementRenderer}.
     * Работает на 3D-экранах в мире (живой рендер) и аккуратно показывает превью-заглушку в 2D/Студии.
     */
    public static void renderCameraElement(GuiGraphics g, Font font, CameraElement cam,
                                           int screenW, int screenH, float alphaMul) {
        Layout l = cam.layout();
        int[] box = ElementRenderer.elementBounds(font, cam, screenW, screenH);
        int x = box[0], y = box[1], w = box[2], h = box[3];

        // Внутри вложенного PiP-рендера рисуем тонированное стекло без рекурсии!
        if (renderingPiP) {
            g.fill(x, y, x + w, y + h, cam.isMirror() ? 0xFF152238 : 0xFF0A0F1A);
            drawBorder(g, x, y, w, h, 0x8838BDF8);
            return;
        }

        FeedSlot slot = (renderScreenId != null && renderElementIndex >= 0)
                ? FEEDS.get(feedKey(renderScreenId, renderElementIndex))
                : null;
        boolean isStudioEditorView = (renderScreenId == null);
        if (isStudioEditorView && studioLivePreview) {
            requestStudioPreview(cam);
            slot = FEEDS.get(STUDIO_PREVIEW_KEY);
        }

        if (slot != null && slot.hasFrame && slot.fbo != null) {
            g.flush();
            int texId = slot.fbo.getColorTextureId();

            float tintR = 1.0f, tintG = 1.0f, tintB = 1.0f;
            switch (cam.filter()) {
                case "crt" -> { tintR = 0.88f; tintG = 0.99f; tintB = 0.94f; }
                case "nightvision" -> { tintR = 0.44f; tintG = 1.00f; tintB = 0.50f; }
                case "thermal" -> { tintR = 1.00f; tintG = 0.68f; tintB = 0.28f; }
                case "gray" -> { tintR = 0.80f; tintG = 0.84f; tintB = 0.88f; }
                default -> {}
            }
            float a = Mth.clamp(alphaMul, 0.0f, 1.0f);

            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, texId);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();

            // Для плоского зеркала отражаем UV по горизонтали (u: 1 -> 0), чтобы правая/левая сторона совпадали 1-в-1!
            float u0 = cam.isMirror() ? 1.0f : 0.0f;
            float u1 = cam.isMirror() ? 0.0f : 1.0f;
            float vTop = 1.0f;
            float vBot = 0.0f;

            Matrix4f mat = g.pose().last().pose();
            BufferBuilder bb = Tesselator.getInstance().getBuilder();
            bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            bb.vertex(mat, x, y + h, 0f).uv(u0, vBot).color(tintR, tintG, tintB, a).endVertex();
            bb.vertex(mat, x + w, y + h, 0f).uv(u1, vBot).color(tintR, tintG, tintB, a).endVertex();
            bb.vertex(mat, x + w, y, 0f).uv(u1, vTop).color(tintR, tintG, tintB, a).endVertex();
            bb.vertex(mat, x, y, 0f).uv(u0, vTop).color(tintR, tintG, tintB, a).endVertex();
            com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(bb.end());

            // Пост-эффекты видеофильтров (батч-отрисовка сканлайнов в 1 draw call!)
            if (!cam.filter().isEmpty() || !cam.label().isEmpty() || isStudioEditorView) {
                g.pose().pushPose();
                g.pose().translate(0f, 0f, 0.08f);
                drawFilterOverlay(g, x, y, w, h, cam.filter());
                if (!cam.label().isEmpty()) {
                    drawCameraBadge(g, font, x, y, w, cam.label(), cam.isMirror());
                } else if (isStudioEditorView) {
                    drawCameraBadge(g, font, x, y, w, cam.isMirror() ? "MIRROR" : "LIVE", cam.isMirror());
                }
                if (isStudioEditorView && w >= 42 && h >= 22) {
                    drawBorder(g, x, y, w, h, cam.isMirror() ? 0xAA60A5FA : 0xAA38BDF8);
                    String specTag = cam.resW() + "x" + cam.resH() + " · " + cam.fps() + "fps";
                    int sw = font.width(specTag);
                    if (sw < w - 8) {
                        g.fill(x + w - sw - 6, y + h - 12, x + w - 2, y + h - 2, 0xAA080D16);
                        g.drawString(font, specTag, x + w - sw - 4, y + h - 11, 0xFFCBD5E1, false);
                    }
                }
                g.pose().popPose();
            }
        } else {
            // Заглушка до первого кадра или при выключенном живом превью в редакторе Студии
            int bg = cam.isMirror() ? 0xDD132238 : 0xEE0B101C;
            g.fill(x, y, x + w, y + h, bg);
            drawBorder(g, x, y, w, h, cam.isMirror() ? 0xAA60A5FA : 0xAA38BDF8);
            String title = cam.isMirror() ? "◈ MIRROR" : "● PERSPECTIVE";
            int tw = font.width(title);
            g.drawString(font, title, x + Math.max(4, (w - tw) / 2), y + Math.max(4, h / 2 - 9),
                    cam.isMirror() ? 0xFF93C5FD : 0xFF34D399, true);
            String sub = !cam.label().isEmpty() ? cam.label()
                    : (cam.resW() + "x" + cam.resH() + " · " + cam.fps() + "fps");
            int sw = font.width(sub);
            if (sw < w - 8 && h >= 28) {
                g.drawString(font, sub, x + (w - sw) / 2, y + h / 2 + 3, 0xFF94A3B8, false);
            }
        }
    }

    /** Безопасный живой захват 3D-превью элемента «Перспектива» для холста редактора Studio (в RenderTickEvent.START). */
    private static void captureStudioPreviewFeed(Minecraft mc, CameraElement cam, FeedSlot slot, float partialTick, long nowNs) {
        if (mc.level == null || mc.player == null) return;
        int fboW = Math.max(96, Math.min(384, cam.resW()));
        int fboH = Math.max(64, Math.min(256, cam.resH()));

        double cx = cam.camX();
        double cy = cam.camY();
        double cz = cam.camZ();
        float yaw = cam.yaw();
        float pitch = cam.pitch();
        boolean forceDisableSmartCull = false;

        if (cam.isMirror()) {
            String mSrc = cam.camSource();
            if (CameraElement.MIRROR_POS_SRC.equals(mSrc)) {
                if (!cam.hasAngles()) {
                    yaw = mc.player.getYRot() + 180.0f;
                    pitch = 0f;
                }
            } else if (mSrc.startsWith(CameraElement.MIRROR_ENT_PREFIX)) {
                Entity srcEnt = findEntitySpec(mc, mSrc.substring(CameraElement.MIRROR_ENT_PREFIX.length()));
                if (srcEnt != null) {
                    Vec3 ep = srcEnt.getEyePosition(partialTick);
                    Vec3 lk = srcEnt.getViewVector(partialTick);
                    cx = ep.x + lk.x * 0.35;
                    cy = ep.y + lk.y * 0.35;
                    cz = ep.z + lk.z * 0.35;
                    if (!cam.hasAngles()) {
                        yaw = srcEnt.getViewYRot(partialTick);
                        pitch = srcEnt.getViewXRot(partialTick);
                    }
                }
            } else {
                // Превью плоского зеркала прямо перед игроком: ставим виртуальную камеру перед игроком и смотрим на него!
                Vec3 eye = mc.player.getEyePosition(partialTick);
                Vec3 look = mc.player.getViewVector(partialTick);
                double horiz = Math.hypot(look.x, look.z);
                double fx = horiz > 1.0e-4 ? look.x / horiz : 0.0;
                double fz = horiz > 1.0e-4 ? look.z / horiz : 1.0;
                double rx = -fz, rz = fx;
                double ox = CameraElement.MIRROR_OFFSET_SRC.equals(mSrc) ? cam.camX() : 0.0;
                double oy = CameraElement.MIRROR_OFFSET_SRC.equals(mSrc) ? cam.camY() : 0.0;
                double oz = CameraElement.MIRROR_OFFSET_SRC.equals(mSrc) ? cam.camZ() : 0.0;
                cx = eye.x + fx * (2.3 + oz) + rx * ox;
                cy = eye.y + oy;
                cz = eye.z + fz * (2.3 + oz) + rz * ox;
                yaw = cam.hasAngles() ? cam.yaw() : (mc.player.getYRot() + 180.0f);
                pitch = cam.hasAngles() ? cam.pitch() : 4.0f;
            }
            forceDisableSmartCull = true;
        } else if (!cam.camSource().isEmpty()) {
            Entity srcEnt = findEntitySpec(mc, cam.camSource());
            if (srcEnt != null) {
                Vec3 ep = srcEnt.getEyePosition(partialTick);
                Vec3 lk = srcEnt.getViewVector(partialTick);
                cx = ep.x + lk.x * 0.35;
                cy = ep.y + lk.y * 0.35;
                cz = ep.z + lk.z * 0.35;
                if (!cam.hasAngles()) {
                    yaw = srcEnt.getViewYRot(partialTick);
                    pitch = srcEnt.getViewXRot(partialTick);
                }
            }
        }

        if (!cam.lookTarget().isEmpty()) {
            Entity targetEnt = findEntitySpec(mc, cam.lookTarget());
            if (targetEnt != null) {
                double tx = Mth.lerp(partialTick, targetEnt.xo, targetEnt.getX());
                double ty = Mth.lerp(partialTick, targetEnt.yo, targetEnt.getY()) + targetEnt.getBbHeight() * 0.72;
                double tz = Mth.lerp(partialTick, targetEnt.zo, targetEnt.getZ());
                double dx = tx - cx, dy = ty - cy, dz = tz - cz;
                double horiz = Math.sqrt(dx * dx + dz * dz);
                if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                    yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                    pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
                }
            }
        } else if (cam.hasLook()) {
            double dx = cam.lookX() - cx, dy = cam.lookY() - cy, dz = cam.lookZ() - cz;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            if (horiz > 1.0e-5 || Math.abs(dy) > 1.0e-5) {
                yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
                pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
            }
        }

        float aspect = (float) fboW / (float) Math.max(1, fboH);
        float fovRad = Mth.clamp(cam.fov(), 25.0f, 120.0f) * Mth.DEG_TO_RAD;
        float distLimit = 44.0f;
        Matrix4f projMatrix = new Matrix4f().setPerspective(fovRad, aspect, 0.05f, distLimit * 1.8f);

        if (cameraAnchor == null || cameraAnchor.level() != mc.level) {
            cameraAnchor = new PiPCameraEntity(mc.level);
        }
        cameraAnchor.xo = cx;
        cameraAnchor.yo = cy;
        cameraAnchor.zo = cz;
        cameraAnchor.setPosRaw(cx, cy, cz);
        cameraAnchor.setYRot(yaw);
        cameraAnchor.yRotO = yaw;
        cameraAnchor.setXRot(pitch);
        cameraAnchor.xRotO = pitch;

        slot.ensureSize(fboW, fboH);
        TextureTarget fbo = slot.fbo;
        if (fbo == null) return;

        RenderTarget prevTarget = mc.getMainRenderTarget();
        Entity prevCamera = mc.getCameraEntity();
        CameraType prevCameraType = mc.options.getCameraType();
        boolean prevSmartCull = mc.smartCull;
        HitResult prevHit = mc.hitResult;
        int prevWinW = mc.getWindow().getWidth();
        int prevWinH = mc.getWindow().getHeight();
        Matrix4f prevProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting prevSort = RenderSystem.getVertexSorting();

        LevelRendererPiPAccessor lrAcc = (mc.levelRenderer instanceof LevelRendererPiPAccessor acc) ? acc : null;
        PostChain prevTransChain = lrAcc != null ? lrAcc.scriptcraft$getTransparencyChain() : null;
        PostChain prevEntEffect = lrAcc != null ? lrAcc.scriptcraft$getEntityEffect() : null;

        renderingPiP = true;
        activeCamX = cx;
        activeCamY = cy;
        activeCamZ = cz;
        activeYaw = yaw;
        activePitch = pitch;
        activeFov = cam.fov();
        activeRenderDist = distLimit;
        activeProjMatrix = projMatrix;
        capturingScreenId = null;

        try {
            if (lrAcc != null) {
                lrAcc.scriptcraft$setTransparencyChain(null);
                lrAcc.scriptcraft$setEntityEffect(null);
            }
            if (prevCameraType != CameraType.FIRST_PERSON) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            ((MinecraftRenderTargetMixin) (Object) mc).scriptcraft$setMainRenderTarget(fbo);
            mc.getWindow().setWidth(fbo.width);
            mc.getWindow().setHeight(fbo.height);
            mc.setCameraEntity(cameraAnchor);
            mc.smartCull = !forceDisableSmartCull;
            mc.hitResult = null;
            mc.gameRenderer.setRenderHand(false);

            fbo.setClearColor(0.04f, 0.06f, 0.10f, 1.0f);
            fbo.clear(Minecraft.ON_OSX);
            fbo.bindWrite(true);

            mc.gameRenderer.renderLevel(partialTick, System.nanoTime(), new PoseStack());

            slot.hasFrame = true;
            slot.lastCaptureNs = nowNs;
        } catch (Throwable ignored) {
        } finally {
            if (mc.levelRenderer instanceof PiPLevelRendererBridge bridge) {
                bridge.scriptcraft$restorePiPChunks();
            }
            renderingPiP = false;
            activeProjMatrix = null;
            capturingScreenId = null;
            mc.gameRenderer.setRenderHand(true);
            mc.hitResult = prevHit;
            mc.smartCull = prevSmartCull;
            mc.setCameraEntity(prevCamera);
            if (mc.options.getCameraType() != prevCameraType) {
                mc.options.setCameraType(prevCameraType);
            }
            mc.getWindow().setWidth(prevWinW);
            mc.getWindow().setHeight(prevWinH);
            ((MinecraftRenderTargetMixin) (Object) mc).scriptcraft$setMainRenderTarget(prevTarget);
            if (lrAcc != null) {
                lrAcc.scriptcraft$setTransparencyChain(prevTransChain);
                lrAcc.scriptcraft$setEntityEffect(prevEntEffect);
            }
            prevTarget.bindWrite(true);
            RenderSystem.setProjectionMatrix(prevProj, prevSort);
            RenderSystem.getModelViewStack().setIdentity();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void drawScanlinesBatched(GuiGraphics g, int x, int y, int w, int h, int step, int argb) {
        if (w <= 0 || h <= 0 || step <= 0) return;
        float a = ((argb >>> 24) & 0xFF) / 255f;
        float r = ((argb >>> 16) & 0xFF) / 255f;
        float gr = ((argb >>> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        Matrix4f mat = g.pose().last().pose();
        BufferBuilder bb = Tesselator.getInstance().getBuilder();
        bb.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int sy = y; sy < y + h; sy += step) {
            int sy2 = Math.min(y + h, sy + 1);
            bb.vertex(mat, x, sy2, 0f).color(r, gr, b, a).endVertex();
            bb.vertex(mat, x + w, sy2, 0f).color(r, gr, b, a).endVertex();
            bb.vertex(mat, x + w, sy, 0f).color(r, gr, b, a).endVertex();
            bb.vertex(mat, x, sy, 0f).color(r, gr, b, a).endVertex();
        }
        com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(bb.end());
    }

    private static void drawFilterOverlay(GuiGraphics g, int x, int y, int w, int h, String filter) {
        if (filter == null || filter.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        switch (filter) {
            case "crt" -> {
                drawScanlinesBatched(g, x, y, w, h, 3, 0x2A001410);
                int barY = y + (int) ((now / 18L) % Math.max(1, h));
                g.fill(x, barY, x + w, Math.min(y + h, barY + 5), 0x1680F5FF);
                drawCorners(g, x, y, w, h, 8, 0x8838BDF8);
            }
            case "nightvision" -> {
                drawScanlinesBatched(g, x, y, w, h, 3, 0x22003308);
                g.fill(x, y, x + w, y + h, 0x1816A34A);
                drawCorners(g, x, y, w, h, 10, 0xCC4ADE80);
            }
            case "thermal" -> {
                g.fill(x, y, x + w, y + h, 0x1C9A3412);
                int cx = x + w / 2;
                int cy = y + h / 2;
                g.fill(cx - 7, cy, cx - 2, cy + 1, 0xAAFED7AA);
                g.fill(cx + 3, cy, cx + 8, cy + 1, 0xAAFED7AA);
                g.fill(cx, cy - 7, cx + 1, cy - 2, 0xAAFED7AA);
                g.fill(cx, cy + 3, cx + 1, cy + 8, 0xAAFED7AA);
                drawCorners(g, x, y, w, h, 10, 0xCCFB923C);
            }
            case "gray" -> {
                drawScanlinesBatched(g, x, y, w, h, 4, 0x1C0F172A);
                drawCorners(g, x, y, w, h, 8, 0x99CBD5E1);
            }
            default -> {}
        }
    }

    private static void drawCameraBadge(GuiGraphics g, Font font, int x, int y, int w, String label, boolean mirror) {
        net.minecraft.network.chat.Component txt = com.scriptcraft.util.TextFormat.format(label);
        int textW = font.width(txt);
        int dotW = mirror ? 0 : 9;
        int padX = 5;
        int badgeW = Math.min(w - 8, dotW + textW + padX * 2);
        if (badgeW <= 12) return;
        int bx = x + 4;
        int by = y + 4;
        g.fill(bx, by, bx + badgeW, by + 13, 0xAA080D16);
        if (!mirror) {
            boolean blink = ((System.currentTimeMillis() / 550L) & 1L) == 0L;
            g.fill(bx + 4, by + 4, bx + 9, by + 9, blink ? 0xFFEF4444 : 0xFF7F1D1D);
        }
        g.drawString(font, txt, bx + padX + dotW, by + 3, 0xFFF1F5F9, true);
    }

    private static void drawBorder(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static void drawCorners(GuiGraphics g, int x, int y, int w, int h, int len, int color) {
        int l = Math.min(len, Math.min(w / 3, h / 3));
        if (l < 3) return;
        g.fill(x + 2, y + 2, x + 2 + l, y + 3, color);
        g.fill(x + 2, y + 2, x + 3, y + 2 + l, color);
        g.fill(x + w - 2 - l, y + 2, x + w - 2, y + 3, color);
        g.fill(x + w - 3, y + 2, x + w - 2, y + 2 + l, color);
        g.fill(x + 2, y + h - 3, x + 2 + l, y + h - 2, color);
        g.fill(x + 2, y + h - 2 - l, x + 3, y + h - 2, color);
        g.fill(x + w - 2 - l, y + h - 3, x + w - 2, y + h - 2, color);
        g.fill(x + w - 3, y + h - 2 - l, x + w - 2, y + h - 2, color);
    }
}
