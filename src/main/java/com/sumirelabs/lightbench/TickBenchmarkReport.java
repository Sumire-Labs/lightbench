package com.sumirelabs.lightbench;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

/** Raw tick measurements with independent roof replay and post-drain skylight checks. */
final class TickBenchmarkReport {
    static final int WALL_TIME_LIMIT_MULTIPLIER = 20;

    private TickBenchmarkReport() {}

    static void verifyFixture(World world, LightProbe probe, int baseX, int baseZ, int size) throws Exception {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++)
                for (int y = 4; y < 254; y++) {
                    if (world.getBlockState(pos.setPos(baseX + x, y, baseZ + z)).getBlock() != Blocks.AIR) {
                        throw new IllegalStateException("Tick fixture requires empty air below the roof at " + pos);
                    }
                }
        for (int z = -1; z <= size; z++)
            for (int x = -1; x <= size; x++) {
                if (x >= 0 && x < size && z >= 0 && z < size) continue;
                for (int y : new int[] {4, 128, 253}) {
                    pos.setPos(baseX + x, y, baseZ + z);
                    if (world.getBlockState(pos).getBlock() != Blocks.AIR
                            || !world.canSeeSky(pos)
                            || probe.readRawLight(world, EnumSkyBlock.SKY, pos) != 15) {
                        throw new IllegalStateException("Tick fixture requires direct-sky exterior air at " + pos);
                    }
                }
            }
        final boolean[] roof = initialRoof(world, baseX, baseZ, size);
        final int[] expected = skyBelow(roof, size);
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++) {
                for (int y : new int[] {4, 128, 253, 254}) {
                    pos.setPos(baseX + x, y, baseZ + z);
                    final int expectedAt = y == 254 ? roof[x + z * size] ? 0 : 15 : expected[x + z * size];
                    final int actual = probe.readRawLight(world, EnumSkyBlock.SKY, pos);
                    if (actual != expectedAt || probe.readRawLight(world, EnumSkyBlock.BLOCK, pos) != 0) {
                        throw new IllegalStateException("Initial tick-fixture lighting mismatch at " + pos
                                + ": expected sky " + expectedAt + ", got " + actual);
                    }
                }
            }
    }

    static boolean[] initialRoof(World world, int x, int z, int size) {
        boolean[] roof = new boolean[size * size];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dz = 0; dz < size; dz++)
            for (int dx = 0; dx < size; dx++) {
                var block = world.getBlockState(pos.setPos(x + dx, 254, z + dz)).getBlock();
                if (block != Blocks.STONE && block != Blocks.AIR)
                    throw new IllegalStateException("Unexpected roof material");
                roof[dx + dz * size] = block == Blocks.STONE;
            }
        return roof;
    }

    static boolean[] replay(boolean[] initial, int size, long edits) {
        boolean[] roof = initial.clone();
        Random random = new Random(0x5EEDL);
        for (long i = 0; i < edits; i++) {
            int x = 4 + random.nextInt(size - 8), z = 4 + random.nextInt(size - 8);
            roof[x + z * size] = !roof[x + z * size];
        }
        return roof;
    }

    /** Below a roof over empty air: 15 minus distance to an open sky column. */
    static int[] skyBelow(boolean[] roof, int size) {
        int width = size + 2, far = size * 2;
        int[] distance = new int[width * width];
        Arrays.fill(distance, far);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int z = 0; z < width; z++)
            for (int x = 0; x < width; x++) {
                if (x == 0 || z == 0 || x == width - 1 || z == width - 1 || !roof[x - 1 + (z - 1) * size]) {
                    int index = x + z * width;
                    distance[index] = 0;
                    queue.add(index);
                }
            }
        while (!queue.isEmpty()) {
            int index = queue.removeFirst(), x = index % width, z = index / width;
            for (int next : new int[] {
                x > 0 ? index - 1 : -1,
                x + 1 < width ? index + 1 : -1,
                z > 0 ? index - width : -1,
                z + 1 < width ? index + width : -1
            }) {
                if (next >= 0 && distance[next] > distance[index] + 1) {
                    distance[next] = distance[index] + 1;
                    queue.add(next);
                }
            }
        }
        int[] levels = new int[size * size];
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++) {
                levels[x + z * size] = Math.max(0, 15 - distance[x + 1 + (z + 1) * width]);
            }
        return levels;
    }

    static Path write(
            World world,
            LightProbe probe,
            String mode,
            String startedAt,
            int rate,
            int requestedTicks,
            long[] ticks,
            long edits,
            long wallNanos,
            long drainNanos,
            long workerCpuNanos,
            int baseX,
            int baseZ,
            int size,
            boolean[] initial)
            throws Exception {
        boolean[] expectedRoof = replay(initial, size, edits);
        int[] expectedSky = skyBelow(expectedRoof, size);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        MessageDigest expectedDigest = MessageDigest.getInstance("SHA-256");
        JsonArray mismatches = new JsonArray();
        int roofMismatches = 0, lightMismatches = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long checks = 0;
        for (int z = 0; z < size; z++)
            for (int x = 0; x < size; x++) {
                int index = x + z * size;
                boolean stone = world.getBlockState(pos.setPos(baseX + x, 254, baseZ + z))
                                .getBlock()
                        == Blocks.STONE;
                if (stone != expectedRoof[index]) roofMismatches++;
                digest.update((byte) (stone ? 1 : 0));
                expectedDigest.update((byte) (expectedRoof[index] ? 1 : 0));
                for (int y : new int[] {4, 128, 253, 254}) {
                    pos.setPos(baseX + x, y, baseZ + z);
                    int expected = y == 254 ? expectedRoof[index] ? 0 : 15 : expectedSky[index];
                    int sky = probe.readRawLight(world, EnumSkyBlock.SKY, pos);
                    int block = probe.readRawLight(world, EnumSkyBlock.BLOCK, pos);
                    if (sky != expected || block != 0) {
                        lightMismatches++;
                        if (mismatches.size() < 10) {
                            JsonObject mismatch = new JsonObject();
                            mismatch.addProperty("x", pos.getX());
                            mismatch.addProperty("y", y);
                            mismatch.addProperty("z", pos.getZ());
                            mismatch.addProperty("actual_sky", sky);
                            mismatch.addProperty("expected_sky", expected);
                            mismatch.addProperty("actual_block", block);
                            mismatches.add(mismatch);
                        }
                    }
                    digest.update((byte) sky);
                    digest.update((byte) block);
                    expectedDigest.update((byte) expected);
                    expectedDigest.update((byte) 0);
                    checks += 2;
                }
            }
        JsonObject root = new JsonObject(), benchmark = new JsonObject();
        root.addProperty("schema_version", 1);
        benchmark.addProperty("mode", mode);
        benchmark.addProperty("engine", probe.engine().name().toLowerCase(Locale.ROOT));
        benchmark.addProperty("lightbench_version", Tags.VERSION);
        benchmark.addProperty("started_at_utc", startedAt);
        benchmark.addProperty("completed_at_utc", BenchmarkReport.nowUtc());
        benchmark.addProperty("rate", rate);
        benchmark.addProperty("rate_unit", mode.equals("tps") ? "edits_per_tick" : "edits_per_20_ticks");
        benchmark.addProperty("requested_ticks", requestedTicks);
        benchmark.addProperty("pre_measurement_idle_settling_ticks", 40);
        benchmark.addProperty("measured_ticks", ticks.length);
        benchmark.addProperty("wall_capped", ticks.length != requestedTicks);
        benchmark.addProperty("initial_fixture_light_verified", true);
        benchmark.addProperty("wall_time_limit_multiplier", WALL_TIME_LIMIT_MULTIPLIER);
        benchmark.addProperty("edits", edits);
        benchmark.addProperty("measurement_wall_nanos", wallNanos);
        benchmark.addProperty("post_run_drain_nanos", drainNanos);
        benchmark.addProperty("worker_cpu_nanos", workerCpuNanos);
        benchmark.addProperty("seed", Long.toString(world.getSeed()));
        benchmark.addProperty("completion_adapter", probe.completionBarrierName());
        benchmark.addProperty("verification_reader", probe.rawLightReaderName());
        benchmark.addProperty("timing_scope", "server_tick_start_through_end_edits_excluding_sleep");
        benchmark.addProperty("validation_excluded_from_timings", true);
        benchmark.addProperty("fixture_geometry_verified_before_measurement", true);
        benchmark.addProperty("roof_and_light_verified", roofMismatches == 0 && lightMismatches == 0);
        benchmark.addProperty("roof_mismatch_count", roofMismatches);
        benchmark.addProperty("light_mismatch_count", lightMismatches);
        benchmark.add("first_light_mismatches", mismatches);
        benchmark.addProperty("light_checks", checks);
        benchmark.addProperty("final_roof_light_sha256", hex(digest.digest()));
        benchmark.addProperty("expected_roof_light_sha256", hex(expectedDigest.digest()));
        benchmark.add("tick_summary_nanos", BenchmarkReport.distribution(ticks));
        JsonArray raw = new JsonArray();
        for (long tick : ticks) raw.add(tick);
        benchmark.add("ticks_nanos", raw);
        root.add("benchmark", benchmark);
        root.add("environment", BenchmarkReport.environmentToJson(world));
        root.add("mods", BenchmarkReport.modsToJson());
        Path directory = world.getSaveHandler().getWorldDirectory().toPath().resolve("lightbench-results");
        return BenchmarkReport.writeUniqueJson(
                directory,
                System.currentTimeMillis() + "-" + mode + "-"
                        + probe.engine().name().toLowerCase(Locale.ROOT) + "-" + rate,
                BenchmarkReport.serializeJson(root));
    }

    private static String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder();
        for (byte b : bytes) value.append(String.format(Locale.ROOT, "%02x", b & 255));
        return value.toString();
    }
}
