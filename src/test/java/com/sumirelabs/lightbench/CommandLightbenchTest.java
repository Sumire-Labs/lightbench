package com.sumirelabs.lightbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import org.junit.jupiter.api.Test;

class CommandLightbenchTest {

    @Test
    void upstreamVisitsEachRingInOriginalEdgeInsertionOrder() {
        java.util.LinkedHashSet<ChunkPos> expected = new java.util.LinkedHashSet<>();
        for (int r = 0; r <= 8; r++) {
            for (int x = -r; x <= r; x++) expected.add(new ChunkPos(10000 + x, 10000 + r));
            for (int z = r; z >= -r; z--) expected.add(new ChunkPos(10000 + r, 10000 + z));
            for (int x = -r; x <= r; x++) expected.add(new ChunkPos(10000 + x, 10000 - r));
            for (int z = -r; z <= r; z++) expected.add(new ChunkPos(10000 - r, 10000 + z));
        }
        assertEquals(new java.util.ArrayList<>(expected), CommandLightbench.createUpstreamRegion(10000, 10000, 8));
    }

    @Test
    void generationPlanUsesThirtySixDisjointSeventeenBySeventeenRegions() {
        final List<List<ChunkPos>> regions = CommandLightbench.createGenerationTestRegions();
        final Set<Long> seen = new HashSet<>();
        int chunkCount = 0;
        int batchCount = 0;

        assertEquals(36, regions.size());
        for (int regionIndex = 0; regionIndex < regions.size(); ++regionIndex) {
            final List<ChunkPos> region = regions.get(regionIndex);
            final int center = 10000 + regionIndex * 40;
            assertEquals(289, region.size());
            assertEquals(center, region.get(0).x);
            assertEquals(center, region.get(0).z);

            for (final ChunkPos chunk : region) {
                assertTrue(Math.abs(chunk.x - center) <= 8);
                assertTrue(Math.abs(chunk.z - center) <= 8);
                assertTrue(seen.add(key(chunk)), "duplicate chunk " + chunk.x + "," + chunk.z);
            }
            chunkCount += region.size();
            batchCount += (region.size() + 4) / 5;
        }

        assertEquals(10404, chunkCount);
        assertEquals(10404, seen.size());
        assertEquals(2088, batchCount);
    }

    @Test
    void auditedGenerationUsesTwoSupportChunksOnEverySideAndRetainsAllCoreCoordinates() {
        final List<GenerationAudit.RegionPlan> regions = CommandLightbench.createGenerationAuditRegions(8, 4);
        final Set<Long> submissions = new HashSet<>();
        int coreCount = 0;
        int supportCount = 0;

        assertEquals(4, regions.size());
        for (int regionIndex = 0; regionIndex < regions.size(); ++regionIndex) {
            final GenerationAudit.RegionPlan region = regions.get(regionIndex);
            final int center = 10000 + regionIndex * 40;
            assertEquals(289, region.core.size());
            assertEquals(441, region.submissionOrder.size());
            assertEquals(152, region.support.size());
            assertEquals(361, region.validation.size());
            for (final ChunkPos chunk : region.core) {
                assertTrue(Math.abs(chunk.x - center) <= 8);
                assertTrue(Math.abs(chunk.z - center) <= 8);
                assertTrue(region.submissionOrder.contains(chunk));
            }
            for (final ChunkPos chunk : region.submissionOrder) {
                assertTrue(Math.abs(chunk.x - center) <= 10);
                assertTrue(Math.abs(chunk.z - center) <= 10);
                assertTrue(submissions.add(key(chunk)), "duplicate submitted chunk " + chunk.x + "," + chunk.z);
            }
            coreCount += region.core.size();
            supportCount += region.support.size();
        }

        assertEquals(1156, coreCount);
        assertEquals(608, supportCount);
        assertEquals(1764, submissions.size());
    }

