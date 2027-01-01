package com.example.musicplayer.ui.linkimport

// Context: Owns link classification, metadata preview and import state.

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.data.source.OkHttpShareLinkRedirectResolver
import com.example.musicplayer.data.source.ShareLinkRedirectResolver
import com.example.musicplayer.data.source.SourceUrlClassification
import com.example.musicplayer.data.source.SourceUrlClassifier
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.data.source.SpotifyTrackMetadataRepository
import com.example.musicplayer.data.youtube.YouTubeMatchCandidate
import com.example.musicplayer.data.youtube.YouTubeTrackMatchInput
import com.example.musicplayer.data.youtube.YouTubeTrackMatcher
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.youtube.YouTubeStreamBundle
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import com.example.musicplayer.download.DownloadRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LinkImportUiState(
    val inputUrl: String = "",
    val isResolving: Boolean = false,
    val isLoadingFormats: Boolean = false,
    val sourceTitle: String = "",
    val sourceArtist: String = "",
    val sourceUrl: String? = null,
    val candidates: List<YouTubeMatchCandidate> = emptyList(),
    val selectedCandidateId: String? = null,
    val formatSheetBundle: YouTubeStreamBundle? = null,
    val contextChoice: SourceUrlClassification.TrackWithPlaylistContext? = null,
    val message: String? = null,
    val error: String? = null,
)

