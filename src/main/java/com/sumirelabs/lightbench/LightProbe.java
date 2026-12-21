package com.sumirelabs.lightbench;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Method;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;

/**
 * Engine detection + the minimal per-engine adapters, all via reflection so
 * this mod compiles and runs against any combination of engines.
 */
public final class LightProbe {

    public enum Engine {
        PULSAR,
        ALFHEIM,
        HESPERUS,
        STARLIGHT,
        VANILLA
    }

    private final Engine engine;
    private World vanillaWorld;
    private final Object pulsarManager; // com.sumirelabs.pulsar.light.WorldLightManager
    private final BooleanMethodPoller pulsarHasUpdates;
    private final Method publishContextualLight;
    private final Method pulsarReleaseHeldEdits;
    private final Method pulsarAwaitPendingWork;
    private final Object deferredEngine; // Alfheim or Phosphor/Hesperus
    private final Method processDeferredUpdates;
    private final Method cachedLightReader;
    private final Object starlightWorldLight; // com.github.starlight.world.WorldLight
    private final Method starlightPropagateChanges;
    private final Class<?> starlightLightChunk;
    private final Method starlightIsLightReady;
    private final Method starlightGetBlockLight;
    private final Method starlightGetSkyLight;
    private final Class<?> readinessChunkType;
    private final Method chunkLightReady;

    private LightProbe(
            final Engine engine,
            final Object pulsarManager,
            final Method pulsarHasUpdates,
            final Method pulsarAwaitPendingWork,
            final Object deferredEngine,
            final Method processDeferredUpdates,
            final Method cachedLightReader,
            final Object starlightWorldLight,
            final Method starlightPropagateChanges,
            final Class<?> starlightLightChunk,
            final Method starlightIsLightReady,
            final Method starlightGetBlockLight,
            final Method starlightGetSkyLight,
            final Class<?> readinessChunkType,
            final Method chunkLightReady) {
        this.engine = engine;
        this.pulsarManager = pulsarManager;
        Method publish = null;
        Method release = null;
        if (pulsarManager != null) {
            try {
                publish = pulsarManager.getClass().getMethod("publishContextualLight");
            } catch (NoSuchMethodException olderVersion) {
                // Older versions do not queue world-thread samples.
            }
            try {
                release = pulsarManager.getClass().getMethod("releaseHeldEdits");
            } catch (NoSuchMethodException olderVersion) {
                // Before 0.8.0, queued block changes reached the workers without waiting for a tick to end.
            }
        }
        this.publishContextualLight = publish;
        this.pulsarReleaseHeldEdits = release;
        this.pulsarHasUpdates =
                pulsarHasUpdates == null ? null : new BooleanMethodPoller(pulsarManager, pulsarHasUpdates);
        this.pulsarAwaitPendingWork = pulsarAwaitPendingWork;
        this.deferredEngine = deferredEngine;
        this.processDeferredUpdates = processDeferredUpdates;
        this.cachedLightReader = cachedLightReader;
        this.starlightWorldLight = starlightWorldLight;
        this.starlightPropagateChanges = starlightPropagateChanges;
        this.starlightLightChunk = starlightLightChunk;
        this.starlightIsLightReady = starlightIsLightReady;
        this.starlightGetBlockLight = starlightGetBlockLight;
        this.starlightGetSkyLight = starlightGetSkyLight;
        this.readinessChunkType = readinessChunkType;
        this.chunkLightReady = chunkLightReady;
    }

    public static LightProbe create(final World world) {
        final LightProbe probe = createForWorld(world);
        if (probe.engine == Engine.VANILLA) probe.vanillaWorld = world;
        return probe;
    }

