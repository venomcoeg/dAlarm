# Menyiapkan Firebase dAlarm (Bahasa Indonesia)

Panduan ini untuk pengurus RT yang memakai **proyek Firebase milik RT masing-masing**. Setiap RT sebaiknya memiliki proyek Firebase dan konfigurasi Android sendiri.

## 1. Buat proyek Firebase

1. Buka [Firebase Console](https://console.firebase.google.com/) dan buat proyek baru untuk RT Anda.
2. Tambahkan aplikasi Android dengan package name **`com.venomcoeg.dalarm`**.
3. Unduh **`google-services.json`**, lalu letakkan tepat di **`app/google-services.json`** pada proyek Android dAlarm.
4. Di Firebase Console → **Authentication** → **Sign-in method**, aktifkan **Email/Password**.
5. Di Firebase Console → **Firestore Database**, buat database Cloud Firestore dalam mode produksi. Aturan keamanan di repositori ini akan dipasang pada langkah deploy di bawah.
6. Pastikan **Firebase Cloud Messaging (FCM)** aktif pada proyek yang sama. Cloud Function menggunakan Firebase Admin SDK dan tidak memerlukan file service-account pribadi yang ditanam di aplikasi.

## 2. Pasang Firebase CLI dan pilih proyek

Pastikan Node.js 20 tersedia. Pasang Firebase CLI dan login:

```bash
npm install -g firebase-tools
firebase login
```

Masuk ke folder backend, salin contoh alias proyek, lalu ganti nilainya dengan **Project ID** dari Firebase Console:

```bash
cd firebase
cp .firebaserc.example .firebaserc
```

Edit `firebase/.firebaserc` dan ganti `ganti-dengan-project-id-firebase-rt-anda`. Alternatifnya, pilih proyek dengan:

```bash
firebase use --add
```

## 3. Instal dependency dan deploy aturan + function

Dari dalam folder `firebase/` jalankan:

```bash
npm --prefix functions install
firebase deploy --only firestore:rules,functions
```

Deploy pertama kali dapat meminta Anda mengaktifkan Cloud Functions/Cloud Build API atau memilih lokasi. Function berada di `us-central1` dan memakai runtime **Node.js 20**.

## 4. Peran warga dan pengurus RT

Warga harus mendaftar sebagai **`warga`**. Aturan Firestore sengaja mencegah warga mengubah perannya sendiri menjadi `pengurus_rt`.

Untuk menjadikan akun sebagai pengurus RT, buat/login-kan akun tersebut sebagai warga terlebih dahulu, lalu pengelola proyek yang dipercaya dapat mengubah `users/{uid}.role` menjadi `pengurus_rt` melalui Firebase Console atau Admin SDK. Pastikan `rtId` tetap benar. Perubahan lewat Console/Admin SDK adalah tindakan administratif dan tidak dibuka kepada aplikasi warga. Pembuatan profil pengurus langsung dari klien hanya diizinkan jika token Auth memiliki custom claim tepercaya `rt_manager` dan `rtId` yang sesuai.

Aturan juga memastikan warga hanya membaca laporan dengan `rtId` miliknya, laporan baru dibuat atas UID sendiri, dan laporan tidak bisa diedit. Pengurus RT dapat menghapus laporan pada RT-nya jika salah/spam.

## 5. Cara alarm dikirim

Saat dokumen baru ditulis ke `reports/{reportId}`, Cloud Function mengirim **FCM data-only** ke topic RT. Firebase Admin SDK menerima nama topic `rt_01`; FCM mengirimkannya pada topic `/topics/rt_01`. Pesan berisi data string seperti berikut (tidak ada field `notification`):

```json
{
  "id": "report-123",
  "kategori": "pencurian",
  "pelaporNama": "Warga Contoh",
  "nomorRumahBlok": "A-01",
  "rtId": "rt_01",
  "waktuKejadian": "21:15",
  "judulRingkas": "Pencurian: Motor",
  "detailIsi": "Motor hilang di depan rumah",
  "timestamp": "1766783700000"
}
```

Function menyetel `android.priority` ke `high` agar handler Android dapat dipanggil saat perangkat idle. Pengiriman nyata tetap tunduk pada kebijakan dan batasan Android/Google Play Services. Berikan izin notifikasi dan full-screen intent pada perangkat uji.

## Catatan keamanan

- Jangan memasukkan kredensial Admin SDK/service-account ke APK atau repositori publik.
- Jangan membuka Firestore ke `allow read, write: if true`.
- Pastikan `rtId` yang dipakai akun konsisten, misalnya `rt_01`.
- Android menerima payload FCM, tetapi hanya proyek backend RT yang dapat menerbitkan function tersebut.
