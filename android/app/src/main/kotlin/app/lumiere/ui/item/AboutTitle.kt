package app.lumiere.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.R
import app.lumiere.core.media.CastMember
import app.lumiere.core.media.TitleDetails
import app.lumiere.ui.common.Artwork
import app.lumiere.ui.common.SectionTitle
import app.lumiere.ui.common.rememberPreview

/** What the catalogue adds to a title: who made it, who is in it, and its trailer. */
@Composable
fun AboutTitle(
    details: TitleDetails,
    modifier: Modifier = Modifier,
) {
    val links = LocalUriHandler.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (details.directors.isNotEmpty()) {
            Text(
                "Directed by ${details.directors.joinToString(", ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        details.trailerKey?.let { key ->
            OutlinedButton(onClick = { links.openUri("https://www.youtube.com/watch?v=$key") }) {
                Icon(painterResource(R.drawable.ic_play_arrow), null, Modifier.size(18.dp))
                Text("Watch trailer", Modifier.padding(start = 6.dp))
            }
        }
        if (details.cast.isNotEmpty()) {
            SectionTitle("Cast")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(details.cast, contentType = { "person" }) { Person(it) }
            }
        }
    }
}

@Composable
private fun Person(person: CastMember) {
    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(person.name, rememberPreview(person.photoUrl, 72.dp), Modifier.size(72.dp).clip(CircleShape))
        Text(
            person.name,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (person.character.isNotEmpty()) {
            Text(
                person.character,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
