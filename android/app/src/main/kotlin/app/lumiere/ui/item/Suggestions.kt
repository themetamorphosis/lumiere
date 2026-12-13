package app.lumiere.ui.item

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.Found
import app.lumiere.core.media.ListRequest
import app.lumiere.core.media.Problem
import app.lumiere.core.model.MediaType
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.Panel
import app.lumiere.ui.common.rememberPreview
import kotlinx.coroutines.delay

// Long enough that a word being typed is asked about once.
private const val PAUSE_MS = 400L

/** What the catalogue has by the name being typed. Choosing one saves it. */
@Composable
fun Suggestions(
    catalogue: Catalogue,
    type: MediaType,
    typed: String,
    shown: Int = 5,
    /** Said after a failure, if there is something else to do. */
    fallback: String = " You can still save it now.",
    onPick: (CatalogueTitle) -> Unit,
) {
    val words = typed.trim()
    val answer by produceState<Fetched<Found<List<CatalogueTitle>>>?>(null, type, words) {
        value = null
        if (words.length < 2) return@produceState
        delay(PAUSE_MS)
        value = catalogue.list(ListRequest.Search(type, words))
    }
    when (val found = answer) {
        null -> {}

        is Fetched.Failed -> {
            val still = if (found.problem == Problem.NO_SOURCE) "" else fallback
            Text(
                found.problem.message + still,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }

        // Only an answer is left. (A last "is" branch would leave an unreachable line.)
        else -> {
            val titles = (found as Fetched.Ok).value.value.take(shown)
            if (titles.isNotEmpty()) Panel { titles.forEach { Suggestion(it) { onPick(it) } } }
        }
    }
}

@Composable
private fun Suggestion(
    title: CatalogueTitle,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            title.title,
            rememberPreview(title.posterUrl, 36.dp),
            Modifier.width(36.dp).height(52.dp).clip(MaterialTheme.shapes.extraSmall),
        )
        Text(
            listOfNotNull(title.title, title.year?.toString()).joinToString(" · "),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 14.dp),
        )
    }
}
