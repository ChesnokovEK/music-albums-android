package ru.ches.musicalbums.app.core.di

import app.cash.sqldelight.db.SqlDriver
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.module
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import ru.ches.musicalbums.app.data.AlbumRepositoryImpl
import ru.ches.musicalbums.app.data.local.AlbumLocalDataSource
import ru.ches.musicalbums.app.data.local.createDatabaseDriver
import ru.ches.musicalbums.app.data.local.db.MusicAlbumsDatabase
import ru.ches.musicalbums.app.data.remote.ArtworkDownloader
import ru.ches.musicalbums.app.data.remote.ItunesApi
import ru.ches.musicalbums.app.data.remote.ItunesRemoteDataSource
import ru.ches.musicalbums.app.data.remote.ItunesResponseConverterFactory
import ru.ches.musicalbums.app.domain.album.AlbumRepository
import ru.ches.musicalbums.app.ui.details.AlbumDetailsViewModel
import ru.ches.musicalbums.app.ui.library.LibraryViewModel
import ru.ches.musicalbums.app.ui.search.SearchViewModel
import java.util.concurrent.TimeUnit

internal val appModule = module {
    single<CoroutineDispatcher>(named("io")) { Dispatchers.IO }
    single<SqlDriver> { createDatabaseDriver(androidContext()) }
    single { MusicAlbumsDatabase(get()) }
    single { AlbumLocalDataSource(get(), get(named("io"))) }
    single { Moshi.Builder().build() }
    single {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    single {
        Retrofit.Builder()
            .baseUrl("https://itunes.apple.com/")
            .client(get<OkHttpClient>())
            .addConverterFactory(ItunesResponseConverterFactory())
            .addConverterFactory(MoshiConverterFactory.create(get<Moshi>()))
            .build()
    }
    single { get<Retrofit>().create(ItunesApi::class.java) }
    single { ItunesRemoteDataSource(get()) }
    single { ArtworkDownloader(get(), get(named("io"))) }
    single<AlbumRepository> { AlbumRepositoryImpl(get(), get(), get()) }
    viewModelOf(::SearchViewModel)
    viewModelOf(::AlbumDetailsViewModel)
    viewModelOf(::LibraryViewModel)
}
