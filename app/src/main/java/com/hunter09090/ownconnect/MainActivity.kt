package com.hunter09090.ownconnect

import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.content.SharedPreferences
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.messaging.FirebaseMessaging
import org.webrtc.IceCandidate
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Blue = Color(0xFF9B8CFF)
private val Mint = Color(0xFF69E6D0)
private val AppBg = Color(0xFF080B14)
private val CardBg = Color(0xFF101728)
private val ElevatedBg = Color(0xFF172238)
private val MutedText = Color(0xFFA0AEC4)

class MainActivity : ComponentActivity() {
    private fun saveIncomingCallIntent(source: Intent?) {
        val callId = source?.getStringExtra("own_connect_call_id").orEmpty()
        val conversationId = source?.getStringExtra("own_connect_conversation_id").orEmpty()
        if (callId.isNotBlank() && conversationId.isNotBlank()) {
            getSharedPreferences("own_connect_call_intent", MODE_PRIVATE).edit()
                .putString("call_id", callId)
                .putString("conversation_id", conversationId)
                .apply()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        saveIncomingCallIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        saveIncomingCallIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("own_connect_messages", "Own Connect messages", NotificationManager.IMPORTANCE_DEFAULT)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Blue, secondary = Mint, background = AppBg, surface = CardBg
            )) { OwnConnectScreen(this) }
        }
    }
}

private data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val email: String,
    val userId: String
)

private data class AuthResult(
    val success: Boolean,
    val message: String,
    val email: String? = null,
    val needsVerification: Boolean = false,
    val session: AuthSession? = null
)

private data class Member(val id: String, val name: String, val bio: String, val lastSeenAt: String? = null, val avatarPath: String? = null)
private data class InboxItem(val conversationId: String, val member: Member, val preview: String, val previewAt: String, val unread: Boolean, val lastSenderId: String? = null)
private data class GroupItem(val id: String, val title: String)
private data class GroupMember(val id: String, val name: String, val bio: String, val role: String, val joinedAt: String)
private data class MessageReaction(val emoji: String, val count: Int, val reactedByMe: Boolean)
private data class ChatTarget(val id: String, val title: String)
private data class ChatMessage(
    val id: String, val senderId: String, val body: String,
    val createdAt: String, val editedAt: String?, val deletedAt: String?, val replyTo: String? = null,
    val messageType: String = "text", val attachmentPath: String? = null,
    val reactions: List<MessageReaction> = emptyList(), val pinned: Boolean = false
)

private object SecureSessionStore {
    private const val PREFS = "own_connect_secure_session"
    private fun preferences(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context, PREFS, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
    fun save(context: Context, session: AuthSession): Boolean = runCatching {
        preferences(context).edit()
            .putString("access_token", session.accessToken)
            .putString("refresh_token", session.refreshToken)
            .putLong("expires_at", session.expiresAt)
            .putString("email", session.email)
            .putString("user_id", session.userId)
            .commit()
    }.getOrDefault(false)
    fun load(context: Context): AuthSession? = runCatching {
        val p = preferences(context)
        AuthSession(
            p.getString("access_token", null) ?: return null,
            p.getString("refresh_token", null) ?: return null,
            p.getLong("expires_at", 0L),
            p.getString("email", null) ?: return null,
            p.getString("user_id", null).orEmpty()
        )
    }.getOrNull()
    fun clear(context: Context) { runCatching { preferences(context).edit().clear().commit() } }
}

private object SupabaseHttp {
    const val BASE = BuildConfig.SUPABASE_URL
    const val KEY = BuildConfig.SUPABASE_PUBLISHABLE_KEY

    fun request(method: String, path: String, payload: JSONObject? = null,
                token: String? = null, prefer: String? = null): Pair<Int, String> {
        val c = URL(BASE.trimEnd('/') + path).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("apikey", KEY)
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!token.isNullOrBlank()) c.setRequestProperty("Authorization", "Bearer $token")
            if (!prefer.isNullOrBlank()) c.setRequestProperty("Prefer", prefer)
            if (payload != null) {
                c.doOutput = true
                c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            status to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
        } finally { c.disconnect() }
    }

    fun error(raw: String): String {
        val j = runCatching { JSONObject(raw) }.getOrNull()
        return j?.optString("message")?.takeIf { it.isNotBlank() }
            ?: j?.optString("msg")?.takeIf { it.isNotBlank() }
            ?: j?.optString("error_description")?.takeIf { it.isNotBlank() }
            ?: j?.optString("error")?.takeIf { it.isNotBlank() }
            ?: "সার্ভারের সঙ্গে সংযোগ করা যায়নি। আবার চেষ্টা করুন।"
    }
}

private object SupabaseAuth {
    private const val REDIRECT_URL = "https://hunter09090.github.io/-Own-Connect/"
    fun signUp(email: String, password: String, displayName: String, inviteCode: String): AuthResult {
        val redirect = URLEncoder.encode(REDIRECT_URL, "UTF-8")
        val payload = JSONObject().put("email", email).put("password", password)
            .put("data", JSONObject().put("display_name", displayName).put("invite_code", inviteCode))
        val r = SupabaseHttp.request("POST", "/auth/v1/signup?redirect_to=$redirect", payload)
        if (r.first !in 200..299) return AuthResult(false, SupabaseHttp.error(r.second))
        val body = runCatching { JSONObject(r.second) }.getOrDefault(JSONObject())
        val user = body.optJSONObject("user") ?: body
        val returnedEmail = user.optString("email", email)
        val session = sessionFrom(body, returnedEmail)
        return if (session != null) AuthResult(true, "অ্যাকাউন্ট তৈরি হয়েছে।", returnedEmail, session = session)
        else AuthResult(true, "রেজিস্ট্রেশন সফল! ইমেইলের verification link খুলে তারপর Login করুন।", returnedEmail, true)
    }
    fun signIn(context: Context, email: String, password: String): AuthResult {
        val r = SupabaseHttp.request("POST", "/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", password))
        if (r.first !in 200..299) return AuthResult(false, SupabaseHttp.error(r.second))
        val body = runCatching { JSONObject(r.second) }.getOrDefault(JSONObject())
        val session = sessionFrom(body, email) ?: return AuthResult(false, "Login response অসম্পূর্ণ।")
        if (!SecureSessionStore.save(context, session)) return AuthResult(false, "নিরাপদ Session সংরক্ষণ করা যায়নি।")
        return AuthResult(true, "Login সফল হয়েছে।", session.email, session = session)
    }
    fun recoverPassword(email: String): AuthResult {
        val redirect = URLEncoder.encode(REDIRECT_URL, "UTF-8")
        val r = SupabaseHttp.request("POST", "/auth/v1/recover?redirect_to=$redirect", JSONObject().put("email", email))
        return if (r.first in 200..299) AuthResult(true, "Password reset link ইমেইলে পাঠানো হয়েছে। Inbox ও Spam folder দেখুন।", email)
        else AuthResult(false, SupabaseHttp.error(r.second))
    }
    fun restore(context: Context): AuthSession? {
        val saved = SecureSessionStore.load(context) ?: return null
        if (saved.userId.isBlank()) {
            val userResponse = SupabaseHttp.request("GET", "/auth/v1/user", token = saved.accessToken)
            if (userResponse.first !in 200..299) { SecureSessionStore.clear(context); return null }
            val userId = runCatching { JSONObject(userResponse.second).optString("id") }.getOrDefault("")
            if (userId.isBlank()) { SecureSessionStore.clear(context); return null }
            val upgraded = saved.copy(userId = userId)
            SecureSessionStore.save(context, upgraded)
            return upgraded
        }
        if (saved.expiresAt > System.currentTimeMillis() + 60000L) return saved
        val r = SupabaseHttp.request("POST", "/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", saved.refreshToken))
        if (r.first !in 200..299) { SecureSessionStore.clear(context); return null }
        val refreshed = sessionFrom(runCatching { JSONObject(r.second) }.getOrDefault(JSONObject()), saved.email)
            ?: run { SecureSessionStore.clear(context); return null }
        if (!SecureSessionStore.save(context, refreshed)) { SecureSessionStore.clear(context); return null }
        return refreshed
    }
    fun signOut(context: Context, session: AuthSession) {
        try { SupabaseHttp.request("POST", "/auth/v1/logout", token = session.accessToken) }
        finally { SecureSessionStore.clear(context) }
    }
    private fun sessionFrom(body: JSONObject, fallbackEmail: String): AuthSession? {
        val access = body.optString("access_token")
        val refresh = body.optString("refresh_token")
        val user = body.optJSONObject("user")
        val userId = user?.optString("id").orEmpty()
        if (access.isBlank() || refresh.isBlank() || userId.isBlank()) return null
        val email = user?.optString("email")?.takeIf { it.isNotBlank() } ?: fallbackEmail
        return AuthSession(access, refresh,
            System.currentTimeMillis() + body.optLong("expires_in", 3600L) * 1000L, email, userId)
    }
}

private fun registerFcmToken(session: AuthSession, token: String) {
    val payload = JSONObject().put("fcm_token", token).put("user_id", session.userId)
        .put("platform", "android").put("updated_at", java.time.Instant.now().toString())
    val response = SupabaseHttp.request(
        "POST", "/rest/v1/user_push_tokens?on_conflict=fcm_token",
        payload, session.accessToken, "resolution=merge-duplicates,return=minimal"
    )
    if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
}

private data class OwnCallSession(
    val id: String,
    val conversationId: String,
    val callerId: String,
    val calleeId: String,
    val callType: String,
    val status: String
)

private data class OwnCallSignal(val id: Long, val senderId: String, val type: String, val payload: JSONObject)

private object SupabaseCalls {
    fun create(session: AuthSession, conversationId: String, calleeId: String, type: String): OwnCallSession {
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("caller_id", session.userId)
            .put("callee_id", calleeId)
            .put("call_type", type)
            .put("status", "ringing")
        val response = SupabaseHttp.request("POST", "/rest/v1/call_sessions",
            payload, session.accessToken, "return=representation")
        if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
        val rows = JSONArray(response.second)
        if (rows.length() == 0) throw IllegalStateException("কল সেশন তৈরি হয়নি।")
        return parseCall(rows.getJSONObject(0))
    }

    fun incoming(session: AuthSession, conversationId: String): OwnCallSession? {
        val response = SupabaseHttp.request("GET",
            "/rest/v1/call_sessions?select=id,conversation_id,caller_id,callee_id,call_type,status&callee_id=eq.${session.userId}&conversation_id=eq.$conversationId&status=eq.ringing&order=created_at.desc&limit=1",
            token = session.accessToken)
        if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
        val rows = JSONArray(response.second)
        return if (rows.length() == 0) null else parseCall(rows.getJSONObject(0))
    }

    fun sendSignal(session: AuthSession, callId: String, type: String, payload: JSONObject = JSONObject()) {
        val response = SupabaseHttp.request("POST", "/rest/v1/call_signals",
            JSONObject().put("call_id", callId).put("sender_id", session.userId)
                .put("signal_type", type).put("payload", payload),
            session.accessToken, "return=minimal")
        if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
    }

    fun signals(session: AuthSession, callId: String, afterId: Long): List<OwnCallSignal> {
        val response = SupabaseHttp.request("GET",
            "/rest/v1/call_signals?select=id,sender_id,signal_type,payload&call_id=eq.$callId&id=gt.$afterId&sender_id=neq.${session.userId}&order=id.asc&limit=100",
            token = session.accessToken)
        if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
        val rows = JSONArray(response.second)
        return (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            OwnCallSignal(row.optLong("id"), row.optString("sender_id"),
                row.optString("signal_type"), row.optJSONObject("payload") ?: JSONObject())
        }
    }

    fun status(session: AuthSession, callId: String): String? {
        val response = SupabaseHttp.request("GET",
            "/rest/v1/call_sessions?select=status&id=eq.$callId&limit=1", token = session.accessToken)
        if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
        val rows = JSONArray(response.second)
        return if (rows.length() == 0) null else rows.getJSONObject(0).optString("status")
    }

    fun updateStatus(session: AuthSession, callId: String, status: String) {
        val payload = JSONObject().put("status", status)
        if (status in setOf("ended", "rejected", "missed", "cancelled")) {
            payload.put("ended_at", java.time.Instant.now().toString())
        }
        val response = SupabaseHttp.request("PATCH",
            "/rest/v1/call_sessions?id=eq.$callId", payload, session.accessToken, "return=minimal")
        if (response.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(response.second))
    }

    fun sendIncomingPush(session: AuthSession, callId: String) {
        val response = SupabaseHttp.request("POST", "/functions/v1/send-call-push",
            JSONObject().put("call_id", callId), session.accessToken)
        if (response.first !in 200..299) {
            throw IllegalStateException("Push server error (${response.first}): ${SupabaseHttp.error(response.second)}")
        }
        val body = runCatching { JSONObject(response.second) }.getOrDefault(JSONObject())
        val sent = body.optInt("sent", -1)
        val total = body.optInt("total", 0)
        if (sent == 0) {
            val reason = body.optString("message").ifBlank { body.optString("error") }
            throw IllegalStateException(reason.ifBlank { "প্রাপকের ফোনে FCM token পাওয়া যায়নি। দ্বিতীয় ফোনে Login করে কিছুক্ষণ অ্যাপ খোলা রাখুন।" })
        }
        if (sent > 0 && total > sent) {
            throw IllegalStateException("Push আংশিক পাঠানো হয়েছে: $sent/$total device")
        }
    }

    private fun parseCall(row: JSONObject) = OwnCallSession(
        row.optString("id"), row.optString("conversation_id"), row.optString("caller_id"),
        row.optString("callee_id"), row.optString("call_type"), row.optString("status")
    )
}

