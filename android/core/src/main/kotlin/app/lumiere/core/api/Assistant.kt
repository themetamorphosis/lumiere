package app.lumiere.core.api

import app.lumiere.core.assistant.AssistantEvent
import app.lumiere.core.assistant.assistantEvent
import app.lumiere.core.media.field
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/** One turn of a conversation as the server takes it: [mine] is you, else the assistant. */
data class Said(
    val mine: Boolean,
    val text: String,
)

/** Whether this server has an assistant set up (an AI key on the server). */
suspend fun LumiereApi.assistantEnabled(): ApiResult<Boolean> =
    call("GET", "ai/status") {
        it.field("enabled")?.let { v -> v.jsonPrimitive.boolean } ==
            true
    }

/**
 * Sends the conversation and hands each event of the answer to [onEvent] as it streams in. Ok
 * when the stream ends, whether or not it finished: that is for the caller to see in the events.
 */
suspend fun LumiereApi.chat(
    conversation: List<Said>,
    onEvent: (AssistantEvent) -> Unit,
): ApiResult<Unit> {
    val body =
        buildJsonObject {
            put(
                "messages",
                buildJsonArray {
                    conversation.forEach {
                        add(
                            buildJsonObject {
                                put("role", if (it.mine) "user" else "assistant")
                                put("content", it.text)
                            },
                        )
                    }
                },
            )
        }
    return stream("ai/chat", body.toString().toRequestBody(JSON_TYPE)) { line -> assistantEvent(line)?.let(onEvent) }
}
