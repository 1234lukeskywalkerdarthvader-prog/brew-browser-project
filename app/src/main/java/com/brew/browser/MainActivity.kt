package com.brew.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder

class Tab(val id: Int) {
    var web: WebView? = null
    var title: String = ""
    var url: String = ""
    var icon: Bitmap? = null
}

class Row(
    val title: String,
    val sub: String,
    val selected: Boolean = false,
    val wrap: Boolean = false,
    val onClick: (() -> Unit)? = null,
    val onRemove: (() -> Unit)? = null,
)

class MainActivity : Activity() {
    private lateinit var store: Store
    private val tabs = mutableListOf<Tab>()
    private var active: Tab? = null
    private var nextId = 1

    private lateinit var content: FrameLayout
    private lateinit var pages: FrameLayout
    private lateinit var newTabView: WebView
    private lateinit var progress: ProgressLine
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var addr: EditText
    private lateinit var btnBack: View
    private lateinit var btnForward: View
    private lateinit var tabCount: TextView

    private var overlay: View? = null
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var updateUrl: String = ""

    private val fileRequest = 71

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    // ------------------------------------------------------------------ setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        Ui.init(this)
        window.statusBarColor = Ui.INK
        window.navigationBarColor = Ui.CARD
        CookieManager.getInstance().setAcceptCookie(true)
        setContentView(buildUi())

        val viewing = intent?.action == Intent.ACTION_VIEW && intent?.data != null
        if (!viewing) {
            val saved = store.loadTabs()
            for (s in saved) {
                val t = Tab(nextId++)
                t.url = s.url
                t.title = s.title
                tabs.add(t)
            }
            if (tabs.isNotEmpty()) show(tabs[store.activeTabIndex().coerceIn(0, tabs.size - 1)])
        }
        if (viewing) handleIntent(intent)
        if (tabs.isEmpty()) newTab()

