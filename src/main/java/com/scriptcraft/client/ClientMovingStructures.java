package com.scriptcraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.scriptcraft.network.MovingStructurePacket;
import com.scriptcraft.world.MovingStructureManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Клиентский рендерер плавных движущихся конструкций (двери, гермозатворы, лифты, платформы) с субтиковой интерполяцией 60+ FPS.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientMovingStructures {
    private record Cell(int rx, int ry, int rz, BlockState state) {
    }

    private static final class ClientStruct {
        final String dimension;
        final List<Cell> cells;
        double startX, startY, startZ, targetX, targetY, targetZ;
        float startRotX, startRotY, startRotZ, targetRotX, targetRotY, targetRotZ;
        long startNs;
        float durSec;
        String easing = "smooth";
        boolean moving;

        ClientStruct(String dim, List<Cell> cells) {
            this.dimension = dim;
            this.cells = cells;
        }
    }

    private static final Map<String, ClientStruct> STRUCTURES = new ConcurrentHashMap<>();

    private ClientMovingStructures() {
    }

    public static void reset() {
        STRUCTURES.clear();
    }

    public static void onPacket(MovingStructurePacket p) {
        if (p == null) return;
        if (p.action() == MovingStructurePacket.REMOVE) {
            STRUCTURES.remove(p.id());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (p.action() == MovingStructurePacket.CREATE) {
            if (mc == null || mc.level == null) return;
            var blockLookup = mc.level.holderLookup(Registries.BLOCK);
            List<Cell> cells = new ArrayList<>(p.blockStates().size());
            for (int i = 0; i < p.blockStates().size(); i++) {
                BlockState st = NbtUtils.readBlockState(blockLookup, p.blockStates().get(i));
                cells.add(new Cell(p.relCoords()[i * 3], p.relCoords()[i * 3 + 1], p.relCoords()[i * 3 + 2], st));
            }
            ClientStruct cs = new ClientStruct(p.dimension(), cells);
            applyState(cs, p);
            STRUCTURES.put(p.id(), cs);
        } else if (p.action() == MovingStructurePacket.UPDATE) {
            ClientStruct cs = STRUCTURES.get(p.id());
            if (cs != null) applyState(cs, p);
        }
    }

    private static void applyState(ClientStruct cs, MovingStructurePacket p) {
        cs.startX = p.curX(); cs.startY = p.curY(); cs.startZ = p.curZ();
        cs.targetX = p.targetX(); cs.targetY = p.targetY(); cs.targetZ = p.targetZ();
        cs.startRotX = p.curRotX(); cs.startRotY = p.curRotY(); cs.startRotZ = p.curRotZ();
        cs.targetRotX = p.targetRotX(); cs.targetRotY = p.targetRotY(); cs.targetRotZ = p.targetRotZ();
        cs.startNs = System.nanoTime();
        cs.durSec = Math.max(0.05f, p.durationTicks() / 20.0f);
        cs.easing = p.easing();
        cs.moving = p.moving();
    }

    public static void renderWorld(PoseStack pose, Vec3 camPos) {
        if (STRUCTURES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        String curDim = mc.level.dimension().location().toString();
        BlockRenderDispatcher brd = mc.getBlockRenderer();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        long now = System.nanoTime();

        for (ClientStruct cs : STRUCTURES.values()) {
            if (!curDim.equalsIgnoreCase(cs.dimension)) continue;
            float rawT = cs.moving ? Mth.clamp(((now - cs.startNs) * 1e-9f) / cs.durSec, 0f, 1f) : 1f;
            float t = MovingStructureManager.ease(cs.easing, rawT);
            double wx = Mth.lerp(t, cs.startX, cs.targetX);
            double wy = Mth.lerp(t, cs.startY, cs.targetY);
            double wz = Mth.lerp(t, cs.startZ, cs.targetZ);
            float rx = Mth.lerp(t, cs.startRotX, cs.targetRotX);
            float ry = Mth.lerp(t, cs.startRotY, cs.targetRotY);
            float rz = Mth.lerp(t, cs.startRotZ, cs.targetRotZ);

            pose.pushPose();
            pose.translate(wx - camPos.x + 0.5, wy - camPos.y, wz - camPos.z + 0.5);
            if (ry != 0f) pose.mulPose(Axis.YP.rotationDegrees(ry));
            if (rx != 0f) pose.mulPose(Axis.XP.rotationDegrees(rx));
            if (rz != 0f) pose.mulPose(Axis.ZP.rotationDegrees(rz));
            pose.translate(-0.5, 0.0, -0.5);

            for (Cell c : cs.cells) {
                pose.pushPose();
                pose.translate(c.rx, c.ry, c.rz);
                int lit = LightTexture.FULL_BRIGHT;
                try {
                    net.minecraft.core.BlockPos litPos = net.minecraft.core.BlockPos.containing(wx + c.rx + 0.5, wy + c.ry + 0.5, wz + c.rz + 0.5);
                    lit = net.minecraft.client.renderer.LevelRenderer.getLightColor(mc.level, litPos);
                } catch (Throwable ignored) {
                }
                try {
                    brd.renderSingleBlock(c.state, pose, buffers, lit, OverlayTexture.NO_OVERLAY);
                } catch (Throwable ignored) {
                }
                pose.popPose();
            }
            pose.popPose();
        }
        buffers.endBatch();
    }
}
