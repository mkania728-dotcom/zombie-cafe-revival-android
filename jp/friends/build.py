#!/usr/bin/env python3
"""Apply the changes to the English-translated JP 1.7.0 APK.

usage: build.py original.apk keystore alias password out.apk
needs: apktool.jar (path in $APKTOOL), javac, dalvik-exchange, zipalign, apksigner, patch, zip
"""
import os, sys, glob, shutil, subprocess, tempfile, pathlib

here = pathlib.Path(__file__).resolve().parent
apk, keystore, alias, password, out = sys.argv[1:6]
apktool = os.environ.get('APKTOOL', 'apktool.jar')
android = os.environ.get('ANDROID_JAR', '/usr/lib/android-sdk/platforms/android-23/android.jar')
run = lambda *a, **k: subprocess.run(list(map(str, a)), check=True, **k)

with tempfile.TemporaryDirectory() as tmp:
    t = pathlib.Path(tmp)
    run('java', '-jar', apktool, 'd', '-r', '-f', '-o', t / 'orig', apk)
    run('patch', '-p1', '-d', t / 'orig/smali', '-i', here / 'smali.patch')

    so = t / 'orig/lib/armeabi/libZombieCafeAndroid.so'
    data = bytearray(so.read_bytes())
    for line in (here / 'native/lib-patches.txt').read_text().splitlines():
        if not line or line.startswith('#'):
            continue
        off, old, new = line.split()
        off, old, new = int(off, 16), bytes.fromhex(old), bytes.fromhex(new)
        assert data[off:off + len(old)] == old, f'wrong game version at {off:#x}'
        data[off:off + len(new)] = new
    so.write_bytes(data)

    # Slower cafe rating: the gain per customer served goes from 0.005 to 0.0025 (the loss is unchanged).
    consts = t / 'orig/assets/data/constants.bin.mid'
    c = bytearray(consts.read_bytes())
    assert c[1073:1077] == bytes.fromhex('0ad7a33b'), 'unexpected rating value'
    c[1073:1077] = bytes.fromhex('0ad7233b')
    consts.write_bytes(c)

    (t / 'classes').mkdir()
    run('javac', '--release', '8', '-cp', android, '-d', t / 'classes', *glob.glob(str(here / 'java/com/zc/friends/*.java')))
    run('dalvik-exchange', '--dex', '--min-sdk-version=24', f'--output={t / "classes2.dex"}', t / 'classes')

    run('java', '-jar', apktool, 'b', '-f', '-o', t / 'unsigned.apk', t / 'orig')
    run('zip', '-q', t / 'unsigned.apk', 'classes2.dex', cwd=t)
    run('zipalign', '-f', '4', t / 'unsigned.apk', t / 'aligned.apk')
    run('apksigner', 'sign', '--ks', keystore, '--ks-key-alias', alias,
        '--ks-pass', f'pass:{password}', '--key-pass', f'pass:{password}', '--out', out, t / 'aligned.apk')
print('built', out)
