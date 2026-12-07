package com.craftworks.music.data.repository

import androidx.media3.common.MediaItem
import com.craftworks.music.data.model.MediaQuery
import com.craftworks.music.managers.MediaProviderManager
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaylistRepository @Inject constructor() {
    private companion object {
        const val TAG = "PlaylistRepository"
    }

    suspend fun getPlaylists(query: MediaQuery.PlaylistListQuery): List<MediaItem> = coroutineScope {
        providerCall(TAG, emptyList()) {
            MediaProviderManager.currentProvider.value?.getPlaylistList(query)?.map { it.toMediaItem() } ?: listOf()
        }
    }

    suspend fun getPlaylistSongs(playlistId: String): List<MediaItem> = coroutineScope {
        providerCall(TAG, emptyList()) {
            MediaProviderManager.currentProvider.value?.getPlaylistSongList(playlistId)?.map { it.toMediaItem() } ?: listOf()
        }
    }

    suspend fun createPlaylist(name: String, comment: String = "", songsToAdd: List<String>, public: Boolean) {
        providerCall(TAG, Unit) {
            val playlistId = MediaProviderManager.currentProvider.value?.createPlaylist(name, comment, public = public)
            if (playlistId != null) addSongsToPlaylist(playlistId, songsToAdd)
            Unit
        }
    }

    suspend fun addSongsToPlaylist(playlistId: String, songsToAdd: List<String>) {
        providerCall(TAG, Unit) {
            MediaProviderManager.currentProvider.value?.addToPlaylist(playlistId, songsToAdd)
            Unit
        }
    }

    suspend fun removeSongsFromPlaylist(playlistId: String, songsToRemove: List<String>) {
        providerCall(TAG, Unit) {
            MediaProviderManager.currentProvider.value?.removeFromPlaylist(playlistId, songsToRemove)
            Unit
        }
    }

    suspend fun deletePlaylist(playlistId: String) {
        providerCall(TAG, Unit) {
            MediaProviderManager.currentProvider.value?.deletePlaylist(playlistId)
            Unit
        }
    }
}
