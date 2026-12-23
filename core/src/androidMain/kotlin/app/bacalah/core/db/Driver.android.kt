package app.bacalah.core.db

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

fun createDriver(context: Context, name: String = "bacalah.db"): SqlDriver =
    AndroidSqliteDriver(BacalahDatabase.Schema, context, name)
