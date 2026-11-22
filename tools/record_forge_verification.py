"""Publish local verification metadata only when every current-runtime comparison passed."""
from pathlib import Path
import argparse,hashlib,json,os,re,zipfile
ROOT=Path(__file__).resolve().parents[1]
PROFILES=['terrablender','bop','terralith','tectonic','terratonic','bop_terralith','bop_tectonic','combined']
def read(path):return json.loads((ROOT/path).read_text(encoding='utf-8'))
def sha(path):return hashlib.sha256((ROOT/path).read_bytes()).hexdigest()
def proof(row,profile,resources):
    assert row['status']=='passed' and row['snapshot_preserved'],row
    result=row.get('recheck',row.get('reopen'));comparison=result['preview']
    assert comparison['resources']==resources and comparison['mismatches']==0,(profile,comparison)
    assert comparison['biome_samples']>=228 and comparison['base_height_samples']>=57,(profile,comparison)
    assert result['generator_codec_roundtrip'] and result['saved_settings_reload'] and result['surface_rules_preserved'],profile
    assert result['cave_air_blocks']>0 and result['ocean_columns']==2 and result['solid_land_columns']>0,profile
    seed=next(line.partition('=')[2] for line in (ROOT/row['run']/'server.properties').read_text(encoding='utf-8').splitlines() if line.startswith('level-seed='))
    assert seed==row['seed'],(seed,row['seed'])
    return {'seed':seed,'geometry':row['geometry'],'generation_version':result['generation_version'],'phase':'recheck' if 'recheck' in row else 'create and reopen','snapshot_preserved':True,'comparison':comparison,'quality':{key:result[key] for key in ['biome_namespaces','noise_namespaces','actual_surface_blocks','underground_samples','solid_land_columns','cave_air_blocks','surface_rules_preserved','saved_settings_reload']}}
if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--site',type=Path,default=Path(os.environ.get('WGE_PREVIEW_SITE',ROOT.parent/'WorldGen Editor Preview')));args=parser.parse_args()
    api=read('build/forge-preview-checks.json');matrix2=read('build/forge-parity-2-g5-procedural-results.json');matrix2.update(read('build/forge-unaffected-seed2.json'));matrix2.update(read('build/forge-expanded-points.json'))
    matrix3=read('build/forge-parity-3-g5-outlined-results.json');matrix3.update(read('build/forge-unaffected-seed3.json'))
    wge=sha('forge/build/libs/worldgen-editor-forge-0.4.0-b1.jar');helper=sha('forge/build/libs/worldgen-editor-forge-0.4.0-b1-preview-runtime.jar')
    assert wge==sha('release/worldgen-editor-forge-1.20.1-0.4.0-b1.jar'),'Release and tested jars differ'
    report={'schema':2,'minecraft':'1.20.1','loader':'forge','loader_version':'47.4.20','java':17,'mod_version':'0.4.0-b1','protocol':4,'release_sha256':wge,'runtime_sha256':helper,'scope':{'world_presets':['minecraft:normal'],'preview':['block-refined biomes','base surface heights'],'finished_chunk_controls':True,'structures_in_preview':False,'decorations_in_preview':False},'profiles':{}}
    compatibility={}
    for name in PROFILES:
        manifest=read('build/preview-profiles/supported-'+name+'/profile.json');assert manifest['wge_sha256']==wge and manifest['preview_runtime_sha256']==helper,name
        resources=api[name]['resources'];assert resources==manifest['runtime_fingerprint'],name
        cases=[proof(matrix2[name],name,resources),proof(matrix3[name],name,resources)]
        assert {case['seed'] for case in cases}=={'2','3'} and {case['geometry'] for case in cases}=={'procedural','outlined'},name
        if name=='combined':
            for path in ['build/forge-parity-4-g3-painted-results.json','build/forge-parity-4-g4-outlined-results.json']:cases.append(proof(read(path)[name],name,resources))
        entry={'status':'verified','resources':resources,'cases':cases,'api_checks':api[name]};report['profiles']['supported-'+name]=entry
        compatibility[name]={'status':'passed','minecraft':'1.20.1','forge':'47.4.20','release_sha256':wge,'cases':cases}
    imported=read('build/forge-import-verification.json');assert all(imported[key] for key in ['source_unchanged','stable_reload','configuration_invalidates','dependency_error_preserves_profile','cancel_preserves_profile','wrong_version_preserves_profile','imported_profile_unverified'])
    wrong=read('build/forge-wrong-loader-import-result.json');assert wrong['state']=='failed' and 'NeoForge mod cannot load in Forge' in wrong['error']
    perf=read('build/forge-performance-verification.json');assert perf['first_coarse_tile_ms']<1000 and max(perf['cancellation_ms'])<100 and perf['heap_limit_mib']==2048
    browser=read('build/forge-modded-browser-verification.json');assert not browser['page_errors'] and not browser['interaction_long_tasks']
    deployment=read('build/forge-deployment-verification.json');assert all(deployment.values())
    imported.pop('profile', None)
    report.update(import_checks=imported,wrong_loader_rejected=True,performance=perf,browser_checks=browser,deployment_checks=deployment)
    palette=json.loads(args.site.joinpath('biome-palette.json').read_text(encoding='utf-8'))
    coverage={}
    for artifact in read('tools/compatibility-lock.json'):
        path=ROOT/'forge/build/compatibility-libs'/artifact['filename'];assert hashlib.sha512(path.read_bytes()).hexdigest()==artifact['sha512'],artifact['project']
        with zipfile.ZipFile(path) as archive:
            ids=[match[1]+':'+match[2] for name in archive.namelist() if (match:=re.fullmatch(r'data/(biomesoplenty|terralith)/worldgen/biome/(.+)\.json',name))]
            assert all(identifier in palette for identifier in ids),'Missing explicit biome colors'
            if ids:coverage[artifact['project']]=len(ids)
    report['explicit_biome_colors']=coverage
    (ROOT/'tools/modded-preview-verification.json').write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8');(ROOT/'tools/compatibility-results.json').write_text(json.dumps(compatibility,indent=2)+'\n',encoding='utf-8')
    for name in PROFILES:
        path=ROOT/'build/preview-profiles'/('supported-'+name)/'profile.json';manifest=json.loads(path.read_text(encoding='utf-8'));manifest['status']='verified';path.write_text(json.dumps(manifest,indent=2)+'\n',encoding='utf-8')
    cases=[case for entry in report['profiles'].values() for case in entry['cases']]
    print(json.dumps({'verified_profiles':len(PROFILES),'cases':len(cases),'biome_samples':sum(case['comparison']['biome_samples']+case['comparison']['climate_samples'] for case in cases),'height_samples':sum(case['comparison']['base_height_samples'] for case in cases),'mismatches':0}))
