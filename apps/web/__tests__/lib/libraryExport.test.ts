import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { backupName, libraryBackup } from "@/lib/libraryExport";
import { parseLibraryImport } from "@/lib/libraryImport";
import type { Item } from "@/lib/types";

// The phone's tests read and write these same files (android/core, WebContractTest).
const fixture = (name: string) => readFileSync(path.resolve(__dirname, "../fixtures", name), "utf8");

const items: (Item & { userId?: string })[] = [
  {
    id: "a1", userId: "someone", title: "Dark", mediaType: "tv", status: "pending", favorite: true,
    year: 2017, endYear: 2020, running: false, tmdbId: 70523, genres: ["Drama", "Mystery"],
    notes: "Season 2 next", description: "A child goes missing.", runtime: 53,
    tvmazeId: 17861, episodes: [[1, 1, 2, 1765050000000], [1, 2, 1, 1765060000000]],
    coverUrl: "https://image.tmdb.org/t/p/w780/dark.jpg",
    createdAt: 1765000000000, updatedAt: 1765100000000,
  },
  {
    id: "a2", userId: "someone", title: "Heat", mediaType: "movie", status: "watched", favorite: false,
    watchedAt: [1764000000000], createdAt: 1764000000000, updatedAt: 1764000000000,
  },
];

describe("library export", () => {
  it("writes the backup layout the phone reads, without ids or owners", () => {
    const written = libraryBackup(items, new Date("2026-12-11T10:00:00Z"));
    expect(JSON.parse(written)).toEqual(JSON.parse(fixture("web-export.json")));
    expect(written).not.toContain("someone");
  });

  it("can be imported again", () => {
    const rows = parseLibraryImport(libraryBackup(items, new Date()), "movie", "wishlist");
    expect(rows).toMatchObject([
      { title: "Dark", entry: { mediaType: "tv", status: "pending", tmdbId: 70523 } },
      { title: "Heat", entry: { mediaType: "movie", status: "watched" } },
    ]);
  });

  it("names the file after the day", () => {
    expect(backupName(new Date(2026, 0, 5, 23, 59))).toBe("lumiere-backup-2026-01-05.json");
  });
});
