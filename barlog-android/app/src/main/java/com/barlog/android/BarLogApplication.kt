package com.barlog.android

import android.app.Application
import android.content.Context
import com.barlog.android.data.BarLogApi
import com.barlog.android.data.SessionStore

/** One session store and one HTTP client for the whole app. */
class BarLogApplication : Application() {
    lateinit var session: SessionStore
        private set
    lateinit var api: BarLogApi
        private set

    override fun onCreate() {
        super.onCreate()
        session = SessionStore(this)
        api = BarLogApi(session)
    }
}

val Context.barLog: BarLogApplication get() = applicationContext as BarLogApplication
