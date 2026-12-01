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
  const now = new Date(Date.now() - 1000);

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
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Valid update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      username: "mahmoud_updated",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("FamilyMember: owner can create, query with filter, update status; cross-user and unfiltered queries rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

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
      isOnline: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("ChatMessage & CallRecord: owner can create and list with userId filter, updates forbidden", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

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
  const now = new Date(Date.now() - 1000);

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
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    aliceDb.collection("updates").where("userId", "==", ALICE_UID).get()
  );
});
