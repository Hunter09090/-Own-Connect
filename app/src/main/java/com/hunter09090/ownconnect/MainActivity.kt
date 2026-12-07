package com.hunter09090.ownconnect

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val Blue = Color(0xFF5278FF)
private val Mint = Color(0xFF55D6BE)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Blue,
                secondary = Mint,
                background = Color(0xFF0A1020),
                surface = Color(0xFF19243A)
            )) { OwnConnectScreen(this) }
        }
    }
}

private data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val email: String
)

private data class AuthResult(
    val success: Boolean,
    val message: String,
    val email: String? = null,
    val needsVerification: Boolean = false,
    val session: AuthSession? = null
)

private object SecureSessionStore {
    private const val PREFS = "own_connect_secure_session"

    private fun preferences(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS,
            masterKey,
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
            .commit()
    }.getOrDefault(false)

    fun load(context: Context): AuthSession? = runCatching {
        val prefs = preferences(context)
        val access = prefs.getString("access_token", null) ?: return null
        val refresh = prefs.getString("refresh_token", null) ?: return null
        val email = prefs.getString("email", null) ?: return null
        AuthSession(access, refresh, prefs.getLong("expires_at", 0L), email)
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { preferences(context).edit().clear().commit() }
    }
}

private object SupabaseAuth {
    private const val URL_BASE = BuildConfig.SUPABASE_URL
    private const val API_KEY = BuildConfig.SUPABASE_PUBLISHABLE_KEY
    private const val REDIRECT_URL = "https://hunter09090.github.io/-Own-Connect/"

    fun signUp(email: String, password: String, displayName: String, inviteCode: String): AuthResult {
        val redirect = URLEncoder.encode(REDIRECT_URL, "UTF-8")
        val payload = JSONObject()
            .put("email", email)
            .put("password", password)
            .put("data", JSONObject()
                .put("display_name", displayName)
                .put("invite_code", inviteCode))
        val response = request("/auth/v1/signup?redirect_to=$redirect", payload)
        if (response.first !in 200..299) return AuthResult(false, readableError(response.second))
        val body = runCatching { JSONObject(response.second) }.getOrDefault(JSONObject())
        val user = body.optJSONObject("user") ?: body
        val returnedEmail = user.optString("email", email)
        val access = body.optString("access_token")
        val refresh = body.optString("refresh_token")
        if (access.isNotBlank() && refresh.isNotBlank()) {
            val session = AuthSession(access, refresh,
                System.currentTimeMillis() + body.optLong("expires_in", 3600L) * 1000L,
                returnedEmail)
            return AuthResult(true, "অ্যাকাউন্ট তৈরি হয়েছে। আপনি এখন প্রবেশ করেছেন।", returnedEmail,
                session = session)
        }
        return AuthResult(true,
            "রেজিস্ট্রেশন সফল! আপনার ইমেইলে verification link পাঠানো হয়েছে। ইমেইলটি যাচাই করে তারপর Login করুন।",
            returnedEmail, true)
    }

    fun signIn(context: Context, email: String, password: String): AuthResult {
        val payload = JSONObject().put("email", email).put("password", password)
        val response = request("/auth/v1/token?grant_type=password", payload)
        if (response.first !in 200..299) return AuthResult(false, readableError(response.second))
        val body = runCatching { JSONObject(response.second) }.getOrDefault(JSONObject())
        val session = sessionFrom(body, email, null)
            ?: return AuthResult(false, "Login response অসম্পূর্ণ। আবার চেষ্টা করুন।")
        if (!SecureSessionStore.save(context, session)) {
            return AuthResult(false, "Login হয়েছে, কিন্তু নিরাপদ Session সংরক্ষণ করা যায়নি। আবার চেষ্টা করুন।")
        }
        return AuthResult(true, "সফলভাবে Login হয়েছে। Session নিরাপদে সংরক্ষিত হয়েছে।",
            session.email, session = session)
    }

    fun recoverPassword(email: String): AuthResult {
        val redirect = URLEncoder.encode(REDIRECT_URL, "UTF-8")
        val response = request("/auth/v1/recover?redirect_to=$redirect",
            JSONObject().put("email", email))
        return if (response.first in 200..299) {
            AuthResult(true, "Password reset link আপনার ইমেইলে পাঠানো হয়েছে। Inbox ও Spam folder দেখুন।", email)
        } else {
            AuthResult(false, readableError(response.second))
        }
    }

    fun restoreSession(context: Context): AuthSession? {
        val saved = SecureSessionStore.load(context) ?: return null
        if (saved.expiresAt > System.currentTimeMillis() + 60_000L) return saved
        val refreshed = refreshSession(saved)
        if (refreshed == null || !SecureSessionStore.save(context, refreshed)) {
            SecureSessionStore.clear(context)
            return null
        }
        return refreshed
    }

