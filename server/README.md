# Setup Push Notifikasi (chat & panggilan)

## 1. google-services.json
Firebase Console → project `hearde-87636` → Project settings → tambah Android app dengan package `com.jft.id`. Download `google-services.json`, lalu:
- Lokal: taruh di `android/app/google-services.json`
- CI: simpan isinya sebagai secret GitHub `GOOGLE_SERVICES_JSON`

## 2. Deploy Cloud Functions
    cd server/functions
    npm install
    firebase deploy --only functions

Function yang dibuat:
- `onChatPush` : kirim notif saat ada `pushQueue/{id}` baru
- `onCallPush` : kirim notif panggilan saat ada `callInbox/{uid}/{callId}` baru

Kalau project Functions sudah ada, salin dua fungsi itu ke `index.js` yang ada.

## 3. Rules Realtime Database
Tambahkan/pastikan aturan ini (gabung dengan rules yang sudah ada):

    "pushQueue": {
      "$id": {
        ".write": "auth != null",
        ".read": false
      }
    }

Dan pastikan user boleh menulis token miliknya sendiri:

    "users": {
      "$uid": {
        ".write": "auth != null && auth.uid === $uid"
      }
    }

## 4. Catatan
- Notif panggilan pakai full-screen intent. Di Android 14+ user perlu mengizinkan sekali (app akan membuka pengaturannya).
- Isi pesan (preview) ikut dikirim lewat FCM. Kalau mau privat, kosongkan `body` di `queuePush`.
- `pushQueue` dihapus otomatis setelah dikirim.

## 5. Aturan untuk panggilan (wajib agar pop-up panggilan muncul)
Pastikan aturan Realtime Database mengizinkan user membaca inbox panggilannya sendiri dan status panggilan:

    "callInbox": {
      "$uid": {
        ".read": "auth != null && auth.uid === $uid",
        "$callId": { ".write": "auth != null" }
      }
    },
    "calls": {
      "$callId": {
        ".read": "auth != null",
        ".write": "auth != null"
      }
    }

Gabungkan dengan aturan yang sudah ada. Kalau ada error "Gagal memantau panggilan masuk", biasanya aturan `callInbox` belum sesuai.

## 6. Aturan untuk notif umum (notifInbox)
App Android membaca dan menghapus salinan notif di `notifInbox/{uid}` supaya notif tetap muncul saat app di background. Tambahkan:

    "notifInbox": {
      "$uid": {
        ".read": "auth != null && auth.uid === $uid",
        "$id": { ".write": "auth != null" }
      }
    }

Gabungkan dengan aturan yang sudah ada. Pastikan `users/{uid}/settings` dan `groups/{gid}/name` bisa dibaca user yang login.

## 7. Overlay pesan dari admin
Admin bisa mengirim pesan overlay (pop-up di tengah layar, hanya bisa ditutup dengan tombol Oke) ke user tertentu. Pesan disimpan di `users/{uid}/overlays/{id}`:
- Admin menulis ke `users/{uid}/overlays` (aturan yang sama dengan admin menulis `users/{uid}/frozen` dan `titles`).
- User membaca node miliknya sendiri dan menghapusnya saat menekan Oke (sudah tercakup oleh `users/$uid` `.write` untuk `auth.uid === $uid`).

Tidak perlu Cloud Function baru. Jika admin gagal mengirim dengan error permission, periksa aturan admin untuk `users/$uid` di Realtime Database, sama seperti untuk `frozen`.

### Overlay di atas aplikasi lain (SYSTEM_ALERT_WINDOW)
- User harus mengizinkan "Tampil di atas aplikasi lain" lewat Pengaturan → Izin → Tampil di atas aplikasi. App akan membuka halaman izin sistem.
- Saat app ditutup, admin menulis juga ke `notifInbox/{uid}` dengan `kind: "overlay"`. ChatPoller (native) membaca entri itu dan menampilkan pop-up di atas app lain. Tombol Oke menghapus `users/{uid}/overlays/{id}`.
- Saat app sedang dibuka, pop-up ditampilkan oleh web, bukan native.
- Tanpa izin overlay, user mendapat notifikasi biasa. Pesan tetap muncul di dalam app saat dibuka.

### Isi overlay (HTML)
- Admin bisa menulis HTML sederhana di kotak Kirim HTML (Overlay). Script, iframe, tag style, form, dan atribut on* dibuang saat tampil di web.
- Di overlay native (di atas app lain) hanya format dasar yang ditampilkan: bold, italic, br, link, dan warna. Layout HTML penuh hanya tampil di dalam app.
- Admin → Kelola User: ketuk nama user untuk membuka dialog aksi (Ban/Unban, Kirim Notif, Kirim HTML, Title, Premium, Bekukan, Hapus User).
