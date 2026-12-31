package com.scriptcraft.client;

import com.scriptcraft.ScriptCraft;
import com.scriptcraft.network.CameraEffectPacket;
import com.scriptcraft.network.CameraPathPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Клиентские эффекты камеры: тряска (shake), затемнение/вспышка экрана (fade),
 * изменение FOV, наклон камеры (roll) и плавные катсцены / пролёты по сплайну Catmull-Rom!
 */
@Mod.EventBusSubscriber(modid = ScriptCraft.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientCameraEffects {
    private static float shakeIntensity = 0f;
    private static int shakeTicksLeft = 0;
    private static int shakeTotalTicks = 0;

    private static int fadeColor = 0xFF000000;
    private static int fadeInTicks = 0;
    private static int fadeStayTicks = 0;
    private static int fadeOutTicks = 0;
    private static int fadeElapsed = 0;
    private static boolean fadeActive = false;

    private static float fovOffset = 0f;
    private static int fovTicksLeft = 0;
    private static int fovTotalTicks = 0;

    private static float rollDegrees = 0f;
    private static int rollTicksLeft = 0;
    private static int rollTotalTicks = 0;

    // --- Сплайн-пролёт камеры (катсцена) ---
    private static boolean pathActive = false;
    private static List<CameraPathPacket.Waypoint> pathPoints = List.of();
    private static int pathDurationTicks = 0;
    private static int pathElapsedTicks = 0;
    private static boolean pathHasLook = false;
    private static double pathLookX = 0, pathLookY = 0, pathLookZ = 0;
    private static int pathLookEntityId = -1;
    private static boolean pathLockInput = true;
    private static boolean pathLockLook = true;
    private static boolean pathHideHand = true;
    private static boolean pathInfinite = false;
    private static byte pathKeyLockMode = CameraPathPacket.KEYS_FREE;
    private static boolean pathRemoteView = false;
    private static boolean pathAllowInteract = false;
    private static int lastCamChunkX = Integer.MIN_VALUE;
    private static int lastCamChunkZ = Integer.MIN_VALUE;
    private static int remoteLoadedChunks = 0;
    private static int remoteTicksSinceShift = 0;
    private static boolean remoteRebuiltAfterArrival = false;
    private static int postExitRefreshTicks = 0;
    private static int postExitLoadedChunks = 0;
    private static double frozenBodyX, frozenBodyY, frozenBodyZ;
    private static boolean frozenBodyCaptured = false;
    private static float lockedPlayerYaw = 0f;
    private static float lockedPlayerPitch = 0f;
    private static float lockedPlayerHeadYaw = 0f;
    private static float lockedPlayerBodyYaw = 0f;
    private static CutsceneCameraEntity cutsceneEntity = null;
    private static float cutsceneYaw = 0f;
    private static float cutscenePitch = 0f;
    private static float baseCamYaw = 0f;
    private static float baseCamPitch = 0f;

    private static long animTick = 0L;

    /** Невидимая клиентская сущность-якорь камеры с нулевой высотой глаз — игрок видит своё тело со стороны! */
    private static final class CutsceneCameraEntity extends Entity {
        CutsceneCameraEntity(Level level) {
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
            throw new UnsupportedOperationException("Client-only camera anchor");
        }
    }

    private ClientCameraEffects() {
    }

    public static void apply(CameraEffectPacket p) {
        switch (p.kind()) {
            case CameraEffectPacket.SHAKE -> {
                shakeIntensity = Math.max(0f, Math.min(15f, p.f1()));
                shakeTotalTicks = Math.max(1, Math.min(20 * 60, p.i1()));
                shakeTicksLeft = shakeTotalTicks;
            }
            case CameraEffectPacket.FADE -> {
                fadeColor = p.colorArgb();
                fadeInTicks = Math.max(0, Math.min(20 * 60, p.i1()));
                fadeStayTicks = Math.max(0, Math.min(20 * 60, p.i2()));
                fadeOutTicks = Math.max(0, Math.min(20 * 60, p.i3()));
                fadeElapsed = 0;
                fadeActive = (fadeInTicks + fadeStayTicks + fadeOutTicks) > 0;
            }
            case CameraEffectPacket.FOV -> {
                fovOffset = Math.max(-50f, Math.min(60f, p.f1()));
                fovTotalTicks = Math.max(0, Math.min(20 * 300, p.i1()));
                fovTicksLeft = fovTotalTicks;
                if (fovOffset == 0f) {
                    fovTicksLeft = 0;
                    fovTotalTicks = 0;
                }
            }
            case CameraEffectPacket.ROLL -> {
                rollDegrees = Math.max(-180f, Math.min(180f, p.f1()));
                rollTotalTicks = Math.max(0, Math.min(20 * 300, p.i1()));
                rollTicksLeft = rollTotalTicks;
                if (rollDegrees == 0f) {
                    rollTicksLeft = 0;
                    rollTotalTicks = 0;
                }
            }
            case CameraEffectPacket.RESET -> reset();
            default -> {
            }
        }
    }

    public static void applyPath(CameraPathPacket p) {
        if (p.stop() || p.waypoints().isEmpty()) {
            stopCutscene();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        pathPoints = List.copyOf(p.waypoints());
        pathDurationTicks = p.infinite() ? 0 : Math.max(1, Math.min(20 * 600, p.durationTicks()));
        pathElapsedTicks = 0;
        pathHasLook = p.hasLookTarget();
        pathLookX = p.lookX();
        pathLookY = p.lookY();
        pathLookZ = p.lookZ();
        pathLookEntityId = p.lookEntityId();
        pathLockInput = p.lockInput();
        pathLockLook = p.lockLook();
        pathHideHand = p.hideHand();
        pathInfinite = p.infinite();
        pathKeyLockMode = p.keyLockMode();
        pathRemoteView = p.remoteView();
        pathAllowInteract = p.allowInteract();
        lockedPlayerYaw = mc.player.getYRot();
        lockedPlayerPitch = mc.player.getXRot();
        lockedPlayerHeadYaw = mc.player.yHeadRot;
        lockedPlayerBodyYaw = mc.player.yBodyRot;
        if (!frozenBodyCaptured) {
            frozenBodyX = mc.player.getX();
            frozenBodyY = mc.player.getY();
            frozenBodyZ = mc.player.getZ();
            frozenBodyCaptured = true;
        }
        CameraPathPacket.Waypoint first = pathPoints.get(0);
        lastCamChunkX = Mth.floor(first.x()) >> 4;
        lastCamChunkZ = Mth.floor(first.z()) >> 4;
        postExitRefreshTicks = 0;
        pathActive = true;

        if (cutsceneEntity == null || cutsceneEntity.level() != mc.level) {
            cutsceneEntity = new CutsceneCameraEntity(mc.level);
        }
        cutsceneYaw = first.hasAngles() ? first.yaw() : mc.player.getYRot();
        cutscenePitch = first.hasAngles() ? first.pitch() : mc.player.getXRot();
        baseCamYaw = cutsceneYaw;
        baseCamPitch = cutscenePitch;
        cutsceneEntity.setPos(first.x(), first.y(), first.z());
        cutsceneEntity.xo = first.x();
        cutsceneEntity.yo = first.y();
        cutsceneEntity.zo = first.z();
        updateCutsceneFrame(0.0f);
        mc.setCameraEntity(cutsceneEntity);

        int pcx = mc.player.chunkPosition().x;
        int pcz = mc.player.chunkPosition().z;
        boolean farJump = pathRemoteView || Math.abs(lastCamChunkX - pcx) > 2 || Math.abs(lastCamChunkZ - pcz) > 2;
        if (farJump) {
            // Переносим центр ClientChunkCache и пересобираем ViewArea ДО/ВО ВРЕМЯ прихода чанков (авто F3+A!)
            mc.level.getChunkSource().updateViewCenter(lastCamChunkX, lastCamChunkZ);
            remoteLoadedChunks = countLoadedChunksNear(mc, lastCamChunkX, lastCamChunkZ);
            remoteTicksSinceShift = 0;
            remoteRebuiltAfterArrival = remoteLoadedChunks >= 9;
            if (mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        } else if (mc.levelRenderer != null) {
            mc.levelRenderer.needsUpdate();
        }
    }

    public static void stopCutscene() {
        boolean wasRemote = pathRemoteView;
        pathActive = false;
        pathPoints = List.of();
        pathElapsedTicks = 0;
        pathDurationTicks = 0;
        pathInfinite = false;
        pathKeyLockMode = CameraPathPacket.KEYS_FREE;
        pathRemoteView = false;
        pathAllowInteract = false;
        lastCamChunkX = Integer.MIN_VALUE;
        lastCamChunkZ = Integer.MIN_VALUE;
        remoteLoadedChunks = 0;
        remoteTicksSinceShift = 0;
        remoteRebuiltAfterArrival = false;
        Minecraft mc = Minecraft.getInstance();
        if (wasRemote && frozenBodyCaptured && mc.player != null) {
            mc.player.setPos(frozenBodyX, frozenBodyY, frozenBodyZ);
            mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            mc.player.fallDistance = 0f;
        }
        frozenBodyCaptured = false;
        if (cutsceneEntity != null && mc.getCameraEntity() == cutsceneEntity && mc.player != null) {
            mc.setCameraEntity(mc.player);
        }
        cutsceneEntity = null;
        if (wasRemote && mc.player != null && mc.level != null) {
            int pcx = mc.player.chunkPosition().x;
            int pcz = mc.player.chunkPosition().z;
            mc.level.getChunkSource().updateViewCenter(pcx, pcz);
            postExitLoadedChunks = countLoadedChunksNear(mc, pcx, pcz);
            postExitRefreshTicks = 30;
            if (mc.levelRenderer != null) {
                mc.levelRenderer.allChanged();
            }
        }
    }

    public static void reset() {
        shakeIntensity = 0f;
        shakeTicksLeft = 0;
        shakeTotalTicks = 0;
        fadeActive = false;
        fadeElapsed = 0;
        fovOffset = 0f;
        fovTicksLeft = 0;
        fovTotalTicks = 0;
        rollDegrees = 0f;
        rollTicksLeft = 0;
        rollTotalTicks = 0;
        stopCutscene();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (pathActive && pathLockInput) {
            event.getInput().forwardImpulse = 0f;
            event.getInput().leftImpulse = 0f;
            event.getInput().up = false;
            event.getInput().down = false;
            event.getInput().left = false;
            event.getInput().right = false;
            event.getInput().jumping = false;
            event.getInput().shiftKeyDown = false;
        }
    }

    public static boolean isCutsceneActive() {
        return pathActive;
    }

    /** Блокировка ванильных игровых клавиш (E, Q, F, 1-9, T, TAB, F5, ходьба...) при lock_keys / lock_all_keys. */
    public static boolean shouldSuppressVanillaKey(net.minecraft.client.KeyMapping mapping) {
        if (!pathActive || pathKeyLockMode == CameraPathPacket.KEYS_FREE) return false;
        if (mapping == null) return false;
        // Никогда не блокируем ESC (меню паузы) чтобы игрок не мог попасть в софтлок
        if (mapping.getKey().getValue() == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) return false;
        return true;
    }

    /** Блокировка отправки событий клавиатуры on key скрипта при lock_all_keys / lock_keys strict. */
    public static boolean shouldBlockScriptKeys() {
        return pathActive && pathKeyLockMode == CameraPathPacket.KEYS_LOCK_ALL;
    }

    /**
     * Блокировка ЛКМ (атаки / ломания блоков), ПКМ (использования предметов / взаимодействия) и СКМ
     * во время активной катсцены камеры (если явно не указано allow_interact): предотвращает взаимодействие
     * с миром и кик сервера ("Attempting to attack an invalid entity" при клике от лица удалённой камеры).
     */
    @SubscribeEvent
    public static void onInteractionKey(net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if (pathActive && !pathAllowInteract) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            event.setCanceled(true);
            return;
        }
        if (pathActive && pathHideHand) {
            event.setCanceled(true);
        }
    }

    private static void enforceLockedPlayerRotation(Minecraft mc) {
        if (pathActive && pathLockLook && mc.player != null) {
            mc.player.setYRot(lockedPlayerYaw);
            mc.player.yRotO = lockedPlayerYaw;
            mc.player.setXRot(lockedPlayerPitch);
            mc.player.xRotO = lockedPlayerPitch;
            mc.player.yHeadRot = lockedPlayerHeadYaw;
            mc.player.yHeadRotO = lockedPlayerHeadYaw;
            mc.player.yBodyRot = lockedPlayerBodyYaw;
            mc.player.yBodyRotO = lockedPlayerBodyYaw;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            enforceLockedPlayerRotation(Minecraft.getInstance());
            return;
        }
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        enforceLockedPlayerRotation(mc);
        if (mc.isPaused()) {
            return;
        }
        animTick++;
        if (shakeTicksLeft > 0) {
            shakeTicksLeft--;
            if (shakeTicksLeft == 0) {
                shakeIntensity = 0f;
            }
        }
        if (fadeActive) {
            fadeElapsed++;
            if (fadeElapsed >= fadeInTicks + fadeStayTicks + fadeOutTicks) {
                fadeActive = false;
            }
        }
        if (fovTotalTicks > 0 && fovTicksLeft > 0) {
            fovTicksLeft--;
            if (fovTicksLeft == 0) {
                fovOffset = 0f;
                fovTotalTicks = 0;
            }
        }
        if (rollTotalTicks > 0 && rollTicksLeft > 0) {
            rollTicksLeft--;
            if (rollTicksLeft == 0) {
                rollDegrees = 0f;
                rollTotalTicks = 0;
            }
        }
        if (pathActive) {
            if (mc.level == null || mc.player == null) {
                stopCutscene();
            } else {
                // В режиме удалённой CCTV-камеры чанк реального тела может выгрузиться на клиенте — держим тело неподвижно!
                if (pathRemoteView && pathLockInput && frozenBodyCaptured) {
                    mc.player.setPos(frozenBodyX, frozenBodyY, frozenBodyZ);
                    mc.player.xo = frozenBodyX;
                    mc.player.yo = frozenBodyY;
                    mc.player.zo = frozenBodyZ;
                    mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                    mc.player.fallDistance = 0f;
                }
                if (!pathInfinite) {
                    pathElapsedTicks++;
                    if (pathElapsedTicks >= pathDurationTicks) {
                        stopCutscene();
                        return;
                    }
                }
                if (cutsceneEntity != null && mc.getCameraEntity() != cutsceneEntity) {
                    mc.setCameraEntity(cutsceneEntity);
                }
                // Автоматическая перерисовка приходящих дальних чанков CCTV (без ручного F3 + A!)
                if (pathRemoteView && lastCamChunkX != Integer.MIN_VALUE) {
                    remoteTicksSinceShift++;
                    int nowLoaded = countLoadedChunksNear(mc, lastCamChunkX, lastCamChunkZ);
                    if (nowLoaded > remoteLoadedChunks) {
                        boolean firstWave = !remoteRebuiltAfterArrival && nowLoaded > 0;
                        remoteLoadedChunks = nowLoaded;
                        if (mc.levelRenderer != null) {
                            if (firstWave) {
                                remoteRebuiltAfterArrival = true;
                                mc.levelRenderer.allChanged();
                            } else {
                                dirtyLoadedSectionsNear(mc, lastCamChunkX, lastCamChunkZ);
                                mc.levelRenderer.needsUpdate();
                            }
                        }
                    } else if (mc.levelRenderer != null && (remoteTicksSinceShift == 4 || remoteTicksSinceShift == 12 || remoteTicksSinceShift == 25)) {
                        dirtyLoadedSectionsNear(mc, lastCamChunkX, lastCamChunkZ);
                        mc.levelRenderer.needsUpdate();
                    }
                }
            }
        } else if (postExitRefreshTicks > 0 && mc.level != null && mc.player != null) {
            postExitRefreshTicks--;
            int pcx = mc.player.chunkPosition().x;
            int pcz = mc.player.chunkPosition().z;
            int nowLoaded = countLoadedChunksNear(mc, pcx, pcz);
            if (nowLoaded > postExitLoadedChunks) {
                postExitLoadedChunks = nowLoaded;
                if (mc.levelRenderer != null) {
                    dirtyLoadedSectionsNear(mc, pcx, pcz);
                    mc.levelRenderer.needsUpdate();
                }
            }
        }
    }

    private static int countLoadedChunksNear(Minecraft mc, int centerX, int centerZ) {
        if (mc.level == null) return 0;
        var src = mc.level.getChunkSource();
        int rad = 4;
        int count = 0;
        for (int cx = centerX - rad; cx <= centerX + rad; cx++) {
            for (int cz = centerZ - rad; cz <= centerZ + rad; cz++) {
                net.minecraft.world.level.chunk.LevelChunk ch = src.getChunkNow(cx, cz);
                if (ch != null && !ch.isEmpty()) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void dirtyLoadedSectionsNear(Minecraft mc, int centerX, int centerZ) {
        if (mc.level == null || mc.levelRenderer == null) return;
        var src = mc.level.getChunkSource();
        int minSec = mc.level.getMinSection();
        int maxSec = mc.level.getMaxSection();
        int rad = 5;
        for (int cx = centerX - rad; cx <= centerX + rad; cx++) {
            for (int cz = centerZ - rad; cz <= centerZ + rad; cz++) {
                net.minecraft.world.level.chunk.LevelChunk ch = src.getChunkNow(cx, cz);
                if (ch == null || ch.isEmpty()) continue;
                for (int sy = minSec; sy < maxSec; sy++) {
                    mc.levelRenderer.setSectionDirty(cx, sy, cz);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (!pathActive) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        enforceLockedPlayerRotation(mc);
        if (event.phase == TickEvent.Phase.START) {
            updateCutsceneFrame(event.renderTickTime);
        }
    }

    private static void updateCutsceneFrame(float partialTick) {
        if (!pathActive || pathPoints.isEmpty() || cutsceneEntity == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        float rawU = Mth.clamp((pathElapsedTicks + partialTick) / Math.max(1f, (float) pathDurationTicks), 0f, 1f);
        // Мягкий старт и мягкая остановка (smoothstep-смесь 25% + линейная 75%) для кинематографичной плавности
        float smooth = rawU * rawU * (3f - 2f * rawU);
        float u = Mth.lerp(0.35f, rawU, smooth);

        double px, py, pz;
        float yaw = cutsceneYaw;
        float pitch = cutscenePitch;

        int n = pathPoints.size();
        if (n == 1) {
            CameraPathPacket.Waypoint w = pathPoints.get(0);
            px = w.x();
            py = w.y();
            pz = w.z();
            if (!pathHasLook && !pathLockLook && mc.player != null) {
                if (w.hasAngles()) {
                    float dYaw = mc.player.getViewYRot(partialTick) - lockedPlayerYaw;
                    float dPitch = mc.player.getViewXRot(partialTick) - lockedPlayerPitch;
                    yaw = baseCamYaw + dYaw;
                    pitch = Mth.clamp(baseCamPitch + dPitch, -89f, 89f);
                } else {
                    yaw = mc.player.getViewYRot(partialTick);
                    pitch = mc.player.getViewXRot(partialTick);
                }
            } else if (w.hasAngles()) {
                yaw = w.yaw();
                pitch = w.pitch();
            }
        } else {
            float scaled = u * (n - 1);
            int idx = Math.min(n - 2, (int) Math.floor(scaled));
            float segT = scaled - idx;

            CameraPathPacket.Waypoint p0 = pathPoints.get(Math.max(0, idx - 1));
            CameraPathPacket.Waypoint p1 = pathPoints.get(idx);
            CameraPathPacket.Waypoint p2 = pathPoints.get(idx + 1);
            CameraPathPacket.Waypoint p3 = pathPoints.get(Math.min(n - 1, idx + 2));

            px = catmullRom(segT, p0.x(), p1.x(), p2.x(), p3.x());
            py = catmullRom(segT, p0.y(), p1.y(), p2.y(), p3.y());
            pz = catmullRom(segT, p0.z(), p1.z(), p2.z(), p3.z());

            if (!pathHasLook) {
                if (!pathLockLook && mc.player != null) {
                    yaw = mc.player.getViewYRot(partialTick);
                    pitch = mc.player.getViewXRot(partialTick);
                } else if (p1.hasAngles() && p2.hasAngles()) {
                    yaw = Mth.rotLerp(segT, p1.yaw(), p2.yaw());
                    pitch = Mth.lerp(segT, p1.pitch(), p2.pitch());
                } else if (p1.hasAngles()) {
                    yaw = p1.yaw();
                    pitch = p1.pitch();
                } else {
                    // Автоматический поворот камеры вдоль касательной движения!
                    double aheadT = Math.min(1f, segT + 0.02f);
                    double ax = catmullRom((float) aheadT, p0.x(), p1.x(), p2.x(), p3.x()) - px;
                    double ay = catmullRom((float) aheadT, p0.y(), p1.y(), p2.y(), p3.y()) - py;
                    double az = catmullRom((float) aheadT, p0.z(), p1.z(), p2.z(), p3.z()) - pz;
                    double horiz = Math.sqrt(ax * ax + az * az);
                    if (horiz > 1e-5 || Math.abs(ay) > 1e-5) {
                        yaw = (float) (Mth.atan2(-ax, az) * Mth.RAD_TO_DEG);
                        pitch = (float) (Mth.atan2(-ay, horiz) * Mth.RAD_TO_DEG);
                    }
                }
            }
        }

        if (pathHasLook) {
            double tx = pathLookX, ty = pathLookY, tz = pathLookZ;
            if (pathLookEntityId >= 0 && mc.level != null) {
                Entity targetEnt = mc.level.getEntity(pathLookEntityId);
                if (targetEnt != null) {
                    tx = Mth.lerp(partialTick, targetEnt.xo, targetEnt.getX());
                    ty = Mth.lerp(partialTick, targetEnt.yo, targetEnt.getY()) + targetEnt.getBbHeight() * 0.65;
                    tz = Mth.lerp(partialTick, targetEnt.zo, targetEnt.getZ());
                }
            }
            double dx = tx - px;
            double dy = ty - py;
            double dz = tz - pz;
            double horiz = Math.sqrt(dx * dx + dz * dz);
            yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
            pitch = (float) (Mth.atan2(-dy, horiz) * Mth.RAD_TO_DEG);
        }

        cutsceneEntity.xo = px;
        cutsceneEntity.yo = py;
        cutsceneEntity.zo = pz;
        cutsceneEntity.setPosRaw(px, py, pz);
        cutsceneEntity.setYRot(yaw);
        cutsceneEntity.yRotO = yaw;
        cutsceneEntity.setXRot(pitch);
        cutsceneEntity.xRotO = pitch;
        cutsceneYaw = yaw;
        cutscenePitch = pitch;
        int ccx = Mth.floor(px) >> 4;
        int ccz = Mth.floor(pz) >> 4;
        if (ccx != lastCamChunkX || ccz != lastCamChunkZ) {
            boolean bigJump = lastCamChunkX == Integer.MIN_VALUE
                    || Math.abs(ccx - lastCamChunkX) > 2 || Math.abs(ccz - lastCamChunkZ) > 2;
            lastCamChunkX = ccx;
            lastCamChunkZ = ccz;
            if (pathRemoteView && mc.level != null) {
                mc.level.getChunkSource().updateViewCenter(ccx, ccz);
                remoteTicksSinceShift = 0;
                remoteLoadedChunks = countLoadedChunksNear(mc, ccx, ccz);
                if (bigJump) {
                    remoteRebuiltAfterArrival = false;
                }
            }
            if (mc.levelRenderer != null) {
                if (bigJump && pathRemoteView) {
                    mc.levelRenderer.allChanged();
                } else {
                    mc.levelRenderer.needsUpdate();
                }
            }
        }
    }

    private static double catmullRom(float t, double p0, double p1, double p2, double p3) {
        double t2 = (double) t * t;
        double t3 = t2 * t;
        return 0.5 * ((2.0 * p1)
                + (-p0 + p2) * t
                + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
                + (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            event.setYaw(ClientPiPCameraEngine.activeYaw());
            event.setPitch(ClientPiPCameraEngine.activePitch());
            event.setRoll(0f);
            return;
        }
        if (pathActive) {
            event.setYaw(cutsceneYaw);
            event.setPitch(cutscenePitch);
        }
        double pt = event.getPartialTick();
        float totalRoll = 0f;
        if (rollDegrees != 0f) {
            float factor = rollTotalTicks > 0 ? Math.min(1f, (rollTicksLeft - (float) pt) / Math.min(10f, rollTotalTicks)) : 1f;
            totalRoll += rollDegrees * Math.max(0f, factor);
        }
        if (shakeTicksLeft > 0 && shakeIntensity > 0f) {
            float progress = Math.max(0f, (shakeTicksLeft - (float) pt) / Math.max(1f, shakeTotalTicks));
            float amp = shakeIntensity * progress;
            double t = (animTick + pt) * 1.85;
            float dyaw = (float) (Math.sin(t * 1.7) * amp * 1.6);
            float dpitch = (float) (Math.cos(t * 2.3) * amp * 1.2);
            float droll = (float) (Math.sin(t * 2.9) * amp * 2.4);
            event.setYaw(event.getYaw() + dyaw);
            event.setPitch(event.getPitch() + dpitch);
            totalRoll += droll;
        }
        if (totalRoll != 0f) {
            event.setRoll(event.getRoll() + totalRoll);
        }
    }

    @SubscribeEvent
    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            event.setFOV(ClientPiPCameraEngine.activeFov());
            return;
        }
        if (fovOffset == 0f) {
            return;
        }
        float factor = 1f;
        if (fovTotalTicks > 0) {
            factor = Math.max(0f, Math.min(1f, (fovTicksLeft - (float) event.getPartialTick()) / Math.min(10f, fovTotalTicks)));
        }
        double next = Math.max(15.0, Math.min(150.0, event.getFOV() + fovOffset * factor));
        event.setFOV(next);
    }

    @SubscribeEvent
    public static void onRenderOverlayPost(RenderGuiOverlayEvent.Post event) {
        if (!fadeActive) {
            return;
        }
        if (!event.getOverlay().id().getPath().equals("chat_panel")) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        float t = fadeElapsed + event.getPartialTick();
        float alpha;
        if (fadeInTicks > 0 && t < fadeInTicks) {
            alpha = t / fadeInTicks;
        } else if (t < fadeInTicks + fadeStayTicks) {
            alpha = 1f;
        } else if (fadeOutTicks > 0) {
            float outT = t - fadeInTicks - fadeStayTicks;
            alpha = Math.max(0f, 1f - outT / fadeOutTicks);
        } else {
            alpha = 0f;
        }
        int baseA = (fadeColor >>> 24) & 0xFF;
        if (baseA == 0) {
            baseA = 255;
        }
        int a = Math.max(0, Math.min(255, Math.round(baseA * alpha)));
        if (a <= 0) {
            return;
        }
        int argb = (a << 24) | (fadeColor & 0x00FFFFFF);
        GuiGraphics g = event.getGuiGraphics();
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 500f);
        g.fill(0, 0, sw, sh, argb);
        g.pose().popPose();
    }
}
