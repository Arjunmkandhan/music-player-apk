package com.example.musicplayer.ui.youtube

// Context: Google consent, remembered channel verification and account-scoped in-memory library.

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.musicplayer.data.youtube.CHANNEL_SCOPE
import com.example.musicplayer.data.youtube.YOUTUBE_WRITE_SCOPE
import com.example.musicplayer.data.youtube.ChannelProfile
import com.example.musicplayer.data.youtube.ChannelRequestFailure
import com.example.musicplayer.data.youtube.LibraryEntry
import com.example.musicplayer.data.youtube.LibraryPage
import com.example.musicplayer.data.youtube.LibrarySection
import com.example.musicplayer.data.youtube.YouTubeAccountRepository
import com.example.musicplayer.data.youtube.YouTubeLibraryRepository
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class AccountState(
    val connected: Boolean = false,
    val profile: ChannelProfile? = null,
    val busy: Boolean = false,
    val consent: PendingIntent? = null,
    val error: String? = null,
    val canEdit: Boolean = false,
)

internal data class AccountLibraryState(
    val section: LibrarySection? = null,
    val playlist: LibraryEntry? = null,
    val page: LibraryPage = LibraryPage(),
    val pageToken: String? = null,
    val busy: Boolean = false,
    val stale: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val ratingVideoId: String? = null,
    val rating: String? = null,
)

internal class YouTubeAccount(private val scope: CoroutineScope) {
    private enum class Mode { CONNECT, RESTORE, EDIT }
    private val current = MutableStateFlow(AccountState())
    val state = current.asStateFlow()
    private val libraryCurrent = MutableStateFlow(AccountLibraryState())
    val library = libraryCurrent.asStateFlow()
    private var requestId = 0
    private var lookup: Job? = null
    private var libraryJob: Job? = null
    private var mode = Mode.CONNECT
    private var expectedChannel: String? = null
    private var awaitingConsent = false
    private var restoreAttempted = false
    private var accessToken: String? = null
    private var appContext: Context? = null

    private fun preferences() = appContext?.getSharedPreferences("drop_youtube_account", Context.MODE_PRIVATE)

    /** Remember only the selected channel ID. Restore never launches an unexpected consent screen. */
    fun restore(context: Context) {
        if (restoreAttempted || current.value.connected || current.value.busy) return
        restoreAttempted = true
        appContext = context.applicationContext
        val channel = preferences()?.getString("channel", null) ?: return
        authorize(context, Mode.RESTORE, channel)
    }

    fun connect(context: Context) = authorize(context, Mode.CONNECT, null)

    fun requestWrite(context: Context) {
        val channel = current.value.profile?.channelId
        if (!current.value.connected || channel.isNullOrBlank() || current.value.canEdit) return
        authorize(context, Mode.EDIT, channel)
    }

