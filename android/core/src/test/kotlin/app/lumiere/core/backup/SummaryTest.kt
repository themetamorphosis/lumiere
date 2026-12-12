package app.lumiere.core.backup

import app.lumiere.core.importer.ImportRow
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the screens say about a backup, a restore or an import. */
class SummaryTest {
    private val item = Item("1", ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED), false, 0, 0)

    @Test
    fun titlesAreCounted() {
        assertEquals("1 title", titles(1))
        assertEquals("0 titles", titles(0))
        assertEquals("12 titles", titles(12))
    }

    @Test
    fun mergingSaysWhatItWillAddChangeAndLeave() {
        val plan = RestorePlan(RestoreCounts(added = 2, overwritten = 1, kept = 4), RestoreCounts())
        assertEquals("2 new · 1 updated from the file · 4 kept as they are", restoreText(plan, RestoreMode.MERGE))
        assertEquals("1 new", restoreText(RestorePlan(RestoreCounts(added = 1), RestoreCounts()), RestoreMode.MERGE))
        assertEquals("Nothing in this file to add.", restoreText(RestorePlan(RestoreCounts(), RestoreCounts()), RestoreMode.MERGE))
    }

    @Test
    fun replacingSaysWhatWillGo() {
        val plan = RestorePlan(RestoreCounts(), RestoreCounts(added = 3, removed = 5))
        assertEquals(
            "Removes 5 titles from this phone, then adds 3 titles from the file.",
            restoreText(plan, RestoreMode.REPLACE),
        )
        val empty = RestorePlan(RestoreCounts(), RestoreCounts(added = 3))
        assertEquals("Your library is empty, so this adds 3 titles.", restoreText(empty, RestoreMode.REPLACE))
    }

    @Test
    fun aFinishedRestoreSaysHowMuchCameBack() {
        assertEquals("Restored 3 titles", restoredText(RestoreCounts(added = 2, overwritten = 1, kept = 9)))
        assertEquals("Everything in that file was already here", restoredText(RestoreCounts(kept = 9)))
    }

    @Test
    fun aFinishedImportSaysWhatBecameOfEveryRow() {
        val results = listOf(SaveResult.Saved(item), SaveResult.Saved(item), SaveResult.Duplicate(item), SaveResult.Missing)
        assertEquals("2 imported · 1 already there · 1 not saved · 3 skipped", importedText(results, skipped = 3))
        assertEquals("1 imported", importedText(listOf(SaveResult.Saved(item)), skipped = 0))
    }

    @Test
    fun eachRowSaysWhatItIsAndThenWhatBecameOfIt() {
        val ready = ImportRow.Ready(1, ItemDraft("Dark", MediaType.TV, Status.WATCHING, favorite = true, year = 2017))
        assertEquals("2017 · TV · Watching · Favourite", rowText(ready, null))
        assertEquals("Movies · Watched", rowText(ImportRow.Ready(2, item.draft), null))
        assertEquals("Movies · Watched · Imported", rowText(ImportRow.Ready(2, item.draft), SaveResult.Saved(item)))
        assertEquals("Movies · Watched · Already there", rowText(ImportRow.Ready(2, item.draft), SaveResult.Duplicate(item)))
        assertEquals("Movies · Watched · Not saved", rowText(ImportRow.Ready(2, item.draft), SaveResult.Missing))
        assertEquals("Skipped: Check the year value.", rowText(ImportRow.Skipped(3, "x", "Check the year value."), null))
    }

    @Test
    fun movingToAnAccountSaysWhatBecameOfTheTitles() {
        assertEquals(
            "248 added · 2 already there",
            movedText(
                app.lumiere.core.library
                    .MoveCounts(248, 2, 0),
            ),
        )
        assertEquals(
            "1 added · 3 not confirmed",
            movedText(
                app.lumiere.core.library
                    .MoveCounts(1, 0, 3),
            ),
        )
        assertEquals(
            "Nothing to move",
            movedText(
                app.lumiere.core.library
                    .MoveCounts(0, 0, 0),
            ),
        )
    }
}
