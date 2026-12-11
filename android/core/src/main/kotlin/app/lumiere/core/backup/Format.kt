package app.lumiere.core.backup

/** What marks a file's JSON as a Lumière library. The web writes and reads the same. */
const val BACKUP_FORMAT = "lumiere-backup"

/** The newest layout this app knows. A file saying more is refused. */
const val BACKUP_VERSION = 1

const val NEWER_BACKUP = "This backup was made by a newer Lumière. Update the app to open it."
