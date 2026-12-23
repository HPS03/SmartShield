package com.example.myapplication

import android.content.Context

object ShieldModels {
    @Volatile private var cached: ShieldEngine? = null
    fun get(context: Context): ShieldEngine = cached ?: synchronized(this) {
        cached ?: ShieldEngine { name -> context.assets.open(name) }.also { cached = it }
    }
}
