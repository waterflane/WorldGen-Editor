"""Exercise native Forge profile loading, seed isolation and exact tile API contracts."""
from pathlib import Path
import argparse,json,time,urllib.request,urllib.error,uuid
ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('profiles',nargs='*',default=['terrablender','bop','terralith','tectonic','terratonic','bop_terralith','bop_tectonic','combined']);parser.add_argument('--url',default='http://127.0.0.1:8890');args=parser.parse_args();BASE=args.url.rstrip('/')+'/api/'
ROUTED=None
def call(path,body=None):
    global ROUTED
    if ROUTED is None:
        with urllib.request.urlopen(BASE+'info',timeout=30) as response:info=json.load(response)
        assert info.get('protocol') in [3,4],'Not a WGE preview service'
        ROUTED=info['protocol']==4
        if not ROUTED:assert info.get('minecraft')=='1.20.1','Forge 1.20.1 preview required'
    url=BASE+path+('' if body is not None or not ROUTED else ('&' if '?' in path else '?')+'target=forge-1.20.1')
    if body is not None:body={**body,'target':'forge-1.20.1'}
    request=urllib.request.Request(url,json.dumps(body).encode() if body is not None else None,{'Content-Type':'application/json'})
    try:
        with urllib.request.urlopen(request,timeout=180) as response:return response.status,json.load(response)
    except urllib.error.HTTPError as error:return error.code,json.load(error)
def ok(path,body=None):
    code,value=call(path,body);assert code==200,(path,code,value);return value
def prepare(profile):
    started=time.perf_counter();job=ok('profiles/prepare',{'profile':'supported-'+profile})['job'];phase=''
    for n in range(600):
        state=ok('profiles/status?id='+job)
        if state['state']!=phase:phase=state['state'];print(profile+' '+phase,flush=True)
        if phase=='ready':return state,round((time.perf_counter()-started)*1000,2)
        if phase in ['failed','cancelled']:raise RuntimeError(state)
        time.sleep(.25)
    raise TimeoutError(profile)
if __name__=='__main__':
    deadline=time.monotonic()+30
    while True:
        try:ok('info');break
        except urllib.error.URLError:
            if time.monotonic()>=deadline:raise
            time.sleep(.2)
    report=ROOT/'build/forge-preview-checks.json';results=json.loads(report.read_text(encoding='utf-8')) if report.exists() else {}
    for profile in args.profiles:
        state,cold=prepare(profile);catalog=state['catalog'];assert catalog['accuracy'] in ['unverified','verified'];assert len(catalog['biomes'])>50
        proof=ROOT/'tools/modded-preview-verification.json';verified=json.loads(proof.read_text(encoding='utf-8')).get('profiles',{}) if proof.exists() else {}
        if catalog['accuracy']=='verified':assert any(row.get('resources')==catalog['resources'] and row.get('status')=='verified' for row in verified.values()),'Startup alone was labeled verified'
        selected='supported-'+profile;resources=catalog['resources'];client='forge-api-'+str(uuid.uuid4())
        config={'generation_version':5,'enabled':True,'entries':[{'x':0,'z':0,'radius':6200,'coast':{'beach_width_blocks':16,'shallow_ocean_width_blocks':128}}]}
        def session(seed,version=5):return ok('session',{'profile':selected,'seed':str(seed),'config':config,'generation_version':version,'coast_revision':3,'client':client,'expected_resources':resources})
        def tile(session):return {'profile':selected,'session':session['session'],'client':client,'request':session['request_base']+100,'x':-256,'z':-256,'size':8,'step':64,'height_mode':'surface'}
        started=time.perf_counter();first_session=session(2);apply=round((time.perf_counter()-started)*1000,2)
        query=tile(first_session);started=time.perf_counter();first=ok('tile',query);tile_ms=round((time.perf_counter()-started)*1000,2)
        started=time.perf_counter();repeat=ok('tile',query);cached=round((time.perf_counter()-started)*1000,2)
        for field in ['palette','biomes','heights']:assert first[field]==repeat[field],field
        ok('tile',tile(session(3)));restored=ok('tile',tile(session(2)))
        for field in ['palette','biomes','heights']:assert first[field]==restored[field],'Seed state leaked: '+field
        for version in [1,2]:
            code,error=call('session',{'profile':selected,'seed':'2','config':{'entries':[{'x':0,'z':0,'radius':512}]},'generation_version':version,'coast_revision':3});assert code==400 and 'generation 3' in error['error'],error
        code,error=call('session',{'profile':selected,'seed':'2','config':config,'generation_version':5,'coast_revision':3,'expected_resources':'obsolete'});assert code==400 and 'resources' in error['error'].lower(),error
        results[profile]={'resources':resources,'profile':selected,'cold_profile_ms':cold,'apply_ms':apply,'coarse_8x8_ms':tile_ms,'cached_ms':cached,'seed_isolation':True,'legacy_rejected':True,'outdated_resources_rejected':True,'biomes':len(catalog['biomes']),'climates':catalog['climates'],'world_presets':catalog['world_presets']};report.write_text(json.dumps(results,indent=2)+'\n',encoding='utf-8');print(profile+' API checks passed: '+json.dumps({k:v for k,v in results[profile].items() if k not in ['climates','world_presets']}),flush=True)
