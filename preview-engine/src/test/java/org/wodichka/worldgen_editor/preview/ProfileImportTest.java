package org.wodichka.worldgen_editor.preview;

import com.google.gson.JsonObject;
import java.nio.file.*;
import java.util.jar.*;
import java.util.zip.*;

final class ProfileImportTest {
    static void run()throws Exception {
        Path root=Files.createTempDirectory("wge-profile-test"),source=root.resolve("source"),copy=root.resolve("copy");
        Files.createDirectories(source.resolve("config"));Files.writeString(source.resolve("config/worldgen.json"),"{\"seed\":2}");
        ProfileManager.copyTree(source,copy,new long[]{0,0},new JsonObject());
        GenerationContextTest.check(Files.readString(copy.resolve("config/worldgen.json")).equals(Files.readString(source.resolve("config/worldgen.json"))),"Import changed config bytes");
        var cancel=new JsonObject();cancel.addProperty("cancelled",true);
        try{ProfileManager.copyTree(source,root.resolve("cancelled"),new long[]{0,0},cancel);throw new AssertionError("Cancelled import copied files");}catch(java.util.concurrent.CancellationException expected){}
        Path mods=root.resolve("mods");Files.createDirectories(mods);Path jar=mods.resolve("test.jar");
        var nested=new java.io.ByteArrayOutputStream();try(var library=new JarOutputStream(nested)){library.putNextEntry(new JarEntry("example/Marker.txt"));library.write("unchanged classes".getBytes());library.closeEntry();}
        try(var archive=new ZipOutputStream(Files.newOutputStream(jar))){
            archive.putNextEntry(new ZipEntry("META-INF/mods.toml"));archive.write("modLoader=\"javafml\"\n[[mods]]\nmodId=\"example\"\nversion=\"1.2.3\"\n".getBytes());archive.closeEntry();
            archive.putNextEntry(new ZipEntry("META-INF/jarjar/library.jar"));archive.write(nested.toByteArray());archive.closeEntry();
        }
        var before=ProfileManager.hash(jar,"SHA-256");var metadata=ProfileManager.modMetadata(jar);
        GenerationContextTest.check(metadata.get("id").getAsString().equals("example")&&metadata.get("version").getAsString().equals("1.2.3"),"Mod identity detection failed");
        NestedPreviewLibraries.prepare(root);
        try(var files=Files.list(root.resolve("runtime-libs"))){var file=files.filter(p->p.toString().endsWith(".jar")).findFirst().orElseThrow();try(var library=new JarFile(file.toFile())){
            GenerationContextTest.check(library.getManifest().getMainAttributes().getValue("FMLModType").equals("GAMELIBRARY"),"Nested library not loadable by Forge");
            GenerationContextTest.check(new String(library.getInputStream(library.getEntry("example/Marker.txt")).readAllBytes()).equals("unchanged classes"),"Nested content changed");
        }}
        GenerationContextTest.check(ProfileManager.hash(jar,"SHA-256").equals(before),"Nested extraction modified source jar");
        metadataVersions(root);
        metadataTables(root);
        wrongLoaderJars(root);
        System.out.println("Profile copy, cancellation, identity and nested-library preservation passed");
    }
    private static void metadataVersions(Path root)throws Exception {
        Path prism=root.resolve("prism");Files.createDirectories(prism);
        Files.writeString(prism.resolve("mmc-pack.json"),"{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.20.1\"},{\"uid\":\"net.minecraftforge\",\"version\":\"47.4.20\"}]}");
        GenerationContextTest.check(ProfileManager.detectVersion(prism).equals("47.4.20"),"Prism loader version replaced by test lock");
        Path curse=root.resolve("curse");Files.createDirectories(curse);
        Files.writeString(curse.resolve("manifest.json"),"{\"minecraft\":{\"version\":\"1.20.1\",\"modLoaders\":[{\"id\":\"forge-47.4.21\"}]}}");
        GenerationContextTest.check(ProfileManager.detectVersion(curse).equals("47.4.21"),"CurseForge loader version replaced by test lock");
        Path modrinth=root.resolve("modrinth");Files.createDirectories(modrinth);
        Files.writeString(modrinth.resolve("profile.json"),"{\"metadata\":{\"game_version\":\"1.20.1\",\"loader\":\"forge\",\"loader_version\":\"47.4.22\"}}");
        GenerationContextTest.check(ProfileManager.detectVersion(modrinth).equals("47.4.22"),"Modrinth profile loader version replaced by test lock");
        Files.writeString(curse.resolve("manifest.json"),"{\"minecraft\":{\"version\":\"1.20.4\",\"modLoaders\":[{\"id\":\"forge-20.4.237\"}]}}");
        try{ProfileManager.detectVersion(curse);throw new AssertionError("Wrong Minecraft version accepted");}catch(java.io.IOException expected){}
        Files.writeString(prism.resolve("modrinth.index.json"),"{\"dependencies\":{\"minecraft\":\"1.20.1\",\"forge\":\"47.4.23\"}}");
        try{ProfileManager.detectVersion(prism);throw new AssertionError("Conflicting loader versions silently replaced");}catch(java.io.IOException expected){}
    }
    private static void metadataTables(Path root)throws Exception {
        Path jar=root.resolve("dependency-first.jar");
        var manifest=new Manifest();manifest.getMainAttributes().putValue("Manifest-Version","1.0");manifest.getMainAttributes().putValue("Implementation-Version","3.0.17");
        try(var archive=new JarOutputStream(Files.newOutputStream(jar),manifest)){
            archive.putNextEntry(new JarEntry("META-INF/mods.toml"));
            archive.write(("modLoader=\"javafml\"\n[[dependencies.tectonic]]\nmodId=\"lithostitched\"\nversionRange=\"[1.4.11,)\"\n[[mods]]\nmodId=\"tectonic\"\nversion=\"${file.jarVersion}\"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));archive.closeEntry();
        }
        var metadata=ProfileManager.modMetadata(jar);
        GenerationContextTest.check(metadata.get("id").getAsString().equals("tectonic"),"Dependency table was mistaken for the owning mod");
        GenerationContextTest.check(metadata.get("version").getAsString().equals("3.0.17"),"Manifest version placeholder was not resolved");
        Path plain=root.resolve("unknown-instance");Files.createDirectories(plain);
        try{ProfileManager.detectVersion(plain);throw new AssertionError("Unknown loader silently replaced by the lock");}catch(java.io.IOException expected){}
        Files.createDirectories(plain.resolve("logs"));Files.writeString(plain.resolve("logs/latest.log"),"Forge mod loading, version 47.4.24, for MC 1.20.1");
        GenerationContextTest.check(ProfileManager.detectVersion(plain).equals("47.4.24"),"Logged loader version replaced by the lock");
        for(String metadataText:new String[]{"{\"dependencies\":{\"minecraft\":\"1.20.1\",\"forge\":\"47.3.0\"}}","{\"dependencies\":{\"minecraft\":\"1.20.1\",\"neoforge\":\"47.1.0\"}}"}){
            Files.writeString(plain.resolve("modrinth.index.json"),metadataText);
            try{ProfileManager.detectVersion(plain);throw new AssertionError("Unsupported loader accepted");}catch(java.io.IOException expected){}
        }
    }

    private static void wrongLoaderJars(Path root)throws Exception {
        Path neo=root.resolve("neoforge-only.jar");
        try(var archive=new JarOutputStream(Files.newOutputStream(neo))){archive.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));archive.write("[[mods]]\nmodId=\"wrong_loader\"\nversion=\"1.0\"\n".getBytes());archive.closeEntry();}
        try{ProfileManager.modMetadata(neo);throw new AssertionError("NeoForge-only jar would be silently skipped by Forge");}catch(java.io.IOException expected){GenerationContextTest.check(expected.getMessage().contains("neoforge-only.jar"),"Wrong-loader error omitted the filename");}
        Path unknown=root.resolve("unknown.jar");try(var archive=new JarOutputStream(Files.newOutputStream(unknown))){}
        try{ProfileManager.modMetadata(unknown);throw new AssertionError("Unrecognized root jar accepted");}catch(java.io.IOException expected){}
        Path library=root.resolve("library.jar");var manifest=new Manifest();manifest.getMainAttributes().putValue("Manifest-Version","1.0");manifest.getMainAttributes().putValue("FMLModType","GAMELIBRARY");
        try(var archive=new JarOutputStream(Files.newOutputStream(library),manifest)){}
        GenerationContextTest.check(!ProfileManager.modMetadata(library).has("id"),"A declared Forge library requires no mod ID");
    }

}
