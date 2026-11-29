package com.scriptcraft.script;

import com.scriptcraft.config.ScriptCraftConfig;
import com.scriptcraft.script.variables.VariableStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Профайлер выполнения скриптов + сборщик живой телеметрии сервера для вкладки Studio Profiler.
 * При выключении проверка одного volatile boolean практически бесплатна.
 * Собирает общую статистику (вызовы, среднее, макс), скользящее окно за 20 тиков и историю MSPT за 40 секунд.
 */
public final class ScriptProfiler {
    public static final int HISTORY_LEN = 40;

    public record ServerMetrics(
            float tps,
            int ramUsedMb,
            int ramAllocMb,
            int ramMaxMb,
            int cpuCores,
            float processCpuPct,
            float systemCpuPct,
            long uptimeSec,
            String javaVer,
            int onlinePlayers,
            int maxPlayers,
            int worldsCount,
            int loadedChunks,
            int worldEntities,
            int activeScripts,
            int disabledScripts,
            int commandsCount,
            int variablesCount,
            int customBlocks,
            int customItems,
            int geoEntities,
            int errorsCount,
            float[] msptHistory
    ) {
        public static ServerMetrics empty() {
            return new ServerMetrics(20f, 0, 0, 0, 1, -1f, -1f, 0L, "17",
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, new float[HISTORY_LEN]);
        }
    }

    public record Snapshot(
            boolean enabled,
            float serverMspt,
            float scriptTickMs,
            ServerMetrics metrics,
            List<Row> rows
    ) {
    }

    public record Row(
            String script,
            String section,
            long calls,
            float totalMs,
            float avgMs,
            float maxMs,
            float lastMs,
            long recentCalls,
            float recentMsPerSec
    ) {
    }

    private static final class Bucket {
        final String script;
        final String section;
        long calls;
        long totalNanos;
        long maxNanos;
        long lastNanos;
        final long[] ringNanos = new long[20];
        final long[] ringCalls = new long[20];
        int lastTick = -1;

        Bucket(String script, String section) {
            this.script = script;
            this.section = section;
        }

        synchronized void record(int tick, long nanos) {
            calls++;
            totalNanos += nanos;
            if (nanos > maxNanos) {
                maxNanos = nanos;
            }
            lastNanos = nanos;
            int slot = Math.floorMod(tick, 20);
            if (lastTick != tick) {
                if (lastTick >= 0) {
                    int gap = Math.min(20, Math.max(0, tick - lastTick));
                    for (int i = 1; i <= gap; i++) {
                        int s = Math.floorMod(lastTick + i, 20);
                        ringNanos[s] = 0L;
                        ringCalls[s] = 0L;
                    }
                } else {
                    ringNanos[slot] = 0L;
                    ringCalls[slot] = 0L;
                }
                lastTick = tick;
            }
            ringNanos[slot] += nanos;
            ringCalls[slot] += 1L;
        }

        synchronized Row toRow(int currentTick) {
            long rNanos = 0L;
            long rCalls = 0L;
            if (lastTick >= 0 && currentTick - lastTick < 20) {
                int stale = Math.max(0, currentTick - lastTick);
                for (int i = 0; i < 20; i++) {
                    int age = Math.floorMod(currentTick - i, 20);
                    if (age >= stale) {
                        rNanos += ringNanos[i];
                        rCalls += ringCalls[i];
                    }
                }
            }
            float totalMs = totalNanos / 1_000_000f;
            float avgMs = calls > 0 ? totalMs / calls : 0f;
            float maxMs = maxNanos / 1_000_000f;
            float lastMs = lastNanos / 1_000_000f;
            float recentMs = rNanos / 1_000_000f;
            return new Row(script, section, calls, totalMs, avgMs, maxMs, lastMs, rCalls, recentMs);
        }
    }

    private static volatile boolean enabled = true;
    private static volatile boolean userOverridden = false;
    private static final Map<String, Bucket> BUCKETS = new ConcurrentHashMap<>();
    private static final long[] TICK_SCRIPT_NANOS = new long[20];
    private static final float[] MSPT_RING = new float[HISTORY_LEN];
    private static volatile int msptWriteIdx = 0;
    private static volatile int currentTick = 0;
    private static final AtomicLong CURRENT_TICK_ACC = new AtomicLong();

    private static final Object OS_BEAN = ManagementFactory.getOperatingSystemMXBean();
    private static final Method PROC_CPU_METHOD = findCpuMethod("getProcessCpuLoad");
    private static final Method SYS_CPU_METHOD = findCpuMethod("getCpuLoad", "getSystemCpuLoad");

