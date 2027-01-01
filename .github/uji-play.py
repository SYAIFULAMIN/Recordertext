import subprocess,time,re,sys
import xml.etree.ElementTree as ET
P='com.syaifulamin.sekalitake'
def sh(*a,b=False):
  r=subprocess.run(['adb','shell',*a],capture_output=True);return r.stdout if b else r.stdout.decode(errors='ignore')
def nodes():
  sh('rm -f /sdcard/u.xml');sh('uiautomator dump /sdcard/u.xml');x=sh('cat /sdcard/u.xml')
  try:t=ET.fromstring(x[x.index('<'):])
  except Exception:return []
  return [(n.get('text') or '',n.get('content-desc') or '',n.get('class'),list(map(int,re.findall(r'\d+',n.get('bounds'))))) for n in t.iter('node')]
def find(s,exact=True,t=25):
  end=time.time()+t
  while time.time()<end:
    for n in nodes():
      if any((v==s) if exact else (s in v) for v in n[:2]):return n
    time.sleep(.5)
  shot('gagal');print('TIDAK ADA:',s,[n[:2] for n in nodes() if n[0] or n[1]]);sys.exit(1)
def tapn(n):
  b=n[3];sh('input','tap',str((b[0]+b[2])//2),str((b[1]+b[3])//2));time.sleep(1.2)
def tap(s,**k):print('ketuk',s,flush=True);tapn(find(s,**k))
def shot(n):open(f'hasil/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def key(k):sh('input','keyevent',k)
for p in('CAMERA','RECORD_AUDIO'):sh('pm','grant',P,'android.permission.'+p)
sh('settings put global sysui_demo_allowed 1')
for c in('enter','clock -e hhmm 0900','network -e wifi show -e level 4 -e fully true','network -e mobile hide','battery -e level 100 -e plugged false','notifications -e visible false'):sh('am broadcast -a com.android.systemui.demo -e command '+c)
sh('am','start','-W','-n',P+'/com.example.MainActivity');time.sleep(4);shot('01_studio')
print([n[:2] for n in nodes() if n[0] or n[1]])
tap('Pengaturan teleprompter');time.sleep(1);shot('02_atur')
for _ in range(4):sh('input swipe 540 1900 540 700 300')
time.sleep(1);find('SekaliTake 1.10.0');shot('03_versi')
assert not any(n[0]=='Periksa update' for n in nodes()),'tombol update masih ada'
tap('Tentang aplikasi');find('Kebijakan privasi');shot('04_tentang');tap('Tutup');key('KEYCODE_BACK');time.sleep(1)
# rekam suara
tap('Coba Contoh');time.sleep(1);shot('05_contoh')
tap('Mulai merekam');time.sleep(10);shot('06_merekam')
N=[n for n in nodes() if n[0] or n[1]];print('saat merekam',[n[:2] for n in N])
sel=[n for n in N if any(w in n[1] for w in('Selesai','Berhenti','Hentikan','Stop','Simpan rekaman'))] or [n for n in N if 'Selesai' in n[0]]
tapn(sel[0]);time.sleep(3);shot('07_selesai')
tap('Riwayat');time.sleep(5);shot('08_riwayat');print([n[:2] for n in nodes() if n[0] or n[1]])
tap('Pembukaan Podcast Harian');time.sleep(3);shot('08b_pemutar');P2=[n[:2] for n in nodes() if n[0] or n[1]];print('pemutar',P2)
for w in('Equalizer','Atur suara'):
  if any(w in a+b for a,b in P2):tap(w,exact=False);time.sleep(2);shot('08c_equalizer');key('KEYCODE_BACK');time.sleep(1);break
key('KEYCODE_BACK');time.sleep(1)
tap('Video');tap('Buat video');find('Judul')
shot('09_buat');tap('Bagi naskah');find('Rekam bagian 1');shot('10_bagian')
tap('Rekam bagian 1');time.sleep(5);shot('11_kamera')
for i in range(4):
  key('KEYCODE_VOLUME_UP');time.sleep(9);shot(f'12_rekam{i}');key('KEYCODE_VOLUME_UP');time.sleep(4)
shot('13_akhir');key('KEYCODE_BACK');time.sleep(2);shot('14_proyek');print([x[:2] for x in nodes() if x[0] or x[1]])
tap('Sedang');tap('Gabungkan jadi satu video');find('Tersimpan di Galeri',exact=False,t=120);shot('15_gabung')
key('KEYCODE_BACK');time.sleep(1);tap('Riwayat');tap('Video jadi');time.sleep(1);shot('16_video_jadi')
tap('Pembukaan Podcast Harian',exact=False);time.sleep(3);shot('17_putar_video');key('KEYCODE_BACK');time.sleep(1)
tap('Video');time.sleep(1);shot('20_daftar');
if any(n[0]=='Rekam bagian 1' or n[1]=='Hapus proyek video' for n in nodes()):key('KEYCODE_BACK');time.sleep(1)
shot('20_daftar');tap('Impor video');time.sleep(5);shot('21_pemilih')
v=[n for n in nodes() if re.match(r'(Video|Media|Photo) taken',n[1])]
print('pilihan',[n[1] for n in v]);tapn(v[-1]);find('Judul');shot('22_naskah');tap('Bagi naskah')
tap('Isi suara bagian 1');find('Suara mulai di 0:00');time.sleep(2);shot('23_siap')
for i in range(3):
  tap('Rekam suara');time.sleep(5);shot(f'24_rekam{i}');tap('Selesai');time.sleep(3)
shot('25_sesudah');print([x[:2] for x in nodes() if x[0] or x[1]])
tap('Tutup isi suara');time.sleep(1)
while True:
  x=[n for n in nodes() if n[0].startswith('Isi suara bagian')]
  if not x:break
  b=int(x[0][0].split()[-1]);tap(f'Ubah bagian {b}');time.sleep(1);tap('Hapus bagian');time.sleep(1)
shot('26_proyek');tap('Putar dengan suara baru');time.sleep(4);shot('27_pratinjau');tap('Tutup')
tap('Pelankan');tap('Sedang');tap('Simpan video');find('Tersimpan di Galeri',exact=False,t=90);shot('28_simpan')
print('SEMUA LANGKAH LULUS')
