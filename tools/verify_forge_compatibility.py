"""Check remapped Forge jars in independent, disposable server directories."""
from pathlib import Path
import argparse,json,os,queue,shutil,subprocess,threading,time
ROOT=Path(__file__).resolve().parents[1]
SETS={'vanilla':[],'terrablender':['terrablender'],'bop':['biomes-o-plenty','terrablender','glitchcore'],'terralith':['terralith'],'tectonic':['tectonic','lithostitched'],'terratonic':['terralith','tectonic','lithostitched'],'bop_terralith':['biomes-o-plenty','terrablender','glitchcore','terralith'],'bop_tectonic':['biomes-o-plenty','terrablender','glitchcore','tectonic','lithostitched'],'combined':['biomes-o-plenty','terrablender','glitchcore','terralith','tectonic','lithostitched']}
parser=argparse.ArgumentParser();parser.add_argument('profiles',nargs='*',default=list(SETS));parser.add_argument('--seed',default='2');parser.add_argument('--generation',type=int,choices=[3,4,5],default=5);parser.add_argument('--fixture');parser.add_argument('--geometry',choices=['procedural','outlined','painted'],default='procedural');parser.add_argument('--preview-url');parser.add_argument('--preview-profile');parser.add_argument('--preview-profile-map');parser.add_argument('--reopen-run');parser.add_argument('--report');args=parser.parse_args()
JAVA=Path(os.environ['WGE_JAVA17'])/'bin/java.exe'
LIBRARIES=ROOT/'build/forge-release-smoke/libraries'
TEMPLATE=LIBRARIES/'net/minecraftforge/forge/1.20.1-47.4.20/win_args.txt'
LOCK=json.loads((ROOT/'tools/compatibility-lock.json').read_text(encoding='utf-8'))
def prepare(profile):
    if profile not in SETS:raise ValueError('Unknown profile: '+profile)
    run=ROOT/'build/forge-compatibility'/ (profile+'-'+str(time.time_ns()));run.mkdir(parents=True)
    lines=[]
    for line in TEMPLATE.read_text(encoding='utf-8').splitlines():
        line=line.replace('libraries/',LIBRARIES.as_posix()+'/').replace('-DlibraryDirectory=libraries','-DlibraryDirectory='+LIBRARIES.as_posix())
        if line.startswith('-p '):line='-p "'+line[3:]+'"'
        elif line.startswith('-D'):line='"'+line+'"'
        lines.append(line)
    (run/'java.args').write_text('\n'.join(lines),encoding='utf-8')
    mods=run/'mods';mods.mkdir()
    for artifact in LOCK:
        if artifact['project'] in SETS[profile]:shutil.copyfile(ROOT/'forge/build/compatibility-libs'/artifact['filename'],mods/artifact['filename'])
    for filename in ['worldgen-editor-forge-0.4.0-b1.jar','worldgen-editor-forge-0.4.0-b1-compatibility.jar']:shutil.copyfile(ROOT/'forge/build/libs'/filename,mods/filename)
    config={'generation_version':5,'name':'Forge compatibility','enabled':True,'entries':[{'x':0,'z':0,'radius':6200,'coast':{'beach_width_blocks':16,'shallow_ocean_width_blocks':128}},{'type':'ocean','x':2800,'z':1800,'radius':300}]}
    if args.geometry=='outlined':
        cases=json.loads((ROOT/'common/src/test/resources/island-outlines.json').read_text(encoding='utf-8'))
        island=next(entry for entry in next(case for case in cases if case['name']=='converted-exact')['config']['entries'] if entry.get('type')=='outlined_island')
        island.update(x=0,z=0,radius_x=6200,radius_z=5800,rotation=17,coast={'beach_width_blocks':16,'shallow_ocean_width_blocks':128})
        config['entries'][0]=island
    elif args.geometry=='painted':
        config['painted_map']=json.loads((ROOT/'common/src/test/resources/painted-islands.json').read_text(encoding='utf-8'))['painted_map']
    if args.fixture:
        document=json.loads((ROOT/args.fixture).read_text(encoding='utf-8'));config=document.get('config',document)
    config['generation_version']=args.generation
    if args.generation==3:
        for entry in config.get('entries',[]):entry.pop('coast',None)
    preset=run/'config/worldgen_editor/presets/custom_map.json';preset.parent.mkdir(parents=True);preset.write_text(json.dumps(config),encoding='utf-8')
    pack=run/'world/datapacks/wge-verification';data=pack/'data/worldgen_editor/worldgen/world_preset';data.mkdir(parents=True)
    (pack/'pack.mcmeta').write_text(json.dumps({'pack':{'pack_format':15,'description':'Isolated WGE compatibility verification'}}),encoding='utf-8')
    resource=json.loads((ROOT/'common/src/main/resources/data/worldgen_editor/worldgen/world_preset/custom_map.json').read_text(encoding='utf-8'));generator=resource['dimensions']['minecraft:overworld']['generator'];generator['settings']='minecraft:overworld';generator['biome_source']['generation_version']=config['generation_version'];(data/'custom_map.json').write_text(json.dumps(resource),encoding='utf-8')
    (run/'eula.txt').write_text('eula=true\n',encoding='utf-8');(run/'server.properties').write_text('level-type=worldgen_editor:custom_map\nlevel-seed='+args.seed+'\nonline-mode=false\nserver-ip=127.0.0.1\nserver-port=0\nview-distance=2\nsimulation-distance=2\ngenerate-structures=false\nmax-tick-time=180000\n',encoding='utf-8')
    return run,preset

