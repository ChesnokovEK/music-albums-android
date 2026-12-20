package ru.ches.musicalbums.app.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import ru.ches.musicalbums.app.data.local.db.MusicAlbumsDatabase

internal fun createDatabaseDriver(context: Context): AndroidSqliteDriver {
    val schema = MusicAlbumsDatabase.Schema
    return AndroidSqliteDriver(
        schema = schema,
        context = context.applicationContext,
        name = "music-albums.db",
        callback = object : AndroidSqliteDriver.Callback(schema) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                super.onConfigure(db)
                db.setForeignKeyConstraintsEnabled(true)
            }
        },
    )
}
