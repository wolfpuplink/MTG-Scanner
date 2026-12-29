// Wakes a user's phones when a friend did something they'd want to know. The message says nothing: the app looks up
// what's new and shows it itself, see News.kt.
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { setGlobalOptions } = require("firebase-functions/v2");
const { onDocumentCreated, onDocumentWritten } = require("firebase-functions/v2/firestore");

initializeApp();
// Two at most, so that nothing that goes wrong can run up a bill.
setGlobalOptions({ region: "europe-west1", maxInstances: 2, memory: "256MiB", timeoutSeconds: 30 });

/** Replaced in tests. */
exports.sender = { send: (message) => getMessaging().sendEachForMulticast(message) };
Object.defineProperty(exports, "sender", { enumerable: false });

const MAX_PEOPLE = 10;
const MAX_PHONES = 20;
const GONE = ["messaging/registration-token-not-registered", "messaging/invalid-registration-token"];

async function wake(uids) {
  const db = getFirestore();
  const phones = (await Promise.all(
    uids.map((uid) => db.collection(`devices/${uid}/phones`).limit(MAX_PHONES).get()),
  )).flatMap((found) => found.docs).filter((phone) => typeof phone.get("token") === "string");
  if (phones.length === 0) return;
  const { responses } = await exports.sender.send({
    tokens: phones.map((phone) => phone.get("token")),
    data: { news: "1" },
    android: { priority: "high", collapseKey: "news", ttl: 24 * 60 * 60 * 1000 },
  });
  // Phones that no longer have the app.
  await Promise.all(responses.map((r, i) => (GONE.includes(r.error?.code) ? phones[i].ref.delete() : null)));
}

async function areFriends(a, b) {
  const pair = await getFirestore().doc(`friends/${[a, b].sort().join("_")}`).get();
  return pair.get("accepted") === true;
}

exports.friendRequest = onDocumentCreated("friends/{pair}", async (event) => {
  const { users = [], from } = event.data?.data() ?? {};
  await wake(users.filter((uid) => uid !== from));
});

// Also written when someone is asked again, so everyone invited is told to look. The app shows each invitation once.
exports.gameInvitation = onDocumentWritten("tables/{host}", async (event) => {
  const invited = event.data?.after?.data()?.invited;
  if (!Array.isArray(invited)) return;
  const { host } = event.params;
  const uids = invited.filter((uid) => typeof uid === "string" && uid && !uid.includes("/")).slice(0, MAX_PEOPLE);
  const friends = await Promise.all(uids.map((uid) => areFriends(host, uid)));
  await wake(uids.filter((_, i) => friends[i]));
});

const review = async (event) => {
  const { owner } = event.params;
  const [author] = event.data?.data()?.users ?? [];
  if (author !== owner) await wake([owner]);
};
exports.rating = onDocumentCreated("reviews/{owner}/ratings/{id}", review);
exports.comment = onDocumentCreated("reviews/{owner}/comments/{id}", review);
