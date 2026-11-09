"""Prepare the pinned Forge artifacts without changing an installed game profile."""
from pathlib import Path
import hashlib,json,urllib.request
root=Path(__file__).resolve().parents[1]
output=root/'forge/build/compatibility-libs';output.mkdir(parents=True,exist_ok=True)
for artifact in json.loads((root/'tools/compatibility-lock.json').read_text(encoding='utf-8')):
    file=output/artifact['filename']
    if not file.exists():
        with urllib.request.urlopen(artifact['url'],timeout=120) as response: data=response.read()
        if hashlib.sha512(data).hexdigest()!=artifact['sha512']:raise RuntimeError('Checksum mismatch: '+file.name)
        file.write_bytes(data)
    if hashlib.sha512(file.read_bytes()).hexdigest()!=artifact['sha512']:raise RuntimeError('Checksum mismatch: '+file.name)
    print(artifact['project']+' '+artifact['version'],flush=True)
