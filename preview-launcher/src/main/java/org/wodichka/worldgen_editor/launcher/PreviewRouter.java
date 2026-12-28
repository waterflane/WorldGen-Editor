package org.wodichka.worldgen_editor.launcher;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

/** Minecraft-free loopback gateway. Each game version owns an isolated JVM and classpath. */
public final class PreviewRouter implements AutoCloseable {
    private static final Gson JSON=new Gson();
    private static final String DEFAULT="neoforge-1.21.1";
    private record Target(String id,String minecraft,String loader,boolean portable,Path engineJar,Path java,Path args,Path root,Path metadata) {}
    private record Session(String target,long epoch,String backend) {}
    private record Reply(int status,JsonObject body,long epoch) { Reply(int status,JsonObject body){this(status,body,-1);} }
    private final Map<String,Target> targets=new LinkedHashMap<>();
    private final Map<String,Session> sessions=Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String,JsonObject> catalogs=new ConcurrentHashMap<>();
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Path site;
    private final Path cacheRoot;
    private final BiConsumer<String,Integer> statusListener;
    private volatile String active,desired;
    private volatile long epoch;
    private volatile int port;
    private HttpServer httpServer;
    private Process process;

    public PreviewRouter(Path site,Path manifest)throws IOException {
        this(site,manifest,null,null);
    }
    public PreviewRouter(Path site,Path manifest,Path cacheRoot,BiConsumer<String,Integer> statusListener)throws IOException {
        this.site=site.toAbsolutePath().normalize();
        this.cacheRoot=cacheRoot==null?null:cacheRoot.toAbsolutePath().normalize();
        this.statusListener=statusListener;
        Path baseDir=manifest.toAbsolutePath().normalize().getParent();
        var input=JsonParser.parseString(Files.readString(manifest)).getAsJsonArray();
        for(var value:input){var t=value.getAsJsonObject();String id=t.get("id").getAsString();
            if(!Set.of(DEFAULT,"forge-1.20.1").contains(id)||targets.containsKey(id))throw new IOException("Invalid runtime target: "+id);
            boolean portable=t.has("portable")&&t.get("portable").getAsBoolean();
            if(portable){
                Path engineJar=resolve(baseDir,t.get("engine_jar").getAsString());
                Path metadata=resolve(baseDir,t.get("metadata").getAsString());
                targets.put(id,new Target(id,t.get("minecraft").getAsString(),t.get("loader").getAsString(),true,engineJar,null,null,baseDir,metadata));
            }else{
                targets.put(id,new Target(id,t.get("minecraft").getAsString(),t.get("loader").getAsString(),false,null,Path.of(t.get("java").getAsString()),Path.of(t.get("args").getAsString()),Path.of(t.get("root").getAsString()),Path.of(t.get("metadata").getAsString())));
            }
        }
    }
    private static Path resolve(Path baseDir,String rel){
        Path p=Path.of(rel);
        return p.isAbsolute()?p:baseDir.resolve(p).normalize();
    }
    private void notifyStatus(String text,int progress){
        if(statusListener!=null)statusListener.accept(text,progress);
    }
    private Target target(String id){var value=targets.get(id);if(value==null)throw new IllegalArgumentException("Unknown Minecraft version: "+id);return value;}
    private static boolean ready(Target t){
        if(t.portable)return Files.isRegularFile(t.engineJar)&&Files.isRegularFile(t.metadata);
        return Files.isRegularFile(t.java)&&Files.isRegularFile(t.args)&&Files.isRegularFile(t.metadata);
    }
    private static JsonObject metadata(Target t)throws IOException {
        if(!ready(t))throw new IllegalArgumentException("Minecraft "+t.minecraft+" runtime is not prepared; run start-preview.ps1 -Prepare");
        var value=JsonParser.parseString(Files.readString(t.metadata)).getAsJsonObject();
        if(value.getAsJsonObject("info").get("protocol").getAsInt()!=3||!value.getAsJsonObject("info").get("loader").getAsString().equals(t.loader)||!value.getAsJsonObject("info").get("minecraft").getAsString().equals(t.minecraft))throw new IllegalArgumentException("Prepared runtime version mismatch: "+t.minecraft);
        return value;
    }
    private JsonObject info(){var result=new JsonObject();result.addProperty("protocol",4);result.addProperty("active_target",active);var list=new JsonArray();
        for(var t:targets.values()){var item=new JsonObject();item.addProperty("id",t.id);item.addProperty("minecraft",t.minecraft);item.addProperty("loader",t.loader);item.addProperty("ready",ready(t));
            if(ready(t))try{var engine=metadata(t).getAsJsonObject("info");item.add("capabilities",engine.get("capabilities"));item.add("supported_generation_versions",engine.get("supported_generation_versions"));}catch(Exception error){item.addProperty("ready",false);item.addProperty("error",error.getMessage());}list.add(item);}
        result.add("targets",list);return result;
    }
    private synchronized void activate(Target t)throws Exception {
        if(process!=null&&process.isAlive()&&t.id.equals(active))return;
        metadata(t);stop();if(!t.id.equals(desired))throw new CancellationException();
        try(var socket=new ServerSocket(0,0,InetAddress.getLoopbackAddress())){port=socket.getLocalPort();}
        Path work;
        ProcessBuilder pb;
        if(t.portable){
            if(cacheRoot==null)throw new IllegalStateException("Portable cache directory is not configured");
            notifyStatus("Preparing Minecraft "+t.minecraft+" preview engine…",-1);
            List<Path> cp=MojangRuntimePreparer.ensurePrepared(t.id,t.minecraft,t.engineJar,cacheRoot,statusListener);
            if(!t.id.equals(desired))throw new CancellationException();
            Path javaBin=Path.of(System.getProperty("java.home"),"bin","java.exe");
            if(!Files.isRegularFile(javaBin))javaBin=Path.of(System.getProperty("java.home"),"bin","javaw.exe");
            if(!Files.isRegularFile(javaBin))javaBin=Path.of(System.getProperty("java.home"),"bin","java");
            work=cacheRoot.resolve("work-"+t.id);Files.createDirectories(work);
            Path argsFile=work.resolve("runtime.args");
            String joined=String.join(File.pathSeparator,cp.stream().map(p->p.toAbsolutePath().toString().replace('\\','/')).toList());
            Files.writeString(argsFile,"-Xmx768m\n-cp\n\""+joined+"\"\norg.wodichka.worldgen_editor.preview.PreviewServer\n",StandardCharsets.UTF_8);
            pb=new ProcessBuilder(javaBin.toString(),"-Dwge.preview.portable=true","-Dwge.preview.port="+port,"@"+argsFile,site.toString());
        }else{
            work=t.root.resolve("build/preview-router-engine");Files.createDirectories(work);
            pb=new ProcessBuilder(t.java.toString(),"-Dwge.preview.port="+port,"-Dwge.preview.modRoot="+t.root,"@"+t.args,site.toString());
        }
        process=pb.directory(work.toFile()).redirectErrorStream(true).redirectOutput(work.resolve("engine.log").toFile()).start();
        notifyStatus("Starting Minecraft "+t.minecraft+" preview engine…",-1);
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(180);
        try{
            while(System.nanoTime()<deadline){
                if(!t.id.equals(desired))throw new CancellationException();
                if(!process.isAlive())throw new IOException("Minecraft "+t.minecraft+" runtime stopped; see "+work.resolve("engine.log"));
                try{var reply=remote(port,"info",null);if(reply.status==200){
                    if(reply.body.get("protocol").getAsInt()!=3||!reply.body.get("minecraft").getAsString().equals(t.minecraft))throw new IllegalArgumentException("Minecraft runtime protocol/version mismatch");
                    active=t.id;
                    notifyStatus("Active · Minecraft "+t.minecraft+" ("+(t.loader.equals("neoforge")?"NeoForge":"Forge")+")",100);
                    return;
                }}catch(ConnectException|HttpTimeoutException waiting){}
                Thread.sleep(40);
            }
            throw new IOException("Minecraft "+t.minecraft+" runtime startup timed out");
        }catch(Exception error){notifyStatus("Error: "+error.getMessage(),0);stop();throw error;}
    }
    private synchronized void stop(){
        active=null;epoch++;
        if(process!=null){process.descendants().forEach(ProcessHandle::destroy);process.destroy();try{if(!process.waitFor(2,TimeUnit.SECONDS))process.destroyForcibly();}catch(InterruptedException error){Thread.currentThread().interrupt();}process=null;}
    }
    private Reply remote(int endpoint,String path,JsonObject body)throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+endpoint+"/api/"+path)).timeout(Duration.ofSeconds(body==null&&!path.startsWith("catalog")?5:180));
        if(body!=null)request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(),JsonParser.parseString(response.body()).getAsJsonObject());
    }
    private Reply forward(Target t,String path,JsonObject body,boolean start)throws Exception {
        if(start){desired=t.id;activate(t);}
        if(!t.id.equals(active))throw new CancellationException();
        long generation=epoch;var response=remote(port,path,body);
        if(generation!=epoch||!t.id.equals(active))throw new CancellationException();return new Reply(response.status,response.body,generation);
    }
    private static boolean supportsProfiles(Target t)throws IOException {return ready(t)&&metadata(t).getAsJsonObject("info").getAsJsonArray("capabilities").contains(new JsonPrimitive("profiles_v1"));}
    private static int profileRevision(Target t)throws IOException {var info=metadata(t).getAsJsonObject("info");return info.has("profile_runtime_revision")?info.get("profile_runtime_revision").getAsInt():1;}
    private JsonObject profiles(Target t)throws IOException {
        var list=new JsonArray();var vanilla=new JsonObject();vanilla.addProperty("id","vanilla");vanilla.addProperty("name","Minecraft + WGE");vanilla.addProperty("status","verified");vanilla.addProperty("heap_mib",512);list.add(vanilla);
        if(supportsProfiles(t)){
            var found=new HashSet<String>();Path folder=t.root.resolve("build/preview-profiles");
            if(Files.isDirectory(folder))try(var dirs=Files.list(folder)){for(var dir:dirs.filter(Files::isDirectory).sorted().toList()){
                Path file=dir.resolve("profile.json");if(!Files.isRegularFile(file))continue;
                var item=JsonParser.parseString(Files.readString(file)).getAsJsonObject();item.remove("source");item.remove("snapshot");if(!item.has("runtime_revision")||item.get("runtime_revision").getAsInt()!=profileRevision(t))item.addProperty("status","outdated");found.add(item.get("id").getAsString());list.add(item);
            }}
            for(String id:List.of("terrablender","bop","terralith","tectonic","terratonic","bop_terralith","bop_tectonic","combined"))if(!found.contains("supported-"+id)){
                var item=new JsonObject();item.addProperty("id","supported-"+id);item.addProperty("name",id);item.addProperty("status","not prepared");item.addProperty("heap_mib",2048);list.add(item);
            }
        }var result=new JsonObject();result.add("profiles",list);return result;
    }
    private static String string(JsonObject body,String field,String fallback){return body.has(field)?body.get(field).getAsString():fallback;}
    private Reply api(String path,Map<String,String> query,JsonObject body)throws Exception {
        if(path.equals("info"))return new Reply(200,info());
        String id=body==null?query.getOrDefault("target",DEFAULT):string(body,"target",DEFAULT);var t=target(id);
        if(path.equals("profiles/list"))return new Reply(200,profiles(t));
        if(path.equals("catalog")){
            String profile=query.getOrDefault("profile","vanilla");
            if(profile.equals("vanilla")) {
                // Draft settings use prepared metadata; Apply must identify the running engine.
                if(Boolean.parseBoolean(query.getOrDefault("live","false")))
                    return forward(t,"catalog?profile=vanilla",null,true);
                return new Reply(200,metadata(t).getAsJsonObject("catalog"));
            }
            if(!supportsProfiles(t))throw new IllegalArgumentException("Modpack preview is not supported for Minecraft "+t.minecraft);
            String key=t.id+":"+profile;var cached=catalogs.get(key);
            Path manifest=t.root.resolve("build/preview-profiles").resolve(profile).resolve("profile.json");
            if(!profile.matches("(?:pack-[0-9a-f-]+|supported-[a-z_]+)"))throw new IllegalArgumentException("Invalid profile ID");
            if(!Boolean.parseBoolean(query.getOrDefault("live","false"))&&cached!=null&&Files.isRegularFile(manifest)){var saved=JsonParser.parseString(Files.readString(manifest)).getAsJsonObject();if(cached.get("resources").equals(saved.get("runtime_fingerprint")))return new Reply(200,cached);}
            var response=forward(t,"catalog?profile="+URLEncoder.encode(profile,StandardCharsets.UTF_8),null,true);if(response.status==200)catalogs.put(key,response.body);return response;
        }
        if(path.startsWith("profiles/")){
            if(!supportsProfiles(t))throw new IllegalArgumentException("Modpack preview is not supported for Minecraft "+t.minecraft);
            String suffix=query.containsKey("id")?"?id="+URLEncoder.encode(query.get("id"),StandardCharsets.UTF_8):"";
            var reply=forward(t,path+suffix,body,!Set.of("profiles/status","profiles/cancel").contains(path));
            if(path.equals("profiles/status")&&reply.body.has("catalog")&&reply.body.has("profile"))catalogs.put(t.id+":"+reply.body.getAsJsonObject("profile").get("id").getAsString(),reply.body.getAsJsonObject("catalog"));
            return reply;
        }
        if(body==null)throw new IllegalArgumentException("POST required");
        if(!supportsProfiles(t)&&!string(body,"profile","vanilla").equals("vanilla"))throw new IllegalArgumentException("Modpack preview is not supported for Minecraft "+t.minecraft);
        if(path.equals("session")){
            var reply=forward(t,path,body,true);if(reply.status!=200)return reply;
            String backend=reply.body.get("session").getAsString(),handle=t.id+":"+backend;
            synchronized(this){
                if(reply.epoch!=epoch||!t.id.equals(active))throw new CancellationException();
                sessions.put(handle,new Session(t.id,reply.epoch,backend));synchronized(sessions){while(sessions.size()>256)sessions.remove(sessions.keySet().iterator().next());}
            }
            reply.body.addProperty("session",handle);reply.body.addProperty("target",t.id);reply.body.addProperty("minecraft",t.minecraft);reply.body.addProperty("loader",t.loader);return reply;
        }
        if(!Set.of("tile","cancel").contains(path))throw new IllegalArgumentException("Unknown preview endpoint");
        var session=sessions.get(string(body,"session",""));
        if(session==null||!session.target.equals(t.id)||session.epoch!=epoch||!t.id.equals(active)){
            if(path.equals("cancel"))return new Reply(200,new JsonObject());throw new CancellationException();
        }
        var request=body.deepCopy();request.addProperty("session",session.backend);return forward(t,path,request,false);
    }
    public int startServer(int publicPort)throws IOException {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",publicPort),16);server.setExecutor(Executors.newFixedThreadPool(16));
        server.createContext("/api/",exchange->{
            Reply reply;
            try{
                String origin=exchange.getRequestHeaders().getFirst("Origin");if(origin!=null&&!origin.equals("http://"+exchange.getRequestHeaders().getFirst("Host")))throw new IllegalArgumentException("Same-origin requests required");
                var query=new HashMap<String,String>();String raw=exchange.getRequestURI().getRawQuery();if(raw!=null)for(String item:raw.split("&")){String[] pair=item.split("=",2);query.put(URLDecoder.decode(pair[0],StandardCharsets.UTF_8),pair.length==2?URLDecoder.decode(pair[1],StandardCharsets.UTF_8):"");}
                JsonObject body=null;if(exchange.getRequestMethod().equals("POST")){var bytes=exchange.getRequestBody().readNBytes(33554433);if(bytes.length>33554432)throw new IllegalArgumentException("Configuration exceeds 32 MiB");body=JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();}
                else if(!exchange.getRequestMethod().equals("GET"))throw new IllegalArgumentException("GET or POST required");
                reply=api(exchange.getRequestURI().getPath().substring(5),query,body);
            }catch(CancellationException error){var value=new JsonObject();value.addProperty("cancelled",true);reply=new Reply(409,value);}
            catch(Exception error){var value=new JsonObject();value.addProperty("error",error.getMessage()==null?error.toString():error.getMessage());reply=new Reply(400,value);}
            byte[] bytes=JSON.toJson(reply.body).getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");exchange.getResponseHeaders().set("Cache-Control","no-store");exchange.sendResponseHeaders(reply.status,bytes.length);try(var out=exchange.getResponseBody()){out.write(bytes);}finally{exchange.close();}
        });
        server.createContext("/",exchange->{try{
            Path file=site.resolve(exchange.getRequestURI().getPath().equals("/")?"index.html":exchange.getRequestURI().getPath().substring(1)).normalize();
            if(!file.startsWith(site)||!Files.isRegularFile(file)){exchange.sendResponseHeaders(404,-1);return;}
            String name=file.toString(),mime=name.endsWith(".js")?"text/javascript; charset=utf-8":name.endsWith(".css")?"text/css; charset=utf-8":name.endsWith(".json")?"application/json; charset=utf-8":name.endsWith(".png")?"image/png":name.endsWith(".ico")?"image/x-icon":"text/html; charset=utf-8";
            exchange.getResponseHeaders().set("Content-Type",mime);exchange.getResponseHeaders().set("Cache-Control","no-cache");var bytes=Files.readAllBytes(file);exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);
        }finally{exchange.close();}});
        this.httpServer=server;
        server.start();
        int bound=server.getAddress().getPort();
        System.out.println("WGE preview router ready: http://127.0.0.1:"+bound+"/");
        return bound;
    }
    public void start(int publicPort)throws IOException {
        Runtime.getRuntime().addShutdownHook(new Thread(this::close));
        startServer(publicPort);
    }
    @Override public void close(){
        HttpServer s=httpServer;
        httpServer=null;
        if(s!=null)s.stop(0);
        stop();
    }
    public static void main(String[] args)throws Exception {
        try{Class.forName("net.minecraft.SharedConstants",false,PreviewRouter.class.getClassLoader());throw new IllegalStateException("Minecraft classes must not be on the router classpath");}catch(ClassNotFoundException expected){}
        new PreviewRouter(Path.of(args[0]),Path.of(args[1])).start(Integer.getInteger("wge.preview.port",8765));
    }
}
