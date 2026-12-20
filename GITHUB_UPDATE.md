# Panduan Build & Update Otomatis APK di GitHub (100% Cloud)

Repositori yang sudah terhubung di `app/src/main/java/com/example/AppConfig.kt`:
- `GITHUB_OWNER`: `tryinit009-cmd`
- `GITHUB_REPO`: `sgapps`

Anda **tidak perlu laptop**, cukup gunakan browser di HP/tablet.

## 1. Kirim Proyek ke GitHub
Dari Google AI Studio, kirim proyek ini ke repositori `https://github.com/tryinit009-cmd/sgapps` lewat menu **Settings → GitHub**.

## 2. Buat Signing Keystore 100% di Cloud (Sekali Saja)
Supaya setiap APK baru bisa langsung dipasang menimpa versi lama tanpa uninstall:

1. Di GitHub repo, buka **Settings → General → Danger Zone → Change repository visibility**, lalu ubah sementara ke **Private** *(workflow otomatis menolak berjalan di repo Public agar kunci Anda tetap aman)*.
2. Buka tab **Actions → Generate Signing Keystore (Cloud) → Run workflow**.
3. Setelah selesai, unduh artifact **`keystore-secrets-TEMP`** dari halaman run tersebut dan buka file `github-secrets.txt`.
4. Buka **Settings → Secrets and variables → Actions → New repository secret**, lalu masukkan 3 secret sesuai isi file:
   - `KEYSTORE_BASE64`
   - `STORE_PASSWORD`
   - `KEY_PASSWORD`
5. **Hapus artifact `keystore-secrets-TEMP`** segera setelah ketiga secret tersimpan.
6. Kembalikan visibilitas repo ke **Public** agar aplikasi di HP bisa mengecek & mengunduh update dari GitHub Releases tanpa token.

## 3. Build & Update Otomatis
Setelah selesai, semuanya berjalan otomatis di cloud:
- Setiap Anda push perubahan ke branch `main`/`master` atau membuat tag versi (misalnya `v1.1.0`), **Build & Release APK** otomatis membuat APK rilis bertanda tangan dan menerbitkannya di **GitHub Releases**.
- Anda juga bisa memicu build manual dari browser lewat tab **Actions → Build & Release APK → Run workflow**.
- Saat pengguna membuka aplikasi, dialog **Pembaruan Tersedia** akan muncul otomatis jika ada rilis baru.
