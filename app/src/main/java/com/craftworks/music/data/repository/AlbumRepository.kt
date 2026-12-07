package com.craftworks.music.data.repository

import androidx.media3.common.MediaItem
import com.craftworks.music.data.model.MediaQuery
import com.craftworks.music.managers.MediaProviderManager
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlbumRepository @Inject constructor() {
    private companion object {
        const val TAG = "AlbumRepository"
    }

    suspend fun getAlbums(
        query: MediaQuery.AlbumListQuery
    ): List<MediaItem> = coroutineScope {
        providerCall(TAG, emptyList()) {
            MediaProviderManager.currentProvider.value?.getAlbumList(query)?.map { it.toMediaItem() } ?: listOf()
        }
    }

    suspend fun getAlbum(albumId: String): List<MediaItem>? = coroutineScope {
        providerCall<List<MediaItem>?>(TAG, null) {
            val album = MediaProviderManager.currentProvider.value?.getAlbumDetail(albumId)
            if (album != null) listOf(album.toMediaItem()) + (album.songs.map { it.toMediaItem() }) else null
        }
    }
}
