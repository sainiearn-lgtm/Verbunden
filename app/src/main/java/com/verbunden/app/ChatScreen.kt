package com.verbunden.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.database.*

private data class VerbundenChatMessage(
    val id: String,
    val senderId: String,
    val text: String,
    val timestamp: Long
)

private data class VerbundenChatConversation(
    val chatId: String,
    val otherUid: String,
    val phone: String,
    val lastMessage: String,
    val updatedAt: Long
)

@Composable
fun ChatScreen(database: DatabaseReference, currentUserId: String, currentPhone: String) {
    var conversations by remember { mutableStateOf<List<VerbundenChatConversation>>(emptyList()) }
    var messages by remember { mutableStateOf<List<VerbundenChatMessage>>(emptyList()) }
    var selected by remember { mutableStateOf<VerbundenChatConversation?>(null) }
    var newNumber by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Your messages are private to your Verbunden account.") }
    var busy by remember { mutableStateOf(false) }

    DisposableEffect(database, currentUserId) {
        val ref = database.child("userChats").child(currentUserId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                conversations = snapshot.children.mapNotNull { item ->
                    val chatId = item.key ?: return@mapNotNull null
                    val otherUid = item.child("otherUid").getValue(String::class.java) ?: return@mapNotNull null
                    VerbundenChatConversation(
                        chatId = chatId,
                        otherUid = otherUid,
                        phone = item.child("phone").getValue(String::class.java) ?: otherUid,
                        lastMessage = item.child("lastMessage").getValue(String::class.java) ?: "",
                        updatedAt = item.child("updatedAt").getValue(Long::class.java) ?: 0L
                    )
                }.sortedByDescending { it.updatedAt }
            }
            override fun onCancelled(error: DatabaseError) { status = "Could not load chats: ${error.message}" }
        }
        ref.addValueEventListener(listener)
        onDispose { ref.removeEventListener(listener) }
    }

    DisposableEffect(selected?.chatId) {
        val chat = selected
        if (chat == null) {
            messages = emptyList()
            onDispose { }
        } else {
            val ref = database.child("chats").child(chat.chatId).child("messages")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    messages = snapshot.children.mapNotNull { item ->
                        val id = item.key ?: return@mapNotNull null
                        val text = item.child("text").getValue(String::class.java) ?: return@mapNotNull null
                        VerbundenChatMessage(
                            id = id,
                            senderId = item.child("senderId").getValue(String::class.java) ?: "",
                            text = text,
                            timestamp = item.child("timestamp").getValue(Long::class.java) ?: 0L
                        )
                    }.sortedBy { it.timestamp }
                }
                override fun onCancelled(error: DatabaseError) { status = "Could not load messages: ${error.message}" }
            }
            ref.limitToLast(100).addValueEventListener(listener)
            onDispose { ref.removeEventListener(listener) }
        }
    }

    fun startChat() {
        val number = newNumber.filter(Char::isDigit).takeLast(10)
        if (number.length != 10) {
            status = "Enter a valid 10-digit Verbunden mobile number."
            return
        }
        busy = true
        status = "Checking Verbunden registration…"
        database.child("phoneIndex").child(number).get()
            .addOnSuccessListener { index ->
                val otherUid = index.child("uid").getValue(String::class.java)
                if (otherUid.isNullOrBlank()) {
                    busy = false
                    status = "This number is not registered on Verbunden."
                } else if (otherUid == currentUserId) {
                    busy = false
                    status = "You cannot chat with your own number."
                } else {
                    val chatId = listOf(currentUserId, otherUid).sorted().joinToString("_")
                    database.child("users").child(otherUid).child("phone").get()
                        .addOnSuccessListener { profile ->
                            val otherPhone = profile.getValue(String::class.java) ?: "+91$number"
                            val now = System.currentTimeMillis()
                            val metadata = mapOf(
                                "otherUid" to otherUid,
                                "phone" to otherPhone,
                                "lastMessage" to "",
                                "updatedAt" to now
                            )
                            val updates = mapOf<String, Any>(
                                "/userChats/$currentUserId/$chatId" to metadata,
                                "/userChats/$otherUid/$chatId" to mapOf(
                                    "otherUid" to currentUserId,
                                    "phone" to currentPhone,
                                    "lastMessage" to "",
                                    "updatedAt" to now
                                )
                            )
                            database.updateChildren(updates)
                                .addOnSuccessListener {
                                    busy = false
                                    newNumber = ""
                                    status = "Chat ready."
                                    selected = VerbundenChatConversation(chatId, otherUid, otherPhone, "", now)
                                }
                                .addOnFailureListener {
                                    busy = false
                                    status = it.localizedMessage ?: "Could not create chat. Check Firebase Database rules."
                                }
                        }
                        .addOnFailureListener {
                            busy = false
                            status = it.localizedMessage ?: "Could not load registered user."
                        }
                }
            }
            .addOnFailureListener {
                busy = false
                status = it.localizedMessage ?: "Could not check registration. Check internet and Firebase rules."
            }
    }

    fun sendMessage() {
        val chat = selected ?: return
        val body = draft.trim()
        if (body.isEmpty()) return
        if (body.length > 4000) {
            status = "Message is too long (maximum 4000 characters)."
            return
        }
        val ref = database.child("chats").child(chat.chatId).child("messages").push()
        val now = System.currentTimeMillis()
        val message = mapOf(
            "senderId" to currentUserId,
            "text" to body,
            "timestamp" to now
        )
        val updates = mapOf<String, Any>(
            "/chats/${chat.chatId}/messages/${ref.key}" to message,
            "/userChats/$currentUserId/${chat.chatId}/lastMessage" to body,
            "/userChats/$currentUserId/${chat.chatId}/updatedAt" to now,
            "/userChats/${chat.otherUid}/${chat.chatId}/lastMessage" to body,
            "/userChats/${chat.otherUid}/${chat.chatId}/updatedAt" to now
        )
        database.updateChildren(updates)
            .addOnSuccessListener { draft = ""; status = "Message sent." }
            .addOnFailureListener { status = it.localizedMessage ?: "Message could not be sent. Check Firebase Database rules." }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selected == null) {
            Text("Your Chats", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF101B35))
            OutlinedTextField(
                value = newNumber,
                onValueChange = { newNumber = it.filter(Char::isDigit).take(10) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Start chat with mobile number") },
                leadingIcon = { Text("+91") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                enabled = !busy
            )
            Button(onClick = { startChat() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Checking…" else "Start new chat")
            }
            Text(status, color = Color.Gray, fontSize = 12.sp)
            if (conversations.isEmpty()) {
                Text("No chats yet. Enter a registered Verbunden number to start chatting.", color = Color.Gray)
            } else {
                conversations.forEach { chat ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { selected = chat; status = "" },
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(chat.phone, fontWeight = FontWeight.SemiBold, color = Color(0xFF101B35))
                            if (chat.lastMessage.isNotBlank()) Text(chat.lastMessage, color = Color.Gray, maxLines = 1)
                            else Text("Start a conversation", color = Color.Gray, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            val chat = selected!!
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { selected = null; messages = emptyList() }) { Text("‹ Back") }
                Column(Modifier.weight(1f)) {
                    Text(chat.phone, fontWeight = FontWeight.Bold, color = Color(0xFF101B35))
                    Text("Verbunden chat", color = Color.Gray, fontSize = 11.sp)
                }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 430.dp)
                    .background(Color(0xFFEFF2F8), RoundedCornerShape(16.dp))
                    .verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty()) Text("Say hello 👋", color = Color.Gray)
                messages.forEach { msg ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.senderId == currentUserId) Arrangement.End else Arrangement.Start) {
                        Surface(
                            color = if (msg.senderId == currentUserId) Color(0xFFDCE8FF) else Color.White,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.widthIn(max = 280.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(msg.text, color = Color(0xFF17233D))
                                Text(
                                    if (msg.timestamp > 0) java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(msg.timestamp)) else "",
                                    color = Color.Gray,
                                    fontSize = 10.sp,
                                    modifier = Modifier.align(Alignment.End)
                                )
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(4000) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message") },
                    maxLines = 4
                )
                Button(onClick = { sendMessage() }, enabled = draft.isNotBlank()) { Text("Send") }
            }
            Text(status, color = Color.Gray, fontSize = 11.sp)
        }
    }
}
