import type { Item } from "@/lib/types";

/** What marks a file's JSON as a Lumière library. The Android app writes and reads the same. */
export const BACKUP_FORMAT = "lumiere-backup";

/** The newest layout this app knows. */
export const BACKUP_VERSION = 2;

/** The `library.json` of a backup. Ids and owners stay behind; they mean nothing elsewhere. */
export function libraryBackup(items: Item[], at: Date): string {
  return JSON.stringify({
    format: BACKUP_FORMAT,
    version: BACKUP_VERSION,
    exportedAt: at.toISOString(),
    app: "web",
    items: items.map((item) => ({
      title: item.title,
      mediaType: item.mediaType,
      status: item.status,
      favorite: item.favorite,
      year: item.year,
      endYear: item.endYear,
      running: item.running,
      tmdbId: item.tmdbId,
      genres: item.genres,
      notes: item.notes,
      description: item.description,
      runtime: item.runtime,
      tvmazeId: item.tvmazeId,
      malId: item.malId,
      seasons: item.seasons,
      watchedAt: item.watchedAt,
      episodes: item.episodes,
      coverUrl: item.coverUrl,
      createdAt: item.createdAt,
      updatedAt: item.updatedAt,
    })),
  });
}

export function backupName(day: Date): string {
  const two = (value: number) => String(value).padStart(2, "0");
  return `lumiere-backup-${day.getFullYear()}-${two(day.getMonth() + 1)}-${two(day.getDate())}.json`;
}