    static LightProbe createForWorld(final Object world) {
        try {
            final Class<?> pulsarWorld = Class.forName("com.sumirelabs.pulsar.world.PulsarWorld");
            if (pulsarWorld.isInstance(world)) {
                final Object manager =
                        pulsarWorld.getMethod("pulsar$getLightManager").invoke(world);
                if (manager != null) {
                    final Method hasUpdates = manager.getClass().getMethod("hasUpdates");
                    Method awaitPendingWork = null;
                    Class<?> readinessChunkType = null;
                    Method chunkLightReady = null;
                    try {
                        awaitPendingWork = manager.getClass().getMethod("awaitPendingWork", int.class, int.class);
                    } catch (final NoSuchMethodException ignored) {
                        // Older Pulsar builds expose only the global pending-work probe.
                    }
                    try {
                        readinessChunkType = Class.forName("com.sumirelabs.pulsar.api.ExtendedChunk");
                        chunkLightReady = readinessChunkType.getMethod("pulsar$isLightReady");
                    } catch (final ReflectiveOperationException ignored) {
                        // Generation audits report an unavailable readiness flag as unready.
                    }
                    return new LightProbe(
                            Engine.PULSAR,
                            manager,
                            hasUpdates,
                            awaitPendingWork,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            readinessChunkType,
                            chunkLightReady);
                }
            }
        } catch (final Throwable ignored) {
        }
        try {
            final Class<?> provider = Class.forName("dev.redstudio.alfheim.api.ILightingEngineProvider");
            if (provider.isInstance(world)) {
                final Object engine =
                        provider.getMethod("getAlfheim$lightingEngine").invoke(world);
                if (engine != null) {
                    final Method process = engine.getClass().getMethod("processLightUpdates");
                    final Class<?> chunkLightingData = Class.forName("dev.redstudio.alfheim.api.IChunkLightingData");
                    Method cachedLight = null;
                    try {
                        cachedLight = chunkLightingData.getMethod(
                                "alfheim$getCachedLightFor", EnumSkyBlock.class, BlockPos.class);
                    } catch (final ReflectiveOperationException ignored) {
                        // Update-result validation will refuse a flushing fallback.
                    }
                    final Method chunkLightReady = chunkLightingData.getMethod("alfheim$isLightInitialized");
                    return new LightProbe(
                            Engine.ALFHEIM,
                            null,
                            null,
                            null,
                            engine,
                            process,
                            cachedLight,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            chunkLightingData,
                            chunkLightReady);
                }
            }
        } catch (final Throwable ignored) {
        }
        try {
            final String api = "me.jellysquid.mods.phosphor.api.";
            Class<?> provider = Class.forName(api + "ILightingEngineProvider");
            if (provider.isInstance(world)) {
                Object engine = provider.getMethod("getLightingEngine").invoke(world);
                Class<?> data = Class.forName(api + "IChunkLightingData");
                return new LightProbe(
                        Engine.HESPERUS,
                        null,
                        null,
                        null,
                        engine,
                        Class.forName(api + "ILightingEngine").getMethod("processLightUpdates"),
                        Class.forName(api + "IChunkLighting")
                                .getMethod("getCachedLightFor", EnumSkyBlock.class, BlockPos.class),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        data,
                        data.getMethod("isLightInitialized"));
            }
        } catch (ClassNotFoundException absent) {
            // Optional engine. Loaded-mod validation catches a missing adapter.
        } catch (ReflectiveOperationException incompatible) {
            throw new IllegalStateException("incompatible Phosphor/Hesperus API", incompatible);
        }
        try {
            final Class<?> provider = Class.forName("com.github.starlight.world.StarlightWorld");
            if (provider.isInstance(world)) {
                final Object worldLight =
                        provider.getMethod("starlight$getLight").invoke(world);
                if (worldLight != null) {
                    final Method propagateChanges = worldLight.getClass().getMethod("propagateChanges");
                    final Class<?> lightChunk = Class.forName("com.github.starlight.light.LightChunk");
                    final Method isLightReady = lightChunk.getMethod("starlight$isLightReady");
                    final Method getBlockLight = findLightReader(worldLight.getClass(), "getBlockLight");
                    final Method getSkyLight = findLightReader(worldLight.getClass(), "getSkyLight");
                    return new LightProbe(
                            Engine.STARLIGHT,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            worldLight,
                            propagateChanges,
                            lightChunk,
                            isLightReady,
                            getBlockLight,
                            getSkyLight,
                            lightChunk,
                            isLightReady);
                }
            }
        } catch (final Throwable ignored) {
        }
        return new LightProbe(
                Engine.VANILLA, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static Method findLightReader(final Class<?> worldLightClass, final String name)
            throws NoSuchMethodException {
        for (final Method method : worldLightClass.getMethods()) {
            if (method.getName().equals(name)
                    && method.getParameterCount() == 4
                    && method.getParameterTypes()[1] == int.class
                    && method.getParameterTypes()[2] == int.class
                    && method.getParameterTypes()[3] == int.class) {
                return method;
            }
        }
        throw new NoSuchMethodException(worldLightClass.getName() + "." + name);
    }

    public Engine engine() {
        return this.engine;
    }

    public String completionBarrierName() {
        switch (this.engine) {
            case PULSAR:
                return this.pulsarAwaitPendingWork == null
                        ? "pulsar_global_pending_poll"
                        : "pulsar_chunk_future_then_global_pending";
            case HESPERUS:
                return "hesperus_process_light_updates";
            case ALFHEIM:
                return "alfheim_process_light_updates";
            case STARLIGHT:
                return "starlight_propagate_changes_synchronous";
            case VANILLA:
                return "vanilla_inline_then_chunk_ticks";
            default:
                throw new IllegalStateException("unknown light engine " + this.engine);
        }
    }

    public String rawLightReaderName() {
        switch (this.engine) {
            case HESPERUS:
                return "hesperus_cached_light";
            case ALFHEIM:
                return "alfheim_cached_light";
            case STARLIGHT:
                return "starlight_worldlight_light_arrays";
            default:
                return "world_stored_light";
        }
    }

    public void requireUpdateBenchmarkSupport() {
        if (this.engine == Engine.PULSAR && this.pulsarAwaitPendingWork == null) {
            throw new IllegalStateException(
                    "this Pulsar build lacks the per-chunk completion future required by the update benchmark");
        }
        if ((this.engine == Engine.ALFHEIM || this.engine == Engine.HESPERUS) && this.cachedLightReader == null) {
            throw new IllegalStateException(
                    "this deferred engine lacks the non-flushing light reader required by the update benchmark");
        }
        if ((this.engine == Engine.ALFHEIM || this.engine == Engine.HESPERUS) && this.chunkLightReady == null) {
            throw new IllegalStateException("this deferred engine lacks the per-chunk light initialization flag");
        }
        if (this.engine == Engine.STARLIGHT
                && (this.starlightLightChunk == null
                        || this.starlightIsLightReady == null
                        || this.starlightGetBlockLight == null
                        || this.starlightGetSkyLight == null)) {
            throw new IllegalStateException(
                    "this Starlight build lacks the light-readiness or non-flushing light reader required by the update benchmark");
        }
    }

    /**
     * Block until the engine has fully lit everything generated so far.
     * Returns the wall nanos spent draining, including Vanilla's deferred sky-gap maintenance.
     */
    public long drainLight() throws Exception {
        return drainLight(null);
    }

    /**
     * Position-aware completion barrier for update-latency samples. Current
     * Pulsar builds expose an awaitable per-chunk future, which avoids adding
     * millisecond polling granularity to short samples. The global queue check
     * remains the final correctness barrier and the fallback for older builds.
     */
    public long drainLight(final BlockPos affectedPosition) throws Exception {
        if (this.engine == Engine.VANILLA) {
            // Generation has its own explicit, scored-neighborhood finalization.
            // Scanning every loaded chunk after each generation batch would add
            // unrelated quadratic harness work to Vanilla's timing.
            if (this.vanillaWorld == null || affectedPosition == null) return 0;
            final long start = System.nanoTime();
            drainVanillaSkyGaps(affectedPosition);
            return System.nanoTime() - start;
        }
        final long start = System.nanoTime();
        switch (this.engine) {
            case PULSAR:
                endPulsarTick();
                if (affectedPosition != null && this.pulsarAwaitPendingWork != null) {
                    this.pulsarAwaitPendingWork.invoke(
                            this.pulsarManager, affectedPosition.getX() >> 4, affectedPosition.getZ() >> 4);
                }
                // Async workers: poll until both queues are empty. Busy-spin
                // for the first few ms so sub-millisecond drains are not
                // quantised by sleep granularity (matters for the edits test).
                final long spinUntil = start + 5_000_000L;
                final long deadline = start + 300_000_000_000L; // 5 min safety
                while (true) {
                    if (!this.pulsarHasUpdates.read()) {
                        if (this.publishContextualLight == null) break;
                        endPulsarTick();
                        if (!this.pulsarHasUpdates.read()) break;
                    }
                    final long now = System.nanoTime();
                    if (now > deadline) {
                        throw new IllegalStateException("Pulsar queues did not drain within 5 minutes");
                    }
                    if (now < spinUntil) {
                        Thread.yield();
                    } else {
                        Thread.sleep(1);
                    }
                }
                break;
            case HESPERUS:
            case ALFHEIM:
                // Deferred queue, normally flushed on reads: flush it all now.
                this.processDeferredUpdates.invoke(this.deferredEngine);
                break;
            case STARLIGHT:
                // Starlight queues edits until this explicit synchronous propagation call.
                this.starlightPropagateChanges.invoke(this.starlightWorldLight);
                break;
            case VANILLA:
                break;
        }
        return System.nanoTime() - start;
    }

    /**
     * Do what Pulsar does when a world tick ends: publish world-thread samples, then hand the block changes
     * held during the tick to the workers. The command keeps the server thread, so no tick ends while it waits.
     */
    private void endPulsarTick() throws Exception {
        if (this.publishContextualLight != null) this.publishContextualLight.invoke(this.pulsarManager);
        if (this.pulsarReleaseHeldEdits != null) this.pulsarReleaseHeldEdits.invoke(this.pulsarManager);
    }

    /** Use normal public chunk maintenance, never synthetic per-cell relighting. */
    private void drainVanillaSkyGaps(final BlockPos affectedPosition) {
        if (!(this.vanillaWorld.getChunkProvider() instanceof ChunkProviderServer)) return;
        final ChunkProviderServer provider = (ChunkProviderServer) this.vanillaWorld.getChunkProvider();
        for (int pass = 0; pass < 2; pass++) {
            if (affectedPosition == null) {
                for (final Chunk chunk : new java.util.ArrayList<>(provider.getLoadedChunks())) chunk.onTick(false);
            } else {
                final int cx = affectedPosition.getX() >> 4, cz = affectedPosition.getZ() >> 4;
                for (int dz = -2; dz <= 2; dz++)
                    for (int dx = -2; dx <= 2; dx++) {
                        final Chunk chunk = provider.getLoadedChunk(cx + dx, cz + dz);
                        if (chunk != null) chunk.onTick(false);
                    }
            }
        }
    }

    /**
     * Read a stored light value without processing deferred work. Alfheim's
     * normal Chunk#getLightFor method drains its queue before reading, which
     * could otherwise hide an early-returning completion barrier during the
     * out-of-band correctness check.
     */
    public int readRawLight(final World world, final EnumSkyBlock lightType, final BlockPos position) throws Exception {
        return readRawLight(world.getChunk(position), lightType, position);
    }

    /** Read light from an already-held chunk, without consulting a world or chunk provider. */
    public int readRawLight(final Chunk chunk, final EnumSkyBlock lightType, final BlockPos position) throws Exception {
        if ((this.engine == Engine.ALFHEIM || this.engine == Engine.HESPERUS)) {
            if (this.cachedLightReader == null) {
                throw new IllegalStateException("the deferred engine does not expose non-flushing cached-light reads");
            }
            final Number value = (Number) this.cachedLightReader.invoke(chunk, lightType, position);
            return value.intValue() & 0xff;
        }
        if (this.engine == Engine.STARLIGHT) {
            return readStarlightLight(chunk, lightType, position);
        }
        return chunk.getLightFor(lightType, position) & 0xff;
    }

    /** Fast path for an audit that has already confirmed readiness for this retained chunk. */
    int readRawLightFromReadyChunk(final Chunk chunk, final EnumSkyBlock lightType, final BlockPos position)
            throws Exception {
        if ((this.engine == Engine.ALFHEIM || this.engine == Engine.HESPERUS)) {
            final Number value = (Number) this.cachedLightReader.invoke(chunk, lightType, position);
            return value.intValue() & 0xff;
        }
        if (this.engine == Engine.STARLIGHT) {
            return readStarlightLightValue(chunk, lightType, position);
        }
        return chunk.getLightFor(lightType, position) & 0xff;
    }

    /** Whether this engine says the supplied chunk's light data is ready to read. */
    public boolean isChunkLightReady(final Chunk chunk) throws Exception {
        return isChunkLightReadyObject(chunk);
    }

    boolean isChunkLightReadyObject(final Object chunk) throws Exception {
        switch (this.engine) {
            case VANILLA:
                return chunk instanceof Chunk && ((Chunk) chunk).isLightPopulated();
            case PULSAR:
            case HESPERUS:
            case ALFHEIM:
            case STARLIGHT:
                return this.readinessChunkType != null
                        && this.chunkLightReady != null
                        && this.readinessChunkType.isInstance(chunk)
                        && (Boolean) this.chunkLightReady.invoke(chunk);
            default:
                throw new IllegalStateException("unknown light engine " + this.engine);
        }
    }

    String chunkLightReadinessName() {
        return readinessName(this.engine.name().toLowerCase(java.util.Locale.ROOT));
    }

    static String readinessName(final String engineName) {
        switch (engineName) {
            case "vanilla":
                return "chunk_is_light_populated";
            case "pulsar":
                return "pulsar_chunk_light_ready";
            case "hesperus":
                return "hesperus_light_initialized";
            case "alfheim":
                return "alfheim_light_initialized";
            case "starlight":
                return "starlight_chunk_light_ready";
            default:
                throw new IllegalArgumentException("unknown light engine " + engineName);
        }
    }

    int readStarlightLight(final Object chunk, final EnumSkyBlock lightType, final BlockPos position) throws Exception {
        if (!this.starlightLightChunk.isInstance(chunk) || !((Boolean) this.starlightIsLightReady.invoke(chunk))) {
            throw new IllegalStateException("Starlight chunk is not light-ready at " + position);
        }
        return readStarlightLightValue(chunk, lightType, position);
    }

    private int readStarlightLightValue(final Object chunk, final EnumSkyBlock lightType, final BlockPos position)
            throws Exception {
        final Method reader = lightType == EnumSkyBlock.SKY ? this.starlightGetSkyLight : this.starlightGetBlockLight;
        return ((Number) reader.invoke(
                                this.starlightWorldLight, chunk, position.getX(), position.getY(), position.getZ()))
                        .intValue()
                & 0xff;
    }

    /** Total CPU nanos of all live threads whose name starts with {@code Pulsar-}. */
    public static long pulsarWorkerCpuNanos() {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isThreadCpuTimeSupported()) {
            return -1;
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            try {
                bean.setThreadCpuTimeEnabled(true);
            } catch (final SecurityException | UnsupportedOperationException ignored) {
                return -1;
            }
        }
        long total = 0;
        for (final long id : bean.getAllThreadIds()) {
            final ThreadInfo info = bean.getThreadInfo(id);
            if (info == null || !info.getThreadName().startsWith("Pulsar-")) {
                continue;
            }
            final long cpu = bean.getThreadCpuTime(id);
            if (cpu > 0) {
                total += cpu;
            }
        }
        return total;
    }
}
