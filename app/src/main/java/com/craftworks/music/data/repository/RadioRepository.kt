package com.craftworks.music.data.repository

import com.craftworks.music.data.model.MediaModel
import com.craftworks.music.managers.MediaProviderManager
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RadioRepository @Inject constructor() {
    private companion object {
        const val TAG = "RadioRepository"
    }

    suspend fun getRadios(): List<MediaModel.InternetRadioStation> = coroutineScope {
        providerCall(TAG, emptyList()) {
            MediaProviderManager.currentProvider.value?.getInternetRadioStations() ?: listOf()
        }
    }

    suspend fun createRadio(name: String, streamUrl: String, homepageUrl: String) {
        providerCall(TAG, Unit) {
            MediaProviderManager.currentProvider.value?.createInternetRadioStation(name, streamUrl, homepageUrl)
            Unit
        }
    }

    suspend fun modifyRadio(radio: MediaModel.InternetRadioStation) {
        providerCall(TAG, Unit) {
            MediaProviderManager.getProvider(radio.providerId)?.updateInternetRadioStation(radio.id, radio.name, radio.streamUrl, radio.homepageUrl)
            Unit
        }
    }

    suspend fun deleteRadio(providerId: String, id: String) {
        providerCall(TAG, Unit) {
            MediaProviderManager.getProvider(providerId)?.deleteInternetRadioStation(id)
            Unit
        }
    }
}
