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
import androidx.compose.material.icons.rounded.OpenInNew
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YouTubeAccountMenu(account: YouTubeAccount) {
    val context = LocalContext.current
    val state by account.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        account.complete(context, it.data.takeIf { _ -> it.resultCode == Activity.RESULT_OK })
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
    if (state.connected) {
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
    ModalBottomSheet(onDismissRequest = { open = false }) {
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
                OutlinedButton(onClick = account::signOut) { Text("Sign out of Drop") }
                TextButton(onClick = { visit("https://myaccount.google.com/connections") }) {
                    Text("Manage Google access")
                }
            } else {
                Text(
                    "Connect to see your channel here. Drop requests read-only access. Search, playback and downloads stay public.",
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
                Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp))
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
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize())
    }
}
