# dAlarm

## dAlarm v1.0 — Aplikasi Peringatan Darurat & Kepedulian Sosial Bermasyarakat

**dAlarm** adalah aplikasi peringatan darurat lingkungan RT/warga yang dirancang dengan **keamanan berlapis sebelum aktivasi** agar data warga tetap terlindungi dan respon pertolongan berjalan cepat.

### Nilai Sosial & Darurat Bermasyarakat
* **Fitur Minta Pertolongan (Alarm Darurat):** Dalam kondisi darurat, warga dapat mengirim sinyal bantuan dengan cepat sehingga **siapa pun yang sudah terdaftar di aplikasi dAlarm dapat langsung melihat notifikasi dan menuju ke lokasi** yang membutuhkan pertolongan.
* **Respon Cepat Tanpa Terhalang Kunci:** Layar alarm darurat (`AlarmActivity`) tetap dapat langsung aktif dan berbunyi saat dibutuhkan tanpa terhalang kunci aplikasi.

### Keamanan Berlapis Sebelum Aktivasi
1. **Anti-Clone (`SecurityGuard`):** Memverifikasi keaslian tanda tangan APK (fail-closed) dan mencegah aplikasi dijalankan dari ruang clone/dual-app.
2. **Validasi Identitas & Auto-Deteksi Wilayah (NIK):** Mempermudah pencocokan wilayah domisili warga secara otomatis.
3. **Verifikasi Wajah Ketat (CameraX + ML Kit Offline):** Pendaftaran wajib menggunakan kamera depan *live* berbingkai oval tanpa akses galeri. Sistem offline otomatis menolak foto jika wajah tertutup atau terdeteksi atribut seperti topi, kacamata, masker, cadar, maupun rokok.
4. **Token Per-Perangkat (`RegistrationTokenGuard` + `dAlarm Master`):** Setiap pendaftaran wajib disetujui Admin/Ketua RT menggunakan token yang terkunci ke ID perangkat masing-masing HP serta dibatasi kuota warga.
5. **Kunci Aplikasi Wajib (`AppLockManager`):** Setelah registrasi selesai, pengguna wajib mengaktifkan **PIN (hash SHA-256)** atau **Biometrik (Sidik Jari)** sebelum masuk ke beranda.

### Pembaruan Utama v1.0
* Penghapusan total fitur & tombol mode demo dari layar masuk agar tampilan bersih dan tanpa celah *bypass*.
* Pengamanan aturan **ProGuard/R8** untuk Firebase, CameraX, ML Kit offline, serta komponen keamanan inti.
* Konfigurasi **keystore release tetap** agar seluruh pembaruan versi berikutnya dapat langsung di-install timpa tanpa uninstall.

---

## Privasi & baterai

dAlarm tidak menjalankan background service/foreground service 24 jam, tidak melakukan polling, dan tidak memasang Firestore realtime listener. Saat aplikasi idle, pesan alarm mengandalkan FCM data-only berprioritas tinggi dari Google Play Services.

**Catatan pengiriman:** FCM priority high membantu, tetapi tidak menjamin waktu pengiriman. Izin notifikasi/full-screen intent, koneksi, kebijakan sistem operasi, dan pengaturan produsen HP tetap berpengaruh.

## Fitur utama

- Login dan registrasi warga melalui Firebase Authentication tanpa mode demo atau jalur pintas tanpa autentikasi.
- Profil warga dan laporan per-RT di Cloud Firestore.
- Lima kategori laporan: Pencurian, Pertolongan, Waspada, Kumpulan, dan Info.
- Riwayat laporan diambil satu kali dengan Firestore `get()` saat halaman dibuka atau warga meminta muat ulang.
- Verifikasi PIN lokal 4/6 digit menggunakan hash SHA-256 dan opsi AndroidX `BiometricPrompt`.
- Alarm Darurat/Waspada melalui FCM data-only, notification channel, dan Full-Screen Intent.
- Alarm layar penuh tidak meminta PIN agar peringatan tetangga tetap dapat langsung terlihat. Suara/getaran berhenti saat ditutup atau setelah **45 detik**.
- Onboarding izin notifikasi, layar terkunci, optimasi baterai, dan panduan Autostart sesuai merek HP.
- Halaman **Tentang Developer** read-only menampilkan kredit resmi dan tautan profil GitHub `venomcoeg`.
- Cloud Function v2 mengirim laporan baru ke topic FCM RT. Firestore Rules membatasi akses berdasarkan akun dan `rtId`.
- Crosscheck warga baru dari dAlarm Master melalui share pengumuman (`[WARGA BARU dAlarm]`), deep link `dalarm://warga-baru`, Firestore `warga_baru`, atau FCM data-only. Notifikasi santai "Apakah benar di lingkungan Anda ada warga baru?" membuka popup Nama, Alamat/Keterangan Rumah, dan RT/Wilayah dengan pilihan **Ya, Benar Kenal** atau **Tidak Kenal / Perlu Dicek**.

