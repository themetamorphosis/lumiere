package app.lumiere.core.assistant

import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventsTest {
    @Test
    fun textDoneAndErrorAreRead() {
        assertEquals(AssistantEvent.Text("Hello "), assistantEvent("""{"type":"text","text":"Hello "}"""))
        assertEquals(AssistantEvent.Done, assistantEvent("""{"type":"done"}"""))
        assertEquals(
            AssistantEvent.Failed("The AI provider returned 502."),
            assistantEvent("""{"type":"error","message":"The AI provider returned 502."}"""),
        )
        assertEquals(AssistantEvent.Failed("Something went wrong. Please try again."), assistantEvent("""{"type":"error"}"""))
    }

    @Test
    fun anythingElseIsLeftOut() {
        assertNull(assistantEvent("not json"))
        assertNull(assistantEvent("[1]"))
        assertNull(assistantEvent("""{"type":"text"}"""))
        assertNull(assistantEvent("""{"type":"future"}"""))
        assertNull(assistantEvent("""{"nothing":1}"""))
    }

    @Test
    fun aSearchBecomesTitlesToAdd() {
        val event =
            assistantEvent(
                """{"type":"tool","id":"c1","name":"searchMedia","arguments":{"query":"dune"},"result":{"error":null,"results":[
                {"tmdbId":438631,"title":"Dune","year":2021,"posterUrl":"https://i/p.jpg","backdropUrl":"https://i/b.jpg","overview":"Sand.",
                 "mediaType":"movie","genres":["Sci-Fi"],"voteAverage":7.8},
                {"title":"Bare"},
                {"title":"Odd","mediaType":"book"},
                {"year":2000}]}}""",
            ) as AssistantEvent.ToolRan
        assertEquals("c1", event.id)
        val found = event.card as ToolCard.Search
        assertNull(found.error)
        assertEquals(
            listOf(
                CatalogueTitle(438631, "Dune", MediaType.MOVIE, 2021, "https://i/p.jpg", "https://i/b.jpg", "Sand.", listOf("Sci-Fi"), 7.8),
                CatalogueTitle(null, "Bare", MediaType.MOVIE),
                CatalogueTitle(null, "Odd", MediaType.MOVIE),
            ),
            found.titles,
        )
        val tv =
            assistantEvent("""{"type":"tool","id":"c","name":"searchMedia","result":{"results":[{"title":"Andor","mediaType":"tv"}]}}""")
        assertEquals(MediaType.TV, ((tv as AssistantEvent.ToolRan).card as ToolCard.Search).titles.single().mediaType)
    }

    @Test
    fun aFailedSearchKeepsWhatTheToolSaid() {
        val event =
            assistantEvent("""{"type":"tool","id":"c","name":"searchMedia","result":{"results":[],"error":"Failed to search media."}}""")
        assertEquals(ToolCard.Search(emptyList(), "Failed to search media."), (event as AssistantEvent.ToolRan).card)
        val bare = assistantEvent("""{"type":"tool","id":"c","name":"searchMedia"}""")
        assertEquals(ToolCard.Search(emptyList(), null), (bare as AssistantEvent.ToolRan).card)
    }

    @Test
    fun theLibraryReadIsCounted() {
        val event =
            assistantEvent(
                """{"type":"tool","id":"c","name":"getUserLibrary","arguments":{},"result":{"library":[{"title":"A"},{"title":"B"}],"error":null}}""",
            )
        assertEquals(ToolCard.Library(2, null), (event as AssistantEvent.ToolRan).card)
        val none = assistantEvent("""{"type":"tool","id":"c","name":"getUserLibrary"}""")
        assertEquals(ToolCard.Library(0, null), (none as AssistantEvent.ToolRan).card)
    }

    @Test
    fun anAddNamesTheTitleFromTheArgumentsOrTheItem() {
        fun card(json: String) = (assistantEvent(json) as AssistantEvent.ToolRan).card
        assertEquals(
            ToolCard.Added("Arrival", null),
            card(
                """{"type":"tool","id":"c","name":"addToLibrary","arguments":{"title":"Arrival"},"result":{"success":true,"error":null}}""",
            ),
        )
        assertEquals(
            ToolCard.Added("Arrival", "Item already exists in your watchlist"),
            card(
                """{"type":"tool","id":"c","name":"addToLibrary","arguments":{},"result":{"success":false,"item":{"title":"Arrival"},"error":"Item already exists in your watchlist"}}""",
            ),
        )
        assertEquals(
            ToolCard.Added("", null),
            card("""{"type":"tool","id":"c","name":"addToLibrary","result":{"success":true,"item":null}}"""),
        )
        assertEquals(ToolCard.Added("", null), card("""{"type":"tool","id":"c","name":"addToLibrary"}"""))
    }

    @Test
    fun aToolThisAppDoesNotKnowIsStillShown() {
        val event = assistantEvent("""{"type":"tool","id":"c","name":"rateTitle","result":{"error":"Unknown tool: rateTitle"}}""")
        assertEquals(ToolCard.Other("rateTitle", "Unknown tool: rateTitle"), (event as AssistantEvent.ToolRan).card)
        val unnamed = assistantEvent("""{"type":"tool"}""") as AssistantEvent.ToolRan
        assertEquals("", unnamed.id)
        assertEquals(ToolCard.Other("", null), unnamed.card)
    }

    @Test
    fun eachCardHasItsLine() {
        assertEquals("Read your library · 12 titles", ToolCard.Library(12, null).line())
        assertEquals("Read your library · 1 title", ToolCard.Library(1, null).line())
        assertEquals("Failed to fetch user library.", ToolCard.Library(0, "Failed to fetch user library.").line())
        assertEquals("Added Arrival to your library", ToolCard.Added("Arrival", null).line())
        assertEquals("Could not add Arrival: Nope", ToolCard.Added("Arrival", "Nope").line())
        assertNull(ToolCard.Search(emptyList(), null).line())
        assertEquals("Failed to search media.", ToolCard.Search(emptyList(), "Failed to search media.").line())
        assertNull(ToolCard.Other("x", null).line())
        assertEquals("Unknown tool: x", ToolCard.Other("x", "Unknown tool: x").line())
    }
}
