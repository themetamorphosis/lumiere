package app.lumiere.core.store

import androidx.sqlite.SQLiteStatement
import app.lumiere.core.progress.Episode
import app.lumiere.core.progress.EpisodeRef
import app.lumiere.core.progress.Watch

private const val EPISODES = "SELECT item_id, season, number, name, air_date, runtime FROM episode"
private const val WATCHES = "SELECT item_id, season, number, plays, last_at FROM episode_watch"

/** The `episode` table (the catalogue's lists) and `episode_watch` (what was watched). */
internal class EpisodeStore(
    private val db: Db,
) {
    fun list(itemId: String): List<Episode> =
        db.query("$EPISODES WHERE item_id = ? ORDER BY season, number", itemId, row = ::episode).map { it.second }

    fun watches(itemId: String): List<Watch> =
        db.query("$WATCHES WHERE item_id = ? ORDER BY season, number", itemId, row = ::watch).map {
            it.second
        }

    fun lists(): Map<String, List<Episode>> =
        db.query("$EPISODES ORDER BY season, number", row = ::episode).groupBy({
            it.first
        }, { it.second })

    fun allWatches(): Map<String, List<Watch>> =
        db.query("$WATCHES ORDER BY season, number", row = ::watch).groupBy({
            it.first
        }, { it.second })

    fun replaceList(
        itemId: String,
        episodes: List<Episode>,
    ) {
        db.execute("DELETE FROM episode WHERE item_id = ?", itemId)
        episodes.forEach {
            db.execute(
                "INSERT OR REPLACE INTO episode (item_id, season, number, name, air_date, runtime) VALUES (?, ?, ?, ?, ?, ?)",
                itemId,
                it.season,
                it.number,
                it.name,
                it.airDate,
                it.runtime,
            )
        }
    }

    fun put(
        itemId: String,
        watch: Watch,
    ) = db.execute(
        "INSERT OR REPLACE INTO episode_watch (item_id, season, number, plays, last_at) VALUES (?, ?, ?, ?, ?)",
        itemId,
        watch.season,
        watch.number,
        watch.plays,
        watch.lastAt,
    )

    fun remove(
        itemId: String,
        episode: EpisodeRef,
    ) = db.execute("DELETE FROM episode_watch WHERE item_id = ? AND season = ? AND number = ?", itemId, episode.season, episode.number)

    fun replaceWatches(
        itemId: String,
        watches: List<Watch>,
    ) {
        db.execute("DELETE FROM episode_watch WHERE item_id = ?", itemId)
        watches.forEach { put(itemId, it) }
    }

    fun clearWatches() = db.execute("DELETE FROM episode_watch")

    private fun episode(row: SQLiteStatement) =
        row.getText(0) to
            Episode(
                season = row.getLong(1).toInt(),
                number = row.getLong(2).toInt(),
                name = if (row.isNull(3)) null else row.getText(3),
                airDate = if (row.isNull(4)) null else row.getText(4),
                runtime = if (row.isNull(5)) null else row.getLong(5).toInt(),
            )

    private fun watch(row: SQLiteStatement) =
        row.getText(0) to Watch(row.getLong(1).toInt(), row.getLong(2).toInt(), row.getLong(3).toInt(), row.getLong(4))
}
