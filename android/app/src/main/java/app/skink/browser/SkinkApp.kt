package app.skink.browser

import android.app.Application
import app.skink.browser.engine.BrowserEngine

class SkinkApp : Application() {
    /** One GeckoRuntime per process (GeckoView requirement). Created lazily on the main thread. */
    val engine: BrowserEngine by lazy { BrowserEngine(this) }
}
