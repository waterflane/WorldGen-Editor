package org.wodichka.worldgen_editor.preview;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.*;
/** A router-only identity wrapper must not disconnect WGE from the terrain graph. */
final class NoiseCompositionTest {
    static void run()throws Exception {
        var access=PreviewWorld.bootstrap();var original=access.registryOrThrow(Registries.NOISE_SETTINGS).get(NoiseGeneratorSettings.OVERWORLD);var r=original.noiseRouter();
        var wrapped=new NoiseRouter(r.barrierNoise(),r.fluidLevelFloodednessNoise(),r.fluidLevelSpreadNoise(),r.lavaNoise(),r.temperature(),r.vegetation(),DensityFunctions.add(DensityFunctions.zero(),r.continents()),r.erosion(),DensityFunctions.add(DensityFunctions.zero(),r.depth()),r.ridges(),r.initialDensityWithoutJaggedness(),r.finalDensity(),r.veinToggle(),r.veinRidged(),r.veinGap());
        var settings=new NoiseGeneratorSettings(original.noiseSettings(),original.defaultBlock(),original.defaultFluid(),wrapped,original.surfaceRule(),original.spawnTarget(),original.seaLevel(),original.disableMobGeneration(),original.isAquifersEnabled(),original.oreVeinsEnabled(),original.useLegacyRandomSource());
        // A decoding lookup creates missing forward references. Composing a non-Tectonic graph
        // must leave its registry unchanged even when a writable decoding getter is supplied.
        var densities=new net.minecraft.core.MappedRegistry<DensityFunction>(Registries.DENSITY_FUNCTION,com.mojang.serialization.Lifecycle.stable());
        org.wodichka.worldgen_editor.world.IslandNoiseComposition.compose(settings,densities.createRegistrationLookup());
        densities.freeze();
        var config=JsonParser.parseString("{\"generation_version\":5,\"entries\":[{\"x\":0,\"z\":0,\"radius\":512,\"coast\":{\"beach_width_blocks\":16,\"shallow_ocean_width_blocks\":128}}]}");
        var baseline=new PreviewWorld(config,2,5);var adapted=new PreviewWorld(config,2,5,access,null,settings,null);
        var binding=new org.wodichka.worldgen_editor.world.GenerationBinding();
        config.getAsJsonObject().addProperty("enabled",true);
        var parsed=org.wodichka.worldgen_editor.config.IslandConfigLoader.parse(config);
        binding.set(new org.wodichka.worldgen_editor.world.GenerationContext(3,parsed,5,access.registryOrThrow(Registries.BIOME)));
        var ocean=new org.wodichka.worldgen_editor.world.IslandContinentsFunction(DensityFunctions.constant(-1.4),true).withBinding(binding);
        var seaPoint=new DensityFunction.SinglePointContext(-16000,63,0);
        GenerationContextTest.check(Math.abs(ocean.compute(seaPoint)+.88)<1e-12,"Extreme modded continents entered Terralith's sky terrain branch");
        var legacy=config.deepCopy().getAsJsonObject();legacy.getAsJsonArray("entries").get(0).getAsJsonObject().remove("coast");
        binding.set(new org.wodichka.worldgen_editor.world.GenerationContext(3,org.wodichka.worldgen_editor.config.IslandConfigLoader.parse(legacy),2,access.registryOrThrow(Registries.BIOME)));
        GenerationContextTest.check(ocean.compute(seaPoint)==-1.4,"Legacy modded ocean behavior changed");
        nestedContinents(access,parsed);
        int checks=0;for(int x:new int[]{-16000,-513,-257,0,99,330,513,16000})for(int z:new int[]{-168,0,255}){
            int y=baseline.surfaceY(x,z);GenerationContextTest.check(adapted.surfaceY(x,z)==y,"Identity router wrapper changed terrain at "+x+","+z);
            GenerationContextTest.check(adapted.biomeId(x,y,z).equals(baseline.biomeId(x,y,z)),"Identity router wrapper changed biome");checks++;
        }
        System.out.println("Router identity wrapper regression passed: "+checks+" exact columns");
    }
    private static void nestedContinents(net.minecraft.core.RegistryAccess access,org.wodichka.worldgen_editor.config.IslandConfig config){
        var noises=new net.minecraft.core.MappedRegistry<net.minecraft.world.level.levelgen.synth.NormalNoise.NoiseParameters>(Registries.NOISE,com.mojang.serialization.Lifecycle.stable());
        var key=net.minecraft.resources.ResourceKey.create(Registries.NOISE,new net.minecraft.resources.ResourceLocation("tectonic:test_continents"));
        noises.register(key,new net.minecraft.world.level.levelgen.synth.NormalNoise.NoiseParameters(-2,1.0),com.mojang.serialization.Lifecycle.stable());noises.freeze();
        var continents=DensityFunctions.flatCache(DensityFunctions.noise(noises.getHolderOrThrow(key)));
        var islands=DensityFunctions.flatCache(DensityFunctions.add(DensityFunctions.constant(.9),DensityFunctions.mul(DensityFunctions.constant(.1),continents)));
        var vanilla=access.registryOrThrow(Registries.NOISE_SETTINGS).get(NoiseGeneratorSettings.OVERWORLD);var r=vanilla.noiseRouter();
        var depth=DensityFunctions.add(r.depth(),continents);
        var densities=new net.minecraft.core.MappedRegistry<DensityFunction>(Registries.DENSITY_FUNCTION,com.mojang.serialization.Lifecycle.stable());
        for(var entry:java.util.Map.of("tectonic:noise/raw_continents",continents,"tectonic:noise/raw_islands",islands,"tectonic:depth",depth).entrySet())
            densities.register(net.minecraft.resources.ResourceKey.create(Registries.DENSITY_FUNCTION,new net.minecraft.resources.ResourceLocation(entry.getKey())),entry.getValue(),com.mojang.serialization.Lifecycle.stable());
        densities.freeze();
        var router=new NoiseRouter(r.barrierNoise(),r.fluidLevelFloodednessNoise(),r.fluidLevelSpreadNoise(),r.lavaNoise(),r.temperature(),r.vegetation(),islands,r.erosion(),depth,r.ridges(),r.initialDensityWithoutJaggedness(),r.finalDensity(),r.veinToggle(),r.veinRidged(),r.veinGap());
        var settings=new NoiseGeneratorSettings(vanilla.noiseSettings(),vanilla.defaultBlock(),vanilla.defaultFluid(),router,vanilla.surfaceRule(),vanilla.spawnTarget(),vanilla.seaLevel(),vanilla.disableMobGeneration(),vanilla.isAquifersEnabled(),vanilla.oreVeinsEnabled(),vanilla.useLegacyRandomSource());
        var composed=org.wodichka.worldgen_editor.world.IslandNoiseComposition.compose(settings,densities.asLookup());
        var binding=new org.wodichka.worldgen_editor.world.GenerationBinding();binding.set(new org.wodichka.worldgen_editor.world.GenerationContext(2,config,5,access.registryOrThrow(Registries.BIOME)));
        var bound=composed.noiseRouter().mapAll(function->{if(function instanceof org.wodichka.worldgen_editor.world.IslandContinentsFunction island)island.bind(binding);return function;});
        GenerationContextTest.check(bound.continents().compute(new DensityFunction.SinglePointContext(16000,63,0))<-.7,"Nested island channel escaped the ocean after rewriting its continental child");
    }

}
