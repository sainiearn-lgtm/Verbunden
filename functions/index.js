const { onValueCreated } = require("firebase-functions/v2/database");
const { initializeApp } = require("firebase-admin/app");
const { getDatabase } = require("firebase-admin/database");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp({
  databaseURL: "https://verbunden-4164c-default-rtdb.asia-southeast1.firebasedatabase.app"
});

exports.sendIncomingCallPush = onValueCreated(
  {
    ref: "/incoming/{calleeUid}/{callId}",
    region: "asia-southeast1",
    instance: "verbunden-4164c-default-rtdb"
  },
  async (event) => {
    const { calleeUid, callId } = event.params;
    const db = getDatabase();
    const [callSnap, userSnap] = await Promise.all([
      db.ref(`/calls/${callId}`).get(),
      db.ref(`/users/${calleeUid}`).get()
    ]);
    if (!callSnap.exists()) return;
    const call = callSnap.val();
    const token = userSnap.child("fcmToken").val();
    if (!token || call.status !== "ringing") return;

    const callerPhone = String(call.callerPhone || "Unknown");
    try {
      await getMessaging().send({
        token,
        data: {
          type: "incoming_call",
          callId,
          callerPhone
        },
        android: {
          priority: "high",
          ttl: 60000
        }
      });
    } catch (error) {
      console.error("Unable to send incoming call push", error);
      if (error.code === "messaging/registration-token-not-registered") {
        await db.ref(`/users/${calleeUid}/fcmToken`).remove();
      }
    }
  }
);
