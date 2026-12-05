
package com.verbunden.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Navy = Color(0xFF101B35)
private val Blue = Color(0xFF4263EB)
private val LightBg = Color(0xFFF4F6FC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                VerbundenApp()
            }
        }
    }
}

@Composable
fun VerbundenApp() {
    var selectedTab by remember { mutableStateOf("Home") }

    Scaffold(
        containerColor = LightBg,
        bottomBar = {
            NavigationBar(
                containerColor = Color.White
            ) {
                listOf("Home", "Chats", "Calls", "Profile").forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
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
            Text(
                "Verbunden",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Navy
            )

            Text(
                "Connect Instantly. Talk Freely.",
                fontSize = 13.sp,
                color = Color.Gray
            )

            Spacer(modifier = Modifier.height(28.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Navy
                )
            ) {
                Column(
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        "Stay connected.",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        "Talk to your people, anytime.",
                        color = Color.LightGray,
                        fontSize = 14.sp
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = { selectedTab = "Calls" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Blue
                        )
                    ) {
                        Text("Start a call")
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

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

            Spacer(modifier = Modifier.height(14.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Color.White
                )
            ) {
                Column(
                    modifier = Modifier.padding(20.dp)
                ) {
                    Text(
                        when (selectedTab) {
                            "Chats" -> "Your conversations will appear here."
                            "Calls" -> "Your call history will appear here."
                            "Profile" -> "Your account details will appear here."
                            else -> "Your contacts will appear here."
                        },
                        color = Color.DarkGray,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}
