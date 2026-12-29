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

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = SystemBarStyle.dark(getColor(R.color.ground))
        enableEdgeToEdge(statusBarStyle = dark, navigationBarStyle = dark)
        super.onCreate(savedInstanceState)
        // After a rotation the same intent comes back, so only a fresh start counts.
        if (savedInstanceState == null) shared = sharedFile(intent)
        setContent { NodkinUi(shared, onSharedTaken = { shared = null }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedFile(intent)?.let { shared = it }
    }

    private fun sharedFile(intent: Intent): Uri? =
        if (intent.action == Intent.ACTION_SEND) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else null
}
