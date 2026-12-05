package com.verbunden.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

private val Navy = Color(0xFF101B35)
private val Blue = Color(0xFF4263EB)
private val LightBg = Color(0xFFF4F6FC)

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
    val activity = context as ComponentActivity
    val auth = remember { FirebaseAuth.getInstance() }

    var phone by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var isRegistered by remember { mutableStateOf(auth.currentUser != null) }
    var selectedTab by remember { mutableStateOf("Home") }
    var error by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    fun completeSignIn(credential: PhoneAuthCredential) {
        auth.signInWithCredential(credential)
            .addOnCompleteListener(activity) { task ->
                sending = false
                if (task.isSuccessful) {
                    error = ""
                    status = ""
                    isRegistered = true
                } else {
                    error = task.exception?.localizedMessage ?: "OTP verification failed. Please try again."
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
            otp = otp,
            onOtpChange = {
                otp = it.filter(Char::isDigit).take(6)
                error = ""
            },
            otpSent = verificationId != null,
            sending = sending,
            error = error,
            status = status,
            onSendCode = {
                if (phone.length != 10) {
                    error = "Enter a valid 10-digit mobile number"
                } else {
                    sending = true
                    error = ""
                    status = "Requesting OTP..."
                    val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                        override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                            status = "Phone number verified"
                            completeSignIn(credential)
                        }

                        override fun onVerificationFailed(e: FirebaseException) {
                            sending = false
                            status = ""
                            error = e.localizedMessage ?: "Could not send OTP. Check Firebase settings."
                        }

                        override fun onCodeSent(
                            id: String,
                            token: PhoneAuthProvider.ForceResendingToken
                        ) {
                            verificationId = id
                            sending = false
                            status = "OTP sent to +91 $phone"
                        }
                    }
                    val options = PhoneAuthOptions.newBuilder(auth)
                        .setPhoneNumber("+91$phone")
                        .setTimeout(60L, TimeUnit.SECONDS)
                        .setActivity(activity)
                        .setCallbacks(callbacks)
                        .build()
                    PhoneAuthProvider.verifyPhoneNumber(options)
                }
            },
            onVerifyCode = {
                val id = verificationId
                if (otp.length != 6) {
                    error = "Enter the 6-digit OTP"
                } else if (id == null) {
                    error = "Please request an OTP first"
                } else {
                    sending = true
                    error = ""
                    status = "Verifying OTP..."
                    completeSignIn(PhoneAuthProvider.getCredential(id, otp))
                }
            }
        )
    } else {
        MainScreen(
            selectedTab = selectedTab,
            onTabSelected = { selectedTab = it },
            phoneNumber = auth.currentUser?.phoneNumber ?: "",
            onLogout = {
                auth.signOut()
                phone = ""
                otp = ""
                verificationId = null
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
    otp: String,
    onOtpChange: (String) -> Unit,
    otpSent: Boolean,
    sending: Boolean,
    error: String,
    status: String,
    onSendCode: () -> Unit,
    onVerifyCode: () -> Unit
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
        Text("Verify your mobile number to get started.", color = Color.DarkGray)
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
            enabled = !otpSent && !sending,
            shape = RoundedCornerShape(14.dp)
        )
        if (otpSent) {
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = otp,
                onValueChange = onOtpChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("6-digit OTP") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                shape = RoundedCornerShape(14.dp)
            )
        }
        if (status.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(status, color = Blue, fontSize = 13.sp)
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))
        if (!otpSent) {
            Button(
                onClick = onSendCode,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (sending) "Sending..." else "Send OTP", fontSize = 16.sp)
            }
        } else {
            Button(
                onClick = onVerifyCode,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (sending) "Verifying..." else "Verify & Continue", fontSize = 16.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Firebase will send a verification code by SMS.",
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
    onLogout: () -> Unit
) {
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        when (selectedTab) {
                            "Chats" -> "Chat feature is not connected yet."
                            "Calls" -> "Voice and video calling are not connected yet."
                            "Profile" -> "Verified mobile number: $phoneNumber"
                            else -> "Your contacts will appear here after backend setup."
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
