const admin = require("firebase-admin");
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { getFirestore } = require("firebase-admin/firestore");

admin.initializeApp();

const DATABASE_ID = "ai-studio-android-family-b0b37794-9790-44ab-9c64-7eda5c978db2";
const REGION = "europe-west1";

async function sendToUser(uid, data) {
  if (!uid) return;
  const db = getFirestore(admin.app(), DATABASE_ID);
  const user = await db.collection("users").doc(uid).get();
  const token = user.get("fcmToken");
  if (typeof token !== "string" || !token.trim()) return;

  try {
    await admin.messaging().send({
      token,
      data: Object.fromEntries(Object.entries(data).map(([key, value]) => [key, String(value ?? "")])),
      android: {
        priority: "high",
        ttl: 60 * 1000
      }
    });
  } catch (error) {
    const code = error && error.code;
    if (code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token") {
      await user.ref.update({ fcmToken: admin.firestore.FieldValue.delete() });
      return;
    }
    console.error("FCM delivery failed", { uid, code, message: error.message });
  }
}

exports.notifyIncomingCall = onDocumentCreated(
  {
    document: "call_signals/{signalId}",
    database: DATABASE_ID,
    region: REGION,
    retry: true
  },
  async (event) => {
    const call = event.data && event.data.data();
    if (!call || call.status !== "ringing" || !call.calleeId) return;
    await sendToUser(call.calleeId, {
      type: "call",
      signalId: event.params.signalId,
      callerId: call.callerId,
      callerName: call.callerName,
      callerPhoto: call.callerPhoto || "",
      calleeId: call.calleeId,
      calleeName: call.calleeName || "",
      callType: call.callType === "video" ? "video" : "voice",
      status: "ringing"
    });
  }
);

exports.notifyCallStatus = onDocumentUpdated(
  {
    document: "call_signals/{signalId}",
    database: DATABASE_ID,
    region: REGION,
    retry: true
  },
  async (event) => {
    const before = event.data.before.data();
    const after = event.data.after.data();
    if (!before || !after || before.status === after.status) return;
    if (!["accepted", "declined", "ended"].includes(after.status)) return;

    const payload = {
      type: "call",
      signalId: event.params.signalId,
      callerId: after.callerId,
      callerName: after.callerName || "",
      callerPhoto: after.callerPhoto || "",
      calleeId: after.calleeId,
      calleeName: after.calleeName || "",
      callType: after.callType === "video" ? "video" : "voice",
      status: after.status
    };
    await Promise.all([
      sendToUser(after.callerId, payload),
      sendToUser(after.calleeId, payload)
    ]);
  }
);

exports.notifyNewMessage = onDocumentCreated(
  {
    document: "conversations/{conversationId}/messages/{messageId}",
    database: DATABASE_ID,
    region: REGION,
    retry: true
  },
  async (event) => {
    const message = event.data && event.data.data();
    if (!message || !Array.isArray(message.participantIds)) return;
    const recipientUid = message.participantIds.find((uid) => uid !== message.senderId);
    if (!recipientUid) return;
    await sendToUser(recipientUid, {
      type: "message",
      conversationId: event.params.conversationId,
      senderName: message.senderName || "رسالة جديدة",
      text: message.text || "لديك رسالة جديدة",
      messageId: event.params.messageId
    });
  }
);
