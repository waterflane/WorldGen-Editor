package org.wodichka.worldgen_editor.world;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.wodichka.worldgen_editor.Worldgen_editor;

public final class IslandContinentsFunction implements DensityFunction {
    public static final ResourceLocation ID = new ResourceLocation(Worldgen_editor.MOD_ID, "island_continents");
    public static final MapCodec<IslandContinentsFunction> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").forGetter(IslandContinentsFunction::delegate),
            com.mojang.serialization.Codec.BOOL.optionalFieldOf("modded_ocean",false).forGetter(f->f.moddedOcean)
    ).apply(instance, IslandContinentsFunction::new));
    public static final KeyDispatchDataCodec<IslandContinentsFunction> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private static boolean registered;

    private final DensityFunction delegate;
    private final GenerationBinding binding;
    private final boolean moddedOcean;

    public IslandContinentsFunction(DensityFunction delegate) {
        this(delegate,false,new GenerationBinding());
    }

    public IslandContinentsFunction(DensityFunction delegate,boolean moddedOcean){this(delegate,moddedOcean,new GenerationBinding());}
    private IslandContinentsFunction(DensityFunction delegate,boolean moddedOcean, GenerationBinding binding) {
        this.delegate = delegate;
        this.moddedOcean=moddedOcean;
        this.binding = binding;
    }

    public void bind(GenerationBinding value) { binding.attach(value); }
    public IslandContinentsFunction withBinding(GenerationBinding value) {
        return new IslandContinentsFunction(delegate,moddedOcean,value);
    }

    public static void register() {
        if (registered) {
            return;
        }

        registered = true;
        Registry.register(BuiltInRegistries.DENSITY_FUNCTION_TYPE, ID, MAP_CODEC.codec());
    }

    @Override
    public double compute(FunctionContext context) {
        return shape(context, delegate.compute(context));
    }

    @Override
    public void fillArray(double[] densities, ContextProvider contextProvider) {
        delegate.fillArray(densities, contextProvider);
        for (int index = 0; index < densities.length; index++) {
            densities[index] = shape(contextProvider.forIndex(index), densities[index]);
        }
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        DensityFunction mapped = delegate.mapAll(visitor);
        return visitor.apply(new IslandContinentsFunction(mapped,moddedOcean,binding));
    }

    @Override
    public double minValue() {
        return Math.min(delegate.minValue(), -1.1D);
    }

    @Override
    public double maxValue() {
        return Math.max(delegate.maxValue(), 0.55D);
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }

    private double shape(FunctionContext context, double vanilla) {
        GenerationContext snapshot = binding.get();
        if (snapshot == null) return vanilla;
        IslandMask mask = snapshot.mask();
        if (mask.isEmpty()) {
            return vanilla;
        }

        var sample=mask.sampleInfo(context.blockX(),context.blockZ());
        double island=NaturalCoast.active(snapshot)?mask.geometry(context.blockX(),context.blockZ()):sample.value();
        double shaped=legacyShape(island,vanilla);
        // Terralith reserves extreme negative continents for unusual inland/sky terrain.
        // Keep WGE water in the loaded generators' ordinary ocean range, fading to
        // the untouched land input. Erosion, ridges and cave density remain native.
        if(moddedOcean&&snapshot.generationVersion()>=3)shaped=lerp(shaped,Math.max(-.88,shaped),1-smoothstep(IslandTerrainHooks.FULL_OCEAN_MASK,IslandTerrainHooks.LAND_MASK,island));
        return NaturalCoast.active(snapshot)&&sample.coast()!=null?NaturalCoast.continents(shaped,sample.coast()):shaped;
    }

    private static double legacyShape(double island,double vanilla){
        if (island <= IslandTerrainHooks.FULL_OCEAN_MASK) {
            double ocean = lerp(-0.82D, -0.46D, smoothstep(IslandTerrainHooks.DEEP_OCEAN_MASK, IslandTerrainHooks.FULL_OCEAN_MASK, island));
            return Math.min(vanilla, ocean);
        }

        double shore = smoothstep(IslandTerrainHooks.FULL_OCEAN_MASK, IslandTerrainHooks.LAND_MASK, island);
        double inner = smoothstep(IslandTerrainHooks.LAND_MASK, 0.92D, island);
        double islandContinents = lerp(-0.22D, 0.34D, inner);
        double softened = lerp(-0.46D, Math.max(vanilla, islandContinents), shore);
        return lerp(vanilla, softened, 0.82D);
    }

    private DensityFunction delegate() {
        return delegate;
    }

    private static double lerp(double start, double end, double delta) {
        return start + (end - start) * delta;
    }

    private static double smoothstep(double min, double max, double value) {
        double x = (value - min) / (max - min);
        if (x < 0.0D) {
            x = 0.0D;
        } else if (x > 1.0D) {
            x = 1.0D;
        }
        return x * x * (3.0D - 2.0D * x);
    }
}
