"""Exercise Forge deployment in disposable profiles, including a dependent addon jar."""
from pathlib import Path
import hashlib,json,shutil,subprocess,time,zipfile
ROOT=Path(__file__).resolve().parents[1]
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def deploy(profile):
    return subprocess.run([shutil.which('pwsh'),'-NoProfile','-File',str(ROOT/'tools/deploy-test-build.ps1'),'-Profile',str(profile)],cwd=ROOT,text=True,encoding='utf-8',errors='replace',capture_output=True,creationflags=subprocess.CREATE_NO_WINDOW)
if __name__=='__main__':
    profile=ROOT/'build/deployment-verification'/str(time.time_ns());mods=profile/'mods';mods.mkdir(parents=True);(profile/'logs').mkdir();log=profile/'logs/latest.log';log.write_text('Forge mod loading, version 47.4.20, for MC 1.20.1',encoding='utf-8')
    previous=mods/'previous-wge.jar';addon=mods/'dependent-addon.jar'
    with zipfile.ZipFile(previous,'w') as jar:jar.writestr('META-INF/mods.toml','modLoader="javafml"\n[[mods]]\nmodId="worldgen_editor"\nversion="0.3.9"\n')
    with zipfile.ZipFile(addon,'w') as jar:jar.writestr('META-INF/mods.toml','modLoader="javafml"\n[[dependencies.worldgen_addon]]\nmodId="worldgen_editor"\nmandatory=true\nversionRange="[0.4.0,)"\n[[mods]]\nmodId="worldgen_addon"\nversion="1.0"\n')
    original=digest(addon);old=digest(previous);result=deploy(profile);assert result.returncode==0,result.stdout+result.stderr
    assert addon.exists() and digest(addon)==original,'Deployment removed a mod that only depends on WGE'
    target=mods/'worldgen-editor-forge-1.20.1-0.4.0-b1.jar';assert digest(target)==digest(ROOT/'release'/target.name)
    assert not previous.exists() and any(digest(path)==old for path in (ROOT/'build/test-profile-backups').glob('*/previous-wge.jar')),'The previous WGE jar was not backed up'
    combined=mods/'combined-wge-addon.jar'
    with zipfile.ZipFile(combined,'w') as jar:jar.writestr('META-INF/mods.toml','modLoader="javafml"\n[[mods]]\nmodId="worldgen_editor"\nversion="0.4.0"\n[[mods]]\nmodId="worldgen_addon"\nversion="1.0"\n')
    before={p.name:digest(p) for p in mods.iterdir()};assert deploy(profile).returncode!=0;assert before=={p.name:digest(p) for p in mods.iterdir()},'Combined WGE/addon jar was replaced unsafely';combined.unlink()
    before={p.name:digest(p) for p in mods.iterdir()}
    log.write_text('Forge mod loading, version 47.4.20, for MC 1.21.1',encoding='utf-8');assert deploy(profile).returncode!=0;assert before=={p.name:digest(p) for p in mods.iterdir()},'Wrong-version deployment changed mods'
    result={'dependent_addon_preserved':True,'release_checksum_matches':True,'previous_wge_backed_up':True,'combined_jar_preserves_mods':True,'wrong_version_preserves_mods':True}
    (ROOT/'build/forge-deployment-verification.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8');print(json.dumps(result))
