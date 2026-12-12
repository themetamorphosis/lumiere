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
        current.update { AssistantState(enabled = it.enabled) }
    }

    private suspend fun run() {
        val sent = history(current.value.turns)
        current.update { it.copy(turns = it.turns + Turn(false, ""), busy = true) }
        var finished = false
        var said: String? = null
        val result =
            api.chat(sent) { event ->
                when (event) {
                    is AssistantEvent.Text -> grow { it.copy(text = it.text + event.text) }

                    is AssistantEvent.ToolRan -> grow { it.copy(cards = it.cards + event.card) }

                    is AssistantEvent.Failed -> said = event.message

                    // Done: the one event left.
                    else -> finished = true
                }
            }
        val why =
            when {
                result is ApiResult.Problem -> result.message
                said != null -> said
                !finished -> "The answer was cut off."
                else -> null
            }
        current.update { it.copy(busy = false, failure = why) }
    }

    // Changes the assistant's turn that is being written, the last one.
    private fun grow(change: (Turn) -> Turn) {
        current.update { it.copy(turns = it.turns.dropLast(1) + change(it.turns.last())) }
    }

    // What the server takes: turns with something to say, the latest 20, starting with a question.
    private fun history(turns: List<Turn>): List<Said> =
        turns
            .filter { it.text.isNotBlank() }
            .map { Said(it.mine, it.text.take(MESSAGE_MAX)) }
            .takeLast(MESSAGES_MAX)
            .dropWhile { !it.mine }
}
