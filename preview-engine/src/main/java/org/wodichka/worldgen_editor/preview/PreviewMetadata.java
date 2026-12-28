package org.wodichka.worldgen_editor.preview;

import com.google.gson.*;
import java.nio.file.*;
import java.util.Map;

/** Export version-specific capabilities without starting a server or a Minecraft level. */
public final class PreviewMetadata {
    public static void main(String[] args)throws Exception {
        var registries=PreviewWorld.bootstrap();String minecraft=args[1],loader=args[2];
        var catalog=PreviewCatalog.create(registries,Map.of("minecraft","Minecraft"),new JsonObject());
        catalog.addProperty("resources",PreviewWorld.resourceFingerprint());catalog.addProperty("accuracy","verified");
        catalog.add("world_presets",JsonParser.parseString("[\"minecraft:normal\"]"));
        var info=new JsonObject();info.addProperty("protocol",3);info.addProperty("minecraft",minecraft);info.addProperty("loader",loader);info.addProperty("profile_runtime_revision",3);
        info.add("supported_generation_versions",JsonParser.parseString("[1,2,3,4,5]"));
        var caps=JsonParser.parseString("[\"painted_map_v1\",\"climate_selections_v1\",\"climate_filter_v2\",\"ocean_temperature_v1\",\"island_outline_v1\",\"ocean_outline_v1\",\"coast_profile_v1\",\"natural_coast_v1\"]").getAsJsonArray();
        if(!Boolean.getBoolean("wge.preview.portable"))caps.add("profiles_v1");info.add("capabilities",caps);
        var metadata=new JsonObject();metadata.add("info",info);metadata.add("catalog",catalog);
        var output=Path.of(args[0]);Files.createDirectories(output.getParent());Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(metadata));
    }
}