def boot(run,profile,label):
    command=[str(JAVA),'-Xmx2G','-Dwge.compatProfile='+profile]
    if args.preview_url:command+=['-Dwge.preview.url='+args.preview_url,'-Dwge.preview.profile='+(args.preview_profile or (json.loads((ROOT/args.preview_profile_map).read_text(encoding='utf-8')).get(profile) if args.preview_profile_map else 'supported-'+profile))]
    command+=['@'+str(run/'java.args'),'nogui']
    process=subprocess.Popen(command,cwd=run,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,encoding='utf-8',errors='replace',creationflags=subprocess.CREATE_NO_WINDOW)
    events=queue.Queue()
    def read():
        for line in process.stdout:events.put(line)
        events.put(None)
    threading.Thread(target=read,daemon=True).start();ready=False;started=time.monotonic()
    try:
        with (run/(label+'.log')).open('w',encoding='utf-8') as log:
            while time.monotonic()-started<300:
                try:line=events.get(timeout=1)
                except queue.Empty:
                    if process.poll() is not None:break
                    continue
                if line is None:break
                log.write(line);log.flush()
                if 'WGE compatibility verification complete' in line:ready=True;process.stdin.write('save-all flush\nstop\n');process.stdin.flush()
            else:raise TimeoutError('Forge compatibility run timed out: '+str(run))
        code=process.wait(timeout=30)
        if not ready or code:raise RuntimeError('Forge compatibility failed: '+str(run/(label+'.log')))
    finally:
        if process.poll() is None:process.kill();process.wait()
    result=json.loads((run/'compatibility-result.json').read_text(encoding='utf-8'));print(profile+' '+label+' passed in '+str(round(time.monotonic()-started,2))+' s',flush=True);return result

if __name__=='__main__':
    report=ROOT/args.report if args.report else ROOT/'build'/('forge-'+('parity' if args.preview_url else 'compatibility')+'-'+args.seed+'-g'+str(args.generation)+'-'+args.geometry+'-results.json');results=json.loads(report.read_text(encoding='utf-8')) if report.exists() else {}
    for profile in args.profiles:
        if args.reopen_run:
            assert len(args.profiles)==1,'Reopening requires exactly one profile'
            run=(ROOT/args.reopen_run).resolve();assert run.is_relative_to((ROOT/'build/forge-compatibility').resolve()),'Only disposable compatibility worlds may be reopened'
            assert run.name.startswith(profile+'-') and (run/'world/level.dat').is_file(),'Mismatched compatibility fixture'
            for filename in ['worldgen-editor-forge-0.4.0-b1.jar','worldgen-editor-forge-0.4.0-b1-compatibility.jar']:shutil.copyfile(ROOT/'forge/build/libs'/filename,run/'mods'/filename)
            snapshot=run/'world/worldgen_editor/worldgen_editor.json';saved=snapshot.read_bytes();reopened=boot(run,profile,'rechecked');assert snapshot.read_bytes()==saved,'Pinned configuration changed'
            results[profile]={'status':'passed','run':str(run.relative_to(ROOT)),'seed':args.seed,'geometry':args.geometry,'recheck':reopened,'snapshot_preserved':True};report.write_text(json.dumps(results,indent=2)+'\n',encoding='utf-8');continue
        run,preset=prepare(profile);print('START '+profile+' '+str(run),flush=True)
        first=boot(run,profile,'create');snapshot=run/'world/worldgen_editor/worldgen_editor.json';saved=snapshot.read_bytes();preset.write_text('{invalid',encoding='utf-8')
        reopened=boot(run,profile,'reopen');assert snapshot.read_bytes()==saved,'Pinned configuration changed'
        results[profile]={'status':'passed','run':str(run.relative_to(ROOT)),'seed':args.seed,'geometry':args.geometry,'create':first,'reopen':reopened,'snapshot_preserved':True};report.write_text(json.dumps(results,indent=2)+'\n',encoding='utf-8')
