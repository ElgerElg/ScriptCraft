package com.scriptcraft.world;

import com.scriptcraft.lang.Feedback;
import com.scriptcraft.mixin.ChunkMapAccessor;
import com.scriptcraft.registry.ScriptBlock;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Плавный ванильный пересчёт освещения чанков (полный аналог снятия/возврата потолка через WorldEdit,
 * но без изменения блоков, без подвисаний сервера и без переполнения 1000-задачного батча
 * {@link ThreadedLevelLightEngine}):
 * <ul>
 *   <li>перестраивает {@code ChunkSkyLightSources} по актуальным свойствам {@link ScriptBlock};</li>
 *   <li>находит в {@link DataLayer} неба все клетки ниже крыши ({@code y < lowestSourceY}) с залипшим
 *       {@code SkyLight > 0} (включая случаи, когда сам блок потолка уже имел {@code sky = 0}, из-за чего
 *       ванильный {@code removeSourcesBelow} останавливался на первой итерации!) и прогоняет их через
 *       {@code lightEngine.checkBlock()}, вычищая залипший {@code 15 sky} и восстанавливая реальный свет из окон;</li>
 *   <li>обновляет все {@link ScriptBlock} и источники света в чанке, ждёт полного прохождения всех 1000-задачных
 *       батчей потока освещения, помечает чанки на сохранение в {@code .mca} и рассылает {@link ClientboundLightUpdatePacket}.</li>
 * </ul>
 * Используется командой {@code /sc relight [радиус|all]} и автоматически при {@code /sc reload} / {@code /sc reload resources}.
 */
public final class ChunkRelighter {
    private static final int BATCH_CAPACITY = 900;

    private static final class RelightJob {
        final ServerLevel level;
        final Deque<ChunkPos> pending;
        final List<ChunkPos> processed = new ArrayList<>();
        @Nullable final CommandSourceStack feedback;
        final boolean autoSilent;
        final long startNs = System.nanoTime();
        int waitBatches = 0;
        int drainStableTicks = 0;

        RelightJob(ServerLevel level, Collection<ChunkPos> chunks, @Nullable CommandSourceStack feedback, boolean autoSilent) {
            this.level = level;
            this.pending = new ArrayDeque<>(chunks);
            this.feedback = feedback;
            this.autoSilent = autoSilent;
        }
    }

    private static final List<RelightJob> JOBS = new ArrayList<>();

    private ChunkRelighter() {
    }

    public static void clear() {
        JOBS.clear();
    }

    /** Запускает пересчёт освещения для указанного списка чанков. */
    public static int relightChunks(ServerLevel level, Collection<LevelChunk> chunks, @Nullable CommandSourceStack feedback) {
        if (level == null || chunks == null || chunks.isEmpty()) {
            if (feedback != null) {
                Feedback.fail(feedback, "relight.none");
            }
            return 0;
        }
        ScriptBlock.invalidateAllCaches();
        Set<ChunkPos> unique = new LinkedHashSet<>(chunks.size());
        for (LevelChunk lc : chunks) {
            if (lc != null) {
                unique.add(lc.getPos());
            }
        }
        if (unique.isEmpty()) {
            if (feedback != null) {
                Feedback.fail(feedback, "relight.none");
            }
            return 0;
        }
        if (feedback != null) {
            Feedback.ok(feedback, "relight.start", unique.size());
        }
        JOBS.add(new RelightJob(level, unique, feedback, false));
        return unique.size();
    }