    @Test
    void auditedPreflightCoversCoreSupportAndFreshnessBorderWithoutRequestingChunks() {
        final GenerationAudit.RegionPlan region = GenerationAudit.region(100, -200, 2);
        final List<ChunkPos> footprint =
                CommandLightbench.createFreshnessFootprint(GenerationAudit.preflightRegions(Arrays.asList(region)), 1);
        final Set<Long> positions = new HashSet<>();
        for (final ChunkPos position : footprint) {
            assertTrue(positions.add(key(position)));
        }

        // Core radius 2 + support radius 2 + freshness radius 1 gives radius 5.
        assertEquals(121, footprint.size());
        assertTrue(positions.contains(key(new ChunkPos(95, -205))));
        assertTrue(positions.contains(key(new ChunkPos(105, -195))));

        final RecordingChunkProvider existingSupport = new RecordingChunkProvider(new ChunkPos(105, -195));
        assertEquals(new ChunkPos(105, -195), CommandLightbench.findFirstGeneratedChunk(existingSupport, footprint));
        assertEquals(positions.size(), existingSupport.checks);
    }

    @Test
    void canonicalHashIsStableAndChangesWhenAnyInputByteChanges() {
        final byte[] first = {1, 2, 3, 4, 5};
        final byte[] same = {1, 2, 3, 4, 5};
        final byte[] changed = {1, 2, 3, 4, 6};

        assertEquals(
                GenerationAudit.canonicalHash("test-terrain-v1", first),
                GenerationAudit.canonicalHash("test-terrain-v1", same));
        assertTrue(!GenerationAudit.canonicalHash("test-terrain-v1", first)
                .equals(GenerationAudit.canonicalHash("test-terrain-v1", changed)));
        assertTrue(!GenerationAudit.canonicalHash("test-light-v1", first)
                .equals(GenerationAudit.canonicalHash("test-terrain-v1", first)));
    }

    @Test
    void generationPlanDistinguishesScoredCoreFromTimedSupportSubmissions() {
        final BenchmarkReport.Plan plan =
                CommandLightbench.createAuditedGenerationPlan(8, 4, 8, "starlight_chunk_light_ready");
        final JsonObject json = plan.json;
        final JsonObject test = json.getAsJsonObject("test");
        final JsonObject warmup = json.getAsJsonObject("warmup");

        assertEquals(GenerationAudit.PROTOCOL, json.get("generation_protocol").getAsString());
        assertEquals(
                "after_each_submission_batch_plus_timed_finalization_checkpoint",
                json.get("completion_barrier").getAsString());
        assertEquals(
                "check_light_then_on_tick_false_on_populated_core_plus_validation_halo_and_drain",
                json.get("finalization_checkpoint").getAsString());
        assertEquals(
                "starlight_chunk_light_ready",
                json.get("engine_light_readiness_flag").getAsString());
        assertEquals(2, json.get("support_halo_chunks_per_side").getAsInt());
        assertEquals(8, json.get("scored_core_radius").getAsInt());
        assertEquals(1156, json.get("scored_core_chunk_count").getAsInt());
        assertEquals(608, json.get("support_chunk_count").getAsInt());
        assertEquals(1764, json.get("submitted_chunk_count").getAsInt());

        assertEquals(10, test.get("region_radius").getAsInt());
        assertEquals(441, test.get("chunks_per_region").getAsInt());
        assertEquals(1764, test.get("chunk_count").getAsInt());
        assertEquals(289, test.get("scored_core_chunks_per_region").getAsInt());
        assertEquals(608, test.get("support_chunk_count").getAsInt());

        assertEquals(10, warmup.get("radius").getAsInt());
        assertEquals(441, warmup.get("chunk_count").getAsInt());
        assertEquals(289, warmup.get("scored_core_chunks").getAsInt());
        assertEquals(152, warmup.get("support_halo_chunks").getAsInt());

        final BenchmarkReport.Plan noWarmup =
                CommandLightbench.createAuditedGenerationPlan(8, 4, 0, "alfheim_light_initialized");
        assertTrue(noWarmup.json.get("warmup").isJsonNull());
        assertEquals(
                1764, noWarmup.json.getAsJsonObject("test").get("chunk_count").getAsInt());
    }

