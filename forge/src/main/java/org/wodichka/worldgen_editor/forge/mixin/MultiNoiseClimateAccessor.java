package org.wodichka.worldgen_editor.forge.mixin;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.wodichka.worldgen_editor.world.ClimateParameters;

@Mixin(MultiNoiseBiomeSource.class)
public interface MultiNoiseClimateAccessor extends ClimateParameters {
    @Override @Invoker("parameters")
    Climate.ParameterList<Holder<Biome>> wge$parameters();
}
