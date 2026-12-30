# YouTube in Drop

Under **More → YouTube**, use the search field or select a topic. Select a thumbnail to watch. The player has a full-screen control, 10-second seek buttons and playback speed settings. Pick quality below the player. Up next uses the current search or topic results. Back exits full screen first, then returns to your results.

Use the download icon on any card or **Download** below the player to choose from the original audio and video formats. These actions require no account. Use only media you have permission to save.

## Optional account

Select **Sign in → Sign in with Google** to choose an account and grant read-only YouTube access. The account panel shows the channel image, name, handle and available counts. A Google account without a channel gets a separate message. To switch accounts, sign out of Drop and sign in again.

Drop uses Google Play services for consent and sends the short-lived access token only to the YouTube Data API for a single channel lookup. The profile is held for the current app session. There is no password form, saved refresh token, authenticated playback or account-based recommendations. **Sign out of Drop** clears the local profile. To revoke the grant, use **Manage Google access** or [Google account connections](https://myaccount.google.com/connections).

**Open account on YouTube** uses a browser Custom Tab or an installed handler. It works independently of native OAuth setup. Its signed-in account may differ from the one selected in Drop.

## Native sign-in setup for maintainers

1. In [Google Cloud](https://console.cloud.google.com/), enable YouTube Data API v3. Configure Google Auth Platform branding, audience and the scope `https://www.googleapis.com/auth/youtube.readonly`. Add the testers while the project is in testing.
2. Create an Android OAuth client with the package `com.example.musicplayer` and the SHA-1 fingerprint of the actual APK signing certificate. Register separate clients for debug and release certificates in the same project. Use `gradle :app:signingReport` for local debug or `apksigner verify --print-certs path/to/signed.apk` for a signed APK. An unsigned CI artifact cannot supply the release certificate.
3. Install the corresponding signed build on a device with Google Play services. No client secret, API key or Google services JSON belongs in this repo. See [Android authorization](https://developer.android.com/identity/authorization) and [channels.list](https://developers.google.com/youtube/v3/docs/channels/list).
4. Before distribution, review consent verification and the [YouTube API developer policies](https://developers.google.com/youtube/terms/developer-policies), including restrictions on downloads and offline playback. Keeping credentials separate does not grant approval for these features.

## Device checks

- Try consent, denial, no channel, hidden subscriber counts, offline lookup, switching accounts and sign-out. Verify browsing still works without Play services.
- Check narrow portrait and wide landscape layouts, large text and TalkBack. Search, change topics during loading, clear and pull to refresh.
- Play two videos with matching qualities. Check the second starts at zero. Pause, change quality, rotate, switch full screen, seek and background the app. Confirm no overlapping audio or unexpected resume.
- Test a failed stream, reload and try a different quality. Open both download entry points and check audio, muxed video, paired video, cancellation and retry in Downloads.
- Run `gradle :app:connectedDebugAndroidTest` with a device attached. Hosted Android CI only compiles this suite.
