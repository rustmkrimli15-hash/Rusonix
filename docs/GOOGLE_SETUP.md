# Choosing a Google account in Rusonix

On first launch, tap **Choose a Google account**. Android opens its own Google account screen. Select an account to continue to Explore, or return to Rusonix and tap **Continue as guest**. Rusonix remembers the choice. In Profile you can choose, change or forget the selected account. These actions need only the player APK. Android handles adding a new Google account on devices with a Google account provider.

The selected address identifies the account on this device. Rusonix stores it in private preferences. Your local library and listener profiles remain on the device. The selection grants no access to Gmail or private YouTube playlists.

## Optional verified identity for distributors

The player package is `dev.rusonix.app`. Credential Manager runs in the separate `dev.rusonix.google` package. Register **the add-on package** for Google sign-in. Both APKs must have the same signer. Music playback and Commons discovery work without either an account or this add-on.

1. Create or choose a project in [Google Cloud Console](https://console.cloud.google.com/). Open Google Auth Platform. Configure Branding (app name, contact and support email) and Audience. For an external app in testing, add the Google accounts that will exercise the flow. Organizational accounts can be subject to administrator restrictions.
2. In Clients, create an **Android** OAuth client. Set the package to `dev.rusonix.google` and register the certificate's SHA-1. Create separate Android clients for your debug and distribution certificates. Play App Signing users should register the actual app signing certificate. Use the certificate from the installed APK.
3. In the same project create a **Web application** OAuth client. Copy its public client ID ending in `.apps.googleusercontent.com`. The Web client ID sets the ID-token audience. No web service, paid hosting, redirect endpoint or client secret is needed for this local identity feature.
4. Build the player with `-Prusonix.googleClientId=YOUR_PUBLIC_WEB_CLIENT_ID`. Install the player and matching add-on. Open Profile → Verify identity with Google. Never put a client secret in an APK, Gradle file, or repository.
5. Select an account using Google's interface. The add-on verifies the signed ID token against Google's published keys, issuer, audience, expiry and a fresh nonce. Only the display label and expiry return to the signed player. Tokens, cookies and passwords are not stored. This check is for local display. A future server would need its own token verification.
6. Profile shows the last verified identity and expiry. Tap **Verify again** to refresh. **Disconnect** removes the local identity and clears Credential Manager state. To revoke Google-side consent, also remove the app in [Google Account connections](https://myaccount.google.com/connections). Local playlists and history belong to the local listener profile.

## Certificate identifiers

For these debug previews, SHA-1 is `73:A5:99:BC:AB:48:EC:A1:52:AE:32:D8:1E:90:87:8A:93:F9:C2:9C`. SHA-256 is `05:75:71:D1:14:E8:DC:A2:87:EE:F1:A7:55:69:9A:64:9F:88:C9:20:C0:87:7A:D2:F1:25:89:D4:85:C7:9E:33`. Other builds must use their own fingerprints. The release certificate belongs to the distributor. Print the fingerprints without accessing any private key:

```bash
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --print-certs google-login/build/outputs/apk/debug/google-login-debug.apk
```

## YouTube configuration and scopes

Explore’s **For you** view uses the main player package and the device Google authenticator. Enable YouTube Data API v3 for your Cloud project, register the **dev.rusonix.app** Android OAuth client with the installed APK’s SHA-1, configure the read-only YouTube scope and add test users while the project is in testing. In Explore → For you, tap **Sign in with Google**, select an account, and grant the requested consent. A device with a Google authenticator and a configured project is needed for a live account test. No web client ID is entered in the player for this feature. Disconnect removes the local account association. Google-side access can be revoked in Google Account connections.

The main player requests `https://www.googleapis.com/auth/youtube.readonly` for personalized Home shelves and mixes. Select **Explore → For you → Sign in with Google**. Switch, Refresh and Disconnect are available in the same view. The service must acknowledge the authenticated session before Rusonix shows its results. Availability depends on the Google authenticator and YouTube Music. The main APK handles this flow. Liked Songs belongs to the active local Rusonix profile.

To verify private data on an eligible account, compare a named Home mix against the same account in YouTube Music, play a track, then switch accounts and verify that the previous shelves disappear. Registration of the player package and preview certificate was confirmed by the project owner. See the acceptance report for coverage.

## Owner acceptance test

On a Play-services device with an eligible Google account and a configured build, open Profile → Verify identity with Google, cancel once, then select an authorized test account. Verify display name, relaunch, try Verify again offline and online, disconnect, reconnect, revoke consent at Google and verify again. Also test a mismatched client ID and certificate. An expired display record grants no access. The preview ships with no registered default client. A successful Google account connection requires testing with the owner's real project and consent.

[Credential Manager implementation](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation) · [Token verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) · [Separate authorization](https://developer.android.com/identity/authorization)

[Android system account chooser](https://developer.android.com/reference/android/accounts/AccountManager)
