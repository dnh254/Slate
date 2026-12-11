package com.tiptv.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Text field for the remote:
 * - Moving the highlight over it does NOT open the keyboard; press OK (or tap it) to type.
 * - A mic button (and the remote's search/mic key while the field is highlighted) fills it by voice.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    leadingIcon: ImageVector? = null,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: (() -> Unit)? = null,
    voice: Boolean = !password,
    focusRequester: FocusRequester? = null,
) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    // Phones and tablets have no highlight to move around, so tapping a field just types.
    val touch = remember { isTouchDevice(ctx) }
    val textFocus = remember { FocusRequester() }
    val latestChange by rememberUpdatedState(onValueChange)

    LaunchedEffect(editing) {
        if (editing) {
            delay(16)
            runCatching { textFocus.requestFocus() }
        }
    }

    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { latestChange(it) }
        }
    }
    fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, label ?: placeholder ?: "Speak now")
        try {
            speech.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "Voice input isn't available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // The highlightable wrapper: OK starts typing. The text field itself can only take focus
        // while typing, so passing over it with the remote never pops the keyboard up.
        Box(
            Modifier
                .weight(1f)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (!editing && voice && (e.key == Key.Search || e.key == Key.VoiceAssist)) {
                        listen()
                        true
                    } else false
                }
        ) {
            FocusCard(
                onClick = { editing = true },
                modifier = (if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier).fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                focusScale = 1f,
                background = Color.Transparent,
                focusedBackground = Color.Transparent,
                showRing = !editing,
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = label?.let { { Text(it) } },
                    placeholder = placeholder?.let { { Text(it) } },
                    leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null) } },
                    singleLine = true,
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (password) KeyboardType.Password else keyboardType,
                        imeAction = imeAction,
                    ),
                    keyboardActions = KeyboardActions(onAny = {
                        editing = false
                        if (onImeAction != null) onImeAction() else focusManager.moveFocus(FocusDirection.Down)
                    }),
                    colors = fieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(textFocus)
                        .focusProperties { canFocus = editing || touch }
                        .onFocusChanged { if (!it.isFocused && editing) editing = false },
                )
            }
        }
        if (voice) {
            FocusCard(
                onClick = { listen() },
                modifier = Modifier.size(48.dp).padding(top = 6.dp),
                shape = CircleShape,
                focusScale = 1.08f,
                background = Palette.Card,
                focusedBackground = Palette.Text,
                showRing = false,
            ) { focused ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Mic, "Voice input", tint = if (focused) Color.Black else Palette.Text, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}
