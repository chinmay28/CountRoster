package io.github.chinmay28.countroster

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.util.Log
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.TextUtils
import android.webkit.WebResourceError
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.chinmay28.countroster.bridge.AppModeInfo
import io.github.chinmay28.countroster.bridge.BridgeReply
import io.github.chinmay28.countroster.bridge.BridgeRequest
import io.github.chinmay28.countroster.bridge.NativeBridge
import io.github.chinmay28.countroster.bridge.QuickShortcut
import io.github.chinmay28.countroster.bridge.ShortcutPinner
import io.github.chinmay28.countroster.core.AppConfig
import io.github.chinmay28.countroster.core.AppMode
import io.github.chinmay28.countroster.core.ModeChange
import io.github.chinmay28.countroster.core.ModeStrip
import io.github.chinmay28.countroster.core.ModeSwitch
import io.github.chinmay28.countroster.core.Origin
import io.github.chinmay28.countroster.core.Start
import io.github.chinmay28.countroster.engine.Endpoint
import io.github.chinmay28.countroster.engine.EngineClient
import java.io.File
import kotlin.concurrent.thread

/**
 * The whole UI: a WebView showing the web client, in one of two modes —
 * served by the on-device engine ("Run on this phone"), or by a CountRoster
 * server elsewhere ("Connect to a server", a thin client locked to that
 * server's origin). The page itself names the mode and switches to the other
 * in one tap (Settings → About, over [NativeBridge]); [ModeSwitch] decides what a
 * switch does. A one-line strip above the page does the same job only when
 * the page can't ([ModeStrip]): an older server's client, or no page at all.
 * Everything the browser can't do (save a file, pin a shortcut) goes through
 * [NativeBridge] in either mode; everything else is the PWA, unchanged.
 */
class MainActivity : ComponentActivity(), NativeBridge.Host {

    private lateinit var webView: WebView

    /** For instrumented tests only. */
    internal val webViewForTest: WebView get() = webView
    private lateinit var errorView: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var errorTitle: TextView
    private lateinit var errorDetail: TextView
    private lateinit var stripLabel: TextView
    private lateinit var stripSwitch: TextView
    private lateinit var strip: View

    /** The page on screen asked for the mode, so it shows the controls itself. */
    private var pageShowsMode = false

    /** The page finished loading [ModeStrip.GRACE_MS] ago. */
    private var pageSettled = false
    private val main = Handler(Looper.getMainLooper())
    private val settle = Runnable {
        pageSettled = true
        refreshStrip()
    }
    private val engine by lazy { EngineHost.get(this) }
    private val store by lazy { ModeStore(this) }

    /** The modes as last loaded; changed only by [applyMode]. */
    private var config = AppConfig()

    /** For instrumented tests only. */
    internal val configForTest: AppConfig get() = config

    /** The engine the WebView is pointed at (phone mode). */
    private var endpoint: Endpoint? = null

    /** The server the WebView is pointed at (server mode). */
    private var server: Origin? = null

    /** A path to open once the page is up (a shortcut's quick-log screen). */
    private var pendingPath: String? = null

    /** Where a server page that failed to load was going, for Try again. */
    private var retryPath: String? = null

    /** Set by a mode change: the next page that finishes loading starts a fresh history. */
    private var clearHistoryOnLoad = false

    private var fileChooser: ValueCallback<Array<Uri>>? = null

    private class PendingSave(val id: Int, val file: File)

    private var pendingSave: PendingSave? = null

    private val onNewEngine: (Endpoint) -> Unit = { attach(it) }

