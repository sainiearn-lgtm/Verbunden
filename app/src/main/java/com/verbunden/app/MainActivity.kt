package com.verbunden.app

import android.os.Bundle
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
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue

private val Navy = Color(0xFF101B35)
private val Blue = Color(0xFF4263EB)
private val LightBg = Color(0xFFF4F6FC)
private const val DATABASE_URL = "https://verbunden-4164c-default-rtdb.asia-southeast1.firebasedatabase.app"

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
                VerbundenApp()
            }
        }
    }
}

@Composable
fun VerbundenApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("verbunden_user", android.content.Context.MODE_PRIVATE) }
    val auth = remember { FirebaseAuth.getInstance() }
    val database = remember { FirebaseDatabase.getInstance(DATABASE_URL).reference }

    var phone by remember { mutableStateOf(prefs.getString("phone", "") ?: "") }
    var isRegistered by remember { mutableStateOf(prefs.getString("phone", null) != null) }
    var selectedTab by remember { mutableStateOf("Home") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var connectionMessage by remember { mutableStateOf("Connecting securely…") }
    var callMessage by remember { mutableStateOf("Ready to call") }
    var incomingCallId by remember { mutableStateOf<String?>(null) }
    var outgoingCallActive by remember { mutableStateOf(false) }
    val callManager = remember(auth.currentUser?.uid) {
        if (auth.currentUser != null) VoiceCallManager(context, database) { message, incomingId ->
            callMessage = message
            incomingCallId = incomingId?.takeIf { message.startsWith("Incoming call") }
            if (message.startsWith("Incoming call")) outgoingCallActive = false
            if (message == "Call connected" || message == "Call ended" || message == "Call rejected") outgoingCallActive = false
        } else null
    }

    fun connectUser(number: String, onComplete: (Boolean, String) -> Unit) {
        val currentUser = auth.currentUser
        val authTask = if (currentUser != null) null else auth.signInAnonymously()
        if (currentUser != null) {
            database.child("users").child(currentUser.uid).updateChildren(
                mapOf("phone" to "+91$number", "updatedAt" to ServerValue.TIMESTAMP)
            ).addOnSuccessListener {
                database.child("phoneIndex").child(number).setValue(mapOf("uid" to currentUser.uid))
                    .addOnSuccessListener { onComplete(true, "Firebase connected") }
                    .addOnFailureListener { onComplete(false, it.localizedMessage ?: "Phone lookup setup failed") }
            }.addOnFailureListener {
                onComplete(false, it.localizedMessage ?: "Database connection failed")
            }
        } else {
            authTask!!
                .addOnSuccessListener { result ->
                    val uid = result.user?.uid
                    if (uid == null) {
                        onComplete(false, "Could not create account")
                    } else {
                        database.child("users").child(uid).updateChildren(
                            mapOf(
                                "phone" to "+91$number",
                                "createdAt" to ServerValue.TIMESTAMP,
                                "updatedAt" to ServerValue.TIMESTAMP
                            )
                        ).addOnSuccessListener {
                            database.child("phoneIndex").child(number).setValue(mapOf("uid" to uid))
                                .addOnSuccessListener { onComplete(true, "Firebase connected") }
                                .addOnFailureListener { onComplete(false, it.localizedMessage ?: "Phone lookup setup failed") }
                        }.addOnFailureListener {
                            onComplete(false, it.localizedMessage ?: "Database connection failed")
                        }
                    }
                }
                .addOnFailureListener {
                    onComplete(false, it.localizedMessage ?: "Anonymous sign-in failed")
                }
        }
    }

    LaunchedEffect(isRegistered) {
        if (isRegistered && phone.length == 10) {
            connectionMessage = "Connecting securely…"
            connectUser(phone) { ok, message ->
                connectionMessage = if (ok) "Firebase connected" else message
            }
        }
    }

    if (!isRegistered) {
        PhoneRegistrationScreen(
            phone = phone,
            onPhoneChange = {
                phone = it.filter(Char::isDigit).take(10)
                error = ""
            },
            error = error,
            busy = busy,
            onContinue = {
                if (phone.length != 10) {
                    error = "Enter a valid 10-digit mobile number"
                } else {
                    busy = true
                    connectUser(phone) { ok, message ->
                        busy = false
                        if (ok) {
                            prefs.edit().putString("phone", phone).apply()
                            error = ""
                            isRegistered = true
                            connectionMessage = message
                        } else {
                            error = message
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
            connectionMessage = connectionMessage,
            callMessage = callMessage,
            incomingCallId = incomingCallId,
            outgoingCallActive = outgoingCallActive,
            onStartCall = { number ->
                outgoingCallActive = true
                callMessage = "Looking up number…"
                if (callManager != null) callManager.startCall(number)
                else callMessage = "Firebase account is not ready. Please wait and try again."
            },
            onAcceptCall = { id -> outgoingCallActive = false; callManager?.acceptCall(id) },
            onRejectCall = { id -> outgoingCallActive = false; callManager?.rejectCall(id) },
            onEndCall = { callManager?.endCall() },
            onLogout = {
                callManager?.dispose()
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
        Text("Enter your mobile number to get started.", color = Color.DarkGray)
        Spacer(Modifier.height(24.dp))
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
            else Text("Continue", fontSize = 16.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "No OTP required. Your number is not verified.",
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
    connectionMessage: String,
    callMessage: String,
    incomingCallId: String?,
    outgoingCallActive: Boolean,
    onStartCall: (String) -> Unit,
    onAcceptCall: (String) -> Unit,
    onRejectCall: (String) -> Unit,
    onEndCall: () -> Unit,
    onLogout: () -> Unit
) {
    var dialNumber by remember { mutableStateOf("") }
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
    val context = LocalContext.current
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
                            Spacer(Modifier.height(24.dp))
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
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text(
                            when (selectedTab) {
                                "Chats" -> "Chat feature is not connected yet."
                                "Profile" -> "Mobile number: $phoneNumber"
                                else -> connectionMessage
                            },
                            color = Color.DarkGray,
                            fontSize = 15.sp
                        )
                        if (selectedTab == "Profile") {
                            Spacer(Modifier.height(16.dp))
                            OutlinedButton(onClick = onLogout) {
                                Text("Log out")
                            }
                        }
                    }
                }
            }
        }
    }
}
