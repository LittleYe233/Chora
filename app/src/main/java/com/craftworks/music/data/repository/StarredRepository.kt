package com.craftworks.music.data.repository

import com.craftworks.music.data.model.LibraryType
import com.craftworks.music.managers.DataRefreshManager
import com.craftworks.music.managers.MediaProviderManager
import javax.inject.Inject
import javax.inject.Singleton


@Singleton
class StarredRepository @Inject constructor() {
    private companion object {
        const val TAG = "StarredRepository"
    }

    suspend fun starItem(ids: List<String>, type: LibraryType) {
        providerCall(TAG, Unit) {
            MediaProviderManager.currentProvider.value?.createFavorite(ids, type)
            ids.forEach { DataRefreshManager.notifyFavoriteChanged(it, true) }
            Unit
        }
    }

    suspend fun unStarItem(ids: List<String>, type: LibraryType) {
        providerCall(TAG, Unit) {
            MediaProviderManager.currentProvider.value?.deleteFavorite(ids, type)
            ids.forEach { DataRefreshManager.notifyFavoriteChanged(it, false) }
            Unit
        }
    }
}
