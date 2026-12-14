package app.lumiere.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import app.lumiere.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    @Test
    fun theMarkIsALensOfTwoQuarterCircles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mark = context.getDrawable(R.drawable.ic_launcher_foreground)!!
        val picture = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888)
        mark.setBounds(0, 0, 108, 108)
        mark.draw(Canvas(picture))
        // Filled through the middle, open at the two corners the quarters leave.
        assertNotEquals(0, picture.getPixel(45, 45))
        assertNotEquals(0, picture.getPixel(63, 63))
        assertEquals(0, picture.getPixel(72, 34))
        assertEquals(0, picture.getPixel(34, 74))
    }
}
