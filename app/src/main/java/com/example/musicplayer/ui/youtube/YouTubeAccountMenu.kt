package com.example.musicplayer.ui.youtube

// Context: Account entry, Google consent launcher and channel details for the YouTube header.

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YouTubeAccountMenu(account: YouTubeAccount, videoId: String? = null) {
    val context = LocalContext.current
    val state by account.state.collectAsStateWithLifecycle()
    val library by account.library.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        account.complete(context, if (result.resultCode == Activity.RESULT_OK) result.data else null)
    }
    LaunchedEffect(state.consent) {
        val pending = state.consent ?: return@LaunchedEffect
        account.consentLaunched()
        try {
            launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } catch (_: ActivityNotFoundException) {
            account.fail()
        }
    }
    if (state.connected && videoId != null) {
        TextButton(onClick = { open = true }) { Text("YouTube account actions") }
    } else if (state.connected) {
        IconButton(onClick = { open = true }) {
            ChannelAvatar(state.profile?.picture, 34)
        }
    } else {
        TextButton(onClick = { open = true }) {
            Icon(Icons.Rounded.AccountCircle, null)
            Spacer(Modifier.width(6.dp))
            Text("Sign in")
        }
    }
    if (!open) return
    fun visit(url: String) {
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Install a browser or YouTube to open this link.", Toast.LENGTH_LONG).show()
        }
    }
    ModalBottomSheet(onDismissRequest = {
        if (!state.busy && !library.busy) open = false
    }) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val profile = state.profile
            ChannelAvatar(profile?.picture, 68)
            Text(
                profile?.title ?: if (state.connected) "Google account connected" else "Your YouTube account",
                style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            )
            if (state.connected) {
                if (profile == null) {
                    Text("No channel was found for this account.")
                } else {
                    profile.handle?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    val counts = listOfNotNull(
                        profile.subscribers?.let { "${formatCompactCount(it)} subscribers" },
                        profile.videos?.let { "$it videos" },
                    )
                    if (counts.isNotEmpty()) Text(counts.joinToString("  •  "))
                }
                Text("Drop remembers this channel on this device and tries to restore access. Sign out clears the saved channel.",
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                if (profile?.channelId != null) {
                    key(profile.channelId) { YouTubeLibraryPanel(account, state, videoId, ::visit) }
                }
                OutlinedButton(onClick = account::signOut, enabled = !state.busy && !library.busy) { Text("Sign out of Drop") }
                TextButton(onClick = { visit("https://myaccount.google.com/connections") }) {
                    Text("Manage Google access")
                }
            } else {
                Text(
                    "Connect to see your YouTube channel and library. Drop requests read-only access first. Account edits need separate consent.",
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                )
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
                Button(onClick = { account.connect(context) }, enabled = !state.busy) {
                    if (state.busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(if (state.busy) "Connecting…" else "Sign in with Google")
                }
            }
            HorizontalDivider()
            TextButton(onClick = { visit("https://www.youtube.com/account") }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open account on YouTube")
            }
            Text(
                "YouTube uses its own sign-in session. Signing out of Drop clears this profile only.",
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChannelAvatar(url: String?, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape)) {
        Icon(Icons.Rounded.AccountCircle, "YouTube account", Modifier.fillMaxSize())
        if (url != null) {
            val context = LocalContext.current
            val request = remember(context, url) {
                ImageRequest.Builder(context).data(url)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
            AsyncImage(request, null, Modifier.fillMaxSize())
        }
    }
}
