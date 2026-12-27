package org.wodichka.worldgen_editor.forge.mixin;

import net.minecraft.core.Registry;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.wodichka.worldgen_editor.world.IslandBiomeSource;

/** Preserve an explicitly selected WGE preset when a datapack supplies the Overworld dimension. */
@Mixin(WorldDimensions.class)
public abstract class WorldDimensionsMixin {
    @Shadow @Final private Registry<LevelStem> dimensions;
    @Inject(method="bake",at=@At("RETURN"),cancellable=true)
    private void wge$preserveSelectedPreset(Registry<LevelStem> datapack,CallbackInfoReturnable<WorldDimensions.Complete> cir){
        var selected=dimensions.get(LevelStem.OVERWORLD);
        if(selected==null||!(selected.generator().getBiomeSource() instanceof IslandBiomeSource islands))return;
        var result=cir.getReturnValue();var effective=result.dimensions().get(LevelStem.OVERWORLD);
        if(effective==null||effective.generator().getBiomeSource() instanceof IslandBiomeSource)return;
        if(islands.generationVersion()<3)throw new IllegalArgumentException("Datapack Overworld overrides require WGE generation 3 or newer; the saved preset was not migrated");
        if(!(effective.generator() instanceof NoiseBasedChunkGenerator noise))throw new IllegalArgumentException("The datapack Overworld generator does not support WGE islands");
        var composed=new NoiseBasedChunkGenerator(islands.withDelegate(noise.getBiomeSource()),noise.generatorSettings());
        var registry=WorldDimensions.withOverworld(result.dimensions(),effective.type(),composed);
        cir.setReturnValue(new WorldDimensions.Complete(registry,result.specialWorldProperty()));
    }
}
