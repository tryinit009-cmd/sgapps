# Panduan Build & Update Otomatis APK di GitHub

Proyek ini sudah dilengkapi workflow **GitHub Actions** (`.github/workflows/build-apk.yml`) dan pengecek pembaruan otomatis di dalam aplikasi (`GitHubUpdateChecker.kt`).

## 1. Hubungkan Aplikasi ke Repositori GitHub Anda
Buka `app/src/main/java/com/example/AppConfig.kt`, lalu isi:

```kotlin
const val GITHUB_OWNER: String = "username-github-anda"
const val GITHUB_REPO: String = "nama-repo-anda"
```

Setelah di-push ke GitHub, aplikasi akan otomatis mengecek rilis terbaru dari:
`https://api.github.com/repos/{GITHUB_OWNER}/{GITHUB_REPO}/releases/latest`

## 2. Signing Konsisten (Wajib agar Update Bisa Menimpa Versi Lama)
Supaya APK baru bisa langsung dipasang di atas APK lama tanpa uninstall:

1. Buat keystore release sekali saja di komputer Anda (atau pakai yang sudah ada):
   ```bash
   keytool -genkeypair -v -keystore my-upload-key.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Konversi keystore ke base64:
   - Linux/macOS: `base64 -w 0 my-upload-key.jks` (macOS: `base64 -i my-upload-key.jks | tr -d '\n'`)
   - Windows (PowerShell): `[Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks"))`
3. Di GitHub repo, buka **Settings → Secrets and variables → Actions → New repository secret**, lalu tambahkan:
   - `KEYSTORE_BASE64`: isi hasil base64
   - `STORE_PASSWORD`: password keystore Anda
   - `KEY_PASSWORD`: password alias `upload`

*(Jika secret belum diisi, GitHub Actions tetap berhasil membuat APK versi debug sebagai pengujian awal. Agar update debug juga konsisten, Anda bisa menyimpan `DEBUG_KEYSTORE_BASE64`.)*

## 3. Cara Merilis Versi Baru
- **Otomatis saat push** ke branch `main`/`master` (membuat tag `v1.0.<run_number>`).
- **Atau buat tag versi** khusus:
  ```bash
  git tag v1.1.0
  git push origin v1.1.0
  ```
- **Atau manual** dari tab **Actions → Build & Release APK → Run workflow**.

Setiap rilis baru otomatis mengunggah file `WebApp-vX.Y.Z.apk` ke **GitHub Releases**, dan pengguna aplikasi akan melihat dialog **Pembaruan Tersedia** untuk mengunduhnya.
