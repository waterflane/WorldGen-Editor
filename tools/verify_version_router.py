"""Exercise isolated version routing against prepared Minecraft runtimes."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import json, os, time, urllib.request, urllib.error
ROOT=Path(__file__).resolve().parents[1]
BASE=os.environ.get('WGE_PREVIEW_URL','http://127.0.0.1:8885').rstrip('/')+'/api/'
FORGE='forge-1.20.1'; NEO='neoforge-1.21.1'
def call(path,body=None):
    req=urllib.request.Request(BASE+path,json.dumps(body).encode() if body is not None else None,{'Content-Type':'application/json'})
    try:
        with urllib.request.urlopen(req,timeout=200) as response: return response.status,json.load(response)
    except urllib.error.HTTPError as error: return error.code,json.load(error)
def ok(path,body=None):
    status,value=call(path,body);assert status==200,(path,status,value);return value
info=ok('info');assert info['protocol']==4 and all(t['ready'] and t['supported_generation_versions']==[1,2,3,4,5] for t in info['targets'])
initial=info.get('active_target')
for target in [FORGE,NEO]:
    catalog=ok('catalog?target='+target);assert len(catalog['biomes'])>50
assert ok('info').get('active_target')==initial,'Draft catalogs started a game engine'
config={'generation_version':5,'enabled':True,'entries':[{'x':0,'z':0,'radius':512,'coast':{'beach_width_blocks':16,'shallow_ocean_width_blocks':128}}]}
report={'protocol':4,'draft_catalogs_do_not_activate':True,'targets':{}}
sessions={}
for target in [FORGE,NEO,FORGE]:
    start=time.perf_counter();session=ok('session',{'target':target,'seed':'2','config':config,'coast_revision':3,'generation_version':5});cold=round((time.perf_counter()-start)*1000,2)
    assert session['target']==target and session['session'].startswith(target+':')
    query={'target':target,'session':session['session'],'client':'router-verification','request':session['request_base']+1,'x':-256,'z':-256,'size':8,'step':64,'height_mode':'surface','include_heights':True}
    start=time.perf_counter();tile=ok('tile',query);first=round((time.perf_counter()-start)*1000,2)
    start=time.perf_counter();repeat=ok('tile',query);cached=round((time.perf_counter()-start)*1000,2)
    for field in ['palette','biomes','heights']: assert tile[field]==repeat[field],field
    for other,old in sessions.items():
        if other==target: continue
        status,value=call('tile',old);assert status==409 and value.get('cancelled'),value
        ok('cancel',old)
    assert ok('info')['active_target']==target
    sessions[target]=query;report['targets'][target]={'activation_ms':cold,'coarse_8x8_ms':first,'cached_ms':cached}
    if target==FORGE:
        supports_profiles='profiles_v1' in next(item for item in info['targets'] if item['id']==target).get('capabilities',[])
        if supports_profiles:
            assert any(item['id']=='supported-combined' for item in ok('profiles/list?target='+target)['profiles'])
        else:
            status,value=call('profiles/prepare',{'target':target});assert status==400 and 'not supported' in value['error']
        status,value=call('profiles/status?target='+NEO+'&id=obsolete');assert status==409 and value.get('cancelled')
        assert ok('info')['active_target']==target,'Obsolete profile polling changed the game version'
        status,value=call('session',{'target':target,'seed':'2','config':dict(config,temperature='biomesoplenty:mushroom'),'coast_revision':3,'generation_version':5});assert status==400 and 'No surface biomes' in value['error'],value
        if 'forge_tile' in report:
            for field in ['palette','biomes','heights']: assert report['forge_tile'][field]==tile[field],'Restart changed '+field
        report['forge_tile']=tile
# A newer version request cancels obsolete startup without leaving the old engine active.
with ThreadPoolExecutor(max_workers=2) as pool:
    old=pool.submit(call,'session',{'target':NEO,'seed':'3','config':config,'coast_revision':3,'generation_version':5});time.sleep(.05)
    cancel_start=time.perf_counter();current=pool.submit(call,'session',{'target':FORGE,'seed':'4','config':config,'coast_revision':3,'generation_version':5})
    old_status,obsolete=old.result();report['obsolete_startup_cancel_ms']=round((time.perf_counter()-cancel_start)*1000,2);assert old_status==409 and obsolete.get('cancelled'),obsolete
    latest_status,latest=current.result();assert latest_status==200,latest
assert ok('info')['active_target']==FORGE
report.pop('forge_tile');report.update(stale_tiles_rejected=True,inactive_cancel_does_not_activate=True,stale_profile_poll_does_not_activate=True,unsupported_mod_category_rejected=True,restart_identical=True,rapid_switch_latest_wins=True)
(ROOT/'build/version-router-verification.json').write_text(json.dumps(report,indent=2),encoding='utf-8');print(json.dumps(report,indent=2))
