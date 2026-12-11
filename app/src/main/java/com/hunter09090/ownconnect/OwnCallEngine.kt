package com.hunter09090.ownconnect

import android.content.Context
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Own Connect one-to-one WebRTC media engine.
 * Signaling is intentionally handled by Supabase; media stays peer-to-peer.
 */
internal class OwnCallEngine(
    private val context: Context,
    private val videoEnabled: Boolean,
    private val onIce: (IceCandidate) -> Unit,
    private val onRemoteVideo: (VideoTrack) -> Unit,
    private val onConnectionState: (String) -> Unit
) {
    private val eglBase: EglBase = EglBase.create()
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: VideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var remoteTrack: VideoTrack? = null
    private val remoteRenderers = mutableSetOf<SurfaceViewRenderer>()
    private val pendingRemoteIce = mutableListOf<IceCandidate>()
    private var remoteDescriptionReady = false
    private var released = false

    val eglContext get() = eglBase.eglBaseContext
    val remoteVideo: VideoTrack? get() = remoteTrack

    companion object {
        @Volatile private var peerFactoryInitialized = false

        private fun initializePeerConnectionFactory(context: Context) {
            if (peerFactoryInitialized) return
            synchronized(OwnCallEngine::class.java) {
                if (!peerFactoryInitialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                            .createInitializationOptions()
                    )
                    peerFactoryInitialized = true
                }
            }
        }
    }

    // The native WebRTC factory is initialized once per process before creating peer connections.
    fun start() {
        check(!released) { "Call engine already released" }
        initializePeerConnectionFactory(context)
        val encoder = DefaultVideoEncoderFactory(eglContext, true, true)
        val decoder = DefaultVideoDecoderFactory(eglContext)
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoder)
            .setVideoDecoderFactory(decoder)
            .createPeerConnectionFactory()

        val iceServers = loadIceServers()
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        peer = factory?.createPeerConnection(config, observer)
            ?: throw IllegalStateException("WebRTC peer connection তৈরি করা যায়নি।")

        audioSource = factory?.createAudioSource(MediaConstraints())
        audioTrack = factory?.createAudioTrack("own-connect-audio", audioSource)
        audioTrack?.setEnabled(true)
        audioTrack?.let { peer?.addTrack(it, listOf("own-connect-stream")) }

        if (videoEnabled) startCamera()
    }

    private fun loadIceServers(): List<PeerConnection.IceServer> {
        val fallback = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val prefs = context.getSharedPreferences("own_connect_settings", Context.MODE_PRIVATE)
        val domain = prefs.getString("metered_domain", "").orEmpty().trim()
            .removePrefix("https://").removePrefix("http://").trimEnd('/')
        val apiKey = prefs.getString("metered_turn_api_key", "").orEmpty().trim()
        if (domain.isBlank() || apiKey.isBlank()) return fallback

        return runCatching {
            val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
            val connection = URL("https://$domain/api/v1/turn/credentials?apiKey=$encodedKey")
                .openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                val status = connection.responseCode
                if (status !in 200..299) throw IllegalStateException("TURN credentials HTTP $status")
                val rows = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                val servers = (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONObject(index) ?: return@mapNotNull null
                    val rawUrls = row.opt("urls")
                    val urls = when (rawUrls) {
                        is JSONArray -> (0 until rawUrls.length()).mapNotNull { rawUrls.optString(it).takeIf(String::isNotBlank) }
                        is String -> listOf(rawUrls).filter(String::isNotBlank)
                        else -> emptyList()
                    }
                    if (urls.isEmpty()) return@mapNotNull null
                    val builder = PeerConnection.IceServer.builder(urls)
                    row.optString("username").takeIf { it.isNotBlank() && it != "null" }?.let(builder::setUsername)
                    row.optString("credential").takeIf { it.isNotBlank() && it != "null" }?.let(builder::setPassword)
                    builder.createIceServer()
                }
                if (servers.isEmpty()) fallback else servers + fallback
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(fallback)
    }

    private fun startCamera() {
        val f = factory ?: return
        val enumerator = Camera2Enumerator(context)
        val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: throw IllegalStateException("ক্যামেরা পাওয়া যায়নি।")
        capturer = enumerator.createCapturer(cameraName, null)
            ?: throw IllegalStateException("ক্যামেরা চালু করা যায়নি।")
        val source = f.createVideoSource(false)
        videoSource = source
        val helper = SurfaceTextureHelper.create("OwnConnectCamera", eglContext)
        textureHelper = helper
        val activeCapturer = capturer ?: throw IllegalStateException("ক্যামেরা চালু করা যায়নি।")
        activeCapturer.initialize(helper, context, source.capturerObserver)
        activeCapturer.startCapture(640, 480, 24)
        videoTrack = f.createVideoTrack("own-connect-video", source)
        videoTrack?.setEnabled(true)
        videoTrack?.let { peer?.addTrack(it, listOf("own-connect-stream")) }
    }

    fun createOffer(onReady: (String) -> Unit, onError: (String) -> Unit) {
        val p = peer ?: return onError("কল সংযোগ প্রস্তুত নয়।")
        p.createOffer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) {
                p.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() { onReady(description.description) }
                    override fun onSetFailure(error: String) { onError(error) }
                    override fun onCreateSuccess(value: SessionDescription?) {}
                    override fun onCreateFailure(error: String) { onError(error) }
                }, description)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String) { onError(error) }
            override fun onSetFailure(error: String) { onError(error) }
        }, MediaConstraints())
    }

    fun acceptOffer(offer: String, onReady: (String) -> Unit, onError: (String) -> Unit) {
        val p = peer ?: return onError("কল সংযোগ প্রস্তুত নয়।")
        val remote = SessionDescription(SessionDescription.Type.OFFER, offer)
        p.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteDescriptionReady = true
                flushRemoteIce()
                p.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(description: SessionDescription) {
                        p.setLocalDescription(object : SdpObserver {
                            override fun onSetSuccess() { onReady(description.description) }
                            override fun onSetFailure(error: String) { onError(error) }
                            override fun onCreateSuccess(value: SessionDescription?) {}
                            override fun onCreateFailure(error: String) { onError(error) }
                        }, description)
                    }
                    override fun onSetSuccess() {}
                    override fun onCreateFailure(error: String) { onError(error) }
                    override fun onSetFailure(error: String) { onError(error) }
                }, MediaConstraints())
            }
            override fun onSetFailure(error: String) { onError(error) }
            override fun onCreateSuccess(value: SessionDescription?) {}
            override fun onCreateFailure(error: String) { onError(error) }
        }, remote)
    }

    fun setAnswer(answer: String, onError: (String) -> Unit = {}) {
        val p = peer ?: return onError("কল সংযোগ প্রস্তুত নয়।")
        p.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteDescriptionReady = true
                flushRemoteIce()
            }
            override fun onSetFailure(error: String) { onError(error) }
            override fun onCreateSuccess(value: SessionDescription?) {}
            override fun onCreateFailure(error: String) { onError(error) }
        }, SessionDescription(SessionDescription.Type.ANSWER, answer))
    }

    fun addRemoteIce(candidate: IceCandidate) {
        if (remoteDescriptionReady) peer?.addIceCandidate(candidate) else pendingRemoteIce.add(candidate)
    }

    private fun flushRemoteIce() {
        pendingRemoteIce.toList().forEach { peer?.addIceCandidate(it) }
        pendingRemoteIce.clear()
    }

    fun setMicrophoneEnabled(enabled: Boolean) { audioTrack?.setEnabled(enabled) }
    fun setCameraEnabled(enabled: Boolean) { videoTrack?.setEnabled(enabled) }
    fun switchCamera() { (capturer as? CameraVideoCapturer)?.switchCamera(null) }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        renderer.init(eglContext, null)
        renderer.setEnableHardwareScaler(true)
        renderer.setMirror(false)
        remoteRenderers.add(renderer)
        remoteTrack?.addSink(renderer)
    }

    fun detachRemoteRenderer(renderer: SurfaceViewRenderer) {
        remoteRenderers.remove(renderer)
        runCatching { remoteTrack?.removeSink(renderer) }
        runCatching { renderer.release() }
    }

    private fun publishRemoteTrack(track: VideoTrack) {
        remoteTrack = track
        remoteRenderers.forEach { renderer -> runCatching { track.addSink(renderer) } }
        onRemoteVideo(track)
    }

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            onConnectionState(when (state) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> "connected"
                PeerConnection.IceConnectionState.DISCONNECTED -> "disconnected"
                PeerConnection.IceConnectionState.FAILED -> "failed"
                PeerConnection.IceConnectionState.CLOSED -> "ended"
                else -> "connecting"
            })
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidate(candidate: IceCandidate) { onIce(candidate) }
        override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
        override fun onAddStream(stream: org.webrtc.MediaStream) {
            stream.videoTracks.firstOrNull()?.let { publishRemoteTrack(it) }
        }
        override fun onRemoveStream(stream: org.webrtc.MediaStream) {}
        override fun onDataChannel(channel: org.webrtc.DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: org.webrtc.RtpReceiver, streams: Array<out org.webrtc.MediaStream>) {
            (receiver.track() as? VideoTrack)?.let { publishRemoteTrack(it) }
        }
        override fun onTrack(transceiver: org.webrtc.RtpTransceiver) {
            (transceiver.receiver.track() as? VideoTrack)?.let { publishRemoteTrack(it) }
        }
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            if (state == PeerConnection.PeerConnectionState.FAILED) onConnectionState("failed")
            if (state == PeerConnection.PeerConnectionState.CONNECTED) onConnectionState("connected")
            if (state == PeerConnection.PeerConnectionState.DISCONNECTED) onConnectionState("disconnected")
        }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        runCatching { textureHelper?.dispose() }
        remoteRenderers.toList().forEach { renderer -> runCatching { remoteTrack?.removeSink(renderer) }; runCatching { renderer.release() } }
        remoteRenderers.clear()
        runCatching { videoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { peer?.close() }
        runCatching { peer?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { eglBase.release() }
    }
}
