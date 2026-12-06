package com.verbunden.app

import android.os.Bundle
import android.content.Intent
import com.google.firebase.messaging.FirebaseMessaging
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.EmailAuthProvider
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue

private val Navy = Color(0xFF101B35)
private val Blue = Color(0xFF4263EB)
private val LightBg = Color(0xFFF4F6FC)
private const val DATABASE_URL = "https://verbunden-4164-default-rtdb.asia-southeast1.firebasedatabase.app"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Blue,
                    background = LightBg,
                    surface = Color.White
                )
            ) {
                VerbundenApp(pendingCallId = intent?.getStringExtra("verbunden_call_id"))
            }
        }
    }
}

@Composable
fun VerbundenApp(pendingCallId: String? = null) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val prefs = remember { context.getSharedPreferences("verbunden_user", android.content.Context.MODE_PRIVATE) }
    val auth = remember { FirebaseAuth.getInstance() }
    val database = remember { FirebaseDatabase.getInstance(DATABASE_URL).reference }

    var phone by remember { mutableStateOf(prefs.getString("phone", "") ?: "") }
    var password by remember { mutableStateOf("") }
    var authMode by remember { mutableStateOf("Create") }
    var isRegistered by remember { mutableStateOf(prefs.getString("phone", null) != null) }
    var selectedTab by remember { mutableStateOf("Home") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var connectionMessage by remember { mutableStateOf("Connecting securely…") }
    var callMessage by remember { mutableStateOf("Ready to call") }
    var incomingCallId by remember { mutableStateOf<String?>(null) }
    var outgoingCallActive by remember { mutableStateOf(false) }
    var microphoneMuted by remember { mutableStateOf(false) }
    var speakerEnabled by remember { mutableStateOf(false) }
    val callManager = remember(auth.currentUser?.uid) {
        if (auth.currentUser != null) VoiceCallManager(context, database) { message, incomingId ->
            callMessage = message
            incomingCallId = incomingId?.takeIf { message.startsWith("Incoming call") }
            if (message.startsWith("Incoming call")) outgoingCallActive = false
            val callLookupFailed = message.contains("not registered", ignoreCase = true) ||
                message.contains("cannot call your own", ignoreCase = true) ||
                message.startsWith("Could not find user", ignoreCase = true) ||
                message.contains("Enter a valid registered number", ignoreCase = true) ||
                message.contains("Firebase account is not ready", ignoreCase = true)
            if (message == "Call connected" || message == "Call ended" || message == "Call rejected" || callLookupFailed) {
                outgoingCallActive = false
            }
            if (message == "Call ended" || message == "Call rejected" || callLookupFailed) {
                context.stopService(Intent(context, VoiceCallForegroundService::class.java))
            }
        } else null
    }

    fun accountEmail(number: String) = number + "@users.verbunden.app"

    fun saveAccountProfile(number: String, uid: String, onComplete: (Boolean, String) -> Unit) {
        database.child("users").child(uid).updateChildren(
            mapOf("phone" to "+91" + number, "updatedAt" to ServerValue.TIMESTAMP)
        ).addOnSuccessListener {
            database.child("phoneIndex").child(number).setValue(mapOf("uid" to uid))
                .addOnSuccessListener { onComplete(true, "Account connected") }
                .addOnFailureListener { onComplete(false, it.localizedMessage ?: "Phone lookup setup failed") }
        }.addOnFailureListener { onComplete(false, it.localizedMessage ?: "Database connection failed") }
    }

    fun connectUser(number: String, onComplete: (Boolean, String) -> Unit) {
        val user = auth.currentUser
        if (user == null) onComplete(false, "Please log in with your mobile number and password.")
        else saveAccountProfile(number, user.uid, onComplete)
    }

    fun upgradeAnonymousAccount(newPassword: String, onComplete: (Boolean, String) -> Unit) {
        val user = auth.currentUser
        if (user == null || !user.isAnonymous) {
            onComplete(false, "This account is already protected or needs login.")
            return
        }
        val credential = EmailAuthProvider.getCredential(accountEmail(phone), newPassword)
        user.linkWithCredential(credential).addOnSuccessListener { result ->
            saveAccountProfile(phone, result.user?.uid ?: user.uid, onComplete)
        }.addOnFailureListener { onComplete(false, it.localizedMessage ?: "Could not secure this account") }
    }

    LaunchedEffect(isRegistered) {
        if (isRegistered && phone.length == 10) {
            if (auth.currentUser == null) {
                isRegistered = false
                authMode = "Login"
                error = "Log in with your mobile number and password to restore your account."
            } else {
                androidx.core.content.ContextCompat.startForegroundService(
                    context,
                    Intent(context, IncomingCallMonitorService::class.java)
                )
                connectionMessage = "Connecting securely…"
                connectUser(phone) { ok, message ->
                    connectionMessage = if (ok) "Firebase connected" else message
                }
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    auth.currentUser?.uid?.let { uid ->
                        database.child("users").child(uid).child("fcmToken").setValue(token)
                    }
                }
            }
        }
    }

    LaunchedEffect(pendingCallId, isRegistered) {
        if (pendingCallId != null && isRegistered && callManager != null) {
            androidx.core.app.NotificationManagerCompat.from(context).cancel(pendingCallId.hashCode())
            callManager.acceptCall(pendingCallId)
            androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, VoiceCallForegroundService::class.java))
        }
    }

    if (!isRegistered) {
        PhoneRegistrationScreen(
            phone = phone,
            password = password,
            authMode = authMode,
            onAuthModeChange = { authMode = it; error = "" },
            onPasswordChange = { password = it },
            onPhoneChange = {
                phone = it.filter(Char::isDigit).take(10)
                error = ""
            },
            error = error,
            busy = busy,
            onContinue = {
                if (phone.length != 10) {
                    error = "Enter a valid 10-digit mobile number"
                } else if (password.length < 6) {
                    error = "Password must be at least 6 characters"
                } else {
                    busy = true
                    val email = accountEmail(phone)
                    val current = auth.currentUser
                    val task = if (authMode == "Login") {
                        auth.signInWithEmailAndPassword(email, password)
                    } else if (current != null && current.isAnonymous) {
                        current.linkWithCredential(EmailAuthProvider.getCredential(email, password))
                    } else {
                        auth.createUserWithEmailAndPassword(email, password)
                    }
                    task.addOnSuccessListener { result ->
                        val uid = result.user?.uid
                        if (uid == null) {
                            busy = false
                            error = "Could not open account. Please try again."
                        } else {
                            // Firebase Authentication is the account source of truth.
                            // Save the phone locally immediately so a temporary RTDB rules/network
                            // issue cannot make a successfully created account look like a failed signup.
                            prefs.edit().putString("phone", phone).apply()
                            busy = false
                            error = ""
                            isRegistered = true
                            password = ""
                            saveAccountProfile(phone, uid) { ok, message ->
                                connectionMessage = if (ok) "Firebase connected" else
                                    "Account signed in. Profile sync failed: $message"
                            }
                        }
                    }.addOnFailureListener { exception ->
                        busy = false
                        val code = (exception as? FirebaseAuthException)?.errorCode.orEmpty()
                        error = when {
                            code == "ERROR_EMAIL_ALREADY_IN_USE" || exception.message.orEmpty().contains("already in use", true) ->
                                "This mobile number is already registered. Select Login."
                            code == "ERROR_USER_NOT_FOUND" || code == "ERROR_WRONG_PASSWORD" ||
                                code == "ERROR_INVALID_CREDENTIAL" || exception.message.orEmpty().contains("no user record", true) ->
                                "Mobile number or password is incorrect. Check details or select Create account."
                            code == "ERROR_OPERATION_NOT_ALLOWED" ->
                                "Firebase Email/Password sign-in is disabled. Enable it in Firebase Authentication settings."
                            code == "ERROR_WEAK_PASSWORD" ->
                                "Choose a stronger password with at least 6 characters."
                            code == "ERROR_NETWORK_REQUEST_FAILED" ->
                                "Network error. Check your internet and try again."
                            code == "ERROR_TOO_MANY_REQUESTS" ->
                                "Too many attempts. Please wait and try again."
                            else -> exception.localizedMessage ?: "Account sign-in failed. Please try again."
                        }
                    }
                }
            }
        )
    } else {
        MainScreen(
            selectedTab = selectedTab,
            onTabSelected = { selectedTab = it },
            phoneNumber = "+91 ${prefs.getString("phone", phone) ?: phone}",
            database = database,
            currentUserId = auth.currentUser?.uid.orEmpty(),
            connectionMessage = connectionMessage,
            onUpgradeAccount = { newPassword, callback -> upgradeAnonymousAccount(newPassword, callback) },
            callMessage = callMessage,
            incomingCallId = incomingCallId,
            outgoingCallActive = outgoingCallActive,
            microphoneMuted = microphoneMuted,
            speakerEnabled = speakerEnabled,
            onToggleMute = { microphoneMuted = !microphoneMuted; callManager?.setMicrophoneEnabled(!microphoneMuted) },
            onToggleSpeaker = { speakerEnabled = !speakerEnabled; callManager?.setSpeakerEnabled(speakerEnabled) },
            onStartCall = { number ->
                androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, VoiceCallForegroundService::class.java))
                outgoingCallActive = true
                callMessage = "Looking up number…"
                if (callManager != null) callManager.startCall(number)
                else callMessage = "Firebase account is not ready. Please wait and try again."
            },
            onAcceptCall = { id -> microphoneMuted = false; speakerEnabled = false; outgoingCallActive = false; callManager?.setMicrophoneEnabled(true); callManager?.setSpeakerEnabled(false); androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, VoiceCallForegroundService::class.java)); callManager?.acceptCall(id) },
            onRejectCall = { id -> outgoingCallActive = false; callManager?.rejectCall(id); context.stopService(Intent(context, VoiceCallForegroundService::class.java)) },
            onEndCall = { microphoneMuted = false; speakerEnabled = false; callManager?.setMicrophoneEnabled(true); callManager?.setSpeakerEnabled(false); callManager?.endCall(); context.stopService(Intent(context, VoiceCallForegroundService::class.java)) },
            onLogout = {
                callManager?.dispose()
                context.stopService(Intent(context, VoiceCallForegroundService::class.java))
                context.stopService(Intent(context, IncomingCallMonitorService::class.java))
                prefs.edit().remove("phone").apply()
                phone = ""
                isRegistered = false
                selectedTab = "Home"
            }
        )
    }
}

