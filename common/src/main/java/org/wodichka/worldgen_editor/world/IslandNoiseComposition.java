package org.wodichka.worldgen_editor.world;

import net.minecraft.world.level.levelgen.*;

/** Derive an isolated WGE graph from the loaded generator, without editing registry entries. */
public final class IslandNoiseComposition {
    private IslandNoiseComposition(){}
    private static DensityFunction canonical(DensityFunction input){
        while(input instanceof DensityFunctions.HolderHolder holder)input=holder.function().value();
        final DensityFunction[] last={null},child={null};
        var result=input.mapAll(function->{child[0]=last[0];last[0]=function;return function;});
        // Datapacks expose router channels as add(0, reference), while terrain uses the reference directly.
        for(var candidate:new DensityFunction[]{last[0],child[0]})if(candidate!=null&&(result.equals(DensityFunctions.add(DensityFunctions.zero(),candidate))||result.equals(DensityFunctions.mul(DensityFunctions.constant(1),candidate)))){
            var value=candidate;while(value instanceof DensityFunctions.HolderHolder holder)value=holder.function().value();return value;
        }
        return result;
    }
    private static DensityFunction terrainContinents(DensityFunction input){
        final DensityFunction[] noise={null},cached={null};final boolean[] found={false};
        input.mapAll(new DensityFunction.Visitor(){
            public DensityFunction.NoiseHolder visitNoise(DensityFunction.NoiseHolder holder){
                found[0]=holder.noiseData().unwrapKey().map(key->key.location().getNamespace().equals("minecraft")&&java.util.Set.of("continentalness","continentalness_large").contains(key.location().getPath())).orElse(false);return holder;
            }
            public DensityFunction apply(DensityFunction function){
                if(found[0]){noise[0]=function;found[0]=false;}
                if(noise[0]!=null){
                    if(function instanceof DensityFunctions.HolderHolder holder&&holder.function().value().equals(noise[0]))noise[0]=function;
                    else if(function.equals(DensityFunctions.flatCache(noise[0]))||function.equals(DensityFunctions.cache2d(noise[0]))){noise[0]=function;cached[0]=function;}
                }
                return function;
            }
        });
        // Preserve vanilla cache placement; modded biome remapping can wrap the terrain's continentalness.
        return cached[0]!=null?cached[0]:canonical(input);
    }
    public static NoiseGeneratorSettings compose(NoiseGeneratorSettings original){return compose(original,null);}
    private static boolean matches(DensityFunction value,DensityFunction target){return value.equals(target)||value instanceof DensityFunctions.HolderHolder holder&&holder.function().value().equals(target);}
    private static DensityFunction named(net.minecraft.core.HolderGetter<DensityFunction> densities,String id){return densities==null?null:densities.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DENSITY_FUNCTION,new net.minecraft.resources.ResourceLocation(id))).map(holder->canonical(holder.value())).orElse(null);}
    public static NoiseGeneratorSettings compose(NoiseGeneratorSettings original,net.minecraft.core.HolderGetter<DensityFunction> densities){
        var router=original.noiseRouter();
        if(router.finalDensity() instanceof IslandCoastFunction)return original;
        final DensityFunction continents=terrainContinents(router.continents());
        if(continents.minValue()==continents.maxValue())throw new IllegalArgumentException("Unsupported constant continentalness graph for WGE version 3");
        final boolean[] externalTerrain={false},tectonicTerrain={false};
        router.mapAll(new DensityFunction.Visitor(){
            public DensityFunction apply(DensityFunction function){return function;}
            public DensityFunction.NoiseHolder visitNoise(DensityFunction.NoiseHolder noise){noise.noiseData().unwrapKey().ifPresent(key->{String namespace=key.location().getNamespace();if(!namespace.equals("minecraft"))externalTerrain[0]=true;if(namespace.equals("tectonic"))tectonicTerrain[0]=true;});return noise;}
        });
        final boolean moddedOcean=externalTerrain[0]||!continents.equals(canonical(router.continents()));
        // Registry decoding getters create forward references for missing keys. Never probe an absent mod.
        var tectonicContinents=tectonicTerrain[0]?named(densities,"tectonic:noise/raw_continents"):null;var tectonicIslands=tectonicTerrain[0]?named(densities,"tectonic:noise/raw_islands"):null;var tectonicDepth=tectonicTerrain[0]?named(densities,"tectonic:depth"):null;
        boolean[] usesTectonic={false};if(tectonicContinents!=null)router.mapAll(function->{if(matches(function,tectonicContinents))usesTectonic[0]=true;return function;});
        final var continentalTargets=usesTectonic[0]?java.util.stream.Stream.of(tectonicIslands,tectonicContinents).filter(java.util.Objects::nonNull).toList():java.util.List.of(continents);
        final DensityFunction depthTarget=usesTectonic[0]&&tectonicDepth!=null?tectonicDepth:canonical(router.depth()),ridges=router.ridges();
        int[] depthReplaced={0};
        // Match depth before inserting identity-bearing WGE functions into its children.
        var withDepth=router.mapAll(function->{
            if(depthTarget.minValue()!=depthTarget.maxValue()&&matches(function,depthTarget)){depthReplaced[0]++;return new IslandDepthFunction(function instanceof DensityFunctions.HolderHolder holder?holder.function().value():function,ridges,original.seaLevel());}
            return function;
        });
        if(depthReplaced[0]==0&&depthTarget.minValue()!=depthTarget.maxValue())throw new IllegalArgumentException("Could not locate the pre-cave depth graph for WGE");
        var mapped=withDepth;
        // Tectonic raw_islands contains raw_continents. Wrap the outer target before
        // rewriting its children, or their new WGE identities prevent an exact match.
        for(var target:continentalTargets){
            int[] replaced={0};
            mapped=mapped.mapAll(function->{
                if(matches(function,target)){replaced[0]++;return new IslandContinentsFunction(function instanceof DensityFunctions.HolderHolder holder?holder.function().value():function,moddedOcean);}
                return function;
            });
            if(replaced[0]==0)throw new IllegalArgumentException("Could not locate the effective continentalness graph for WGE");
        }
        var result=new NoiseRouter(mapped.barrierNoise(),mapped.fluidLevelFloodednessNoise(),mapped.fluidLevelSpreadNoise(),mapped.lavaNoise(),
            mapped.temperature(),mapped.vegetation(),mapped.continents(),mapped.erosion(),mapped.depth(),mapped.ridges(),
            new IslandCoastFunction(mapped.initialDensityWithoutJaggedness(),original.seaLevel()),
            new IslandCoastFunction(mapped.finalDensity(),original.seaLevel()),mapped.veinToggle(),mapped.veinRidged(),mapped.veinGap());
        return new NoiseGeneratorSettings(original.noiseSettings(),original.defaultBlock(),original.defaultFluid(),result,
            original.surfaceRule(),original.spawnTarget(),original.seaLevel(),original.disableMobGeneration(),
            original.isAquifersEnabled(),original.oreVeinsEnabled(),original.useLegacyRandomSource());
    }
}
