package app.lumiere.ui.account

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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import app.lumiere.core.api.Account
import app.lumiere.ui.theme.lumiere

/** The account's picture in a circle, or the first letter of its name while there is none. */
@Composable
fun Avatar(
    account: Account?,
    picture: ImageBitmap?,
    size: Dp,
) {
    val shown = account?.name ?: account?.email
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.lumiere.glass),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            Image(picture, null, Modifier.size(size).testTag("avatar"), contentScale = ContentScale.Crop)
        } else {
            Text(shown.orEmpty().take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
        }
    }
}
