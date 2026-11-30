package io.github.chinmay28.countroster

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.chinmay28.countroster.bridge.BridgeReply
import io.github.chinmay28.countroster.bridge.BridgeRequest
import io.github.chinmay28.countroster.bridge.Downloads
import io.github.chinmay28.countroster.bridge.NativeBridge
import io.github.chinmay28.countroster.bridge.QuickShortcut
import io.github.chinmay28.countroster.bridge.ShortcutPinner
import io.github.chinmay28.countroster.core.mode.AppMode
import io.github.chinmay28.countroster.core.mode.ModeSwitch
import io.github.chinmay28.countroster.core.mode.Origin
import java.io.File
import kotlin.concurrent.thread

/**
 * "Connect to a server": the server's own web client in a web view locked to
 * its origin — any other link opens in the browser. A slim native bar above
 * it always names the server and carries the one-tap switch to the phone.
 * What the browser can't do (save a file, pin a shortcut) goes through
 * [NativeBridge], `window.CountRosterNative` in apps/web/src/lib/platform.ts.
 */
class ServerActivity : ComponentActivity(), NativeBridge.Host {

    private lateinit var origin: Origin
    private lateinit var webView: WebView
    private lateinit var root: FrameLayout
    private lateinit var errorView: LinearLayout
    private lateinit var errorDetail: TextView

    /** For instrumented tests only. */
    internal val webViewForTest: WebView get() = webView

    private var fileChooser: ValueCallback<Array<Uri>>? = null

    private class PendingSave(val id: Int, val file: File)

    private var pendingSave: PendingSave? = null

    private val openDocument =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            fileChooser?.onReceiveValue(uri?.let { arrayOf(it) })
            fileChooser = null
        }

    private val createDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { finishSave(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        origin = intent.getStringExtra(EXTRA_ORIGIN)?.let { Origin.parse(it).getOrNull() } ?: run {
            MainActivity.route(this, null)
            finish()
            return
        }

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val ink = ContextCompat.getColor(this, R.color.countroster_ink)
        webView = newWebView()
        errorView = buildErrorView()
        root = FrameLayout(this).apply {
            addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(errorView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ink)
            addView(modeBar(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(root, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        ViewCompat.setOnApplyWindowInsetsListener(page) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(page)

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

        webView.loadUrl(origin.toString() + (startPath(intent) ?: "/"))
    }

    /** The always-visible mode: which server, and the switch to the phone. */
    private fun modeBar(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = dp(12)
        setPadding(pad, dp(4), dp(4), dp(4))
        contentDescription = "Connected to ${origin.display}"
        addView(TextView(context).apply {
            text = "● ${ModeSwitch.badge(countRoster.modes.load())}"
            setTextColor(Color.parseColor("#4ECDC4"))
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            text = ModeSwitch.switchLabel(countRoster.modes.load(), AppMode.SERVER)
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            minHeight = 0
            minimumHeight = 0
            setPadding(pad, dp(6), pad, dp(6))
            setOnClickListener { switchToPhone() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    private fun switchToPhone() {
        startActivity(
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SWITCH_TO_PHONE),
        )
        finish()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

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
        addJavascriptInterface(NativeBridge(this@ServerActivity), "CountRosterNative")
    }

    /** The renderer died (crash, or reclaimed for memory): replace the web view and reopen the page. */
    private fun recoverFromRendererLoss(gone: WebView) {
        val path = currentPath() ?: "/"
        root.removeView(gone)
        gone.destroy()
        webView = newWebView()
        root.addView(webView, 0, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        webView.loadUrl(origin.toString() + path)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        fileChooser?.onReceiveValue(null)
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startPath(intent)?.let { webView.loadUrl(origin.toString() + it) }
    }

    private fun startPath(intent: Intent?): String? =
        intent?.getStringExtra(MainActivity.EXTRA_PATH)?.takeIf(QuickShortcut::isQuickPath)

    private fun currentPath(): String? {
        val url = webView.url ?: return null
        if (!origin.owns(url)) return null
        val uri = Uri.parse(url)
        return (uri.encodedPath ?: "/") + (uri.encodedQuery?.let { "?$it" } ?: "")
    }

    private fun showError(detail: String) {
        errorDetail.text = detail
        errorView.visibility = View.VISIBLE
    }

    private fun buildErrorView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        setBackgroundColor(ContextCompat.getColor(context, R.color.countroster_ink))
        val pad = dp(24)
        setPadding(pad, pad, pad, pad)
        addView(TextView(context).apply {
            text = getString(R.string.server_unreachable, origin.display)
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        errorDetail = TextView(context).apply {
            setTextColor(Color.LTGRAY)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, pad / 2)
        }
        addView(errorDetail, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(Button(context).apply {
            setText(R.string.retry)
            setOnClickListener {
                errorView.visibility = View.GONE
                webView.reload()
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.change_server)
            setTextColor(Color.WHITE)
            isAllCaps = false
            setOnClickListener {
                val state = countRoster.modes.load()
                startActivity(
                    SetupActivity.intent(
                        context,
                        io.github.chinmay28.countroster.core.mode.Destination.Setup(AppMode.SERVER, state.serverAddress, AppMode.SERVER),
                    ),
                )
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    /** Keeps the web view on the server's origin; any other link opens outside. */
    private inner class OriginOnlyClient : WebViewClient() {
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w("CountRoster", "WebView renderer gone (crashed=${detail.didCrash()}); recreating it")
            if (view === webView) recoverFromRendererLoss(view) else view.destroy()
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (origin.owns(url.toString())) return false
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url))
            } catch (_: ActivityNotFoundException) {
                // nothing can open it; stay put
            }
            return true
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) showError(error.description?.toString().orEmpty())
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (origin.owns(url)) errorView.visibility = View.GONE
        }
    }

    /** `<input type="file">` — restoring a backup on the server, importing transactions. */
    private inner class FileChooserClient : WebChromeClient() {
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileChooser?.onReceiveValue(null)
            fileChooser = callback
            return try {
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
        val path = request.string("path") ?: return reply(request.id, false, "Nothing to save.")
        if (pendingSave != null) return reply(request.id, false, "Another save is in progress.")
        val suggested = request.string("suggestedName") ?: "countroster-backup"
        val url = Downloads.sameOriginUrl(origin, path) ?: return reply(request.id, false, "Not a path on this server.")
        thread(name = "save-url") {
            try {
                val tmp = File.createTempFile("save-", ".tmp", cacheDir)
                val name = Downloads.download(url, CookieManager.getInstance().getCookie(url), tmp) ?: suggested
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
            reply(save.id, true, false)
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
        val id = request.string("id") ?: return reply(request.id, false, "No tracker.")
        reply(request.id, true, ShortcutPinner.pin(this, id, request.string("name") ?: "", request.string("color") ?: ""))
    }

    override fun reply(id: Int, ok: Boolean, value: Any?) {
        webView.evaluateJavascript(BridgeReply.script(id, ok, value), null)
    }

    companion object {
        const val EXTRA_ORIGIN = "io.github.chinmay28.countroster.ORIGIN"
    }
}