    private val openDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            fileChooser?.onReceiveValue(uri?.let { arrayOf(it) })
            fileChooser = null
        }

    private val createDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
            finishSave(it)
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        // Where this launch goes: the first screen on a fresh install, or
        // straight into the mode already chosen. An install that has engine
        // data from before the first screen existed stays on the phone.
        val loaded = store.load()
        when (val start = ModeSwitch.start(loaded, store.hasPhoneData(), store.canRunHere())) {
            Start.Setup -> {
                startActivity(SetupActivity.intent(this))
                finish()
                return
            }
            is Start.Phone -> if (start.remember) store.save(loaded.copy(mode = AppMode.ON_PHONE))
            is Start.Server -> Unit
        }

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        webView = newWebView()
        errorView = buildErrorView()

        content = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.countroster_ink))
            addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(errorView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.strip_bg))
            addView(buildStrip(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        // Edge to edge: keep the strip and the page clear of the status bar,
        // the navigation bar, cutouts, and the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        pendingPath = startPath(intent)
        applyMode(store.load())
        ModeShortcut.requested(intent)?.let(::switchTo)
    }

    /**
     * The fallback strip above the page: where the app is now (tap it to
     * change the server's address, or to see the first screen again) and the
     * one-tap switch to the other mode. In-flow above the web view, never
     * over it, and shown only while [ModeStrip.visible].
     */
    private fun buildStrip(): View {
        val dp = resources.displayMetrics.density
        val pad = (12 * dp).toInt()
        stripLabel = TextView(this).apply {
            setTextColor(ContextCompat.getColor(context, R.color.strip_text))
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            minHeight = (36 * dp).toInt()
            setPadding(pad, 0, pad, 0)
            contentDescription = getString(R.string.strip_change)
            setOnClickListener { startActivity(SetupActivity.intent(this@MainActivity, config.mode)) }
        }
        stripSwitch = TextView(this).apply {
            setTextColor(ContextCompat.getColor(context, R.color.strip_action))
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            gravity = Gravity.CENTER_VERTICAL
            minHeight = (36 * dp).toInt()
            setPadding(pad, 0, pad, 0)
            setOnClickListener { config.mode?.let { switchTo(ModeSwitch.other(it)) } }
        }
        strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(stripLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(stripSwitch, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            // Never push the current mode off the strip entirely.
            stripSwitch.maxWidth = (resources.displayMetrics.widthPixels * 0.6f).toInt()
        }
        return strip
    }

    /** The words for where one tap leads from here, or null with nowhere to go. */
    private fun switchLabel(): String? =
        ModeSwitch.target(config, store.canRunHere())?.let { ModeShortcut.targetLabel(this, it) }

    private fun refreshStrip() {
        stripLabel.text = ModeShortcut.currentLabel(this, config)
        val target = switchLabel()
        stripSwitch.visibility = if (target == null) View.GONE else View.VISIBLE
        if (target != null) stripSwitch.text = target
        val show = ModeStrip.visible(pageShowsMode, errorView.visibility == View.VISIBLE, pageSettled)
        strip.visibility = if (show) View.VISIBLE else View.GONE
    }

    /** A new page is on its way: it has not asked for the mode, and has not settled. */
    private fun pageChanging() {
        main.removeCallbacks(settle)
        pageShowsMode = false
        pageSettled = false
        refreshStrip()
    }

    /**
     * One tap to the other mode (the Settings page, the launcher shortcut, the strip). With no
     * server address yet, the first screen asks for one and nothing changes
     * until it is given; Back comes back here, unchanged.
     */
    internal fun switchTo(target: AppMode) {
        when (ModeSwitch.request(target, config, store.canRunHere())) {
            null -> Unit // already there
            ModeChange.Apply -> {
                val next = config.copy(mode = target)
                store.save(next)
                applyMode(next)
            }
            ModeChange.NeedsAddress -> startActivity(SetupActivity.intent(this, AppMode.REMOTE))
            ModeChange.Unavailable -> Toast.makeText(this, R.string.switch_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Open [next]'s mode. Leaving the phone stops the engine (its data stays
     * where it is); arriving on it starts one. Only the page and the strip
     * change: each mode's own state is untouched.
     */
    private fun applyMode(next: AppConfig) {
        val before = config
        config = next
        refreshStrip()
        ModeShortcut.update(this, next)
        val nextServer = if (next.mode == AppMode.REMOTE) next.origin().getOrNull() else null
        val sameMode = before.mode == next.mode && (next.mode != AppMode.REMOTE || nextServer == server)
        if (sameMode && (endpoint != null || server != null)) return

        // A different dataset: don't carry the old page's path or history across.
        val keepPath = pendingPath
        endpoint = null
        server = null
        errorView.visibility = View.GONE
        retryPath = null
        webView.stopLoading()
        pageChanging()
        // Back must not lead into the other mode's pages: forget them once
        // the new mode's first page is in.
        clearHistoryOnLoad = true
        pendingPath = keepPath
        when (next.mode) {
            AppMode.REMOTE -> {
                engine.stop()
                if (nextServer != null) attachServer(nextServer)
            }
            AppMode.ON_PHONE, null -> connect()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView = WebView(this).apply {
        setBackgroundColor(ContextCompat.getColor(context, R.color.countroster_ink))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        webViewClient = OriginOnlyClient()
        webChromeClient = FileChooserClient()
        addJavascriptInterface(NativeBridge(this@MainActivity), "CountRosterNative")
    }

    /**
     * The WebView's renderer process died — it crashed, or the system took it
     * back for memory. Left unhandled, Android kills the app along with it.
     * Replace the WebView and reopen the screen it was on; the engine (a
     * separate process) or the server, and the session cookie, are unaffected.
     */
    private fun recoverFromRendererLoss(gone: WebView) {
        val path = currentPath() ?: "/"
        content.removeView(gone)
        gone.destroy()
        webView = newWebView()
        content.addView(webView, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        baseUrl()?.let { webView.loadUrl(it + path) }
    }

    override fun onStart() {
        super.onStart()
        engine.addListener(onNewEngine)
        if (config.mode == AppMode.ON_PHONE) connect()
    }

    override fun onResume() {
        super.onResume()
        // Also flips the page's visibilityState, which is what makes the web
        // client refresh after time in the background.
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onStop() {
        engine.removeListener(onNewEngine)
        super.onStop()
    }

    override fun onDestroy() {
        fileChooser?.onReceiveValue(null)
        main.removeCallbacks(settle)
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Back from the first screen with a new choice or a new address.
        if (intent.action == ACTION_MODE_CHANGED) applyMode(store.load())
        ModeShortcut.requested(intent)?.let { switchTo(it); return }
        val path = startPath(intent) ?: return
        val base = baseUrl()
        if (base != null) webView.loadUrl(base + path) else pendingPath = path
    }

    /** Where the page is served from now, or null while nothing is up yet. */
    private fun baseUrl(): String? = endpoint?.baseUrl ?: server?.toString()

    private fun startPath(intent: Intent?): String? =
        intent?.getStringExtra(EXTRA_PATH)?.takeIf(QuickShortcut::isQuickPath)

    private fun connect() {
        engine.whenReady(::attach) { if (config.mode == AppMode.ON_PHONE) showError(it) }
    }

    /** Point the WebView at [ep] — first launch, or a replacement engine. */
    private fun attach(ep: Endpoint) {
        if (config.mode != AppMode.ON_PHONE) return // switched away while it started
        if (ep == endpoint) return
        val path = pendingPath ?: currentPath() ?: "/"
        pendingPath = null
        endpoint = ep
        errorView.visibility = View.GONE
        refreshStrip()
        val cookies = CookieManager.getInstance()
        cookies.setCookie(ep.baseUrl, ep.cookie) {
            cookies.flush()
            if (endpoint == ep) webView.loadUrl(ep.baseUrl + path)
        }
    }

    /** Point the WebView at a server elsewhere. */
    private fun attachServer(origin: Origin) {
        val path = pendingPath ?: "/"
        pendingPath = null
        server = origin
        errorView.visibility = View.GONE
        refreshStrip()
        webView.loadUrl(origin.url(path))
    }

    /** Where the WebView is now on its own origin, so a new engine or WebView reopens the same screen. */
    private fun currentPath(): String? {
        val url = webView.url?.takeIf(::allowed) ?: return null
        val uri = url.toUri()
        val query = uri.encodedQuery?.let { "?$it" } ?: ""
        return (uri.encodedPath ?: "/") + query
    }

    /** Whether [url] is on the origin the WebView is meant to show. */
    private fun allowed(url: String?): Boolean {
        if (url == null) return false
        server?.let { return it.contains(url) }
        val ep = endpoint ?: return url.toUri().host == ENGINE_HOST
        return Origin.of(url) == Origin("http", ENGINE_HOST, ep.port)
    }

    private fun showError(cause: Throwable) {
        errorTitle.setText(R.string.engine_failed)
        // The engine's own last words — what a bug report needs.
        errorDetail.text = generateSequence(cause) { it.cause }.mapNotNull { it.message }.firstOrNull() ?: ""
        errorView.visibility = View.VISIBLE
        refreshStrip()
    }

    private fun showServerError(origin: Origin, detail: String) {
        errorTitle.text = getString(R.string.server_failed, ModeSwitch.serverName(origin))
        errorDetail.text = detail
        errorView.visibility = View.VISIBLE
        refreshStrip()
    }

    private fun retry() {
        val origin = server
        if (origin != null) {
            errorView.visibility = View.GONE
            refreshStrip()
            webView.loadUrl(origin.url(retryPath ?: "/"))
        } else {
            connect()
        }
    }

    private fun buildErrorView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        val pad = (24 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        errorTitle = TextView(context).apply {
            setText(R.string.engine_failed)
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        addView(errorTitle, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        errorDetail = TextView(context).apply {
            setTextColor(Color.LTGRAY)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, pad / 2, 0, pad / 2)
        }
        addView(errorDetail, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(Button(context).apply {
            setText(R.string.retry)
            setOnClickListener { retry() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    /**
     * Keeps the WebView on the page's own origin — the engine's loopback port,
     * or the server's scheme, host and port; any other link opens outside.
     * That is also what keeps the native bridge to CountRoster's own page.
     */
    private inner class OriginOnlyClient : WebViewClient() {
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w("CountRoster", "WebView renderer gone (crashed=${detail.didCrash()}); recreating it")
            if (view === webView) recoverFromRendererLoss(view) else view.destroy()
            return true // handled: don't take the app down with it
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (allowed(url.toString())) return false
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url))
            } catch (_: ActivityNotFoundException) {
                // nothing can open it; stay put
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (view === webView) pageChanging()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (view !== webView) return
            if (clearHistoryOnLoad && allowed(url)) {
                clearHistoryOnLoad = false
                view.clearHistory()
            }
            // A page with the mode controls asks for the mode as it starts
            // (platform.ts); one that hasn't by now never will.
            main.removeCallbacks(settle)
            main.postDelayed(settle, ModeStrip.GRACE_MS)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            val origin = server ?: return
            if (!request.isForMainFrame || view !== webView) return
            // Remember where it was going, so Try again goes there.
            retryPath = request.url.takeIf { origin.contains(it.toString()) }
                ?.let { (it.encodedPath ?: "/") + (it.encodedQuery?.let { q -> "?$q" } ?: "") }
            showServerError(origin, error.description?.toString() ?: "")
        }
    }

    /** `<input type="file">` (restoring a backup, importing transactions). */
    private inner class FileChooserClient : WebChromeClient() {
        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            fileChooser?.onReceiveValue(null)
            fileChooser = callback
            return try {
                // Any type: a .countroster.zip often reports as octet-stream,
                // and a MIME filter would hide it. The server validates.
                openDocument.launch(arrayOf("*/*"))
                true
            } catch (_: ActivityNotFoundException) {
                fileChooser = null
                false
            }
        }
    }

    // --- NativeBridge.Host ---------------------------------------------------

    override fun pinSupported() = ShortcutPinner.isSupported(this)

    override fun saveUrl(request: BridgeRequest) {
        if (!allowed(webView.url)) return reply(request.id, false, "Not available on this page.")
        val ep = endpoint
        val origin = server
        if (ep == null && origin == null) return reply(request.id, false, "The app isn't ready yet.")
        val path = request.string("path")?.takeIf(Origin::isSameOriginPath)
            ?: return reply(request.id, false, "Nothing to save.")
        if (pendingSave != null) return reply(request.id, false, "Another save is in progress.")
        val suggested = request.string("suggestedName") ?: "countroster-backup"
        // The server's page authenticates with whatever cookies it holds; the
        // engine's with its secret.
        val cookies = origin?.let { CookieManager.getInstance().getCookie(it.url(path)) }
        thread(name = "save-url") {
            try {
                val tmp = File.createTempFile("save-", ".tmp", cacheDir)
                val name = when {
                    ep != null -> EngineClient(ep).download(path, tmp)
                    else -> ServerDownload.download(origin!!.url(path), cookies, tmp)
                } ?: suggested
                runOnUiThread {
                    pendingSave = PendingSave(request.id, tmp)
                    try {
                        createDocument.launch(name)
                    } catch (_: ActivityNotFoundException) {
                        pendingSave = null
                        tmp.delete()
                        reply(request.id, false, "No app on this device can save files.")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { reply(request.id, false, e.message ?: "Download failed.") }
            }
        }
    }

    private fun finishSave(uri: Uri?) {
        val save = pendingSave ?: return
        pendingSave = null
        if (uri == null) {
            save.file.delete()
            reply(save.id, true, false) // cancelled
            return
        }
        thread(name = "save-url-write") {
            val result = runCatching {
                val out = contentResolver.openOutputStream(uri) ?: error("Couldn't open the file.")
                out.use { o -> save.file.inputStream().use { it.copyTo(o) } }
            }
            save.file.delete()
            runOnUiThread {
                result.fold(
                    onSuccess = { reply(save.id, true, true) },
                    onFailure = { reply(save.id, false, it.message ?: "Couldn't write the file.") },
                )
            }
        }
    }

    override fun pinShortcut(request: BridgeRequest) {
        if (!allowed(webView.url)) return reply(request.id, false, "Not available on this page.")
        val id = request.string("id") ?: return reply(request.id, false, "No tracker.")
        val pinned = ShortcutPinner.pin(this, id, request.string("name") ?: "", request.string("color") ?: "")
        reply(request.id, true, pinned)
    }

    override fun appMode(request: BridgeRequest) {
        if (!allowed(webView.url)) return reply(request.id, false, "Not available on this page.")
        // Only a client that renders the controls asks, so the strip can go.
        pageShowsMode = true
        refreshStrip()
        reply(request.id, true, AppModeInfo.json(ModeShortcut.currentLabel(this, config), switchLabel()))
    }

    override fun switchMode(request: BridgeRequest) {
        if (!allowed(webView.url)) return reply(request.id, false, "Not available on this page.")
        val mode = config.mode ?: return reply(request.id, false, "Nowhere to switch to.")
        // Answer first: a switch replaces the page that asked.
        reply(request.id, true, true)
        switchTo(ModeSwitch.other(mode))
    }

    override fun openModeSetup(request: BridgeRequest) {
        if (!allowed(webView.url)) return reply(request.id, false, "Not available on this page.")
        reply(request.id, true, true)
        startActivity(SetupActivity.intent(this, config.mode))
    }

    override fun reply(id: Int, ok: Boolean, value: Any?) {
        webView.evaluateJavascript(BridgeReply.script(id, ok, value), null)
    }

    companion object {
        const val EXTRA_PATH = "io.github.chinmay28.countroster.PATH"

        /** From the first screen: the mode or the server address changed. */
        const val ACTION_MODE_CHANGED = "io.github.chinmay28.countroster.MODE_CHANGED"
        private const val ENGINE_HOST = "127.0.0.1"
    }
}
