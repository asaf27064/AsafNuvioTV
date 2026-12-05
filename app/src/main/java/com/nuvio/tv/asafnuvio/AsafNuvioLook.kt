package com.nuvio.tv.asafnuvio

import android.content.Context
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.domain.model.AppTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** Our look (Settings > Appearance > AsafNuvio): picking it also sets our colours on the active profile. */
object AsafNuvioLook {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun themes(): ThemeDataStore
    }

    suspend fun apply(context: Context) {
        runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).themes().setTheme(AppTheme.ASAFNUVIO)
        }
    }
}
