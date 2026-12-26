package sleepy.haven.browser.engine.ext

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import sleepy.haven.browser.data.BlockCategory
import sleepy.haven.browser.data.Boost
import sleepy.haven.browser.data.ContentBlocking
import sleepy.haven.browser.data.SiteBoosts
import sleepy.haven.browser.engine.GeckoPage

/**
 * Haven's own extension, built into the app (`assets/extensions/haven-core`).
 *
 * Everything that has to run inside a page goes through it: Boosts and
 * zapping today; reader extraction, page colour and the translation widget
 * next. GeckoView has no way to run script in a page directly, so a built-in
 * extension with a content script is the one channel for all of it.
 *
 * Each page's content script opens a native port named [NATIVE_APP]. The app
 * keeps that port per session and sends commands down it; the page sends its
 * own messages up it (see `content.js` for the list).
 */
object HavenCore {
    const val ID = "haven-core@haven.browser"
    const val NATIVE_APP = "haven"
    private const val LOCATION = "resource://android/assets/extensions/haven-core/"

    @Volatile
    private var extension: WebExtension? = null

    /** Work waiting for the extension to finish installing. */
    private val waiting = CopyOnWriteArrayList<(WebExtension) -> Unit>()

    /** The live port of each page's content script. */
    private val ports = ConcurrentHashMap<GeckoSession, WebExtension.Port>()

    /** True once the extension is installed and pages can reach it. */
    val isReady: Boolean get() = extension != null

    /** Installs (or updates) the built-in extension. Called once, when the runtime starts. */
    fun install(runtime: GeckoRuntime) {
        runtime.webExtensionController.ensureBuiltIn(LOCATION, ID).then<Void>(
            { installed ->
                if (installed != null) {
                    extension = installed
                    waiting.forEach { it(installed) }
                    waiting.clear()
                }
                null
            },
            { null },
        )
    }

    private fun whenReady(action: (WebExtension) -> Unit) {
        val ready = extension
        if (ready != null) action(ready) else waiting.add(action)
    }

    /** Lets [page] talk to the extension. Safe to call before the extension has installed. */
    fun attach(page: GeckoPage, context: Context) {
        val app = context.applicationContext
        whenReady { ext ->
            page.session.webExtensionController.setMessageDelegate(ext, delegate(page, app), NATIVE_APP)
        }
    }

    fun detach(page: GeckoPage) {
        ports.remove(page.session)
        if (zappingSession.value == page.session) zappingSession.value = null
        pendingZap.remove(page.session)
        translateWaiters.remove(page.session)
    }

