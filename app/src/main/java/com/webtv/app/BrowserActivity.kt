package com.webtv.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.webkit.JavascriptInterface
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.text.Normalizer
import android.os.Message
import android.webkit.JsResult
import android.webkit.WebResourceResponse
import kotlin.math.abs
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.BaseAdapter
import android.widget.GridView
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Navegador pensado para el control remoto de Google TV.
 *  - Modo "Salto" (por defecto en TV): las flechas saltan de botón en botón y se resalta en naranja.
 *  - Modo "Cursor": ratón virtual (se activa solo al pulsar sobre un reproductor).
 *  - Selector nativo de temporadas y capítulos, botón "Continuar" y "Siguiente capítulo".
 */
class BrowserActivity : AppCompatActivity() {

    private data class Ep(val s: Int, val e: Int, val title: String, val url: String)

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var cursor: CursorView
    private lateinit var toolbar: View
    private lateinit var progress: ProgressBar
    private lateinit var menuFab: TextView
    private lateinit var store: Store

    private lateinit var btnEpisodes: Button
    private lateinit var btnBack: Button
    private lateinit var btnFav: Button
    private lateinit var btnMode: Button
    private lateinit var btnDesktop: Button
    private lateinit var btnAds: Button

    private lateinit var picker: View
    private lateinit var pickerTitle: TextView
    private lateinit var pickerSub: TextView
    private lateinit var seasonBox: View
    private lateinit var seasonGrid: GridView
    private lateinit var episodeGrid: GridView
    private lateinit var headerRow: View
    private lateinit var btnContinue: Button
    private lateinit var btnNextEp: Button
    private var shownSeason = 0
    private var autoScanDone = false
    @Volatile private var pageHost: String? = null
    private var userNavPending = false
    private var allowedSites: MutableSet<String> = mutableSetOf()

