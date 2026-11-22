package org.wodichka.worldgen_editor.preview;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import javax.swing.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import java.util.zip.ZipFile;

/** Imports immutable copies. Only a successfully bootstrapped snapshot becomes a profile. */
public final class ProfileManager implements AutoCloseable {
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    private static final Set<String> ROOTS=Set.of("mods","config","defaultconfigs","datapacks","kubejs","scripts","openloader","global_packs","paxi","moonlight-global-datapacks");
    private static final Set<String> CLIENT=Set.of("sodium","iris","embeddium","oculus","fancymenu","reeses_sodium_options","sodium_extra","entityculling","immediatelyfast","modmenu");
    private static final Map<String,List<String>> LOCKED=Map.of(
        "terrablender",List.of("terrablender"),"bop",List.of("biomes-o-plenty","glitchcore","terrablender"),
        "terralith",List.of("terralith"),"tectonic",List.of("tectonic","lithostitched"),
        "terratonic",List.of("terralith","tectonic","lithostitched"),
        "bop_terralith",List.of("biomes-o-plenty","glitchcore","terrablender","terralith"),
        "bop_tectonic",List.of("biomes-o-plenty","glitchcore","terrablender","tectonic","lithostitched"),
        "combined",List.of("biomes-o-plenty","glitchcore","terrablender","terralith","tectonic","lithostitched"));
    private final Path site,root,storage;
    private record ArtifactStamp(long size,java.nio.file.attribute.FileTime modified,String hash){}
    private final Map<Path,ArtifactStamp> artifactHashes=new HashMap<>();
    private synchronized String artifactHash(String filename)throws IOException {
        Path file=root.resolve("forge/build/libs").resolve(filename);var attributes=Files.readAttributes(file,BasicFileAttributes.class);var cached=artifactHashes.get(file);
        if(cached!=null&&cached.size==attributes.size()&&cached.modified.equals(attributes.lastModifiedTime()))return cached.hash;
        String value=hash(file,"SHA-256");artifactHashes.put(file,new ArtifactStamp(attributes.size(),attributes.lastModifiedTime(),value));return value;
    }
    private boolean current(JsonObject profile)throws IOException {
        return profile.has("runtime_revision")&&profile.get("runtime_revision").getAsInt()==3
            &&profile.has("wge_sha256")&&profile.get("wge_sha256").getAsString().equals(artifactHash("worldgen-editor-forge-0.4.0-b1.jar"))
            &&profile.has("preview_runtime_sha256")&&profile.get("preview_runtime_sha256").getAsString().equals(artifactHash("worldgen-editor-forge-0.4.0-b1-preview-runtime.jar"));
    }
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ExecutorService imports=Executors.newSingleThreadExecutor();
    private final Map<String,Path> jobSnapshots=new ConcurrentHashMap<>();
    private final Map<String,JsonObject> jobs=new ConcurrentHashMap<>();
    private final Map<String,String> remoteSessions=Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile JFileChooser activePicker;
    private volatile Process child;private String activeId,activeSnapshot;private JsonObject activeCatalog;private int childPort;private volatile Process preparation;
    public ProfileManager(Path site)throws IOException {
        this.site=site;root=Path.of(System.getProperty("wge.preview.modRoot",site.resolveSibling("WorldGen Editor").toString())).toAbsolutePath().normalize();
        storage=root.resolve("build/preview-profiles");Files.createDirectories(storage);
    }
    public void register(HttpServer server){
        server.createContext("/api/profiles/runtime",e->PreviewServer.handle(e,this::runtimeInfo));
        server.createContext("/api/profiles/list",e->PreviewServer.handle(e,this::list));
        server.createContext("/api/profiles/status",e->PreviewServer.handle(e,()->{
            String q=e.getRequestURI().getQuery();String id=q==null?"":q.replaceFirst("^id=","");
            var state=jobs.get(id);if(state==null)throw new IllegalArgumentException("Unknown profile operation");synchronized(state){return state.deepCopy();}
        }));
        server.createContext("/api/profiles/prepare",e->PreviewServer.handle(e,()->begin(PreviewServer.read(e))));
        server.createContext("/api/profiles/cancel",e->PreviewServer.handle(e,()->{
            var request=PreviewServer.read(e);var state=jobs.get(request.get("job").getAsString());
            boolean cancelled=false;
            if(state!=null)synchronized(state){if(!Set.of("ready","failed","cancelled").contains(state.get("state").getAsString())){state.addProperty("cancelled",true);state.addProperty("state","cancelled");cancelled=true;}}
            if(cancelled){SwingUtilities.invokeLater(()->{var picker=activePicker;if(picker!=null)picker.cancelSelection();});if(preparation!=null)preparation.descendants().forEach(ProcessHandle::destroy);if(preparation!=null)preparation.destroy();}
            return new JsonObject();
        }));
    }
    private synchronized JsonObject runtimeInfo()throws Exception {var result=child==null||!child.isAlive()?new JsonObject():remote("info",null);if(child!=null&&child.isAlive()){result.addProperty("pid",child.pid());result.addProperty("profile",activeId);}return result;}
    private JsonObject list()throws IOException {
        var result=new JsonObject();var values=new JsonArray();
        var vanilla=new JsonObject();vanilla.addProperty("id","vanilla");vanilla.addProperty("name","Minecraft + WGE");vanilla.addProperty("heap_mib",512);vanilla.addProperty("status","verified");values.add(vanilla);
        LOCKED.keySet().stream().sorted().forEach(id->{if(Files.isRegularFile(storage.resolve("supported-"+id).resolve("profile.json")))return;var value=new JsonObject();value.addProperty("id","supported-"+id);value.addProperty("name",switch(id){case "bop"->"Biomes O’ Plenty";case "terratonic"->"Terralith + Tectonic";case "combined"->"All supported mods";default->id.replace('_',' ');});value.addProperty("heap_mib",2048);value.addProperty("status","not prepared");values.add(value);});
        try(var dirs=Files.list(storage)){for(var dir:dirs.filter(Files::isDirectory).toList()){
            var manifest=dir.resolve("profile.json");if(Files.isRegularFile(manifest)){var value=JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();value.remove("source");value.remove("snapshot");if(!current(value))value.addProperty("status","outdated");values.add(value);}
        }}result.add("profiles",values);return result;
    }
    private static boolean inProgress(JsonObject state){synchronized(state){return !Set.of("ready","failed","cancelled").contains(state.get("state").getAsString());}}
    private synchronized JsonObject begin(JsonObject request){
        if(jobs.values().stream().anyMatch(ProfileManager::inProgress))throw new IllegalArgumentException("A profile operation is already in progress");
        String job=UUID.randomUUID().toString();var state=new JsonObject();state.addProperty("job",job);state.addProperty("state","queued");jobs.put(job,state);
        while(jobs.size()>32){var old=jobs.entrySet().stream().filter(e->Set.of("ready","failed","cancelled").contains(e.getValue().get("state").getAsString())).findFirst();if(old.isEmpty())break;jobs.remove(old.get().getKey());}
        imports.submit(()->{
            try{prepare(request,state);}catch(Exception error){synchronized(state){state.addProperty("state",state.has("cancelled")?"cancelled":"failed");state.addProperty("error",error.getMessage()==null?error.toString():error.getMessage());}
                Path failed=jobSnapshots.get(job);if(failed!=null)try{if(failed.toString().equals(activeSnapshot))closeChild();if(!Files.exists(failed.getParent().resolve("profile.json")))removeSnapshot(failed);else prune(failed.getParent(),Path.of(manifest(failed.getParent().getFileName().toString()).get("snapshot").getAsString()));}catch(IOException cleanup){System.err.println("Could not prune failed preview snapshot: "+cleanup.getMessage());}
            }finally{jobSnapshots.remove(job);}
        });var result=new JsonObject();result.addProperty("job",job);return result;
    }
    private static void phase(JsonObject state,String phase){synchronized(state){if(state.has("cancelled"))throw new CancellationException("Profile preparation cancelled");state.addProperty("state",phase);}}
    private void prepare(JsonObject request,JsonObject state)throws Exception {
        phase(state,"selecting");String requested=request.has("profile")?request.get("profile").getAsString():"";
        boolean locked=requested.startsWith("supported-");
        if(locked&&!LOCKED.containsKey(requested.substring("supported-".length())))throw new IllegalArgumentException("Unknown supported profile");
        if(request.has("heap_mib")&&(!request.get("heap_mib").isJsonPrimitive()||!request.getAsJsonPrimitive("heap_mib").isNumber()))throw new IllegalArgumentException("Heap must be a numeric MiB limit");
        JsonObject old=null;Path source=null;
        if(!locked&&!requested.isEmpty()){
            old=manifest(requested);source=Path.of(old.get("source").getAsString());
        }else if(!locked&&request.has("path"))source=Path.of(request.get("path").getAsString());
        else if(!locked){final Path[] selected={null};SwingUtilities.invokeAndWait(()->{var picker=new JFileChooser();activePicker=picker;picker.setDialogTitle("Import Minecraft modpack");picker.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION)selected[0]=picker.getSelectedFile().toPath();activePicker=null;});source=selected[0];if(source==null)throw new CancellationException("Import cancelled");}
        int heap=request.has("heap_mib")?request.get("heap_mib").getAsInt():old!=null?old.get("heap_mib").getAsInt():2048;
        if(heap<512||heap>16384||request.has("heap_mib")&&request.get("heap_mib").getAsDouble()!=heap)throw new IllegalArgumentException("Heap must be an integer from 512 to 16384 MiB");
        phase(state,"copying");String id=locked?requested:old!=null?requested:"pack-"+UUID.randomUUID();
        Path base=storage.resolve(id);Files.createDirectories(base);Path snapshot=base.resolve("snapshot-"+UUID.randomUUID());Files.createDirectories(snapshot);jobSnapshots.put(state.get("job").getAsString(),snapshot);
        var profile=new JsonObject();profile.addProperty("id",id);profile.addProperty("runtime_revision",3);profile.addProperty("heap_mib",heap);profile.addProperty("status","unverified");profile.addProperty("snapshot",snapshot.toString());
        var excluded=new JsonArray();var mods=new JsonArray();
        if(locked){
            String key=requested.substring("supported-".length());if(!LOCKED.containsKey(key))throw new IllegalArgumentException("Unknown supported profile");
            Files.createDirectories(snapshot.resolve("mods"));var lock=JsonParser.parseString(Files.readString(root.resolve("tools/compatibility-lock.json"))).getAsJsonArray();
            for(var entry:lock){var artifact=entry.getAsJsonObject();if(!LOCKED.get(key).contains(artifact.get("project").getAsString()))continue;
                Path file=root.resolve("forge/build/compatibility-libs").resolve(artifact.get("filename").getAsString());
                if(!Files.isRegularFile(file))throw new IllegalArgumentException("Prepare locked dependencies first: tools/prepare_compatibility.py; missing "+file.getFileName());
                if(!hash(file,"SHA-512").equals(artifact.get("sha512").getAsString()))throw new IllegalArgumentException("Dependency checksum mismatch: "+file.getFileName());
                Files.copy(file,snapshot.resolve("mods").resolve(file.getFileName()));
            }profile.addProperty("name",key.equals("combined")?"All supported mods":key.replace('_',' '));profile.addProperty("forge","47.4.20");
        }else{
            source=source.toRealPath();if(!Files.isDirectory(source.resolve("mods")))throw new IllegalArgumentException("Select a Minecraft instance folder containing mods");
            profile.addProperty("source",source.toString());profile.addProperty("name",source.getFileName().toString());profile.addProperty("forge",detectVersion(source));
            long[] limits={0,0};for(String folder:ROOTS){Path dir=source.resolve(folder);if(Files.isSymbolicLink(dir))throw new IOException("Linked import directories are not supported: "+folder);if(Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))copyTree(dir,snapshot.resolve(folder),limits,state);}
        }
        try(var jars=Files.list(snapshot.resolve("mods"))){for(Path file:jars.filter(p->p.getFileName().toString().endsWith(".jar")).toList()){
            var metadata=modMetadata(file);String modId=metadata.has("id")?metadata.get("id").getAsString():"";
            if(Set.of("worldgen_editor","wge_preview_runtime","wge_compatibility_verification","wge_release_verification").contains(modId)||metadata.has("client_only")||CLIENT.contains(modId)){
                metadata.addProperty("reason",modId.startsWith("wge_")||modId.equals("worldgen_editor")?"Replaced by current WGE runtime":"Client-only mod");excluded.add(metadata);Files.delete(file);
            }else mods.add(metadata);
        }}profile.add("mods",mods);profile.add("excluded",excluded);profile.addProperty("minecraft","1.20.1");profile.addProperty("wge_version","0.4.0-b1");
        // Hash effective inputs after exclusions, before build artifacts are introduced.
        var digest=MessageDigest.getInstance("SHA-256");digest.update("forge-preview-launcher-1".getBytes(StandardCharsets.UTF_8));try(var paths=Files.walk(snapshot)){for(var file:paths.filter(Files::isRegularFile).sorted().toList()){
            digest.update(snapshot.relativize(file).toString().replace('\\','/').getBytes(StandardCharsets.UTF_8));digest.update(HexFormat.of().parseHex(hash(file,"SHA-256")));
        }}digest.update(profile.get("forge").getAsString().getBytes(StandardCharsets.UTF_8));
        profile.addProperty("wge_sha256",artifactHash("worldgen-editor-forge-0.4.0-b1.jar"));profile.addProperty("preview_runtime_sha256",artifactHash("worldgen-editor-forge-0.4.0-b1-preview-runtime.jar"));
        digest.update(HexFormat.of().parseHex(profile.get("wge_sha256").getAsString()));digest.update(HexFormat.of().parseHex(profile.get("preview_runtime_sha256").getAsString()));
        profile.addProperty("fingerprint",HexFormat.of().formatHex(digest.digest()));
        phase(state,"preparing runtime");
        ForgeRuntimePreparation.prepare(root,snapshot,profile.get("forge").getAsString(),process->{synchronized(this){preparation=process;}},()->phase(state,"preparing runtime"));
        synchronized(this){preparation=null;}phase(state,"starting");
        Files.writeString(snapshot.resolve("profile.json"),JSON.toJson(profile));phase(state,"starting");
        JsonObject catalog=start(profile,state);phase(state,"validating");
        var loadedIds=new HashSet<String>();for(var item:catalog.getAsJsonArray("mods"))loadedIds.add(item.getAsJsonObject().get("id").getAsString());
        for(var item:mods){var mod=item.getAsJsonObject();if(mod.has("id")&&!loadedIds.contains(mod.get("id").getAsString()))throw new IOException("Forge did not load imported mod "+mod.get("id").getAsString()+" ("+mod.get("file").getAsString()+")");}
        profile.addProperty("runtime_fingerprint",catalog.get("resources").getAsString());profile.addProperty("status",catalog.get("accuracy").getAsString());profile.add("loaded_mods",catalog.get("mods"));
        // Commit only after the child exposes a valid catalog. A failed import cannot replace a saved profile.
        synchronized(state){
            if(state.has("cancelled"))throw new CancellationException("Profile preparation cancelled");
            Path temp=base.resolve("profile.pending.json");Files.writeString(temp,JSON.toJson(profile));Files.move(temp,base.resolve("profile.json"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            state.add("profile",publicProfile(profile));state.add("catalog",catalog);state.addProperty("state","ready");
        }
        try{prune(base,snapshot);}catch(IOException cleanup){System.err.println("Could not prune preview cache: "+cleanup.getMessage());}
    }
    private void removeSnapshot(Path snapshot)throws IOException {
        Path absolute=snapshot.toAbsolutePath().normalize(),owner=storage.toRealPath();
        if(!absolute.startsWith(owner)||!absolute.getFileName().toString().matches("snapshot-[0-9a-f-]+")||Files.isSymbolicLink(absolute))throw new IOException("Invalid preview cache deletion target");
        Path resolved=absolute.toRealPath();if(!resolved.startsWith(owner))throw new IOException("Preview cache escaped its storage directory");
        Files.walkFileTree(absolute,new SimpleFileVisitor<>(){
            public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attrs)throws IOException {if(!dir.toRealPath().startsWith(resolved))throw new IOException("Linked cache directory escaped snapshot");return FileVisitResult.CONTINUE;}
            public FileVisitResult visitFile(Path file,BasicFileAttributes attrs)throws IOException {Files.delete(file);return FileVisitResult.CONTINUE;}
            public FileVisitResult postVisitDirectory(Path dir,IOException error)throws IOException {if(error!=null)throw error;Files.delete(dir);return FileVisitResult.CONTINUE;}
        });
    }
    private void prune(Path profile,Path current)throws IOException {
        try(var paths=Files.list(profile)){var snapshots=paths.filter(p->Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)&&p.getFileName().toString().startsWith("snapshot-")).sorted((a,b)->{try{return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));}catch(IOException error){return 0;}}).toList();
            int retained=0;for(var snapshot:snapshots){if(snapshot.equals(current)||retained++<2)continue;try{removeSnapshot(snapshot);}catch(IOException unavailable){System.err.println("Could not prune preview snapshot: "+unavailable.getMessage());}}
        }
    }
    private static JsonObject publicProfile(JsonObject profile){var copy=profile.deepCopy();copy.remove("source");copy.remove("snapshot");return copy;}
    static void copyTree(Path source,Path target,long[] limits,JsonObject state)throws IOException {
        Files.walkFileTree(source,new SimpleFileVisitor<>(){
            public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes a)throws IOException{if(Files.isSymbolicLink(dir))throw new IOException("Linked import directories are not supported");Files.createDirectories(target.resolve(source.relativize(dir)));return FileVisitResult.CONTINUE;}
            public FileVisitResult visitFile(Path file,BasicFileAttributes a)throws IOException{
                if(state.has("cancelled"))throw new CancellationException();if(!a.isRegularFile()||Files.isSymbolicLink(file))throw new IOException("Linked import files are not supported");
                if(++limits[0]>100000||(limits[1]+=a.size())>20L*1024*1024*1024)throw new IOException("Import exceeds 100,000 files or 20 GiB");
                Files.copy(file,target.resolve(source.relativize(file)));return FileVisitResult.CONTINUE;
            }
        });
    }
    static JsonObject modMetadata(Path file)throws IOException {
        var result=new JsonObject();result.addProperty("file",file.getFileName().toString());result.addProperty("sha256",hash(file,"SHA-256"));
        try(var jar=new ZipFile(file.toFile())){
            var entry=jar.getEntry("META-INF/mods.toml");
            if(entry==null){
                if(jar.getEntry("META-INF/neoforge.mods.toml")!=null)throw new IOException("NeoForge mod cannot load in Forge: "+file.getFileName());
                if(jar.getEntry("fabric.mod.json")!=null)throw new IOException("Fabric mod cannot load in Forge: "+file.getFileName());
                var manifest=jar.getEntry("META-INF/MANIFEST.MF");String type=null;
                if(manifest!=null)try(var input=jar.getInputStream(manifest)){type=new java.util.jar.Manifest(input).getMainAttributes().getValue("FMLModType");}
                if(!Set.of("LIBRARY","GAMELIBRARY","LANGPROVIDER").contains(type==null?"":type))throw new IOException("No Forge mod metadata in "+file.getFileName()+"; datapacks belong in the datapacks directory");
                return result;
            }
            String toml=new String(jar.getInputStream(entry).readNBytes(1024*1024),StandardCharsets.UTF_8);
            var table=Pattern.compile("(?ms)^\\s*\\[\\[mods]]\\s*$(.*?)(?=^\\s*\\[|\\z)").matcher(toml);if(table.find())toml=table.group(1);
            var id=Pattern.compile("(?m)^\\s*modId\\s*=\\s*\"([^\"]+)\"").matcher(toml);if(id.find())result.addProperty("id",id.group(1));
            var version=Pattern.compile("(?m)^\\s*version\\s*=\\s*\"([^\"]+)\"").matcher(toml);if(version.find())result.addProperty("version",version.group(1));
            if(result.has("version")&&result.get("version").getAsString().equals("${file.jarVersion}")){
                var manifest=jar.getEntry("META-INF/MANIFEST.MF");if(manifest!=null)try(var input=jar.getInputStream(manifest)){String resolved=new java.util.jar.Manifest(input).getMainAttributes().getValue("Implementation-Version");if(resolved!=null)result.addProperty("version",resolved);}
            }
            if(Pattern.compile("(?m)^\\s*clientSideOnly\\s*=\\s*true\\s*(?:#.*)?$").matcher(toml).find())result.addProperty("client_only",true);
        }return result;
    }
    static String detectVersion(Path source)throws IOException {
        String detected=null;
        for(String file:List.of("modrinth.index.json","manifest.json","mmc-pack.json","profile.json")){
            Path path=source.resolve(file);if(!Files.isRegularFile(path))continue;
            JsonObject data;
            try{data=JsonParser.parseString(Files.readString(path)).getAsJsonObject();}catch(RuntimeException error){throw new IOException("Invalid instance metadata: "+file,error);}
            String candidate=null,minecraft=null;
            if(file.equals("modrinth.index.json")&&data.has("dependencies")){
                var deps=data.getAsJsonObject("dependencies");minecraft=text(deps,"minecraft");candidate=text(deps,"forge");
                if(candidate==null&&(deps.has("fabric-loader")||deps.has("neoforge")))throw new IOException("Forge instance required: "+file);
            }else if(file.equals("manifest.json")&&data.has("minecraft")){
                var game=data.getAsJsonObject("minecraft");minecraft=text(game,"version");
                if(game.has("modLoaders"))for(var item:game.getAsJsonArray("modLoaders")){
                    String id=text(item.getAsJsonObject(),"id");if(id!=null&&id.startsWith("forge-"))candidate=id.substring(6);
                }
                if(candidate==null&&game.has("modLoaders")&&!game.getAsJsonArray("modLoaders").isEmpty())throw new IOException("Forge instance required: "+file);
            }else if(file.equals("mmc-pack.json")&&data.has("components")){
                for(var item:data.getAsJsonArray("components")){var component=item.getAsJsonObject();String uid=text(component,"uid");
                    if("net.minecraft".equals(uid))minecraft=text(component,"version");
                    if("net.minecraftforge".equals(uid))candidate=text(component,"version");
                    if("net.fabricmc.fabric-loader".equals(uid)||"net.neoforged".equals(uid)||"net.neoforged.neoforge".equals(uid))throw new IOException("Forge instance required: "+file);
                }
            }else if(file.equals("profile.json")){
                var metadata=data.has("metadata")&&data.get("metadata").isJsonObject()?data.getAsJsonObject("metadata"):data;
                minecraft=text(metadata,"game_version");String loader=text(metadata,"loader");
                if(loader!=null&&!loader.equalsIgnoreCase("forge"))throw new IOException("Forge instance required: "+file);
                if(loader!=null)candidate=text(metadata,"loader_version");
            }
            if(minecraft!=null&&!minecraft.equals("1.20.1"))throw new IOException("Minecraft 1.20.1 is required; "+file+" specifies "+minecraft);
            if(candidate!=null){
                if(!candidate.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-.][A-Za-z0-9]+)*"))throw new IOException("Invalid Forge version in "+file+": "+candidate);
                if(detected!=null&&!detected.equals(candidate))throw new IOException("Conflicting Forge versions in instance metadata: "+detected+" and "+candidate);
                detected=candidate;
            }
        }
        if(detected==null){Path log=source.resolve("logs/latest.log");if(Files.isRegularFile(log)){var match=Pattern.compile("Forge mod loading, version ([0-9.]+), for MC ([0-9.]+)").matcher(Files.readString(log));if(match.find()){if(!match.group(2).equals("1.20.1"))throw new IOException("Minecraft 1.20.1 is required");detected=match.group(1);}}}
        if(detected==null)throw new IOException("Could not determine the Forge version; select an instance folder with launcher metadata or a Forge latest.log");
        String[] parts=detected.split("\\.");if(Integer.parseInt(parts[0])!=47||Integer.parseInt(parts[1])<4||Integer.parseInt(parts[1])==4&&Integer.parseInt(parts[2])<20)throw new IOException("WGE requires Forge 47.4.20 or newer on Minecraft 1.20.1; detected "+detected);
        return detected;
    }
    private static String text(JsonObject object,String key)throws IOException {
        if(!object.has(key)||object.get(key).isJsonNull())return null;
        var value=object.get(key);if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString())throw new IOException("Instance metadata field must be a string: "+key);
        return value.getAsString();
    }
    private JsonObject manifest(String id)throws IOException {
        if(!id.matches("(?:pack-[0-9a-f-]+|supported-[a-z_]+)"))throw new IllegalArgumentException("Invalid profile ID");
        Path path=storage.resolve(id).resolve("profile.json");if(!Files.isRegularFile(path))throw new IllegalArgumentException("Profile is not prepared");return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }
    private JsonObject start(JsonObject profile)throws Exception {return start(profile,null);}
    private synchronized JsonObject start(JsonObject profile,JsonObject operation)throws Exception {
        if(!current(profile))throw new IllegalArgumentException("Profile runtime changed; reload this profile");
        String id=profile.get("id").getAsString();if(child!=null&&child.isAlive()&&id.equals(activeId)&&profile.get("snapshot").getAsString().equals(activeSnapshot))return activeCatalog.deepCopy();
        if(operation==null&&jobs.values().stream().anyMatch(ProfileManager::inProgress))throw new IllegalArgumentException("Profile preparation is in progress; apply after it finishes");
        closeChild();Path snapshot=Path.of(profile.get("snapshot").getAsString());var launch=JsonParser.parseString(Files.readString(snapshot.resolve("runtime/launch.json"))).getAsJsonObject();
        try(var socket=new java.net.ServerSocket(0,0,InetAddress.getLoopbackAddress())){childPort=socket.getLocalPort();}
        var command=new ArrayList<String>();for(var arg:launch.getAsJsonArray("command"))command.add(arg.getAsString());
        int mainIndex=command.indexOf(launch.get("main_class").getAsString());if(mainIndex<0)throw new IOException("Unsupported prepared launch command");
        command.addAll(mainIndex,List.of("-Xmx"+profile.get("heap_mib").getAsInt()+"m","-Dwge.preview.port="+childPort,"-Dwge.preview.site="+site,"-Dwge.preview.modRoot="+root,"-Dwge.preview.fingerprint="+profile.get("fingerprint").getAsString()));
        Path run=snapshot.resolve("run");Files.createDirectories(run);for(String dir:ROOTS){if(dir.equals("mods"))continue;Path input=snapshot.resolve(dir);if(Files.isDirectory(input))copyIfMissing(input,run.resolve(dir));}
        Path packs=snapshot.resolve("datapacks");if(Files.isDirectory(packs))copyIfMissing(packs,run.resolve("world/datapacks"));
        Path argumentFile=snapshot.resolve("runtime/start.args");
        Files.writeString(argumentFile,command.subList(1,command.size()).stream().map(ProfileManager::quoteArgument).collect(java.util.stream.Collectors.joining("\n")));
        var builder=new ProcessBuilder(command.get(0),"@"+argumentFile).directory(run.toFile()).redirectErrorStream(true).redirectOutput(snapshot.resolve("runtime.log").toFile());
        launch.getAsJsonObject("environment").entrySet().forEach(e->builder.environment().put(e.getKey(),e.getValue().getAsString()));
        child=builder.start();activeId=id;activeSnapshot=snapshot.toString();long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(180);
        while(System.nanoTime()<deadline){
            if(operation!=null&&operation.has("cancelled")){closeChild();throw new CancellationException("Profile preparation cancelled");}
            String recent=logWindow(snapshot.resolve("runtime.log"));
            if(recent.contains("Exception in thread \"main\"")||recent.contains("Mod loading has failed")||recent.contains("Modpack preview initialization failed")){closeChild();throw new IOException("Mod profile failed: "+recent.lines().filter(line->line.contains("Caused by:")||line.contains("requires")||line.contains("NoClassDefFoundError")||line.contains("ModID:")||line.contains("Exception")||line.contains("ERROR")).limit(16).collect(java.util.stream.Collectors.joining("\n")));}
            if(!child.isAlive())throw new IOException("Mod profile failed: "+tail(snapshot.resolve("runtime.log")));try{activeCatalog=remote("catalog",null);return activeCatalog.deepCopy();}catch(Exception waiting){Thread.sleep(200);}}
        closeChild();throw new IOException("Mod profile startup timed out: "+tail(snapshot.resolve("runtime.log")));
    }
    private static void copyIfMissing(Path source,Path target)throws IOException {if(!Files.exists(target))copyTree(source,target,new long[]{0,0},new JsonObject());}
    public JsonObject catalog(String id)throws Exception {if(id.equals("vanilla"))return PreviewServer.vanillaCatalog();start(manifest(id));return remote("catalog",null);}
    public boolean owns(JsonObject request){return !"vanilla".equals(PreviewServer.profile(request))||request.has("session")&&remoteSessions.containsKey(request.get("session").getAsString());}
    public JsonObject forward(String endpoint,JsonObject request)throws Exception {
        String id=PreviewServer.profile(request);if(id.equals("vanilla")&&request.has("session"))id=remoteSessions.get(request.get("session").getAsString());
        if(id==null)throw new IllegalArgumentException("Session expired; apply the configuration again");
        start(manifest(id));var result=remote(endpoint,request);
        if(endpoint.equals("session")){remoteSessions.put(result.get("session").getAsString(),id);synchronized(remoteSessions){while(remoteSessions.size()>128)remoteSessions.remove(remoteSessions.keySet().iterator().next());}}return result;
    }
    private JsonObject remote(String endpoint,JsonObject body)throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+childPort+"/api/"+endpoint)).timeout(Duration.ofSeconds(body==null?2:120));
        if(body!=null)builder.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());var value=JsonParser.parseString(response.body()).getAsJsonObject();
        if(response.statusCode()!=200){if(value.has("cancelled"))throw new CancellationException();throw new IllegalArgumentException(value.has("error")?value.get("error").getAsString():"Mod runtime request failed");}return value;
    }
    static String hash(Path file,String algorithm)throws IOException {try{var digest=MessageDigest.getInstance(algorithm);try(var stream=Files.newInputStream(file)){byte[] buffer=new byte[65536];for(int n;(n=stream.read(buffer))>=0;)digest.update(buffer,0,n);}return HexFormat.of().formatHex(digest.digest());}catch(java.security.NoSuchAlgorithmException error){throw new IllegalStateException(error);}}
    private static String quoteArgument(String value){return "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
    private static String logWindow(Path path)throws IOException {
        if(!Files.isRegularFile(path))return "";
        try(var file=new java.io.RandomAccessFile(path.toFile(),"r")){long length=file.length(),start=Math.max(0,length-65536);file.seek(start);byte[] bytes=new byte[(int)(length-start)];file.readFully(bytes);return new String(bytes,StandardCharsets.UTF_8);}
    }
    private static String tail(Path path)throws IOException {var lines=logWindow(path).lines().toList();var errors=lines.stream().filter(line->line.contains("requires")||line.contains("mandatory")||line.contains("Missing")||line.contains("not installed")||line.contains("ModID")||line.contains("Caused by:")||line.contains("Exception")||line.contains("ERROR")).toList();if(!errors.isEmpty())return String.join("\n",errors.subList(Math.max(0,errors.size()-20),errors.size()));return String.join("\n",lines.subList(Math.max(0,lines.size()-14),lines.size()));}
    private synchronized void closeChild(){if(child!=null){child.descendants().forEach(ProcessHandle::destroy);child.destroy();try{if(!child.waitFor(5,TimeUnit.SECONDS))child.destroyForcibly();}catch(InterruptedException e){Thread.currentThread().interrupt();}child=null;activeId=null;}}
    public synchronized void close(){imports.shutdownNow();if(preparation!=null)preparation.destroy();closeChild();}
}
