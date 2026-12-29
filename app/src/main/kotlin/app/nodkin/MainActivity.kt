package app.nodkin

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.nodkin.ui.NodkinUi

class MainActivity : ComponentActivity() {
    private var shared by mutableStateOf<Uri?>(null)
    private var asked by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = SystemBarStyle.dark(getColor(R.color.ground))
        enableEdgeToEdge(statusBarStyle = dark, navigationBarStyle = dark)
        super.onCreate(savedInstanceState)
        // After a rotation the same intent comes back, so only a fresh start counts.
        if (savedInstanceState == null) {
            shared = sharedFile(intent)
            asked = intent.action
        }
        setContent {
            NodkinUi(shared, onSharedTaken = { shared = null }, asked, onAskedTaken = { asked = null })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedFile(intent)?.let { shared = it }
        asked = intent.action
    }

    private fun sharedFile(intent: Intent): Uri? =
        if (intent.action == Intent.ACTION_SEND) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else null

    companion object {
        /** From the feed notification: show the running feed, or ask how long it really was. */
        const val OPEN_FEED = "app.nodkin.OPEN_FEED"
        const val END_FEED = "app.nodkin.END_FEED"
    }
}