class LinkImportViewModel(
    private val youTubeRepository: YouTubeRepository,
    private val downloadRepository: DownloadRepository,
    private val spotifyMetadataRepository: SpotifyTrackMetadataRepository,
    private val matcher: YouTubeTrackMatcher = YouTubeTrackMatcher.using(youTubeRepository),
    private val redirectResolver: ShareLinkRedirectResolver = OkHttpShareLinkRedirectResolver(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(LinkImportUiState())
    val uiState: StateFlow<LinkImportUiState> = _uiState.asStateFlow()

    fun onUrlChange(value: String) {
        _uiState.update {
            it.copy(
                inputUrl = value,
                sourceTitle = "",
                sourceArtist = "",
                sourceUrl = null,
                candidates = emptyList(),
                selectedCandidateId = null,
                formatSheetBundle = null,
                contextChoice = null,
                error = null,
                message = null,
            )
        }
    }

    fun resolveLink() {
        val input = _uiState.value.inputUrl.trim()
        if (input.isBlank() || _uiState.value.isResolving) return
        viewModelScope.launch {
            _uiState.value = LinkImportUiState(inputUrl = input, isResolving = true)
            try {
                when (val result = SourceUrlClassifier.classifyShareLink(input, redirectResolver)) {
                    is SourceUrlClassification.Track -> when (result.provider) {
                        SourceProvider.SPOTIFY -> resolveSpotifyTrack(result.trackId, result.canonicalUrl)
                        SourceProvider.YOUTUBE, SourceProvider.YOUTUBE_MUSIC ->
                            loadFormats(result.canonicalUrl, result.canonicalUrl)
                    }
                    is SourceUrlClassification.TrackWithPlaylistContext -> {
                        _uiState.update {
                            it.copy(
                                isResolving = false,
                                contextChoice = result,
                                message = "This link contains both a video and a playlist. Choose which one you meant.",
                            )
                        }
                    }
                    is SourceUrlClassification.Playlist -> _uiState.update {
                        it.copy(
                            isResolving = false,
                            error = "This is a playlist link. Single-song import accepts track links; playlist setup is handled separately.",
                        )
                    }
                    is SourceUrlClassification.SystemList -> _uiState.update {
                        it.copy(isResolving = false, error = "YouTube Mix and radio links are not stable public playlists.")
                    }
                    is SourceUrlClassification.Unsupported -> _uiState.update {
                        it.copy(isResolving = false, error = "This link type is not supported for single-song import.")
                    }
                    is SourceUrlClassification.UnknownSource -> _uiState.update {
                        it.copy(isResolving = false, error = "Unsupported link host: ${result.host ?: "unknown"}.")
                    }
                    is SourceUrlClassification.Malformed -> _uiState.update {
                        it.copy(isResolving = false, error = "The link is invalid or incomplete.")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(isResolving = false, isLoadingFormats = false, error = error.message ?: "Could not process this link.")
                }
            }
        }
    }

    fun chooseVideoFromContext() {
        val context = _uiState.value.contextChoice ?: return
        _uiState.update { it.copy(contextChoice = null, message = null) }
        viewModelScope.launch { loadFormats(context.trackUrl, context.trackUrl) }
    }

    fun choosePlaylistFromContext() {
        _uiState.update {
            it.copy(
                contextChoice = null,
                error = "Playlist import is a separate workflow. Paste the playlist URL after playlist setup is available.",
            )
        }
    }

    fun selectCandidate(candidateId: String) {
        if (_uiState.value.candidates.none { it.candidateId == candidateId }) return
        _uiState.update { it.copy(selectedCandidateId = candidateId, error = null) }
    }

    fun loadSelectedCandidateFormats() {
        val candidate = _uiState.value.candidates.firstOrNull {
            it.candidateId == _uiState.value.selectedCandidateId
        } ?: return
        viewModelScope.launch {
            loadFormats(candidate.video.url, candidate.video.url)
        }
    }

    fun dismissFormatSheet() {
        _uiState.update { it.copy(formatSheetBundle = null) }
    }

    fun startDownload(option: YouTubeStreamOption) {
        val state = _uiState.value
        val bundle = state.formatSheetBundle ?: return
        downloadRepository.enqueueDownload(option, bundle.video.title, bundle.video.url)
        _uiState.update {
            it.copy(
                formatSheetBundle = null,
                message = "Queued: ${bundle.video.title} (${option.label})",
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private suspend fun resolveSpotifyTrack(trackId: String, canonicalUrl: String) {
        _uiState.update { it.copy(isResolving = true, error = null, sourceUrl = canonicalUrl) }
        val metadata = spotifyMetadataRepository.getTrack(trackId).getOrElse { error ->
            _uiState.update { it.copy(isResolving = false, error = error.message ?: "Could not read Spotify track metadata.") }
            return
        }
        val match = matcher.findCandidates(
            YouTubeTrackMatchInput(
                sourceTrackId = metadata.trackId,
                title = metadata.title,
                artist = metadata.artist,
                durationMs = null,
            ),
        ).getOrElse { error ->
            _uiState.update { it.copy(isResolving = false, error = error.message ?: "YouTube candidate search failed.") }
            return
        }
        _uiState.update {
            it.copy(
                isResolving = false,
                sourceTitle = metadata.title,
                sourceArtist = metadata.artist,
                sourceUrl = canonicalUrl,
                candidates = match.candidates,
                selectedCandidateId = match.selectedCandidateId,
                error = if (match.candidates.isEmpty()) "No YouTube matches were found. Try again later." else null,
                message = if (match.candidates.isNotEmpty()) "Choose the correct YouTube version, then select its download format." else null,
            )
        }
    }

    private suspend fun loadFormats(videoUrl: String, sourceUrl: String) {
        _uiState.update { it.copy(isResolving = false, isLoadingFormats = true, error = null, sourceUrl = sourceUrl) }
        youTubeRepository.getStreamOptions(videoUrl, directFilesOnly = true)
            .onSuccess { bundle ->
                _uiState.update {
                    it.copy(
                        isLoadingFormats = false,
                        sourceTitle = bundle.video.title,
                        sourceArtist = bundle.video.uploaderName,
                        formatSheetBundle = bundle,
                    )
                }
            }
            .onFailure { error ->
                _uiState.update {
                    it.copy(isLoadingFormats = false, error = error.message ?: "Could not load download formats.")
                }
            }
    }

    companion object {
        fun factory(
            youTubeRepository: YouTubeRepository,
            downloadRepository: DownloadRepository,
            spotifyMetadataRepository: SpotifyTrackMetadataRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LinkImportViewModel(
                    youTubeRepository = youTubeRepository,
                    downloadRepository = downloadRepository,
                    spotifyMetadataRepository = spotifyMetadataRepository,
                ) as T
        }
    }
}
