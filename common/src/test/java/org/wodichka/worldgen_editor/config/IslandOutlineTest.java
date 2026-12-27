package org.wodichka.worldgen_editor.config;

import com.google.gson.*;
import org.wodichka.worldgen_editor.world.IslandMask;
import java.nio.charset.StandardCharsets;

public final class IslandOutlineTest {
    public static void run()throws Exception {
        try(var stream=IslandOutlineTest.class.getResourceAsStream("/island-outlines.json")) {
            var cases=JsonParser.parseReader(new java.io.InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonArray();int count=0;
            for(var item:cases){var row=item.getAsJsonObject();var config=IslandConfigLoader.parse(row.get("config"));var mask=new IslandMask(config,Long.parseLong(row.get("seed").getAsString()));
                for(var value:row.getAsJsonArray("points")){var p=value.getAsJsonArray();double result=mask.sample(p.get(0).getAsDouble(),p.get(1).getAsDouble());
                    if(Math.abs(result-p.get(2).getAsDouble())>1e-12)throw new AssertionError("Outline Java/JS mismatch: "+row.get("name")+" "+p+" != "+result);count++;}
                if(!IslandConfigLoader.parse(IslandConfigLoader.toJson(config)).equals(config))throw new AssertionError("Outline serialization lost data");
                if(config.hasOutlines()){
                    var json=IslandConfigLoader.toJson(config);json.remove("painted_map");
                    if(PresetDocument.parse(json).generationVersion()!=3)throw new AssertionError("Outline preset did not select version 3");
                    json.addProperty("generation_version",2);
                    try{PresetDocument.parse(json);throw new AssertionError("Old version accepted an outline");}catch(IslandConfigException expected){}
                    for(String invalid:new String[]{"null","{}","{\"radius_x\":1,\"radius_z\":1}","{\"radius_x\":\"1\",\"radius_z\":1}"}){
                        json=IslandConfigLoader.toJson(config);json.getAsJsonArray("entries").get(1).getAsJsonObject().add("outline",JsonParser.parseString(invalid));
                        try{IslandConfigLoader.parse(json);throw new AssertionError("Invalid outline accepted");}catch(IslandConfigException expected){}
                    }
                }
            }
            var oceanConfigJson = JsonParser.parseString("{\"enabled\":true,\"entries\":[{\"type\":\"outlined_ocean\",\"name\":\"Painted Ocean 1\",\"x\":0,\"z\":0,\"radius_x\":16,\"radius_z\":16,\"rotation\":0,\"temperature\":\"warm\",\"carve_land\":false,\"roughness\":0,\"shore_width\":0.001,\"outline\":{\"radius_x\":16,\"radius_z\":16,\"mask\":{\"version\":1,\"step\":4,\"size\":64,\"tiles\":[{\"x\":0,\"z\":0,\"runs\":[1,65535,65535,4095,0,0]}]}}}],\"painted_ocean\":{\"version\":1,\"step\":4,\"size\":64,\"tiles\":[{\"x\":1,\"z\":1,\"runs\":[1,65535,65535,4095,0,0]}]}}").getAsJsonObject();
            var oceanConfig = IslandConfigLoader.parse(oceanConfigJson);
            if (!IslandConfigLoader.parse(IslandConfigLoader.toJson(oceanConfig)).equals(oceanConfig)) throw new AssertionError("Ocean outline serialization lost data");
            if (PresetDocument.parse(IslandConfigLoader.toJson(oceanConfig)).generationVersion() != 5) throw new AssertionError("Ocean outline did not select version 5");
            var oldVersion = IslandConfigLoader.toJson(oceanConfig); oldVersion.addProperty("generation_version", 4);
            try { PresetDocument.parse(oldVersion); throw new AssertionError("v4 accepted ocean outline"); } catch (IslandConfigException expected) {}
            var badCarve = JsonParser.parseString("{\"enabled\":true,\"entries\":[{\"type\":\"island\",\"name\":\"Bad\",\"x\":0,\"z\":0,\"radius\":50,\"carve_land\":false}]}").getAsJsonObject();
            try { IslandConfigLoader.parse(badCarve); throw new AssertionError("Land entry accepted carve_land"); } catch (IslandConfigException expected) {}
            var badOceanClimate = JsonParser.parseString("{\"enabled\":true,\"entries\":[{\"type\":\"ocean\",\"name\":\"Bad\",\"x\":0,\"z\":0,\"radius\":50,\"temperature\":\"minecraft:mushroom\"}]}").getAsJsonObject();
            try { IslandConfigLoader.parse(badOceanClimate); throw new AssertionError("Ocean entry accepted mushroom climate"); } catch (IslandConfigException expected) {}
            String mask128 = "{\"version\":1,\"step\":4,\"size\":64,\"tiles\":[{\"x\":-1,\"z\":-1,\"runs\":[4096,65535,65535]},{\"x\":0,\"z\":-1,\"runs\":[4096,65535,65535]},{\"x\":-1,\"z\":0,\"runs\":[4096,65535,65535]},{\"x\":0,\"z\":0,\"runs\":[4096,65535,65535]}]}";
            String assembled = "{\"type\":\"outlined_island\",\"name\":\"Assembled\",\"x\":0,\"z\":0,\"radius_x\":256,\"radius_z\":256,\"rotation\":0,\"roughness\":0,\"shore_width\":0.001,\"outline\":{\"radius_x\":256,\"radius_z\":256,\"mask\":" + mask128 + "}}";
            if (new org.wodichka.worldgen_editor.world.IslandMask(IslandConfigLoader.parse(JsonParser.parseString("{\"enabled\":true,\"entries\":[" + assembled + "],\"painted_ocean\":" + mask128 + "}")), 1L).sample(0, 0) != 0.0D)
                throw new AssertionError("painted_ocean must carve assembled outlined_island");
            if (new org.wodichka.worldgen_editor.world.IslandMask(IslandConfigLoader.parse(JsonParser.parseString("{\"enabled\":true,\"entries\":[" + assembled + ",{\"type\":\"ocean\",\"name\":\"Cut\",\"x\":0,\"z\":0,\"radius\":120,\"carve_land\":true}]}")), 1L).sample(0, 0) != 0.0D)
                throw new AssertionError("parametric carving ocean must carve assembled outlined_island");
            if (new org.wodichka.worldgen_editor.world.IslandMask(IslandConfigLoader.parse(JsonParser.parseString("{\"enabled\":true,\"entries\":[" + assembled + ",{\"type\":\"ocean\",\"name\":\"Tint\",\"x\":0,\"z\":0,\"radius\":120,\"carve_land\":false}]}")), 1L).sample(0, 0) != 1.0D)
                throw new AssertionError("non-carving ocean must preserve assembled outlined_island");
            System.out.println("Island outline Java/JS parity and serialization passed: "+count+" samples");
        }
    }
}
