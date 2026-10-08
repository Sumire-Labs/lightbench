package com.sumirelabs.lightbench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

/** Post-measurement terrain/light parity audit for the halo2-score-core generation protocol. */
final class GenerationAudit {

    static final int SUPPORT_HALO = 2;
    static final int VALIDATION_HALO = 1;
    static final String PROTOCOL = "halo2-score-core-v3";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private GenerationAudit() {}

    static RegionPlan region(final int centerX, final int centerZ, final int coreRadius) {
        if (coreRadius < 0 || coreRadius > 50) {
            throw new IllegalArgumentException("radius must be between 0 and 50");
        }
        final List<ChunkPos> core = CommandLightbench.createSpiralRegion(centerX, centerZ, coreRadius);
        final Set<Long> coreKeys = new HashSet<>();
        for (final ChunkPos chunk : core) {
            coreKeys.add(key(chunk));
        }

        final List<ChunkPos> submission =
                CommandLightbench.createSpiralRegion(centerX, centerZ, coreRadius + SUPPORT_HALO);
        final List<ChunkPos> support = new ArrayList<>(submission.size() - core.size());
        for (final ChunkPos chunk : submission) {
            if (!coreKeys.contains(key(chunk))) {
                support.add(chunk);
            }
        }

        final List<ChunkPos> validation =
                CommandLightbench.createSquareRegion(centerX, centerZ, coreRadius + VALIDATION_HALO);
        return new RegionPlan(centerX, centerZ, coreRadius, core, support, submission, validation);
    }

    static List<List<ChunkPos>> preflightRegions(final List<RegionPlan> regions) {
        final List<List<ChunkPos>> result = new ArrayList<>(regions.size());
        for (final RegionPlan region : regions) {
            result.add(region.submissionOrder);
        }
        return result;
    }

    /** Revisit only retained, already terrain-populated chunks with a complete retained 3x3. */
    static FinalizationResult finalizeRegion(final RegionPlan plan, final Map<Long, Chunk> retainedChunks) {
        final List<Chunk> eligible = new ArrayList<>(plan.validation.size());
        for (final ChunkPos position : plan.validation) {
            final Chunk chunk = retainedChunks.get(key(position));
            if (chunk == null) {
                continue;
            }
            boolean fullNeighborhood = true;
            for (int dx = -1; dx <= 1 && fullNeighborhood; ++dx) {
                for (int dz = -1; dz <= 1; ++dz) {
                    if (!retainedChunks.containsKey(key(new ChunkPos(position.x + dx, position.z + dz)))) {
                        fullNeighborhood = false;
                        break;
                    }
                }
            }
            if (!mayFinalizeChunk(chunk.isTerrainPopulated(), fullNeighborhood)) {
                continue;
            }
            eligible.add(chunk);
        }
        // The first checkpoint initializes engine-owned chunk state. Alfheim may leave its
        // vanilla light-populated flag false until every neighbor has initialized; the second
        // public tick hook retries that completion and processes deferred gap rechecks.
        for (final Chunk chunk : eligible) {
            chunk.checkLight();
        }
        for (final Chunk chunk : eligible) {
            chunk.onTick(false);
        }
        return new FinalizationResult(eligible.size(), eligible.size(), eligible.size());
    }

    static boolean mayFinalizeChunk(final boolean terrainPopulated, final boolean fullNeighborhood) {
        return terrainPopulated && fullNeighborhood;
    }

