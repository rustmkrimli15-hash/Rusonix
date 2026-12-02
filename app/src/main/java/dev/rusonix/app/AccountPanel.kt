package dev.rusonix.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val ADDON = "dev.rusonix.google"
internal fun validClientId(value: String) = value.matches(Regex("[0-9A-Za-z_-]{8,180}[.]apps[.]googleusercontent[.]com"))
internal fun identityMessage(code: String) = when (code) {
    "cancelled" -> "Sign-in cancelled. Your local library is available."
    "no_account" -> "Add a Google account in Android Settings, then retry."
    "unavailable" -> "Update Google Play services on this device and retry."
    "offline" -> "Connect to the internet to verify your Google identity."
    "missing" -> "Install the matching Rusonix Google sign-in add-on from the matching download, then retry."
    "cleared" -> "Signed out on this device."
    else -> "Could not verify your account. Check the OAuth client, signing certificate and test-user settings."
}

@Composable
internal fun AccountPanel() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("google_identity", Context.MODE_PRIVATE) }
    var display by remember { mutableStateOf(prefs.getString("display", null)) }
    var expiry by remember { mutableLongStateOf(prefs.getLong("expires", 0)) }
    var expiresSoon by remember(expiry) { mutableStateOf(expiry <= System.currentTimeMillis() / 1000) }
    LaunchedEffect(expiry) {
        val remaining = expiry * 1000 - System.currentTimeMillis()
        if (remaining > 0) { delay(remaining); expiresSoon = true }
    }
    val client = context.getString(R.string.google_web_client_id)
    var message by rememberSaveable { mutableStateOf("") }
    var busy by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        busy = false
        val data = result.data
        val status = if (result.resultCode == Activity.RESULT_OK) data?.getStringExtra("status").orEmpty() else "cancelled"
        val name = data?.getStringExtra("display")
        val until = data?.getLongExtra("expires", 0L) ?: 0L
        if (status == "verified" && !name.isNullOrBlank() && until > System.currentTimeMillis() / 1000) {
            display = name
            expiry = until
            prefs.edit().putString("display", name).putLong("expires", until).apply()
            message = "Google verified this identity."
        } else {
            message = identityMessage(status)
            android.util.Log.i("RusonixIdentity", "Account flow: ${status.takeIf { it in setOf("failed","cancelled","offline","no_account","unavailable","cleared") } ?: "invalid"}")
        }
    }
    fun launch(clear: Boolean) {
        val manager = context.packageManager
        if (manager.checkSignatures(context.packageName, ADDON) != PackageManager.SIGNATURE_MATCH) {
            message = if (clear) "Local identity cleared. Install the matching add-on to reset its credential state." else identityMessage("missing")
            android.util.Log.i("RusonixIdentity", "Matching sign-in add-on unavailable")
            return
        }
        try {
            busy = true
            launcher.launch(Intent(if (clear) "dev.rusonix.google.CLEAR" else "dev.rusonix.google.CONNECT")
                .setClassName(ADDON, "$ADDON.ConnectActivity").putExtra("clientId", client))
        } catch (_: RuntimeException) { busy = false; message = identityMessage("missing") }
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Google account", style = MaterialTheme.typography.titleMedium)
            DeviceAccountActions(firstLaunch = false)
            Text("Connect YouTube Music in Explore → For you to see your account shelves.", style = MaterialTheme.typography.bodySmall)
            if (display != null) Text(if (expiresSoon) "Verified identity expired · $display" else "Last verified identity · $display",
                style = MaterialTheme.typography.bodyMedium)
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium)
            if (validClientId(client)) Button(enabled = !busy, onClick = { launch(false) }) {
                Text(if (busy) "Waiting for Google…" else if (display == null) "Verify identity with Google" else "Verify again")
            }
            if (display != null) TextButton(enabled = !busy, onClick = {
                prefs.edit().remove("display").remove("expires").apply()
                display = null; expiry = 0; launch(true)
            }) { Text("Disconnect") }
        }
    }
}
