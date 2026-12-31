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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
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
 * Движок Render-to-Texture (Picture-in-Picture) для живых камер наблюдения, мониторов и зеркал
 * прямо на 3D-экранах в мире ({@code create world screen ... camera / mirror}).
 *
 * Архитектура безопасности и производительности:
 * - Захват FBO выполняется в {@code RenderTickEvent.Phase.START} ДО основного кадра мира (никакой рекурсии!).
 * - Бюджет максимум 2 FBO-рендера за кадр в порядке round-robin по устареванию с учётом индивидуального FPS.
 * - Автоматическая отсечка экранов вне дистанции или за спиной игрока, очистка неиспользуемых FBO через 10с.
 * - Полное сохранение/восстановление OpenGL-состояния, mainRenderTarget, Window-размеров, cameraEntity,
 *   smartCull, hitResult и Fabulous PostChain в блоке {@code finally}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientPiPCameraEngine {
    private static final int MAX_CAPTURES_PER_FRAME = 2;
    private static final long IDLE_EVICT_NS = 10_000_000_000L; // 10 сек
    private static final int MAX_FBO_SLOTS = 24;

    private static final Map<String, FeedSlot> FEEDS = new HashMap<>();
    private static boolean renderingPiP = false;
    private static float activeYaw = 0f;
    private static float activePitch = 0f;
    private static float activeFov = 70f;
    private static PiPCameraEntity cameraAnchor = null;
    private static long lastCleanupNs = 0L;
    private static long lastErrorLogMs = 0L;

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

    public static float activeYaw() {
        return activeYaw;
    }

    public static float activePitch() {
        return activePitch;
    }

    public static float activeFov() {
        return activeFov;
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

    public static void reset() {
        for (FeedSlot slot : FEEDS.values()) {
            slot.destroy();
        }
        FEEDS.clear();
        cameraAnchor = null;
        renderingPiP = false;
        renderScreenId = null;
        renderElementIndex = -1;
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
        if (mc.isPaused() || mc.noRender || ClientWorldScreens.isEmpty()) {
            return;
        }
        // Не мешаем окну загрузки ресурсов
        if (mc.getOverlay() != null) {
            return;
        }

        long nowNs = System.nanoTime();
        if (nowNs - lastCleanupNs > 2_000_000_000L) {
            lastCleanupNs = nowNs;
            evictUnused(nowNs);
        }

        String dim = mc.level.dimension().location().toString();
        Vec3 playerEye = mc.player.getEyePosition(event.renderTickTime);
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
                long intervalNs = 1_000_000_000L / Math.max(1, cam.fps());
                long ageNs = nowNs - slot.lastCaptureNs;
                if (!slot.hasFrame || ageNs >= intervalNs) {
                    if (due == null) due = new ArrayList<>(4);
                    due.add(new PendingCapture(key, screen, i, cam, slot, slot.hasFrame ? ageNs : Long.MAX_VALUE));
                }
            }
        }

        if (due == null || due.isEmpty()) {
            return;
        }
        if (due.size() > MAX_CAPTURES_PER_FRAME) {
            due.sort(Comparator.comparingLong(PendingCapture::ageNs).reversed());
        }

        int count = Math.min(MAX_CAPTURES_PER_FRAME, due.size());
        for (int i = 0; i < count; i++) {
            PendingCapture cap = due.get(i);
            captureFeed(mc, cap, event.renderTickTime, nowNs);
        }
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

        double cx, cy, cz;
        float yaw, pitch;

        if (cam.isMirror()) {
            // Вычисляем точную позицию элемента зеркала на 3D-плоскости и отражённый луч от глаз игрока
            Vec3 viewerEye = mc.player.getEyePosition(partialTick);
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

            // Центр элемента в локальных координатах 3D-экрана
            int resW = Math.max(32, screen.resWidth());
            int resH = Math.max(32, screen.resHeight());
            int[] bounds = ElementRenderer.elementBounds(mc.font, cam, resW, resH);
            float uCenter = (bounds[0] + bounds[2] * 0.5f) / (float) resW - 0.5f;
            float vCenter = 0.5f - (bounds[1] + bounds[3] * 0.5f) / (float) resH;
            float localX = (viewerOnBack ? -uCenter : uCenter) * screen.worldWidth();
            float localY = vCenter * screen.worldHeight();

            Vector3f localOffset = new Vector3f(localX, localY, 0f);
            localOffset.rotateX(effPitch * Mth.DEG_TO_RAD);
            localOffset.rotateY(-effYaw * Mth.DEG_TO_RAD);

            Vec3 mirrorCenter = new Vec3(
                    screen.x() + localOffset.x,
                    screen.y() + localOffset.y,
                    screen.z() + localOffset.z);

            Vector3f normalVec = new Vector3f(0f, 0f, viewerOnBack ? -1f : 1f);
            normalVec.rotateX(effPitch * Mth.DEG_TO_RAD);
            normalVec.rotateY(-effYaw * Mth.DEG_TO_RAD);
            Vec3 normal = new Vec3(normalVec.x, normalVec.y, normalVec.z).normalize();

            Vec3 viewVec = mirrorCenter.subtract(viewerEye);
            if (viewVec.lengthSqr() < 1.0e-5) {
                viewVec = normal.scale(-1.0);
            } else {
                viewVec = viewVec.normalize();
            }
            double vDotN = Math.min(-0.08, viewVec.dot(normal));
            Vec3 reflect = viewVec.subtract(normal.scale(2.0 * vDotN)).normalize();

            // Ставим камеру на 8 см перед поверхностью зеркала — никогда не клиппится со стеной сзади!
            Vec3 camPos = mirrorCenter.add(normal.scale(0.08));
            cx = camPos.x;
            cy = camPos.y;
            cz = camPos.z;
            yaw = (float) Math.toDegrees(Math.atan2(-reflect.x, reflect.z));
            pitch = (float) Math.toDegrees(Math.asin(Mth.clamp(-reflect.y, -1.0, 1.0)));
        } else {
            // Режим камеры наблюдения: фиксированная точка, локация или привязка к сущности/NPC/игроку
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

        int fboW = cam.resW();
        int fboH = cam.resH();
        slot.ensureSize(fboW, fboH);
        TextureTarget fbo = slot.fbo;
        if (fbo == null) {
            return;
        }

        RenderTarget prevTarget = mc.getMainRenderTarget();
        Entity prevCamera = mc.getCameraEntity();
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
        activeYaw = yaw;
        activePitch = pitch;
        activeFov = cam.fov();

        try {
            if (lrAcc != null) {
                lrAcc.scriptcraft$setTransparencyChain(null);
                lrAcc.scriptcraft$setEntityEffect(null);
            }
            ((MinecraftRenderTargetMixin) (Object) mc).scriptcraft$setMainRenderTarget(fbo);
            mc.getWindow().setWidth(fbo.width);
            mc.getWindow().setHeight(fbo.height);
            mc.setCameraEntity(cameraAnchor);
            mc.smartCull = false;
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
            renderingPiP = false;
            mc.gameRenderer.setRenderHand(true);
            mc.hitResult = prevHit;
            mc.smartCull = prevSmartCull;
            mc.setCameraEntity(prevCamera);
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
        // Прямой поиск игрока по нику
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
        int w = l.width() > 0 ? l.width() : CameraElement.DEFAULT_WIDTH;
        int h = l.height() > 0 ? l.height() : CameraElement.DEFAULT_HEIGHT;
        int[] box = ElementRenderer.elementBounds(font, cam, screenW, screenH);
        int x = box[0], y = box[1];
        w = box[2];
        h = box[3];

        // Внутри вложенного PiP-рендера рисуем тонированное стекло без рекурсии!
        if (renderingPiP) {
            g.fill(x, y, x + w, y + h, cam.isMirror() ? 0xFF152238 : 0xFF0A0F1A);
            drawBorder(g, x, y, w, h, 0x8838BDF8);
            return;
        }

        FeedSlot slot = (renderScreenId != null && renderElementIndex >= 0)
                ? FEEDS.get(feedKey(renderScreenId, renderElementIndex))
                : null;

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

            // Пост-эффекты видеофильтров (CRT scanlines / NightVision / Thermal / CCTV)
            g.pose().pushPose();
            g.pose().translate(0f, 0f, 0.08f);
            drawFilterOverlay(g, x, y, w, h, cam.filter());
            if (!cam.label().isEmpty()) {
                drawCameraBadge(g, font, x, y, w, cam.label(), cam.isMirror());
            }
            g.pose().popPose();
        } else {
            // Заглушка до первого кадра или в превью редактора Студии
            int bg = cam.isMirror() ? 0xDD132238 : 0xEE0B101C;
            g.fill(x, y, x + w, y + h, bg);
            drawBorder(g, x, y, w, h, cam.isMirror() ? 0xAA60A5FA : 0xAA38BDF8);
            String title = cam.isMirror() ? "◈ MIRROR" : "● LIVE CAM";
            int tw = font.width(title);
            g.drawString(font, title, x + Math.max(4, (w - tw) / 2), y + Math.max(4, h / 2 - 9),
                    cam.isMirror() ? 0xFF93C5FD : 0xFF34D399, true);
            String sub = !cam.label().isEmpty() ? cam.label()
                    : (cam.isMirror() ? (cam.resW() + "x" + cam.resH())
                    : String.format(Locale.ROOT, "%.0f, %.0f, %.0f", cam.camX(), cam.camY(), cam.camZ()));
            int sw = font.width(sub);
            if (sw < w - 8 && h >= 28) {
                g.drawString(font, sub, x + (w - sw) / 2, y + h / 2 + 3, 0xFF94A3B8, false);
            }
        }
    }

    private static void drawFilterOverlay(GuiGraphics g, int x, int y, int w, int h, String filter) {
        if (filter == null || filter.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        switch (filter) {
            case "crt" -> {
                for (int sy = y; sy < y + h; sy += 3) {
                    g.fill(x, sy, x + w, Math.min(y + h, sy + 1), 0x2A001410);
                }
                int barY = y + (int) ((now / 18L) % Math.max(1, h));
                g.fill(x, barY, x + w, Math.min(y + h, barY + 5), 0x1680F5FF);
                drawCorners(g, x, y, w, h, 8, 0x8838BDF8);
            }
            case "nightvision" -> {
                for (int sy = y; sy < y + h; sy += 2) {
                    g.fill(x, sy, x + w, sy + 1, 0x20003308);
                }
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
                for (int sy = y; sy < y + h; sy += 4) {
                    g.fill(x, sy, x + w, sy + 1, 0x1C0F172A);
                }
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
        // Top-left
        g.fill(x + 2, y + 2, x + 2 + l, y + 3, color);
        g.fill(x + 2, y + 2, x + 3, y + 2 + l, color);
        // Top-right
        g.fill(x + w - 2 - l, y + 2, x + w - 2, y + 3, color);
        g.fill(x + w - 3, y + 2, x + w - 2, y + 2 + l, color);
        // Bottom-left
        g.fill(x + 2, y + h - 3, x + 2 + l, y + h - 2, color);
        g.fill(x + 2, y + h - 2 - l, x + 3, y + h - 2, color);
        // Bottom-right
        g.fill(x + w - 2 - l, y + h - 3, x + w - 2, y + h - 2, color);
        g.fill(x + w - 3, y + h - 2 - l, x + w - 2, y + h - 2, color);
    }
}
