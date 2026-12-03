package com.nuvio.tv.domain.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

interface AddonRepository {
    fun getInstalledAddons(): Flow<List<Addon>>

    /**
     * AsafNuvio TV, from NuvioTV-Lite e4a33a055 (Md Afridi Sk): every installed addon with its manifest resolved.
     * getInstalledAddons().first() can catch the progressive flow's partial list on a cold start (only manifests
     * already cached), so a source search right after launch asked only some addons.
     */
    suspend fun getResolvedInstalledAddons(): List<Addon> = getInstalledAddons().first()
    suspend fun fetchAddon(baseUrl: String): NetworkResult<Addon>
    suspend fun addAddon(url: String)
    suspend fun removeAddon(url: String)
    suspend fun setAddonOrder(urls: List<String>)
    suspend fun setAddonEnabled(url: String, enabled: Boolean)
}
