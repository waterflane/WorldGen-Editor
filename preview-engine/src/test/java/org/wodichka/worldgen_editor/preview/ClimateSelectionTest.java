package org.wodichka.worldgen_editor.preview;

import com.google.gson.*;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.*;
import org.wodichka.worldgen_editor.config.*;
import org.wodichka.worldgen_editor.world.*;

final class ClimateSelectionTest {
    static void nativeIsolation()throws Exception {
        var access=PreviewWorld.bootstrap();var json=JsonParser.parseString("{\"enabled\":true,\"entries\":[{\"x\":0,\"z\":0,\"radius\":500}]}");
        var vanilla=new PreviewWorld(json,2,5);var delegate=((IslandBiomeSource)vanilla.generator().getBiomeSource()).delegate();
        var settings=access.registryOrThrow(net.minecraft.core.registries.Registries.NOISE_SETTINGS).get(net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld"));
        var first=new PreviewWorld(json,2,5,access,delegate,settings,null);var second=new PreviewWorld(json,3,5,access,delegate,settings,null);
        var method=MultiNoiseBiomeSource.class.getDeclaredMethod("parameters");method.setAccessible(true);
        Object original=method.invoke(delegate),a=method.invoke(((IslandBiomeSource)first.generator().getBiomeSource()).delegate()),b=method.invoke(((IslandBiomeSource)second.generator().getBiomeSource()).delegate());
        GenerationContextTest.check(original!=a&&original!=b&&a!=b,"Session climate tables are shared through the preset registry");
        for(int x:new int[]{-257,0,99}){
            GenerationContextTest.check(first.surfaceY(x,255)==vanilla.surfaceY(x,255),"Isolated parameters changed height");
            GenerationContextTest.check(first.biomeId(x,0,255).equals(vanilla.biomeId(x,0,255)),"Isolated parameters changed biome");
        }
        System.out.println("Native climate parameter lists are independent per session and retain vanilla results");
    }
    static void run(Registry<Biome> biomes)throws Exception {
        var json=JsonParser.parseString("{\"enabled\":true,\"generation_version\":5,\"temperature\":\"minecraft:mushroom\",\"entries\":[{\"x\":0,\"z\":0,\"radius\":500}]}").getAsJsonObject();
        var catalog = new BiomeClimateCatalog(biomes);
        for (var temperature : java.util.List.of(IslandTemperature.COLD, IslandTemperature.TEMPERATE, IslandTemperature.WARM)) {
            for (var special : catalog.candidates(IslandTemperature.MUSHROOM))
                GenerationContextTest.check(!catalog.matches(special, temperature), "Special biome leaked into " + temperature);
            for (var river : java.util.List.of(Biomes.RIVER, Biomes.FROZEN_RIVER))
                GenerationContextTest.check(!catalog.candidates(temperature).contains(biomes.getHolderOrThrow(river)), "River leaked into land candidates");
        }

        for(var cave:java.util.List.of(Biomes.LUSH_CAVES,Biomes.DRIPSTONE_CAVES,Biomes.DEEP_DARK))
            GenerationContextTest.check(!catalog.candidates(IslandTemperature.NATURAL).contains(biomes.getHolderOrThrow(cave)),"Forge cave tags leaked an underground biome into surface candidates");
        for (int version = 1; version <= 5; version++) {
            for (String temperature : java.util.List.of("warm", "temperate", "cold")) {
                var preset = JsonParser.parseString("{\"enabled\":true,\"entries\":[{\"x\":0,\"z\":0,\"radius\":500,\"temperature\":\"" + temperature + "\"}]}");
                var context = new GenerationContext(2, IslandConfigLoader.parse(preset), version, biomes);
                var land = context.mask().sampleInfo(0, 0).landSource();
                for (var input : java.util.List.of(Biomes.MUSHROOM_FIELDS, Biomes.OCEAN)) {
                    var result = context.biomeRules().landBiome(1, land, biomes.getHolderOrThrow(input), 0, 0);
                    GenerationContextTest.check(!result.is(Biomes.MUSHROOM_FIELDS), "Legacy special climate leak " + version);
                }
                if (version >= 2) {
                    var river = context.biomeRules().landBiome(1, land, biomes.getHolderOrThrow(Biomes.FROZEN_RIVER), 0, 0);
                    GenerationContextTest.check(river.is(temperature.equals("cold") ? Biomes.FROZEN_RIVER : Biomes.RIVER), "River climate mismatch " + version);
                }
            }
        }
        var config=PresetDocument.parse(json).config();
        GenerationContextTest.check(config.equals(IslandConfigLoader.parse(IslandConfigLoader.toJson(config))),"Climate settings roundtrip");
        var ctx=new GenerationContext(2,config,5,biomes);var rules=ctx.biomeRules();var source=ctx.mask().sampleInfo(0,0).landSource();
        var plains=biomes.getHolderOrThrow(Biomes.PLAINS);
        GenerationContextTest.check(rules.landBiome(1,source,plains,0,0).is(Biomes.MUSHROOM_FIELDS),"Root category not inherited");
        GenerationContextTest.check(rules.landBiome(1,source,biomes.getHolderOrThrow(Biomes.RIVER),0,0).is(Biomes.RIVER),"Category replaced river");
        GenerationContextTest.check(rules.landBiome(1,source,biomes.getHolderOrThrow(Biomes.LUSH_CAVES),0,0).is(Biomes.LUSH_CAVES),"Category replaced cave");
        GenerationContextTest.check(rules.oceanBiome(.04,source,plains,0,0).is(Biomes.DEEP_OCEAN),"Category changed ocean policy");
        json.getAsJsonArray("entries").get(0).getAsJsonObject().addProperty("temperature","natural");
        var natural=new GenerationContext(2,IslandConfigLoader.parse(json),5,biomes);
        GenerationContextTest.check(natural.biomeRules().landBiome(1,natural.mask().sampleInfo(0,0).landSource(),plains,0,0).equals(plains),"Natural did not override root");
        json.getAsJsonArray("entries").get(0).getAsJsonObject().addProperty("temperature","cold");
        var cold=new GenerationContext(2,IslandConfigLoader.parse(json),5,biomes);
        GenerationContextTest.check(new BiomeClimateCatalog(biomes).matches(cold.biomeRules().landBiome(1,cold.mask().sampleInfo(0,0).landSource(),plains,0,0),IslandTemperature.COLD),"Island climate did not override root");
        json.addProperty("temperature","biomesoplenty:mushroom");
        try{new GenerationContext(2,IslandConfigLoader.parse(json),5,biomes);throw new AssertionError("Missing mod category accepted");}catch(IllegalArgumentException expected){}
        json.addProperty("temperature","temperate");json.addProperty("generation_version",4);
        try{PresetDocument.parse(json);throw new AssertionError("Legacy generation accepted root climate");}catch(IslandConfigException expected){}
        for(String invalid:new String[]{"unknown:group","frozen","", "42"}){json.addProperty("temperature",invalid);try{IslandConfigLoader.parse(json);throw new AssertionError("Invalid climate accepted");}catch(IslandConfigException expected){}}
        System.out.println("Generation 5 climate inheritance, categories, protected biomes and validation passed");
    }
}
