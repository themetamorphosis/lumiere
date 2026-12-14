package app.lumiere.core.store

import app.lumiere.core.library.Activity
import app.lumiere.core.library.ActivityKind

/** The `activity` table: what happened to which title, and when. */
internal class ActivityStore(
    private val db: Db,
) {
    fun add(
        itemId: String,
        kind: ActivityKind,
        at: Long,
    ) = db.execute("INSERT INTO activity (item_id, kind, at) VALUES (?, ?, ?)", itemId, kind.stored, at)

    /** Takes back one thing: what an unticked episode had added. */
    fun remove(
        itemId: String,
        kind: ActivityKind,
        at: Long,
    ) = db.execute(
        "DELETE FROM activity WHERE id = (SELECT id FROM activity WHERE item_id = ? AND kind = ? AND at = ? LIMIT 1)",
        itemId,
        kind.stored,
        at,
    )

    fun clear() = db.execute("DELETE FROM activity")

    fun recent(limit: Int): List<Activity> =
        db.query("SELECT item_id, kind, at FROM activity ORDER BY at DESC, id DESC LIMIT ?", limit) { row ->
            val stored = row.getText(1)
            Activity(row.getText(0), ActivityKind.entries.single { it.stored == stored }, row.getLong(2))
        }
}
