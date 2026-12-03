package app.skink.browser

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import app.skink.browser.ui.SkinkRoot
import app.skink.browser.ui.theme.SkinkTheme

class MainActivity : ComponentActivity() {
    private val vm: BrowserViewModel by viewModels()

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            SkinkTheme(dynamicColor = vm.dynamicColor) {
                SkinkRoot(vm) { pickFile.launch(arrayOf("application/json", "text/html", "text/plain", "*/*")) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.dataString?.let(vm::openExternal)
    }

    override fun onStop() {
        vm.persist()
        super.onStop()
    }
}
