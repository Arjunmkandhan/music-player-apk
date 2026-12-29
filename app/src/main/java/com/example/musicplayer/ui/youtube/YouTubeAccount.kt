package com.example.musicplayer.ui.youtube

// Context: Coordinates Google consent and a process-local, read-only channel session.

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.musicplayer.data.youtube.CHANNEL_SCOPE
import com.example.musicplayer.data.youtube.ChannelProfile
import com.example.musicplayer.data.youtube.ChannelRequestFailure
import com.example.musicplayer.data.youtube.YouTubeAccountRepository
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class AccountState(
    val connected: Boolean = false,
    val profile: ChannelProfile? = null,
    val busy: Boolean = false,
    val consent: PendingIntent? = null,
    val error: String? = null,
)

internal class YouTubeAccount(private val scope: CoroutineScope) {
    private val current = MutableStateFlow(AccountState())
    val state = current.asStateFlow()
    private var requestId = 0
    private var lookup: Job? = null

    fun connect(context: Context) {
        if (current.value.busy) return
        val app = context.applicationContext
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) != ConnectionResult.SUCCESS) {
            fail("Google Play services are unavailable. Open your account on YouTube below.")
            return
        }
        val id = ++requestId
        current.value = AccountState(busy = true)
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(CHANNEL_SCOPE)))
            .setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
            .build()
        Identity.getAuthorizationClient(app).authorize(request)
            .addOnSuccessListener { result ->
                if (id != requestId) return@addOnSuccessListener
                if (result.hasResolution()) {
                    val consent = result.pendingIntent ?: return@addOnSuccessListener fail()
                    current.value = AccountState(busy = true, consent = consent)
                } else {
                    load(result)
                }
            }
            .addOnFailureListener { if (id == requestId) authorizationFailed(it) }
    }

    fun consentLaunched() {
        current.value = current.value.copy(consent = null)
    }

    fun complete(context: Context, data: Intent?) {
        if (!current.value.busy) return
        if (data == null) return fail("Sign-in cancelled. You can still browse and download.")
        try {
            load(Identity.getAuthorizationClient(context.applicationContext).getAuthorizationResultFromIntent(data))
        } catch (e: ApiException) {
            authorizationFailed(e)
        }
    }

    private fun authorizationFailed(error: Exception) {
        when ((error as? ApiException)?.statusCode) {
            CommonStatusCodes.DEVELOPER_ERROR -> fail("This build needs Google OAuth registration. Use YouTube below.")
            CommonStatusCodes.CANCELED -> fail("Sign-in cancelled.")
            else -> fail()
        }
    }

    private fun load(result: AuthorizationResult) {
        val token = result.accessToken
        if (token.isNullOrBlank() || CHANNEL_SCOPE !in result.grantedScopes) {
            return fail("Allow read-only YouTube access to see your channel.")
        }
        lookup = scope.launch {
            try {
                current.value = AccountState(connected = true, profile = YouTubeAccountRepository.channel(token))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChannelRequestFailure) {
                fail(when (e.status) {
                    401 -> "Your session expired. Sign in again."
                    403 -> "YouTube denied channel access. Check consent and API setup, or use YouTube below."
                    else -> "YouTube couldn't load your channel. Try again."
                })
            } catch (_: Exception) {
                fail("Couldn't load your channel. Check your connection and try again.")
            }
        }
    }

    fun fail(message: String = "Google sign-in is unavailable. Try again or use YouTube below.") {
        current.value = AccountState(error = message)
    }

    fun signOut() {
        requestId++
        lookup?.cancel()
        current.value = AccountState()
    }
}