    // --- reproductor inteligente
    private val frameScript by lazy { assets.open("tv_frame.js").bufferedReader().use { it.readText() } }
    private var agentOk = false                 // el agente se inyecta también en los iframes
    private var cineOn = false                  // el reproductor ocupa toda la pantalla
    @Volatile private var curKey = ""
    @Volatile private var lastT = 0.0
    @Volatile private var lastD = 0.0
    @Volatile private var lastPlaying = false
    private var infoUntil = 0L
    private var allCache: List<Ep>? = null
    private var probing = false
    private val probedHosts = mutableSetOf<String>()
    private var lastPlayedSynth: String? = null
    private var catalogMode = false                 // lista y reproductores salen de la API de LaMovie
    private var playingEp: Ep? = null
    private var playEmbeds: List<Embed> = emptyList()
    private var embedIdx = 0
    private var readyFor = ""
    private var watchdog = 0
    private var subsOn = false                     // los subtítulos siempre arrancan apagados
    private lateinit var btnSubs: Button
    private var stallSince = 0L
    private var stallToken = 0
    private var stallCount = 0
    private var slowMarked = false
    @Volatile private var forceResume = false
    private val triedIdx = mutableSetOf<Int>()
    @Volatile private var serverOk = false
    @Volatile private var endedFired = false
    private val io = java.util.concurrent.Executors.newFixedThreadPool(2)
    private lateinit var fabEps: TextView
    private var autoNextDlg: AlertDialog? = null
    private var retryUrl: String? = null
    private lateinit var hud: TextView
    private lateinit var btnCine: Button
    private val hideHud = Runnable { if (::hud.isInitialized) hud.visibility = View.GONE }
    private val netCb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post {
                val u = retryUrl ?: return@post
                retryUrl = null
                Toast.makeText(this@BrowserActivity, "🌐 Conexión recuperada: recargando…", Toast.LENGTH_SHORT).show()
                web.loadUrl(u)
            }
        }
    }
    private val loadSeasonRunnable = Runnable { if (pickerOpen && pickerMode == 0) showSeason(shownSeason, true) }

    private val handler = Handler(Looper.getMainLooper())
    private val tvScript by lazy { assets.open("tv_nav.js").bufferedReader().use { it.readText() } }

    private var tv = false
    private var cursorMode = false      // false = modo Salto, true = cursor
    private var cursorAuto = false      // el cursor se activó solo (reproductor)
    private var desktop = false
    private var downTime = 0L
    private var navBusy = false
    private var startUrl = ""
    private var autoMode = false
    private var autoPickerDone = false

    private var pickerOpen = false
    private var pickerMode = 0          // 0 = capítulos, 1 = enlaces
    private val known = LinkedHashMap<String, Ep>()
    private var knownKey = ""
    private var tabSeasons: Set<Int> = emptySet()
    private var seasonNums: List<Int> = emptyList()
    private var shownEps: List<Ep> = emptyList()
    private var linkItems: List<Pair<String, String>> = emptyList()

    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null

    private val desktopUa =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    // ------------------------------------------------------------------ ciclo de vida
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_browser)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        store = Store(this)
        tv = isTv(this)
        desktop = store.desktop(tv)
        startUrl = intent.getStringExtra("url") ?: "about:blank"
        autoMode = intent.getBooleanExtra("auto", false)
        AdBlock.enabled = store.adblock
        AdBlock.custom = store.customBlock
        AdBlock.allow = store.adAllow
        allowedSites = store.allowedSites.toMutableSet()
        Uri.parse(startUrl).host?.let { allowedSites.add(AdBlock.reg(it)) }

        root = findViewById(R.id.root)
        web = findViewById(R.id.web)
        cursor = findViewById(R.id.cursor)
        toolbar = findViewById(R.id.toolbar)
        progress = findViewById(R.id.progress)
        menuFab = findViewById(R.id.menuFab)
        hud = findViewById(R.id.hud)
        fabEps = findViewById(R.id.fabEps)

        loadKnown()
        catalogMode = Catalog.loadSeed(this) && Catalog.slug.isNotEmpty() &&
            (Uri.parse(startUrl).host?.let { AdBlock.sameSite(it, "lamovie.org") } == true) &&
            startUrl.contains(Catalog.slug)
        if (catalogMode) { fillKnownFromCatalog(); store.epTemplate = null }
        setupWebView()
        setupToolbar()
        setupPicker()

        menuFab.visibility = if (tv) View.GONE else View.VISIBLE
        fabEps.visibility = if (tv) View.GONE else View.VISIBLE
        setupFab()
        root.post { cursor.moveTo(root.width / 2f, root.height / 2f) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        val resumeTarget = if (tv && autoMode && store.autoResume) smartTarget()?.first else null
        if (catalogMode && autoMode) {
            // Sin cargar la página del sitio: la lista sale del catálogo y se reproduce directo
            autoPickerDone = true
            autoScanDone = true
            web.loadUrl("about:blank")
            if (resumeTarget != null) {
                Toast.makeText(this, "▶ Reanudando T${resumeTarget.s} · Cap ${resumeTarget.e}…", Toast.LENGTH_LONG).show()
                playEpisode(resumeTarget)
            } else if (store.autoPicker) showEpisodePicker()
            refreshCatalog()
        } else if (resumeTarget != null) {
            autoPickerDone = true
            autoScanDone = true
            Toast.makeText(this, "▶ Reanudando T${resumeTarget.s} · Cap ${resumeTarget.e}…", Toast.LENGTH_LONG).show()
            playEpisode(resumeTarget)
        } else {
            load(startUrl)
            // Con capítulos ya guardados, el selector aparece al instante (sin esperar a la web)
            if (autoMode && store.autoPicker && allEps().isNotEmpty()) {
                autoPickerDone = true
                showEpisodePicker()
            }
        }
        if (tv && !store.tipShown) showTip()
    }

    override fun onStart() {
        super.onStart()
        try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).registerDefaultNetworkCallback(netCb)
        } catch (_: Exception) {}
    }

    override fun onStop() {
        super.onStop()
        try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(netCb)
        } catch (_: Exception) {}
    }

    override fun onPause() { super.onPause(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        root.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    private fun showTip() {
        store.tipShown = true
        AlertDialog.Builder(this)
            .setTitle("Cómo usar el control")
            .setMessage(
                "• Flechas: saltan de botón en botón (se resalta en naranja)\n" +
                    "• OK: abrir / pulsar\n" +
                    "• ↑ al llegar arriba, o mantener Atrás: abre el menú\n" +
                    "• 📺 Capítulos: elige temporada (izquierda) y capítulo (derecha)\n" +
                    "• Al pulsar un reproductor se activa el cursor; Atrás para salir de él"
            )
            .setPositiveButton("Entendido", null)
            .show()
    }

    // ------------------------------------------------------------------ WebView
    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            allowFileAccess = false
            setSupportMultipleWindows(true)   // las ventanas emergentes se interceptan en onCreateWindow
            textZoom = store.textZoom(if (tv) 120 else 100)
        }
        applyUserAgent()
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.setDownloadListener { _, _, _, _, _ ->
            Toast.makeText(this, "🛡 Descarga bloqueada", Toast.LENGTH_SHORT).show()
        }
        web.addJavascriptInterface(TvBridge(), "TVBridge")
        agentOk = try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(web, frameScript, setOf("*"))
                true
            } else false
        } catch (_: Exception) { false }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                val scheme = u.scheme ?: return false
                if (scheme in listOf("about", "data", "blob", "javascript")) return false
                if (scheme != "http" && scheme != "https") {      // intent:, market:, tg: … (los usan los anuncios)
                    AdBlock.noteBlockedNav(u.toString(), u.toString())
                    return true
                }
                if (!req.isForMainFrame || !AdBlock.enabled) return false
                val host = u.host ?: return false
                val cur = pageHost
                if (userNavPending && req.isRedirect) {           // redirección de la página que pediste (cambio de dominio)
                    allowedSites.add(AdBlock.reg(host)); store.allowedSites = allowedSites
                    return false
                }
                val offSite = cur != null && !AdBlock.sameSite(host, cur) && AdBlock.reg(host) !in allowedSites
                if (AdBlock.isBlockedHost(host) || offSite) {
                    AdBlock.noteBlockedNav(host, u.toString())
                    Toast.makeText(this@BrowserActivity, "🛡 Redirección bloqueada: $host", Toast.LENGTH_SHORT).show()
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                if (!AdBlock.enabled || req.isForMainFrame) return null
                return if (AdBlock.shouldBlock(req, pageHost)) AdBlock.empty() else null
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (playingEp == null && url != null && url.startsWith("http")) curKey = progKey(url)
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                view.evaluateJavascript(tvScript, null)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
                pageHost = url?.let { Uri.parse(it).host }
                cineOn = false
                lastPlaying = false; lastT = 0.0; lastD = 0.0
                endedFired = false; serverOk = false
                curKey = playingEp?.let { progKey(it.url) } ?: (url?.let { progKey(it) } ?: "")
                if (cursorMode && cursorAuto) setCursorMode(false)   // página nueva: volver al modo Salto
                updateCursorVisibility()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                userNavPending = false
                pageHost = url?.let { Uri.parse(it).host }
                view.evaluateJavascript(tvScript, null)
                if (!agentOk) view.evaluateJavascript(frameScript, null)
                if (url == "about:blank") view.clearHistory()
                if (playingEp != null && playEmbeds.isNotEmpty() && url != "about:blank") playerPageReady()
                if (playingEp == null && url != null && url.startsWith("http")) {
                    curKey = progKey(url)
                    retryUrl = null
                    store.addRecent(url)
                    store.lastUrl = url
                    markEpisodeIfKnown(url)
                    EpisodeTemplate.parseSE(url)?.let { (se, ee) -> learnFromUrl(url, se, ee); noteSeen(se, ee) }
                    if (autoMode && store.autoPicker && !autoScanDone) {
                        autoScanDone = true
                        if (autoPickerDone) handler.postDelayed({ refreshInBackground(1) }, 1500)
                        else { autoPickerDone = true; handler.postDelayed({ tryAutoPicker(1) }, 1500) }
                    } else if (tv && !pickerOpen && !cursorMode && isWatchUrl(url)) {
                        handler.postDelayed({ watchSetup(url, 1) }, 1500)
                    }
                }
                updateLabels()
            }

            override fun onReceivedHttpError(view: WebView, req: WebResourceRequest, resp: WebResourceResponse) {
                if (!req.isForMainFrame || resp.statusCode != 404) return
                val u = req.url.toString()
                if (lastPlayedSynth?.let { sameUrl(u, it) } == true) {
                    lastPlayedSynth = null
                    Toast.makeText(this@BrowserActivity, "Ese capítulo no existe en el sitio (404)", Toast.LENGTH_LONG).show()
                    handler.postDelayed({ if (web.canGoBack()) web.goBack(); showEpisodePicker(true) }, 1500)
                }
            }

            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (!req.isForMainFrame) return
                retryUrl = req.url.toString()
                val url = TextUtils.htmlEncode(req.url.toString())
                val desc = TextUtils.htmlEncode(err.description?.toString() ?: "")
                val html = "<html><body style='background:#121212;color:#fff;font-family:sans-serif;" +
                    "text-align:center;padding-top:12%'><h1>No se pudo abrir la página</h1>" +
                    "<p style='color:#bbb'>$url</p><p style='color:#bbb'>$desc</p>" +
                    "<p><a style='color:#8ab4f8;font-size:1.6em' href='$url'>Reintentar</a></p></body></html>"
                view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
            }

            override fun onPermissionRequest(request: PermissionRequest) = request.deny()

            override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.confirm(); return true
            }

            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                result.cancel(); return true
            }

            /** Ventanas emergentes: solo se abren (en la misma pestaña) si son del mismo sitio; el resto se bloquea. */
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val temp = WebView(this@BrowserActivity)
                var handled = false
                fun decide(u: Uri?) {
                    if (handled) return
                    handled = true
                    val host = u?.host
                    val cur = pageHost
                    val ok = u != null && (u.scheme == "http" || u.scheme == "https") && host != null &&
                        cur != null && AdBlock.sameSite(host, cur) && !AdBlock.isBlockedHost(host)
                    if (ok) {
                        web.loadUrl(u!!.toString())
                    } else {
                        AdBlock.noteBlockedNav(host ?: "ventana emergente", u?.toString() ?: "")
                        Toast.makeText(this@BrowserActivity, "🛡 Ventana emergente bloqueada", Toast.LENGTH_SHORT).show()
                    }
                    handler.post { temp.stopLoading(); temp.destroy() }
                }
                temp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        decide(r.url); return true
                    }
                    override fun onPageStarted(v: WebView, url: String?, f: Bitmap?) {
                        decide(url?.let { Uri.parse(it) })
                    }
                }
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = temp
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                customView = view
                customCb = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                cursor.bringToFront()
                cursor.moveTo(root.width / 2f, root.height / 2f)
                setFullscreenUi(true)
                updateCursorVisibility()
            }

            override fun onHideCustomView() = hideCustomView()
        }
    }

    private fun applyUserAgent() {
        web.settings.userAgentString = if (desktop) desktopUa else null
    }

    private fun hideCustomView() {
        customView?.let { root.removeView(it) }
        customView = null
        customCb?.onCustomViewHidden()
        customCb = null
        setFullscreenUi(false)
        updateCursorVisibility()
    }

    private fun setFullscreenUi(on: Boolean) {
        if (tv) return
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) c.hide(WindowInsetsCompat.Type.systemBars()) else c.show(WindowInsetsCompat.Type.systemBars())
    }

    // ------------------------------------------------------------------ JavaScript <-> Kotlin
    private fun unwrap(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try {
            val v = JSONTokener(raw).nextValue()
            if (v is String) v else v.toString()
        } catch (_: Exception) { raw }
    }

    /** Llama a window.__tv.<call>; si el script aún no está inyectado, lo inyecta y reintenta una vez. */
    private fun jsCall(call: String, retried: Boolean = false, cb: ((String?) -> Unit)? = null) {
        web.evaluateJavascript("(window.__tv?window.__tv.$call:'__noscript__')") { raw ->
            val s = unwrap(raw)
            if (s == "__noscript__") {
                if (!retried) web.evaluateJavascript(tvScript) { jsCall(call, true, cb) } else cb?.invoke(null)
            } else cb?.invoke(s)
        }
    }

    // ------------------------------------------------------------------ Modo Salto
    private fun navMove(dir: String, repeat: Int) {
        if (navBusy) return
        navBusy = true
        jsCall("move('$dir')") { res ->
            navBusy = false
            val r = try { JSONObject(res ?: "{}").optString("r") } catch (_: Exception) { "" }
            when {
                r == "edge" && dir == "up" && repeat == 0 -> showToolbar()
                r == "empty" -> {
                    Toast.makeText(this, "Esta página no tiene botones: activé el cursor", Toast.LENGTH_LONG).show()
                    setCursorMode(true, auto = true, silent = true)
                }
            }
        }
    }

    private fun navActivate() {
        jsCall("activate()") { res ->
            val o = try { JSONObject(res ?: "{}") } catch (_: Exception) { return@jsCall }
            when (o.optString("r")) {
                "tap" -> {
                    val sc = web.width / o.optDouble("vw", web.width.toDouble())
                    val px = (o.getDouble("x") * sc).toFloat()
                    val py = (o.getDouble("y") * sc).toFloat()
                    tapAt(px, py)
                    if (o.optBoolean("player")) {
                        cursor.moveTo(px, py)
                        setCursorMode(true, auto = true)
                    }
                }
                "none" -> Toast.makeText(this, "Pulsa una flecha para elegir un botón", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setCursorMode(on: Boolean, auto: Boolean = false, silent: Boolean = false) {
        cursorMode = on
        cursorAuto = on && auto
        if (on) jsCall("clear()")
        updateCursorVisibility()
        updateLabels()
        if (!silent) {
            Toast.makeText(
                this,
                if (on) "Modo cursor: flechas mueven el ratón, OK = clic" + (if (auto) " · Atrás para salir" else "")
                else "Modo salto: las flechas saltan de botón en botón",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun updateCursorVisibility() {
        val show = tv && pointerMode() &&
            toolbar.visibility != View.VISIBLE && !pickerOpen
        cursor.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ Barra de herramientas
    private fun setupToolbar() {
        btnEpisodes = findViewById(R.id.btnEpisodes)
        btnBack = findViewById(R.id.btnBack)
        btnFav = findViewById(R.id.btnFav)
        btnMode = findViewById(R.id.btnMode)
        btnDesktop = findViewById(R.id.btnDesktop)
        btnAds = findViewById(R.id.btnAds)
        btnAds.setOnClickListener { hideToolbar(); showAdMenu() }
        btnCine = findViewById(R.id.btnCine)
        btnCine.setOnClickListener { hideToolbar(); setCine(!cineOn) }
        findViewById<Button>(R.id.btnServer).setOnClickListener { hideToolbar(); switchServer() }
        btnSubs = findViewById(R.id.btnSubs)
        btnSubs.setOnClickListener { hideToolbar(); toggleSubs() }
        findViewById<Button>(R.id.btnSearch).setOnClickListener { hideToolbar(); showSearch() }
        findViewById<Button>(R.id.btnRandom).setOnClickListener { hideToolbar(); randomEpisode() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { hideToolbar(); showSettings() }
        findViewById<Button>(R.id.btnDiag).setOnClickListener { hideToolbar(); showDiag() }

        btnEpisodes.setOnClickListener { hideToolbar(); openEpisodes() }
        findViewById<Button>(R.id.btnNext).setOnClickListener { hideToolbar(); playNext() }
        btnBack.setOnClickListener { if (web.canGoBack()) web.goBack(); hideToolbar() }
        findViewById<Button>(R.id.btnForward).setOnClickListener { if (web.canGoForward()) web.goForward(); hideToolbar() }
        findViewById<Button>(R.id.btnLinks).setOnClickListener { hideToolbar(); openLinksPicker() }
        btnMode.setOnClickListener { setCursorMode(!cursorMode); hideToolbar() }
        findViewById<Button>(R.id.btnReload).setOnClickListener { web.reload(); hideToolbar() }
        findViewById<Button>(R.id.btnZoomOut).setOnClickListener { zoomText(-10) }
        findViewById<Button>(R.id.btnZoomIn).setOnClickListener { zoomText(10) }
        btnDesktop.setOnClickListener {
            desktop = !desktop
            store.setDesktop(desktop)
            applyUserAgent()
            web.reload()
            updateLabels()
        }
        btnFav.setOnClickListener {
            val url = web.url
            if (url != null && url.startsWith("http")) {
                val now = store.toggleFav(url)
                Toast.makeText(this, if (now) "Añadido a favoritos ★" else "Quitado de favoritos", Toast.LENGTH_SHORT).show()
                updateLabels()
            }
        }
        findViewById<Button>(R.id.btnPin).setOnClickListener {
            val url = web.url
            if (url != null && url.startsWith("http")) {
                store.startUrl = url
                Toast.makeText(this, "📌 Esta página se abrirá al iniciar la app", Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.btnUrl).setOnClickListener { hideToolbar(); showUrlDialog() }
        findViewById<Button>(R.id.btnHome).setOnClickListener {
            hideToolbar()
            startActivity(Intent(this, HomeActivity::class.java))
        }
        if (!tv) btnMode.visibility = View.GONE
        updateLabels()
    }

    private fun zoomText(delta: Int) {
        val z = (web.settings.textZoom + delta).coerceIn(70, 220)
        web.settings.textZoom = z
        store.setTextZoom(z)
        Toast.makeText(this, "Tamaño del texto: $z%", Toast.LENGTH_SHORT).show()
    }

    private fun updateLabels() {
        val url = web.url ?: ""
        btnFav.text = if (store.isFav(url)) "★ Quitar favorito" else "☆ Añadir favorito"
        btnMode.text = if (cursorMode) "🖱 Modo: Cursor" else "🎯 Modo: Salto"
        btnDesktop.text = if (desktop) "🖥 Escritorio: Sí" else "🖥 Escritorio: No"
        btnSubs.text = if (subsOn) "💬 Subtítulos: SÍ" else "💬 Subtítulos: NO"
        btnCine.text = if (cineOn) "🎬 Salir de cine" else "🎬 Modo cine"
        btnAds.text = if (store.adblock) "🛡 Anuncios: ON (${AdBlock.blockedCount.get()})" else "🛡 Anuncios: OFF"
    }

    private fun showToolbar() {
        if (pickerOpen) return
        toolbar.visibility = View.VISIBLE
        toolbar.bringToFront()
        updateLabels()
        updateCursorVisibility()
        if (tv) btnEpisodes.requestFocus()
    }

    private fun hideToolbar() {
        toolbar.visibility = View.GONE
        updateCursorVisibility()
        if (tv) web.requestFocus()
    }

    private fun toggleToolbar() {
        if (toolbar.visibility == View.VISIBLE) hideToolbar() else showToolbar()
    }

    private fun showUrlDialog() {
        val input = EditText(this).apply {
            setText(web.url ?: "https://")
            setSelectAllOnFocus(true)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Ir a otra página")
            .setView(input)
            .setPositiveButton("Ir") { _, _ -> go(input.text.toString()) }
            .setNegativeButton("Cancelar", null)
            .create()
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_GO) { dialog.dismiss(); go(input.text.toString()); true } else false
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    private fun go(raw: String) {
        val u = normalizeUrl(raw)
        if (u.isNotEmpty()) load(u)
    }

    // ------------------------------------------------------------------ Selector de temporadas / capítulos
    private inner class SeasonAdapter(private val items: List<Int>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tvw = (convertView as? TextView)
                ?: layoutInflater.inflate(R.layout.item_season, parent, false) as TextView
            tvw.text = if (items[position] < 0) "＋" else items[position].toString()
            tvw.isActivated = items[position] == shownSeason
            return tvw
        }
    }

    private inner class EpisodeAdapter(private val eps: List<Ep>) : BaseAdapter() {
        override fun getCount() = eps.size
        override fun getItem(position: Int): Any = eps[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_episode_cell, parent, false)
            val ep = eps[position]
            val numV = v.findViewById<TextView>(R.id.epNum)
            val titleV = v.findViewById<TextView>(R.id.epTitle)
            val markV = v.findViewById<TextView>(R.id.epMark)
            if (ep.e < 0) {                                   // celda "＋ más capítulos"
                numV.text = "＋"
                titleV.text = "Más"
                titleV.visibility = View.VISIBLE
                markV.visibility = View.GONE
                v.alpha = 1f
                v.isActivated = false
                return v
            }
            val last = ep.url == store.lastEpisodeUrl
            val pct = store.pctOf(progKey(ep.url))
            val mark = when {
                pct >= 90 -> "✓"
                last && pct > 0 -> "▶ $pct%"
                last -> "▶"
                pct > 0 -> "$pct%"
                else -> ""
            }
            val noPlayer = mark.isEmpty() && Catalog.noPlayer(ep.url)
            v.alpha = if (noPlayer) 0.5f else 1f
            numV.text = ep.e.toString()
            titleV.text = ep.title
            titleV.visibility = if (ep.title.isBlank()) View.GONE else View.VISIBLE
            markV.text = if (noPlayer) "⚠" else mark
            markV.visibility = if (mark.isEmpty() && !noPlayer) View.GONE else View.VISIBLE
            v.isActivated = last
            return v
        }
    }

    private fun refreshSeasonMarks() {
        val first = seasonGrid.firstVisiblePosition
        for (i in 0 until seasonGrid.childCount) {
            seasonGrid.getChildAt(i).isActivated = seasonNums.getOrNull(first + i) == shownSeason
        }
    }

    private fun setupPicker() {
        picker = findViewById(R.id.picker)
        pickerTitle = findViewById(R.id.pickerTitle)
        pickerSub = findViewById(R.id.pickerSub)
        seasonBox = findViewById(R.id.seasonBox)
        seasonGrid = findViewById(R.id.seasonGrid)
        episodeGrid = findViewById(R.id.episodeGrid)
        headerRow = findViewById(R.id.headerRow)
        btnContinue = findViewById(R.id.btnContinue)
        btnNextEp = findViewById(R.id.btnNextEp)

        seasonGrid.numColumns = resources.getInteger(R.integer.season_columns)
        findViewById<View>(R.id.pickerClose).setOnClickListener { closePickerUser() }

        // Foco explícito entre columnas: ➡ de temporadas va a capítulos y ⬅ vuelve
        seasonGrid.nextFocusRightId = R.id.episodeGrid
        episodeGrid.nextFocusLeftId = R.id.seasonGrid

        seasonGrid.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pickerMode != 0 || pos !in seasonNums.indices) return
                val s = seasonNums[pos]
                if (s < 0) return
                handler.removeCallbacks(loadSeasonRunnable)
                showSeason(s, false)
                // temporada aún sin cargar: se carga sola si el foco se queda ahí un momento
                if (shownEps.isEmpty() && tabSeasons.contains(s)) handler.postDelayed(loadSeasonRunnable, 600)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        seasonGrid.setOnItemClickListener { _, _, pos, _ ->
            if (seasonNums.getOrNull(pos) == -1) {            // ＋ otra temporada
                store.extraSeasons = store.extraSeasons + 1
                invalidateEps()
                showEpisodePicker(true)
                return@setOnItemClickListener
            }
            if (pos in seasonNums.indices) {
                handler.removeCallbacks(loadSeasonRunnable)
                showSeason(seasonNums[pos], true, true)
                if (shownEps.isNotEmpty()) episodeGrid.requestFocus()
            }
        }
        episodeGrid.setOnItemClickListener { _, _, pos, _ ->
            if (pickerMode == 0) shownEps.getOrNull(pos)?.let { if (it.e < 0) extendSeason(it.s) else playEpisode(it) }
            else linkItems.getOrNull(pos)?.let { closePicker(); load(it.second) }
        }
        btnContinue.setOnClickListener {
            val u = (btnContinue.tag as? String) ?: store.lastEpisodeUrl
            if (u != null) {
                val ep = epByUrl(u)
                if (ep != null) playEpisode(ep) else { closePicker(); load(u) }
            }
        }
        findViewById<Button>(R.id.pickRandom).setOnClickListener { randomEpisode() }
        findViewById<Button>(R.id.pickSearch).setOnClickListener { showSearch() }
        btnNextEp.setOnClickListener {
            episodeAfter(store.lastEpisodeUrl)?.let { playEpisode(it) }
        }
    }

    private fun openPickerUi() {
        pickerOpen = true
        updateFabs()
        toolbar.visibility = View.GONE
        web.isFocusable = false              // que el foco no se escape a la web que está detrás
        picker.visibility = View.VISIBLE
        picker.bringToFront()
        updateCursorVisibility()
    }

    private fun closePicker() {
        pickerOpen = false
        updateFabs()
        handler.removeCallbacks(loadSeasonRunnable)
        picker.visibility = View.GONE
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        updateCursorVisibility()
        if (tv) web.requestFocus()
    }

    private fun loadKnown() {
        try {
            val o = JSONObject(store.episodesJson ?: return)
            knownKey = o.optString("key")
            val a = o.getJSONArray("eps")
            for (i in 0 until a.length()) {
                val x = a.getJSONObject(i)
                val ep = Ep(x.getInt("s"), x.getInt("e"), x.optString("t"), x.getString("u"))
                known[ep.url] = ep
            }
        } catch (_: Exception) {}
    }

    private fun saveKnown() {
        val a = JSONArray()
        known.values.forEach { a.put(JSONObject().put("s", it.s).put("e", it.e).put("t", it.title).put("u", it.url)) }
        store.episodesJson = JSONObject().put("key", knownKey).put("eps", a).toString()
    }

    /** Escanea la página actual y mezcla los capítulos encontrados. cb recibe cuántos encontró. */
    private fun scanNow(cb: (Int) -> Unit) {
        jsCall("scan()") { res ->
            val o = try { JSONObject(res ?: "{}") } catch (_: Exception) { JSONObject() }
            val arr = o.optJSONArray("episodes")
            val found = ArrayList<Ep>()
            if (arr != null) for (i in 0 until arr.length()) {
                val x = arr.getJSONObject(i)
                found += Ep(x.getInt("s"), x.getInt("e"), x.optString("t"), x.getString("u"))
            }
            val ta = o.optJSONArray("tabs")
            tabSeasons = if (ta == null) emptySet() else (0 until ta.length()).map { ta.getInt(it) }.toSet()
            if (found.isNotEmpty()) {
                val key = o.optString("key")
                if (key.isNotEmpty() && key != knownKey) { known.clear(); knownKey = key }
                found.forEach { known[it.url] = it }
                saveKnown()
                invalidateEps()
                learnFromKnown()
            }
            if (found.size < 3) maybeProbe()
            cb(found.size)
        }
    }

    private fun tryAutoPicker(n: Int) {
        if (isFinishing || pickerOpen || customView != null) return
        scanNow { count ->
            when {
                count >= 2 || (n >= 2 && allEps().isNotEmpty()) -> showEpisodePicker()
                n < 4 -> handler.postDelayed({ tryAutoPicker(n + 1) }, 1500)
                else -> Toast.makeText(
                    this,
                    if (tv) "Pulsa ↑ arriba o mantén Atrás para abrir el menú" else "Toca 📺 para elegir un capítulo",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showEpisodePicker(keepFocus: Boolean = false) {
        pickerMode = 0
        pickerTitle.text = "📺 Los capítulos"
        seasonBox.visibility = View.VISIBLE
        episodeGrid.numColumns = resources.getInteger(R.integer.ep_columns)
        val real = (allEps().map { it.s } + tabSeasons).toSortedSet().toList()
        if (real.isEmpty()) { openLinksPicker(); return }
        val seasons = if (!catalogMode && store.epTemplate != null) real + (-1) else real
        seasonNums = seasons

        val lastUrl = store.lastEpisodeUrl
        val target = smartTarget()
        if (target != null) {
            val (tep, isNext) = target
            val pct = store.pctOf(progKey(tep.url))
            btnContinue.text = if (isNext) "▶  Siguiente: T${tep.s} · Cap ${tep.e}"
            else "▶  Continuar: T${tep.s} · Cap ${tep.e}" + (if (pct in 1..89) "  ($pct%)" else "")
            btnContinue.tag = tep.url
            btnContinue.visibility = View.VISIBLE
        } else btnContinue.visibility = View.GONE
        val nxt = if (target != null && !target.second) episodeAfter(target.first.url) else null
        if (nxt != null) {
            btnNextEp.text = "⏭  Siguiente: T${nxt.s} · Cap ${nxt.e}"
            btnNextEp.visibility = View.VISIBLE
        } else btnNextEp.visibility = View.GONE
        headerRow.visibility = View.VISIBLE

        var startSeason = seasons.first()
        val fromLast = lastUrl?.let { epByUrl(it) }?.s
        if (fromLast != null && fromLast in seasons) startSeason = fromLast
        if (keepFocus && shownSeason in seasons) startSeason = shownSeason

        shownSeason = startSeason
        seasonGrid.adapter = SeasonAdapter(seasons)
        seasonGrid.setSelection(seasons.indexOf(startSeason))
        showSeason(startSeason, false)
        openPickerUi()
        if (!keepFocus) {
            if (btnContinue.visibility == View.VISIBLE) btnContinue.requestFocus() else seasonGrid.requestFocus()
        }
    }

    private fun showSeason(s: Int, load: Boolean, focusEps: Boolean = false) {
        shownSeason = s
        refreshSeasonMarks()
        val base = allEps().filter { it.s == s }
        val synthetic = !catalogMode && store.epTemplate != null && known.values.none { it.s == s }
        val eps = if (synthetic) base + Ep(s, -1, "", "") else base
        if (eps.isEmpty() && load && tabSeasons.contains(s)) {
            shownEps = emptyList()
            episodeGrid.adapter = EpisodeAdapter(emptyList())
            pickerSub.text = "2) Cargando temporada $s…"
            jsCall("selectSeason($s)") {
                handler.postDelayed({
                    scanNow {
                        if (shownSeason == s && pickerOpen) {
                            showSeason(s, false)
                            if (focusEps && shownEps.isNotEmpty()) episodeGrid.requestFocus()
                        }
                    }
                }, 1200)
            }
            return
        }
        shownEps = eps
        episodeGrid.adapter = EpisodeAdapter(eps)
        val n = eps.count { it.e > 0 }
        pickerSub.text = if (eps.isEmpty()) "Temporada $s — " + (if (tv) "pulsa OK para cargarla" else "toca para cargarla")
        else "2) Temporada $s  ·  $n capítulos — " + (if (tv) "elige uno y pulsa OK" else "toca uno")
    }

    private fun playEpisode(ep: Ep) {
        store.lastEpisodeUrl = ep.url
        store.lastEpisodeLabel = "T${ep.s} · Cap ${ep.e}"
        lastPlayedSynth = if (known.values.none { it.url == ep.url }) ep.url else null
        closePicker()
        Toast.makeText(this, "▶ Temporada ${ep.s} · Capítulo ${ep.e}", Toast.LENGTH_SHORT).show()
        if (Catalog.idOf(ep.url) != null) playCatalogEp(ep) else load(ep.url)
    }

    private fun episodeAfter(url: String?): Ep? {
        if (url == null) return null
        val list = allEps()
        val idx = list.indexOfFirst { sameUrl(it.url, url) }
        return if (idx >= 0) list.getOrNull(idx + 1) else null
    }

    /** Vuelve a escanear la página de la serie sin molestar y refresca el selector si hay novedades. */
    private fun refreshInBackground(n: Int) {
        if (isFinishing) return
        val u = web.url ?: return
        if (!sameUrl(u, startUrl)) return
        val before = known.size
        scanNow { count ->
            if (known.size != before && pickerOpen && pickerMode == 0) showEpisodePicker(true)
            else if (count == 0 && n < 3) handler.postDelayed({ refreshInBackground(n + 1) }, 2000)
        }
    }

    /** En la página de un capítulo: resalta el reproductor para que un solo OK lo inicie. */
    private fun focusPlayer(forUrl: String, n: Int) {
        if (isFinishing || pickerOpen || cursorMode || customView != null) return
        if (web.url != forUrl) return
        jsCall("focusPlayer()") { res ->
            val r = try { JSONObject(res ?: "{}").optString("r") } catch (_: Exception) { "" }
            if (r == "ok") Toast.makeText(this, "Pulsa OK para reproducir", Toast.LENGTH_SHORT).show()
            else if (n < 3) handler.postDelayed({ focusPlayer(forUrl, n + 1) }, 2000)
        }
    }

    private fun openLinksPicker() {
        jsCall("links()") { res ->
            val a = try { JSONArray(res ?: "[]") } catch (_: Exception) { JSONArray() }
            val items = (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("t") to o.getString("u") } }
            if (items.isEmpty()) {
                Toast.makeText(this, "No encontré enlaces en esta página", Toast.LENGTH_SHORT).show()
                return@jsCall
            }
            pickerMode = 1
            linkItems = items
            pickerTitle.text = "📋 Enlaces de esta página"
            seasonBox.visibility = View.GONE
            headerRow.visibility = View.GONE
            pickerSub.text = "Elige un enlace y pulsa OK"
            episodeGrid.numColumns = 1
            episodeGrid.adapter = ArrayAdapter(this, R.layout.item_url, items.map { it.first })
            openPickerUi()
            episodeGrid.requestFocus()
        }
    }

    private fun sameUrl(a: String, b: String) =
        a.substringBefore('#').trimEnd('/') == b.substringBefore('#').trimEnd('/')

    private fun markEpisodeIfKnown(url: String) {
        epByUrl(url)?.let {
            store.lastEpisodeUrl = it.url
            store.lastEpisodeLabel = "T${it.s} · Cap ${it.e}"
        }
    }

    private fun playNext() {
        val cur = playingEp?.url ?: web.url ?: return
        val nxt = nextEpisodeOf(cur)
        if (nxt != null) playEpisode(nxt)
        else Toast.makeText(this, "No sé cuál es el siguiente capítulo. Abre 📺 Capítulos primero.", Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------------ Atrás
    private fun handleBack() {
        when {
            autoNextDlg != null -> autoNextDlg?.dismiss()
            cursorMode && cursorAuto -> setCursorMode(false)
            customView != null -> hideCustomView()
            pickerOpen -> closePickerUser()
            toolbar.visibility == View.VISIBLE -> hideToolbar()
            playingEp != null -> stopPlaying()
            cineOn -> setCine(false)
            web.canGoBack() -> web.goBack()
            else -> finish()
        }
    }

    /** Mantener "Atrás" pulsado abre el menú (el control del Onn no tiene tecla de menú). */
    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (tv && keyCode == KeyEvent.KEYCODE_BACK && !pickerOpen && customView == null) {
            toggleToolbar()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    // ------------------------------------------------------------------ Teclas del control remoto
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!tv) return super.dispatchKeyEvent(e)
        val code = e.keyCode
        val isDown = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        if (pickerOpen) return super.dispatchKeyEvent(e)

        val tbOpen = toolbar.visibility == View.VISIBLE
        if (playerMode() && !tbOpen) return handlePlayerKey(e)

        val mediaKey = code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY ||
            code == KeyEvent.KEYCODE_MEDIA_PAUSE
        if (customView != null && mediaKey) {          // sin agente: play/pausa = tocar el centro
            if (isDown && e.repeatCount == 0) tapAt(root.width / 2f, root.height / 2f)
            return true
        }
        if ((mediaKey || code == KeyEvent.KEYCODE_MENU) && customView == null) {
            if (isDown && e.repeatCount == 0) toggleToolbar()
            return true
        }

        if (tbOpen) {
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) { if (isDown) hideToolbar(); return true }
            if (code == KeyEvent.KEYCODE_DPAD_UP) return true
            return super.dispatchKeyEvent(e)
        }

        return if (pointerMode()) handleCursorKey(e) else handleJumpKey(e)
    }

    private fun handleJumpKey(e: KeyEvent): Boolean {
        val isDown = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> { if (isDown) navMove("up", e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (isDown) navMove("down", e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (isDown) navMove("left", e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (isDown) navMove("right", e.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (isDown && e.repeatCount == 0) navActivate()
                return true
            }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                if (isDown) jsCall("scrollBy(-${(root.height * 0.7).toInt() / 2})"); return true
            }
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (isDown) jsCall("scrollBy(${(root.height * 0.7).toInt() / 2})"); return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    private fun handleCursorKey(e: KeyEvent): Boolean {
        val isDown = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isDown) moveCursor(e.keyCode, e.repeatCount)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (isDown && e.repeatCount == 0) {
                    downTime = SystemClock.uptimeMillis(); cursor.down = true; touch(MotionEvent.ACTION_DOWN)
                } else if (e.action == KeyEvent.ACTION_UP) {
                    cursor.down = false; touch(MotionEvent.ACTION_UP)
                }
                return true
            }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> { if (isDown) wheel(0f, 3f); return true }
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (isDown) wheel(0f, -3f); return true }
        }
        return super.dispatchKeyEvent(e)
    }

    private fun moveCursor(code: Int, repeat: Int) {
        val d = resources.displayMetrics.density
        val step = (9f + minOf(repeat, 30) * 1.1f) * d
        val amount = 0.5f + minOf(repeat, 20) * 0.05f
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        val m = 28f * d
        val inWeb = customView == null
        var x = cursor.cx
        var y = cursor.cy

        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                x += step
                if (inWeb && x > w - m) { wheel(amount, 0f); x = if (web.canScrollHorizontally(1)) w - m else minOf(x, w - 1) }
                else x = minOf(x, w - 1)
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                x -= step
                if (inWeb && x < m) { wheel(-amount, 0f); x = if (web.canScrollHorizontally(-1)) m else maxOf(x, 0f) }
                else x = maxOf(x, 0f)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                y += step
                if (inWeb && y > h - m) { wheel(0f, -amount); y = if (web.canScrollVertically(1)) h - m else minOf(y, h - 1) }
                else y = minOf(y, h - 1)
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (inWeb && cursor.cy <= 1f && repeat == 0 && !web.canScrollVertically(-1)) { showToolbar(); return }
                y -= step
                if (inWeb && y < m) { wheel(0f, amount); y = if (web.canScrollVertically(-1)) m else maxOf(y, 0f) }
                else y = maxOf(y, 0f)
            }
        }
        cursor.moveTo(x, y)
    }

    private fun touch(action: Int) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(downTime, now, action, cursor.cx, cursor.cy, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        (customView ?: web).dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** Un toque rápido (bajar y soltar) en unas coordenadas concretas. */
    private fun tapAt(x: Float, y: Float) {
        val target = customView ?: web
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(down)
        down.recycle()
        handler.postDelayed({
            val t2 = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(t, t2, MotionEvent.ACTION_UP, x, y, 0)
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            target.dispatchTouchEvent(up)
            up.recycle()
        }, 60)
    }

    /** Rueda del ratón en la posición del cursor (desplaza también contenedores internos). */
    private fun wheel(hScroll: Float, vScroll: Float) {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = cursor.cx
            y = cursor.cy
            setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
            setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
        })
        val ev = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL, 1, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0
        )
        web.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }

    // ------------------------------------------------------------------ Carga explícita y botón flotante
    /** Carga una página pedida por la persona (no cuenta como redirección de anuncio). */
    private fun load(url: String) {
        Uri.parse(url).host?.let {
            allowedSites.add(AdBlock.reg(it))
            store.allowedSites = allowedSites
        }
        userNavPending = true
        web.loadUrl(url)
    }

    /** Botones ☰ y 📺 del celular: se pueden arrastrar para que no tapen nada de la página. */
    private fun setupFab() {
        makeDraggable(menuFab) { toggleToolbar() }
        makeDraggable(fabEps) { openEpisodes() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(view: View, onClick: () -> Unit) {
        var dx = 0f; var dy = 0f; var sx = 0f; var sy = 0f; var moved = false
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = v.x - e.rawX; dy = v.y - e.rawY; sx = e.rawX; sy = e.rawY; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - sx) > 12 || abs(e.rawY - sy) > 12) moved = true
                    if (moved) {
                        v.x = (e.rawX + dx).coerceIn(0f, (root.width - v.width).toFloat())
                        v.y = (e.rawY + dy).coerceIn(0f, (root.height - v.height).toFloat())
                    }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved) onClick(); true }
                else -> false
            }
        }
    }

    private fun updateFabs() {
        val show = !tv && !pickerOpen
        menuFab.visibility = if (show) View.VISIBLE else View.GONE
        fabEps.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------ Bloqueo de publicidad
    private fun showAdMenu() {
        val on = store.adblock
        val items = arrayOf(
            if (on) "⏻  Bloqueo ACTIVO — toca para apagarlo" else "⏻  Bloqueo apagado — toca para activarlo",
            "🚫  Dominios bloqueados (${AdBlock.blockedHosts.size})",
            "🌐  Otros dominios de terceros — toca para bloquear",
            "↪  Redirecciones y ventanas bloqueadas (${AdBlock.blockedNavs.size})",
            "📋  Ver informe completo"
        )
        AlertDialog.Builder(this)
            .setTitle("🛡 Publicidad · ${AdBlock.blockedCount.get()} bloqueados")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        store.adblock = !on
                        AdBlock.enabled = !on
                        updateLabels()
                        Toast.makeText(this, if (!on) "Bloqueo activado" else "Bloqueo apagado", Toast.LENGTH_SHORT).show()
                        web.reload()
                    }
                    1 -> showHostList(true)
                    2 -> showHostList(false)
                    3 -> showNavList()
                    4 -> showReport()
                }
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun showHostList(blocked: Boolean) {
        val src = if (blocked) AdBlock.blockedHosts else AdBlock.seenHosts
        val hosts = src.entries.sortedByDescending { it.value }.take(40).map { it.key to it.value }
        if (hosts.isEmpty()) {
            Toast.makeText(this, "Aún no hay datos: navega un poco y vuelve a mirar", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(if (blocked) "🚫 Bloqueados (toca para permitir)" else "🌐 Terceros (toca para bloquear)")
            .setItems(hosts.map { "${it.first}   (${it.second})" }.toTypedArray()) { _, i ->
                val h = hosts[i].first
                if (blocked) {
                    if (h in store.customBlock) store.customBlock = store.customBlock - h
                    store.adAllow = store.adAllow + h
                    AdBlock.custom = store.customBlock
                    AdBlock.allow = store.adAllow
                    Toast.makeText(this, "Permitido: $h (recarga la página)", Toast.LENGTH_LONG).show()
                } else {
                    store.customBlock = store.customBlock + h
                    store.adAllow = store.adAllow - h
                    AdBlock.custom = store.customBlock
                    AdBlock.allow = store.adAllow
                    Toast.makeText(this, "Bloqueado: $h (recarga la página)", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Atrás") { _, _ -> showAdMenu() }
            .show()
    }

    private fun showNavList() {
        val navs = AdBlock.blockedNavs.entries.map { it.key to it.value }
        if (navs.isEmpty()) {
            Toast.makeText(this, "No se ha bloqueado ninguna redirección", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("↪ Bloqueadas (toca para permitir y abrir)")
            .setItems(navs.map { it.first }.toTypedArray()) { _, i ->
                val (host, url) = navs[i]
                if (url.startsWith("http")) {
                    AdBlock.blockedNavs.remove(host)
                    load(url)
                } else Toast.makeText(this, "Ese enlace no se puede abrir dentro de la app", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Atrás") { _, _ -> showAdMenu() }
            .show()
    }

    private fun showReport() {
        val sb = StringBuilder()
        sb.append("Bloqueos totales: ").append(AdBlock.blockedCount.get()).append("\n\n")
        sb.append("== Dominios bloqueados ==\n")
        AdBlock.blockedHosts.entries.sortedByDescending { it.value }.take(40).forEach { sb.append("${it.key} (${it.value})\n") }
        sb.append("\n== Terceros NO bloqueados ==\n")
        AdBlock.seenHosts.entries.sortedByDescending { it.value }.take(40).forEach { sb.append("${it.key} (${it.value})\n") }
        sb.append("\n== Redirecciones / ventanas bloqueadas ==\n")
        AdBlock.blockedNavs.entries.take(30).forEach { sb.append("${it.key}\n") }
        val text = sb.toString()
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("informe", text))
        AlertDialog.Builder(this)
            .setTitle("📋 Informe (copiado al portapapeles)")
            .setMessage(text)
            .setPositiveButton("Cerrar", null)
            .show()
    }

    // ------------------------------------------------------------------ Reproductor inteligente
    /** Lo llaman los reproductores (en cualquier iframe) desde un hilo del WebView: nada de tocar vistas aquí. */
    inner class TvBridge {
        @JavascriptInterface
        fun tick(t: Double, d: Double, playing: Boolean) {
            lastT = t; lastD = d
            val was = lastPlaying
            lastPlaying = playing
            val key = curKey
            if (key.isNotEmpty() && d >= 120) store.saveProgress(key, t, d)
            if (d >= 120 && !serverOk) { serverOk = true; handler.post { onServerOk() } }
            if (d >= 120 && !endedFired && t >= d - 1.5 && (!playing || t >= d - 0.4)) {
                endedFired = true
                handler.post { onVideoEnded() }
            }
            if (was != playing) handler.post {
                if (cineOn || customView != null) {
                    showHud(if (playing) "▶ Reproduciendo" else "⏸ Pausa  ·  ${fmt(t)} / ${fmt(d)}", 1800)
                }
            }
        }

        @JavascriptInterface
        fun ended() {
            val key = curKey
            if (key.isNotEmpty() && lastD >= 120) store.saveProgress(key, lastD, lastD, true)
            if (!endedFired) { endedFired = true; handler.post { onVideoEnded() } }
        }

        @JavascriptInterface
        fun forceSubsOff(): Boolean = playingEp != null

        @JavascriptInterface
        fun buffering(on: Boolean) { handler.post { onBuffering(on) } }

        @JavascriptInterface
        fun position(): Double =
            if ((store.resume || forceResume) && curKey.isNotEmpty()) store.savedPosition(curKey) else 0.0

        @JavascriptInterface
        fun resumed(t: Double) { handler.post { showHud("↩ Retomado en ${fmt(t)}", 3000) } }

        @JavascriptInterface
        fun probeDone(t: String) {
            handler.post {
                probing = false
                if (t.isNotEmpty()) learnTemplate(t)
            }
        }

        @JavascriptInterface
        fun autoplay(): Boolean = store.autoplay
    }

    private fun pointerMode() = cursorMode || ((cineOn || customView != null) && !agentOk)
    private fun playerMode() = !cursorMode && (cineOn || customView != null) && agentOk

    private fun isWatchUrl(url: String) =
        epByUrl(url) != null || EpisodeTemplate.parseSE(url) != null ||
            Regex("episod|capitul|/ver/", RegexOption.IGNORE_CASE).containsMatchIn(url)

    private fun fmt(sec: Double): String {
        val s = sec.toInt().coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    private fun showHud(text: String, ms: Long = 2500) {
        hud.text = text
        hud.visibility = View.VISIBLE
        hud.bringToFront()
        handler.removeCallbacks(hideHud)
        handler.postDelayed(hideHud, ms)
    }

    /** En la página de un capítulo: modo cine + reproducir solo (si está activado en Ajustes). */
    private fun watchSetup(forUrl: String, n: Int) {
        if (isFinishing || pickerOpen || customView != null || web.url != forUrl) return
        if (!store.autoplay) { focusPlayer(forUrl, 1); return }
        jsCall("cine(true)") { res ->
            val r = try { JSONObject(res ?: "{}").optString("r") } catch (_: Exception) { "" }
            if (r == "on") {
                cineOn = true
                updateCursorVisibility()
                updateLabels()
                showHud("🎬 Modo cine  ·  OK pausa/play  ·  ◀ ▶ ±10 s  ·  ▼ cursor  ·  ▲ info", 4500)
                handler.postDelayed({
                    if (cineOn && !lastPlaying && !pickerOpen) tapAt(root.width / 2f, root.height / 2f)
                }, 2500)
            } else if (n < 4) handler.postDelayed({ watchSetup(forUrl, n + 1) }, 2000)
        }
    }

    private fun setCine(on: Boolean) {
        jsCall("cine($on)") { res ->
            val r = try { JSONObject(res ?: "{}").optString("r") } catch (_: Exception) { "" }
            if (on && r == "none") {
                Toast.makeText(this, "No encontré el reproductor en esta página", Toast.LENGTH_SHORT).show()
                return@jsCall
            }
            cineOn = on && r == "on"
            updateCursorVisibility()
            updateLabels()
            if (cineOn) showHud("🎬 Modo cine  ·  OK pausa/play  ·  ◀ ▶ ±10 s  ·  ▼ cursor  ·  ▲ info", 3500)
            else showHud("Modo cine desactivado", 1200)
        }
    }

    private fun seekBy(sec: Int) {
        jsCall("player('seek',$sec)")
        showHud(if (sec < 0) "⏪ ${-sec} s" else "⏩ +$sec s", 900)
    }

    private fun showInfoHud() {
        infoUntil = SystemClock.uptimeMillis() + 2500
        val label = store.lastEpisodeLabel ?: "Reproduciendo"
        val pos = if (lastD > 0) "${fmt(lastT)} / ${fmt(lastD)}  (${(lastT / lastD * 100).toInt()}%)"
        else "sin datos del reproductor todavía"
        showHud("$label\n$pos\n▲ otra vez: menú", 2500)
    }

    /** Teclas con el reproductor a pantalla completa (modo cine o pantalla completa del video). */
    private fun handlePlayerKey(e: KeyEvent): Boolean {
        val isDown = e.action == KeyEvent.ACTION_DOWN
        val first = isDown && e.repeatCount == 0
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isDown) {
                    val step = 10 + minOf(e.repeatCount, 12) * 5            // mantener pulsado = saltos más largos
                    seekBy(if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (first) seekBy(-30); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (first) seekBy(30); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (first) jsCall("player('toggle')")
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (first) { if (SystemClock.uptimeMillis() < infoUntil) showToolbar() else showInfoHud() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (first) setCursorMode(true, auto = true)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> { if (first) playNext(); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { if (first) toggleSubs(); return true }
            KeyEvent.KEYCODE_MENU -> { if (first) toggleToolbar(); return true }
        }
        return super.dispatchKeyEvent(e)
    }

    // ------------------------------------------------------------------ Siguiente capítulo automático
    private fun nextEpisodeOf(cur: String): Ep? {
        val list = allEps()
        var idx = list.indexOfFirst { sameUrl(it.url, cur) }
        if (idx < 0) {
            EpisodeTemplate.parseSE(cur)?.let { (s, e) -> idx = list.indexOfFirst { it.s == s && it.e == e } }
        }
        return if (idx >= 0) list.getOrNull(idx + 1) else null
    }

    private fun onVideoEnded() {
        if (!store.autoNext || isFinishing || autoNextDlg != null) return
        val cur = playingEp?.url ?: web.url ?: return
        val nxt = nextEpisodeOf(cur) ?: return
        var left = 5
        val dlg = AlertDialog.Builder(this)
            .setTitle("⏭ Siguiente capítulo")
            .setMessage("T${nxt.s} · Cap ${nxt.e} empieza en $left s")
            .setPositiveButton("Ahora", null)
            .setNeutralButton("🎲 Al azar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        autoNextDlg = dlg
        val ticker = object : Runnable {
            override fun run() {
                if (autoNextDlg !== dlg) return
                left--
                if (left <= 0) { finishAutoNext(dlg, nxt); return }
                dlg.setMessage("T${nxt.s} · Cap ${nxt.e} empieza en $left s")
                handler.postDelayed(this, 1000)
            }
        }
        dlg.setOnDismissListener { autoNextDlg = null; handler.removeCallbacks(ticker) }
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { finishAutoNext(dlg, nxt) }
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            dlg.dismiss()
            if (customView != null) hideCustomView()
            randomEpisode()
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { dlg.dismiss() }
        handler.postDelayed(ticker, 1000)
    }

    private fun finishAutoNext(dlg: AlertDialog, nxt: Ep) {
        dlg.dismiss()
        if (customView != null) hideCustomView()
        playEpisode(nxt)
    }

    // ------------------------------------------------------------------ Continuar, azar, búsqueda
    /** Qué toca ver: el último capítulo empezado, o el siguiente si ya lo terminaste. Devuelve (capítulo, esSiguiente). */
    private fun smartTarget(): Pair<Ep, Boolean>? {
        val url = store.lastEpisodeUrl ?: return null
        val ep = epByUrl(url) ?: return null
        if (store.pctOf(progKey(ep.url)) >= 90) {
            episodeAfter(ep.url)?.let { return it to true }
        }
        return ep to false
    }

    private fun randomEpisode() {
        val all = allEps().filter { it.e > 0 }
        if (all.isEmpty()) {
            Toast.makeText(this, "Abre primero 📺 Capítulos para conocer la lista", Toast.LENGTH_LONG).show()
            return
        }
        val cur = playingEp?.url ?: web.url
        val pool = all.filter { !Catalog.noPlayer(it.url) && !(cur != null && sameUrl(it.url, cur)) }
        val ep = (if (pool.isNotEmpty()) pool else all).random()
        Toast.makeText(this, "🎲 Temporada ${ep.s} · Capítulo ${ep.e}", Toast.LENGTH_SHORT).show()
        playEpisode(ep)
    }

    private fun showSearch() {
        val input = EditText(this).apply {
            hint = "Ej.: 5x12  ·  t5 e12  ·  navidad  ·  homero"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("🔎 Buscar capítulo")
            .setView(input)
            .setPositiveButton("Buscar") { _, _ -> runSearch(input.text.toString()) }
            .setNegativeButton("Cancelar", null)
            .create()
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { dialog.dismiss(); runSearch(input.text.toString()); true } else false
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    private fun normText(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun openSeason(n: Int) {
        if (n !in (allEps().map { it.s } + tabSeasons)) {
            Toast.makeText(this, "No conozco la temporada $n", Toast.LENGTH_SHORT).show()
            return
        }
        shownSeason = n
        showEpisodePicker(true)
        seasonGrid.requestFocus()
    }

    private fun runSearch(q: String) {
        val query = normText(q.trim())
        if (query.isEmpty()) return
        if (allEps().isEmpty()) {
            Toast.makeText(this, "Abre primero 📺 Capítulos para conocer la lista", Toast.LENGTH_LONG).show()
            return
        }
        val nums = Regex("\\d+").findAll(query).map { it.value.toInt() }.toList()
        val seasonWord = Regex("^(t|s|temp|season)").containsMatchIn(query)
        val curSeason = if (shownSeason > 0) shownSeason else (store.lastEpisodeUrl?.let { epByUrl(it)?.s } ?: 1)
        val results: List<Ep> = when {
            nums.size >= 2 -> allEps().filter { it.s == nums[0] && it.e == nums[1] }
            nums.size == 1 && seasonWord -> { openSeason(nums[0]); return }
            nums.size == 1 -> allEps().filter { it.s == curSeason && it.e == nums[0] }
            else -> {
                val words = query.split(Regex("\\s+")).filter { it.length > 1 }
                allEps().filter { ep -> val t = normText(ep.title); words.all { w -> t.contains(w) } }
            }
        }
        when {
            results.isEmpty() -> Toast.makeText(this, "Sin resultados para «$q»", Toast.LENGTH_LONG).show()
            results.size == 1 -> playEpisode(results[0])
            else -> {
                val shown = results.sortedWith(compareBy<Ep>({ it.s }, { it.e })).take(60)
                AlertDialog.Builder(this)
                    .setTitle("🔎 ${results.size} resultados")
                    .setItems(shown.map { "T${it.s} · Cap ${it.e}   ${it.title}" }.toTypedArray()) { _, i -> playEpisode(shown[i]) }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }
    }

    // ------------------------------------------------------------------ Ajustes y diagnóstico
    private fun showSettings() {
        val labels = arrayOf(
            "Abrir el selector de capítulos al iniciar",
            "Reproducir solo al abrir un capítulo (modo cine)",
            "Pasar al siguiente capítulo al terminar",
            "Retomar donde lo dejaste",
            "Reanudar automáticamente al abrir la app",
            "Bloqueo de anuncios"
        )
        val checked = booleanArrayOf(store.autoPicker, store.autoplay, store.autoNext, store.resume, store.autoResume, store.adblock)
        AlertDialog.Builder(this)
            .setTitle("⚙ Ajustes inteligentes")
            .setMultiChoiceItems(labels, checked) { _, which, on ->
                when (which) {
                    0 -> { store.autoPicker = on }
                    1 -> { store.autoplay = on }
                    2 -> { store.autoNext = on }
                    3 -> { store.resume = on }
                    4 -> { store.autoResume = on }
                    5 -> { store.adblock = on; AdBlock.enabled = on }
                }
            }
            .setPositiveButton("Listo") { _, _ -> updateLabels() }
            .show()
    }

    private fun showDiag() {
        jsCall("diag()") { res ->
            val sb = StringBuilder()
            sb.append("== App ==\n")
            sb.append("catalogo=$catalogMode eps=${Catalog.episodes.size} reproduciendo=${playingEp?.url} servidor=${embedIdx + 1}/${playEmbeds.size} ${playEmbeds.getOrNull(embedIdx)?.url}\n")
            sb.append("cortesDeCarga=$stallCount servidorLento=$slowMarked\n")
            sb.append("agenteEnIframes=$agentOk cine=$cineOn reproduciendo=$lastPlaying t=${fmt(lastT)}/${fmt(lastD)}\n")
            sb.append("capitulosConocidos=${known.size} total=${allEps().size} plantilla=${store.epTemplate} key=$knownKey pestanas=$tabSeasons\n")
            sb.append("bloqueados=${AdBlock.blockedCount.get()} hosts=${AdBlock.blockedHosts.keys.take(12)}\n")
            sb.append("progreso=${store.pctOf(curKey)}% clave=$curKey\n\n")
            sb.append(res ?: "(la página no respondió)")
            val text = sb.toString()
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("diagnostico", text))
            AlertDialog.Builder(this)
                .setTitle("🧪 Diagnóstico (copiado al portapapeles)")
                .setMessage(text)
                .setPositiveButton("Cerrar", null)
                .show()
        }
    }

    // ------------------------------------------------------------------ Lista completa de capítulos
    private fun invalidateEps() { allCache = null }

    private fun seriesHint() = startUrl + " " + knownKey + " " + (store.epTemplate ?: "")

    /** Lista completa: lo que dice la página + los capítulos que se deducen de la estructura de las URLs. */
    private fun allEps(): List<Ep> {
        allCache?.let { return it }
        val map = HashMap<Long, Ep>()
        val tpl = if (catalogMode) null else store.epTemplate
        if (tpl != null) {
            val hint = seriesHint()
            val maxSeason = maxOf(
                EpisodeGuide.seasonCount(hint) + store.extraSeasons,
                known.values.maxOfOrNull { it.s } ?: 0,
                tabSeasons.maxOrNull() ?: 0
            )
            for (s in 1..maxSeason) {
                val n = EpisodeGuide.episodeCount(hint, s) + store.extraFor(s)
                for (e in 1..n) map[s * 1000L + e] = Ep(s, e, "", EpisodeTemplate.fill(tpl, s, e))
            }
        }
        known.values.forEach { map[it.s * 1000L + it.e] = it }          // lo real de la página manda
        val out = map.values.sortedWith(compareBy<Ep>({ it.s }, { it.e }))
        allCache = out
        return out
    }

    private fun epByUrl(url: String): Ep? = allEps().firstOrNull { sameUrl(it.url, url) }

    private fun extendSeason(s: Int) {
        store.addExtra(s, 3)
        invalidateEps()
        showSeason(s, false)
    }

    /** Abre el selector al instante si ya hay lista; si no, la busca. */
    private fun openEpisodes() {
        if (allEps().isNotEmpty()) {
            showEpisodePicker()
            if (catalogMode) return
            val before = known.size
            scanNow { if (known.size != before && pickerOpen && pickerMode == 0) showEpisodePicker(true) }
            return
        }
        scanNow { _ ->
            if (allEps().isEmpty() && tabSeasons.isEmpty()) {
                if (probing) {
                    Toast.makeText(this, "🧭 Aprendiendo cómo están organizados los capítulos… inténtalo en unos segundos", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "No encontré capítulos aquí. Te muestro los enlaces de la página.", Toast.LENGTH_LONG).show()
                    openLinksPicker()
                }
            } else showEpisodePicker()
        }
    }

    // ------------------------------------------------------------------ Aprender la estructura de las URLs
    private fun sameSiteAsStart(url: String): Boolean {
        val h = Uri.parse(url).host ?: return false
        val s = Uri.parse(startUrl).host ?: return false
        return AdBlock.sameSite(h, s)
    }

    private fun learnTemplate(tpl: String) {
        if (catalogMode) return
        if (store.epTemplate == tpl) return
        store.epTemplate = tpl
        invalidateEps()
        Toast.makeText(this, "🧭 Listo: ya conozco cómo se organizan los capítulos", Toast.LENGTH_LONG).show()
        if (pickerOpen && pickerMode == 0) showEpisodePicker(true)
        else if (!pickerOpen && autoMode && store.autoPicker && customView == null) showEpisodePicker()
    }

    private fun learnFromUrl(url: String, s: Int, e: Int) {
        if (!sameSiteAsStart(url)) return
        EpisodeTemplate.derive(url, s, e)?.let { learnTemplate(it) }
    }

    private fun learnFromKnown() {
        val counts = HashMap<String, Int>()
        known.values.take(8).forEach { ep ->
            EpisodeTemplate.derive(ep.url, ep.s, ep.e)?.let { counts[it] = (counts[it] ?: 0) + 1 }
        }
        val best = counts.maxByOrNull { it.value } ?: return
        if (best.value >= 2 || known.size < 2) learnTemplate(best.key)
    }

    /** Si la persona abre un capítulo más allá de lo previsto, se amplía la lista. */
    private fun noteSeen(s: Int, e: Int) {
        val hint = seriesHint()
        val base = EpisodeGuide.episodeCount(hint, s)
        val have = base + store.extraFor(s)
        if (e > have) { store.addExtra(s, e - have); invalidateEps() }
        val baseSeasons = EpisodeGuide.seasonCount(hint)
        if (s > baseSeasons + store.extraSeasons) { store.extraSeasons = s - baseSeasons; invalidateEps() }
    }

    /** Sin pistas en la página: prueba direcciones típicas de capítulos (desde la propia página, con su sesión). */
    private fun maybeProbe() {
        if (catalogMode || probing || store.epTemplate != null) return
        val cur = web.url ?: return
        if (!sameSiteAsStart(cur)) return
        val host = Uri.parse(cur).host ?: return
        if (!probedHosts.add(host)) return
        probing = true
        Toast.makeText(this, "🧭 Aprendiendo cómo están organizados los capítulos…", Toast.LENGTH_SHORT).show()
        jsCall("probe()")
        handler.postDelayed({ probing = false }, 60000)
    }

    // ------------------------------------------------------------------ Catálogo de LaMovie (API) y reproductor propio
    /** Cierra el selector a petición de la persona; si no hay nada detrás, muestra la página del sitio. */
    private fun closePickerUser() {
        closePicker()
        if (catalogMode && playingEp == null && (web.url == null || web.url == "about:blank")) load(startUrl)
    }

    private fun fillKnownFromCatalog() {
        known.clear()
        knownKey = "catalog"
        Catalog.episodes.forEach { c ->
            val ep = Ep(c.s, c.e, "", Catalog.urlOf(c.id))
            known[ep.url] = ep
        }
        tabSeasons = emptySet()
        invalidateEps()
    }

    /** Trae de la API los capítulos nuevos (como máximo cada 12 h). */
    private fun refreshCatalog() {
        val app = applicationContext
        io.execute {
            if (Catalog.refresh(app)) runOnUiThread {
                if (isFinishing) return@runOnUiThread
                fillKnownFromCatalog()
                if (pickerOpen && pickerMode == 0) showEpisodePicker(true)
            }
        }
    }

    /** Abre un capítulo: pide los reproductores a la API y los carga en una página mínima con el origen de LaMovie. */
    private fun playCatalogEp(ep: Ep) {
        val id = Catalog.idOf(ep.url) ?: return
        playingEp = ep
        playEmbeds = emptyList()
        embedIdx = 0
        readyFor = ""
        cineOn = false
        if (!tv) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            setFullscreenUi(true)
        }
        web.loadUrl("about:blank")
        showHud("⏳ Cargando T${ep.s} · Cap ${ep.e}…", 6000)
        io.execute {
            val embeds = Catalog.embedsFor(id, ep.s, ep.e)
            runOnUiThread {
                if (isFinishing || playingEp?.url != ep.url) return@runOnUiThread
                if (embeds.isEmpty()) {
                    Toast.makeText(this, "Este capítulo no tiene reproductor en el sitio", Toast.LENGTH_LONG).show()
                    stopPlaying()
                    return@runOnUiThread
                }
                playEmbeds = rankEmbeds(embeds)
                embedIdx = 0
                triedIdx.clear()
                loadEmbed()
            }
        }
    }

    private fun loadEmbed() {
        val ep = playingEp ?: return
        val emb = playEmbeds.getOrNull(embedIdx) ?: return
        readyFor = ""
        curKey = progKey(ep.url)
        lastT = 0.0; lastD = 0.0; lastPlaying = false
        endedFired = false; serverOk = false
        stallSince = 0L; stallToken++; stallCount = 0; slowMarked = false
        subsOn = false
        triedIdx.add(embedIdx)
        web.loadDataWithBaseURL(Catalog.BASE + "/", Catalog.playerHtml(emb.url), "text/html", "utf-8", null)
        startWatchdog()
    }

    /** El video se quedó cargando (búfer). Si dura demasiado, cambia de servidor y retoma desde el mismo punto. */
    private fun onBuffering(on: Boolean) {
        if (playingEp == null) return
        if (on) {
            if (stallSince != 0L) return
            stallSince = SystemClock.uptimeMillis()
            val token = ++stallToken
            handler.postDelayed({ if (token == stallToken && stallSince != 0L && hud.visibility != View.VISIBLE) showHud("⏳ Cargando…", 3000) }, 2500)
            handler.postDelayed({ if (token == stallToken && stallSince != 0L) onLongStall() }, 20000)
        } else {
            if (stallSince == 0L) return
            val ms = SystemClock.uptimeMillis() - stallSince
            stallSince = 0L
            stallToken++
            if (ms > 4000) {
                stallCount++
                if (stallCount >= 3 && !slowMarked) {              // muchos cortes: este servidor va lento
                    slowMarked = true
                    playEmbeds.getOrNull(embedIdx)?.let { store.noteServer(serverHost(it), false) }
                }
            }
        }
    }

    private fun onLongStall() {
        val ep = playingEp ?: return
        val emb = playEmbeds.getOrNull(embedIdx) ?: return
        stallSince = 0L
        if (lastD >= 120 && curKey.isNotEmpty()) store.saveProgress(curKey, lastT, lastD, true)
        store.noteServer(serverHost(emb), false)
        slowMarked = true
        val next = playEmbeds.indices.firstOrNull { it !in triedIdx }
        if (next != null && agentOk) {
            embedIdx = next
            forceResume = true                                     // retoma desde donde iba
            Toast.makeText(this, "🐢 Este servidor va lento. Cambiando al servidor ${next + 1}…", Toast.LENGTH_LONG).show()
            loadEmbed()
        } else {
            Toast.makeText(this, "Conexión lenta con el servidor. Prueba 🔁 Servidor o espera un momento.", Toast.LENGTH_LONG).show()
            jsCall("player('play')")
        }
    }

    /** Activa o apaga los subtítulos del video actual (en todos los marcos del reproductor). */
    private fun toggleSubs() {
        subsOn = !subsOn
        jsCall("player('subs',${if (subsOn) 1 else 0})")
        updateLabels()
        showHud(if (subsOn) "💬 Subtítulos activados" else "💬 Subtítulos desactivados", 2000)
    }

    private fun serverHost(e: Embed) = AdBlock.reg(Uri.parse(e.url).host ?: e.url)

    /** Los servidores que mejor han funcionado van primero (empates: el orden del sitio). */
    private fun rankEmbeds(l: List<Embed>): List<Embed> = l.sortedByDescending { store.serverScore(serverHost(it)) }

    /** Vigila el arranque: si el servidor no entrega video, prueba el siguiente solo y lo anota. */
    private fun startWatchdog() {
        val token = ++watchdog
        val ep = playingEp ?: return
        handler.postDelayed({
            if (token == watchdog && playingEp?.url == ep.url && store.autoplay && !lastPlaying && !pickerOpen) {
                jsCall("player('play')")                      // 'play' nunca pausa un video que ya corre
            }
        }, 7000)
        handler.postDelayed({
            if (token == watchdog && playingEp?.url == ep.url && lastD == 0.0 && !lastPlaying) onServerFailed()
        }, 14000)
    }

    private fun onServerOk() {
        val emb = playEmbeds.getOrNull(embedIdx) ?: return
        store.noteServer(serverHost(emb), true)
        forceResume = false
        showHud("✔ Servidor ${embedIdx + 1}/${playEmbeds.size} (${serverHost(emb)})", 2000)
        if (store.autoplay && !lastPlaying) jsCall("player('play')")
    }

    private fun onServerFailed() {
        val emb = playEmbeds.getOrNull(embedIdx) ?: return
        if (!agentOk) return                                  // sin el agente no se puede saber si el video corre
        store.noteServer(serverHost(emb), false)
        val next = playEmbeds.indices.firstOrNull { it !in triedIdx }
        if (next != null) {
            embedIdx = next
            Toast.makeText(this, "⚠ Ese servidor no respondió. Probando el servidor ${next + 1}…", Toast.LENGTH_LONG).show()
            loadEmbed()
        } else {
            Toast.makeText(this, "Ningún servidor respondió. Prueba otro capítulo o 🔁 Servidor.", Toast.LENGTH_LONG).show()
        }
    }

    /** La página del reproductor ya cargó: modo cine, y arrancar el video. */
    private fun playerPageReady() {
        val ep = playingEp ?: return
        val key = ep.url + "#" + embedIdx
        if (readyFor == key) return
        readyFor = key
        cineOn = true
        updateCursorVisibility()
        updateLabels()
        showHud("🎬 T${ep.s} · Cap ${ep.e}  ·  Servidor ${embedIdx + 1}/${playEmbeds.size}" +
            (if (tv) "  ·  OK pausa/play  ·  ◀ ▶ ±10 s" else ""), 4500)
        if (store.autoplay) {
            handler.postDelayed({
                if (playingEp?.url == ep.url && !lastPlaying && !pickerOpen) {
                    if (lastD > 0.0) jsCall("player('play')") else tapAt(root.width / 2f, root.height / 2f)
                }
            }, 2500)
        }
    }

    private fun switchServer() {
        if (playingEp == null || playEmbeds.size < 2) {
            Toast.makeText(this, "No hay otro servidor para este capítulo", Toast.LENGTH_SHORT).show()
            return
        }
        if (!serverOk) playEmbeds.getOrNull(embedIdx)?.let { store.noteServer(serverHost(it), false) }
        embedIdx = (embedIdx + 1) % playEmbeds.size
        Toast.makeText(this, "🔁 Servidor ${embedIdx + 1} de ${playEmbeds.size}", Toast.LENGTH_SHORT).show()
        loadEmbed()
    }

    /** Sale del reproductor y vuelve al selector de capítulos. */
    private fun stopPlaying() {
        playingEp = null
        playEmbeds = emptyList()
        readyFor = ""
        cineOn = false
        lastPlaying = false
        if (!tv) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            setFullscreenUi(false)
        }
        web.loadUrl("about:blank")
        updateCursorVisibility()
        updateLabels()
        showEpisodePicker(true)
    }
}
