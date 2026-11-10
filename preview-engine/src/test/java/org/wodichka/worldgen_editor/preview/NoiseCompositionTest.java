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
        int checks=0;for(int x:new int[]{-16000,-513,-257,0,99,330,513,16000})for(int z:new int[]{-168,0,255}){
            int y=baseline.surfaceY(x,z);GenerationContextTest.check(adapted.surfaceY(x,z)==y,"Identity router wrapper changed terrain at "+x+","+z);
            GenerationContextTest.check(adapted.biomeId(x,y,z).equals(baseline.biomeId(x,y,z)),"Identity router wrapper changed biome");checks++;
        }
        System.out.println("Router identity wrapper regression passed: "+checks+" exact columns");
    }
}
