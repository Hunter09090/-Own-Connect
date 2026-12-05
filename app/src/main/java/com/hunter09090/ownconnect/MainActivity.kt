package com.hunter09090.ownconnect

import android.os.Bundle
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
            )) { OwnConnectScreen() }
        }
    }
}

@Composable
private fun OwnConnectScreen() {
    var signUp by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF14213D), Color(0xFF080D19)))
        ).padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier.size(76.dp).background(
                    Brush.linearGradient(listOf(Blue, Mint)), CircleShape
                ),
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
                        if (signUp) "Create your account" else "Welcome back",
                        color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (signUp) "An invitation is required to join." else "Sign in to continue to your circle.",
                        color = Color(0xFFAFBCD2), fontSize = 13.sp
                    )
                    Spacer(Modifier.height(20.dp))
                    OutlinedTextField(
                        value = email, onValueChange = { email = it },
                        Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Email address") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Password") },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            TextButton(onClick = { showPassword = !showPassword }) {
                                Text(if (showPassword) "HIDE" else "SHOW", color = Mint, fontSize = 10.sp)
                            }
                        },
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (signUp) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = invite, onValueChange = { invite = it },
                            Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Invitation code") },
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { },
                        Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue)
                    ) {
                        Text(if (signUp) "Create account" else "Sign in", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (signUp) "Already have an account?" else "New to Own Connect?",
                            color = Color(0xFFAFBCD2), fontSize = 12.sp
                        )
                        TextButton(onClick = { signUp = !signUp }) {
                            Text(if (signUp) "Sign in" else "Join with invite", color = Mint)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("●  Private by invitation", color = Mint, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "A private messenger, built for your circle.",
                color = Color(0xFF74839E), fontSize = 11.sp, textAlign = TextAlign.Center
            )
        }
        Text(
            "EARLY ACCESS  •  VERSION 0.1.0",
            Modifier.align(Alignment.BottomCenter),
            color = Color(0xFF63728D), fontSize = 9.sp, letterSpacing = 1.5.sp
        )
    }
}
