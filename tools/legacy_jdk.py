"""Find the JDK used to regenerate historical fixtures."""
import os
import shutil
from pathlib import Path


def jdk_tools() -> tuple[str, str]:
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        suffix = ".exe" if os.name == "nt" else ""
        tools = tuple(Path(java_home) / "bin" / (name + suffix) for name in ("java", "javac"))
        if all(tool.is_file() for tool in tools):
            return str(tools[0]), str(tools[1])
        raise SystemExit("JAVA_HOME must point to a JDK containing java and javac.")

    java, javac = shutil.which("java"), shutil.which("javac")
    if not java or not javac:
        raise SystemExit("Set JAVA_HOME to a JDK or make java and javac available on PATH.")
    return java, javac