    private fun authorize(context: Context, requestedMode: Mode, channel: String?) {
        if (current.value.busy || libraryCurrent.value.busy) return
        val app = context.applicationContext
        appContext = app
        mode = requestedMode
        expectedChannel = channel
        awaitingConsent = false
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app) != ConnectionResult.SUCCESS) {
            fail("Google Play services are unavailable. Open your account on YouTube below.")
            return
        }
        val id = ++requestId
        if (requestedMode != Mode.EDIT) {
            accessToken = null
            libraryCurrent.value = AccountLibraryState()
            current.value = AccountState(busy = true)
        } else {
            current.value = current.value.copy(busy = true, error = null)
        }
        val scopes = if (requestedMode == Mode.EDIT) listOf(CHANNEL_SCOPE, YOUTUBE_WRITE_SCOPE) else listOf(CHANNEL_SCOPE)
        val builder = AuthorizationRequest.builder().setRequestedScopes(scopes.map { Scope(it) })
        if (requestedMode != Mode.RESTORE) builder.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        Identity.getAuthorizationClient(app).authorize(builder.build())
            .addOnSuccessListener { result ->
                if (id != requestId) return@addOnSuccessListener
                if (result.hasResolution()) {
                    if (requestedMode == Mode.RESTORE) {
                        fail("Reconnect your Google account to continue.")
                        return@addOnSuccessListener
                    }
                    val consent = result.pendingIntent ?: return@addOnSuccessListener fail()
                    current.value = current.value.copy(busy = true, consent = consent)
                } else {
                    load(result, id, requestedMode, channel)
                }
            }
            .addOnFailureListener { if (id == requestId) authorizationFailed(it) }
    }

    fun consentLaunched() {
        awaitingConsent = true
        current.value = current.value.copy(consent = null)
    }

    fun complete(context: Context, data: Intent?) {
        if (!current.value.busy || !awaitingConsent) return
        awaitingConsent = false
        if (data == null) return fail("Sign-in or additional consent cancelled.")
        try {
            val result = Identity.getAuthorizationClient(context.applicationContext).getAuthorizationResultFromIntent(data)
            load(result, requestId, mode, expectedChannel)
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

    private fun load(result: AuthorizationResult, id: Int, requestedMode: Mode, channel: String?) {
        val token = result.accessToken
        val grants = result.grantedScopes.orEmpty()
        val canEdit = YOUTUBE_WRITE_SCOPE in grants
        if (token.isNullOrBlank() || (CHANNEL_SCOPE !in grants && !canEdit)) {
            return fail("Allow read-only YouTube access to see your channel.")
        }
        if (requestedMode == Mode.EDIT && !canEdit) return fail("Write access was not granted. Read-only access remains.")
        lookup = scope.launch {
            try {
                val profile = YouTubeAccountRepository.channel(token)
                ensureActive()
                if (id != requestId) return@launch
                if (requestedMode != Mode.CONNECT && (channel.isNullOrBlank() || profile?.channelId != channel)) {
                    fail("The authorized channel is different. Sign in to the intended channel explicitly.")
                    return@launch
                }
                accessToken = token
                current.value = AccountState(connected = true, profile = profile, canEdit = canEdit)
                val remembered = profile?.channelId
                if (!remembered.isNullOrBlank()) preferences()?.edit()?.putString("channel", remembered)?.apply()
                else preferences()?.edit()?.remove("channel")?.apply()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChannelRequestFailure) {
                if (id == requestId) fail(accountError(e))
            } catch (_: Exception) {
                if (id == requestId) fail("Couldn't load your channel. Check your connection and try again.")
            }
        }
    }

    fun fail(message: String = "Google sign-in is unavailable. Try again or use YouTube below.") {
        awaitingConsent = false
        if (mode == Mode.EDIT && accessToken != null && current.value.connected) {
            current.value = current.value.copy(busy = false, consent = null, error = message)
        } else {
            accessToken = null
            libraryCurrent.value = AccountLibraryState()
            current.value = AccountState(error = message)
        }
    }

    fun signOut() {
        requestId++
        lookup?.cancel()
        libraryJob?.cancel()
        awaitingConsent = false
        accessToken = null
        preferences()?.edit()?.remove("channel")?.apply()
        libraryCurrent.value = AccountLibraryState()
        current.value = AccountState()
    }

    fun openLibrary(section: LibrarySection, playlist: LibraryEntry? = null, pageToken: String? = null) {
        if (section == LibrarySection.PLAYLIST_ITEMS && playlist == null) return
        runLibrary { token, previous ->
            val page = YouTubeLibraryRepository.page(token, section, pageToken, playlist?.id)
            previous.copy(section = section, playlist = playlist, page = page, pageToken = pageToken,
                stale = false, message = null)
        }
    }

    fun refreshLibrary() {
        val value = libraryCurrent.value
        value.section?.let { openLibrary(it, value.playlist, value.pageToken) }
    }

    fun createPlaylist(title: String, description: String, privacy: String) =
        mutate("Playlist created.") { YouTubeLibraryRepository.createPlaylist(it, title, description, privacy) }

    fun editPlaylist(entry: LibraryEntry, title: String, description: String, privacy: String) =
        mutate("Playlist updated.") { YouTubeLibraryRepository.editPlaylist(it, entry, title, description, privacy) }

    fun addVideo(playlist: LibraryEntry, videoId: String) =
        mutate("Video added.") { YouTubeLibraryRepository.addVideo(it, playlist.id, videoId) }

    fun removeVideo(entry: LibraryEntry) =
        mutate("Video removed from playlist.") { YouTubeLibraryRepository.removeVideo(it, entry.id) }

    fun subscribe(channelId: String) =
        mutate("Subscribed.") { YouTubeLibraryRepository.subscribe(it, channelId) }

    fun subscribeToVideo(videoId: String) = mutate("Subscribed to the video's channel.") { token ->
        val channel = YouTubeLibraryRepository.videoChannel(token, videoId)
        YouTubeLibraryRepository.subscribe(token, channel)
    }

    fun unsubscribe(entry: LibraryEntry) =
        mutate("Unsubscribed.") { YouTubeLibraryRepository.unsubscribe(it, entry.id) }

    fun readRating(videoId: String) = runLibrary { token, previous ->
        previous.copy(ratingVideoId = videoId, rating = YouTubeLibraryRepository.getRating(token, videoId))
    }

    fun rate(videoId: String, rating: String) {
        if (!current.value.canEdit) return
        runLibrary { token, previous ->
            YouTubeLibraryRepository.rate(token, videoId, rating)
            previous.copy(message = "Rating updated.", stale = previous.section == LibrarySection.LIKED || previous.stale,
                ratingVideoId = videoId, rating = rating)
        }
    }

    private fun mutate(message: String, action: suspend (String) -> Unit) {
        if (!current.value.canEdit) return
        runLibrary { token, previous ->
            action(token)
            previous.copy(stale = previous.section != null, message = message)
        }
    }

    private fun runLibrary(action: suspend (String, AccountLibraryState) -> AccountLibraryState) {
        val token = accessToken ?: return
        if (!current.value.connected || current.value.busy || libraryCurrent.value.busy) return
        val id = requestId
        val previous = libraryCurrent.value
        libraryCurrent.value = previous.copy(busy = true, error = null, message = null)
        libraryJob = scope.launch {
            try {
                val next = action(token, previous)
                ensureActive()
                if (id == requestId) libraryCurrent.value = next.copy(busy = false, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChannelRequestFailure) {
                if (id != requestId) return@launch
                if (e.status == 401) {
                    renewExpiredSession(token)
                } else libraryCurrent.value = previous.copy(busy = false, error = accountError(e), message = null)
            } catch (_: Exception) {
                if (id == requestId) libraryCurrent.value = previous.copy(busy = false,
                    error = "Request could not be confirmed. Refresh before retrying an edit.", message = null)
            }
        }
    }

    private fun renewExpiredSession(token: String) {
        val channel = current.value.profile?.channelId
        val app = appContext
        accessToken = null
        libraryCurrent.value = AccountLibraryState()
        val id = ++requestId
        current.value = AccountState(busy = true)
        if (app == null || channel.isNullOrBlank()) {
            current.value = AccountState(error = "Your session expired. Sign in again.")
            return
        }
        // Do not replay an account mutation automatically after a failed request.
        Identity.getAuthorizationClient(app).clearToken(ClearTokenRequest.builder().setToken(token).build())
            .addOnCompleteListener {
                if (id == requestId) {
                    current.value = AccountState()
                    authorize(app, Mode.RESTORE, channel)
                }
            }
    }

    private fun accountError(e: ChannelRequestFailure): String = when (e.status) {
        400 -> "YouTube rejected this request. The item or action may not be supported."
        401 -> "Your session expired. Sign in again."
        403 -> "YouTube denied access. Check consent, API setup, permissions or quota."
        404 -> "This YouTube item is unavailable."
        429 -> "YouTube is rate limiting requests. Try again later."
        else -> "YouTube could not complete the request. Refresh before retrying an edit."
    }
}
