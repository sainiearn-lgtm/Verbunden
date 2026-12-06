package com.verbunden.app

import android.content.Context
import android.media.AudioManager
import org.webrtc.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import org.json.JSONObject

class VoiceCallManager(
    context: Context,
    private val database: DatabaseReference,
    private val onState: (String, String?) -> Unit
) {
    private val appContext = context.applicationContext
    private val auth = FirebaseAuth.getInstance()
    private var factory: PeerConnectionFactory
    private var peer: PeerConnection? = null
    private var localAudio: AudioTrack? = null
    private var audioSource: AudioSource? = null
    private var activeCallId: String? = null
    private var isCaller = false
    private var isConnected = false
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var remoteDescriptionSet = false
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
    private var incomingListener: ValueEventListener? = null
    private var statusListener: ValueEventListener? = null
    private var answerListener: ValueEventListener? = null
    private var candidateListener: ChildEventListener? = null

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
        startIncomingListener()
    }

    private fun uid(): String? = auth.currentUser?.uid

    fun setMicrophoneEnabled(enabled: Boolean) { localAudio?.setEnabled(enabled) }

    fun setSpeakerEnabled(enabled: Boolean) {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION")
        run { audioManager.isSpeakerphoneOn = enabled }
    }

    fun registerPhone(number: String, done: (Boolean, String) -> Unit) {
        val userId = uid()
        if (userId == null) {
            done(false, "Firebase account is not ready")
            return
        }
        val digits = number.filter(Char::isDigit)
        database.child("phoneIndex").child(digits).setValue(mapOf("uid" to userId))
            .addOnSuccessListener { done(true, "Number ready for Verbunden calls") }
            .addOnFailureListener { done(false, it.localizedMessage ?: "Could not register number") }
    }

    fun startCall(username: String) {
        val myUid = uid()
        val name = username.trim().removePrefix("@").lowercase()
        if (myUid == null) {
            onState("Firebase account is not ready", null)
            return
        }
        onState("Finding @$name…", null)
        database.child("usernameIndex").child(name).get()
            .addOnSuccessListener { snap ->
                val usernameUid = snap.child("uid").getValue(String::class.java)
                if (!usernameUid.isNullOrBlank()) {
                    finishUserLookup(myUid, usernameUid, name)
                } else {
                    val digits = name.filter(Char::isDigit)
                    if (digits.length in 10..15) {
                        database.child("phoneIndex").child(digits).get()
                            .addOnSuccessListener { legacy ->
                                val legacyUid = legacy.child("uid").getValue(String::class.java)
                                if (legacyUid.isNullOrBlank()) onState("This username is not registered on Verbunden", null)
                                else finishUserLookup(myUid, legacyUid, digits)
                            }
                            .addOnFailureListener { onState(it.localizedMessage ?: "Could not find user", null) }
                    } else {
                        onState("This username is not registered on Verbunden", null)
                    }
                }
            }
            .addOnFailureListener { onState(it.localizedMessage ?: "Could not find username", null) }
    }

    private fun finishUserLookup(myUid: String, otherUid: String, label: String) {
        if (otherUid == myUid) {
            onState("You cannot call your own account", null)
        } else {
            createOutgoingCall(myUid, otherUid, label)
        }
    }

    private fun createOutgoingCall(myUid: String, otherUid: String, username: String) {
        val callRef = database.child("calls").push()
        val id = callRef.key ?: run {
            onState("Could not create call", null)
            return
        }
        activeCallId = id
        isCaller = true
        isConnected = false
        val payload = mapOf(
            "callerUid" to myUid,
            "calleeUid" to otherUid,
            "callerUsername" to username,\n            "callerPhone" to username,
            "status" to "ringing",
            "createdAt" to ServerValue.TIMESTAMP
        )
        callRef.setValue(payload).addOnSuccessListener {
            database.child("incoming").child(otherUid).child(id).setValue(true)
                .addOnSuccessListener {
                    onState("Calling @$username…", id)
                    preparePeer(true, id)
                    createOffer(id)
                    watchCallStatus(id)
                }
                .addOnFailureListener { onState(it.localizedMessage ?: "Could not send call invite", null) }
        }.addOnFailureListener { onState(it.localizedMessage ?: "Could not create call", null) }
    }

    private fun startIncomingListener() {
        val myUid = uid() ?: return
        val ref = database.child("incoming").child(myUid)
        incomingListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (activeCallId != null) return
                val first = snapshot.children.firstOrNull() ?: return
                val id = first.key ?: return
                database.child("calls").child(id).get().addOnSuccessListener { call ->
                    if (call.child("status").getValue(String::class.java) == "ringing") {
                        val from = call.child("callerUsername").getValue(String::class.java) ?: call.child("callerPhone").getValue(String::class.java) ?: "Unknown"
                        onState("Incoming call from @$from", id)
                    } else {
                        ref.child(id).removeValue()
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {
                onState(error.message, null)
            }
        }
        ref.addValueEventListener(incomingListener!!)
    }

    fun acceptCall(callId: String) {
        val myUid = uid() ?: return
        activeCallId = callId
        isCaller = false
        isConnected = false
        database.child("incoming").child(myUid).child(callId).removeValue()
        database.child("calls").child(callId).updateChildren(mapOf("status" to "connecting"))
        preparePeer(false, callId)
        database.child("calls").child(callId).child("offer")
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val sdp = snapshot.child("sdp").getValue(String::class.java)
                    if (sdp.isNullOrBlank()) {
                        onState("Caller offer is not ready. Try again.", callId)
                        return
                    }
                    val type = SessionDescription.Type.OFFER
                    peer?.setRemoteDescription(object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                            remoteDescriptionSet = true
                            flushRemoteCandidates()
                            listenForCandidates(callId, true)
                            createAnswer(callId)
                            watchCallStatus(callId)
                            onState("Connecting call…", callId)
                        }
                        override fun onSetFailure(error: String) {
                            onState("Offer error: $error", callId)
                        }
                    }, SessionDescription(type, sdp))
                }
                override fun onCancelled(error: DatabaseError) { onState(error.message, callId) }
            })
    }

    private fun preparePeer(caller: Boolean, callId: String) {
        closePeer()
        remoteDescriptionSet = false
        pendingRemoteCandidates.clear()
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(iceServers)
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        peer = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                if (state == PeerConnection.IceConnectionState.CONNECTED) { isConnected = true; onState("Call connected", callId) }
                if (state == PeerConnection.IceConnectionState.FAILED) onState("Network connection failed. TURN server may be needed.", callId)
                if (state == PeerConnection.IceConnectionState.DISCONNECTED) onState("Call connection interrupted", callId)
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
            override fun onIceCandidate(candidate: IceCandidate) {
                val side = if (caller) "callerCandidates" else "calleeCandidates"
                database.child("calls").child(callId).child(side).push().setValue(
                    mapOf("sdpMid" to candidate.sdpMid, "sdpMLineIndex" to candidate.sdpMLineIndex, "sdp" to candidate.sdp)
                )
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {}
            override fun onTrack(transceiver: RtpTransceiver) {}
        })
        val constraints = MediaConstraints()
        audioSource = factory.createAudioSource(constraints)
        localAudio = factory.createAudioTrack("verbunden_audio", audioSource)
        peer?.addTrack(localAudio, listOf("verbunden_stream"))
        listenForCandidates(callId, !caller)
        if (caller) listenForAnswer(callId)
    }

    private fun createOffer(callId: String) {
        peer?.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(description: SessionDescription) {
                peer?.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        database.child("calls").child(callId).child("offer")
                            .setValue(mapOf("type" to "offer", "sdp" to description.description))
                    }
                    override fun onSetFailure(error: String) { onState("Offer setup failed: $error", callId) }
                }, description)
            }
            override fun onCreateFailure(error: String) { onState("Could not start call: $error", callId) }
        }, MediaConstraints())
    }

    private fun createAnswer(callId: String) {
        peer?.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(description: SessionDescription) {
                peer?.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        database.child("calls").child(callId).child("answer")
                            .setValue(mapOf("type" to "answer", "sdp" to description.description))
                        database.child("calls").child(callId).child("status").setValue("connecting")
                    }
                    override fun onSetFailure(error: String) { onState("Answer setup failed: $error", callId) }
                }, description)
            }
            override fun onCreateFailure(error: String) { onState("Could not answer: $error", callId) }
        }, MediaConstraints())
    }

    private fun listenForAnswer(callId: String) {
        val ref = database.child("calls").child(callId).child("answer")
        answerListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val sdp = snapshot.child("sdp").getValue(String::class.java) ?: return
                if (remoteDescriptionSet) return
                peer?.setRemoteDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() { remoteDescriptionSet = true; flushRemoteCandidates(); onState("Connecting call…", callId) }
                    override fun onSetFailure(error: String) { onState("Answer error: $error", callId) }
                }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
            }
            override fun onCancelled(error: DatabaseError) { onState(error.message, callId) }
        }
        ref.addValueEventListener(answerListener!!)
    }

    private fun listenForCandidates(callId: String, remoteIsCaller: Boolean) {
        val side = if (remoteIsCaller) "callerCandidates" else "calleeCandidates"
        val ref = database.child("calls").child(callId).child(side)
        candidateListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val mid = snapshot.child("sdpMid").getValue(String::class.java)
                val line = snapshot.child("sdpMLineIndex").getValue(Int::class.java) ?: 0
                val sdp = snapshot.child("sdp").getValue(String::class.java) ?: return
                val candidate = IceCandidate(mid, line, sdp)
                if (remoteDescriptionSet) peer?.addIceCandidate(candidate) else pendingRemoteCandidates.add(candidate)
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addChildEventListener(candidateListener!!)
    }

    private fun flushRemoteCandidates() {
        pendingRemoteCandidates.forEach { peer?.addIceCandidate(it) }
        pendingRemoteCandidates.clear()
    }

    private fun watchCallStatus(callId: String) {
        val ref = database.child("calls").child(callId).child("status")
        statusListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                when (snapshot.getValue(String::class.java)) {
                    "accepted", "connecting" -> if (!isConnected) onState("Connecting call…", callId)
                    "rejected" -> {
                        onState("Call rejected", null)
                        cleanupLocal()
                    }
                    "ended" -> {
                        onState("Call ended", null)
                        cleanupLocal()
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(statusListener!!)
    }

    fun endCall() {
        val id = activeCallId ?: return
        database.child("calls").child(id).child("status").setValue("ended")
        onState("Call ended", null)
        cleanupLocal()
    }

    fun rejectCall(callId: String) {
        database.child("calls").child(callId).child("status").setValue("rejected")
        uid()?.let { database.child("incoming").child(it).child(callId).removeValue() }
        onState("Call rejected", null)
    }

    private fun cleanupLocal() {
        activeCallId?.let { id ->
            answerListener?.let { database.child("calls").child(id).child("answer").removeEventListener(it) }
            statusListener?.let { database.child("calls").child(id).child("status").removeEventListener(it) }
            candidateListener?.let {
                database.child("calls").child(id).child(if (isCaller) "calleeCandidates" else "callerCandidates").removeEventListener(it)
            }
        }
        answerListener = null
        statusListener = null
        candidateListener = null
        activeCallId = null
        isConnected = false
        closePeer()
    }

    private fun closePeer() {
        setSpeakerEnabled(false)
        setMicrophoneEnabled(true)
        try { peer?.close(); peer?.dispose() } catch (_: Exception) {}
        try { localAudio?.dispose(); audioSource?.dispose() } catch (_: Exception) {}
        peer = null
        localAudio = null
        audioSource = null
    }

    fun dispose() {
        incomingListener?.let { listener -> uid()?.let { database.child("incoming").child(it).removeEventListener(listener) } }
        cleanupLocal()
        factory.dispose()
    }
}

open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(description: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String) {}
    override fun onSetFailure(error: String) {}
}
