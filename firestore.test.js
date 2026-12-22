const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_01";
const BOB_UID = "bob_uid_02";
const CAROL_UID = "carol_uid_03";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

const past = () => new Date(Date.now() - 2000);
const future = () => new Date(Date.now() + 60000);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users are denied all collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("public_profiles").get());
  await assertFails(db.collection("conversations").get());
  await assertFails(db.collection("statuses").get());
  await assertFails(db.collection("calls").get());
  await assertFails(db.collection("reports").get());
});

test("Private user profile PII is strictly owner-only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = past();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      phoneNumber: "+15550101",
      about: "Available on MeshLink",
      handle: "alice",
      publicKey: "BASE64KEY",
      safetyNumber: "12345 67890",
      relayConsent: false,
      showLastSeen: true,
      readReceiptsEnabled: true,
      discoverable: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Partial update allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      about: "Offline mesh ready",
      relayConsent: true,
      updatedAt: past(),
    })
  );

  // Reject future timestamp & ghost field & @DocumentId id field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      updatedAt: future(),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: past(),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).get()
  );
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      id: BOB_UID,
      userId: BOB_UID,
      displayName: "Bob",
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Public profiles allow discovery query without leaking private PII", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = past();

  await assertSucceeds(
    aliceDb.collection("public_profiles").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      about: "Mesh peer",
      handle: "alice",
      publicKey: "PUBKEY",
      safetyNumber: "11111 22222",
      discoverable: true,
      onlineStatus: true,
      lastSeen: ts,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Discoverable query matches Kotlin repository
  await assertSucceeds(
    bobDb.collection("public_profiles").where("discoverable", "==", true).get()
  );
  // Unfiltered query rejected
  await assertFails(bobDb.collection("public_profiles").get());
  // Email field rejected
  await assertFails(
    bobDb.collection("public_profiles").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      email: "bob@example.com",
      discoverable: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Conversations and messages enforce memberUids isolation and query filters", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = past();

  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_ab").set({
      ownerId: ALICE_UID,
      title: "Alice & Bob",
      groupChat: false,
      memberUids: [ALICE_UID, BOB_UID],
      lastMessageText: "Hey!",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: ts,
      typingUserIds: [],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Member query succeeds; unfiltered query fails; outsider denied
  await assertSucceeds(
    bobDb.collection("conversations").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(bobDb.collection("conversations").get());
  await assertFails(carolDb.collection("conversations").doc("conv_ab").get());

  // Message create + read + react + edit
  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_ab").collection("messages").doc("msg_1").set({
      conversationId: "conv_ab",
      senderId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      body: "Encrypted hello",
      encryptedPayload: "ML1:CIPHERTEXT",
      messageType: "TEXT",
      transport: "CLOUD",
      status: "SENT",
      forwarded: false,
      edited: false,
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Member filtered list succeeds
  await assertSucceeds(
    bobDb.collection("conversations").doc("conv_ab").collection("messages")
      .where("memberUids", "array-contains", BOB_UID).get()
  );
  // Bob can mark read & react, cannot edit body
  await assertSucceeds(
    bobDb.collection("conversations").doc("conv_ab").collection("messages").doc("msg_1").update({
      status: "READ",
      reactionSummary: "👍:1",
      updatedAt: past(),
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc("conv_ab").collection("messages").doc("msg_1").update({
      body: "Tampered",
      edited: true,
      updatedAt: past(),
    })
  );
  // Carol cannot read message
  await assertFails(
    carolDb.collection("conversations").doc("conv_ab").collection("messages").doc("msg_1").get()
  );
  // Sender can edit
  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_ab").collection("messages").doc("msg_1").update({
      body: "Edited hello",
      edited: true,
      updatedAt: past(),
    })
  );
});

test("Statuses, calls (terminal locking), blocked users, and reports", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = past();

  // Status
  await assertSucceeds(
    aliceDb.collection("statuses").doc("st_1").set({
      userId: ALICE_UID,
      authorName: "Alice",
      viewerUids: [ALICE_UID, BOB_UID],
      textContent: "Testing offline mesh!",
      bgColorHex: "#0B6B5A",
      createdAt: ts,
      expiresAt: new Date(Date.now() + 86400000),
    })
  );
  await assertSucceeds(
    bobDb.collection("statuses").where("viewerUids", "array-contains", BOB_UID).get()
  );
  await assertFails(carolDb.collection("statuses").doc("st_1").get());

  // Call signaling & terminal lock
  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").set({
      callerId: ALICE_UID,
      calleeId: BOB_UID,
      memberUids: [ALICE_UID, BOB_UID],
      callerName: "Alice",
      callType: "AUDIO",
      callState: "RINGING",
      durationSec: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    bobDb.collection("calls").doc("call_1").update({
      callState: "ENDED",
      durationSec: 42,
      updatedAt: past(),
    })
  );
  // Terminal state lock rejects further updates
  await assertFails(
    aliceDb.collection("calls").doc("call_1").update({
      callState: "ACCEPTED",
      updatedAt: past(),
    })
  );

  // Blocked users (owner-only)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("blocked").doc(CAROL_UID).set({
      blockedUid: CAROL_UID,
      displayName: "Carol",
      reason: "Spam",
      createdAt: ts,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("blocked").doc(CAROL_UID).get()
  );

  // Reports
  await assertSucceeds(
    aliceDb.collection("reports").doc("rep_1").set({
      reporterId: ALICE_UID,
      reportedUserId: CAROL_UID,
      reason: "Unwanted messages",
      createdAt: ts,
    })
  );
  await assertFails(bobDb.collection("reports").doc("rep_1").get());
});
