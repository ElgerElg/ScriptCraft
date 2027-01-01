package com.scriptcraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.scriptcraft.client.ClientPiPCameraEngine;
import com.scriptcraft.client.PiPLevelRendererBridge;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Constructor;
import java.util.Comparator;
import java.util.IdentityHashMap;

/**
 * Глубокая оптимизация внеэкранного PiP-рендера камер и зеркал (v1.5.7):
 * 1) На ванильном Forge полностью перехватывает {@code setupRender} во время PiP, не трогая
 *    {@code renderChunkStorage}, {@code prevCamX/Y/Z} и фоновые потоки пересборки графа чанков
 *    (устраняет 30–60 фоновых аллокаций RenderChunkStorage/сек, статтеры и пропадание комнат за стеной зеркала).
 * 2) Отбирает скомпилированные секции чанков напрямую из {@link ViewArea} в локальном радиусе PiP-камеры
 *    по точной пирамиде отсечения (включая off-axis frustum зеркала) с сортировкой от ближних к дальним (Early-Z).
 * 3) Пропускает {@code compileChunks} и {@code renderClouds} внутри PiP-кадра.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererPiPMixin implements PiPLevelRendererBridge {
    @Shadow
    @Final
    private ObjectArrayList<Object> renderChunksInFrustum;

    @Shadow
    @Nullable
    private ViewArea viewArea;

    @Shadow
    @Nullable
    private ClientLevel level;

    @Unique
    private static volatile boolean scriptcraft$ctorChecked = false;
    @Unique
    @Nullable
    private static Constructor<?> scriptcraft$renderChunkInfoCtor = null;
    @Unique
    private static volatile int scriptcraft$externalRendererState = -1; // -1 unknown, 0 vanilla, 1 sodium-like

    @Unique
    private final ObjectArrayList<Object> scriptcraft$savedMainChunks = new ObjectArrayList<>(512);
    @Unique
    private final ObjectArrayList<ChunkRenderDispatcher.RenderChunk> scriptcraft$pipMatchedChunks = new ObjectArrayList<>(128);
    @Unique
    private final IdentityHashMap<ChunkRenderDispatcher.RenderChunk, Object> scriptcraft$pipInfoCache = new IdentityHashMap<>(512);
    @Unique
    @Nullable
    private ViewArea scriptcraft$cachedViewArea = null;
    @Unique
    private final BlockPos.MutableBlockPos scriptcraft$tmpPos = new BlockPos.MutableBlockPos();
    @Unique
    private boolean scriptcraft$hasSavedMainChunks = false;

    @Unique
    private static boolean scriptcraft$isExternalChunkRenderer() {
        int s = scriptcraft$externalRendererState;
        if (s >= 0) {
            return s == 1;
        }
        boolean ext = false;
        try {
            ModList mods = ModList.get();
            if (mods != null) {
                ext = mods.isLoaded("embeddium")
                        || mods.isLoaded("rubidium")
                        || mods.isLoaded("sodium")
                        || mods.isLoaded("magnesium");
            }
        } catch (Throwable ignored) {
        }
        scriptcraft$externalRendererState = ext ? 1 : 0;
        return ext;
    }

    @Unique
    @Nullable
    private static Constructor<?> scriptcraft$getRenderChunkInfoCtor() {
        if (scriptcraft$ctorChecked) {
            return scriptcraft$renderChunkInfoCtor;
        }
        scriptcraft$ctorChecked = true;
        for (Class<?> inner : LevelRenderer.class.getDeclaredClasses()) {
            try {
                Constructor<?> c = inner.getDeclaredConstructor(
                        ChunkRenderDispatcher.RenderChunk.class, Direction.class, int.class);
                c.setAccessible(true);
                scriptcraft$renderChunkInfoCtor = c;
                return c;
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    @Override
    public void scriptcraft$restorePiPChunks() {
        if (!this.scriptcraft$hasSavedMainChunks) {
            return;
        }
        this.renderChunksInFrustum.clear();
        this.renderChunksInFrustum.addAll(this.scriptcraft$savedMainChunks);
        this.scriptcraft$savedMainChunks.clear();
        this.scriptcraft$hasSavedMainChunks = false;
    }

    @Inject(
            method = "setupRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;ZZ)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void scriptcraft$fastPiPSetupRender(Camera camera, Frustum frustum, boolean hasCapturedFrustum,
                                                boolean isSpectator, CallbackInfo ci) {
        if (!ClientPiPCameraEngine.isRenderingPiP()) {
            if (this.scriptcraft$hasSavedMainChunks) {
                this.scriptcraft$restorePiPChunks();
            }
            return;
        }
        if (scriptcraft$isExternalChunkRenderer() || this.viewArea == null || this.level == null) {
            return;
        }
        Constructor<?> ctor = scriptcraft$getRenderChunkInfoCtor();
        if (ctor == null || !(this.viewArea instanceof ViewAreaAccessor va)) {
            return;
        }

        if (this.scriptcraft$cachedViewArea != this.viewArea) {
            this.scriptcraft$pipInfoCache.clear();
            this.scriptcraft$cachedViewArea = this.viewArea;
        }

        if (!this.scriptcraft$hasSavedMainChunks) {
            this.scriptcraft$savedMainChunks.clear();
            this.scriptcraft$savedMainChunks.addAll(this.renderChunksInFrustum);
            this.scriptcraft$hasSavedMainChunks = true;
        }
        this.renderChunksInFrustum.clear();
        this.scriptcraft$pipMatchedChunks.clear();

        Vec3 camPos = camera.getPosition();
        double camX = camPos.x;
        double camY = camPos.y;
        double camZ = camPos.z;

        float distLimit = Math.max(24.0f, ClientPiPCameraEngine.activeRenderDistance());
        int radSec = Mth.ceil(distLimit / 16.0f) + 1;
        double maxDist = distLimit + 14.0;
        double maxDistSq = maxDist * maxDist;

        int camSecX = Mth.floor(camX) >> 4;
        int camSecY = Mth.floor(camY) >> 4;
        int camSecZ = Mth.floor(camZ) >> 4;

        int minSecY = Math.max(this.level.getMinBuildHeight() >> 4, camSecY - radSec);
        int maxSecY = Math.min((this.level.getMaxBuildHeight() - 1) >> 4, camSecY + radSec);

        BlockPos.MutableBlockPos pos = this.scriptcraft$tmpPos;
        for (int sx = camSecX - radSec; sx <= camSecX + radSec; sx++) {
            int wx = sx << 4;
            double dcx = (wx + 8.0) - camX;
            double dcxSq = dcx * dcx;
            if (dcxSq > maxDistSq) continue;

            for (int sz = camSecZ - radSec; sz <= camSecZ + radSec; sz++) {
                int wz = sz << 4;
                double dcz = (wz + 8.0) - camZ;
                double horizSq = dcxSq + dcz * dcz;
                if (horizSq > maxDistSq) continue;

                for (int sy = minSecY; sy <= maxSecY; sy++) {
                    int wy = sy << 4;
                    double dcy = (wy + 8.0) - camY;
                    if (horizSq + dcy * dcy > maxDistSq) continue;

                    pos.set(wx, wy, wz);
                    ChunkRenderDispatcher.RenderChunk chunk = va.scriptcraft$getRenderChunkAt(pos);
                    if (chunk == null) continue;
                    BlockPos origin = chunk.getOrigin();
                    if (origin.getX() != wx || origin.getY() != wy || origin.getZ() != wz) {
                        continue;
                    }
                    ChunkRenderDispatcher.CompiledChunk compiled = chunk.getCompiledChunk();
                    if (compiled.hasNoRenderableLayers() && compiled.getRenderableBlockEntities().isEmpty()) {
                        continue;
                    }
                    if (!frustum.isVisible(chunk.getBoundingBox())) {
                        continue;
                    }
                    this.scriptcraft$pipMatchedChunks.add(chunk);
                }
            }
        }

        if (this.scriptcraft$pipMatchedChunks.size() > 1) {
            this.scriptcraft$pipMatchedChunks.sort(Comparator.comparingDouble(c -> {
                BlockPos o = c.getOrigin();
                double dx = (o.getX() + 8.0) - camX;
                double dy = (o.getY() + 8.0) - camY;
                double dz = (o.getZ() + 8.0) - camZ;
                return dx * dx + dy * dy + dz * dz;
            }));
        }

        for (int i = 0; i < this.scriptcraft$pipMatchedChunks.size(); i++) {
            ChunkRenderDispatcher.RenderChunk chunk = this.scriptcraft$pipMatchedChunks.get(i);
            Object info = this.scriptcraft$pipInfoCache.get(chunk);
            if (info == null) {
                try {
                    info = ctor.newInstance(chunk, null, 0);
                    this.scriptcraft$pipInfoCache.put(chunk, info);
                } catch (Throwable ignored) {
                    continue;
                }
            }
            this.renderChunksInFrustum.add(info);
        }
        this.scriptcraft$pipMatchedChunks.clear();
        ci.cancel();
    }

    @Inject(
            method = "compileChunks(Lnet/minecraft/client/Camera;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void scriptcraft$skipCompileChunksDuringPiP(Camera camera, CallbackInfo ci) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            ci.cancel();
        }
    }

    @Inject(
            method = "renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0
    )
    private void scriptcraft$skipCloudsDuringPiP(PoseStack poseStack, Matrix4f projectionMatrix, float partialTick,
                                                 double camX, double camY, double camZ, CallbackInfo ci) {
        if (ClientPiPCameraEngine.isRenderingPiP()) {
            ci.cancel();
        }
    }
}
