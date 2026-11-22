"""Boot and reopen the remapped WGE jar in an isolated production Forge server."""
from pathlib import Path
import argparse, json, os, queue, shutil, subprocess, threading, time
parser=argparse.ArgumentParser();parser.add_argument("--fixture");parser.add_argument("--preset",default="custom_map",choices=["custom_map","archipelago","default","small_island"]);parser.add_argument("--generation-version",type=int,default=5);parser.add_argument("--seed",default="2");parser.add_argument("--preview-url");args=parser.parse_args()
ROOT=Path(__file__).resolve().parents[1]
RUN=ROOT/'build/forge-release-smoke'
home=os.environ.get('WGE_JAVA17')
if not home: raise RuntimeError('Set WGE_JAVA17 to a Java 17 JDK directory')
JAVA=Path(home)/'bin/java.exe'
ARGS=RUN/'libraries/net/minecraftforge/forge/1.20.1-47.4.20/win_args.txt'
if not ARGS.is_file(): raise RuntimeError('Install the Forge 47.4.20 server into build/forge-release-smoke first')
(RUN/'mods').mkdir(exist_ok=True)
shutil.copyfile(ROOT/'forge/build/libs/worldgen-editor-forge-0.4.0-b1.jar',RUN/'mods/worldgen-editor-forge-0.4.0-b1.jar')
(RUN/'eula.txt').write_text('eula=true\n',encoding='utf-8')
world='world-'+str(time.time_ns())
(RUN/'server.properties').write_text('level-name='+world+'\nlevel-type=worldgen_editor:'+args.preset+'\nlevel-seed='+args.seed+'\nonline-mode=false\nserver-ip=127.0.0.1\nserver-port=0\nview-distance=2\nsimulation-distance=2\ngenerate-structures=false\nmax-tick-time=180000\n',encoding='utf-8')
preset=RUN/'config/worldgen_editor/presets'/ (args.preset+'.json');preset.parent.mkdir(parents=True,exist_ok=True)
config={'generation_version':args.generation_version,'name':'Release verification','enabled':True,'entries':[{'x':0,'z':0,'radius':512}]}
if args.fixture:
    document=json.loads((ROOT/args.fixture).read_text(encoding='utf-8'));config=document.get('config',document)
config['generation_version']=args.generation_version
pack=RUN/world/'datapacks/wge_verification';data=pack/'data/worldgen_editor/worldgen/world_preset';data.mkdir(parents=True,exist_ok=True)
(pack/'pack.mcmeta').write_text(json.dumps({'pack':{'pack_format':15,'description':'Isolated WGE verification'}}),encoding='utf-8')
preset_resource=json.loads((ROOT/'common/src/main/resources/data/worldgen_editor/worldgen/world_preset'/ (args.preset+'.json')).read_text(encoding='utf-8'));preset_resource['dimensions']['minecraft:overworld']['generator']['biome_source']['generation_version']=args.generation_version
(data/(args.preset+'.json')).write_text(json.dumps(preset_resource),encoding='utf-8')
if args.preview_url: shutil.copyfile(ROOT/'forge/build/libs/worldgen-editor-forge-0.4.0-b1-verification.jar',RUN/'mods/worldgen-editor-forge-0.4.0-b1-verification.jar')
preset.write_text(json.dumps(config),encoding='utf-8')

def boot(label):
    events=queue.Queue();started=time.monotonic()
    process=subprocess.Popen([str(JAVA),'-Xmx1G']+(['-Dwge.preview.url='+args.preview_url] if args.preview_url else [])+['@'+str(ARGS),'nogui'],cwd=RUN,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,encoding='utf-8',errors='replace',creationflags=subprocess.CREATE_NO_WINDOW)
    def read():
        for line in process.stdout: events.put(line)
        events.put(None)
    threading.Thread(target=read,daemon=True).start();ready=False
    try:
        with (RUN/(label+'.log')).open('w',encoding='utf-8') as log:
            deadline=time.monotonic()+300
            while time.monotonic()<deadline:
                try: line=events.get(timeout=1)
                except queue.Empty:
                    if process.poll() is not None: break
                    continue
                if line is None: break
                log.write(line);log.flush()
                if 'Done (' in line:
                    ready=True;process.stdin.write('save-all flush\nstop\n');process.stdin.flush()
            else: raise TimeoutError('Forge server did not finish within five minutes')
        code=process.wait(timeout=45)
        if not ready or code: raise RuntimeError('Release server failed; see '+str(RUN/(label+'.log')))
    finally:
        if process.poll() is None: process.kill();process.wait()
    print(label+' completed in '+str(round(time.monotonic()-started,2))+' s',flush=True)

boot('create')
snapshot=RUN/world/'worldgen_editor/worldgen_editor.json'
first=json.loads(snapshot.read_text(encoding='utf-8'))
assert (RUN/world/'level.dat').is_file()
preset.write_text('{invalid',encoding='utf-8')
boot('reopen')
assert json.loads(snapshot.read_text(encoding='utf-8'))==first,'Reopening replaced the pinned world configuration'
result={'fixture':args.fixture,'seed':args.seed,'generation_version':args.generation_version,'minecraft':'1.20.1','forge':'47.4.20','java':17,'release_jar':True,'world_created':True,'world_reopened':True,'pinned_config_preserved':True}
if args.preview_url:
    parity=json.loads((RUN/'release-parity-result.json').read_text(encoding='utf-8'));assert parity['mismatches']==0;result['parity']=parity
(ROOT/'build'/('forge-release-'+str(time.time_ns())+'.json')).write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8');print(json.dumps(result))
