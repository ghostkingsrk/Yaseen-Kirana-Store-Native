package com.yaseen.kirana.customer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import android.os.Bundle
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import android.location.LocationManager
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import java.util.Locale
import java.io.IOException
import java.io.File
import java.io.ByteArrayOutputStream
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject


private data class ShopAvailability(val acceptingOrders: Boolean, val message: String)

private fun evaluateShopAvailability(shop: JSONObject, nowMillis: Long): ShopAvailability {
    val zone = TimeZone.getTimeZone("Asia/Kolkata")
    val now = Date(nowMillis)
    if (!shop.optBoolean("shop_open", true)) {
        return ShopAvailability(false, shop.optString("closed_message").ifBlank { "Shop abhi band hai. Baad mein order karein." })
    }
    val pauseText = shop.optString("pause_until").takeIf { it.isNotBlank() && it != "null" }
    if (pauseText != null) {
        val pausePatterns = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm", "yyyy-MM-dd")
        val pauseDate = pausePatterns.firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone; isLenient = false }.parse(pauseText)
            }.getOrNull()
        }
        if (pauseDate == null) return ShopAvailability(false, "Shop pause setting ka date/time valid nahi hai. Store se contact karein.")
        val end = if (pauseText.length == 10) {
            java.util.Calendar.getInstance(zone).apply { time = pauseDate; set(java.util.Calendar.HOUR_OF_DAY, 23); set(java.util.Calendar.MINUTE, 59); set(java.util.Calendar.SECOND, 59); set(java.util.Calendar.MILLISECOND, 999) }.time
        } else pauseDate
        if (now.time <= end.time) return ShopAvailability(false, "Shop temporarily paused hai. " + shop.optString("closed_message").ifBlank { "Thodi der baad dobara try karein." })
    }
    val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone; isLenient = false }
    val today = dateFormat.format(now)
    val holidayStart = shop.optString("holiday_start").takeIf { it.isNotBlank() && it != "null" }
    val holidayEnd = shop.optString("holiday_end").takeIf { it.isNotBlank() && it != "null" }
    if (holidayStart != null || holidayEnd != null) {
        val start = holidayStart ?: holidayEnd!!
        val end = holidayEnd ?: holidayStart!!
        val valid = runCatching { dateFormat.parse(start); dateFormat.parse(end); start <= end }.getOrDefault(false)
        if (!valid) return ShopAvailability(false, "Holiday dates sahi set nahi hain. Store se contact karein.")
        if (today >= start && today <= end) return ShopAvailability(false, shop.optString("closed_message").ifBlank { "Aaj store holiday par band hai." })
    }
    if (shop.optBoolean("schedule_enabled", false)) {
        val open = shop.optString("opening_time", "09:00").take(5)
        val close = shop.optString("closing_time", "21:00").take(5)
        val timePattern = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
        if (!timePattern.matches(open) || !timePattern.matches(close) || open >= close) {
            return ShopAvailability(false, "Shop timing abhi sahi configured nahi hai. Store se contact karein.")
        }
        val calendar = java.util.Calendar.getInstance(zone).apply { time = now }
        val minuteNow = calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 + calendar.get(java.util.Calendar.MINUTE)
        fun minuteOfDay(value: String) = value.substring(0, 2).toInt() * 60 + value.substring(3, 5).toInt()
        if (minuteNow < minuteOfDay(open) || minuteNow >= minuteOfDay(close)) {
            return ShopAvailability(false, "Shop ka time $open se $close hai. Opening hours mein order karein.")
        }
    }
    return ShopAvailability(true, "Shop is open")
}

private fun createOrderQrBitmap(payload: String): android.graphics.Bitmap? = runCatching {
    val matrix = com.google.zxing.MultiFormatWriter().encode(payload, com.google.zxing.BarcodeFormat.QR_CODE, 420, 420)
    android.graphics.Bitmap.createBitmap(matrix.width, matrix.height, android.graphics.Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until matrix.width) for (y in 0 until matrix.height) setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
}.getOrNull()

private fun createUpiPaymentPayload(upiId: String, payeeName: String, amount: Double, note: String): String? {
    if (upiId.isBlank() || !amount.isFinite() || amount <= 0.0) return null
    return Uri.Builder()
        .scheme("upi")
        .authority("pay")
        .appendQueryParameter("pa", upiId.trim())
        .appendQueryParameter("pn", payeeName.trim().ifBlank { "Yaseen Kirana Store" })
        .appendQueryParameter("am", String.format(Locale.US, "%.2f", amount))
        .appendQueryParameter("cu", "INR")
        .appendQueryParameter("tn", note.take(80))
        .build()
        .toString()
}

data class MonthlyRationItem(val productId: String, val optionId: String?, val quantity: Int)
data class CustomerCartLine(val key: String, val product: StoreProduct, val optionId: String?, val customWeightGrams: Int?, val quantity: Int)

