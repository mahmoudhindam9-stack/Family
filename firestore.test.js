const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot access any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("public_profiles").get());
  await assertFails(unauthDb.collection("conversations").get());
  await assertFails(unauthDb.collection("call_sessions").get());
  await assertFails(unauthDb.collection("calls").get());
  await assertFails(unauthDb.collection("updates").get());
  await assertFails(unauthDb.collection("user_backups").get());
});

test("UserProfile & PublicProfile: owner writes, everyone discovers public directory, private profile isolated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "mahmoud",
      displayName: "محمود",
      email: "mahmoud@gmail.com",
      photoUrl: "",
      customPhotoRemoved: false,
      statusMessage: "متاح للعائلة ❤️",
      familyName: "Family ❤️",
      notificationsEnabled: true,
      notificationSoundUri: "DEFAULT_NOTIFICATION",
      callRingtoneUri: "DEFAULT_RINGTONE",
      fcmToken: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Private profile isolated from Bob
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());

  // Public profile created by Alice and discovered immediately by Bob
  await assertSucceeds(
    aliceDb.collection("public_profiles").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "محمود",
      photoUrl: "",
      statusMessage: "متاح للعائلة ❤️",
      createdAt: now,
      updatedAt: now,
      lastSeen: now,
    })
  );
  await assertSucceeds(bobDb.collection("public_profiles").get());

  // Bob cannot impersonate Alice's public profile
  await assertFails(
    bobDb.collection("public_profiles").doc(ALICE_UID).update({
      displayName: "hacked",
      updatedAt: now,
    })
  );
});

test("Private 1-to-1 Conversations & Messages: participants chat freely with media; third party blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 1000);
  const convId = `${ALICE_UID}__${BOB_UID}`;

  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).set({
      conversationId: convId,
      participantIds: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "محمود", [BOB_UID]: "أحمد" },
      participantPhotos: { [ALICE_UID]: "", [BOB_UID]: "" },
      lastMessage: "السلام عليكم",
      lastSenderId: ALICE_UID,
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg_1").set({
      messageId: "msg_1",
      conversationId: convId,
      participantIds: [ALICE_UID, BOB_UID],
      senderId: ALICE_UID,
      senderName: "محمود",
      text: "السلام عليكم",
      messageType: "text",
      mediaUrl: "",
      mediaFileName: "",
      mediaMimeType: "",
      mediaSizeBytes: 0,
      mediaDurationMs: 0,
      createdAt: now,
    })
  );

  // Bob reads and replies with an audio voice note
  await assertSucceeds(
    bobDb.collection("conversations").where("participantIds", "array-contains", BOB_UID).get()
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages")
      .where("participantIds", "array-contains", BOB_UID).get()
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg_2").set({
      messageId: "msg_2",
      conversationId: convId,
      participantIds: [ALICE_UID, BOB_UID],
      senderId: BOB_UID,
      senderName: "أحمد",
      text: "رسالة صوتية",
      messageType: "audio",
      mediaUrl: "https://example.com/voice.m4a",
      mediaFileName: "voice_1.m4a",
      mediaMimeType: "audio/mp4",
      mediaSizeBytes: 4096,
      mediaDurationMs: 3200,
      createdAt: now,
    })
  );

  // Charlie cannot read conversation or messages
  await assertFails(charlieDb.collection("conversations").doc(convId).get());
  await assertFails(
    charlieDb.collection("conversations").doc(convId).collection("messages").doc("msg_1").get()
  );
});

test("CallSession & IceCandidates: ringing, connect, video toggle, hangup sync, terminal lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("call_sessions").doc("sess_1").set({
      callerUid: ALICE_UID,
      callerName: "محمود",
      callerUsername: "mahmoud",
      callerPhoto: "",
      calleeUid: BOB_UID,
      calleeName: "أحمد",
      calleeUsername: "ahmed",
      memberRelation: "Family",
      participantUids: [ALICE_UID, BOB_UID],
      callType: "voice",
      status: "ringing",
      callerVideoEnabled: false,
      calleeVideoEnabled: false,
      callerCameraFacing: "front",
      calleeCameraFacing: "front",
      offerSdp: "v=0...",
      answerSdp: "",
      endedByUid: "",
      endedByName: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("call_sessions").doc("sess_1").update({
      status: "connected",
      callType: "video",
      calleeVideoEnabled: true,
      answerSdp: "v=0 answer...",
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("call_sessions").doc("sess_1").collection("ice_candidates").doc("c1").set({
      senderUid: ALICE_UID,
      participantUids: [ALICE_UID, BOB_UID],
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:1 1 UDP 2122252543 192.168.1.1 54321 typ host",
      createdAt: now,
    })
  );

  await assertFails(charlieDb.collection("call_sessions").doc("sess_1").get());

  await assertSucceeds(
    bobDb.collection("call_sessions").doc("sess_1").update({
      status: "ended",
      endedByUid: BOB_UID,
      endedByName: "أحمد",
      updatedAt: now,
    })
  );

  // Terminal state lock
  await assertFails(
    aliceDb.collection("call_sessions").doc("sess_1").update({
      status: "connected",
      updatedAt: now,
    })
  );
});

test("Calls, Updates, and Backups: owner scoping and shared family updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").set({
      userId: ALICE_UID,
      peerUid: BOB_UID,
      memberName: "أحمد",
      memberRelation: "Family",
      callType: "video",
      direction: "outgoing",
      durationSeconds: 120,
      createdAt: now,
    })
  );
  await assertFails(bobDb.collection("calls").doc("call_1").get());

  await assertSucceeds(
    aliceDb.collection("updates").doc("upd_1").set({
      userId: ALICE_UID,
      authorName: "محمود",
      title: "اجتماع العائلة",
      content: "الجمعة القادمة إن شاء الله ❤️",
      category: "occasion",
      likesCount: 1,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("updates").doc("upd_1").update({
      likesCount: 2,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("user_backups").doc("bkp_1").set({
      userId: ALICE_UID,
      reason: "manual_backup",
      recordCount: 5,
      backupDataJson: "{\"ok\":true}",
      backedUpAt: now,
    })
  );
  await assertFails(bobDb.collection("user_backups").doc("bkp_1").get());
});
