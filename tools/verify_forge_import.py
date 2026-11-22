"""Exercise native Forge snapshot imports without reading or modifying user instances."""
from pathlib import Path
import argparse,hashlib,json,shutil,time,urllib.request,urllib.error,zipfile
ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--url',default='http://127.0.0.1:8890');args=parser.parse_args();BASE=args.url.rstrip('/')+'/api/'
ROUTED=None
def call(path,body=None):
    global ROUTED
    if ROUTED is None:
        with urllib.request.urlopen(BASE+'info',timeout=30) as response:ROUTED=json.load(response)['protocol']==4
    url=BASE+path+('' if body is not None or not ROUTED else ('&' if '?' in path else '?')+'target=forge-1.20.1')
    if body is not None:body={**body,'target':'forge-1.20.1'}
    request=urllib.request.Request(url,json.dumps(body).encode() if body is not None else None,{'Content-Type':'application/json'})
    with urllib.request.urlopen(request,timeout=200) as response:return json.load(response)
def wait(job):
    deadline=time.monotonic()+200
    while time.monotonic()<deadline:
        state=call('profiles/status?id='+job)
        if state['state'] in ['ready','failed','cancelled']:return state
        time.sleep(.2)
    raise TimeoutError(job)
def prepare(body):return wait(call('profiles/prepare',body)['job'])
def hashes(source):return {str(p.relative_to(source)):hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(source.rglob('*')) if p.is_file()}
if __name__=='__main__':
    source=ROOT/'build/forge-import-fixtures'/str(time.time_ns());(source/'mods').mkdir(parents=True)
    lock=json.loads((ROOT/'tools/compatibility-lock.json').read_text(encoding='utf-8'))
    for artifact in lock:shutil.copyfile(ROOT/'forge/build/compatibility-libs'/artifact['filename'],source/'mods'/artifact['filename'])
    shutil.copyfile(ROOT/'forge/build/libs/worldgen-editor-forge-0.4.0-b1.jar',source/'mods/imported-wge.jar')
    with zipfile.ZipFile(source/'mods/client-only.jar','w') as archive:archive.writestr('META-INF/mods.toml','modLoader="javafml"\n[[mods]]\nmodId="oculus"\nversion="1.0"\n')
    (source/'modrinth.index.json').write_text(json.dumps({'dependencies':{'minecraft':'1.20.1','forge':'47.4.20'}}),encoding='utf-8')
    for directory in ['config','defaultconfigs','kubejs','scripts','openloader','global_packs','paxi','moonlight-global-datapacks','saves','server-resource-packs']:
        (source/directory).mkdir();(source/directory/'import-check.txt').write_text(directory,encoding='utf-8')
    (source/'accounts.json').write_text('do not import',encoding='utf-8');(source/'servers.dat').write_text('do not import',encoding='utf-8')
    pack=source/'datapacks/import-check';presets=pack/'data/import_check/worldgen/world_preset';presets.mkdir(parents=True)
    (pack/'pack.mcmeta').write_text(json.dumps({'pack':{'pack_format':15,'description':'Isolated import check'}}),encoding='utf-8')
    preset=json.loads((ROOT/'common/src/main/resources/data/worldgen_editor/worldgen/world_preset/custom_map.json').read_text(encoding='utf-8'))
    preset['dimensions']['minecraft:overworld']['generator']={'type':'minecraft:noise','biome_source':{'type':'minecraft:multi_noise','preset':'minecraft:overworld'},'settings':'minecraft:amplified'}
    (presets/'test.json').write_text(json.dumps(preset),encoding='utf-8')
    original=hashes(source);first=prepare({'path':str(source)});assert first['state']=='ready',first
    profile=first['profile'];pid=profile['id'];manifest=ROOT/'build/preview-profiles'/pid/'profile.json';saved=json.loads(manifest.read_text(encoding='utf-8'));snapshot=Path(saved['snapshot'])
    assert profile['forge']=='47.4.20' and profile['status']=='unverified',profile
    excluded={item.get('id'):item['reason'] for item in profile['excluded']};assert 'oculus' in excluded and 'worldgen_editor' in excluded,excluded
    assert 'import_check:test' in first['catalog']['world_presets'],first['catalog']['world_presets']
    for directory in ['config','defaultconfigs','kubejs','scripts','openloader','global_packs','paxi','moonlight-global-datapacks']:
        assert (snapshot/directory/'import-check.txt').read_text(encoding='utf-8')==directory
    for unrelated in ['saves','server-resource-packs','accounts.json','servers.dat']:assert not (snapshot/unrelated).exists(),unrelated
    assert hashes(source)==original,'Import modified the source instance'
    second=prepare({'profile':pid});assert second['state']=='ready',second
    assert second['profile']['fingerprint']==profile['fingerprint'],'Unchanged import invalidated its fingerprint'
    assert second['catalog']['resources']==first['catalog']['resources'],'Unchanged loaded resources were unstable'
    (source/'config/import-check.txt').write_text('changed configuration',encoding='utf-8')
    changed=prepare({'profile':pid});assert changed['state']=='ready',changed
    assert changed['profile']['fingerprint']!=profile['fingerprint'],'Configuration change reused old resources'
    saved=manifest.read_bytes()
    dependency=next(item for item in lock if item['project']=='terrablender');missing=source/'mods'/dependency['filename'];backup=missing.read_bytes();missing.unlink()
    failed=prepare({'profile':pid});assert failed['state']=='failed' and 'terrablender' in failed['error'].lower(),failed
    assert manifest.read_bytes()==saved,'Failed preparation replaced the working profile';missing.write_bytes(backup)
    restored=call('session',{'profile':pid,'seed':'2','generation_version':5,'config':{'generation_version':5,'entries':[{'x':0,'z':0,'radius':512}]}});assert restored.get('session'),'The saved profile could not be reactivated after failure'
    job=call('profiles/prepare',{'profile':pid})['job'];started=time.perf_counter();call('profiles/cancel',{'job':job});cancelled=wait(job);cancel_ms=round((time.perf_counter()-started)*1000,2)
    assert cancelled['state']=='cancelled' and manifest.read_bytes()==saved,cancelled
    (source/'modrinth.index.json').write_text(json.dumps({'dependencies':{'minecraft':'1.21.1','neoforge':'21.1.0'}}),encoding='utf-8')
    failed=prepare({'profile':pid});assert failed['state']=='failed' and manifest.read_bytes()==saved,failed
    report={'profile':pid,'source_unchanged':True,'related_inputs_copied':True,'unrelated_inputs_excluded':True,'client_mod_excluded_visibly':True,'current_wge_substitution':True,'alternate_datapack_preset_loaded':True,'stable_reload':True,'configuration_invalidates':True,'dependency_error_preserves_profile':True,'cancel_preserves_profile':True,'cancel_response_ms':cancel_ms,'wrong_version_preserves_profile':True,'imported_profile_unverified':True}
    (ROOT/'build/forge-import-verification.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8');print(json.dumps(report),flush=True)
