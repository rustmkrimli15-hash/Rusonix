// SPDX-License-Identifier: Apache-2.0
package dev.rusonix.google

import android.content.Intent
import android.os.Bundle
import android.util.Base64
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.credentials.*
import androidx.credentials.exceptions.*
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import javax.net.ssl.HttpsURLConnection

class ConnectActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (callingPackage != "dev.rusonix.app") { finish(); return }
        setContentView(ProgressBar(this))
        val manager = CredentialManager.create(this)
        lifecycleScope.launch {
            try {
                if (intent.action == "dev.rusonix.google.CLEAR") {
                    manager.clearCredentialState(ClearCredentialStateRequest())
                    done("cleared")
                } else {
                    val audience = intent.getStringExtra("clientId").orEmpty()
                    require(audience.matches(Regex("[0-9A-Za-z_-]{8,180}[.]apps[.]googleusercontent[.]com")))
                    val nonce = Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes),
                        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                    val option = GetSignInWithGoogleOption.Builder(audience).setNonce(nonce).build()
                    val credential = manager.getCredential(this@ConnectActivity,
                        GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
                    require(credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
                    val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    val claims = withContext(Dispatchers.IO) { verify(token, audience, nonce) }
                    val label = claims.optString("name").ifBlank { claims.optString("email") }
                    require(label.isNotBlank())
                    setResult(RESULT_OK, Intent().putExtra("status","verified")
                        .putExtra("display", label.take(200)).putExtra("expires", claims.getLong("exp")))
                    finish()
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: GetCredentialCancellationException) { done("cancelled") }
            catch (_: NoCredentialException) { done("no_account") }
            catch (_: GetCredentialProviderConfigurationException) { done("unavailable") }
            catch (_: java.io.IOException) { done("offline") }
            catch (failure: Exception) {
                android.util.Log.w("RusonixIdentity", "Account request failed: ${failure.javaClass.simpleName}")
                done("failed")
            }
        }
    }

    private fun done(status: String) {
        setResult(RESULT_OK, Intent().putExtra("status", status))
        finish()
    }

    private fun verify(token: String, audience: String, nonce: String): JSONObject {
        val parts = token.split('.')
        require(parts.size == 3)
        fun decode(part: String) = Base64.decode(part, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val header = JSONObject(String(decode(parts[0]), Charsets.UTF_8))
        require(header.getString("alg") == "RS256")
        val connection = URL("https://www.googleapis.com/oauth2/v1/certs").openConnection() as HttpsURLConnection
        val certificates = try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            check(connection.responseCode == 200)
            connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally { connection.disconnect() }
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(certificates.getString(header.getString("kid")).byteInputStream())
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(cert)
        verifier.update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        require(verifier.verify(decode(parts[2])))
        val claims = JSONObject(String(decode(parts[1]), Charsets.UTF_8))
        require(claims.getString("iss") in setOf("accounts.google.com", "https://accounts.google.com"))
        require(claims.getString("aud") == audience && claims.getString("nonce") == nonce)
        require(claims.getLong("exp") > System.currentTimeMillis() / 1000 && claims.getString("sub").isNotBlank())
        return claims
    }
}
