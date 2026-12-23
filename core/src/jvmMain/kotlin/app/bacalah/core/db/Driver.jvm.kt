package app.bacalah.core.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File

fun createDriver(path: String): SqlDriver {
    val isNew = !File(path).exists()
    val driver = JdbcSqliteDriver("jdbc:sqlite:$path")
    if (isNew) {
        BacalahDatabase.Schema.create(driver)
    }
    return driver
}
