package org.wodichka.worldgen_editor.verification;

import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.server.level.ServerLevel;
import org.wodichka.worldgen_editor.world.*;
import org.wodichka.worldgen_editor.config.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;

/** Compare a separately booted release world with the externally loaded preview profile. */
final class ForgePreviewParity {
    private static final HttpClient HTTP=HttpClient.newHttpClient();
    private static JsonObject post(String path,JsonObject body)throws Exception {
        body.addProperty("profile",System.getProperty("wge.preview.profile","vanilla"));body.addProperty("target","forge-1.20.1");
        var response=HTTP.send(HttpRequest.newBuilder(URI.create(System.getProperty("wge.preview.url")+"/api/"+path)).timeout(Duration.ofSeconds(120)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=200)throw new AssertionError(response.body());return JsonParser.parseString(response.body()).getAsJsonObject();
    }
    private static JsonObject tile(String session,int x,int y,int z,boolean surface)throws Exception {
        var request=new JsonObject();request.addProperty("session",session);request.addProperty("client","release-parity");request.addProperty("request",100000);request.addProperty("x",x);request.addProperty("z",z);request.addProperty("y",y);request.addProperty("size",1);request.addProperty("step",1);request.addProperty("height_mode",surface?"surface":"slice");return post("tile",request);
    }
    private static String biome(JsonObject tile){return tile.getAsJsonArray("palette").get(tile.getAsJsonArray("biomes").get(0).getAsInt()).getAsString();}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static JsonObject verify(ServerLevel level)throws Exception {
        var context=IslandWorldState.context();var generator=(NoiseBasedChunkGenerator)level.getChunkSource().getGenerator();var noise=level.getChunkSource().randomState();
        var request=new JsonObject();request.addProperty("seed",Long.toString(level.getSeed()));request.addProperty("generation_version",context.generationVersion());request.addProperty("coast_revision",3);request.add("config",IslandConfigLoader.toJson(context.config()));
        var session=post("session",request);String id=session.get("session").getAsString();int biomes=0,heights=0,climates=0;
        var points=new java.util.ArrayList<BlockPos>();
        for(int x:new int[]{-16000,-6256,-6200,-545,-257,-1,0,99,330,513,6200,6256,16000})for(int z:new int[]{-419,-168,0,255})points.add(new BlockPos(x,0,z));
        for(int[] point:new int[][]{{2800,1800},{2500,1800},{3100,1800},{2800,1500},{2800,2100}})points.add(new BlockPos(point[0],0,point[1]));
        for(var point:points){int x=point.getX(),z=point.getZ();
            int height=generator.getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,level,noise)-1;
            for(int y:new int[]{height,300,0,-32}){String actual=level.getBiome(new BlockPos(x,y,z)).unwrapKey().orElseThrow().location().toString();String expected=biome(tile(id,x,y,z,false));require(actual.equals(expected),"Modded biome mismatch at "+x+","+y+","+z+": "+actual+" != "+expected);biomes++;}
            var top=tile(id,x,height,z,true);require(top.getAsJsonArray("heights").get(0).getAsInt()==height,"Modded height mismatch at "+x+","+z);require(biome(top).equals(level.getBiome(new BlockPos(x,height,z)).unwrapKey().orElseThrow().location().toString()),"Modded surface biome mismatch");heights++;
        }
        if(context.generationVersion()==5){
            var original=(IslandBiomeSource)generator.getBiomeSource();var catalog=new BiomeClimateCatalog(context.biomes(),original.delegate().possibleBiomes());
            for(var choice:IslandTemperature.values()){
                if(choice==IslandTemperature.STANDARD||catalog.candidates(choice).isEmpty())continue;
                var config=IslandConfigLoader.toJson(context.config());config.addProperty("temperature",choice.id());
                var changed=new GenerationContext(level.getSeed(),IslandConfigLoader.parse(config),5,context.biomes());var binding=new GenerationBinding();binding.set(changed);
                var source=IslandBiomeSource.forPreset(original.delegate(),"verification",5,level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME));source.bind(binding);source.seaLevel(generator.getSeaLevel());
                var manager=new BiomeManager((x,y,z)->source.getNoiseBiome(x,y,z,noise.sampler()),BiomeManager.obfuscateSeed(level.getSeed()));
                var selection=request.deepCopy();selection.add("config",config);String selected=post("session",selection).get("session").getAsString();
                for(int x:new int[]{-257,0,330})for(int z:new int[]{-168,0})for(int y:new int[]{300,0}){String actual=manager.getBiome(new BlockPos(x,y,z)).unwrapKey().orElseThrow().location().toString();require(actual.equals(biome(tile(selected,x,y,z,false))),"Climate mismatch: "+choice.id()+" at "+x+","+y+","+z);climates++;}
            }
        }
        var result=new JsonObject();result.addProperty("resources",session.get("resources").getAsString());result.addProperty("biome_samples",biomes);result.addProperty("base_height_samples",heights);result.addProperty("climate_samples",climates);result.addProperty("mismatches",0);return result;
    }
}
