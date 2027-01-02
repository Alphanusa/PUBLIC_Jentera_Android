# Jentera Android

Aplikasi HP untuk [Jentera](https://github.com/Alphanusa/PUBLIC_Jentera_BE): memantau sesi, server, dan tugas AI, menjawab permintaan izin, menerima notifikasi, mengambil alih terminal, mengelola file di server, mengatur skill AI, dan menghentikan semua AI. Ditulis dengan Kotlin dan Jetpack Compose, untuk Android 8.0 ke atas.

Aplikasi ini selalu tersambung ke server Jentera, jadi tidak ada mode lokal. Satu server Jentera dengan satu akun disebut **workspace**. Beberapa workspace bisa dipasang sekaligus, dan datanya tidak pernah dicampur.

Hal berikut dilakukan lewat Jentera di komputer: menambah atau mengubah server dan akun AI, mengatur aplikasi AI yang tersambung, menambah dan menghapus skill, dan mengubah pengaturan konfirmasi sudo.

## Menyambungkan ke Jentera

1. Isi alamat Jentera, yaitu nilai `PUBLIC_URL` di backend. Alamatnya harus `https` dengan sertifikat yang dipercaya Android. `http` hanya diterima untuk alamat di jaringan sendiri, misalnya `http://192.168.1.10:8080`, dan hanya cocok untuk percobaan.
2. Login di browser yang terbuka. Setelah itu browser kembali ke aplikasi lewat `jentera://auth`.
3. Izinkan notifikasi saat ditanya.

Izin tiap akun tetap diatur di penyedia login dan diperiksa backend. Layar aplikasi hanya menyembunyikan tombol yang tidak bisa dipakai.

## Notifikasi

Notifikasi memakai Web Push standar dengan kunci VAPID milik backend. Tidak ada project Firebase dan tidak ada `google-services.json` yang perlu diisi.

| HP | Jalur notifikasi |
|---|---|
| Dengan Google Play services | Aplikasi mendaftar langsung ke layanan push Google |
| Tanpa Google Play services | Aplikasi UnifiedPush yang terpasang, misalnya ntfy |
| Tanpa keduanya | Tidak ada notifikasi. Permintaan izin tetap muncul saat aplikasi dibuka |

Backend harus bisa membuka koneksi keluar ke `fcm.googleapis.com` atau ke server UnifiedPush itu. Isi notifikasi terenkripsi sampai ke HP dan tidak pernah memuat command.

## File

Buka **Lainnya**, lalu **File**, atau tombol **File** di halaman server. File dibuka lewat SFTP milik backend, sebagai user yang dipakai Jentera di server itu, dan butuh izin `session:control`.

- Ketuk folder untuk masuk, dan ketuk file untuk melihat atau mengeditnya. Yang bisa diedit adalah teks UTF-8 sampai 128 KB.
- Tekan lama untuk memilih beberapa file, lalu unduh, pindahkan, salin, atau hapus sekaligus.
- **Pindahkan** dan **Salin** bekerja seperti di pengelola file: buka folder tujuannya, lalu ketuk **Taruh di sini**.
- File yang diunduh masuk ke folder Download di HP. Folder belum bisa diunduh sekaligus.

Unggahan dan unduhan tetap jalan saat layar mati atau aplikasi lain dibuka, dengan satu notifikasi. Kalau koneksi putus, prosesnya dicoba lagi selama 10 menit dan dilanjutkan dari bagian terakhir. Android 15 ke atas menghentikan pekerjaan di latar belakang setelah 6 jam sehari. Setelah itu aplikasinya harus tetap terbuka.

## Limit akun AI

Buka **Lainnya**, lalu **Akun AI**. Setiap akun menampilkan limit 5 jam, 7 hari, dan limit khusus satu model: berapa persen terpakai dan kapan direset. Akun yang terakhir dicek lebih dari 10 menit lalu dicek ulang saat halaman dibuka, dan **Cek status** mengecek semuanya sekarang.

Persentasenya dihitung penyedia akun, termasuk pemakaian di luar Jentera. Akun API key tidak punya limit langganan.

## Hasil kerja agent

Commit, pull request, file, dan hasil tes yang dicatat agent tampil di detail tugas, dan di tombol **Hasil kerja** pada sesinya. Ketuk pull request untuk membukanya di browser, atau file untuk membukanya di aplikasi. Isinya menurut laporan agent sendiri, dan Jentera tidak memeriksanya.

Bagian ini butuh backend yang sudah mencatat hasil kerja, dan tidak tampil kalau agent tidak mencatat apa pun.

## Skill

Buka **Lainnya**, lalu **Skill**. Butuh izin `mcp:manage` dan backend yang sudah mengenal skill.

- Sakelar di setiap skill menonaktifkannya tanpa menghapus. Skill yang nonaktif tidak terlihat oleh AI mana pun.
- Ketuk skill untuk mengubah kegunaannya, siapa yang mendapatnya, dan isi setiap file teksnya.
- Usulan dari leader atau worker juga muncul di Dashboard dan **Permintaan izin**. Buka dulu untuk melihat baris yang berubah di setiap file, lalu setujui atau tolak. Yang disetujui persis isi yang tampil, walaupun AI mengubah usulannya setelah itu.

## Membangun

Butuh JDK 17 atau lebih baru dan Android SDK dengan platform 37.1. Gradle mengunduh sisanya.

```bash
./gradlew :core:test           # tes lapisan koneksi, tanpa HP
./gradlew :app:installDebug    # pasang ke HP atau emulator yang tersambung
./gradlew :app:assembleRelease # app/build/outputs/apk/release/app-release.apk
```

### Menandatangani rilis

Tanpa pengaturan, APK rilis ditandatangani dengan kunci debug di laptop yang membangunnya. Itu cukup untuk mencoba. Untuk dibagikan, buat satu kunci, simpan di luar repo, dan buat cadangannya. Android menolak pembaruan yang kuncinya berbeda.

```bash
keytool -genkeypair -v -keystore ~/jentera.jks -alias jentera -keyalg RSA -keysize 4096 -validity 10000
```

Lalu isi `~/.gradle/gradle.properties`, bukan file di repo ini:

```properties
jentera.keystore=/home/kamu/jentera.jks
jentera.keystore.password=...
jentera.key.alias=jentera
```

## Mencoba dengan Jentera di laptop

Cara ini tidak butuh server publik atau `https`. HP tersambung ke laptop lewat USB, dan `adb reverse` membuat `localhost` di HP mengarah ke laptop. Butuh `adb` dari [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools).

1. Jalankan backend tiruan dan web di laptop dengan mengikuti [README web](https://github.com/Alphanusa/PUBLIC_Jentera_FE#menjalankan-di-laptop), sampai `http://localhost:5173` terbuka di browser laptop dan servernya sudah ditambahkan.
2. Di HP, buka Setelan, Tentang ponsel, lalu ketuk Nomor build tujuh kali. Nyalakan **Proses debug USB** di Opsi developer.
3. Sambungkan kabel USB dan setujui permintaan debug di layar HP. `adb devices` harus menampilkan HP dengan status `device`.
4. Di laptop, pasang aplikasi dan teruskan port web dan penyedia login tiruan:

   ```bash
   adb install jentera-0.1.9.apk
   adb reverse tcp:5173 tcp:5173
   adb reverse tcp:9400 tcp:9400
   ```

5. Di aplikasi, isi alamat `http://localhost:5173`, lalu masuk sebagai `admin`. Peringatan "Alamat ini tidak memakai https" boleh diabaikan, karena datanya lewat kabel.

Ulangi kedua `adb reverse` setiap kali kabel dicabut atau HP dinyalakan ulang.

Lewat Wi-Fi, `make mock` tidak bisa dipakai karena alamat penyedia login tiruannya selalu `localhost`.

Notifikasi butuh langganan push yang alamatnya bisa dibuka backend. Emulator tanpa Google Play services memerlukan aplikasi UnifiedPush.

## Susunan kode

| Path | Isi |
|---|---|
| `core/` | Kotlin biasa tanpa Android: API, login, WebSocket, protokol terminal, dan tesnya |
| `app/.../AppModel.kt` | Workspace yang dibuka, navigasi, dan login |
| `app/.../Store.kt` | Penyimpanan terenkripsi |
| `app/.../Push.kt` | Pendaftaran dan tampilan notifikasi |
| `app/.../Transfers.kt` | Antrean unggahan dan unduhan, dan service yang menjaganya tetap jalan |
| `app/.../SessionTerminal.kt` | Terminal dan baris tombolnya |
| `app/.../*Screen*.kt` | Satu file untuk tiap kelompok layar |
| `app/.../Theme.kt`, `Components.kt`, `Labels.kt` | Token desain, komponen, dan istilah yang sama dengan web |

Bentuk data di `core/.../Model.kt` mengikuti `api/openapi.yaml`, dan `TerminalLink.kt` mengikuti `docs/websocket.md`, keduanya di repo backend.

## Keamanan

- Login memakai PKCE di browser sistem. Aplikasi tidak pernah melihat password.
- Token disimpan terenkripsi dengan kunci di Android Keystore, dan tidak ikut backup.
- Notifikasi hanya membuka permintaannya. Mengizinkan selalu lewat layar yang menampilkan command lengkap.
- Layar izin menolak sentuhan saat tertutup jendela aplikasi lain.
- Karakter tersembunyi di command dan audit ditulis sebagai kode.
- Link dari isi terminal tidak bisa dibuka.

## Lisensi pihak ketiga

Terminal memakai [termlib](https://github.com/connectbot/termlib) dari ConnectBot (Apache 2.0), yang memuat libvterm (MIT). Notifikasi memakai pustaka UnifiedPush (Apache 2.0). Font Plus Jakarta Sans dan Kode Mono memakai SIL Open Font License 1.1. Teks lengkapnya ada di `app/src/main/res/raw/licenses.txt` dan di Pengaturan, Lisensi.

---

# Vibe Code Starter Pack

Folder `.claude/` siap pakai untuk Claude Code. Isinya membuat Claude:

- menjawab singkat dan langsung ke inti (**caveman**),
- menulis kode sesedikit mungkin dan memakai ulang yang sudah ada (**ponytail**),
- menyusun jawaban yang gampang ditindaklanjuti (**i-have-adhd**),
- memakai peta repo sebelum menjelajah kode (**graphify**),
- tidak membaca file yang sama dua kali (**read-once**).

Semua skill dan script sudah ditanam di repo ini. Tidak perlu install plugin. Ketiga skill pertama otomatis aktif di setiap sesi, dan Claude selalu menjawab dalam Bahasa Indonesia.

## Isi

| Path | Isi |
|---|---|
| `.claude/skills/` | 24 skill: caveman (+15 turunannya), ponytail (+5), i-have-adhd, graphify |
| `.claude/agents/` | 3 subagent cavecrew dari caveman |
| `.claude/hooks/` | Hook milik starter pack: `session-start.sh`, `read-once-guard.sh` |
| `.claude/caveman-hooks/`, `.claude/ponytail-hooks/`, `.claude/read-once-hooks/` | Hook bawaan tiap skill |
| `.claude/settings.json` | Pendaftaran semua hook + setting default |
| `.claude/licenses/` | Lisensi tiap sumber |
| `CLAUDE.md` | Aturan cadangan kalau hook gagal |
| `scripts/sync-skills`, `scripts/sources.txt` | Update skill dari repo aslinya |
| `SOURCES.md` | Versi tiap sumber yang sedang ditanam |

## Syarat di laptop

| Program | Dipakai untuk | Kalau tidak ada |
|---|---|---|
| Git (Windows: Git for Windows, sudah termasuk Git Bash) | Semua hook bash | Hook tidak jalan |
| Node.js | Hook bawaan caveman dan ponytail | Tetap aktif lewat `session-start.sh`, tapi tanpa fitur ganti mode dan statusline |
| jq | read-once | Penahan baca ulang mati diam-diam |
| Python 3.10+ dan pipx | graphify | Peta repo tidak tersedia |

## Pasang sekali per laptop

```bash
# graphify (versi harus sama dengan SOURCES.md)
pipx install graphifyy==0.9.90

# jq
brew install jq            # macOS (macOS 15 ke atas sudah punya)
winget install jqlang.jq   # Windows
sudo apt install jq        # Ubuntu/Debian
```

Belum punya pipx? macOS: `brew install pipx`. Ubuntu: `sudo apt install pipx`. Windows: `python -m pip install --user pipx` lalu `python -m pipx ensurepath`.

## Pasang ke project

**Project baru:** buat repo dari starter pack ini. Di GitHub, buka repo ini lalu klik **Use this template**. Kalau tombolnya belum ada, owner repo bisa menyalakannya di Settings → General → Template repository.

**Project yang sudah ada:** salin ke root project:

1. Folder `.claude/` dan `scripts/`, plus file `SOURCES.md`.
2. Isi `CLAUDE.md`. Kalau project sudah punya CLAUDE.md, tempel di bagian paling atas.
3. Isi `.gitignore`.

Kalau project sudah punya `.claude/settings.json`, gabungkan isinya. Jangan ditimpa.

Buka Claude Code di project itu, lalu setujui saat diminta mempercayai folder. Ketik `/hooks` untuk memastikan hook sudah terdaftar.

## Pemakaian sehari-hari

| Ketik | Hasil |
|---|---|
| `/caveman`, `/ultracave` | Mode singkat, atau mode paling singkat |
| `stop caveman` | Matikan caveman di sesi ini |
| `/ponytail lite`, `/ponytail full`, `/ponytail ultra` | Ganti tingkat "malas nulis kode" |
| `stop ponytail` | Matikan ponytail di sesi ini |
| `stop adhd mode` | Matikan i-have-adhd di sesi ini |
| `/caveman-commit` | Pesan commit singkat |
| `/caveman-review` | Review perubahan, satu baris per temuan |
| `/ponytail-review` | Review perubahan: logika, keamanan, test, dan baris yang tidak perlu |
| `/ponytail-audit` | Audit seluruh repo: bug, celah keamanan, kode tanpa test, bagian yang bisa dihapus |
| `/ponytail-debt` | Daftar jalan pintas (`shortcut:`) yang sengaja ditunda |
| `/caveman-stats` | Pemakaian token di sesi ini |
| `/graphify .` | Bangun peta repo |

Di sesi baru setelah `stop ...`, skill otomatis aktif lagi.

## graphify

Paling terasa manfaatnya di repo besar (sekitar 100 file atau lebih) yang dikerjakan berkali-kali. Di project kecil boleh dilewati.

1. Di Claude Code, ketik `/graphify .` sekali. Kode dipetakan lokal tanpa biaya token. Dokumen, PDF, dan gambar dibaca lewat Claude, jadi makan token.
2. Supaya peta ikut diperbarui tiap commit, jalankan `graphify hook install` di terminal, sekali per clone. Perintah ini juga menambah satu baris di `.gitattributes`, dan baris itu boleh ikut di-commit.
3. Mulai sesi berikutnya, Claude otomatis mendapat ringkasan peta. Claude juga diingatkan memakai `graphify query` sebelum grep atau membaca file.

Folder `graphify-out/` tidak di-commit. Tiap laptop membangun petanya sendiri, jadi tidak ada konflik merge. Lihat komentar di `.gitignore` kalau repo kalian banyak dokumen.

## Cara kerja

| Kapan | Hook | Fungsi |
|---|---|---|
| Sesi mulai, resume, `/clear`, dan setelah compact | `hooks/session-start.sh` | Bahasa Indonesia, i-have-adhd, aturan gabungan, ringkasan graphify. Tanpa Node, ikut menyuntik caveman dan ponytail |
| | `caveman-hooks/caveman-activate.js` | Menyuntik skill caveman |
| | `ponytail-hooks/ponytail-activate.js` | Menyuntik skill ponytail level full. Peta bawaannya dimatikan (`PONYTAIL_MAP=0`) karena sudah ada graphify |
| Subagent mulai | hook subagent caveman dan ponytail | Subagent ikut aturan yang sama |
| Setiap prompt | mode tracker caveman dan ponytail | Mencatat ganti mode seperti `/ultracave` atau `stop caveman` |
| Sebelum Read | `hooks/read-once-guard.sh` | Menolak baca ulang file yang belum berubah. Kalau file berubah, Claude hanya diberi diff-nya. Catatan baca dipisah per subagent |
| Sebelum Read, Glob, Grep, Bash | `graphify hook-guard` | Mengingatkan Claude memakai peta, kalau peta ada |
| Setelah compact | `read-once-hooks/compact.sh` | Mengosongkan catatan baca, karena isi file sudah hilang dari context |
| Sesi selesai | `caveman-stats.js --record` | Mencatat statistik token |

## Update skill

1. Ubah versi di `scripts/sources.txt`. Pakai tag, branch, atau commit SHA.
2. Jalankan `bash scripts/sync-skills`. Hanya butuh bash dan git.
3. Kalau versi graphify berubah, script otomatis menyamakan baris `pipx install` di README ini. Minta tim menjalankan `pipx install --force graphifyy==<versi baru>`.
4. Cek perubahan dengan `git diff`, lalu commit.

Script hanya menghapus dan menulis ulang path yang tercatat di `.claude/.vendored`, jadi file milik project sendiri di `.claude/` aman.

## Catatan

- **Statusline:** di sesi pertama, caveman dan ponytail masing-masing menawarkan badge statusline. Claude Code hanya bisa memakai satu statusline, jadi pilih salah satu atau tolak dua-duanya. Tawarannya tidak diulang.
- **Yang sengaja tidak ditanam:** skill caveman untuk Caveman Cloud (`caveman-setup`, `caveman-discover`, `caveman-learn`, `caveman-manage`, `caveman-optimize`, `caveman-evidence-review`). Semuanya butuh layanan berbayar, dan `caveman-setup` mengalihkan request LLM repo ke gateway mereka. Hook always-on bawaan i-have-adhd juga tidak dipakai, karena perannya sudah diambil `session-start.sh`.
- **Sesi headless** (`claude -p`, Agent SDK): caveman sengaja tidak aktif di sesi ini, sesuai aturan bawaannya.
- **Lisensi:** caveman dan graphify memakai Apache-2.0. ponytail, i-have-adhd, dan read-once memakai MIT. Teks lengkapnya ada di `.claude/licenses/`, rinciannya di `SOURCES.md`.
