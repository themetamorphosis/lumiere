package app.lumiere.core.store

import androidx.sqlite.SQLiteStatement
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.library.SaveResult
import app.lumiere.core.library.Sort
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.rules.cleaned
import app.lumiere.core.rules.fold
import app.lumiere.core.rules.metadataMissing
import app.lumiere.core.rules.problems
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

private const val COLUMNS =
    "id, title, media_type, status, favorite, genres, notes, description, year, end_year, running, tmdb_id, runtime, cover_url, " +
        "needs_enrich, created_at, updated_at, poster_file, backdrop_file, tvmaze_id, mal_id, seasons, watches"

// The columns a save writes, and a placeholder for each.
private const val WRITTEN =
    "title, title_key, title_sort, search_text, media_type, status, favorite, genres, notes, description, year, " +
        "end_year, running, tmdb_id, runtime, cover_url, needs_enrich, created_at, updated_at, poster_file, backdrop_file, " +
        "tvmaze_id, mal_id, seasons, watches"
private val MARKS = WRITTEN.split(",").joinToString { "?" }

/** The `item` table: what can be done to a title, and the shelves they stand on. */
internal class ItemStore(
    private val db: Db,
    private val now: () -> Long,
    private val newId: () -> String,
) {
    fun get(id: String): Item? = db.query("SELECT $COLUMNS FROM item WHERE id = ?", id, row = ::read).firstOrNull()

    /** Every title, oldest first. */
    fun all(): List<Item> = db.query("SELECT $COLUMNS FROM item ORDER BY created_at, id", row = ::read)

    /** Removes every title, and says how many there were. */
    fun clear(): Int {
        val there = db.query("SELECT count(*) FROM item") { it.getLong(0).toInt() }.single()
        db.execute("DELETE FROM item")
        return there
    }

    fun create(draft: ItemDraft): SaveResult {
        val clean = draft.cleaned()
        val at = now()
        return refusal(clean) ?: insert(Item(newId(), clean, clean.metadataMissing(), at, at))
    }

    /** Saves an edit. A title keeps its kind and catalogue id, as on the server. */
    fun update(
        id: String,
        draft: ItemDraft,
    ): SaveResult {
        val old = get(id) ?: return SaveResult.Missing
        val clean = draft.copy(mediaType = old.mediaType, tmdbId = old.draft.tmdbId).cleaned()
        refusal(clean, except = id)?.let { return it }
        val newCover = clean.coverUrl != old.draft.coverUrl
        val item =
            old.copy(
                draft = clean,
                needsEnrich = old.needsEnrich && clean.metadataMissing(),
                updatedAt = now(),
                // The saved poster was the old cover's.
                poster = old.poster.takeUnless { newCover },
            )
        rewrite(item)
        if (newCover) retry(id)
        return SaveResult.Saved(item)
    }

    /** Writes every column of a title that is already there. */
    fun rewrite(item: Item) = write("UPDATE item SET ($WRITTEN) = ($MARKS) WHERE id = ?", item, item.id)

    /** The titles wanting details or a poster, but for those that have failed [tries] times. */
    fun awaiting(tries: Int): List<Item> =
        db.query(
            "SELECT $COLUMNS FROM item WHERE enrich_tries < ? " +
                "AND (needs_enrich = 1 OR (cover_url IS NOT NULL AND poster_file IS NULL)) ORDER BY created_at, id",
            tries,
            row = ::read,
        )

    /** Forgets that fetching a title's details has failed before. */
    fun retry(id: String) = db.execute("UPDATE item SET enrich_tries = 0 WHERE id = ?", id)

    fun failed(id: String) = db.execute("UPDATE item SET enrich_tries = enrich_tries + 1 WHERE id = ?", id)

    fun pictures(): Set<String> =
        listOf("poster_file", "backdrop_file")
            .flatMap { column -> db.query("SELECT $column FROM item WHERE $column IS NOT NULL") { it.getText(0) } }
            .toSet()

    fun forgetPicture(name: String) {
        db.execute("UPDATE item SET poster_file = NULL, enrich_tries = 0 WHERE poster_file = ?", name)
        db.execute("UPDATE item SET backdrop_file = NULL WHERE backdrop_file = ?", name)
    }

    fun toggleFavorite(id: String): Item? {
        val item = get(id) ?: return null
        val at = now()
        db.execute("UPDATE item SET favorite = ?, updated_at = ? WHERE id = ?", !item.favorite, at, id)
        return item.copy(draft = item.draft.copy(favorite = !item.favorite), updatedAt = at)
    }

    /** Removes a title and hands it back, for [restore]. */
    fun delete(id: String): Item? = get(id)?.also { db.execute("DELETE FROM item WHERE id = ?", id) }

    /** Puts a deleted title back as it was, unless it has been added again since. */
    fun restore(item: Item): SaveResult = twin(item.draft)?.let(SaveResult::Duplicate) ?: insert(item)

    fun list(
        query: LibraryQuery,
        limit: Int,
        offset: Int = 0,
    ): List<Item> {
        val (where, args) = where(query)
        // What is only begun comes after what is finished, however the rest is sorted.
        val last = if (query.begun) "status = '${Status.WATCHING.wire}', " else ""
        val sql = "SELECT $COLUMNS FROM item WHERE $where ORDER BY $last${query.sort.order()} LIMIT ? OFFSET ?"
        return db.query(sql, *args, limit, offset, row = ::read)
    }

    fun count(query: LibraryQuery): Int {
        val (where, args) = where(query)
        return db.query("SELECT count(*) FROM item WHERE $where", *args) { it.getLong(0).toInt() }.single()
    }

    private fun refusal(
        draft: ItemDraft,
        except: String? = null,
    ): SaveResult? {
        val problems = draft.problems()
        if (problems.isNotEmpty()) return SaveResult.Invalid(problems)
        return twin(draft, except)?.let(SaveResult::Duplicate)
    }

    /** The saved title this draft would be a second copy of, by the rules of the unique indexes. */
    fun twin(
        draft: ItemDraft,
        except: String? = null,
    ): Item? {
        val others = "SELECT $COLUMNS FROM item WHERE id IS NOT ? AND media_type = ?"
        val found =
            if (draft.tmdbId != null) {
                db.query("$others AND tmdb_id = ?", except, draft.mediaType.wire, draft.tmdbId, row = ::read)
            } else {
                db.query(
                    "$others AND tmdb_id IS NULL AND title_key = ? AND year IS ?",
                    except,
                    draft.mediaType.wire,
                    draft.title.lowercase(),
                    draft.year,
                    row = ::read,
                )
            }
        return found.firstOrNull()
    }

    private fun insert(item: Item): SaveResult {
        write("INSERT INTO item ($WRITTEN, id) VALUES ($MARKS, ?)", item, item.id)
        return SaveResult.Saved(item)
    }

    // Runs [sql] with the values of [WRITTEN], in order, then [last].
    private fun write(
        sql: String,
        item: Item,
        last: String,
    ) {
        val d = item.draft
        db.execute(
            sql,
            d.title,
            d.title.lowercase(),
            fold(d.title),
            fold(listOf(d.title, d.year?.toString().orEmpty(), d.genres.joinToString(" "), d.notes.orEmpty()).joinToString("\n")),
            d.mediaType.wire,
            d.status.wire,
            d.favorite,
            JsonArray(d.genres.map(::JsonPrimitive)).toString(),
            d.notes,
            d.description,
            d.year,
            d.endYear,
            d.running,
            d.tmdbId,
            d.runtime,
            d.coverUrl,
            item.needsEnrich,
            item.createdAt,
            item.updatedAt,
            item.poster,
            item.backdrop,
            d.tvmazeId,
            d.malId,
            JsonArray(d.seasons.map(::JsonPrimitive)).toString(),
            JsonArray(item.watches.map(::JsonPrimitive)).toString(),
            last,
        )
    }

    private fun where(query: LibraryQuery): Pair<String, Array<Any>> {
        val conditions = mutableListOf("media_type = ?")
        val args = mutableListOf<Any>(query.mediaType.wire)
        val shelf = if (query.status == null) "status <> ?" else "status = ?"
        args += (query.status ?: Status.WISHLIST).wire
        if (query.begun) {
            // Specials never count.
            conditions +=
                "($shelf OR (status = ? AND EXISTS " +
                "(SELECT 1 FROM episode_watch WHERE episode_watch.item_id = item.id AND season > 0)))"
            args += Status.WATCHING.wire
        } else {
            conditions += shelf
        }
        if (query.favoritesOnly) conditions += "favorite = 1"
        val words = fold(query.search.trim())
        if (words.isNotEmpty()) {
            conditions += "instr(search_text, ?) > 0"
            args += words
        }
        return conditions.joinToString(" AND ") to args.toTypedArray()
    }

    private fun Sort.order() =
        when (this) {
            Sort.RECENT -> "updated_at DESC, title_sort, id"
            Sort.TITLE -> "title_sort, year, id"
            Sort.YEAR -> "year DESC NULLS LAST, title_sort, id"
            Sort.RUNTIME -> "runtime DESC NULLS LAST, title_sort, id"
        }
}