    private static Method findCpuMethod(String... names) {
        if (OS_BEAN == null) return null;
        for (String name : names) {
            try {
                Method m = OS_BEAN.getClass().getMethod(name);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static float readCpuPct(Method m) {
        if (m == null || OS_BEAN == null) return -1f;
        try {
            Object v = m.invoke(OS_BEAN);
            if (v instanceof Number n) {
                double d = n.doubleValue();
                if (d >= 0.0 && !Double.isNaN(d)) {
                    return (float) Math.min(100.0, d * 100.0);
                }
            }
        } catch (Throwable ignored) {
        }
        return -1f;
    }

    private ScriptProfiler() {
    }

    public static void onServerStarting() {
        if (!userOverridden) {
            enabled = ScriptCraftConfig.profilerEnabled();
        }
        reset();
    }

    public static void onServerStopped() {
        reset();
        userOverridden = false;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        userOverridden = true;
    }

    public static boolean toggle() {
        setEnabled(!enabled);
        return enabled;
    }

    public static void reset() {
        BUCKETS.clear();
        for (int i = 0; i < TICK_SCRIPT_NANOS.length; i++) {
            TICK_SCRIPT_NANOS[i] = 0L;
        }
        for (int i = 0; i < MSPT_RING.length; i++) {
            MSPT_RING[i] = 0f;
        }
        msptWriteIdx = 0;
        CURRENT_TICK_ACC.set(0L);
    }

    public static void tick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        int tick = server.getTickCount();
        long acc = CURRENT_TICK_ACC.getAndSet(0L);
        TICK_SCRIPT_NANOS[Math.floorMod(tick, 20)] = acc;
        if (tick % 20 == 0) {
            int idx = msptWriteIdx;
            MSPT_RING[idx] = Math.max(0f, server.getAverageTickTime());
            msptWriteIdx = (idx + 1) % HISTORY_LEN;
        }
        currentTick = tick;
    }

    public static long start() {
        return enabled ? System.nanoTime() : 0L;
    }

    public static void end(long startNanos, String script, String section) {
        if (startNanos == 0L || !enabled) {
            return;
        }
        long elapsed = Math.max(0L, System.nanoTime() - startNanos);
        CURRENT_TICK_ACC.addAndGet(elapsed);
        String sFile = (script == null || script.isEmpty()) ? "<inline>" : script;
        String sec = (section == null || section.isEmpty()) ? "run" : section;
        String key = sFile + "\0" + sec;
        Bucket bucket = BUCKETS.computeIfAbsent(key, k -> new Bucket(sFile, sec));
        bucket.record(currentTick, elapsed);
    }

    public static Snapshot snapshot(MinecraftServer server) {
        int tick = server != null ? server.getTickCount() : currentTick;
        float mspt = server != null ? Math.max(0f, server.getAverageTickTime()) : 0f;
        float tps = mspt <= 0.001f ? 20.0f : Math.min(20.0f, 1000.0f / Math.max(50.0f, mspt));

        long sumTickNanos = 0L;
        for (long n : TICK_SCRIPT_NANOS) {
            sumTickNanos += n;
        }
        float scriptTickMs = (sumTickNanos / 20.0f) / 1_000_000f;

        Runtime rt = Runtime.getRuntime();
        int ramAllocMb = (int) (rt.totalMemory() / (1024L * 1024L));
        int ramUsedMb = (int) ((rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L));
        int ramMaxMb = (int) (rt.maxMemory() / (1024L * 1024L));
        int cores = rt.availableProcessors();
        float procCpu = readCpuPct(PROC_CPU_METHOD);
        float sysCpu = readCpuPct(SYS_CPU_METHOD);
        long uptimeSec = 0L;
        try {
            uptimeSec = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;
        } catch (Throwable ignored) {
        }
        String javaVer = System.getProperty("java.version", "17");

        int online = 0, maxPlayers = 0, worlds = 0, chunks = 0, entities = 0;
        if (server != null) {
            online = server.getPlayerList().getPlayerCount();
            maxPlayers = server.getPlayerList().getMaxPlayers();
            for (ServerLevel lvl : server.getAllLevels()) {
                worlds++;
                chunks += lvl.getChunkSource().getLoadedChunksCount();
                for (Entity ignored : lvl.getAllEntities()) {
                    entities++;
                }
            }
        }

        var prog = ScriptLoader.getProgram();
        float[] hist = new float[HISTORY_LEN];
        int head = msptWriteIdx;
        for (int i = 0; i < HISTORY_LEN; i++) {
            hist[i] = MSPT_RING[(head + i) % HISTORY_LEN];
        }
        if (mspt > 0f && hist[HISTORY_LEN - 1] == 0f) {
            hist[HISTORY_LEN - 1] = mspt;
        }

        ServerMetrics metrics = new ServerMetrics(
                tps, ramUsedMb, ramAllocMb, ramMaxMb, cores, procCpu, sysCpu, uptimeSec, javaVer,
                online, maxPlayers, worlds, chunks, entities,
                ScriptLoader.activeScriptCount(),
                ScriptLoader.disabledScriptCount(),
                prog.commandNames().size(),
                VariableStore.size(),
                prog.blocks().size(),
                prog.items().size(),
                prog.entities().size(),
                ScriptLoader.errorCount(),
                hist
        );

        List<Row> rows = new ArrayList<>(BUCKETS.size());
        for (Bucket b : BUCKETS.values()) {
            rows.add(b.toRow(tick));
        }
        rows.sort(Comparator.comparingDouble(Row::recentMsPerSec).reversed()
                .thenComparing(Comparator.comparingDouble(Row::totalMs).reversed()));
        if (rows.size() > 120) {
            rows = new ArrayList<>(rows.subList(0, 120));
        }
        return new Snapshot(enabled, mspt, scriptTickMs, metrics, List.copyOf(rows));
    }
}
