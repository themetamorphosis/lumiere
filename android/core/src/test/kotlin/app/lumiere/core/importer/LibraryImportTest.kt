package app.lumiere.core.importer

import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryImportTest {
    private fun parse(
        text: String,
        type: MediaType = MediaType.MOVIE,
        status: Status = Status.WATCHED,
        format: ImportFormat? = null,
    ) = parseLibraryImport(text, type, status, format)

    private fun List<ImportRow>.drafts() = map { (it as ImportRow.Ready).draft }

    private fun List<ImportRow>.reasons() = map { (it as ImportRow.Skipped).reason }

    private fun one(record: String) = parse("[$record]").single()

    private fun draft(record: String) = (one(record) as ImportRow.Ready).draft

    private fun reason(record: String) = (one(record) as ImportRow.Skipped).reason

    private val notAList = "JSON imports need a valid array of titles or records."

    // The four cases of apps/web/__tests__/lib/libraryImport.test.ts, one for one.

    @Test
    fun preservesCsvQuotesMultilineNotesEditionsStatusesAndFavorites() {
        val input =
            "Title,Year,Status,Favorite,Notes\r\n\"Paris, Texas\",1984,watching,yes,\"First line\r\n\"\"Quoted\"\" line\"\r\n" +
                "Dune,2021,wishlist,false,Later"
        assertEquals(
            listOf(
                ImportRow.Ready(
                    2,
                    ItemDraft(
                        "Paris, Texas",
                        MediaType.MOVIE,
                        Status.WATCHING,
                        favorite = true,
                        year = 1984,
                        notes = "First line\r\n\"Quoted\" line",
                    ),
                ),
                ImportRow.Ready(4, ItemDraft("Dune", MediaType.MOVIE, Status.WISHLIST, year = 2021, notes = "Later")),
            ),
            parse(input),
        )
    }

    @Test
    fun keepsARowForInvalidInputAndDetectsAll1001Records() {
        val input =
            (0..1000).joinToString(",", "[", "]") { i ->
                if (i == 500) """{"title":"","favorite":true}""" else """{"title":"Film $i","tmdbId":${i + 1}}"""
            }
        val rows = parse(input, status = Status.WISHLIST)
        assertEquals(1001, rows.size)
        assertEquals(501, rows[500].row)
        assertTrue(rows[500] is ImportRow.Skipped)
        val last = rows[1000] as ImportRow.Ready
        assertEquals(1001, last.row)
        assertEquals(1001L, last.draft.tmdbId)
        assertEquals(Status.WISHLIST, last.draft.status)
    }

    @Test
    fun usesAnUploadedCsvHeaderEvenWhenItHasASingleColumn() {
        val rows = parse("Title\n\"Paris, Texas\"", format = ImportFormat.CSV)
        assertEquals(listOf(2 to "Paris, Texas"), rows.map { it.row to it.title })
        val invalid = parse("Year,Status\n2021,watched", format = ImportFormat.CSV)
        assertEquals(1, invalid.single().row)
        assertTrue(invalid.reasons().single().contains("Title or Name"))
    }

    @Test
    fun keepsDashesInTextTitlesAndHandlesDateRanges() {
        val rows = parse("X - A Story (1982)\nDark (2017–2020)", MediaType.TV)
        assertEquals("X - A Story", rows[0].title)
        assertEquals(1982, rows.drafts()[0].year)
        assertEquals(2017, rows.drafts()[1].year)
        assertEquals(2020, rows.drafts()[1].endYear)
    }

    // Plain lines.

    @Test
    fun nothingGivesNoRows() {
        assertEquals(emptyList<ImportRow>(), parse(""))
        assertEquals(emptyList<ImportRow>(), parse("\uFEFF  \n "))
    }

    @Test
    fun aListLosesItsBulletsAndNumbersButKeepsItsLineNumbers() {
        val rows = parse("\uFEFF- Heat\r\n\r\n* Ronin\r• Alien\n3. Dune\n1984")
        assertEquals(listOf("Heat", "Ronin", "Alien", "Dune", "1984"), rows.map { it.title })
        assertEquals(listOf(1, 3, 4, 5, 6), rows.map { it.row })
        assertNull(rows.drafts()[0].year)
    }

    @Test
    fun aShowStillGoingHasNoEndYear() {
        val drafts = parse("Severance (2022-present)\nOne Piece (1999 — Ongoing)\nX (2001 - running)", MediaType.ANIME).drafts()
        assertEquals(listOf(true, true, true), drafts.map { it.running })
        assertEquals(listOf(null, null, null), drafts.map { it.endYear })
        assertEquals(listOf(2022, 1999, 2001), drafts.map { it.year })
        assertEquals(MediaType.ANIME, drafts[0].mediaType)
    }

    @Test
    fun aTextFileIsReadAsLinesEvenIfItLooksLikeSomethingElse() {
        assertEquals(listOf("[REC] (2007)"), parse("[REC] (2007)", format = ImportFormat.TXT).map { "${it.title} (2007)" })
        assertEquals("Title, with a comma", parse("Title, with a comma", format = ImportFormat.TXT).single().title)
        // A comma alone does not make a CSV: the first line has to name a title column.
        assertEquals("Paris, Texas", parse("Paris, Texas").single().title)
    }

    // JSON.

    @Test
    fun everyFieldIsReadHoweverItsNameIsWritten() {
        val record =
            """{"Name":" Heat ","Media Type":"tv","status":"Watched","favorite":true,"release_year":"1995","end-year":2001,
            "running":"no","TMDB ID":"949","runtime":" 170 ","genres":"Crime; Drama|Noir,, ","notes":"n","description":"d",
            "cover_url":"https://x/p.jpg","somethingElse":1}"""
        assertEquals(
            ItemDraft(
                "Heat",
                MediaType.TV,
                Status.WATCHED,
                favorite = true,
                genres = listOf("Crime", "Drama", "Noir"),
                notes = "n",
                description = "d",
                year = 1995,
                endYear = 2001,
                tmdbId = 949,
                runtime = 170,
                coverUrl = "https://x/p.jpg",
            ),
            draft(record),
        )
    }

    @Test
    fun genresMayBeAList() {
        assertEquals(listOf("Crime", "Drama"), draft("""{"title":"a","genres":["Crime","Drama"]}""").genres)
    }

    @Test
    fun emptyAndNullFieldsCountAsMissing() {
        val record = """{"title":"Heat","year":"","notes":null,"status":null,"genres":""}"""
        assertEquals(ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED), draft(record))
    }

    @Test
    fun aListOfNamesIsReadLikeLines() {
        val rows = parse("""["Heat (1995)", 7, null, ["x"], {"title": 5}]""")
        assertEquals(1995, (rows[0] as ImportRow.Ready).draft.year)
        assertEquals(List(4) { "Provide a title of 1–500 characters." }, rows.drop(1).reasons())
        assertEquals(listOf("", "", "", ""), rows.drop(1).map { it.title })
    }

    @Test
    fun theWordsForAStatus() {
        fun status(word: String) = draft("""{"title":"a","status":"$word"}""")
        assertEquals(Status.WATCHING, status(" Watching ").status)
        assertEquals(Status.WATCHING, status("pending").status)
        assertEquals(Status.WISHLIST, status("wishlist").status)
        // These say whether a show is still going, not where it stands.
        assertEquals(Status.WATCHED to true, status("running").let { it.status to it.running })
        assertEquals(Status.WATCHED to true, status("Ongoing").let { it.status to it.running })
        assertEquals(Status.WATCHED to false, status("ended").let { it.status to it.running })
        assertEquals("Check the status value.", reason("""{"title":"a","status":"seen"}"""))
        assertEquals("Check the status value.", reason("""{"title":"a","status":3}"""))
    }

    @Test
    fun theWordsForYesAndNo() {
        fun favorite(value: String) = draft("""{"title":"a","favorite":$value}""").favorite
        listOf("true", "\"TRUE\"", "\" yes \"", "\"1\"").forEach { assertTrue(it, favorite(it)) }
        listOf("false", "\"false\"", "\"No\"", "\"0\"").forEach { assertEquals(it, false, favorite(it)) }
    }

    @Test
    fun wholeNumbersMayBeWrittenInSeveralWays() {
        assertEquals(1995, draft("""{"title":"a","year":1995.0}""").year)
        assertEquals(1995, draft("""{"title":"a","year":"+1995"}""").year)
        assertEquals(0, draft("""{"title":"a","runtime":0}""").runtime)
    }

    @Test
    fun aValueThatCannotBeSavedSkipsTheRowAndNamesTheField() {
        val long = "x".repeat(2001)
        val bad =
            mapOf(
                "mediaType" to listOf("\"book\"", "1"),
                "favorite" to listOf("\"maybe\"", "1", "[]"),
                "year" to listOf("\"soon\"", "1995.5", "50", "10000", "true", "{}"),
                "endYear" to listOf("1"),
                "running" to listOf("\"perhaps\""),
                "tmdbId" to listOf("0", "-4", "\"1.5\"", "1e40"),
                "genres" to listOf("5", "[1]", "{}"),
                "notes" to listOf("\"${"x".repeat(1001)}\"", "5"),
                "description" to listOf("\"$long\"", "false"),
                "coverUrl" to listOf("5", "{}"),
                "runtime" to listOf("-1", "3000000000", "\"long\""),
            )
        bad.forEach { (field, values) ->
            values.forEach {
                assertEquals("$field $it", "Check the $field value.", reason("""{"title":"a","$field":$it}"""))
            }
        }
        assertEquals("Heat", one("""{"title":" Heat ","year":"soon"}""").title)
    }

    @Test
    fun theLongestTextThatCanBeSavedIsKeptCountingCharactersAsTheServerDoes() {
        val film = "🎬"
        assertEquals(500, draft("""{"title":"${film.repeat(500)}"}""").title.codePointCount(0, 1000))
        assertEquals("Provide a title of 1–500 characters.", reason("""{"title":"${film.repeat(501)}"}"""))
        assertEquals(2000, draft("""{"title":"a","notes":"${film.repeat(1000)}"}""").notes!!.length)
    }

    @Test
    fun brokenOrUnexpectedJsonIsOneErrorForTheWholeFile() {
        listOf("[1,", "{\"title\":\"Heat\"}", "{", "{\"format\":\"something-else\",\"items\":[]}").forEach {
            assertEquals(it, listOf(ImportRow.Skipped(1, "", notAList)), parse(it))
        }
        assertEquals(listOf(notAList), parse("Heat", format = ImportFormat.JSON).reasons())
        assertEquals(listOf(notAList), parse("\"Heat\"", format = ImportFormat.JSON).reasons())
    }

    @Test
    fun aBackupsTitlesCanBeImported() {
        val backup = """{"format":"lumiere-backup","version":1,"items":[{"title":"Heat","poster":"posters/x","createdAt":5}]}"""
        assertEquals(listOf("Heat"), parse(backup).map { it.title })
        // Without a version it is taken to be the first.
        assertEquals(1, parse("""{"format":"lumiere-backup","items":["Heat"]}""").size)
    }

    @Test
    fun aBackupFromANewerAppOrWithoutTitlesIsRefused() {
        assertEquals(
            listOf("This backup was made by a newer Lumière. Update the app to open it."),
            parse("""{"format":"lumiere-backup","version":2,"items":[]}""").reasons(),
        )
        assertEquals(listOf(notAList), parse("""{"format":"lumiere-backup","version":1}""").reasons())
    }

    // CSV.

    @Test
    fun aCsvIsKnownByItsHeader() {
        val rows = parse("Year,\"Name\" \n1995,Heat\n\n,\n")
        assertEquals(listOf(2 to "Heat"), rows.map { it.row to it.title })
    }

    @Test
    fun csvRowsMayEndEitherWayAndHoldLineBreaks() {
        val rows = parse("title,notes\ra,\"1\r2\n3\"\rb,x\r\nc,\"y\" \n")
        assertEquals(listOf(2 to "a", 5 to "b", 6 to "c"), rows.map { it.row to it.title })
        assertEquals("y", rows.drafts()[2].notes)
    }

    @Test
    fun aRowWithTheWrongShapeIsSkipped() {
        val rows = parse("title,year\nHeat\nRon\"in,1998\n\"Alien\"s,1979\nDune,2021\n\"Open,2000")
        assertEquals(
            listOf(
                "Column count does not match the CSV header.",
                "Check the placement of quotation marks.",
                "Check the placement of quotation marks.",
            ),
            rows.take(3).reasons(),
        )
        // A stray quote stays in the title shown; text after a closing quote does not.
        assertEquals(listOf("Heat", "Ron\"in", "Alien"), rows.take(3).map { it.title })
        assertTrue(rows[3] is ImportRow.Ready)
        assertEquals("A quoted field is missing its closing quote.", (rows[4] as ImportRow.Skipped).reason)
    }

    @Test
    fun aBrokenHeaderOrNoneAtAllIsOneError() {
        assertEquals(
            listOf("A quoted field is missing its closing quote."),
            parse("\"title\nHeat", format = ImportFormat.CSV).reasons(),
        )
        assertEquals(
            listOf(ImportRow.Skipped(1, "", "The CSV header needs a Title or Name column.")),
            parse("\"\"", format = ImportFormat.CSV),
        )
    }

    @Test
    fun aCsvMayStopInTheMiddleOfAnything() {
        fun csv(text: String) = parse(text, format = ImportFormat.CSV)
        assertEquals(listOf("Heat"), csv("title\nHeat\r").map { it.title })
        assertEquals(listOf("A quoted field is missing its closing quote."), csv("title\n\"a\r").reasons())
        assertEquals(listOf("Check the placement of quotation marks."), csv("title,year\n\"\" \",1").reasons())
    }

    @Test
    fun aFileNeedNotSayWhatItIs() {
        assertEquals("Heat", parseLibraryImport("Heat", MediaType.MOVIE, Status.WATCHED).single().title)
    }

    @Test
    fun theFormatCanBeToldFromAFilesName() {
        assertEquals(ImportFormat.CSV, ImportFormat.of("My list.CSV"))
        assertEquals(ImportFormat.JSON, ImportFormat.of("library.json"))
        assertEquals(ImportFormat.TXT, ImportFormat.of("films.txt"))
        assertNull(ImportFormat.of("films.pdf"))
        assertNull(ImportFormat.of("csv"))
    }
}
