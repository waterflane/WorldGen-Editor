package org.wodichka.worldgen_editor.preview;

import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Prepare an immutable production Forge launch; user mods are never remapped or rewritten. */
final class ForgeRuntimePreparation {
    private ForgeRuntimePreparation(){}
    private static <T> T await(java.util.concurrent.CompletableFuture<T> future,Runnable checkpoint)throws Exception {
        try{for(;;){checkpoint.run();try{return future.get(100,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.TimeoutException waiting){}}}
        catch(Exception failure){future.cancel(true);throw failure;}
    }
    static void prepare(Path root,Path snapshot,String version,Consumer<Process> running,Runnable checkpoint)throws Exception {
        checkpoint.run();
        Path wge=root.resolve("forge/build/libs/worldgen-editor-forge-0.4.0-b1.jar");
        Path preview=root.resolve("forge/build/libs/worldgen-editor-forge-0.4.0-b1-preview-runtime.jar");
        if(!Files.isRegularFile(wge)||!Files.isRegularFile(preview))throw new IOException("Prepare the current Forge runtime with start-preview.ps1 -Prepare");
        Path cache=root.resolve("build/forge-preview-runtimes").resolve("1.20.1-"+version);
        Path installed=cache.resolve("libraries/net/minecraftforge/forge/1.20.1-"+version+"/win_args.txt");
        Path existing=root.resolve("build/forge-release-smoke/libraries/net/minecraftforge/forge/1.20.1-"+version+"/win_args.txt");
        if(Files.isRegularFile(existing))installed=existing;
        if(!Files.isRegularFile(installed)||installed.startsWith(cache)&&!Files.isRegularFile(cache.resolve("prepared.marker"))){
            Files.createDirectories(cache);String base="https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-"+version+"/forge-1.20.1-"+version+"-installer.jar";
            var http=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();Path installer=cache.resolve("installer.jar");
            var checksum=await(http.sendAsync(HttpRequest.newBuilder(URI.create(base+".sha1")).timeout(java.time.Duration.ofSeconds(30)).build(),HttpResponse.BodyHandlers.ofString()),checkpoint);
            if(checksum.statusCode()!=200||!checksum.body().trim().matches("[0-9a-fA-F]{40}"))throw new IOException("Could not verify the Forge "+version+" installer checksum");
            var download=await(http.sendAsync(HttpRequest.newBuilder(URI.create(base)).timeout(java.time.Duration.ofMinutes(2)).build(),HttpResponse.BodyHandlers.ofFile(installer,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE)),checkpoint);
            if(download.statusCode()!=200||!ProfileManager.hash(installer,"SHA-1").equalsIgnoreCase(checksum.body().trim()))throw new IOException("Forge installer checksum mismatch");
            var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin/java.exe").toString(),"-jar",installer.toString(),"--installServer").directory(cache.toFile()).redirectErrorStream(true).redirectOutput(cache.resolve("install.log").toFile()).start();running.accept(process);
            if(!process.waitFor(600,TimeUnit.SECONDS)){process.destroyForcibly();throw new IOException("Forge installation timed out: "+cache.resolve("install.log"));}
            if(process.exitValue()!=0)throw new IOException("Forge installation failed: "+cache.resolve("install.log"));
            checkpoint.run();Files.writeString(cache.resolve("prepared.marker"),version);
        }
        if(!Files.isRegularFile(installed))throw new IOException("Forge server launch arguments are missing");
        Path libraries=installed;while(libraries!=null&&!libraries.getFileName().toString().equals("libraries"))libraries=libraries.getParent();
        if(libraries==null)throw new IOException("Invalid Forge library directory");
        var command=new ArrayList<String>();command.add(Path.of(System.getProperty("java.home"),"bin/java.exe").toString());
        for(String original:Files.readAllLines(installed)){
            String line=original.trim();if(line.isEmpty()||line.startsWith("#"))continue;
            line=line.replace("libraries/",libraries.toString().replace('\\','/')+"/").replace("-DlibraryDirectory=libraries","-DlibraryDirectory="+libraries.toString().replace('\\','/'));
            if(line.startsWith("-D"))command.add(line);
            else{int separator=line.indexOf(' ');if(separator<0)command.add(line);else{command.add(line.substring(0,separator));command.add(line.substring(separator+1));}}
        }
        command.add("nogui");
        Path mods=snapshot.resolve("mods");Files.createDirectories(mods);Files.copy(wge,mods.resolve(wge.getFileName()));Files.copy(preview,mods.resolve(preview.getFileName()));
        Path runtime=snapshot.resolve("runtime");Files.createDirectories(runtime);
        var launch=new JsonObject();launch.add("command",new Gson().toJsonTree(command));launch.addProperty("main_class","cpw.mods.bootstraplauncher.BootstrapLauncher");launch.add("environment",new JsonObject());Files.writeString(runtime.resolve("launch.json"),new GsonBuilder().setPrettyPrinting().create().toJson(launch));
        Path run=snapshot.resolve("run");Files.createDirectories(run);Files.writeString(run.resolve("eula.txt"),"eula=true\n");Files.writeString(run.resolve("server.properties"),"level-type=minecraft:normal\nlevel-seed=0\nonline-mode=false\nserver-ip=127.0.0.1\nserver-port=0\ngenerate-structures=false\nmax-tick-time=-1\n");
        // Forge discovers production jars from the run directory; snapshots retain the untouched inputs.
        Path runMods=run.resolve("mods");Files.createDirectories(runMods);try(var files=Files.list(mods)){for(var file:files.toList())Files.copy(file,runMods.resolve(file.getFileName()));}
    }
}
