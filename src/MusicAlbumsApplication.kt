package ru.ches.musicalbums.app

import android.app.Application
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import ru.ches.musicalbums.app.core.di.appModule

class MusicAlbumsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@MusicAlbumsApplication)
            modules(appModule)
        }
    }
}
