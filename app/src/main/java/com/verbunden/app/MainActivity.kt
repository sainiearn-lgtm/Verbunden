package com.verbunden.app

import android.content.Context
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

private val Navy = Color(0xFF101B35)
private val Blue = Color(0xFF4263EB)
private val LightBg = Color(0xFFF4F6FC)
private const val PREFS = "verbunden_prefs"
private const val PHONE_KEY = "phone_number"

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
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var phone by remember { mutableStateOf(prefs.getString(PHONE_KEY, "") ?: "") }
    var isRegistered by remember { mutableStateOf(phone.length == 10) }
    var selectedTab by remember { mutableStateOf("Home") }
    var error by remember { mutableStateOf("") }

    if (!isRegistered) {
        PhoneRegistrationScreen(
            phone = phone,
            onPhoneChange = {
                phone = it.filter(Char::isDigit).take(10)
                error = ""
            },
            error = error,
            onContinue = {
                if (phone.length != 10) {
                    error = "Enter a valid 10-digit mobile number"
                } else {
                    prefs.edit().putString(PHONE_KEY, phone).apply()
                    isRegistered = true
                }
            }
        )
    } else {
        MainScreen(
            selectedTab = selectedTab,
            onTabSelected = { selectedTab = it },
            phoneNumber = phone,
            onLogout = {
                prefs.edit().remove(PHONE_KEY).apply()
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
            isError = error.isNotEmpty(),
            shape = RoundedCornerShape(14.dp)
        )
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Continue", fontSize = 16.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "No OTP or name required at this stage.",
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
                            "Profile" -> "Mobile number: +91 $phoneNumber"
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