        val version = versionName()
        if (store.lastVersion != version) {
            store.lastVersion = version
            showPatchNotes()
        }
        checkUpdate(false)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) {
            val data = i.dataString ?: return
            if (data.startsWith("http://") || data.startsWith("https://")) newTab(data)
        }
    }

    private fun versionName(): String =
        try { packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0" } catch (e: Exception) { "1.0.0" }

    // ------------------------------------------------------------------ layout

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildUi(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.INK)

        content = FrameLayout(this)
        newTabView = WebView(this)
        newTabView.setBackgroundColor(Ui.INK)
        newTabView.settings.javaScriptEnabled = true
        newTabView.settings.allowFileAccess = false
        newTabView.settings.allowContentAccess = false
        newTabView.addJavascriptInterface(NewTabBridge(), "Android")
        newTabView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
        newTabView.loadUrl("file:///android_asset/newtab.html")
        content.addView(newTabView, FrameLayout.LayoutParams(-1, -1))

        pages = FrameLayout(this)
        pages.visibility = View.GONE
        content.addView(pages, FrameLayout.LayoutParams(-1, -1))

        progress = ProgressLine(this)
        progress.visibility = View.INVISIBLE
        content.addView(progress, FrameLayout.LayoutParams(-1, dp(3)))

        banner = LinearLayout(this)
        banner.orientation = LinearLayout.HORIZONTAL
        banner.gravity = Gravity.CENTER_VERTICAL
        banner.setPadding(dp(16), dp(8), dp(8), dp(8))
        banner.background = Ui.round(Ui.AMBER, dp(14).toFloat())
        banner.visibility = View.GONE
        bannerText = text("", 14f, Ui.medium, Ui.INK)
        banner.addView(bannerText, LinearLayout.LayoutParams(0, -2, 1f))
        val upd = Button(this)
        upd.text = "Update"
        upd.isAllCaps = false
        upd.textSize = 13f
        upd.typeface = Ui.bold
        upd.setTextColor(Ui.TEXT)
        upd.background = Ui.round(Ui.INK, dp(12).toFloat())
        upd.minWidth = 0
        upd.minimumWidth = 0
        upd.minHeight = 0
        upd.minimumHeight = 0
        upd.setPadding(dp(14), 0, dp(14), 0)
        upd.setOnClickListener { openExternal(updateUrl) }
        banner.addView(upd, LinearLayout.LayoutParams(-2, dp(34)))
        val x = icon(R.drawable.ic_close, 18, Ui.INK)
        x.setOnClickListener { banner.visibility = View.GONE }
        banner.addView(x, LinearLayout.LayoutParams(dp(40), dp(40)))
        val bannerParams = FrameLayout.LayoutParams(-1, -2)
        bannerParams.setMargins(dp(10), dp(10), dp(10), 0)
        content.addView(banner, bannerParams)

        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(buildBar(), LinearLayout.LayoutParams(-1, -2))
        return root
    }

    private fun buildBar(): View {
        val sheet = LinearLayout(this)
        sheet.orientation = LinearLayout.VERTICAL
        sheet.setPadding(dp(16), dp(12) + dp(1), dp(16), dp(12))
        sheet.background = Ui.sheet(Ui.CARD, dp(28).toFloat(), Ui.LINE, dp(1))

        val pill = LinearLayout(this)
        pill.gravity = Gravity.CENTER_VERTICAL
        pill.background = Ui.round(Ui.INK, dp(26).toFloat(), dp(2), Ui.PILL)
        pill.setPadding(dp(16), 0, dp(2), 0)
        pill.addView(icon(R.drawable.ic_search, 22, Ui.LAV), LinearLayout.LayoutParams(dp(22), dp(22)))

        addr = EditText(this)
        addr.hint = "Search or paste a link"
        addr.setHintTextColor(Ui.MUTED)
        addr.setTextColor(Ui.TEXT)
        addr.textSize = 16f
        addr.typeface = Ui.regular
        addr.background = null
        addr.isSingleLine = true
        addr.imeOptions = EditorInfo.IME_ACTION_GO
        addr.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        addr.setSelectAllOnFocus(true)
        addr.setPadding(dp(10), 0, dp(6), 0)
        addr.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) { submit(); true } else false
        }
        pill.addView(addr, LinearLayout.LayoutParams(0, dp(44), 1f))

        val spell = icon(R.drawable.ic_spark, 20, Ui.MAGENTA)
        spell.contentDescription = "Cast a Spell"
        spell.tooltipText = "Cast a Spell: jump to the top result, or discover a random article"
        spell.background = Ui.round(Ui.ACTIVE, dp(20).toFloat())
        spell.setOnClickListener { castSpell() }
        val spellParams = LinearLayout.LayoutParams(dp(40), dp(40))
        spellParams.marginEnd = dp(6)
        pill.addView(spell, spellParams)

        val go = Button(this)
        go.text = "Brew it"
        go.isAllCaps = false
        go.textSize = 14f
        go.typeface = Ui.bold
        go.setTextColor(Color.WHITE)
        go.background = Ui.round(Ui.VIOLET, dp(22).toFloat())
        go.stateListAnimator = null
        go.minWidth = 0
        go.minimumWidth = 0
        go.minHeight = 0
        go.minimumHeight = 0
        go.setPadding(dp(16), 0, dp(16), 0)
        go.setOnClickListener { submit() }
        pill.addView(go, LinearLayout.LayoutParams(-2, dp(44)))
        sheet.addView(pill, LinearLayout.LayoutParams(-1, dp(52)))

        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.gravity = Gravity.CENTER_VERTICAL
        val navParams = LinearLayout.LayoutParams(-1, dp(56))
        navParams.topMargin = dp(8)

        val back = icon(R.drawable.ic_back, 20, Ui.LAV)
        back.setOnClickListener { goBack() }
        btnBack = back
        nav.addView(cell(back, 44, 44), LinearLayout.LayoutParams(0, -1, 1f))

        val fwd = icon(R.drawable.ic_forward, 20, Ui.LAV)
        fwd.setOnClickListener { goForward() }
        btnForward = fwd
        nav.addView(cell(fwd, 44, 44), LinearLayout.LayoutParams(0, -1, 1f))

        val fab = FrameLayout(this)
        fab.background = Ui.round(Ui.VIOLET, dp(28).toFloat())
        fab.contentDescription = "New tab"
        fab.addView(icon(R.drawable.ic_plus, 28, Color.WHITE), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        fab.setOnClickListener { newTab() }
        nav.addView(cell(fab, 56, 56), LinearLayout.LayoutParams(0, -1, 1f))

        val tabsBtn = FrameLayout(this)
        tabsBtn.contentDescription = "Tabs"
        tabCount = text("1", 11f, Ui.bold, Ui.LAV)
        tabCount.gravity = Gravity.CENTER
        tabCount.background = Ui.round(Color.TRANSPARENT, dp(6).toFloat(), dp(2), Ui.LAV)
        tabsBtn.addView(tabCount, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        tabsBtn.setOnClickListener { showTabs() }
        nav.addView(cell(tabsBtn, 44, 44), LinearLayout.LayoutParams(0, -1, 1f))

        val menu = icon(R.drawable.ic_menu, 20, Ui.LAV)
        menu.contentDescription = "Menu"
        menu.setOnClickListener { showMenu() }
        nav.addView(cell(menu, 44, 44), LinearLayout.LayoutParams(0, -1, 1f))

        sheet.addView(nav, navParams)
        return sheet
    }

    private fun cell(child: View, w: Int, h: Int): FrameLayout {
        val f = FrameLayout(this)
        f.addView(child, FrameLayout.LayoutParams(dp(w), dp(h), Gravity.CENTER))
        return f
    }

    private fun icon(res: Int, sizeDp: Int, color: Int): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(color, PorterDuff.Mode.SRC_IN)
        v.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = if (sizeDp <= 22) dp(2) else dp(4)
        v.setPadding(pad, pad, pad, pad)
        return v
    }

    private fun text(s: String, sp: Float, face: Typeface, color: Int): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = sp
        t.typeface = face
        t.setTextColor(color)
        return t
    }

    // ------------------------------------------------------------------ tabs

    private fun newTab(url: String = ""): Tab {
        val t = Tab(nextId++)
        t.url = url
        tabs.add(t)
        show(t)
        return t
    }

    private fun show(t: Tab) {
        active = t
        closeOverlay()
        for (x in tabs) x.web?.visibility = View.GONE
        if (t.url.isEmpty()) {
            pages.visibility = View.GONE
            newTabView.visibility = View.VISIBLE
            newTabView.evaluateJavascript("render()", null)
            progress.value = 0
        } else {
            val w = t.web ?: createWeb(t).also { it.loadUrl(t.url) }
            newTabView.visibility = View.GONE
            pages.visibility = View.VISIBLE
            w.visibility = View.VISIBLE
        }
        updateChrome()
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        t.web?.let { pages.removeView(it); it.destroy() }
        t.web = null
        tabs.removeAt(i)
        if (tabs.isEmpty()) {
            newTab()
        } else if (active === t) {
            show(tabs[minOf(i, tabs.size - 1)])
        } else {
            updateChrome()
        }
    }

    private fun load(t: Tab, url: String) {
        t.url = url
        val w = t.web ?: createWeb(t)
        w.loadUrl(url)
        show(t)
    }

    private fun displayText(t: Tab): String {
        if (t.url.isEmpty()) return ""
        val u = Uri.parse(t.url)
        if (u.host == Wizard.HOST) return u.getQueryParameter("q") ?: ""
        return t.url
    }

    private fun updateChrome() {
        val t = active ?: return
        if (!addr.hasFocus()) addr.setText(displayText(t))
        val canBack = t.url.isNotEmpty()
        val canForward = t.web?.canGoForward() ?: false
        btnBack.alpha = if (canBack) 1f else 0.35f
        btnForward.alpha = if (canForward) 1f else 0.35f
        tabCount.text = tabs.size.toString()
    }

    // ------------------------------------------------------------------ navigation

    private fun submit() {
        val q = addr.text.toString().trim()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(addr.windowToken, 0)
        addr.clearFocus()
        if (q.isEmpty()) return
        go(q)
    }

    private fun go(input: String) {
        val q = input.trim()
        if (q.isEmpty()) return
        val t = active ?: newTab()
        val bang = Wizard.bang(q)
        if (bang != null) { load(t, bang); return }
        val url = Wizard.asUrl(q)
        load(t, url ?: searchUrl(q))
    }

    private fun searchUrl(q: String): String {
        val e = URLEncoder.encode(q, "UTF-8")
        return if (store.engine == "ddg") "https://duckduckgo.com/?q=$e" else "https://${Wizard.HOST}/search?q=$e"
    }

    private fun goBack() {
        if (overlay != null) { closeOverlay(); return }
        val t = active ?: return
        val w = t.web
        if (w != null && w.canGoBack()) {
            w.goBack()
        } else if (w != null) {
            pages.removeView(w)
            w.destroy()
            t.web = null
            t.url = ""
            t.title = ""
            show(t)
        }
    }

    private fun goForward() {
        val w = active?.web ?: return
        if (w.canGoForward()) w.goForward()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (customView != null) { hideCustomView(); return }
        if (overlay != null) { closeOverlay(); return }
        val t = active
        if (t != null && t.url.isNotEmpty()) { goBack(); return }
        if (tabs.size > 1 && t != null) { closeTab(t); return }
        finish()
    }

    // ------------------------------------------------------------------ web views

    private fun cleanUserAgent(ua: String): String =
        ua.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWeb(t: Tab): WebView {
        val w = WebView(this)
        w.setBackgroundColor(Ui.INK)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.userAgentString = cleanUserAgent(s.userAgentString)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false)
        w.webViewClient = pageClient(t)
        w.webChromeClient = pageChrome(t)
        w.setOnLongClickListener { handleLongPress(w) }
        w.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(url, userAgent, contentDisposition, mimeType)
        }
        pages.addView(w, FrameLayout.LayoutParams(-1, -1))
        t.web = w
        return w
    }

    private fun pageClient(t: Tab): WebViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.host == Wizard.HOST) {
                when (u.path) {
                    "/download" -> { downloadImage(u.getQueryParameter("url") ?: "", u.getQueryParameter("ref")); return true }
                    "/setbg" -> { setBackgroundFrom(u.getQueryParameter("url") ?: "", u.getQueryParameter("ref")); return true }
                }
            }
            return when (u.scheme) {
                "http", "https", "about" -> false
                "mailto", "tel", "sms", "geo" -> {
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: ActivityNotFoundException) { /* no app */ }
                    true
                }
                else -> true
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val u = request.url
            if (u.host == Wizard.HOST) return Wizard.handle(this@MainActivity, u)
            if (store.adblock && !request.isForMainFrame && Adblock.isBlocked(u.host)) {
                Adblock.count.incrementAndGet()
                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            t.url = url
            if (t === active) updateChrome()
        }

        override fun onPageFinished(view: WebView, url: String) {
            t.url = url
            if (store.adblock) view.evaluateJavascript(Adblock.JS, null)
            store.addVisit(url, view.title ?: "")
            if (t === active) updateChrome()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            t.url = url
            if (t === active) updateChrome()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || error.errorCode == ERROR_UNKNOWN) return
            val failing = request.url.toString()
            val html = "<body style=\"margin:0;height:100vh;display:grid;place-items:center;background:#27134A;color:#F6F0FF;font:16px sans-serif\">" +
                "<div style=\"max-width:520px;padding:24px\"><h2>This page can’t be reached</h2><p style=\"overflow-wrap:anywhere\">" +
                failing.replace("&", "&amp;").replace("<", "&lt;") + "</p><p style=\"color:#B7A3DD\">" +
                error.description.toString().replace("&", "&amp;").replace("<", "&lt;") + "</p></div></body>"
            view.loadDataWithBaseURL(failing, html, "text/html", "utf-8", failing)
        }
    }

    private fun pageChrome(t: Tab): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (t === active) progress.value = newProgress
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            t.title = title ?: ""
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            t.icon = icon
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
            val nt = Tab(nextId++)
            nt.url = "about:blank"
            tabs.add(nt)
            val w = createWeb(nt)
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = w
            resultMsg.sendToTarget()
            show(nt)
            return true
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) { callback.onCustomViewHidden(); return }
            customView = view
            customCallback = callback
            (window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(-1, -1))
            hideSystemBars(true)
        }

        override fun onHideCustomView() {
            hideCustomView()
        }

        override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            return try {
                startActivityForResult(params.createIntent(), fileRequest)
                true
            } catch (e: Exception) {
                fileCallback = null
                false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }

        override fun onJsAlert(view: WebView, url: String, message: String, result: android.webkit.JsResult): Boolean {
            AlertDialog.Builder(this@MainActivity).setMessage(message)
                .setPositiveButton("OK") { _, _ -> result.confirm() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String, message: String, result: android.webkit.JsResult): Boolean {
            AlertDialog.Builder(this@MainActivity).setMessage(message)
                .setPositiveButton("OK") { _, _ -> result.confirm() }
                .setNegativeButton("Cancel") { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }.show()
            return true
        }
    }

    private fun hideCustomView() {
        val v = customView ?: return
        (window.decorView as FrameLayout).removeView(v)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        hideSystemBars(false)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (hide) c.hide(WindowInsets.Type.systemBars()) else c.show(WindowInsets.Type.systemBars())
        } else {
            window.decorView.systemUiVisibility = if (hide) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == fileRequest) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun startDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        try {
            val req = DownloadManager.Request(Uri.parse(url))
            if (!mimeType.isNullOrEmpty()) req.setMimeType(mimeType)
            if (!userAgent.isNullOrEmpty()) req.addRequestHeader("User-Agent", userAgent)
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("Downloading $name")
        } catch (e: Exception) {
            toast("Couldn’t start that download")
        }
    }

    // ------------------------------------------------------------------ new tab page bridge

    private inner class NewTabBridge {
        @JavascriptInterface
        fun topSites(): String = store.topSitesJson()

        @JavascriptInterface
        fun open(url: String) {
            if (!(url.startsWith("http://") || url.startsWith("https://"))) return
            runOnUiThread { active?.let { load(it, url) } }
        }

        @JavascriptInterface
        fun background(): String {
            val f = bgFile()
            if (!f.exists()) return ""
            return "data:image/jpeg;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun openBookmarks() {
            runOnUiThread { showBookmarks() }
        }
    }

    // ------------------------------------------------------------------ overlays

    private fun closeOverlay() {
        overlay?.let { content.removeView(it) }
        overlay = null
    }

    private fun showOverlay(title: String, rows: List<Row>, footer: View? = null, empty: String = "") {
        closeOverlay()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setBackgroundColor(Ui.INK)
        box.isClickable = true

        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(20), dp(12), dp(8), dp(4))
        head.addView(text(title, 26f, Ui.bold, Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
        val close = icon(R.drawable.ic_close, 20, Ui.LAV)
        close.setOnClickListener { closeOverlay() }
        head.addView(close, LinearLayout.LayoutParams(dp(44), dp(44)))
        box.addView(head, LinearLayout.LayoutParams(-1, -2))

        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(8), dp(4), dp(8), dp(16))
        for (r in rows) list.addView(rowView(r), LinearLayout.LayoutParams(-1, -2))
        if (rows.isEmpty() && empty.isNotEmpty()) {
            val e = text(empty, 15f, Ui.regular, Ui.MUTED)
            e.setPadding(dp(12), dp(12), dp(12), dp(12))
            list.addView(e)
        }
        val sv = ScrollView(this)
        sv.addView(list)
        box.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        if (footer != null) box.addView(footer, LinearLayout.LayoutParams(-1, -2))

        content.addView(box, FrameLayout.LayoutParams(-1, -1))
        overlay = box
    }

    private fun rowView(r: Row): View {
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(14), dp(12), dp(6), dp(12))
        if (r.selected) row.background = Ui.round(Ui.ACTIVE, dp(14).toFloat())
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val title = text(r.title.ifEmpty { r.sub }, 16f, Ui.medium, Ui.TEXT)
        if (!r.wrap) { title.maxLines = 1; title.ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(title)
        if (r.sub.isNotEmpty() && r.title.isNotEmpty()) {
            val sub = text(r.sub, 13f, Ui.regular, Ui.MUTED)
            if (!r.wrap) { sub.maxLines = 1; sub.ellipsize = android.text.TextUtils.TruncateAt.END }
            col.addView(sub)
        }
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (r.onRemove != null) {
            val x = icon(R.drawable.ic_close, 18, Ui.LAV)
            x.contentDescription = "Remove"
            x.setOnClickListener { r.onRemove.invoke() }
            row.addView(x, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        if (r.onClick != null) row.setOnClickListener { r.onClick.invoke() }
        return row
    }

    private fun showTabs() {
        if (overlay != null) { closeOverlay(); return }
        val rows = tabs.map { t ->
            Row(
                title = t.title.ifEmpty { if (t.url.isEmpty()) "New tab" else displayText(t) },
                sub = if (t.url.isEmpty()) "Brew new tab" else displayText(t),
                selected = t === active,
                onClick = { show(t) },
                onRemove = {
                    closeTab(t)
                    if (overlay != null) showTabs()
                },
            )
        }
        val footer = Button(this)
        footer.text = "+ New tab"
        footer.isAllCaps = false
        footer.textSize = 15f
        footer.typeface = Ui.medium
        footer.setTextColor(Ui.LAV)
        footer.stateListAnimator = null
        val d = Ui.round(Color.TRANSPARENT, dp(14).toFloat(), dp(1), 0xFF5B35A0.toInt())
        footer.background = d
        footer.setOnClickListener { newTab() }
        val holder = FrameLayout(this)
        holder.setPadding(dp(16), dp(8), dp(16), dp(12))
        holder.addView(footer, FrameLayout.LayoutParams(-1, dp(48)))
        showOverlay("Tabs", rows, holder)
    }

    private fun showBookmarks() {
        val rows = store.bookmarks().map { m ->
            Row(
                title = m.title.ifEmpty { m.url },
                sub = m.url,
                onClick = { active?.let { load(it, m.url) } ?: run { newTab(m.url) } },
                onRemove = { store.removeBookmark(m.url); showBookmarks() },
            )
        }
        showOverlay("Bookmarks", rows, null, "No bookmarks yet. Open a page, then use the menu to bookmark it.")
    }

    private fun showHistory() {
        val rows = store.history().take(100).map { v ->
            Row(
                title = v.title.ifEmpty { v.url },
                sub = v.url,
                onClick = { active?.let { load(it, v.url) } ?: run { newTab(v.url) } },
            )
        }
        showOverlay("History", rows, null, "Nothing yet.")
    }

    private fun showPatchNotes() {
        val rows = ArrayList<Row>()
        try {
            val text = assets.open("patchnotes.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val changes = o.optJSONArray("changes") ?: JSONArray()
                val body = (0 until changes.length()).joinToString("\n") { "• " + changes.getString(it) }
                rows.add(Row(o.optString("version") + " · " + o.optString("title"), body, wrap = true))
            }
        } catch (e: Exception) {
            rows.add(Row("Patch notes", "Couldn’t load the patch notes."))
        }
        showOverlay("Patch notes", rows)
    }

    // ------------------------------------------------------------------ menu

    private fun showMenu() {
        val t = active
        val isPage = t != null && t.url.isNotEmpty() && Uri.parse(t.url).host != Wizard.HOST
        val marked = isPage && t != null && store.isBookmarked(t.url)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (isPage && t != null) items.add((if (marked) "Remove bookmark" else "Add bookmark") to {
            val added = store.toggleBookmark(t.url, t.title)
            toast(if (added) "Bookmarked" else "Bookmark removed")
        })
        items.add("Bookmarks" to { showBookmarks() })
        items.add("History" to { showHistory() })
        if (t != null && t.url.isNotEmpty()) {
            items.add("Reload" to { t.web?.reload() })
            items.add("Share page" to {
                val send = Intent(Intent.ACTION_SEND)
                send.type = "text/plain"
                send.putExtra(Intent.EXTRA_TEXT, t.url)
                startActivity(Intent.createChooser(send, "Share page"))
            })
        }
        items.add("Ad blocker: " + (if (store.adblock) "On" else "Off") + " (" + Adblock.count.get() + " blocked)" to {
            store.adblock = !store.adblock
            toast(if (store.adblock) "Ad blocker on" else "Ad blocker off")
        })
        items.add("Search engine: " + (if (store.engine == "ddg") "DuckDuckGo" else "Wizard") to {
            store.engine = if (store.engine == "ddg") "wizard" else "ddg"
            toast("Searching with " + (if (store.engine == "ddg") "DuckDuckGo" else "Wizard"))
        })
        items.add("Patch notes" to { showPatchNotes() })
        items.add("Check for updates" to { checkUpdate(true) })
        items.add("Clear history" to { store.clearHistory(); toast("History cleared") })
        if (bgFile().exists()) items.add("Reset background" to {
            bgFile().delete()
            newTabView.evaluateJavascript("render()", null)
            toast("Background reset")
        })

        showSheet(items)
    }

    private fun showSheet(items: List<Pair<String, () -> Unit>>) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(8), dp(16), dp(8), dp(12))
        col.background = Ui.sheet(Ui.CARD, dp(28).toFloat(), Ui.LINE, dp(1))
        for ((label, action) in items) {
            val tv = text(label, 16f, Ui.medium, Ui.TEXT)
            tv.setPadding(dp(16), 0, dp(16), 0)
            tv.gravity = Gravity.CENTER_VERTICAL
            tv.setOnClickListener { dialog.dismiss(); action() }
            col.addView(tv, LinearLayout.LayoutParams(-1, dp(48)))
        }
        dialog.setContentView(col)
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    // ------------------------------------------------------------------ images, links, spells

    private fun bgFile(): File = File(filesDir, "background.jpg")

    private fun refererFor(pageUrl: String?): String? =
        if (pageUrl != null && (pageUrl.startsWith("http://") || pageUrl.startsWith("https://")) && Uri.parse(pageUrl).host != Wizard.HOST) pageUrl else null

    private fun imageName(url: String): String {
        val last = Uri.parse(url).lastPathSegment ?: "image"
        var name = last.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        if (!Regex(".*\\.(jpe?g|png|gif|webp|bmp|avif|svg)", RegexOption.IGNORE_CASE).matches(name)) name += ".jpg"
        return name
    }

    private fun copyText(text: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Brew", text))
        toast("Copied")
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND)
        send.type = "text/plain"
        send.putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, "Share"))
    }

    private fun downloadImage(url: String, referer: String?) {
        if (url.startsWith("data:image/")) { saveDataImage(url); return }
        if (!(url.startsWith("http://") || url.startsWith("https://"))) { toast("Can’t save this image"); return }
        try {
            val req = DownloadManager.Request(Uri.parse(url))
            req.addRequestHeader("User-Agent", active?.web?.settings?.userAgentString ?: Net.UA)
            val ref = refererFor(referer) ?: refererFor(active?.url)
            if (ref != null) req.addRequestHeader("Referer", ref)
            CookieManager.getInstance().getCookie(url)?.let { req.addRequestHeader("Cookie", it) }
            val name = imageName(url)
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("Downloading $name")
        } catch (e: Exception) {
            toast("Couldn’t save this image")
        }
    }

    private fun saveDataImage(url: String) {
        val m = Regex("data:(image/[a-zA-Z0-9.+-]+);base64,(.*)", RegexOption.DOT_MATCHES_ALL).matchEntire(url)
        if (m == null) { toast("Can’t save this image"); return }
        try {
            val mime = m.groupValues[1]
            val bytes = Base64.decode(m.groupValues[2], Base64.DEFAULT)
            val ext = when (mime) { "image/png" -> "png"; "image/gif" -> "gif"; "image/webp" -> "webp"; "image/svg+xml" -> "svg"; else -> "jpg" }
            val values = ContentValues()
            values.put(MediaStore.Downloads.DISPLAY_NAME, "brew-image-" + System.currentTimeMillis() + "." + ext)
            values.put(MediaStore.Downloads.MIME_TYPE, mime)
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri == null) { toast("Couldn’t save this image"); return }
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            toast("Saved to Downloads")
        } catch (e: Exception) {
            toast("Couldn’t save this image")
        }
    }

    private fun setBackgroundFrom(url: String, referer: String?) {
        toast("Setting background…")
        val ref = refererFor(referer) ?: refererFor(active?.url)
        Thread {
            try {
                val bytes: ByteArray = if (url.startsWith("data:image/")) {
                    Base64.decode(url.substringAfter("base64,"), Base64.DEFAULT)
                } else if (url.startsWith("http://") || url.startsWith("https://")) {
                    Net.getImageBytes(url, ref, 15 * 1024 * 1024)
                } else {
                    throw IllegalArgumentException("bad link")
                }
                val bounds = BitmapFactory.Options()
                bounds.inJustDecodeBounds = true
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
                val opts = BitmapFactory.Options()
                opts.inSampleSize = sample
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: throw IllegalArgumentException("unreadable")
                val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
                val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * scale).toInt()), maxOf(1, (bmp.height * scale).toInt()), true) else bmp
                bgFile().outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                runOnUiThread {
                    newTabView.evaluateJavascript("render()", null)
                    toast("New background set")
                }
            } catch (e: Exception) {
                runOnUiThread { toast("Couldn’t set that background") }
            }
        }.start()
    }

    private fun handleLongPress(w: WebView): Boolean {
        val r = w.hitTestResult
        val extra = r.extra ?: return false
        return when (r.type) {
            WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> { showImageMenu(extra, active?.url); true }
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> { showLinkMenu(extra); true }
            else -> false
        }
    }

    private fun showImageMenu(url: String, pageUrl: String?) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Download image" to { downloadImage(url, pageUrl) })
        items.add("Set as Brew background" to { setBackgroundFrom(url, pageUrl) })
        if (url.startsWith("http://") || url.startsWith("https://")) {
            items.add("Open image in new tab" to { newTab(url) })
            items.add("Copy image address" to { copyText(url) })
            items.add("Share image link" to { shareText(url) })
        }
        showSheet(items)
    }

    private fun showLinkMenu(url: String) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Open in new tab" to { newTab(url) })
        items.add("Copy link address" to { copyText(url) })
        items.add("Share link" to { shareText(url) })
        showSheet(items)
    }

    /** Cast a Spell: text jumps straight to the top result, an empty box opens a random Wikipedia article. */
    private fun castSpell() {
        val q = addr.text.toString().trim()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(addr.windowToken, 0)
        addr.clearFocus()
        val t = active ?: newTab()
        toast("✨ Casting a spell…")
        if (q.isEmpty()) {
            Thread {
                val u = Wizard.randomArticle()
                runOnUiThread { if (!isFinishing && tabs.contains(t)) load(t, u) }
            }.start()
            return
        }
        val bang = Wizard.bang(q)
        if (bang != null) { load(t, bang); return }
        val direct = Wizard.asUrl(q)
        if (direct != null) { load(t, direct); return }
        Thread {
            val u = Wizard.lucky(q)
            runOnUiThread { if (!isFinishing && tabs.contains(t)) load(t, u) }
        }.start()
    }

    // ------------------------------------------------------------------ updates

    private fun newer(a: String, b: String): Boolean {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }
        val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) {
            val p = x.getOrElse(i) { 0 }
            val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    private fun checkUpdate(manual: Boolean) {
        if (Config.UPDATE_URL.isEmpty()) {
            if (manual) toast("Update checking isn’t set up yet")
            return
        }
        Thread {
            try {
                val j = JSONObject(Net.get(Config.UPDATE_URL))
                val latest = j.getString("latest")
                val link = j.optString("downloadUrl")
                runOnUiThread {
                    if (newer(latest, versionName())) {
                        updateUrl = link
                        bannerText.text = "Brew $latest is out, and you’re on ${versionName()}."
                        banner.visibility = View.VISIBLE
                    } else if (manual) {
                        toast("You’re up to date")
                    }
                }
            } catch (e: Exception) {
                if (manual) runOnUiThread { toast("Couldn’t reach the update server") }
            }
        }.start()
    }

    private fun openExternal(url: String) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: ActivityNotFoundException) { toast("No app can open that link") }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ lifecycle

    private fun saveSession() {
        val saved = tabs.filter { it.url.isNotEmpty() || tabs.size == 1 }.map { SavedTab(it.url, it.title) }
        val idx = tabs.filter { it.url.isNotEmpty() || tabs.size == 1 }.indexOf(active)
        store.saveTabs(saved, if (idx < 0) 0 else idx)
    }

    override fun onPause() {
        super.onPause()
        saveSession()
        for (t in tabs) t.web?.onPause()
    }

    override fun onResume() {
        super.onResume()
        active?.web?.onResume()
        updateChrome()
    }

    override fun onDestroy() {
        for (t in tabs) t.web?.destroy()
        newTabView.destroy()
        super.onDestroy()
    }
}
