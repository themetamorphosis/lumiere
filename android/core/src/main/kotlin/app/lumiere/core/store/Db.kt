package app.lumiere.core.store

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL

/** The file was written by a version of the app that knows more than this one. */
class NewerDatabaseException : Exception("The library was saved by a newer Lumière. Update the app to open it.")

/**
 * One SQLite connection with hand-written SQL. Values are always bound, never
 * pasted into the statement. It is not thread safe: one caller at a time.
 */
internal class Db private constructor(
    private val connection: androidx.sqlite.SQLiteConnection,
) : AutoCloseable {
    /** How many migrations have run. */
    val version: Int get() = query("PRAGMA user_version") { it.getLong(0).toInt() }.single()

    fun <T> query(
        sql: String,
        vararg args: Any?,
        row: (SQLiteStatement) -> T,
    ): List<T> =
        connection.prepare(sql).use { statement ->
            statement.bind(args)
            buildList { while (statement.step()) add(row(statement)) }
        }

    fun execute(
        sql: String,
        vararg args: Any?,
    ) {
        query(sql, *args) {}
    }

    /** Runs [block] so that it happens entirely or not at all. */
    fun <T> transaction(block: () -> T): T {
        connection.execSQL("BEGIN IMMEDIATE")
        return runCatching { block().also { connection.execSQL("COMMIT") } }
            .onFailure { connection.execSQL("ROLLBACK") }
            .getOrThrow()
    }

    /** Runs [block] and then takes it all back: what would happen, without it happening. */
    fun <T> rehearsal(block: () -> T): T {
        connection.execSQL("BEGIN IMMEDIATE")
        try {
            return block()
        } finally {
            connection.execSQL("ROLLBACK")
        }
    }

    override fun close() = connection.close()

    private fun migrate(migrations: List<List<String>>) {
        val from = version
        if (from > migrations.size) throw NewerDatabaseException()
        for (step in from until migrations.size) {
            transaction {
                migrations[step].forEach { execute(it) }
                execute("PRAGMA user_version = ${step + 1}")
            }
        }
    }

    companion object {
        /** Opens the database at [path], creating it or bringing it up to date. */
        fun open(
            driver: SQLiteDriver,
            path: String,
            migrations: List<List<String>> = MIGRATIONS,
        ): Db {
            val db = Db(driver.open(path))
            runCatching { db.migrate(migrations) }.onFailure { db.close() }.getOrThrow()
            return db
        }
    }
}

// Parameters are numbered from 1.
private fun SQLiteStatement.bind(args: Array<out Any?>) {
    args.forEachIndexed { i, value ->
        when (value) {
            null -> bindNull(i + 1)
            is String -> bindText(i + 1, value)
            is Boolean -> bindLong(i + 1, if (value) 1 else 0)
            else -> bindLong(i + 1, (value as Number).toLong())
        }
    }
}
