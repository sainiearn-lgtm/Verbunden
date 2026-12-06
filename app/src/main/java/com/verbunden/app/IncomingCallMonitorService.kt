package com.verbunden.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

class IncomingCallMonitorService : Service() {
    private val database by lazy {
        FirebaseDatabase.getInstance("https://verbunden-4164-default-rtdb.asia-southeast1.firebasedatabase.app").reference
    }
    private var incomingRef: DatabaseReference? = null
    private var incomingListener: ValueEventListener? = null
    private val notifiedCalls = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        createChannels()
        val ongoing = NotificationCompat.Builder(this, "verbunden_call_monitor")
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Verbunden is ready")
            .setContentText("Listening for incoming calls")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        startForeground(4103, ongoing)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (incomingListener != null) return START_STICKY

        incomingRef = database.child("incoming").child(uid)
        incomingListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val current = snapshot.children.mapNotNull { it.key }.toSet()
                (notifiedCalls - current).forEach { id ->
                    NotificationManagerCompat.from(this@IncomingCallMonitorService).cancel(id.hashCode())
                    notifiedCalls.remove(id)
                }
                snapshot.children.forEach { child ->
                    val id = child.key ?: return@forEach
                    if (id in notifiedCalls) return@forEach
                    database.child("calls").child(id).get().addOnSuccessListener { call ->
                        if (call.child("status").getValue(String::class.java) == "ringing") {
                            val caller = call.child("callerPhone").getValue(String::class.java) ?: "Verbunden user"
                            notifiedCalls.add(id)
                            showIncomingNotification(id, caller)
                        }
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        incomingRef?.addValueEventListener(incomingListener!!)
        return START_STICKY
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel("verbunden_call_monitor", "Call availability", NotificationManager.IMPORTANCE_LOW)
            )
            manager.createNotificationChannel(
                NotificationChannel("verbunden_incoming_calls", "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Incoming Verbunden voice calls"
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    setSound(android.provider.Settings.System.DEFAULT_RINGTONE_URI, null)
                }
            )
        }
    }

    private fun showIncomingNotification(callId: String, caller: String) {
        val fullScreenIntent = Intent(this, IncomingCallActivity::class.java).apply {
            putExtra("verbunden_call_id", callId)
            putExtra("caller_phone", caller)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPending = PendingIntent.getActivity(
            this, callId.hashCode(), fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val acceptPending = PendingIntent.getActivity(
            this, callId.hashCode() + 2,
            Intent(this, MainActivity::class.java).apply {
                putExtra("verbunden_call_id", callId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val rejectPending = PendingIntent.getActivity(
            this, callId.hashCode() + 1,
            Intent(this, IncomingCallActivity::class.java).apply {
                putExtra("verbunden_call_id", callId)
                putExtra("reject_call", true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, "verbunden_incoming_calls")
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Incoming Verbunden call")
            .setContentText("Call from +$caller")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .addAction(android.R.drawable.sym_action_call, "Accept", acceptPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Reject", rejectPending)
            .build()
        NotificationManagerCompat.from(this).notify(callId.hashCode(), notification)
    }

    override fun onDestroy() {
        incomingListener?.let { listener -> incomingRef?.removeEventListener(listener) }
        incomingListener = null
        incomingRef = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
