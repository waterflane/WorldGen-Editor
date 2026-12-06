package org.wodichka.worldgen_editor.world;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import org.wodichka.worldgen_editor.config.IslandTemperature;
import java.util.*;

/** Shared, registry-backed climate choices. No display-name or substring classification. */
public final class BiomeClimateCatalog {
    private final List<Holder<Biome>> surface;
    private final Set<Holder<Biome>> surfaceSet;
    public BiomeClimateCatalog(Registry<Biome> registry) {this(registry,Set.of());}
    public BiomeClimateCatalog(Registry<Biome> registry,Set<Holder<Biome>> overworld) {
        surface=registry.holders().filter(b->(tagged(b,"minecraft:is_overworld")||overworld.contains(b))&&eligible(b)).sorted(Comparator.comparing(BiomeClimateCatalog::id)).map(b->(Holder<Biome>)b).toList();
        surfaceSet=Set.copyOf(surface);
    }
    public static String id(Holder<Biome> biome){return biome.unwrapKey().orElseThrow().location().toString();}
    public static boolean tagged(Holder<Biome> biome,String id){return biome.is(TagKey.create(Registries.BIOME,ResourceLocation.parse(id)));}
    public static boolean surface(Holder<Biome> b){
        return tagged(b,"minecraft:is_overworld")&&eligible(b);
    }
    private static boolean convention(Holder<Biome> b,String name){return tagged(b,"c:"+name)||tagged(b,"forge:"+name)||tagged(b,"c:"+name.substring(3));}
    private static boolean eligible(Holder<Biome> b){
        return !Set.of("minecraft:lush_caves","minecraft:dripstone_caves","minecraft:deep_dark", "minecraft:river", "minecraft:frozen_river",
                "minecraft:beach", "minecraft:snowy_beach", "minecraft:stony_shore",
                "minecraft:ocean", "minecraft:deep_ocean", "minecraft:frozen_ocean",
                "minecraft:deep_frozen_ocean", "minecraft:cold_ocean", "minecraft:deep_cold_ocean",
                "minecraft:lukewarm_ocean", "minecraft:deep_lukewarm_ocean", "minecraft:warm_ocean").contains(id(b))
                && !convention(b,"is_underground") && !convention(b,"is_cave") && !tagged(b,"minecraft:is_nether")&&!tagged(b,"minecraft:is_end")&&!tagged(b,"minecraft:is_ocean") && !convention(b,"is_ocean") && !convention(b,"is_river")
                && !tagged(b,"minecraft:is_river") && !tagged(b,"minecraft:is_beach") && !convention(b,"is_beach")
                && !tagged(b,"terralith:caves") && !tagged(b,"c:caves");
    }
    public List<Holder<Biome>> surface(){return surface;}
    public List<Holder<Biome>> candidates(IslandTemperature choice){return surface.stream().filter(b->matches(b,choice)).toList();}
    public boolean special(Holder<Biome> biome) {
        return Arrays.stream(IslandTemperature.values()).filter(IslandTemperature::special)
                .anyMatch(choice -> matches(biome, choice));
    }
    public boolean matches(Holder<Biome> b,IslandTemperature choice){
        if(!surfaceSet.contains(b))return false;
        if (choice == IslandTemperature.COLD || choice == IslandTemperature.TEMPERATE || choice == IslandTemperature.WARM) {
            if (special(b)) return false;
        }
        String id=id(b);
        return switch(choice){
            case STANDARD,NATURAL->true;
            case COLD->convention(b,"is_cold")||convention(b,"is_cold/overworld")||convention(b,"is_snowy")||b.value().getBaseTemperature()<.2f;
            case WARM->!(matches(b,IslandTemperature.COLD))&&(convention(b,"is_hot")||convention(b,"is_hot/overworld")||tagged(b,"minecraft:is_jungle")||tagged(b,"minecraft:is_savanna")||b.value().getBaseTemperature()>=1f);
            case TEMPERATE->!matches(b,IslandTemperature.COLD)&&!matches(b,IslandTemperature.WARM);
            case MUSHROOM->id.equals("minecraft:mushroom_fields");
            case BOP_MUSHROOM->id.startsWith("biomesoplenty:")&&(convention(b,"is_mushroom")||id.equals("biomesoplenty:fungal_jungle"));
            case BOP_MAGICAL->id.startsWith("biomesoplenty:")&&convention(b,"is_magical");
            case BOP_HAUNTED->id.startsWith("biomesoplenty:")&&convention(b,"is_spooky");
            case BOP_VOLCANIC->Set.of("biomesoplenty:volcano","biomesoplenty:volcanic_plains").contains(id);
            case BOP_WASTELAND->Set.of("biomesoplenty:wasteland","biomesoplenty:wasteland_steppe","biomesoplenty:crag").contains(id);
            case TERRALITH_MUSHROOM->id.startsWith("terralith:")&&convention(b,"is_mushroom");
            case TERRALITH_MYSTICAL->id.startsWith("terralith:")&&tagged(b,"terralith:mystical");
            case TERRALITH_VOLCANIC->id.startsWith("terralith:")&&tagged(b,"terralith:volcanic");
        };
    }
}
