package com.scriptcraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scriptcraft.lang.Messages;
import com.scriptcraft.network.RegionSyncPacket;
import com.scriptcraft.script.parser.PatrolDefinition;
import com.scriptcraft.script.parser.RegionDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Свободная 3D-камера визуального выделения регионов прямо в мире без команд и палок (v1.4.3):
 * <ul>
 *   <li>отцепляет камеру от игрока (игрок остаётся стоять неподвижно — никакой телепортации и смены режима игры!);</li>
 *   <li>полёт {@code WASD + Space/Shift + Ctrl}, обзор мышью 360°, скорость колёсиком;</li>
 *   <li><b>ЛКМ</b> — Точка 1 ({@code pos1} / центр), <b>ПКМ</b> — Точка 2 ({@code pos2} / радиус + высота),
 *       <b>Q</b> — смена формы ({@code cuboid / sphere / cylinder}), <b>Enter / F</b> — применить и вернуться в Studio, <b>Esc</b> — отмена;</li>
 *   <li>живой 3D-рендер полупрозрачных границ выделения + всех регионов мира в том же измерении.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = "scriptcraft", value = Dist.CLIENT)
public final class ClientRegionCamera {

    public record PickResult(
            String world, String shape,
            int x1, int y1, int z1,
            int x2, int y2, int z2,
            double cx, double cy, double cz,
            double radius, int minY, int maxY
    ) {
    }

    @FunctionalInterface
    public interface PickCallback {
        void onComplete(@Nullable PickResult result);
    }

    public record PatrolPickResult(
            String world,
            String mode,
            double speed,
            List<PatrolDefinition.Waypoint> points
    ) {
    }

    @FunctionalInterface
    public interface PatrolPickCallback {
        void onComplete(@Nullable PatrolPickResult result);
    }

    /** Клиентская невидимая сущность-якорь свободной камеры (игрок остаётся на месте!). */
    private static final class FreeCamEntity extends Entity {
        FreeCamEntity(Level level) {
            super(EntityType.ITEM_DISPLAY, level);
            this.noPhysics = true;
            this.setInvisible(true);
            this.refreshDimensions();
        }

        @Override
        protected float getEyeHeight(Pose pose, EntityDimensions dimensions) {
            return 0.0F;
        }

        @Override public boolean isPickable() { return false; }
        @Override public boolean isAttackable() { return false; }
        @Override protected void defineSynchedData() {}
        @Override protected void readAdditionalSaveData(CompoundTag tag) {}
        @Override protected void addAdditionalSaveData(CompoundTag tag) {}

        @Override
        public Packet<ClientGamePacketListener> getAddEntityPacket() {
            throw new UnsupportedOperationException("Client-only region camera anchor");
        }
    }

    // ── Синхронизированные регионы и патрули мира для 3D-визуализации ─────────
    private static List<RegionDefinition> serverRegions = List.of();
    private static List<PatrolDefinition> serverPatrols = List.of();
    private static boolean showWorldBoundaries = false;
    private static String focusRegionId = "";

    public enum PickerMode {
        REGION,
        SCHEMATIC_AREA,
        SCHEMATIC_PASTE,
        PATROL_PATH
    }

    // ── Состояние свободной 3D-камеры выделения ──────────────────────────────
    private static boolean active = false;
    private static PickerMode pickerMode = PickerMode.REGION;
    private static int ghostSizeX = 1, ghostSizeY = 1, ghostSizeZ = 1;
    private static int ghostRotDeg = 0;
    private static final List<PatrolDefinition.Waypoint> patrolPoints = new ArrayList<>();
    private static String patrolMode = PatrolDefinition.MODE_LOOP;
    private static double patrolSpeed = 0.9;
    private static int patrolWaitSec = 0;
    @Nullable private static PatrolPickCallback patrolCallback = null;
    private static FreeCamEntity camEntity = null;
    private static double camX, camY, camZ;
    private static float camYaw, camPitch;
    private static float lockedPlayerYaw, lockedPlayerPitch, lockedHeadYaw, lockedBodyYaw;
    private static double flySpeed = 0.55;
    private static long lastFrameNs = System.nanoTime();

    private static String regionId = "zone";
    private static String shape = RegionDefinition.CUBOID;
    private static int regionColor = 0xFF38BDF8;
    private static boolean hasPos1 = false;
    private static boolean hasPos2 = false;
    private static int p1x, p1y, p1z;
    private static int p2x, p2y, p2z;
    private static double sphereRadius = 10.0;
    private static int cylMinY = 60, cylMaxY = 80;
    @Nullable private static BlockPos aimPos = null;
    @Nullable private static PickCallback callback = null;

    private ClientRegionCamera() {
    }

    public static boolean isActive() {
        return active;
    }

    public static void onServerRegions(RegionSyncPacket pkt) {
        List<RegionDefinition> out = new ArrayList<>(pkt.regions().size());
        for (RegionSyncPacket.RegionVisual v : pkt.regions()) {
            out.add(v.toDef());
        }
        serverRegions = out;
        showWorldBoundaries = pkt.showAll();
        focusRegionId = pkt.focusRegionId() == null ? "" : pkt.focusRegionId();
    }

    public static void setServerPatrols(List<PatrolDefinition> list) {
        serverPatrols = list == null ? List.of() : List.copyOf(list);
    }

    public static List<PatrolDefinition> serverPatrols() {
        return serverPatrols;
    }