    private fun refreshSession(old: AuthSession): AuthSession? {
        val response = request("/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", old.refreshToken))
        if (response.first !in 200..299) return null
        val body = runCatching { JSONObject(response.second) }.getOrNull() ?: return null
        return sessionFrom(body, old.email, old.refreshToken)
    }

    fun signOut(context: Context, session: AuthSession) {
        try {
            request("/auth/v1/logout", null, session.accessToken)
        } finally {
            SecureSessionStore.clear(context)
        }
    }

    private fun sessionFrom(body: JSONObject, fallbackEmail: String, oldRefresh: String?): AuthSession? {
        val access = body.optString("access_token")
        val refresh = body.optString("refresh_token").ifBlank { oldRefresh.orEmpty() }
        if (access.isBlank() || refresh.isBlank()) return null
        val email = body.optJSONObject("user")?.optString("email")?.takeIf { it.isNotBlank() } ?: fallbackEmail
        val expiresIn = body.optLong("expires_in", 3600L)
        return AuthSession(access, refresh, System.currentTimeMillis() + expiresIn * 1000L, email)
    }

    private fun request(path: String, payload: JSONObject?, bearerToken: String? = null): Pair<Int, String> {
        val connection = URL(URL_BASE.trimEnd('/') + path).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("apikey", API_KEY)
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!bearerToken.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (payload != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            status to body
        } finally {
            connection.disconnect()
        }
    }

    private fun readableError(raw: String): String {
        val json = runCatching { JSONObject(raw) }.getOrNull()
        val message = json?.optString("msg")?.takeIf { it.isNotBlank() }
            ?: json?.optString("message")?.takeIf { it.isNotBlank() }
            ?: json?.optString("error_description")?.takeIf { it.isNotBlank() }
            ?: json?.optString("error")?.takeIf { it.isNotBlank() }
        return when {
            message == null -> "সংযোগে সমস্যা হয়েছে। ইন্টারনেট সংযোগ পরীক্ষা করে আবার চেষ্টা করুন।"
            message.contains("invalid login credentials", true) -> "ইমেইল অথবা পাসওয়ার্ড সঠিক নয়।"
            message.contains("email not confirmed", true) -> "আপনার ইমেইল এখনো verify করা হয়নি। ইমেইলের verification link খুলুন।"
            message.contains("invitation code", true) -> "Invitation Code ভুল, মেয়াদোত্তীর্ণ অথবা ইতিমধ্যে ব্যবহার করা হয়েছে।"
            message.contains("member limit", true) -> "Own Connect-এর সদস্যসংখ্যা আপাতত পূর্ণ।"
            message.contains("already registered", true) -> "এই ইমেইল দিয়ে আগে থেকেই অ্যাকাউন্ট আছে। Login করুন।"
            else -> message
        }
    }
}

