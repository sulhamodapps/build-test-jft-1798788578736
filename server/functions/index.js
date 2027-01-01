/**
 * Cloud Functions untuk push notifikasi native (chat & panggilan).
 * Deploy: cd server/functions && npm install && firebase deploy --only functions
 */
const { onValueCreated } = require("firebase-functions/v2/database");
const { initializeApp } = require("firebase-admin/app");
const { getDatabase } = require("firebase-admin/database");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();
const INSTANCE = "hearde-87636-default-rtdb";

// Ambil semua token FCM milik user: users/{uid}/fcmTokens/{key} = token
async function tokensOf(uid) {
  const snap = await getDatabase().ref(`users/${uid}/fcmTokens`).get();
  if (!snap.exists()) return [];
  return Object.entries(snap.val()).map(([key, token]) => ({ key, token }));
}

// Kirim ke semua perangkat user, lalu hapus token yang sudah mati
async function sendToUser(uid, message) {
  const entries = await tokensOf(uid);
  if (!entries.length) return;
  const res = await getMessaging().sendEachForMulticast({
    ...message,
    tokens: entries.map(e => e.token),
  });
  const dead = [];
  res.responses.forEach((r, i) => {
    const code = r.error && r.error.code;
    if (code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token") {
      dead.push(entries[i].key);
    }
  });
  await Promise.all(dead.map(k => getDatabase().ref(`users/${uid}/fcmTokens/${k}`).remove()));
}

async function nameOf(uid) {
  const p = (await getDatabase().ref(`users/${uid}`).get()).val() || {};
  return String(p.displayName || p.username || "Seseorang");
}

// Chat: client menulis antrean di pushQueue/{id} setiap ada pesan baru
exports.onChatPush = onValueCreated({ ref: "/pushQueue/{id}", instance: INSTANCE }, async event => {
  const job = event.data.val() || {};
  const kind = String(job.kind || "chat"); // "chat" | "invite"
  const recips = Object.keys(job.to || {}).filter(u => u !== job.from);
  await Promise.all(recips.map(async uid => {
    if (kind === "invite") {
      // undangan hanya dikirim kalau user mengaktifkan "Notifikasi Undangan Catur"
      const on = (await getDatabase().ref(`users/${uid}/settings/notifUndangan`).get()).val();
      if (on !== true) return;
    }
    return sendToUser(uid, {
      data: {
        type: kind,
        title: String(job.title || "Pesan baru"),
        body: String(job.body || ""),
        tag: String(job.tag || "chat"),
      },
      android: { priority: "high", ttl: 60 * 60 * 1000 },
    });
  }));
  await event.data.ref.remove();
});

// Panggilan: client sudah menulis callInbox/{uid}/{callId} saat menelpon
exports.onCallPush = onValueCreated({ ref: "/callInbox/{uid}/{callId}", instance: INSTANCE }, async event => {
  const { uid, callId } = event.params;
  const inv = event.data.val() || {};
  await sendToUser(uid, {
    data: {
      type: "call",
      callId: String(callId),
      name: await nameOf(inv.from),
      video: inv.video ? "1" : "0",
    },
    android: { priority: "high", ttl: 60 * 1000 },
  });
});