    /** Запускает свободную 3D-камеру расстановки точек маршрута патрулирования (v1.5.3). */
    public static void startPatrolPick(String id, String initMode, double initSpeed,
                                       @Nullable List<PatrolDefinition.Waypoint> initialPoints,
                                       PatrolPickCallback cb) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) return;

        pickerMode = PickerMode.PATROL_PATH;
        regionId = id == null || id.isBlank() ? "patrol" : id.strip();
        regionColor = 0xFFF59E0B;
        patrolMode = PatrolDefinition.normalizeMode(initMode);
        patrolSpeed = Math.max(0.1, Math.min(3.0, initSpeed <= 0 ? 0.9 : initSpeed));
        patrolWaitSec = 0;
        patrolPoints.clear();
        if (initialPoints != null) {
            patrolPoints.addAll(initialPoints);
        }
        callback = null;
        patrolCallback = cb;

        camX = mc.player.getX();
        camY = mc.player.getEyeY() + 1.5;
        camZ = mc.player.getZ();
        camYaw = mc.player.getYRot();
        camPitch = Mth.clamp(mc.player.getXRot(), -88f, 88f);
        lockedPlayerYaw = mc.player.getYRot();
        lockedPlayerPitch = mc.player.getXRot();
        lockedHeadYaw = mc.player.yHeadRot;
        lockedBodyYaw = mc.player.yBodyRot;
        flySpeed = 0.55;
        lastFrameNs = System.nanoTime();

        camEntity = new FreeCamEntity(mc.level);
        syncCamEntity();
        active = true;
        mc.setScreen(null);
        mc.setCameraEntity(camEntity);
        ClientToasts.push(tr("&63D-камера маршрута патруля! &7ЛКМ — точка, Shift+ЛКМ — пост с обзором, ПКМ — удалить, R — режим, Enter/F — готово",
                "&6Patrol Path Free-Cam! &7LMB add point, Shift+LMB guard lookout, RMB undo, R mode, Enter/F confirm"));
    }

    /** Запускает свободную 3D-камеру из Редактора Studio (без команд и без палок!). */
    public static void startPicker(String id, String initialShape, int colorArgb,
                                   @Nullable int[] initPos1, @Nullable int[] initPos2,
                                   double initRadius, int initMinY, int initMaxY,
                                   PickCallback cb) {
        startInternal(PickerMode.REGION, id, initialShape, colorArgb, initPos1, initPos2,
                initRadius, initMinY, initMaxY, 1, 1, 1, 0, cb);
    }

    /** Запускает 3D-камеру выделения кубоида (Pos1/Pos2) для сохранения схематики. */
    public static void startSchematicAreaPicker(String name, @Nullable int[] initPos1, @Nullable int[] initPos2,
                                                PickCallback cb) {
        startInternal(PickerMode.SCHEMATIC_AREA, name == null || name.isBlank() ? "build" : name,
                RegionDefinition.CUBOID, 0xFF10B981, initPos1, initPos2, 10.0, 60, 80, 1, 1, 1, 0, cb);
    }

    /** Запускает 3D-камеру выбора места вставки схематики с живым 3D-контуром её габаритов и поворотом по R. */
    public static void startSchematicPastePicker(String name, int sizeX, int sizeY, int sizeZ,
                                                 @Nullable int[] initPos, int initRotDeg,
                                                 PickCallback cb) {
        int normRot = ((initRotDeg % 360) + 360) % 360;
        normRot = (normRot / 90) * 90;
        startInternal(PickerMode.SCHEMATIC_PASTE, name == null || name.isBlank() ? "build" : name,
                RegionDefinition.CUBOID, 0xFF10B981, initPos, null, 10.0, 60, 80,
                Math.max(1, sizeX), Math.max(1, sizeY), Math.max(1, sizeZ), normRot, cb);
    }

    private static void startInternal(PickerMode mode, String id, String initialShape, int colorArgb,
                                      @Nullable int[] initPos1, @Nullable int[] initPos2,
                                      double initRadius, int initMinY, int initMaxY,
                                      int gsx, int gsy, int gsz, int gRot,
                                      PickCallback cb) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) return;

        pickerMode = mode;
        ghostSizeX = Math.max(1, gsx);
        ghostSizeY = Math.max(1, gsy);
        ghostSizeZ = Math.max(1, gsz);
        ghostRotDeg = gRot;

        regionId = id == null || id.isBlank() ? "region" : id;
        shape = mode == PickerMode.REGION ? RegionDefinition.normalizeShape(initialShape) : RegionDefinition.CUBOID;
        regionColor = colorArgb != 0 ? colorArgb : 0xFF38BDF8;
        callback = cb;

        hasPos1 = initPos1 != null && initPos1.length == 3;
        if (hasPos1) {
            p1x = initPos1[0]; p1y = initPos1[1]; p1z = initPos1[2];
        }
        hasPos2 = mode != PickerMode.SCHEMATIC_PASTE && initPos2 != null && initPos2.length == 3;
        if (hasPos2) {
            p2x = initPos2[0]; p2y = initPos2[1]; p2z = initPos2[2];
        }
        sphereRadius = Math.max(1.0, initRadius > 0.5 ? initRadius : 10.0);
        cylMinY = initMinY;
        cylMaxY = Math.max(initMinY + 2, initMaxY);

        camX = mc.player.getX();
        camY = mc.player.getEyeY() + 1.5;
        camZ = mc.player.getZ();
        camYaw = mc.player.getYRot();
        camPitch = Mth.clamp(mc.player.getXRot(), -88f, 88f);
        lockedPlayerYaw = mc.player.getYRot();
        lockedPlayerPitch = mc.player.getXRot();
        lockedHeadYaw = mc.player.yHeadRot;
        lockedBodyYaw = mc.player.yBodyRot;
        flySpeed = 0.55;
        lastFrameNs = System.nanoTime();

        camEntity = new FreeCamEntity(mc.level);
        syncCamEntity();
        active = true;
        mc.setScreen(null);
        mc.setCameraEntity(camEntity);
        if (mode == PickerMode.SCHEMATIC_AREA) {
            ClientToasts.push(tr("&a3D-камера схематики! &7ЛКМ/ПКМ — углы постройки, Enter/F — подтвердить, Esc — отмена",
                    "&aSchematic Free-Cam! &7LMB/RMB pick corners, Enter/F confirm, Esc cancel"));
        } else if (mode == PickerMode.SCHEMATIC_PASTE) {
            ClientToasts.push(tr("&aВыбор места вставки! &7ЛКМ — точка, R — поворот 90°, Enter/F — подтвердить, Esc — отмена",
                    "&aSchematic Placement! &7LMB pick spot, R rotate 90°, Enter/F confirm, Esc cancel"));
        } else {
            ClientToasts.push(tr("&b3D-камера региона активна! &7WASD+Space/Shift — полёт, ЛКМ/ПКМ — точки, Enter — применить, Esc — отмена",
                    "&bRegion Free-Cam active! &7WASD+Space/Shift fly, LMB/RMB pick points, Enter confirm, Esc cancel"));
        }
    }

    public static void finish(boolean confirm) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (pickerMode == PickerMode.PATROL_PATH) {
            PatrolPickResult pRes = null;
            if (confirm && mc != null && mc.level != null) {
                String dim = mc.level.dimension().location().toString();
                pRes = new PatrolPickResult(dim, patrolMode, patrolSpeed, List.copyOf(patrolPoints));
            } else if (!confirm) {
                ClientToasts.push(tr("&7Расстановка маршрута отменена", "&7Patrol path picking cancelled"));
            }
            stopCameraInternal();
            PatrolPickCallback pcb = patrolCallback;
            patrolCallback = null;
            patrolPoints.clear();
            if (pcb != null) {
                pcb.onComplete(pRes);
            }
            if (mc != null) {
                mc.setScreen(new StudioScreen());
            }
            return;
        }
        PickResult result = null;
        if (confirm && mc != null && mc.level != null) {
            String dim = mc.level.dimension().location().toString();
            if (pickerMode == PickerMode.SCHEMATIC_PASTE) {
                BlockPos target = hasPos1 ? new BlockPos(p1x, p1y, p1z) : (aimPos != null ? aimPos : mc.player != null ? mc.player.blockPosition() : BlockPos.ZERO);
                result = new PickResult(dim, RegionDefinition.CUBOID,
                        target.getX(), target.getY(), target.getZ(),
                        target.getX(), target.getY(), target.getZ(),
                        target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5,
                        0.0, ghostRotDeg, ghostRotDeg);
            } else if (hasPos1) {
                int ax2 = hasPos2 ? p2x : p1x;
                int ay2 = hasPos2 ? p2y : p1y + 4;
                int az2 = hasPos2 ? p2z : p1z;
                int mnX = Math.min(p1x, ax2), mxX = Math.max(p1x, ax2);
                int mnY = Math.min(p1y, ay2), mxY = Math.max(p1y, ay2);
                int mnZ = Math.min(p1z, az2), mxZ = Math.max(p1z, az2);
                result = new PickResult(dim, shape, mnX, mnY, mnZ, mxX, mxY, mxZ,
                        p1x + 0.5, p1y + 0.5, p1z + 0.5,
                        Math.round(sphereRadius * 10.0) / 10.0,
                        Math.min(cylMinY, cylMaxY), Math.max(cylMinY, cylMaxY));
            }
        } else if (!confirm) {
            ClientToasts.push(tr("&7Выделение в 3D-камере отменено", "&73D camera selection cancelled"));
        }
        stopCameraInternal();
        PickCallback cb = callback;
        callback = null;
        if (cb != null) {
            cb.onComplete(result);
        }
        // Автоматически возвращаем игрока обратно в Studio прямо на открытый редактор!
        if (mc != null) {
            mc.setScreen(new StudioScreen());
        }
    }

    private static void stopCameraInternal() {
        active = false;
        aimPos = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null) {
            if (camEntity != null && mc.getCameraEntity() == camEntity) {
                mc.setCameraEntity(mc.player);
            }
            mc.player.setYRot(lockedPlayerYaw);
            mc.player.setXRot(lockedPlayerPitch);
            mc.player.yRotO = lockedPlayerYaw;
            mc.player.xRotO = lockedPlayerPitch;
            mc.player.yHeadRot = lockedHeadYaw;
            mc.player.yBodyRot = lockedBodyYaw;
        }
        camEntity = null;
    }

    private static void syncCamEntity() {
        if (camEntity == null) return;
        camEntity.xo = camX;
        camEntity.yo = camY;
        camEntity.zo = camZ;
        camEntity.setPos(camX, camY, camZ);
        camEntity.setYRot(camYaw);
        camEntity.setXRot(camPitch);
        camEntity.yRotO = camYaw;
        camEntity.xRotO = camPitch;
    }

    private static Vec3 camLookVec() {
        float pitchRad = camPitch * ((float) Math.PI / 180f);
        float yawRad = -camYaw * ((float) Math.PI / 180f);
        float cosP = Mth.cos(pitchRad);
        return new Vec3(Mth.sin(yawRad) * cosP, -Mth.sin(pitchRad), Mth.cos(yawRad) * cosP).normalize();
    }

    private static BlockPos raycastTarget(Minecraft mc) {
        Vec3 start = new Vec3(camX, camY, camZ);
        Vec3 dir = camLookVec();
        Vec3 end = start.add(dir.scale(64.0));
        if (mc.level != null) {
            BlockHitResult hit = mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, camEntity));
            if (hit.getType() == HitResult.Type.BLOCK) {
                return hit.getBlockPos();
            }
        }
        Vec3 air = start.add(dir.scale(6.0));
        return BlockPos.containing(air.x, air.y, air.z);
    }

    // ── События Forge клиента для свободной камеры ───────────────────────────

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopCameraInternal();
        callback = null;
        patrolCallback = null;
        patrolPoints.clear();
        serverRegions = List.of();
        serverPatrols = List.of();
        showWorldBoundaries = false;
        StudioUniversalEditor.resetSchematicCache();
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!active) return;
        // Полностью замораживаем тело игрока — двигается только свободная камера!
        event.getInput().forwardImpulse = 0f;
        event.getInput().leftImpulse = 0f;
        event.getInput().up = false;
        event.getInput().down = false;
        event.getInput().left = false;
        event.getInput().right = false;
        event.getInput().jumping = false;
        event.getInput().shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (active) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!active || ClientPiPCameraEngine.isRenderingPiP()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;
        if (mc.screen != null) {
            // Если игрок открыл меню/чат случайно — выходим из камеры аккуратно
            return;
        }
        // Снимаем дельту поворота мыши с игрока и возвращаем тело игрока в исходный угол!
        float dYaw = mc.player.getYRot() - lockedPlayerYaw;
        float dPitch = mc.player.getXRot() - lockedPlayerPitch;
        if (Math.abs(dYaw) > 1e-4f || Math.abs(dPitch) > 1e-4f) {
            camYaw = Mth.wrapDegrees(camYaw + dYaw);
            camPitch = Mth.clamp(camPitch + dPitch, -89f, 89f);
            mc.player.setYRot(lockedPlayerYaw);
            mc.player.setXRot(lockedPlayerPitch);
            mc.player.yRotO = lockedPlayerYaw;
            mc.player.xRotO = lockedPlayerPitch;
            mc.player.yHeadRot = lockedHeadYaw;
            mc.player.yBodyRot = lockedBodyYaw;
        }

        long now = System.nanoTime();
        double dt = Math.min(0.08, Math.max(0.001, (now - lastFrameNs) * 1e-9));
        lastFrameNs = now;

        long win = mc.getWindow().getWindow();
        double fwd = (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_W) ? 1.0 : 0.0)
                - (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_S) ? 1.0 : 0.0);
        double strafe = (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_D) ? 1.0 : 0.0)
                - (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_A) ? 1.0 : 0.0);
        double vert = (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_SPACE) ? 1.0 : 0.0)
                - (InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT) ? 1.0 : 0.0);
        double boost = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_CONTROL) ? 2.6 : 1.0;

        if (fwd != 0.0 || strafe != 0.0 || vert != 0.0) {
            double yawRad = Math.toRadians(camYaw);
            double fx = -Math.sin(yawRad);
            double fz = Math.cos(yawRad);
            double rx = -Math.cos(yawRad);
            double rz = -Math.sin(yawRad);
            double mx = fx * fwd + rx * strafe;
            double mz = fz * fwd + rz * strafe;
            double step = flySpeed * boost * 22.0 * dt;
            camX += mx * step;
            camY += vert * step;
            camZ += mz * step;
        }

        syncCamEntity();
        aimPos = raycastTarget(mc);
        event.setYaw(camYaw);
        event.setPitch(camPitch);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) {
            stopCameraInternal();
            return;
        }
        if (camEntity != null && mc.getCameraEntity() != camEntity) {
            mc.setCameraEntity(camEntity);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!active) return;
        // В Minecraft 1.20.1 нажатие ESC открывает PauseScreen ДО Forge InputEvent.Key.
        // Перехватываем открытие ванильного меню паузы и отменяем выделение с возвратом в Studio!
        if (event.getNewScreen() instanceof PauseScreen) {
            event.setCanceled(true);
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.tell(() -> finish(false));
            }
        }
    }

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.screen != null) return;
        BlockPos hit = raycastTarget(mc);
        if (pickerMode == PickerMode.PATROL_PATH) {
            long win = mc.getWindow().getWindow();
            boolean shift = InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT)
                    || InputConstants.isKeyDown(win, GLFW.GLFW_KEY_RIGHT_SHIFT);
            if (event.isAttack()) {
                double wx = hit.getX() + 0.5;
                double wy = hit.getY() + 1.0;
                double wz = hit.getZ() + 0.5;
                int waitTicks = shift ? Math.max(60, patrolWaitSec * 20) : (patrolWaitSec * 20);
                float ly = Math.round(camYaw * 10f) / 10f;
                float lp = Math.round(camPitch * 10f) / 10f;
                patrolPoints.add(new PatrolDefinition.Waypoint(wx, wy, wz, waitTicks, ly, lp, shift));
                int idx = patrolPoints.size();
                if (shift) {
                    ClientToasts.push(tr("&6Точка #" + idx + " (пост " + (waitTicks / 20) + "с, обзор): &f" + hit.getX() + " " + (hit.getY() + 1) + " " + hit.getZ(),
                            "&6Point #" + idx + " (" + (waitTicks / 20) + "s lookout): &f" + hit.getX() + " " + (hit.getY() + 1) + " " + hit.getZ()));
                } else {
                    String wt = waitTicks > 0 ? (" (" + (waitTicks / 20) + "s)") : "";
                    ClientToasts.push(tr("&aТочка #" + idx + wt + ": &f" + hit.getX() + " " + (hit.getY() + 1) + " " + hit.getZ(),
                            "&aPoint #" + idx + wt + ": &f" + hit.getX() + " " + (hit.getY() + 1) + " " + hit.getZ()));
                }
            } else if (event.isUseItem()) {
                if (!patrolPoints.isEmpty()) {
                    int rmIdx = patrolPoints.size() - 1;
                    if (shift) {
                        double bestDist = 9.0;
                        double hx = hit.getX() + 0.5, hy = hit.getY() + 1.0, hz = hit.getZ() + 0.5;
                        for (int i = 0; i < patrolPoints.size(); i++) {
                            PatrolDefinition.Waypoint wp = patrolPoints.get(i);
                            double d2 = (wp.x() - hx) * (wp.x() - hx) + (wp.y() - hy) * (wp.y() - hy) + (wp.z() - hz) * (wp.z() - hz);
                            if (d2 < bestDist) {
                                bestDist = d2;
                                rmIdx = i;
                            }
                        }
                    }
                    patrolPoints.remove(rmIdx);
                    ClientToasts.push(tr("&eУдалена точка #" + (rmIdx + 1) + " &7(осталось: " + patrolPoints.size() + ")",
                            "&eRemoved point #" + (rmIdx + 1) + " &7(remaining: " + patrolPoints.size() + ")"));
                }
            }
            return;
        }
        if (pickerMode == PickerMode.SCHEMATIC_PASTE) {
            if (event.isAttack() || event.isUseItem()) {
                hasPos1 = true;
                p1x = hit.getX(); p1y = hit.getY(); p1z = hit.getZ();
                ClientToasts.push(tr("&aТочка вставки: &f" + p1x + " " + p1y + " " + p1z + " &7(Enter/F — подтвердить)",
                        "&aPaste target: &f" + p1x + " " + p1y + " " + p1z + " &7(Enter/F to confirm)"));
            }
            return;
        }
        if (event.isAttack()) {
            // ЛКМ — Точка 1 (pos1 / center)
            hasPos1 = true;
            p1x = hit.getX(); p1y = hit.getY(); p1z = hit.getZ();
            if (!RegionDefinition.CUBOID.equals(shape)) {
                cylMinY = p1y - 2;
                cylMaxY = p1y + 8;
            }
            ClientToasts.push(tr("&aТочка 1 (POS1): &f" + p1x + " " + p1y + " " + p1z,
                    "&aPoint 1 (POS1): &f" + p1x + " " + p1y + " " + p1z));
        } else if (event.isUseItem()) {
            // ПКМ — Точка 2 (pos2 / радиус + высота)
            hasPos2 = true;
            p2x = hit.getX(); p2y = hit.getY(); p2z = hit.getZ();
            if (!hasPos1) {
                hasPos1 = true;
                p1x = p2x; p1y = p2y; p1z = p2z;
            }
            if (RegionDefinition.SPHERE.equals(shape)) {
                double dx = p2x - p1x, dy = p2y - p1y, dz = p2z - p1z;
                sphereRadius = Math.max(1.0, Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz) * 10.0) / 10.0);
                ClientToasts.push(tr("&eРадиус сферы: &f" + sphereRadius + " бл.",
                        "&eSphere radius: &f" + sphereRadius + " blocks"));
            } else if (RegionDefinition.CYLINDER.equals(shape)) {
                double dx = p2x - p1x, dz = p2z - p1z;
                sphereRadius = Math.max(1.0, Math.round(Math.hypot(dx, dz) * 10.0) / 10.0);
                cylMinY = Math.min(p1y, p2y);
                cylMaxY = Math.max(p1y, p2y);
                ClientToasts.push(tr("&eЦилиндр: R=&f" + sphereRadius + " &eY=&f" + cylMinY + ".." + cylMaxY,
                        "&eCylinder: R=&f" + sphereRadius + " &eY=&f" + cylMinY + ".." + cylMaxY));
            } else {
                ClientToasts.push(tr("&eТочка 2 (POS2): &f" + p2x + " " + p2y + " " + p2z,
                        "&ePoint 2 (POS2): &f" + p2x + " " + p2y + " " + p2z));
            }
        }
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (!active || event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        int key = event.getKey();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (mc.screen == null || mc.screen instanceof PauseScreen) {
                finish(false);
            }
            return;
        }
        if (mc.screen != null) return;
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_F) {
            if (pickerMode == PickerMode.PATROL_PATH) {
                if (patrolPoints.isEmpty()) {
                    ClientToasts.push(tr("&cДобавьте хотя бы 1 точку маршрута (ЛКМ)!", "&cAdd at least 1 patrol waypoint (LMB) first!"));
                } else {
                    finish(true);
                }
            } else if (pickerMode != PickerMode.SCHEMATIC_PASTE && !hasPos1) {
                ClientToasts.push(tr("&cСначала поставьте хотя бы Точку 1 (ЛКМ)!", "&cPick at least Point 1 (LMB) first!"));
            } else {
                finish(true);
            }
        } else if (key == GLFW.GLFW_KEY_Q && pickerMode == PickerMode.REGION) {
            shape = switch (shape) {
                case RegionDefinition.CUBOID -> RegionDefinition.SPHERE;
                case RegionDefinition.SPHERE -> RegionDefinition.CYLINDER;
                default -> RegionDefinition.CUBOID;
            };
            ClientToasts.push(tr("&bФорма региона: &e" + shape, "&bRegion shape: &e" + shape));
        } else if (key == GLFW.GLFW_KEY_R && pickerMode == PickerMode.SCHEMATIC_PASTE) {
            ghostRotDeg = (ghostRotDeg + 90) % 360;
            ClientToasts.push(tr("&aПоворот схематики: &f" + ghostRotDeg + "°", "&aSchematic rotation: &f" + ghostRotDeg + "°"));
        } else if (key == GLFW.GLFW_KEY_R && pickerMode == PickerMode.PATROL_PATH) {
            patrolMode = switch (patrolMode) {
                case PatrolDefinition.MODE_LOOP -> PatrolDefinition.MODE_PINGPONG;
                case PatrolDefinition.MODE_PINGPONG -> PatrolDefinition.MODE_ONCE;
                default -> PatrolDefinition.MODE_LOOP;
            };
            ClientToasts.push(tr("&6Режим маршрута: &f" + patrolMode, "&6Patrol mode: &f" + patrolMode));
        } else if ((key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_X) && pickerMode == PickerMode.PATROL_PATH) {
            if (!patrolPoints.isEmpty()) {
                patrolPoints.remove(patrolPoints.size() - 1);
                ClientToasts.push(tr("&eОтмена последней точки &7(осталось: " + patrolPoints.size() + ")",
                        "&eUndid last waypoint &7(remaining: " + patrolPoints.size() + ")"));
            }
        } else if ((key == GLFW.GLFW_KEY_LEFT_BRACKET || key == GLFW.GLFW_KEY_RIGHT_BRACKET) && pickerMode == PickerMode.PATROL_PATH) {
            patrolWaitSec = Mth.clamp(patrolWaitSec + (key == GLFW.GLFW_KEY_RIGHT_BRACKET ? 1 : -1), 0, 60);
            ClientToasts.push(tr("&6Пауза на новых точках: &f" + patrolWaitSec + "с",
                    "&6Wait on new waypoints: &f" + patrolWaitSec + "s"));
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.screen != null) return;
        event.setCanceled(true);
        double d = event.getScrollDelta();
        long win = mc.getWindow().getWindow();
        if (pickerMode == PickerMode.PATROL_PATH && InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT)) {
            patrolWaitSec = Mth.clamp(patrolWaitSec + (d > 0 ? 1 : -1), 0, 60);
        } else if (!RegionDefinition.CUBOID.equals(shape) && InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT)) {
            sphereRadius = Mth.clamp(sphereRadius + (d > 0 ? 1.0 : -1.0), 1.0, 256.0);
        } else {
            flySpeed = Mth.clamp(flySpeed * (d > 0 ? 1.18 : 0.85), 0.12, 4.0);
        }
    }

    // ── 3D-рендер границ регионов в мире (вызывается из ClientEvents.onRenderLevelStage) ──

    public static void renderWorldBoundaries(PoseStack pose, Vec3 camPos) {
        if (!active && !showWorldBoundaries) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();

        pose.pushPose();
        pose.translate(-camPos.x, -camPos.y, -camPos.z);

        // 1. Существующие регионы сервера в этом измерении
        for (RegionDefinition r : serverRegions) {
            if (!r.matchesWorld(curDim)) continue;
            if (!active && !focusRegionId.isEmpty() && !r.id().equalsIgnoreCase(focusRegionId)) continue;
            float alpha = active ? 0.45f : 0.85f;
            drawRegionShape3d(pose, r.shape(), r.minX(), r.minY(), r.minZ(),
                    r.maxX() + 1.0, r.maxY() + 1.0, r.maxZ() + 1.0,
                    r.centerX(), r.centerY(), r.centerZ(), r.radius(), r.color(), alpha);
        }

        // 2. Активное выделение свободной камеры
        if (active) {
            if (aimPos != null) {
                drawWireBox(pose, aimPos.getX() - 0.01, aimPos.getY() - 0.01, aimPos.getZ() - 0.01,
                        aimPos.getX() + 1.01, aimPos.getY() + 1.01, aimPos.getZ() + 1.01, 0xFF38BDF8, 0.95f);
            }
            if (pickerMode == PickerMode.PATROL_PATH) {
                for (PatrolDefinition pd : serverPatrols) {
                    if (pd.id().equalsIgnoreCase(regionId)) continue;
                    if (!pd.world().isEmpty() && !pd.world().equalsIgnoreCase(curDim)) continue;
                    drawPatrolPath3d(pose, pd.points(), pd.mode(), 0xFF64748B, 0.42f);
                }
                drawPatrolPath3d(pose, patrolPoints, patrolMode, 0xFFF59E0B, 0.95f);
                if (aimPos != null) {
                    double ax = aimPos.getX() + 0.5, ay = aimPos.getY() + 1.0, az = aimPos.getZ() + 0.5;
                    drawCircleRing(pose, ax, ay + 0.05, az, 0.35, 0, 0xFF38BDF8, 0.85f);
                    if (!patrolPoints.isEmpty()) {
                        PatrolDefinition.Waypoint last = patrolPoints.get(patrolPoints.size() - 1);
                        drawLine3d(pose, last.x(), last.y() + 0.45, last.z(), ax, ay + 0.45, az, 0xFF38BDF8, 0.7f);
                    }
                }
            } else if (pickerMode == PickerMode.SCHEMATIC_PASTE) {
                BlockPos base = hasPos1 ? new BlockPos(p1x, p1y, p1z) : aimPos;
                if (base != null) {
                    int sx = (ghostRotDeg == 90 || ghostRotDeg == 270) ? ghostSizeZ : ghostSizeX;
                    int sz = (ghostRotDeg == 90 || ghostRotDeg == 270) ? ghostSizeX : ghostSizeZ;
                    double x1 = base.getX(), y1 = base.getY(), z1 = base.getZ();
                    double x2 = x1 + sx, y2 = y1 + ghostSizeY, z2 = z1 + sz;
                    drawFilledAndWireBox(pose, x1 - 0.02, y1 - 0.02, z1 - 0.02,
                            x1 + 1.02, y1 + 1.02, z1 + 1.02, 0xFFF0B85B, 0.32f, 1.0f);
                    drawFilledAndWireBox(pose, x1, y1, z1, x2, y2, z2, regionColor, 0.16f, 0.95f);
                }
            } else {
                if (hasPos1) {
                    drawFilledAndWireBox(pose, p1x - 0.02, p1y - 0.02, p1z - 0.02,
                            p1x + 1.02, p1y + 1.02, p1z + 1.02, 0xFF4CC38A, 0.35f, 1.0f);
                }
                if (hasPos2) {
                    drawFilledAndWireBox(pose, p2x - 0.02, p2y - 0.02, p2z - 0.02,
                            p2x + 1.02, p2y + 1.02, p2z + 1.02, 0xFFF0B85B, 0.35f, 1.0f);
                }
                if (hasPos1) {
                    int bx2 = hasPos2 ? p2x : (aimPos != null ? aimPos.getX() : p1x);
                    int by2 = hasPos2 ? p2y : (aimPos != null ? aimPos.getY() : p1y);
                    int bz2 = hasPos2 ? p2z : (aimPos != null ? aimPos.getZ() : p1z);
                    double mnX = Math.min(p1x, bx2), mxX = Math.max(p1x, bx2) + 1.0;
                    double mnY = Math.min(p1y, by2), mxY = Math.max(p1y, by2) + 1.0;
                    double mnZ = Math.min(p1z, bz2), mxZ = Math.max(p1z, bz2) + 1.0;
                    double rad = hasPos2 ? sphereRadius : Math.max(1.0, Math.hypot(bx2 - p1x, bz2 - p1z));
                    drawRegionShape3d(pose, shape, mnX, mnY, mnZ, mxX, mxY, mxZ,
                            p1x + 0.5, p1y + 0.5, p1z + 0.5, rad, regionColor, 0.95f);
                }
            }
        }

        pose.popPose();
    }

    private static void drawRegionShape3d(PoseStack pose, String sh,
                                          double x1, double y1, double z1, double x2, double y2, double z2,
                                          double cx, double cy, double cz, double rad, int argb, float lineAlpha) {
        if (RegionDefinition.CUBOID.equals(sh)) {
            drawFilledAndWireBox(pose, x1, y1, z1, x2, y2, z2, argb, 0.14f * lineAlpha, lineAlpha);
        } else if (RegionDefinition.SPHERE.equals(sh)) {
            drawCircleRing(pose, cx, cy, cz, rad, 0, argb, lineAlpha);
            drawCircleRing(pose, cx, cy, cz, rad, 1, argb, lineAlpha);
            drawCircleRing(pose, cx, cy, cz, rad, 2, argb, lineAlpha);
            drawCircleRing(pose, cx, cy + rad * 0.55, cz, rad * 0.835, 0, argb, lineAlpha * 0.65f);
            drawCircleRing(pose, cx, cy - rad * 0.55, cz, rad * 0.835, 0, argb, lineAlpha * 0.65f);
        } else {
            double cMinY = Math.min(y1, y2);
            double cMaxY = Math.max(y1, y2);
            drawCircleRing(pose, cx, cMinY, cz, rad, 0, argb, lineAlpha);
            drawCircleRing(pose, cx, cMaxY, cz, rad, 0, argb, lineAlpha);
            drawCircleRing(pose, cx, (cMinY + cMaxY) * 0.5, cz, rad, 0, argb, lineAlpha * 0.55f);
            // 8 вертикальных рёбер цилиндра
            var mc = Minecraft.getInstance();
            var buf = mc.renderBuffers().bufferSource();
            var lines = buf.getBuffer(RenderType.lines());
            float r = ((argb >> 16) & 0xFF) / 255f;
            float g = ((argb >> 8) & 0xFF) / 255f;
            float b = (argb & 0xFF) / 255f;
            Matrix4f mat = pose.last().pose();
            for (int i = 0; i < 8; i++) {
                double ang = (Math.PI * 2.0 * i) / 8.0;
                float px = (float) (cx + Math.cos(ang) * rad);
                float pz = (float) (cz + Math.sin(ang) * rad);
                lines.vertex(mat, px, (float) cMinY, pz).color(r, g, b, lineAlpha).normal(0, 1, 0).endVertex();
                lines.vertex(mat, px, (float) cMaxY, pz).color(r, g, b, lineAlpha).normal(0, 1, 0).endVertex();
            }
            buf.endBatch(RenderType.lines());
        }
    }

    private static void drawCircleRing(PoseStack pose, double cx, double cy, double cz, double rad,
                                       int plane, int argb, float alpha) {
        var buf = Minecraft.getInstance().renderBuffers().bufferSource();
        var lines = buf.getBuffer(RenderType.lines());
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        Matrix4f mat = pose.last().pose();
        int segs = 40;
        for (int i = 0; i < segs; i++) {
            double a0 = (Math.PI * 2.0 * i) / segs;
            double a1 = (Math.PI * 2.0 * (i + 1)) / segs;
            float x0, y0, z0, x1, y1, z1;
            if (plane == 0) { // XZ
                x0 = (float) (cx + Math.cos(a0) * rad); y0 = (float) cy; z0 = (float) (cz + Math.sin(a0) * rad);
                x1 = (float) (cx + Math.cos(a1) * rad); y1 = (float) cy; z1 = (float) (cz + Math.sin(a1) * rad);
            } else if (plane == 1) { // XY
                x0 = (float) (cx + Math.cos(a0) * rad); y0 = (float) (cy + Math.sin(a0) * rad); z0 = (float) cz;
                x1 = (float) (cx + Math.cos(a1) * rad); y1 = (float) (cy + Math.sin(a1) * rad); z1 = (float) cz;
            } else { // YZ
                x0 = (float) cx; y0 = (float) (cy + Math.sin(a0) * rad); z0 = (float) (cz + Math.cos(a0) * rad);
                x1 = (float) cx; y1 = (float) (cy + Math.sin(a1) * rad); z1 = (float) (cz + Math.cos(a1) * rad);
            }
            lines.vertex(mat, x0, y0, z0).color(r, g, b, alpha).normal(0, 1, 0).endVertex();
            lines.vertex(mat, x1, y1, z1).color(r, g, b, alpha).normal(0, 1, 0).endVertex();
        }
        buf.endBatch(RenderType.lines());
    }

    private static void drawLine3d(PoseStack pose, double x0, double y0, double z0,
                                   double x1, double y1, double z1, int argb, float alpha) {
        var buf = Minecraft.getInstance().renderBuffers().bufferSource();
        var lines = buf.getBuffer(RenderType.lines());
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        Matrix4f mat = pose.last().pose();
        lines.vertex(mat, (float) x0, (float) y0, (float) z0).color(r, g, b, alpha).normal(0, 1, 0).endVertex();
        lines.vertex(mat, (float) x1, (float) y1, (float) z1).color(r, g, b, alpha).normal(0, 1, 0).endVertex();
        buf.endBatch(RenderType.lines());
    }

    private static void drawPatrolPath3d(PoseStack pose, List<PatrolDefinition.Waypoint> pts,
                                         String mode, int argb, float alpha) {
        if (pts == null || pts.isEmpty()) return;
        for (int i = 0; i < pts.size(); i++) {
            PatrolDefinition.Waypoint wp = pts.get(i);
            int ptCol = (i == 0) ? 0xFF22C55E : (i == pts.size() - 1 ? 0xFFF59E0B : argb);
            double r = wp.hasLook() ? 0.34 : 0.26;
            drawFilledAndWireBox(pose,
                    wp.x() - r, wp.y() + 0.02, wp.z() - r,
                    wp.x() + r, wp.y() + (wp.waitTicks() > 0 ? 1.55 : 0.9), wp.z() + r,
                    ptCol, 0.20f * alpha, alpha);
            drawCircleRing(pose, wp.x(), wp.y() + 0.06, wp.z(), r + 0.16, 0, ptCol, alpha * 0.85f);
            if (wp.hasLook()) {
                double yawRad = Math.toRadians(wp.lookYaw());
                double pitchRad = Math.toRadians(wp.lookPitch());
                double lx = -Math.sin(yawRad) * Math.cos(pitchRad);
                double ly = -Math.sin(pitchRad);
                double lz = Math.cos(yawRad) * Math.cos(pitchRad);
                drawLine3d(pose, wp.x(), wp.y() + 1.45, wp.z(),
                        wp.x() + lx * 1.6, wp.y() + 1.45 + ly * 1.6, wp.z() + lz * 1.6,
                        0xFF38BDF8, alpha);
            }
            if (i + 1 < pts.size()) {
                PatrolDefinition.Waypoint next = pts.get(i + 1);
                drawLine3d(pose, wp.x(), wp.y() + 0.45, wp.z(),
                        next.x(), next.y() + 0.45, next.z(), argb, alpha);
                drawSegmentArrow3d(pose, wp.x(), wp.y() + 0.45, wp.z(),
                        next.x(), next.y() + 0.45, next.z(), 0xFFFDE047, alpha);
            }
        }
        if (pts.size() >= 2 && PatrolDefinition.MODE_LOOP.equals(mode)) {
            PatrolDefinition.Waypoint last = pts.get(pts.size() - 1);
            PatrolDefinition.Waypoint first = pts.get(0);
            drawLine3d(pose, last.x(), last.y() + 0.45, last.z(),
                    first.x(), first.y() + 0.45, first.z(), 0xFF22C55E, alpha * 0.75f);
            drawSegmentArrow3d(pose, last.x(), last.y() + 0.45, last.z(),
                    first.x(), first.y() + 0.45, first.z(), 0xFF4ADE80, alpha * 0.8f);
        }
    }

    private static void drawSegmentArrow3d(PoseStack pose, double x0, double y0, double z0,
                                           double x1, double y1, double z1, int argb, float alpha) {
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.2) return;
        double ux = dx / len, uy = dy / len, uz = dz / len;
        // Перпендикуляр в горизонтальной плоскости
        double hLen = Math.hypot(ux, uz);
        double px = hLen > 1.0e-4 ? -uz / hLen : 1.0;
        double pz = hLen > 1.0e-4 ? ux / hLen : 0.0;
        double mx = (x0 + x1) * 0.5, my = (y0 + y1) * 0.5, mz = (z0 + z1) * 0.5;
        double tipX = mx + ux * 0.25, tipY = my + uy * 0.25, tipZ = mz + uz * 0.25;
        double bX = mx - ux * 0.25, bY = my - uy * 0.25, bZ = mz - uz * 0.25;
        drawLine3d(pose, tipX, tipY, tipZ, bX + px * 0.24, bY, bZ + pz * 0.24, argb, alpha);
        drawLine3d(pose, tipX, tipY, tipZ, bX - px * 0.24, bY, bZ - pz * 0.24, argb, alpha);
    }

    private static void drawWireBox(PoseStack pose, double x1, double y1, double z1,
                                    double x2, double y2, double z2, int argb, float alpha) {
        var buf = Minecraft.getInstance().renderBuffers().bufferSource();
        var lines = buf.getBuffer(RenderType.lines());
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        LevelRenderer.renderLineBox(pose, lines, x1, y1, z1, x2, y2, z2, r, g, b, alpha);
        buf.endBatch(RenderType.lines());
    }

    private static void drawFilledAndWireBox(PoseStack pose, double x1, double y1, double z1,
                                             double x2, double y2, double z2, int argb, float fillAlpha, float lineAlpha) {
        float r = ((argb >> 16) & 0xFF) / 255f;
        float g = ((argb >> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        if (fillAlpha > 0.01f) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            Matrix4f m = pose.last().pose();
            float fx1 = (float) x1, fy1 = (float) y1, fz1 = (float) z1;
            float fx2 = (float) x2, fy2 = (float) y2, fz2 = (float) z2;
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            // 6 граней кубоида
            quad(buf, m, fx1, fy1, fz1, fx2, fy1, fz1, fx2, fy1, fz2, fx1, fy1, fz2, r, g, b, fillAlpha);
            quad(buf, m, fx1, fy2, fz1, fx1, fy2, fz2, fx2, fy2, fz2, fx2, fy2, fz1, r, g, b, fillAlpha);
            quad(buf, m, fx1, fy1, fz1, fx1, fy2, fz1, fx2, fy2, fz1, fx2, fy1, fz1, r, g, b, fillAlpha);
            quad(buf, m, fx1, fy1, fz2, fx2, fy1, fz2, fx2, fy2, fz2, fx1, fy2, fz2, r, g, b, fillAlpha);
            quad(buf, m, fx1, fy1, fz1, fx1, fy1, fz2, fx1, fy2, fz2, fx1, fy2, fz1, r, g, b, fillAlpha);
            quad(buf, m, fx2, fy1, fz1, fx2, fy2, fz1, fx2, fy2, fz2, fx2, fy1, fz2, r, g, b, fillAlpha);
            tess.end();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
        drawWireBox(pose, x1, y1, z1, x2, y2, z2, argb, lineAlpha);
    }

    private static void quad(BufferBuilder buf, Matrix4f m,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4,
                             float r, float g, float b, float a) {
        buf.vertex(m, x1, y1, z1).color(r, g, b, a).endVertex();
        buf.vertex(m, x2, y2, z2).color(r, g, b, a).endVertex();
        buf.vertex(m, x3, y3, z3).color(r, g, b, a).endVertex();
        buf.vertex(m, x4, y4, z4).color(r, g, b, a).endVertex();
    }

    // ── NanoVG HUD-панель управления свободной 3D-камерой (вызывается из ClientHud) ──

    public static void renderHudOverlay(GuiGraphics g, Font font, int sw, int sh) {
        if (!active) return;
        int w = Math.min(sw - 20, 440);
        int h = 44;
        int x = (sw - w) / 2;
        int y = 8;

        NanoVgEngine.nvgDropShadow(g, x, y, w, h, 7.0f, 6.0f, 2.0f, 0x88000000);
        NanoVgEngine.nvgFillRoundedGradient(g, x, y, w, h, 7.0f, 0xEE121A2A, 0xEE0C111D, false);
        NanoVgEngine.nvgStrokeRoundedRect(g, x, y, w, h, 7.0f, 1.2f, regionColor, 0xFF38BDF8);

        String posInfo;
        String line1;
        String line3;
        if (pickerMode == PickerMode.PATROL_PATH) {
            double totalDist = 0.0;
            for (int i = 1; i < patrolPoints.size(); i++) {
                var a = patrolPoints.get(i - 1);
                var b = patrolPoints.get(i);
                totalDist += Math.sqrt((b.x() - a.x()) * (b.x() - a.x()) + (b.y() - a.y()) * (b.y() - a.y()) + (b.z() - a.z()) * (b.z() - a.z()));
            }
            if (patrolPoints.size() >= 2 && PatrolDefinition.MODE_LOOP.equals(patrolMode)) {
                var a = patrolPoints.get(patrolPoints.size() - 1);
                var b = patrolPoints.get(0);
                totalDist += Math.sqrt((b.x() - a.x()) * (b.x() - a.x()) + (b.y() - a.y()) * (b.y() - a.y()) + (b.z() - a.z()) * (b.z() - a.z()));
            }
            posInfo = tr("Точек: ", "Points: ") + patrolPoints.size()
                    + String.format(Locale.ROOT, " (%.1fm)", totalDist)
                    + "  |  " + tr("Режим: ", "Mode: ") + patrolMode.toUpperCase(Locale.ROOT)
                    + "  |  " + tr("Пауза: ", "Wait: ") + patrolWaitSec + "s";
            line1 = tr("📍 3D-маршрут патруля [", "📍 Patrol Path [") + regionId + "] · "
                    + tr("Скор.: ", "Speed: ") + String.format(Locale.ROOT, "%.1fx", flySpeed * 2.0);
            line3 = tr("ЛКМ: Точка · Shift+ЛКМ: Пост · ПКМ: Удал. · [/]: Пауза · R: Режим · Enter/F: Готово · Esc: Отмена",
                    "LMB: Point · Shift+LMB: Lookout · RMB: Undo · [/]: Wait · R: Mode · Enter/F: Confirm · Esc: Cancel");
        } else if (pickerMode == PickerMode.SCHEMATIC_PASTE) {
            BlockPos bp = hasPos1 ? new BlockPos(p1x, p1y, p1z) : aimPos;
            String pt = bp != null ? (bp.getX() + " " + bp.getY() + " " + bp.getZ()) : "—";
            posInfo = tr("Точка вставки: ", "Paste target: ") + pt
                    + "  |  " + tr("Габариты: ", "Size: ") + ghostSizeX + "×" + ghostSizeY + "×" + ghostSizeZ
                    + "  |  " + tr("Поворот: ", "Rot: ") + ghostRotDeg + "°";
            line1 = tr("🎥 Вставка схематики [", "🎥 Schematic Placement [") + regionId + "] · "
                    + tr("Скор.: ", "Speed: ") + String.format(Locale.ROOT, "%.1fx", flySpeed * 2.0);
            line3 = tr("WASD/Space/Shift: полёт · ЛКМ: Точка · R: Поворот 90° · Enter/F: Применить · Esc: Отмена",
                    "WASD/Space/Shift: fly · LMB: Target · R: Rotate 90° · Enter/F: Confirm · Esc: Cancel");
        } else if (pickerMode == PickerMode.SCHEMATIC_AREA) {
            String s1 = hasPos1 ? (p1x + " " + p1y + " " + p1z) : "—";
            String s2 = hasPos2 ? (p2x + " " + p2y + " " + p2z) : "—";
            String dims = "";
            if (hasPos1 && hasPos2) {
                int dx = Math.abs(p2x - p1x) + 1;
                int dy = Math.abs(p2y - p1y) + 1;
                int dz = Math.abs(p2z - p1z) + 1;
                dims = " (" + dx + "×" + dy + "×" + dz + " = " + (dx * dy * dz) + ")";
            }
            posInfo = "POS1: " + s1 + "  |  POS2: " + s2 + dims;
            line1 = tr("🎥 Область схематики [", "🎥 Schematic Area [") + regionId + "] · "
                    + tr("Скор.: ", "Speed: ") + String.format(Locale.ROOT, "%.1fx", flySpeed * 2.0);
            line3 = tr("WASD/Space/Shift: полёт · ЛКМ: Угол 1 · ПКМ: Угол 2 · Enter/F: Применить · Esc: Отмена",
                    "WASD/Space/Shift: fly · LMB: Corner 1 · RMB: Corner 2 · Enter/F: Confirm · Esc: Cancel");
        } else {
            if (RegionDefinition.CUBOID.equals(shape)) {
                String s1 = hasPos1 ? (p1x + " " + p1y + " " + p1z) : "—";
                String s2 = hasPos2 ? (p2x + " " + p2y + " " + p2z) : "—";
                String dims = (hasPos1 && hasPos2)
                        ? (" (" + (Math.abs(p2x - p1x) + 1) + "×" + (Math.abs(p2y - p1y) + 1) + "×" + (Math.abs(p2z - p1z) + 1) + ")")
                        : "";
                posInfo = "POS1: " + s1 + "  |  POS2: " + s2 + dims;
            } else {
                String c = hasPos1 ? (p1x + " " + p1y + " " + p1z) : "—";
                posInfo = tr("Центр: ", "Center: ") + c + "  |  R: " + String.format(Locale.ROOT, "%.1f", sphereRadius)
                        + (RegionDefinition.CYLINDER.equals(shape) ? ("  |  Y: " + cylMinY + ".." + cylMaxY) : "");
            }
            line1 = tr("🎥 3D-камера региона [", "🎥 Region Free-Cam [") + regionId + "] · " + shape.toUpperCase(Locale.ROOT)
                    + " · " + tr("Скор.: ", "Speed: ") + String.format(Locale.ROOT, "%.1fx", flySpeed * 2.0);
            line3 = tr("WASD/Space/Shift: полёт · ЛКМ: Точка 1 · ПКМ: Точка 2 · Q: форма · Enter/F: Применить · Esc: Отмена",
                    "WASD/Space/Shift: fly · LMB: Pos1 · RMB: Pos2 · Q: shape · Enter/F: Confirm · Esc: Cancel");
        }

        g.drawString(font, trimWidth(font, line1, w - 16), x + 8, y + 6, 0xFFF0B85B, false);
        g.drawString(font, trimWidth(font, posInfo, w - 16), x + 8, y + 18, 0xFFE8EDF5, false);
        g.drawString(font, trimWidth(font, line3, w - 16), x + 8, y + 31, 0xFF8A96AA, false);

        // Прицел свободной камеры по центру экрана
        int cx = sw / 2, cy = sh / 2;
        g.fill(cx - 5, cy, cx + 6, cy + 1, 0xCCFFFFFF);
        g.fill(cx, cy - 5, cx + 1, cy + 6, 0xCCFFFFFF);
    }

    private static String tr(String ru, String en) {
        return "en".equalsIgnoreCase(Messages.language()) ? en : ru;
    }

    private static String trimWidth(Font font, String s, int maxW) {
        if (s == null || font.width(s) <= maxW) return s == null ? "" : s;
        int ew = font.width("…");
        int end = s.length();
        while (end > 0 && font.width(s.substring(0, end)) + ew > maxW) end--;
        return end <= 0 ? "…" : s.substring(0, end) + "…";
    }
}
