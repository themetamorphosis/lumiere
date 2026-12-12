package app.lumiere

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.lumiere.core.auth.resetToken
import app.lumiere.core.share.shareSlug
import app.lumiere.ui.LumiereApp

class MainActivity : ComponentActivity() {
    private val graph get() = (application as LumiereApplication).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        graph.keepEnriching()
        // A recreated screen has already taken its link.
        if (savedInstanceState == null) open(intent)
        setContent { LumiereApp(graph) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    // A password reset link from the server's email, or a share link from a friend.
    private fun open(intent: Intent) {
        resetToken(intent.dataString)?.let { graph.resetLink.value = it }
        shareSlug(intent.dataString)?.let { graph.shareLink.value = it }
    }
}