    static RegionResult auditRegion(
            final String phase,
            final RegionPlan plan,
            final Map<Long, Chunk> retainedChunks,
            final LightProbe probe,
            final boolean hasSky,
            final boolean hashCore,
            final long finalizationNanos,
            final FinalizationResult finalization)
            throws Exception {
        final JsonObject json = new JsonObject();
        json.addProperty("phase", phase);
        json.addProperty("center_x", plan.centerX);
        json.addProperty("center_z", plan.centerZ);
        json.addProperty("core_radius", plan.coreRadius);
        json.addProperty("core_chunk_count", plan.core.size());
        json.addProperty("support_halo_chunks", plan.support.size());
        json.addProperty("submitted_chunk_count", plan.submissionOrder.size());
        json.addProperty("finalization_nanos", finalizationNanos);
        json.addProperty("finalization_chunk_count", finalization.chunkCount);
        json.addProperty("direct_check_light_calls", finalization.checkLightCalls);
        json.addProperty("on_tick_false_calls", finalization.onTickCalls);
        json.addProperty("validation_halo_chunks", plan.validation.size() - plan.core.size());
        json.addProperty("engine_light_readiness_flag", probe.chunkLightReadinessName());

        final Set<Long> validationKeys = new HashSet<>();
        for (final ChunkPos position : plan.validation) {
            validationKeys.add(key(position));
        }

        int populatedCore = 0;
        int vanillaLightPopulatedCore = 0;
        int engineReadyCore = 0;
        int populatedValidation = 0;
        int vanillaLightPopulatedValidation = 0;
        int engineReadyValidation = 0;
        final JsonArray chunks = new JsonArray();
        final Map<Long, JsonObject> coreEntries = new java.util.LinkedHashMap<>();
        for (final ChunkPos position : plan.submissionOrder) {
            final Chunk chunk = retainedChunks.get(key(position));
            if (chunk == null) {
                throw new IllegalStateException("no retained chunk for submitted coordinate " + position);
            }
            final boolean core = contains(plan.core, position);
            final boolean validation = validationKeys.contains(key(position));
            final boolean terrainPopulated = chunk.isTerrainPopulated();
            final boolean vanillaLightPopulated = chunk.isLightPopulated();
            final boolean engineLightReady = probe.isChunkLightReady(chunk);

            if (core) {
                populatedCore += terrainPopulated ? 1 : 0;
                vanillaLightPopulatedCore += vanillaLightPopulated ? 1 : 0;
                engineReadyCore += engineLightReady ? 1 : 0;
            }
            if (validation) {
                populatedValidation += terrainPopulated ? 1 : 0;
                vanillaLightPopulatedValidation += vanillaLightPopulated ? 1 : 0;
                engineReadyValidation += engineLightReady ? 1 : 0;
            }

            final JsonObject entry = new JsonObject();
            entry.addProperty("x", position.x);
            entry.addProperty("z", position.z);
            entry.addProperty("role", core ? "core" : "support");
            entry.addProperty("terrain_populated", terrainPopulated);
            entry.addProperty("vanilla_light_populated", vanillaLightPopulated);
            entry.addProperty("engine_light_ready", engineLightReady);
            if (core) {
                coreEntries.put(key(position), entry);
            }
            chunks.add(entry);
        }

        final int validationCount = plan.validation.size();
        final int expectedCore = plan.core.size();
        final boolean valid = readinessPassed(
                expectedCore,
                populatedCore,
                engineReadyCore,
                validationCount,
                populatedValidation,
                engineReadyValidation);
        json.addProperty("populated_core_chunks", populatedCore);
        json.addProperty("vanilla_light_populated_core_chunks", vanillaLightPopulatedCore);
        json.addProperty("engine_ready_core_chunks", engineReadyCore);
        json.addProperty("populated_validation_halo_chunks", populatedValidation);
        json.addProperty("vanilla_light_populated_validation_halo_chunks", vanillaLightPopulatedValidation);
        json.addProperty("engine_ready_validation_halo_chunks", engineReadyValidation);
        final boolean hashesRecorded = hashCore && valid;
        if (hashesRecorded) {
            for (final ChunkPos position : plan.core) {
                final Chunk chunk = retainedChunks.get(key(position));
                final JsonObject entry = coreEntries.get(key(position));
                entry.addProperty("terrain_sha256", terrainHash(chunk));
                entry.addProperty("light_sha256", lightHash(chunk, probe, hasSky));
            }
        }
        json.addProperty("core_hashes_recorded", hashesRecorded);
        json.addProperty("valid", valid);
        json.add("chunks", chunks);
        return new RegionResult(phase, json, valid);
    }

    static boolean readinessPassed(
            final int expectedCore,
            final int populatedCore,
            final int engineReadyCore,
            final int expectedValidation,
            final int populatedValidation,
            final int engineReadyValidation) {
        return populatedCore == expectedCore
                && engineReadyCore == expectedCore
                && populatedValidation == expectedValidation
                && engineReadyValidation == expectedValidation;
    }