@Composable
private fun OwnConnectScreen(context: Context) {
    var signUp by remember { mutableStateOf(false) }
    var forgotPassword by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(true) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<AuthSession?>(null) }

    LaunchedEffect(Unit) {
        Thread {
            val restored = SupabaseAuth.restoreSession(context)
            Handler(Looper.getMainLooper()).post {
                session = restored
                if (restored != null) email = restored.email
                restoring = false
            }
        }.start()
    }

    fun submit() {
        val cleanEmail = email.trim()
        val cleanInvite = invite.trim()
        when {
            cleanEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() -> {
                message = "সঠিক Email Address লিখুন।"; messageIsError = true; return
            }
            !forgotPassword && password.length < 8 -> {
                message = "পাসওয়ার্ড কমপক্ষে ৮ অক্ষরের হতে হবে।"; messageIsError = true; return
            }
            signUp && displayName.trim().isBlank() -> {
                message = "আপনার নাম লিখুন।"; messageIsError = true; return
            }
            signUp && cleanInvite.isBlank() -> {
                message = "Invitation Code লিখুন।"; messageIsError = true; return
            }
        }
        busy = true
        message = null
        Thread {
            val result = try {
                when {
                    forgotPassword -> SupabaseAuth.recoverPassword(cleanEmail)
                    signUp -> SupabaseAuth.signUp(cleanEmail, password, displayName.trim(), cleanInvite)
                    else -> SupabaseAuth.signIn(context, cleanEmail, password)
                }
            } catch (_: Exception) {
                AuthResult(false, "সার্ভারের সঙ্গে সংযোগ করা যায়নি। ইন্টারনেট সংযোগ পরীক্ষা করে আবার চেষ্টা করুন।")
            }
            Handler(Looper.getMainLooper()).post {
                busy = false
                message = result.message
                messageIsError = !result.success
                if (result.session != null) session = result.session
                if (result.success && result.needsVerification) {
                    signUp = false
                    forgotPassword = false
                    password = ""
                    invite = ""
                } else if (result.success && forgotPassword) {
                    forgotPassword = false
                    password = ""
                }
            }
        }.start()
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF14213D), Color(0xFF080D19)))
        ).padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        when {
            restoring -> {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(color = Mint)
                    Spacer(Modifier.height(12.dp))
                    Text("নিরাপদ Session যাচাই হচ্ছে...", color = Color(0xFFADB9D1))
                }
            }
            session != null -> {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.size(76.dp).background(Brush.linearGradient(listOf(Blue, Mint)), CircleShape), contentAlignment = Alignment.Center) {
                        Text("O", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Welcome to Own Connect", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(session?.email.orEmpty(), color = Mint, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    Text("আপনি নিরাপদ Session-এ Login অবস্থায় আছেন। অ্যাপ বন্ধ করে আবার খুললেও Login বজায় থাকবে।", color = Color(0xFFADB9D1), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    OutlinedButton(
                        onClick = {
                            val current = session ?: return@OutlinedButton
                            busy = true
                            Thread {
                                runCatching { SupabaseAuth.signOut(context, current) }
                                Handler(Looper.getMainLooper()).post {
                                    session = null
                                    busy = false
                                    password = ""
                                    message = "আপনি সফলভাবে Sign out করেছেন।"
                                    messageIsError = false
                                }
                            }.start()
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = Mint, strokeWidth = 2.dp)
                        else Text("Sign out")
                    }
                    if (message != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(message.orEmpty(), color = if (messageIsError) Color(0xFFFF8B8B) else Mint, fontSize = 12.sp)
                    }
                }
            }
            else -> {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(76.dp).background(Brush.linearGradient(listOf(Blue, Mint)), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("O", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Own Connect", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Your people. Your private space.", color = Color(0xFFADB9D1), fontSize = 14.sp)
                    Spacer(Modifier.height(30.dp))

                    Card(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xF21A2740))
                    ) {
                        Column(Modifier.padding(22.dp)) {
                            Text(
                                when { signUp -> "Create your account"; forgotPassword -> "Reset your password"; else -> "Welcome back" },
                                color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                when { signUp -> "An invitation is required to join."; forgotPassword -> "We will email you a secure reset link."; else -> "Sign in to continue to your circle." },
                                color = Color(0xFFAFBCD2), fontSize = 13.sp
                            )
                            Spacer(Modifier.height(20.dp))
                            if (signUp) {
                                OutlinedTextField(
                                    value = displayName, onValueChange = { displayName = it },
                                    Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Your name") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                    shape = RoundedCornerShape(14.dp), enabled = !busy
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            OutlinedTextField(
                                value = email, onValueChange = { email = it },
                                Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text("Email address") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, capitalization = KeyboardCapitalization.None),
                                shape = RoundedCornerShape(14.dp), enabled = !busy
                            )
                            if (!forgotPassword) {
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = password, onValueChange = { password = it },
                                    Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Password (min. 8 characters)") },
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        TextButton(onClick = { showPassword = !showPassword }, enabled = !busy) {
                                            Text(if (showPassword) "HIDE" else "SHOW", color = Mint, fontSize = 10.sp)
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp), enabled = !busy
                                )
                            }
                            if (signUp) {
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = invite, onValueChange = { invite = it },
                                    Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("Invitation code") },
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                                    shape = RoundedCornerShape(14.dp), enabled = !busy
                                )
                            }
                            if (message != null) {
                                Spacer(Modifier.height(14.dp))
                                Text(message.orEmpty(),
                                    color = if (messageIsError) Color(0xFFFF8B8B) else Mint,
                                    fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { submit() },
                                Modifier.fillMaxWidth().height(52.dp),
                                enabled = !busy,
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Blue)
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                                else Text(when { signUp -> "Create account"; forgotPassword -> "Send reset link"; else -> "Sign in" },
                                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (!signUp && !forgotPassword) {
                                TextButton(onClick = { forgotPassword = true; message = null }, enabled = !busy,
                                    modifier = Modifier.align(Alignment.End)) {
                                    Text("Forgot password?", color = Mint, fontSize = 12.sp)
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    when { signUp -> "Already have an account?"; forgotPassword -> "Remembered your password?"; else -> "New to Own Connect?" },
                                    color = Color(0xFFAFBCD2), fontSize = 12.sp
                                )
                                TextButton(onClick = {
                                    when {
                                        forgotPassword -> forgotPassword = false
                                        else -> signUp = !signUp
                                    }
                                    message = null
                                }, enabled = !busy) {
                                    Text(when { signUp -> "Sign in"; forgotPassword -> "Back to login"; else -> "Join with invite" }, color = Mint)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("●  Private by invitation", color = Mint, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("A private messenger, built for your circle.",
                        color = Color(0xFF74839E), fontSize = 11.sp, textAlign = TextAlign.Center)
                }
            }
        }
        Text(
            "EARLY ACCESS  •  VERSION 0.3.0",
            Modifier.align(Alignment.BottomCenter),
            color = Color(0xFF63728D), fontSize = 9.sp, letterSpacing = 1.5.sp
        )
    }
}
