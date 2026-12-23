package app.bacalah.core

import app.bacalah.core.db.BacalahDatabase
import app.bacalah.core.db.BacalahDb
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver

fun testDb(): BacalahDb {
    val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    BacalahDatabase.Schema.create(driver)
    return BacalahDb(driver)
}
