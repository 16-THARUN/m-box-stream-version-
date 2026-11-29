package com.mbox.stream.ui.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediaplayer.data.model.MusicSource
import com.mediaplayer.data.model.SourceTrack
import com.mbox.stream.data.StreamSettingsRepository
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.queue.QueueManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

sealed interface SearchUiState {
    object Disabled : SearchUiState
    object Initial : SearchUiState
    object Loading : SearchUiState
    data class Success(val tracks: List<SourceTrack>) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val musicSources: Set<@JvmSuppressWildcards MusicSource>,
    private val streamSettingsRepository: StreamSettingsRepository,
    val playerController: StreamPlayerController,
    val queueManager: QueueManager,
    private val networkMonitor: com.mbox.stream.util.NetworkMonitor
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline

    val isYouTubeEnabled = streamSettingsRepository.isYouTubeEnabled
        .onEach { Log.i("MBoxStream", "youtubeMusicEnabled=$it") }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    private val _uiState = MutableStateFlow<SearchUiState>(SearchUiState.Initial)
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isResolving = MutableStateFlow(false)
    val isResolving: StateFlow<Boolean> = _isResolving.asStateFlow()

    private val _resolvingTrackId = MutableStateFlow<String?>(null)
    val resolvingTrackId: StateFlow<String?> = _resolvingTrackId.asStateFlow()

    private val _snackbarEvent = MutableSharedFlow<String>()
    val snackbarEvent: SharedFlow<String> = _snackbarEvent.asSharedFlow()

    private val _searchQuery = MutableStateFlow("")
    private var lastSelectedTrack: SourceTrack? = null

    init {
        viewModelScope.launch {
            _searchQuery
                .map { it.trim() }
                .distinctUntilChanged()
                .debounce(350L)
                .collectLatest { query ->
                    if (query.length < 2) {
                        _uiState.value = SearchUiState.Initial
                        _isSearching.value = false
                        return@collectLatest
                    }

                    _isSearching.value = true
                    try {
                        val source = musicSources.firstOrNull { it.id == "youtube" }
                        if (source == null) {
                            _uiState.value = SearchUiState.Error("YouTube Music source not available")
                            _isSearching.value = false
                            return@collectLatest
                        }
                        val results = source.search(query)
                        if (results.isEmpty()) {
                            _uiState.value = SearchUiState.Error("No songs found")
                        } else {
                            _uiState.value = SearchUiState.Success(results)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        _uiState.value = SearchUiState.Error("No internet connection")
                    } catch (e: Exception) {
                        _uiState.value = SearchUiState.Error("No songs found")
                    } finally {
                        _isSearching.value = false
                    }
                }
        }
    }

    fun onQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun playTrack(sourceTrack: SourceTrack) {
        lastSelectedTrack = sourceTrack
        queueManager.playNow(sourceTrack)
    }

    fun playNext(sourceTrack: SourceTrack) {
        queueManager.playNext(sourceTrack)
        viewModelScope.launch {
            _snackbarEvent.emit("Added '${sourceTrack.title}' to Play Next")
        }
    }

    fun addToQueue(sourceTrack: SourceTrack) {
        queueManager.addToQueue(sourceTrack)
        viewModelScope.launch {
            _snackbarEvent.emit("Added '${sourceTrack.title}' to Queue")
        }
    }

    fun retryLastTrack() {
        val track = lastSelectedTrack
        if (track != null) {
            playTrack(track)
        }
    }
}
