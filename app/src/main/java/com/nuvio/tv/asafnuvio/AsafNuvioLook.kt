package com.nuvio.tv.asafnuvio

import android.content.Context
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.domain.model.AppTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

/** Our look (Settings > Appearance > AsafNuvio): picking it also sets our colours on the active profile. */
object AsafNuvioLook {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun themes(): ThemeDataStore
        fun profiles(): com.nuvio.tv.core.profile.ProfileManager
    }

    /** Each profile, the first time it is active after this update, gets the AsafNuvio theme once (ThemeDataStore). */
    fun themeOnceForEveryProfile(context: Context) {
        val deps = runCatching { EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java) }.getOrNull() ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            deps.profiles().activeProfileId.collect { id -> runCatching { deps.themes().asafNuvioThemeOnce(id) } }
        }
    }

    suspend fun apply(context: Context) {
        runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).themes().setTheme(AppTheme.ASAFNUVIO)
        }
    }
}
