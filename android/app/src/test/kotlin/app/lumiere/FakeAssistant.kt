package app.lumiere

import mockwebserver3.MockResponse
import org.json.JSONObject
import java.util.Collections

/**
 * The server's assistant, for [FakeLumiere]: it answers each question with the next of [answers] (each a list of
 * `data:` lines), or a short reply when none is left, and keeps what it was sent in [questions].
 */
class FakeAssistant {
    /** Whether the server has an AI key. */
    var enabled = true

    /** What to stream for the next questions, in order. */
    val answers: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())

    /** Each conversation it was sent, as the messages' text. */
    val questions: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())

    /** Replies given instead of streaming, by order of question. */
    var refuse: MockResponse? = null

    fun answer(
        method: String,
        path: String,
        body: String,
    ): MockResponse? =
        when {
            path == "/ai/status" -> FakeLumiere.ok(JSONObject().put("enabled", enabled).toString())
            path == "/ai/chat" && method == "POST" -> chat(body)
            else -> null
        }

    private fun chat(body: String): MockResponse {
        val messages = JSONObject(body).getJSONArray("messages")
        questions += (0 until messages.length()).map { messages.getJSONObject(it).getString("content") }
        refuse?.let { return it }
        val lines = if (answers.isEmpty()) listOf(text("Sure."), DONE) else answers.removeAt(0)
        return MockResponse
            .Builder()
            .addHeader("Content-Type", "text/event-stream")
            .body(lines.joinToString("") { "data: $it\n\n" })
            .build()
    }

    companion object {
        const val DONE = """{"type":"done"}"""

        fun text(piece: String) = JSONObject().put("type", "text").put("text", piece).toString()

        fun search(vararg titles: String) =
            JSONObject()
                .put("type", "tool")
                .put("id", "s1")
                .put("name", "searchMedia")
                .put("arguments", JSONObject().put("query", titles.first()))
                .put(
                    "result",
                    JSONObject().put(
                        "results",
                        org.json.JSONArray(
                            titles.map {
                                JSONObject()
                                    .put("tmdbId", 1)
                                    .put("title", it)
                                    .put("year", 2021)
                                    .put("mediaType", "movie")
                            },
                        ),
                    ),
                ).toString()

        fun library(count: Int) =
            JSONObject()
                .put("type", "tool")
                .put("id", "l1")
                .put("name", "getUserLibrary")
                .put("result", JSONObject().put("library", org.json.JSONArray((1..count).map { JSONObject().put("title", "T$it") })))
                .toString()

        fun added(
            title: String,
            error: String? = null,
        ) = JSONObject()
            .put("type", "tool")
            .put("id", "a1")
            .put("name", "addToLibrary")
            .put("arguments", JSONObject().put("title", title))
            .put("result", JSONObject().put("success", error == null).put("error", error ?: JSONObject.NULL))
            .toString()
    }
}
