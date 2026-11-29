"""Run the E01 native climate protocol with controlled OEM readings."""
from pathlib import Path
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from toolchain import resolve

tools = resolve(ROOT, download=False)
sources = ROOT / "src/e01/com/shilapi/xcertplay"
with tempfile.TemporaryDirectory(prefix="06link-climate-protocol-") as out:
    subprocess.run([
        str(tools["javac"]), "--release", "8", "-cp", str(tools["android_jar"]), "-d", out,
        *(str(sources / name) for name in ("E01ClimateSource.java", "E01ClimateOpack.java", "E01VehicleSettings.java", "E01ClimateProtocol.java")),
        str(ROOT / "tooling/compile-stubs/org/robolectric/internal/bytecode/ShadowedObject.java"),
        str(HERE / "ClimateProtocolCheck.java"),
    ], check=True)
    subprocess.run([str(tools["java"]), "-cp", out, "com.shilapi.xcertplay.ClimateProtocolCheck"], check=True)
