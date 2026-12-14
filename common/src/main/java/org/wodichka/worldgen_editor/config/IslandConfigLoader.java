package org.wodichka.worldgen_editor.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.wodichka.worldgen_editor.Worldgen_editor;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class IslandConfigLoader {
    public static final Path CONFIG_PATH = Path.of("config", Worldgen_editor.MOD_ID, "continents.json");
    public static final Path MAIN_CONFIG_PATH = Path.of("config", Worldgen_editor.MOD_ID, "worldgen_editor.json");
    public static final Path PRESETS_DIR = Path.of("config", Worldgen_editor.MOD_ID, "presets");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String MAIN_DEFAULT_RESOURCE = "/assets/worldgen_editor/default_worldgen_editor.json";
    private static final String PRESET_RESOURCE_ROOT = "/assets/worldgen_editor/presets/";
    private static final List<String> DEFAULT_PRESETS = List.of("default", "archipelago", "small_island", "custom_map");
    private static final List<Double> DEFAULT_AMPLITUDES = List.of(1.0D, 0.78D, 0.55D, 0.34D);
    private static final double DEFAULT_NOISE_SCALE = 3.2D;
    private static final int DEFAULT_FIRST_OCTAVE = -1;
    private static final double DEFAULT_MULTIPLIER = 1.0D;
    private static final double DEFAULT_NOISE_STRENGTH = 0.18D;
    private static final double DEFAULT_EDGE_WIDTH = 0.16D;
    private static final double DEFAULT_SHAPE_POWER = 2.0D;
    private static final double MIN_SHAPE_POWER = 0.75D;
    private static final double MAX_SHAPE_POWER = 8.0D;
    private static final int DEFAULT_ARCHIPELAGO_COUNT = 12;
    private static final double DEFAULT_ARCHIPELAGO_SPREAD = 0.9D;
    private static final double DEFAULT_ARCHIPELAGO_SPACING = 1.2D;
    private static final double DEFAULT_ARCHIPELAGO_MIN_STRETCH = 0.65D;
    private static final double DEFAULT_ARCHIPELAGO_MAX_STRETCH = 1.6D;
    private static final double DEFAULT_ARCHIPELAGO_MIN_SHAPE_POWER = 1.2D;
    private static final double DEFAULT_ARCHIPELAGO_MAX_SHAPE_POWER = 3.8D;
    private static final int DEFAULT_BIOME_PATCH_SIZE = 512;
    private static final int MIN_BIOME_PATCH_SIZE = 4;
    private static final int MAX_BIOME_PATCH_SIZE = 4096;

    private IslandConfigLoader() {
    }

    public static IslandConfig loadOrCreate() throws IslandConfigException {
        return loadOrCreate(null);
    }

    public static IslandConfig loadOrCreate(String presetOverride) throws IslandConfigException {
        return loadOrCreate(presetOverride,false);
    }

    public static IslandConfig loadOrCreate(String presetOverride,boolean honorPresetEnabled) throws IslandConfigException {
        try {
            ensureDefaultExists();
            if (presetOverride != null && !presetOverride.isBlank()) {
                WorldgenEditorConfig mainConfig = Files.exists(MAIN_CONFIG_PATH)
                        ? loadMainConfig(MAIN_CONFIG_PATH)
                        : WorldgenEditorConfig.DEFAULT;
                return loadPreset(presetPath(presetOverride),mainConfig,honorPresetEnabled);
            } else if (Files.exists(MAIN_CONFIG_PATH)) {
                WorldgenEditorConfig mainConfig = loadMainConfig(MAIN_CONFIG_PATH);
                Path presetPath = presetPath(mainConfig.activePreset());
                return loadPreset(presetPath,mainConfig,honorPresetEnabled);
            }
            return load(CONFIG_PATH);
        } catch (IOException exception) {
            throw new IslandConfigException("Could not read island config: " + exception.getMessage(), exception);
        }
    }

    private static IslandConfig loadPreset(Path path,WorldgenEditorConfig main,boolean honorEnabled) throws IOException,IslandConfigException {
        return resolvePreset(main,PresetDocument.readObject(path),honorEnabled);
    }

    static IslandConfig resolvePreset(WorldgenEditorConfig main,JsonObject root,boolean honorEnabled) throws IslandConfigException {
        IslandConfig parsed=PresetDocument.parse(root).config();
        return parsed.withEnabled(main.enabled()&&(!honorEnabled||parsed.enabled()));
    }

    public static void setActivePreset(String presetName) throws IOException, IslandConfigException {
        validatePresetName(presetName, "preset");
        Path presetPath = presetPath(presetName);
        if (!Files.exists(presetPath)) {
            throw new IslandConfigException("Preset does not exist: " + presetPath);
        }

        WorldgenEditorConfig current = Files.exists(MAIN_CONFIG_PATH)
                ? loadMainConfig(MAIN_CONFIG_PATH)
                : WorldgenEditorConfig.DEFAULT;
        WorldgenEditorConfig updated = new WorldgenEditorConfig(current.enabled(), presetName);
        Files.createDirectories(MAIN_CONFIG_PATH.getParent());
        JsonObject object = new JsonObject();
        object.addProperty("enabled", updated.enabled());
        object.addProperty("active_preset", updated.activePreset());
        try (java.io.Writer writer = Files.newBufferedWriter(MAIN_CONFIG_PATH)) {
            GSON.toJson(object, writer);
        }
    }

    public static IslandConfig load(Path path) throws IOException, IslandConfigException {
        var root=PresetDocument.readObject(path);
        return root.has("format")||root.has("config")?PresetDocument.parse(root).config():parse(root);
    }

    public static Path activeConfigPath() {
        return activeConfigPath(null);
    }

    public static Path activeConfigPath(String presetOverride) {
        if (presetOverride != null && !presetOverride.isBlank()) {
            try {
                return presetPath(presetOverride);
            } catch (IslandConfigException ignored) {
                return MAIN_CONFIG_PATH;
            }
        }
        if (Files.exists(MAIN_CONFIG_PATH)) {
            try {
                return presetPath(loadMainConfig(MAIN_CONFIG_PATH).activePreset());
            } catch (IslandConfigException | IOException ignored) {
                return MAIN_CONFIG_PATH;
            }
        }
        return CONFIG_PATH;
    }

    public static String activePresetName() {
        return activePresetName(null);
    }

    public static String activePresetName(String presetOverride) {
        if (presetOverride != null && !presetOverride.isBlank()) {
            return presetOverride;
        }
        if (!Files.exists(MAIN_CONFIG_PATH)) {
            return "legacy:continents";
        }
        try {
            return loadMainConfig(MAIN_CONFIG_PATH).activePreset();
        } catch (IslandConfigException | IOException ignored) {
            return "invalid";
        }
    }

    public static Path presetPath(String presetName) throws IslandConfigException {
        validatePresetName(presetName, "active_preset");
        return PRESETS_DIR.resolve(presetName + ".json");
    }

    public static boolean isSafePresetName(String value) {
        if(value==null||value.isBlank()||value.length()>180||!value.equals(value.trim())||value.endsWith(".")||value.equals(".")||value.equals(".."))return false;
        if(value.chars().anyMatch(c->Character.isISOControl(c)||"/\\:<>\"|?*".indexOf(c)>=0))return false;
        return !value.split("\\.",2)[0].matches("(?i:CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])");
    }

    private static void ensureDefaultExists() throws IOException {
        ensurePresetDefaults();

        if (Files.exists(CONFIG_PATH) && !Files.exists(MAIN_CONFIG_PATH)) {
            return;
        }

        if (Files.exists(MAIN_CONFIG_PATH)) {
            return;
        }

        Files.createDirectories(MAIN_CONFIG_PATH.getParent());
        copyBundledResource(MAIN_DEFAULT_RESOURCE, MAIN_CONFIG_PATH);
    }

    private static void ensurePresetDefaults() throws IOException {
        Files.createDirectories(PRESETS_DIR);
        for (String preset : DEFAULT_PRESETS) {
            copyBundledResource(PRESET_RESOURCE_ROOT + preset + ".json", PRESETS_DIR.resolve(preset + ".json"));
        }
    }

    private static void copyBundledResource(String resourcePath, Path target) throws IOException {
        if (Files.exists(target)) {
            return;
        }
        Files.createDirectories(target.getParent());
        try (InputStream input = IslandConfigLoader.class.getResourceAsStream(resourcePath)) {
            if (input == null) {
                throw new IOException("Bundled resource is missing: " + resourcePath);
            }
            Files.copy(input, target);
        }
    }

    static WorldgenEditorConfig parseMainConfig(JsonElement root) throws IslandConfigException {
        JsonObject object = requireObject(root, "root");
        boolean enabled = optionalBoolean(object, "enabled", WorldgenEditorConfig.DEFAULT.enabled(), "root");
        String activePreset = optionalString(object, "active_preset", WorldgenEditorConfig.DEFAULT_PRESET, "root");
        validatePresetName(activePreset, "root.active_preset");
        return new WorldgenEditorConfig(enabled, activePreset);
    }

    private static WorldgenEditorConfig loadMainConfig(Path path) throws IOException, IslandConfigException {
        try (Reader reader = Files.newBufferedReader(path)) {
            JsonElement root = GSON.fromJson(reader, JsonElement.class);
            return parseMainConfig(root);
        } catch (JsonParseException exception) {
            throw new IslandConfigException("Invalid JSON in " + path + ": " + exception.getMessage(), exception);
        }
    }

    public static IslandConfig parse(JsonElement root) throws IslandConfigException {
        JsonObject object = requireObject(root, "root");
        String displayName=optionalString(object,"name","","root").trim();
        if((object.has("name")&&displayName.isBlank())||displayName.length()>120||displayName.chars().anyMatch(Character::isISOControl))throw new IslandConfigException("root.name must contain 1–120 characters without control characters");
        boolean enabled = optionalBoolean(object, "enabled", false, "root");
        if(object.has("temperature")){
            var value=object.get("temperature");
            if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())throw new IslandConfigException("root.temperature must be a climate ID string");
            if(!parseTemperature(value.getAsString(),"root").id().equals(value.getAsString()))throw new IslandConfigException("root.temperature must use a canonical climate ID");
        }
        IslandTemperature oceanTemperature = null;
        if (object.has("ocean_temperature")) {
            String value = optionalString(object, "ocean_temperature", "", "root");
            oceanTemperature = switch (value) {
                case "temperate" -> IslandTemperature.TEMPERATE;
                case "cold" -> IslandTemperature.COLD;
                case "warm" -> IslandTemperature.WARM;
                default -> throw new IslandConfigException("root.ocean_temperature must be temperate, cold or warm; omit it for default behavior");
            };
        }
        String outerOcean = optionalString(object, "outer_ocean", IslandConfig.DEFAULT_OUTER_OCEAN, "root");
        if (!isValidBiomeId(outerOcean)) {
            throw new IslandConfigException("root.outer_ocean must be a biome id like minecraft:deep_ocean");
        }
        JsonArray entries = requireArray(object, "entries", "root");
        PaintedMap paintedMap=object.has("painted_map")?PaintedMap.parse(object.get("painted_map")):null;
        PaintedMap paintedOcean=object.has("painted_ocean")?PaintedMap.parse(object.get("painted_ocean")):null;
        int paintedTiles=(paintedMap==null?0:paintedMap.tileCount())+(paintedOcean==null?0:paintedOcean.tileCount());
        if(paintedTiles>PaintedMap.MAX_TILES)throw new IslandConfigException("Combined painted map, painted ocean and outlines exceed 4096 tiles");
        List<IslandEntry> parsedEntries = new ArrayList<>();

        for (int index = 0; index < entries.size(); index++) {
            JsonObject entry = requireObject(entries.get(index), "entries[" + index + "]");
            String path = "entries[" + index + "]";
            String name = optionalString(entry, "name", "island_" + (index + 1), path);
            String rawType = optionalString(entry, "type", "island", path);
            IslandEntryType type = parseEntryType(rawType, path);
            boolean outlinedType=rawType.equalsIgnoreCase("outlined_island")||rawType.equalsIgnoreCase("outlined_ocean");
            if(outlinedType!=entry.has("outline"))throw new IslandConfigException(path+": outline data requires type outlined_island or outlined_ocean, which requires outline data");
            if(entry.has("carve_land")&&type!=IslandEntryType.OCEAN)throw new IslandConfigException(path+".carve_land is only supported on ocean objects");
            boolean carveLand=type!=IslandEntryType.OCEAN||optionalBoolean(entry,"carve_land",true,path);
            JsonObject noise = optionalObject(entry, "noise", path);
            List<Double> amplitudes = noise == null || !has(noise, "amplitudes")
                    ? DEFAULT_AMPLITUDES
                    : parseAmplitudes(requireArray(noise, "amplitudes", path + ".noise"), index);

            double centerX = requireAliasDouble(entry, path, "x", "center_x");
            double centerZ = requireAliasDouble(entry, path, "z", "center_z");
            double radius = optionalPositiveDouble(entry, path, -1.0D, "radius", "size");
            double radiusX = optionalPositiveDouble(entry, path, radius, "radius_x", "x_divisor");
            double radiusZ = optionalPositiveDouble(entry, path, radius, "radius_z", "z_divisor");
            double stretchX = optionalPositiveDouble(entry, path, 1.0D, "stretch_x");
            double stretchZ = optionalPositiveDouble(entry, path, 1.0D, "stretch_z");
            double compiledRadiusX = radiusX * stretchX;
            double compiledRadiusZ = radiusZ * stretchZ;
            if (!Double.isFinite(compiledRadiusX) || !Double.isFinite(compiledRadiusZ)
                    || compiledRadiusX > 60000000D || compiledRadiusZ > 60000000D
                    || compiledRadiusX < 0.001D || compiledRadiusZ < 0.001D) {
                throw new IslandConfigException(path + ": compiled radii must be finite and between 0.001 and 60000000");
            }

            if (radiusX <= 0.0D || radiusZ <= 0.0D) {
                throw new IslandConfigException(path + " must define either radius or both radius_x and radius_z");
            }

            int count = type == IslandEntryType.ARCHIPELAGO ? optionalRangeInt(entry, path, DEFAULT_ARCHIPELAGO_COUNT, 1, 4096, "count") : 0;
            double clusterRadius = Math.max(compiledRadiusX, compiledRadiusZ);
            double minRadius = type == IslandEntryType.ARCHIPELAGO
                    ? optionalPositiveDouble(entry, path, clusterRadius * 0.08D, "min_radius")
                    : 0.0D;
            double maxRadius = type == IslandEntryType.ARCHIPELAGO
                    ? optionalPositiveDouble(entry, path, clusterRadius * 0.18D, "max_radius")
                    : 0.0D;
            if (type == IslandEntryType.ARCHIPELAGO && minRadius > maxRadius) {
                throw new IslandConfigException(path + ".min_radius must be <= max_radius");
            }

            double minStretch = type == IslandEntryType.ARCHIPELAGO
                    ? optionalPositiveDouble(entry, path, DEFAULT_ARCHIPELAGO_MIN_STRETCH, "min_stretch")
                    : 0.0D;
            double maxStretch = type == IslandEntryType.ARCHIPELAGO
                    ? optionalPositiveDouble(entry, path, DEFAULT_ARCHIPELAGO_MAX_STRETCH, "max_stretch")
                    : 0.0D;
            if (type == IslandEntryType.ARCHIPELAGO && minStretch > maxStretch) {
                throw new IslandConfigException(path + ".min_stretch must be <= max_stretch");
            }

            double minShapePower = type == IslandEntryType.ARCHIPELAGO
                    ? optionalRangeDouble(entry, path, DEFAULT_ARCHIPELAGO_MIN_SHAPE_POWER, MIN_SHAPE_POWER, MAX_SHAPE_POWER, "min_shape_power")
                    : 0.0D;
            double maxShapePower = type == IslandEntryType.ARCHIPELAGO
                    ? optionalRangeDouble(entry, path, DEFAULT_ARCHIPELAGO_MAX_SHAPE_POWER, MIN_SHAPE_POWER, MAX_SHAPE_POWER, "max_shape_power")
                    : 0.0D;
            if (type == IslandEntryType.ARCHIPELAGO && minShapePower > maxShapePower) {
                throw new IslandConfigException(path + ".min_shape_power must be <= max_shape_power");
            }

            IslandOutline outline=entry.has("outline")?IslandOutline.parse(entry.get("outline")):null;
            if(outline!=null){paintedTiles+=outline.mask().tileCount();if(paintedTiles>PaintedMap.MAX_TILES)throw new IslandConfigException("Combined painted map and island outlines exceed 4096 tiles");}
            IslandTemperature entryTemp = parseTemperature(optionalString(entry, firstPresent(entry, "temperature", "climate"), "standard", path), path);
            if(type==IslandEntryType.OCEAN&&entryTemp.special())throw new IslandConfigException(path+".temperature for ocean objects must be standard, natural, temperate, cold or warm");
            parsedEntries.add(new IslandEntry(
                    type,
                    name,
                    optionalBoolean(entry, "overlap", false, path),
                    parseBiomeSelectors(optionalArray(entry, "exclude_biomes", path), path + ".exclude_biomes"),
                    entryTemp,
                    optionalRangeInt(entry, path, DEFAULT_BIOME_PATCH_SIZE, MIN_BIOME_PATCH_SIZE, MAX_BIOME_PATCH_SIZE, "biome_patch_size"),
                    new IslandNoise(
                            amplitudes,
                            noise == null ? name : optionalString(noise, "seed", name, path + ".noise"),
                            noise == null ? DEFAULT_FIRST_OCTAVE : optionalRangeInt(noise, path + ".noise", DEFAULT_FIRST_OCTAVE, -20, 20, "first_octave"),
                            noise == null ? DEFAULT_NOISE_SCALE : optionalPositiveDouble(noise, path + ".noise", DEFAULT_NOISE_SCALE, "scale")
                    ),
                    compiledRadiusX,
                    compiledRadiusZ,
                    optionalDouble(entry, path, 0.0D, "rotation", "rotation_degrees"),
                    optionalRangeDouble(entry, path, DEFAULT_SHAPE_POWER, MIN_SHAPE_POWER, MAX_SHAPE_POWER, "shape_power"),
                    optionalPositiveDouble(entry, path, DEFAULT_MULTIPLIER, "multiplier", "size_multiplier"),
                    centerX,
                    centerZ,
                    optionalRangeDouble(entry, path, DEFAULT_NOISE_STRENGTH, 0.0D, 1.0D, "roughness", "noise_strength"),
                    optionalPositiveDouble(entry, path, DEFAULT_EDGE_WIDTH, "shore_width", "edge_width"),
                    count,
                    minRadius,
                    maxRadius,
                    type == IslandEntryType.ARCHIPELAGO ? optionalRangeDouble(entry, path, DEFAULT_ARCHIPELAGO_SPREAD, 0.05D, 1.0D, "spread") : 0.0D,
                    type == IslandEntryType.ARCHIPELAGO ? optionalPositiveDouble(entry, path, DEFAULT_ARCHIPELAGO_SPACING, "spacing") : 0.0D,
                    minStretch,
                    maxStretch,
                    minShapePower,
                    maxShapePower,
                    outline,
                    parseCoast(entry,path,type),
                    carveLand
            ));
        }

        for (IslandEntry entry : parsedEntries) {
            if(entry.outline()!=null && ((entry.type()!=IslandEntryType.ISLAND && entry.type()!=IslandEntryType.OCEAN) || entry.overlap()))
                throw new IslandConfigException("Outlines require type island or ocean and overlap false");
            double amplitudeSum = entry.noise().amplitudes().stream().mapToDouble(Double::doubleValue).sum();
            if (!Double.isFinite(amplitudeSum) || entry.noise().amplitudes().size() > 16
                    || entry.noise().scale() > 1024 || entry.multiplier() > 100 || entry.edgeWidth() > 10
                    || entry.noise().firstOctave() + entry.noise().amplitudes().size() - 1 > 12
                    || Math.abs(entry.centerX()) > 30000000 || Math.abs(entry.centerZ()) > 30000000
                    || Math.abs(entry.rotationDegrees()) > 360000
                    || entry.maxRadius() * Math.max(1, entry.maxStretch()) > 60000000
                    || entry.maxStretch() > 100 || entry.spacing() > 1000
                    || (entry.type() == IslandEntryType.ARCHIPELAGO && entry.minRadius() * Math.min(1, entry.minStretch()) < 0.001)) {
                throw new IslandConfigException("Noise amplitudes/scale or shape parameters exceed supported limits");
            }
        }
        return new IslandConfig(enabled, outerOcean, parsedEntries, paintedMap,displayName,oceanTemperature,parseTemperature(optionalString(object,"temperature","standard","root"),"root"),paintedOcean);
    }

    public static JsonObject toJson(IslandConfig config) {
        JsonObject root = new JsonObject();
        if(!config.name().isEmpty())root.addProperty("name",config.name());
        root.addProperty("enabled", config.enabled());
        root.addProperty("outer_ocean", config.outerOcean());
        if(config.temperature()!=IslandTemperature.STANDARD)root.addProperty("temperature",config.temperature().id());
        if (config.oceanTemperature() != null) root.addProperty("ocean_temperature", config.oceanTemperature().name().toLowerCase(java.util.Locale.ROOT));
        JsonArray entries = new JsonArray();
        for (IslandEntry entry : config.entries()) {
            JsonObject value = new JsonObject();
            value.addProperty("type", entry.outline()!=null?(entry.type()==IslandEntryType.OCEAN?"outlined_ocean":"outlined_island"):entry.type().name().toLowerCase(java.util.Locale.ROOT));
            value.addProperty("name", entry.name());
            value.addProperty("overlap", entry.overlap());
            if(entry.type()==IslandEntryType.OCEAN)value.addProperty("carve_land",entry.carveLand());
            value.addProperty("x", entry.centerX()); value.addProperty("z", entry.centerZ());
            value.addProperty("radius_x", entry.xDivisor()); value.addProperty("radius_z", entry.zDivisor());
            value.addProperty("rotation", entry.rotationDegrees()); value.addProperty("shape_power", entry.shapePower());
            value.addProperty("multiplier", entry.multiplier()); value.addProperty("roughness", entry.noiseStrength());
            value.addProperty("shore_width", entry.edgeWidth());
            value.addProperty("temperature", entry.temperature().id());
            value.addProperty("biome_patch_size", entry.biomePatchSize());
            if(entry.outline()!=null)value.add("outline",entry.outline().toJson());
            if(entry.coast()!=null) {
                var coast=new JsonObject();coast.addProperty("beach_width_blocks",entry.coast().beachWidthBlocks());
                coast.addProperty("shallow_ocean_width_blocks",entry.coast().shallowOceanWidthBlocks());value.add("coast",coast);
            }
            value.add("exclude_biomes", GSON.toJsonTree(entry.excludedBiomes()));
            JsonObject noise = new JsonObject(); noise.addProperty("seed", entry.noise().seed());
            noise.addProperty("first_octave", entry.noise().firstOctave()); noise.addProperty("scale", entry.noise().scale());
            noise.add("amplitudes", GSON.toJsonTree(entry.noise().amplitudes())); value.add("noise", noise);
            if (entry.type() == IslandEntryType.ARCHIPELAGO) {
                value.addProperty("count", entry.count()); value.addProperty("min_radius", entry.minRadius());
                value.addProperty("max_radius", entry.maxRadius()); value.addProperty("spread", entry.spread());
                value.addProperty("spacing", entry.spacing()); value.addProperty("min_stretch", entry.minStretch());
                value.addProperty("max_stretch", entry.maxStretch()); value.addProperty("min_shape_power", entry.minShapePower());
                value.addProperty("max_shape_power", entry.maxShapePower());
            }
            entries.add(value);
        }
        root.add("entries", entries);
        if(config.paintedMap()!=null)root.add("painted_map",config.paintedMap().toJson());
        if(config.paintedOcean()!=null)root.add("painted_ocean",config.paintedOcean().toJson());
        return root;
    }

    private static CoastProfile parseCoast(JsonObject entry,String path,IslandEntryType type)throws IslandConfigException {
        if(!entry.has("coast"))return null;
        if(type==IslandEntryType.OCEAN)throw new IslandConfigException(path+".coast is only supported on land objects");
        var coast=requireObject(entry.get("coast"),path+".coast");
        if(!coast.has("beach_width_blocks")||!coast.has("shallow_ocean_width_blocks"))throw new IslandConfigException(path+".coast requires both widths");
        return new CoastProfile(optionalRangeInt(coast,path+".coast",16,0,4096,"beach_width_blocks"),
                optionalRangeInt(coast,path+".coast",128,0,4096,"shallow_ocean_width_blocks"));
    }

    private static List<String> parseBiomeSelectors(JsonArray array, String path) throws IslandConfigException {
        if (array == null) {
            return List.of();
        }

        List<String> selectors = new ArrayList<>();
        for (int index = 0; index < array.size(); index++) {
            JsonElement element = array.get(index);
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
                throw new IslandConfigException(path + "[" + index + "] must be a string");
            }

            String selector = element.getAsString();
            if (!isValidBiomeSelector(selector)) {
                throw new IslandConfigException(path + "[" + index + "] must be a biome id or tag like minecraft:plains or #minecraft:is_ocean");
            }
            selectors.add(selector);
        }
        return selectors;
    }

    private static boolean isValidBiomeSelector(String selector) {
        String id = selector.startsWith("#") ? selector.substring(1) : selector;
        return isValidBiomeId(id);
    }

    private static void validatePresetName(String value, String path) throws IslandConfigException {
        if(!isSafePresetName(value))throw new IslandConfigException(path+" must be a safe preset filename without path separators");
    }

    private static boolean isValidBiomeId(String id) {
        if (id.isEmpty()) {
            return false;
        }
        int separator = id.indexOf(':');
        if (separator <= 0 || separator == id.length() - 1 || id.indexOf(':', separator + 1) >= 0) {
            return false;
        }
        return isValidResourcePart(id.substring(0, separator), false) && isValidResourcePart(id.substring(separator + 1), true);
    }

    private static boolean isValidResourcePart(String value, boolean path) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            boolean valid = character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9'
                    || character == '_'
                    || character == '-'
                    || character == '.'
                    || path && character == '/';
            if (!valid) {
                return false;
            }
        }
        return true;
    }

    private static IslandEntryType parseEntryType(String value, String path) throws IslandConfigException {
        return switch (value.toLowerCase(java.util.Locale.ROOT)) {
            case "island", "outlined_island" -> IslandEntryType.ISLAND;
            case "ocean", "outlined_ocean" -> IslandEntryType.OCEAN;
            case "archipelago" -> IslandEntryType.ARCHIPELAGO;
            default -> throw new IslandConfigException(path + ".type must be one of island, outlined_island, ocean, outlined_ocean, archipelago");
        };
    }

    private static IslandTemperature parseTemperature(String value, String path) throws IslandConfigException {
        try { return IslandTemperature.parse(value); }
        catch(IllegalArgumentException error) { throw new IslandConfigException(path+".temperature: "+error.getMessage()); }
    }

    private static List<Double> parseAmplitudes(JsonArray array, int entryIndex) throws IslandConfigException {
        if (array.isEmpty()) {
            throw new IslandConfigException("entries[" + entryIndex + "].noise.amplitudes must not be empty");
        }

        List<Double> amplitudes = new ArrayList<>();
        for (int index = 0; index < array.size(); index++) {
            double amplitude = requireFiniteDouble(array.get(index), "entries[" + entryIndex + "].noise.amplitudes[" + index + "]");
            if (amplitude < 0.0D) {
                throw new IslandConfigException("entries[" + entryIndex + "].noise.amplitudes[" + index + "] must be >= 0");
            }
            amplitudes.add(amplitude);
        }
        return amplitudes;
    }

    private static JsonElement require(JsonObject object, String key, String path) throws IslandConfigException {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            throw new IslandConfigException(path + "." + key + " is required");
        }
        return value;
    }

    private static JsonObject requireObject(JsonElement element, String path) throws IslandConfigException {
        if (element == null || !element.isJsonObject()) {
            throw new IslandConfigException(path + " must be an object");
        }
        return element.getAsJsonObject();
    }

    private static JsonObject optionalObject(JsonObject object, String key, String path) throws IslandConfigException {
        if (!has(object, key)) {
            return null;
        }

        JsonElement value = object.get(key);
        if (!value.isJsonObject()) {
            throw new IslandConfigException(path + "." + key + " must be an object");
        }
        return value.getAsJsonObject();
    }

    private static JsonArray optionalArray(JsonObject object, String key, String path) throws IslandConfigException {
        if (!has(object, key)) {
            return null;
        }

        JsonElement value = object.get(key);
        if (!value.isJsonArray()) {
            throw new IslandConfigException(path + "." + key + " must be an array");
        }
        return value.getAsJsonArray();
    }

    private static JsonArray requireArray(JsonObject object, String key, String path) throws IslandConfigException {
        JsonElement value = require(object, key, path);
        if (!value.isJsonArray()) {
            throw new IslandConfigException(path + "." + key + " must be an array");
        }
        return value.getAsJsonArray();
    }

    private static boolean requireBoolean(JsonObject object, String key, int entryIndex) throws IslandConfigException {
        JsonElement value = require(object, key, "entries[" + entryIndex + "]");
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IslandConfigException("entries[" + entryIndex + "]." + key + " must be a boolean");
        }
        return value.getAsBoolean();
    }

    private static boolean optionalBoolean(JsonObject object, String key, boolean fallback, String path) throws IslandConfigException {
        if (!has(object, key)) {
            return fallback;
        }

        JsonElement value = object.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IslandConfigException(path + "." + key + " must be a boolean");
        }
        return value.getAsBoolean();
    }

    private static String requireString(JsonObject object, String key, String path) throws IslandConfigException {
        JsonElement value = require(object, key, path);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IslandConfigException(path + "." + key + " must be a string");
        }
        return value.getAsString();
    }

    private static String optionalString(JsonObject object, String key, String fallback, String path) throws IslandConfigException {
        if (!has(object, key)) {
            return fallback;
        }

        JsonElement value = object.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IslandConfigException(path + "." + key + " must be a string");
        }
        return value.getAsString();
    }

    private static int requireInt(JsonObject object, String key, String path) throws IslandConfigException {
        double value = requireDouble(object, key, path);
        if (value != Math.rint(value)) {
            throw new IslandConfigException(path + "." + key + " must be an integer");
        }
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IslandConfigException(path + "." + key + " must fit a Java int");
        }
        return (int) value;
    }

    private static int optionalInt(JsonObject object, String key, int fallback, String path) throws IslandConfigException {
        if (!has(object, key)) {
            return fallback;
        }

        double value = requireDouble(object, key, path);
        if (value != Math.rint(value)) {
            throw new IslandConfigException(path + "." + key + " must be an integer");
        }
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IslandConfigException(path + "." + key + " must fit a Java int");
        }
        return (int) value;
    }

    private static int optionalPositiveInt(JsonObject object, String path, int fallback, String... keys) throws IslandConfigException {
        for (String key : keys) {
            if (has(object, key)) {
                int value = requireInt(object, key, path);
                if (value <= 0) {
                    throw new IslandConfigException(path + "." + key + " must be positive");
                }
                return value;
            }
        }
        return fallback;
    }

    private static int optionalRangeInt(JsonObject object, String path, int fallback, int min, int max, String... keys) throws IslandConfigException {
        for (String key : keys) {
            if (has(object, key)) {
                int value = requireInt(object, key, path);
                if (value < min || value > max) {
                    throw new IslandConfigException(path + "." + key + " must be between " + min + " and " + max);
                }
                return value;
            }
        }
        return fallback;
    }

    private static double requirePositiveDouble(JsonObject object, String key, String path) throws IslandConfigException {
        double value = requireDouble(object, key, path);
        if (value <= 0.0D) {
            throw new IslandConfigException(path + "." + key + " must be positive");
        }
        return value;
    }

    private static double optionalPositiveDouble(JsonObject object, String path, double fallback, String... keys) throws IslandConfigException {
        for (String key : keys) {
            if (has(object, key)) {
                double value = requireDouble(object, key, path);
                if (value <= 0.0D) {
                    throw new IslandConfigException(path + "." + key + " must be positive");
                }
                return value;
            }
        }
        return fallback;
    }

    private static double optionalRangeDouble(JsonObject object, String path, double fallback, double min, double max, String... keys) throws IslandConfigException {
        for (String key : keys) {
            if (has(object, key)) {
                double value = requireDouble(object, key, path);
                if (value < min || value > max) {
                    throw new IslandConfigException(path + "." + key + " must be between " + min + " and " + max);
                }
                return value;
            }
        }
        return fallback;
    }

    private static double optionalDouble(JsonObject object, String path, double fallback, String... keys) throws IslandConfigException {
        for (String key : keys) {
            if (has(object, key)) {
                return requireDouble(object, key, path);
            }
        }
        return fallback;
    }

    private static double requireAliasDouble(JsonObject object, String path, String... keys) throws IslandConfigException {
        for (String key : keys) {
            if (has(object, key)) {
                return requireDouble(object, key, path);
            }
        }
        throw new IslandConfigException(path + " must define " + String.join(" or ", keys));
    }

    private static double requireDouble(JsonObject object, String key, String path) throws IslandConfigException {
        return requireFiniteDouble(require(object, key, path), path + "." + key);
    }

    private static double requireFiniteDouble(JsonElement element, String path) throws IslandConfigException {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IslandConfigException(path + " must be a number");
        }

        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new IslandConfigException(path + " must be finite");
        }
        return value;
    }

    private static boolean has(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && !value.isJsonNull();
    }

    private static String firstPresent(JsonObject object, String primary, String secondary) {
        return has(object, primary) ? primary : secondary;
    }
}
