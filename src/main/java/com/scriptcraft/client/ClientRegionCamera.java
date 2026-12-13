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
import com.scriptcraft.script.parser.RegionDefinition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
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
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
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

    // ── Синхронизированные регионы мира для 3D-визуализации ───────────────────
    private static List<RegionDefinition> serverRegions = List.of();
    private static boolean showWorldBoundaries = false;
    private static String focusRegionId = "";

    // ── Состояние свободной 3D-камеры выделения ──────────────────────────────
    private static boolean active = false;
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

    /** Запускает свободную 3D-камеру из Редактора Studio (без команд и без палок!). */
    public static void startPicker(String id, String initialShape, int colorArgb,
                                   @Nullable int[] initPos1, @Nullable int[] initPos2,
                                   double initRadius, int initMinY, int initMaxY,
                                   PickCallback cb) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) return;

        regionId = id == null || id.isBlank() ? "region" : id;
        shape = RegionDefinition.normalizeShape(initialShape);
        regionColor = colorArgb != 0 ? colorArgb : 0xFF38BDF8;
        callback = cb;

        hasPos1 = initPos1 != null && initPos1.length == 3;
        if (hasPos1) {
            p1x = initPos1[0]; p1y = initPos1[1]; p1z = initPos1[2];
        }
        hasPos2 = initPos2 != null && initPos2.length == 3;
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
        ClientToasts.push(tr("&b3D-камера региона активна! &7WASD+Space/Shift — полёт, ЛКМ/ПКМ — точки, Enter — применить",
                "&bRegion Free-Cam active! &7WASD+Space/Shift fly, LMB/RMB pick points, Enter confirm"));
    }

    public static void finish(boolean confirm) {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        PickResult result = null;
        if (confirm && hasPos1 && mc != null && mc.level != null) {
            String dim = mc.level.dimension().location().toString();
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
        stopCameraInternal();
        PickCallback cb = callback;
        callback = null;
        if (cb != null) {
            cb.onComplete(result);
        }
        // Автоматически возвращаем игрока обратно в Studio прямо на редактор региона!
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
        serverRegions = List.of();
        showWorldBoundaries = false;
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
        if (!active) return;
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

    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!active) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.screen != null) return;
        BlockPos hit = raycastTarget(mc);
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
        if (mc == null || mc.screen != null) return;
        int key = event.getKey();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            finish(false);
        } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_F) {
            if (!hasPos1) {
                ClientToasts.push(tr("&cСначала поставьте хотя бы Точку 1 (ЛКМ)!", "&cPick at least Point 1 (LMB) first!"));
            } else {
                finish(true);
            }
        } else if (key == GLFW.GLFW_KEY_Q) {
            shape = switch (shape) {
                case RegionDefinition.CUBOID -> RegionDefinition.SPHERE;
                case RegionDefinition.SPHERE -> RegionDefinition.CYLINDER;
                default -> RegionDefinition.CUBOID;
            };
            ClientToasts.push(tr("&bФорма региона: &e" + shape, "&bRegion shape: &e" + shape));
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
        if (!RegionDefinition.CUBOID.equals(shape) && InputConstants.isKeyDown(win, GLFW.GLFW_KEY_LEFT_SHIFT)) {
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

        String line1 = tr("🎥 3D-камера региона [", "🎥 Region Free-Cam [") + regionId + "] · " + shape.toUpperCase(Locale.ROOT)
                + " · " + tr("Скор.: ", "Speed: ") + String.format(Locale.ROOT, "%.1fx", flySpeed * 2.0);
        String line3 = tr("WASD/Space/Shift: полёт · ЛКМ: Точка 1 · ПКМ: Точка 2 · Q: форма · Enter/F: Применить · Esc: Отмена",
                "WASD/Space/Shift: fly · LMB: Pos1 · RMB: Pos2 · Q: shape · Enter/F: Confirm · Esc: Cancel");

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
