package com.yaseen.kirana.customer
import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Bundle
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val STORE_ORIGIN = "https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev"
private const val STORE_START_URL = "https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev/"
private const val SUPABASE_FUNCTION = "https://ijlakzfwilussjrrkpfr.supabase.co/functions/v1/yaseen-fcm"
private const val SUPABASE_PUBLIC_KEY = "sb_publishable_4I3c2y9_ieT3gzhsextedw_eca-AgP8"
private const val STORE_ROLE = "customer"

class WebStoreActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var pendingUpload: ValueCallback<Array<Uri>>? = null
    private var currentPage = STORE_START_URL
    private val uploadPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        pendingUpload?.onReceiveValue(if (uri == null) null else arrayOf(uri))
        pendingUpload = null
    }
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { webView?.reload() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentPage = notificationTarget(intent) ?: STORE_START_URL
        requestRuntimePermissions()
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            getSharedPreferences("yaseen_webview", MODE_PRIVATE).edit().putString("fcm_token", token).apply()
            registerToken(token, null, null)
        }
        setContent {
            Surface(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            webView = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setGeolocationEnabled(true)
                            settings.databaseEnabled = true
                            settings.loadsImagesAutomatically = true
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.setSupportMultipleWindows(false)
                            settings.allowFileAccess = false
                            settings.allowContentAccess = true
                            settings.mediaPlaybackRequiresUserGesture = true
                            settings.userAgentString = settings.userAgentString + " YaseenStoreAndroid"
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
                                try {
                                    val fileName = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                                    val request = DownloadManager.Request(Uri.parse(downloadUrl))
                                        .setMimeType(mimeType)
                                        .addRequestHeader("User-Agent", userAgent)
                                        .setTitle(fileName)
                                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                                    CookieManager.getInstance().getCookie(downloadUrl)?.let { request.addRequestHeader("Cookie", it) }
                                    (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                                } catch (_: Exception) { }
                            }
                            addJavascriptInterface(StoreBridge(), "YaseenAndroid")
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val uri = request.url
                                    if (uri.scheme == "https" && uri.host == Uri.parse(STORE_ORIGIN).host) {
                                        currentPage = uri.toString()
                                        return false
                                    }
                                    return try {
                                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                                        true
                                    } catch (_: Exception) { true }
                                }
                                override fun onPageFinished(view: WebView, url: String) {
                                    super.onPageFinished(view, url)
                                    currentPage = url
                                    injectRegistrationContext(view)
                                }
                                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                                    handler.cancel()
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
                                    pendingUpload?.onReceiveValue(null)
                                    pendingUpload = filePathCallback
                                    uploadPicker.launch("*/*")
                                    return true
                                }
                                override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                                    val granted = ContextCompat.checkSelfPermission(this@WebStoreActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                        ContextCompat.checkSelfPermission(this@WebStoreActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                    callback.invoke(origin, granted, false)
                                }
                                override fun onPermissionRequest(request: PermissionRequest) { runOnUiThread { request.deny() } }
                            }
                            loadUrl(currentPage)
                        }
                    },
                    update = { view -> if (view.url != currentPage && currentPage.startsWith(STORE_ORIGIN)) view.loadUrl(currentPage) }
                )
            }
        }
    }

    private fun requestRuntimePermissions() {
        val requested = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requested += Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requested += Manifest.permission.ACCESS_FINE_LOCATION
            requested += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (requested.isNotEmpty()) permissionRequest.launch(requested.toTypedArray())
    }

    private fun injectRegistrationContext(view: WebView) {
        val script = """(function(){function sync(){try{var mobile=localStorage.getItem('yaseen_customer_mobile')||localStorage.getItem('mobile')||'';var role=location.pathname.indexOf('/admin')===0?'admin':'customer';var access='';for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k&&(k.endsWith('-auth-token')||k.indexOf('supabase.auth.token')>=0)){try{var v=JSON.parse(localStorage.getItem(k)||'{}');access=v.access_token||(v.currentSession&&v.currentSession.access_token)||'';}catch(e){}}}var sig=role+'|'+mobile+'|'+access;if(window.YaseenAndroid&&window.__yaseenLastSync!==sig){window.__yaseenLastSync=sig;YaseenAndroid.onWebContext(JSON.stringify({mobile:mobile,role:role,accessToken:access}));}}catch(e){}}sync();if(!window.__yaseenSyncTimer)window.__yaseenSyncTimer=setInterval(sync,2500);})();"""
        view.evaluateJavascript(script, null)
    }

    private inner class StoreBridge {
        @JavascriptInterface fun onWebContext(json: String) {
            try {
                val data = JSONObject(json)
                val token = getSharedPreferences("yaseen_webview", MODE_PRIVATE).getString("fcm_token", null) ?: return
                registerToken(token, data.optString("mobile"), data.optString("accessToken"))
            } catch (_: Exception) { }
        }
    }

    private fun registerToken(token: String, mobile: String?, accessToken: String?) {
        Thread {
            try {
                val payload = JSONObject().put("action", "register").put("role", STORE_ROLE).put("platform", "android").put("token", token)
                if (STORE_ROLE == "customer" && !mobile.isNullOrBlank()) payload.put("customer_mobile", mobile)
                val connection = URL(SUPABASE_FUNCTION).openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("apikey", SUPABASE_PUBLIC_KEY)
                connection.setRequestProperty("Authorization", "Bearer " + if (STORE_ROLE == "admin") accessToken.orEmpty() else SUPABASE_PUBLIC_KEY)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode in 200..299) connection.inputStream.close() else connection.errorStream?.close()
                connection.disconnect()
            } catch (_: Exception) { }
        }.start()
    }

    private fun notificationTarget(intent: Intent?): String? {
        val raw = intent?.getStringExtra("notification_url") ?: return null
        return try {
            val uri = Uri.parse(raw)
            if (uri.isRelative) STORE_ORIGIN + (if (raw.startsWith("/")) raw else "/$raw")
            else if (uri.scheme == "https" && uri.host == Uri.parse(STORE_ORIGIN).host) raw else null
        } catch (_: Exception) { null }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationTarget(intent)?.let { target -> currentPage = target; webView?.loadUrl(target) }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else super.onBackPressed()
    }
}
