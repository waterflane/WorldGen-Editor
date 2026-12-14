package org.wodichka.worldgen_editor.world;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.wodichka.worldgen_editor.Worldgen_editor;
import org.wodichka.worldgen_editor.config.IslandConfig;
import org.wodichka.worldgen_editor.config.IslandEntry;
import org.wodichka.worldgen_editor.config.IslandEntryType;
import org.wodichka.worldgen_editor.config.IslandNoise;
import org.wodichka.worldgen_editor.config.IslandTemperature;

import java.util.ArrayList;
import java.util.List;

public final class IslandMask {
    private static final Logger LOGGER = LoggerFactory.getLogger(Worldgen_editor.MOD_ID);
    private static final int ARCHIPELAGO_MAX_ATTEMPTS_PER_ISLAND = 64;

    private final CoastField coastField;
    private final net.minecraft.world.level.levelgen.synth.ImprovedNoise coastNoise;
    private final List<CompiledIsland> landShapes;
    private final List<CompiledIsland> oceanShapes;
    private final List<CompiledParent> archipelagoParents;
    private final List<CompiledOutline> outlines;
    private final List<CompiledOutline> oceanOutlines;
    private final org.wodichka.worldgen_editor.config.PaintedMap paintedMap;
    private final org.wodichka.worldgen_editor.config.PaintedMap paintedOcean;
    // A context owns an immutable mask; cache columns separately for each generation thread.
    private final ThreadLocal<java.util.Map<Long,SampleInfo>> columnSamples=ThreadLocal.withInitial(()->new java.util.LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(java.util.Map.Entry<Long,SampleInfo> entry){return size()>512;}
    });
    private final ThreadLocal<java.util.Map<Long,Double>> geometryColumns=ThreadLocal.withInitial(()->new java.util.LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(java.util.Map.Entry<Long,Double> entry){return size()>512;}
    });

    public IslandMask(IslandConfig config, long worldSeed) {
        paintedMap=config.paintedMap();
        paintedOcean=config.paintedOcean();
        coastNoise=config.hasCoasts()?new net.minecraft.world.level.levelgen.synth.ImprovedNoise(new net.minecraft.world.level.levelgen.XoroshiroRandomSource(worldSeed^0x574745434f415354L)):null;
        List<CompiledIsland> land = new ArrayList<>();
        List<CompiledIsland> ocean = new ArrayList<>();
        List<CompiledParent> parents = new ArrayList<>();
        List<CompiledOutline> drawn = new ArrayList<>();
        List<CompiledOutline> drawnOcean = new ArrayList<>();
        for (IslandEntry entry : config.entries()) {
            if(entry.outline()!=null) {
                var compiled=new CompiledOutline(entry,sourceInfo(entry,worldSeed,null));
                if(entry.type()==IslandEntryType.OCEAN)drawnOcean.add(compiled);
                else drawn.add(compiled);
            } else if (entry.type() == IslandEntryType.OCEAN) {
                ocean.add(new CompiledIsland(entry, sourceInfo(entry, worldSeed, null), worldSeed));
            } else if (entry.type() == IslandEntryType.ARCHIPELAGO) {
                parents.add(new CompiledParent(entry, sourceInfo(entry, 0L, entry.name())));
                compileArchipelago(entry, land);
            } else {
                land.add(new CompiledIsland(entry, sourceInfo(entry, worldSeed, null), worldSeed));
            }
        }
        this.landShapes = List.copyOf(land);
        this.oceanShapes = List.copyOf(ocean);
        this.archipelagoParents = List.copyOf(parents);
        this.outlines=List.copyOf(drawn);
        this.oceanOutlines=List.copyOf(drawnOcean);
        var bounds=new ArrayList<CoastField.Bounds>();var profiles=new ArrayList<org.wodichka.worldgen_editor.config.CoastProfile>();
        for(var shape:land)if(shape.sourceInfo.coast()!=null) {
            double reach=shape.multiplier*(1+shape.noiseStrength)+shape.edgeWidth;
            double rx=shape.xDivisor*reach,rz=shape.zDivisor*reach;
            double ex=Math.abs(shape.cos)*rx+Math.abs(shape.sin)*rz+4,ez=Math.abs(shape.sin)*rx+Math.abs(shape.cos)*rz+4;
            bounds.add(new CoastField.Bounds(shape.centerX-ex,shape.centerZ-ez,shape.centerX+ex,shape.centerZ+ez));profiles.add(shape.sourceInfo.coast());
        }
        for(var shape:drawn)if(shape.source.coast()!=null){bounds.add(new CoastField.Bounds(shape.entry.centerX()-shape.extentX,shape.entry.centerZ()-shape.extentZ,shape.entry.centerX()+shape.extentX,shape.entry.centerZ()+shape.extentZ));profiles.add(shape.source.coast());}
        coastField=profiles.isEmpty()?null:new CoastField(this::rawInfo,bounds,profiles);
    }

    public boolean isEmpty() {
        return paintedMap==null && paintedOcean==null && landShapes.isEmpty() && oceanShapes.isEmpty() && archipelagoParents.isEmpty() && outlines.isEmpty() && oceanOutlines.isEmpty();
    }

    public double sample(double blockX, double blockZ) {
        return sampleInfo(blockX, blockZ).value();
    }

    /** Saved geometry only; coastal display bands must not redefine land or ocean. */
    public double geometry(double blockX,double blockZ){
        if(blockX!=(int)blockX||blockZ!=(int)blockZ)return rawInfo(blockX,blockZ).value();
        long key=((long)(int)blockX<<32)^((int)blockZ&0xffffffffL);var cache=geometryColumns.get();
        var value=cache.get(key);if(value!=null)return value;
        double result=rawInfo(blockX,blockZ).value();cache.put(key,result);return result;
    }

    public SampleInfo sampleInfo(double blockX, double blockZ) {
        if(blockX==(int)blockX && blockZ==(int)blockZ){
            long key=((long)(int)blockX<<32)^((int)blockZ&0xffffffffL);
            var cache=columnSamples.get();var existing=cache.get(key);if(existing!=null)return existing;
            var result=computeInfo(blockX,blockZ);cache.put(key,result);return result;
        }
        return computeInfo(blockX,blockZ);
    }

    private SampleInfo computeInfo(double blockX,double blockZ) {
        var raw=rawInfo(blockX,blockZ);
        if(blockX==(int)blockX&&blockZ==(int)blockZ)geometryColumns.get().put(((long)(int)blockX<<32)^((int)blockZ&0xffffffffL),raw.value());
        if(coastField==null)return raw;
        var coast=coastField.sample(blockX,blockZ,raw);
        if(coast!=null){
            double relief=coastNoise.noise(blockX/192,0,blockZ/192)*.6+coastNoise.noise(blockX/64,11,blockZ/64)*.3+coastNoise.noise(blockX/24,27,blockZ/24)*.1;
            coast=new CoastField.Sample(coast.distance(),coast.source(),Math.max(-1,Math.min(1,relief)),coast.terrainProgress(),coast.bandProgress(),coast.recoveryProgress());
        }
        return coast==null?raw:new SampleInfo(coast.value(raw.value()),raw.landSource(),raw.oceanSource(),raw.archipelagoSource(),coast,raw.coastOwner());
    }

    private SampleInfo rawInfo(double blockX,double blockZ) {
        double union = 0.0D;
        double additive = 0.0D;
        double strongestLand = 0.0D;
        SourceInfo landSource = null;

        for (CompiledIsland island : landShapes) {
            double value = island.sample(blockX, blockZ);
            if (island.overlap) {
                additive += value;
            } else {
                union = Math.max(union, value);
            }
            if (value > strongestLand) {
                strongestLand = value;
                landSource = island.sourceInfo;
            }
        }

        double land = clamp01(Math.max(union, additive));
        double carveOcean = 0.0D;
        double strongestOcean = 0.0D;
        SourceInfo oceanSource = null;
        for (CompiledIsland oceanShape : oceanShapes) {
            double value = oceanShape.sample(blockX, blockZ);
            if (oceanShape.carveLand && value > carveOcean) {
                carveOcean = value;
            }
            if (value >= 0.5D && value > strongestOcean) {
                strongestOcean = value;
                oceanSource = oceanShape.sourceInfo;
            }
        }

        double parentValue = 0.0D;
        SourceInfo parentSource = null;
        for (CompiledParent parent : archipelagoParents) {
            double value = parent.sample(blockX, blockZ);
            if (value > parentValue) {
                parentValue = value;
                parentSource = parent.sourceInfo;
            }
        }

        double landValue;SourceInfo coastOwner=null;
        if(outlines.isEmpty())landValue=paintedMap==null?land:paintedMap.apply(land,blockX,blockZ);
        else {
            var overlay=sampleOutlines(land,blockX,blockZ);landValue=overlay.value;
            if(overlay.source!=null) {
                if(coastField!=null)coastOwner=overlay.source;
                if(overlay.source.temperature()!=IslandTemperature.STANDARD || !overlay.source.excludedBiomes().isEmpty()) {
                    landSource=overlay.source;parentSource=null;
                }else if(landSource==null&&parentSource==null)landSource=overlay.source;
            }
        }
        if(landValue>land && landSource==null && parentSource==null)
            landSource=new SourceInfo("Painted land",IslandEntryType.ISLAND,null,0L,List.of(),IslandTemperature.STANDARD,512);
        double value=carveOcean>0.0D?clamp01(Math.min(landValue,1.0D-carveOcean)):landValue;
        if(paintedOcean!=null||!oceanOutlines.isEmpty()){
            var oceanOverlay=sampleOceanOverlays(blockX,blockZ);
            if(oceanOverlay.carveAlpha>0.0D)value=clamp01(landValue*(1.0D-oceanOverlay.carveAlpha));
            if(oceanOverlay.source!=null)oceanSource=oceanOverlay.source;
        }
        return new SampleInfo(value,landSource,oceanSource,parentSource,null,coastOwner);
    }

    private record OceanOverlaySample(double carveAlpha,SourceInfo source) { }
    private OceanOverlaySample sampleOceanOverlays(double x,double z) {
        int ix=(int)Math.floor(x/4),iz=(int)Math.floor(z/4);double fx=x/4-ix,fz=z/4-iz,carveAlpha=0,bestScore=0;
        SourceInfo source=null;
        for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++) {
            double alpha=0;SourceInfo nodeSource=null;double nodeAlpha=0;
            double bx=(ix+dx)*4.0,bz=(iz+dz)*4.0;
            for(var outline:oceanOutlines) {
                if(!outline.contains(bx,bz))continue;
                var field=outline.field(bx,bz);
                if(field.alpha()<=0)continue;
                if(outline.entry.carveLand())alpha=field.alpha()+alpha*(1-field.alpha());
                if(field.alpha()>=0.5D){nodeSource=outline.source;nodeAlpha=field.alpha();}
            }
            if(paintedOcean!=null) {
                int p=paintedOcean.packedNode(ix+dx,iz+dz);double a=(p>>>16)/65535.0;
                alpha=a+alpha*(1-a);
            }
            double weight=(dx==0?1-fx:fx)*(dz==0?1-fz:fz);
            carveAlpha+=weight*alpha;
            if(nodeSource!=null&&weight*nodeAlpha>bestScore){bestScore=weight*nodeAlpha;source=nodeSource;}
        }
        return new OceanOverlaySample(clamp01(carveAlpha),source);
    }

    private record OutlineSample(double value,SourceInfo source) { }
    private OutlineSample sampleOutlines(double base,double x,double z) {
        int ix=(int)Math.floor(x/4),iz=(int)Math.floor(z/4);double fx=x/4-ix,fz=z/4-iz,result=0,strongest=0;
        SourceInfo source=null;
        // Compose coverage/value at world-grid nodes, then interpolate once. This preserves
        // the original mask exactly when its nodes move from the root grid into an object.
        for(int dz=0;dz<2;dz++)for(int dx=0;dx<2;dx++) {
            double alpha=0,weighted=0,influence=0;SourceInfo owner=null;
            double bx=(ix+dx)*4.0,bz=(iz+dz)*4.0;
            for(var outline:outlines) {
                if(!outline.contains(bx,bz))continue;
                var field=outline.field(bx,bz);
                influence*=1-field.alpha();
                if(field.alpha()>=influence&&field.alpha()>0){owner=outline.source;influence=field.alpha();}
                weighted=field.weightedValue()+weighted*(1-field.alpha());alpha=field.alpha()+alpha*(1-field.alpha());
            }
            if(paintedMap!=null) {
                int p=paintedMap.packedNode(ix+dx,iz+dz);double a=(p>>>16)/65535.0,v=(p&65535)/65535.0;
                weighted=a*v+weighted*(1-a);alpha=a+alpha*(1-a);influence*=1-a;
            }
            double weight=(dx==0?1-fx:fx)*(dz==0?1-fz:fz);
            result+=weight*(base*(1-alpha)+weighted);
            if(owner!=null&&weight*influence>strongest){strongest=weight*influence;source=owner;}
        }
        return new OutlineSample(clamp01(result),source);
    }

    private static final class CompiledOutline {
        final IslandEntry entry;final SourceInfo source;final double cos,sin,scaleX,scaleZ,extentX,extentZ;
        CompiledOutline(IslandEntry entry,SourceInfo source) {
            this.entry=entry;this.source=source;double angle=Math.toRadians(entry.rotationDegrees());cos=Math.cos(angle);sin=Math.sin(angle);
            scaleX=entry.outline().radiusX()/(entry.xDivisor()*entry.multiplier());scaleZ=entry.outline().radiusZ()/(entry.zDivisor()*entry.multiplier());
            var bounds=entry.outline().mask().bounds();
            double rx=(Math.max(Math.abs(bounds.minX()),Math.abs(bounds.maxX()))+4)/scaleX;
            double rz=(Math.max(Math.abs(bounds.minZ()),Math.abs(bounds.maxZ()))+4)/scaleZ;
            extentX=Math.abs(cos)*rx+Math.abs(sin)*rz+8;extentZ=Math.abs(sin)*rx+Math.abs(cos)*rz+8;
        }
        boolean contains(double x,double z){return Math.abs(x-entry.centerX())<=extentX&&Math.abs(z-entry.centerZ())<=extentZ;}
        org.wodichka.worldgen_editor.config.PaintedMap.Field field(double x,double z) {
            double dx=x-entry.centerX(),dz=z-entry.centerZ();
            return entry.outline().mask().field((dx*cos-dz*sin)*scaleX,(dx*sin+dz*cos)*scaleZ);
        }
    }

    public record SourceInfo(String name, IslandEntryType type, String parentName, long climateSeed, List<String> excludedBiomes,
                             IslandTemperature temperature, int biomePatchSize, org.wodichka.worldgen_editor.config.CoastProfile coast) {
        public SourceInfo(String name,IslandEntryType type,String parentName,long climateSeed,List<String> excludedBiomes,IslandTemperature temperature,int biomePatchSize){this(name,type,parentName,climateSeed,excludedBiomes,temperature,biomePatchSize,null);}
        public SourceInfo {
            excludedBiomes = List.copyOf(excludedBiomes);
        }
    }

    public record SampleInfo(double value, SourceInfo landSource, SourceInfo oceanSource, SourceInfo archipelagoSource, CoastField.Sample coast, SourceInfo coastOwner) {
        public SampleInfo(double value,SourceInfo landSource,SourceInfo oceanSource,SourceInfo archipelagoSource){this(value,landSource,oceanSource,archipelagoSource,null,null);}

    }

    private static void compileArchipelago(IslandEntry entry, List<CompiledIsland> land) {
        long baseSeed = stableStringSeed(entry.noise().seed());
        SourceInfo sourceInfo = sourceInfo(entry, 0L, entry.name());
        List<PlacedChild> placed = new ArrayList<>();

        for (int index = 0; index < entry.count(); index++) {
            boolean accepted = false;
            for (int attempt = 0; attempt < ARCHIPELAGO_MAX_ATTEMPTS_PER_ISLAND; attempt++) {
                long attemptSeed = mix(baseSeed, index * 4099L + attempt * 131L);
                double angle = randomUnit(attemptSeed, 1L) * Math.PI * 2.0D;
                double distance = Math.sqrt(randomUnit(attemptSeed, 2L)) * entry.spread();
                double localX = Math.cos(angle) * distance * entry.xDivisor();
                double localZ = Math.sin(angle) * distance * entry.zDivisor();
                double radians = Math.toRadians(entry.rotationDegrees());
                double cos = Math.cos(radians);
                double sin = Math.sin(radians);
                double centerX = entry.centerX() + localX * cos - localZ * sin;
                double centerZ = entry.centerZ() + localX * sin + localZ * cos;
                double radius = lerp(entry.minRadius(), entry.maxRadius(), randomUnit(attemptSeed, 3L));
                double stretch = lerp(entry.minStretch(), entry.maxStretch(), randomUnit(attemptSeed, 4L));
                boolean stretchX = randomUnit(attemptSeed, 5L) < 0.5D;
                double radiusX = stretchX ? radius * stretch : radius;
                double radiusZ = stretchX ? radius : radius * stretch;
                double rotation = randomUnit(attemptSeed, 6L) * 360.0D;
                double shapePower = lerp(entry.minShapePower(), entry.maxShapePower(), randomUnit(attemptSeed, 7L));
                double approximateRadius = Math.max(radiusX, radiusZ);

                if (!hasSpacingConflict(placed, centerX, centerZ, approximateRadius, entry.spacing())) {
                    String childName = entry.name() + " " + (index + 1);
                    IslandNoise childNoise = new IslandNoise(
                            entry.noise().amplitudes(),
                            entry.noise().seed() + "_" + (index + 1),
                            entry.noise().firstOctave(),
                            entry.noise().scale()
                    );
                    land.add(new CompiledIsland(
                            entry.overlap(),
                            sourceInfo,
                            centerX,
                            centerZ,
                            radiusX,
                            radiusZ,
                            rotation,
                            shapePower,
                            entry.multiplier(),
                            entry.noiseStrength(),
                            entry.edgeWidth(),
                            childNoise,
                            0L
                    ));
                    placed.add(new PlacedChild(centerX, centerZ, approximateRadius));
                    accepted = true;
                    break;
                }
            }

            if (!accepted) {
                LOGGER.warn("Could only place {} of {} islands for archipelago '{}'", placed.size(), entry.count(), entry.name());
                return;
            }
        }
    }

    private static SourceInfo sourceInfo(IslandEntry entry, long worldSeed, String parentName) {
        return new SourceInfo(
                entry.name(),
                entry.type(),
                parentName,
                mix(worldSeed, stableStringSeed(entry.noise().seed())),
                entry.excludedBiomes(),
                entry.temperature(),
                entry.biomePatchSize(),
                entry.coast()
        );
    }

    private static boolean hasSpacingConflict(List<PlacedChild> placed, double centerX, double centerZ, double radius, double spacing) {
        for (PlacedChild child : placed) {
            double dx = centerX - child.centerX;
            double dz = centerZ - child.centerZ;
            double minDistance = (radius + child.radius) * spacing;
            if (dx * dx + dz * dz < minDistance * minDistance) {
                return true;
            }
        }
        return false;
    }

    private static double clamp01(double value) {
        if (value < 0.0D) {
            return 0.0D;
        }
        if (value > 1.0D) {
            return 1.0D;
        }
        return value;
    }

    private record PlacedChild(double centerX, double centerZ, double radius) {
    }

    private static final class CompiledParent {
        private final SourceInfo sourceInfo;
        private final double centerX;
        private final double centerZ;
        private final double xDivisor;
        private final double zDivisor;
        private final double cos;
        private final double sin;
        private final double shapePower;
        private final double edgeWidth;

        private CompiledParent(IslandEntry entry, SourceInfo sourceInfo) {
            this.sourceInfo = sourceInfo;
            this.centerX = entry.centerX();
            this.centerZ = entry.centerZ();
            this.xDivisor = entry.xDivisor();
            this.zDivisor = entry.zDivisor();
            double radians = Math.toRadians(entry.rotationDegrees());
            this.cos = Math.cos(radians);
            this.sin = Math.sin(radians);
            this.shapePower = entry.shapePower();
            this.edgeWidth = entry.edgeWidth();
        }

        private double sample(double blockX, double blockZ) {
            double dx = blockX - centerX;
            double dz = blockZ - centerZ;
            double rotatedX = dx * cos - dz * sin;
            double rotatedZ = dx * sin + dz * cos;
            double normalizedX = rotatedX / xDivisor;
            double normalizedZ = rotatedZ / zDivisor;
            double field = 1.0D - superellipseDistance(normalizedX, normalizedZ, shapePower);
            return smoothstep(-edgeWidth, edgeWidth, field);
        }
    }

    private static final class CompiledIsland {
        private final boolean overlap;
        private final boolean carveLand;
        private final SourceInfo sourceInfo;
        private final double centerX;
        private final double centerZ;
        private final double xDivisor;
        private final double zDivisor;
        private final double cos;
        private final double sin;
        private final double multiplier;
        private final double shapePower;
        private final double noiseStrength;
        private final double edgeWidth;
        private final IslandNoise noise;
        private final long seed;

        private CompiledIsland(IslandEntry entry, SourceInfo sourceInfo, long worldSeed) {
            this(
                    entry.overlap(),
                    entry.carveLand(),
                    sourceInfo,
                    entry.centerX(),
                    entry.centerZ(),
                    entry.xDivisor(),
                    entry.zDivisor(),
                    entry.rotationDegrees(),
                    entry.shapePower(),
                    entry.multiplier(),
                    entry.noiseStrength(),
                    entry.edgeWidth(),
                    entry.noise(),
                    worldSeed
            );
        }

        private CompiledIsland(
                boolean overlap,
                SourceInfo sourceInfo,
                double centerX,
                double centerZ,
                double xDivisor,
                double zDivisor,
                double rotationDegrees,
                double shapePower,
                double multiplier,
                double noiseStrength,
                double edgeWidth,
                IslandNoise noise,
                long worldSeed
        ) {
            this(overlap, true, sourceInfo, centerX, centerZ, xDivisor, zDivisor, rotationDegrees, shapePower, multiplier, noiseStrength, edgeWidth, noise, worldSeed);
        }

        private CompiledIsland(
                boolean overlap,
                boolean carveLand,
                SourceInfo sourceInfo,
                double centerX,
                double centerZ,
                double xDivisor,
                double zDivisor,
                double rotationDegrees,
                double shapePower,
                double multiplier,
                double noiseStrength,
                double edgeWidth,
                IslandNoise noise,
                long worldSeed
        ) {
            this.overlap = overlap;
            this.carveLand = carveLand;
            this.sourceInfo = sourceInfo;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.xDivisor = xDivisor;
            this.zDivisor = zDivisor;
            double radians = Math.toRadians(rotationDegrees);
            this.cos = Math.cos(radians);
            this.sin = Math.sin(radians);
            this.shapePower = shapePower;
            this.multiplier = multiplier;
            this.noiseStrength = noiseStrength;
            this.edgeWidth = edgeWidth;
            this.noise = noise;
            this.seed = mix(worldSeed, stableStringSeed(noise.seed()));
        }

        private double sample(double blockX, double blockZ) {
            double dx = blockX - centerX;
            double dz = blockZ - centerZ;
            double rotatedX = dx * cos - dz * sin;
            double rotatedZ = dx * sin + dz * cos;
            double normalizedX = rotatedX / xDivisor;
            double normalizedZ = rotatedZ / zDivisor;
            double distance = superellipseDistance(normalizedX, normalizedZ, shapePower);
            if (distance > multiplier * (1.0D + noiseStrength) + edgeWidth) return 0.0D;
            double edgeNoise = normalizedNoise(normalizedX * noise.scale(), normalizedZ * noise.scale()) * noiseStrength;
            double field = multiplier * (1.0D + edgeNoise) - distance;

            return smoothstep(-edgeWidth, edgeWidth, field);
        }

        private double normalizedNoise(double x, double z) {
            double sum = 0.0D;
            double amplitudeSum = 0.0D;
            double frequency = Math.pow(2.0D, noise.firstOctave());

            for (double amplitude : noise.amplitudes()) {
                sum += interpolatedValueNoise(x * frequency, z * frequency) * amplitude;
                amplitudeSum += amplitude;
                frequency *= 2.0D;
            }

            if (amplitudeSum == 0.0D) {
                return 0.0D;
            }
            return sum / amplitudeSum;
        }

        private double interpolatedValueNoise(double x, double z) {
            int x0 = fastFloor(x);
            int z0 = fastFloor(z);
            double tx = smoothFraction(x - x0);
            double tz = smoothFraction(z - z0);

            double a = valueNoise(x0, z0);
            double b = valueNoise(x0 + 1, z0);
            double c = valueNoise(x0, z0 + 1);
            double d = valueNoise(x0 + 1, z0 + 1);
            double ab = lerp(a, b, tx);
            double cd = lerp(c, d, tx);
            return lerp(ab, cd, tz);
        }

        private double valueNoise(int x, int z) {
            long mixed = seed;
            mixed = mix(mixed, x * 341873128712L);
            mixed = mix(mixed, z * 132897987541L);
            return ((mixed >>> 11) * 0x1.0p-53D) * 2.0D - 1.0D;
        }

        private static int fastFloor(double value) {
            int floor = (int) value;
            return value < floor ? floor - 1 : floor;
        }

        private static double smoothFraction(double value) {
            return value * value * value * (value * (value * 6.0D - 15.0D) + 10.0D);
        }

        private static double smoothstep(double min, double max, double value) {
            double x = clamp01((value - min) / (max - min));
            return x * x * (3.0D - 2.0D * x);
        }

        private static double lerp(double start, double end, double delta) {
            return start + (end - start) * delta;
        }
    }

    private static double superellipseDistance(double x, double z, double power) {
        return Math.pow(Math.pow(Math.abs(x), power) + Math.pow(Math.abs(z), power), 1.0D / power);
    }

    private static double smoothstep(double min, double max, double value) {
        double x = clamp01((value - min) / (max - min));
        return x * x * (3.0D - 2.0D * x);
    }

    private static double lerp(double start, double end, double delta) {
        return start + (end - start) * delta;
    }

    private static double randomUnit(long seed, long salt) {
        long mixed = mix(seed, salt * 0x9e3779b97f4a7c15L);
        return (mixed >>> 11) * 0x1.0p-53D;
    }

    private static long stableStringSeed(String value) {
        long hash = 1125899906842597L;
        for (int index = 0; index < value.length(); index++) {
            hash = 31L * hash + value.charAt(index);
        }
        return hash;
    }

    private static long mix(long seed, long value) {
        long mixed = seed ^ value;
        mixed ^= mixed >>> 33;
        mixed *= 0xff51afd7ed558ccdL;
        mixed ^= mixed >>> 33;
        mixed *= 0xc4ceb9fe1a85ec53L;
        mixed ^= mixed >>> 33;
        return mixed;
    }
}
