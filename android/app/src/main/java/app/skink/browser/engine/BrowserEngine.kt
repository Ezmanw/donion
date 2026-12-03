package app.skink.browser.engine

import android.content.Context
import android.util.Log
import app.skink.browser.data.ImportCookie
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class CookieImportResult(val ok: Int, val failed: Int)

/** Owns the GeckoRuntime and the built-in messaging extension used to inject imported cookies. */
class BrowserEngine(private val context: Context) {

    val runtime: GeckoRuntime by lazy {
        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .remoteDebuggingEnabled(false)
            .consoleOutput(false)
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    .antiTracking(ContentBlocking.AntiTracking.DEFAULT)
                    .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
                    .build()
            )
            .build()
        GeckoRuntime.create(context, settings)
    }

    @Volatile private var port: WebExtension.Port? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val json = message as? JSONObject ?: return
            if (json.optString("type") == "setCookiesResult") {
                pending.remove(json.optString("id"))?.complete(json)
            }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            if (this@BrowserEngine.port === port) this@BrowserEngine.port = null
        }
    }

    private val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            port.setDelegate(portDelegate)
            this@BrowserEngine.port = port
        }
    }

    /** Installs assets/messaging as a built-in extension and registers our native-messaging delegate. */
    fun installMessaging() {
        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/messaging/", "messaging@skink.browser")
            .accept(
                { ext -> ext?.setMessageDelegate(messageDelegate, "browser") },
                { err -> Log.e("Skink", "messaging extension failed", err) }
            )
    }

    /** Pushes cookies into Gecko's store in batches; reports progress as (done, total). */
    suspend fun setCookies(cookies: List<ImportCookie>, onProgress: (Int, Int) -> Unit): CookieImportResult {
        var ok = 0
        var failed = 0
        var done = 0
        onProgress(0, cookies.size)
        for (batch in cookies.chunked(100)) {
            val p = awaitPort()
            val id = UUID.randomUUID().toString()
            val deferred = CompletableDeferred<JSONObject>().also { pending[id] = it }
            val arr = JSONArray()
            batch.forEach { c ->
                arr.put(
                    JSONObject().put("host", c.host).put("name", c.name).put("value", c.value)
                        .put("path", c.path).put("secure", c.secure).put("httpOnly", c.httpOnly)
                        .put("sameSite", c.sameSite)
                        .also { o -> c.expiresUnix?.let { o.put("expiresUnix", it) } }
                )
            }
            withContext(Dispatchers.Main) {
                p.postMessage(JSONObject().put("type", "setCookies").put("id", id).put("cookies", arr))
            }
            val reply = try {
                withTimeout(90_000) { deferred.await() }
            } finally {
                pending.remove(id)
            }
            ok += reply.optInt("ok")
            failed += reply.optInt("failed")
            done += batch.size
            onProgress(done, cookies.size)
        }
        return CookieImportResult(ok, failed)
    }

    private suspend fun awaitPort(): WebExtension.Port {
        repeat(75) {
            port?.let { return it }
            delay(200)
        }
        error("The cookie bridge did not start. Restart Skink and try again.")
    }

    fun clearBrowsingData() {
        runtime.storageController.clearData(StorageController.ClearFlags.ALL)
    }
}
