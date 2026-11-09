package org.wodichka.worldgen_editor.forge;

import net.minecraft.core.registries.Registries;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.registries.RegisterEvent;
import org.wodichka.worldgen_editor.Worldgen_editor;
import org.wodichka.worldgen_editor.command.WorldgenEditorCommands;
import org.wodichka.worldgen_editor.world.IslandBiomeSource;
import org.wodichka.worldgen_editor.world.IslandContinentsFunction;
import org.wodichka.worldgen_editor.world.IslandDensityFunction;
import org.wodichka.worldgen_editor.world.IslandCoastFunction;
import org.wodichka.worldgen_editor.world.IslandDepthFunction;
import org.wodichka.worldgen_editor.world.IslandGeneratorCodec;
import org.wodichka.worldgen_editor.world.IslandWorldState;

@Mod(Worldgen_editor.MOD_ID)
public final class Worldgen_editorForge {
    public Worldgen_editorForge() {
        IEventBus modEventBus=net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::registerRegistries);
        Worldgen_editor.init();
        MinecraftForge.EVENT_BUS.addListener(this::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(this::serverStarting);
        MinecraftForge.EVENT_BUS.addListener(this::serverStopped);
    }

    private void registerRegistries(RegisterEvent event) {
        event.register(Registries.BIOME_SOURCE, IslandBiomeSource.ID, () -> IslandBiomeSource.CODEC);
        event.register(Registries.DENSITY_FUNCTION_TYPE, IslandContinentsFunction.ID, () -> IslandContinentsFunction.MAP_CODEC.codec());
        event.register(Registries.DENSITY_FUNCTION_TYPE, IslandDensityFunction.ID, () -> IslandDensityFunction.MAP_CODEC.codec());
        event.register(Registries.DENSITY_FUNCTION_TYPE, IslandCoastFunction.ID, () -> IslandCoastFunction.MAP_CODEC.codec());
        event.register(Registries.DENSITY_FUNCTION_TYPE, IslandDepthFunction.ID, () -> IslandDepthFunction.MAP_CODEC.codec());
        event.register(Registries.CHUNK_GENERATOR, IslandGeneratorCodec.ID, () -> IslandGeneratorCodec.CODEC);
    }

    private void registerCommands(RegisterCommandsEvent event) {
        WorldgenEditorCommands.register(event.getDispatcher());
    }

    private void serverStarting(ServerAboutToStartEvent event) {
        IslandWorldState.prepareForServer(event.getServer(),()->TerraBlenderCompatibility.initialize(event.getServer()));
    }

    private void serverStopped(ServerStoppedEvent event) {
        IslandWorldState.clear();
    }
}
