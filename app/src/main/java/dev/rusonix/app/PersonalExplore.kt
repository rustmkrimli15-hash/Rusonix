package dev.rusonix.app

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private suspend fun readToken(activity: Activity, name: String): String = suspendCancellableCoroutine { continuation ->
    val future = AccountManager.get(activity).getAuthToken(Account(name, "com.google"),
        "oauth2:https://www.googleapis.com/auth/youtube.readonly", null, activity, { result ->
            if (continuation.isActive) {
                try {
                    continuation.resume(requireNotNull(result.result.getString(AccountManager.KEY_AUTHTOKEN)))
                } catch (failure: Exception) { continuation.resumeWithException(failure) }
            }
        }, null)
    continuation.invokeOnCancellation { future.cancel(true) }
}

@UnstableApi
@Composable
internal fun PersonalExplore(model: RusonixModel, discover: () -> Unit) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val prefs = remember { activity.getSharedPreferences("google_identity", Context.MODE_PRIVATE) }
    var account by rememberSaveable { mutableStateOf(prefs.getString("musicAccount", null)) }
    var attempt by remember { mutableIntStateOf(0) }
    var message by remember(account, attempt) { mutableStateOf("") }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        selectedGoogleAccount(result.resultCode, result.data)?.let { account = it; attempt++ }
    }
    fun choose() {
        val preselect = account ?: prefs.getString("likesAccount", null) ?: prefs.getString("deviceAccount", null)
        try { chooser.launch(AccountManager.newChooseAccountIntent(preselect?.let { Account(it, "com.google") },
            null, arrayOf("com.google"), null, null, null, null)) }
        catch (_: RuntimeException) { message = "A Google account provider is unavailable on this device." }
    }
    var token by remember(account, attempt) { mutableStateOf<String?>(null) }
    var authorizing by remember(account, attempt) { mutableStateOf(account != null) }
    LaunchedEffect(account, attempt) {
        val name = account ?: return@LaunchedEffect
        try { token = readToken(activity, name) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: android.accounts.OperationCanceledException) { message = "Sign-in cancelled." }
        catch (_: Exception) { message = "Google couldn’t authorize this build. You can still use the official YouTube Music account page below." }
        finally { authorizing = false }
    }
    val access = token
    var shelves by remember(access) { mutableStateOf<Map<String, List<YouTubeResult>>>(emptyMap()) }
    var homeStatus by remember(access) { mutableStateOf("") }
    var homeCursor by remember(access) { mutableStateOf<String?>(null) }
    var homeNext by remember(access) { mutableStateOf<String?>(null) }
    var loadingHome by remember(access) { mutableStateOf(false) }
    LaunchedEffect(access, homeCursor) {
        access ?: return@LaunchedEffect
        loadingHome = true
        homeStatus = ""
        try {
            val page = ExploreFeed.personalHome(access, homeCursor)
            val combined = shelves.toMutableMap()
            for ((title, songs) in page.shelves) combined[title] = (combined[title].orEmpty() + songs).distinctBy { it.id }
            shelves = combined
            homeNext = page.next?.takeUnless { it == homeCursor }
            homeStatus = if (shelves.isEmpty()) "YouTube Music returned no playable shelves for this account." else ""
            prefs.edit().putString("musicAccount", account).apply()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (expired: android.accounts.AuthenticatorException) {
            AccountManager.get(activity).invalidateAuthToken("com.google", access)
            homeStatus = "Google authorization expired. Tap Refresh to reconnect."
        } catch (_: Exception) { homeStatus = "Your personal Home feed is unavailable. Refresh or open YouTube Music below." }
        finally { loadingHome = false }
    }
    var collection by remember(access) { mutableStateOf<YouTubeResult?>(null) }
    fun website() {
        val url = "https://music.youtube.com/"
        try { activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: android.content.ActivityNotFoundException) { message = "Install a browser or YouTube Music to open this page." }
    }
    androidx.activity.compose.BackHandler(onBack = discover)
    LazyColumn(contentPadding = dockPadding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            PageTitle("Explore")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(false, discover, { Text("Discover") })
                FilterChip(true, {}, { Text("For you") })
            }
            SectionTitle("Your YouTube Music")
            if (account == null) {
                Text("Connect your account to see the songs and mixes YouTube Music picks for you.")
                Button(onClick = ::choose) { Text("Sign in with Google") }
            } else {
                Text(account.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton(onClick = { attempt++ }, enabled = !authorizing) { Text("Refresh") }
                    TextButton(onClick = ::choose) { Text("Switch") }
                    TextButton(onClick = {
                        prefs.edit().remove("musicAccount").remove("likesAccount").apply()
                        account = null
                    }) { Text("Disconnect") }
                }
            }
            if (authorizing || loadingHome) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) Text(message)
            if (homeStatus.isNotEmpty()) Text(homeStatus)
        }
        item { LikedSongs(model) }
        for ((title, rows) in shelves) item(key = "home:$title") {
            SectionTitle(title)
            ExploreCards(rows, model) { collection = it }
        }
        if (homeNext != null) item {
            TextButton(enabled = !loadingHome, onClick = { homeCursor = homeNext }) { Text("More recommendations") }
        }
        item {
            SectionTitle("On YouTube Music")
            Text("Use your signed-in app or browser. Share a song to Rusonix to play or save it.")
            Row {
                TextButton(onClick = { website() }) { Text("Home & mixes") }
            }
        }
    }
    collection?.let { ExploreCollection(it, model, access) { collection = null } }
}
