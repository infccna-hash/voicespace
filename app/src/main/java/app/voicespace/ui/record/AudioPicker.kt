package app.voicespace.ui.record

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Returns a function that picks an audio file from the phone. The first time per screen it asks
 * the person to confirm they have the right to use the sound (their own recording, or one they
 * may share), because whatever they post is published to everyone.
 */
@Composable
fun rememberAudioPicker(onPicked: (Uri, String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    var confirmed by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPicked(uri, displayName(context, uri))
    }
    val open = { launcher.launch(arrayOf("audio/*")) }

    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Only sounds you may share") },
        text = {
            Text(
                "Pick a sound you made yourself, or one you have permission to use (for example free-to-use, " +
                    "CC0 audio). Songs and other people's recordings usually aren't allowed and will be removed if reported.",
            )
        },
        confirmButton = { TextButton(onClick = { asking = false; confirmed = true; open() }) { Text("I have the right") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
    return { if (confirmed) open() else asking = true }
}

private fun displayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
