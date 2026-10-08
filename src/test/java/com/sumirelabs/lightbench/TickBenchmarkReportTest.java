package com.sumirelabs.lightbench;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

class TickBenchmarkReportTest {
    @Test
    void roofReplayMatchesTheTimedToggleSequenceAndPreservesInput() {
        boolean[] roof = new boolean[64 * 64];
        Arrays.fill(roof, true);
        boolean[] expected = roof.clone();
        Random random = new Random(0x5EEDL);
        for (int i = 0; i < 10000; i++) {
            int x = 4 + random.nextInt(56), z = 4 + random.nextInt(56);
            expected[x + z * 64] = !expected[x + z * 64];
        }
        assertArrayEquals(expected, TickBenchmarkReport.replay(roof, 64, 10000));
        for (boolean cell : roof) assertTrue(cell);
    }

    @Test
    void closedRoofGetsLightFromOutsideAndAnOpeningSeedsFullColumns() {
        boolean[] roof = new boolean[64 * 64];
        Arrays.fill(roof, true);
        int[] levels = TickBenchmarkReport.skyBelow(roof, 64);
        assertEquals(14, levels[0]);
        assertEquals(0, levels[32 + 32 * 64]);
        roof[32 + 32 * 64] = false;
        levels = TickBenchmarkReport.skyBelow(roof, 64);
        assertEquals(15, levels[32 + 32 * 64]);
        assertEquals(14, levels[33 + 32 * 64]);
        assertEquals(1, levels[46 + 32 * 64]);
        assertEquals(0, levels[47 + 32 * 64]);
    }
}
