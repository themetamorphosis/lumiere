package app.lumiere.core.store

import app.lumiere.core.media.Kept

// Anything this old is no use even offline, and searches would pile up.
private const val KEEP_FOR = 30L * 24 * 60 * 60_000

/** The `catalogue_cache` table: answers from the catalogues. */
internal class CacheStore(
    private val db: Db,
) {
    fun get(key: String): Kept? =
        db
            .query("SELECT json, fetched_at FROM catalogue_cache WHERE key = ?", key) { Kept(it.getText(0), it.getLong(1)) }
            .firstOrNull()

    fun put(
        key: String,
        json: String,
        at: Long,
    ) {
        db.execute("DELETE FROM catalogue_cache WHERE fetched_at < ?", at - KEEP_FOR)
        db.execute("INSERT OR REPLACE INTO catalogue_cache (key, json, fetched_at) VALUES (?, ?, ?)", key, json, at)
    }
}
