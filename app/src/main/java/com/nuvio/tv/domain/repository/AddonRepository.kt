package com.nuvio.tv.domain.repository

import kotlinx.coroutines.flow.first
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

interface AddonRepository {
    val installedAddonsLoaded: StateFlow<Boolean>
        get() = MutableStateFlow(true)
    fun getInstalledAddons(): Flow<List<Addon>>

    /** How many add-ons are saved, counting those [getInstalledAddons] leaves out because they did not answer. */
    fun savedAddonCount(): Flow<Int> = flowOf(0)
    suspend fun fetchAddon(baseUrl: String): NetworkResult<Addon>
    suspend fun addAddon(url: String)
    suspend fun removeAddon(url: String)
    suspend fun setAddonOrder(urls: List<String>)

    /** Reorders the installed add-ons without adding or removing any. */
    suspend fun reorderAddons(urls: List<String>) = setAddonOrder(urls)
    suspend fun setAddonEnabled(url: String, enabled: Boolean)

    /**
     * Force a manifest re-fetch of every installed, enabled addon, bypassing
     * the in-memory cache. Heals addons that dropped out of the installed list
     * because their manifest fetch failed. Default no-op so test doubles and
     * any other implementors are unaffected.
     */
    suspend fun refreshAllManifests() {}

    /**
     * AsafNuvio TV, from NuvioTV-Lite e4a33a055 (Md Afridi Sk): every installed addon with its manifest resolved.
     * getInstalledAddons().first() can catch the progressive flow's partial list on a cold start (only manifests
     * already cached), so a source search right after launch asked only some addons.
     */
    suspend fun getResolvedInstalledAddons(): List<Addon> = getInstalledAddons().first()
}
