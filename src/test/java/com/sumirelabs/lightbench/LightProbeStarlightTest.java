package com.sumirelabs.lightbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.starlight.light.LightChunk;
import com.github.starlight.world.StarlightWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import org.junit.jupiter.api.Test;

class LightProbeStarlightTest {

    @Test
    void detectsStarlightAndUsesSynchronousPropagationAsCompletionBarrier() throws Exception {
        final FakeWorld world = new FakeWorld();
        final LightProbe probe = LightProbe.createForWorld(world);

        assertEquals(LightProbe.Engine.STARLIGHT, probe.engine());
        assertEquals("starlight_propagate_changes_synchronous", probe.completionBarrierName());
        assertEquals("starlight_worldlight_light_arrays", probe.rawLightReaderName());
        assertEquals("starlight_chunk_light_ready", probe.chunkLightReadinessName());
        assertTrue(probe.drainLight() >= 0);
        assertEquals(1, world.light.propagations);
    }

    @Test
    void readsBlockAndSkyFromStarlightCacheOnlyWhenChunkIsReady() throws Exception {
        final FakeWorld world = new FakeWorld();
        final LightProbe probe = LightProbe.createForWorld(world);
        final FakeChunk chunk = new FakeChunk(true);
        final BlockPos position = new BlockPos(18, 64, -7);

        assertTrue(probe.isChunkLightReadyObject(chunk));
        assertEquals(11, probe.readStarlightLight(chunk, EnumSkyBlock.BLOCK, position));
        assertEquals(13, probe.readStarlightLight(chunk, EnumSkyBlock.SKY, position));
        assertEquals(2, world.light.reads);

        chunk.ready = false;
        assertFalse(probe.isChunkLightReadyObject(chunk));
        final IllegalStateException notReady = assertThrows(
                IllegalStateException.class, () -> probe.readStarlightLight(chunk, EnumSkyBlock.BLOCK, position));
        assertEquals("Starlight chunk is not light-ready at " + position, notReady.getMessage());
        assertEquals(2, world.light.reads);
    }

    private static final class FakeWorld implements StarlightWorld {
        private final FakeLight light = new FakeLight();

        @Override
        public Object starlight$getLight() {
            return this.light;
        }
    }

    public static final class FakeChunk implements LightChunk {
        private boolean ready;

        FakeChunk(final boolean ready) {
            this.ready = ready;
        }

        @Override
        public boolean starlight$isLightReady() {
            return this.ready;
        }
    }

    public static final class FakeLight {
        private int propagations;
        private int reads;

        public void propagateChanges() {
            ++this.propagations;
        }

        public int getBlockLight(final FakeChunk chunk, final int x, final int y, final int z) {
            ++this.reads;
            return 11;
        }

        public int getSkyLight(final FakeChunk chunk, final int x, final int y, final int z) {
            ++this.reads;
            return 13;
        }
    }
}