class MainActivity : FragmentActivity() {
    private var showNotificationHelp by mutableStateOf(false)
    private var notificationPermissionRequestInFlight = false
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        notificationPermissionRequestInFlight = false
        if (Build.VERSION.SDK_INT >= 33 && results[Manifest.permission.POST_NOTIFICATIONS] == false) {
            showNotificationHelp = true
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StoreTheme {
                Box(Modifier.fillMaxSize()) {
                    StoreScreenEntrance { CustomerScreen(intent.getStringExtra("order_id"), intent.getStringExtra("feedback_id"), intent.getStringExtra("product_id"), intent.getStringExtra("notification_title"), intent.getStringExtra("notification_body"), intent.getBooleanExtra("open_khata", false)) }
                    if (showNotificationHelp) {
                        AlertDialog(
                            onDismissRequest = {
                                showNotificationHelp = false
                                getSharedPreferences("customer_permissions", MODE_PRIVATE).edit().putBoolean("notification_help_dismissed_v1", true).apply()
                            },
                            title = { Text("Notifications band hain") },
                            text = { Text("Order updates aur store notifications paane ke liye Yaseen Kirana Store ki notification permission Settings mein allow karein.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    showNotificationHelp = false
                                    runCatching {
                                        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                                    }.onFailure {
                                        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
                                    }
                                }) { Text("Settings kholen") }
                            },
                            dismissButton = { TextButton(onClick = {
                                showNotificationHelp = false
                                getSharedPreferences("customer_permissions", MODE_PRIVATE).edit().putBoolean("notification_help_dismissed_v1", true).apply()
                            }) { Text("Abhi nahi") } }
                        )
                    }
                }
            }
        }
        val prefs = getSharedPreferences("customer_permissions", MODE_PRIVATE)
        if (!prefs.getBoolean("requested_v1", false)) {
            prefs.edit().putBoolean("requested_v1", true).apply()
            val requested = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
            notificationPermissionRequestInFlight = true
            permissionLauncher.launch(requested.toTypedArray())
        }
    }
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setContent {
            StoreTheme {
                Box(Modifier.fillMaxSize()) {
                    StoreScreenEntrance { CustomerScreen(intent.getStringExtra("order_id"), intent.getStringExtra("feedback_id"), intent.getStringExtra("product_id"), intent.getStringExtra("notification_title"), intent.getStringExtra("notification_body")) }
                    if (showNotificationHelp) {
                        AlertDialog(
                            onDismissRequest = { showNotificationHelp = false },
                            title = { Text("Notifications band hain") },
                            text = { Text("Order updates aur store notifications paane ke liye Yaseen Kirana Store ki notification permission Settings mein allow karein.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    showNotificationHelp = false
                                    runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
                                        .onFailure { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) } }
                                }) { Text("Settings kholen") }
                            },
                            dismissButton = { TextButton(onClick = { showNotificationHelp = false }) { Text("Abhi nahi") } }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= 33) {
            val permissionPrefs = getSharedPreferences("customer_permissions", MODE_PRIVATE)
            val notificationsAllowed = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (notificationsAllowed) {
                permissionPrefs.edit().putBoolean("notification_help_dismissed_v1", false).apply()
                showNotificationHelp = false
            } else if (!notificationPermissionRequestInFlight &&
                permissionPrefs.getBoolean("requested_v1", false) &&
                !permissionPrefs.getBoolean("notification_help_dismissed_v1", false)) {
                showNotificationHelp = true
            }
        }
        // Customer FCM registration is session-aware in CustomerScreen.
        // Do not re-register from last-order proof here: it would detach the active account session.
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun CustomerScreen(initialOrderId: String? = null, initialFeedbackId: String? = null, initialProductId: String? = null, initialNotificationTitle: String? = null, initialNotificationBody: String? = null, initialOpenKhata: Boolean = false) {
    val context = LocalContext.current
    val storeMotion = LocalStoreMotion.current
    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    val prefs = remember { context.getSharedPreferences("yaseen_customer", android.content.Context.MODE_PRIVATE) }
    val customerAccountSecurePrefs = remember(context) {
        runCatching {
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(context, "customer_shopping_account_session", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }.getOrNull()
    }
    var customerAccountToken by remember { mutableStateOf(customerAccountSecurePrefs?.getString("session_token", null).orEmpty()) }
    var customerAccountBiometricEnabled by remember { mutableStateOf(customerAccountSecurePrefs?.getBoolean("biometric_enabled", false) == true) }
    var customerAccountBiometricLocked by remember { mutableStateOf(customerAccountSecurePrefs?.getBoolean("biometric_enabled", false) == true && customerAccountSecurePrefs?.getString("session_token", null).orEmpty().isNotBlank()) }
    var customerAccountBiometricMessage by remember { mutableStateOf("") }
    var accountPinFallbackRequested by remember { mutableStateOf(false) }
    var showCustomerAccountDialog by remember { mutableStateOf(false) }
    var customerAccountEntryMode by remember { mutableStateOf("login") }
    val khataSecurePrefs = remember(context) {
        runCatching {
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(context, "customer_khata_session", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }.getOrNull()
    }
    var khataSessionToken by remember { mutableStateOf(khataSecurePrefs?.getString("session_token", null).orEmpty()) }
    var khataBiometricEnabled by remember { mutableStateOf(khataSecurePrefs?.getBoolean("biometric_enabled", false) == true) }
    var khataBiometricLocked by remember { mutableStateOf(khataSecurePrefs?.getBoolean("biometric_enabled", false) == true && khataSecurePrefs?.getString("session_token", null).orEmpty().isNotBlank()) }
    var khataRegisterMode by remember { mutableStateOf(true) }
    var khataNameInput by remember { mutableStateOf("") }
    var khataMobileInput by remember { mutableStateOf(khataSecurePrefs?.getString("customer_mobile", null).orEmpty()) }
    var khataPinInput by remember { mutableStateOf("") }
    var khataDeviceSecretHash by remember { mutableStateOf(khataSecurePrefs?.getString("device_secret_hash", null).orEmpty()) }
    var khataDeviceSessionToken by remember { mutableStateOf(khataSecurePrefs?.getString("device_session_token", null).orEmpty()) }
    var khataAmountInput by remember { mutableStateOf("") }
    var khataDescriptionInput by remember { mutableStateOf("") }
    var khataMessage by remember { mutableStateOf("Apna personal udhaar account yahan kholein.") }
    var khataLoading by remember { mutableStateOf(false) }
    var khataBalance by remember { mutableDoubleStateOf(0.0) }
    var khataCreditLimit by remember { mutableDoubleStateOf(200.0) }
    var khataPendingReserved by remember { mutableDoubleStateOf(0.0) }
    val khataAvailableCredit = (khataCreditLimit - khataBalance - khataPendingReserved).coerceAtLeast(0.0)
    var khataLedgerRows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var khataRequestRows by remember { mutableStateOf(emptyList<JSONObject>()) }
    var khataRefresh by remember { mutableIntStateOf(0) }
    val customerAccessKey = remember { (prefs.getString("order_access_key", null) ?: java.util.UUID.randomUUID().toString().replace("-", "") + java.util.UUID.randomUUID().toString().replace("-", "")).also { prefs.edit().putString("order_access_key", it).apply() } }
    val api = remember { StoreApi() }
    fun lastKnownCoordinates(): Pair<Double?, Double?> { return try { val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager; val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED; val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED; if(!fine&&!coarse) return Pair(null,null); Configuration.getInstance().userAgentValue=context.packageName; val loc=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).mapNotNull{provider->runCatching{lm.getLastKnownLocation(provider)}.getOrNull()}.maxByOrNull{it.time}; Pair(loc?.latitude,loc?.longitude) } catch(_:Exception){Pair(null,null)} }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    fun authenticateCustomerAccountBiometric(onSuccess: () -> Unit) {
        var activityContext: Context? = context
        while (activityContext !is FragmentActivity && activityContext is ContextWrapper) activityContext = activityContext.baseContext
        val host = activityContext as? FragmentActivity
        if (host == null) {
            customerAccountBiometricMessage = "Biometric unlock unavailable. PIN se login karein."
            return
        }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK
        if (BiometricManager.from(context).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            customerAccountBiometricMessage = "Fingerprint/Face unlock set nahi hai. PIN se login karein."
            return
        }
        val prompt = BiometricPrompt(host, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                customerAccountBiometricMessage = ""
                onSuccess()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                customerAccountBiometricMessage = "Unlock cancel hua. Dobara try karein ya PIN use karein."
            }
            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                customerAccountBiometricMessage = "Biometric match nahi hua. Dobara try karein."
            }
        })
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Shopping Account")
            .setSubtitle("Yaseen Kirana Store account ko securely kholein")
            .setAllowedAuthenticators(authenticators)
            .setNegativeButtonText("Cancel")
            .build()
        prompt.authenticate(promptInfo)
    }
    DisposableEffect(lifecycleOwner, customerAccountToken, customerAccountBiometricEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && customerAccountToken.isNotBlank() && customerAccountBiometricEnabled) {
                customerAccountBiometricLocked = true
                customerAccountBiometricMessage = ""
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun authenticateKhataBiometric(onSuccess: () -> Unit) {
        var activityContext: Context? = context
        while (activityContext !is FragmentActivity && activityContext is ContextWrapper) activityContext = activityContext.baseContext
        val host = activityContext as? FragmentActivity
        if (host == null) { khataMessage = "Biometric unlock unavailable. PIN se login karein."; return }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK
        val manager = BiometricManager.from(context)
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            khataMessage = "Fingerprint/Face Unlock ya phone screen lock set nahi hai. Khata PIN se continue karein."
            return
        }
        val prompt = BiometricPrompt(host, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                khataMessage = "Biometric unlock failed: $errString"
            }
        })
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock My Khata")
            .setSubtitle("Apne personal Khata ko secure tareeke se kholein")
            .setAllowedAuthenticators(authenticators)
        promptInfo.setNegativeButtonText("Cancel · Use Khata PIN")
        val info = promptInfo.build()
        prompt.authenticate(info)
    }
    DisposableEffect(lifecycleOwner, khataSessionToken, khataBiometricEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && khataSessionToken.isNotBlank() && khataBiometricEnabled) khataBiometricLocked = true
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    suspend fun retryPendingOrderAccessBinding() {
        val pendingOrderId = prefs.getString("pending_order_access_binding", null).orEmpty()
        val pendingMobile = prefs.getString("pending_order_access_mobile", null).orEmpty()
        if (pendingOrderId.isBlank() || pendingMobile.isBlank() || customerAccountToken.isBlank()) return
        if (!Regex("^[0-9a-fA-F-]{36}$").matches(pendingOrderId) ||
            pendingMobile.filter(Char::isDigit).length !in 10..15) return
        withContext(Dispatchers.IO) {
            api.bindCustomerOrderAccess(pendingOrderId, pendingMobile, customerAccessKey, api.customerAccountSessionHash(customerAccountToken))
        }
        prefs.edit()
            .remove("pending_order_access_binding")
            .remove("pending_order_access_mobile")
            .apply()
    }
    LaunchedEffect(customerAccountToken) {
        runCatching { retryPendingOrderAccessBinding() }
            .onFailure { android.util.Log.w("CustomerAccount", "Pending order access binding will retry on next app open.", it) }
    }
    suspend fun refreshCustomerKhata() {
        if (khataSessionToken.isBlank()) return
        khataLoading = true
        try {
            val data = withContext(Dispatchers.IO) {
                api.customerKhata("me", JSONObject().put("session_token", khataSessionToken))
            }
            if (!data.optBoolean("ok")) throw IOException(data.optString("error", "Khata load nahi hua."))
            khataBalance = data.optDouble("balance", 0.0)
            val khataCustomer = data.optJSONObject("customer") ?: JSONObject()
            khataCreditLimit = khataCustomer.optDouble("credit_limit", 200.0)
            khataPendingReserved = data.optDouble("pending_reserved_amount", 0.0)
            val ledger = data.optJSONArray("ledger") ?: JSONArray()
            khataLedgerRows = (0 until ledger.length()).mapNotNull { ledger.optJSONObject(it) }
            val requests = data.optJSONArray("requests") ?: JSONArray()
            khataRequestRows = (0 until requests.length()).mapNotNull { requests.optJSONObject(it) }
            khataMessage = "Khata updated."
        } catch (error: Exception) {
            val detail = error.message ?: "Khata load nahi hua."
            if (detail.contains("session", true) || detail.contains("PIN se login", true)) {
                khataSecurePrefs?.edit()?.remove("session_token")?.apply()
                khataSessionToken = ""
            }
            khataMessage = detail
        } finally { khataLoading = false }
    }
    var products by remember { mutableStateOf(emptyList<StoreProduct>()) }
    var approvedReviews by remember { mutableStateOf(emptyList<JSONObject>()) }
    var categories by remember { mutableStateOf(emptyList<StoreCategory>()) }
    var banners by remember { mutableStateOf(emptyList<StoreBanner>()) }
    var festivalCampaigns by remember { mutableStateOf(emptyList<StoreFestivalCampaign>()) }
    var festivalCampaignsError by remember { mutableStateOf(false) }
    var offers by remember { mutableStateOf(emptyList<StoreOffer>()) }
    var storeSettings by remember { mutableStateOf(JSONObject()) }
    var siteTheme by remember { mutableStateOf(JSONObject()) }
    var siteThemeLoaded by remember { mutableStateOf(false) }
    var claimedOfferId by remember { mutableStateOf<String?>(null) }
    var priceOptions by remember { mutableStateOf<Map<String, List<StorePriceOption>>>(emptyMap()) }
    var productPricing by remember { mutableStateOf<Map<String, StoreProductPricing>>(emptyMap()) }
    val customWeights = remember { mutableStateMapOf<String, String>() }
    val selectedOptions = remember { mutableStateMapOf<String, String>() }
    var expandedOptionsFor by remember { mutableStateOf<String?>(null) }
    var selectedProductDetail by remember { mutableStateOf<StoreProduct?>(null) }
    var query by remember { mutableStateOf("") }
    var appliedQuery by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            appliedQuery = ""
            return@LaunchedEffect
        }
        delay(160)
        appliedQuery = query
    }
    var brandFilter by remember { mutableStateOf("") }
    var budgetLimit by remember { mutableDoubleStateOf(0.0) }
    var customBudgetInput by remember { mutableStateOf("") }
    var photoMatchIds by remember { mutableStateOf<Set<String>?>(null) }
    var photoSearchBusy by remember { mutableStateOf(false) }
    var photoSearchMessage by remember { mutableStateOf("") }
    val photoResultsRequester = remember { BringIntoViewRequester() }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableIntStateOf(if (initialOpenKhata) 6 else if (!initialOrderId.isNullOrBlank()) 2 else if (!initialFeedbackId.isNullOrBlank()) 5 else 0) }
    var lastBackPressedAt by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = true) {
        when {
            selectedProductDetail != null -> selectedProductDetail = null
            selectedCategory != null -> selectedCategory = null
            activeTab != 0 -> { activeTab = 0; lastBackPressedAt = 0L }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressedAt < 2000L) (context as? FragmentActivity)?.finish()
                else { lastBackPressedAt = now; android.widget.Toast.makeText(context, "Exit ke liye dobara Back dabayein", android.widget.Toast.LENGTH_SHORT).show() }
            }
        }
    }
    LaunchedEffect(activeTab, khataSessionToken, khataBiometricEnabled) {
        if (activeTab != 6 && khataSessionToken.isNotBlank() && khataBiometricEnabled) khataBiometricLocked = true
    }
    LaunchedEffect(activeTab, khataSessionToken, khataRefresh) {
        if (activeTab == 6 && khataSessionToken.isNotBlank()) refreshCustomerKhata()
    }
    LaunchedEffect(khataDeviceSecretHash, khataDeviceSessionToken) {
        if (khataSessionToken.isNotBlank() || khataDeviceSecretHash.isBlank() || khataDeviceSessionToken.isBlank()) return@LaunchedEffect
        while (true) {
            delay(5000)
            try {
                val result = withContext(Dispatchers.IO) {
                    api.customerKhata("claim-access", JSONObject().put("device_secret_hash", khataDeviceSecretHash).put("session_token", khataDeviceSessionToken))
                }
                when (result.optString("status")) {
                    "approved" -> {
                        khataSessionToken = result.optString("session_token")
                        khataBiometricLocked = khataBiometricEnabled
                        khataSecurePrefs?.edit()?.putString("session_token", khataSessionToken)?.putString("customer_mobile", result.optString("customer_mobile"))?.remove("device_secret_hash")?.remove("device_session_token")?.apply()
                        khataDeviceSecretHash = ""
                        khataDeviceSessionToken = ""
                        khataMessage = "Khata approve ho gaya. Aapka account khul raha hai…"
                        khataRefresh++
                        break
                    }
                    "rejected", "expired" -> {
                        khataSecurePrefs?.edit()?.remove("device_secret_hash")?.remove("device_session_token")?.apply()
                        khataDeviceSecretHash = ""
                        khataDeviceSessionToken = ""
                        khataMessage = result.optString("error", "Khata access request approve nahi hui.")
                        break
                    }
                    else -> khataMessage = "Admin approval ka intezar hai. Approve hote hi Khata khul jayega."
                }
            } catch (error: Exception) {
                khataMessage = error.message ?: "Approval status check nahi ho paya. Internet check karein."
            }
        }
    }
    LaunchedEffect(customerAccountToken, khataSessionToken) {
        // Every installed customer app can receive store-wide campaigns.
        // Only a verified shopping-account session is linked to order-status pushes.
        runCatching {
            withContext(Dispatchers.IO) {
                val token = Tasks.await(FirebaseMessaging.getInstance().token)
                val accountMobile = if (customerAccountToken.isNotBlank()) {
                    val account = api.customerAccount("me", sessionToken = customerAccountToken)
                    if (!account.optBoolean("ok")) throw IOException(account.optString("error", "Customer session verify nahi hua."))
                    account.optJSONObject("customer")?.optString("customer_mobile").orEmpty()
                } else null
                val khataMobile = khataSecurePrefs?.getString("customer_mobile", null)
                val mobile = accountMobile?.takeIf { it.isNotBlank() } ?: khataMobile
                api.registerFcmToken(
                    token,
                    role = "customer",
                    customerMobile = mobile,
                    khataSessionToken = khataSessionToken.takeIf { it.isNotBlank() },
                    customerAccountSessionToken = customerAccountToken.takeIf { it.isNotBlank() }
                )
                prefs.edit().putString("registered_fcm_token", token)
                    .putLong("fcm_registered_at", System.currentTimeMillis())
                    .remove("pending_fcm_token").apply()
            }
        }.onFailure {
            android.util.Log.w("CustomerFCM", "FCM registration will retry on next app open or account change.", it)
        }
    }
    var wishlistOnly by remember { mutableStateOf(false) }
    var moreActionsExpanded by remember { mutableStateOf(false) }
    val voiceSearchLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            query = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        }
    }
    val photoSearchLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            photoMatchIds = null
            photoSearchBusy = true
            photoSearchMessage = "Photo ko samajh kar products match kiye ja rahe hain…"
            scope.launch {
                try {
                    val imageBase64 = withContext(Dispatchers.IO) {
                        val resolver = context.contentResolver
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Selected photo read nahi ho paayi.")
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
                        val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                            ?: throw IOException("Photo decode nahi ho paayi. Dusri image try karein.")
                        val bytes = try {
                            val scaled = if (maxOf(decoded.width, decoded.height) > 1024) {
                                val scale = 1024.0 / maxOf(decoded.width, decoded.height)
                                Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
                            } else decoded
                            try {
                                ByteArrayOutputStream().use { output ->
                                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)) throw IOException("Photo compress nahi ho paayi.")
                                    output.toByteArray()
                                }
                            } finally {
                                if (scaled !== decoded) scaled.recycle()
                            }
                        } finally {
                            decoded.recycle()
                        }
                        if (bytes.size > 5_000_000) throw IOException("Photo size badi hai. Chhoti photo try karein.")
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                    val matches = withContext(Dispatchers.IO) { api.searchProductsByPhoto(imageBase64, products, categories) }
                    photoMatchIds = matches.map { it.productId }.filter { id -> products.any { it.id == id } }.toSet()
                    val matchedProducts = products.filter { it.id in photoMatchIds.orEmpty() }
                    val unavailableMatches = matchedProducts.count { !it.available || it.stockQty <= 0.0 }
                    query = ""
                    selectedCategory = null
                    wishlistOnly = false
                    activeTab = 0
                    photoSearchMessage = if (photoMatchIds.isNullOrEmpty()) {
                        "Is photo se milta-julta product catalogue mein nahi mila."
                    } else {
                        "Photo se " + photoMatchIds!!.size + " matching product(s) mile." +
                            if (unavailableMatches > 0) " • $unavailableMatches out of stock." else ""
                    }
                } catch (e: Exception) {
                    photoSearchMessage = e.message?.take(180) ?: "Photo search abhi available nahi hai. Dobara try karein."
                } finally {
                    photoSearchBusy = false
                }
            }
        }
    }
    LaunchedEffect(photoMatchIds) {
        if (photoMatchIds != null) {
            delay(180)
            photoResultsRequester.bringIntoView()
        }
    }
    var info by remember { mutableStateOf("Rozmarra ka samaan, bharose ke saath.") }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackName by remember { mutableStateOf("") }
    var feedbackType by remember { mutableStateOf("service") }
    var feedbackRating by remember { mutableIntStateOf(5) }
    var feedbackText by remember { mutableStateOf("") }
    var feedbackOrderId by remember { mutableStateOf("") }
    var feedbackOrderMenu by remember { mutableStateOf(false) }
    var feedbackBusy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var catalogError by remember { mutableStateOf(false) }
    var catalogRetry by remember { mutableIntStateOf(0) }
    var pricingLoadError by remember { mutableStateOf(false) }
    var pricingRetry by remember { mutableIntStateOf(0) }
    var reviewsLoadError by remember { mutableStateOf(false) }
    var reviewsRetry by remember { mutableIntStateOf(0) }
    var stockAlertBusyProductId by remember { mutableStateOf<String?>(null) }
    val stockAlertMessages = remember { mutableStateMapOf<String, String>() }
    val cart = remember { mutableStateMapOf<String, Int>() }
    var wishlistIds by remember { mutableStateOf(setOf<String>()) }
    var showClearWishlistConfirm by remember { mutableStateOf(false) }
    var rationItems by remember { mutableStateOf(emptyList<MonthlyRationItem>()) }
    var rationProductId by remember { mutableStateOf("") }
    var rationOptionId by remember { mutableStateOf("") }
    var rationQuantity by remember { mutableStateOf("1") }
    val rationMonth = remember { java.text.SimpleDateFormat("yyyy-MM", Locale.US).format(java.util.Date()) }
    var rationLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val savedMonth = prefs.getString("monthly_ration_month", rationMonth) ?: rationMonth
        val saved = runCatching { JSONArray(prefs.getString("monthly_ration_items", "[]") ?: "[]") }.getOrDefault(JSONArray())
        if (savedMonth != rationMonth) {
            val archive = runCatching { JSONObject(prefs.getString("monthly_ration_archive", "{}") ?: "{}") }.getOrDefault(JSONObject())
            archive.put(savedMonth, saved)
            prefs.edit().putString("monthly_ration_archive", archive.toString()).putString("monthly_ration_month", rationMonth).putString("monthly_ration_items", "[]").apply()
            rationItems = emptyList()
        } else {
            rationItems = (0 until saved.length()).mapNotNull { i ->
                saved.optJSONObject(i)?.let { row ->
                    val id = row.optString("product_id")
                    if (id.isBlank()) null else MonthlyRationItem(id, row.optString("option_id").takeIf { it.isNotBlank() && it != "null" }, row.optInt("quantity", 1).coerceAtLeast(1))
                }
            }
        }
        rationLoaded = true
    }
    LaunchedEffect(rationItems, rationLoaded) {
        if (rationLoaded) {
            val json = JSONArray()
            rationItems.forEach { row -> json.put(JSONObject().put("product_id", row.productId).put("option_id", row.optionId ?: JSONObject.NULL).put("quantity", row.quantity)) }
            prefs.edit().putString("monthly_ration_month", rationMonth).putString("monthly_ration_items", json.toString()).apply()
        }
    }
    var wishlistLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        wishlistIds = runCatching {
            val stored = JSONArray(prefs.getString("wishlist_ids", "[]") ?: "[]")
            (0 until stored.length()).mapNotNull { stored.optString(it).takeIf(String::isNotBlank) }.toSet()
        }.getOrDefault(emptySet())
        wishlistLoaded = true
    }
    LaunchedEffect(wishlistIds, wishlistLoaded) {
        // Do not persist the initial empty Compose state before saved IDs are restored.
        if (wishlistLoaded) {
            prefs.edit().putString("wishlist_ids", JSONArray(wishlistIds.toList()).toString()).apply()
        }
    }
    var cartLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { val options = JSONObject(prefs.getString("cart_options", "{}") ?: "{}"); options.keys().forEach { selectedOptions[it] = options.optString(it) } }; runCatching { val weights = JSONObject(prefs.getString("cart_weights", "{}") ?: "{}"); weights.keys().forEach { customWeights[it] = weights.optString(it) } }; val saved = prefs.getString("cart", null); if (!saved.isNullOrBlank()) runCatching { val obj = JSONObject(saved); obj.keys().forEach { key -> val quantity = obj.optInt(key).coerceAtLeast(0); if (quantity > 0) { val migratedKey = if (key.contains("::")) key else { val option = selectedOptions[key]; val weight = customWeights[key]; "$key::${if (!option.isNullOrBlank()) "option:$option" else if (!weight.isNullOrBlank()) "weight:$weight" else "default"}" }; cart[migratedKey] = quantity } } }; cartLoaded = true; if (initialOpenKhata) activeTab = 6 else if (!initialOrderId.isNullOrBlank()) activeTab = 2 else if (!initialFeedbackId.isNullOrBlank()) activeTab = 5 }
    LaunchedEffect(cart.toMap(), cartLoaded) { if (cartLoaded) prefs.edit().putString("cart", JSONObject().apply { cart.forEach { (k,v) -> put(k,v) } }.toString()).apply() }
    LaunchedEffect(selectedOptions.toMap(), customWeights.toMap(), cartLoaded) { if (cartLoaded) prefs.edit().putString("cart_options", JSONObject().apply { selectedOptions.forEach { (k,v) -> put(k,v) } }.toString()).putString("cart_weights", JSONObject().apply { customWeights.forEach { (k,v) -> put(k,v) } }.toString()).apply() }
    val money = remember { NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 } }

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { api.publicSiteTheme() } }
            .onSuccess { siteTheme = it; siteThemeLoaded = true }
    }

    LaunchedEffect(catalogRetry) {
        loading = true
        catalogError = false
        try {
            val result = coroutineScope {
                // Keep the startup requests parallel while limiting simultaneous Supabase
                // calls on slower mobile networks and shared connections.
                val requestGate = Semaphore(3)
                suspend fun <T> guardedRequest(block: suspend () -> T): T =
                    requestGate.withPermit { block() }
                val productTask = async(Dispatchers.IO) { guardedRequest { api.products() } }
                val categoryTask = async(Dispatchers.IO) { guardedRequest { api.categories() } }
                val bannerTask = async(Dispatchers.IO) { guardedRequest { api.banners() } }
                val offerTask = async(Dispatchers.IO) { guardedRequest { api.offers() } }
                val settingsTask = async(Dispatchers.IO) { guardedRequest { api.publicStoreSettings() } }
                listOf(productTask.await(), categoryTask.await(), bannerTask.await(), offerTask.await(), settingsTask.await())
            }
            @Suppress("UNCHECKED_CAST")
            products = result[0] as List<StoreProduct>
            if (!initialProductId.isNullOrBlank()) selectedProductDetail = products.firstOrNull { it.id == initialProductId }
            categories = result[1] as List<StoreCategory>
            banners = result[2] as List<StoreBanner>
            val now = System.currentTimeMillis()
            offers = (result[3] as List<StoreOffer>).filter { offer ->
                val starts = offer.startsAt?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                val ends = offer.endsAt?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                (starts == null || starts <= now) && (ends == null || ends >= now)
            }
            storeSettings = result[4] as JSONObject
            info = "${products.size} products • ${categories.size} categories"
        } catch (e: Exception) {
            catalogError = true
            info = "Store connection: ${e.message ?: "Please try again"}"
        } finally { loading = false }
    }

    LaunchedEffect(catalogRetry) {
        try {
            festivalCampaigns = withContext(Dispatchers.IO) { api.festivalCampaigns() }
            festivalCampaignsError = false
        } catch (_: Exception) {
            festivalCampaignsError = true
        }
    }

    LaunchedEffect(reviewsRetry) {
        try {
            val reviewArray = withContext(Dispatchers.IO) { api.approvedProductReviews() }
            approvedReviews = (0 until reviewArray.length()).mapNotNull { reviewArray.optJSONObject(it) }
            reviewsLoadError = false
        } catch (_: Exception) {
            reviewsLoadError = true
        }
    }

    val searchTerms = appliedQuery.trim().lowercase(Locale.ROOT).split(Regex("[\\s,،;]+")).filter { it.isNotBlank() }
    val selectedCategoryRow = categories.firstOrNull { it.id == selectedCategory }
    val selectedChildIds = if (selectedCategoryRow != null && selectedCategoryRow.parentId == null) categories.filter { it.parentId == selectedCategoryRow.id }.map { it.id }.toSet() else emptySet()
    val filtered = products.mapNotNull { p ->
        val searchable = listOf(p.nameEn, p.nameHi, p.descriptionHi, p.descriptionEn, p.searchKeywords.orEmpty(), p.sku.orEmpty())
            .joinToString(" ").lowercase(Locale.ROOT)
        val matchedTerms = searchTerms.count { term -> searchable.contains(term) }
        val categoryVisible = selectedCategory == null || p.categoryId == selectedCategory || p.categoryId in selectedChildIds
        val bestAvailablePrice = (listOf(p.price) + priceOptions[p.id].orEmpty().map { it.price }).filter { it > 0.0 }.minOrNull() ?: p.price
        val brandVisible = brandFilter.isBlank() || p.brand?.equals(brandFilter, ignoreCase = true) == true
        val budgetVisible = budgetLimit <= 0.0 || bestAvailablePrice <= budgetLimit
        val visible = categoryVisible && brandVisible && budgetVisible &&
            (!wishlistOnly || p.id in wishlistIds) &&
            (photoMatchIds == null || p.id in photoMatchIds!!) &&
            (searchTerms.isEmpty() || matchedTerms > 0)
        if (visible) p to matchedTerms else null
    }.sortedByDescending { if (searchTerms.isNotEmpty()) it.second else 0 }
        .map { it.first }
    LaunchedEffect(products, pricingRetry) {
        if (products.isNotEmpty()) {
            // Fetch pricing in small concurrent batches: much faster than one request per
            // product in sequence, without flooding Supabase when the catalog is large.
            val pricingResults = withContext(Dispatchers.IO) {
                products.chunked(6).flatMap { batch ->
                    coroutineScope {
                        batch.map { product ->
                            async(Dispatchers.IO) {
                                val options = runCatching { api.priceOptions(product.id) }
                                val pricing = runCatching { api.productPricing(product.id) }
                                Triple(product.id, options, pricing)
                            }
                        }.awaitAll()
                    }
                }
            }
            // Keep the last known-good rates for products whose refresh failed.
            // A temporary network error must not make a priced product look like it has no options.
            val loaded = pricingResults.mapNotNull { (id, options, _) ->
                options.getOrNull()?.let { id to it }
            }.toMap()
            val pricing = pricingResults.mapNotNull { (id, _, result) ->
                result.getOrNull()?.let { id to it }
            }.toMap()
            priceOptions = priceOptions + loaded
            productPricing = productPricing + pricing
            pricingLoadError = pricingResults.any { it.second.isFailure || it.third.isFailure }
            loaded.forEach { (productId, options) ->
                if (selectedOptions[productId].isNullOrBlank() && options.isNotEmpty()) selectedOptions[productId] = options.first().id
            }
        } else {
            pricingLoadError = false
            priceOptions = emptyMap()
            productPricing = emptyMap()
        }
    }
    fun cartKey(productId: String): String { val optionId = selectedOptions[productId]; val customWeight = if (optionId.isNullOrBlank() && productPricing[productId]?.customWeightEnabled == true) customWeights[productId]?.toIntOrNull() else null; val variant = when { !optionId.isNullOrBlank() -> "option:$optionId"; customWeight != null -> "weight:$customWeight"; else -> "default" }; return "$productId::$variant" }
    fun massInGrams(label: String): Double? {
        val match = Regex("^\\s*([0-9]+(?:\\.[0-9]+)?)?\\s*(kg|kgs|kilo|kilogram|kilograms|g|gm|gms|gram|grams|किलो|किलोग्राम|ग्राम)\\s*$", RegexOption.IGNORE_CASE).matchEntire(label) ?: return null
        val amount = match.groupValues[1].toDoubleOrNull() ?: 1.0
        val unit = match.groupValues[2].lowercase(Locale.ROOT)
        return if (unit in setOf("kg","kgs","kilo","kilogram","kilograms","किलो","किलोग्राम")) amount * 1000.0 else amount
    }
    fun stockUseForVariant(product: StoreProduct, variant: String, quantity: Int): Double {
        val selectedLabel = when {
            variant.startsWith("weight:") -> variant.removePrefix("weight:") + "g"
            variant.startsWith("option:") -> priceOptions[product.id].orEmpty().firstOrNull { it.id == variant.removePrefix("option:") }?.label ?: product.unit
            else -> product.unit
        }
        val baseGrams = massInGrams(product.unit)
        val selectedGrams = massInGrams(selectedLabel)
        return if (baseGrams != null && selectedGrams != null && baseGrams > 0) quantity * selectedGrams / baseGrams else quantity.toDouble()
    }
    fun cartStockUsed(productId: String): Double {
        val product = products.firstOrNull { it.id == productId } ?: return 0.0
        return cart.entries.filter { it.key.substringBefore("::") == productId }.sumOf { (key, qty) ->
            stockUseForVariant(product, key.substringAfter("::", "default"), qty)
        }
    }
    fun addProductToCart(productId: String, key: String, quantity: Int = 1): Boolean {
        val product = products.firstOrNull { it.id == productId } ?: return false
        val variant = key.substringAfter("::", "default")
        val used = cartStockUsed(productId)
        val requested = stockUseForVariant(product, variant, quantity)
        if (!product.available || product.stockQty <= 0.0 || used + requested > product.stockQty + 0.0001) {
            val remaining = (product.stockQty - used).coerceAtLeast(0.0)
            info = if (remaining > 0.0) "Sirf $remaining ${product.unit} stock mein bacha hai. Isse zyada cart mein add nahi kar sakte." else "Is product ka stock khatam ho gaya hai."
            return false
        }
        cart[key] = (cart[key] ?: 0) + quantity
        info = "${product.nameEn} cart mein add ho gaya. Available stock: ${(product.stockQty - used - requested).coerceAtLeast(0.0)} ${product.unit}."
        return true
    }
    LaunchedEffect(products, cartLoaded) {
        if (cartLoaded && products.isNotEmpty()) {
            var adjusted = false
            for (product in products) {
                var used = 0.0
                val keys = cart.keys.filter { it.substringBefore("::") == product.id }.toList()
                for (key in keys) {
                    val variant = key.substringAfter("::", "default")
                    val current = cart[key] ?: continue
                    val perUnit = stockUseForVariant(product, variant, 1)
                    val allowed = if (perUnit > 0.0) minOf(current, kotlin.math.floor(((product.stockQty - used).coerceAtLeast(0.0) / perUnit) + 0.0001).toInt()) else current
                    if (allowed <= 0) { cart.remove(key); adjusted = true }
                    else {
                        if (allowed < current) { cart[key] = allowed; adjusted = true }
                        used += perUnit * allowed
                    }
                }
            }
            if (adjusted) info = "Cart stock ke hisaab se update kar diya gaya hai."
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            runCatching { withContext(Dispatchers.IO) { api.products() } }
                .onSuccess { latestProducts -> if (latestProducts != products) products = latestProducts }
        }
    }
    fun effectivePrice(product: StoreProduct): Double {
        val pricing = productPricing[product.id]
        val grams = customWeights[product.id]?.toIntOrNull() ?: pricing?.minGrams ?: 100
        val weightRate = pricing?.ratePerKg
        if (pricing?.customWeightEnabled == true && weightRate != null && selectedOptions[product.id].isNullOrBlank()) return weightRate * grams / 1000.0
        val configuredSinglePrice = pricing?.singleUnitPrice
        if (pricing?.mode == "single_unit" && configuredSinglePrice != null) return configuredSinglePrice
        val selectedId = selectedOptions[product.id]
        return priceOptions[product.id].orEmpty().firstOrNull { it.id == selectedId }?.price ?: pricing?.singleUnitPrice ?: product.price
    }
    fun effectiveLabel(product: StoreProduct): String {
        val pricing = productPricing[product.id]
        if (pricing?.customWeightEnabled == true && selectedOptions[product.id].isNullOrBlank()) return (customWeights[product.id]?.toIntOrNull() ?: pricing.minGrams).toString() + " g"
        return priceOptions[product.id].orEmpty().firstOrNull { it.id == selectedOptions[product.id] }?.label ?: product.unit
    }
    fun effectiveLineTotal(product: StoreProduct, quantity: Int): Double {
        val pricing = productPricing[product.id]
        if (pricing?.customWeightEnabled == true && pricing.ratePerKg != null) return effectivePrice(product) * quantity
        val singlePrice = pricing?.singleUnitPrice
        val bundleQty = pricing?.bundleQuantity
        val bundlePrice = pricing?.bundlePrice
        if ((pricing?.mode == "quantity" || pricing?.mode == "bundle") && singlePrice != null && bundleQty != null && bundlePrice != null && selectedOptions[product.id] == null) {
            val bundleCount = quantity / bundleQty
            val remainder = quantity % bundleQty
            return bundleCount * bundlePrice + remainder * singlePrice
        }
        return effectivePrice(product) * quantity
    }
    val cartLines = cart.entries.mapNotNull { (key, quantity) ->
        if (quantity <= 0) return@mapNotNull null
        val productId = key.substringBefore("::")
        val variant = key.substringAfter("::", "default")
        val product = products.firstOrNull { it.id == productId } ?: return@mapNotNull null
        val optionId = variant.takeIf { it.startsWith("option:") }?.removePrefix("option:")
        val customWeight = variant.takeIf { it.startsWith("weight:") }?.removePrefix("weight:")?.toIntOrNull()
        CustomerCartLine(key, product, optionId, customWeight, quantity)
    }
    fun cartLineLabel(line: CustomerCartLine): String = line.optionId?.let { id -> priceOptions[line.product.id].orEmpty().firstOrNull { it.id == id }?.label } ?: line.customWeightGrams?.let { "$it g" } ?: line.product.unit
    fun cartLinePrice(line: CustomerCartLine): Double = line.optionId?.let { id -> priceOptions[line.product.id].orEmpty().firstOrNull { it.id == id }?.price } ?: line.customWeightGrams?.let { grams -> (productPricing[line.product.id]?.ratePerKg ?: 0.0) * grams / 1000.0 } ?: (productPricing[line.product.id]?.singleUnitPrice ?: line.product.price)
    fun cartLineTotal(line: CustomerCartLine): Double {
        val pricing = productPricing[line.product.id]
        val singleUnitPrice = pricing?.singleUnitPrice
        val bundleQuantity = pricing?.bundleQuantity
        val bundlePrice = pricing?.bundlePrice
        if (line.optionId == null && line.customWeightGrams == null && (pricing?.mode == "quantity" || pricing?.mode == "bundle") && singleUnitPrice != null && bundleQuantity != null && bundlePrice != null) {
            val bundles = line.quantity / bundleQuantity
            return bundles * bundlePrice + (line.quantity % bundleQuantity) * singleUnitPrice
        }
        return cartLinePrice(line) * line.quantity
    }
    val cartCount = cart.values.sum()
    val cartTotal = cartLines.sumOf { cartLineTotal(it) }
    val claimedOffer = offers.firstOrNull { it.id == claimedOfferId }
    val claimedOfferProduct = claimedOffer?.rewardProductId?.let { rewardId -> products.firstOrNull { it.id == rewardId } }
    val payableCartTotal = cartTotal + (claimedOffer?.rewardPrice ?: 0.0)
    val shopSettings = storeSettings.optJSONObject("shop") ?: JSONObject()
    val deliverySettings = storeSettings.optJSONObject("delivery") ?: JSONObject()
    val paymentSettings = storeSettings.optJSONObject("payment") ?: JSONObject()
    var availabilityNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); availabilityNow = System.currentTimeMillis() } }
    val shopAvailability = remember(shopSettings, availabilityNow) { evaluateShopAvailability(shopSettings, availabilityNow) }
    val shopIsOpen = shopAvailability.acceptingOrders
    val homeDeliveryAvailable = shopIsOpen && shopSettings.optBoolean("delivery_orders_enabled", true) && deliverySettings.optBoolean("delivery_enabled", true)
    val pickupAvailable = shopIsOpen && shopSettings.optBoolean("pickup_orders_enabled", true)
    val upiAvailable = paymentSettings.optBoolean("upi_enabled", true)
    LaunchedEffect(cartTotal, claimedOfferId, offers) { if (claimedOffer != null && cartTotal < claimedOffer.minimumOrder) claimedOfferId = null }
    var showCheckout by remember { mutableStateOf(false) }
    var checkoutBusy by remember { mutableStateOf(false) }
    var checkoutMessage by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var customerMobile by remember { mutableStateOf(prefs.getString("mobile", "") ?: "") }
    var editingOrdersMobile by remember { mutableStateOf((prefs.getString("mobile", "") ?: "").filter(Char::isDigit).length != 10) }
    LaunchedEffect(customerMobile) {
        val mobile = customerMobile.filter(Char::isDigit)
        if (mobile.length in 10..15) prefs.edit().putString("mobile", mobile).apply()
    }
    var deliveryAddress by remember { mutableStateOf("") }
    val addressStoragePrefix = remember(customerMobile) {
        "saved_address_" + customerMobile.filter(Char::isDigit).ifBlank { "guest" }
    }
    var savedAddresses by remember { mutableStateOf(emptyList<String>()) }
    var savedAddressLabels by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var savedAddressCoordinates by remember { mutableStateOf<Map<String, Pair<Double?, Double?>>>(emptyMap()) }
    var newAddressLabel by remember { mutableStateOf("Home") }
    var selectedSavedAddress by remember { mutableStateOf<String?>(null) }
    var addressMenuExpanded by remember { mutableStateOf(false) }
    var showAddressMapPicker by remember { mutableStateOf(false) }
    var addressMapView by remember { mutableStateOf<MapView?>(null) }
    var selectedAddressLatitude by remember { mutableStateOf<Double?>(null) }
    var selectedAddressLongitude by remember { mutableStateOf<Double?>(null) }
    var addressMapCenter by remember { mutableStateOf(GeoPoint(25.777084, 73.318581)) }
    LaunchedEffect(addressStoragePrefix) {
        val addressKey = "$addressStoragePrefix.addresses"
        val labelsKey = "$addressStoragePrefix.labels"
        val coordinatesKey = "$addressStoragePrefix.coordinates"
        // One-time migration of pre-scoped addresses for the currently saved customer mobile.
        if (customerMobile.filter(Char::isDigit).isNotBlank() &&
            !prefs.contains(addressKey)
        ) {
            prefs.edit()
                .putString(addressKey, prefs.getString("saved_addresses", "[]") ?: "[]")
                .putString(labelsKey, prefs.getString("saved_address_labels", "{}") ?: "{}")
                .putString(coordinatesKey, prefs.getString("saved_address_coordinates", "{}") ?: "{}")
                .remove("saved_addresses")
                .remove("saved_address_labels")
                .remove("saved_address_coordinates")
                .apply()
        }
        savedAddresses = runCatching {
            val stored = JSONArray(prefs.getString(addressKey, "[]") ?: "[]")
            (0 until stored.length()).mapNotNull { stored.optString(it).takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList())
        savedAddressLabels = runCatching {
            val stored = JSONObject(prefs.getString(labelsKey, "{}") ?: "{}")
            buildMap { stored.keys().forEach { key -> put(key, stored.optString(key).ifBlank { "Other" }) } }
        }.getOrDefault(emptyMap())
        savedAddressCoordinates = runCatching {
            val stored = JSONObject(prefs.getString(coordinatesKey, "{}") ?: "{}")
            buildMap {
                stored.keys().forEach { key ->
                    val point = stored.optJSONObject(key) ?: JSONObject()
                    put(key, Pair(point.optDouble("latitude").takeIf { point.has("latitude") && !point.isNull("latitude") }, point.optDouble("longitude").takeIf { point.has("longitude") && !point.isNull("longitude") }))
                }
            }
        }.getOrDefault(emptyMap())
        if (selectedSavedAddress?.let { it !in savedAddresses } == true) selectedSavedAddress = null
    }
    var pickupTime by remember { mutableStateOf("") }
    var customerNote by remember { mutableStateOf("") }
    var orderType by remember { mutableStateOf("home_delivery") }
    var slotAvailability by remember { mutableStateOf<StoreSlotAvailability?>(null) }
    var slotLoading by remember { mutableStateOf(false) }
    var slotError by remember { mutableStateOf("") }
    var selectedDeliverySlotId by remember { mutableStateOf<String?>(null) }
    var keepItemsTogether by remember { mutableStateOf(false) }
    var separateHeavyLight by remember { mutableStateOf(false) }
    var cleaningAwayFromFood by remember { mutableStateOf(false) }
    var lessPlastic by remember { mutableStateOf(false) }
    var packingNote by remember { mutableStateOf("") }
    val deliverySlotEnabled = slotAvailability?.enabled == true
    LaunchedEffect(showCheckout, orderType) {
        if (showCheckout) {
            slotLoading = true
            slotError = ""
            try {
                val result = withContext(Dispatchers.IO) { api.availableSlots(orderType) }
                slotAvailability = result
                if (selectedDeliverySlotId?.let { id -> result.slots.none { it.id == id } } != false) selectedDeliverySlotId = null
            } catch (e: Exception) {
                slotAvailability = null
                selectedDeliverySlotId = null
                slotError = e.message ?: "Time slots load nahi hue. Retry karein."
            } finally { slotLoading = false }
        } else {
            selectedDeliverySlotId = null
        }
    }
    val deliveryFeeEstimate = if (orderType == "home_delivery" && payableCartTotal < deliverySettings.optDouble("free_delivery_minimum", 800.0)) deliverySettings.optDouble("delivery_charge", 20.0) else 0.0
    var paymentMethod by remember { mutableStateOf("cash") }
    var customerOrders by remember { mutableStateOf(emptyList<JSONObject>()) }
    var complaintOrder by remember { mutableStateOf<JSONObject?>(null) }
    var complaintItemName by remember { mutableStateOf("") }
    var complaintType by remember { mutableStateOf("damaged") }
    var complaintDescription by remember { mutableStateOf("") }
    var complaintPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val complaintPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> complaintPhotoUri = uri }
    var complaintBusy by remember { mutableStateOf(false) }
    var ordersLoading by remember { mutableStateOf(false) }
    var ordersError by remember { mutableStateOf(false) }
    var ordersMessage by remember { mutableStateOf("Login ke baad aapke orders yahan automatically dikhenge.") }
    fun verifyAndUnlockCustomerAccount() {
        scope.launch {
            val token = customerAccountToken
            if (token.isBlank()) {
                customerAccountBiometricMessage = "Session nahi mili. 6-digit PIN se login karein."
                return@launch
            }
            customerAccountBiometricMessage = "Account session verify ho raha hai..."
            try {
                val response = withContext(Dispatchers.IO) { api.customerAccount("me", sessionToken = token) }
                if (!response.optBoolean("ok")) throw IOException(response.optString("error", "Customer session invalid hai."))
                val profile = response.optJSONObject("customer") ?: throw IOException("Customer account profile verify nahi hua.")
                if (customerAccountToken != token) return@launch
                customerName = profile.optString("customer_name")
                customerMobile = profile.optString("customer_mobile")
                prefs.edit().putString("mobile", customerMobile).apply()
                customerAccountBiometricMessage = ""
                customerAccountBiometricLocked = false
            } catch (e: Exception) {
                if (customerAccountToken != token) return@launch
                val detail = e.message.orEmpty()
                if (detail.contains("session", true) || detail.contains("expire", true) ||
                    detail.contains("invalid", true) || detail.contains("active nahi", true)) {
                    customerAccountSecurePrefs?.edit()?.remove("session_token")?.apply()
                    customerAccountToken = ""
                    customerAccountBiometricLocked = false
                    customerAccountEntryMode = "login"
                    showCustomerAccountDialog = true
                    customerAccountBiometricMessage = "Session expire ho gaya. 6-digit PIN se dobara login karein."
                } else {
                    customerAccountBiometricMessage = "Account verify nahi ho paya. Internet check karke dobara try karein."
                }
            }
        }
    }
    var accountLogoutRequested by remember { mutableStateOf(false) }
    LaunchedEffect(accountLogoutRequested) {
        if (!accountLogoutRequested) return@LaunchedEffect
        val tokenToLogout = customerAccountToken
        var logoutError: String? = null
        try {
            if (tokenToLogout.isNotBlank()) {
                withContext(Dispatchers.IO) { api.customerAccount("logout", sessionToken = tokenToLogout) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logoutError = e.message
        }
        customerAccountSecurePrefs?.edit()?.remove("session_token")?.apply()
        customerAccountToken = ""
        customerAccountBiometricLocked = false
        customerOrders = emptyList()
        ordersMessage = if (logoutError.isNullOrBlank()) "You are logged out." else "Is device se logout ho gaye. Server session revoke confirm nahi hua: $logoutError"
        accountLogoutRequested = false
        if (accountPinFallbackRequested) {
            accountPinFallbackRequested = false
            customerAccountEntryMode = "login"
            showCustomerAccountDialog = true
        }
    }
    LaunchedEffect(customerAccountToken) {
        if (customerAccountToken.isNotBlank()) {
            try {
                val response = withContext(Dispatchers.IO) { api.customerAccount("me", sessionToken = customerAccountToken) }
                if (!response.optBoolean("ok")) throw IOException(response.optString("error", "Customer session invalid hai."))
                val profile = response.optJSONObject("customer") ?: JSONObject()
                customerName = profile.optString("customer_name")
                customerMobile = profile.optString("customer_mobile")
                prefs.edit().putString("mobile", customerMobile).apply()
            } catch (e: Exception) {
                val detail = e.message.orEmpty()
                if (detail.contains("session", true) || detail.contains("expire", true) || detail.contains("invalid", true) || detail.contains("active nahi", true)) {
                    customerAccountSecurePrefs?.edit()?.remove("session_token")?.apply()
                    customerAccountToken = ""
                    customerOrders = emptyList()
                    ordersMessage = "Session expire ho gaya. Dobara login karein."
                } else {
                    ordersMessage = detail.ifBlank { "Account verify nahi ho paya." }
                }
            }
        }
    }
    var pendingInvoicePdf by remember { mutableStateOf("") }
    var pendingInvoiceQr by remember { mutableStateOf<Bitmap?>(null) }
    var pendingInvoiceQrAmount by remember { mutableStateOf(0.0) }
    var pendingInvoiceQrAlreadyPaid by remember { mutableStateOf(false) }
    val invoicePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            runCatching { writeInvoicePdf(context, uri, pendingInvoicePdf, android.graphics.BitmapFactory.decodeResource(context.resources, com.yaseen.kirana.core.R.drawable.yaseen_kirana_bill_logo), pendingInvoiceQr, pendingInvoiceQrAmount, pendingInvoiceQrAlreadyPaid) }
                .onSuccess { ordersMessage = "Invoice PDF saved successfully." }
                .onFailure { ordersMessage = "PDF save failed: ${it.message ?: "unknown error"}" }
        }
    }
    val invoicePngLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) {
            runCatching { writeInvoicePng(context, uri, pendingInvoicePdf, BitmapFactory.decodeResource(context.resources, com.yaseen.kirana.core.R.drawable.yaseen_kirana_bill_logo), pendingInvoiceQr, pendingInvoiceQrAmount, pendingInvoiceQrAlreadyPaid) }
                .onSuccess { ordersMessage = "Invoice HD PNG saved successfully." }
                .onFailure { ordersMessage = "Image save failed: ${it.message ?: "unknown error"}" }
        }
    }
    var customerNotifications by remember { mutableStateOf(emptyList<JSONObject>()) }
    var notificationsUnread by remember { mutableIntStateOf(0) }
    var notificationsLoading by remember { mutableStateOf(false) }
    var notificationsError by remember { mutableStateOf(false) }
    var notificationsRetry by remember { mutableIntStateOf(0) }
    var notificationsMessage by remember { mutableStateOf("Notifications dekhne ke liye registered mobile number zaroori hai.") }
    var selectedBillOrder by remember { mutableStateOf<JSONObject?>(null) }
    var reviewOrderId by remember { mutableStateOf("") }
    var reviewProductId by remember { mutableStateOf("") }
    var reviewRating by remember { mutableIntStateOf(5) }
    var reviewText by remember { mutableStateOf("") }
    var reviewBusy by remember { mutableStateOf(false) }
    var reviewMessage by remember { mutableStateOf("") }
    var complaintHistoryOrderId by remember { mutableStateOf("") }
    var complaintHistory by remember { mutableStateOf(emptyList<JSONObject>()) }
    var complaintHistoryLoading by remember { mutableStateOf(false) }
    var complaintHistoryError by remember { mutableStateOf(false) }
    var complaintHistoryMessage by remember { mutableStateOf("Complaint history load nahi hui.") }

    LaunchedEffect(activeTab, customerAccountToken) {
        if (activeTab == 2) {
            if (customerAccountToken.isBlank()) {
                customerAccountEntryMode = "login"
                showCustomerAccountDialog = true
                customerOrders = emptyList()
                return@LaunchedEffect
            }
            ordersLoading = true
            ordersError = false
            try {
                runCatching {
                    withContext(Dispatchers.IO) {
                        api.customerAccount(
                            "claim-legacy-orders",
                            JSONObject().put("access_key", customerAccessKey),
                            sessionToken = customerAccountToken
                        )
                    }
                }
                while (true) {
                    try {
                        val response = withContext(Dispatchers.IO) {
                            api.customerAccount("orders", sessionToken = customerAccountToken)
                        }
                        if (!response.optBoolean("ok")) throw IOException(response.optString("error", "Orders load nahi hue."))
                        val rows = response.optJSONArray("orders") ?: JSONArray()
                        val latestOrders = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                            .sortedByDescending { it.optString("id") == initialOrderId }
                        val ordersChanged = latestOrders.size != customerOrders.size ||
                            latestOrders.indices.any { latestOrders[it].toString() != customerOrders[it].toString() }
                        if (ordersChanged) {
                            customerOrders = latestOrders
                            if (!initialOrderId.isNullOrBlank()) selectedBillOrder = latestOrders.firstOrNull { it.optString("id") == initialOrderId }
                        }
                        ordersError = false
                        ordersMessage = if (latestOrders.isEmpty()) "Is account par abhi koi eligible order nahi mila." else "${latestOrders.size} orders automatically updated."
                    } catch (e: Exception) {
                        ordersError = true
                        ordersMessage = e.message ?: "Orders refresh nahi ho paye. Retry karein."
                    } finally {
                        ordersLoading = false
                    }
                    delay(15000)
                }
            } catch (e: Exception) {
                ordersError = true
                ordersMessage = e.message ?: "Orders load nahi ho paye."
                ordersLoading = false
            }
        }
    }
    LaunchedEffect(activeTab, customerMobile, notificationsRetry) {
        if (activeTab == 5 && customerMobile.length >= 10) {
            while (true) {
                notificationsLoading = true
                try {
                    val result = withContext(Dispatchers.IO) { api.customerNotifications(customerMobile, customerAccessKey) }
                    val rows = result.optJSONArray("notifications") ?: JSONArray()
                    val latestNotifications = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                    if (latestNotifications.size != customerNotifications.size ||
                        latestNotifications.indices.any { latestNotifications[it].toString() != customerNotifications[it].toString() }) {
                        customerNotifications = latestNotifications
                    }
                    val latestUnread = result.optInt("unread", latestNotifications.count { !it.optBoolean("is_read") })
                    if (latestUnread != notificationsUnread) notificationsUnread = latestUnread
                    notificationsError = false
                    notificationsMessage = if (customerNotifications.isEmpty()) "Abhi koi notification nahi hai." else customerNotifications.size.toString() + " notifications"
                } catch (e: Exception) {
                    notificationsError = true
                    notificationsMessage = e.message ?: "Notifications load nahi hui. Retry karein."
                } finally { notificationsLoading = false }
                delay(30000)
            }
        }
    }


    selectedBillOrder?.let { bill ->
        val billLines = bill.optJSONArray("items") ?: JSONArray()
        val billSubtotal = (0 until billLines.length()).sumOf { index ->
            val line = billLines.optJSONObject(index) ?: JSONObject()
            val quantity = line.optDouble("quantity", 0.0).coerceAtLeast(0.0)
            line.optDouble("line_total", line.optDouble("unit_price", line.optDouble("price", 0.0)) * quantity)
        }
        val billGrandTotal = bill.optDouble("total", billSubtotal)
        val billAdjustment = billGrandTotal - billSubtotal
        val billWeightTotal = (0 until billLines.length()).sumOf { index ->
            val line = billLines.optJSONObject(index) ?: JSONObject()
            invoiceWeightInKg(line.optString("unit"), line.optDouble("quantity", 0.0)) ?: 0.0
        }
        val billPieceTotal = (0 until billLines.length()).sumOf { index ->
            val line = billLines.optJSONObject(index) ?: JSONObject()
            if (invoiceWeightInKg(line.optString("unit"), line.optDouble("quantity", 0.0)) == null) line.optDouble("quantity", 0.0).coerceAtLeast(0.0) else 0.0
        }
        val billMrpTotal = (0 until billLines.length()).sumOf { index ->
            val line = billLines.optJSONObject(index) ?: JSONObject()
            val qty = line.optDouble("quantity", 0.0).coerceAtLeast(0.0)
            val amount = line.optDouble("line_total", line.optDouble("unit_price", 0.0) * qty)
            val mrp = line.optDouble("mrp", line.optDouble("product_mrp", 0.0))
            if (mrp > 0.0) mrp * qty else amount
        }
        val billSavingsTotal = (0 until billLines.length()).sumOf { index ->
            val line = billLines.optJSONObject(index) ?: JSONObject()
            val qty = line.optDouble("quantity", 0.0).coerceAtLeast(0.0)
            val amount = line.optDouble("line_total", line.optDouble("unit_price", 0.0) * qty)
            val mrp = line.optDouble("mrp", line.optDouble("product_mrp", 0.0))
            if (mrp > 0.0) (mrp * qty - amount).coerceAtLeast(0.0) else 0.0
        }
        val billPaymentSettings = storeSettings.optJSONObject("payment") ?: JSONObject()
        val billUpiEnabled = billPaymentSettings.optBoolean("upi_enabled", false)
        val billPaymentStatus = bill.optString("payment_status", "pending").lowercase(Locale.ROOT)
        val billUpiPayload = remember(bill.optString("id"), billGrandTotal, billUpiEnabled, billPaymentSettings.optString("upi_id"), billPaymentSettings.optString("payee_name")) {
            if (billUpiEnabled) createUpiPaymentPayload(
                billPaymentSettings.optString("upi_id"), billPaymentSettings.optString("payee_name"), billGrandTotal,
                "Yaseen Kirana order " + bill.optString("order_number")
            ) else null
        }
        val billUpiQr = remember(billUpiPayload) { billUpiPayload?.let(::createOrderQrBitmap) }
        AlertDialog(
            onDismissRequest = { selectedBillOrder = null },
            title = { Text("Bill details • #" + bill.optString("order_number"), fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Image(painter = painterResource(com.yaseen.kirana.core.R.drawable.yaseen_kirana_bill_logo), contentDescription = "Yaseen Kirana Store original bill logo", modifier = Modifier.fillMaxWidth().height(100.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    Text("Yaseen Kirana Store", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text("Date: " + bill.optString("created_at").replace("T", " ").take(16), style = MaterialTheme.typography.bodySmall)
                    Text("Customer: " + bill.optString("customer_name").ifBlank { "Customer" } + " • " + customerMobile)
                    Text(if (bill.optString("order_type") == "pickup") "Pickup • " + bill.optString("pickup_time") else "Home delivery • " + bill.optString("delivery_address"));if(bill.optString("order_type")=="home_delivery"&&bill.optString("delivery_slot_label").isNotBlank())Text("Delivery slot • "+bill.optString("delivery_slot_label"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                    HorizontalDivider()
                    Text("ITEMS", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    if (billLines.length() == 0) Text("Item details available nahi hain.", style = MaterialTheme.typography.bodySmall)
                    for (index in 0 until billLines.length()) {
                        val line = billLines.optJSONObject(index) ?: JSONObject()
                        val quantity = line.optDouble("quantity", 0.0).coerceAtLeast(0.0)
                        val lineTotal = line.optDouble("line_total", line.optDouble("unit_price", line.optDouble("price", 0.0)) * quantity)
                        val itemMrp = line.optDouble("mrp", line.optDouble("product_mrp", 0.0))
                        val itemRate = line.optDouble("unit_price", if (quantity > 0.0) lineTotal / quantity else 0.0)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(line.optString("product_name").ifBlank { "Product" }, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                Text(money.format(lineTotal), fontWeight = FontWeight.SemiBold)
                            }
                            Text("Qty: $quantity" + line.optString("unit").takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("MRP: " + (if (itemMrp > 0.0) money.format(itemMrp) else "—") + " • Rate: " + money.format(itemRate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider()
                    Text("Total Quantity: " + String.format(Locale.US, "%.3f", billWeightTotal) + " Kg + " + String.format(Locale.US, "%.2f", billPieceTotal) + " Pcs", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Total MRP"); Text(money.format(billMrpTotal)) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Discount / Savings"); Text(money.format(billSavingsTotal)) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Items subtotal"); Text(money.format(billSubtotal)) }
                    if (kotlin.math.abs(billAdjustment) >= 0.01) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (billAdjustment > 0) "Delivery / other charges" else "Discount / adjustment")
                            Text(money.format(billAdjustment))
                        }
                    }
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("GRAND TOTAL", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(money.format(billGrandTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    Text("Payment: " + bill.optString("payment_method").replace("_", " ").uppercase(Locale.ROOT) + " • " + bill.optString("payment_status", "pending").replace("_", " ").uppercase(Locale.ROOT))
                    if (billUpiQr != null) {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("Scan & Pay via UPI", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Image(bitmap = billUpiQr.asImageBitmap(), contentDescription = "Dynamic UPI QR for exact order bill amount", modifier = Modifier.size(190.dp))
                                Text("Exact amount: " + money.format(billGrandTotal), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("UPI ID: " + billPaymentSettings.optString("upi_id"), style = MaterialTheme.typography.bodySmall)
                                Text("अगर आप ने पेमेंट कर दिया है तो आप स्क्रीन शॉट जरूर सेंड करे..। THANKS 🙏🏻", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                                if (billPaymentStatus == "paid") {
                                    Text("ALREADY PAID — DOBARA PAYMENT NA KAREIN", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                                } else {
                                    Text("Payment bank se confirm hone ke baad hi Paid maana jayega.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                        }
                    }
                    Text("Order status: " + bill.optString("order_status").replace("_", " "), style = MaterialTheme.typography.bodySmall)
                    val revision = bill.optString("bill_revision_note")
                    if (revision.isNotBlank() && revision != "null") Text("Admin note: $revision", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Text("Thank you for shopping with Yaseen Kirana Store!", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = { TextButton(onClick = { selectedBillOrder = null }) { Text("Close") } }
        )
    }

    if (reviewOrderId.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { if (!reviewBusy) reviewOrderId = "" },
            title = { Text("Product review") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val reviewOrder = customerOrders.firstOrNull { it.optString("id") == reviewOrderId }
                    val lines = reviewOrder?.optJSONArray("items") ?: JSONArray()
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                            val chosenLine = (0 until lines.length()).mapNotNull { lines.optJSONObject(it) }.firstOrNull { it.optString("product_id") == reviewProductId }
                            Text(chosenLine?.optString("product_name") ?: "Choose purchased product")
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            (0 until lines.length()).mapNotNull { lines.optJSONObject(it) }.forEach { line ->
                                DropdownMenuItem(text = { Text(line.optString("product_name")) }, onClick = { reviewProductId = line.optString("product_id"); expanded = false })
                            }
                        }
                    }
                    Text("Rating")
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { score -> TextButton(onClick = { reviewRating = score }) { Text(if (score <= reviewRating) "★" else "☆") } }
                    }
                    OutlinedTextField(reviewText, { reviewText = it.take(1000) }, modifier = Modifier.fillMaxWidth(), label = { Text("Aapka experience") }, minLines = 3)
                    if (reviewMessage.isNotBlank()) Text(reviewMessage, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(enabled = !reviewBusy && reviewProductId.isNotBlank() && customerMobile.length >= 10 && reviewText.trim().length >= 3,
                    onClick = {
                        reviewBusy = true
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) { api.submitProductReview(reviewOrderId, reviewProductId, customerMobile, reviewRating, reviewText.trim(), customerAccountToken.takeIf { it.isNotBlank() }?.let { api.customerAccountSessionHash(it) } ?: "", customerAccessKey) }
                                reviewMessage = result.optString("message").ifBlank { "Review submit ho gaya. Admin approval ke baad dikhega." }
                                reviewOrderId = ""
                                ordersMessage = "Review submitted for admin approval."
                            } catch (e: Exception) { reviewMessage = e.message ?: "Review submit nahi hua." }
                            finally { reviewBusy = false }
                        }
                    }) { Text(if (reviewBusy) "Submitting…" else "Submit") }
            },
            dismissButton = { TextButton(onClick = { if (!reviewBusy) reviewOrderId = "" }) { Text("Cancel") } }
        )
    }


    if (showFeedbackDialog) {
        AlertDialog(
            onDismissRequest = { if (!feedbackBusy) showFeedbackDialog = false },
            title = { Text("Share your feedback") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(feedbackName, { feedbackName = it.take(80) }, modifier = Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true)
                    OutlinedTextField(customerMobile, { customerMobile = it.filter(Char::isDigit).take(15) }, modifier = Modifier.fillMaxWidth(), label = { Text("Mobile (optional)") }, singleLine = true)
                    Text("Feedback about", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("service" to "Service", "delivery" to "Delivery", "product" to "Product").forEach { (value, label) ->
                            FilterChip(selected = feedbackType == value, onClick = { feedbackType = value }, label = { Text(label) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("suggestion" to "Suggestion", "other" to "Other").forEach { (value, label) ->
                            FilterChip(selected = feedbackType == value, onClick = { feedbackType = value }, label = { Text(label) })
                        }
                    }
                    Text("Your rating", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { score -> TextButton(onClick = { feedbackRating = score }) { Text(if (score <= feedbackRating) "★" else "☆") } }
                    }
                    Box {
                        OutlinedButton(onClick = { feedbackOrderMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            val selected = customerOrders.firstOrNull { it.optString("id") == feedbackOrderId }
                            Text(selected?.let { "Order #${it.optString("order_number")}" } ?: "General feedback (not linked to order)")
                        }
                        DropdownMenu(expanded = feedbackOrderMenu, onDismissRequest = { feedbackOrderMenu = false }) {
                            DropdownMenuItem(text = { Text("General feedback") }, onClick = { feedbackOrderId = ""; feedbackOrderMenu = false })
                            customerOrders.forEach { order ->
                                DropdownMenuItem(text = { Text("Order #${order.optString("order_number")}") }, onClick = { feedbackOrderId = order.optString("id"); feedbackOrderMenu = false })
                            }
                        }
                    }
                    OutlinedTextField(feedbackText, { feedbackText = it.take(1000) }, modifier = Modifier.fillMaxWidth(), label = { Text("Tell us about your experience") }, supportingText = { Text("${feedbackText.length}/1000") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(enabled = !feedbackBusy && feedbackName.trim().length in 2..80 && (customerMobile.isBlank() || customerMobile.filter(Char::isDigit).length in 10..15) && (feedbackOrderId.isBlank() || customerMobile.filter(Char::isDigit).length in 10..15) && feedbackText.trim().length in 3..1000, onClick = {
                    feedbackBusy = true
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) {
                                api.submitFeedback(feedbackName.trim(), customerMobile.filter(Char::isDigit), feedbackType, feedbackRating, feedbackText.trim(), feedbackOrderId.takeIf { it.isNotBlank() }, if (feedbackOrderId.isNotBlank() && customerAccountToken.isNotBlank()) api.customerAccountSessionHash(customerAccountToken) else "", feedbackOrderId.takeIf { it.isNotBlank() }?.let { customerAccessKey } ?: "")
                            }
                            if (!result.optBoolean("ok")) throw IOException("Feedback server ne confirm nahi kiya.")
                            val feedbackId = result.optString("feedback_id")
                            if (feedbackId.isBlank()) throw IOException("Feedback save hua, lekin confirmation ID nahi mila.")
                            // Register this device before allowing a reply push to be sent.
                            // The old fire-and-forget callback could race with an immediate Admin reply.
                            val mobileForPush = customerMobile.filter(Char::isDigit)
                            var customerPushReady = false
                            var registrationMessage = ""
                            if (mobileForPush.length in 10..15) {
                                try {
                                    val token = withContext(Dispatchers.IO) {
                                        Tasks.await(FirebaseMessaging.getInstance().token, 20, java.util.concurrent.TimeUnit.SECONDS)
                                    }
                                    val registration = withContext(Dispatchers.IO) {
                                        StoreApi().registerFcmToken(token, role = "customer",
                                            customerMobile = mobileForPush, feedbackId = feedbackId)
                                    }
                                    customerPushReady = registration.optBoolean("ok")
                                    if (!customerPushReady) registrationMessage = "Customer notification registration was not confirmed."
                                } catch (pushError: Exception) {
                                    registrationMessage = pushError.message ?: "Customer notification registration failed."
                                }
                            } else {
                                registrationMessage = "Mobile number missing; reply notifications cannot be linked yet."
                            }

                            // Retry once when no Admin device accepted the first push.
                            var adminPushSent = false
                            var adminPushMessage = ""
                            for (attempt in 0..1) {
                                try {
                                    val push = withContext(Dispatchers.IO) {
                                        api.sendFeedbackCreatedNotification(feedbackId)
                                    }
                                    adminPushSent = push.optInt("sent", 0) > 0
                                    if (adminPushSent) break
                                    adminPushMessage = "No active Admin notification device confirmed delivery."
                                } catch (pushError: Exception) {
                                    adminPushMessage = pushError.message ?: "Admin notification request failed."
                                }
                                if (attempt == 0) withContext(Dispatchers.IO) { Thread.sleep(700) }
                            }
                            info = when {
                                adminPushSent && customerPushReady -> "Thank you! Feedback submit ho gaya. Notifications are registered."
                                !customerPushReady -> "Feedback submit ho gaya. Customer reply notification setup pending: $registrationMessage"
                                else -> "Feedback submit ho gaya. Admin push could not be confirmed: $adminPushMessage"
                            }
                            showFeedbackDialog = false
                        } catch (e: Exception) {
                            info = e.message ?: "Feedback submit nahi hua. Dobara try karein."
                        } finally { feedbackBusy = false }
                    }
                }) { Text(if (feedbackBusy) "Submitting…" else "Submit feedback") }
            },
            dismissButton = { TextButton(enabled = !feedbackBusy, onClick = { showFeedbackDialog = false }) { Text("Cancel") } }
        )
    }

    Scaffold(
        topBar = {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF6F8F3)))).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f), RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))) {
                Text(
                    "Yaseen Kirana Store",
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
                if (siteThemeLoaded && siteTheme.optBoolean("headerTaglineEnabled", false)) {
                    Text(
                        siteTheme.optString("headerTagline").ifBlank { "Har din ki zaroorat, ek hi jagah" },
                        modifier = Modifier.padding(start = 16.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (siteThemeLoaded && siteTheme.optBoolean("headerNoteEnabled", false) && siteTheme.optString("headerNote").isNotBlank()) {
                    Text(
                        siteTheme.optString("headerNote"),
                        modifier = Modifier.padding(start = 16.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(
                        onClick = { wishlistOnly = !wishlistOnly; activeTab = 0; selectedCategory = null },
                        modifier = Modifier.semantics { contentDescription = "Wishlist, ${wishlistIds.size} items" }
                    ) { Text("♡") }
                    IconButton(
                        onClick = { activeTab = 4 },
                        modifier = Modifier.semantics { contentDescription = "Monthly ration" }
                    ) { Text("🧺") }
                    IconButton(
                        onClick = { activeTab = 5 },
                        modifier = Modifier.semantics { contentDescription = "Notifications, " + notificationsUnread + " unread" }
                    ) { Text("🔔") }
                    IconButton(
                        onClick = { activeTab = 3 },
                        modifier = Modifier.semantics { contentDescription = "Shopping bag, " + cartCount + " items" }
                    ) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("🛍️")
                            AnimatedContent(targetState = cartCount, label = "top-shopping-bag-count") { count ->
                                if (count > 0) Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.secondary) {
                                    Text(count.toString(), modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onSecondary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                } else Spacer(Modifier.width(0.dp))
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { moreActionsExpanded = true }, modifier = Modifier.semantics { contentDescription = "More store options" }) { Text("⋮") }
                        DropdownMenu(expanded = moreActionsExpanded, onDismissRequest = { moreActionsExpanded = false }) {
                            DropdownMenuItem(text = { Text("Share feedback") }, onClick = {
                                moreActionsExpanded = false
                                feedbackName = customerName; feedbackType = "service"; feedbackRating = 5; feedbackText = ""; feedbackOrderId = ""; showFeedbackDialog = true
                            }, leadingIcon = { Text("★") })
                            DropdownMenuItem(text = { Text("WhatsApp support") }, onClick = {
                                moreActionsExpanded = false
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/917742586706?text=Namaste%20Yaseen%20Kirana%20Store%2C%20mujhe%20support%20chahiye."))) }.onFailure { info = "WhatsApp open nahi ho paya." }
                            }, leadingIcon = { Text("☏") })
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f), RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)), containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f), tonalElevation = 10.dp) {
                listOf("Home", "Categories", "My Orders", "Cart", "My Account").forEachIndexed { index, label ->
                    val targetTab = if (index == 4) 7 else index
                    NavigationBarItem(
                        selected = activeTab == targetTab,
                        onClick = { activeTab = targetTab },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        icon = {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(listOf("⌂", "▦", "▣", "🛍️", "👤")[index])
                                if (index == 3) AnimatedContent(targetState = cartCount, label = "cart-navigation-count") { count ->
                                    if (count > 0) Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.primary) {
                                        Text(count.toString(), modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    } else Spacer(Modifier.width(0.dp))
                                }
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        AnimatedContent(targetState = activeTab, transitionSpec = { if (storeMotion.reducedMotion) fadeIn(animationSpec = tween(0)) togetherWith fadeOut(animationSpec = tween(0)) else (slideInHorizontally(initialOffsetX = { it / 7 }, animationSpec = tween(storeMotion.entranceDurationMs)) + fadeIn(animationSpec = tween(storeMotion.entranceDurationMs))) togetherWith (slideOutHorizontally(targetOffsetX = { -it / 10 }, animationSpec = tween((storeMotion.entranceDurationMs * 3 / 4).coerceAtLeast(1))) + fadeOut(animationSpec = tween((storeMotion.entranceDurationMs * 3 / 4).coerceAtLeast(1)))) }, label = "customer-main-screen-transition") { screen ->
        when (screen) {

            7 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("My Account", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(if (customerAccountToken.isNotBlank() && customerAccountBiometricLocked) "Shopping account locked hai. Unlock karke continue karein." else if (customerAccountToken.isNotBlank()) "Namaste, ${customerName.ifBlank { "Customer" }}!" else "Apna shopping account login karein aur apni details ek jagah manage karein.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                            if (customerAccountToken.isNotBlank()) {
                                if (customerAccountBiometricLocked) {
                                    Text("Shopping account locked", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("Private account details aur orders dekhne ke liye unlock karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                    Button(onClick = { authenticateCustomerAccountBiometric { verifyAndUnlockCustomerAccount() } }, modifier = Modifier.fillMaxWidth()) { Text("Fingerprint / Face Unlock") }
                                    OutlinedButton(onClick = { accountPinFallbackRequested = true; accountLogoutRequested = true }, modifier = Modifier.fillMaxWidth()) { Text("Use 6-digit PIN instead") }
                                    if (customerAccountBiometricMessage.isNotBlank()) Text(customerAccountBiometricMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text(customerMobile, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text("Shopping account active", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            } else {
                                Button(onClick = { customerAccountEntryMode = "login"; showCustomerAccountDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Login / Create Account") }
                            }
                        }
                    }
                }
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth().clickable { activeTab = 2 }, shape = RoundedCornerShape(20.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("📦", style = MaterialTheme.typography.headlineMedium)
                            Column(Modifier.weight(1f)) {
                                Text("My Orders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("Current orders, history aur revised bills", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth().clickable { activeTab = 6 }, shape = RoundedCornerShape(20.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("📒", style = MaterialTheme.typography.headlineMedium)
                            Column(Modifier.weight(1f)) {
                                Text("My Khata", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(if (khataSessionToken.isNotBlank()) "Balance, udhaar requests aur transaction history" else "Khata access request, approval aur login", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Profile & Support", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(if (customerAccountToken.isNotBlank() && !customerAccountBiometricLocked) "Name: ${customerName.ifBlank { "Customer" }}\nMobile: $customerMobile" else if (customerAccountBiometricLocked) "Account details unlock ke baad dikhengi." else "Guest shopping ke liye account optional hai. Order/account features ke liye login karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            if (customerAccountToken.isNotBlank() && !customerAccountBiometricLocked) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Shopping account biometric lock", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text("App background hone par account ko fingerprint/face se unlock karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                    Switch(
                                        checked = customerAccountBiometricEnabled,
                                        onCheckedChange = { enabled ->
                                            val available = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
                                            if (enabled && !available) customerAccountBiometricMessage = "Phone mein fingerprint/face unlock setup karein, phir enable karein."
                                            else {
                                                customerAccountBiometricEnabled = enabled
                                                customerAccountSecurePrefs?.edit()?.putBoolean("biometric_enabled", enabled)?.apply()
                                                customerAccountBiometricLocked = false
                                                customerAccountBiometricMessage = if (enabled) "Biometric lock enabled." else "Biometric lock disabled."
                                            }
                                        }
                                    )
                                }
                                if (customerAccountBiometricMessage.isNotBlank()) Text(customerAccountBiometricMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                OutlinedButton(onClick = { accountLogoutRequested = true }, modifier = Modifier.fillMaxWidth()) { Text("Logout") }
                            }
                            OutlinedButton(onClick = { activeTab = 5 }, modifier = Modifier.fillMaxWidth()) { Text("Notifications & Feedback") }
                            OutlinedButton(onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/917742586706?text=Namaste%20Yaseen%20Kirana%20Store%2C%20mujhe%20support%20chahiye."))) }.onFailure { info = "WhatsApp open nahi ho paya." }
                            }, modifier = Modifier.fillMaxWidth()) { Text("WhatsApp Support") }
                        }
                    }
                }
            }

            6 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column {
                            Text("Mera Khata", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("Apna udhaar aur pending entries dekhein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        if (khataSessionToken.isNotBlank()) TextButton(enabled = !khataLoading, onClick = { scope.launch { refreshCustomerKhata() } }) { Text("Refresh") }
                    }
                }
                if (khataSessionToken.isBlank()) {
                    item {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if (khataRegisterMode) "Apna Khata Kholein" else "Purana Khata Login", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(if (khataRegisterMode) "Naam aur mobile number dalein. Dukaan par Admin saamne verify karke approve karega." else "Pehle se PIN wala Khata hai to purane 6-digit PIN se login karein.", style = MaterialTheme.typography.bodySmall)
                                if (khataRegisterMode) OutlinedTextField(khataNameInput, { khataNameInput = it }, Modifier.fillMaxWidth(), label = { Text("Aapka naam") }, singleLine = true)
                                OutlinedTextField(khataMobileInput, { khataMobileInput = it.filter(Char::isDigit).take(10) }, Modifier.fillMaxWidth(), label = { Text("10-digit mobile number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
                                if (!khataRegisterMode) OutlinedTextField(khataPinInput, { khataPinInput = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text("Purana 6-digit PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
                                Button(enabled = !khataLoading && khataMobileInput.length == 10 && (if (khataRegisterMode) khataNameInput.trim().length >= 2 else khataPinInput.length == 6), onClick = {
                                    scope.launch {
                                        khataLoading = true
                                        try {
                                            if (khataRegisterMode) {
                                                val deviceHash = java.util.UUID.randomUUID().toString().replace("-", "") + java.util.UUID.randomUUID().toString().replace("-", "")
                                                val sessionToken = java.util.UUID.randomUUID().toString().replace("-", "") + java.util.UUID.randomUUID().toString().replace("-", "")
                                                val result = withContext(Dispatchers.IO) {
                                                    api.customerKhata("request-access", JSONObject().put("customer_name", khataNameInput.trim()).put("customer_mobile", khataMobileInput).put("device_secret_hash", deviceHash).put("platform", "android").put("device_label", android.os.Build.MODEL))
                                                }
                                                if (!result.optBoolean("ok")) throw IOException(result.optString("error", "Khata request submit nahi hui."))
                                                khataSecurePrefs?.edit()?.putString("device_secret_hash", deviceHash)?.putString("device_session_token", sessionToken)?.apply()
                                                khataDeviceSecretHash = deviceHash
                                                khataDeviceSessionToken = sessionToken
                                                khataMessage = "Request bhej di. Admin approval ka intezar karein; approve hote hi Khata apne aap khul jayega."
                                            } else {
                                                val result = withContext(Dispatchers.IO) { api.customerKhata("login", JSONObject().put("customer_mobile", khataMobileInput).put("pin", khataPinInput)) }
                                                if (result.optBoolean("ok") && result.optString("session_token").isNotBlank()) {
                                                    khataSessionToken = result.optString("session_token")
                                                    khataBiometricLocked = khataBiometricEnabled
                                                    khataSecurePrefs?.edit()?.putString("session_token", khataSessionToken)?.putString("customer_mobile", khataMobileInput)?.apply()
                                                    khataPinInput = ""
                                                    khataRefresh++
                                                    khataMessage = "Login successful."
                                                } else khataMessage = result.optString("error", "Login nahi ho paya.")
                                            }
                                        } catch (error: Exception) { khataMessage = error.message ?: "Khata request fail hui." }
                                        finally { khataLoading = false }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text(if (khataLoading) "Please wait…" else if (khataRegisterMode) "Khata Access Request Bhejein" else "Login karein") }
                                TextButton(onClick = { khataRegisterMode = !khataRegisterMode; khataMessage = if (khataRegisterMode) "Purana PIN login chunein." else "Naam aur mobile se Admin approval request bhejein." }) {
                                    Text(if (khataRegisterMode) "Pehle se PIN wala Khata? Purana Login" else "PIN-free approval login par wapas jaayein")
                                }
                                Text(khataMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                Text(if (khataRegisterMode) "OTP/PIN nahi. Admin approval ke baad isi device par automatic login rahega." else "Purane PIN account ki compatibility login.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                } else if (khataBiometricEnabled && khataBiometricLocked) {
                    item {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("🔒", style = MaterialTheme.typography.displaySmall)
                                Text("My Khata Locked", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("Personal ledger fingerprint, Face Unlock ya phone screen lock se protected hai.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                                Button(onClick = { authenticateKhataBiometric { khataBiometricLocked = false; khataMessage = "My Khata securely unlock ho gaya." } }, modifier = Modifier.fillMaxWidth()) { Text("Fingerprint / Face Unlock") }
                                TextButton(onClick = {
                                    scope.launch {
                                        val token = khataSessionToken
                                        runCatching { withContext(Dispatchers.IO) { api.customerKhata("logout", JSONObject().put("session_token", token)) } }
                                        khataSecurePrefs?.edit()?.remove("session_token")?.apply()
                                        khataSessionToken = ""
                                        khataRegisterMode = false
                                        khataBiometricLocked = false
                                        khataMessage = "Ab apne 6-digit Khata PIN se login karein."
                                    }
                                }) { Text("PIN se login karein") }
                                Text(khataMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
                            }
                        }
                    }
                } else {
                    item {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Abhi ka baaki udhaar", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                                Text("₹" + "%.2f".format(Locale.US, khataBalance), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text("Personal customer ledger", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                if (!khataBiometricEnabled) {
                                    OutlinedButton(onClick = { authenticateKhataBiometric {
                                        khataSecurePrefs?.edit()?.putBoolean("biometric_enabled", true)?.apply()
                                        khataBiometricEnabled = true
                                        khataBiometricLocked = false
                                        khataMessage = "My Khata biometric lock enable ho gaya."
                                    } }, modifier = Modifier.fillMaxWidth()) { Text("Enable Fingerprint / Face Unlock") }
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { khataBiometricLocked = true }, modifier = Modifier.weight(1f)) { Text("Lock Khata") }
                                        TextButton(onClick = {
                                            khataSecurePrefs?.edit()?.putBoolean("biometric_enabled", false)?.apply()
                                            khataBiometricEnabled = false
                                            khataBiometricLocked = false
                                            khataMessage = "Biometric lock disable kar diya."
                                        }, modifier = Modifier.weight(1f)) { Text("Disable") }
                                    }
                                }
                                Text("Udhaari limit: ₹" + "%.2f".format(Locale.US, khataCreditLimit) + " · Pending requests: ₹" + "%.2f".format(Locale.US, khataPendingReserved) + " · Available: ₹" + "%.2f".format(Locale.US, khataAvailableCredit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                if (khataAvailableCredit <= 0.0) Text("Aapki udhaari limit poori ho gayi hai. Pehle purana balance jama karein, phir nayi request bhej sakenge.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    item {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("Naya Udhaar Jodein", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    listOf("10", "20", "50", "100").forEach { amount ->
                                        FilterChip(selected = khataAmountInput == amount, onClick = { khataAmountInput = amount }, label = { Text("₹$amount") })
                                    }
                                }
                                OutlinedTextField(khataAmountInput, { khataAmountInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(9) }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                                OutlinedTextField(khataDescriptionInput, { khataDescriptionInput = it.take(160) }, Modifier.fillMaxWidth(), label = { Text("Kis cheez ka? (optional)") }, singleLine = true)
                                Button(enabled = !khataLoading && khataAvailableCredit > 0.0 && (khataAmountInput.toDoubleOrNull() ?: 0.0) > 0.0, onClick = {
                                    scope.launch {
                                        val requestedAmount = khataAmountInput.toDoubleOrNull() ?: 0.0
                                        if (requestedAmount > khataAvailableCredit) { khataMessage = "Aapki available udhaari limit ₹" + "%.2f".format(Locale.US, khataAvailableCredit) + " hai. Isse kam ya barabar amount enter karein."; return@launch }
                                        khataLoading = true
                                        try {
                                            val result = withContext(Dispatchers.IO) { api.customerKhata("submit-request", JSONObject().put("session_token", khataSessionToken).put("amount", khataAmountInput.toDouble()).put("description", khataDescriptionInput.ifBlank { "Customer self-entry" }).put("client_request_id", java.util.UUID.randomUUID().toString())) }
                                            khataMessage = if (result.optBoolean("ok")) "Request Admin approval ke liye bhej di gayi hai." else result.optString("error", "Request submit nahi hui.")
                                            khataAmountInput = ""; khataDescriptionInput = ""
                                            khataRefresh++
                                        } catch (error: Exception) { khataMessage = error.message ?: "Request submit nahi hui." }
                                        finally { khataLoading = false }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text(if (khataAvailableCredit <= 0.0) "Limit poori ho gayi" else if (khataLoading) "Submitting…" else "＋ Request bhejein") }
                                Text(khataMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                    item { Text("Recent Hisaab", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    if (khataLedgerRows.isEmpty()) item { Text("Abhi koi purani entry nahi hai.", style = MaterialTheme.typography.bodySmall) }
                    items(khataLedgerRows, key = { it.optString("id") }) { row ->
                        StoreGlassSurface(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(16.dp)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(row.optString("description", "Khata entry"), fontWeight = FontWeight.SemiBold)
                                    Text(row.optString("created_at").take(16).replace("T", " "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    val receiptUrl = if (row.isNull("receipt_url")) "" else row.optString("receipt_url").trim()
                                    val receiptPath = if (row.isNull("receipt_storage_path")) "" else row.optString("receipt_storage_path").trim()
                                    if (receiptUrl.isNotBlank() && receiptUrl != "null" && receiptPath.isNotBlank() && receiptPath != "null") {
                                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.tertiaryContainer) { Text("Receipt • 30 din tak available", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer) }
                                        TextButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(receiptUrl))) }.onFailure { khataMessage = "Receipt open nahi hui." } }) { Text("Receipt dekhein") }
                                    } else if (row.optString("receipt_deleted_at").isNotBlank()) {
                                        Text("Receipt photo deleted by Shopkeeper · " + row.optString("receipt_deleted_at").take(16).replace("T", " "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                    }
                                }
                                Text((if (row.optString("entry_type") == "debit") "+" else "−") + "₹" + "%.2f".format(Locale.US, row.optDouble("amount")), fontWeight = FontWeight.Bold, color = if (row.optString("entry_type") == "debit") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    item { Text("Meri Requests", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    if (khataRequestRows.isEmpty()) item { Text("Abhi koi request nahi hai.", style = MaterialTheme.typography.bodySmall) }
                    items(khataRequestRows, key = { it.optString("id") }) { row ->
                        StoreGlassSurface(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(16.dp)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("₹" + "%.2f".format(Locale.US, row.optDouble("amount")) + " · " + row.optString("description"), fontWeight = FontWeight.SemiBold); Text(row.optString("created_at").take(16).replace("T", " "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary) }
                                AssistChip(onClick = {}, label = { Text(row.optString("status").replaceFirstChar { it.uppercase() }) })
                            }
                        }
                    }
                    item { TextButton(onClick = {
                        scope.launch {
                            val token = khataSessionToken
                            khataSessionToken = ""
                            khataBiometricLocked = false
                            khataSecurePrefs?.edit()?.remove("session_token")?.apply()
                            runCatching { withContext(Dispatchers.IO) { api.customerKhata("logout", JSONObject().put("session_token", token)) } }
                            khataMessage = "Aap logout ho gaye."
                        }
                    }) { Text("Logout") } }
                }
            }

            5 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!initialNotificationTitle.isNullOrBlank() && !initialNotificationBody.isNullOrBlank()) item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(initialNotificationTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(initialNotificationBody, style = MaterialTheme.typography.bodyMedium)
                            if (!initialFeedbackId.isNullOrBlank()) Text("Feedback reference: " + initialFeedbackId, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column {
                            Text("Notifications", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(notificationsUnread.toString() + " unread • " + customerNotifications.size + " total", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled = !notificationsLoading, onClick = {
                            if (customerMobile.length < 10) { notificationsMessage = "Pehle My Orders mein registered mobile number enter karein."; activeTab = 2 }
                            else {
                                notificationsLoading = true
                                scope.launch {
                                    try {
                                        val result = withContext(Dispatchers.IO) { api.customerNotifications(customerMobile, customerAccessKey) }
                                        val rows = result.optJSONArray("notifications") ?: JSONArray()
                                        customerNotifications = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                        notificationsUnread = result.optInt("unread", customerNotifications.count { !it.optBoolean("is_read") })
                                        notificationsError = false
                                        notificationsMessage = if (customerNotifications.isEmpty()) "Abhi koi notification nahi hai." else "Notifications updated."
                                    } catch (e: Exception) { notificationsError = true; notificationsMessage = e.message ?: "Refresh nahi ho paya." }
                                    finally { notificationsLoading = false }
                                }
                            }
                        }) { Text(if (notificationsLoading) "Loading…" else if (notificationsError) "Retry" else "Refresh") }
                    }
                }
                item { Text(notificationsMessage, style = MaterialTheme.typography.bodySmall) }
                if (customerMobile.length < 10) item {
                    OutlinedButton(onClick = { activeTab = 2 }, modifier = Modifier.fillMaxWidth()) { Text("My Orders mein mobile number enter karein") }
                }
                if (customerNotifications.isEmpty() && customerMobile.length >= 10) item {
                    StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("🔔", style = MaterialTheme.typography.displaySmall)
                            Text("You’re all caught up", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Naye order updates aur store notifications yahan dikhenge. Refresh karke latest updates check karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            OutlinedButton(enabled = !notificationsLoading, onClick = { notificationsRetry++ }) { Text("Check notifications") }
                        }
                    }
                }
                items(customerNotifications, key = { it.optString("id") }) { notification ->
                    val isRead = notification.optBoolean("is_read")
                    StoreGlassSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(notification.optString("title", "Yaseen Kirana Store"), modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                if (!isRead) AssistChip(onClick = {}, label = { Text("NEW") })
                            }
                            Text(notification.optString("body"), style = MaterialTheme.typography.bodyMedium)
                            Text(notification.optString("created_at").replace("T", " ").take(19), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                if (!isRead) TextButton(enabled = !notificationsLoading, onClick = {
                                    notificationsLoading = true
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { api.customerNotifications(customerMobile, customerAccessKey, "mark-read", notification.optString("id")) }
                                            customerNotifications = customerNotifications.map { if (it.optString("id") == notification.optString("id")) JSONObject(it.toString()).put("is_read", true) else it }
                                            notificationsUnread = (notificationsUnread - 1).coerceAtLeast(0)
                                        } catch (e: Exception) { notificationsMessage = e.message ?: "Mark read nahi hua." }
                                        finally { notificationsLoading = false }
                                    }
                                }) { Text("Mark read") }
                                TextButton(enabled = !notificationsLoading, onClick = {
                                    notificationsLoading = true
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { api.customerNotifications(customerMobile, customerAccessKey, "delete", notification.optString("id")) }
                                            customerNotifications = customerNotifications.filterNot { it.optString("id") == notification.optString("id") }
                                            if (!isRead) notificationsUnread = (notificationsUnread - 1).coerceAtLeast(0)
                                            notificationsMessage = "Notification delete ho gayi."
                                        } catch (e: Exception) { notificationsMessage = e.message ?: "Delete nahi hua." }
                                        finally { notificationsLoading = false }
                                    }
                                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                            }
                            val orderId = notification.optString("order_id")
                            if (orderId.isNotBlank() && orderId != "null") {
                                OutlinedButton(onClick = { activeTab = 2; ordersMessage = "Notification se sambandhit order neeche dekhein." }, modifier = Modifier.fillMaxWidth()) { Text("Open My Orders →") }
                            }
                        }
                    }
                }
            }
            3 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("YOUR BASKET", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Text("Your Cart", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(if (cartLines.isEmpty()) "Your selected items will appear here." else "${cartLines.size} product line(s) ready for checkout", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (cartLines.isEmpty()) item {
                    StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("🛍️", style = MaterialTheme.typography.displaySmall)
                            Text("Your basket is waiting", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Cart abhi khaali hai. Home se products add karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
                            OutlinedButton(onClick = { activeTab = 0 }) { Text("Explore Products") }
                        }
                    }
                }
                items(cartLines, key = { it.key }) { line ->
                    StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (line.product.nameHi.isNotBlank()) line.product.nameHi else line.product.nameEn, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                Text(cartLineLabel(line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${money.format(cartLinePrice(line))} each", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                Text("Store stock: ${line.product.stockQty} ${line.product.unit} • Remaining: ${(line.product.stockQty - cartStockUsed(line.product.id)).coerceAtLeast(0.0)} ${line.product.unit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("Quantity", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(onClick = { val n = (cart[line.key] ?: 1) - 1; if (n <= 0) cart.remove(line.key) else cart[line.key] = n }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) { Text("−") }
                                    AnimatedContent(targetState=line.quantity,label="customer-cart-line-quantity"){quantity->Text("$quantity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)}
                                    Button(onClick = { addProductToCart(line.product.id, line.key, 1) }, enabled = cartStockUsed(line.product.id) + stockUseForVariant(line.product, line.key.substringAfter("::", "default"), 1) <= line.product.stockQty + 0.0001, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) { Text("+") }
                                }
                            }
                        }
                    }
                }
                if (cartLines.isNotEmpty()) {
                    if (claimedOffer != null && claimedOfferProduct != null) item {
                        StorePremiumSurface(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("🎁 CLAIMED OFFER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold)
                                    Surface(color = Color(0xFFE3F5E8), shape = RoundedCornerShape(50.dp)) {
                                        Text("OFFER ITEM", modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = Color(0xFF176B3A), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(if (claimedOfferProduct.nameHi.isNotBlank()) claimedOfferProduct.nameHi else claimedOfferProduct.nameEn, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(claimedOffer.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text(if (claimedOffer.rewardPrice <= 0.0) "Offer price: FREE" else "Offer price: ${money.format(claimedOffer.rewardPrice)}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                                    if (claimedOffer.rewardPrice < claimedOfferProduct.price) Text("Regular ${money.format(claimedOfferProduct.price)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                                Text("This claimed offer item is included in your order total.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                    if (claimedOffer != null && claimedOfferProduct == null) item {
                        Text("🎁 Claimed offer: ${claimedOffer.title} • Offer price ${money.format(claimedOffer.rewardPrice)} (product details loading/unavailable)", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("Order total", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(money.format(payableCartTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                    item { Button(onClick = { showCheckout = true; checkoutMessage = "" }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = cartLines.isNotEmpty() && shopIsOpen && (homeDeliveryAvailable || pickupAvailable), shape = RoundedCornerShape(16.dp)) { Text(if (shopIsOpen) "Proceed to Checkout" else "Ordering temporarily unavailable") } }
                    item { Text(shopAvailability.message, color = if (shopIsOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold) }
                if (shopSettings.optString("customer_notice").isNotBlank()) item { Text(shopSettings.optString("customer_notice"), style = MaterialTheme.typography.bodySmall) }
                if (photoSearchBusy || photoSearchMessage.isNotBlank() || photoMatchIds != null) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(photoSearchMessage.ifBlank { "Photo search ready" }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (photoSearchBusy) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
                        if (photoMatchIds != null && !photoSearchBusy) TextButton(onClick = { photoMatchIds = null; photoSearchMessage = "" }) { Text("Clear photo") }
                    }
                }
                if (info.isNotBlank()) item { AnimatedContent(targetState = info, transitionSpec = { (fadeIn(animationSpec = tween(200)) + slideInVertically(initialOffsetY = { it / 5 }, animationSpec = tween(220))) togetherWith fadeOut(animationSpec = tween(120)) }, label = "customer-feedback-message") { feedback -> Text(feedback, style = MaterialTheme.typography.bodySmall) } }
                }
            }
            2 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (customerAccountToken.isNotBlank() && customerAccountBiometricEnabled && customerAccountBiometricLocked) {
                    item {
                        StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                Text("🔒", style = MaterialTheme.typography.displaySmall)
                                Text("Shopping account locked", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("Order history aur bills dekhne ke liye biometric unlock karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
                                Button(onClick = { authenticateCustomerAccountBiometric { verifyAndUnlockCustomerAccount() } }, modifier = Modifier.fillMaxWidth()) { Text("Fingerprint / Face Unlock") }
                                OutlinedButton(onClick = { accountPinFallbackRequested = true; accountLogoutRequested = true }, modifier = Modifier.fillMaxWidth()) { Text("Use 6-digit PIN instead") }
                                if (customerAccountBiometricMessage.isNotBlank()) Text(customerAccountBiometricMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                } else {
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("ORDER HISTORY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Text("My Orders", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text("Track updates, view bills and manage your recent orders.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (customerAccountToken.isBlank()) "Shopping account login required" else customerName.ifBlank { "Customer account" }, fontWeight = FontWeight.SemiBold)
                            Text(if (customerAccountToken.isBlank()) "Login ke baad eligible orders yahan automatically dikhenge. Mobile ya order number baar-baar enter nahi karna padega." else "+91 $customerMobile", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (customerAccountToken.isBlank()) {
                                            customerAccountEntryMode = "login"
                                            showCustomerAccountDialog = true
                                        } else {
                                            ordersLoading = true
                                            ordersError = false
                                            scope.launch {
                                                try {
                                                    val response = withContext(Dispatchers.IO) { api.customerAccount("orders", sessionToken = customerAccountToken) }
                                                    if (!response.optBoolean("ok")) throw IOException(response.optString("error", "Orders load nahi hue."))
                                                    val rows = response.optJSONArray("orders") ?: JSONArray()
                                                    customerOrders = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                                    ordersMessage = if (customerOrders.isEmpty()) "Is account par abhi koi eligible order nahi mila." else "${customerOrders.size} orders mile."
                                                } catch (e: Exception) {
                                                    ordersError = true
                                                    ordersMessage = e.message ?: "Orders refresh nahi ho paye."
                                                } finally { ordersLoading = false }
                                            }
                                        }
                                    },
                                    enabled = !ordersLoading
                                ) { Text(if (customerAccountToken.isBlank()) "Login / Create account" else "Refresh orders") }
                                if (customerAccountToken.isNotBlank()) {
                                    TextButton(
                                        enabled = !ordersLoading,
                                        onClick = { accountLogoutRequested = true }
                                    ) { Text("Logout") }
                                }
                            }
                        }
                    }
                }
                item {
                    StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(13.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (ordersLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Text(if (ordersError) "⚠️" else "ℹ️")
                            Text(ordersMessage, style = MaterialTheme.typography.bodySmall, color = if (ordersError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (customerOrders.isEmpty() && !ordersLoading && !ordersError && customerAccountToken.isNotBlank()) item {
                    StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("📦", style = MaterialTheme.typography.displaySmall)
                            Text("Your order history is clear", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Is mobile number par abhi order nahi mila. Naye order ke baad yahan status aur bill dekh sakenge.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            OutlinedButton(onClick = { activeTab = 0 }) { Text("Browse Store") }
                        }
                    }
                }
                items(customerOrders, key = { it.optString("id") }) { order ->
                    StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("YOUR ORDER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                                    Text("#" + order.optString("order_number"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        order.optString("order_status", "pending").replace("_", " ").uppercase(Locale.ROOT),
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    Text("Order total", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("₹" + order.optString("total"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(onClick = { selectedBillOrder = order }, modifier = Modifier.fillMaxWidth()) { Text("View Bill Details") }
                            val orderTotal = order.optDouble("total", 0.0)
                            val upiPayload = remember(
                                order.optString("id"), orderTotal, order.optString("payment_method"),
                                order.optString("payment_status"), paymentSettings.optString("upi_id"),
                                paymentSettings.optString("payee_name"), paymentSettings.optBoolean("upi_enabled", true)
                            ) {
                                if (!order.optString("payment_status").equals("paid", ignoreCase = true) &&
                                    paymentSettings.optBoolean("upi_enabled", true)
                                ) createUpiPaymentPayload(
                                    paymentSettings.optString("upi_id"),
                                    paymentSettings.optString("payee_name", "Yaseen Kirana Store"),
                                    orderTotal,
                                    "Yaseen order #" + order.optString("order_number")
                                ) else null
                            }
                            val upiQr = remember(upiPayload) { upiPayload?.let(::createOrderQrBitmap) }
                            if (upiPayload != null && upiQr != null) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("UPI PAYMENT", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                        Image(bitmap = upiQr.asImageBitmap(), contentDescription = "UPI payment QR for order total", modifier = Modifier.size(190.dp))
                                        Text("Scan karke ₹" + String.format(Locale.US, "%.2f", orderTotal) + " pay karein.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(paymentSettings.optString("upi_id"), style = MaterialTheme.typography.bodySmall)
                                        Text("अगर आप ने पेमेंट कर दिया है तो आप स्क्रीन शॉट जरूर सेंड करे..। THANKS 🙏🏻", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                                        Text("Payment status Admin confirmation ke baad update hoga.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    }
                                }
                            }
                            if (!order.optString("payment_status").equals("paid", ignoreCase = true) && upiPayload != null) {
                                OutlinedButton(onClick = {
                                    val uri = Uri.parse(upiPayload)
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                        .onFailure { ordersMessage = "UPI app open nahi ho paya. QR scan karke payment karein." }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Open UPI App") }
                            }
                            if (order.optString("order_status") == "completed" && (order.optJSONArray("items")?.length() ?: 0) > 0) {
                                OutlinedButton(onClick = { reviewOrderId = order.optString("id"); reviewProductId = order.optJSONArray("items")?.optJSONObject(0)?.optString("product_id").orEmpty(); reviewRating = 5; reviewText = ""; reviewMessage = "" }, modifier = Modifier.fillMaxWidth()) { Text("Write a product review") }
                            }
                            OutlinedButton(onClick = {
                                val lines = order.optJSONArray("items") ?: JSONArray()
                                var added = 0
                                for (i in 0 until lines.length()) {
                                    val line = lines.optJSONObject(i) ?: continue
                                    val productId = line.optString("product_id")
                                    val product = products.firstOrNull { it.id == productId && it.available } ?: continue
                                    val quantity = line.optInt("quantity", 1).coerceAtLeast(1)
                                    val optionId = line.optString("option_id").takeIf { it.isNotBlank() && it != "null" }
                                    val customWeight = line.optInt("custom_weight_grams", 0).takeIf { it > 0 }
                                    val variant = when { optionId != null -> "option:$optionId"; customWeight != null -> "weight:$customWeight"; else -> "default" }
                                    val key = "$productId::$variant"
                                    if (addProductToCart(productId, key, quantity)) added += quantity
                                }
                                ordersMessage = if (added > 0) added.toString() + " items added to cart. Stock and prices will be checked at checkout." else "Is order ke products abhi available nahi hain."
                                if (added > 0) activeTab = 3
                            }, modifier = Modifier.fillMaxWidth()) { Text("Reorder available items") }
                            OutlinedButton(onClick = {
                                val lines = order.optJSONArray("items") ?: JSONArray()
                                val invoice = StringBuilder().append("YASEEN KIRANA STORE\\n").append("Order Invoice #").append(order.optString("order_number")).append("\\n")
                                    .append("Date: ").append(order.optString("created_at")).append("\\n")
                                    .append("Customer: ").append(order.optString("customer_name")).append(" • ").append(customerMobile).append("\\n")
                                    .append("Type: ").append(order.optString("order_type")).append("\\n")
                                if (order.optString("order_type") == "pickup") invoice.append("Pickup: ").append(order.optString("pickup_time")).append("\\n") else { invoice.append("Address: ").append(order.optString("delivery_address")).append("\\n");if(order.optString("delivery_slot_label").isNotBlank())invoice.append("Delivery slot: ").append(order.optString("delivery_slot_label")).append("\\n") }
                                invoice.append("\\nITEM GRID (7 COLUMNS)\\n")
                                invoice.append("No. | Product Name\\nQty | Kg/Piece | MRP | Selling Price | Amount\\n")
                                var invoiceMrpTotal = 0.0
                                var invoiceSavings = 0.0
                                var invoiceWeightTotal = 0.0
                                var invoicePieceTotal = 0.0
                                for (i in 0 until lines.length()) { val line = lines.optJSONObject(i) ?: continue; val qty=line.optDouble("quantity",0.0); val amount=line.optDouble("line_total",0.0); val rate=line.optDouble("unit_price",if(qty>0)amount/qty else 0.0); val mrp=line.optDouble("mrp_snapshot",line.optDouble("mrp",line.optDouble("product_mrp",line.optDouble("mrp_price",0.0)))); val name=line.optString("product_name","Item"); val unit=line.optString("unit","Pcs"); val mrpAmount=if(mrp>0)mrp*qty else amount; invoiceMrpTotal+=mrpAmount; invoiceSavings+=(mrpAmount-amount).coerceAtLeast(0.0); val weightKg=invoiceWeightInKg(unit,qty); if(weightKg!=null) invoiceWeightTotal+=weightKg else invoicePieceTotal+=qty; invoice.append(i+1).append(" | ").append(name).append("\\n").append(qty).append(" | ").append(unit).append(" | ").append(if(mrp>0) "₹"+String.format(Locale.US,"%.2f",mrp) else "—").append(" | ₹").append(String.format(Locale.US,"%.2f",rate)).append(" | ₹").append(String.format(Locale.US,"%.2f",amount)).append("\\n--------------------------------\\n") }
                                invoice.append("Total MRP: ₹").append(String.format(Locale.US,"%.2f",invoiceMrpTotal)).append("\\nDiscount/Savings: ₹").append(String.format(Locale.US,"%.2f",invoiceSavings)).append("\\nTotal: ₹").append(order.optString("total")).append("\\nQuantity summary: ").append(String.format(Locale.US,"%.2f",invoiceWeightTotal)).append(" kg + ").append(String.format(Locale.US,"%.0f",invoicePieceTotal)).append(" pcs\\nPayment: ").append(order.optString("payment_method")).append(" / ").append(order.optString("payment_status")).append("\\nThank you • Visit Again!")
                                val orderNumber = order.optString("order_number").ifBlank { "order" }
                                val paymentPending = !order.optString("payment_status").equals("paid", ignoreCase = true) &&
                                    !order.optString("order_status").equals("cancelled", ignoreCase = true)
                                val invoiceUpiPayload = if (paymentPending && paymentSettings.optBoolean("upi_enabled", false)) createUpiPaymentPayload(
                                    paymentSettings.optString("upi_id"),
                                    paymentSettings.optString("payee_name", "Yaseen Kirana Store"),
                                    orderTotal,
                                    "Yaseen order #$orderNumber"
                                ) else null
                                val invoiceQr = invoiceUpiPayload?.let(::createOrderQrBitmap)
                                val shareDirectory = File(context.cacheDir, "shared_invoices").apply { mkdirs() }
                                val invoiceFile = File(shareDirectory, "Yaseen_Invoice_${orderNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")}.pdf")
                                runCatching {
                                    val invoiceUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", invoiceFile)
                                    writeInvoicePdf(
                                        context,
                                        invoiceUri,
                                        invoice.toString(),
                                        BitmapFactory.decodeResource(context.resources, com.yaseen.kirana.core.R.drawable.yaseen_kirana_bill_logo),
                                        invoiceQr,
                                        if (invoiceQr != null) orderTotal else 0.0,
                                        order.optString("payment_status").equals("paid", ignoreCase = true)
                                    )
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_SUBJECT, "Yaseen Kirana Store Invoice #$orderNumber")
                                        putExtra(Intent.EXTRA_STREAM, invoiceUri)
                                        clipData = android.content.ClipData.newUri(context.contentResolver, "Yaseen invoice", invoiceUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Share invoice PDF"))
                                }.onFailure { error ->
                                    ordersMessage = "Invoice PDF share failed: ${error.message ?: "unknown error"}"
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Share Invoice") }
                            OutlinedButton(onClick = {
                                val lines = order.optJSONArray("items") ?: JSONArray()
                                val pdf = StringBuilder().append("YASEEN KIRANA STORE\\n").append("Order Invoice #").append(order.optString("order_number")).append("\\n")
                                    .append("Date: ").append(order.optString("created_at")).append("\\n")
                                    .append("Customer: ").append(order.optString("customer_name")).append(" • ").append(customerMobile).append("\\n")
                                    .append("Type: ").append(order.optString("order_type")).append("\\n")
                                if (order.optString("order_type") == "pickup") pdf.append("Pickup: ").append(order.optString("pickup_time")).append("\\n") else { pdf.append("Address: ").append(order.optString("delivery_address")).append("\\n");if(order.optString("delivery_slot_label").isNotBlank())pdf.append("Delivery slot: ").append(order.optString("delivery_slot_label")).append("\\n") }
                                pdf.append("\\nITEM GRID (7 COLUMNS)\\n")
                                pdf.append("No. | Product Name\\nQty | Kg/Piece | MRP | Selling Price | Amount\\n")
                                var invoiceMrpTotal = 0.0
                                var invoiceSavings = 0.0
                                var invoiceWeightTotal = 0.0
                                var invoicePieceTotal = 0.0
                                for (i in 0 until lines.length()) { val line = lines.optJSONObject(i) ?: continue; val qty=line.optDouble("quantity",0.0); val amount=line.optDouble("line_total",0.0); val rate=line.optDouble("unit_price",if(qty>0)amount/qty else 0.0); val mrp=line.optDouble("mrp_snapshot",line.optDouble("mrp",line.optDouble("product_mrp",line.optDouble("mrp_price",0.0)))); val name=line.optString("product_name","Item"); val unit=line.optString("unit","Pcs"); val mrpAmount=if(mrp>0)mrp*qty else amount; invoiceMrpTotal+=mrpAmount; invoiceSavings+=(mrpAmount-amount).coerceAtLeast(0.0); val weightKg=invoiceWeightInKg(unit,qty); if(weightKg!=null) invoiceWeightTotal+=weightKg else invoicePieceTotal+=qty; pdf.append(i+1).append(" | ").append(name).append("\\n").append(qty).append(" | ").append(unit).append(" | ").append(if(mrp>0) "Rs. "+String.format(Locale.US,"%.2f",mrp) else "—").append(" | Rs. ").append(String.format(Locale.US,"%.2f",rate)).append(" | Rs. ").append(String.format(Locale.US,"%.2f",amount)).append("\\n--------------------------------\\n") }
                                pdf.append("Total MRP: Rs. ").append(String.format(Locale.US,"%.2f",invoiceMrpTotal)).append("\\nDiscount/Savings: Rs. ").append(String.format(Locale.US,"%.2f",invoiceSavings)).append("\\nTotal: Rs. ").append(order.optString("total")).append("\\nQuantity summary: ").append(String.format(Locale.US,"%.2f",invoiceWeightTotal)).append(" kg + ").append(String.format(Locale.US,"%.0f",invoicePieceTotal)).append(" pcs\\nPayment: ").append(order.optString("payment_method")).append(" / ").append(order.optString("payment_status")).append("\\nThank you • Visit Again!")
                                pendingInvoicePdf = pdf.toString()
                                val invoiceUpiPayload = if (paymentSettings.optBoolean("upi_enabled", false)) createUpiPaymentPayload(
                                    paymentSettings.optString("upi_id"),
                                    paymentSettings.optString("payee_name", "Yaseen Kirana Store"),
                                    orderTotal,
                                    "Yaseen order #" + order.optString("order_number")
                                ) else null
                                pendingInvoiceQr = invoiceUpiPayload?.let(::createOrderQrBitmap)
                                pendingInvoiceQrAmount = if (pendingInvoiceQr != null) orderTotal else 0.0
                                pendingInvoiceQrAlreadyPaid = order.optString("payment_status").equals("paid", ignoreCase = true)
                                invoicePdfLauncher.launch("Yaseen_Invoice_${order.optString("order_number").ifBlank { "order" }}.pdf")
                            }, modifier = Modifier.fillMaxWidth()) { Text("Save Invoice as PDF") }
                            OutlinedButton(onClick = {
                                val lines = order.optJSONArray("items") ?: JSONArray()
                                val pdf = StringBuilder().append("YASEEN KIRANA STORE\\n").append("Order Invoice #").append(order.optString("order_number")).append("\\n")
                                    .append("Date: ").append(order.optString("created_at")).append("\\n")
                                    .append("Customer: ").append(order.optString("customer_name")).append(" • ").append(customerMobile).append("\\n")
                                    .append("Type: ").append(order.optString("order_type")).append("\\n")
                                if (order.optString("order_type") == "pickup") pdf.append("Pickup: ").append(order.optString("pickup_time")).append("\\n") else { pdf.append("Address: ").append(order.optString("delivery_address")).append("\\n");if(order.optString("delivery_slot_label").isNotBlank())pdf.append("Delivery slot: ").append(order.optString("delivery_slot_label")).append("\\n") }
                                pdf.append("\\nITEM GRID (7 COLUMNS)\\n")
                                pdf.append("No. | Product Name\\nQty | Kg/Piece | MRP | Selling Price | Amount\\n")
                                var invoiceMrpTotal = 0.0
                                var invoiceSavings = 0.0
                                var invoiceWeightTotal = 0.0
                                var invoicePieceTotal = 0.0
                                for (i in 0 until lines.length()) { val line = lines.optJSONObject(i) ?: continue; val qty=line.optDouble("quantity",0.0); val amount=line.optDouble("line_total",0.0); val rate=line.optDouble("unit_price",if(qty>0)amount/qty else 0.0); val mrp=line.optDouble("mrp_snapshot",line.optDouble("mrp",line.optDouble("product_mrp",line.optDouble("mrp_price",0.0)))); val name=line.optString("product_name","Item"); val unit=line.optString("unit","Pcs"); val mrpAmount=if(mrp>0)mrp*qty else amount; invoiceMrpTotal+=mrpAmount; invoiceSavings+=(mrpAmount-amount).coerceAtLeast(0.0); val weightKg=invoiceWeightInKg(unit,qty); if(weightKg!=null) invoiceWeightTotal+=weightKg else invoicePieceTotal+=qty; pdf.append(i+1).append(" | ").append(name).append("\\n").append(qty).append(" | ").append(unit).append(" | ").append(if(mrp>0) "Rs. "+String.format(Locale.US,"%.2f",mrp) else "—").append(" | Rs. ").append(String.format(Locale.US,"%.2f",rate)).append(" | Rs. ").append(String.format(Locale.US,"%.2f",amount)).append("\\n--------------------------------\\n") }
                                pdf.append("Total MRP: Rs. ").append(String.format(Locale.US,"%.2f",invoiceMrpTotal)).append("\\nDiscount/Savings: Rs. ").append(String.format(Locale.US,"%.2f",invoiceSavings)).append("\\nTotal: Rs. ").append(order.optString("total")).append("\\nQuantity summary: ").append(String.format(Locale.US,"%.2f",invoiceWeightTotal)).append(" kg + ").append(String.format(Locale.US,"%.0f",invoicePieceTotal)).append(" pcs\\nPayment: ").append(order.optString("payment_method")).append(" / ").append(order.optString("payment_status")).append("\\nThank you • Visit Again!")
                                pendingInvoicePdf = pdf.toString()
                                val invoiceUpiPayload = if (paymentSettings.optBoolean("upi_enabled", false)) createUpiPaymentPayload(
                                    paymentSettings.optString("upi_id"),
                                    paymentSettings.optString("payee_name", "Yaseen Kirana Store"),
                                    orderTotal,
                                    "Yaseen order #" + order.optString("order_number")
                                ) else null
                                pendingInvoiceQr = invoiceUpiPayload?.let(::createOrderQrBitmap)
                                pendingInvoiceQrAmount = if (pendingInvoiceQr != null) orderTotal else 0.0
                                pendingInvoiceQrAlreadyPaid = order.optString("payment_status").equals("paid", ignoreCase = true)
                                invoicePngLauncher.launch("Yaseen_Invoice_${order.optString("order_number").ifBlank { "order" }}.png")
                            }, modifier = Modifier.fillMaxWidth()) { Text("Save Invoice as HD Image") }
                            val history = order.optJSONArray("status_history") ?: JSONArray()
                            if (history.length() > 0) { Text("Order timeline", fontWeight = FontWeight.SemiBold); Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { for (h in 0 until history.length()) { val event = history.optJSONObject(h) ?: JSONObject(); AnimatedVisibility(visible = true, enter = fadeIn() + slideInVertically(initialOffsetY = { it / 4 })) { Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(10.dp)) { Text("• " + event.optString("status").replace("_", " ") + "  " + event.optString("changed_at"), modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.bodySmall) } } } } }
                            val delivery = order.optJSONObject("delivery_location")
                            if (order.optString("order_type") == "home_delivery") {
                                Text("Delivery route • Shop to your location", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                if (delivery != null && delivery.has("latitude") && delivery.has("longitude")) {
                                    Text("Last location update • " + delivery.optString("updated_at"), style = MaterialTheme.typography.bodySmall)
                                    DeliveryMiniMap(shopSettings.optDouble("shop_latitude",25.777084),shopSettings.optDouble("shop_longitude",73.318581),order.optDouble("customer_latitude"),order.optDouble("customer_longitude"),delivery?.optDouble("latitude") ?: 0.0,delivery?.optDouble("longitude") ?: 0.0)
                                } else {
                                    Text("Map par Shop se aapke saved delivery point tak ka route dikh raha hai.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                    DeliveryMiniMap(shopSettings.optDouble("shop_latitude",25.777084),shopSettings.optDouble("shop_longitude",73.318581),order.optDouble("customer_latitude"),order.optDouble("customer_longitude"),delivery?.optDouble("latitude") ?: 0.0,delivery?.optDouble("longitude") ?: 0.0)
                                }
                            }
                            Text(if (order.optString("order_type") == "pickup") "Pickup: " + order.optString("pickup_time") else order.optString("delivery_address"), style = MaterialTheme.typography.bodySmall);if(order.optString("order_type")=="home_delivery"&&order.optString("delivery_slot_label").isNotBlank())Text("Delivery slot • "+order.optString("delivery_slot_label"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                            val revisionNote = order.optString("bill_revision_note")
                            if (revisionNote.isNotBlank() && revisionNote != "null") Text("Bill revision note: " + revisionNote, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                            val otp = order.optString("delivery_otp")
                            if (order.optString("order_status") != "completed" && otp.isNotBlank() && otp != "null") Text("Delivery OTP: " + otp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            if (order.optString("order_status") == "completed") {
                                OutlinedButton(onClick = {
                                    val firstItem = (order.optJSONArray("items") ?: JSONArray()).optJSONObject(0)
                                    reviewOrderId = order.optString("id")
                                    reviewProductId = firstItem?.optString("product_id").orEmpty()
                                    reviewRating = 5
                                    reviewText = ""
                                    reviewMessage = if (reviewProductId.isBlank()) "Order item ka product ID available nahi hai." else ""
                                }, enabled = !reviewBusy, modifier = Modifier.fillMaxWidth()) { Text("Review a purchased product") }
                            }
                            OutlinedButton(enabled = !complaintHistoryLoading, onClick = {
                                val requestedOrderId = order.optString("id")
                                if (complaintHistoryOrderId != requestedOrderId) complaintHistory = emptyList()
                                complaintHistoryOrderId = requestedOrderId
                                complaintHistoryLoading = true
                                complaintHistoryError = false
                                scope.launch {
                                    try {
                                        val rows = withContext(Dispatchers.IO) { api.customerComplaintHistory(customerMobile, order.optString("order_number"), customerAccessKey) }
                                        complaintHistory = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                        complaintHistoryError = false
                                    } catch (e: Exception) {
                                        // Preserve any previously loaded complaints for this order on refresh failure.
                                        complaintHistoryMessage = e.message?.take(240) ?: "Unknown error"
                                        complaintHistoryError = true
                                    } finally { complaintHistoryLoading = false }
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text(if (complaintHistoryLoading && complaintHistoryOrderId == order.optString("id")) "Loading complaints…" else "Complaint history") }
                            if (complaintHistoryOrderId == order.optString("id")) {
                                if (complaintHistoryError && !complaintHistoryLoading) {
                                    Text("Complaint history load nahi hui: $complaintHistoryMessage", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    TextButton(onClick = {
                                        complaintHistoryLoading = true
                                        complaintHistoryError = false
                                        scope.launch {
                                            try {
                                                val rows = withContext(Dispatchers.IO) { api.customerComplaintHistory(customerMobile, order.optString("order_number"), customerAccessKey) }
                                                complaintHistory = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                                            } catch (e: Exception) { complaintHistoryMessage = e.message?.take(240) ?: "Unknown error"; complaintHistoryError = true }
                                            finally { complaintHistoryLoading = false }
                                        }
                                    }) { Text("Retry complaint history") }
                                }
                                if (complaintHistory.isEmpty() && !complaintHistoryLoading && !complaintHistoryError) Text("Is order par abhi complaint nahi hai.", style = MaterialTheme.typography.bodySmall)
                                complaintHistory.forEach { complaint ->
                                    StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("Complaint #" + complaint.optString("complaint_number") + " • " + complaint.optString("item_name"), fontWeight = FontWeight.Bold)
                                            Text("Status: " + complaint.optString("status").replace("_", " "))
                                            Text(complaint.optString("description"))
                                            if (complaint.optString("admin_note").isNotBlank()) Text("Admin reply: " + complaint.optString("admin_note"))
                                            Text(complaint.optString("created_at").replace("T", " ").take(19), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                            val itemArray = order.optJSONArray("items") ?: JSONArray()
                            for (i in 0 until itemArray.length()) {
                                val line = itemArray.optJSONObject(i) ?: JSONObject()
                                Text(line.optString("product_name") + " × " + line.optString("quantity") + " • ₹" + line.optString("line_total"))
                                TextButton(onClick = { complaintOrder = order; complaintItemName = line.optString("product_name"); complaintDescription = ""; complaintPhotoUri = null; complaintType = "damaged" }) { Text("Report an issue") }
                            }
                            if (order.optString("order_status") in listOf("accepted", "processing")) {
                                OutlinedButton(onClick = {
                                    ordersLoading = true
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { api.cancelOrder(order.optString("id"), customerMobile, customerAccessKey) }
                                            val raw = withContext(Dispatchers.IO) { api.customerOrders(customerMobile, customerAccessKey) }
                                            customerOrders = (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
                                            ordersMessage = "Order cancellation complete."
                                        } catch (e: Exception) { ordersMessage = e.message ?: "Cancellation allowed nahi hui." }
                                        finally { ordersLoading = false }
                                    }
                                }, enabled = !ordersLoading) { Text("Cancel order") }
                            }
                        }
                    }
                }
                }
            }

            4 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("Meri Monthly Ration List", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                item { Text("Month: " + rationMonth + " • " + rationItems.size + " products", style = MaterialTheme.typography.bodySmall) }
                item {
                    val availableProducts = products.filter { it.available }
                    val chosen = availableProducts.firstOrNull { it.id == rationProductId } ?: availableProducts.firstOrNull()
                    LaunchedEffect(chosen?.id) { if (rationProductId.isBlank() && chosen != null) rationProductId = chosen.id }
                    val options = chosen?.let { priceOptions[it.id].orEmpty() }.orEmpty()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Product add karein", fontWeight = FontWeight.SemiBold)
                        if (availableProducts.isEmpty()) Text(if (loading) "Products load ho rahe hain..." else "Abhi koi product available nahi hai.")
                        else {
                            var productMenu by remember { mutableStateOf(false) }
                            var packMenu by remember { mutableStateOf(false) }
                            Box {
                                OutlinedButton(onClick = { productMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(chosen?.let { if (it.nameHi.isNotBlank()) it.nameHi else it.nameEn } ?: "Select product") }
                                DropdownMenu(expanded = productMenu, onDismissRequest = { productMenu = false }) {
                                    availableProducts.forEach { p -> DropdownMenuItem(text = { Text(if (p.nameHi.isNotBlank()) p.nameHi else p.nameEn) }, onClick = { rationProductId = p.id; rationOptionId = ""; productMenu = false }) }
                                }
                            }
                            Box {
                                OutlinedButton(onClick = { packMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (rationOptionId.isBlank()) "Regular • " + (chosen?.let { money.format(it.price) } ?: "—") else options.firstOrNull { it.id == rationOptionId }?.let { it.label + " • " + money.format(it.price) } ?: "Choose pack")
                                }
                                DropdownMenu(expanded = packMenu, onDismissRequest = { packMenu = false }) {
                                    DropdownMenuItem(text = { Text("Regular • " + (chosen?.let { money.format(it.price) } ?: "—")) }, onClick = { rationOptionId = ""; packMenu = false })
                                    options.forEach { option -> DropdownMenuItem(text = { Text(option.label + " • " + money.format(option.price)) }, onClick = { rationOptionId = option.id; packMenu = false }) }
                                }
                            }
                            OutlinedTextField(rationQuantity, { rationQuantity = it.filter(Char::isDigit).take(4) }, modifier = Modifier.fillMaxWidth(), label = { Text("Quantity") }, singleLine = true)
                            Button(enabled = chosen != null && rationQuantity.toIntOrNull()?.let { it > 0 } == true, onClick = {
                                val qty = rationQuantity.toIntOrNull() ?: 1
                                val selectedProduct = chosen!!
                                val old = rationItems.firstOrNull { it.productId == selectedProduct.id }
                                rationItems = if (old == null) rationItems + MonthlyRationItem(selectedProduct.id, rationOptionId.ifBlank { null }, qty)
                                else rationItems.map { if (it.productId == selectedProduct.id) MonthlyRationItem(it.productId, rationOptionId.ifBlank { null }, it.quantity + qty) else it }
                                rationQuantity = "1"
                                info = "Monthly ration list save ho gayi."
                            }, modifier = Modifier.fillMaxWidth()) { Text("+ Add to Monthly List") }
                        }
                    }
                }
                if (rationItems.isEmpty()) item { Text("Abhi list khaali hai. Upar se products add karein.") }
                items(rationItems, key = { it.productId }) { row ->
                    val product = products.firstOrNull { it.id == row.productId }
                    val option = priceOptions[row.productId].orEmpty().firstOrNull { it.id == row.optionId }
                    val unitPrice = option?.price ?: product?.price ?: 0.0
                    StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape = RoundedCornerShape(18.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(product?.let { if (it.nameHi.isNotBlank()) it.nameHi else it.nameEn } ?: "Unavailable product", fontWeight = FontWeight.SemiBold)
                                Text((option?.label ?: product?.unit ?: "Regular") + " • " + money.format(unitPrice) + " each", style = MaterialTheme.typography.bodySmall)
                                Text("Subtotal: " + money.format(unitPrice * row.quantity), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { rationItems = if (row.quantity <= 1) rationItems.filterNot { it.productId == row.productId } else rationItems.map { if (it.productId == row.productId) it.copy(quantity = it.quantity - 1) else it } }) { Text("−") }
                            Text(row.quantity.toString(), fontWeight = FontWeight.Bold)
                            IconButton(onClick = { rationItems = rationItems.map { if (it.productId == row.productId) it.copy(quantity = it.quantity + 1) else it } }) { Text("+") }
                            TextButton(onClick = { rationItems = rationItems.filterNot { it.productId == row.productId } }) { Text("✕") }
                        }
                    }
                }
                val rationTotal = rationItems.sumOf { row -> (priceOptions[row.productId].orEmpty().firstOrNull { it.id == row.optionId }?.price ?: products.firstOrNull { it.id == row.productId }?.price ?: 0.0) * row.quantity }
                item { Text("Estimated Total: " + money.format(rationTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                item {
                    Button(enabled = rationItems.isNotEmpty(), onClick = {
                        var skipped = 0
                        rationItems.forEach { row ->
                            val p = products.firstOrNull { it.id == row.productId && it.available }
                            val option = if (row.optionId == null) null else priceOptions[row.productId].orEmpty().firstOrNull { it.id == row.optionId }
                            if (p == null || (row.optionId != null && option == null)) skipped++
                            else {
                                if (option == null) selectedOptions.remove(p.id) else selectedOptions[p.id] = option.id
                                val key = "${p.id}::${row.optionId?.let { "option:$it" } ?: "default"}"
                                addProductToCart(p.id, key, row.quantity)
                            }
                        }
                        info = if (skipped > 0) skipped.toString() + " product/pack unavailable tha; baaki cart mein add hue." else "Monthly ration ke products cart mein add ho gaye."
                        activeTab = 3
                    }, modifier = Modifier.fillMaxWidth()) { Text("Add Full List to Cart →") }
                }
                item { OutlinedButton(onClick = { rationItems = emptyList() }, enabled = rationItems.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Clear Monthly List") } }
                item { Text("List is device par save rahegi. Har naye mahine purani list archive hogi. Price aur stock order ke waqt dobara check honge; order automatic nahi hoga.", style = MaterialTheme.typography.bodySmall) }
            }
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Spacer(Modifier.height(8.dp))
                    if (wishlistOnly) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("My Wishlist • ${wishlistIds.size}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    val saved = products.filter { it.id in wishlistIds }
                                    if (saved.isNotEmpty()) {
                                        val shareText = buildString {
                                            append("Yaseen Kirana Store • My Wishlist\\n")
                                            saved.forEachIndexed { index, product -> append("${index + 1}. ${product.nameHi.ifBlank { product.nameEn }} — ${money.format(product.price)}\\n") }
                                            append("\\nProducts and prices are subject to current stock and price at order time.")
                                        }
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, shareText) }
                                        context.startActivity(Intent.createChooser(shareIntent, "Share wishlist"))
                                    }
                                }, enabled = wishlistIds.isNotEmpty()) { Text("Share") }
                                TextButton(onClick = { showClearWishlistConfirm = true }, enabled = wishlistIds.isNotEmpty()) { Text("Clear saved") }
                                TextButton(onClick = { wishlistOnly = false }) { Text("Show all") }
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text("Atta, dal, oil ya product search karein") }, singleLine = true)
                        OutlinedButton(enabled = !photoSearchBusy && products.isNotEmpty(), onClick = { photoSearchLauncher.launch("image/*") }) {
                            if (photoSearchBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("📷")
                        }
                        OutlinedButton(onClick = {
                            val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Product ka naam boliye")
                            }
                            runCatching { voiceSearchLauncher.launch(speech) }.onFailure { info = "Voice search is not available on this device." }
                        }) { Text("🎙") }
                    }
                }
                item {
                    val availableBrands = products.mapNotNull { it.brand?.trim()?.takeIf(String::isNotBlank) }.distinct().sorted()
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Brand", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { FilterChip(selected = brandFilter.isBlank(), onClick = { brandFilter = "" }, label = { Text("All brands") }) }
                            items(availableBrands, key = { it }) { brand -> FilterChip(selected = brandFilter.equals(brand, true), onClick = { brandFilter = if (brandFilter.equals(brand, true)) "" else brand }, label = { Text(brand) }) }
                        }
                        Text("Budget", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { FilterChip(selected = budgetLimit == 0.0, onClick = { budgetLimit = 0.0 }, label = { Text("Any price") }) }
                            listOf(100.0, 250.0, 500.0, 1000.0).forEach { limit ->
                                item { FilterChip(selected = budgetLimit == limit, onClick = { budgetLimit = limit; customBudgetInput = "" }, label = { Text("Up to ₹" + limit.toInt()) }) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            OutlinedTextField(customBudgetInput, { value -> customBudgetInput = value.filter { it.isDigit() }.take(6) }, Modifier.weight(1f), label = { Text("Custom ₹ budget") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            Button(onClick = { budgetLimit = customBudgetInput.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0 }, enabled = customBudgetInput.isNotBlank()) { Text("Apply") }
                            TextButton(onClick = { brandFilter = ""; budgetLimit = 0.0; customBudgetInput = "" }) { Text("Clear") }
                        }
                    }
                }
                item { AnimatedContent(targetState = info, transitionSpec = { (fadeIn(animationSpec = tween(200)) + slideInVertically(initialOffsetY = { it / 5 }, animationSpec = tween(220))) togetherWith fadeOut(animationSpec = tween(120)) }, label = "customer-feedback-message-secondary") { feedback -> Text(feedback, style = MaterialTheme.typography.bodySmall) } }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (catalogError && !loading) item {
                    StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Store catalogue load nahi hua", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                            Text("Internet check karke products dobara load karein. Cart ya order data is message se affect nahi hota.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            OutlinedButton(onClick = { catalogRetry++ }, modifier = Modifier.fillMaxWidth()) { Text("Retry catalogue") }
                        }
                    }
                }
                if (pricingLoadError && !loading) item {
                    StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Pack / weight rates load nahi hue", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                            Text("Price confirm karne se pehle rates dobara load karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            OutlinedButton(onClick = { pricingRetry++ }, modifier = Modifier.fillMaxWidth()) { Text("Retry product prices") }
                        }
                    }
                }
                if (reviewsLoadError && !loading) item {
                    StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Product reviews load nahi hue", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                            Text("Reviews dobara load karne ki koshish karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            OutlinedButton(onClick = { reviewsRetry++ }, modifier = Modifier.fillMaxWidth()) { Text("Retry product reviews") }
                        }
                    }
                }
                if (banners.isNotEmpty()) item {
                    Text("Offers & Highlights", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(banners, key = { it.id }) { b ->
                            StorePremiumSurface(Modifier.width(270.dp).animateItem().animateContentSize(), shape = RoundedCornerShape(18.dp)) {
                                Column {
                                    if (b.mobileImageUrl?.isNotBlank() == true || b.imageUrl.isNotBlank()) AsyncImage(model = b.mobileImageUrl ?: b.imageUrl, contentDescription = b.title, modifier = Modifier.fillMaxWidth().height(120.dp))
                                    Column(Modifier.padding(14.dp)) {
                                    Text(b.title ?: "Yaseen Kirana Store", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    b.subtitle?.let { Text(it) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (festivalCampaigns.isNotEmpty() || festivalCampaignsError) item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Festival Specials", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("Tyohar ki khaas shopping", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            if (festivalCampaignsError) TextButton(onClick = { catalogRetry++ }) { Text("Retry") }
                        }
                        festivalCampaigns.forEach { campaign ->
                            StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!campaign.imageUrl.isNullOrBlank()) {
                                        AsyncImage(model = campaign.imageUrl, contentDescription = campaign.title, modifier = Modifier.fillMaxWidth().height(168.dp).clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                    } else {
                                        Box(Modifier.fillMaxWidth().height(112.dp).padding(12.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                            Text("✨  ${campaign.title}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(campaign.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        campaign.subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        Text("Special picks • ${campaign.startDate} to ${campaign.endDate}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                        val campaignProducts = products.filter { it.id in campaign.productIds && it.available }
                                        if (campaignProducts.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                                                items(campaignProducts, key = { it.id }) { product ->
                                                    StorePremiumSurface(Modifier.width(164.dp).animateItem().animateContentSize().clickable { selectedProductDetail = product }, shape = RoundedCornerShape(18.dp)) {
                                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                            if (!product.imageUrl.isNullOrBlank()) {
                                                                AsyncImage(model = product.imageUrl, contentDescription = product.nameHi.ifBlank { product.nameEn }, modifier = Modifier.fillMaxWidth().height(104.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                                            } else {
                                                                Box(Modifier.fillMaxWidth().height(82.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                                                    Text("Product", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelSmall)
                                                                }
                                                            }
                                                            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                                Text(product.nameHi.ifBlank { product.nameEn }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                                                Text(money.format(product.price), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                                                Text("View product →", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            Text("Is festival ke products abhi available nahi hain.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (offers.isNotEmpty()) item {
                    Text("Active Offer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    offers.take(1).forEach { offer ->
                        StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) { Column(Modifier.padding(14.dp)) {
                            Text(offer.title, fontWeight = FontWeight.Bold)
                            offer.description?.let { Text(it) }
                            Text("Minimum cart: ${money.format(offer.minimumOrder)} • Reward: ${money.format(offer.rewardPrice)}")
                            val alreadyClaimed = claimedOfferId == offer.id
                            Button(enabled = alreadyClaimed || (offer.rewardProductId != null && cartTotal >= offer.minimumOrder), onClick = { claimedOfferId = if (alreadyClaimed) null else offer.id; info = if (alreadyClaimed) "Offer removed." else "Offer manually claimed. Reward will be included at checkout." }) { Text(if (alreadyClaimed) "Remove claimed offer" else "Add offer to cart") }
                        } }
                    }
                }
                if (categories.isNotEmpty()) {
                    val selectedRow = categories.firstOrNull { it.id == selectedCategory }
                    val categoryParentId = selectedRow?.parentId ?: selectedRow?.id
                    // Home shows only top-level categories. Child categories appear only
                    // after the customer opens their parent category.
                    val visibleCategories = if (selectedCategory == null) categories.filter { it.parentId == null }
                        else categories.filter { it.parentId == categoryParentId }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(if (selectedCategory == null) "Shop by Category" else "Subcategories", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            if (selectedCategory != null) TextButton(onClick = { selectedCategory = null }) { Text("All categories") }
                            else TextButton(onClick = { selectedCategory = null; info = "All categories and products" }) { Text("View all") }
                        }
                    }
                    visibleCategories.chunked(2).forEach { categoryRow ->
                        item {
                            Row(Modifier.fillMaxWidth().animateContentSize(animationSpec = tween(220)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                categoryRow.forEachIndexed { categoryIndex, c ->
                                    var categoryFocused by remember(c.id) { mutableStateOf(false) }
                                    AnimatedVisibility(
                                        modifier = Modifier.weight(1f),
                                        visible = true,
                                        enter = fadeIn(animationSpec = tween(220, delayMillis = categoryIndex * 35)) +
                                            slideInVertically(initialOffsetY = { it / 10 }, animationSpec = tween(220, delayMillis = categoryIndex * 35)),
                                        label = "customer-category-enter"
                                    ) {
                                    StorePremiumSurface(
                                        modifier = Modifier.fillMaxWidth()
                                            .onFocusChanged { categoryFocused = it.isFocused }
                                            .clickable {
                                                selectedCategory = c.id
                                                activeTab = 0
                                                wishlistOnly = false
                                                info = if (categories.any { it.parentId == c.id }) "Choose a subcategory" else "Showing category products"
                                            },
                                        shape = RoundedCornerShape(20.dp)
                                    ) {
                                        Box(Modifier.fillMaxWidth()) {
                                        Column(
                                            Modifier.fillMaxWidth().padding(6.dp),
                                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            if (!c.imageUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = c.imageUrl,
                                                    contentDescription = if (c.nameHi.isNotBlank()) c.nameHi else c.nameEn,
                                                    modifier = Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(11.dp)),
                                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                                )
                                            } else {
                                                Surface(
                                                    modifier = Modifier.fillMaxWidth().height(62.dp),
                                                    shape = RoundedCornerShape(11.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer
                                                ) {
                                                    Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                                                        Text("🛒", style = MaterialTheme.typography.headlineLarge)
                                                    }
                                                }
                                            }
                                            Text(
                                                if (c.nameHi.isNotBlank()) c.nameHi else c.nameEn,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                minLines = 1
                                            )
                                        }
                                        if (categoryFocused) {
                                            Box(
                                                Modifier.matchParentSize().border(
                                                    2.dp,
                                                    Color(0xFFC9A96E),
                                                    RoundedCornerShape(20.dp)
                                                )
                                            )
                                        }
                                        }
                                    }
                                    }
                                }
                                repeat(2 - categoryRow.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (selectedCategory != null) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(categories.firstOrNull { it.id == selectedCategory }?.let { if (it.nameHi.isNotBlank()) it.nameHi else it.nameEn } ?: "Category products", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { selectedCategory = null }) { Text("Clear") }
                    }
                } else item {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            when {
                                photoMatchIds != null -> "Photo Search Results"
                                query.isNotBlank() -> "Search Results"
                                else -> "Popular Products"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (photoSearchMessage.isNotBlank()) {
                            Text(
                                photoSearchMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (photoSearchBusy) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                if (photoMatchIds != null && filtered.isEmpty()) item {
                    Text("Is photo se catalogue mein koi matching product nahi mila.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                items(filtered, key = { it.id }) { p ->
                    var productCardFocused by remember(p.id) { mutableStateOf(false) }
                    StorePremiumSurface(
                        modifier = (if (photoMatchIds != null && p.id == filtered.firstOrNull()?.id) Modifier.bringIntoViewRequester(photoResultsRequester) else Modifier)
                            .onFocusChanged { productCardFocused = it.hasFocus }
                            .animateItem()
                            .fillMaxWidth()
                            .animateContentSize()
                            .border(
                                if (productCardFocused) 2.dp else 1.dp,
                                if (productCardFocused) Color(0xFFC9A96E) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                RoundedCornerShape(24.dp)
                            ),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (!p.imageUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = p.imageUrl,
                                    contentDescription = p.nameHi.ifBlank { p.nameEn },
                                    modifier = Modifier.size(112.dp).shadow(9.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp)).clickable { selectedProductDetail = p },
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                )
                            } else {
                                Surface(
                                    modifier = Modifier.size(112.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Box(contentAlignment = androidx.compose.ui.Alignment.Center) {
                                        Text("🛍", style = MaterialTheme.typography.headlineMedium)
                                    }
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (p.nameHi.isNotBlank()) p.nameHi else p.nameEn, modifier = Modifier.clickable { selectedProductDetail = p }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            val productReviews = approvedReviews.filter { it.optString("product_id") == p.id && it.optInt("rating", 0) in 1..5 }
                            if (productReviews.isNotEmpty()) {
                                val averageRating = productReviews.map { it.optInt("rating", 0) }.average()
                                Text("★ ${"%.1f".format(Locale.US, averageRating)} • ${productReviews.size} customer review(s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            val inStock = p.available && p.stockQty > 0.0
                            if (!inStock) {
                                 Text("Abhi stock mein nahi hai", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                             } else if ((p.stockQty - cartStockUsed(p.id)) in 0.0..5.0) {
                                 Text("Limited stock available", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                             }
                            val weightRule = productPricing[p.id]
                            val chosenGrams = customWeights[p.id]?.toIntOrNull() ?: weightRule?.minGrams ?: 100
                            val maximumGrams = weightRule?.maxGrams
                            val weightStep = weightRule?.stepGrams ?: 50
                            val weightValid = weightRule?.customWeightEnabled != true || (chosenGrams >= weightRule.minGrams && (maximumGrams == null || chosenGrams <= maximumGrams) && weightStep > 0 && (chosenGrams - weightRule.minGrams) % weightStep == 0)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(
                                    "${money.format(effectivePrice(p))} / ${effectiveLabel(p)}",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Surface(
                                    shape = RoundedCornerShape(50.dp),
                                    color = if (inStock) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        if (inStock) "Available" else "Out of stock",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        color = if (inStock) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            productPricing[p.id]?.let { pricing ->
                                val bundleQty = pricing.bundleQuantity
                                val singlePrice = pricing.singleUnitPrice
                                val bundlePrice = pricing.bundlePrice
                                if ((pricing.mode == "quantity" || pricing.mode == "bundle") && selectedOptions[p.id] == null && bundleQty != null && bundleQty > 1 && singlePrice != null && bundlePrice != null && bundlePrice < singlePrice * bundleQty) {
                                    val saving = singlePrice * bundleQty - bundlePrice
                                    val percent = (saving / (singlePrice * bundleQty) * 100).toInt()
                                    Text("Bundle offer: ${bundleQty} pieces • Save ${money.format(saving)} (${percent}% off)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            productPricing[p.id]?.takeIf { (it.mode == "quantity" || it.mode == "bundle") && it.singleUnitPrice != null && it.bundleQuantity != null && it.bundleQuantity!! > 1 && it.bundlePrice != null }?.let { pricing ->
                                val single = pricing.singleUnitPrice!!
                                val count = pricing.bundleQuantity!!
                                val bundle = pricing.bundlePrice!!
                                val perPiece = bundle / count
                                StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("PIECE-WISE PRICE COMPARISON", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        Text("1 piece: ${money.format(single)}  •  ${count} pieces: ${money.format(bundle)}")
                                        Text("Bundle rate: ${money.format(perPiece)} per piece", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                        if (bundle < single * count) Text("Bundle lene par ${money.format(single * count - bundle)} ki bachat", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            if (productPricing[p.id]?.customWeightEnabled == true && selectedOptions[p.id].isNullOrBlank()) {
                                val pricing = productPricing[p.id]!!
                                OutlinedTextField(value = customWeights[p.id] ?: pricing.minGrams.toString(), onValueChange = { customWeights[p.id] = it.filter(Char::isDigit).take(5); selectedOptions.remove(p.id) }, label = { Text("Weight in grams (min ${pricing.minGrams})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Text("₹${money.format(effectivePrice(p))} for ${effectiveLabel(p)}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (priceOptions[p.id].orEmpty().isNotEmpty() || productPricing[p.id]?.customWeightEnabled == true) {
                                Text("Choose pack / weight", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(priceOptions[p.id].orEmpty(), key = { it.id }) { option ->
                                        FilterChip(
                                            selected = selectedOptions[p.id] == option.id,
                                            onClick = { selectedOptions[p.id] = option.id },
                                            label = { Text("${option.label} • ${money.format(option.price)}") }
                                        )
                                    }
                                    if (productPricing[p.id]?.customWeightEnabled == true) {
                                        item {
                                            FilterChip(
                                                selected = selectedOptions[p.id].isNullOrBlank(),
                                                onClick = { selectedOptions.remove(p.id) },
                                                label = { Text("Custom weight") }
                                            )
                                        }
                                    }
                                }
                            }
                            val comparablePacks = priceOptions[p.id].orEmpty().filter { (it.weightGrams ?: 0) > 0 }
                            if (comparablePacks.size >= 2) {
                                val bestPack = comparablePacks.minByOrNull { it.price * 1000.0 / (it.weightGrams ?: 1) }
                                val bestRate = bestPack?.let { it.price * 1000.0 / (it.weightGrams ?: 1) }
                                if (bestPack != null && bestRate != null) Text("Best value: " + bestPack.label + " • " + money.format(bestRate) + " / kg", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                            }
                            if (!weightValid) Text("Weight allowed range/step se match nahi karta.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            if (!inStock) {
                                Text("Out of stock • Stock: ${p.stockQty} ${p.unit}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(enabled = stockAlertBusyProductId != p.id, onClick = {
                                    if (customerMobile.filter(Char::isDigit).length !in 10..15) {
                                        stockAlertMessages[p.id] = "Pehle My Orders mein registered mobile save karein."
                                        activeTab = 2
                                    } else if (stockAlertBusyProductId == null) scope.launch {
                                        stockAlertBusyProductId = p.id
                                        stockAlertMessages[p.id] = "Stock alert request save ho rahi hai…"
                                        try {
                                            val cleanMobile = customerMobile.filter(Char::isDigit)
                                            val result = withContext(Dispatchers.IO) { api.subscribeRestockAlert(p.id, cleanMobile) }
                                            if (!result.optBoolean("ok")) throw IOException(result.optString("error").ifBlank { "Server ne stock alert confirm nahi kiya." })
                                            stockAlertMessages[p.id] = when {
                                                result.optBoolean("already_available") -> "Ye product abhi stock mein hai. Product list refresh karein."
                                                result.optBoolean("subscribed") -> "✓ Request save ho gayi! Stock aate hi notification bheji jayegi."
                                                else -> throw IOException("Server ne subscription confirm nahi ki. Dobara try karein.")
                                            }
                                        } catch (e: Exception) { stockAlertMessages[p.id] = "Alert save nahi hua: " + (e.message ?: "Dobara try karein.") }
                                        finally { stockAlertBusyProductId = null }
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text(if (stockAlertBusyProductId == p.id) "Saving request…" else "Notify me when back in stock") }
                                stockAlertMessages[p.id]?.let { Text(it, color = if (it.startsWith("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = { selectedProductDetail = p },
                                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) { Text("View details", maxLines = 1) }
                                OutlinedButton(
                                    onClick = {
                                        wishlistIds = if (p.id in wishlistIds) wishlistIds - p.id else wishlistIds + p.id
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) { AnimatedContent(targetState = p.id in wishlistIds, label = "product-card-wishlist") { saved -> Text(if (saved) "♥ Saved" else "♡ Save", maxLines = 1) } }
                            }
                            val cardCartKey = cartKey(p.id)
                            val cardCartQty = cart[cardCartKey] ?: 0
                            val cardVariant = cardCartKey.substringAfter("::", "default")
                            val cardCanAdd = inStock && weightValid &&
                                cartStockUsed(p.id) + stockUseForVariant(p, cardVariant, 1) <= p.stockQty + 0.0001
                            if (cardCartQty > 0) {
                                Row(
                                    Modifier.fillMaxWidth().animateContentSize(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (cardCartQty <= 1) cart.remove(cardCartKey)
                                            else cart[cardCartKey] = cardCartQty - 1
                                        },
                                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) { Text("−", style = MaterialTheme.typography.titleLarge) }
                                    AnimatedContent(targetState = cardCartQty, label = "product-card-quantity") { quantity ->
                                        Text(
                                            quantity.toString(),
                                            modifier = Modifier.weight(1f),
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Button(
                                        onClick = { addProductToCart(p.id, cardCartKey, 1) },
                                        enabled = cardCanAdd,
                                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) { Text("+", style = MaterialTheme.typography.titleLarge) }
                                }
                            } else {
                                Button(
                                    onClick = { addProductToCart(p.id, cardCartKey, 1) },
                                    enabled = cardCanAdd,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp, pressedElevation = 5.dp)
                                ) { Text("Add to cart", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold) }
                            }
                            }
                        }
                    }
                }
                if (!loading && filtered.isEmpty()) item {
                    StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Text(if (products.isEmpty()) "Abhi products available nahi hain" else "Koi product nahi mila", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            Text(if (products.isEmpty()) "Store catalogue update hone par products yahan dikhne lagenge." else "Search ya filters badal kar dobara dekhein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
                            if (brandFilter.isNotBlank() || budgetLimit > 0.0 || query.isNotBlank()) TextButton(onClick = { query = ""; brandFilter = ""; budgetLimit = 0.0; customBudgetInput = "" }) { Text("Search aur filters clear karein") }
                        }
                    }
                }
                item {
                    if (siteThemeLoaded && siteTheme.optBoolean("homeIntroEnabled", false)) {
                        StorePremiumSurface(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
                            shape = RoundedCornerShape(22.dp)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(
                                    siteTheme.optString("homeIntroEyebrow").ifBlank { "YOUR NEIGHBOURHOOD STORE" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    siteTheme.optString("homeIntroTitle").ifBlank { "Roz ki zaroorat, ab aasaan shopping." },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    siteTheme.optString("homeIntroDescription").ifBlank { "Quality groceries, daily essentials aur bharosemand shopping — sab ek jagah." },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (showClearWishlistConfirm) {
        AlertDialog(
            onDismissRequest = { showClearWishlistConfirm = false },
            title = { Text("Clear wishlist?") },
            text = { Text("Saved products is device ki wishlist se remove ho jayenge. Cart ya orders par koi asar nahi padega.") },
            confirmButton = {
                TextButton(onClick = { wishlistIds = emptySet(); showClearWishlistConfirm = false }) { Text("Clear wishlist") }
            },
            dismissButton = { TextButton(onClick = { showClearWishlistConfirm = false }) { Text("Cancel") } }
        )
    }
    selectedProductDetail?.let { detail ->
        val detailOptions = priceOptions[detail.id].orEmpty()
        val detailReviews = approvedReviews.filter { it.optString("product_id") == detail.id }
        AlertDialog(
            onDismissRequest = { selectedProductDetail = null },
            title = {
                StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("PRODUCT DETAILS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text(if (detail.nameHi.isNotBlank()) detail.nameHi else detail.nameEn, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    }
                }
            },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!detail.imageUrl.isNullOrBlank()) {
                        AnimatedVisibility(visible = true, enter = fadeIn(animationSpec = tween(280)) + slideInVertically(initialOffsetY = { it / 8 }, animationSpec = tween(280))) {
                            StorePremiumSurface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp)
                            ) {
                                AsyncImage(
                                    model = detail.imageUrl,
                                    contentDescription = detail.nameHi.ifBlank { detail.nameEn },
                                    modifier = Modifier.fillMaxWidth().height(200.dp).padding(8.dp).clip(RoundedCornerShape(16.dp)),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                                )
                            }
                        }
                    }
                    StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("View Information", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (detail.descriptionHi.isNotBlank()) Text(detail.descriptionHi);if (detail.descriptionEn.isNotBlank()) Text(detail.descriptionEn, color=MaterialTheme.colorScheme.onSurfaceVariant, style=MaterialTheme.typography.bodySmall)
                            detail.expiresOn?.takeIf { it.isNotBlank() }?.let { expiryDate ->
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Expiry date", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(expiryDate, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Pack / Unit", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(detail.unit, fontWeight = FontWeight.SemiBold)
                            }
                            if (detail.descriptionHi.isBlank() && detail.expiresOn.isNullOrBlank()) {
                                Text("Is product ki additional information abhi available nahi hai.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) { Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { Text("CURRENT PRICE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer); Text(money.format(effectivePrice(detail)) + " / " + effectiveLabel(detail), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer) } }
                    if (detailOptions.isNotEmpty() || productPricing[detail.id]?.customWeightEnabled == true) {
                        StorePremiumSurface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    if (detailOptions.isNotEmpty()) "Available packs & prices (${detailOptions.size})" else "Choose quantity",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (detailOptions.isNotEmpty()) {
                                    detailOptions.forEach { option ->
                                        FilterChip(
                                            selected = selectedOptions[detail.id] == option.id,
                                            onClick = { selectedOptions[detail.id] = option.id },
                                            label = {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                                ) {
                                                    Text(option.label, modifier = Modifier.weight(1f))
                                                    Text(money.format(option.price), fontWeight = FontWeight.SemiBold)
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                if (productPricing[detail.id]?.customWeightEnabled == true) {
                                    FilterChip(
                                        selected = selectedOptions[detail.id].isNullOrBlank(),
                                        onClick = { selectedOptions.remove(detail.id) },
                                        label = { Text("Custom weight • rate by gram") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                    productPricing[detail.id]?.takeIf { it.customWeightEnabled && it.ratePerKg != null && selectedOptions[detail.id].isNullOrBlank() }?.let { pricing ->
                        Text(
                            "Rate: " + money.format(pricing.ratePerKg!!) + " per kg • Minimum " + pricing.minGrams + " g" +
                                (pricing.maxGrams?.let { " • Maximum " + it + " g" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = customWeights[detail.id] ?: pricing.minGrams.toString(),
                            onValueChange = { customWeights[detail.id] = it.filter(Char::isDigit).take(5); selectedOptions.remove(detail.id) },
                            label = { Text("Enter weight in grams") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Your price: " + money.format(effectivePrice(detail)) + " for " + effectiveLabel(detail),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (detailReviews.isNotEmpty()) {
                        val validRatings = detailReviews.mapNotNull { review ->
                            review.optInt("rating", 0).takeIf { it in 1..5 }
                        }
                        StoreGlassSurface(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Customer reviews", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (validRatings.isNotEmpty()) {
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("★", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                                        Text("%.1f".format(Locale.US, validRatings.average()), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("out of 5 • ${detailReviews.size} approved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                } else {
                                    Text("${detailReviews.size} approved customer review(s)", style = MaterialTheme.typography.bodySmall)
                                }
                                detailReviews.take(5).forEachIndexed { index, review ->
                                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Text(review.optString("customer_name").ifBlank { "Customer" }, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                            val rating = review.optInt("rating", 0)
                                            if (rating in 1..5) Text("★ $rating/5", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        }
                                        review.optString("review_text").takeIf { it.isNotBlank() }?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            if (reviewsLoadError) "Customer reviews abhi load nahi ho paaye. Internet check karke dobara try karein."
                            else "Abhi is product par approved review nahi hai.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(shape = RoundedCornerShape(50.dp), color = if (detail.available && detail.stockQty > 0.0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer) { Text("Stock: " + detail.stockQty + " " + detail.unit + " • " + if (detail.available && detail.stockQty > 0.0) "Available" else "Unavailable", modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = if (detail.available && detail.stockQty > 0.0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer) }
                }
            },
            confirmButton = {
                val rule = productPricing[detail.id]
                val minimumGrams = rule?.minGrams ?: 100
                val maximumGrams = rule?.maxGrams
                val stepGrams = rule?.stepGrams ?: 1
                val grams = customWeights[detail.id]?.toIntOrNull() ?: minimumGrams
                val validWeight = rule?.customWeightEnabled != true ||
                    (grams >= minimumGrams && (maximumGrams == null || grams <= maximumGrams) &&
                        stepGrams > 0 && (grams - minimumGrams) % stepGrams == 0)
                val detailCartKey = cartKey(detail.id)
                val detailCartQty = cart[detailCartKey] ?: 0
                val detailVariant = detailCartKey.substringAfter("::", "default")
                val detailCanAdd = detail.available && detail.stockQty > 0.0 && validWeight &&
                    cartStockUsed(detail.id) + stockUseForVariant(detail, detailVariant, 1) <= detail.stockQty + 0.0001
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (detailCartQty > 0) {
                        Row(
                            Modifier.fillMaxWidth().animateContentSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (detailCartQty <= 1) cart.remove(detailCartKey)
                                    else cart[detailCartKey] = detailCartQty - 1
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("−", style = MaterialTheme.typography.titleLarge) }
                            AnimatedContent(targetState = detailCartQty, label = "product-detail-quantity") { quantity ->
                                Text(
                                    quantity.toString(),
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = { addProductToCart(detail.id, detailCartKey, 1) },
                                enabled = detailCanAdd,
                                modifier = Modifier.weight(1f)
                            ) { Text("+") }
                        }
                        Text("Quantity cart mein hai • yahin se kam ya zyada karein", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    } else {
                        Button(
                            enabled = detailCanAdd,
                            onClick = { addProductToCart(detail.id, detailCartKey, 1) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Add to cart") }
                    }
                    TextButton(onClick = { selectedProductDetail = null }, modifier = Modifier.align(androidx.compose.ui.Alignment.End)) { Text("Close") }
                }
            }
        )
    }
    if (showCheckout) {
        AlertDialog(
            onDismissRequest = { if (!checkoutBusy) showCheckout = false },
            title = { Text("Complete your order", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StoreGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Your details", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            OutlinedTextField(customerName, { customerName = it }, Modifier.fillMaxWidth(), label = { Text("Customer name") }, readOnly = customerAccountToken.isNotBlank(), singleLine = true)
                            OutlinedTextField(customerMobile, { customerMobile = it.filter(Char::isDigit).take(10) }, Modifier.fillMaxWidth(), label = { Text("Mobile number") }, supportingText = { Text("${customerMobile.length}/10 digits") }, readOnly = customerAccountToken.isNotBlank(), singleLine = true)
                        }
                    }
                    StoreGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("Choose fulfilment", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (homeDeliveryAvailable) FilterChip(selected = orderType == "home_delivery", onClick = { orderType = "home_delivery" }, label = { Text("Home delivery") })
                                if (pickupAvailable) FilterChip(selected = orderType == "pickup", onClick = { orderType = "pickup" }, label = { Text("Pickup") })
                            }
                            Text(
                                if (orderType == "home_delivery") "Delivery address aur location neeche confirm karein." else "Pickup select hai — delivery address ki zaroorat nahi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    if (orderType == "home_delivery") {
                        OutlinedTextField(deliveryAddress, { deliveryAddress = it; selectedAddressLatitude = null; selectedAddressLongitude = null }, Modifier.fillMaxWidth(), label = { Text("Full delivery address") }, minLines = 2)
                        OutlinedButton(
                            onClick = {
                                val hasLocationPermission =
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (!hasLocationPermission) {
                                    locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                    checkoutMessage = "Location permission allow karein, phir Use current location dobara dabayein."
                                } else {
                                    val coordinates = lastKnownCoordinates()
                                    val lat = coordinates.first
                                    val lng = coordinates.second
                                    if (lat != null && lng != null) {
                                    val resolvedAddress = runCatching {
                                        @Suppress("DEPRECATION")
                                        android.location.Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)?.firstOrNull()?.getAddressLine(0)
                                    }.getOrNull().orEmpty()
                                    val locationText = "GPS: %.6f, %.6f".format(Locale.US, lat, lng)
                                    selectedAddressLatitude = lat; selectedAddressLongitude = lng
                                    deliveryAddress = listOf(resolvedAddress, locationText).filter { it.isNotBlank() }.distinct().joinToString(", ")
                                    selectedSavedAddress = null
                                    checkoutMessage = "Current location added. House number or landmark bhi check kar lein."
                                    } else {
                                        checkoutMessage = "Location nahi mili. GPS on karein aur dobara try karein; address manually bhi bhar sakte hain."
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Use current location") }
                        OutlinedButton(onClick = {
                            val current = lastKnownCoordinates()
                            addressMapCenter = if (current.first != null && current.second != null) GeoPoint(current.first!!, current.second!!) else GeoPoint(25.777084, 73.318581)
                            showAddressMapPicker = true
                        }, modifier = Modifier.fillMaxWidth()) { Text("Choose location on map") }
                        Text("Address label")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Home", "Work", "Other").forEach { label ->
                                FilterChip(selected = newAddressLabel == label, onClick = { newAddressLabel = label }, label = { Text(label) })
                            }
                        }
                        if (savedAddresses.isNotEmpty()) {
                            Box {
                                TextButton(onClick = { addressMenuExpanded = true }) { Text("Choose saved address (${savedAddresses.size})") }
                                DropdownMenu(expanded = addressMenuExpanded, onDismissRequest = { addressMenuExpanded = false }) {
                                    savedAddresses.forEach { address ->
                                        DropdownMenuItem(text = { Column { Text(savedAddressLabels[address] ?: "Other", fontWeight = FontWeight.SemiBold); Text(address, maxLines = 2, style = MaterialTheme.typography.bodySmall) } }, onClick = {
                                            newAddressLabel = savedAddressLabels[address] ?: "Other"
                                            deliveryAddress = address
                                            selectedAddressLatitude = savedAddressCoordinates[address]?.first
                                            selectedAddressLongitude = savedAddressCoordinates[address]?.second
                                            selectedSavedAddress = address
                                            addressMenuExpanded = false
                                        }, trailingIcon = {
                                            TextButton(onClick = {
                                                savedAddresses = savedAddresses.filterNot { it == address }
                                                prefs.edit().putString("$addressStoragePrefix.addresses", JSONArray(savedAddresses).toString()).apply()
                                                savedAddressLabels = savedAddressLabels - address
                                                prefs.edit().putString("$addressStoragePrefix.labels", JSONObject(savedAddressLabels).toString()).apply()
                                                savedAddressCoordinates = savedAddressCoordinates - address
                                                val coordinateJson = JSONObject()
                                                savedAddressCoordinates.forEach { (key, point) -> coordinateJson.put(key, JSONObject().put("latitude", point.first ?: JSONObject.NULL).put("longitude", point.second ?: JSONObject.NULL)) }
                                                prefs.edit().putString("$addressStoragePrefix.coordinates", coordinateJson.toString()).apply()
                                                if (deliveryAddress == address) deliveryAddress = ""
                                                if (selectedSavedAddress == address) selectedSavedAddress = null
                                            }) { Text("Remove") }
                                        })
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            enabled = deliveryAddress.trim().length >= 8 && deliveryAddress.trim() !in savedAddresses,
                            onClick = {
                                val address = deliveryAddress.trim()
                                savedAddresses = (savedAddresses + address).takeLast(10)
                                savedAddressLabels = (savedAddressLabels + (address to newAddressLabel)).filterKeys { it in savedAddresses }
                                savedAddressCoordinates = (savedAddressCoordinates + (address to Pair(selectedAddressLatitude, selectedAddressLongitude))).filterKeys { it in savedAddresses }
                                val coordinateJson = JSONObject()
                                savedAddressCoordinates.forEach { (key, point) -> coordinateJson.put(key, JSONObject().put("latitude", point.first ?: JSONObject.NULL).put("longitude", point.second ?: JSONObject.NULL)) }
                                prefs.edit().putString("$addressStoragePrefix.addresses", JSONArray(savedAddresses).toString()).putString("$addressStoragePrefix.labels", JSONObject(savedAddressLabels).toString()).putString("$addressStoragePrefix.coordinates", coordinateJson.toString()).apply()
                                selectedSavedAddress = null
                                checkoutMessage = "Address is saved on this device."
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Save as new address") }
                        if (selectedSavedAddress != null && deliveryAddress.trim().length >= 8 && (deliveryAddress.trim() != selectedSavedAddress || savedAddressLabels[selectedSavedAddress] != newAddressLabel || savedAddressCoordinates[selectedSavedAddress]?.first != selectedAddressLatitude || savedAddressCoordinates[selectedSavedAddress]?.second != selectedAddressLongitude)) {
                            OutlinedButton(onClick = {
                                val oldAddress = selectedSavedAddress
                                val updatedAddress = deliveryAddress.trim()
                                savedAddresses = savedAddresses.map { if (it == oldAddress) updatedAddress else it }.distinct().takeLast(10)
                                savedAddressLabels = (savedAddressLabels - (oldAddress ?: "") + (updatedAddress to newAddressLabel)).filterKeys { it in savedAddresses }
                                savedAddressCoordinates = (savedAddressCoordinates - (oldAddress ?: "") + (updatedAddress to Pair(selectedAddressLatitude, selectedAddressLongitude))).filterKeys { it in savedAddresses }
                                val coordinateJson = JSONObject()
                                savedAddressCoordinates.forEach { (key, point) -> coordinateJson.put(key, JSONObject().put("latitude", point.first ?: JSONObject.NULL).put("longitude", point.second ?: JSONObject.NULL)) }
                                prefs.edit().putString("$addressStoragePrefix.addresses", JSONArray(savedAddresses).toString()).putString("$addressStoragePrefix.labels", JSONObject(savedAddressLabels).toString()).putString("$addressStoragePrefix.coordinates", coordinateJson.toString()).apply()
                                selectedSavedAddress = updatedAddress
                                checkoutMessage = "Saved address and label updated on this device."
                            }, modifier = Modifier.fillMaxWidth()) { Text("Update selected saved address") }
                        }
                    } else {
                        if (!deliverySlotEnabled) {
                            OutlinedTextField(pickupTime, { pickupTime = it }, Modifier.fillMaxWidth(), label = { Text("Pickup arrival time") }, singleLine = true)
                        }
                    }
                    if (slotLoading) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            Text(" Available time slots load ho rahe hain…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (slotError.isNotBlank()) {
                        StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Time slots load nahi hue", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                                Text(slotError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        slotLoading = true
                                        slotError = ""
                                        try {
                                            val result = withContext(Dispatchers.IO) { api.availableSlots(orderType) }
                                            slotAvailability = result
                                            if (selectedDeliverySlotId !in result.slots.map { it.id }) selectedDeliverySlotId = null
                                        } catch (e: Exception) { slotError = e.message ?: "Slots load nahi hue." }
                                        finally { slotLoading = false }
                                    }
                                }, enabled = !slotLoading, modifier = Modifier.fillMaxWidth()) { Text(if (slotLoading) "Loading…" else "Retry time slots") }
                            }
                        }
                    } else if (deliverySlotEnabled) {
                        Text("Choose " + (if (orderType == "pickup") "pickup" else "delivery") + " time slot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val slots = slotAvailability?.slots.orEmpty()
                        if (slots.isEmpty()) {
                            StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Abhi koi time slot available nahi", fontWeight = FontWeight.SemiBold)
                                    Text("Store se slots add/enable hone ke baad yahan booking option dikhega. Baad mein dobara check karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                        } else {
                            slots.forEach { slot ->
                                FilterChip(
                                    selected = selectedDeliverySlotId == slot.id,
                                    onClick = { selectedDeliverySlotId = slot.id },
                                    label = { Text(slot.displayLabel()) }
                                )
                            }
                        }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Packing preferences (optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(keepItemsTogether, { keepItemsTogether = it })
                                Text("Keep items together")
                            }
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(separateHeavyLight, { separateHeavyLight = it })
                                Text("Separate heavy and light items")
                            }
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(cleaningAwayFromFood, { cleaningAwayFromFood = it })
                                Text("Keep cleaning products away from food")
                            }
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(lessPlastic, { lessPlastic = it })
                                Text("Use less plastic")
                            }
                            OutlinedTextField(packingNote, { if (it.length <= 300) packingNote = it }, Modifier.fillMaxWidth(), label = { Text("Packing note (optional)") }, supportingText = { Text(packingNote.length.toString() + "/300") }, minLines = 1)
                        }
                    }
                    StoreGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("Payment method", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("SECURE CHECKOUT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = paymentMethod == "cash", onClick = { paymentMethod = "cash" }, label = { Text("Cash") })
                                if (upiAvailable) FilterChip(selected = paymentMethod == "upi", onClick = { paymentMethod = "upi" }, label = { Text("UPI") })
                            }
                            Text(
                                if (paymentMethod == "upi") "UPI selected • Payment details will be shown for this order."
                                else "Cash selected • Pay at delivery or store pickup.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (paymentMethod == "upi") Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(paymentSettings.optString("payee_name"), fontWeight = FontWeight.SemiBold)
                                    Text(paymentSettings.optString("upi_id"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    OutlinedTextField(customerNote, { customerNote = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, minLines = 1)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("Order summary", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                                Text("${cartLines.size} product line(s)${if (claimedOffer != null && claimedOfferProduct != null) " + 1 offer item" else ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f))
                            }
                            if (claimedOffer != null && claimedOfferProduct != null) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("🎁 ${if (claimedOfferProduct.nameHi.isNotBlank()) claimedOfferProduct.nameHi else claimedOfferProduct.nameEn}", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
                                        Text("CLAIMED OFFER • ${claimedOffer.title}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                    Text(if (claimedOffer.rewardPrice <= 0.0) "FREE" else money.format(claimedOffer.rewardPrice), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Items total", color = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(money.format(payableCartTotal), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            if (orderType == "home_delivery") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Delivery charge", color = MaterialTheme.colorScheme.onPrimaryContainer)
                                Text(money.format(deliveryFeeEstimate), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.18f))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Estimated payable", color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                                Text(money.format(payableCartTotal + deliveryFeeEstimate), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    if (checkoutMessage.isNotBlank()) Text(checkoutMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(16.dp),
                    enabled = !checkoutBusy && cartLines.isNotEmpty() && shopIsOpen && (if (orderType == "home_delivery") homeDeliveryAvailable else pickupAvailable) && (paymentMethod != "upi" || (upiAvailable && paymentSettings.optString("upi_id").isNotBlank())),
                    onClick = {
                    if (!shopIsOpen) { checkoutMessage = shopAvailability.message; return@Button }
                    if (orderType == "home_delivery" && !homeDeliveryAvailable) { checkoutMessage = "Home delivery abhi available nahi hai."; return@Button }
                    if (orderType == "pickup" && !pickupAvailable) { checkoutMessage = "Pickup abhi available nahi hai."; return@Button }
                    if (customerAccountToken.isNotBlank() && customerAccountBiometricEnabled && customerAccountBiometricLocked) {
                        checkoutMessage = "Shopping account unlock karein, phir order confirm karein."
                        authenticateCustomerAccountBiometric { customerAccountBiometricLocked = false }
                        return@Button
                    }
                    if (customerAccountToken.isBlank()) {
                        checkoutMessage = "Order place karne se pehle apne shopping account mein login ya register karein."
                        customerAccountEntryMode = "login"
                        showCustomerAccountDialog = true
                        return@Button
                    }
                    val cleanName = customerName.trim()
                    val cleanMobile = customerMobile.filter(Char::isDigit)
                    if (cleanName.isBlank()) { checkoutMessage = "Customer name enter karein."; return@Button }
                    if (cleanMobile.length != 10) { checkoutMessage = "Valid 10-digit mobile number enter karein."; return@Button }
                    if (orderType == "home_delivery" && deliveryAddress.trim().isBlank()) { checkoutMessage = "Home delivery ke liye address zaroori hai."; return@Button }
                    if (orderType == "pickup" && !deliverySlotEnabled && pickupTime.trim().isBlank()) { checkoutMessage = "Pickup ka expected time enter karein."; return@Button }
                    if (deliverySlotEnabled && selectedDeliverySlotId.isNullOrBlank()) { checkoutMessage = "Available time slot select karein."; return@Button }
                    if (slotLoading) { checkoutMessage = "Time slots load hone ka wait karein."; return@Button }
                    prefs.edit().putString("mobile", cleanMobile).apply()
                    checkoutBusy = true
                    checkoutMessage = ""
                    scope.launch {
                        try {
                            val itemsJson = JSONArray()
                            cartLines.forEach { cartLine ->
                                val line = JSONObject().put("product_id", cartLine.product.id).put("quantity", cartLine.quantity)
                                cartLine.optionId?.let { line.put("option_id", it) }
                                cartLine.customWeightGrams?.let { line.put("custom_weight_grams", it) }
                                itemsJson.put(line)
                            }
                            val payload = JSONObject()
                                .put("p_customer_name", cleanName)
                                .put("p_customer_mobile", cleanMobile)
                                .put("p_order_type", orderType)
                                .put("p_delivery_address", if (orderType == "home_delivery") deliveryAddress.trim() else "")
                                .put("p_pickup_time", if (orderType == "pickup") pickupTime.trim() else "")
                                .put("p_payment_method", paymentMethod)
                                .put("p_customer_note", customerNote.trim())
                                .put("p_items", itemsJson)
                                .put("p_claim_offer", claimedOfferId != null)
                                .put("p_offer_id", claimedOfferId ?: JSONObject.NULL)
                                .put("p_customer_latitude", (selectedAddressLatitude ?: lastKnownCoordinates().first) ?: JSONObject.NULL)
                                .put("p_customer_longitude", (selectedAddressLongitude ?: lastKnownCoordinates().second) ?: JSONObject.NULL)
                                .put("p_packing_preference", JSONObject()
                                    .put("keep_items_together", keepItemsTogether)
                                    .put("separate_heavy_light", separateHeavyLight)
                                    .put("cleaning_away_from_food", cleaningAwayFromFood)
                                    .put("less_plastic", lessPlastic)
                                    .put("note", if (packingNote.isBlank()) JSONObject.NULL else packingNote.trim()))
                                .put("p_delivery_slot_id", if (deliverySlotEnabled) selectedDeliverySlotId ?: JSONObject.NULL else JSONObject.NULL)
                            val result = withContext(Dispatchers.IO) {
                                val placed = api.placeOrderForAccount(payload, customerAccountToken)
                                val orderId = placed.optString("order_id")
                                if (orderId.isNotBlank()) {
                                    // Persist the order ID immediately: a follow-up access-link or push failure
                                    // must never make a successfully created order look like a failed checkout.
                                    prefs.edit().putString("last_order_id", orderId).apply()
                                    runCatching {
                                        api.bindCustomerOrderAccess(orderId, cleanMobile, customerAccessKey, api.customerAccountSessionHash(customerAccountToken))
                                    }.onFailure {
                                        placed.put("customer_access_pending", true)
                                        prefs.edit()
                                            .putString("pending_order_access_binding", orderId)
                                            .putString("pending_order_access_mobile", cleanMobile)
                                            .apply()
                                    }
                                    // Best-effort push: do not undo a successful order if FCM is temporarily unavailable.
                                    runCatching { api.sendOrderCreatedNotification(orderId) }
                                        .onFailure { placed.put("admin_push_warning", true) }
                                }
                                placed
                            }
                            // Session-aware FCM registration is handled by the account-session effect.
                            // Order creation must not bind a guest/mobile-only token to order pushes.
                            cart.clear()
                            selectedOptions.clear()
                            customWeights.clear()
                            claimedOfferId = null
                            checkoutMessage = "Order #" + result.optString("order_number") + " place ho gaya." +
                                if (result.optBoolean("customer_access_pending")) " My Orders access link retry ke liye save hai; My Orders refresh karein." else ""
                            info = checkoutMessage
                            showCheckout = false
                            activeTab = 2
                        } catch (e: Exception) {
                            checkoutMessage = e.message ?: "Order place nahi ho paya."
                        } finally { checkoutBusy = false }
                    }
                }) { Text(if (checkoutBusy) "Please wait..." else "Confirm order") }
            },
            dismissButton = { TextButton(onClick = { showCheckout = false }, enabled = !checkoutBusy) { Text("Cancel") } }
        )
    }
    if (showCustomerAccountDialog) {
        CustomerAccountDialog(
            api = api,
            initialMode = customerAccountEntryMode,
            onDismiss = { showCustomerAccountDialog = false },
            onAuthenticated = { token, name, mobile ->
                customerAccountSecurePrefs?.edit()?.putString("session_token", token)?.apply()
                customerAccountToken = token
                customerAccountBiometricLocked = false
                customerName = name
                customerMobile = mobile
                prefs.edit().putString("mobile", mobile).apply()
                showCustomerAccountDialog = false
                ordersMessage = "Account login successful. Orders securely load ho rahe hain."
            }
        )
    }
    if (showAddressMapPicker) {
        AlertDialog(
            onDismissRequest = { showAddressMapPicker = false },
            title = { Text("Pin your delivery location") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Map ko move karke crosshair ko apne ghar ya delivery gate par rakhein. Confirm karne se pehle landmark/address check karein.", style = MaterialTheme.typography.bodySmall)
                    Box(Modifier.fillMaxWidth().height(330.dp)) {
                        AndroidView(
                            factory = { mapContext ->
                                Configuration.getInstance().userAgentValue = mapContext.packageName
                                MapView(mapContext).apply {
                                    setTileSource(TileSourceFactory.MAPNIK)
                                    setMultiTouchControls(true)
                                    onResume()
                                    controller.setZoom(17.0)
                                    controller.setCenter(addressMapCenter)
                                    addressMapView = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        Text("＋", modifier = Modifier.align(androidx.compose.ui.Alignment.Center), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Text("Map center is your selected pin.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val center = addressMapView?.mapCenter
                    if (center != null) {
                        val lat = center.latitude
                        val lng = center.longitude
                        selectedAddressLatitude = lat
                        selectedAddressLongitude = lng
                        val resolved = runCatching {
                            @Suppress("DEPRECATION")
                            android.location.Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)?.firstOrNull()?.getAddressLine(0)
                        }.getOrNull().orEmpty()
                        val pinText = "GPS: %.6f, %.6f".format(Locale.US, lat, lng)
                        deliveryAddress = listOf(resolved, pinText).filter { it.isNotBlank() }.distinct().joinToString(", ")
                        selectedSavedAddress = null
                        checkoutMessage = "Map pin added. House number/landmark verify kar lein."
                    } else {
                        checkoutMessage = "Map location load nahi hui. Dobara try karein."
                    }
                    showAddressMapPicker = false
                }) { Text("Use this pin") }
            },
            dismissButton = { TextButton(onClick = { showAddressMapPicker = false }) { Text("Cancel") } }
        )
    }
    if (complaintOrder != null) {
        val order = complaintOrder!!
        AlertDialog(onDismissRequest = { if (!complaintBusy) complaintOrder = null }, title = { Text("Report order issue") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Order #${order.optString("order_number")} • ${complaintItemName}")
                Text("Issue type")
                listOf("damaged" to "Damaged", "wrong_item" to "Wrong item", "missing_item" to "Missing item", "quality" to "Quality", "expiry" to "Expiry", "other" to "Other").forEach { (value,label) -> FilterChip(selected = complaintType == value, onClick = { complaintType = value }, label = { Text(label) }) }
                OutlinedTextField(complaintDescription, { complaintDescription = it }, Modifier.fillMaxWidth(), label = { Text("Describe the issue") }, minLines = 3)
                OutlinedButton(onClick = { complaintPhotoPicker.launch("image/*") }, enabled = !complaintBusy, modifier = Modifier.fillMaxWidth()) { Text(if (complaintPhotoUri == null) "Attach complaint photo (optional)" else "Change attached photo") }
                complaintPhotoUri?.let { Text("Photo selected: " + (it.lastPathSegment ?: "image"), style = MaterialTheme.typography.bodySmall) }
                Text("JPG, PNG or WEBP • max 5 MB", style = MaterialTheme.typography.labelSmall)
            }
        }, confirmButton = { Button(enabled = !complaintBusy && complaintDescription.trim().length >= 5, onClick = {
            complaintBusy = true
            scope.launch { try {
                val photoBytes = complaintPhotoUri?.let { uri -> withContext(Dispatchers.IO) {
                    val maxPhotoBytes = 5 * 1024 * 1024
                    val resolver = context.contentResolver
                    val declaredSize = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
                    if (declaredSize > maxPhotoBytes) throw IOException("Photo 5 MB se chhoti honi chahiye.")
                    resolver.openInputStream(uri)?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > maxPhotoBytes) throw IOException("Photo 5 MB se chhoti honi chahiye.")
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: throw IOException("Photo read nahi ho payi.")
                } }
                val photoMime = complaintPhotoUri?.let { context.contentResolver.getType(it) ?: "image/jpeg" } ?: "image/jpeg"
                if (photoBytes != null && photoMime !in listOf("image/jpeg","image/png","image/webp")) throw IOException("Sirf JPG, PNG ya WEBP photo attach karein.")
                val result = withContext(Dispatchers.IO) { api.submitComplaint(order.optString("id"), order.optString("order_number"), customerMobile, complaintItemName, complaintType, complaintDescription.trim(), customerAccessKey, photoBytes, photoMime) }
                ordersMessage = "Complaint #${result.optJSONObject("complaint")?.optString("complaint_number")} submitted successfully."
                complaintOrder = null
                complaintPhotoUri = null
            } catch (ex: Exception) { ordersMessage = ex.message ?: "Complaint submit nahi hui." } finally { complaintBusy = false } }
        }) { Text(if (complaintBusy) "Submitting..." else "Submit complaint") } }, dismissButton = { TextButton(onClick = { complaintOrder = null }, enabled = !complaintBusy) { Text("Cancel") } })
        }
    }
}


@Composable
private fun DeliveryMiniMap(shopLat:Double,shopLng:Double,customerLat:Double,customerLng:Double,courierLat:Double=0.0,courierLng:Double=0.0){
 val context=LocalContext.current
 val api=remember{StoreApi()}
 val hasCustomer=customerLat!=0.0&&customerLng!=0.0&&customerLat in -90.0..90.0&&customerLng in -180.0..180.0
 val hasCourier=courierLat!=0.0&&courierLng!=0.0&&courierLat in -90.0..90.0&&courierLng in -180.0..180.0
 val map=remember(shopLat,shopLng,customerLat,customerLng,courierLat,courierLng){
  Configuration.getInstance().userAgentValue=context.packageName
  MapView(context).apply{
   setTileSource(TileSourceFactory.MAPNIK);setMultiTouchControls(true)
   val shop=GeoPoint(shopLat,shopLng)
   overlays.add(Marker(this).apply{position=shop;title="Yaseen Kirana Store"})
   if(hasCustomer){
    val destination=GeoPoint(customerLat,customerLng)
    overlays.add(Marker(this).apply{position=destination;title="Your delivery location"})
    overlays.add(Polyline().apply{setPoints(listOf(shop,destination));title="Shop to customer route"})
    if(hasCourier){val courier=GeoPoint(courierLat,courierLng);overlays.add(Marker(this).apply{position=courier;title="Delivery partner • Live location"});overlays.add(Polyline().apply{setPoints(listOf(courier,destination));title="Delivery partner to your location"})}
    val allPoints=mutableListOf(shop,destination).apply{if(hasCourier)add(GeoPoint(courierLat,courierLng))}
    val north=allPoints.maxOf{it.latitude};val south=allPoints.minOf{it.latitude}
    val east=allPoints.maxOf{it.longitude};val west=allPoints.minOf{it.longitude}
    controller.setCenter(GeoPoint((north+south)/2,(east+west)/2))
    controller.zoomToSpan(maxOf((north-south)*1.35,0.004),maxOf((east-west)*1.35,0.004))
   }else{controller.setCenter(shop);controller.setZoom(15.0)}
  }
 }
 LaunchedEffect(shopLat,shopLng,customerLat,customerLng){
  if(hasCustomer)runCatching{withContext(Dispatchers.IO){api.deliveryRoute(shopLat,shopLng,customerLat,customerLng)}}.getOrNull()?.let{coordinates->
   val points=(0 until coordinates.length()).mapNotNull{i->coordinates.optJSONArray(i)?.let{pair->if(pair.length()>=2)GeoPoint(pair.optDouble(1),pair.optDouble(0)) else null}}
   if(points.size>=2){map.overlays.removeAll{it is Polyline};map.overlays.add(Polyline().apply{setPoints(points);title="Road route • Shop to customer"});val north=points.maxOf{it.latitude};val south=points.minOf{it.latitude};val east=points.maxOf{it.longitude};val west=points.minOf{it.longitude};map.controller.setCenter(GeoPoint((north+south)/2,(east+west)/2));map.controller.zoomToSpan(maxOf((north-south)*1.15,0.004),maxOf((east-west)*1.15,0.004));map.invalidate()}
  }
 }
 AndroidView(factory={map},modifier=Modifier.fillMaxWidth().height(210.dp))
 DisposableEffect(map){map.onResume();onDispose{map.onPause();map.onDetach()}}
}


private fun invoiceWeightInKg(unit: String, quantity: Double): Double? {
    val normalized = unit.trim().lowercase(Locale.ROOT)
    val sizedUnit = Regex("""(\d+(?:\.\d+)?)\s*(kg|kgs|g|gm|gram|grams)\b""").find(normalized)
    if (sizedUnit != null) {
        val size = sizedUnit.groupValues[1].toDoubleOrNull() ?: return null
        return if (sizedUnit.groupValues[2].startsWith("kg")) quantity * size else quantity * size / 1000.0
    }
    return when (normalized) {
        "kg", "kgs" -> quantity
        "g", "gm", "gram", "grams" -> quantity / 1000.0
        else -> null
    }
}


private fun writeInvoicePdf(context: Context, uri: Uri, rawText: String, logo: Bitmap? = null, qr: Bitmap? = null, qrAmount: Double = 0.0, qrAlreadyPaid: Boolean = false) {
    data class InvoiceItem(val number: String, val name: String, val cells: List<String>)
    val sourceLines = rawText.replace("\\n", "\n").lines()
    val gridIndex = sourceLines.indexOfFirst { it.contains("ITEM GRID") }
    val headerLines = (if (gridIndex >= 0) sourceLines.take(gridIndex) else sourceLines.take(6))
        .filter { it.isNotBlank() && !it.equals("YASEEN KIRANA STORE", true) }
    val itemRows = mutableListOf<InvoiceItem>()
    val footerLines = mutableListOf<String>()
    var i = if (gridIndex >= 0) gridIndex + 1 else 0
    while (i < sourceLines.size) {
        val line = sourceLines[i].trim()
        if (Regex("^\\d+\\s*\\|\\s*.+").matches(line)) {
            val parts = line.split("|", limit = 2)
            val number = parts.firstOrNull()?.trim().orEmpty()
            val name = parts.getOrNull(1)?.trim().orEmpty()
            val detail = sourceLines.getOrNull(i + 1).orEmpty().trim()
            val values = if (detail.contains("|")) detail.split(Regex("\\s*\\|\\s*")).map { it.trim() } else emptyList()
            itemRows.add(InvoiceItem(number, name, listOf(number, name) + values.take(5).let { it + List((5 - it.size).coerceAtLeast(0)) { "" } }))
            i += if (values.isNotEmpty()) 2 else 1
        } else {
            if (line.isNotBlank() && !line.startsWith("No. |") && !line.startsWith("Qty |") && !line.startsWith("---")) footerLines.add(line)
            i++
        }
    }

    val document = PdfDocument()
    val pageWidth = 595
    val pageHeight = 842
    val margin = 26f
    val tableLeft = margin
    val xs = floatArrayOf(26f, 60f, 222f, 272f, 342f, 414f, 500f, 569f)
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(35, 45, 38); textSize = 9f; typeface = Typeface.DEFAULT }
    val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(70, 80, 72); textSize = 8f; typeface = Typeface.DEFAULT }
    val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(23, 61, 50); textSize = 10f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    val columnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(23, 61, 50); textSize = 8f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(201, 169, 110); strokeWidth = 0.8f }
    val headerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(237, 243, 237) }
    fun wrap(value: String, paint: Paint, maxWidth: Float): List<String> {
        if (value.isBlank()) return listOf("")
        val result = mutableListOf<String>()
        var rest = value.trim()
        while (rest.isNotEmpty()) {
            val count = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
            var cut = count
            if (count < rest.length) {
                val space = rest.lastIndexOf(' ', count - 1)
                if (space > 0) cut = space
            }
            result.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        return result.ifEmpty { listOf("") }
    }
    var pageNumber = 1
    var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
    var canvas = page.canvas
    var y = 0f
    fun drawTableHeader() {
        val top = y
        canvas.drawRoundRect(tableLeft, top, xs.last(), top + 34f, 5f, 5f, headerFill)
        val labels = listOf("No.", "Product Name", "Qty", "Kg/Piece", "MRP", "Selling Price", "Amount")
        labels.forEachIndexed { col, label ->
            wrap(label, columnPaint, xs[col + 1] - xs[col] - 5f).take(2).forEachIndexed { line, value ->
                canvas.drawText(value, (xs[col] + xs[col + 1]) / 2f, top + 14f + line * 10f, columnPaint)
            }
        }
        y += 34f
        canvas.drawLine(xs.first(), y, xs.last(), y, rulePaint)
    }
    fun nextPage() {
        document.finishPage(page)
        pageNumber++
        page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        canvas = page.canvas
        y = margin
        drawTableHeader()
    }

    // First-page masthead: original logo/customer metadata on the left, dynamic QR on the right.
    if (logo != null && !logo.isRecycled) {
        val logoScale = minOf(300f / logo.width, 68f / logo.height, 1f)
        val logoW = (logo.width * logoScale).coerceAtLeast(1f)
        val logoH = (logo.height * logoScale).coerceAtLeast(1f)
        canvas.drawBitmap(logo, android.graphics.Rect(0, 0, logo.width, logo.height),
            android.graphics.RectF(margin, 24f, margin + logoW, 24f + logoH),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
    val storeNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(23, 61, 50); textSize = 13f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    canvas.drawText("YASEEN KIRANA STORE", margin, 108f, storeNamePaint)
    var metaY = 128f
    headerLines.forEach { line ->
        wrap(line, smallPaint, 350f).forEach { value ->
            canvas.drawText(value, margin, metaY, smallPaint)
            metaY += 15f
        }
    }
    if (qr != null && qrAmount > 0.0 && !qr.isRecycled) {
        val qrSize = 128f
        canvas.drawBitmap(qr, android.graphics.Rect(0, 0, qr.width, qr.height),
            android.graphics.RectF(430f, 26f, 430f + qrSize, 26f + qrSize),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(23, 61, 50); textSize = 10f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        canvas.drawText("Scan & Pay UPI ₹" + String.format(Locale.US, "%.2f", qrAmount), 494f, 168f, amountPaint)
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(23, 61, 50); textSize = 7f; textAlign = Paint.Align.CENTER }
        if (qrAlreadyPaid) {
            val warning = Paint(notePaint).apply { color = android.graphics.Color.rgb(183, 28, 28); textSize = 8f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
            canvas.drawText("ALREADY PAID - DO NOT PAY AGAIN", 494f, 181f, warning)
        } else {
            canvas.drawText("Payment ke baad screenshot bhejein", 494f, 181f, notePaint)
        }
        canvas.drawText("THANK YOU", 494f, 193f, notePaint)
    }

    y = maxOf(218f, metaY + 12f)
    drawTableHeader()
    itemRows.forEach { item ->
        val nameLines = wrap(item.name, bodyPaint, xs[2] - xs[1] - 8f)
        val cellLines = item.cells.drop(2).take(5).mapIndexed { index, value ->
            wrap(value, smallPaint, xs[index + 3] - xs[index + 2] - 5f)
        }
        val maxLines = maxOf(nameLines.size, cellLines.maxOfOrNull { it.size } ?: 1)
        val rowHeight = maxOf(26f, 9f + maxLines * 11f)
        if (y + rowHeight > pageHeight - 92f) nextPage()
        val base = y + 16f
        val centerPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(item.number, (xs[0] + xs[1]) / 2f, base, centerPaint)
        nameLines.forEachIndexed { line, value -> canvas.drawText(value, xs[1] + 4f, base + line * 11f, bodyPaint) }
        cellLines.forEachIndexed { col, lines ->
            lines.take(3).forEachIndexed { line, value ->
                val p = Paint(smallPaint).apply { textAlign = Paint.Align.CENTER }
                canvas.drawText(value, (xs[col + 2] + xs[col + 3]) / 2f, base + line * 10f, p)
            }
        }
        y += rowHeight
        canvas.drawLine(xs.first(), y, xs.last(), y, rulePaint)
        for (x in xs) canvas.drawLine(x, y - rowHeight, x, y, rulePaint)
    }
    y += 18f
    footerLines.forEach { line ->
        val isTotal = line.contains("Total:", true) || line.contains("TOTAL", true) || line.contains("Savings", true) || line.contains("MRP", true)
        val p = if (isTotal) boldPaint else bodyPaint
        val wrapped = wrap(line, p, pageWidth - margin * 2)
        if (y + wrapped.size * 14f > pageHeight - margin) nextPage()
        wrapped.forEach { value ->
            canvas.drawText(value, margin, y, p)
            y += if (isTotal) 16f else 14f
        }
    }
    document.finishPage(page)
    try {
        val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open selected PDF destination")
        output.use { document.writeTo(it) }
    } finally {
        document.close()
    }
}


private fun writeInvoicePng(context: Context, uri: Uri, rawText: String, logo: Bitmap? = null, qr: Bitmap? = null, qrAmount: Double = 0.0, qrAlreadyPaid: Boolean = false) {
    val tempDirectory = File(context.cacheDir, "invoice_png_render").apply { mkdirs() }
    val safeName = "invoice_${System.currentTimeMillis()}"
    val tempPdf = File(tempDirectory, "$safeName.pdf")
    val tempUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempPdf)
    try {
        writeInvoicePdf(context, tempUri, rawText, logo, qr, qrAmount, qrAlreadyPaid)
        val descriptor = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
        descriptor.use { parcel ->
            PdfRenderer(parcel).use { renderer ->
                if (renderer.pageCount !in 1..6) throw IOException("Invoice image supports 1 to 6 pages; save as PDF for longer invoices.")
                val scale = 2
                val pageWidth = 595 * scale
                val pageHeight = 842 * scale
                val combined = Bitmap.createBitmap(pageWidth, pageHeight * renderer.pageCount, Bitmap.Config.ARGB_8888)
                val outputCanvas = android.graphics.Canvas(combined)
                outputCanvas.drawColor(android.graphics.Color.WHITE)
                for (pageIndex in 0 until renderer.pageCount) {
                    renderer.openPage(pageIndex).use { page ->
                        val pageBitmap = Bitmap.createBitmap(pageWidth, pageHeight, Bitmap.Config.ARGB_8888)
                        pageBitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        outputCanvas.drawBitmap(pageBitmap, 0f, (pageIndex * pageHeight).toFloat(), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        pageBitmap.recycle()
                    }
                }
                val output = context.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open selected PNG destination")
                output.use { stream ->
                    if (!combined.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("PNG encoding failed")
                }
                combined.recycle()
            }
        }
    } finally {
        tempPdf.delete()
    }
}

// Customer home/catalog premium visual refinement. UI-only modifier helpers; state and checkout logic unchanged.
private fun customerPremiumCardModifier(): Modifier = Modifier
    .clip(RoundedCornerShape(22.dp))
    .border(1.dp, Color(0xFFE4E9DF), RoundedCornerShape(22.dp))
    .background(Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF7F8F2))))

private fun customerPremiumActionModifier(): Modifier = Modifier
    .clip(RoundedCornerShape(14.dp))
    .border(1.dp, Color(0xFFDCE5DA), RoundedCornerShape(14.dp))

private fun customerPremiumSectionModifier(): Modifier = Modifier
    .clip(RoundedCornerShape(18.dp))
    .background(Color(0xFFF7F8F3))
    .border(1.dp, Color(0xFFE8EAE1), RoundedCornerShape(18.dp))
