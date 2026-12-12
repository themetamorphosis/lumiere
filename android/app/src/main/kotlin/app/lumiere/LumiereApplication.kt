package app.lumiere

import android.app.Application

/** The app process. The graph is made on first use. */
open class LumiereApplication : Application() {
    val graph: AppGraph by lazy { createGraph() }

    open fun createGraph() = AppGraph(this)
}