    private fun delegate(page: GeckoPage, app: Context) = object : WebExtension.MessageDelegate {
        private val session = page.session

        override fun onConnect(port: WebExtension.Port) {
            ports[session] = port
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    val json = message as? JSONObject ?: return
                    handle(page, app, json)
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    ports.remove(session, port)
                }
            })
        }

        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any>? {
            if ((message as? JSONObject)?.optString("type") != "consent.check") return null
            // The top page's site decides, for its frames too.
            val host = android.net.Uri.parse(page.url).host
            return GeckoResult.fromValue(ContentBlocking.settings.value.isOn(BlockCategory.COOKIE_BANNERS, host))
        }
    }

    // The page being zapped, if any: the browser's own bar gets out of the way while it is.
    private val zappingSession = kotlinx.coroutines.flow.MutableStateFlow<GeckoSession?>(null)
    val zapping: kotlinx.coroutines.flow.StateFlow<GeckoSession?> get() = zappingSession

    private fun handle(page: GeckoPage, app: Context, message: JSONObject) {
        val session = page.session
        when (message.optString("type")) {
            "zap.state" -> {
                if (message.optBoolean("active")) {
                    zappingSession.value = session
                } else if (zappingSession.value == session) {
                    zappingSession.value = null
                }
            }
            // The page's theme-color, for the bar. Empty when it has none.
            "theme" -> page.reportThemeColor(parseColor(message.optString("color")))
            // A page started: it gets its site's Boost, if the site has one.
            "hello" -> {
                // A fresh page script: whatever zap was going on in this session is over.
                if (zappingSession.value == session) zappingSession.value = null
                val host = message.optString("host")
                SiteBoosts.ensureLoaded(app)
                SiteBoosts.effectiveFor(host)?.let { send(session, boostMessage(it)) }
                pushZoom(page)
                // A zap asked for before this page's script had connected starts now.
                if (pendingZap.remove(session)) send(session, JSONObject().put("type", "zap.start"))
            }
            "reader.result" -> readerWaiters.remove(message.optString("id"))?.invoke(message.optString("payload"))
            "highlight.result" -> highlightWaiters.remove(message.optString("id"))?.invoke(message.optBoolean("found"))
            "zap.add" -> SiteBoosts.addZapped(app, message.optString("host"), message.optString("selector"))
            "zap.remove" -> SiteBoosts.removeZapped(app, message.optString("host"), message.optString("selector"))
            // Text from the page to translate; the answer goes back by batch number.
            "translate.request" -> {
                val batch = message.optInt("batch")
                val target = message.optString("target").ifEmpty { "en" }
                val array = message.optJSONArray("texts") ?: return
                val texts = List(array.length()) { array.optString(it) }
                PageTranslator.translate(target, texts) { translated ->
                    val reply = JSONObject()
                        .put("type", "translate.result")
                        .put("batch", batch)
                        .put("ok", translated != null)
                        .put("texts", JSONArray(translated ?: texts))
                    mainHandler.post { send(session, reply) }
                }
            }
            "translate.done" -> translateWaiters.remove(session)?.let { done ->
                val ok = message.optBoolean("ok")
                mainHandler.post { done(ok) }
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Who to tell when each page has finished translating. */
    private val translateWaiters = ConcurrentHashMap<GeckoSession, (Boolean) -> Unit>()

    /**
     * Translates the page into [target] (a language code such as "en"). [done]
     * gets true once the text is replaced, false if nothing could be translated.
     */
    fun translate(page: GeckoPage, target: String, done: (Boolean) -> Unit) {
        val session = page.session
        if (ports[session] == null) {
            done(false)
            return
        }
        translateWaiters[session] = done
        send(session, JSONObject().put("type", "translate.start").put("target", target))
    }

    /** Puts a translated page back in its own language. */
    fun restoreTranslation(page: GeckoPage) {
        translateWaiters.remove(page.session)
        send(page.session, JSONObject().put("type", "translate.restore"))
    }

    private fun parseColor(text: String): Int? =
        text.takeIf { it.matches(Regex("^#[0-9a-fA-F]{6}$")) }?.let { android.graphics.Color.parseColor(it) }

    private fun boostMessage(boost: Boost): JSONObject =
        JSONObject().put("type", "boost").put("boost", boost.toWire())

    private fun send(session: GeckoSession, message: JSONObject) {
        runCatching { ports[session]?.postMessage(message) }
    }

    /** Sets the page zoom the app asked for. The page keeps it for the document; new documents ask again. */
    fun pushZoom(page: GeckoPage) {
        send(page.session, JSONObject().put("type", "zoom").put("value", page.zoom.toDouble()))
    }

    private val readerWaiters = ConcurrentHashMap<String, (String?) -> Unit>()
    private val readerIds = java.util.concurrent.atomic.AtomicLong()

    /**
     * The article on the page as the reader's JSON text, or null when the page
     * has none or does not answer in time. The same extraction script as the
     * WebView path, run by the content script.
     */
    suspend fun readerPayload(page: GeckoPage): String? = kotlinx.coroutines.withTimeoutOrNull(READER_TIMEOUT_MS) {
        kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            val id = "r" + readerIds.incrementAndGet()
            readerWaiters[id] = { payload -> if (continuation.isActive) continuation.resume(payload?.takeIf { it.isNotBlank() }) {} }
            continuation.invokeOnCancellation { readerWaiters.remove(id) }
            send(page.session, JSONObject().put("type", "reader.extract").put("id", id))
        }
    }

    private const val READER_TIMEOUT_MS = 4000L

    private val highlightWaiters = ConcurrentHashMap<String, (Boolean) -> Unit>()
    private val highlightIds = java.util.concurrent.atomic.AtomicLong()

    /**
     * Scrolls the page to [text] and highlights it, after [delayMs]. True when the text was
     * found on the page; false when it was not, or the page's script does not answer.
     */
    suspend fun highlight(page: GeckoPage, text: String, anchor: Float, delayMs: Int): Boolean =
        kotlinx.coroutines.withTimeoutOrNull(HIGHLIGHT_TIMEOUT_MS) {
            kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { continuation ->
                val id = "h" + highlightIds.incrementAndGet()
                highlightWaiters[id] = { found -> if (continuation.isActive) continuation.resume(found) {} }
                continuation.invokeOnCancellation { highlightWaiters.remove(id) }
                send(
                    page.session,
                    JSONObject().put("type", "highlight.show").put("id", id).put("text", text)
                        .put("anchor", anchor.toDouble()).put("delay", delayMs),
                )
            }
        } ?: false

    private const val HIGHLIGHT_TIMEOUT_MS = 3000L

    /** Applies the site's current Boost to the open page, live: used while a slider moves. */
    fun pushBoost(page: GeckoPage, host: String) {
        send(page.session, boostMessage(SiteBoosts.effectiveFor(host) ?: Boost()))
    }

    /** The page lets the user tap an element to remove it, until they press Done. */
    fun startZap(page: GeckoPage): Boolean {
        if (!isReady) return false
        if (ports.containsKey(page.session)) {
            send(page.session, JSONObject().put("type", "zap.start"))
        } else {
            // The page's script is not connected (the page loaded before the extension
            // was ready). Reload it; zapping starts as soon as the script says hello.
            pendingZap.add(page.session)
            page.reload()
        }
        return true
    }

    private val pendingZap: MutableSet<GeckoSession> = ConcurrentHashMap.newKeySet()

    fun stopZap(page: GeckoPage) = send(page.session, JSONObject().put("type", "zap.stop"))
}
