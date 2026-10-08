package com.sumirelabs.lightbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sumirelabs.pulsar.api.ExtendedChunk;
import com.sumirelabs.pulsar.world.PulsarWorld;
import dev.redstudio.alfheim.api.IChunkLightingData;
import dev.redstudio.alfheim.api.ILightingEngineProvider;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import org.junit.jupiter.api.Test;

class LightProbeEngineReadinessTest {

    @Test
    void alfheimInitializationFlagIsTheEngineSpecificReadinessSignal() throws Exception {
        final LightProbe probe = LightProbe.createForWorld(new FakeWorld());
        final FakeChunk chunk = new FakeChunk();

        assertEquals(LightProbe.Engine.ALFHEIM, probe.engine());
        assertEquals("alfheim_light_initialized", probe.chunkLightReadinessName());
        assertFalse(probe.isChunkLightReadyObject(chunk));

        chunk.initialized = true;
        assertTrue(probe.isChunkLightReadyObject(chunk));
        assertFalse(probe.isChunkLightReadyObject(new Object()));
    }

    @Test
    void pulsarPublicLightReadyFlagIsTheEngineSpecificReadinessSignal() throws Exception {
        final LightProbe probe = LightProbe.createForWorld(new FakePulsarWorld());
        final FakePulsarChunk chunk = new FakePulsarChunk();

        assertEquals(LightProbe.Engine.PULSAR, probe.engine());
        assertEquals("pulsar_chunk_light_ready", probe.chunkLightReadinessName());
        assertFalse(probe.isChunkLightReadyObject(chunk));

        chunk.ready = true;
        assertTrue(probe.isChunkLightReadyObject(chunk));
        assertFalse(probe.isChunkLightReadyObject(new Object()));
    }

    @Test
    void generationAuditUsesTerrainAndEngineReadinessWhileKeepingVanillaFlagDiagnostic() {
        assertTrue(GenerationAudit.readinessPassed(25, 25, 25, 49, 49, 49));
        assertFalse(GenerationAudit.readinessPassed(25, 25, 24, 49, 49, 49));
        assertFalse(GenerationAudit.readinessPassed(25, 24, 25, 49, 49, 49));
    }

    @Test
    void generationFinalizationNeverCallsCheckLightOnUnpopulatedOrUnboundedChunks() {
        assertFalse(GenerationAudit.mayFinalizeChunk(false, true));
        assertFalse(GenerationAudit.mayFinalizeChunk(true, false));
        assertTrue(GenerationAudit.mayFinalizeChunk(true, true));
    }

    private static final class FakeWorld implements ILightingEngineProvider {
        private final FakeEngine engine = new FakeEngine();

        @Override
        public Object getAlfheim$lightingEngine() {
            return this.engine;
        }
    }

    private static final class FakePulsarWorld implements PulsarWorld {
        private final FakePulsarManager manager = new FakePulsarManager();

        @Override
        public Object pulsar$getLightManager() {
            return this.manager;
        }
    }

    public static final class FakePulsarManager {
        public boolean hasUpdates() {
            return false;
        }

        public boolean awaitPendingWork(final int chunkX, final int chunkZ) {
            return true;
        }
    }

    public static final class FakeEngine {
        public void processLightUpdates() {}
    }

    public static final class FakeChunk implements IChunkLightingData {
        private boolean initialized;

        @Override
        public boolean alfheim$isLightInitialized() {
            return this.initialized;
        }

        @Override
        public byte alfheim$getCachedLightFor(final EnumSkyBlock type, final BlockPos position) {
            return 0;
        }
    }

    public static final class FakePulsarChunk implements ExtendedChunk {
        private boolean ready;

        @Override
        public boolean pulsar$isLightReady() {
            return this.ready;
        }
    }
}
