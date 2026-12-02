package dev.rusonix.app

import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun selectedGoogleAccount(code: Int, data: Intent?): String? {
    if (code != Activity.RESULT_OK || data?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE) != "com.google") return null
    return data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 320 }
}

@Composable
internal fun WelcomeScreen(appearance: Appearance, done: () -> Unit) {
    RusonixTheme(appearance) {
        Backdrop(appearance, Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),
                verticalArrangement = Arrangement.Center) {
                RusonixMark(Modifier.size(64.dp))
                Spacer(Modifier.height(20.dp))
                Text("Welcome to Rusonix", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                Text("Choose how to start. You can change your account in Profile.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(24.dp))
                DeviceAccountActions(firstLaunch = true, done = done)
            }
        }
    }
}

@Composable
internal fun DeviceAccountActions(firstLaunch: Boolean, done: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("google_identity", Context.MODE_PRIVATE) }
    var account by remember { mutableStateOf(prefs.getString("deviceAccount", null)) }
    var message by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val selected = selectedGoogleAccount(result.resultCode, result.data)
        if (selected != null) {
            prefs.edit().remove("likesAccount").remove("musicAccount").putString("deviceAccount", selected).putBoolean("welcomeSeen", true).apply()
            account = selected
            message = ""
            done()
        } else {
            message = if (result.resultCode == Activity.RESULT_CANCELED) "No account selected."
                else "Android could not return a Google account. Try again or continue as a guest."
        }
    }
    if (!firstLaunch) {
        Text(account ?: "Guest", style = MaterialTheme.typography.titleMedium)
        Text(if (account == null) "Choose an account from this device." else "Local profile email.",
            style = MaterialTheme.typography.bodySmall)
    }
    Button(modifier = if (firstLaunch) Modifier.fillMaxWidth() else Modifier, onClick = {
        message = ""
        try {
            launcher.launch(AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"),
                null, null, null, null))
        } catch (_: RuntimeException) {
            message = "The Google account chooser is unavailable on this device. You can listen as a guest."
        }
    }) { Text(if (account == null) "Choose a Google account" else "Change Google account") }
    var editingEmail by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    if (editingEmail) {
        OutlinedTextField(email, { email = it.take(320) }, singleLine = true,
            label = { Text("Email for this device") },
            supportingText = { Text("Saved locally for your profile. No sign-in or password required.") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Email))
        TextButton(enabled = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches(), onClick = {
            val label = email.trim()
            prefs.edit().remove("likesAccount").remove("musicAccount").putString("deviceAccount", label).putBoolean("welcomeSeen", true).apply()
            account = label
            editingEmail = false
            message = ""
            done()
        }) { Text("Use this email") }
    } else TextButton(onClick = { email = account.orEmpty(); editingEmail = true }) { Text("Use an email for my local profile") }
    if (firstLaunch) TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
        prefs.edit().putBoolean("welcomeSeen", true).apply(); done()
    }) { Text("Continue as guest") }
    else if (account != null) TextButton(onClick = {
        prefs.edit().remove("deviceAccount").remove("likesAccount").remove("musicAccount").apply(); account = null; message = ""
    }) { Text("Forget selected account") }
    if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun RusonixMark(modifier: Modifier) = androidx.compose.foundation.Image(
    androidx.compose.ui.res.painterResource(R.drawable.rusonix_icon), null, modifier,
)
