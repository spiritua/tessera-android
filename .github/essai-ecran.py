"""Suit le journal de l'activité d'essai : PHOTO nom -> capture ; TOUCHER texte -> vrai toucher, trouvé par l'arbre d'accessibilité."""
import os, re, subprocess, sys, time
P = 'com.spiritua.tessera'
def adb(*a, **k): return subprocess.run(['adb', *a], capture_output=True, **k)
os.makedirs('/tmp/cap', exist_ok=True)
mode = sys.argv[1]
adb('shell', 'am', 'force-stop', P)
adb('shell', 'settings', 'put', 'global', 'animator_duration_scale', '1' if mode == 'anime' else '0')
print(adb('shell', 'cmd', 'locale', 'set-app-locales', P, '--user', '0', '--locales', 'fr-FR').stderr.decode())
adb('logcat', '-c')
print(adb('shell', 'am', 'start', '-W', '-n', f'{P}/{P}.essai.EssaiEcran', '-e', 'mode', mode).stdout.decode())
faits, fin, debut = 0, None, time.time()
def toucher(t):
    for _ in range(8):
        adb('shell', 'uiautomator', 'dump', '/sdcard/f.xml')
        x = adb('shell', 'cat', '/sdcard/f.xml').stdout.decode('utf8', 'replace').replace('&#39;', "'").replace('&apos;', "'")
        for n in re.findall(r'<node [^>]*>', x):
            if f'content-desc="{t}"' in n or f'text="{t}"' in n:
                a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
                adb('shell', 'input', 'tap', str((a + c) // 2), str((b + d) // 2)); print('touche', t, (a, b, c, d), flush=True); return
        time.sleep(1)
    print('INTROUVABLE', t, flush=True)
while time.time() - debut < 900 and fin is None:
    l = [x.split('APPELS  : ', 1)[-1] for x in adb('logcat', '-d', '-v', 'brief', '-s', 'APPELS:I').stdout.decode('utf8', 'replace').splitlines() if 'APPELS' in x]
    l = [re.sub(r'^I/APPELS\s*\(\s*\d+\): ', '', x) for x in l]
    for x in l[faits:]:
        print(x, flush=True)
        if x.startswith('PHOTO '): open(f'/tmp/cap/{mode}-{x[6:].strip()}.png', 'wb').write(adb('exec-out', 'screencap', '-p').stdout)
        if x.startswith('TOUCHER '): toucher(x[8:].strip())
        if x.startswith('FIN '): fin = 'true' in x
    faits = len(l)
    if not adb('shell', 'pidof', P).stdout.strip(): print('=== APPLI FERMEE ==='); break
    time.sleep(0.4)
print(adb('logcat', '-d', '-s', 'AndroidRuntime:E', 'DEBUG:F', 'libc:F').stdout.decode('utf8', 'replace')[-6000:])
sys.exit(0 if fin else 1)
