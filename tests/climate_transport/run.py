#!/usr/bin/env python3
"""Exercise the production climate transport with an iPhone-shaped loopback peer.

The fixture isolates transport from the Android service, record cipher and OPACK.
It checks the outer framing, lanes and their lifetime, not cryptography.
"""
from pathlib import Path
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / 'scripts'))
from test_support import find_java

STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/util/Log.java': '''package android.util;
        public class Log {
            public static final java.util.concurrent.CountDownLatch rejected = new java.util.concurrent.CountDownLatch(1);
            public static int w(String tag, String msg, Throwable e) {
                if (e instanceof java.security.GeneralSecurityException) rejected.countDown();
                return 0;
            }
        }''',
    'com/shilapi/xcertplay/airplay/AirPlayCrypto.java': '''package com.shilapi.xcertplay.airplay;
        public class AirPlayCrypto {
            public static final AirPlayCrypto INSTANCE = new AirPlayCrypto();
            public byte[] hkdfSha512(byte[] key, byte[] salt, byte[] label, int count) {
                if (!new String(salt).equals("DataStream-Salt17")) throw new AssertionError("Wrong stream seed");
                return label;
            }
        }''',
    'com/shilapi/xcertplay/airplay/AirPlaySession.java': '''package com.shilapi.xcertplay.airplay;
        import java.net.InetAddress;
        public class AirPlaySession {
            public byte[] getSharedSecret() { return new byte[32]; }
            public InetAddress getLocalAddress() { return InetAddress.getLoopbackAddress(); }
            public InetAddress getRemoteAddress$shared_release() { return getLocalAddress(); }
        }''',
    'com/shilapi/xcertplay/airplay/CarPlayMediaEngineKt.java': '''package com.shilapi.xcertplay.airplay;
        public class CarPlayMediaEngineKt {
            public static String unsignedPlistDecimal(Object n) { return n == null ? null : n.toString(); }
            public static Object unsignedPlistInteger(Object n) { return n; }
        }''',
    'com/shilapi/xcertplay/airplay/ControlCipher.java': '''package com.shilapi.xcertplay.airplay;
        import java.util.Arrays;
        public class ControlCipher {
            public ControlCipher(byte[] read, byte[] write) {
                if (!new String(read).equals("DataStream-Output-Encryption-Key")
                        || !new String(write).equals("DataStream-Input-Encryption-Key"))
                    throw new AssertionError("Wrong stream direction");
            }
            public static byte[] frame(byte[] plain) {
                byte[] frame = new byte[2 + plain.length + 16];
                frame[0] = (byte) plain.length; frame[1] = (byte) (plain.length >> 8);
                System.arraycopy(plain, 0, frame, 2, plain.length);
                return frame;
            }
            public byte[] encrypt(byte[] plain) {
                if (plain.length > 1024) throw new AssertionError("Oversized output record");
                return frame(plain);
            }
            @SuppressWarnings("unchecked")
            private static <T extends Throwable> void throwUnchecked(Throwable t) throws T { throw (T)t; }
            public Decrypted decrypt(byte[] record) {
                if (record[record.length - 1] != 0)
                    ControlCipher.<RuntimeException>throwUnchecked(new java.security.GeneralSecurityException("invalid record tag"));
                return new Decrypted(record);
            }
            public static class Decrypted {
                final byte[] record;
                Decrypted(byte[] record) { this.record = record; }
                public byte[] getData() { return Arrays.copyOfRange(record, 2, record.length - 16); }
            }
        }''',
}

def main():
    java = find_java()['java_home'] / 'bin'
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        classes = work / 'classes'
        classes.mkdir()
        sources = []
        for name, body in STUBS.items():
            path = work / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(body)
            sources.append(path)
        prod = ROOT / 'src/e01/com/shilapi/xcertplay'
        sources.extend([HERE / 'ClimateWireCheck.java', prod / 'E01ClimateWire.java', prod / 'E01ClimateLane.java'])
        subprocess.run([java / 'javac', '--release', '8', '-d', classes, *sources], check=True)
        subprocess.run([java / 'java', '-cp', classes, 'com.shilapi.xcertplay.ClimateWireCheck'],
                       timeout=15, check=True)

if __name__ == '__main__':
    main()
