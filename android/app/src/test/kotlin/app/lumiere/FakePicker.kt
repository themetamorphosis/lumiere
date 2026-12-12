package app.lumiere

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat

/** The system's file picker, which picks [next] at once; null is a person backing out. */
class FakePicker : ActivityResultRegistryOwner {
    var next: Uri? = null

    /** What each opening of the picker asked for. */
    val asked = mutableListOf<Any?>()

    override val activityResultRegistry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                asked += input
                val picked = next
                val result = if (picked == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
                dispatchResult(requestCode, result, Intent().setData(picked))
            }
        }

    @Composable
    fun Around(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides this, content = content)
    }
}