    @Test
    void warmupSquareContainsExactlyOneHundredAndOneByOneHundredAndOneChunks() {
        final List<ChunkPos> chunks = CommandLightbench.createSquareRegion(-10000, -10000, 50);
        final Set<Long> seen = new HashSet<>();

        assertEquals(10201, chunks.size());
        for (final ChunkPos chunk : chunks) {
            assertTrue(chunk.x >= -10050 && chunk.x <= -9950);
            assertTrue(chunk.z >= -10050 && chunk.z <= -9950);
            assertTrue(seen.add(key(chunk)), "duplicate chunk " + chunk.x + "," + chunk.z);
        }
        assertEquals(10201, seen.size());
    }

    @Test
    void auditedRegionsKeepTheirHistoricalRingOrder() {
        final List<ChunkPos> chunks = CommandLightbench.createSpiralRegion(0, 0, 1);
        final int[][] expected = {{0, 0}, {-1, 1}, {0, 1}, {1, 1}, {1, 0}, {1, -1}, {0, -1}, {-1, -1}, {-1, 0}};

        assertEquals(expected.length, chunks.size());
        for (int index = 0; index < expected.length; ++index) {
            assertEquals(expected[index][0], chunks.get(index).x);
            assertEquals(expected[index][1], chunks.get(index).z);
        }
    }

    @Test
    void freshWorldFootprintIncludesOneChunkBorderAroundEveryRegion() {
        final List<List<ChunkPos>> regions = new ArrayList<>();
        regions.add(CommandLightbench.createSquareRegion(-10000, -10000, 50));
        regions.addAll(CommandLightbench.createGenerationTestRegions());

        final List<ChunkPos> footprint = CommandLightbench.createFreshnessFootprint(regions, 1);
        final Set<Long> seen = new HashSet<>();
        for (final ChunkPos chunk : footprint) {
            assertTrue(seen.add(key(chunk)), "duplicate footprint chunk " + chunk.x + "," + chunk.z);
        }

        assertEquals(23605, footprint.size());
        assertTrue(seen.contains(key(new ChunkPos(-10051, -10051))));
        assertTrue(seen.contains(key(new ChunkPos(11409, 11409))));
    }

    @Test
    void generatedChunkProbeStopsAtFirstExistingChunkWithoutRequestingOne() {
        final List<ChunkPos> footprint = Arrays.asList(new ChunkPos(1, 2), new ChunkPos(3, 4), new ChunkPos(5, 6));
        final RecordingChunkProvider provider = new RecordingChunkProvider(new ChunkPos(3, 4));

        assertEquals(new ChunkPos(3, 4), CommandLightbench.findFirstGeneratedChunk(provider, footprint));
        assertEquals(2, provider.checks);

        final RecordingChunkProvider freshProvider = new RecordingChunkProvider();
        assertNull(CommandLightbench.findFirstGeneratedChunk(freshProvider, footprint));
        assertEquals(3, freshProvider.checks);
    }

    @Test
    void percentilesUseNearestRankWithoutSkippingAnIndex() {
        final long[] sorted = {10, 20, 30, 40};

        assertEquals(10, CommandLightbench.percentile(sorted, 0.01));
        assertEquals(20, CommandLightbench.percentile(sorted, 0.50));
        assertEquals(40, CommandLightbench.percentile(sorted, 0.99));
    }

    private static long key(final ChunkPos chunk) {
        return ((long) chunk.x << 32) ^ (chunk.z & 0xffffffffL);
    }

    private static final class RecordingChunkProvider implements IChunkProvider {

        private final Set<Long> generated = new HashSet<>();
        private int checks;

        private RecordingChunkProvider(final ChunkPos... generated) {
            for (final ChunkPos chunk : generated) {
                this.generated.add(key(chunk));
            }
        }

        @Override
        public Chunk getLoadedChunk(final int x, final int z) {
            return null;
        }

        @Override
        public Chunk provideChunk(final int x, final int z) {
            throw new AssertionError("freshness checks must not request chunks");
        }

        @Override
        public boolean tick() {
            return false;
        }

        @Override
        public String makeString() {
            return "test";
        }

        @Override
        public boolean isChunkGeneratedAt(final int x, final int z) {
            ++this.checks;
            return this.generated.contains(key(new ChunkPos(x, z)));
        }
    }
}
