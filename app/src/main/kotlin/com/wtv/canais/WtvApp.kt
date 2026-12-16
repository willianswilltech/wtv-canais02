package com.wtv.canais

import android.app.Application
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore

class WtvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SessionStore.init(this)
        DataRepository.init(this)
    }
}
