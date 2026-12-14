package app.lumiere.core.store

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Against a real SQLite file: no mocks. */
class DbTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun path(name: String = "t.db") = File(dir.root, name).path

    private fun open(
        migrations: List<List<String>> = MIGRATIONS,
        name: String = "t.db",
    ) = Db.open(BundledSQLiteDriver(), path(name), migrations)

    private fun Db.add(
        id: String,
        title: String = "Dune",
        type: String = "movie",
        status: String = "watched",
        year: Int? = null,
        tmdbId: Long? = null,
    ) = execute(
        """INSERT INTO item (id, title, title_key, title_sort, search_text, media_type, status, year, tmdb_id, created_at, updated_at)
           VALUES (?, ?, ?, ?, '', ?, ?, ?, ?, 0, 0)""",
        id,
        title,
        title.lowercase(),
        title.lowercase(),
        type,
        status,
        year,
        tmdbId,
    )

    private fun Db.count(table: String = "item") = query("SELECT count(*) FROM $table") { it.getLong(0) }.single()

    private fun refused(block: () -> Unit) = assertThrows(Exception::class.java) { block() }

    @Test
    fun aNewDatabaseGetsTheNewestSchema() {
        open().use { db ->
            assertEquals(MIGRATIONS.size, db.version)
            assertEquals(0, db.count())
            assertEquals(0, db.count("activity"))
        }
    }

    @Test
    fun valuesGoInAndComeOutAsTheyAre() {
        Db.open(BundledSQLiteDriver(), path()).use { db ->
            val row =
                db.query("SELECT ?, ?, ?, ?, ?, ?", "a'; DROP TABLE item; --", 7, 9_007_199_254_740_991L, true, false, null) {
                    listOf(it.getText(0), it.getLong(1), it.getLong(2), it.getLong(3), it.getLong(4), it.isNull(5))
                }
            assertEquals(listOf("a'; DROP TABLE item; --", 7L, 9_007_199_254_740_991L, 1L, 0L, true), row.single())
            assertEquals(MIGRATIONS.size, db.version)
        }
    }

    @Test
    fun everyOldVersionMigratesAndKeepsItsData() {
        for (old in 0..MIGRATIONS.size) {
            val name = "from-$old.db"
            open(MIGRATIONS.take(old), name).use { db -> if (old > 0) db.add("a") }
            open(name = name).use { db ->
                assertEquals(MIGRATIONS.size, db.version)
                assertEquals(if (old > 0) 1L else 0L, db.count())
            }
        }
    }

    @Test
    fun eachStepRunsOnceAndInOrder() {
        val steps = listOf(listOf("CREATE TABLE log (n INTEGER)", "INSERT INTO log VALUES (1)"), listOf("INSERT INTO log VALUES (2)"))
        open(steps.take(1)).use { assertEquals(1, it.version) }
        open(steps).use { assertEquals(2, it.version) }
        open(steps).use { db -> assertEquals(listOf(1L, 2L), db.query("SELECT n FROM log") { it.getLong(0) }) }
    }

    @Test
    fun aStepThatFailsLeavesTheDatabaseAsItWas() {
        open(listOf(listOf("CREATE TABLE a (n INTEGER)"))).close()
        refused { open(listOf(listOf("CREATE TABLE a (n INTEGER)"), listOf("CREATE TABLE b (n INTEGER)", "nonsense"))) }
        open(listOf(listOf("CREATE TABLE a (n INTEGER)"))).use { db ->
            assertEquals(1, db.version)
            assertEquals(0L, db.query("SELECT count(*) FROM sqlite_master WHERE name = 'b'") { it.getLong(0) }.single())
        }
    }

    @Test
    fun aDatabaseFromANewerAppIsRefused() {
        open(MIGRATIONS + listOf(listOf("CREATE TABLE later (n INTEGER)"))).close()
        val refusal = assertThrows(NewerDatabaseException::class.java) { open() }
        assertEquals("The library was saved by a newer Lumière. Update the app to open it.", refusal.message)
    }

    @Test
    fun aFailedTransactionChangesNothing() {
        open().use { db ->
            refused {
                db.transaction {
                    db.add("a")
                    error("stop")
                }
            }
            assertEquals(0, db.count())
            assertEquals(
                "done",
                db.transaction {
                    db.add("a")
                    "done"
                },
            )
            assertEquals(1, db.count())
        }
    }

    @Test
    fun aCatalogueTitleIsOnceOnly() {
        open().use { db ->
            db.add("a", tmdbId = 693134)
            refused { db.add("b", title = "Another name", tmdbId = 693134) }
            // The same number in another kind of title is another title.
            db.add("c", type = "tv", tmdbId = 693134)
            assertEquals(2, db.count())
        }
    }

    @Test
    fun aTypedTitleIsOnceForEachYearWhateverItsCase() {
        open().use { db ->
            db.add("a", year = 1984)
            refused { db.add("b", title = "DUNE", year = 1984) }
            db.add("c", year = 2021)
            db.add("d", type = "tv", year = 1984)
            // A catalogue title of the same name is not the typed one.
            db.add("e", year = 1984, tmdbId = 841)
            assertEquals(4, db.count())
        }
    }

    @Test
    fun twoTypedTitlesWithNoYearAreTheSame() {
        open().use { db ->
            db.add("a")
            // As the server's NULLS NOT DISTINCT.
            refused { db.add("b") }
            db.add("c", year = 2021)
            assertEquals(2, db.count())
        }
    }

    @Test
    fun onlyTheKnownTypesAndStatusesAreStored() {
        open().use { db ->
            refused { db.add("a", type = "book") }
            refused { db.add("b", status = "watching") }
            assertEquals(0, db.count())
        }
    }

    @Test
    fun aLibraryFromEveryOlderVersionGainsEpisodes() {
        for (old in 1..2) {
            val name = "v$old.db"
            open(MIGRATIONS.take(old), name).use { it.add("a") }
            open(name = name).use { db ->
                assertEquals(3, db.version)
                assertEquals(0, db.count("episode"))
                assertEquals(0, db.count("episode_watch"))
                assertEquals(listOf("[]"), db.query("SELECT watches FROM item") { it.getText(0) })
                assertEquals(listOf("[]"), db.query("SELECT seasons FROM item") { it.getText(0) })
            }
        }
    }
}
