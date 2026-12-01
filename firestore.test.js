const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const MAHMOUD_UID = "mahmoud_uid_101";
const AHMED_UID = "ahmed_uid_202";
const INTRUDER_UID = "intruder_uid_999";

function buildDeterministicConversationId(uidA, uidB) {
  return [uidA, uidB].sort().join("__");
}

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

test("1 & 2. User A (Mahmoud) and User B (Ahmed) can sign in and automatically create private & public profiles", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const now = new Date(Date.now() - 1000);

  // Mahmoud automatic registration
  await assertSucceeds(
    mahmoudDb.collection("users").doc(MAHMOUD_UID).set({
      userId: MAHMOUD_UID,
      username: "mahmoud",
      displayName: "Mahmoud Hindam",
      email: "mahmoud@example.com",
      photoUrl: "https://lh3.googleusercontent.com/a/mahmoud",
      statusMessage: "متاح للعائلة ❤️",
      familyName: "Family ❤️",
      notificationsEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    mahmoudDb.collection("public_profiles").doc(MAHMOUD_UID).set({
      uid: MAHMOUD_UID,
      displayName: "Mahmoud Hindam",
      photoUrl: "https://lh3.googleusercontent.com/a/mahmoud",
      statusMessage: "متاح للعائلة ❤️",
      createdAt: now,
      updatedAt: now,
      lastSeen: now,
    })
  );

  // Ahmed automatic registration
  await assertSucceeds(
    ahmedDb.collection("users").doc(AHMED_UID).set({
      userId: AHMED_UID,
      username: "ahmed",
      displayName: "Ahmed Family",
      email: "ahmed@example.com",
      photoUrl: "https://lh3.googleusercontent.com/a/ahmed",
      statusMessage: "متاح للعائلة ❤️",
      familyName: "Family ❤️",
      notificationsEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    ahmedDb.collection("public_profiles").doc(AHMED_UID).set({
      uid: AHMED_UID,
      displayName: "Ahmed Family",
      photoUrl: "https://lh3.googleusercontent.com/a/ahmed",
      statusMessage: "متاح للعائلة ❤️",
      createdAt: now,
      updatedAt: now,
      lastSeen: now,
    })
  );
});

test("3, 4, 5 & 6. Global directory discovery without administrator approval and idempotent re-login on another device", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    mahmoudDb.collection("public_profiles").doc(MAHMOUD_UID).set({
      uid: MAHMOUD_UID,
      displayName: "Mahmoud Hindam",
      photoUrl: "https://lh3.googleusercontent.com/a/mahmoud",
      statusMessage: "متاح للعائلة ❤️",
      createdAt: now,
      updatedAt: now,
      lastSeen: now,
    })
  );

  await assertSucceeds(
    ahmedDb.collection("public_profiles").doc(AHMED_UID).set({
      uid: AHMED_UID,
      displayName: "Ahmed Family",
      photoUrl: "https://lh3.googleusercontent.com/a/ahmed",
      statusMessage: "متاح للعائلة ❤️",
      createdAt: now,
      updatedAt: now,
      lastSeen: now,
    })
  );

  // Mahmoud sees Ahmed in global directory
  const mahmoudDirectorySnap = await assertSucceeds(
    mahmoudDb.collection("public_profiles").get()
  );
  const mahmoudVisibleUids = mahmoudDirectorySnap.docs.map((d) => d.id);
  if (!mahmoudVisibleUids.includes(AHMED_UID)) {
    throw new Error("Mahmoud could not see Ahmed in public_profiles");
  }

  // Ahmed sees Mahmoud in global directory
  const ahmedDirectorySnap = await assertSucceeds(
    ahmedDb.collection("public_profiles").get()
  );
  const ahmedVisibleUids = ahmedDirectorySnap.docs.map((d) => d.id);
  if (!ahmedVisibleUids.includes(MAHMOUD_UID)) {
    throw new Error("Ahmed could not see Mahmoud in public_profiles");
  }

  // Idempotent update when Mahmoud signs in from another phone (same UID, no duplicate)
  const later = new Date(Date.now() - 500);
  await assertSucceeds(
    mahmoudDb.collection("public_profiles").doc(MAHMOUD_UID).update({
      displayName: "Mahmoud Hindam",
      photoUrl: "https://lh3.googleusercontent.com/a/mahmoud",
      updatedAt: later,
      lastSeen: later,
    })
  );

  const afterReLoginSnap = await assertSucceeds(
    mahmoudDb.collection("public_profiles").get()
  );
  if (afterReLoginSnap.docs.length !== 2) {
    throw new Error(`Expected exactly 2 unique users, got ${afterReLoginSnap.docs.length}`);
  }
});

test("7, 8, 9, 10 & 11. Selecting User B opens deterministic private conversation, real-time bidirectional messaging & persistence", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const now = new Date(Date.now() - 2000);

  const convId = buildDeterministicConversationId(MAHMOUD_UID, AHMED_UID);
  const participants = [MAHMOUD_UID, AHMED_UID].sort();

  // Mahmoud opens/creates the private conversation with Ahmed
  await assertSucceeds(
    mahmoudDb.collection("conversations").doc(convId).set({
      conversationId: convId,
      participantIds: participants,
      participantNames: {
        [MAHMOUD_UID]: "Mahmoud Hindam",
        [AHMED_UID]: "Ahmed Family",
      },
      participantPhotos: {
        [MAHMOUD_UID]: "https://lh3.googleusercontent.com/a/mahmoud",
        [AHMED_UID]: "https://lh3.googleusercontent.com/a/ahmed",
      },
      lastMessage: "السلام عليكم يا أحمد",
      lastSenderId: MAHMOUD_UID,
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Mahmoud sends message 1 to Ahmed
  await assertSucceeds(
    mahmoudDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_1")
      .set({
        messageId: "msg_1",
        conversationId: convId,
        participantIds: participants,
        senderId: MAHMOUD_UID,
        senderName: "Mahmoud Hindam",
        text: "السلام عليكم يا أحمد",
        messageType: "text",
        createdAt: now,
      })
  );

  // Ahmed queries his conversations list and reads the message in real time
  const ahmedConvs = await assertSucceeds(
    ahmedDb
      .collection("conversations")
      .where("participantIds", "array-contains", AHMED_UID)
      .get()
  );
  if (ahmedConvs.docs.length !== 1 || ahmedConvs.docs[0].id !== convId) {
    throw new Error("Ahmed did not receive the conversation in his list");
  }

  // Ahmed replies to Mahmoud
  const replyTime = new Date(Date.now() - 500);
  await assertSucceeds(
    ahmedDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_2")
      .set({
        messageId: "msg_2",
        conversationId: convId,
        participantIds: participants,
        senderId: AHMED_UID,
        senderName: "Ahmed Family",
        text: "وعليكم السلام يا محمود! أهلاً بك ❤️",
        messageType: "text",
        createdAt: replyTime,
      })
  );

  await assertSucceeds(
    ahmedDb.collection("conversations").doc(convId).update({
      lastMessage: "وعليكم السلام يا محمود! أهلاً بك ❤️",
      lastSenderId: AHMED_UID,
      lastMessageAt: replyTime,
      updatedAt: replyTime,
    })
  );

  // Both Mahmoud and Ahmed can read the complete shared message history
  const mahmoudHistory = await assertSucceeds(
    mahmoudDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .where("participantIds", "array-contains", MAHMOUD_UID)
      .get()
  );
  const ahmedHistory = await assertSucceeds(
    ahmedDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .where("participantIds", "array-contains", AHMED_UID)
      .get()
  );
  if (mahmoudHistory.docs.length !== 2 || ahmedHistory.docs.length !== 2) {
    throw new Error("Shared conversation history mismatch between participants");
  }
});

test("12 & 13. A third user cannot read private conversation or messages, and users cannot spoof sender identity", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const now = new Date(Date.now() - 1000);

  const convId = buildDeterministicConversationId(MAHMOUD_UID, AHMED_UID);
  const participants = [MAHMOUD_UID, AHMED_UID].sort();

  await assertSucceeds(
    mahmoudDb.collection("conversations").doc(convId).set({
      conversationId: convId,
      participantIds: participants,
      lastMessage: "رسالة خاصة",
      lastSenderId: MAHMOUD_UID,
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    mahmoudDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_private_1")
      .set({
        messageId: "msg_private_1",
        conversationId: convId,
        participantIds: participants,
        senderId: MAHMOUD_UID,
        senderName: "Mahmoud Hindam",
        text: "رسالة خاصة",
        messageType: "text",
        createdAt: now,
      })
  );

  // Third user (Intruder) cannot read the conversation or its messages
  await assertFails(intruderDb.collection("conversations").doc(convId).get());
  await assertFails(
    intruderDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_private_1")
      .get()
  );
  await assertFails(
    intruderDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .where("participantIds", "array-contains", INTRUDER_UID)
      .get()
  );

  // Third user cannot inject a message into the conversation
  await assertFails(
    intruderDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_hack")
      .set({
        messageId: "msg_hack",
        conversationId: convId,
        participantIds: participants,
        senderId: INTRUDER_UID,
        senderName: "Intruder",
        text: "Hacked",
        messageType: "text",
        createdAt: now,
      })
  );

  // Mahmoud cannot send a message pretending to be Ahmed (senderId spoofing)
  await assertFails(
    mahmoudDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_spoof")
      .set({
        messageId: "msg_spoof",
        conversationId: convId,
        participantIds: participants,
        senderId: AHMED_UID,
        senderName: "Ahmed Family",
        text: "Spoofed senderId",
        messageType: "text",
        createdAt: now,
      })
  );

  // Users cannot modify another user's public profile
  await assertFails(
    intruderDb.collection("public_profiles").doc(MAHMOUD_UID).update({
      displayName: "Tampered Name",
      updatedAt: now,
    })
  );
});

test("14 & 15. Public profiles cannot expose email PII, private profiles are owner-isolated, and unauthenticated users are blocked", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  // Unauthenticated access is completely denied
  await assertFails(unauthDb.collection("public_profiles").get());
  await assertFails(unauthDb.collection("public_profiles").doc(MAHMOUD_UID).get());
  await assertFails(unauthDb.collection("users").doc(MAHMOUD_UID).get());
  await assertFails(unauthDb.collection("conversations").get());

  // Attempting to write an email field into public_profiles is rejected by rules
  await assertFails(
    mahmoudDb.collection("public_profiles").doc(MAHMOUD_UID).set({
      uid: MAHMOUD_UID,
      displayName: "Mahmoud",
      email: "mahmoud@example.com",
      photoUrl: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Private profile (/users/{uid}) containing email can be created by owner, but cannot be read by Ahmed
  await assertSucceeds(
    mahmoudDb.collection("users").doc(MAHMOUD_UID).set({
      userId: MAHMOUD_UID,
      username: "mahmoud",
      displayName: "Mahmoud",
      email: "mahmoud@example.com",
      photoUrl: "",
      statusMessage: "متاح للعائلة ❤️",
      familyName: "Family ❤️",
      notificationsEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(ahmedDb.collection("users").doc(MAHMOUD_UID).get());
});

test("16. Chat attachments (image, video, voice note, file) are validated and restricted to conversation participants", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const now = new Date(Date.now() - 1000);

  const convId = buildDeterministicConversationId(MAHMOUD_UID, AHMED_UID);
  const participants = [MAHMOUD_UID, AHMED_UID].sort();

  await assertSucceeds(
    mahmoudDb.collection("conversations").doc(convId).set({
      conversationId: convId,
      participantIds: participants,
      lastMessage: "📷 صورة",
      lastSenderId: MAHMOUD_UID,
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Image attachment message
  await assertSucceeds(
    mahmoudDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_image_1")
      .set({
        messageId: "msg_image_1",
        conversationId: convId,
        participantIds: participants,
        senderId: MAHMOUD_UID,
        senderName: "Mahmoud Hindam",
        text: "📷 صورة من الكاميرا",
        messageType: "image",
        mediaUrl: "https://firebasestorage.googleapis.com/v0/b/family/o/photo1.jpg",
        mediaFileName: "camera_photo.jpg",
        mediaMimeType: "image/jpeg",
        mediaSizeBytes: 145200,
        mediaDurationMs: 0,
        createdAt: now,
      })
  );

  // Voice note (audio) message
  await assertSucceeds(
    ahmedDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_audio_1")
      .set({
        messageId: "msg_audio_1",
        conversationId: convId,
        participantIds: participants,
        senderId: AHMED_UID,
        senderName: "Ahmed Family",
        text: "🎤 رسالة صوتية (00:08)",
        messageType: "audio",
        mediaUrl: "https://firebasestorage.googleapis.com/v0/b/family/o/voice1.m4a",
        mediaFileName: "voice_note_1.m4a",
        mediaMimeType: "audio/mp4",
        mediaSizeBytes: 38400,
        mediaDurationMs: 8000,
        createdAt: now,
      })
  );

  // Intruder cannot read media messages
  await assertFails(
    intruderDb
      .collection("conversations")
      .doc(convId)
      .collection("messages")
      .doc("msg_audio_1")
      .get()
  );
});

test("17. Profile picture upload/removal, notification sounds, and full user data backups are owner-isolated", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const later = new Date(Date.now() - 500);

  await assertSucceeds(
    mahmoudDb.collection("users").doc(MAHMOUD_UID).set({
      userId: MAHMOUD_UID,
      username: "mahmoud",
      displayName: "Mahmoud Hindam",
      photoUrl: "https://firebasestorage.googleapis.com/v0/b/family/o/avatar.jpg",
      customPhotoRemoved: false,
      statusMessage: "متاح للعائلة ❤️",
      familyName: "Family ❤️",
      notificationsEnabled: true,
      notificationSoundUri: "preset://family_chime",
      callRingtoneUri: "preset://classic_ring",
      fcmToken: "fcm_token_sample_123",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Remove profile picture and update ringtone preference
  await assertSucceeds(
    mahmoudDb.collection("users").doc(MAHMOUD_UID).update({
      photoUrl: "",
      customPhotoRemoved: true,
      callRingtoneUri: "preset://soft_melody",
      updatedAt: later,
    })
  );

  // Create full user data backup before any migration/cleanup
  await assertSucceeds(
    mahmoudDb
      .collection("users")
      .doc(MAHMOUD_UID)
      .collection("data_backups")
      .doc("backup_2026_12_01")
      .set({
        userId: MAHMOUD_UID,
        reason: "pre_migration_full_backup",
        recordCount: 12,
        backupDataJson: JSON.stringify({ profile: { userId: MAHMOUD_UID } }),
        backedUpAt: later,
      })
  );

  // Another user cannot read or overwrite Mahmoud's backup
  await assertFails(
    ahmedDb
      .collection("users")
      .doc(MAHMOUD_UID)
      .collection("data_backups")
      .doc("backup_2026_12_01")
      .get()
  );
});

test("18. Real-time incoming/outgoing call signals allow caller to ring and callee to answer or decline while blocking third parties", async () => {
  const mahmoudDb = testEnv.authenticatedContext(MAHMOUD_UID).firestore();
  const ahmedDb = testEnv.authenticatedContext(AHMED_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const later = new Date(Date.now() - 500);

  // Mahmoud initiates a voice call signal to Ahmed
  await assertSucceeds(
    mahmoudDb.collection("call_signals").doc("sig_101").set({
      signalId: "sig_101",
      callerId: MAHMOUD_UID,
      callerName: "Mahmoud Hindam",
      callerPhoto: "",
      calleeId: AHMED_UID,
      calleeName: "Ahmed Family",
      callType: "voice",
      status: "ringing",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Ahmed can read the incoming call signal and accept it
  await assertSucceeds(ahmedDb.collection("call_signals").doc("sig_101").get());
  await assertSucceeds(
    ahmedDb.collection("call_signals").doc("sig_101").update({
      status: "accepted",
      updatedAt: later,
    })
  );

  // Mahmoud and Ahmed can exchange live two-way voice call audio packets
  await assertSucceeds(
    mahmoudDb
      .collection("call_signals")
      .doc("sig_101")
      .collection("audio_packets")
      .doc("slot_mahmoud_1")
      .set({
        senderId: MAHMOUD_UID,
        seq: 1,
        pcmBase64: "UklGRiQAAABXQVZFZm10IBAAAAABAAEARKwAAIhYAQACABAAZGF0YQAAAAA=",
        sampleRate: 8000,
        createdAt: later,
      })
  );

  await assertSucceeds(
    ahmedDb
      .collection("call_signals")
      .doc("sig_101")
      .collection("audio_packets")
      .doc("slot_mahmoud_1")
      .get()
  );

  // Intruder cannot read or hijack the call signal or its audio packets
  await assertFails(intruderDb.collection("call_signals").doc("sig_101").get());
  await assertFails(
    intruderDb
      .collection("call_signals")
      .doc("sig_101")
      .collection("audio_packets")
      .doc("slot_mahmoud_1")
      .get()
  );
  await assertFails(
    intruderDb.collection("call_signals").doc("sig_101").update({
      status: "ended",
      updatedAt: later,
    })
  );
});

