package app.bacalah.core.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseConfiguration
import platform.Foundation.NSHomeDirectory

fun createDriver(name: String = "bacalah.db"): SqlDriver =
    NativeSqliteDriver(
        schema = BacalahDatabase.Schema,
        name = name,
        onConfiguration = { configuration: DatabaseConfiguration ->
            configuration.copy(
                extendedConfig = configuration.extendedConfig.copy(basePath = NSHomeDirectory()),
            )
        },
    )
