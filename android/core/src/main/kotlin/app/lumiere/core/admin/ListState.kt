package app.lumiere.core.admin

import app.lumiere.core.api.ApiResult

/**
 * What a paged admin list shows: the rows read so far, whether the server has more, and the
 * reason the last read failed, if it did. A failed read keeps the rows already on screen.
 */
data class ListState<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
    val more: Boolean = false,
    val said: String? = null,
    val loaded: Boolean = false,
)

/** Reads the list again from its start; [fetch] reads the page that begins at an offset. */
suspend fun <T> ListState<T>.reload(fetch: suspend (Int) -> ApiResult<Paged<T>>): ListState<T> =
    when (val page = fetch(0)) {
        is ApiResult.Ok -> ListState(page.value.items, page.value.total, page.value.more, null, true)
        else -> copy(said = (page as ApiResult.Problem).message, loaded = true)
    }

/** Reads the page after the rows shown. */
suspend fun <T> ListState<T>.next(fetch: suspend (Int) -> ApiResult<Paged<T>>): ListState<T> {
    if (!more) return this
    return when (val page = fetch(items.size)) {
        is ApiResult.Ok -> ListState(items + page.value.items, page.value.total, page.value.more, null, true)
        else -> copy(said = (page as ApiResult.Problem).message)
    }
}
