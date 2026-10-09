package com.sumirelabs.lightbench;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class UpdateBenchmarkProtocolTest {
    @Test
    void volumeOracleMatchesIndependentRoofDistanceTransform() {
        for (boolean open : new boolean[] {false, true})
            for (int hole : new int[] {0, 16, 32}) {
                boolean[] roof = new boolean[64 * 64];
                Arrays.fill(roof, true);
                if (open) roof[hole + hole * 64] = false;
                int[] independent = TickBenchmarkReport.skyBelow(roof, 64);
                for (int z = 0; z < 64; z++)
                    for (int x = 0; x < 64; x++)
                        assertEquals(independent[x + z * 64], UpdateBenchmark.expectedSkyValue(x, z, hole, hole, open));
            }
    }

    @Test
    void unsafeCountsAreRejectedBeforeAccessingWorldOrEngine() {
        assertThrows(IllegalArgumentException.class, () -> UpdateBenchmark.run(null, null, null, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> UpdateBenchmark.run(null, null, null, 100001, 1));
        assertThrows(IllegalArgumentException.class, () -> UpdateBenchmark.run(null, null, null, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UpdateBenchmark.run(null, null, null, 1, 100001));
    }
}
