"""Exercise the E01 reader and worker with an OEM SDK double on the JVM."""
from pathlib import Path
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from test_support import find_java


def main():
    java = find_java()["java_home"] / "bin"
    source = ROOT / "src/e01/com/shilapi/xcertplay/E01ClimateSource.java"
    with tempfile.TemporaryDirectory() as out:
        subprocess.run([str(java / "javac"), "-encoding", "UTF-8", "-d", out, str(source),
                        *map(str, HERE.rglob("*.java"))], check=True)
        subprocess.run([str(java / "java"), "-cp", out, "SourceCheck"], check=True)


if __name__ == "__main__":
    main()