@Composable
private fun PhoneRegistrationScreen(
    phone: String,
    password: String,
    authMode: String,
    onAuthModeChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    error: String,
    busy: Boolean,
    onContinue: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightBg)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Verbunden", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Navy)
        Text("Connect Instantly. Talk Freely.", fontSize = 14.sp, color = Color.Gray)
        Spacer(Modifier.height(42.dp))
        Text("Welcome", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Navy)
        Spacer(Modifier.height(8.dp))
        Text(if (authMode == "Create") "Create your account with mobile number and password." else "Log in to your existing account.", color = Color.DarkGray)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(selected = authMode == "Create", onClick = { onAuthModeChange("Create") }, label = { Text("Create account") })
            FilterChip(selected = authMode == "Login", onClick = { onAuthModeChange("Login") }, label = { Text("Login") })
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = onPhoneChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Mobile number") },
            leadingIcon = { Text("+91", fontWeight = FontWeight.SemiBold) },
            placeholder = { Text("10-digit number") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            shape = RoundedCornerShape(14.dp),
            enabled = !busy
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Password (minimum 6 characters)") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
            enabled = !busy
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onContinue,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text(if (authMode == "Create") "Create account" else "Login", fontSize = 16.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "No OTP. Password is used for account recovery. Mobile number ownership is not verified.",
            color = Color.Gray,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun MainScreen(
    selectedTab: String,
    onTabSelected: (String) -> Unit,
    phoneNumber: String,
    database: DatabaseReference,
    currentUserId: String,
    connectionMessage: String,
    onUpgradeAccount: (String, (Boolean, String) -> Unit) -> Unit,
    callMessage: String,
    incomingCallId: String?,
    outgoingCallActive: Boolean,
    microphoneMuted: Boolean,
    speakerEnabled: Boolean,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onStartCall: (String) -> Unit,
    onAcceptCall: (String) -> Unit,
    onRejectCall: (String) -> Unit,
    onEndCall: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    var dialNumber by remember { mutableStateOf("") }
    var accountPassword by remember { mutableStateOf("") }
    var accountSecurityMessage by remember { mutableStateOf("") }
    var securingAccount by remember { mutableStateOf(false) }
    val callPrefs = remember { context.getSharedPreferences("verbunden_call_history", android.content.Context.MODE_PRIVATE) }
    val callHistory = remember { mutableStateListOf<String>().apply { addAll(callPrefs.getString("numbers", "").orEmpty().split("|").filter { it.isNotBlank() }) } }
    var contacts by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var contactsMessage by remember { mutableStateOf("Load your saved contacts to call them.") }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val loaded = mutableListOf<Pair<String, String>>()
            try {
                context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameIndex).orEmpty()
                        val number = cursor.getString(numberIndex).orEmpty().filter(Char::isDigit).takeLast(10)
                        if (number.length == 10 && loaded.none { it.second == number }) loaded.add(name to number)
                    }
                }
                contacts = loaded
                contactsMessage = if (loaded.isEmpty()) "No saved phone contacts found." else "Tap Call beside a contact."
            } catch (_: Exception) { contactsMessage = "Could not load contacts. Please try again." }
        } else contactsMessage = "Contacts permission was denied."
    }
    fun addToCallHistory(number: String) {
        val clean = number.filter(Char::isDigit).takeLast(10)
        if (clean.length == 10) {
            callHistory.remove(clean)
            callHistory.add(0, clean)
            while (callHistory.size > 25) callHistory.removeAt(callHistory.lastIndex)
            callPrefs.edit().putString("numbers", callHistory.joinToString("|")).apply()
        }
    }
    var pendingCall by remember { mutableStateOf<(() -> Unit)?>(null) }
    var permissionMessage by remember { mutableStateOf("") }
    var callSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(callMessage) {
        if (callMessage == "Call connected") {
            callSeconds = 0
            while (true) {
                delay(1000)
                callSeconds++
            }
        } else if (callMessage == "Call ended" || callMessage == "Call rejected") {
            callSeconds = 0
        }
    }
    DisposableEffect(incomingCallId, outgoingCallActive, callMessage) {
        val incomingRingtone = if (incomingCallId != null) RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)) else null
        if (android.os.Build.VERSION.SDK_INT >= 28) incomingRingtone?.isLooping = true
        incomingRingtone?.play()
        val ringback = if (incomingCallId == null && outgoingCallActive && callMessage != "Call connected" && callMessage != "Call ended" && callMessage != "Call rejected") {
            try { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 80) } catch (_: Exception) { null }
        } else null
        ringback?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 30000)
        onDispose {
            try { incomingRingtone?.stop() } catch (_: Exception) {}
            try { ringback?.stopTone(); ringback?.release() } catch (_: Exception) {}
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            permissionMessage = ""
            pendingCall?.invoke()
        } else {
            permissionMessage = "Microphone permission denied. Allow it in Android App settings to make calls."
        }
        pendingCall = null
    }
    fun withMicPermission(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            permissionMessage = ""
            action()
        } else {
            permissionMessage = "Please allow microphone access when Android asks."
            pendingCall = action
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    Scaffold(
        containerColor = LightBg,
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                listOf("Home", "Chats", "Calls", "Profile").forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { onTabSelected(tab) },
                        icon = {
                            Text(
                                when (tab) {
                                    "Home" -> "⌂"
                                    "Chats" -> "✉"
                                    "Calls" -> "☎"
                                    else -> "●"
                                },
                                fontSize = 20.sp
                            )
                        },
                        label = { Text(tab) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text("Verbunden", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Navy)
            Text("Connect Instantly. Talk Freely.", fontSize = 13.sp, color = Color.Gray)
            Spacer(Modifier.height(28.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Navy)
            ) {
                Column(Modifier.padding(24.dp)) {
                    Text("Stay connected.", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Talk to your people, anytime.", color = Color.LightGray, fontSize = 14.sp)
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = { onTabSelected("Calls") }) {
                        Text("Start a call")
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                when (selectedTab) {
                    "Home" -> "Welcome to Verbunden"
                    "Chats" -> "Your Chats"
                    "Calls" -> "Your Calls"
                    else -> "Your Profile"
                },
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Navy
            )
            Spacer(Modifier.height(14.dp))
            if (selectedTab == "Calls") {
                if (incomingCallId != null) {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Incoming call", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Navy)
                            Spacer(Modifier.height(12.dp))
                            Text(callMessage, fontSize = 17.sp, color = Color.DarkGray)
                            Spacer(Modifier.height(24.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Button(onClick = { withMicPermission { onAcceptCall(incomingCallId) } }) { Text("Accept") }
                                OutlinedButton(onClick = { onRejectCall(incomingCallId) }) { Text("Reject") }
                            }
                        }
                    }
                } else if (callMessage.startsWith("Calling") || callMessage.contains("Connecting") || callMessage == "Call connected") {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Navy)) {
                        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (callMessage == "Call connected") "In call" else "Calling…", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Spacer(Modifier.height(12.dp))
                            Text(callMessage, fontSize = 16.sp, color = Color.LightGray)
                            if (callMessage == "Call connected") {
                                Spacer(Modifier.height(12.dp))
                                Text(String.format("%02d:%02d", callSeconds / 60, callSeconds % 60), fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                            Spacer(Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = onToggleMute) { Text(if (microphoneMuted) "Unmute" else "Mute") }
                                OutlinedButton(onClick = onToggleSpeaker) { Text(if (speakerEnabled) "Earpiece" else "Speaker") }
                            }
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = onEndCall, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))) { Text("End call") }
                        }
                    }
                } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Enter mobile number", color = Color.Gray, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (dialNumber.isEmpty()) "Enter number" else dialNumber,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Navy
                        )
                        Spacer(Modifier.height(18.dp))
                        val keys = listOf(
                            listOf("1", "2", "3"),
                            listOf("4", "5", "6"),
                            listOf("7", "8", "9"),
                            listOf("*", "0", "⌫")
                        )
                        keys.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { key ->
                                    OutlinedButton(
                                        onClick = {
                                            dialNumber = when (key) {
                                                "⌫" -> dialNumber.dropLast(1)
                                                else -> if (dialNumber.length < 15) dialNumber + key else dialNumber
                                            }
                                        },
                                        modifier = Modifier.weight(1f).height(58.dp),
                                        shape = RoundedCornerShape(16.dp)
                                    ) {
                                        Text(key, fontSize = 23.sp, color = Navy)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        Button(
                            onClick = {
                                permissionMessage = "Starting call…"
                                withMicPermission { addToCallHistory(dialNumber); onStartCall(dialNumber) }
                            },
                            enabled = dialNumber.filter(Char::isDigit).length >= 10,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) { Text("Call") }
                        Spacer(Modifier.height(10.dp))
                        Text(if (permissionMessage.isNotEmpty()) permissionMessage else callMessage, color = Blue, fontSize = 14.sp)
                        if (incomingCallId != null) {
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { withMicPermission { onAcceptCall(incomingCallId) } }) { Text("Accept") }
                                OutlinedButton(onClick = { onRejectCall(incomingCallId) }) { Text("Reject") }
                            }
                        } else if (callMessage.contains("Calling") || callMessage.contains("Connecting") || callMessage.contains("connected")) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = onEndCall) { Text("End call") }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Both people must be registered on Verbunden. Calls may need a TURN relay on some networks.",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                }
                }
                Spacer(Modifier.height(16.dp))
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Contacts", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Navy)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Load contacts") }
                        Text(contactsMessage, color = Color.Gray, fontSize = 12.sp)
                        contacts.take(40).forEach { contact ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(contact.first, color = Navy, fontWeight = FontWeight.SemiBold)
                                    Text(contact.second, color = Color.Gray, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    dialNumber = contact.second
                                    withMicPermission { addToCallHistory(contact.second); onStartCall(contact.second) }
                                }) { Text("Call") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Recent calls", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Navy)
                        if (callHistory.isEmpty()) Text("No recent calls yet.", color = Color.Gray)
                        callHistory.forEach { number ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(number, color = Navy)
                                TextButton(onClick = {
                                    dialNumber = number
                                    withMicPermission { addToCallHistory(number); onStartCall(number) }
                                }) { Text("Call again") }
                            }
                        }
                    }
                }
            } else if (selectedTab == "Chats") {
                ChatScreen(database = database, currentUserId = currentUserId, currentPhone = phoneNumber)
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text(
                            if (selectedTab == "Profile") "Mobile number: $phoneNumber" else connectionMessage,
                            color = Color.DarkGray,
                            fontSize = 15.sp
                        )
                        if (selectedTab == "Profile") {
                            Spacer(Modifier.height(16.dp))
                            Text("Secure your account for reinstall recovery", color = Navy, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = accountPassword,
                                onValueChange = { accountPassword = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Create password (minimum 6 characters)") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                enabled = !securingAccount
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = {
                                if (accountPassword.length < 6) accountSecurityMessage = "Password must be at least 6 characters."
                                else {
                                    securingAccount = true
                                    onUpgradeAccount(accountPassword) { ok, message ->
                                        securingAccount = false
                                        accountSecurityMessage = if (ok) "Account secured. Use this number and password after reinstall." else message
                                        if (ok) accountPassword = ""
                                    }
                                }
                            }, enabled = !securingAccount, modifier = Modifier.fillMaxWidth()) {
                                Text(if (securingAccount) "Securing…" else "Set account password")
                            }
                            if (accountSecurityMessage.isNotEmpty()) Text(accountSecurityMessage, color = Blue, fontSize = 12.sp)
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onLogout) { Text("Log out") }
                        }
                    }
                }
            }
        }
    }
}
