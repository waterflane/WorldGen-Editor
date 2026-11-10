"""Forge branch entry point; do not invoke the NeoForge Gradle tasks."""
from pathlib import Path
import subprocess,sys
root=Path(__file__).resolve().parents[1]
raise SystemExit(subprocess.call([sys.executable,str(root/'tools/verify_forge_compatibility.py'),*sys.argv[1:]],cwd=root,stdout=sys.stdout,stderr=sys.stderr,creationflags=subprocess.CREATE_NO_WINDOW))
