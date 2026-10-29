package org.wodichka.worldgen_editor.world;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;

/** Loader-independent bridge implemented by a remapped Forge invoker. */
public interface ClimateParameters {
    Climate.ParameterList<Holder<Biome>> wge$parameters();
}
