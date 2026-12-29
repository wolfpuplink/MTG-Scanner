// Needs Google's Firestore emulator: FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 GCLOUD_PROJECT=scrywolf-test npm test
const { test, beforeEach } = require("node:test");
const assert = require("node:assert");
const functions = require("./index.js");
const { getFirestore } = require("firebase-admin/firestore");

const db = getFirestore();
let woken;
let gone = [];

beforeEach(async () => {
  woken = [];
  gone = [];
  functions.sender.send = async (message) => {
    assert.deepStrictEqual(message.data, { news: "1" });
    woken.push(...message.tokens);
    return { responses: message.tokens.map((t) => (gone.includes(t) ? { error: { code: "messaging/registration-token-not-registered" } } : {})) };
  };
  for (const c of ["devices/ann/phones", "devices/bo/phones", "devices/cy/phones", "friends"]) {
    for (const d of (await db.collection(c).get()).docs) await d.ref.delete();
  }
  await db.doc("devices/ann/phones/1").set({ token: "ann1" });
  await db.doc("devices/ann/phones/2").set({ token: "ann2" });
  await db.doc("devices/bo/phones/1").set({ token: "bo1" });
  await db.doc("devices/cy/phones/1").set({ token: "cy1" });
  await db.doc("friends/ann_bo").set({ users: ["ann", "bo"], from: "ann", accepted: true });
  await db.doc("friends/ann_cy").set({ users: ["ann", "cy"], from: "ann", accepted: false });
});

const doc = (data) => ({ data: () => data });

test("who was asked to be friends is woken", async () => {
  await functions.friendRequest.run({ data: doc({ users: ["ann", "cy"], from: "ann" }), params: {} });
  assert.deepStrictEqual(woken, ["cy1"]);
});

test("only friends are woken for a game", async () => {
  await functions.gameInvitation.run({ data: { after: doc({ invited: ["bo", "cy", "x/y", 3] }) }, params: { host: "ann" } });
  assert.deepStrictEqual(woken, ["bo1"]);
  await functions.gameInvitation.run({ data: { after: doc(undefined) }, params: { host: "ann" } });
  assert.deepStrictEqual(woken, ["bo1"]);
});

test("the owner is woken on every phone, but not by themselves", async () => {
  await functions.comment.run({ data: doc({ users: ["ann"] }), params: { owner: "ann" } });
  assert.deepStrictEqual(woken, []);
  gone = ["ann1"];
  await functions.rating.run({ data: doc({ users: ["bo"] }), params: { owner: "ann" } });
  assert.deepStrictEqual(woken.sort(), ["ann1", "ann2"]);
  assert.deepStrictEqual((await db.collection("devices/ann/phones").get()).docs.map((d) => d.id), ["2"]);
});
