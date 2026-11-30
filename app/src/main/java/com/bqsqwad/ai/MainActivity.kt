package com.bqsqwad.ai

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.bqsqwad.ai.core.PlayBillingClient
import com.bqsqwad.ai.core.PresenceClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private lateinit var webView: WebView
    private lateinit var splashContainer: FrameLayout
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermissionRequest: PermissionRequest? = null
    private var billingClient: PlayBillingClient? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data: Intent? = result.data
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        fileChooserCallback?.onReceiveValue(uris)
        fileChooserCallback = null
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val cameraGranted = permissions[Manifest.permission.CAMERA] == true
        val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] == true
        val request = pendingPermissionRequest
        if (request != null) {
            val resourcesToGrant = mutableListOf<String>()
            for (res in request.resources) {
                if (res == PermissionRequest.RESOURCE_VIDEO_CAPTURE && cameraGranted) {
                    resourcesToGrant.add(res)
                } else if (res == PermissionRequest.RESOURCE_AUDIO_CAPTURE && audioGranted) {
                    resourcesToGrant.add(res)
                }
            }
            if (resourcesToGrant.isNotEmpty()) {
                request.grant(resourcesToGrant.toTypedArray())
            } else {
                request.deny()
            }
            pendingPermissionRequest = null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Pure black immersive theme
        window.apply {
            clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            statusBarColor = Color.BLACK
            navigationBarColor = Color.BLACK
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setDecorFitsSystemWindows(true)
            }
        }

        val rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        webView = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        splashContainer = createSplashView()

        rootLayout.addView(webView)
        rootLayout.addView(splashContainer)
        setContentView(rootLayout)

        configureWebView()
        initBilling()
        startPresenceHeartbeat()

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

        loadTargetUrl(intent)
    }

    private fun createSplashView(): FrameLayout {
        return FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )

            val logoView = ImageView(context).apply {
                setImageResource(R.drawable.bq_launcher_logo)
                val sizePx = (112 * resources.displayMetrics.density).toInt()
                val lp = FrameLayout.LayoutParams(sizePx, sizePx).apply {
                    gravity = android.view.Gravity.CENTER
                }
                layoutParams = lp
            }

            val spinner = ProgressBar(context).apply {
                val sizePx = (36 * resources.displayMetrics.density).toInt()
                val lp = FrameLayout.LayoutParams(sizePx, sizePx).apply {
                    gravity = android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.BOTTOM
                    bottomMargin = (96 * resources.displayMetrics.density).toInt()
                }
                layoutParams = lp
            }

            addView(logoView)
            addView(spinner)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = "${settings.userAgentString} BQSqwadAI-Android/1.0.2"
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val permissionsNeeded = mutableListOf<String>()
                for (res in request.resources) {
                    if (res == PermissionRequest.RESOURCE_VIDEO_CAPTURE) {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            permissionsNeeded.add(Manifest.permission.CAMERA)
                        }
                    } else if (res == PermissionRequest.RESOURCE_AUDIO_CAPTURE) {
                        if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            permissionsNeeded.add(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }

                if (permissionsNeeded.isNotEmpty()) {
                    pendingPermissionRequest = request
                    permissionLauncher.launch(permissionsNeeded.toTypedArray())
                } else {
                    request.grant(request.resources)
                }
            }

            override fun onShowFileChooser(
                wv: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback

                val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }

                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    fileChooserCallback = null
                    false
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val host = request?.url?.host ?: ""

                // Keep all internal website routes inside the native container
                if (host.equals("bqsqwadai.com", ignoreCase = true) ||
                    host.endsWith(".bqsqwadai.com", ignoreCase = true) ||
                    host.contains("lovable.app")
                ) {
                    return false
                }

                // External links open in default Android browser / app
                return try {
                    val intent = Intent(Intent.ACTION_VIEW, request?.url)
                    startActivity(intent)
                    true
                } catch (e: Exception) {
                    false
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Fade out splash screen when content is rendered
                splashContainer.animate()
                    .alpha(0f)
                    .setDuration(250)
                    .withEndAction { splashContainer.visibility = View.GONE }
                    .start()
            }
        }
    }

    private fun loadTargetUrl(intent: Intent?) {
        val targetUrl = resolveUrl(intent)
        webView.loadUrl(targetUrl)
    }

    private fun resolveUrl(source: Intent?): String {
        val base = "https://bqsqwadai.com"
        val dataUri = runCatching { source?.data }.getOrNull()
        if (dataUri != null && dataUri.host.equals("bqsqwadai.com", ignoreCase = true)) {
            return dataUri.toString()
        }

        val action = runCatching { source?.action }.getOrNull()
        val text = runCatching {
            when (action) {
                Intent.ACTION_SEND -> source?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                Intent.ACTION_PROCESS_TEXT -> source?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                else -> null
            }?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

        return if (!text.isNullOrBlank()) {
            "$base/chat?sharedText=${Uri.encode(text)}"
        } else {
            "$base/"
        }
    }

    private fun initBilling() {
        runCatching {
            billingClient = PlayBillingClient(
                activity = this,
                onPurchaseState = {},
                catalogContext = null
            )
            billingClient?.start()
        }
    }

    private fun startPresenceHeartbeat() {
        scope.launch {
            val client = PresenceClient()
            while (isActive) {
                runCatching { client.ping() }
                delay(30_000L)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = resolveUrl(intent)
        if (url != webView.url) {
            webView.loadUrl(url)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webView.destroy()
    }
}
