package com.cybernerd404.fairsplit

import android.content.Context

object AppContextHolder {
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    val context: Context
        get() = appContext ?: throw IllegalStateException("AppContextHolder has not been initialized with Context yet")

    val contextOrNull: Context?
        get() = appContext
}
