# dAlarm

**dAlarm** adalah aplikasi Android native Kotlin untuk layanan masyarakat dan alarm warga RT. Proyek open-source ini membantu warga berbagi laporan lingkungan dan menerima peringatan darurat dengan arsitektur event-driven yang hemat baterai.

> **Privasi & baterai:** dAlarm tidak menjalankan background service/foreground service 24 jam, tidak melakukan polling, dan tidak memasang Firestore realtime listener. Saat aplikasi idle, pesan alarm mengandalkan FCM data-only berprioritas tinggi dari Google Play Services.

## Fitur

- Login dan registrasi warga melalui Firebase Authentication, dengan mode demo lokal untuk uji awal.
- Profil warga dan laporan per-RT di Cloud Firestore, dengan fallback demo lokal.
- Lima kategori laporan: Pencurian, Pertolongan, Waspada, Kumpulan, dan Info.
- Riwayat laporan diambil satu kali dengan Firestore `get()` saat halaman dibuka atau warga meminta muat ulang.
- Verifikasi PIN lokal 4/6 digit menggunakan hash SHA-256 dan opsi AndroidX `BiometricPrompt`.
- Alarm Darurat/Waspada melalui FCM data-only, notification channel, dan Full-Screen Intent.
- Alarm layar penuh tidak meminta PIN agar peringatan tetangga tetap dapat langsung terlihat. Suara/getaran berhenti saat ditutup atau setelah **45 detik**.
- Onboarding izin notifikasi, layar terkunci, optimasi baterai, dan panduan Autostart sesuai merek HP.
- Halaman **Tentang Developer** read-only menampilkan kredit resmi dan tautan profil GitHub `venomcoeg`.
- Cloud Function v2 mengirim laporan baru ke topic FCM RT. Firestore Rules membatasi akses berdasarkan akun dan `rtId`.

**Catatan pengiriman:** FCM priority high membantu, tetapi tidak menjamin waktu pengiriman. Izin notifikasi/full-screen intent, koneksi, kebijakan sistem operasi, dan pengaturan produsen HP tetap berpengaruh.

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

### Lokal

Gunakan JDK 17 dan Android SDK 35:

```bash
./gradlew assembleDebug
```

APK debug dibuat di:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### GitHub Actions

Workflow `.github/workflows/build-apk.yml` berjalan saat push ke branch `main` atau melalui `workflow_dispatch`. Artifact yang dihasilkan bernama **`dAlarm-debug-apk`**.

## Audio opsional

Nama audio alarm dan fallback nada bawaan perangkat dijelaskan di `app/src/main/res/raw/readme_audio.md`. Tambahkan file audio dengan nama huruf kecil yang disebutkan di sana.

## Lisensi dan atribusi

Proyek ini menggunakan **Apache-2.0 License**. Baca [`LICENSE`](LICENSE) dan [`NOTICE`](NOTICE) sebelum mendistribusikan atau membuat turunan. Pertahankan copyright, NOTICE, serta atribusi pengembang asli **Arya Cell (venomcoeg)** pada source dan halaman About Developer; jangan menghapus atau mengganti kredit asli.

- Developer: **Arya Cell (venomcoeg)**
- GitHub: <https://github.com/venomcoeg>
- Aplikasi: **dAlarm — Layanan Masyarakat & Alarm Warga RT**