private object SupabaseChat {
    fun members(session: AuthSession): List<Member> {
        // Keep the member directory independent of the optional presence column.
        val path = "/rest/v1/profiles?select=id,display_name,bio,avatar_url,last_seen_at&id=neq.${session.userId}&order=display_name.asc&limit=100"
        val r = SupabaseHttp.request("GET", path, token = session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val arr = JSONArray(r.second)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Member(o.optString("id"), o.optString("display_name").ifBlank { "Own Connect member" }, o.optString("bio"), o.optString("last_seen_at").takeIf { it.isNotBlank() && it != "null" }, o.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" })
        }
    }

    fun myProfile(session: AuthSession): Member {
        val path = "/rest/v1/profiles?select=id,display_name,bio,avatar_url,last_seen_at&id=eq.${session.userId}&limit=1"
        val r = SupabaseHttp.request("GET", path, token = session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val rows = JSONArray(r.second)
        if (rows.length() == 0) throw IllegalStateException("আপনার Profile পাওয়া যায়নি।")
        val p = rows.getJSONObject(0)
        return Member(p.optString("id"), p.optString("display_name"), p.optString("bio"), p.optString("last_seen_at").takeIf { it.isNotBlank() && it != "null" }, p.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" })
    }

    fun updateProfile(session: AuthSession, name: String, bio: String) {
        val payload = JSONObject().put("display_name", name.trim()).put("bio", bio.trim())
        val r = SupabaseHttp.request("PATCH",
            "/rest/v1/profiles?id=eq.${session.userId}", payload, session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun touchPresence(session: AuthSession) {
        val payload = JSONObject().put("last_seen_at", java.time.Instant.now().toString())
        val r = SupabaseHttp.request("PATCH", "/rest/v1/profiles?id=eq.${session.userId}", payload, session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun uploadAvatar(context: Context, session: AuthSession, uri: Uri): String {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "image/jpeg"
        if (mime !in setOf("image/jpeg", "image/png", "image/webp")) throw IllegalStateException("JPG, PNG বা WEBP ছবি বেছে নিন।")
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("ছবিটি পড়া যাচ্ছে না।")
        if (bytes.isEmpty() || bytes.size > 5 * 1024 * 1024) throw IllegalStateException("Profile photo সর্বোচ্চ 5 MB হতে পারবে।")
        val ext = when (mime) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val path = "${session.userId}/${java.util.UUID.randomUUID()}.$ext"
        val encoded = path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val c = URL(SupabaseHttp.BASE.trimEnd('/') + "/storage/v1/object/own-connect-avatars/$encoded").openConnection() as HttpURLConnection
        val status = try {
            c.requestMethod = "POST"; c.connectTimeout = 20000; c.readTimeout = 30000; c.doOutput = true
            c.setRequestProperty("apikey", SupabaseHttp.KEY); c.setRequestProperty("Authorization", "Bearer ${session.accessToken}")
            c.setRequestProperty("Content-Type", mime); c.setRequestProperty("x-upsert", "false")
            c.outputStream.use { it.write(bytes) }; c.responseCode
        } finally { c.disconnect() }
        if (status !in 200..299) throw IllegalStateException("Avatar upload ব্যর্থ (HTTP $status)। Migration 013 চালানো হয়েছে কি না দেখুন।")
        val patch = SupabaseHttp.request("PATCH", "/rest/v1/profiles?id=eq.${session.userId}", JSONObject().put("avatar_url", path), session.accessToken, "return=minimal")
        if (patch.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(patch.second))
        return path
    }
    fun signedAvatarUrl(session: AuthSession, path: String): String {
        val encoded = path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val r = SupabaseHttp.request("POST", "/storage/v1/object/sign/own-connect-avatars/$encoded", JSONObject().put("expiresIn", 3600), session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val signed = JSONObject(r.second).optString("signedURL")
        if (signed.isBlank()) throw IllegalStateException("Avatar link তৈরি করা যায়নি।")
        return if (signed.startsWith("http")) signed else SupabaseHttp.BASE.trimEnd('/') + if (signed.startsWith("/storage/v1/")) signed else "/storage/v1/" + signed.removePrefix("/")
    }
    fun markRead(session: AuthSession, cid: String) {
        val r = SupabaseHttp.request("PATCH", "/rest/v1/conversation_members?conversation_id=eq.$cid&user_id=eq.${session.userId}",
            JSONObject().put("last_read_at", java.time.Instant.now().toString()), session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun peerReadAt(session: AuthSession, cid: String): String? {
        val r = SupabaseHttp.request("GET", "/rest/v1/conversation_members?select=last_read_at&conversation_id=eq.$cid&user_id=neq.${session.userId}", token = session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val a = JSONArray(r.second)
        return if (a.length()==0) null else a.getJSONObject(0).optString("last_read_at").takeIf { it.isNotBlank() && it != "null" }
    }
    fun inbox(session: AuthSession): List<InboxItem> {
        val r = SupabaseHttp.request("GET", "/rest/v1/conversation_members?select=conversation_id,last_read_at&user_id=eq.${session.userId}", token=session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val rows=JSONArray(r.second); val out=mutableListOf<InboxItem>()
        for (i in 0 until rows.length()) {
            val row=rows.getJSONObject(i); val cid=row.optString("conversation_id")
            val ownRead=row.optString("last_read_at")
            val p=SupabaseHttp.request("GET", "/rest/v1/conversation_members?select=user_id&conversation_id=eq.$cid&user_id=neq.${session.userId}", token=session.accessToken)
            if (p.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(p.second))
            val peers=JSONArray(p.second); if(peers.length()==0) continue
            val peerId=peers.getJSONObject(0).optString("user_id")
            val pr=SupabaseHttp.request("GET", "/rest/v1/profiles?select=id,display_name,bio,avatar_url,last_seen_at&id=eq.$peerId&limit=1", token=session.accessToken)
            if(pr.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(pr.second))
            val profiles=JSONArray(pr.second); if(profiles.length()==0) continue
            val profile=profiles.getJSONObject(0)
            val member=Member(profile.optString("id"),profile.optString("display_name").ifBlank{"Own Connect member"},profile.optString("bio"),profile.optString("last_seen_at").takeIf { it.isNotBlank() && it != "null" },profile.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" })
            val mr=SupabaseHttp.request("GET", "/rest/v1/messages?select=sender_id,body,created_at&conversation_id=eq.$cid&order=created_at.desc&limit=1", token=session.accessToken)
            if(mr.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(mr.second))
            val msgs=JSONArray(mr.second); val last=if(msgs.length()==0)null else msgs.getJSONObject(0)
            val at=last?.optString("created_at").orEmpty(); val sender=last?.optString("sender_id").orEmpty()
            val preview=when { last==null -> "কথোপকথন শুরু করুন"; sender==session.userId -> "আপনি: "+last.optString("body"); else -> last.optString("body") }
            val unread=sender.isNotBlank() && sender!=session.userId && (ownRead.isBlank() || ownRead=="null" || at>ownRead)
            out.add(InboxItem(cid,member,preview,at,unread,sender))
        }
        return out.sortedByDescending { it.previewAt }
    }
    fun openDirect(session: AuthSession, targetId: String): String {
        val r = SupabaseHttp.request("POST", "/rest/v1/rpc/create_direct_conversation",
            JSONObject().put("target_user", targetId), session.accessToken, "return=representation")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val raw = r.second.trim()
        return if (raw.startsWith("\"")) raw.trim('"') else raw
    }

    fun groups(session: AuthSession): List<GroupItem> {
        val r = SupabaseHttp.request("GET",
            "/rest/v1/conversations?select=id,title&is_group=eq.true&order=created_at.desc",
            token = session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val a = JSONArray(r.second)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            GroupItem(o.optString("id"), o.optString("title").ifBlank { "Untitled group" })
        }
    }

    fun createGroup(session: AuthSession, title: String, memberIds: List<String>): String {
        val ids = JSONArray()
        memberIds.distinct().filter { it != session.userId }.forEach { ids.put(it) }
        val payload = JSONObject().put("group_title", title.trim()).put("member_ids", ids)
        val r = SupabaseHttp.request("POST", "/rest/v1/rpc/create_group_conversation",
            payload, session.accessToken, "return=representation")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val raw = r.second.trim()
        return if (raw.startsWith("\"")) raw.trim('"') else raw
    }

    fun addGroupMember(session: AuthSession, conversationId: String, memberId: String) {
        val payload = JSONObject().put("target_conversation", conversationId).put("target_user", memberId)
        val r = SupabaseHttp.request("POST", "/rest/v1/rpc/add_group_member",
            payload, session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun groupMembers(session: AuthSession, conversationId: String): List<GroupMember> {
        val r = SupabaseHttp.request("POST", "/rest/v1/rpc/group_members",
            JSONObject().put("target_conversation", conversationId), session.accessToken, "return=representation")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val a = JSONArray(r.second)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            GroupMember(o.optString("user_id"), o.optString("display_name").ifBlank { "Own Connect member" },
                o.optString("bio"), o.optString("role"), o.optString("joined_at"))
        }
    }
    private fun groupRpc(session: AuthSession, name: String, payload: JSONObject) {
        val r = SupabaseHttp.request("POST", "/rest/v1/rpc/$name", payload, session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun removeGroupMember(session: AuthSession, cid: String, uid: String) =
        groupRpc(session, "remove_group_member", JSONObject().put("target_conversation",cid).put("target_user",uid))
    fun setGroupRole(session: AuthSession, cid: String, uid: String, role: String) =
        groupRpc(session, "set_group_member_role", JSONObject().put("target_conversation",cid).put("target_user",uid).put("new_role",role))
    fun transferGroupOwnership(session: AuthSession, cid: String, uid: String) =
        groupRpc(session, "transfer_group_ownership", JSONObject().put("target_conversation",cid).put("target_user",uid))
    fun leaveGroup(session: AuthSession, cid: String) =
        groupRpc(session, "leave_group", JSONObject().put("target_conversation",cid))
    fun renameGroup(session: AuthSession, cid: String, title: String) =
        groupRpc(session, "rename_group", JSONObject().put("target_conversation",cid).put("new_title",title))
    fun deleteGroup(session: AuthSession, cid: String) =
        groupRpc(session, "delete_group", JSONObject().put("target_conversation",cid))
    fun memberNames(session: AuthSession, userIds: List<String>): Map<String,String> {
        val ids = userIds.distinct().filter { it.isNotBlank() }
        if (ids.isEmpty()) return emptyMap()
        val r = SupabaseHttp.request("GET", "/rest/v1/profiles?select=id,display_name&id=in.(${ids.joinToString(",")})", token=session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val a = JSONArray(r.second)
        return (0 until a.length()).associate { i ->
            val o=a.getJSONObject(i); o.optString("id") to o.optString("display_name").ifBlank { "Own Connect member" }
        }
    }
    fun messages(session: AuthSession, conversationId: String): List<ChatMessage> {
        // Fetch newest 200 first, then reverse for chronological rendering.
        val path = "/rest/v1/messages?select=id,sender_id,body,created_at,edited_at,deleted_at,reply_to,message_type,attachment_path" +
            "&conversation_id=eq.$conversationId&order=created_at.desc&limit=200"
        val r = SupabaseHttp.request("GET", path, token = session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val arr = JSONArray(r.second)
        val newestFirst = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ChatMessage(o.optString("id"), o.optString("sender_id"), o.optString("body"),
                o.optString("created_at"), o.optString("edited_at").takeIf { it.isNotBlank() && it != "null" },
                o.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" },
                o.optString("reply_to").takeIf { it.isNotBlank() && it != "null" },
                o.optString("message_type", "text"),
                o.optString("attachment_path").takeIf { it.isNotBlank() && it != "null" })
        }
        if (newestFirst.isEmpty()) return emptyList()
        val ids = newestFirst.joinToString(",") { it.id }
        val reactionResponse = SupabaseHttp.request("GET",
            "/rest/v1/message_reactions?select=message_id,user_id,emoji&conversation_id=eq.$conversationId&message_id=in.($ids)",
            token = session.accessToken)
        val reactionMap = mutableMapOf<String, MutableList<String>>()
        if (reactionResponse.first in 200..299) {
            val rows = JSONArray(reactionResponse.second)
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                reactionMap.getOrPut(row.optString("message_id")) { mutableListOf() }
                    .add(row.optString("user_id") + "|" + row.optString("emoji"))
            }
        }
        val pinResponse = SupabaseHttp.request("POST", "/rest/v1/rpc/get_pinned_message_ids",
            JSONObject().put("p_conversation_id", conversationId), session.accessToken)
        val pinnedIds = mutableSetOf<String>()
        if (pinResponse.first in 200..299) {
            val pins = JSONArray(pinResponse.second)
            for (i in 0 until pins.length()) pinnedIds.add(pins.getJSONObject(i).optString("message_id"))
        }
        return newestFirst.asReversed().map { message ->
            val entries = reactionMap[message.id].orEmpty()
            val summaries = listOf("👍", "❤️", "😂", "😮", "😢", "🔥").mapNotNull { emoji ->
                val matching = entries.filter { it.substringAfter("|") == emoji }
                if (matching.isEmpty()) null else MessageReaction(
                    emoji, matching.size, matching.any { it.substringBefore("|") == session.userId })
            }
            message.copy(reactions = summaries, pinned = message.id in pinnedIds)
        }
    }

    fun toggleReaction(session: AuthSession, conversationId: String, messageId: String, emoji: String) {
        val query = "/rest/v1/message_reactions?message_id=eq.$messageId&user_id=eq.${session.userId}&emoji=eq.${URLEncoder.encode(emoji, "UTF-8")}"
        val existing = SupabaseHttp.request("GET", query, token = session.accessToken)
        if (existing.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(existing.second))
        if (JSONArray(existing.second).length() > 0) {
            val removed = SupabaseHttp.request("DELETE", query, token = session.accessToken)
            if (removed.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(removed.second))
        } else {
            val payload = JSONObject().put("message_id", messageId).put("conversation_id", conversationId)
                .put("user_id", session.userId).put("emoji", emoji)
            val added = SupabaseHttp.request("POST", "/rest/v1/message_reactions", payload, session.accessToken, "return=minimal")
            if (added.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(added.second))
        }
    }

    fun togglePin(session: AuthSession, conversationId: String, messageId: String) {
        val payload = JSONObject().put("p_conversation_id", conversationId)
            .put("p_message_id", messageId)
        val response = SupabaseHttp.request("POST", "/rest/v1/rpc/toggle_message_pin",
            payload, session.accessToken)
        if (response.first !in 200..299) {
            throw IllegalStateException("Pin/Unpin ব্যর্থ (HTTP " + response.first + "): " + SupabaseHttp.error(response.second))
        }
        val result = response.second.trim().removeSurrounding("\"")
        if (result != "true" && result != "false") {
            throw IllegalStateException("সার্ভার Pin/Unpin-এর নিশ্চিত ফলাফল দেয়নি: " + result)
        }
    }

    fun forwardTargets(session: AuthSession): List<ChatTarget> {
        val directResult = runCatching { inbox(session).map { ChatTarget(it.conversationId, it.member.name) } }
        val groupResult = runCatching { groups(session).map { ChatTarget(it.id, "Group · " + it.title) } }
        if (directResult.isFailure && groupResult.isFailure) {
            throw IllegalStateException(directResult.exceptionOrNull()?.message ?: groupResult.exceptionOrNull()?.message ?: "Forward target load failed")
        }
        return (directResult.getOrDefault(emptyList()) + groupResult.getOrDefault(emptyList()))
            .distinctBy { it.id }
    }

    fun forwardText(session: AuthSession, targetConversationId: String, message: ChatMessage) {
        if (message.messageType != "text" || message.deletedAt != null)
            throw IllegalStateException("এই সংস্করণে শুধু সাধারণ Text Message Forward করা যাবে।")
        if (message.body.isBlank()) throw IllegalStateException("খালি Message Forward করা যাবে না।")
        val membership = SupabaseHttp.request("GET",
            "/rest/v1/conversation_members?select=conversation_id&conversation_id=eq.$targetConversationId&user_id=eq.${session.userId}&limit=1",
            token = session.accessToken)
        if (membership.first !in 200..299)
            throw IllegalStateException("Target conversation যাচাই করা যায়নি: ${SupabaseHttp.error(membership.second)}")
        if (JSONArray(membership.second).length() == 0)
            throw IllegalStateException("এই conversation-এ আপনার সদস্যতা নেই।")
        val payload = JSONObject().put("conversation_id", targetConversationId)
            .put("sender_id", session.userId)
            .put("body", "↪ Forwarded message\n${message.body}")
            .put("message_type", "text")
        val response = SupabaseHttp.request("POST", "/rest/v1/messages", payload,
            session.accessToken, "return=representation")
        if (response.first !in 200..299) {
            throw IllegalStateException("Forward ব্যর্থ (HTTP ${response.first}): ${SupabaseHttp.error(response.second)}")
        }
        if (JSONArray(response.second).length() == 0)
            throw IllegalStateException("সার্ভার Forward message সংরক্ষণের নিশ্চয়তা দেয়নি।")
    }

    fun setTyping(session: AuthSession, conversationId: String, active: Boolean) {
        val query = "/rest/v1/conversation_typing?conversation_id=eq.$conversationId&user_id=eq.${session.userId}"
        if (!active) {
            val removed = SupabaseHttp.request("DELETE", query, token = session.accessToken)
            if (removed.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(removed.second))
            return
        }
        val payload = JSONObject().put("conversation_id", conversationId)
            .put("user_id", session.userId).put("updated_at", java.time.Instant.now().toString())
        val result = SupabaseHttp.request("POST", "/rest/v1/conversation_typing?on_conflict=conversation_id,user_id",
            payload, session.accessToken, "resolution=merge-duplicates,return=minimal")
        if (result.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(result.second))
    }

    fun peerIsTyping(session: AuthSession, conversationId: String): Boolean {
        val cutoff = java.time.Instant.now().minusSeconds(8).toString()
        val path = "/rest/v1/conversation_typing?select=user_id&conversation_id=eq.$conversationId&user_id=neq.${session.userId}&updated_at=gt.${URLEncoder.encode(cutoff, "UTF-8")}&limit=1"
        val result = SupabaseHttp.request("GET", path, token = session.accessToken)
        if (result.first !in 200..299) return false
        return JSONArray(result.second).length() > 0
    }
    fun uploadAttachment(context: Context, session: AuthSession, conversationId: String, uri: Uri) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val allowed = mime.startsWith("image/") || mime in setOf(
            "application/pdf", "text/plain", "application/zip",
            "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        )
        if (!allowed) throw IllegalStateException("এই ফাইলের ধরন সমর্থিত নয়। ছবি, PDF, Office বা ZIP ফাইল বেছে নিন।")
        var displayName = "attachment"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) displayName = cursor.getString(0) ?: displayName
        }
        displayName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "attachment" }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("ফাইলটি পড়া যাচ্ছে না।")
        if (bytes.isEmpty()) throw IllegalStateException("ফাইলটি খালি।")
        if (bytes.size > 15 * 1024 * 1024) throw IllegalStateException("সর্বোচ্চ 15 MB ফাইল পাঠানো যাবে।")
        val ext = displayName.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
        val objectName = java.util.UUID.randomUUID().toString() + ext
        val objectPath = "$conversationId/${session.userId}/$objectName"
        val encodedPath = objectPath.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val connection = URL(SupabaseHttp.BASE.trimEnd('/') + "/storage/v1/object/own-connect-media/$encodedPath")
            .openConnection() as HttpURLConnection
        val uploadStatus = try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 30000
            connection.doOutput = true
            connection.setRequestProperty("apikey", SupabaseHttp.KEY)
            connection.setRequestProperty("Authorization", "Bearer ${session.accessToken}")
            connection.setRequestProperty("Content-Type", mime)
            connection.setRequestProperty("x-upsert", "false")
            connection.outputStream.use { it.write(bytes) }
            connection.responseCode
        } finally { connection.disconnect() }
        if (uploadStatus !in 200..299) throw IllegalStateException("ফাইল Upload ব্যর্থ হয়েছে (HTTP $uploadStatus)। Storage migration চালানো হয়েছে কি না দেখুন।")
        val kind = if (mime.startsWith("image/")) "image" else "file"
        val payload = JSONObject().put("conversation_id", conversationId)
            .put("sender_id", session.userId).put("body", displayName)
            .put("message_type", kind).put("attachment_path", objectPath)
        val sent = SupabaseHttp.request("POST", "/rest/v1/messages", payload, session.accessToken, "return=minimal")
        if (sent.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(sent.second))
    }
    fun uploadVoiceMessage(session: AuthSession, conversationId: String, file: java.io.File, durationSeconds: Int) {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) throw IllegalStateException("Voice recording খালি।")
        if (bytes.size > 15 * 1024 * 1024) throw IllegalStateException("Voice message 15 MB-এর বেশি হতে পারবে না।")
        val objectName = java.util.UUID.randomUUID().toString() + ".m4a"
        val objectPath = "$conversationId/${session.userId}/$objectName"
        val encodedPath = objectPath.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val connection = URL(SupabaseHttp.BASE.trimEnd('/') + "/storage/v1/object/own-connect-media/$encodedPath")
            .openConnection() as HttpURLConnection
        val uploadStatus = try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 30000
            connection.doOutput = true
            connection.setRequestProperty("apikey", SupabaseHttp.KEY)
            connection.setRequestProperty("Authorization", "Bearer ${session.accessToken}")
            connection.setRequestProperty("Content-Type", "audio/mp4")
            connection.setRequestProperty("x-upsert", "false")
            connection.outputStream.use { it.write(bytes) }
            connection.responseCode
        } finally { connection.disconnect() }
        if (uploadStatus !in 200..299) throw IllegalStateException("Voice upload ব্যর্থ হয়েছে (HTTP $uploadStatus)। Supabase migration 012 যাচাই করুন।")
        val payload = JSONObject().put("conversation_id", conversationId)
            .put("sender_id", session.userId)
            .put("body", "Voice message · ${durationSeconds}s")
            .put("message_type", "voice").put("attachment_path", objectPath)
        val sent = SupabaseHttp.request("POST", "/rest/v1/messages", payload, session.accessToken, "return=minimal")
        if (sent.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(sent.second))
    }
    fun signedAttachmentUrl(session: AuthSession, objectPath: String): String {
        val encodedPath = objectPath.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8") }
        val r = SupabaseHttp.request("POST", "/storage/v1/object/sign/own-connect-media/$encodedPath",
            JSONObject().put("expiresIn", 3600), session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
        val signed = JSONObject(r.second).optString("signedURL")
        if (signed.isBlank()) throw IllegalStateException("Download link তৈরি করা যায়নি।")
        return if (signed.startsWith("http")) signed else SupabaseHttp.BASE.trimEnd('/') + if (signed.startsWith("/storage/v1/")) signed else "/storage/v1/" + signed.removePrefix("/")
    }
    fun send(session: AuthSession, conversationId: String, body: String, replyTo: String? = null) {
        val payload = JSONObject().put("conversation_id", conversationId)
            .put("sender_id", session.userId).put("body", body).put("message_type", "text")
        if (!replyTo.isNullOrBlank()) payload.put("reply_to", replyTo)
        val r = SupabaseHttp.request("POST", "/rest/v1/messages", payload, session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun edit(session: AuthSession, messageId: String, body: String) {
        val id = URLEncoder.encode(messageId, "UTF-8")
        val r = SupabaseHttp.request("PATCH", "/rest/v1/messages?id=eq.$id&sender_id=eq.${session.userId}",
            JSONObject().put("body", body).put("edited_at", java.time.Instant.now().toString()), session.accessToken, "return=minimal")
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
    fun delete(session: AuthSession, messageId: String) {
        val id = URLEncoder.encode(messageId, "UTF-8")
        val r = SupabaseHttp.request("DELETE", "/rest/v1/messages?id=eq.$id&sender_id=eq.${session.userId}",
            token = session.accessToken)
        if (r.first !in 200..299) throw IllegalStateException(SupabaseHttp.error(r.second))
    }
}

@Composable
private fun OwnConnectScreen(context: Context) {
    var signUp by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<AuthSession?>(null) }

    LaunchedEffect(Unit) {
        Thread {
            val restored = runCatching { SupabaseAuth.restore(context) }.getOrNull()
            Handler(Looper.getMainLooper()).post {
                session = restored
                if (restored != null) email = restored.email
                restoring = false
            }
        }.start()
    }
    fun submit() {
        val e = email.trim()
        when {
            e.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches() -> { message = "সঠিক Email Address লিখুন।"; isError = true; return }
            !forgot && password.length < 8 -> { message = "পাসওয়ার্ড কমপক্ষে ৮ অক্ষরের হতে হবে।"; isError = true; return }
            signUp && displayName.trim().isBlank() -> { message = "আপনার নাম লিখুন।"; isError = true; return }
            signUp && invite.trim().isBlank() -> { message = "Invitation Code লিখুন।"; isError = true; return }
        }
        busy = true; message = null
        Thread {
            val result = runCatching {
                when {
                    forgot -> SupabaseAuth.recoverPassword(e)
                    signUp -> SupabaseAuth.signUp(e, password, displayName.trim(), invite.trim())
                    else -> SupabaseAuth.signIn(context, e, password)
                }
            }.getOrElse { AuthResult(false, "সংযোগে সমস্যা হয়েছে। আবার চেষ্টা করুন।") }
            Handler(Looper.getMainLooper()).post {
                busy = false; message = result.message; isError = !result.success
                if (result.session != null) session = result.session
                if (result.success && result.needsVerification) { signUp = false; forgot = false; password = ""; invite = "" }
                else if (result.success && forgot) { forgot = false; password = "" }
            }
        }.start()
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val pagePadding = if (screenWidthDp >= 600) 32.dp else 18.dp
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF18264A), Color(0xFF0D1426), AppBg))).imePadding().padding(horizontal = pagePadding, vertical = if (session != null) 0.dp else 16.dp)) {
        when {
            restoring -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator(color = Mint); Spacer(Modifier.height(12.dp))
                Text("নিরাপদ Session যাচাই হচ্ছে...", color = Color.LightGray)
            }
            session != null -> ChatHomeScreen(context, session!!, onSignOut = {
                val current = session ?: return@ChatHomeScreen
                busy = true
                Thread {
                    runCatching { SupabaseAuth.signOut(context, current) }
                    Handler(Looper.getMainLooper()).post { session = null; busy = false; message = "Sign out সফল হয়েছে।" }
                }.start()
            })
            else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(112.dp).background(Brush.linearGradient(listOf(Color(0xFF5D5CCB), Color(0xFF267F91))), CircleShape), contentAlignment = Alignment.Center) {
                    Image(painter = painterResource(R.drawable.own_connect_logo), contentDescription = "Own Connect logo", modifier = Modifier.size(78.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text("Own Connect", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.9).sp)
                Text("A quieter, closer space for your people.", color = Color(0xFFB8C5DC), fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(6.dp).background(Mint, CircleShape))
                    Text("PRIVATE • INVITATION ONLY", color = Mint, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                }
                Spacer(Modifier.height(26.dp))
                Card(Modifier.fillMaxWidth().widthIn(max = 480.dp), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF121D32)), elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)) {
                    Column(Modifier.padding(if (screenWidthDp >= 600) 26.dp else 18.dp)) {
                        Text(when { signUp -> "Create your account"; forgot -> "Reset password"; else -> "Welcome back" }, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.35).sp)
                        Text(when { signUp -> "Your private circle starts here."; forgot -> "We’ll email you a secure reset link."; else -> "Sign in to continue your conversations." }, color = MutedText, fontSize = 11.sp)
                        Spacer(Modifier.height(18.dp))
                        if (signUp) {
                            OutlinedTextField(displayName, { displayName = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Your name") }, enabled = !busy)
                            Spacer(Modifier.height(10.dp))
                        }
                        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Email address") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), enabled = !busy)
                        if (!forgot) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Password (min. 8 characters)") },
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "HIDE" else "SHOW") } },
                                enabled = !busy)
                        }
                        if (signUp) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(invite, { invite = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Invitation code") }, enabled = !busy)
                        }
                        if (message != null) { Spacer(Modifier.height(10.dp)); Text(message!!, color = if (isError) Color(0xFFFF9090) else Mint, fontSize = 12.sp) }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { submit() }, Modifier.fillMaxWidth().height(54.dp), enabled = !busy,
                            shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            else Text(when { signUp -> "Create account"; forgot -> "Send reset link"; else -> "Sign in" })
                        }
                        if (!signUp && !forgot) TextButton(onClick = { forgot = true; message = null }, Modifier.align(Alignment.End)) { Text("Forgot password?") }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text(when { signUp -> "Already registered?"; forgot -> "Remembered password?"; else -> "New to Own Connect?" }, color = Color.LightGray, fontSize = 12.sp)
                            TextButton(onClick = { if (forgot) forgot = false else signUp = !signUp; message = null }) {
                                Text(when { signUp -> "Sign in"; forgot -> "Back"; else -> "Join with invite" }, color = Mint)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text("PRIVATE BY INVITATION  •  VERSION 1.12.0", color = Color(0xFF8190AA), fontSize = 9.sp, letterSpacing = 1.15.sp)
            }
        }
    }
}

@Composable
private fun ChatHomeScreen(context: Context, session: AuthSession, onSignOut: () -> Unit) {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var members by remember { mutableStateOf<List<Member>>(emptyList()) }
    var inbox by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("inbox") }
    var groups by remember { mutableStateOf<List<GroupItem>>(emptyList()) }
    var showCreateGroup by remember { mutableStateOf(false) }
    var managingGroup by remember { mutableStateOf<GroupItem?>(null) }
    var groupTitle by remember { mutableStateOf("") }
    var selectedGroupMembers by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupBusy by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var profileName by remember { mutableStateOf("") }
    var profileBio by remember { mutableStateOf("") }
    var profileAvatarPath by remember { mutableStateOf<String?>(null) }
    var profileAvatarBusy by remember { mutableStateOf(false) }
    var profileSaving by remember { mutableStateOf(false) }
    var profileError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var activeMember by remember { mutableStateOf<Member?>(null) }
    var activeConversation by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun loadMembers() { loading=true; error=null; Thread {
        val r=runCatching { SupabaseChat.members(session) }
        Handler(Looper.getMainLooper()).post { loading=false; r.onSuccess { members=it }.onFailure { error=it.message } }
    }.start() }
    fun loadGroups() { Thread {
        val r=runCatching { SupabaseChat.groups(session) }
        Handler(Looper.getMainLooper()).post { r.onSuccess { groups=it }.onFailure { error=it.message } }
    }.start() }
    fun loadInbox() { error=null; Thread {
        val r=runCatching { SupabaseChat.inbox(session) }
        Handler(Looper.getMainLooper()).post {
            r.onSuccess { fresh ->
                val previous = inbox.associateBy { it.conversationId }
                fresh.forEach { item ->
                    val old = previous[item.conversationId]
                    if (old != null && item.lastSenderId != session.userId && item.previewAt.isNotBlank() && item.previewAt > old.previewAt) showIncomingNotification(context, item)
                }
                inbox = fresh
                val pendingConversation = context.getSharedPreferences("own_connect_call_intent", Context.MODE_PRIVATE)
                    .getString("conversation_id", null)
                if (!pendingConversation.isNullOrBlank()) {
                    val pendingChat = fresh.firstOrNull { it.conversationId == pendingConversation }
                    if (pendingChat != null) {
                        activeMember = pendingChat.member
                        activeConversation = pendingChat.conversationId
                        context.getSharedPreferences("own_connect_call_intent", Context.MODE_PRIVATE)
                            .edit().clear().apply()
                    }
                }
            }.onFailure { error=it.message }
        }
    }.start() }
    fun loadProfile() {
        Thread {
            val result = runCatching { SupabaseChat.myProfile(session) }
            Handler(Looper.getMainLooper()).post {
                result.onSuccess { profileName = it.name; profileBio = it.bio; profileAvatarPath = it.avatarPath }
                    .onFailure { profileError = it.message }
            }
        }.start()
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !profileAvatarBusy) {
            profileAvatarBusy = true; profileError = null
            Thread {
                val result = runCatching { SupabaseChat.uploadAvatar(context, session, uri) }
                Handler(Looper.getMainLooper()).post {
                    profileAvatarBusy = false
                    result.onSuccess { profileAvatarPath = it; loadMembers(); loadInbox() }
                        .onFailure { profileError = it.message ?: "Avatar upload ব্যর্থ" }
                }
            }.start()
        }
    }
    LaunchedEffect(session.userId) {
        loadMembers(); loadInbox(); loadGroups(); loadProfile()
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { fcmToken ->
                Thread {
                    val registration = runCatching { registerFcmToken(session, fcmToken) }
                    Handler(Looper.getMainLooper()).post {
                        registration.onFailure {
                            error = "কল নোটিফিকেশন সেটআপ ব্যর্থ: ${it.message ?: "অজানা ত্রুটি"}"
                        }
                    }
                }.start()
            }
            .addOnFailureListener { tokenError ->
                error = "Firebase device token পাওয়া যায়নি: ${tokenError.message ?: "অজানা ত্রুটি"}"
            }
        while (true) {
            if (context.getSharedPreferences("own_connect_settings", Context.MODE_PRIVATE).getBoolean("show_online_status", true)) {
                Thread { runCatching { SupabaseChat.touchPresence(session) } }.start()
            }
            delay(60000)
        }
    }
    LaunchedEffect(tab,activeConversation) { if(tab=="inbox" && activeConversation==null) while(true) { delay(12000); loadInbox() } }
    if(activeMember!=null && activeConversation!=null) {
        DirectChatScreen(session,activeMember!!,activeConversation!!,isGroup = activeMember!!.id == "group") { activeMember=null; activeConversation=null; loadInbox(); loadGroups() }
        return
    }
    Column(Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(Color(0xFF10172A), AppBg, Color(0xFF080B14))))
        .padding(horizontal = if (screenWidthDp >= 600) 22.dp else 10.dp, vertical = 5.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF222B4B), Color(0xFF14263A), Color(0xFF172238))), RoundedCornerShape(24.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(painterResource(R.drawable.own_connect_logo), "Own Connect logo", Modifier.size(34.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Own Connect", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.55).sp)
                Text("YOUR PRIVATE SPACE  •  ${session.email}", color = Color(0xFFB6C2D8), fontSize = 9.sp, maxLines = 1, letterSpacing = 0.35.sp)
            }
            AvatarView(session, profileAvatarPath, profileName.ifBlank { "U" }, 38.dp, Modifier.clickable { showProfile=true; profileError=null; loadProfile() })
            Spacer(Modifier.width(7.dp))
            TextButton(onClick = { showSettings = true }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp)) {
                Text("⚙", color = Color(0xFFB8C5DC), fontSize = 19.sp)
            }
            TextButton(onClick = onSignOut, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)) {
                Text("Exit", color = Color(0xFFFFA0A5), fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().background(Color(0xFF111B2D), RoundedCornerShape(19.dp)).padding(5.dp)) {
            listOf("inbox" to "✉  Messages", "members" to "◎  People", "groups" to "◈  Groups").forEach { (key, label) ->
                Box(
                    Modifier.weight(1f)
                        .background(if (tab == key) Brush.linearGradient(listOf(Color(0xFF5B63B8), Color(0xFF287D87))) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)), RoundedCornerShape(14.dp))
                        .clickable { tab = key }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (tab == key) Color.White else Color(0xFF9BAAC2),
                        fontWeight = if (tab == key) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.15.sp)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if(tab=="inbox") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Messages", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.55).sp)
                    Text("${inbox.size} conversations  •  ${inbox.count { it.unread }} unread", color = MutedText, fontSize = 11.sp)
                }
                TextButton(onClick = { loadInbox() }) { Text("Refresh", color = Mint, fontSize = 12.sp) }
            }
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                singleLine = true, placeholder = { Text("Search conversations", fontSize = 12.sp) },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Mint, unfocusedBorderColor = Color(0xFF293A53),
                    focusedContainerColor = ElevatedBg, unfocusedContainerColor = ElevatedBg
                )
            )
            val visibleInbox = inbox.filter { it.member.name.contains(search, true) || it.preview.contains(search, true) }
            if(error!=null) Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(error!!,color=Color(0xFFFF9999),textAlign=TextAlign.Center)
                    TextButton(onClick={loadInbox()}) { Text("Try again",color=Mint) }
                }
            } else if(inbox.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("এখনো কোনো কথোপকথন নেই",color=Color.White)
                    Text("Members থেকে কাউকে বেছে চ্যাট শুরু করুন",color=Color.LightGray,fontSize=12.sp)
                    TextButton(onClick={tab="members"}) { Text("Find members",color=Mint) }
                }
            } else if (visibleInbox.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment=Alignment.Center) {
                Text("No matching conversations", color = MutedText, fontSize = 12.sp)
            } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 6.dp)) {
                items(visibleInbox,key={it.conversationId}) { item ->
                    Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF1C2B46), Color(0xFF121D31))), RoundedCornerShape(16.dp)).clickable { activeMember=item.member; activeConversation=item.conversationId }.padding(horizontal = 11.dp, vertical = 10.dp),verticalAlignment=Alignment.CenterVertically) {
                        AvatarView(session, item.member.avatarPath, item.member.name, 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(item.member.name,color=Color.White,fontWeight=FontWeight.SemiBold)
                            }
                            Text(item.preview,color=if(item.unread) Color.White else Color.LightGray,fontSize=12.sp,maxLines=1)
                            Text(formatPresence(item.member.lastSeenAt), color=if(formatPresence(item.member.lastSeenAt)=="Online") Mint else MutedText, fontSize=10.sp)
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(formatDateTime(item.previewAt), color = MutedText, fontSize = 9.sp)
                            if(item.unread) Box(Modifier.size(9.dp).background(Mint,CircleShape))
                        }
                    }
                }
            }
        } else if (tab == "groups") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your Groups", color=Color.White, fontSize=20.sp, fontWeight=FontWeight.Bold, letterSpacing=(-0.45).sp)
                    Text("${groups.size} private group conversations", color=MutedText, fontSize=11.sp)
                }
                Button(onClick = { groupTitle=""; selectedGroupMembers=emptySet(); showCreateGroup=true }, enabled=!groupBusy) { Text("Create +") }
            }
            if (groups.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment=Alignment.Center) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text("এখনো কোনো Group নেই", color=Color.White)
                        Text("Create + চাপ দিয়ে প্রথম Group তৈরি করো", color=Color.LightGray, fontSize=12.sp)
                    }
                }
            } else LazyColumn(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(5.dp)) {
                items(groups, key={it.id}) { group ->
                    Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF1A2942), Color(0xFF121C30))), RoundedCornerShape(21.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).background(Color(0xFF263B60), CircleShape), contentAlignment=Alignment.Center) {
                            Text("G", color=Mint, fontWeight=FontWeight.Bold, fontSize = 18.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(group.title, color=Color.White, fontWeight=FontWeight.SemiBold)
                            Text("Group chat", color=Color.LightGray, fontSize=11.sp)
                        }
                        Column(horizontalAlignment=Alignment.End) {
                            TextButton(onClick={ managingGroup=group }) { Text("Manage", color=Mint) }
                            TextButton(onClick={
                                activeMember=Member("group",group.title,"Group conversation"); activeConversation=group.id
                            }) { Text("Open ›", color=Mint) }
                        }
                    }
                }
            }
        } else {
            Text("Your private circle",color=Color.White,fontSize=23.sp,fontWeight=FontWeight.ExtraBold,letterSpacing=(-0.45).sp)
            Text("${members.size} members in your network", color=MutedText, fontSize=11.sp, modifier=Modifier.padding(top=2.dp))
            OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search members")})
            if(loading) Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) { CircularProgressIndicator(color=Mint) }
            else if(error!=null) Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) { Text(error!!,color=Color(0xFFFF9999)); TextButton(onClick={loadMembers()}) { Text("Try again",color=Mint) } }
            else {
                val filtered=members.filter { it.name.contains(search,true)||it.bio.contains(search,true) }
                if(filtered.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) { Text("এখনো অন্য কোনো সদস্য নেই।",color=Color.LightGray) }
                else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(filtered,key={it.id}) { member ->
                        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF1A2942), Color(0xFF121C30))),RoundedCornerShape(21.dp)).clickable(enabled=!busy) {
                            busy=true; Thread {
                                val r=runCatching { SupabaseChat.openDirect(session,member.id) }
                                Handler(Looper.getMainLooper()).post { busy=false; r.onSuccess { activeMember=member; activeConversation=it }.onFailure { error=it.message } }
                            }.start()
                        }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                            AvatarView(session, member.avatarPath, member.name, 44.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(member.name,color=Color.White,fontWeight=FontWeight.SemiBold)
                                Text(member.bio.ifBlank{"Own Connect member"},color=Color.LightGray,fontSize=11.sp)
                                Text(formatPresence(member.lastSeenAt), color=if(formatPresence(member.lastSeenAt)=="Online") Mint else Color(0xFF8492AA), fontSize=9.sp)
                            }
                            Text("Chat ›",color=Mint)
                        }
                    }
                }
            }
        }
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Mint)
        Text("PRIVATE • INVITATION-ONLY NETWORK", Modifier.fillMaxWidth().padding(top = 9.dp), color = Color(0xFF66758F), fontSize = 9.sp, textAlign = TextAlign.Center, letterSpacing = 1.sp)
    }
    if (managingGroup != null) {
        GroupManagementDialog(
            session = session,
            group = managingGroup!!,
            availableMembers = members,
            onClose = { managingGroup = null },
            onChanged = { updated ->
                groups = groups.map { if (it.id == updated.id) updated else it }
                managingGroup = updated
                loadGroups()
            },
            onRemoved = { removedId ->
                groups = groups.filterNot { it.id == removedId }
                managingGroup = null
                if (activeConversation == removedId) { activeConversation = null; activeMember = null }
            }
        )
    }
    if (showCreateGroup) {
        AlertDialog(
            onDismissRequest = { if (!groupBusy) showCreateGroup=false },
            title = { Text("Create a group") },
            text = {
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(groupTitle, { groupTitle=it }, Modifier.fillMaxWidth(),
                        label={Text("Group name")}, singleLine=true, enabled=!groupBusy)
                    Text("Add members (optional)", color=Color.LightGray, fontSize=12.sp)
                    if (members.isEmpty()) Text("এখনো অন্য সদস্য নেই। তুমি একাই Group তৈরি করতে পারো; পরে সদস্য যোগ করার সুবিধা আসবে।", color=Color.LightGray, fontSize=11.sp)
                    else LazyColumn(Modifier.heightIn(max=220.dp)) {
                        items(members, key={it.id}) { m ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(checked=m.id in selectedGroupMembers, onCheckedChange={ checked ->
                                    selectedGroupMembers = if (checked) selectedGroupMembers + m.id else selectedGroupMembers - m.id
                                }, enabled=!groupBusy)
                                Text(m.name, color=Color.White)
                            }
                        }
                    }
                    if (error != null) Text(error!!, color=Color(0xFFFF9999), fontSize=11.sp)
                }
            },
            confirmButton = {
                TextButton(enabled=!groupBusy && groupTitle.trim().isNotEmpty(), onClick={
                    groupBusy=true; error=null
                    Thread {
                        val result=runCatching { SupabaseChat.createGroup(session, groupTitle, selectedGroupMembers.toList()) }
                        Handler(Looper.getMainLooper()).post {
                            groupBusy=false
                            result.onSuccess { cid ->
                                showCreateGroup=false
                                groups = groups + GroupItem(cid, groupTitle.trim())
                                activeMember=Member("group",groupTitle.trim(),"Group conversation")
                                activeConversation=cid
                            }.onFailure { error=it.message }
                        }
                    }.start()
                }) { if(groupBusy) CircularProgressIndicator(Modifier.size(16.dp)) else Text("Create") }
            },
            dismissButton = { TextButton(onClick={showCreateGroup=false}, enabled=!groupBusy) { Text("Cancel") } }
        )
    }
    if (showProfile) {
        Dialog(
            onDismissRequest = { if (!profileSaving) showProfile = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                Modifier.fillMaxSize().padding(10.dp),
                shape = RoundedCornerShape(28.dp),
                color = Color(0xFF0E1728)
            ) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Your profile", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { if (!profileSaving) showProfile = false }) { Text("Close", color = Mint) }
                    }
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF26375A), Color(0xFF142D40))), RoundedCornerShape(22.dp)).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AvatarView(session, profileAvatarPath, profileName.ifBlank { "U" }, 88.dp)
                        Text(profileName.ifBlank { "Own Connect member" }, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(session.email, color = Color(0xFFB8C5DC), fontSize = 11.sp)
                        Text("PRIVATE MEMBER", color = Mint, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    }
                    Text("PROFILE DETAILS", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Profile photo", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("JPG / PNG / WEBP · max 5 MB", color = MutedText, fontSize = 10.sp)
                        }
                        TextButton(enabled = !profileAvatarBusy && !profileSaving, onClick = { avatarPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }) {
                            if (profileAvatarBusy) CircularProgressIndicator(Modifier.size(14.dp), color = Mint) else Text("Change", color = Mint)
                        }
                    }
                    OutlinedTextField(profileName, { profileName = it }, Modifier.fillMaxWidth(),
                        label = { Text("Display name") }, singleLine = true, enabled = !profileSaving,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Mint, unfocusedBorderColor = Color(0xFF34435C)))
                    OutlinedTextField(profileBio, { profileBio = it }, Modifier.fillMaxWidth(),
                        label = { Text("About you") }, minLines = 3, maxLines = 4, enabled = !profileSaving,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Mint, unfocusedBorderColor = Color(0xFF34435C)))
                    if (profileError != null) Text(profileError!!, color = Color(0xFFFF9999), fontSize = 12.sp)
                    Button(
                        onClick = {
                            profileSaving = true; profileError = null
                            Thread {
                                val result = runCatching { SupabaseChat.updateProfile(session, profileName, profileBio) }
                                Handler(Looper.getMainLooper()).post {
                                    profileSaving = false
                                    result.onSuccess { showProfile = false; loadMembers(); loadInbox() }
                                        .onFailure { profileError = it.message ?: "Profile update failed" }
                                }
                            }.start()
                        },
                        Modifier.fillMaxWidth().height(50.dp),
                        enabled = !profileSaving && profileName.trim().isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        shape = RoundedCornerShape(15.dp)
                    ) {
                        if (profileSaving) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("Save profile", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Member ID", color = MutedText, fontSize = 10.sp)
                    Row(Modifier.fillMaxWidth().background(Color(0xFF172238), RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(session.userId, color = Color(0xFFB8C5DC), fontSize = 10.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = { android.content.ClipData.newPlainText("Member ID", session.userId).also { clip -> (context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip) } }) {
                            Text("Copy", color = Mint, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
    if (showSettings) {
        OwnConnectSettingsDialog(session, onClose = { showSettings = false })
    }
}

@Composable
private fun OwnConnectSettingsDialog(session: AuthSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("own_connect_settings", Context.MODE_PRIVATE) }
    var notifications by remember { mutableStateOf(prefs.getBoolean("notifications_enabled", true)) }
    var sounds by remember { mutableStateOf(prefs.getBoolean("notification_sound", true)) }
    var vibration by remember { mutableStateOf(prefs.getBoolean("notification_vibration", true)) }
    var onlineStatus by remember { mutableStateOf(prefs.getBoolean("show_online_status", true)) }
    var callSpeakerDefault by remember { mutableStateOf(prefs.getBoolean("call_speaker_default", true)) }
    var meteredDomain by remember { mutableStateOf(prefs.getString("metered_domain", "").orEmpty()) }
    var meteredTurnKey by remember { mutableStateOf(prefs.getString("metered_turn_api_key", "").orEmpty()) }
    var showTurnKey by remember { mutableStateOf(false) }
    var turnSettingsMessage by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(10.dp), shape = RoundedCornerShape(28.dp), color = Color(0xFF0E1728)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Settings", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Done", color = Mint) }
                }
                Text("ACCOUNT", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                Column(Modifier.fillMaxWidth().background(Color(0xFF172238), RoundedCornerShape(16.dp)).padding(14.dp)) {
                    Text("Signed in as", color = MutedText, fontSize = 10.sp)
                    Text(session.email, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("Private invitation-only account", color = MutedText, fontSize = 10.sp)
                }
                Text("NOTIFICATIONS", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                SettingsSwitchRow("Message notifications", "Show alerts for new messages", notifications) {
                    notifications = it; prefs.edit().putBoolean("notifications_enabled", it).apply()
                }
                SettingsSwitchRow("Notification sound", "Play a sound with message alerts", sounds, enabled = notifications) {
                    sounds = it; prefs.edit().putBoolean("notification_sound", it).apply()
                }
                SettingsSwitchRow("Vibration", "Vibrate for message alerts", vibration, enabled = notifications) {
                    vibration = it; prefs.edit().putBoolean("notification_vibration", it).apply()
                }
                HorizontalDivider(color = Color(0xFF293650))
                Text("PRIVACY", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                SettingsSwitchRow("Show online status", "Allow members to see your recent activity", onlineStatus) {
                    onlineStatus = it; prefs.edit().putBoolean("show_online_status", it).apply()
                    if (!it) Thread {
                        val older = java.time.Instant.now().minusSeconds(180).toString()
                        SupabaseHttp.request("PATCH", "/rest/v1/profiles?id=eq.${session.userId}", JSONObject().put("last_seen_at", older), session.accessToken, "return=minimal")
                    }.start()
                }
                HorizontalDivider(color = Color(0xFF293650))
                Text("CALL PREFERENCES", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                SettingsSwitchRow("Speakerphone by default", "Start calls using the loudspeaker; turn it off for earpiece mode", callSpeakerDefault) {
                    callSpeakerDefault = it
                    prefs.edit().putBoolean("call_speaker_default", it).apply()
                }
                HorizontalDivider(color = Color(0xFF293650))
                Text("CALL CONNECTIVITY", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                Text("Optional TURN relay improves calls across mobile networks and restrictive Wi-Fi. Create a free Metered TURN account and paste the app domain and TURN API key below. Without these values, calls use STUN and may not connect on every network.",
                    color = MutedText, fontSize = 11.sp, lineHeight = 16.sp)
                OutlinedTextField(
                    value = meteredDomain,
                    onValueChange = { meteredDomain = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Metered app domain") },
                    placeholder = { Text("yourappname.metered.live") },
                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 12.sp)
                )
                OutlinedTextField(
                    value = meteredTurnKey,
                    onValueChange = { meteredTurnKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("TURN API key") },
                    visualTransformation = if (showTurnKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { TextButton(onClick = { showTurnKey = !showTurnKey }) { Text(if (showTurnKey) "HIDE" else "SHOW") } },
                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 12.sp)
                )
                Button(
                    onClick = {
                        prefs.edit()
                            .putString("metered_domain", meteredDomain.trim())
                            .putString("metered_turn_api_key", meteredTurnKey.trim())
                            .apply()
                        turnSettingsMessage = if (meteredDomain.isNotBlank() && meteredTurnKey.isNotBlank())
                            "TURN settings saved. They will apply to your next call."
                        else "Saved. STUN-only mode will be used until TURN credentials are added."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Save call connectivity") }
                if (turnSettingsMessage != null) Text(turnSettingsMessage!!, color = Mint, fontSize = 11.sp)
                HorizontalDivider(color = Color(0xFF293650))
                Text("APP", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                SettingsInfoRow("Appearance", "Dark premium theme")
                SettingsInfoRow("Version", "1.12.0 · Own Connect")
                SettingsInfoRow("Security", "Encrypted session storage")
                Text("One-to-one audio and video calling is available in direct chats. Background incoming-call alerts need the Firebase push setup to be deployed.",
                    color = MutedText, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun CallControlButton(icon: String, label: String, active: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.size(58.dp).background(
                if (active) Color(0xFF315C72) else Color(0xFF26334A),
                CircleShape
            ).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(icon, fontSize = 22.sp)
        }
        Text(label, color = Color(0xFFD4DCEC), fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Color.White else MutedText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = MutedText, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Mint))
    }
}

@Composable
private fun SettingsInfoRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF172238), RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = MutedText, fontSize = 10.sp)
    }
}

@Composable
private fun GroupManagementDialog(
    session: AuthSession,
    group: GroupItem,
    availableMembers: List<Member>,
    onClose: () -> Unit,
    onChanged: (GroupItem) -> Unit,
    onRemoved: (String) -> Unit
) {
    var groupMembers by remember(group.id) { mutableStateOf<List<GroupMember>>(emptyList()) }
    var title by remember(group.id) { mutableStateOf(group.title) }
    var loading by remember(group.id) { mutableStateOf(true) }
    var busy by remember(group.id) { mutableStateOf(false) }
    var error by remember(group.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(group.id) { mutableStateOf(false) }
    fun reload() {
        loading = true
        Thread {
            val r = runCatching { SupabaseChat.groupMembers(session, group.id) }
            Handler(Looper.getMainLooper()).post {
                loading = false
                r.onSuccess { groupMembers = it }.onFailure { error = it.message }
            }
        }.start()
    }
    fun perform(action: () -> Unit, after: () -> Unit = { reload() }) {
        if (busy) return
        busy = true; error = null
        Thread {
            val r = runCatching { action() }
            Handler(Looper.getMainLooper()).post {
                busy = false
                r.onSuccess { after() }.onFailure { error = it.message ?: "Action failed" }
            }
        }.start()
    }
    LaunchedEffect(group.id) { reload() }
    val myRole = groupMembers.firstOrNull { it.id == session.userId }?.role
    val inGroupIds = groupMembers.map { it.id }.toSet()
    val candidates = availableMembers.filter { it.id !in inGroupIds }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Manage group") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Group name") }, enabled = !busy && (myRole == "owner" || myRole == "admin"))
                if (myRole == "owner" || myRole == "admin") {
                    TextButton(enabled = !busy && title.trim().length >= 2 && title.trim() != group.title,
                        onClick = { perform({ SupabaseChat.renameGroup(session, group.id, title) }) {
                            onChanged(group.copy(title = title.trim()))
                        } }) { Text("Save group name") }
                }
                HorizontalDivider()
                Text("Members (${groupMembers.size})", color = Mint, fontWeight = FontWeight.Bold)
                if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Mint)
                else groupMembers.forEach { gm ->
                    Column(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(10.dp)).padding(9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(gm.name + if (gm.id == session.userId) " (You)" else "", color = Color.White)
                                Text(gm.role.uppercase(), color = Color.LightGray, fontSize = 10.sp)
                            }
                            if (gm.id != session.userId) {
                                if (myRole == "owner" && gm.role != "owner") {
                                    TextButton(enabled = !busy, onClick = {
                                        perform({ SupabaseChat.setGroupRole(session, group.id, gm.id, if (gm.role == "admin") "member" else "admin") })
                                    }) { Text(if (gm.role == "admin") "Make member" else "Make admin", color = Mint, fontSize = 10.sp) }
                                    TextButton(enabled = !busy, onClick = {
                                        perform({ SupabaseChat.transferGroupOwnership(session, group.id, gm.id) })
                                    }) { Text("Transfer owner", color = Mint, fontSize = 10.sp) }
                                }
                                if (myRole == "owner" || (myRole == "admin" && gm.role == "member")) {
                                    TextButton(enabled = !busy, onClick = {
                                        perform({ SupabaseChat.removeGroupMember(session, group.id, gm.id) })
                                    }) { Text("Remove", color = Color(0xFFFF9999), fontSize = 10.sp) }
                                }
                            }
                        }
                    }
                }
                if ((myRole == "owner" || myRole == "admin") && candidates.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Add members", color = Mint, fontWeight = FontWeight.Bold)
                    candidates.forEach { candidate ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(candidate.name, Modifier.weight(1f), color = Color.White)
                            TextButton(enabled = !busy, onClick = {
                                perform({ SupabaseChat.addGroupMember(session, group.id, candidate.id) })
                            }) { Text("Add", color = Mint) }
                        }
                    }
                }
                if (error != null) Text(error!!, color = Color(0xFFFF9999), fontSize = 11.sp)
                if (myRole != "owner" && myRole != null) {
                    TextButton(enabled = !busy, onClick = {
                        perform({ SupabaseChat.leaveGroup(session, group.id) }, { onRemoved(group.id) })
                    }) { Text("Leave group", color = Color(0xFFFF9999)) }
                }
                if (myRole == "owner") {
                    TextButton(enabled = !busy, onClick = { confirmDelete = true }) {
                        Text("Delete group permanently", color = Color(0xFFFF7777))
                    }
                    Text("Transfer ownership before leaving. Deleting a group permanently removes its messages.", color = Color.LightGray, fontSize = 10.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Done") } },
        dismissButton = { if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Mint) }
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmDelete = false },
            title = { Text("Delete this group?") },
            text = { Text("This permanently deletes the group, its membership and all messages. This cannot be undone.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    perform({ SupabaseChat.deleteGroup(session, group.id) }, { onRemoved(group.id) })
                    confirmDelete = false
                }) { Text("Delete permanently", color = Color(0xFFFF7777)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }, enabled = !busy) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DirectChatScreen(session: AuthSession, member: Member, conversationId: String, isGroup: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    var activeCall by remember(conversationId) { mutableStateOf<OwnCallSession?>(null) }
    var incomingCall by remember(conversationId) { mutableStateOf<OwnCallSession?>(null) }
    var callEngine by remember(conversationId) { mutableStateOf<OwnCallEngine?>(null) }
    var remoteVideoTrack by remember(conversationId) { mutableStateOf<VideoTrack?>(null) }
    var callStatus by remember(conversationId) { mutableStateOf("connecting") }
    var callBusy by remember(conversationId) { mutableStateOf(false) }
    var callError by remember(conversationId) { mutableStateOf<String?>(null) }
    var pendingCallType by remember(conversationId) { mutableStateOf<String?>(null) }
    var pendingIncomingCall by remember(conversationId) { mutableStateOf<OwnCallSession?>(null) }
    var lastSignalId by remember(conversationId) { mutableLongStateOf(0L) }
    var callSeconds by remember(conversationId) { mutableIntStateOf(0) }
    var microphoneEnabled by remember(conversationId) { mutableStateOf(true) }
    var cameraEnabled by remember(conversationId) { mutableStateOf(true) }
    var speakerEnabled by remember(conversationId) { mutableStateOf(context.getSharedPreferences("own_connect_settings", Context.MODE_PRIVATE).getBoolean("call_speaker_default", true)) }
    var callRenderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }

    fun createEngine(call: OwnCallSession): OwnCallEngine {
        val engine = OwnCallEngine(
            context = context,
            videoEnabled = call.callType == "video",
            onIce = { candidate ->
                Thread {
                    runCatching {
                        SupabaseCalls.sendSignal(session, call.id, "ice_candidate",
                            JSONObject().put("candidate", candidate.sdp)
                                .put("sdp_mid", candidate.sdpMid)
                                .put("sdp_mline_index", candidate.sdpMLineIndex))
                    }
                }.start()
            },
            onRemoteVideo = { track -> Handler(Looper.getMainLooper()).post { remoteVideoTrack = track } },
            onConnectionState = { state ->
                Handler(Looper.getMainLooper()).post {
                    callStatus = state
                    if (state == "failed") callError = "কল সংযোগ ব্যর্থ হয়েছে। নেটওয়ার্ক বা TURN সংযোগ পরীক্ষা করুন।"
                }
            }
        )
        engine.start()
        return engine
    }

    fun finishCall(sendHangup: Boolean = true) {
        val call = activeCall
        if (call != null) {
            Thread {
                if (sendHangup) {
                    runCatching { SupabaseCalls.sendSignal(session, call.id, "hangup") }
                    runCatching { SupabaseCalls.updateStatus(session, call.id, "ended") }
                }
            }.start()
        }
        callEngine?.release()
        callEngine = null
        OwnCallForeground.stop(context)
        remoteVideoTrack = null
        activeCall = null
        callStatus = "ended"
        callSeconds = 0
        microphoneEnabled = true
        cameraEnabled = true
        audioManager.isSpeakerphoneOn = false
        audioManager.mode = android.media.AudioManager.MODE_NORMAL
    }

    var beginOutgoingCall: ((String) -> Unit)? = null
    var beginAcceptCall: ((OwnCallSession) -> Unit)? = null
    val callPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val accepted = grants.values.all { it }
        val incoming = pendingIncomingCall
        val outgoing = pendingCallType
        pendingIncomingCall = null
        pendingCallType = null
        if (!accepted) {
            callError = "কলের জন্য Microphone ও প্রয়োজনে Camera permission প্রয়োজন।"
        } else if (incoming != null) beginAcceptCall?.invoke(incoming)
        else if (outgoing != null) beginOutgoingCall?.invoke(outgoing)
    }

    fun requestCallPermissions(type: String, incoming: OwnCallSession? = null) {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (type == "video") needed.add(Manifest.permission.CAMERA)
        val missing = needed.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            if (incoming != null) beginAcceptCall?.invoke(incoming) else beginOutgoingCall?.invoke(type)
        } else {
            pendingIncomingCall = incoming
            pendingCallType = if (incoming == null) type else null
            callPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    beginOutgoingCall = { type ->
        if (!callBusy && activeCall == null && !isGroup) {
            callBusy = true
            callError = null
            Thread {
                val result = runCatching {
                    val call = SupabaseCalls.create(session, conversationId, member.id, type)
                    val engine = createEngine(call)
                    call to engine
                }
                Handler(Looper.getMainLooper()).post {
                    callBusy = false
                    result.onSuccess { (call, engine) ->
                        activeCall = call
                        callEngine = engine
                        audioManager.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
                        audioManager.isSpeakerphoneOn = speakerEnabled
                        // Keep the call UI in the foreground activity. A microphone/camera foreground service can throw on newer Android versions.
                        callStatus = "calling"
                        lastSignalId = 0L
                        engine.createOffer(
                            onReady = { sdp ->
                                Thread {
                                    val sent = runCatching {
                                        SupabaseCalls.sendSignal(session, call.id, "offer", JSONObject().put("sdp", sdp))
                                        SupabaseCalls.sendIncomingPush(session, call.id)
                                    }
                                    Handler(Looper.getMainLooper()).post {
                                        if (sent.isFailure) {
                                            callStatus = "calling_no_push"
                                            callError = "কলের notification পাঠানো যায়নি: ${sent.exceptionOrNull()?.message ?: "অজানা ত্রুটি"}"
                                        } else {
                                            callError = null
                                        }
                                    }
                                }.start()
                            },
                            onError = { message -> Handler(Looper.getMainLooper()).post { callError = "Offer তৈরি হয়নি: $message"; finishCall() } }
                        )
                    }.onFailure { callError = it.message ?: "কল শুরু করা যায়নি।" }
                }
            }.start()
        }
    }

    beginAcceptCall = { call ->
        if (!callBusy && activeCall == null) {
            callBusy = true
            Thread {
                val result = runCatching {
                    SupabaseCalls.updateStatus(session, call.id, "accepted")
                    call to createEngine(call)
                }
                Handler(Looper.getMainLooper()).post {
                    callBusy = false
                    result.onSuccess { (acceptedCall, engine) ->
                        activeCall = acceptedCall.copy(status = "accepted")
                        incomingCall = null
                        callEngine = engine
                        callStatus = "connecting"
                        lastSignalId = 0L
                        audioManager.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
                        audioManager.isSpeakerphoneOn = true
                        // Keep the call in the foreground activity; do not start a microphone/camera FGS here.
                    }.onFailure { callError = it.message ?: "কল গ্রহণ করা যায়নি।" }
                }
            }.start()
        }
    }

    fun rejectIncoming(call: OwnCallSession) {
        incomingCall = null
        Thread {
            runCatching { SupabaseCalls.updateStatus(session, call.id, "rejected") }
            runCatching { SupabaseCalls.sendSignal(session, call.id, "hangup") }
        }.start()
    }

    LaunchedEffect(conversationId, activeCall?.id) {
        while (true) {
            if (!isGroup) {
                val current = activeCall
                if (current == null) {
                    val found = withContext(Dispatchers.IO) { runCatching { SupabaseCalls.incoming(session, conversationId) }.getOrNull() }
                    if (found != null && incomingCall?.id != found.id) incomingCall = found
                    val waiting = incomingCall
                    if (waiting != null) {
                        val status = withContext(Dispatchers.IO) { runCatching { SupabaseCalls.status(session, waiting.id) }.getOrNull() }
                        if (status != "ringing") incomingCall = null
                    }
                } else {
                    val signals = withContext(Dispatchers.IO) {
                        runCatching { SupabaseCalls.signals(session, current.id, lastSignalId) }.getOrDefault(emptyList())
                    }
                    for (signal in signals) {
                        lastSignalId = maxOf(lastSignalId, signal.id)
                        when (signal.type) {
                            "offer" -> if (current.callerId != session.userId) {
                                callEngine?.acceptOffer(signal.payload.optString("sdp"),
                                    onReady = { answer ->
                                        Thread { runCatching { SupabaseCalls.sendSignal(session, current.id, "answer", JSONObject().put("sdp", answer)) } }.start()
                                    },
                                    onError = { message -> Handler(Looper.getMainLooper()).post { callError = "কল Answer ব্যর্থ: $message" } }
                                )
                            }
                            "answer" -> if (current.callerId == session.userId) {
                                callEngine?.setAnswer(signal.payload.optString("sdp")) { message ->
                                    Handler(Looper.getMainLooper()).post { callError = "কল Answer গ্রহণ হয়নি: $message" }
                                }
                            }
                            "ice_candidate" -> {
                                val candidate = IceCandidate(
                                    signal.payload.optString("sdp_mid").takeIf { it != "null" },
                                    signal.payload.optInt("sdp_mline_index"),
                                    signal.payload.optString("candidate")
                                )
                                if (candidate.sdp.isNotBlank()) callEngine?.addRemoteIce(candidate)
                            }
                            "hangup", "busy" -> Handler(Looper.getMainLooper()).post { finishCall(sendHangup = false) }
                        }
                    }
                }
            }
            delay(1000)
        }
    }

    LaunchedEffect(activeCall?.id, callStatus) {
        val ringingCall = activeCall
        if (ringingCall != null && ringingCall.callerId == session.userId &&
            (callStatus == "calling" || callStatus == "calling_no_push")) {
            delay(45000)
            if (activeCall?.id == ringingCall.id && callStatus != "connected") {
                Thread {
                    runCatching { SupabaseCalls.updateStatus(session, ringingCall.id, "missed") }
                    runCatching { SupabaseCalls.sendSignal(session, ringingCall.id, "hangup") }
                }.start()
                callEngine?.release()
                callEngine = null
                OwnCallForeground.stop(context)
                activeCall = null
                callStatus = "missed"
                callError = "কেউ কলটি গ্রহণ করেননি।"
            }
        }
        if (callStatus == "connected") {
            callSeconds = 0
            while (activeCall != null && callStatus == "connected") {
                delay(1000)
                callSeconds += 1
            }
        }
    }

    // Dispose call resources only when this chat screen leaves composition.
    // Keying this effect by activeCall?.id would run the old onDispose as soon as
    // a new call is created, immediately ending every outgoing call.
    DisposableEffect(Unit) {
        onDispose {
            callRenderer?.let { renderer -> runCatching { callEngine?.detachRemoteRenderer(renderer) } }
            callRenderer = null
            if (activeCall != null) finishCall()
        }
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val bubbleMaxWidth = (screenWidthDp * 0.78f).coerceIn(220f, 560f).dp
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var senderNames by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var draft by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var editText by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var peerReadAt by remember { mutableStateOf<String?>(null) }
    var peerTyping by remember { mutableStateOf(false) }
    var forwardingMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var selectedMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var forwardTargets by remember { mutableStateOf<List<ChatTarget>>(emptyList()) }
    var forwardingBusy by remember { mutableStateOf(false) }
    var forwardingError by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    var didInitialAutoScroll by remember(conversationId) { mutableStateOf(false) }
    var pendingNewMessages by remember { mutableIntStateOf(0) }
    fun refresh() {
        Thread {
            val result = runCatching { SupabaseChat.messages(session, conversationId) }
            val names = result.getOrNull()?.let { msgs ->
                runCatching { SupabaseChat.memberNames(session, msgs.map { it.senderId }) }.getOrDefault(emptyMap())
            } ?: emptyMap()
            runCatching { SupabaseChat.markRead(session, conversationId) }
            val peerRead = if (isGroup) null else runCatching { SupabaseChat.peerReadAt(session, conversationId) }.getOrNull()
            val typing = if (isGroup) false else runCatching { SupabaseChat.peerIsTyping(session, conversationId) }.getOrDefault(false)
            Handler(Looper.getMainLooper()).post {
                loading = false; peerReadAt = peerRead; senderNames = names; peerTyping = typing
                result.onSuccess { messages = it }.onFailure { error = it.message ?: "Message load failed" }
            }
        }.start()
    }
    fun openAttachment(path: String?) {
        if (path.isNullOrBlank()) return
        Thread {
            val result = runCatching { SupabaseChat.signedAttachmentUrl(session, path) }
            Handler(Looper.getMainLooper()).post {
                result.onSuccess { url ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        .onFailure { error = "ফাইল খোলার অ্যাপ পাওয়া যায়নি।" }
                }.onFailure { error = it.message }
            }
        }.start()
    }
    var uploading by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    var recordingPath by remember { mutableStateOf<String?>(null) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceUploading by remember { mutableStateOf(false) }
    var playingMessageId by remember { mutableStateOf<String?>(null) }
    var voicePlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var voicePaused by remember { mutableStateOf(false) }
    var playbackPositionMs by remember { mutableIntStateOf(0) }
    var playbackDurationMs by remember { mutableIntStateOf(0) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }

    val startRecording: () -> Unit = {
        try {
            val output = java.io.File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            val newRecorder = MediaRecorder()
            newRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            newRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            newRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            newRecorder.setAudioEncodingBitRate(64000)
            newRecorder.setAudioSamplingRate(44100)
            newRecorder.setMaxFileSize(15L * 1024L * 1024L)
            newRecorder.setOutputFile(output.absolutePath)
            newRecorder.prepare()
            newRecorder.start()
            recorder = newRecorder
            recordingPath = output.absolutePath
            recordingSeconds = 0
            recording = true
            error = null
        } catch (e: Exception) {
            runCatching { recorder?.release() }
            recorder = null
            recording = false
            error = "রেকর্ডিং শুরু হয়নি: ${e.message ?: "Microphone সমস্যা"}"
        }
    }
    val stopRecording: () -> Unit = {
        val activeRecorder = recorder
        val path = recordingPath
        recorder = null
        recording = false
        if (activeRecorder != null && path != null) {
            val stopped = runCatching { activeRecorder.stop() }.isSuccess
            runCatching { activeRecorder.reset(); activeRecorder.release() }
            val file = java.io.File(path)
            if (!stopped || !file.exists() || file.length() <= 1000L) {
                file.delete(); recordingPath = null
                error = "রেকর্ডিং পাওয়া যায়নি। আবার চেষ্টা করুন।"
            } else {
                error = null
            }
        }
    }
    val sendRecording: () -> Unit = {
        if (recording) stopRecording()
        val path = recordingPath
        if (!path.isNullOrBlank()) {
            val file = java.io.File(path)
            if (file.exists() && file.length() > 1000L && !voiceUploading) {
                voiceUploading = true
                recordingPath = null
                val duration = recordingSeconds.coerceAtLeast(1)
                Thread {
                    val result = runCatching { SupabaseChat.uploadVoiceMessage(session, conversationId, file, duration) }
                    file.delete()
                    Handler(Looper.getMainLooper()).post {
                        voiceUploading = false
                        recordingSeconds = 0
                        result.onSuccess { refresh() }.onFailure { error = it.message ?: "Voice upload ব্যর্থ" }
                    }
                }.start()
            } else {
                error = "রেকর্ডিং ফাইল পাওয়া যায়নি। আবার রেকর্ড করুন।"
            }
        }
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else error = "Voice পাঠাতে Microphone permission চালু করতে হবে।"
    }
    val cancelRecording: () -> Unit = {
        val activeRecorder = recorder
        val path = recordingPath
        recorder = null
        recordingPath = null
        recording = false
        recordingSeconds = 0
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        if (!path.isNullOrBlank()) java.io.File(path).delete()
        error = null
    }
    val playVoice: (ChatMessage) -> Unit = { message ->
        if (playingMessageId == message.id) {
            val current = voicePlayer
            if (current != null) {
                if (current.isPlaying) { current.pause(); voicePaused = true }
                else { current.start(); voicePaused = false }
            }
        } else {
            runCatching { voicePlayer?.release() }
            voicePlayer = null
            playingMessageId = message.id
            voicePaused = false
            playbackPositionMs = 0
            playbackDurationMs = 0
            Thread {
                val result = runCatching {
                    val path = message.attachmentPath ?: throw IllegalStateException("Voice file missing")
                    val url = SupabaseChat.signedAttachmentUrl(session, path)
                    val player = MediaPlayer()
                    player.setDataSource(url)
                    player.setOnCompletionListener {
                        it.release()
                        Handler(Looper.getMainLooper()).post {
                            if (playingMessageId == message.id) {
                                voicePlayer = null; playingMessageId = null; voicePaused = false
                                playbackPositionMs = 0
                            }
                        }
                    }
                    player.prepare()
                    if (Build.VERSION.SDK_INT >= 23) player.playbackParams = player.playbackParams.setSpeed(playbackSpeed)
                    player.start()
                    player
                }
                Handler(Looper.getMainLooper()).post {
                    result.onSuccess {
                        voicePlayer = it
                        playbackDurationMs = it.duration.coerceAtLeast(0)
                        voicePaused = false
                    }.onFailure { playingMessageId = null; error = "Voice চালানো যায়নি: \${it.message}" }
                }
            }.start()
        }
    }
    LaunchedEffect(playingMessageId, voicePaused) {
        while (playingMessageId != null && !voicePaused) {
            val player = voicePlayer
            if (player != null) {
                runCatching {
                    playbackPositionMs = player.currentPosition
                    playbackDurationMs = player.duration.coerceAtLeast(0)
                }
            }
            delay(250)
        }
    }
    LaunchedEffect(recording) {
        while (recording && recordingSeconds < 120) {
            delay(1000)
            recordingSeconds += 1
        }
        if (recording && recordingSeconds >= 120) stopRecording()
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { voicePlayer?.release() }
        }
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !uploading) {
            uploading = true
            error = null
            Thread {
                val result = runCatching { SupabaseChat.uploadAttachment(context, session, conversationId, uri) }
                Handler(Looper.getMainLooper()).post {
                    uploading = false
                    result.onSuccess { refresh() }.onFailure { error = it.message ?: "Upload failed" }
                }
            }.start()
        }
    }
    LaunchedEffect(conversationId) {
        refresh()
        while (true) { delay(4000); refresh() }
    }
    LaunchedEffect(draft, conversationId) {
        if (draft.isNotBlank()) {
            delay(550)
            withContext(Dispatchers.IO) { runCatching { SupabaseChat.setTyping(session, conversationId, true) } }
        } else {
            withContext(Dispatchers.IO) { runCatching { SupabaseChat.setTyping(session, conversationId, false) } }
        }
    }
    DisposableEffect(conversationId) {
        onDispose { Thread { runCatching { SupabaseChat.setTyping(session, conversationId, false) } }.start() }
    }
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            val wasNearBottom = layout.totalItemsCount == 0 || lastVisible >= layout.totalItemsCount - 3
            if (!didInitialAutoScroll || wasNearBottom) {
                listState.animateScrollToItem(messages.lastIndex)
                didInitialAutoScroll = true
                pendingNewMessages = 0
            } else pendingNewMessages = (pendingNewMessages + 1).coerceAtMost(99)
        }
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF111A30), Color(0xFF0B1120), AppBg))).imePadding().padding(horizontal = if (screenWidthDp >= 600) 18.dp else 8.dp, vertical = 3.dp)) {
        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF29365B), Color(0xFF172D42), Color(0xFF142238))), RoundedCornerShape(16.dp)).padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 5.dp)) {
                Text("‹", color = Mint, fontSize = 26.sp)
            }
            AvatarView(session, member.avatarPath, member.name, 34.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(member.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (!isGroup && formatPresence(member.lastSeenAt) == "Online") Box(Modifier.size(6.dp).background(Mint, CircleShape))
                    Text(when { isGroup -> "Private group"; peerTyping -> "typing…"; else -> formatPresence(member.lastSeenAt) },
                        color = if (peerTyping || (!isGroup && formatPresence(member.lastSeenAt) == "Online")) Mint else MutedText, fontSize = 10.sp)
                }
            }
            if (!isGroup) {
                TextButton(onClick = { requestCallPermissions("audio") }, enabled = !callBusy && activeCall == null,
                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp)) {
                    Text("☎", color = Mint, fontSize = 19.sp)
                }
                TextButton(onClick = { requestCallPermissions("video") }, enabled = !callBusy && activeCall == null,
                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp)) {
                    Text("▣", color = Mint, fontSize = 18.sp)
                }
            } else Text("GROUP", color = Mint, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
        HorizontalDivider(color = Color(0xFF293650).copy(alpha = 0.7f), thickness = 0.7.dp)
        if (loading && messages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Mint) }
        } else {
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 4.dp)) {
                items(messages, key = { it.id }) { msg ->
                    val mine = msg.senderId == session.userId
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                        Column(
                            Modifier.widthIn(max = bubbleMaxWidth)
                                .combinedClickable(onClick = { if (msg.deletedAt == null && msg.messageType != "voice") { if (msg.attachmentPath != null) openAttachment(msg.attachmentPath) else replyTarget = msg } }, onLongClick = { if (msg.deletedAt == null) selectedMessage = msg })
                                .background(if (mine) Brush.linearGradient(listOf(Color(0xFF625FC4), Color(0xFF286C83))) else Brush.linearGradient(listOf(Color(0xFF1B2941), Color(0xFF151F32))),
                                    RoundedCornerShape(
                                        topStart = 19.dp, topEnd = 19.dp,
                                        bottomStart = if (mine) 19.dp else 5.dp,
                                        bottomEnd = if (mine) 5.dp else 19.dp
                                    ))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            if (isGroup && !mine) Text(senderNames[msg.senderId] ?: "Member", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            if (msg.replyTo != null) Text("↳ Reply to an earlier message", color = Mint, fontSize = 10.sp)
                            if (msg.messageType == "image" && msg.attachmentPath != null && msg.deletedAt == null) {
                                PrivateImagePreview(session, msg.attachmentPath) { openAttachment(msg.attachmentPath) }
                                Text(msg.body, color = Color(0xFFDCE6F5), fontSize = 10.sp)
                            } else if (msg.messageType == "voice" && msg.attachmentPath != null && msg.deletedAt == null) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Box(
                                            Modifier.size(34.dp).background(Mint, CircleShape).clickable { playVoice(msg) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (playingMessageId == msg.id && !voicePaused) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = if (playingMessageId == msg.id && !voicePaused) "Pause voice" else "Play voice",
                                                tint = AppBg,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        Row(
                                            Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            val heights = listOf(6,10,13,8,15,9,12,6,14,10,7,13,9,15,8,11)
                                            repeat(16) { index ->
                                                val progress = if (playingMessageId == msg.id && playbackDurationMs > 0)
                                                    (playbackPositionMs.toFloat() / playbackDurationMs).coerceIn(0f, 1f) else 0f
                                                Box(
                                                    Modifier.width(2.dp).height(heights[index].dp).background(
                                                        if (index < progress * 16f) Mint else Color(0xFF70819C),
                                                        CircleShape
                                                    )
                                                )
                                            }
                                        }
                                        Text(
                                            if (playingMessageId == msg.id && playbackDurationMs > 0)
                                                formatDuration(playbackDurationMs)
                                            else msg.body.substringAfter("·").trim().ifBlank { "Audio" },
                                            color = Color(0xFFB5C0D2), fontSize = 9.sp, maxLines = 1
                                        )
                                        TextButton(
                                            enabled = playingMessageId == msg.id,
                                            onClick = {
                                                val next = when (playbackSpeed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
                                                playbackSpeed = next
                                                if (Build.VERSION.SDK_INT >= 23) voicePlayer?.let { player ->
                                                    runCatching { player.playbackParams = player.playbackParams.setSpeed(next) }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)
                                        ) {
                                            Text(if (playingMessageId == msg.id) "${playbackSpeed}x" else "1x",
                                                color = Mint, fontSize = 10.sp)
                                        }
                                    }
                                    if (playingMessageId == msg.id && playbackDurationMs > 0) {
                                        Slider(
                                            value = (playbackPositionMs.toFloat() / playbackDurationMs).coerceIn(0f, 1f),
                                            onValueChange = { fraction ->
                                                playbackPositionMs = (fraction * playbackDurationMs).toInt()
                                                runCatching { voicePlayer?.seekTo(playbackPositionMs) }
                                            },
                                            modifier = Modifier.fillMaxWidth().height(22.dp),
                                            colors = SliderDefaults.colors(thumbColor = Mint, activeTrackColor = Mint)
                                        )
                                    }
                                }
                            } else {
                                Text(if (msg.deletedAt != null) "This message was deleted" else if (msg.attachmentPath != null) "📎 " + msg.body else msg.body,
                                    color = if (msg.deletedAt != null) Color(0xFFB5C0D2) else Color.White, fontSize = 13.sp, lineHeight = 17.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                                if (msg.pinned) Text("📌 Pinned  ", color = Mint, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                                Text(formatTime(msg.createdAt) + (if (msg.editedAt != null) " · edited" else "") + (if (!isGroup && mine && peerReadAt != null && peerReadAt!! >= msg.createdAt) " · Seen" else ""),
                                    color = Color(0xFFB5C0D2), fontSize = 9.sp)
                            }
                            if (msg.deletedAt == null) {
                                if (msg.reactions.isNotEmpty()) {
                                    Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.Start) {
                                        msg.reactions.forEach { reaction ->
                                            Surface(shape = RoundedCornerShape(12.dp), color = if (reaction.reactedByMe) Color(0xFF315A72) else CardBg,
                                                modifier = Modifier.padding(end = 4.dp).clickable {
                                                    Thread {
                                                        val result = runCatching { SupabaseChat.toggleReaction(session, conversationId, msg.id, reaction.emoji) }
                                                        Handler(Looper.getMainLooper()).post { result.onSuccess { refresh() }.onFailure { error = it.message } }
                                                    }.start()
                                                }) {
                                                Text("${reaction.emoji} ${reaction.count}", modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                    color = Color.White, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                }
                        }
                    }
                }
            }
        }
        }
        if (pendingNewMessages > 0) {
            TextButton(onClick = {
                if (messages.isNotEmpty()) scrollScope.launch { listState.animateScrollToItem(messages.lastIndex) }
                pendingNewMessages = 0
            }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("↓ $pendingNewMessages new message${if (pendingNewMessages == 1) "" else "s"}", color = Mint, fontSize = 11.sp)
            }
        }
        if (error != null) {
            Text(error!!, color = Color(0xFFFF9999), fontSize = 11.sp)
            TextButton(onClick = { refresh() }) { Text("Retry", color = Mint) }
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            if (replyTarget != null) Row(Modifier.fillMaxWidth().background(ElevatedBg, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp).padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Replying: ${replyTarget!!.body.take(48)}", Modifier.weight(1f), color = Mint, fontSize = 11.sp, maxLines = 1)
                TextButton(onClick = { replyTarget = null }) { Text("Cancel", color = Color.LightGray) }
            }
            if (recording || recordingPath != null) {
                Row(
                    Modifier.fillMaxWidth().background(ElevatedBg, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.size(10.dp).background(Color(0xFFFF626D), CircleShape))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (recording) "Recording voice message" else "Voice message ready",
                            color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(18) { index ->
                                val heights = listOf(8,14,10,19,12,22,9,16,24,11,18,8,20,13,23,10,16,12)
                                Box(Modifier.width(3.dp).height(heights[index].dp).background(
                                    if (recording) Color(0xFFFF727B) else Mint, CircleShape))
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(formatDuration(recordingSeconds * 1000) + " / 2:00",
                                color = MutedText, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    TextButton(onClick = cancelRecording, enabled = !voiceUploading,
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 5.dp)) {
                        Text("Cancel", color = Color(0xFFFF9A9F), fontSize = 11.sp)
                    }
                    Button(
                        onClick = sendRecording,
                        enabled = !voiceUploading && recordingPath != null,
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(46.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AppBg)
                    ) {
                        if (voiceUploading) CircularProgressIndicator(Modifier.size(18.dp), color = AppBg, strokeWidth = 2.dp)
                        else Text("➤", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = { attachmentPicker.launch(arrayOf("*/*")) }, enabled = !sending && !uploading && !voiceUploading,
                        modifier = Modifier.size(46.dp), shape = CircleShape, contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MutedText)) {
                        Text("＋", fontSize = 21.sp)
                    }
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        placeholder = { Text("Message", maxLines = 1, fontSize = 13.sp) },
                        shape = RoundedCornerShape(22.dp), maxLines = 3, singleLine = false,
                        enabled = !sending && !uploading && !voiceUploading,
                        textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Mint, unfocusedBorderColor = Color(0xFF34435B),
                            focusedContainerColor = ElevatedBg, unfocusedContainerColor = ElevatedBg
                        )
                    )
                    if (draft.isBlank()) {
                        OutlinedButton(
                            onClick = { microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO) },
                            enabled = !sending && !uploading && !voiceUploading,
                            modifier = Modifier.size(46.dp), shape = CircleShape, contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Mint)
                        ) { Icon(Icons.Filled.Mic, contentDescription = "Record voice message", modifier = Modifier.size(22.dp)) }
                    } else {
                        Button(onClick = {
                            val text = draft.trim()
                            if (text.isNotEmpty() && !sending) {
                                sending = true
                                Thread {
                                    runCatching { SupabaseChat.setTyping(session, conversationId, false) }
                                    val result = runCatching { SupabaseChat.send(session, conversationId, text, replyTarget?.id) }
                                    Handler(Looper.getMainLooper()).post {
                                        sending = false
                                        result.onSuccess { draft = ""; replyTarget = null; refresh() }.onFailure { error = it.message }
                                    }
                                }.start()
                            }
                        }, enabled = draft.trim().isNotEmpty() && !sending && !uploading && !voiceUploading,
                            shape = CircleShape, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(48.dp)) {
                            if (sending) CircularProgressIndicator(Modifier.size(17.dp), color = Color.White, strokeWidth = 2.dp)
                            else Text("➤", fontSize = 20.sp)
                        }
                    }
                }
            }
            if (voiceUploading || uploading) Row(
                Modifier.fillMaxWidth().padding(top = 7.dp, start = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(Modifier.size(13.dp), color = Mint, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(if (voiceUploading) "Voice message sending…" else "Attachment uploading…",
                    color = Mint, fontSize = 10.sp)
            }
        }
        
    }
    if (incomingCall != null && activeCall == null) {
        val call = incomingCall!!
        AlertDialog(
            onDismissRequest = { rejectIncoming(call) },
            title = { Text(if (call.callType == "video") "Incoming video call" else "Incoming audio call") },
            text = { Text("${member.name} আপনাকে কল করছেন।", color = Color.White) },
            confirmButton = {
                TextButton(enabled = !callBusy, onClick = { requestCallPermissions(call.callType, call) }) {
                    Text("Accept", color = Mint)
                }
            },
            dismissButton = {
                TextButton(enabled = !callBusy, onClick = { rejectIncoming(call) }) {
                    Text("Reject", color = Color(0xFFFF9999))
                }
            },
            containerColor = CardBg
        )
    }

    if (activeCall != null) {
        val call = activeCall!!
        Dialog(
            onDismissRequest = { finishCall() },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF080D18)
            ) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF1A2B4A), Color(0xFF10182A), Color(0xFF080D18)))
                    )
                ) {
                    if (call.callType == "video") {
                        AndroidView(
                            factory = { viewContext ->
                                SurfaceViewRenderer(viewContext).also { renderer ->
                                    callRenderer = renderer
                                    callEngine?.attachRemoteRenderer(renderer)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (remoteVideoTrack == null) {
                            Column(
                                Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AvatarView(session, member.avatarPath, member.name, 104.dp)
                                Text("অপর পক্ষের ভিডিওর অপেক্ষায়…", color = Color.White, fontSize = 13.sp)
                            }
                        }
                    } else {
                        Column(
                            Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(
                                Modifier.size(154.dp).background(
                                    Brush.linearGradient(listOf(Color(0xFF5265B8), Color(0xFF208A8A))),
                                    CircleShape
                                ),
                                contentAlignment = Alignment.Center
                            ) {
                                AvatarView(session, member.avatarPath, member.name, 138.dp)
                            }
                            Text(member.name, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            Text("Own Connect · ব্যক্তিগত কল", color = Color(0xFFB9C8DF), fontSize = 12.sp)
                        }
                    }

                    Column(
                        Modifier.fillMaxWidth().align(Alignment.TopCenter)
                            .background(Brush.verticalGradient(listOf(Color(0xCC080D18), Color.Transparent)))
                            .padding(start = 18.dp, end = 18.dp, top = 24.dp, bottom = 34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (call.callType == "video") "ভিডিও কল" else "অডিও কল",
                            color = Color(0xFFB9C8DF), fontSize = 11.sp, letterSpacing = 1.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(member.name, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(5.dp))
                        Text(
                            when (callStatus) {
                                "calling" -> "কল করা হচ্ছে…"
                                "calling_no_push" -> "কল করা হচ্ছে…"
                                "connecting" -> "সংযোগ স্থাপন হচ্ছে…"
                                "connected" -> formatDuration(callSeconds * 1000)
                                "disconnected" -> "সংযোগ সাময়িক বিচ্ছিন্ন"
                                "failed" -> "সংযোগ ব্যর্থ"
                                else -> "কল চলছে"
                            },
                            color = if (callStatus == "connected") Mint else Color(0xFFD1D9E8),
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                        )
                        if (callStatus == "calling_no_push") {
                            Text("নোটিফিকেশন পাঠানো যায়নি; অ্যাপ খোলা থাকলে কল আসতে পারে।",
                                color = Color(0xFFFFD18A), fontSize = 10.sp, textAlign = TextAlign.Center)
                        }
                    }

                    if (call.callType == "video") {
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(top = 112.dp, end = 16.dp)
                                .background(Color(0xAA111B2D), RoundedCornerShape(18.dp)).padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("LIVE VIDEO", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (callError != null) {
                        Text(
                            callError!!,
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 154.dp, start = 22.dp, end = 22.dp)
                                .background(Color(0xCC4A2028), RoundedCornerShape(12.dp)).padding(10.dp),
                            color = Color(0xFFFFB4B4), fontSize = 11.sp, textAlign = TextAlign.Center
                        )
                    }

                    Column(
                        Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE080D18), Color(0xFF080D18))))
                            .padding(horizontal = 22.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallControlButton(
                                icon = if (microphoneEnabled) "🎙" else "🔇",
                                label = if (microphoneEnabled) "মাইক" else "মিউট",
                                active = !microphoneEnabled
                            ) {
                                microphoneEnabled = !microphoneEnabled
                                callEngine?.setMicrophoneEnabled(microphoneEnabled)
                            }
                            CallControlButton(
                                icon = if (speakerEnabled) "🔊" else "📞",
                                label = if (speakerEnabled) "স্পিকার" else "ইয়ারপিস",
                                active = speakerEnabled
                            ) {
                                speakerEnabled = !speakerEnabled
                                audioManager.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
                                audioManager.isSpeakerphoneOn = speakerEnabled
                            }
                            if (call.callType == "video") {
                                CallControlButton(
                                    icon = if (cameraEnabled) "📹" else "🚫",
                                    label = if (cameraEnabled) "ক্যামেরা" else "বন্ধ",
                                    active = !cameraEnabled
                                ) {
                                    cameraEnabled = !cameraEnabled
                                    callEngine?.setCameraEnabled(cameraEnabled)
                                }
                                CallControlButton(icon = "🔄", label = "ক্যামেরা ঘোরান", active = false) {
                                    callEngine?.switchCamera()
                                }
                            }
                        }
                        Box(
                            Modifier.size(width = 76.dp, height = 58.dp)
                                .background(Color(0xFFE34E62), RoundedCornerShape(30.dp))
                                .clickable { finishCall() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("☎", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("কল শেষ করুন", color = Color(0xFFFFB4B4), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    if (selectedMessage != null) {
        val target = selectedMessage!!
        AlertDialog(
            onDismissRequest = { selectedMessage = null },
            title = { Text("Message actions", fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("👍", "❤️", "😂", "😮", "😢", "🔥").forEach { emoji ->
                            TextButton(onClick = {
                                selectedMessage = null
                                Thread {
                                    val result = runCatching { SupabaseChat.toggleReaction(session, conversationId, target.id, emoji) }
                                    Handler(Looper.getMainLooper()).post { result.onSuccess { refresh() }.onFailure { error = it.message } }
                                }.start()
                            }, contentPadding = PaddingValues(0.dp)) { Text(emoji, fontSize = 20.sp) }
                        }
                    }
                    TextButton(onClick = { replyTarget = target; selectedMessage = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("↩  Reply", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = Color.White)
                    }
                    if (target.messageType == "text" && target.deletedAt == null) TextButton(onClick = {
                        selectedMessage = null
                        forwardingMessage = target; forwardingError = null; forwardingBusy = true
                        Thread {
                            val result = runCatching { SupabaseChat.forwardTargets(session) }
                            Handler(Looper.getMainLooper()).post {
                                forwardingBusy = false
                                result.onSuccess { forwardTargets = it.filter { item -> item.id != conversationId } }
                                    .onFailure { forwardingError = it.message }
                            }
                        }.start()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("↗  Forward", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = Color.White)
                    }
                    TextButton(onClick = {
                        selectedMessage = null
                        Thread {
                            val result = runCatching { SupabaseChat.togglePin(session, conversationId, target.id) }
                            Handler(Looper.getMainLooper()).post { result.onSuccess { refresh() }.onFailure { error = it.message } }
                        }.start()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (target.pinned) "📌  Unpin message" else "📌  Pin message",
                            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = Color.White)
                    }
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Own Connect message", target.body))
                        selectedMessage = null
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Copy text", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = Color.White)
                    }
                    if (target.senderId == session.userId && target.deletedAt == null) {
                        TextButton(onClick = { editTarget = target; editText = target.body; selectedMessage = null },
                            modifier = Modifier.fillMaxWidth()) {
                            Text("Edit message", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = Mint)
                        }
                        TextButton(onClick = {
                            selectedMessage = null
                            Thread {
                                val result = runCatching { SupabaseChat.delete(session, target.id) }
                                Handler(Looper.getMainLooper()).post { result.onSuccess { refresh() }.onFailure { error = it.message } }
                            }.start()
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Delete message", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start, color = Color(0xFFFF9999))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedMessage = null }) { Text("Close") } }
        )
    }
    if (forwardingMessage != null) {
        AlertDialog(
            onDismissRequest = { if (!forwardingBusy) forwardingMessage = null },
            title = { Text("Forward message") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a conversation", color = MutedText, fontSize = 12.sp)
                    if (forwardingBusy) CircularProgressIndicator(Modifier.size(22.dp), color = Mint)
                    if (forwardingError != null) Text(forwardingError!!, color = Color(0xFFFF9999), fontSize = 11.sp)
                    if (!forwardingBusy && forwardTargets.isEmpty()) Text("কোনো অন্য conversation পাওয়া যায়নি।", color = MutedText, fontSize = 12.sp)
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        forwardTargets.forEach { target ->
                            TextButton(modifier = Modifier.fillMaxWidth(), enabled = !forwardingBusy, onClick = {
                                val message = forwardingMessage ?: return@TextButton
                                forwardingBusy = true
                                Thread {
                                    val result = runCatching { SupabaseChat.forwardText(session, target.id, message) }
                                    Handler(Looper.getMainLooper()).post {
                                        forwardingBusy = false
                                        result.onSuccess { forwardingMessage = null; refresh() }
                                            .onFailure { forwardingError = it.message }
                                    }
                                }.start()
                            }) {
                                Text(target.title, modifier = Modifier.fillMaxWidth(), color = Color.White)
                            }
                        }
                    }
                    Text("এই সংস্করণে Text Message Forward করা যাবে।", color = MutedText, fontSize = 10.sp)
                }
            },
            confirmButton = { TextButton(onClick = { forwardingMessage = null }, enabled = !forwardingBusy) { Text("Close") } }
        )
    }
    if (editTarget != null) {
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("Edit message") },
            text = { OutlinedTextField(editText, { editText = it }, Modifier.fillMaxWidth(), maxLines = 4) },
            confirmButton = {
                TextButton(onClick = {
                    val target = editTarget ?: return@TextButton
                    val newText = editText.trim()
                    if (newText.isNotEmpty()) Thread {
                        val result = runCatching { SupabaseChat.edit(session, target.id, newText) }
                        Handler(Looper.getMainLooper()).post {
                            result.onSuccess { editTarget = null; refresh() }.onFailure { error = it.message }
                        }
                    }.start()
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancel") } }
        )
    }
}


@Composable
private fun AvatarView(session: AuthSession, path: String?, name: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) {
        bitmap = if (path.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                val url = SupabaseChat.signedAvatarUrl(session, path)
                val bytes = URL(url).openStream().use { it.readBytes() }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sample = if (bounds.outWidth > 512 || bounds.outHeight > 512) 4 else 1
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
    }
    Box(modifier.size(size).background(Color(0xFF263B60), CircleShape), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), contentDescription = "$name profile photo",
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1).uppercase(), color = Mint, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PrivateImagePreview(session: AuthSession, path: String, onClick: () -> Unit) {
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val url = SupabaseChat.signedAttachmentUrl(session, path)
                val bytes = URL(url).openStream().use { it.readBytes() }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sample = when {
                    bounds.outWidth > 1800 || bounds.outHeight > 1800 -> 4
                    bounds.outWidth > 900 || bounds.outHeight > 900 -> 2
                    else -> 1
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
        bitmap = loaded.getOrNull()
        failed = loaded.isFailure
    }
    if (bitmap != null) {
        Image(bitmap!!.asImageBitmap(), contentDescription = "Shared image",
            modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 260.dp).clickable(onClick = onClick),
            contentScale = ContentScale.Fit)
    } else {
        Text(if (failed) "ছবি লোড হয়নি · Tap to open" else "ছবি লোড হচ্ছে…",
            color = Color(0xFFB5C0D2), fontSize = 11.sp, modifier = Modifier.clickable(onClick = onClick).padding(vertical = 8.dp))
    }
}

private fun showIncomingNotification(context: Context, item: InboxItem) {
    val prefs = context.getSharedPreferences("own_connect_settings", Context.MODE_PRIVATE)
    if (!prefs.getBoolean("notifications_enabled", true)) return
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
    val sound = prefs.getBoolean("notification_sound", true)
    val vibration = prefs.getBoolean("notification_vibration", true)
    val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val id = "own_connect_messages_s${if (sound) 1 else 0}_v${if (vibration) 1 else 0}"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(id) == null) {
            val channel = NotificationChannel(id, "Own Connect messages", NotificationManager.IMPORTANCE_DEFAULT)
            channel.setSound(if (sound) android.provider.Settings.System.DEFAULT_NOTIFICATION_URI else null, null)
            channel.enableVibration(vibration)
            if (vibration) channel.vibrationPattern = longArrayOf(0, 250, 120, 250)
            manager.createNotificationChannel(channel)
        }
        id
    } else "own_connect_messages"
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
    val pending = launch?.let { PendingIntent.getActivity(context, item.conversationId.hashCode(), it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
    val builder = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.own_connect_logo)
        .setContentTitle(item.member.name)
        .setContentText(item.preview.take(120))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(pending)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        builder.setSound(if (sound) android.provider.Settings.System.DEFAULT_NOTIFICATION_URI else null)
            .setVibrate(if (vibration) longArrayOf(0, 250, 120, 250) else longArrayOf(0, 0))
    }
    NotificationManagerCompat.from(context).notify(item.conversationId.hashCode(), builder.build())
}

private fun formatPresence(raw: String?): String {
    if (raw.isNullOrBlank()) return "Offline"
    return runCatching {
        val minutes = java.time.Duration.between(java.time.Instant.parse(raw), java.time.Instant.now()).toMinutes().coerceAtLeast(0)
        when {
            minutes < 2 -> "Online"
            minutes < 60 -> "Active $minutes min ago"
            else -> "Last seen " + SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date.from(java.time.Instant.parse(raw)))
        }
    }.getOrDefault("Offline")
}

private fun formatDuration(milliseconds: Int): String {
    val seconds = (milliseconds.coerceAtLeast(0) / 1000)
    return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)
}

private fun formatTime(raw: String): String = runCatching {
    val instant = java.time.Instant.parse(raw)
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date.from(instant))
}.getOrDefault("")
private fun formatDateTime(raw: String): String = runCatching {
    val date=Date.from(java.time.Instant.parse(raw))
    val today=SimpleDateFormat("yyyyMMdd",Locale.getDefault()).format(Date())
    val thatDay=SimpleDateFormat("yyyyMMdd",Locale.getDefault()).format(date)
    SimpleDateFormat(if(today==thatDay) "h:mm a" else "dd MMM",Locale.getDefault()).format(date)
}.getOrDefault("")
