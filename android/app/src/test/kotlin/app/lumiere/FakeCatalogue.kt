package app.lumiere

import android.graphics.Bitmap
import android.graphics.Color
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okio.Buffer
import org.junit.rules.ExternalResource
import java.io.ByteArrayOutputStream
import java.util.Collections

/** A TMDB on this machine, with a few films, their pages and their pictures. */
class FakeCatalogue : ExternalResource() {
    private val server = MockWebServer()
    val asked: MutableList<HttpUrl> = Collections.synchronizedList(mutableListOf())

    /** Set to answer everything with this status instead. */
    @Volatile
    var failing: Int? = null

    val base: String get() = server.url("/").toString().removeSuffix("/")

    override fun before() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    asked += request.url
                    failing?.let { return MockResponse(code = it, body = "{}") }
                    val path = request.url.encodedPath
                    if (path.startsWith("/img/")) return MockResponse.Builder().body(Buffer().write(picture())).build()
                    return when {
                        path.startsWith("/search/") && request.url.queryParameter("query") == "nothing" -> MockResponse(body = NONE)
                        path == "/movie/949" -> MockResponse(body = HEAT_PAGE)
                        path == "/movie/8" -> MockResponse(body = RONIN_PAGE)
                        else -> MockResponse(body = LIST)
                    }
                }
            }
        server.start()
    }

    override fun after() = server.close()

    private fun picture(): ByteArray {
        val bitmap = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(180, 90, 40)) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private companion object {
        // A bare page: no director, no cast, only a trailer.
        const val RONIN_PAGE = """{"title":"Ronin","videos":{"results":[{"site":"YouTube","key":"r"}]}}"""
        const val NONE = """{"results":[]}"""
        const val LIST =
            """{"results":[{"id":949,"title":"Heat","name":"Heat","release_date":"1995-12-15","poster_path":"/heat.png",
            "overview":"A thief and a detective.","genre_ids":[80],"vote_average":7.9},
            {"id":8,"title":"Ronin","name":"Ronin"}]}"""
        const val HEAT_PAGE =
            """{"title":"Heat","release_date":"1995-12-15","overview":"A thief and a detective.","runtime":170,
            "poster_path":"/heat.png","backdrop_path":"/wide.png","genres":[{"name":"Crime"}],"vote_average":7.9,
            "credits":{"cast":[{"name":"Al Pacino","character":"Vincent Hanna","profile_path":"/al.png"},
            {"name":"Robert De Niro","character":""}],"crew":[{"name":"Michael Mann","job":"Director"}]},
            "videos":{"results":[{"site":"YouTube","type":"Trailer","key":"abc123"}]}}"""
    }
}