    static JsonObject createReport(
            final World world,
            final String startedAtUtc,
            final String engine,
            final long seed,
            final int coreRadius,
            final int measuredRegions,
            final int warmupRadius,
            final int freshnessHalo,
            final List<RegionResult> regions) {
        final JsonObject root = new JsonObject();
        root.addProperty("schema_version", 1);
        root.addProperty("protocol", PROTOCOL);
        root.addProperty("mode", "gen");
        root.addProperty("started_at_utc", startedAtUtc);
        root.addProperty("engine", engine);
        root.addProperty("seed", Long.toString(seed));
        root.addProperty("dimension_id", world.provider.getDimension());
        root.addProperty("dimension_name", world.provider.getDimensionType().getName());

        final JsonObject plan = new JsonObject();
        plan.addProperty("core_radius", coreRadius);
        plan.addProperty("core_chunks_per_region", squareChunkCount(coreRadius));
        plan.addProperty("measured_regions", measuredRegions);
        plan.addProperty("warmup_core_radius", warmupRadius);
        plan.addProperty("support_halo_chunks_per_side", SUPPORT_HALO);
        plan.addProperty("validation_halo_chunks_per_side", VALIDATION_HALO);
        plan.addProperty("freshness_halo_chunks_per_side", freshnessHalo);
        plan.addProperty("submission_traversal", "center_out_spiral_over_core_plus_support");
        plan.addProperty("completion_barrier", "after_each_submission_batch_plus_timed_finalization_checkpoint");
        plan.addProperty(
                "finalization_checkpoint",
                "check_light_then_on_tick_false_on_populated_core_plus_validation_halo_and_drain");
        plan.addProperty("hash_scope", "core_only_after_timed_finalization_checkpoint");
        plan.addProperty("engine_light_readiness_flag", LightProbe.readinessName(engine));
        plan.addProperty("terrain_hash", "sha256_block_registry_state_ids_yzx_plus_biome_bytes_v1");
        plan.addProperty("light_hash", "sha256_block_then_sky_nibbles_yzx_v1");
        int measuredCoreChunks = 0;
        int measuredSupportChunks = 0;
        int measuredSubmittedChunks = 0;
        int warmupCoreChunks = 0;
        int warmupSupportChunks = 0;
        int warmupSubmittedChunks = 0;
        for (final RegionResult region : regions) {
            final boolean warmup = "gen warmup".equals(region.phase);
            final int coreCount = region.json.get("core_chunk_count").getAsInt();
            final int supportCount = region.json.get("support_halo_chunks").getAsInt();
            final int submittedCount = region.json.get("submitted_chunk_count").getAsInt();
            if (warmup) {
                warmupCoreChunks += coreCount;
                warmupSupportChunks += supportCount;
                warmupSubmittedChunks += submittedCount;
            } else {
                measuredCoreChunks += coreCount;
                measuredSupportChunks += supportCount;
                measuredSubmittedChunks += submittedCount;
            }
        }
        plan.addProperty("measured_core_chunks", measuredCoreChunks);
        plan.addProperty("measured_support_chunks", measuredSupportChunks);
        plan.addProperty("measured_submitted_chunks", measuredSubmittedChunks);
        plan.addProperty("warmup_core_chunks", warmupCoreChunks);
        plan.addProperty("warmup_support_chunks", warmupSupportChunks);
        plan.addProperty("warmup_submitted_chunks", warmupSubmittedChunks);
        root.add("plan", plan);

        final JsonArray regionArray = new JsonArray();
        boolean allValid = true;
        for (final RegionResult region : regions) {
            regionArray.add(region.json);
            allValid &= region.valid;
        }
        root.add("regions", regionArray);
        root.addProperty("valid", allValid);
        return root;
    }

