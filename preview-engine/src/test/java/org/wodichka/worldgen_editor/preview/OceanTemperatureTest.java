package org.wodichka.worldgen_editor.preview;

import com.google.gson.*;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.*;
import org.wodichka.worldgen_editor.config.*;
import org.wodichka.worldgen_editor.world.*;

/** Ocean policy is shared by the mod and preview, independent of delegate climate and Y. */
final class OceanTemperatureTest {
    static void run(Registry<Biome> biomes)throws Exception {
        int samples=0;
        for(int version:new int[]{1,2,3})for(String entry:new String[]{"standard","cold","warm","temperate"})
        for(String root:new String[]{"default","cold","warm","temperate"}) {
            var json=JsonParser.parseString("{\"enabled\":true,\"entries\":[{\"x\":0,\"z\":0,\"radius\":500}]}").getAsJsonObject();
            json.getAsJsonArray("entries").get(0).getAsJsonObject().addProperty("temperature",entry);
            var baseline=new GenerationContext(2,IslandConfigLoader.parse(json),version,biomes);
            if(!root.equals("default"))json.addProperty("ocean_temperature",root);
            var context=new GenerationContext(2,IslandConfigLoader.parse(json),version,biomes);
            var source=context.mask().sampleInfo(0,0).landSource();
            String expected=root.equals("default")?entry:root;
            for(int x:new int[]{-545,-1,0,513})for(double mask:new double[]{.04,.2})for(var key:java.util.List.of(Biomes.FROZEN_OCEAN,Biomes.WARM_OCEAN,Biomes.PLAINS,Biomes.LUSH_CAVES,Biomes.RIVER)) {
                var delegate=biomes.getHolderOrThrow(key);
                var ocean=context.biomeRules().oceanBiome(mask,source,delegate,x,-419);
                boolean allowed=switch(expected) {
                    case "cold" -> ocean.is(Biomes.FROZEN_OCEAN)||ocean.is(Biomes.DEEP_FROZEN_OCEAN)||ocean.is(Biomes.COLD_OCEAN)||ocean.is(Biomes.DEEP_COLD_OCEAN);
                    case "warm" -> ocean.is(Biomes.WARM_OCEAN)||ocean.is(Biomes.LUKEWARM_OCEAN)||ocean.is(Biomes.DEEP_LUKEWARM_OCEAN);
                    default -> ocean.is(mask<IslandTerrainHooks.DEEP_OCEAN_MASK?Biomes.DEEP_OCEAN:Biomes.OCEAN);
                };
                GenerationContextTest.check(allowed,"Ocean precedence failed: "+version+"/"+root+"/"+entry);
                GenerationContextTest.check(context.biomeRules().landBiome(.9,source,delegate,x,-419).equals(baseline.biomeRules().landBiome(.9,source,delegate,x,-419)),"Ocean setting changed land, cave or river");
                GenerationContextTest.check(context.mask().sample(x,-419)==baseline.mask().sample(x,-419),"Ocean setting changed mask");samples++;
            }
            // A deliberately frozen external ocean remains authoritative for every root setting.
            json.addProperty("outer_ocean","minecraft:deep_frozen_ocean");
            var external=new GenerationContext(2,IslandConfigLoader.parse(json),version,biomes);
            GenerationContextTest.check(external.biomeRules().outerOceanBiome().is(Biomes.DEEP_FROZEN_OCEAN),"Ocean temperature overrode outer_ocean");
        }
        // Painted ocean in open water never produces a normal-ocean halo or synthetic Painted land source.
        var paintedOceanOnly=JsonParser.parseString("{\"enabled\":true,\"generation_version\":5,\"outer_ocean\":\"minecraft:deep_ocean\",\"entries\":[],\"painted_ocean\":{\"version\":1,\"step\":4,\"size\":64,\"tiles\":[{\"x\":0,\"z\":0,\"runs\":[4,32768,65535,4092,0,0]}]}}").getAsJsonObject();
        var paintedCtx=new GenerationContext(2,IslandConfigLoader.parse(paintedOceanOnly),5,biomes);
        var openWater=paintedCtx.mask().sampleInfo(2,2);
        GenerationContextTest.check(openWater.value()==0.0D,"Painted ocean in open water raised mask above 0: "+openWater.value());
        GenerationContextTest.check(openWater.landSource()==null,"Painted ocean in open water created landSource");
        var oceanSrc=IslandBiomeSource.forPreset(new net.minecraft.world.level.biome.FixedBiomeSource(biomes.getHolderOrThrow(Biomes.WARM_OCEAN)),"test",5,biomes.asLookup());
        oceanSrc.binding().set(paintedCtx);
        var noHalo=oceanSrc.heightIndependentBiome(0,0);
        GenerationContextTest.check(noHalo!=null&&noHalo.is(Biomes.DEEP_OCEAN),"Painted ocean feather created normal-ocean halo: "+noHalo);

        // Assembled outlined_ocean: island shallow_ocean_width_blocks keeps island/map coastal temperature, ocean temperature starts deeper.
        var coastVsOcean=JsonParser.parseString("{\"enabled\":true,\"generation_version\":5,\"outer_ocean\":\"minecraft:deep_ocean\",\"ocean_temperature\":\"cold\",\"entries\":[{\"type\":\"island\",\"name\":\"Isle\",\"x\":0,\"z\":0,\"radius\":200,\"roughness\":0,\"shore_width\":0.1,\"coast\":{\"beach_width_blocks\":16,\"shallow_ocean_width_blocks\":64}},{\"type\":\"outlined_ocean\",\"name\":\"Warm Sea\",\"x\":320,\"z\":0,\"radius_x\":256,\"radius_z\":256,\"rotation\":0,\"temperature\":\"warm\",\"carve_land\":true,\"roughness\":0,\"shore_width\":0.001,\"outline\":{\"radius_x\":256,\"radius_z\":256,\"mask\":{\"version\":1,\"step\":4,\"size\":64,\"tiles\":[{\"x\":-1,\"z\":-1,\"runs\":[4096,65535,65535]},{\"x\":0,\"z\":-1,\"runs\":[4096,65535,65535]},{\"x\":-1,\"z\":0,\"runs\":[4096,65535,65535]},{\"x\":0,\"z\":0,\"runs\":[4096,65535,65535]}]}}}]}").getAsJsonObject();
        var coastCtx=new GenerationContext(2,IslandConfigLoader.parse(coastVsOcean),5,biomes);
        var shallowSample=coastCtx.mask().sampleInfo(120,0);
        var shallowWater=coastCtx.biomeRules().naturalCoastBiome(shallowSample.coast(),biomes.getHolderOrThrow(Biomes.WARM_OCEAN),120,0,shallowSample.landSource(),shallowSample.oceanSource(),50.0,63);
        GenerationContextTest.check(shallowWater!=null&&(shallowWater.is(Biomes.COLD_OCEAN)||shallowWater.is(Biomes.FROZEN_OCEAN)),"Island shallow band did not win over ocean object temperature: "+shallowWater);
        var deepSample=coastCtx.mask().sampleInfo(320,0);
        var deepSea=coastCtx.biomeRules().customCoastBiome(deepSample.coast(),biomes.getHolderOrThrow(Biomes.OCEAN),320,0,deepSample.landSource(),deepSample.oceanSource());
        GenerationContextTest.check(deepSea!=null&&(deepSea.is(Biomes.WARM_OCEAN)||deepSea.is(Biomes.LUKEWARM_OCEAN)||deepSea.is(Biomes.DEEP_LUKEWARM_OCEAN)),"Ocean object temperature did not apply outside shallow band: "+deepSea);

        // Natural ocean object preserves ocean delegate and maps land delegate to temperature-appropriate deep ocean.
        var naturalOceanJson=JsonParser.parseString("{\"enabled\":true,\"generation_version\":5,\"entries\":[{\"type\":\"ocean\",\"name\":\"Nat\",\"x\":0,\"z\":0,\"radius\":200,\"temperature\":\"natural\"}]}").getAsJsonObject();
        var naturalCtx=new GenerationContext(2,IslandConfigLoader.parse(naturalOceanJson),5,biomes);
        var natSrc=naturalCtx.mask().sampleInfo(0,0).oceanSource();
        GenerationContextTest.check(naturalCtx.biomeRules().oceanObjectBiome(natSrc,biomes.getHolderOrThrow(Biomes.WARM_OCEAN),0,0).is(Biomes.WARM_OCEAN),"Natural ocean did not preserve ocean delegate");
        GenerationContextTest.check(naturalCtx.biomeRules().oceanObjectBiome(natSrc,biomes.getHolderOrThrow(Biomes.SNOWY_PLAINS),0,0).is(Biomes.DEEP_FROZEN_OCEAN),"Natural ocean did not map cold land delegate to deep frozen ocean");

        // carve_land=false preserves island land while coloring deeper water outside island shallow band.
        coastVsOcean.getAsJsonArray("entries").get(1).getAsJsonObject().addProperty("carve_land",false);
        var nonCarveCtx=new GenerationContext(2,IslandConfigLoader.parse(coastVsOcean),5,biomes);
        GenerationContextTest.check(nonCarveCtx.mask().sample(140,0)>=IslandTerrainHooks.LAND_MASK,"carve_land=false carved island land");
        System.out.println("Ocean temperature precedence and unchanged land/mask checks passed: "+samples);
    }
}
