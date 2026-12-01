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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("family_members").get());
  await assertFails(unauthDb.collection("messages").get());
  await assertFails(unauthDb.collection("calls").get());
  await assertFails(unauthDb.collection("updates").get());
});

test("UserProfile: owner can create and update valid profile, non-owner and shadow fields rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date();

  const validProfile = {
    userId: ALICE_UID,
    username: "mahmoud_family",
    displayName: "محمود",
    statusMessage: "متاح للعائلة ❤️",
    familyName: "عائلتي ❤️",
    notificationsEnabled: true,
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validProfile));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Cross-user read rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());

  // Shadow field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      username: "new_name",
      isVerified: true,
      updatedAt: now,
    })
  );

  // Valid update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      username: "mahmoud_updated",
      updatedAt: now,
    })
  );
});

test("FamilyMember: owner can create, query with filter, update status; cross-user and unfiltered queries rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date();

  const memberPayload = {
    userId: ALICE_UID,
    username: "ahmed_bro",
    displayName: "أحمد",
    relation: "الأخ",
    status: "pending",
    isOnline: true,
    avatarColor: "#167C63",
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(
    aliceDb.collection("family_members").doc("member_1").set(memberPayload)
  );

  // Filtered list query succeeds
  await assertSucceeds(
    aliceDb.collection("family_members").where("userId", "==", ALICE_UID).get()
  );

  // Unfiltered query fails
  await assertFails(aliceDb.collection("family_members").get());

  // Cross-user access fails
  await assertFails(bobDb.collection("family_members").doc("member_1").get());

  // Valid status approval update succeeds
  await assertSucceeds(
    aliceDb.collection("family_members").doc("member_1").update({
      status: "approved",
      updatedAt: now,
    })
  );
});

test("ChatMessage & CallRecord: owner can create and list with userId filter, updates forbidden", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date();

  const msgPayload = {
    userId: ALICE_UID,
    conversationId: "family_group",
    conversationTitle: "محادثة العائلة ❤️",
    senderName: "محمود",
    text: "السلام عليكم يا عائلتي",
    isFromMe: true,
    messageType: "text",
    createdAt: now,
  };

  await assertSucceeds(aliceDb.collection("messages").doc("msg_1").set(msgPayload));
  await assertSucceeds(
    aliceDb.collection("messages").where("userId", "==", ALICE_UID).get()
  );
  // Message mutation rejected
  await assertFails(
    aliceDb.collection("messages").doc("msg_1").update({ text: "hacked" })
  );

  const callPayload = {
    userId: ALICE_UID,
    memberName: "أمي",
    memberRelation: "الأم",
    callType: "voice",
    direction: "outgoing",
    durationSeconds: 125,
    createdAt: now,
  };

  await assertSucceeds(aliceDb.collection("calls").doc("call_1").set(callPayload));
  await assertSucceeds(
    aliceDb.collection("calls").where("userId", "==", ALICE_UID).get()
  );
});

test("FamilyUpdate: owner can create, like, and query with userId filter", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date();

  const updatePayload = {
    userId: ALICE_UID,
    authorName: "محمود",
    title: "تجمع العائلة يوم الجمعة",
    content: "نلتقي جميعًا على الغداء إن شاء الله ❤️",
    category: "occasion",
    likesCount: 1,
    createdAt: now,
    updatedAt: now,
  };

  await assertSucceeds(
    aliceDb.collection("updates").doc("upd_1").set(updatePayload)
  );
  await assertSucceeds(
    aliceDb.collection("updates").doc("upd_1").update({
      likesCount: 2,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("updates").where("userId", "==", ALICE_UID).get()
  );
});

test("UserDirectory: owner can register/update, signed-in user can get by key, list and impersonation rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("user_directory").doc("hash_alice").set({
      userId: ALICE_UID,
      username: "mahmoud",
      displayName: "محمود",
      updatedAt: now,
    })
  );

  // Exact get allowed for signed-in user
  await assertSucceeds(bobDb.collection("user_directory").doc("hash_alice").get());

  // List scraping forbidden
  await assertFails(bobDb.collection("user_directory").get());

  // Impersonation forbidden
  await assertFails(
    bobDb.collection("user_directory").doc("hash_alice").update({
      displayName: "hacked",
      updatedAt: now,
    })
  );
});

test("CallSession & IceCandidates: two-way ringing, connect, video toggle, hangup sync, and terminal state lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext("charlie_789").firestore();
  const now = new Date(Date.now() - 1000);

  const sessionPayload = {
    callerUid: ALICE_UID,
    callerName: "محمود",
    callerUsername: "mahmoud",
    calleeUid: BOB_UID,
    calleeName: "سارة",
    calleeUsername: "sara",
    memberRelation: "الأخت",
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
  };

  await assertSucceeds(
    aliceDb.collection("call_sessions").doc("sess_1").set(sessionPayload)
  );

  // Both participants can query via array-contains
  await assertSucceeds(
    bobDb.collection("call_sessions").where("participantUids", "array-contains", BOB_UID).get()
  );

  // Third party cannot read or list
  await assertFails(charlieDb.collection("call_sessions").doc("sess_1").get());
  await assertFails(charlieDb.collection("call_sessions").get());

  // Callee accepts call and upgrades to video
  await assertSucceeds(
    bobDb.collection("call_sessions").doc("sess_1").update({
      status: "connected",
      callType: "video",
      calleeVideoEnabled: true,
      answerSdp: "v=0 answer...",
      updatedAt: now,
    })
  );

  // ICE candidate exchange allowed for participants
  await assertSucceeds(
    aliceDb.collection("call_sessions").doc("sess_1").collection("ice_candidates").doc("cand_1").set({
      senderUid: ALICE_UID,
      participantUids: [ALICE_UID, BOB_UID],
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:1 1 UDP 2122252543 192.168.1.1 54321 typ host",
      createdAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("call_sessions").doc("sess_1").collection("ice_candidates")
      .where("participantUids", "array-contains", BOB_UID).get()
  );
  await assertFails(
    charlieDb.collection("call_sessions").doc("sess_1").collection("ice_candidates").doc("cand_1").get()
  );

  // Spoofed endedByUid rejected
  await assertFails(
    aliceDb.collection("call_sessions").doc("sess_1").update({
      status: "ended",
      endedByUid: BOB_UID,
      endedByName: "سارة",
      updatedAt: now,
    })
  );

  // Valid hangup by callee succeeds
  await assertSucceeds(
    bobDb.collection("call_sessions").doc("sess_1").update({
      status: "ended",
      endedByUid: BOB_UID,
      endedByName: "سارة",
      updatedAt: now,
    })
  );

  // Terminal state locking: cannot modify ended call session
  await assertFails(
    aliceDb.collection("call_sessions").doc("sess_1").update({
      status: "connected",
      updatedAt: now,
    })
  );
});
