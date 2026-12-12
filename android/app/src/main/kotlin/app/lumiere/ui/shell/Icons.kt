package app.lumiere.ui.shell

import androidx.annotation.DrawableRes
import app.lumiere.R
import app.lumiere.core.nav.Place

/** Each place's icon, outlined and filled (chosen). More has only the one. */
private val PLACE_ICONS =
    mapOf(
        Place.Home to (R.drawable.ic_home to R.drawable.ic_home_fill),
        Place.Library to (R.drawable.ic_video_library to R.drawable.ic_video_library_fill),
        Place.Discover to (R.drawable.ic_explore to R.drawable.ic_explore_fill),
        Place.Social to (R.drawable.ic_group to R.drawable.ic_group_fill),
        Place.Wishlist to (R.drawable.ic_bookmark to R.drawable.ic_bookmark_fill),
        Place.Data to (R.drawable.ic_save to R.drawable.ic_save),
        Place.Share to (R.drawable.ic_share to R.drawable.ic_share),
        Place.Assistant to (R.drawable.ic_auto_awesome to R.drawable.ic_auto_awesome),
        Place.Admin to (R.drawable.ic_shield to R.drawable.ic_shield),
        Place.More to (R.drawable.ic_more_horiz to R.drawable.ic_more_horiz),
    )

@DrawableRes
fun Place.icon(selected: Boolean = false): Int = PLACE_ICONS.getValue(this).let { if (selected) it.second else it.first }
