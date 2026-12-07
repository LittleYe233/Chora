package com.craftworks.music.ui.viewmodels

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.StarRating
import com.craftworks.music.data.model.LibraryType
import com.craftworks.music.data.model.MediaQuery
import com.craftworks.music.data.model.ProviderType
import com.craftworks.music.data.model.SongListSort
import com.craftworks.music.data.model.SortOrder
import com.craftworks.music.data.model.id
import com.craftworks.music.data.model.providerType
import com.craftworks.music.data.providers.media.navidrome.NavidromeMediaProvider
import com.craftworks.music.data.repository.SongRepository
import com.craftworks.music.data.repository.StarredRepository
import com.craftworks.music.managers.DataRefreshManager
import com.craftworks.music.managers.MediaProviderManager
import com.craftworks.music.managers.preload.SONG_PAGE_SIZE
import com.craftworks.music.managers.preload.SongsPageStore
import com.craftworks.music.managers.preload.SongsPreloadScheduler
import com.craftworks.music.managers.settings.LocalDataSettingsManager
import com.craftworks.music.managers.settings.MiscSettingsManager
import com.craftworks.music.managers.settings.PlaybackSettingsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SongsScreenViewModel @Inject constructor(
    private val songRepository: SongRepository,
    private val starredRepository: StarredRepository,
    private val localDataSettingsManager: LocalDataSettingsManager,
    private val playbackSettingsManager: PlaybackSettingsManager,
    private val miscSettingsManager: MiscSettingsManager
) : ViewModel() {

    companion object {
        private const val TAG = "SongsPreload"
    }

    /** Identifies one list configuration: the pager caches per sort/order/filter. */
    private data class SongsViewKey(
        val sort: SongListSort,
        val sortOrder: SortOrder,
        val favoritesOnly: Boolean,
    )

    private val _allSongs = MutableStateFlow<List<MediaItem>>(emptyList())
    val allSongs: StateFlow<List<MediaItem>> = _allSongs.asStateFlow()

    private val _searchResults = MutableStateFlow<List<MediaItem>>(emptyList())
    val searchResults: StateFlow<List<MediaItem>> = _searchResults.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.ASC)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _sort = MutableStateFlow(SongListSort.NAME)
    val sort: StateFlow<SongListSort> = _sort.asStateFlow()

    private val _showFavoritesOnly = MutableStateFlow(false)
    val showFavoritesOnly: StateFlow<Boolean> = _showFavoritesOnly.asStateFlow()

    // True when every song of the active configuration is loaded (footer + snackbar).
    private val _allSongsLoaded = MutableStateFlow(false)
    val allSongsLoaded: StateFlow<Boolean> = _allSongsLoaded.asStateFlow()

    private val _totalSongCount = MutableStateFlow(0)
    val totalSongCount: StateFlow<Int> = _totalSongCount.asStateFlow()

    // One-shot (server count, loaded count) pair for the "library fully loaded" snackbar.
    private val _libraryLoadedEvent = Channel<Pair<Int?, Int>>(Channel.BUFFERED)
    val libraryLoadedEvent = _libraryLoadedEvent.receiveAsFlow()

    // Session cache: pages already fetched per list configuration.
    // Switching back to a previously used configuration replays without network.
    private val sessionCache = mutableMapOf<SongsViewKey, MutableList<MediaItem>>()

    // Preloader state.
    private val pageStores = mutableMapOf<SongsViewKey, SongsPageStore>()
    private var scheduler: SongsPreloadScheduler? = null
    private var screenEntered = false
    private var currentTopPage = 0
    private var preloadEnabled = false
    private var preloadPages = 10

    // Keys whose completion snackbar already fired this load cycle.
    private val announcedKeys = mutableSetOf<SongsViewKey>()

    init {
        viewModelScope.launch {
            combine(
                localDataSettingsManager.sortSong,
                localDataSettingsManager.sortSongOrder,
                localDataSettingsManager.showFavoriteSong
            ) { sort, sortOrder, showFavorites -> Triple(sort, sortOrder, showFavorites) }
                .distinctUntilChanged()
                .collect { (sort, sortOrder, showFavorites) ->
                    _sort.value = sort
                    _sortOrder.value = sortOrder
                    _showFavoritesOnly.value = showFavorites
                    onDisplayConfigChanged()
                }
        }
        viewModelScope.launch {
            combine(
                playbackSettingsManager.songsPreloadEnabled,
                playbackSettingsManager.songsPreloadPages
            ) { enabled, pages -> enabled to pages }
                .collect { (enabled, pages) -> onPreloadSettingsChanged(enabled, pages) }
        }
        viewModelScope.launch {
            DataRefreshManager.dataSourceChangedEvent.collect {
                // Provider selection changed: cached pages are stale.
                shutdownScheduler()
                pageStores.clear()
                announcedKeys.clear()
                _allSongsLoaded.value = false
                sessionCache.clear()
                getSongs()
            }
        }
    }

    private fun currentKey(): SongsViewKey =
        SongsViewKey(_sort.value, _sortOrder.value, _showFavoritesOnly.value)

    // The Subsonic starred endpoint ignores limit/startIndex and returns the
    // whole set in one response, so those favorites must not be paged. The
    // Navidrome provider filters starred server-side and pages normally.
    private fun isPagerEligible(key: SongsViewKey): Boolean {
        val provider = MediaProviderManager.currentProvider.value ?: return false
        return provider is NavidromeMediaProvider || !key.favoritesOnly
    }

    private fun favoritesArriveComplete(key: SongsViewKey): Boolean =
        key.favoritesOnly && MediaProviderManager.currentProvider.value !is NavidromeMediaProvider

    private fun isLocalSong(song: MediaItem): Boolean =
        song.mediaMetadata.providerType == ProviderType.LOCAL_FOLDER

    //region Preload lifecycle

    /** Called by the screen when it enters composition (navigated to). */
    fun onScreenEntered() {
        screenEntered = true
        val key = currentKey()
        val store = pageStores[key] ?: return
        maybeStartScheduler(key, store)
    }

    /** Called by the screen when it leaves composition (navigated away). */
    fun onScreenExited() {
        screenEntered = false
        shutdownScheduler()
    }

    /** Called by the list whenever the topmost visible remote song moves to another page. */
    fun onViewportTopPageChanged(page: Int) {
        if (page == currentTopPage) return
        currentTopPage = page
        scheduler?.onViewportPageChanged(page)
        evaluatePreloadWindow()
    }

    private fun onPreloadSettingsChanged(enabled: Boolean, pages: Int) {
        val wasEnabled = preloadEnabled
        preloadEnabled = enabled
        preloadPages = pages
        if (enabled == wasEnabled) {
            if (enabled) evaluatePreloadWindow()   // window size changed
            return
        }
        if (enabled) {
            // Off -> on mid-session: seed a page store from the legacy cache
            // so already-loaded songs are not re-fetched.
            val key = currentKey()
            val store = pageStores.getOrPut(key) { SongsPageStore() }
            if (store.pages.isEmpty()) {
                val cached = sessionCache[key]
                if (!cached.isNullOrEmpty()) {
                    store.seedChunked(
                        cached.filter(::isLocalSong),
                        cached.filterNot(::isLocalSong),
                        complete = favoritesArriveComplete(key)
                    )
                    republishFromStore(key, store)
                }
            }
            maybeStartScheduler(key, store)
        } else {
            shutdownScheduler()
            _allSongsLoaded.value = false
        }
    }

    private fun maybeStartScheduler(key: SongsViewKey, store: SongsPageStore) {
        if (!preloadEnabled || !screenEntered || !isPagerEligible(key)) return
        if (store.fullyLoaded) {
            shutdownScheduler()
            return
        }
        // Never recreate a live scheduler: that would cancel in-flight page
        // fetches and re-issue duplicate requests.
        if (scheduler == null) startScheduler(key, store)
        evaluatePreloadWindow()
    }

    private fun startScheduler(key: SongsViewKey, store: SongsPageStore) {
        shutdownScheduler()
        scheduler = SongsPreloadScheduler(
            fetchPage = { page ->
                songRepository.getSongs(
                    MediaQuery.SongListQuery(
                        sortBy = key.sort,
                        sortOrder = key.sortOrder,
                        limit = SONG_PAGE_SIZE,
                        startIndex = page * SONG_PAGE_SIZE,
                        favorite = if (key.favoritesOnly) true else null
                    )
                )
            },
            onPageLoaded = { page, songs ->
                viewModelScope.launch { handlePageLoaded(key, store, page, songs) }
            },
            onPageFailed = { page ->
                Log.w(TAG, "Page $page failed permanently; next window evaluation will retry")
            },
        ).also { it.start(currentTopPage) }
        Log.d(TAG, "Scheduler started (key=$key, topPage=$currentTopPage)")
    }

    private fun shutdownScheduler() {
        scheduler?.shutdown()
        scheduler = null
    }

    /** Enqueues the missing pages of [currentTopPage, currentTopPage + preloadPages). */
    private fun evaluatePreloadWindow() {
        if (!preloadEnabled || !screenEntered) return
        val key = currentKey()
        if (!isPagerEligible(key)) return
        val store = pageStores[key] ?: return
        if (store.pages.isEmpty() || store.fullyLoaded) return
        val activeScheduler = scheduler ?: return

        val window = currentTopPage until currentTopPage + preloadPages
        val missing = store.missingPages(window)
        if (missing.isNotEmpty()) activeScheduler.enqueue(missing)
    }

    /** Scheduler callback, hopped to the main thread. Stale (post key-switch) results are dropped. */
    private fun handlePageLoaded(key: SongsViewKey, store: SongsPageStore, page: Int, songs: List<MediaItem>) {
        if (pageStores[key] !== store) return
        store.storePage(page, songs)
        Log.d(TAG, "Page $page loaded: ${songs.size} songs (isLast=${songs.size < store.pageSize})")
        republishFromStore(key, store)
    }

    private fun republishFromStore(key: SongsViewKey, store: SongsPageStore) {
        val list = store.contiguousPrefix()
        sessionCache[key] = list.toMutableList()
        _allSongs.value = list
        _totalSongCount.value = store.localPrefix.size + store.totalRemoteCount
        if (store.fullyLoaded) markFullyLoaded(key, store)
    }

    private fun markFullyLoaded(key: SongsViewKey, store: SongsPageStore) {
        val total = store.localPrefix.size + store.totalRemoteCount
        _totalSongCount.value = total
        if (_allSongsLoaded.value) return
        _allSongsLoaded.value = true
        // M = remote songs actually loaded; the server count is unknown
        // without a scan-status endpoint, so the snackbar reports null.
        val loadedRemote = store.totalRemoteCount
        Log.d(
            TAG,
            "All songs loaded: $loadedRemote songs across ${store.pages.size} pages (key=$key)"
        )
        if (key !in announcedKeys) {
            announcedKeys.add(key)
            _libraryLoadedEvent.trySend(null to loadedRemote)
        }
    }

    //endregion

    private fun onDisplayConfigChanged() {
        val key = currentKey()
        shutdownScheduler()
        _allSongsLoaded.value = false
        _totalSongCount.value = 0
        val cached = sessionCache[key]
        if (!cached.isNullOrEmpty()) {
            _allSongs.value = cached.toList()
            if (preloadEnabled) {
                val store = pageStores.getOrPut(key) { SongsPageStore() }
                if (store.pages.isEmpty()) {
                    store.seedChunked(
                        cached.filter(::isLocalSong),
                        cached.filterNot(::isLocalSong),
                        complete = favoritesArriveComplete(key)
                    )
                }
                republishFromStore(key, store)
                maybeStartScheduler(key, store)
            }
        } else {
            getSongs()
        }
    }

    private var getSongsJob: Job? = null
    fun getSongs() {
        // A new load supersedes an in-flight one (config switch, refresh,
        // provider change): cancel it instead of publishing a stale result.
        getSongsJob?.cancel()

        getSongsJob = viewModelScope.launch {
            try {
                _isLoading.value = true
                val key = currentKey()
                val songs = songRepository.getSongs(
                    MediaQuery.SongListQuery(
                        sortBy = key.sort,
                        sortOrder = key.sortOrder,
                        limit = SONG_PAGE_SIZE,
                        startIndex = 0,
                        favorite = if (key.favoritesOnly) true else null
                    )
                )
                if (preloadEnabled) {
                    // Pull-to-refresh / initial load: cancel in-flight pages first —
                    // they belong to the previous (possibly stale) library state.
                    shutdownScheduler()
                    val local = songs.filter(::isLocalSong)
                    val remote = songs.filterNot(::isLocalSong)
                    val store = pageStores.getOrPut(key) { SongsPageStore() }
                    // Subsonic favorites arrive complete in one response; a
                    // paged provider returns page 0 only.
                    if (favoritesArriveComplete(key))
                        store.seedChunked(local, remote, complete = true)
                    else
                        store.reset(local, remote)
                    _allSongsLoaded.value = false
                    announcedKeys.remove(key)
                    republishFromStore(key, store)
                    maybeStartScheduler(key, store)
                } else {
                    sessionCache[key] = songs.toMutableList()
                    _allSongs.value = songs
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun getMoreSongs(size: Int) {
        if (preloadEnabled) {
            // Pager mode: the near-bottom trigger just boosts the next
            // contiguous page to the front of the pool.
            val key = currentKey()
            if (!isPagerEligible(key)) return
            val store = pageStores[key] ?: return
            if (store.fullyLoaded) return
            maybeStartScheduler(key, store)
            scheduler?.enqueue(listOf(store.contiguousEndPage()))
            return
        }

        viewModelScope.launch {
            val key = currentKey()
            _isLoading.value = true
            coroutineScope {
                val songOffset = _allSongs.value.size
                val more = songRepository.getSongs(
                    MediaQuery.SongListQuery(
                        sortBy = key.sort,
                        sortOrder = key.sortOrder,
                        limit = size,
                        startIndex = songOffset,
                        favorite = if (key.favoritesOnly) true else null
                    )
                )
                sessionCache.getOrPut(key) { _allSongs.value.toMutableList() }.addAll(more)
                _allSongs.value += more
            }
            _isLoading.value = false
        }
    }

    fun search(query: String) {
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            coroutineScope {
                _searchResults.value = songRepository.getSongs(
                    MediaQuery.SongListQuery(
                        sortBy = _sort.value,
                        sortOrder = _sortOrder.value,
                        searchTerm = query,
                        startIndex = 0,
                        favorite = if (_showFavoritesOnly.value) true else null
                    )
                )
            }
            _isLoading.value = false
        }
    }

    fun setSorting(newSort: SongListSort) {
        viewModelScope.launch {
            localDataSettingsManager.saveSortSong(newSort)
        }
    }

    fun setOrder(newSortOrder: SortOrder) {
        viewModelScope.launch {
            localDataSettingsManager.saveSortSongOrder(newSortOrder)
        }
    }

    fun setShowFavoritesOnly(showFavorites: Boolean) {
        viewModelScope.launch {
            localDataSettingsManager.saveShowFavoriteSong(showFavorites)
        }
    }
    fun downloadSong(song: MediaItem) {
        viewModelScope.launch {
            songRepository.downloadSong(song.mediaMetadata, miscSettingsManager.downloadTemplateFlow.first())
        }
    }

    fun setSongRating(
        songId: String,
        rating: Int
    ) {
        val song = _allSongs.value.firstOrNull {
            it.mediaMetadata.id == songId
        } ?: _searchResults.value.firstOrNull {
            it.mediaMetadata.id == songId
        }

        val maxStars = (song?.mediaMetadata?.userRating as? StarRating)?.maxStars ?: 5

        val updatedSong = song?.buildUpon()?.setMediaMetadata(
            song.mediaMetadata.buildUpon()
                .setUserRating(StarRating(maxStars, rating.toFloat()))
                .build()
        )?.build()

        if (updatedSong != null) {
            _allSongs.value = _allSongs.value.map { item ->
                if (item.mediaId == song.mediaId) updatedSong else item
            }
            _searchResults.value = _searchResults.value.map { item ->
                if (item.mediaId == song.mediaId) updatedSong else item
            }
        }

        viewModelScope.launch {
            songRepository.setSongRating(songId, rating)
        }
    }

    fun setSongFavorite(
        songId: String,
        favorite: Boolean
    ) {
        val song = _allSongs.value.firstOrNull {
            it.mediaMetadata.id == songId
        } ?: _searchResults.value.firstOrNull {
            it.mediaMetadata.id == songId
        }

        val updatedSong = song?.buildUpon()?.setMediaMetadata(
            song.mediaMetadata.buildUpon()
                .setExtras(
                    song.mediaMetadata.extras?.apply {
                        putBoolean("userFavorite", favorite)
                    }
                )
                .build()
        )?.build()

        if (updatedSong != null) {
            _allSongs.value = _allSongs.value.map { item ->
                if (item.mediaId == song.mediaId) updatedSong else item
            }
            _searchResults.value = _searchResults.value.map { item ->
                if (item.mediaId == song.mediaId) updatedSong else item
            }
        }

        viewModelScope.launch {
            if (favorite)
                starredRepository.starItem(listOf(songId), LibraryType.SONG)
            else
                starredRepository.unStarItem(listOf(songId), LibraryType.SONG)
        }
    }

    override fun onCleared() {
        shutdownScheduler()
        super.onCleared()
    }
}
