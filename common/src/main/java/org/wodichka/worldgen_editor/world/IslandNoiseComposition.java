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
                if(noise[0]!=null&&function.equals(DensityFunctions.flatCache(noise[0])))cached[0]=function;
                return function;
            }
        });
        // Preserve vanilla cache placement; modded biome remapping can wrap the terrain's continentalness.
        return cached[0]!=null?cached[0]:canonical(input);
    }
    public static NoiseGeneratorSettings compose(NoiseGeneratorSettings original){
        var router=original.noiseRouter();
        if(router.finalDensity() instanceof IslandCoastFunction)return original;
        final DensityFunction continents=terrainContinents(router.continents());
        if(continents.minValue()==continents.maxValue())throw new IllegalArgumentException("Unsupported constant continentalness graph for WGE version 3");
        final DensityFunction depthTarget=canonical(router.depth()),ridges=router.ridges();
        int[] depthReplaced={0};
        // Match depth before inserting identity-bearing WGE functions into its children.
        var withDepth=router.mapAll(function->{
            if(depthTarget.minValue()!=depthTarget.maxValue()&&function.equals(depthTarget)){depthReplaced[0]++;return new IslandDepthFunction(function,ridges,original.seaLevel());}
            return function;
        });
        if(depthReplaced[0]==0&&depthTarget.minValue()!=depthTarget.maxValue())throw new IllegalArgumentException("Could not locate the pre-cave depth graph for WGE");
        int[] replaced={0};
        var mapped=withDepth.mapAll(function->{
            if(function.equals(continents)){replaced[0]++;return new IslandContinentsFunction(function);}
            return function;
        });
        if(replaced[0]==0)throw new IllegalArgumentException("Could not locate the effective continentalness graph for WGE");
        var result=new NoiseRouter(mapped.barrierNoise(),mapped.fluidLevelFloodednessNoise(),mapped.fluidLevelSpreadNoise(),mapped.lavaNoise(),
            mapped.temperature(),mapped.vegetation(),mapped.continents(),mapped.erosion(),mapped.depth(),mapped.ridges(),
            new IslandCoastFunction(mapped.initialDensityWithoutJaggedness(),original.seaLevel()),
            new IslandCoastFunction(mapped.finalDensity(),original.seaLevel()),mapped.veinToggle(),mapped.veinRidged(),mapped.veinGap());
        return new NoiseGeneratorSettings(original.noiseSettings(),original.defaultBlock(),original.defaultFluid(),result,
            original.surfaceRule(),original.spawnTarget(),original.seaLevel(),original.disableMobGeneration(),
            original.isAquifersEnabled(),original.oreVeinsEnabled(),original.useLegacyRandomSource());
    }
}