    static Path write(final World world, final String startedAtUtc, final String engine, final JsonObject report)
            throws IOException {
        final Path directory =
                world.getSaveHandler().getWorldDirectory().toPath().resolve("lightbench-results");
        Files.createDirectories(directory);
        final String timestamp = FILE_TIME.format(Instant.parse(startedAtUtc));
        final String baseName = timestamp + "-gen-audit-" + engine + "-dim" + world.provider.getDimension();
        final byte[] bytes = GSON.toJson(report).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (int suffix = 0; ; ++suffix) {
            final Path output = directory.resolve(baseName + (suffix == 0 ? "" : "-" + suffix) + ".json");
            try {
                Files.write(output, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
                return output;
            } catch (final FileAlreadyExistsException ignored) {
                // A same-millisecond run already used this name; preserve both reports.
            }
        }
    }

    static String canonicalHash(final String domain, final byte[] data) {
        final MessageDigest digest = newDigest();
        digest.update(domain.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        digest.update((byte) 0);
        digest.update(data);
        return hex(digest.digest());
    }

    private static String terrainHash(final Chunk chunk) {
        final MessageDigest digest = newDigest();
        digest.update("lightbench-terrain-v1\0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        final byte[] buffer = new byte[16384];
        int used = 0;
        final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        for (int y = 0; y < 256; ++y) {
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    position.setPos((chunk.x << 4) + x, y, (chunk.z << 4) + z);
                    final int stateId = Block.getStateId(chunk.getBlockState(position));
                    buffer[used++] = (byte) (stateId >>> 24);
                    buffer[used++] = (byte) (stateId >>> 16);
                    buffer[used++] = (byte) (stateId >>> 8);
                    buffer[used++] = (byte) stateId;
                    if (used == buffer.length) {
                        digest.update(buffer);
                        used = 0;
                    }
                }
            }
        }
        if (used > 0) {
            digest.update(buffer, 0, used);
        }
        final byte[] biomes = chunk.getBiomeArray();
        digest.update(biomes);
        return hex(digest.digest());
    }

    private static String lightHash(final Chunk chunk, final LightProbe probe, final boolean hasSky) throws Exception {
        final MessageDigest digest = newDigest();
        digest.update("lightbench-light-v1\0".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        final byte[] buffer = new byte[8192];
        int used = 0;
        final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        for (int y = 0; y < 256; ++y) {
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    position.setPos((chunk.x << 4) + x, y, (chunk.z << 4) + z);
                    final int block = probe.readRawLightFromReadyChunk(chunk, EnumSkyBlock.BLOCK, position);
                    final int sky = hasSky ? probe.readRawLightFromReadyChunk(chunk, EnumSkyBlock.SKY, position) : 0;
                    buffer[used++] = (byte) ((block << 4) | sky);
                    if (used == buffer.length) {
                        digest.update(buffer);
                        used = 0;
                    }
                }
            }
        }
        if (used > 0) {
            digest.update(buffer, 0, used);
        }
        return hex(digest.digest());
    }

    private static boolean contains(final List<ChunkPos> positions, final ChunkPos target) {
        final long targetKey = key(target);
        for (final ChunkPos position : positions) {
            if (key(position) == targetKey) {
                return true;
            }
        }
        return false;
    }

    private static long key(final ChunkPos chunk) {
        return ((long) chunk.x << 32) ^ (chunk.z & 0xffffffffL);
    }

    private static int squareChunkCount(final int radius) {
        final int diameter = radius * 2 + 1;
        return diameter * diameter;
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String hex(final byte[] bytes) {
        final StringBuilder result = new StringBuilder(bytes.length * 2);
        for (final byte value : bytes) {
            result.append(Character.forDigit((value >>> 4) & 0xf, 16));
            result.append(Character.forDigit(value & 0xf, 16));
        }
        return result.toString();
    }

    static final class RegionPlan {
        final int centerX;
        final int centerZ;
        final int coreRadius;
        final List<ChunkPos> core;
        final List<ChunkPos> support;
        final List<ChunkPos> submissionOrder;
        final List<ChunkPos> validation;

        private RegionPlan(
                final int centerX,
                final int centerZ,
                final int coreRadius,
                final List<ChunkPos> core,
                final List<ChunkPos> support,
                final List<ChunkPos> submissionOrder,
                final List<ChunkPos> validation) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.coreRadius = coreRadius;
            this.core = core;
            this.support = support;
            this.submissionOrder = submissionOrder;
            this.validation = validation;
        }
    }

    static final class RegionResult {
        final String phase;
        final JsonObject json;
        final boolean valid;

        private RegionResult(final String phase, final JsonObject json, final boolean valid) {
            this.phase = phase;
            this.json = json;
            this.valid = valid;
        }
    }

    static final class FinalizationResult {
        final int chunkCount;
        final int checkLightCalls;
        final int onTickCalls;

        private FinalizationResult(final int chunkCount, final int checkLightCalls, final int onTickCalls) {
            this.chunkCount = chunkCount;
            this.checkLightCalls = checkLightCalls;
            this.onTickCalls = onTickCalls;
        }
    }
}
