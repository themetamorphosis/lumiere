package app.lumiere.ui.social

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.core.auth.imageAddress
import app.lumiere.core.social.Person
import app.lumiere.ui.common.rememberPreview
import app.lumiere.ui.theme.lumiere

/** Someone's picture in a circle ([server] says where their image lives), or the first letter of their name while there is none. */
@Composable
fun PersonAvatar(
    person: Person,
    server: String,
    size: Dp = 44.dp,
) {
    val picture = rememberPreview(imageAddress(person.image, server))
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.lumiere.glass),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            Image(picture, null, Modifier.size(size).testTag("person-picture"), contentScale = ContentScale.Crop)
        } else {
            Text(
                person.label
                    .trimStart('@')
                    .take(1)
                    .uppercase(),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** What goes under a name: their handle, when the name is not it. */
fun Person.sub(): String? = handle?.let { "@$it" }?.takeIf { it != label }
