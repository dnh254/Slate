package com.tiptv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiptv.app.data.CloudSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * First screen on a new device: sign in to (or create) a Slate account. Signing in brings the
 * account's sources, settings, My List and watch progress with it; the device stays signed in
 * until Sign out. Next comes adding a source, unless the account already has some.
 */
@Composable
fun AccountScreen() {
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { first.requestFocus() }
    }

    fun run(block: suspend () -> String?) {
        if (working) return
        working = true
        message = null
        scope.launch {
            try {
                block()?.let { message = it to true }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (e.message ?: "Something went wrong") to false
            } finally {
                working = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Wordmark(44.sp)
            Spacer(Modifier.height(28.dp))
            Text(
                if (creating) "Create your Slate account" else "Sign in to Slate",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "One account for your TV, phone and tablet. Your sources, settings, My List and watch progress follow you.",
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TvTextField(
                    value = email,
                    onValueChange = { email = it.trim() },
                    label = "Email",
                    keyboardType = KeyboardType.Email,
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = first,
                )
                TvTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = if (creating) "Choose a password (8+ characters)" else "Password",
                    password = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (creating) {
                    PillButton(if (working) "Creating…" else "Create account", {
                        run {
                            CloudSync.createAccount(email, password)
                            null // signed in: the app moves on by itself
                        }
                    }, icon = Icons.Rounded.PersonAdd, primary = true)
                    PillButton("I have an account", {
                        creating = false
                        message = null
                    })
                } else {
                    PillButton(if (working) "Signing in…" else "Sign in", {
                        run {
                            CloudSync.signIn(email, password)
                            null
                        }
                    }, icon = Icons.Rounded.Login, primary = true)
                    PillButton("Create account", {
                        creating = true
                        message = null
                    })
                }
            }
            if (!creating) {
                Spacer(Modifier.height(10.dp))
                PillButton("Forgot password", {
                    run {
                        CloudSync.resetPassword(email)
                        "Check your email for a link to choose a new password, then sign in with it."
                    }
                })
            }
            message?.let { (text, ok) ->
                Spacer(Modifier.height(14.dp))
                Text(
                    text,
                    color = if (ok) Palette.Muted else Palette.Danger,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(30.dp))
            PillButton("Continue without an account", { CloudSync.skipAccount() })
            Spacer(Modifier.height(6.dp))
            Text(
                "You can sign in later in Settings → Sync devices.",
                color = Palette.Faint,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
