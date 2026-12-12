package app.lumiere.core.assistant

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.Said
import app.lumiere.core.api.assistantEnabled
import app.lumiere.core.api.chat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// The server's caps on what it takes in one question.
private const val MESSAGE_MAX = 4000
private const val MESSAGES_MAX = 20
private const val CUT_OFF = "The answer was cut off."

/** One turn: yours, or the assistant's with the tools it ran. */
data class Turn(
    val mine: Boolean,
    val text: String,
    val cards: List<ToolCard> = emptyList(),
)

/**
 * What the Assistant screen shows. [failure] is why the last answer stopped, with Retry to
 * follow; [enabled] is null until the server has been asked whether it has an assistant.
 */
data class AssistantState(
    val turns: List<Turn> = emptyList(),
    val busy: Boolean = false,
    val failure: String? = null,
    val enabled: Boolean? = null,
    /** Which conversation this is; a new chat is the next number, so a late answer to an old one can be told apart. */
    val chat: Int = 0,
)

/**
 * The conversation with the server's assistant. The server holds no history, so each question
 * sends the conversation so far (the latest 20 turns, each cut to 4000 characters).
 */
class Assistant(
    private val api: LumiereApi,
) {
    private val current = MutableStateFlow(AssistantState())
    val state: StateFlow<AssistantState> = current.asStateFlow()

    /** Asks the server whether it has an assistant. */
    suspend fun check() {
        val answer = api.assistantEnabled()
        if (answer is ApiResult.Ok) current.update { it.copy(enabled = answer.value) }
    }

    /** Asks [question]; null when it was sent, else why not. The answer arrives in [state]. */
    suspend fun ask(question: String): String? {
        if (current.value.busy) return "Wait for the answer first."
        if (question.isBlank()) return "Write a question first."
        if (question.codePointCount(0, question.length) > MESSAGE_MAX) return "A question can be at most $MESSAGE_MAX characters."
        current.update { it.copy(turns = it.turns + Turn(true, question.trim()), failure = null) }
        run()
        return null
    }

    /** Asks again after an answer stopped part-way; what it had said is dropped. */
    suspend fun retry() {
        val now = current.value
        if (now.busy || now.failure == null) return
        current.update { it.copy(turns = it.turns.dropLastWhile { turn -> !turn.mine }, failure = null) }
        run()
    }

    /** Forgets the conversation. */
    fun clear() {
        current.update { AssistantState(enabled = it.enabled, chat = it.chat + 1) }
    }

    private suspend fun run() {
        val sent = history(current.value.turns)
        val chat = current.value.chat
        current.update { it.copy(turns = it.turns + Turn(false, ""), busy = true) }
        var finished = false
        var said: String? = null
        // Until the answer is read to its end, it counts as cut off: so it is if the screen is left meanwhile.
        var why: String? = CUT_OFF
        try {
            val result =
                api.chat(sent) { event ->
                    when (event) {
                        is AssistantEvent.Text -> grow(chat) { it.copy(text = it.text + event.text) }

                        is AssistantEvent.ToolRan -> grow(chat) { it.copy(cards = it.cards + event.card) }

                        is AssistantEvent.Failed -> said = event.message

                        // Done: the one event left.
                        else -> finished = true
                    }
                }
            why =
                when {
                    result is ApiResult.Problem -> result.message
                    said != null -> said
                    !finished -> CUT_OFF
                    else -> null
                }
        } finally {
            finish(chat, why)
        }
    }

    // Ends the answer, unless that chat has been left behind.
    private fun finish(
        chat: Int,
        why: String?,
    ) {
        current.update { if (it.chat == chat) it.copy(busy = false, failure = why) else it }
    }

    // Changes the assistant's turn that is being written, the last one, unless that chat has been left behind.
    private fun grow(
        chat: Int,
        change: (Turn) -> Turn,
    ) {
        current.update { if (it.chat == chat) it.copy(turns = it.turns.dropLast(1) + change(it.turns.last())) else it }
    }

    // What the server takes: turns with something to say, the latest 20, starting with a question.
    private fun history(turns: List<Turn>): List<Said> =
        turns
            .filter { it.text.isNotBlank() }
            .map { Said(it.mine, it.text.take(MESSAGE_MAX)) }
            .takeLast(MESSAGES_MAX)
            .dropWhile { !it.mine }
}
