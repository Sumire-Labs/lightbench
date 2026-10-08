package dev.redstudio.alfheim.api;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;

/** Test-only shape of Alfheim's injected chunk lighting API. */
public interface IChunkLightingData {
    boolean alfheim$isLightInitialized();

    byte alfheim$getCachedLightFor(EnumSkyBlock type, BlockPos position);
}
