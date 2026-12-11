package app.lumiere.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.media.Catalogue
import app.lumiere.core.media.CatalogueTitle
import app.lumiere.core.media.Fetched
import app.lumiere.core.media.TitleDetails
import app.lumiere.core.model.Status
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.GlassButton
import app.lumiere.ui.common.PrimaryButton
import app.lumiere.ui.common.Scene
import app.lumiere.ui.common.Segments
import app.lumiere.ui.common.rememberPreview
import app.lumiere.ui.item.AboutTitle

/** A title from the catalogue: what it is, who is in it, and a button to keep it. */
@Composable
fun CatalogueSheet(
    title: CatalogueTitle,
    catalogue: Catalogue,
    onAdd: (Status) -> Unit,
    onClose: () -> Unit,
) {
    var status by rememberSaveable { mutableStateOf(Status.WISHLIST) }
    val details by produceState<TitleDetails?>(null, title) {
        val id = title.tmdbId ?: return@produceState
        value = (catalogue.details(id, title.mediaType) as? Fetched.Ok)?.value?.value
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
    ) {
        Scene(title.title) {
            Column(
                Modifier
                    .fillMaxSize()
                    .testTag("catalogue-sheet")
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GlassButton(R.drawable.ic_close, "Close", onClose)
                Artwork(
                    title.title,
                    rememberPreview(title.backdropUrl ?: title.posterUrl),
                    Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(MaterialTheme.shapes.large),
                )
                Text(title.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                val facts =
                    listOfNotNull(
                        title.year?.toString(),
                        title.genres.joinToString(", ").ifEmpty { null },
                        title.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
                    )
                if (facts.isNotEmpty()) {
                    Text(
                        facts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Segments(Status.entries, status, { it.label }, { status = it })
                PrimaryButton(onClick = { onAdd(status) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (status == Status.WISHLIST) "Add to wishlist" else "Add to library")
                }
                title.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                details?.let { AboutTitle(it) }
            }
        }
    }
}
