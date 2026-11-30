package com.sumirelabs.lightbench;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Minecraft 1.12.2 port of the methodology of ca.spottedleaf/lightbench
 * (LGPL-3.0): generate deterministic fresh chunks and measure how long the
 * installed light engine takes to finish them.
 *
 * <p>The default workload follows upstream's square warmup and centre-out
 * measured regions. The explicit gen command retains the audited 1.12 protocol.
 */
@Mod(modid = Tags.ID, name = Tags.NAME, version = Tags.VERSION, acceptedMinecraftVersions = "[1.12.2]")
public class Lightbench {

    public static final Logger LOGGER = LogManager.getLogger(Tags.NAME);

    private static boolean runOnFirstTick;

    @Mod.EventHandler
    public void serverStarting(final FMLServerStartingEvent event) {
        event.registerServerCommand(new CommandLightbench());
        runOnFirstTick = Boolean.getBoolean("lightbench.gentest");
    }

    /** Drives {@link TpsTest} and {@link SpikeTest}: brackets each server tick's work window. */
    @Mod.EventBusSubscriber(modid = Tags.ID)
    public static class TickHandler {

        @SubscribeEvent
        public static void onServerTick(final TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                if (runOnFirstTick) {
                    runOnFirstTick = false;
                    net.minecraft.server.MinecraftServer server =
                            net.minecraftforge.fml.common.FMLCommonHandler.instance()
                                    .getMinecraftServerInstance();
                    server.getCommandManager().executeCommand(server, "lightbench upstream");
                }
                TpsTest.onTickStart();
                SpikeTest.onTickStart();
            } else {
                TpsTest.onTickEnd();
                SpikeTest.onTickEnd();
            }
        }
    }
}