    /**
     * Автоматический тихий пересчёт всех загруженных чанков, содержащих {@link ScriptBlock},
     * при {@code /sc reload} и {@code /sc reload resources} (с дедупликацией повторных вызовов).
     */
    public static void relightLoadedScriptChunks(@Nullable MinecraftServer server) {
        if (server == null) {
            return;
        }
        ScriptBlock.invalidateAllCaches();
        for (ServerLevel level : server.getAllLevels()) {
            ServerChunkCache chunkSource = level.getChunkSource();
            if (!(chunkSource.chunkMap instanceof ChunkMapAccessor acc)) {
                continue;
            }
            List<ChunkPos> withScriptBlocks = new ArrayList<>();
            for (ChunkHolder holder : acc.scriptcraft$getChunks()) {
                LevelChunk lc = holder.getFullChunk();
                if (lc != null && hasScriptBlocks(lc)) {
                    withScriptBlocks.add(lc.getPos());
                }
            }
            if (withScriptBlocks.isEmpty()) {
                continue;
            }
            JOBS.removeIf(j -> j.autoSilent && j.level == level);
            JOBS.add(new RelightJob(level, withScriptBlocks, null, true));
        }
    }

    private static boolean hasScriptBlocks(LevelChunk chunk) {
        for (LevelChunkSection sec : chunk.getSections()) {
            if (sec != null && !sec.hasOnlyAir() && sec.maybeHas(ChunkRelighter::isScriptBlockState)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isScriptBlockState(BlockState state) {
        return state.getBlock() instanceof ScriptBlock;
    }

    private static boolean isScriptOrLightState(BlockState state) {
        return state.getBlock() instanceof ScriptBlock || state.getLightEmission() > 0;
    }

    /** Вызывается каждый серверный тик из {@link com.scriptcraft.event.ServerEvents#onServerTick}. */
    public static void tick(@Nullable MinecraftServer server) {
        if (server == null || JOBS.isEmpty()) {
            return;
        }
        RelightJob job = JOBS.get(0);
        ServerLevel level = job.level;
        ServerChunkCache chunkSource = level.getChunkSource();
        ThreadedLevelLightEngine lightEngine = chunkSource.getLightEngine();

        // Даём потоку освещения докрутить все 1000-задачные батчи от предыдущего чанка
        if (job.waitBatches > 0) {
            job.waitBatches--;
            lightEngine.tryScheduleUpdate();
            return;
        }

        if (!job.pending.isEmpty()) {
            if (lightEngine.hasLightWork()) {
                lightEngine.tryScheduleUpdate();
                return;
            }
            int queuedChecks = 0;
            int chunksThisTick = 0;
            while (!job.pending.isEmpty() && (chunksThisTick == 0 || (chunksThisTick < 2 && queuedChecks < 450))) {
                ChunkPos cp = job.pending.pollFirst();
                LevelChunk chunk = chunkSource.getChunkNow(cp.x, cp.z);
                if (chunk == null) {
                    continue;
                }
                queuedChecks += processChunk(level, chunk, lightEngine);
                job.processed.add(cp);
                chunksThisTick++;
            }
            if (queuedChecks > 0) {
                lightEngine.tryScheduleUpdate();
                // ThreadedLevelLightEngine.runUpdate() снимает по 1000 задач за вызов — ждём нужное число проходов
                job.waitBatches = Math.max(0, (queuedChecks - 1) / BATCH_CAPACITY);
            }
            job.drainStableTicks = 0;
            return;
        }

        // Все чанки обработаны — дожидаемся тишины потока освещения, сохраняем и отправляем клиентам
        if (lightEngine.hasLightWork()) {
            job.drainStableTicks = 0;
            lightEngine.tryScheduleUpdate();
            return;
        }
        if (++job.drainStableTicks < 2) {
            return;
        }

        int synced = 0;
        for (ChunkPos cp : job.processed) {
            LevelChunk lc = chunkSource.getChunkNow(cp.x, cp.z);
            if (lc == null) {
                continue;
            }
            lc.setLightCorrect(true);
            lc.setUnsaved(true);
            ClientboundLightUpdatePacket pkt = new ClientboundLightUpdatePacket(cp, lightEngine, null, null);
            for (ServerPlayer sp : chunkSource.chunkMap.getPlayers(cp, false)) {
                sp.connection.send(pkt);
            }
            synced++;
        }
        if (job.feedback != null) {
            long ms = Math.max(1L, (System.nanoTime() - job.startNs) / 1_000_000L);
            Feedback.ok(job.feedback, "relight.done", synced, ms);
        }
        JOBS.remove(0);
    }

    private static int processChunk(ServerLevel level, LevelChunk chunk, ThreadedLevelLightEngine lightEngine) {
        ChunkPos cp = chunk.getPos();
        int baseX = cp.getMinBlockX();
        int baseZ = cp.getMinBlockZ();
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight() - 1;
        int checks = 0;

        // 1. Полностью перестраиваем карту перекрытия неба (ChunkSkyLightSources) по актуальным свойствам ScriptBlock
        chunk.setLightCorrect(false);
        chunk.initializeLightSources();

        int[] colLowestY = new int[256];
        int maxLowestY = minY;
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int ly = chunk.getSkyLightSources().getLowestSourceY(lx, lz);
                colLowestY[(lz << 4) | lx] = ly;
                if (ly > maxLowestY) {
                    maxLowestY = ly;
                }
            }
        }

        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        LayerLightEventListener skyListener = lightEngine.getLayerListener(LightLayer.SKY);
        LevelChunkSection[] secs = chunk.getSections();

        // 2. Прямое сканирование секций DataLayer неба:
        //    - ниже крыши (wy < colLowestY): любая клетка с залипшим SkyLight > 0 отправляется в checkBlock()
        //      (чинит даже ситуации, где сам блок потолка уже имел sky=0, а воздух под ним застрял на 15 sky!)
        //    - выше крыши (wy >= colLowestY): клетка с неполным SkyLight < 15 восстанавливает небо 15
        for (int si = 0; si < secs.length; si++) {
            int secY = level.getSectionYFromSectionIndex(si);
            int secBaseY = secY << 4;
            LevelChunkSection sec = secs[si];
            boolean checkScriptOrLight = sec != null && !sec.hasOnlyAir() && sec.maybeHas(ChunkRelighter::isScriptOrLightState);
            DataLayer skyData = skyListener.getDataLayerData(SectionPos.of(cp, secY));
            boolean hasSkyData = skyData != null && !skyData.isEmpty();
            boolean sectionBelowAnyRoof = secBaseY < maxLowestY;

            if (!checkScriptOrLight && (!hasSkyData || !sectionBelowAnyRoof)) {
                continue;
            }

            for (int ly = 0; ly < 16; ly++) {
                int wy = secBaseY + ly;
                if (wy < minY || wy > maxY) continue;
                for (int lz = 0; lz < 16; lz++) {
                    int wz = baseZ + lz;
                    int rowIdx = lz << 4;
                    for (int lx = 0; lx < 16; lx++) {
                        int lowestY = colLowestY[rowIdx | lx];
                        boolean needCheck = false;
                        if (hasSkyData) {
                            int sky = skyData.get(lx, ly, lz);
                            if (wy < lowestY) {
                                if (sky > 0) {
                                    needCheck = true;
                                }
                            } else if (sky < 15) {
                                needCheck = true;
                            }
                        }
                        if (!needCheck && checkScriptOrLight) {
                            BlockState st = sec.getBlockState(lx, ly, lz);
                            if (st.getBlock() instanceof ScriptBlock || st.getLightEmission() > 0) {
                                needCheck = true;
                            }
                        }
                        if (needCheck) {
                            mpos.set(baseX + lx, wy, wz);
                            lightEngine.checkBlock(mpos);
                            checks++;
                        }
                    }
                }
            }
        }

        // 3. Граничная проверка верхней точки крыши каждой колонки (если skyData секции был null, но крыша появилась/исчезла)
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int lowestY = colLowestY[(lz << 4) | lx];
                if (lowestY > minY && lowestY <= maxY) {
                    mpos.set(baseX + lx, lowestY - 1, baseZ + lz);
                    lightEngine.checkBlock(mpos);
                    checks++;
                }
            }
        }

        return checks;
    }
}
