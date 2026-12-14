package app.lumiere

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.lumiere.core.dash.dashboard
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.settings.AppMode
import app.lumiere.core.settings.ThemeMode
import app.lumiere.ui.LumiereApp
import app.lumiere.ui.home.statsImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneOffset

/** The whole of Home, on a screen tall enough to hold it, and the picture that is shared. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h2300dp-xhdpi")
class DashboardScreenshotTest {
    @get:Rule
    val ui = createComposeRule()

    private fun stocked(theme: ThemeMode): AppGraph {
        val graph = testGraph(AppMode.Local, theme)
        graph.seed(
            movie("Arrival", 2016).copy(genres = listOf("Science Fiction", "Drama"), runtime = 116),
            movie("Spirited Away", 2001).copy(genres = listOf("Animation", "Fantasy"), runtime = 125, favorite = true),
            movie("Heat", 1995).copy(genres = listOf("Crime", "Drama"), runtime = 170),
            movie("Shōgun", 2024, type = MediaType.TV).copy(genres = listOf("Drama"), runtime = 590, favorite = true),
            movie("Dune: Part Two", 2024).copy(genres = listOf("Science Fiction"), runtime = 166, favorite = true),
            movie("Ronin", 1998, Status.WISHLIST),
            movie("Frieren", 2023, Status.WATCHING, MediaType.ANIME),
            movie("Past Lives", 2023, Status.WATCHING),
        )
        return graph
    }

    @Test
    fun wholeHomeDark() = home("dashboard-dark", stocked(ThemeMode.Dark))

    @Test
    fun wholeHomeLight() = home("dashboard-light", stocked(ThemeMode.Light))

    @Test
    fun oneTitle() {
        val graph = testGraph(AppMode.Local)
        graph.seed(movie("Heat", 1995))
        home("dashboard-one", graph)
    }

    @Test
    fun fiveHundredTitles() {
        val graph = testGraph(AppMode.Local)
        graph.seed(*Array(500) { movie("A rather long title number $it").copy(genres = listOf("Drama"), runtime = 120) })
        home("dashboard-500", graph)
    }

    @Test
    fun sharedPicture() {
        val graph = stocked(ThemeMode.Dark)
        val stats = runBlocking { graph.library.dashboard(System.currentTimeMillis(), ZoneOffset.UTC) }
        val context = ApplicationProvider.getApplicationContext<Context>()
        save("stats-card", statsImage(context, stats))
        save("stats-card-episode", statsImage(context, stats.copy(episodesWatched = 1)))
        save("stats-card-episodes", statsImage(context, stats.copy(episodesWatched = 24)))
    }

    private fun home(
        name: String,
        graph: AppGraph,
    ) {
        ui.setContent { LumiereApp(graph) }
        ui.waitForText("Your numbers")
        ui.mainClock.advanceTimeBy(2_000)
        save(name, ui.onRoot().captureToImage().asAndroidBitmap())
    }

    private fun save(
        name: String,
        picture: Bitmap,
    ) {
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
