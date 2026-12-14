import { readFileSync } from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { parseLibraryImport } from "@/lib/libraryImport";

describe("library import", () => {
  it("preserves CSV quotes, multiline notes, editions, statuses and favorites", () => {
    const input = 'Title,Year,Status,Favorite,Notes\r\n"Paris, Texas",1984,watching,yes,"First line\r\n\""Quoted\"" line"\r\nDune,2021,wishlist,false,Later';
    expect(parseLibraryImport(input, "movie", "watched")).toEqual([
      { row: 2, title: "Paris, Texas", entry: {
        title: "Paris, Texas", year: 1984, mediaType: "movie", status: "pending", favorite: true,
        notes: 'First line\r\n"Quoted" line',
      } },
      { row: 4, title: "Dune", entry: {
        title: "Dune", year: 2021, mediaType: "movie", status: "wishlist", favorite: false, notes: "Later",
      } },
    ]);
  });

  it("keeps a row for invalid input and detects all 1,001 records", () => {
    const input = JSON.stringify(Array.from({ length: 1001 }, (_, i) =>
      i === 500 ? { title: "", favorite: true } : { title: `Film ${i}`, tmdbId: i + 1 },
    ));
    const rows = parseLibraryImport(input, "movie", "wishlist");
    expect(rows).toHaveLength(1001);
    expect(rows[500]).toMatchObject({ row: 501, error: expect.any(String) });
    expect(rows[1000]).toMatchObject({ row: 1001, entry: { tmdbId: 1001, status: "wishlist" } });
  });

  it("uses an uploaded CSV header even when it has a single column", () => {
    const rows = parseLibraryImport('Title\n"Paris, Texas"', "movie", "watched", "csv");
    expect(rows).toMatchObject([{ row: 2, title: "Paris, Texas" }]);
    const invalid = parseLibraryImport("Year,Status\n2021,watched", "movie", "watched", "csv");
    expect(invalid).toMatchObject([{ row: 1, error: expect.stringContaining("Title or Name") }]);
  });

  it("keeps dashes in text titles and handles date ranges", () => {
    const rows = parseLibraryImport("X - A Story (1982)\nDark (2017–2020)", "tv", "watched");
    expect(rows[0]).toMatchObject({ title: "X - A Story", entry: { year: 1982 } });
    expect(rows[1]).toMatchObject({ entry: { year: 2017, endYear: 2020 } });
  });

  it("reads a backup made on the phone", () => {
    const file = readFileSync(path.resolve(__dirname, "../fixtures/phone-export.json"), "utf8");
    expect(parseLibraryImport(file, "anime", "wishlist", "json")).toEqual([
      { row: 1, title: "Dark", entry: {
        title: "Dark", mediaType: "tv", status: "pending", favorite: true, year: 2017, endYear: 2020,
        running: false, tmdbId: 70523, genres: ["Drama", "Mystery"], notes: "Season 2 next",
        description: "A child goes missing.", runtime: 53, coverUrl: "https://image.tmdb.org/t/p/w780/dark.jpg",
        tvmazeId: 17861, episodes: [[1, 1, 2, 1765050000000], [1, 2, 1, 1765060000000]],
      } },
      { row: 2, title: "Heat", entry: {
        title: "Heat", mediaType: "movie", status: "watched", favorite: false, running: false, genres: [],
        watchedAt: [1764000000000],
      } },
    ]);
  });

  it("refuses a backup from a newer Lumière rather than reading part of it", () => {
    const file = JSON.stringify({ format: "lumiere-backup", version: 3, items: [{ title: "Heat" }] });
    expect(parseLibraryImport(file, "movie", "watched")).toEqual([
      { row: 1, title: "", error: "This backup was made by a newer Lumière and can't be imported here." },
    ]);
  });

  it("does not take any other object for a list", () => {
    for (const file of ['{"items":[{"title":"Heat"}]}', '{"format":"lumiere-backup","version":1}', "null"]) {
      expect(parseLibraryImport(file, "movie", "watched", "json")).toMatchObject([
        { error: expect.stringContaining("valid array") },
      ]);
    }
  });
});