## Cuplikan proyek

```text
app/                         Aplikasi Android Kotlin
firebase/firestore.rules     Aturan akses Firestore
firebase/functions/          Cloud Function FCM data-only
firebase/SETUP_FIREBASE.md   Panduan Firebase Bahasa Indonesia
.github/workflows/           Build APK debug otomatis
```

## Fork dan mulai memakai Firebase RT Anda

1. Fork repository ini, lalu clone fork Anda:
   ```bash
   git clone https://github.com/<akun-anda>/dAlarm.git
   cd dAlarm
   ```
2. Buat proyek Firebase untuk RT Anda. Daftarkan aplikasi Android dengan package **`com.venomcoeg.dalarm`**, aktifkan Email/Password Authentication, Firestore, dan FCM.
3. Unduh `google-services.json` dari Firebase Console dan simpan sebagai:
   ```text
   app/google-services.json
   ```
   File ini tidak dilacak Git. `app/google-services.example.json` hanya contoh struktur—ganti dengan file proyek Firebase Anda yang sebenarnya.
4. Deploy Firestore Rules dan Cloud Function dari folder `firebase/`. Langkah lengkap ada di **[firebase/SETUP_FIREBASE.md](firebase/SETUP_FIREBASE.md)**.
5. Pengurus RT tidak dapat menaikkan peran akunnya sendiri. Daftarkan akun sebagai warga, lalu admin proyek yang tepercaya menetapkan `role: "pengurus_rt"` setelah verifikasi.

Backend mengirim **data-only FCM** dengan Android `priority: high` ke topic RT, misalnya `rt_01`. Firebase Admin SDK memakai nama topic `rt_01` (pada protokol FCM ditujukan ke `/topics/rt_01`). Jangan menambahkan payload `notification` biasa untuk jalur AlarmActivity.

## Branding logo

Logo resmi dAlarm tersedia di `app/src/main/res/drawable/logo_dalarm.png` dan sudah dipakai oleh launcher/adaptive icon serta layar Login, Registrasi, Beranda, Alarm, dan About. Untuk memperbarui artwork, ganti file PNG pada path yang sama agar referensi `@drawable/logo_dalarm` tetap berlaku.

## Build APK

### Lokal — Debug

Gunakan JDK 17 dan Android SDK 35:

```bash
./gradlew assembleDebug
```

APK debug dibuat di:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Lokal — Release Bertanda Tangan

Build release menggunakan `signingConfigs.release` yang membaca file `keystore.properties` di root proyek. File tersebut, `*.jks`, dan `*.keystore` tidak dilacak Git.

```properties
storeFile=/path/ke/keystore-release.jks
storePassword=<PASSWORD_KEYSTORE>
keyAlias=<ALIAS>
keyPassword=<PASSWORD_KEY>
```

```bash
./gradlew assembleRelease
```

APK release dibuat di:

```text
app/build/outputs/apk/release/app-release.apk
```

Fingerprint SHA-256 sertifikat release di-whitelist di `SecurityGuard` agar build release lolos pemeriksaan integritas. Jangan membagikan file keystore maupun password-nya.

### GitHub Actions

Workflow `.github/workflows/build-apk.yml` berjalan saat push ke branch `main` atau melalui `workflow_dispatch`. Artifact yang dihasilkan bernama **`dAlarm-debug-apk`**.

## Audio opsional

Nama audio alarm dan fallback nada bawaan perangkat dijelaskan di `app/src/main/res/raw/readme_audio.md`. Tambahkan file audio dengan nama huruf kecil yang disebutkan di sana.

## Lisensi dan atribusi

Proyek ini menggunakan **Apache-2.0 License**. Baca [`LICENSE`](LICENSE) dan [`NOTICE`](NOTICE) sebelum mendistribusikan atau membuat turunan. Pertahankan copyright, NOTICE, serta atribusi pengembang asli **Arya Cell (venomcoeg)** pada source dan halaman About Developer; jangan menghapus atau mengganti kredit asli.

- Developer: **Arya Cell (venomcoeg)**
- GitHub: <https://github.com/venomcoeg>
- Aplikasi: **dAlarm — Layanan Masyarakat & Alarm Warga RT**
