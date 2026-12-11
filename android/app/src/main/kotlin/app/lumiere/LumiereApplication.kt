package app.lumiere

import android.app.Application

/** The app process. The graph is made on first use. */
class LumiereApplication : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }
}
