package org.wodichka.worldgen_editor.verification;

import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.wodichka.worldgen_editor.config.*;
import org.wodichka.worldgen_editor.world.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;

/** Separate test mod, loaded alongside the production-remapped WGE jar. */
@Mod("wge_release_verification")
public final class ReleaseVerification {
    private final HttpClient http=HttpClient.newHttpClient();
    public ReleaseVerification(){MinecraftForge.EVENT_BUS.addListener(this::verify);}
    private JsonObject post(String path,JsonObject body)throws Exception {
        var response=http.send(HttpRequest.newBuilder(URI.create(System.getProperty("wge.preview.url")+"/api/"+path)).timeout(java.time.Duration.ofSeconds(60)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=200)throw new AssertionError(response.body());return JsonParser.parseString(response.body()).getAsJsonObject();
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private JsonObject tile(String session,int x,int y,int z,boolean surface)throws Exception {
        var query=new JsonObject();query.addProperty("session",session);query.addProperty("request",100000);query.addProperty("x",x);query.addProperty("z",z);query.addProperty("size",1);query.addProperty("step",1);query.addProperty("height_mode",surface?"surface":"slice");query.addProperty("y",y);return post("tile",query);
    }
    private static String biome(JsonObject tile){return tile.getAsJsonArray("palette").get(tile.getAsJsonArray("biomes").get(0).getAsInt()).getAsString();}
    private void verify(ServerStartedEvent event){
        if(System.getProperty("wge.preview.url")==null)return;
        try{
            var level=event.getServer().overworld();var context=IslandWorldState.context();require(context!=null,"WGE context was not bound");
            var generator=(NoiseBasedChunkGenerator)level.getChunkSource().getGenerator();var noise=level.getChunkSource().randomState();
            var request=new JsonObject();request.addProperty("seed",Long.toString(level.getSeed()));request.addProperty("generation_version",context.generationVersion());request.addProperty("coast_revision",3);request.add("config",IslandConfigLoader.toJson(context.config()));
            String session=post("session",request).get("session").getAsString();int biomes=0,heights=0,chunks=0,categories=0;
            var points=new java.util.ArrayList<int[]>();
            for(int x:new int[]{-545,-257,-1,0,99,330,513,8000})for(int z:new int[]{-419,-168,-20,0,255})points.add(new int[]{x,z});
            for(int x:new int[]{-516,-500,-499,-484})for(int z:new int[]{734,750,751,766})points.add(new int[]{x,z});
            String reportedBiome=null;int reportedHeight=0;
            for(var point:points){int x=point[0],z=point[1];
                int height=generator.getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,level,noise)-1;
                for(int y:new int[]{height,300,0,-32}){String actual=level.getBiome(new BlockPos(x,y,z)).unwrapKey().orElseThrow().location().toString();require(actual.equals(biome(tile(session,x,y,z,false))),"Biome mismatch at "+x+","+y+","+z);biomes++;}
                if(x==-500&&z==750){reportedHeight=height;reportedBiome=level.getBiome(new BlockPos(x,height,z)).unwrapKey().orElseThrow().location().toString();}
                var top=tile(session,x,height,z,true);require(top.getAsJsonArray("heights").get(0).getAsInt()==height,"Base height mismatch at "+x+","+z);require(biome(top).equals(level.getBiome(new BlockPos(x,height,z)).unwrapKey().orElseThrow().location().toString()),"Surface biome mismatch");heights++;
                if(Math.abs(x)<400&&Math.abs(z)<200){level.getChunk(x>>4,z>>4);chunks++;}
            }
            if(context.generationVersion()==5)for(String choice:new String[]{"natural","cold","temperate","warm","minecraft:mushroom"}){
                var config=IslandConfigLoader.toJson(context.config());config.addProperty("temperature",choice);
                var candidate=new GenerationContext(level.getSeed(),IslandConfigLoader.parse(config),5,context.biomes());var binding=new GenerationBinding();binding.set(candidate);
                var source=IslandBiomeSource.forPreset(((IslandBiomeSource)generator.getBiomeSource()).delegate(),"verification",5,level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME));source.bind(binding);
                var manager=new BiomeManager((x,y,z)->source.getNoiseBiome(x,y,z,noise.sampler()),BiomeManager.obfuscateSeed(level.getSeed()));var changed=request.deepCopy();changed.add("config",config);String selected=post("session",changed).get("session").getAsString();
                for(int x:new int[]{-257,0,99,330})for(int z:new int[]{-168,0})for(int y:new int[]{300,0}){String actual=manager.getBiome(new BlockPos(x,y,z)).unwrapKey().orElseThrow().location().toString();require(actual.equals(biome(tile(selected,x,y,z,false))),"Climate mismatch: "+choice);categories++;}
            }
            var result=new JsonObject();result.addProperty("minecraft","1.20.1");result.addProperty("generation_version",context.generationVersion());result.addProperty("seed",Long.toString(level.getSeed()));result.addProperty("release_jar",true);result.addProperty("biome_samples",biomes);result.addProperty("base_height_samples",heights);result.addProperty("category_samples",categories);result.addProperty("finished_chunks",chunks);result.addProperty("mismatches",0);
            var reported=new JsonObject();reported.addProperty("x",-500);reported.addProperty("z",750);reported.addProperty("surface_y",reportedHeight);reported.addProperty("biome",reportedBiome);result.add("reported_coordinate",reported);
            Files.writeString(Path.of("release-parity-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
        }catch(Exception error){throw new IllegalStateException("Forge release parity failed",error);}
    }
}
