package org.wodichka.worldgen_editor.launcher;

import com.google.gson.*;
import net.fabricmc.mappingio.adapter.MappingSourceNsSwitch;
import net.fabricmc.mappingio.format.proguard.ProGuardFileReader;
import net.fabricmc.mappingio.tree.MappingTree;
import net.fabricmc.mappingio.tree.MemoryMappingTree;
import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Downloads official Mojang server binaries on demand, verifies checksums,
 * remaps obfuscated names to official Mojang mappings locally, and caches the result.
 * No Mojang files are bundled inside the portable release archive.
 */
public final class MojangRuntimePreparer {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String, Object> LOCKS = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15))
        .build();

    private record Spec(
        String minecraft,
        String serverUrl, String serverSha1, long serverSize,
        String mappingsUrl, String mappingsSha1, long mappingsSize
    ) {}

    private static final Map<String, Spec> SPECS = Map.of(
        "1.21.1", new Spec(
            "1.21.1",
            "https://piston-data.mojang.com/v1/objects/59353fb40c36d304f2035d51e7d6e6baa98dc05c/server.jar",
            "59353fb40c36d304f2035d51e7d6e6baa98dc05c",
            51627615L,
            "https://piston-data.mojang.com/v1/objects/03f8985492bda0afc0898465341eb0acef35f570/server.txt",
            "03f8985492bda0afc0898465341eb0acef35f570",
            7456063L
        ),
        "1.20.1", new Spec(
            "1.20.1",
            "https://piston-data.mojang.com/v1/objects/84194a2f286ef7c14ed7ce0090dba59902951553/server.jar",
            "84194a2f286ef7c14ed7ce0090dba59902951553",
            47791053L,
            "https://piston-data.mojang.com/v1/objects/0b4dba049482496c507b2387a73a913230ebbd76/server.txt",
            "0b4dba049482496c507b2387a73a913230ebbd76",
            6154195L
        )
    );

    private MojangRuntimePreparer() {}

    public static List<Path> ensurePrepared(
        String targetId,
        String minecraft,
        Path engineJar,
        Path cacheRoot,
        BiConsumer<String, Integer> progress
    ) throws Exception {
        Spec spec = SPECS.get(minecraft);
        if (spec == null) throw new IllegalArgumentException("No Mojang runtime spec for Minecraft " + minecraft);
        Object lock = LOCKS.computeIfAbsent(targetId, ignored -> new Object());
        synchronized (lock) {
            Path dir = cacheRoot.resolve(targetId);
            Path namedJar = dir.resolve("minecraft-server-named.jar");
            Path libsDir = dir.resolve("libraries");
            Path marker = dir.resolve("ready.json");

            List<Path> cached = validateCache(spec, engineJar, namedJar, libsDir, marker);
            if (cached != null) return cached;

            Files.createDirectories(dir);
            Files.createDirectories(libsDir);
            Path tempBundler = dir.resolve("server-bundler.tmp");
            Path tempMappings = dir.resolve("server-mappings.tmp");
            Path tempRaw = dir.resolve("raw-server.jar");
            Path tempNamed = dir.resolve("minecraft-server-named.part.jar");

            try {
                emit(progress, "Downloading Minecraft " + minecraft + " server from Mojang…", 2);
                downloadWithSha1(spec.serverUrl, spec.serverSha1, spec.serverSize, tempBundler,
                    pct -> emit(progress, "Downloading Minecraft " + minecraft + " server… " + pct + "%", (int) (pct * 0.68)));

                emit(progress, "Downloading Minecraft " + minecraft + " official mappings…", 70);
                downloadWithSha1(spec.mappingsUrl, spec.mappingsSha1, spec.mappingsSize, tempMappings,
                    pct -> emit(progress, "Downloading Minecraft " + minecraft + " mappings… " + pct + "%", 70 + (int) (pct * 0.10)));

                emit(progress, "Extracting Minecraft " + minecraft + " libraries…", 81);
                List<String> libRelPaths = new ArrayList<>();
                List<Path> libPaths = new ArrayList<>();
                try (ZipFile zip = new ZipFile(tempBundler.toFile())) {
                    String versionLine = readListEntry(zip, "META-INF/versions.list");
                    String[] vParts = versionLine.split("\t");
                    if (vParts.length < 3) throw new IOException("Malformed META-INF/versions.list in server.jar");
                    extractVerified(zip, "META-INF/versions/" + vParts[2].trim(), tempRaw, vParts[0].trim());

                    List<String> libLines = readListEntries(zip, "META-INF/libraries.list");
                    for (String line : libLines) {
                        String[] parts = line.split("\t");
                        if (parts.length < 3) continue;
                        String sha256 = parts[0].trim();
                        String rel = parts[2].trim();
                        String fileName = rel.substring(rel.lastIndexOf('/') + 1);
                        if (isSkippedLib(fileName)) continue;
                        Path out = libsDir.resolve(fileName);
                        if (!Files.isRegularFile(out) || !sha256(out).equalsIgnoreCase(sha256)) {
                            extractVerified(zip, "META-INF/libraries/" + rel, out, sha256);
                        }
                        libRelPaths.add(fileName);
                        libPaths.add(out);
                    }
                }

                emit(progress, "Remapping Minecraft " + minecraft + " official mappings…", 86);
                remapToOfficial(tempRaw, tempMappings, libPaths, tempNamed);

                Files.move(tempNamed, namedJar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

                JsonObject ready = new JsonObject();
                ready.addProperty("minecraft", minecraft);
                ready.addProperty("server_sha1", spec.serverSha1);
                ready.addProperty("mappings_sha1", spec.mappingsSha1);
                JsonArray libsJson = new JsonArray();
                for (String rel : libRelPaths) libsJson.add(rel);
                ready.add("libraries", libsJson);
                Path markerTmp = dir.resolve("ready.json.tmp");
                Files.writeString(markerTmp, JSON.toJson(ready), StandardCharsets.UTF_8);
                Files.move(markerTmp, marker, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

                emit(progress, "Prepared Minecraft " + minecraft + " runtime", 100);
                List<Path> classpath = new ArrayList<>();
                classpath.add(engineJar);
                classpath.add(namedJar);
                classpath.addAll(libPaths);
                return classpath;
            } finally {
                Files.deleteIfExists(tempBundler);
                Files.deleteIfExists(tempMappings);
                Files.deleteIfExists(tempRaw);
                Files.deleteIfExists(tempNamed);
            }
        }
    }

    private static List<Path> validateCache(Spec spec, Path engineJar, Path namedJar, Path libsDir, Path marker) {
        if (!Files.isRegularFile(marker) || !Files.isRegularFile(namedJar)) return null;
        try {
            JsonObject ready = JsonParser.parseString(Files.readString(marker, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!spec.minecraft.equals(ready.get("minecraft").getAsString())) return null;
            if (!spec.serverSha1.equalsIgnoreCase(ready.get("server_sha1").getAsString())) return null;
            if (!spec.mappingsSha1.equalsIgnoreCase(ready.get("mappings_sha1").getAsString())) return null;
            List<Path> cp = new ArrayList<>();
            cp.add(engineJar);
            cp.add(namedJar);
            for (JsonElement elem : ready.getAsJsonArray("libraries")) {
                Path lib = libsDir.resolve(elem.getAsString());
                if (!Files.isRegularFile(lib)) return null;
                cp.add(lib);
            }
            return cp;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean isSkippedLib(String fileName) {
        return fileName.startsWith("oshi-")
            || fileName.startsWith("jna-")
            || fileName.startsWith("lwjgl")
            || fileName.startsWith("netty-transport-native-");
    }

    private static void downloadWithSha1(
        String url,
        String expectedSha1,
        long expectedSize,
        Path target,
        java.util.function.IntConsumer percent
    ) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(180))
            .header("User-Agent", "WorldGenEditorPreview/0.4.0")
            .GET()
            .build();
        HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() != 200) {
            throw new IOException("Failed to download from Mojang CDN (HTTP " + res.statusCode() + "): " + url);
        }
        long total = res.headers().firstValueAsLong("Content-Length").orElse(expectedSize);
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        long readTotal = 0;
        int lastPct = -1;
        byte[] buf = new byte[65536];
        try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(target)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n == 0) continue;
                sha1.update(buf, 0, n);
                out.write(buf, 0, n);
                readTotal += n;
                if (total > 0) {
                    int pct = (int) Math.min(100, (readTotal * 100L) / total);
                    if (pct != lastPct && pct % 2 == 0) {
                        lastPct = pct;
                        percent.accept(pct);
                    }
                }
            }
        }
        String actual = HexFormat.of().formatHex(sha1.digest());
        if (!actual.equalsIgnoreCase(expectedSha1)) {
            Files.deleteIfExists(target);
            throw new IOException("SHA-1 checksum mismatch for " + url + " (expected " + expectedSha1 + ", got " + actual + ")");
        }
    }

    private static String readListEntry(ZipFile zip, String name) throws IOException {
        List<String> lines = readListEntries(zip, name);
        if (lines.isEmpty()) throw new IOException("Empty " + name + " in server.jar");
        return lines.get(0);
    }

    private static List<String> readListEntries(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new IOException("Missing " + name + " in server.jar");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
            List<String> out = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) out.add(line);
            }
            return out;
        }
    }

    private static void extractVerified(ZipFile zip, String entryName, Path target, String expectedSha256) throws Exception {
        ZipEntry entry = zip.getEntry(entryName);
        if (entry == null) throw new IOException("Missing entry in server.jar: " + entryName);
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".part");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(zip.getInputStream(entry), digest);
             OutputStream out = Files.newOutputStream(tmp)) {
            in.transferTo(out);
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(expectedSha256)) {
            Files.deleteIfExists(tmp);
            throw new IOException("SHA-256 mismatch extracting " + entryName);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) digest.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void remapToOfficial(Path rawServerJar, Path mappingsFile, List<Path> libPaths, Path outputJar) throws Exception {
        MemoryMappingTree tree = new MemoryMappingTree();
        try (BufferedReader reader = Files.newBufferedReader(mappingsFile, StandardCharsets.UTF_8)) {
            ProGuardFileReader.read(reader, "named", "official", new MappingSourceNsSwitch(tree, "official"));
        }
        IMappingProvider provider = acceptor -> {
            for (MappingTree.ClassMapping cls : tree.getClasses()) {
                String srcClass = cls.getSrcName();
                String dstClass = cls.getDstName(0);
                if (dstClass != null) acceptor.acceptClass(srcClass, dstClass);
                for (MappingTree.FieldMapping field : cls.getFields()) {
                    String dst = field.getDstName(0);
                    String desc = field.getSrcDesc();
                    if (dst != null && desc != null) {
                        acceptor.acceptField(new IMappingProvider.Member(srcClass, field.getSrcName(), desc), dst);
                    }
                }
                for (MappingTree.MethodMapping method : cls.getMethods()) {
                    String dst = method.getDstName(0);
                    String desc = method.getSrcDesc();
                    if (dst != null && desc != null) {
                        acceptor.acceptMethod(new IMappingProvider.Member(srcClass, method.getSrcName(), desc), dst);
                    }
                }
            }
        };

        int threads = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors()));
        TinyRemapper remapper = TinyRemapper.newRemapper()
            .withMappings(provider)
            .ignoreFieldDesc(false)
            .threads(threads)
            .build();
        try {
            remapper.readClassPath(libPaths.toArray(Path[]::new));
            remapper.readInputs(rawServerJar);
            try (OutputConsumerPath consumer = new OutputConsumerPath.Builder(outputJar).assumeArchive(true).build()) {
                consumer.addNonClassFiles(rawServerJar, NonClassCopyMode.FIX_META_INF, remapper);
                remapper.apply(consumer);
            }
        } finally {
            remapper.finish();
        }
    }

    private static void emit(BiConsumer<String, Integer> progress, String text, int pct) {
        if (progress != null) progress.accept(text, pct);
    }
}
