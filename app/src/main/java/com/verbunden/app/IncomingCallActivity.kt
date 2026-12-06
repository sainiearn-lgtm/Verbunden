package com.verbunden.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

class IncomingCallActivity : Activity() {
    private var ringtone: android.media.Ringtone? = null
    private val db by lazy {
        FirebaseDatabase.getInstance("https://verbunden-4164c-default-rtdb.asia-southeast1.firebasedatabase.app").reference
    }
    private val callId by lazy { intent.getStringExtra("verbunden_call_id").orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ringtone = android.media.RingtoneManager.getRingtone(this, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE))
        if (android.os.Build.VERSION.SDK_INT >= 28) ringtone?.isLooping = true
        ringtone?.play()
        val caller = intent.getStringExtra("caller_phone") ?: "Verbunden user"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 48)
            setBackgroundColor(android.graphics.Color.rgb(16, 27, 53))
        }
        root.addView(TextView(this).apply {
            text = "Incoming call"
            textSize = 28f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "From +$caller"
            textSize = 20f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        })
        root.addView(Button(this).apply {
            text = "Accept"
            setOnClickListener {
                NotificationManagerCompat.from(this@IncomingCallActivity).cancel(callId.hashCode())
                startActivity(Intent(this@IncomingCallActivity, MainActivity::class.java).apply {
                    putExtra("verbunden_call_id", callId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                })
                finish()
            }
        })
        root.addView(Button(this).apply {
            text = "Reject"
            setOnClickListener { rejectAndClose() }
        })
        setContentView(root)
        if (intent.getBooleanExtra("reject_call", false)) rejectAndClose()
    }

    override fun onDestroy() {
        try { ringtone?.stop() } catch (_: Exception) { }
        super.onDestroy()
    }

    private fun rejectAndClose() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        db.child("calls").child(callId).child("status").setValue("rejected")
        if (uid != null) db.child("incoming").child(uid).child(callId).removeValue()
        NotificationManagerCompat.from(this).cancel(callId.hashCode())
        finish()
    }
}