// Reads a row of [COLUMNS]. The database's CHECKs mean the type and status are always known.
private fun read(row: SQLiteStatement) =
    Item(
        id = row.getText(0),
        draft =
            ItemDraft(
                title = row.getText(1),
                mediaType = MediaType.entries.single { it.wire == row.getText(2) },
                status = Status.entries.single { it.wire == row.getText(3) },
                favorite = row.getBoolean(4),
                genres = Json.parseToJsonElement(row.getText(5)).jsonArray.map { it.jsonPrimitive.content },
                notes = row.text(6),
                description = row.text(7),
                year = row.number(8)?.toInt(),
                endYear = row.number(9)?.toInt(),
                running = row.getBoolean(10),
                tmdbId = row.number(11),
                runtime = row.number(12)?.toInt(),
                coverUrl = row.text(13),
                tvmazeId = row.number(19),
                malId = row.number(20),
                seasons = numbers(row.getText(21)).map { it.toInt() },
            ),
        needsEnrich = row.getBoolean(14),
        createdAt = row.getLong(15),
        updatedAt = row.getLong(16),
        poster = row.text(17),
        backdrop = row.text(18),
        watches = numbers(row.getText(22)),
    )

private fun numbers(json: String): List<Long> = Json.parseToJsonElement(json).jsonArray.map { it.jsonPrimitive.long }

private fun SQLiteStatement.text(column: Int): String? = if (isNull(column)) null else getText(column)

private fun SQLiteStatement.number(column: Int): Long? = if (isNull(column)) null else getLong(column)
