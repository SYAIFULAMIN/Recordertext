import subprocess,re,time,sys
P="com.aistudio.narastudio.vkqrtx"
def sh(c): return subprocess.run(["adb","shell",c],capture_output=True,text=True).stdout
def shot(n): time.sleep(1); sh(f"screencap -p /data/local/tmp/nara_{n}.png")
def find(t):
    x=sh("uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; cat /data/local/tmp/ui.xml")
    m=re.search(r'(?i)(?:text|content-desc)="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'%t,x)
    return m and [int(v) for v in m.groups()]
def wait(t,s=40):
    e=time.time()+s
    while time.time()<e:
        b=find(t)
        if b: return b
        time.sleep(1)
    shot("u0_gagal"); print("HASIL TIDAK MUNCUL:",t,"versi",ver()); sys.exit(1)
def tap(t): b=wait(t); sh(f"input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}")
def ver(): return re.findall(r"version(?:Name|Code)=\S+",sh(f"dumpsys package {P}"))[:2]
sh(f"am force-stop {P}"); print("HASIL sebelum:",ver())
sh(f"run-as {P} mkdir -p files; run-as {P} sh -c 'echo rekaman-lama > files/penanda.txt'")
sh(f"cat /data/local/tmp/baru.apk | run-as {P} sh -c 'cat > files/uji_update.apk'")
sh(f"monkey -p {P} -c android.intent.category.LAUNCHER 1")
wait("Versi 99.0 tersedia"); shot("u1_tawaran")
tap("Pengaturan teleprompter"); time.sleep(2)
for _ in range(4): sh("input swipe 540 1900 540 700 300")
shot("u2_pengaturan"); sh("input keyevent BACK"); time.sleep(1)
tap("Update"); time.sleep(4); shot("u3_instal")
if find("Settings"):                      # izin "sumber ini", hanya sekali
    tap("Settings"); time.sleep(2); shot("u4_izin"); tap("Allow from this source"); time.sleep(3)
    for _ in range(4):
        if not find("Install unknown apps") and not find("Allow from this source"): break
        sh("input keyevent BACK"); time.sleep(3)
shot("u5_konfirmasi"); print("HASIL layar:",re.findall(r'text="([^"]+)"',sh("cat /data/local/tmp/ui.xml"))[:12]); tap("Update"); 
e=time.time()+90
while time.time()<e and not any("99" in v for v in ver()): time.sleep(2)
shot("u6_selesai")
print("HASIL sesudah:",ver(),"data:",sh(f"run-as {P} cat files/penanda.txt").strip())
sys.exit(0 if any("99" in v for v in ver()) else 1)
