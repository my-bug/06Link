"""Run the session bridge, wire protocol and E01 adapter together against a simulated car."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from test_support import find_java


def main():
    jdk = find_java()["java_home"] / "bin"
    app = ROOT / "src/e01/com/shilapi/xcertplay"
    with TemporaryDirectory() as out:
        # Only the socket writer is replaced. The full data channels have a separate socket test.
        wire = Path(out) / "E01ClimateWire.java"
        wire.write_text("package com.shilapi.xcertplay; public final class E01ClimateWire {"
                        "public interface Output { boolean send(boolean high, byte[] body); }}")
        classes = ["Bridge", "Protocol", "Source", "Opack"]
        javac_inputs = [app / f"E01Climate{suffix}.java" for suffix in classes]
        javac_inputs.extend([app / "E01VehicleSettings.java", app / "E01LogPolicy.java", HERE.parent / "gps_diagnostic/integration/com/shilapi/xcertplay/DiagnosticRedactor.java"])
        javac_inputs.extend(sorted((HERE.parent / "ultra_climate_source/stubs").rglob("*.java")))
        subprocess.run([jdk / "javac", "--release", "8", "-encoding", "UTF-8", "-d", out,
                        *javac_inputs, wire, HERE / "ClimateBridgeCheck.java"], check=True)
        subprocess.run([jdk / "java", "-Djava.io.tmpdir=" + out, "-cp", out, "com.shilapi.xcertplay.ClimateBridgeCheck"],
                       check=True, timeout=15)


if __name__ == "__main__":
    main()
