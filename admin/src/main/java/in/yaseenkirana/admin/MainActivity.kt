package com.yaseen.kirana.admin

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import coil.compose.AsyncImage
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.print.PrintHelper
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale


private fun createOrderQrBitmap(payload: String): android.graphics.Bitmap? = runCatching {
    val matrix = com.google.zxing.MultiFormatWriter().encode(payload, com.google.zxing.BarcodeFormat.QR_CODE, 420, 420)
    android.graphics.Bitmap.createBitmap(matrix.width, matrix.height, android.graphics.Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until matrix.width) for (y in 0 until matrix.height) setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
}.getOrNull()

private fun lookupOpenFoodFactsBarcode(code: String): JSONObject? = runCatching {
    val encoded = java.net.URLEncoder.encode(code, "UTF-8")
    val connection = (java.net.URL("https://world.openfoodfacts.org/api/v2/product/$encoded.json?fields=product_name,product_name_en,quantity").openConnection() as java.net.HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 7000
        readTimeout = 7000
        setRequestProperty("User-Agent", "YaseenKiranaStore/1.0 (Android)")
    }
    try {
        if (connection.responseCode !in 200..299) return@runCatching null
        val root = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        if (root.optInt("status") != 1) return@runCatching null
        val product = root.optJSONObject("product") ?: return@runCatching null
        val name = product.optString("product_name").ifBlank { product.optString("product_name_en") }.trim()
        if (name.isBlank()) null else JSONObject()
            .put("product_name", name)
            .put("unit", product.optString("quantity").ifBlank { "piece" })
    } finally {
        connection.disconnect()
    }
}.getOrNull()

private fun createAdminReceiptBitmap(receipt: String, logo: Bitmap? = null, qr: Bitmap? = null, qrAmount: Double = 0.0): Bitmap {
    val lines = receipt.lines().flatMap { line -> if (line.length <= 58) listOf(line) else line.chunked(58) }
    val width = 720
    val lineHeight = 38
    val height = 420 + lines.size * lineHeight + if (qr != null && qrAmount > 0.0) 340 else 0
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(255, 253, 248))
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(201, 169, 110); style = Paint.Style.STROKE; strokeWidth = 4f }
    canvas.drawRoundRect(12f, 12f, width - 12f, height - 12f, 22f, 22f, border)
    var textStartY = 380f
    if (logo != null && !logo.isRecycled) {
        val scale = minOf(660f / logo.width, 320f / logo.height, 1f)
        val logoWidth = (logo.width * scale).toInt().coerceAtLeast(1)
        val logoHeight = (logo.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(logo, logoWidth, logoHeight, true)
        canvas.drawBitmap(scaled, (width - logoWidth) / 2f, 24f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (scaled !== logo) scaled.recycle()
    } else {
        val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 34f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        canvas.drawText("YASEEN KIRANA STORE", 34f, 65f, heading)
        textStartY = 116f
    }
    val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 45, 38); textSize = 23f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL) }
    lines.forEachIndexed { index, line -> canvas.drawText(line.take(58), 34f, textStartY + index * lineHeight, body) }
    if (qr != null && qrAmount > 0.0 && !qr.isRecycled) {
        val qrSize = 220
        val scaledQr = Bitmap.createScaledBitmap(qr, qrSize, qrSize, true)
        val qrTop = textStartY + lines.size * lineHeight + 24f
        canvas.drawBitmap(scaledQr, (width - qrSize) / 2f, qrTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (scaledQr !== qr) scaledQr.recycle()
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 25f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        canvas.drawText("Scan & Pay UPI  ₹" + String.format(Locale.US, "%.2f", qrAmount), width / 2f, qrTop + qrSize + 38f, amountPaint)
    }
    return bitmap
}


private fun createShareableUpiQrBitmap(payload: String, amount: Double, customer: String, note: String, upiId: String): Bitmap {
    val matrix = com.google.zxing.MultiFormatWriter().encode(payload, com.google.zxing.BarcodeFormat.QR_CODE, 820, 820, mapOf(
        com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.H,
        com.google.zxing.EncodeHintType.MARGIN to 4
    ))
    val qr = Bitmap.createBitmap(820, 820, Bitmap.Config.ARGB_8888)
    for (x in 0 until 820) for (y in 0 until 820) qr.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
    val result = Bitmap.createBitmap(1200, 1480, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    canvas.drawColor(Color.WHITE)
    val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 54f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    val header = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50) }
    canvas.drawRect(0f, 0f, 1200f, 190f, header)
    canvas.drawText("YASEEN KIRANA STORE", 600f, 88f, title)
    title.color = Color.rgb(232, 212, 168); title.textSize = 28f; title.typeface = Typeface.DEFAULT
    canvas.drawText("UPI PAYMENT REQUEST", 600f, 140f, title)
    val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(32, 40, 32); textSize = 74f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    canvas.drawText("₹" + String.format(Locale.US, "%.2f", amount), 600f, 300f, amountPaint)
    val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(98, 107, 99); textSize = 30f; textAlign = Paint.Align.CENTER }
    canvas.drawText("Scan to pay using any UPI app", 600f, 355f, sub)
    var qrTop = 445f
    if (customer.isNotBlank()) { sub.color = Color.rgb(32, 40, 32); sub.textSize = 32f; sub.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); canvas.drawText("For: " + customer.take(42), 600f, 420f, sub); qrTop = 500f }
    if (note.isNotBlank()) { sub.color = Color.rgb(98, 107, 99); sub.textSize = 26f; sub.typeface = Typeface.DEFAULT; canvas.drawText(note.take(58), 600f, if (customer.isNotBlank()) 465f else 420f, sub); qrTop = 500f }
    canvas.drawBitmap(qr, 190f, qrTop, Paint(Paint.ANTI_ALIAS_FLAG))
    qr.recycle()
    val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 28f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    canvas.drawText(upiId.take(60), 600f, 1400f, footer)
    footer.color = Color.rgb(98, 107, 99); footer.textSize = 22f; footer.typeface = Typeface.DEFAULT
    canvas.drawText("Verify shop name and amount in your UPI app", 600f, 1440f, footer)
    return result
}

private fun createUpiPaymentPayload(upiId: String, payeeName: String, amount: Double, note: String): String? {
    if (!Regex("^[A-Za-z0-9._-]+@[A-Za-z0-9.-]+$").matches(upiId.trim()) || !amount.isFinite() || amount <= 0.0) return null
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

class MainActivity:ComponentActivity(){
 private var showNotificationHelp by mutableStateOf(false)
 private var notificationPermissionRequestInFlight=false
 private val notificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  notificationPermissionRequestInFlight=false
  if(!granted)showNotificationHelp=true
 }
 private val locationPermission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){}
 override fun onCreate(savedInstanceState:Bundle?){
  // Capture the real startup exception so a later launch can show a useful
  // diagnostic instead of silently closing. The report stays in app-private storage.
  val crashReportFile=File(filesDir,"admin_last_crash.txt")
  val previousCrashHandler=Thread.getDefaultUncaughtExceptionHandler()
  Thread.setDefaultUncaughtExceptionHandler { thread,error ->
   runCatching {
    crashReportFile.writeText(android.util.Log.getStackTraceString(error).take(12000))
   }
   if(previousCrashHandler!=null) previousCrashHandler.uncaughtException(thread,error)
   else android.os.Process.killProcess(android.os.Process.myPid())
  }
  super.onCreate(savedInstanceState)
  if(crashReportFile.exists()){
   val previousReport=runCatching{crashReportFile.readText().take(12000)}.getOrDefault("Crash report could not be read.")
   setContent {
    MaterialTheme {
     Surface {
      Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
       Text("Admin startup crash report",style=MaterialTheme.typography.titleLarge)
       Text("Is report ka screenshot bhej dein. Isse asli crash ka reason milega.",style=MaterialTheme.typography.bodyMedium)
       Spacer(Modifier.height(12.dp))
       Text(previousReport,style=MaterialTheme.typography.bodySmall)
       Spacer(Modifier.height(16.dp))
       Button(onClick={crashReportFile.delete();recreate()}) { Text("Report band karke Admin kholen") }
      }
     }
    }
   }
   return
  }
  setContent{
   StoreTheme{
    Box(Modifier.fillMaxSize()){
     StoreScreenEntrance{AdminScreen(intent.getStringExtra("order_id"), intent.getStringExtra("feedback_id"))}
     if(showNotificationHelp){
      AlertDialog(
       onDismissRequest={
        showNotificationHelp=false
        getSharedPreferences("admin_permissions",MODE_PRIVATE).edit().putBoolean("notification_help_dismissed_v1",true).apply()
       },
       title={Text("Notifications band hain")},
       text={Text("Naye orders aur zaroori store updates paane ke liye Yaseen Store Admin ki notification permission Settings mein allow karein.")},
       confirmButton={TextButton(onClick={
        showNotificationHelp=false
        runCatching{startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}
         .onFailure{runCatching{startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",packageName,null)))}}
       }){Text("Settings kholen")}},
       dismissButton={TextButton(onClick={
        showNotificationHelp=false
        getSharedPreferences("admin_permissions",MODE_PRIVATE).edit().putBoolean("notification_help_dismissed_v1",true).apply()
       }){Text("Abhi nahi")}}
      )
     }
    }
   }
  }
  val prefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
  if(!prefs.getBoolean("location_requested_v1",false)){prefs.edit().putBoolean("location_requested_v1",true).apply();locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))}
  if(Build.VERSION.SDK_INT>=33&&!prefs.getBoolean("notification_requested_v1",false)){prefs.edit().putBoolean("notification_requested_v1",true).apply();notificationPermissionRequestInFlight=true;notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)}
 }
 override fun onResume(){
  super.onResume()
  if(Build.VERSION.SDK_INT>=33){
   val prefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
   val allowed=ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
   if(allowed){prefs.edit().putBoolean("notification_help_dismissed_v1",false).apply();showNotificationHelp=false}
   else if(!notificationPermissionRequestInFlight&&prefs.getBoolean("notification_requested_v1",false)&&!prefs.getBoolean("notification_help_dismissed_v1",false))showNotificationHelp=true
  }
 }
 override fun onNewIntent(intent:android.content.Intent){
  super.onNewIntent(intent);setIntent(intent)
  setContent{
   StoreTheme{
    Box(Modifier.fillMaxSize()){
     StoreScreenEntrance{AdminScreen(intent.getStringExtra("order_id"),intent.getStringExtra("feedback_id"))}
     if(showNotificationHelp){
      AlertDialog(
       onDismissRequest={showNotificationHelp=false},
       title={Text("Notifications band hain")},
       text={Text("Naye orders aur zaroori store updates paane ke liye Yaseen Store Admin ki notification permission Settings mein allow karein.")},
       confirmButton={TextButton(onClick={
        showNotificationHelp=false
        runCatching{startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}
         .onFailure{runCatching{startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",packageName,null)))}}
       }){Text("Settings kholen")}},
       dismissButton={TextButton(onClick={showNotificationHelp=false}){Text("Abhi nahi")}}
      )
     }
    }
   }
  }
 }
}

private fun buildHindiProductDescription(name:String,unit:String,keywords:String):String {
 val product=name.trim().ifBlank{"यह उत्पाद"}
 val details=keywords.split(",", "،").map{it.trim()}.filter{it.isNotBlank()}.take(3)
 val focus=if(details.isEmpty()) "घर की रोज़मर्रा की जरूरतों" else details.joinToString("، ")
 return listOf(
  "$product आपकी $focus के लिए एक उपयोगी विकल्प है।",
  "इसे अपनी जरूरत और इस्तेमाल के अनुसार चुनें।",
  "बेहतर अनुभव के लिए उत्पाद को साफ़ और सूखी जगह पर रखें।",
  "खरीदने से पहले पैक पर दी गई मात्रा और जानकारी जरूर जांचें।",
  "उपलब्ध मात्रा: ${unit.ifBlank{"piece"}}।"
 ).joinToString("\n")
}

private data class WhatsAppImportLine(val rawName:String,val productId:String,val quantity:String,val optionId:String="",val grams:String="")
private val adminTabs=listOf("Dashboard","Orders","Customers","Products","Categories","Banners","Offers","Festivals","WhatsApp Import","Delivery","Counter","Inventory","Reports","Cashbook","Complaints","Reviews","Feedback","Notifications","Settings")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@NonRestartableComposable
private fun AdminScreen(initialOrderId:String?=null, initialFeedbackId:String?=null){
 val context=LocalContext.current;
 val storeMotion=LocalStoreMotion.current
 val jarvisPrefs=remember(context){context.getSharedPreferences("jarvis_settings",android.content.Context.MODE_PRIVATE)}
 var jarvisEnabled by remember(jarvisPrefs){mutableStateOf(jarvisPrefs.getBoolean("enabled_v1",false))}
 var jarvisTranscript by remember{mutableStateOf("")}
 var jarvisTextCommand by remember{mutableStateOf("")}
 var jarvisTextCommandPending by remember{mutableStateOf(false)}
 var jarvisReply by remember{mutableStateOf("")}
 var jarvisLastHandled by remember{mutableStateOf("")}
 var jarvisCounterStatus by remember{mutableStateOf("")}
 var jarvisCashbookAmount by remember{mutableStateOf("")}
 var jarvisCashbookDescription by remember{mutableStateOf("")}
 var jarvisCashbookEntryType by remember{mutableStateOf("expense")}
 var jarvisCashbookPendingAmount by remember{mutableStateOf("")}
 var jarvisCashbookPendingDescription by remember{mutableStateOf("")}
 var showJarvisCashbookConfirm by remember{mutableStateOf(false)}
 var jarvisAwaitingConfirmation by remember{mutableStateOf(false)}
 var jarvisCashbookSaving by remember{mutableStateOf(false)}
 var jarvisPendingActionType by remember{mutableStateOf("cashbook")}
 var jarvisPendingFeedbackId by remember{mutableStateOf("")}
 var jarvisPendingFeedbackCustomer by remember{mutableStateOf("")}
 var jarvisPendingFeedbackMessage by remember{mutableStateOf("")}
 var jarvisPendingFeedbackReply by remember{mutableStateOf("")}
 var jarvisPendingOrderId by remember{mutableStateOf("")}
 var jarvisPendingOrderNumber by remember{mutableStateOf("")}
 var jarvisPendingOrderStatus by remember{mutableStateOf("")}
 var jarvisPendingPaymentOrderId by remember{mutableStateOf("")}
 var jarvisPendingPaymentOrderNumber by remember{mutableStateOf("")}
 var jarvisPendingPaymentAmount by remember{mutableStateOf("")}
 var jarvisPendingComplaintId by remember{mutableStateOf("")}
 var jarvisPendingComplaintNumber by remember{mutableStateOf("")}
 var jarvisPendingComplaintStatus by remember{mutableStateOf("")}
 var jarvisPendingReviewId by remember{mutableStateOf("")}
 var jarvisPendingReviewCustomer by remember{mutableStateOf("")}
 var jarvisPendingReviewStatus by remember{mutableStateOf("")}
 var jarvisPendingFeedbackStatusId by remember{mutableStateOf("")}
 var jarvisPendingFeedbackStatusCustomer by remember{mutableStateOf("")}
 var jarvisPendingFeedbackStatus by remember{mutableStateOf("")}
 var jarvisPendingProductId by remember{mutableStateOf("")}
 var jarvisPendingProductName by remember{mutableStateOf("")}
 var jarvisPendingProductField by remember{mutableStateOf("")}
 var jarvisPendingProductValue by remember{mutableStateOf("")}
 var jarvisPendingShopOpen by remember{mutableStateOf<Boolean?>(null)}
 var jarvisPendingServiceField by remember{mutableStateOf("")}
 var jarvisPendingServiceEnabled by remember{mutableStateOf<Boolean?>(null)}
 var jarvisPendingPrepMinutes by remember{mutableStateOf<Int?>(null)}
 var jarvisPendingCustomerNotice by remember{mutableStateOf<String?>(null)}
 var jarvisPendingOfferId by remember{mutableStateOf("")}
 var jarvisPendingOfferTitle by remember{mutableStateOf("")}
 var jarvisPendingOfferActive by remember{mutableStateOf(false)}
 var jarvisPendingCategoryId by remember{mutableStateOf("")}
 var jarvisPendingCategoryName by remember{mutableStateOf("")}
 var jarvisPendingCategoryActive by remember{mutableStateOf<Boolean?>(null)}
 var jarvisPendingVisibilityTable by remember{mutableStateOf("")}
 var jarvisPendingVisibilityId by remember{mutableStateOf("")}
 var jarvisPendingVisibilityName by remember{mutableStateOf("")}
 var jarvisPendingVisibilityActive by remember{mutableStateOf<Boolean?>(null)}
 var jarvisPendingCatalogAction by remember{mutableStateOf<JSONObject?>(null)}
 var jarvisPendingCounterSale by remember{mutableStateOf<JSONObject?>(null)}
 var jarvisPendingDebtorEntry by remember{mutableStateOf<JSONObject?>(null)}
 var jarvisPendingInventoryPurchase by remember{mutableStateOf<JSONObject?>(null)}
 var jarvisPendingSupplierPayment by remember{mutableStateOf<JSONObject?>(null)}
 var jarvisRunOrderAction by remember{mutableStateOf<((JSONObject,String)->Unit)?>(null)}
 var jarvisStatus by remember{mutableStateOf("JARVIS OFF • Microphone inactive")}
 var jarvisTtsReady by remember{mutableStateOf(false)}
 val jarvisTts=remember(context){runCatching{TextToSpeech(context){status->jarvisTtsReady=status==TextToSpeech.SUCCESS}}.getOrNull()}
 LaunchedEffect(jarvisTtsReady){if(jarvisTtsReady)runCatching{
   val hindiVoices=jarvisTts?.voices.orEmpty().filter{it.locale.language=="hi"}
   val maleHindiVoice=hindiVoices
    .filter{it.name.contains("male",true)||it.name.contains("masculine",true)}
    .sortedBy{it.isNetworkConnectionRequired}
    .firstOrNull()
   val hindiFallback=hindiVoices.sortedBy{it.isNetworkConnectionRequired}.firstOrNull()
   jarvisTts?.language=Locale("hi","IN")
   (maleHindiVoice?:hindiFallback)?.let{jarvisTts?.voice=it}
   jarvisTts?.setPitch(0.96f)
   jarvisTts?.setSpeechRate(1.0f)
   jarvisStatus=if(maleHindiVoice!=null) "Calm Hindi voice active • Normal speed" else "Hindi voice active • Calm tone • Normal speed (voice type depends on phone TTS)"
  }}
 DisposableEffect(jarvisTts){onDispose{runCatching{jarvisTts?.stop();jarvisTts?.shutdown()}}}
 val jarvisAudioPermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(granted){jarvisEnabled=true;jarvisPrefs.edit().putBoolean("enabled_v1",true).apply();jarvisStatus="JARVIS ON • Tap mic to speak";if(jarvisTtsReady)jarvisTts?.speak("Hi Shahrukh Bhai. Main taiyaar hoon. Bataiye aaj dukaan mein kya karna hai?",TextToSpeech.QUEUE_FLUSH,null,"jarvis_welcome")}
  else{jarvisEnabled=false;jarvisPrefs.edit().putBoolean("enabled_v1",false).apply();jarvisStatus="Microphone permission nahi mili. JARVIS OFF hai."}
 }
 val jarvisSpeechLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
  val spoken=result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
  if(result.resultCode==android.app.Activity.RESULT_OK&&spoken.isNotBlank()){
   jarvisTranscript=spoken;jarvisStatus="Aapki baat samajh raha hoon..."
  }else{jarvisStatus="Awaaz clear nahi mili. Dobara try karein."}
 }
 fun startJarvisListening(){
  jarvisTranscript="";jarvisLastHandled=""
  if(!jarvisEnabled){jarvisStatus="Pehle Settings se JARVIS ON karein.";return}
  if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){jarvisAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);return}
  val speechIntent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
   putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
   putExtra(RecognizerIntent.EXTRA_LANGUAGE,"hi-IN")
   putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,"hi-IN")
   putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE,false)
   putExtra(RecognizerIntent.EXTRA_PROMPT,"Shahrukh Bhai, JARVIS sun raha hai...")
   putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
  }
  runCatching{jarvisSpeechLauncher.launch(speechIntent)}.onFailure{jarvisStatus="Is phone mein speech recognition service available nahi hai."}
 }
 val api=remember{StoreApi()};val scope=rememberCoroutineScope();var selectedProductImageUri by remember{mutableStateOf<Uri?>(null)};val productImagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->selectedProductImageUri=uri};var selectedBannerImageUri by remember{mutableStateOf<Uri?>(null)};val bannerImagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->selectedBannerImageUri=uri};var selectedFestivalImageUri by remember{mutableStateOf<Uri?>(null)};val festivalImagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->selectedFestivalImageUri=uri};val deliveryLocationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ }
 val lifecycleOwner=androidx.lifecycle.compose.LocalLifecycleOwner.current
 val secureSessionPrefs=remember(context){
  runCatching{
   val masterKey=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
   EncryptedSharedPreferences.create(context,"admin_secure_session",masterKey,
    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
  }.getOrNull()
 }
 var sessionRestoring by remember{mutableStateOf(true)};var sessionRestoreAttempt by remember{mutableStateOf(0)};var canRetrySessionRestore by remember{mutableStateOf(false)}
 var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var passwordVisible by remember{mutableStateOf(false)};var session by remember{mutableStateOf<StoreSession?>(null)};var editNameEn by remember{mutableStateOf("")};var editNameHi by remember{mutableStateOf("")};var editDescription by remember{mutableStateOf("")};var editImageUrl by remember{mutableStateOf("")};var editUnit by remember{mutableStateOf("piece")};var editMrp by remember{mutableStateOf("")}
 var adminDataLoading by remember{mutableStateOf(false)};var tab by remember{mutableStateOf("Dashboard")};var customerSearch by remember{mutableStateOf("")};var orderSearch by remember{mutableStateOf("")};var productSearch by remember{mutableStateOf("")};var orderStatusFilter by remember{mutableStateOf("all")};var selectedOrderIds by remember{mutableStateOf(setOf<String>())};var busy by remember{mutableStateOf(false)};var loadFailed by remember{mutableStateOf(false)};var failedAdminSections by remember{mutableStateOf(emptySet<String>())};var message by remember{mutableStateOf("Authorized admin account se login karein.")}
 var orders by remember{mutableStateOf(emptyList<JSONObject>())};var counterSales by remember{mutableStateOf(emptyList<JSONObject>())};var adminNotifications by remember{mutableStateOf(emptyList<JSONObject>())};var adminNotificationsLoading by remember{mutableStateOf(false)};var adminNotificationsError by remember{mutableStateOf(false)};var products by remember{mutableStateOf(emptyList<JSONObject>())};var categories by remember{mutableStateOf(emptyList<JSONObject>())};var banners by remember{mutableStateOf(emptyList<JSONObject>())};var offers by remember{mutableStateOf(emptyList<JSONObject>())};var complaints by remember{mutableStateOf(emptyList<JSONObject>())};var complaintsLoadError by remember{mutableStateOf(false)};var reviews by remember{mutableStateOf(emptyList<JSONObject>())};var customerFeedback by remember{mutableStateOf(emptyList<JSONObject>())};val feedbackReplyDrafts=remember{mutableStateMapOf<String,String>()}
 var selectedOrder by remember{mutableStateOf<JSONObject?>(null)};var packingDraft by remember{mutableStateOf(emptyMap<String,Boolean>())};var packingBagCount by remember{mutableStateOf("0")};var packingNote by remember{mutableStateOf("")};var selectedCounterSale by remember{mutableStateOf<JSONObject?>(null)};var counterPackingLines by remember{mutableStateOf(emptyList<JSONObject>())};var counterPackingDraft by remember{mutableStateOf(emptyMap<String,Boolean>())};var counterPackingBagCount by remember{mutableStateOf("0")};var counterPackingNote by remember{mutableStateOf("")};var showBillEditor by remember{mutableStateOf(false)};var billDraft by remember{mutableStateOf(emptyList<JSONObject>())};var billRevisionReason by remember{mutableStateOf("")};var otp by remember{mutableStateOf("")};var editProduct by remember{mutableStateOf<JSONObject?>(null)};var pricingProduct by remember{mutableStateOf<JSONObject?>(null)};var pricingMode by remember{mutableStateOf("weight")};var pricingOptionsText by remember{mutableStateOf("100g:20,250g:45,500g:90,1kg:170")};var pricingCustomEnabled by remember{mutableStateOf(false)};var pricingRateKg by remember{mutableStateOf("")};var pricingMinGrams by remember{mutableStateOf("100")};var pricingMaxGrams by remember{mutableStateOf("1000")};var pricingStepGrams by remember{mutableStateOf("50")};var pricingSinglePrice by remember{mutableStateOf("")};var pricingBundleQty by remember{mutableStateOf("2")};var pricingBundlePrice by remember{mutableStateOf("")};var pricingSaving by remember{mutableStateOf(false)};var pricingLoaded by remember{mutableStateOf(false)};var pricingLoadError by remember{mutableStateOf(false)};var editPrice by remember{mutableStateOf("")};var editStock by remember{mutableStateOf("")};var editSku by remember{mutableStateOf("")};var editPurchaseCost by remember{mutableStateOf("")};var editExpiry by remember{mutableStateOf("")};var editKeywords by remember{mutableStateOf("")}
 var pendingCounterBills=remember(context){mutableStateListOf<JSONObject>().apply{try{val raw=context.getSharedPreferences("admin_counter_queue",0).getString("pending_bills","[]")?:"[]";val saved=JSONArray(raw);for(i in 0 until saved.length())saved.optJSONObject(i)?.let{add(JSONObject(it.toString()))}}catch(_:Exception){}}}
 fun persistPendingCounterBills(){val arr=JSONArray();pendingCounterBills.forEach{arr.put(it)};context.getSharedPreferences("admin_counter_queue",0).edit().putString("pending_bills",arr.toString()).apply()}
 suspend fun syncPendingCounterBills(s:StoreSession):Int{var synced=0;for(entry in pendingCounterBills.toList()){val previousBalance=entry.optDouble("previous_balance",0.0);val result=withContext(Dispatchers.IO){if(entry.optString("payment_method")=="split")api.createCounterSaleSplit(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("notes","Counter APK"),JSONArray(entry.optString("items","[]")),JSONArray(entry.optString("payment_breakdown","[]")),previousBalance,s)else api.createCounterSale(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("payment_method"),entry.optString("payment_status"),entry.optString("notes","Counter APK"),JSONArray(entry.optString("items","[]")),previousBalance,s)};val id=entry.getString("client_bill_id");pendingCounterBills.removeAll{it.optString("client_bill_id")==id};persistPendingCounterBills();synced++;val billNo=result.optString("counter_number");if(billNo.isNotBlank())message="Pending counter bill #$billNo synced."};return synced}
 var trackingOrderId by remember{mutableStateOf<String?>(null)};var counterProductSearch by remember{mutableStateOf("")};var counterMenu by remember{mutableStateOf(false)};var counterProduct by remember{mutableStateOf<JSONObject?>(null)};var counterProductPricing by remember{mutableStateOf<JSONObject?>(null)};var counterPricingLoading by remember{mutableStateOf(false)};var counterQty by remember{mutableStateOf("1")};var counterName by remember{mutableStateOf("")};var counterMobile by remember{mutableStateOf("")};var counterNotes by remember{mutableStateOf("")};var counterPreviousBalance by remember{mutableStateOf("")};var counterMethod by remember{mutableStateOf("cash")};var counterPayment by remember{mutableStateOf("paid")};var counterLines by remember{mutableStateOf(emptyList<JSONObject>())};var counterCustomBarcode by remember{mutableStateOf("")};var counterCustomName by remember{mutableStateOf("")};var counterCustomQty by remember{mutableStateOf("1")};var counterCustomUnit by remember{mutableStateOf("piece")};var counterCustomPrice by remember{mutableStateOf("")};var counterReceipt by remember{mutableStateOf("")};var counterReceiptQr by remember{mutableStateOf<Bitmap?>(null)};var counterReceiptQrAmount by remember{mutableStateOf(0.0)};var counterQrAmount by remember{mutableStateOf("")};var upiQrCustomerName by remember{mutableStateOf("")};var upiQrPurpose by remember{mutableStateOf("")};var shareableUpiQrBitmap by remember{mutableStateOf<Bitmap?>(null)};var upiQrImageMessage by remember{mutableStateOf("")};var counterWeightOptions by remember{mutableStateOf(emptyList<JSONObject>())};var counterWeightChoice by remember{mutableStateOf("")};var counterWeightGrams by remember{mutableStateOf("250")};var counterWeightMenu by remember{mutableStateOf(false)};var counterSplitCash by remember{mutableStateOf("0")};var counterSplitUpi by remember{mutableStateOf("0")};var counterSplitCard by remember{mutableStateOf("0")};var counterSplitCredit by remember{mutableStateOf("0")};var heldCounterBills=remember(context){mutableStateListOf<JSONObject>().apply{try{val saved=JSONArray(context.getSharedPreferences("admin_counter_held_bills",0).getString("held_bills","[]")?:"[]");for(i in 0 until saved.length())saved.optJSONObject(i)?.let{add(JSONObject(it.toString()))}}catch(_:Exception){}}};
  fun persistHeldCounterBills(){val arr=JSONArray();heldCounterBills.forEach{arr.put(it)};context.getSharedPreferences("admin_counter_held_bills",0).edit().putString("held_bills",arr.toString()).apply()}
  var showCounterCustomQr by remember{mutableStateOf(false)};var report by remember{mutableStateOf<JSONObject?>(null)};var reportLoading by remember{mutableStateOf(false)};var reportError by remember{mutableStateOf(false)};var reportErrorMessage by remember{mutableStateOf("")};var campaignTitle by remember{mutableStateOf("")};var campaignBody by remember{mutableStateOf("")}
 val counterReceiptLogo=remember(context){BitmapFactory.decodeResource(context.resources,com.yaseen.kirana.core.R.drawable.pali_home_delivery_logo)}
  val upiQrImageSaveLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->val bitmap=shareableUpiQrBitmap;if(uri!=null&&bitmap!=null){runCatching{context.contentResolver.openOutputStream(uri)?.use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}.onSuccess{upiQrImageMessage="High-quality PNG image saved."}.onFailure{upiQrImageMessage="Image save failed: "+(it.message?:"unknown error")}}};
  val counterReceiptPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->if(uri!=null&&counterReceipt.isNotBlank()){runCatching{context.contentResolver.openOutputStream(uri)?.use{writeAdminReceiptPdf(it,counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount)}?:throw IOException("PDF file create nahi ho payi.")}.onSuccess{message="Counter receipt PDF saved."}.onFailure{message="PDF save failed: ${it.message?: "Please retry."}"}}};
  val counterReceiptImageLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->if(uri!=null&&counterReceipt.isNotBlank()){runCatching{val bitmap=createAdminReceiptBitmap(counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount);try{context.contentResolver.openOutputStream(uri)?.use{if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,it))throw IOException("Receipt image encode nahi hui.")}?:throw IOException("Image destination open nahi hua.")}finally{bitmap.recycle()}}.onSuccess{message="Counter receipt image saved."}.onFailure{message="Image save failed: ${it.message?: "Please retry."}"}}};
   var festivalRows by remember{mutableStateOf(emptyList<JSONObject>())};var festivalLoading by remember{mutableStateOf(false)};var festivalError by remember{mutableStateOf("")};var festivalEditId by remember{mutableStateOf("")};var festivalTitle by remember{mutableStateOf("")};var festivalSubtitle by remember{mutableStateOf("")};var festivalImageUrl by remember{mutableStateOf("")};var festivalStartDate by remember{mutableStateOf("")};var festivalEndDate by remember{mutableStateOf("")};var festivalSortOrder by remember{mutableStateOf("0")};var festivalActive by remember{mutableStateOf(true)};var festivalSelectedProducts by remember{mutableStateOf(setOf<String>())}
  var waRawMessage by remember{mutableStateOf("")};var waCustomerName by remember{mutableStateOf("")};var waCustomerMobile by remember{mutableStateOf("")};var waOrderType by remember{mutableStateOf("home_delivery")};var waDeliveryAddress by remember{mutableStateOf("")};var waPickupTime by remember{mutableStateOf("")};var waPaymentMethod by remember{mutableStateOf("cash")};var waCustomerNote by remember{mutableStateOf("")};var waLines by remember{mutableStateOf(emptyList<WhatsAppImportLine>())};var waStatus by remember{mutableStateOf("")};var waSlotsEnabled by remember{mutableStateOf(false)};var waSlots by remember{mutableStateOf(emptyList<StoreDeliverySlot>())};var waSelectedSlotId by remember{mutableStateOf("")};var waSlotsLoading by remember{mutableStateOf(false)};var waSlotMenu by remember{mutableStateOf(false)};var waProductMenuIndex by remember{mutableStateOf<Int?>(null)};var waOptionMenuIndex by remember{mutableStateOf<Int?>(null)};val waPriceOptions=remember{mutableStateMapOf<String,List<JSONObject>>()};val waCustomWeightEnabled=remember{mutableStateMapOf<String,Boolean>()}
var bulkCategoryId by remember{mutableStateOf("")};var bulkCategoryMenu by remember{mutableStateOf(false)};val bulkPriceDrafts=remember{mutableStateMapOf<String,String>()};val bulkStockDrafts=remember{mutableStateMapOf<String,String>()};val bulkAvailabilityDrafts=remember{mutableStateMapOf<String,Boolean>()};var bulkSaving by remember{mutableStateOf(false)};var showAddCategory by remember{mutableStateOf(false)};var editingCategory by remember{mutableStateOf<JSONObject?>(null)};var categoryDescriptionDraft by remember{mutableStateOf("")};var categoryDescriptionEnDraft by remember{mutableStateOf("")};var newCategoryDescriptionHi by remember{mutableStateOf("")};var newCategoryDescriptionEn by remember{mutableStateOf("")};var categoryImageDraft by remember{mutableStateOf("")};var categoryParentDraft by remember{mutableStateOf("")};var newCategoryEn by remember{mutableStateOf("")};var newCategoryHi by remember{mutableStateOf("")};var newCategorySlug by remember{mutableStateOf("")};var newCategoryParentId by remember{mutableStateOf("")};var newCategoryParentMenu by remember{mutableStateOf(false)};var categoryParentMenu by remember{mutableStateOf(false)};var showAddProduct by remember{mutableStateOf(false)};var newProductEn by remember{mutableStateOf("")};var newProductHi by remember{mutableStateOf("")};var newProductSlug by remember{mutableStateOf("")};var newProductPrice by remember{mutableStateOf("")};var newProductStock by remember{mutableStateOf("0")};var newProductSku by remember{mutableStateOf("")};var newProductPurchaseCost by remember{mutableStateOf("")};var newProductExpiry by remember{mutableStateOf("")};var newProductKeywords by remember{mutableStateOf("")};var newProductUnit by remember{mutableStateOf("piece")};var newProductDesc by remember{mutableStateOf("")};var newProductDescEn by remember{mutableStateOf("")};var newProductImage by remember{mutableStateOf("")};var newProductCategoryId by remember{mutableStateOf("")};var newProductCategoryMenu by remember{mutableStateOf(false)};var editBanner by remember{mutableStateOf<JSONObject?>(null)};var editBannerTitle by remember{mutableStateOf("")};var editBannerSubtitle by remember{mutableStateOf("")};var editBannerImage by remember{mutableStateOf("")};var editBannerMobileImage by remember{mutableStateOf("")};var editBannerLink by remember{mutableStateOf("")};var editBannerPlacement by remember{mutableStateOf("home_hero")};var editBannerSort by remember{mutableStateOf("0")};var showAddBanner by remember{mutableStateOf(false)};var newBannerTitle by remember{mutableStateOf("")};var newBannerSubtitle by remember{mutableStateOf("")};var newBannerImage by remember{mutableStateOf("")};var newBannerMobileImage by remember{mutableStateOf("")};var newBannerLink by remember{mutableStateOf("")};var newBannerPlacement by remember{mutableStateOf("home_hero")};var newBannerSort by remember{mutableStateOf("0")};var showAddOffer by remember{mutableStateOf(false)};var newOfferTitle by remember{mutableStateOf("")};var newOfferDescription by remember{mutableStateOf("")};var newOfferMinimum by remember{mutableStateOf("500")};var newOfferRewardPrice by remember{mutableStateOf("0")};var newOfferKind by remember{mutableStateOf("discounted_product")};var newOfferProductId by remember{mutableStateOf("")};var newOfferFirstOrderOnly by remember{mutableStateOf(false)};var newOfferCode by remember{mutableStateOf("")};var newOfferStartsAt by remember{mutableStateOf("")};var newOfferEndsAt by remember{mutableStateOf("")};var offerProductMenu by remember{mutableStateOf(false)};var shopControl by remember{mutableStateOf(JSONObject())};var shopLatitude by remember{mutableStateOf("25.777084")};var shopLongitude by remember{mutableStateOf("73.318581")};var deliverySettings by remember{mutableStateOf(JSONObject())};var paymentSettings by remember{mutableStateOf(JSONObject())};var themePrimary by remember{mutableStateOf("#173d32")};var themeAccent by remember{mutableStateOf("#c9a96e")};var themeBackground by remember{mutableStateOf("#f5f3ed")};var themeMode by remember{mutableStateOf("light")};var themePattern by remember{mutableStateOf("plain")};var themeCard by remember{mutableStateOf("rounded")};var themeButton by remember{mutableStateOf("rounded")};var themeFont by remember{mutableStateOf("Arial")};var headerTagline by remember{mutableStateOf("EVERYDAY ESSENTIALS · TRUSTED SHOPPING")};var headerTaglineEnabled by remember{mutableStateOf(true)};var headerNote by remember{mutableStateOf("Aapki apni neighbourhood store")};var headerNoteEnabled by remember{mutableStateOf(true)};var homeIntroEyebrow by remember{mutableStateOf("YOUR NEIGHBOURHOOD STORE")};var homeIntroTitle by remember{mutableStateOf("Roz ki zaroorat, ab aasaan shopping.")};var homeIntroDescription by remember{mutableStateOf("Quality groceries, daily essentials aur bharosemand shopping — sab ek jagah.")};var homeIntroEnabled by remember{mutableStateOf(true)};var shopOpen by remember{mutableStateOf(true)};var deliveryOrdersEnabled by remember{mutableStateOf(true)};var pickupOrdersEnabled by remember{mutableStateOf(true)};var scheduleEnabled by remember{mutableStateOf(false)};var busyMode by remember{mutableStateOf(false)};var openingTime by remember{mutableStateOf("09:00")};var closingTime by remember{mutableStateOf("21:00")};var extraPrep by remember{mutableStateOf("0")};var customerNotice by remember{mutableStateOf("")};var closedMessage by remember{mutableStateOf("")};var pauseUntil by remember{mutableStateOf("")};var holidayStart by remember{mutableStateOf("")};var holidayEnd by remember{mutableStateOf("")};var lowStockThreshold by remember{mutableStateOf("5")};var restockRequests by remember{mutableStateOf(JSONArray())};var restockRequestsLoading by remember{mutableStateOf(false)};var restockRequestsError by remember{mutableStateOf("")};var deliveryEnabled by remember{mutableStateOf(true)};var deliveryCharge by remember{mutableStateOf("20")};var freeDeliveryMinimum by remember{mutableStateOf("800")};var minimumDeliveryOrder by remember{mutableStateOf("")};var upiEnabled by remember{mutableStateOf(true)};var upiId by remember{mutableStateOf("")};var payeeName by remember{mutableStateOf("Yaseen Kirana Store")}
 val money=remember{NumberFormat.getCurrencyInstance(Locale("en","IN")).apply{maximumFractionDigits=2}}
 fun loadAll(s:StoreSession){
  scope.launch{adminDataLoading=true;try{
   val requestGate=Semaphore(4)
   suspend fun <T> guardedRequest(block:()->T):Result<T> = requestGate.withPermit { runCatching(block) }
   val loaded=coroutineScope{
    listOf(
     async(Dispatchers.IO){guardedRequest{api.adminOrders(s)}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_products","id,name_en,name_hi,description_hi,description_en,price,mrp,unit,stock_qty,is_available,category_id,image_url,expires_on,sku,purchase_cost,search_keywords",s)}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_categories","id,name_en,name_hi,description_hi,description_en,image_url,is_active,sort_order,parent_id",s)}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_banners","id,title,subtitle,image_url,mobile_image_url,link_url,placement,is_active,sort_order",s)}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_offers","id,title,description,minimum_order,offer_kind,reward_price,is_active,is_first_order_only,reward_product_id,code,starts_at,ends_at",s)}},
     async(Dispatchers.IO){guardedRequest{api.adminComplaints(s)}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_shop_control","*",s,"&id=eq.1")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_delivery_settings","*",s,"&id=eq.1")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_payment_settings","*",s,"&id=eq.1")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_product_reviews","id,product_id,order_id,customer_mobile,customer_name,rating,review_text,status,created_at",s,"&order=created_at.desc&limit=100")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_inventory_settings","low_stock_threshold",s,"&id=eq.1")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_counter_sales","id,counter_number,customer_name,customer_mobile,payment_method,payment_status,payment_breakdown,subtotal,total,previous_balance,created_at,packing_checklist,packing_verified_at,packing_bag_count,packing_note",s,"&order=created_at.desc&limit=30")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_site_theme","theme",s,"&id=eq.1")}},
     async(Dispatchers.IO){guardedRequest{api.adminTable("store_customer_feedback","id,customer_name,customer_mobile,feedback_type,rating,message,order_id,status,admin_reply,created_at,updated_at",s,"&order=created_at.desc&limit=100")}}
    ).awaitAll()
   }
   val failedSections=loaded.mapIndexedNotNull{index,item->if(item.isFailure)listOf("Orders","Products","Categories","Banners","Offers","Complaints","Shop settings","Delivery settings","Payment settings","Reviews","Inventory settings","Counter history","Theme","Feedback")[index] else null}
    failedAdminSections=failedSections.toSet()
   val complaintLoadError=loaded.getOrNull(5)?.exceptionOrNull()?.message;complaintsLoadError=loaded.getOrNull(5)?.isFailure==true
   fun data(index:Int):JSONArray=loaded[index].getOrElse{JSONArray()}
   orders=if(loaded[0].isSuccess)(0 until data(0).length()).mapNotNull{data(0).optJSONObject(it)}else orders
   products=if(loaded[1].isSuccess)(0 until data(1).length()).mapNotNull{data(1).optJSONObject(it)}else products
   categories=if(loaded[2].isSuccess)(0 until data(2).length()).mapNotNull{data(2).optJSONObject(it)}else categories
   banners=if(loaded[3].isSuccess)(0 until data(3).length()).mapNotNull{data(3).optJSONObject(it)}else banners
   offers=if(loaded[4].isSuccess)(0 until data(4).length()).mapNotNull{data(4).optJSONObject(it)}else offers
   complaints=if(loaded[5].isSuccess)(0 until data(5).length()).mapNotNull{data(5).optJSONObject(it)}else complaints
   if(loaded[6].isSuccess)data(6).optJSONObject(0)?.let{shopControl=it}
   if(loaded[7].isSuccess)data(7).optJSONObject(0)?.let{deliverySettings=it}
   if(loaded[8].isSuccess)data(8).optJSONObject(0)?.let{paymentSettings=it}
   if(loaded[9].isSuccess)reviews=(0 until data(9).length()).mapNotNull{data(9).optJSONObject(it)}
   if(loaded[10].isSuccess)data(10).optJSONObject(0)?.let{lowStockThreshold=it.optString("low_stock_threshold",lowStockThreshold)}
   if(loaded[11].isSuccess)counterSales=(0 until data(11).length()).mapNotNull{data(11).optJSONObject(it)}
   if(loaded[13].isSuccess)customerFeedback=(0 until data(13).length()).mapNotNull{data(13).optJSONObject(it)}.sortedByDescending{it.optString("id")==initialFeedbackId}
   if(loaded[12].isSuccess)data(12).optJSONObject(0)?.optJSONObject("theme")?.let{loadedTheme->themePrimary=loadedTheme.optString("primary",themePrimary);themeAccent=loadedTheme.optString("accent",themeAccent);themeBackground=loadedTheme.optString("background",themeBackground);themeMode=loadedTheme.optString("mode",themeMode);themePattern=loadedTheme.optString("pattern",themePattern);themeCard=loadedTheme.optString("card",themeCard);themeButton=loadedTheme.optString("button",themeButton);themeFont=loadedTheme.optString("font",themeFont);headerTagline=loadedTheme.optString("headerTagline",headerTagline);headerTaglineEnabled=loadedTheme.optBoolean("headerTaglineEnabled",headerTaglineEnabled);headerNote=loadedTheme.optString("headerNote",headerNote);headerNoteEnabled=loadedTheme.optBoolean("headerNoteEnabled",headerNoteEnabled);homeIntroEyebrow=loadedTheme.optString("homeIntroEyebrow",homeIntroEyebrow);homeIntroTitle=loadedTheme.optString("homeIntroTitle",homeIntroTitle);homeIntroDescription=loadedTheme.optString("homeIntroDescription",homeIntroDescription);homeIntroEnabled=loadedTheme.optBoolean("homeIntroEnabled",homeIntroEnabled)}
   shopLatitude=shopControl.optString("shop_latitude","25.777084");shopLongitude=shopControl.optString("shop_longitude","73.318581");shopOpen=shopControl.optBoolean("shop_open",true);deliveryOrdersEnabled=shopControl.optBoolean("delivery_orders_enabled",true);pickupOrdersEnabled=shopControl.optBoolean("pickup_orders_enabled",true);scheduleEnabled=shopControl.optBoolean("schedule_enabled",false);busyMode=shopControl.optBoolean("busy_mode",false);openingTime=shopControl.optString("opening_time","09:00").take(5);closingTime=shopControl.optString("closing_time","21:00").take(5);extraPrep=shopControl.optString("extra_prep_minutes","0");customerNotice=shopControl.optString("customer_notice","");closedMessage=shopControl.optString("closed_message","");pauseUntil=shopControl.optString("pause_until","");holidayStart=shopControl.optString("holiday_start","").take(10);holidayEnd=shopControl.optString("holiday_end","").take(10);deliveryEnabled=deliverySettings.optBoolean("delivery_enabled",true);deliveryCharge=deliverySettings.optString("delivery_charge","20");freeDeliveryMinimum=deliverySettings.optString("free_delivery_minimum","800");minimumDeliveryOrder=deliverySettings.optString("minimum_order_amount","");upiEnabled=paymentSettings.optBoolean("upi_enabled",true);upiId=paymentSettings.optString("upi_id","");payeeName=paymentSettings.optString("payee_name","Yaseen Kirana Store")
   if(!initialFeedbackId.isNullOrBlank()){tab="Feedback"}else if(!initialOrderId.isNullOrBlank()){selectedOrder=orders.firstOrNull{it.optString("id")==initialOrderId};tab="Orders"}
   if(failedSections.isEmpty()){message="Data refreshed • ${orders.size} orders • ${products.size} products";loadFailed=false}else{message="Partial data loaded. Failed: ${failedSections.joinToString()}" + (if(loaded[5].isFailure) " • Complaints: ${complaintLoadError ?: "request failed"}" else "") + " • Retry to refresh.";loadFailed=true}
  }catch(e:Exception){loadFailed=true;failedAdminSections=setOf(tab);message="Data load nahi hua: ${e.message?: "Connection error"}"}finally{adminDataLoading=false}}
 }

 fun refreshAdminProducts(s:StoreSession){
  scope.launch{
   try{
    val rows=withContext(Dispatchers.IO){api.adminTable("store_products","id,name_en,name_hi,description_hi,price,mrp,unit,stock_qty,is_available,category_id,image_url,expires_on,sku,purchase_cost,search_keywords",s)}
    products=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}
    message="Latest product stock refreshed from server."
   }catch(e:Exception){message="Stock refresh nahi hua: ${e.message?: "Please retry."}"}
  }
 }


 fun prepareJarvisCounterBill(spoken:String){
  val ss=session
  if(ss==null){jarvisCounterStatus="SHAHRUKH BHAI, pehle Admin login karein.";return}
  scope.launch{
   jarvisCounterStatus="Voice order ke products aur rates verify ho rahe hain..."
   try{
    val normalized=spoken.lowercase(Locale.ROOT).replace("₹"," ").replace(Regex("[!?]")," ").trim()
    val pattern=Regex("""(\d+(?:[.,]\d+)?)\s*(kg|kilo|kilos|kilogram|kilograms|gram|grams|g|piece|pieces|pcs|pc|packet|pack)?\s+(.+?)(?=\s+(?:aur|and)\s+\d|\s*[,;]\s*\d|$)""",RegexOption.IGNORE_CASE)
    val parts=pattern.findAll(normalized).map{m->Triple(m.groupValues[1].replace(',','.').toDouble(),m.groupValues[2].lowercase(Locale.ROOT),m.groupValues[3].trim())}.toList()
    if(parts.isEmpty())throw IOException("Quantity aur product ka naam is tarah boliye: 2 kilo shakkar, 5 kilo chawal.")
    val prepared=mutableListOf<JSONObject>()
    val unresolved=mutableListOf<String>()
    for((qty,spokenUnit,rawName) in parts){
     if(!qty.isFinite()||qty<=0)throw IOException("Quantity positive honi chahiye.")
     val tokens=rawName.replace(Regex("[^\\p{L}\\p{N} ]")," ").split(Regex("\\s+")).filter{it.length>1}.toSet()
     val candidates=products.filter{it.optBoolean("is_available",true)}.mapNotNull{p->
      val hay=(p.optString("name_en")+" "+p.optString("name_hi")+" "+p.optString("search_keywords")+" "+p.optString("sku")).lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]")," ").split(Regex("\\s+")).filter{it.length>1}.toSet()
      val score=if(tokens.isEmpty())0.0 else tokens.intersect(hay).size.toDouble()/tokens.size
      if(score>0)p to score else null
     }.sortedByDescending{it.second}
     val product=candidates.firstOrNull()?.takeIf{it.second>=0.65&&(candidates.size==1||it.second-candidates[1].second>=0.15)}?.first
     if(product==null){unresolved.add(rawName);continue}
     val productId=product.optString("id")
     val unit=product.optString("unit","piece")
     val unitNorm=unit.lowercase(Locale.ROOT).replace(" ","")
     val speechNorm=spokenUnit.replace("kilograms","kg").replace("kilogram","kg").replace("kilos","kg").replace("kilo","kg").replace("grams","g").replace("gram","g").replace("pieces","piece").replace("pcs","piece").replace("pc","piece").replace("packets","packet").replace("packs","pack")
     val compatible=spokenUnit.isBlank()||when(speechNorm){"kg"->unitNorm in setOf("kg","kgs","kilogram","kilograms");"g"->unitNorm in setOf("g","gm","gram","grams");"piece"->unitNorm in setOf("piece","pieces","pc","pcs");"packet"->unitNorm in setOf("packet","packets","pack");else->spokenUnit.equals(unit,true)}
     if(!compatible){unresolved.add(rawName+" (unit mismatch: "+unit+")");continue}
     if(qty>product.optDouble("stock_qty",0.0)){unresolved.add(rawName+" (stock sirf "+product.optString("stock_qty")+" "+unit+")");continue}
     val pricing=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","pricing_mode,single_unit_price,bundle_quantity,bundle_price,custom_weight_enabled",ss,"&product_id=eq."+productId+"&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,price,is_active",ss,"&product_id=eq."+productId+"&is_active=eq.true&order=sort_order.asc"))}
     val pr=pricing.first.optJSONObject(0)
     val weightOptions=(0 until pricing.second.length()).mapNotNull{pricing.second.optJSONObject(it)}.filter{it.optString("option_kind")=="weight"}
     if(pr?.optBoolean("custom_weight_enabled")==true||weightOptions.isNotEmpty()){unresolved.add(rawName+" (pack/weight rate counter mein select karna hoga)");continue}
     val base=if(pr?.optString("pricing_mode")=="quantity")pr.optDouble("single_unit_price",product.optDouble("price")) else product.optDouble("price")
     val bundleQty=pr?.optInt("bundle_quantity")?:0
     val bundlePrice=pr?.optDouble("bundle_price")?:0.0
     val whole=qty.toInt()
     val total=if(pr?.optString("pricing_mode")=="quantity"&&qty==whole.toDouble()&&bundleQty>1&&bundlePrice>0)whole/bundleQty*bundlePrice+(whole%bundleQty)*base else qty*base
     prepared.add(JSONObject().put("product_id",productId).put("product_name",product.optString("name_hi").ifBlank{product.optString("name_en")}).put("unit",unit).put("quantity",qty).put("unit_price",total/qty))
    }
    if(unresolved.isNotEmpty())throw IOException("In items ko confirm/manual select karna hoga: "+unresolved.joinToString(", ")+". Baaki bill add nahi kiya, taaki galat bill na bane.")
    if(prepared.isEmpty())throw IOException("Koi valid product match nahi hua.")
    withContext(Dispatchers.Main){
     counterLines=counterLines+prepared
     tab="Counter"
     val amount=String.format(Locale.US,"%.2f",prepared.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")})
     jarvisCounterStatus="Preview ready • "+prepared.size+" items • ₹"+amount+". Counter screen par rate/quantity check karke Save Counter Bill dabayein."
     jarvisReply="Ji SHAHRUKH BHAI. "+prepared.size+" items counter bill ke preview mein add kar diye hain. Total ₹"+amount+". Aap check karke Save Counter Bill dabaiye."
     jarvisStatus="Counter bill preview ready • save aapki confirmation ke baad"
     if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_counter_preview")
    }
   }catch(e:Exception){
    jarvisCounterStatus=e.message?: "Voice bill prepare nahi hua."
    jarvisReply=jarvisCounterStatus
    jarvisStatus="Bill preview nahi bana"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisCounterStatus,TextToSpeech.QUEUE_FLUSH,null,"jarvis_counter_error")
   }
  }
 }

 fun prepareJarvisCashbookExpense(amount:String,description:String,entryType:String="expense"){
  val value=amount.replace(",","").toDoubleOrNull()
  if(value==null||!value.isFinite()||value<=0){jarvisReply="SHAHRUKH BHAI, amount sahi se boliye. Jaise cashbook mein 1500 rupaye kharcha.";if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_invalid");return}
  jarvisCashbookAmount=String.format(Locale.US,"%.2f",value)
  jarvisCashbookDescription=description.trim().ifBlank{if(entryType=="income")"Cash received" else "General expense"}
  jarvisCashbookEntryType=entryType
  showJarvisCashbookConfirm=true
  jarvisReply="SHAHRUKH BHAI, ₹$jarvisCashbookAmount ki "+(if(entryType=="income")"income / jama" else "expense / kharcha")+" entry ka preview bana diya hai. Save karne se pehle details check kar lijiye."
  jarvisStatus="Cashbook "+entryType+" preview • confirmation required"
  if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_preview")
 }

 fun saveJarvisCashbookEntry(amount:String,description:String,entryType:String){
  val value=amount.replace(",","").toDoubleOrNull()
  if(value==null||!value.isFinite()||value<=0.0){
   jarvisReply="SHAHRUKH BHAI, amount valid nahi hai. Entry save nahi hui."
   jarvisStatus="Cashbook amount invalid"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_invalid")
   return
  }
  if(entryType !in setOf("income","expense")){
   jarvisReply="SHAHRUKH BHAI, entry type valid nahi hai. Koi entry save nahi hui."
   jarvisStatus="Cashbook entry type invalid"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_type_invalid")
   return
  }
  val ss=session
  if(ss==null){
   jarvisReply="SHAHRUKH BHAI, Admin login session nahi mila. Cashbook entry save nahi hui."
   jarvisStatus="Cashbook login required"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_login")
   return
  }
  if(jarvisCashbookSaving)return
  val cleanDescription=description.trim().ifBlank{if(entryType=="income")"Cash received" else "General expense"}
  val amountText=String.format(Locale.US,"%.2f",value)
  jarvisCashbookSaving=true
  jarvisReply="SHAHRUKH BHAI, ₹$amountText ki $cleanDescription entry Cashbook mein save kar raha hoon."
  jarvisStatus="Cashbook entry saving…"
  if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_saving")
  scope.launch{
   try{
    val date=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString()
    withContext(Dispatchers.IO){
     val dayRows=api.adminTable("store_cashbook_days","id",ss,"&business_date=eq.$date&limit=1")
     if(dayRows.length()==0){
      val previous=api.adminTable("store_cashbook_days","closing_cash",ss,"&business_date=lt.$date&closing_cash=not.is.null&order=business_date.desc&limit=1")
      val carriedOpening=previous.optJSONObject(0)?.optDouble("closing_cash",0.0)?:0.0
      api.adminInsert("store_cashbook_days",JSONObject().put("business_date",date).put("opening_cash",carriedOpening),ss)
      val verifyDay=api.adminTable("store_cashbook_days","id",ss,"&business_date=eq.$date&limit=1")
      if(verifyDay.length()==0)throw IOException("Aaj ka Cashbook day create verify nahi hua.")
     }
     // Stable client-generated ID makes a retry/read-back safe if the insert response is lost.
     val entryId=java.util.UUID.randomUUID().toString()
     val payload=JSONObject().put("id",entryId).put("business_date",date).put("entry_type",entryType).put("category",cleanDescription).put("description",cleanDescription).put("amount",value)
     var insertFailure:Exception?=null
     try{api.adminInsert("store_cashbook_entries",payload,ss)}catch(e:Exception){insertFailure=e}
     val verifyRows=try{
      api.adminTable("store_cashbook_entries","id,business_date,entry_type,category,description,amount,is_voided",ss,"&id=eq.$entryId&limit=1")
     }catch(readError:Exception){
      if(insertFailure!=null)throw IOException("Insert response aur database read-back dono confirm nahi hue. Cashbook manually check karein; dobara entry abhi na karein.",readError)
      throw readError
     }
     val verified=verifyRows.optJSONObject(0)
     val exactMatch=verified!=null&&verified.optString("business_date")==date&&verified.optString("entry_type")==entryType&&verified.optString("category")==cleanDescription&&verified.optString("description")==cleanDescription&&kotlin.math.abs(verified.optDouble("amount",-1.0)-value)<0.005&&!verified.optBoolean("is_voided",true)
     if(!exactMatch)throw insertFailure?:IOException("Database mein entry insert hone ke baad exact ID se verify nahi hui. Cashbook refresh karke check karein.")
    }
    showJarvisCashbookConfirm=false
    jarvisCashbookPendingAmount=""
    jarvisCashbookPendingDescription=""
    jarvisReply="Ji SHAHRUKH BHAI, ₹$amountText ki $cleanDescription "+(if(entryType=="income")"income" else "expense")+" entry aaj ke Cashbook mein save aur verify ho gayi."
    jarvisStatus="Cashbook entry saved and verified"
    message=jarvisReply
    tab="Cashbook"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_saved")
   }catch(e:Exception){
    jarvisReply="SHAHRUKH BHAI, Cashbook entry save confirm nahi hui: "+(e.message?:"error")+". Dobara bolne se pehle Cashbook check kar lein."
    jarvisStatus="Cashbook save failed • verify manually"
    message=jarvisReply
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_failed")
   }finally{jarvisCashbookSaving=false}
  }
 }

 fun saveJarvisPaymentReceived(orderId:String,orderNumber:String,amount:String){
  val ss=session
  if(ss==null||orderId.isBlank()){jarvisReply="Bhai, Admin session ya exact order missing hai. Payment status change nahi hua.";jarvisStatus="Payment update validation failed";return}
  if(jarvisCashbookSaving)return
  jarvisCashbookSaving=true;jarvisReply="Order #"+orderNumber+" ka payment received status save aur verify kar raha hoon.";jarvisStatus="Payment status saving…"
  if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_payment_saving")
  scope.launch{try{
   val saved=withContext(Dispatchers.IO){api.adminUpdatePaymentStatus(orderId,"paid",ss)}
   val row=saved.optJSONObject("order")?:throw IOException("Payment update response mein order missing hai.")
   if(row.optString("id")!=orderId||row.optString("payment_status")!="paid")throw IOException("Payment status exact order read-back se verify nahi hua.")
   jarvisPendingPaymentOrderId="";jarvisPendingPaymentOrderNumber="";jarvisPendingPaymentAmount="";jarvisPendingActionType="cashbook";jarvisAwaitingConfirmation=false
   tab="Orders";jarvisReply="Ji, order #"+orderNumber+" (₹"+amount+") ka payment status PAID save aur verify ho gaya.";jarvisStatus="Payment received • database verified";message=jarvisReply
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_payment_saved")
   loadAll(ss)
  }catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, order #"+orderNumber+" ka payment received status verify nahi hua: "+(e.message?:"error")+". Orders mein payment status check karein.";jarvisStatus="Payment update failed • verify manually";message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_payment_failed")}finally{jarvisCashbookSaving=false}}
 }

 fun saveJarvisFeedbackReply(feedbackId:String,replyText:String,customerName:String){
  val ss=session
  if(ss==null||feedbackId.isBlank()||replyText.isBlank()){
   jarvisReply="SHAHRUKH BHAI, feedback reply ke liye valid Admin session ya details nahi mili. Kuch save nahi hua."
   jarvisStatus="Feedback reply validation failed"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_feedback_invalid")
   return
  }
  if(jarvisCashbookSaving)return
  jarvisCashbookSaving=true
  jarvisReply=customerName+" ke feedback ka reply save aur verify kar raha hoon."
  jarvisStatus="Feedback reply saving…"
  if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_feedback_saving")
  scope.launch{
   try{
    withContext(Dispatchers.IO){
     api.adminPatch("store_customer_feedback",feedbackId,JSONObject().put("status","reviewed").put("admin_reply",replyText).put("updated_at",java.time.Instant.now().toString()),ss)
     val verify=api.adminTable("store_customer_feedback","id,admin_reply,status",ss,"&id=eq.$feedbackId&limit=1")
     val row=verify.optJSONObject(0)?:throw IOException("Feedback reply database read-back nahi mila.")
     if(row.optString("admin_reply")!=replyText||row.optString("status")!="reviewed")throw IOException("Feedback reply database read-back preview se match nahi hua.")
    }
    jarvisPendingActionType="cashbook";jarvisPendingFeedbackId="";jarvisPendingFeedbackCustomer="";jarvisPendingFeedbackMessage="";jarvisPendingFeedbackReply=""
    jarvisAwaitingConfirmation=false
    tab="Feedback"
    val pushAttempt=runCatching{withContext(Dispatchers.IO){api.sendFeedbackReplyNotification(feedbackId,ss)}}
    val push=pushAttempt.getOrNull()
    val pushFailure=push?.optJSONArray("failures")?.optJSONObject(0)
    val pushDetail=pushAttempt.exceptionOrNull()?.message?:pushFailure?.optString("error_code")?.takeIf{it.isNotBlank()}
    val pushText=if((push?.optInt("sent",0)?:0)>0&&(push?.optInt("failed",0)?:0)==0)" Customer notification sent." else " Reply save ho gaya; customer notification delivery confirm nahi hui."+(pushDetail?.let{" $it"}?:"")
    jarvisReply="Ji, "+customerName+" ke feedback ka reply '"+replyText+"' database mein save aur verify ho gaya."+pushText
    jarvisStatus="Feedback reply saved and verified"
    message=jarvisReply
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_feedback_saved")
    loadAll(ss)
   }catch(e:Exception){
    jarvisAwaitingConfirmation=true
    jarvisReply="SHAHRUKH BHAI, feedback reply save verify nahi hua: "+(e.message?:"error")+". Wahi preview pending rakha hai; dobara confirm karne se pehle Feedback section check karein."
    jarvisStatus="Feedback reply failed • verify manually"
    message=jarvisReply
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_feedback_failed")
   }finally{jarvisCashbookSaving=false}
  }
 }

 fun openJarvisProductPriceEditor(p:JSONObject,newPrice:String){
  selectedProductImageUri=null
  editProduct=p
  editPrice=newPrice
  editStock=p.optString("stock_qty")
  editNameEn=p.optString("name_en").takeUnless{it=="null"}.orEmpty()
  editNameHi=p.optString("name_hi").takeUnless{it=="null"}.orEmpty()
  editDescription=p.optString("description_hi").takeUnless{it=="null"}.orEmpty()
  editImageUrl=p.optString("image_url").takeUnless{it=="null"}.orEmpty()
  editUnit=p.optString("unit","piece").takeUnless{it=="null"}.orEmpty()
  editMrp=p.optString("mrp").takeUnless{it=="null"}.orEmpty()
  editSku=p.optString("sku").takeUnless{it=="null"}.orEmpty()
  editPurchaseCost=p.optString("purchase_cost").takeUnless{it=="null"}.orEmpty()
  editExpiry=p.optString("expires_on").takeUnless{it=="null"}.orEmpty()
  editKeywords=(p.optJSONArray("search_keywords")?.let{arr->(0 until arr.length()).mapNotNull{idx->arr.optString(idx).takeIf{v->v.isNotBlank()&&v!="null"}}.joinToString(", ")}?:p.optString("search_keywords").takeUnless{it=="null"}.orEmpty())
  tab="Products"
  jarvisReply="SHAHRUKH BHAI, "+p.optString("name_en").ifBlank{p.optString("name_hi")}+" ka naya rate ₹"+newPrice+" set karne ke liye Quick Edit khol diya hai. Details check karke Save Changes dabaiye. Maine abhi kuch save nahi kiya."
  jarvisStatus="Product price edit preview • manual save required"
  if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_price_edit_preview")
 }

 fun openJarvisProductStockEditor(p:JSONObject,newStock:String){
  selectedProductImageUri=null
  editProduct=p
  editPrice=p.optString("price")
  editStock=newStock
  editNameEn=p.optString("name_en").takeUnless{it=="null"}.orEmpty()
  editNameHi=p.optString("name_hi").takeUnless{it=="null"}.orEmpty()
  editDescription=p.optString("description_hi").takeUnless{it=="null"}.orEmpty()
  editImageUrl=p.optString("image_url").takeUnless{it=="null"}.orEmpty()
  editUnit=p.optString("unit","piece").takeUnless{it=="null"}.orEmpty()
  editMrp=p.optString("mrp").takeUnless{it=="null"}.orEmpty()
  editSku=p.optString("sku").takeUnless{it=="null"}.orEmpty()
  editPurchaseCost=p.optString("purchase_cost").takeUnless{it=="null"}.orEmpty()
  editExpiry=p.optString("expires_on").takeUnless{it=="null"}.orEmpty()
  editKeywords=(p.optJSONArray("search_keywords")?.let{arr->(0 until arr.length()).mapNotNull{idx->arr.optString(idx).takeIf{v->v.isNotBlank()&&v!="null"}}.joinToString(", ")}?:p.optString("search_keywords").takeUnless{it=="null"}.orEmpty())
  tab="Products"
  jarvisReply="SHAHRUKH BHAI, "+p.optString("name_en").ifBlank{p.optString("name_hi")}+" ka stock "+newStock+" "+p.optString("unit","unit")+" set karne ke liye Quick Edit khol diya hai. Check karke Save Changes dabaiye. Abhi save nahi hua."
  jarvisStatus="Product stock edit preview • manual save required"
  if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_stock_edit_preview")
 }

 fun saveJarvisProductChange(product:JSONObject,field:String,valueText:String,name:String){
  val ss=session
  val value=valueText.toDoubleOrNull()
  if(ss==null||field !in setOf("price","stock_qty")||value==null||!value.isFinite()||value<0.0){
   jarvisReply="Bhai, product update ke liye valid Admin session ya value nahi mili. Koi change save nahi hua."
   jarvisStatus="Product update validation failed"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_product_invalid")
   return
  }
  scope.launch{
   try{
    val id=product.optString("id")
    val saved=withContext(Dispatchers.IO){JSONArray(api.adminPatch("store_products",id,JSONObject().put(field,value),ss))}
    val row=saved.optJSONObject(0)?:throw IOException("Server ne updated product return nahi kiya.")
    if(kotlin.math.abs(row.optDouble(field)-value)>0.0001)throw IOException("Database read-back value match nahi hui.")
    products=products.map{if(it.optString("id")==id)JSONObject(row.toString()) else it}
    if(field=="stock_qty"&&product.optDouble("stock_qty",0.0)<=0.0&&value>0.0&&product.optBoolean("is_available",true)){
     val sent=runCatching{withContext(Dispatchers.IO){api.notifyRestockAlerts(id,ss).optInt("sent",0)}}.getOrDefault(-1)
     message=if(sent>0)name+" stock updated and "+sent+" restock alerts sent." else if(sent<0)name+" stock updated; restock alert delivery could not be confirmed." else name+" stock updated and verified."
    }else message=name+" "+(if(field=="price")"price" else "stock")+" updated and database verified."
    tab="Products"
    jarvisReply="Ho gaya bhai. "+name+" ka "+(if(field=="price")"rate ₹"+String.format(Locale.US,"%.2f",value) else "stock "+value)+" database mein save aur verify ho gaya."
    jarvisStatus="Product update saved • database verified"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_product_saved")
    loadAll(ss)
   }catch(e:Exception){
    jarvisReply="Bhai, "+name+" ka update verify nahi hua: "+(e.message?:"unknown error")+". Main ise successful nahi bataunga."
    jarvisStatus="Product update failed or unverified"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_product_failed")
   }
  }
 }
 // Voice command router: read-only store insights and refill suggestions use only currently loaded Supabase data.
 // Any consequential stock/price/billing change still opens a preview and requires the admin's manual confirmation.
 fun answerJarvis(question:String,allowWhenVoiceDisabled:Boolean=false,loadedTopProductItems:JSONArray?=null){
  if(!jarvisEnabled&&!allowWhenVoiceDisabled)return
  val q=question.lowercase(Locale.ROOT).replace("[^\\p{L}\\p{N}\\s.]".toRegex()," ").replace("\\s+".toRegex()," ").trim()
  val stockReceiveIntent=listOf("add stock","stock add","receive stock","stock receive","restock","maal aaya","stock mein add","stock me add","stock badhao","stock badha do").any{q.contains(it)}
  val stockChangeIntent=listOf("stock badlo","stock change","stock update","stock ko","quantity badlo","quantity change","quantity update","kar do","kardo","badal do").any{q.contains(it)} && (q.contains("stock")||q.contains("quantity"))
  val priceChangeIntent=listOf("price badlo","rate badlo","badal do","badalna","change price","change rate","update price","update rate","set price","set rate","kar do","kardo").any{q.contains(it)} && listOf("price","rate","bhav","daam").any{q.contains(it)}
  val deliveryAvailabilityIntent=(q.contains("delivery")||q.contains("pickup"))&&listOf("available","availability","chalu","on hai","off hai","charge","fee","option","milta","milti","hai kya","enabled").any{q.contains(it)}
  val dailyBriefingIntent=listOf("daily briefing","morning briefing","subah ka summary","aaj ka summary","daily summary","store summary","dukan ka haal","dukaan ka haal","business summary").any{q.contains(it)}
  val stockSuggestionIntent=listOf("stock suggestion","reorder","restock","refill","purchase list","stock planning","kya mangwana","kya mangwau","maal mangwana","maal mangwa").any{q.contains(it)}
  val storeReminderIntent=listOf("reminder","reminders","yaad dilao","yaad dila do","pending kaam","kya karna hai","next task","next action","store tasks","dukan ke kaam","dukaan ke kaam").any{q.contains(it)}
  val paymentMarkIntent=(q.contains("payment")||q.contains("paid")||q.contains("paise")||q.contains("paisa"))&&listOf("received","receive","mil gaya","mil gaye","jama","paid","mark","payment ho gaya","payment aa gaya","payment status paid").any{q.contains(it)}
 val orderIntent=listOf("order","orders","booking","pending order","order status","payment","paid").any{q.contains(it)}
  val reviewIntent=listOf("review","reviews","rating","ratings","feedback","sujhav","raay").any{q.contains(it)}
  val customerIntent=listOf("customer","customers","grahak","grahakon").any{q.contains(it)}
  val complaintIntent=q.contains("complaint")||q.contains("shikayat")||q.contains("shikayatein")
  val complaintActionStatus=when{listOf("resolve","resolved","solved","niptara","hal").any{q.contains(it)}->"resolved";listOf("reject","rejected","decline","asvikar").any{q.contains(it)}->"rejected";listOf("under review","reviewing"," जांच","jaanch"," जांच mein").any{q.contains(it)}->"under_review";else->""}
  val complaintActionNumber=Regex("(?:complaint|shikayat)\\s*(?:number|no|#)?\\s*(\\d{1,12})").find(q)?.groupValues?.get(1)
  val complaintActionIntent=complaintIntent&&complaintActionStatus.isNotBlank()
  val reviewActionStatus=when{listOf("approve","approved","manzoor","publish").any{q.contains(it)}->"approved";listOf("reject","rejected","decline","asvikar").any{q.contains(it)}->"rejected";else->""}
  val reviewActionIntent=reviewIntent&&reviewActionStatus.isNotBlank()
  val feedbackActionStatus=when{q.contains("resolve")||q.contains("resolved")||q.contains("hal")||q.contains("niptara")->"resolved";q.contains("reviewed")||q.contains("mark reviewed")||q.contains("seen")||q.contains("dekh liya")->"reviewed";else->""}
  val feedbackActionIntent=q.contains("feedback")&&feedbackActionStatus.isNotBlank()
  val offerIntent=q.contains("offer")||q.contains("discount")||q.contains("chhoot")
  val offerToggleDesired=when{listOf("activate","enable","start","chalu","on karo","active karo").any{q.contains(it)}->true;listOf("deactivate","disable","stop","band karo","off karo","inactive karo").any{q.contains(it)}->false;else->null}
  val shopToggleDesired=when{listOf("open shop","shop open","dukan kholo","dukaan kholo","dukan khol","dukaan khol").any{q.contains(it)}->true;listOf("close shop","shop close","dukan band","dukaan band","dukan bandh","dukaan bandh").any{q.contains(it)}->false;else->null}
  val serviceToggleField=when{q.contains("busy mode")||q.contains("busy")||q.contains("rush mode")->"busy_mode";q.contains("schedule")||q.contains("scheduled order")||q.contains("advance order")->"schedule_enabled";q.contains("pickup")||q.contains("pick up")||q.contains("counter pickup")->"pickup_orders_enabled";q.contains("delivery")||q.contains("home delivery")||q.contains("ghar delivery")->"delivery_orders_enabled";else->""}
  val serviceToggleDesired=when{listOf("enable","activate","start","on karo","chalu karo","allow","shuru karo").any{q.contains(it)}||Regex("\\b(on|chalu)\\b").containsMatchIn(q)->true;listOf("disable","deactivate","stop","off karo","band karo","rok do"," बंद").any{q.contains(it)}||Regex("\\b(off|band|bandh)\\b").containsMatchIn(q)->false;else->null}
  val serviceToggleIntent=serviceToggleField.isNotBlank()&&serviceToggleDesired!=null
  val categoryIntent=q.contains("category")||q.contains("categories")||q.contains("subcategory")||q.contains("sub category")
  val productVisibilityDesired=when{listOf("show product","show the product","activate product","enable product","product active","product dikhao","product visible").any{q.contains(it)}->true;listOf("hide product","hide the product","deactivate product","disable product","product inactive","product chhupao","product hide").any{q.contains(it)}->false;else->null}
  val bannerVisibilityDesired=when{listOf("show banner","activate banner","enable banner","banner active","banner dikhao").any{q.contains(it)}->true;listOf("hide banner","deactivate banner","disable banner","banner inactive","banner chhupao").any{q.contains(it)}->false;else->null}
  val festivalVisibilityDesired=when{listOf("show festival","activate festival","enable festival","festival active","festival dikhao").any{q.contains(it)}->true;listOf("hide festival","deactivate festival","disable festival","festival inactive","festival chhupao").any{q.contains(it)}->false;else->null}
  val categoryVisibilityDesired=when{listOf("show category","show categories","activate category","enable category","category active","category dikhao","category dikhao","category chalu","category visible","category on").any{q.contains(it)}->true;listOf("hide category","hide categories","deactivate category","disable category","category inactive","category chhupao","category chhupa do","category band","category off").any{q.contains(it)}->false;else->null}
  val shopStatusIntent=(q.contains("shop")||q.contains("dukan")||q.contains("dukaan"))&&(q.contains("open")||q.contains("khuli")||q.contains("band")||q.contains("close"))
  val salesIntent=listOf("sale","sales","report","business","bikri","aaj ka hisab","aaj ki sale").any{q.contains(it)}
  val topProductsIntent=listOf("top selling","top products","best selling","sabse jyada bikne","sabse zyada bikne","popular products","fast moving","zyada bikne wale").any{q.contains(it)}
  if(topProductsIntent&&loadedTopProductItems==null){
   val activeSession=session
   if(activeSession==null){
    jarvisReply="SHAHRUKH BHAI, Admin session nahi mila. Pehle login karke dobara top-selling report poochhiye."
    jarvisStatus="Top-selling report unavailable • no admin session"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_top_products_session")
    return
   }
   jarvisReply="SHAHRUKH BHAI, online aur counter sales items mila kar top-selling report nikal raha hoon."
   jarvisStatus="Loading online + counter sales items"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_top_products_loading")
   scope.launch{
    try{
     val combinedItems=withContext(Dispatchers.IO){
      val since=java.time.Instant.now().minusSeconds(7L*24L*60L*60L).toString()
      val onlineParents=mutableListOf<JSONObject>()
      val counterParents=mutableListOf<JSONObject>()
      suspend fun loadSales(table:String,select:String):List<JSONObject>{
       val rows=mutableListOf<JSONObject>()
       var offset=0
       while(true){
        val page=api.adminTable(table,select,activeSession,"&created_at=gte.$since&order=created_at.asc&limit=1000&offset=$offset")
        for(index in 0 until page.length())page.optJSONObject(index)?.let{rows.add(it)}
        if(page.length()<1000)break
        offset+=1000
       }
       return rows
      }
      onlineParents.addAll(loadSales("store_orders","id,order_status").filter{it.optString("order_status").lowercase(Locale.ROOT) !in setOf("cancelled","canceled","rejected")})
      counterParents.addAll(loadSales("store_counter_sales","id"))
      suspend fun loadItems(table:String,parentColumn:String,parents:List<JSONObject>):JSONArray{
       val result=JSONArray()
       val ids=parents.map{it.optString("id")}.filter{it.isNotBlank()}
       for(batch in ids.chunked(100)){
        var offset=0
        while(true){
         val filter="&$parentColumn=in.("+batch.joinToString(",")+")&order=product_name.asc&limit=1000&offset=$offset"
         val page=api.adminTable(table,"product_name,quantity,line_total",activeSession,filter)
         for(index in 0 until page.length())page.optJSONObject(index)?.let{result.put(it)}
         if(page.length()<1000)break
         offset+=1000
        }
       }
       return result
      }
      val onlineItems=loadItems("store_order_items","order_id",onlineParents)
      val counterItems=loadItems("store_counter_sale_items","sale_id",counterParents)
      JSONArray().also{all->for(source in listOf(onlineItems,counterItems))for(index in 0 until source.length())source.optJSONObject(index)?.let{all.put(it)}}
     }
     answerJarvis(question,allowWhenVoiceDisabled,combinedItems)
    }catch(e:Exception){
     jarvisReply="SHAHRUKH BHAI, pichhle 7 din ki online/counter item history load nahi ho paayi: ${e.message?:"network ya permission error"}. Isliye incomplete top-selling report nahi dikha raha."
     jarvisStatus="Top-selling report failed • sales history unavailable"
     if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_top_products_failed")
    }
   }
   return
  }
  val priceIntent=listOf("price","rate","bhav","daam","kitne ka","kitne ki","kya rate").any{q.contains(it)}
  val lowIntent=listOf("low stock","stock kam","kam stock","kitna bacha","kitni bachi","kya kam hai","stock list","shortage","out of stock","stock batao").any{q.contains(it)} || (q.contains("stock")&&listOf("kam","low","bacha","baki","list").any{q.contains(it)})
  val stockIntent=q.contains("stock")||q.contains("bacha")||q.contains("bache")||q.contains("baki")||q.contains("quantity")||q.contains("kitna")||q.contains("kitni")
  val nonProductIntent=deliveryAvailabilityIntent||dailyBriefingIntent||stockSuggestionIntent||storeReminderIntent||orderIntent||reviewIntent||customerIntent||complaintIntent||offerIntent||categoryIntent||shopStatusIntent||salesIntent||topProductsIntent
  val productDataIntent=!nonProductIntent&&(stockChangeIntent||priceChangeIntent||priceIntent||lowIntent||stockIntent)
  if(products.isEmpty()&&productDataIntent){
   val activeSession=session
   if(adminDataLoading){
    jarvisReply="SHAHRUKH BHAI, product data abhi load ho raha hai. Refresh complete hote hi dobara poochhiye."
    jarvisStatus="Product data loading"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_products_loading")
    return
   }
   if(activeSession==null){
    jarvisReply="SHAHRUKH BHAI, Admin session nahi mila. Pehle login karke data refresh karein."
    jarvisStatus="Admin session unavailable"
    if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_products_session")
    return
   }
   jarvisReply="SHAHRUKH BHAI, product list abhi loaded nahi hai. Main server se refresh kar raha hoon."
   jarvisStatus="JARVIS product data auto-refresh"
   if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_products_refresh")
   scope.launch{
    try{
     val rows=withContext(Dispatchers.IO){api.adminTable("store_products","id,name_en,name_hi,description_hi,description_en,price,mrp,unit,stock_qty,is_available,category_id,image_url,expires_on,sku,purchase_cost,search_keywords",activeSession)}
     products=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}
     failedAdminSections=failedAdminSections-"Products"
     if(products.isEmpty()){
      jarvisReply="SHAHRUKH BHAI, server se refresh hua lekin store product list khaali mili. Admin Products section check karna hoga."
      jarvisStatus="Product list is empty"
      if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_products_empty")
     }else{
      jarvisStatus="Product data refreshed • ${products.size} products"
      answerJarvis(question,allowWhenVoiceDisabled)
     }
    }catch(e:Exception){
     failedAdminSections=failedAdminSections+"Products"
     jarvisReply="SHAHRUKH BHAI, product data refresh nahi ho paya: ${e.message?: "network ya permission error"}. Admin data refresh karke dobara poochhiye."
     jarvisStatus="Product data refresh failed"
     if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_products_refresh_failed")
    }
   }
   return
  }
  val stop=setOf("stock","kitna","kitni","bacha","bache","baki","hai","hain","ka","ki","ke","kya","rate","price","bhav","daam","available","quantity","kam","low","list","batao","bata","dikhao","dikhaye","product","products","store","mein","me","kaunse","kaunsa","kaunsi","mere","dukan","dukaan","please","jara","zara","check","kar","do","karo","order","orders","delivery","booking","pending","status","customer","customers","grahak","grahakon","number","kitne","kitna","total","count","review","reviews","rating","ratings","feedback","sujhav","raay","badlo","badal","do","kardo","change","update","set","kar","karna","rupaye","rupees","rs")
  val terms=q.split(" ").filter{it.length>1&&it !in stop}
  val reply:String
  if(productVisibilityDesired!=null){
   val actionTerms=setOf("product","products","show","hide","activate","deactivate","enable","disable","active","inactive","visible","dikhao","chhupao","please","the","ko","ka","ki","ke")
   val productTerms=terms.filterNot{it in actionTerms};val matches=products.filter{p->productTerms.isNotEmpty()&&productTerms.any{term->listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku")).any{name->name.contains(term,true)}}}
   if(matches.size!=1)reply=if(matches.isEmpty())"Bhai, exact product identify nahi hua. Product ka poora naam boliye; koi change nahi hua." else "Bhai, multiple products match hue: "+matches.take(5).joinToString(", "){it.optString("name_en").ifBlank{it.optString("name_hi")}}+". Exact naam boliye; koi change nahi hua."
   else{val p=matches.single();val desired=productVisibilityDesired;val current=p.optBoolean("is_available",true);val name=p.optString("name_en").ifBlank{p.optString("name_hi")};if(current==desired)reply="Product "+name+" pehle se "+(if(desired)"visible" else "hidden")+" hai." else{jarvisPendingActionType="catalog_visibility";jarvisPendingVisibilityTable="store_products";jarvisPendingVisibilityId=p.optString("id");jarvisPendingVisibilityName=name;jarvisPendingVisibilityActive=desired;jarvisAwaitingConfirmation=true;reply="Bhai, product "+name+" ko customer store par "+(if(desired)"SHOW" else "HIDE")+" karna hai? Ek baar haan confirm boliye."}}
  }else if(bannerVisibilityDesired!=null){
   val actionTerms=setOf("banner","banners","show","hide","activate","deactivate","enable","disable","active","inactive","dikhao","chhupao","please","the","ko","ka","ki","ke");val bannerTerms=terms.filterNot{it in actionTerms};val matches=banners.filter{row->bannerTerms.isNotEmpty()&&bannerTerms.any{term->row.optString("title").contains(term,true)}}
   if(matches.size!=1)reply=if(matches.isEmpty())"Bhai, exact banner title nahi mila. Koi change nahi hua." else "Multiple banners match hue: "+matches.take(5).joinToString(", "){it.optString("title")}+". Exact title boliye; koi change nahi hua."
   else{val row=matches.single();val desired=bannerVisibilityDesired;val current=row.optBoolean("is_active",true);val name=row.optString("title");if(current==desired)reply="Banner "+name+" pehle se requested status mein hai." else{jarvisPendingActionType="catalog_visibility";jarvisPendingVisibilityTable="store_banners";jarvisPendingVisibilityId=row.optString("id");jarvisPendingVisibilityName=name;jarvisPendingVisibilityActive=desired;jarvisAwaitingConfirmation=true;reply="Bhai, banner "+name+" ko customer website par "+(if(desired)"SHOW" else "HIDE")+" karna hai? Ek baar haan confirm boliye."}}
  }else if(stockReceiveIntent||stockChangeIntent){
   val newStock=Regex("([0-9]+(?:[.,][0-9]+)?)").find(q)?.groupValues?.get(1)?.replace(",",".")
   val productTerms=terms.filterNot{it.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))||it in setOf("add","added","receive","received","restock","stock","maal","aaya","mein","me","do","karo","kar","please","to","increase","badhao","badha")}
   val scored=products.mapNotNull{p->
    val names=(p.optString("name_en")+" "+p.optString("name_hi")+" "+p.optString("search_keywords")+" "+p.optString("sku")).lowercase(Locale.ROOT)
    val score=productTerms.count{term->names.contains(term)}
    if(score>0)p to score else null
   }.sortedByDescending{it.second}
   val best=scored.firstOrNull()?.second?:0
   val matches=scored.filter{it.second==best}
   when{
    newStock==null->reply="SHAHRUKH BHAI, naya stock quantity bhi boliye. Jaise: aata ka stock 20 kar do."
    newStock.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}!=true->reply="SHAHRUKH BHAI, stock zero ya positive valid quantity honi chahiye."
    matches.isEmpty()->reply="SHAHRUKH BHAI, product match nahi hua. Product ka naam aur naya stock clearly boliye."
    matches.size>1->reply="SHAHRUKH BHAI, multiple products match hue: "+matches.take(4).joinToString(", "){it.first.optString("name_en").ifBlank{it.first.optString("name_hi")}}+". Exact product ka naam boliye."
    else->{
     val p=matches.first().first
     val requestedStock=if(stockReceiveIntent)p.optDouble("stock_qty",0.0)+(newStock.toDoubleOrNull()?:0.0) else (newStock.toDoubleOrNull()?:0.0)
     jarvisPendingActionType="product_update";jarvisPendingProductId=p.optString("id");jarvisPendingProductName=p.optString("name_en").ifBlank{p.optString("name_hi")};jarvisPendingProductField="stock_qty";jarvisPendingProductValue=String.format(Locale.US,"%.3f",requestedStock).trimEnd('0').trimEnd('.')
     jarvisAwaitingConfirmation=true
     reply="Bhai, "+jarvisPendingProductName+" ka stock "+p.optDouble("stock_qty",0.0)+" se "+jarvisPendingProductValue+" "+p.optString("unit","unit")+(if(stockReceiveIntent)" add karke receive karna hai?" else " set karna hai?")+" Ek baar 'haan confirm' boliye. Cancel bolenge to kuch save nahi hoga."
    }
   }
  }else if(priceChangeIntent){
   val newPrice=Regex("([0-9]+(?:[.,][0-9]{1,2})?)").find(q)?.groupValues?.get(1)?.replace(",",".")
   val productTerms=terms.filterNot{it.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))}
   val scored=products.mapNotNull{p->
    val names=(p.optString("name_en")+" "+p.optString("name_hi")+" "+p.optString("search_keywords")+" "+p.optString("sku")).lowercase(Locale.ROOT)
    val score=productTerms.count{term->names.contains(term)}
    if(score>0)p to score else null
   }.sortedByDescending{it.second}
   val best=scored.firstOrNull()?.second?:0
   val matches=scored.filter{it.second==best}
   when{
    newPrice==null->reply="SHAHRUKH BHAI, naya rate bhi boliye. Jaise: shakkar ka rate 55 rupaye kar do."
    newPrice.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}!=true->reply="SHAHRUKH BHAI, valid rate boliye."
    matches.isEmpty()->reply="SHAHRUKH BHAI, product match nahi hua. Product ka naam aur naya rate saaf boliye."
    matches.size>1->reply="SHAHRUKH BHAI, multiple products match hue: "+matches.take(4).joinToString(", "){it.first.optString("name_en").ifBlank{it.first.optString("name_hi")}}+". Exact product ka naam boliye."
    else->{
     val p=matches.first().first
     jarvisPendingActionType="product_update";jarvisPendingProductId=p.optString("id");jarvisPendingProductName=p.optString("name_en").ifBlank{p.optString("name_hi")};jarvisPendingProductField="price";jarvisPendingProductValue=newPrice
     jarvisAwaitingConfirmation=true
     reply="Bhai, "+jarvisPendingProductName+" ka rate ₹"+p.optDouble("price",0.0)+" se ₹"+newPrice+" karna hai. Ek baar 'haan confirm' boliye. Cancel bolenge to kuch save nahi hoga."
    }
   }
  }else if(dailyBriefingIntent){
   val zone=java.time.ZoneId.of("Asia/Kolkata")
   val today=java.time.LocalDate.now(zone)
   fun isToday(row:JSONObject)=runCatching{java.time.Instant.parse(row.optString("created_at")).atZone(zone).toLocalDate()==today}.getOrDefault(false)
   val todayOrders=orders.filter(::isToday)
   val pendingToday=todayOrders.count{it.optString("order_status").lowercase(Locale.ROOT) in setOf("pending","received","placed","new")}
   val completedToday=todayOrders.filter{it.optString("order_status").equals("completed",true)}
   val todayCounter=counterSales.filter(::isToday)
   val onlineSales=completedToday.sumOf{it.optDouble("total_amount",it.optDouble("total",0.0))}
   val counterTotal=todayCounter.sumOf{it.optDouble("total",it.optDouble("subtotal",0.0))}
   val threshold=lowStockThreshold.toDoubleOrNull()?:5.0
   val lowCount=products.count{it.optBoolean("is_available",true)&&it.optDouble("stock_qty",0.0)<=threshold}
   val openComplaintCount=complaints.count{it.optString("status").lowercase(Locale.ROOT) !in setOf("resolved","rejected","closed")}
   val activeOfferCount=offers.count{it.optBoolean("is_active")}
   reply="SHAHRUKH BHAI, aaj ki store briefing. "+(if(shopOpen)"Dukaan open hai" else "Dukaan closed hai")+". Aaj "+todayOrders.size+" online orders aaye, "+pendingToday+" pending hain. Completed online sale ₹"+String.format(Locale.US,"%.0f",onlineSales)+" aur counter sale ₹"+String.format(Locale.US,"%.0f",counterTotal)+" hai. Total recorded sale ₹"+String.format(Locale.US,"%.0f",onlineSales+counterTotal)+". Low stock ke "+lowCount+" products, "+openComplaintCount+" open complaints aur "+activeOfferCount+" active offers hain. "+(if(pendingToday>0)"Pehle pending orders check kar lijiye." else "Abhi pending orders nahi hain.") 
  }else if(stockSuggestionIntent){
   val threshold=lowStockThreshold.toDoubleOrNull()?:5.0
   val suggestions=products.filter{it.optBoolean("is_available",true)&&it.optDouble("stock_qty",0.0)<=threshold}
    .sortedBy{it.optDouble("stock_qty",0.0)}
   reply=if(suggestions.isEmpty()){
    "SHAHRUKH BHAI, abhi configured low-stock threshold "+threshold+" tak koi active product nahi aaya. Isliye refill suggestion nahi hai."
   }else{
    "SHAHRUKH BHAI, current stock ke hisaab se refill list: "+suggestions.take(10).joinToString("; "){p->
     val qty=p.optDouble("stock_qty",0.0)
     val add=(threshold-qty).coerceAtLeast(0.0)
     p.optString("name_en").ifBlank{p.optString("name_hi")}+" • abhi "+qty+" "+p.optString("unit","unit")+" • threshold tak "+String.format(Locale.US,"%.2f",add)+" "+p.optString("unit","unit")+" mangwane ka suggestion"
    }+(if(suggestions.size>10)"; aur "+(suggestions.size-10)+" products hain." else ".")+" Ye sirf configured threshold tak ka estimate hai; supplier pack size aur sales demand alag se verify karein."
   }
  }else if(storeReminderIntent){
   val threshold=lowStockThreshold.toDoubleOrNull()?:5.0
   val pending=orders.count{it.optString("order_status").lowercase(Locale.ROOT) in setOf("pending","received","placed","new")}
   val lowCount=products.count{it.optBoolean("is_available",true)&&it.optDouble("stock_qty",0.0)<=threshold}
   val openCount=complaints.count{it.optString("status").lowercase(Locale.ROOT) !in setOf("resolved","rejected","closed")}
   val tasks=mutableListOf<String>()
   if(pending>0)tasks.add(pending.toString()+" pending orders check/accept karne hain")
   if(lowCount>0)tasks.add(lowCount.toString()+" low-stock products ka refill dekhna hai")
   if(openCount>0)tasks.add(openCount.toString()+" complaints ka jawab dena hai")
   reply=if(tasks.isEmpty())"SHAHRUKH BHAI, loaded store data mein abhi koi urgent pending task nahi mila. Dukaan "+(if(shopOpen)"open" else "closed")+" hai." else "SHAHRUKH BHAI, aaj ke important kaam: "+tasks.joinToString("; ")+". Pehle pending orders dekh lijiye."
  }else if(deliveryAvailabilityIntent){
   reply="SHAHRUKH BHAI, home delivery "+(if(deliveryOrdersEnabled)"available aur ON hai" else "abhi OFF hai")+", aur store pickup "+(if(pickupOrdersEnabled)"available aur ON hai" else "abhi OFF hai")+". Shop "+(if(shopOpen)"open" else "closed")+" hai."
  }else if(orderIntent){
   val pending=orders.filter{it.optString("order_status").lowercase(Locale.ROOT) in setOf("pending","received","placed","new")}
   val cancelled=orders.filter{it.optString("order_status").lowercase(Locale.ROOT) in setOf("cancelled","canceled","rejected")}
   val todayIntent=listOf("today","aaj","aaj ke","aaj ki").any{q.contains(it)}
   val pendingIntent=q.contains("pending")||q.contains("baaki")||q.contains("baki")
   val zone=java.time.ZoneId.of("Asia/Kolkata")
   val today=java.time.LocalDate.now(zone)
   fun orderIsToday(row:JSONObject)=runCatching{java.time.Instant.parse(row.optString("created_at")).atZone(zone).toLocalDate()==today}.getOrDefault(false)
   val todayOrders=orders.filter(::orderIsToday)
   val todayPending=todayOrders.filter{it.optString("order_status").lowercase(Locale.ROOT) in setOf("pending","received","placed","new")}
   val number=Regex("(?:#|order\\s*)?([0-9]{3,})").find(q)?.groupValues?.get(1)
   val orderMatches=orders.filter{o->
    val orderNo=o.optString("order_number")
    val customer=(o.optString("customer_name")+" "+o.optString("customer_mobile")).lowercase(Locale.ROOT)
    (number!=null&&orderNo.contains(number))||(number==null&&terms.any{it.length>2&&customer.contains(it)})
   }
   val requestedOrderStatus=when{
    listOf("out for delivery","dispatch","deliver bhejo","delivery ke liye bhejo","ravaana").any{q.contains(it)}->"out_for_delivery"
    listOf("processing","prepare","prepared","packing start","taiyar karo","taiyar kar do").any{q.contains(it)}->"processing"
    listOf("accept","accepted","approve","manzoor","स्वीकार","मंजूर").any{q.contains(it)}->"accepted"
    listOf("cancel","cancelled","canceled","radd","रद्द").any{q.contains(it)}->"cancelled"
    else->""
   }
   reply=when{
    paymentMarkIntent&&number==null&&terms.isEmpty()->"Bhai, payment mark karne ke liye exact order number boliye. Abhi koi payment status change nahi hua."
    paymentMarkIntent&&orderMatches.isEmpty()->"Bhai, is order number ya customer se order nahi mila. Payment status change nahi hua."
    paymentMarkIntent&&orderMatches.size>1->"Bhai, multiple orders match hue: "+orderMatches.take(4).joinToString(", "){ "#"+it.optString("order_number")+" ("+it.optString("customer_name")+")"}+". Exact order number boliye; payment change nahi hua."
    paymentMarkIntent->{val o=orderMatches.single();val current=o.optString("payment_status").lowercase(Locale.ROOT);if(current=="paid")"Order #"+o.optString("order_number")+" ka payment pehle se PAID hai. Koi change nahi kiya." else if(current!="pending")"Order #"+o.optString("order_number")+" ka payment status "+current+" hai. Isko voice se paid mark karna allowed nahi; koi change nahi hua." else{jarvisPendingActionType="payment_received";jarvisPendingPaymentOrderId=o.optString("id");jarvisPendingPaymentOrderNumber=o.optString("order_number");jarvisPendingPaymentAmount=String.format(Locale.US,"%.2f",o.optDouble("total_amount",o.optDouble("total",0.0)));jarvisAwaitingConfirmation=true;"Bhai, order #"+jarvisPendingPaymentOrderNumber+" • "+o.optString("customer_name").ifBlank{"customer"}+" • ₹"+jarvisPendingPaymentAmount+". Kya payment sach mein receive ho gaya hai aur PAID mark kar doon? Sirf ek baar 'haan confirm' boliye."}}
    todayIntent&&pendingIntent->if(todayPending.isEmpty())"SHAHRUKH BHAI, aaj ke loaded records mein koi pending order nahi mila. Aaj ke total "+todayOrders.size+" orders hain." else "SHAHRUKH BHAI, aaj ke "+todayPending.size+" pending orders hain: "+todayPending.take(5).joinToString("; "){o->"#"+o.optString("order_number")+" "+o.optString("customer_name").ifBlank{"customer"}+" ₹"+o.optDouble("total_amount",o.optDouble("total",0.0))+" ("+o.optString("order_status")+")"}+(if(todayPending.size>5)"; aur "+(todayPending.size-5)+" bhi hain." else ".")
    todayIntent->"SHAHRUKH BHAI, aaj ke loaded records mein "+todayOrders.size+" orders hain, "+todayPending.size+" pending hain."
    number==null&&terms.isEmpty()->"SHAHRUKH BHAI, abhi "+orders.size+" orders loaded hain, jinmein "+pending.size+" pending aur "+cancelled.size+" cancelled/rejected hain. Kisi order ka number boliye, uska status bata deta hoon."
    orderMatches.isEmpty()->"SHAHRUKH BHAI, diye gaye order number ya customer naam se order nahi mila. Number dobara check karke boliye."
    orderMatches.size>1->"SHAHRUKH BHAI, multiple orders match hue: "+orderMatches.take(4).joinToString(", "){ "#"+it.optString("order_number")+" ("+it.optString("customer_name")+")"}+". Exact order number boliye."
    requestedOrderStatus.isNotBlank()&&number==null&&terms.isEmpty()->"Bhai, jis order ka status badalna hai uska exact order number boliye. Abhi koi change nahi hua."
    requestedOrderStatus.isNotBlank()->{
     val o=orderMatches.first()
     val current=o.optString("order_status").lowercase(Locale.ROOT)
     val canAccept=current in setOf("pending","received","placed","new")
     val canCancel=current !in setOf("completed","cancelled","canceled","rejected")
     val canProcess=current in setOf("accepted","processing")
     val canDispatch=current=="processing"&&o.optString("order_type")=="home_delivery"&&!o.isNull("packing_verified_at")
     val allowed=when(requestedOrderStatus){"accepted"->canAccept;"cancelled"->canCancel;"processing"->canProcess;"out_for_delivery"->canDispatch;else->false}
     if(!allowed){
      "Bhai, order #"+o.optString("order_number")+" ka current status "+current+" hai. "+(if(requestedOrderStatus=="out_for_delivery")"Home delivery ko dispatch karne se pehle complete packing verification zaroori hai." else "Is status se "+requestedOrderStatus.replace("_"," ")+" karna allowed nahi.")+" Koi change nahi hua."
     }else{
      jarvisPendingActionType="order_status"
      jarvisPendingOrderId=o.optString("id")
      jarvisPendingOrderNumber=o.optString("order_number")
      jarvisPendingOrderStatus=requestedOrderStatus
      jarvisAwaitingConfirmation=true
      "Bhai, order #"+o.optString("order_number")+" • "+o.optString("customer_name").ifBlank{"customer"}+" • ₹"+o.optDouble("total_amount",o.optDouble("total",0.0))+". Is order ko "+requestedOrderStatus.replace("_"," ").uppercase(Locale.ROOT)+" karna hai? Ek baar 'haan confirm' boliye. Cancel bolenge to kuch change nahi hoga."
     }
    }
    else->{val o=orderMatches.first();"SHAHRUKH BHAI, order #"+o.optString("order_number")+" "+o.optString("customer_name").ifBlank{"customer"}+" ka status "+o.optString("order_status").ifBlank{"unknown"}+" hai. Total ₹"+o.optDouble("total_amount",o.optDouble("total",0.0))+". Order type: "+o.optString("order_type").ifBlank{"not specified"}+"."}
   }
  }else if(reviewActionIntent){
   val actionTerms=terms.filterNot{it in setOf("approve","approved","manzoor","publish","reject","rejected","decline","asvikar","review","reviews","rating","ratings","product","please","kar","karo","do","kardo","ko","ka","ki","ke","the","for","is","this")}
   val scored=reviews.mapNotNull{row->
    val product=products.firstOrNull{it.optString("id")==row.optString("product_id")}
    val searchable=(row.optString("customer_name")+" "+row.optString("customer_mobile")+" "+product?.optString("name_en").orEmpty()+" "+product?.optString("name_hi").orEmpty()).lowercase(Locale.ROOT)
    val score=actionTerms.count{searchable.contains(it)}
    if(score>0)row to score else null
   }.sortedByDescending{it.second}
   val best=scored.firstOrNull()?.second?:0
   val matches=scored.filter{it.second==best}
   if(actionTerms.isEmpty()||matches.size!=1)reply=if(matches.isEmpty())"Bhai, review ko identify karne ke liye customer ya product ka exact naam boliye. Koi change nahi hua." else "Bhai, multiple reviews match hue. Customer ya product ka aur exact naam boliye. Koi change nahi hua."
   else{
    val target=matches.single().first
    val current=target.optString("status").lowercase(Locale.ROOT)
    if(current==reviewActionStatus)reply="Review pehle se "+reviewActionStatus+" hai. Koi duplicate update nahi kiya."
    else{jarvisPendingActionType="review_status";jarvisPendingReviewId=target.optString("id");jarvisPendingReviewCustomer=target.optString("customer_name").ifBlank{"Customer"};jarvisPendingReviewStatus=reviewActionStatus;jarvisAwaitingConfirmation=true;reply="Bhai, "+jarvisPendingReviewCustomer+" ka "+target.optInt("rating")+" star review '"+target.optString("review_text").take(100)+"' ko "+reviewActionStatus.uppercase(Locale.ROOT)+" karna hai? Ek baar haan confirm boliye."}
   }
  }else if(feedbackActionIntent){
   val actionTerms=terms.filterNot{it in setOf("feedback","resolve","resolved","reviewed","mark","seen","dekh","liya","hal","niptara","please","kar","karo","do","kardo","ko","ka","ki","ke","the","for","is","this")}
   val scored=customerFeedback.mapNotNull{row->
    val searchable=(row.optString("customer_name")+" "+row.optString("customer_mobile")).lowercase(Locale.ROOT)
    val score=actionTerms.count{searchable.contains(it)}
    if(score>0)row to score else null
   }.sortedByDescending{it.second}
   val best=scored.firstOrNull()?.second?:0
   val matches=scored.filter{it.second==best}
   if(actionTerms.isEmpty()||matches.size!=1)reply=if(matches.isEmpty())"Bhai, feedback ko identify karne ke liye customer ka exact naam ya mobile digits boliye. Koi change nahi hua." else "Bhai, multiple feedback match hue. Customer ka naam ya mobile aur clear boliye. Koi change nahi hua."
   else{
    val target=matches.single().first
    val current=target.optString("status").lowercase(Locale.ROOT)
    if(current==feedbackActionStatus)reply="Customer feedback pehle se "+feedbackActionStatus+" hai. Koi duplicate update nahi kiya."
    else if(current=="resolved")reply="Ye feedback pehle hi resolved hai. Voice se dobara status change nahi kiya."
    else{jarvisPendingActionType="feedback_status";jarvisPendingFeedbackStatusId=target.optString("id");jarvisPendingFeedbackStatusCustomer=target.optString("customer_name").ifBlank{"Customer"};jarvisPendingFeedbackStatus=feedbackActionStatus;jarvisAwaitingConfirmation=true;reply="Bhai, "+jarvisPendingFeedbackStatusCustomer+" ka feedback '"+target.optString("message").take(100)+"' ko "+feedbackActionStatus.uppercase(Locale.ROOT)+" mark karna hai? Ek baar haan confirm boliye."}
   }
  }else if(reviewIntent){
   val approvedReviews=reviews.count{it.optString("status").equals("approved",true)}
   val rejectedReviews=reviews.count{it.optString("status").equals("rejected",true)}
   val pendingReviews=reviews.size-approvedReviews-rejectedReviews
   val ratedReviews=reviews.mapNotNull{row->row.optInt("rating",0).takeIf{it in 1..5}}
   val averageRating=if(ratedReviews.isEmpty())0.0 else ratedReviews.average()
   val reviewedFeedback=customerFeedback.count{it.optString("status").equals("reviewed",true)}
   val resolvedFeedback=customerFeedback.count{it.optString("status").equals("resolved",true)}
   val openFeedback=customerFeedback.size-reviewedFeedback-resolvedFeedback
   reply="SHAHRUKH BHAI, loaded "+reviews.size+" product reviews mein "+pendingReviews+" approval ke liye pending, "+approvedReviews+" approved aur "+rejectedReviews+" rejected hain. Average rating "+(if(ratedReviews.isEmpty())"abhi available nahi" else String.format(Locale.US,"%.1f/5",averageRating))+". Customer feedback "+customerFeedback.size+" hai; "+openFeedback+" abhi review/resolution ke liye baaki hain."
  }else if(customerIntent){
   val allCustomerRows=orders+customerFeedback
   fun customerKey(row:JSONObject)=(row.optString("customer_mobile").filter{it.isDigit()}.takeIf{it.isNotBlank()}?:row.optString("customer_name").trim().lowercase(Locale.ROOT))
   val customerRows=allCustomerRows.filter{row->customerKey(row).isNotBlank()&&(terms.isEmpty()||terms.any{term->(row.optString("customer_name")+" "+row.optString("customer_mobile")).lowercase(Locale.ROOT).contains(term)})}.distinctBy(::customerKey)
   reply=if(terms.isEmpty()){
    val count=allCustomerRows.filter{customerKey(it).isNotBlank()}.distinctBy(::customerKey).size
    "SHAHRUKH BHAI, loaded orders aur feedback mein "+count+" unique customers mile. Kisi customer ka naam ya mobile ke aakhri digits boliye, details nikal deta hoon."
   }else if(customerRows.isEmpty()){
    "SHAHRUKH BHAI, is naam ya number se customer nahi mila. Naam ya mobile ke aakhri digits dobara boliye."
   }else{
    val summaries=customerRows.take(3).map{row->
     val key=customerKey(row)
     val name=row.optString("customer_name").ifBlank{"Customer"}
     val relatedOrders=orders.filter{customerKey(it)==key}
     val lastStatus=relatedOrders.firstOrNull()?.optString("order_status").orEmpty()
     name+" • "+relatedOrders.size+" orders"+(if(lastStatus.isNotBlank())" • latest "+lastStatus else "")
    }
    "SHAHRUKH BHAI, customer match mila: "+summaries.joinToString("; ")+(if(customerRows.size>3)"; aur "+(customerRows.size-3)+" records bhi hain." else ".")
   }
  }else if(serviceToggleIntent){
   val current=when(serviceToggleField){"delivery_orders_enabled"->deliveryOrdersEnabled;"pickup_orders_enabled"->pickupOrdersEnabled;"schedule_enabled"->scheduleEnabled;else->busyMode}
   val serviceName=when(serviceToggleField){"delivery_orders_enabled"->"Home delivery";"pickup_orders_enabled"->"Pickup";"schedule_enabled"->"Scheduled orders";else->"Busy mode"}
   if(current==serviceToggleDesired)reply="Bhai, "+serviceName+" pehle se "+(if(current)"ON" else "OFF")+" hai. Koi change nahi kiya."
   else{jarvisPendingActionType="service_toggle";jarvisPendingServiceField=serviceToggleField;jarvisPendingServiceEnabled=serviceToggleDesired;jarvisAwaitingConfirmation=true;reply="Bhai, "+serviceName+" ko "+(if(serviceToggleDesired)"ON" else "OFF")+" karna hai? Isse customer ke "+serviceName.lowercase(Locale.ROOT)+" orders par asar padega. Ek baar haan confirm boliye; cancel par kuch nahi badlega."}
  }else if(shopStatusIntent&&shopToggleDesired!=null){
   if(shopOpen==shopToggleDesired)reply="Bhai, shop pehle se "+(if(shopOpen)"OPEN" else "CLOSED")+" hai. Koi change nahi kiya."
   else{jarvisPendingActionType="shop_toggle";jarvisPendingShopOpen=shopToggleDesired;jarvisAwaitingConfirmation=true;reply="Bhai, shop ko "+(if(shopToggleDesired)"OPEN" else "CLOSED")+" karna hai? Isse customer ke naye orders par asar padega. Ek baar haan confirm boliye; cancel par kuch nahi badlega."}
  }else if(shopStatusIntent){
   reply="SHAHRUKH BHAI, shop abhi "+(if(shopOpen)"OPEN hai" else "CLOSED hai")+". Home delivery "+(if(deliveryOrdersEnabled)"ON" else "OFF")+" aur pickup "+(if(pickupOrdersEnabled)"ON" else "OFF")+" hai."
  }else if(topProductsIntent){
   val totals=linkedMapOf<String,Triple<Double,String,Double>>()
   val itemRows=loadedTopProductItems?:JSONArray()
   for(index in 0 until itemRows.length()){
    val line=itemRows.optJSONObject(index)?:continue
    val name=line.optString("product_name").trim()
    val qty=line.optDouble("quantity",0.0)
    val sales=line.optDouble("line_total",0.0)
    if(name.isBlank()||!qty.isFinite()||qty<=0||!sales.isFinite()||sales<0)continue
    val key=name.lowercase(Locale.ROOT)
    val previous=totals[key]
    totals[key]=Triple((previous?.first?:0.0)+qty,previous?.second?:name,(previous?.third?:0.0)+sales)
   }
   val leaders=totals.values.sortedByDescending{it.first}.take(8)
   reply=if(leaders.isEmpty())"SHAHRUKH BHAI, pichhle 7 din ki online aur counter sales item history mein product-wise details nahi mili." else "SHAHRUKH BHAI, pichhle 7 din ke top-selling products (online + counter): "+leaders.joinToString("; "){(qty,name,sales)->name+" • "+String.format(Locale.US,"%.2f",qty)+" units • ₹"+String.format(Locale.US,"%.2f",sales)}+". Cancelled/rejected online orders exclude hain; report mein item quantity aur line sales dono shamil hain."
  }else if(salesIntent){
   val zone=java.time.ZoneId.of("Asia/Kolkata")
   val today=java.time.LocalDate.now(zone)
   fun isToday(row:JSONObject)=runCatching{java.time.Instant.parse(row.optString("created_at")).atZone(zone).toLocalDate()==today}.getOrDefault(false)
   val todayOrders=orders.filter(::isToday)
   val completedToday=todayOrders.filter{it.optString("order_status")=="completed"}
   val todayCounter=counterSales.filter(::isToday)
   val onlineSales=completedToday.sumOf{it.optDouble("total",0.0)}
   val counterTotal=todayCounter.sumOf{it.optDouble("subtotal",0.0)}
   reply="SHAHRUKH BHAI, aaj ke loaded records ke hisaab se "+todayOrders.size+" online orders hain. Completed online sale ₹"+String.format(Locale.US,"%.2f",onlineSales)+" aur counter sale ₹"+String.format(Locale.US,"%.2f",counterTotal)+" hai. Dono mila kar ₹"+String.format(Locale.US,"%.2f",onlineSales+counterTotal)+"."
  }else if(complaintActionIntent){
   val number=complaintActionNumber
   val matches=if(number==null)emptyList() else complaints.filter{it.optString("complaint_number")==number}
   if(number==null)reply="Bhai, complaint ka exact number boliye. Jaise: complaint 123 resolve karo. Koi change nahi kiya."
   else if(matches.size!=1)reply=if(matches.isEmpty())"Complaint #"+number+" loaded list mein nahi mili. Complaints refresh karke exact number boliye; koi change nahi hua." else "Complaint #"+number+" multiple records se match hui. Admin Complaints section mein verify karein; koi change nahi hua."
   else{
    val target=matches.first()
    val current=target.optString("status").lowercase(Locale.ROOT)
    if(current==complaintActionStatus)reply="Complaint #"+number+" pehle se "+complaintActionStatus.replace("_"," ")+" hai. Koi duplicate update nahi kiya."
    else if(current in setOf("resolved","rejected"))reply="Complaint #"+number+" pehle hi "+current+" ho chuki hai. Voice se dobara status badalna allowed nahi; koi change nahi hua."
    else{jarvisPendingActionType="complaint_status";jarvisPendingComplaintId=target.optString("id");jarvisPendingComplaintNumber=number;jarvisPendingComplaintStatus=complaintActionStatus;jarvisAwaitingConfirmation=true;reply="Bhai, complaint #"+number+" • "+target.optString("item_name")+" • current "+current+" hai. Isko "+complaintActionStatus.replace("_"," ").uppercase(Locale.ROOT)+" karna hai? Ek baar haan confirm boliye. Cancel bolenge to kuch change nahi hoga."}
   }
  }else if(complaintIntent){
   val openComplaints=complaints.filter{it.optString("status").lowercase(Locale.ROOT) !in setOf("resolved","rejected")}
   val recent=complaints.take(5)
   reply="SHAHRUKH BHAI, total "+complaints.size+" complaints hain, jinmein "+openComplaints.size+" abhi open/pending hain."+(if(recent.isNotEmpty())" Recent: "+recent.joinToString("; "){c->"#"+c.optString("complaint_number")+" "+c.optString("item_name")+" ("+c.optString("status")+")"} else "")
  }else if(offerIntent&&offerToggleDesired!=null){
   val actionTerms=terms.filterNot{it in setOf("offer","offers","discount","chhoot","activate","enable","start","chalu","on","karo","active","deactivate","disable","stop","band","off","inactive","please","the","is","ko","ka","ki","ke")}
   val candidates=offers.filter{row->actionTerms.isNotEmpty()&&actionTerms.any{term->term.length>1&&row.optString("title").contains(term,true)}}
   if(candidates.size!=1)reply=if(candidates.isEmpty())"Bhai, offer ko identify karne ke liye exact offer title boliye. Koi change nahi hua." else "Bhai, multiple offers match hue: "+candidates.take(4).joinToString(", "){it.optString("title")}+". Exact title boliye; koi change nahi hua."
   else{val target=candidates.single();if(target.optBoolean("is_active")==offerToggleDesired)reply="Offer "+target.optString("title")+" pehle se "+(if(offerToggleDesired)"active" else "inactive")+" hai. Koi change nahi kiya." else{jarvisPendingActionType="offer_toggle";jarvisPendingOfferId=target.optString("id");jarvisPendingOfferTitle=target.optString("title");jarvisPendingOfferActive=offerToggleDesired;jarvisAwaitingConfirmation=true;reply="Bhai, offer "+jarvisPendingOfferTitle+" ko "+(if(offerToggleDesired)"ACTIVE" else "INACTIVE")+" karna hai? Customer offer availability badlegi. Ek baar haan confirm boliye."}}
  }else if(offerIntent){
   val activeOffers=offers.filter{it.optBoolean("is_active")}
   reply=if(activeOffers.isEmpty())"SHAHRUKH BHAI, abhi koi active offer nahi hai." else "SHAHRUKH BHAI, "+activeOffers.size+" active offer hain: "+activeOffers.take(5).joinToString("; "){o->o.optString("title")+" • minimum ₹"+o.optDouble("minimum_order",0.0)+(if(o.optString("code").isNotBlank())" • code "+o.optString("code") else "")}
  }else if(festivalVisibilityDesired!=null){
   val activeSession=session
   if(activeSession==null)reply="Bhai, festival status badalne ke liye pehle Admin login karein. Koi change nahi hua."
   else{val desired=festivalVisibilityDesired;val actionTerms=setOf("festival","festivals","show","hide","activate","deactivate","enable","disable","active","inactive","dikhao","chhupao","please","the","ko","ka","ki","ke");val festivalTerms=terms.filterNot{it in actionTerms};jarvisReply="Bhai, saved festival campaign list check kar raha hoon.";jarvisStatus="Festival target lookup";scope.launch{try{val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(activeSession)};val loaded=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)};festivalRows=loaded;val matches=loaded.filter{row->festivalTerms.isNotEmpty()&&festivalTerms.any{term->row.optString("title").contains(term,true)}};when{matches.isEmpty()->jarvisReply="Bhai, exact festival campaign nahi mila. Festivals section mein title check karein; koi change nahi hua.";matches.size>1->jarvisReply="Multiple festival campaigns match hui: "+matches.take(5).joinToString(", "){it.optString("title")}+". Exact title boliye; koi change nahi hua.";else->{val row=matches.single();val current=row.optBoolean("is_active");val name=row.optString("title");if(current==desired)jarvisReply="Festival "+name+" pehle se requested status mein hai." else{jarvisPendingActionType="catalog_visibility";jarvisPendingVisibilityTable="store_festival_campaigns";jarvisPendingVisibilityId=row.optString("id");jarvisPendingVisibilityName=name;jarvisPendingVisibilityActive=desired;jarvisAwaitingConfirmation=true;jarvisReply="Bhai, festival campaign "+name+" ko customer home par "+(if(desired)"SHOW" else "HIDE")+" karna hai? Ek baar haan confirm boliye."}}};message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_festival_preview")}catch(e:Exception){jarvisReply="Festival list load nahi hui: "+(e.message?:"error")+". Koi change nahi hua.";jarvisStatus="Festival lookup failed";message=jarvisReply}};return}
  }else if(categoryIntent&&categoryVisibilityDesired!=null){
   val actionWords=setOf("category","categories","subcategory","sub","show","hide","activate","deactivate","enable","disable","active","inactive","visible","dikhao","dikhाओ","chalu","band","on","off","chhupao","chhupa","do","karo","kar","please","the","ko","ka","ki","ke")
   val categoryTerms=terms.filterNot{it in actionWords}
   val matches=categories.filter{row->categoryTerms.isNotEmpty()&&categoryTerms.any{term->listOf(row.optString("name_en"),row.optString("name_hi"),row.optString("slug")).any{name->name.contains(term,true)}}}
   if(matches.size!=1)reply=if(matches.isEmpty())"Bhai, exact category ka naam samajh nahi aaya. Category ka poora naam boliye; koi change nahi hua." else "Bhai, multiple categories match hui: "+matches.take(5).joinToString(", "){it.optString("name_hi").ifBlank{it.optString("name_en")}}+". Exact category name boliye; koi change nahi hua."
   else{val target=matches.single();val current=target.optBoolean("is_active",true);val desired=categoryVisibilityDesired;if(current==desired)reply="Category "+target.optString("name_hi").ifBlank{target.optString("name_en")}+" pehle se "+(if(desired)"visible" else "hidden")+" hai. Koi update nahi kiya." else{jarvisPendingActionType="category_visibility";jarvisPendingCategoryId=target.optString("id");jarvisPendingCategoryName=target.optString("name_hi").ifBlank{target.optString("name_en")};jarvisPendingCategoryActive=desired;jarvisAwaitingConfirmation=true;reply="Bhai, category "+jarvisPendingCategoryName+" ko customer website/app par "+(if(desired)"SHOW" else "HIDE")+" karna hai? Ek baar haan confirm boliye. Cancel par kuch change nahi hoga."}}
  }else if(categoryIntent){
   val mainCategories=categories.filter{it.isNull("parent_id")||it.optString("parent_id").isBlank()}
   val subCategories=categories.size-mainCategories.size
   reply="SHAHRUKH BHAI, "+mainCategories.size+" main categories aur "+subCategories+" subcategories hain. Main categories: "+mainCategories.take(10).joinToString(", "){it.optString("name_hi").ifBlank{it.optString("name_en")}}+(if(mainCategories.size>10)" aur "+(mainCategories.size-10)+" bhi hain." else ".")
  }else if(products.isEmpty()&&(priceIntent||stockIntent||lowIntent||priceChangeIntent||stockChangeIntent)){
   reply=if(adminDataLoading)"SHAHRUKH BHAI, product data abhi load ho raha hai. Thodi der baad poochhiye." else "SHAHRUKH BHAI, product list abhi available nahi hai. Admin Products section ka data status check karein."
  }else if(lowIntent&&terms.isEmpty()){
   val threshold=lowStockThreshold.toDoubleOrNull()?:5.0
   val low=products.filter{it.optBoolean("is_available",true)&&it.optDouble("stock_qty",0.0)<=threshold}.sortedBy{it.optDouble("stock_qty",0.0)}
   reply=if(low.isEmpty())"SHAHRUKH BHAI, achhi khabar hai. ${threshold.toInt()} ya usse kam stock wala koi active product nahi mila." else "SHAHRUKH BHAI, kam stock wale ${low.size} product hain: "+low.take(8).joinToString("; "){p->"${p.optString("name_en").ifBlank{p.optString("name_hi")}} ${p.optDouble("stock_qty",0.0)} ${p.optString("unit","unit")}"}+(if(low.size>8)"; aur ${low.size-8} bhi hain." else ".")
  }else{
   val scored=products.mapNotNull{p->
    val names=(p.optString("name_en")+" "+p.optString("name_hi")+" "+p.optString("search_keywords")+" "+p.optString("sku")).lowercase(Locale.ROOT)
    val score=terms.count{term->names.contains(term)}
    if(score>0)p to score else null
   }.sortedByDescending{it.second}
   val best=scored.firstOrNull()?.second?:0
   val matches=scored.filter{it.second==best}
   if(matches.isEmpty()){
    reply="SHAHRUKH BHAI, main is sawaal ko abhi samajh nahi paaya. Order, sales, stock, price, customer, delivery ya cashbook ke baare mein alag-alag poochhiye."
   }else if(matches.size>1){
    reply="SHAHRUKH BHAI, ek se zyada product match hue: "+matches.take(4).joinToString(", "){it.first.optString("name_en").ifBlank{it.first.optString("name_hi")}}+". Inmein se kaunsa product?"
   }else{
    val p=matches.first().first
    val name=p.optString("name_en").ifBlank{p.optString("name_hi")}
    val qty=p.optDouble("stock_qty",0.0)
    val unit=p.optString("unit","unit")
    val price=p.optDouble("price",0.0)
    val available=p.optBoolean("is_available",true)
    reply=when{
     !available->"SHAHRUKH BHAI, $name abhi customer ke liye inactive hai. Record mein stock ${qty} $unit aur price ₹${price} hai."
     priceIntent&&!stockIntent->"$name ka selling rate ₹${price} per $unit hai, SHAHRUKH BHAI."
     else->"$name ka available stock ${qty} $unit hai, SHAHRUKH BHAI. Selling price ₹${price} per $unit hai."+(if(qty<=(lowStockThreshold.toDoubleOrNull()?:5.0))" Stock kam hai, refill karna achha rahega." else "")
    }
   }
  }
  jarvisReply=reply
  jarvisStatus="Store data se jawab diya gaya"
  if(jarvisTtsReady)jarvisTts?.speak(reply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_answer")
 }
 LaunchedEffect(jarvisTranscript,jarvisEnabled,jarvisTextCommandPending,products,lowStockThreshold,jarvisAwaitingConfirmation,jarvisCashbookAmount,jarvisCashbookEntryType,jarvisPendingActionType,jarvisPendingFeedbackId,jarvisPendingFeedbackReply){
  if(jarvisTranscript.isNotBlank()&&jarvisTranscript!=jarvisLastHandled){
   jarvisLastHandled=jarvisTranscript
   val textCommandAllowed=jarvisTextCommandPending
   jarvisTextCommandPending=false
   if(jarvisEnabled||textCommandAllowed){
    val spoken=jarvisTranscript.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]")," ").trim()
    val spokenTokens=spoken.split(Regex("\\s+")).filter{it.isNotBlank()}.toSet()
    val confirmIntent=spokenTokens.any{it in setOf("haan","ha","हाँ","हां","yes","confirm","पुष्टि","bilkul","बिल्कुल")}||listOf("sahi hai","सही है","ठीक है","kar do","कर दो","entry kar do","save kar do").any{spoken.contains(it)}
    val cancelIntent=spokenTokens.any{it in setOf("nahi","नहीं","नही","cancel","रद्द")}||listOf("mat karo","मत करो","rehne do","रहने दो","galat hai","गलत है").any{spoken.contains(it)}
    val spokenAmount=Regex("([0-9]+(?:[.,][0-9]+)?)").find(spoken)?.groupValues?.get(1)?.replace(",",".")?.toDoubleOrNull()
    if(jarvisAwaitingConfirmation){
     when{
      cancelIntent->{
       jarvisAwaitingConfirmation=false;showJarvisCashbookConfirm=false
       jarvisCashbookPendingAmount="";jarvisCashbookPendingDescription=""
       jarvisPendingActionType="cashbook";jarvisPendingFeedbackId="";jarvisPendingFeedbackCustomer="";jarvisPendingFeedbackMessage="";jarvisPendingFeedbackReply=""
       jarvisPendingOrderId="";jarvisPendingOrderNumber="";jarvisPendingOrderStatus=""
       jarvisPendingComplaintId="";jarvisPendingComplaintNumber="";jarvisPendingComplaintStatus="";jarvisPendingReviewId="";jarvisPendingReviewCustomer="";jarvisPendingReviewStatus="";jarvisPendingFeedbackStatusId="";jarvisPendingFeedbackStatusCustomer="";jarvisPendingFeedbackStatus=""
       jarvisPendingProductId="";jarvisPendingProductName="";jarvisPendingProductField="";jarvisPendingProductValue=""
       jarvisPendingServiceField="";jarvisPendingServiceEnabled=null;jarvisPendingPrepMinutes=null;jarvisPendingCustomerNotice=null
       jarvisPendingShopOpen=null;jarvisPendingOfferId="";jarvisPendingOfferTitle="";jarvisPendingOfferActive=false;jarvisPendingCategoryId="";jarvisPendingCategoryName="";jarvisPendingCategoryActive=null;jarvisPendingVisibilityTable="";jarvisPendingVisibilityId="";jarvisPendingVisibilityName="";jarvisPendingVisibilityActive=null;jarvisPendingCatalogAction=null;jarvisPendingCounterSale=null;jarvisPendingDebtorEntry=null;jarvisPendingInventoryPurchase=null;jarvisPendingSupplierPayment=null
       jarvisReply="Theek hai bhai, action cancel kar diya. Kuch save nahi hua."
       jarvisStatus="JARVIS action cancelled"
       if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_action_cancelled")
      }
      confirmIntent->{
       val expectedConfirmAmounts=when{
        jarvisPendingDebtorEntry!=null->listOf(jarvisPendingDebtorEntry!!.optDouble("amount",Double.NaN))
        jarvisPendingInventoryPurchase!=null->listOf(jarvisPendingInventoryPurchase!!.optDouble("total_amount",Double.NaN),jarvisPendingInventoryPurchase!!.optDouble("paid_amount",Double.NaN))
        jarvisPendingSupplierPayment!=null->listOf(jarvisPendingSupplierPayment!!.optDouble("amount",Double.NaN))
        jarvisPendingCounterSale!=null->listOf(jarvisPendingCounterSale!!.optDouble("total",Double.NaN))
        jarvisPendingActionType=="payment_received"->listOf(jarvisPendingPaymentAmount.toDoubleOrNull()?:Double.NaN)
        jarvisPendingActionType=="cashbook"->listOf(jarvisCashbookAmount.replace(",","").toDoubleOrNull()?:Double.NaN)
        else->emptyList()
       }.filter{it.isFinite()&&it>0}
       if(spokenAmount!=null&&expectedConfirmAmounts.isNotEmpty()&&expectedConfirmAmounts.none{expected->kotlin.math.abs(spokenAmount-expected)<=0.009}){
        jarvisReply="Bhai, confirmation mein amount preview se match nahi hua. Preview ₹"+expectedConfirmAmounts.joinToString(" / "){String.format(Locale.US,"%.2f",it)}+" hai. Sahi amount ke saath dobara confirm karein; abhi koi entry save nahi hui."
        jarvisStatus="Confirmation amount mismatch • no write"
        message=jarvisReply
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_confirmation_amount_mismatch")
       }else if(jarvisPendingActionType=="shop_toggle"){
        val desired=jarvisPendingShopOpen
        if(desired==null){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisReply="Shop action invalid hai; kuch save nahi hua."}
        else{jarvisCashbookSaving=true;scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminPatch("store_shop_control","1",JSONObject().put("shop_open",desired).put("updated_at",java.time.Instant.now().toString()),ss);val rows=api.adminTable("store_shop_control","id,shop_open",ss,"&id=eq.1&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Shop setting read-back missing.");if(saved.optBoolean("shop_open")!=desired)throw IOException("Shop open/close value mismatch.")};shopOpen=desired;shopControl=JSONObject(shopControl.toString()).put("shop_open",desired);jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingShopOpen=null;jarvisReply="Ji, shop "+(if(desired)"OPEN" else "CLOSED")+" save aur verify ho gayi.";jarvisStatus="Shop control verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, shop status verify nahi hua: "+(e.message?:"error")+". Success confirm nahi kar raha.";jarvisStatus="Shop control failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="service_toggle"){
        val field=jarvisPendingServiceField;val desired=jarvisPendingServiceEnabled
        if(field !in setOf("delivery_orders_enabled","pickup_orders_enabled","busy_mode","schedule_enabled")||desired==null){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisReply="Order setting action invalid hai; kuch save nahi hua."}
        else{jarvisCashbookSaving=true;scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminPatch("store_shop_control","1",JSONObject().put(field,desired),ss);val rows=api.adminTable("store_shop_control","id,delivery_orders_enabled,pickup_orders_enabled,busy_mode,schedule_enabled",ss,"&id=eq.1&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Shop setting read-back missing.");if(saved.optBoolean(field)!=desired)throw IOException("Saved "+field+" value mismatch.")};when(field){"delivery_orders_enabled"->deliveryOrdersEnabled=desired;"pickup_orders_enabled"->pickupOrdersEnabled=desired;"schedule_enabled"->scheduleEnabled=desired;else->busyMode=desired};shopControl=JSONObject(shopControl.toString()).put(field,desired);jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingServiceField="";jarvisPendingServiceEnabled=null;val name=when(field){"delivery_orders_enabled"->"Home delivery";"pickup_orders_enabled"->"Pickup";"schedule_enabled"->"Scheduled orders";else->"Busy mode"};jarvisReply="Ji, "+name+" "+(if(desired)"ON" else "OFF")+" save aur verify ho gaya.";jarvisStatus="Order channel control verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, delivery/pickup setting verify nahi hui: "+(e.message?:"error")+". Success confirm nahi kar raha.";jarvisStatus="Order channel update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="prep_minutes"){
        val desired=jarvisPendingPrepMinutes
        if(desired==null||desired !in 0..120){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingPrepMinutes=null;jarvisReply="Preparation time invalid hai; koi setting save nahi hui."}
        else{jarvisCashbookSaving=true;scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminPatch("store_shop_control","1",JSONObject().put("extra_prep_minutes",desired).put("updated_at",java.time.Instant.now().toString()),ss);val rows=api.adminTable("store_shop_control","id,extra_prep_minutes",ss,"&id=eq.1&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Preparation setting read-back missing.");if(saved.optInt("extra_prep_minutes",-1)!=desired)throw IOException("Preparation minutes exact read-back mismatch.")};extraPrep=desired.toString();shopControl=JSONObject(shopControl.toString()).put("extra_prep_minutes",desired);jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingPrepMinutes=null;jarvisReply="Ji, extra preparation time "+desired+" minute save aur verify ho gaya.";jarvisStatus="Preparation time verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, preparation time verify nahi hua: "+(e.message?:"error")+". Success confirm nahi kar raha.";jarvisStatus="Preparation time update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="customer_notice"){
        val desired=jarvisPendingCustomerNotice
        if(desired==null||desired.length>300){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingCustomerNotice=null;jarvisReply="Customer notice invalid hai; kuch save nahi hua."}
        else{jarvisCashbookSaving=true;scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminPatch("store_shop_control","1",JSONObject().put("customer_notice",desired).put("updated_at",java.time.Instant.now().toString()),ss);val rows=api.adminTable("store_shop_control","id,customer_notice",ss,"&id=eq.1&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Customer notice read-back missing.");if(saved.optString("customer_notice")!=desired)throw IOException("Customer notice exact read-back mismatch.")};customerNotice=desired;shopControl=JSONObject(shopControl.toString()).put("customer_notice",desired);jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingCustomerNotice=null;jarvisReply=if(desired.isBlank())"Ji, customer notice clear kar diya aur database se verify ho gaya." else "Ji, customer notice save aur verify ho gaya: "+desired;jarvisStatus="Customer notice verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, customer notice save verify nahi hua: "+(e.message?:"error")+". Success confirm nahi kar raha; Settings mein check karein.";jarvisStatus="Customer notice update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="offer_toggle"){
        val id=jarvisPendingOfferId;val desired=jarvisPendingOfferActive;val title=jarvisPendingOfferTitle
        if(id.isBlank()){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisReply="Offer target missing hai; kuch save nahi hua."}
        else{jarvisCashbookSaving=true;scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){val result=api.adminRpc("admin_set_active_offer",ss,JSONObject().put("p_offer_id",id).put("p_is_active",desired));if(!result.optBoolean("ok")||result.optBoolean("is_active")!=desired)throw IOException("Offer RPC active state mismatch.");val rows=api.adminTable("store_offers","id,title,is_active",ss,"&id=eq.$id&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Offer read-back missing.");if(saved.optBoolean("is_active")!=desired)throw IOException("Offer active flag mismatch.");if(desired){val active=api.adminTable("store_offers","id,is_active",ss,"&is_active=eq.true&limit=3");if(active.length()!=1||active.optJSONObject(0)?.optString("id")!=id)throw IOException("Single-active-offer rule verification failed.")}};offers=offers.map{if(it.optString("id")==id)JSONObject(it.toString()).put("is_active",desired)else it};jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingOfferId="";jarvisPendingOfferTitle="";jarvisPendingOfferActive=false;jarvisReply="Ji, offer "+title+" "+(if(desired)"ACTIVE" else "INACTIVE")+" save aur verify ho gaya.";jarvisStatus="Offer control verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, offer update verify nahi hua: "+(e.message?:"error")+". Success confirm nahi kar raha.";jarvisStatus="Offer update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="review_status"||jarvisPendingActionType=="feedback_status"){
        val isReview=jarvisPendingActionType=="review_status"
        val id=if(isReview)jarvisPendingReviewId else jarvisPendingFeedbackStatusId
        val desired=if(isReview)jarvisPendingReviewStatus else jarvisPendingFeedbackStatus
        val customer=if(isReview)jarvisPendingReviewCustomer else jarvisPendingFeedbackStatusCustomer
        val table=if(isReview)"store_product_reviews" else "store_customer_feedback"
        val allowed=if(isReview)setOf("approved","rejected") else setOf("reviewed","resolved")
        val exists=if(isReview)reviews.any{it.optString("id")==id} else customerFeedback.any{it.optString("id")==id}
        if(!exists||desired !in allowed){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisReply="Bhai, target ya status ab valid nahi hai. Koi update nahi hua; section refresh karke dobara boliye.";jarvisStatus="Review/feedback target invalid • no action"}
        else{jarvisCashbookSaving=true;jarvisReply=customer+" ka status save aur verify kar raha hoon.";jarvisStatus="Review/feedback update saving…";scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){val updateBody=JSONObject().put("status",desired);if(!isReview)updateBody.put("updated_at",java.time.Instant.now().toString());api.adminPatch(table,id,updateBody,ss);val verify=api.adminTable(table,"id,status",ss,"&id=eq.$id&limit=1");val row=verify.optJSONObject(0)?:throw IOException("Exact record read-back missing.");if(row.optString("status")!=desired)throw IOException("Saved status did not match requested status.")};if(isReview)reviews=reviews.map{if(it.optString("id")==id)JSONObject(it.toString()).put("status",desired)else it}else customerFeedback=customerFeedback.map{if(it.optString("id")==id)JSONObject(it.toString()).put("status",desired)else it};tab=if(isReview)"Reviews" else "Feedback";jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingReviewId="";jarvisPendingReviewCustomer="";jarvisPendingReviewStatus="";jarvisPendingFeedbackStatusId="";jarvisPendingFeedbackStatusCustomer="";jarvisPendingFeedbackStatus="";jarvisReply="Ji, "+customer+" ka status "+desired+" save aur verify ho gaya.";jarvisStatus="Review/feedback update verified";message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_review_feedback_saved")}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, update verify nahi hua: "+(e.message?:"error")+". Section check karein; success confirm nahi kar raha.";jarvisStatus="Review/feedback update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingDebtorEntry!=null){
        val plan=jarvisPendingDebtorEntry!!
        jarvisCashbookSaving=true;jarvisStatus="Debtor ledger saving…"
        scope.launch{try{
         val ss=session?:throw IOException("Admin session missing.")
         val result=withContext(Dispatchers.IO){api.adminRpc("admin_add_debtor_ledger_entry",ss,JSONObject().put("p_client_request_id",plan.optString("client_request_id")).put("p_customer_name",plan.optString("customer_name")).put("p_customer_mobile",plan.optString("customer_mobile")).put("p_entry_type",plan.optString("entry_type")).put("p_amount",plan.optDouble("amount")).put("p_description",plan.optString("description")))}
         val id=result.optString("id");if(id.isBlank())throw IOException("Debtor RPC returned no entry ID.")
         val rows=withContext(Dispatchers.IO){api.adminTable("store_debtor_ledger","id,customer_name,customer_mobile,entry_type,amount,balance_after,description,cashbook_entry_id",ss,"&id=eq."+id+"&limit=1")}
         val saved=rows.optJSONObject(0)?:throw IOException("Debtor ledger exact read-back missing.")
         if(saved.optString("customer_mobile")!=plan.optString("customer_mobile")||saved.optString("entry_type")!=plan.optString("entry_type")||kotlin.math.abs(saved.optDouble("amount",Double.NaN)-plan.optDouble("amount"))>0.009||kotlin.math.abs(saved.optDouble("balance_after",Double.NaN)-result.optDouble("balance_after",Double.NaN))>0.009)throw IOException("Debtor ledger read-back mismatch.")
         if(plan.optString("entry_type")=="payment"){
          val cashbookId=saved.optString("cashbook_entry_id");if(cashbookId.isBlank()||cashbookId=="null")throw IOException("Debtor payment cashbook link missing.")
          val cashRows=withContext(Dispatchers.IO){api.adminTable("store_cashbook_entries","id,entry_type,category,amount,is_voided",ss,"&id=eq."+cashbookId+"&limit=1")}
          val cash=cashRows.optJSONObject(0)?:throw IOException("Debtor collection cashbook read-back missing.")
          if(cash.optString("entry_type")!="income"||cash.optString("category")!="Debtor collection"||cash.optBoolean("is_voided")||kotlin.math.abs(cash.optDouble("amount",Double.NaN)-plan.optDouble("amount"))>0.009)throw IOException("Debtor collection cashbook mismatch.")
         }
         jarvisPendingDebtorEntry=null;jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook"
         jarvisReply="Ji, "+saved.optString("customer_name")+" ki "+(if(saved.optString("entry_type")=="debit")"udhaar" else "payment")+" ₹"+String.format(Locale.US,"%.2f",saved.optDouble("amount"))+" save aur verify ho gayi. Ab total bakaya ₹"+String.format(Locale.US,"%.2f",saved.optDouble("balance_after"))+" hai."
         jarvisStatus="Debtor ledger saved • database verified";message=jarvisReply
         if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_debtor_saved")
        }catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, debtor entry verify nahi hui: "+(e.message?:"error")+". Same request ID se retry safe hai; pehle ledger check kar sakte hain.";jarvisStatus="Debtor entry unverified • safe retry";message=jarvisReply}
        finally{jarvisCashbookSaving=false}}
       }else if(jarvisPendingInventoryPurchase!=null){
        val plan=jarvisPendingInventoryPurchase!!
        jarvisCashbookSaving=true;jarvisStatus="Inventory purchase saving…"
        scope.launch{try{
         val ss=session?:throw IOException("Admin session missing.")
         val result=withContext(Dispatchers.IO){api.adminRpc("admin_record_inventory_purchase",ss,JSONObject().put("p_client_request_id",plan.optString("client_request_id")).put("p_supplier_name",plan.optString("supplier_name")).put("p_invoice_number",plan.optString("invoice_number").ifBlank{JSONObject.NULL}).put("p_purchase_date",plan.optString("purchase_date")).put("p_payment_method",plan.optString("payment_method")).put("p_paid_amount",plan.optDouble("paid_amount")).put("p_notes",plan.optString("notes").ifBlank{JSONObject.NULL}).put("p_items",plan.optJSONArray("items")?:JSONArray()))}
         val id=result.optString("id");if(id.isBlank())throw IOException("Inventory purchase RPC returned no ID.")
         val rows=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchases","id,supplier_name,invoice_number,purchase_date,total_amount,paid_amount,pending_amount,payment_method,cashbook_entry_id",ss,"&id=eq."+id+"&limit=1")}
         val saved=rows.optJSONObject(0)?:throw IOException("Purchase header read-back missing.")
         if(saved.optString("supplier_name")!=plan.optString("supplier_name")||kotlin.math.abs(saved.optDouble("total_amount",Double.NaN)-plan.optDouble("total_amount"))>0.02||kotlin.math.abs(saved.optDouble("paid_amount",Double.NaN)-plan.optDouble("paid_amount"))>0.02||saved.optString("payment_method")!=plan.optString("payment_method"))throw IOException("Purchase header read-back mismatch.")
         val itemRows=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchase_items","id,purchase_id,product_id,quantity,unit_cost,line_total",ss,"&purchase_id=eq."+id+"&limit=100")}
         val expectedItems=plan.optJSONArray("items")?:JSONArray();if(itemRows.length()!=expectedItems.length())throw IOException("Purchase item count mismatch.")
         for(i in 0 until expectedItems.length()){
          val expected=expectedItems.optJSONObject(i)?:continue
          val actual=(0 until itemRows.length()).mapNotNull{itemRows.optJSONObject(it)}.firstOrNull{it.optString("product_id")==expected.optString("product_id")}?:throw IOException("Purchased product line read-back missing.")
          if(kotlin.math.abs(actual.optDouble("quantity",Double.NaN)-expected.optDouble("quantity"))>0.0001||kotlin.math.abs(actual.optDouble("unit_cost",Double.NaN)-expected.optDouble("unit_cost"))>0.009)throw IOException("Purchase item quantity/cost mismatch.")
          val productRows=withContext(Dispatchers.IO){api.adminTable("store_products","id,stock_qty,purchase_cost",ss,"&id=eq."+expected.optString("product_id")+"&limit=1")}
          val product=productRows.optJSONObject(0)?:throw IOException("Updated stock row missing.")
          val stockExpected=expected.optDouble("stock_before")+expected.optDouble("quantity")
          if(kotlin.math.abs(product.optDouble("stock_qty",Double.NaN)-stockExpected)>0.0001||kotlin.math.abs(product.optDouble("purchase_cost",Double.NaN)-expected.optDouble("unit_cost"))>0.009)throw IOException("Inventory stock/cost update read-back mismatch.")
         }
         jarvisPendingInventoryPurchase=null;jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";tab="Inventory"
         jarvisReply="Ji, supplier "+saved.optString("supplier_name")+" ka purchase ₹"+String.format(Locale.US,"%.2f",saved.optDouble("total_amount"))+" save ho gaya. Paid ₹"+String.format(Locale.US,"%.2f",saved.optDouble("paid_amount"))+", pending ₹"+String.format(Locale.US,"%.2f",saved.optDouble("pending_amount"))+". Stock aur cashbook bhi verify ho gaye."
         jarvisStatus="Inventory purchase saved • stock verified";message=jarvisReply;loadAll(ss)
         if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_purchase_saved")
        }catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, inventory purchase verify nahi hua: "+(e.message?:"error")+". Same request ID se retry safe hai; pehle Inventory aur Cashbook check karein.";jarvisStatus="Purchase unverified • safe retry";message=jarvisReply}
        finally{jarvisCashbookSaving=false}}
       }else if(jarvisPendingSupplierPayment!=null){
        val plan=jarvisPendingSupplierPayment!!
        jarvisCashbookSaving=true;jarvisStatus="Supplier payment settling…"
        scope.launch{try{
         val ss=session?:throw IOException("Admin session missing.")
         val result=withContext(Dispatchers.IO){api.adminRpc("admin_settle_supplier_purchase",ss,JSONObject().put("p_client_request_id",plan.optString("client_request_id")).put("p_purchase_id",plan.optString("purchase_id")).put("p_amount",plan.optDouble("amount")).put("p_payment_method",plan.optString("payment_method")).put("p_notes",plan.optString("notes").ifBlank{JSONObject.NULL}))}
         val purchaseId=result.optString("purchase_id");val paymentId=result.optString("payment_id")
         if(purchaseId!=plan.optString("purchase_id")||paymentId.isBlank())throw IOException("Supplier payment RPC returned invalid IDs.")
         val rows=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchases","id,supplier_name,invoice_number,total_amount,paid_amount,pending_amount",ss,"&id=eq."+purchaseId+"&limit=1")}
         val saved=rows.optJSONObject(0)?:throw IOException("Supplier purchase read-back missing.")
         if(kotlin.math.abs(saved.optDouble("paid_amount",Double.NaN)-result.optDouble("paid_amount",Double.NaN))>0.009||kotlin.math.abs(saved.optDouble("pending_amount",Double.NaN)-result.optDouble("pending_amount",Double.NaN))>0.009||kotlin.math.abs(saved.optDouble("paid_amount")-plan.optDouble("paid_before")-plan.optDouble("amount"))>0.009)throw IOException("Supplier outstanding balance mismatch.")
         val paymentRows=withContext(Dispatchers.IO){api.adminTable("store_supplier_payment_transactions","id,purchase_id,amount,payment_method,cashbook_entry_id",ss,"&id=eq."+paymentId+"&limit=1")}
         val payment=paymentRows.optJSONObject(0)?:throw IOException("Supplier payment transaction read-back missing.")
         if(payment.optString("purchase_id")!=purchaseId||kotlin.math.abs(payment.optDouble("amount",Double.NaN)-plan.optDouble("amount"))>0.009||payment.optString("payment_method")!=plan.optString("payment_method"))throw IOException("Supplier payment transaction mismatch.")
         val cashId=payment.optString("cashbook_entry_id")
         if(cashId.isBlank())throw IOException("Supplier payment Cashbook link missing.")
         val cashRows=withContext(Dispatchers.IO){api.adminTable("store_cashbook_entries","id,entry_type,category,amount",ss,"&id=eq."+cashId+"&limit=1")}
         val cash=cashRows.optJSONObject(0)?:throw IOException("Supplier payment Cashbook read-back missing.")
         if(cash.optString("entry_type")!="expense"||cash.optString("category")!="Supplier payment"||kotlin.math.abs(cash.optDouble("amount",Double.NaN)-plan.optDouble("amount"))>0.009)throw IOException("Supplier payment Cashbook entry mismatch.")
         jarvisPendingSupplierPayment=null;jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";tab="Inventory"
         jarvisReply="Ji, "+saved.optString("supplier_name")+" ko ₹"+String.format(Locale.US,"%.2f",plan.optDouble("amount"))+" payment save aur verify ho gayi. Ab supplier ka pending ₹"+String.format(Locale.US,"%.2f",saved.optDouble("pending_amount"))+" hai. Cashbook bhi verify ho gaya."
         jarvisStatus="Supplier payment settled • database verified";message=jarvisReply;loadAll(ss)
         if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_supplier_payment_saved")
        }catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, supplier payment verify nahi hui: "+(e.message?:"error")+". Same request ID se retry safe hai; pehle Inventory/Cashbook check karein.";jarvisStatus="Supplier payment unverified • safe retry";message=jarvisReply}
        finally{jarvisCashbookSaving=false}}
       }else if(jarvisPendingCounterSale!=null){
        val plan=jarvisPendingCounterSale!!
        jarvisCashbookSaving=true
        jarvisStatus="Counter bill saving…"
        scope.launch{try{
         val ss=session?:throw IOException("Admin session missing.")
         val result=withContext(Dispatchers.IO){
          api.createCounterSale(plan.optString("client_bill_id"),plan.optString("customer_name"),plan.optString("customer_mobile"),plan.optString("payment_method"),plan.optString("payment_status"),plan.optString("notes"),plan.optJSONArray("items")?:JSONArray(),0.0,ss)
         }
         val saleId=result.optString("id")
         if(saleId.isBlank())throw IOException("Counter RPC ne exact sale ID return nahi ki.")
         val rows=withContext(Dispatchers.IO){api.adminTable("store_counter_sales","id,counter_number,total,subtotal,payment_status,payment_method,customer_name",ss,"&id=eq."+saleId+"&limit=1")}
         val saved=rows.optJSONObject(0)?:throw IOException("Counter bill exact read-back missing.")
         val expected=plan.optDouble("total")
         if(saved.optString("id")!=saleId||kotlin.math.abs(saved.optDouble("total",Double.NaN)-expected)>0.02||saved.optString("payment_status")!=plan.optString("payment_status")||saved.optString("payment_method")!=plan.optString("payment_method"))throw IOException("Counter bill total/payment read-back mismatch.")
         if(plan.optString("payment_status")=="pending"){
          val debtorRows=withContext(Dispatchers.IO){api.adminTable("store_debtor_ledger","id,counter_sale_id,customer_mobile,entry_type,amount",ss,"&counter_sale_id=eq."+saleId+"&limit=1")}
          val debtor=debtorRows.optJSONObject(0)?:throw IOException("Pending Counter bill ka Debtor Ledger link missing.")
          if(debtor.optString("customer_mobile")!=plan.optString("customer_mobile").filter(Char::isDigit)||debtor.optString("entry_type")!="debit"||kotlin.math.abs(debtor.optDouble("amount",Double.NaN)-saved.optDouble("subtotal",Double.NaN))>0.009)throw IOException("Counter debtor ledger link mismatch.")
         }
         jarvisPendingCounterSale=null
         jarvisAwaitingConfirmation=false
         jarvisPendingActionType="cashbook"
         tab="Counter"
         jarvisReply="Ho gaya bhai. Counter bill #"+saved.optString("counter_number")+" ₹"+String.format(Locale.US,"%.2f",saved.optDouble("total"))+" save aur verify ho gaya. Stock bhi database RPC se update hua."
         jarvisStatus="Counter bill saved • database verified"
         message=jarvisReply
         loadAll(ss)
         if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_counter_saved")
        }catch(e:Exception){
         jarvisAwaitingConfirmation=true
         jarvisReply="Bhai, counter bill ka result verify nahi hua: "+(e.message?:"unknown error")+". Same bill ID ke saath confirm dobara kar sakte hain; duplicate sale nahi banegi."
         jarvisStatus="Counter bill unverified • retry safely"
         message=jarvisReply
         if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_counter_failed")
        }finally{jarvisCashbookSaving=false}}
       }else if(jarvisPendingCatalogAction!=null){
        val plan=jarvisPendingCatalogAction!!
        val kind=plan.optString("kind");val table=plan.optString("table");val id=plan.optString("target_id");val body=plan.optJSONObject("body")?:JSONObject()
        jarvisCashbookSaving=true;jarvisStatus="Catalog action saving…"
        scope.launch{try{
         val ss=session?:throw IOException("Admin session missing.")
         val savedName=withContext(Dispatchers.IO){when(kind){
          "product_create","category_create"->{api.adminInsert(table,body,ss);val field=plan.optString("lookup_field");val value=plan.optString("lookup_value");val rows=api.adminTable(table,"*",ss,"&"+field+"=eq."+java.net.URLEncoder.encode(value,"UTF-8")+"&limit=1");val row=rows.optJSONObject(0)?:throw IOException("Inserted row read-back missing.");if(row.optString(field)!=value)throw IOException("Inserted row verification mismatch.");row.optString("name_en").ifBlank{row.optString("name_hi")}}
          "banner_create"->{api.adminInsert(table,body,ss);val rows=api.adminTable("store_banners","*",ss,"&title=eq."+java.net.URLEncoder.encode(plan.optString("lookup_value"),"UTF-8")+"&limit=1");val row=rows.optJSONObject(0)?:throw IOException("Inserted banner read-back missing.");if(row.optString("title")!=plan.optString("lookup_value")||row.optString("image_url")!=body.optString("image_url")||row.optString("placement")!=body.optString("placement"))throw IOException("Banner create exact read-back mismatch.");row.optString("title")}
          "product_update","product_archive","category_update","category_archive","banner_update","banner_archive"->{if(id.isBlank()||table !in setOf("store_products","store_categories","store_banners"))throw IOException("Exact target missing.");api.adminPatch(table,id,body,ss);val rows=api.adminTable(table,"*",ss,"&id=eq."+id+"&limit=1");val row=rows.optJSONObject(0)?:throw IOException("Updated row read-back missing.");val keys=body.keys();while(keys.hasNext()){val key=keys.next();val expected=body.opt(key);if(expected is Number&&kotlin.math.abs(row.optDouble(key,Double.NaN)-expected.toDouble())>0.0001)throw IOException("Saved "+key+" mismatch.");if(expected is Boolean&&row.optBoolean(key)!=expected)throw IOException("Saved "+key+" mismatch.");if(expected is String&&row.optString(key)!=expected)throw IOException("Saved "+key+" mismatch.")};if(table=="store_banners")row.optString("title") else row.optString("name_en").ifBlank{row.optString("name_hi")}}

          "offer_create"->{val args=JSONObject().put("p_client_request_id",plan.optString("client_request_id")).put("p_title",plan.optString("title")).put("p_description",plan.optString("description").ifBlank{JSONObject.NULL}).put("p_code",plan.optString("code").ifBlank{JSONObject.NULL}).put("p_starts_at",plan.optString("starts_at").ifBlank{JSONObject.NULL}).put("p_ends_at",plan.optString("ends_at").ifBlank{JSONObject.NULL}).put("p_minimum_order",plan.optDouble("minimum_order")).put("p_offer_kind",plan.optString("offer_kind")).put("p_reward_product_id",plan.optString("reward_product_id")).put("p_reward_price",plan.optDouble("reward_price")).put("p_is_first_order_only",plan.optBoolean("is_first_order_only"));val result=api.adminRpc("admin_create_replace_active_offer",ss,args);val id=result.optString("offer_id");if(!result.optBoolean("ok")||id.isBlank())throw IOException("Offer RPC returned no verified ID.");val rows=api.adminTable("store_offers","*",ss,"&id=eq."+id+"&limit=1");val row=rows.optJSONObject(0)?:throw IOException("Offer read-back missing.");if(row.optString("title")!=plan.optString("title")||!row.optBoolean("is_active")||row.optString("offer_kind")!=plan.optString("offer_kind")||row.optString("reward_product_id")!=plan.optString("reward_product_id")||kotlin.math.abs(row.optDouble("minimum_order",Double.NaN)-plan.optDouble("minimum_order"))>0.009||kotlin.math.abs(row.optDouble("reward_price",Double.NaN)-plan.optDouble("reward_price"))>0.009)throw IOException("Offer exact read-back mismatch.");val active=api.adminTable("store_offers","id,is_active",ss,"&is_active=eq.true&limit=3");if(active.length()!=1||active.optJSONObject(0)?.optString("id")!=id)throw IOException("Single-active-offer rule verification failed.");row.optString("title")}

          "festival_save"->{val cid=plan.optString("campaign_id").takeUnless{it=="null"}.orEmpty();val a=plan.optJSONArray("product_ids")?:JSONArray();val ids=(0 until a.length()).map{a.optString(it)};val result=api.saveFestivalCampaign(ss,cid,plan.optString("title"),plan.optString("subtitle"),plan.optString("image_url"),plan.optString("start_date"),plan.optString("end_date"),plan.optBoolean("is_active",true),plan.optInt("sort_order"),ids);val savedId=result.optString("campaign_id").takeUnless{it=="null"}.orEmpty().ifBlank{cid};if(savedId.isBlank()&&!result.optBoolean("ok"))throw IOException("Festival RPC save not confirmed.");val rows=api.adminFestivalCampaigns(ss);val row=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.firstOrNull{(savedId.isNotBlank()&&it.optString("id")==savedId)||it.optString("title")==plan.optString("title")}?:throw IOException("Festival read-back missing.");if(row.optString("title")!=plan.optString("title"))throw IOException("Festival title mismatch.");row.optString("title")}
          else->throw IOException("Unsupported catalog action.")
         }}
         jarvisPendingCatalogAction=null;jarvisPendingCounterSale=null;jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";tab=when(table){"store_products"->"Products";"store_categories"->"Categories";"store_banners"->"Banners";"store_offers"->"Offers";else->"Festivals"};jarvisReply="Ho gaya bhai. "+savedName+" ka action save aur database read-back se verify ho gaya.";jarvisStatus="Catalog action verified";message=jarvisReply;loadAll(ss);if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_catalog_saved")
        }catch(e:Exception){jarvisPendingCatalogAction=null;jarvisPendingCounterSale=null;jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisReply="Bhai, catalog action verify nahi hua: "+(e.message?:"unknown error")+". Main ise successful nahi bata raha; section refresh karke check karein.";jarvisStatus="Catalog action failed or unverified";message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_catalog_failed")}finally{jarvisCashbookSaving=false}}
       }else if(jarvisPendingActionType=="catalog_visibility"){
        val table=jarvisPendingVisibilityTable;val id=jarvisPendingVisibilityId;val name=jarvisPendingVisibilityName;val desired=jarvisPendingVisibilityActive
        val source=when(table){"store_products"->products;"store_banners"->banners;"store_festival_campaigns"->festivalRows;else->emptyList()};val target=source.firstOrNull{it.optString("id")==id};val field=if(table=="store_products")"is_available" else "is_active"
        if(target==null||id.isBlank()||desired==null){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingVisibilityTable="";jarvisPendingVisibilityId="";jarvisPendingVisibilityName="";jarvisPendingVisibilityActive=null;jarvisPendingCatalogAction=null;jarvisPendingCounterSale=null;jarvisReply="Bhai, product/banner target ab available nahi hai. Koi update nahi hua; section refresh karein.";jarvisStatus="Visibility target missing • no action"}
        else{jarvisCashbookSaving=true;scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminPatch(table,id,JSONObject().put(field,desired),ss);val rows=api.adminTable(table,"id,$field",ss,"&id=eq.$id&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Exact visibility read-back missing.");if(saved.optString("id")!=id||saved.optBoolean(field,!desired)!=desired)throw IOException("Visibility flag exact read-back mismatch.")};when(table){"store_products"->products=products.map{if(it.optString("id")==id)JSONObject(it.toString()).put("is_available",desired)else it};"store_banners"->banners=banners.map{if(it.optString("id")==id)JSONObject(it.toString()).put("is_active",desired)else it};"store_festival_campaigns"->festivalRows=festivalRows.map{if(it.optString("id")==id)JSONObject(it.toString()).put("is_active",desired)else it}};jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingVisibilityTable="";jarvisPendingVisibilityId="";jarvisPendingVisibilityName="";jarvisPendingVisibilityActive=null;jarvisPendingCatalogAction=null;jarvisPendingCounterSale=null;tab=when(table){"store_products"->"Products";"store_banners"->"Banners";else->"Festivals"};jarvisReply="Ji, "+(if(table=="store_products")"product " else "banner ")+name+" "+(if(desired)"SHOW" else "HIDE")+" ho gaya. Database read-back verify ho gaya.";jarvisStatus="Catalog visibility verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, "+name+" ka visibility update verify nahi hua: "+(e.message?:"error")+". Success confirm nahi kar raha.";jarvisStatus="Catalog visibility failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="category_visibility"){
        val id=jarvisPendingCategoryId;val name=jarvisPendingCategoryName;val desired=jarvisPendingCategoryActive
        val target=categories.firstOrNull{it.optString("id")==id}
        if(target==null||id.isBlank()||desired==null){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingCategoryId="";jarvisPendingCategoryName="";jarvisPendingCategoryActive=null;jarvisReply="Bhai, category target ab available nahi hai. Koi update nahi hua; Categories refresh karein.";jarvisStatus="Category target missing • no action"}
        else if(target.optBoolean("is_active",true)==desired){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingCategoryId="";jarvisPendingCategoryName="";jarvisPendingCategoryActive=null;jarvisReply="Category "+name+" pehle hi requested status mein hai. Koi duplicate update nahi kiya.";jarvisStatus="Category already in requested state"}
        else{jarvisCashbookSaving=true;jarvisReply="Category "+name+" ka visibility status save aur verify kar raha hoon.";jarvisStatus="Category visibility saving…";scope.launch{try{val ss=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminPatch("store_categories",id,JSONObject().put("is_active",desired),ss);val rows=api.adminTable("store_categories","id,name_en,name_hi,is_active",ss,"&id=eq.$id&limit=1");val saved=rows.optJSONObject(0)?:throw IOException("Exact category read-back missing.");if(saved.optString("id")!=id||saved.optBoolean("is_active",!desired)!=desired)throw IOException("Category visibility exact read-back mismatch.")};categories=categories.map{if(it.optString("id")==id)JSONObject(it.toString()).put("is_active",desired)else it};tab="Categories";jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingCategoryId="";jarvisPendingCategoryName="";jarvisPendingCategoryActive=null;jarvisReply="Ji, category "+name+" "+(if(desired)"SHOW" else "HIDE")+" ho gayi. Database se verify bhi ho gaya.";jarvisStatus="Category visibility verified";message=jarvisReply;loadAll(ss)}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, category visibility verify nahi hui: "+(e.message?:"error")+". Success confirm nahi kar raha; Categories section check karein.";jarvisStatus="Category update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="complaint_status"){
        val id=jarvisPendingComplaintId;val number=jarvisPendingComplaintNumber;val desired=jarvisPendingComplaintStatus;val target=complaints.firstOrNull{it.optString("id")==id}
        if(target==null||target.optString("status").lowercase(Locale.ROOT) in setOf("resolved","rejected")){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingComplaintId="";jarvisPendingComplaintNumber="";jarvisPendingComplaintStatus="";jarvisReply="Bhai, complaint target missing ya already closed hai. Koi update nahi kiya; Complaints refresh karein.";jarvisStatus="Complaint target changed • no action"}
        else{jarvisCashbookSaving=true;jarvisReply="Complaint #"+number+" update karke database se verify kar raha hoon.";jarvisStatus="Complaint status saving…";scope.launch{try{val active=session?:throw IOException("Admin session missing.");withContext(Dispatchers.IO){api.adminUpdateComplaint(id,desired,target.optString("admin_note"),active)};val refreshed=withContext(Dispatchers.IO){api.adminComplaints(active)};val saved=(0 until refreshed.length()).mapNotNull{refreshed.optJSONObject(it)}.firstOrNull{it.optString("id")==id};if(saved==null||saved.optString("status")!=desired)throw IOException("Complaint status exact read-back se verify nahi hua.");complaints=(0 until refreshed.length()).mapNotNull{refreshed.optJSONObject(it)};tab="Complaints";jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingComplaintId="";jarvisPendingComplaintNumber="";jarvisPendingComplaintStatus="";jarvisReply="Ji, complaint #"+number+" ka status "+desired.replace("_"," ")+" save aur verify ho gaya.";jarvisStatus="Complaint update verified";message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_complaint_saved")}catch(e:Exception){jarvisAwaitingConfirmation=true;jarvisReply="Bhai, complaint #"+number+" ka update verify nahi hua: "+(e.message?:"error")+". Complaints section check karein; abhi success confirm nahi kar raha.";jarvisStatus="Complaint update failed • verify manually";message=jarvisReply}finally{jarvisCashbookSaving=false}}}
       }else if(jarvisPendingActionType=="feedback_reply"){
        jarvisAwaitingConfirmation=false
        saveJarvisFeedbackReply(jarvisPendingFeedbackId,jarvisPendingFeedbackReply,jarvisPendingFeedbackCustomer)
       }else if(jarvisPendingActionType=="product_update"){
        val target=products.firstOrNull{it.optString("id")==jarvisPendingProductId}
        if(target==null){
         jarvisAwaitingConfirmation=false
         jarvisPendingActionType="cashbook";jarvisPendingProductId="";jarvisPendingProductName="";jarvisPendingProductField="";jarvisPendingProductValue=""
         jarvisReply="Bhai, product ab loaded list mein nahi mila. Koi update nahi hua; Products refresh karke dobara boliye."
         jarvisStatus="Product target missing • no action performed"
        }else{
         val field=jarvisPendingProductField
         val value=jarvisPendingProductValue
         val name=jarvisPendingProductName
         jarvisAwaitingConfirmation=false
         jarvisPendingActionType="cashbook";jarvisPendingProductId="";jarvisPendingProductName="";jarvisPendingProductField="";jarvisPendingProductValue=""
         saveJarvisProductChange(target,field,value,name)
        }
       }else if(jarvisPendingActionType=="payment_received"){
        val target=orders.firstOrNull{it.optString("id")==jarvisPendingPaymentOrderId}
        if(target==null||target.optString("payment_status").equals("paid",true)){jarvisAwaitingConfirmation=false;jarvisPendingActionType="cashbook";jarvisPendingPaymentOrderId="";jarvisPendingPaymentOrderNumber="";jarvisPendingPaymentAmount="";jarvisReply="Bhai, order missing hai ya payment pehle se paid hai. Koi duplicate update nahi kiya; Orders refresh karein.";jarvisStatus="Payment target changed • no action performed"}
        else{val id=jarvisPendingPaymentOrderId;val no=jarvisPendingPaymentOrderNumber;val amount=jarvisPendingPaymentAmount;saveJarvisPaymentReceived(id,no,amount)}
       }else if(jarvisPendingActionType=="order_status"){
        val targetOrder=orders.firstOrNull{it.optString("id")==jarvisPendingOrderId}
        if(targetOrder==null){
         jarvisAwaitingConfirmation=false
         jarvisPendingOrderId="";jarvisPendingOrderNumber="";jarvisPendingOrderStatus="";jarvisPendingActionType="cashbook"
         jarvisReply="Bhai, order ab loaded list mein nahi mila. Koi status change nahi hua; Orders refresh karke dobara check karein."
         jarvisStatus="Order target missing • no action performed"
         if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_order_missing")
        }else{
         jarvisAwaitingConfirmation=false
         val targetStatus=jarvisPendingOrderStatus
         jarvisPendingOrderId="";jarvisPendingOrderNumber="";jarvisPendingOrderStatus="";jarvisPendingActionType="cashbook"
         jarvisRunOrderAction?.invoke(targetOrder,targetStatus)
        }
       }else if(jarvisPendingActionType=="cashbook"&&spokenAmount!=null&&kotlin.math.abs(spokenAmount-(jarvisCashbookAmount.replace(",","").toDoubleOrNull()?:0.0))>0.005){
        jarvisReply="Bhai, confirmation mein amount alag sunai diya. Preview ₹"+jarvisCashbookAmount+" hai. Sahi amount bolkar confirm karein."
        jarvisStatus="Confirmation amount mismatch"
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_amount_mismatch")
       }else{
        jarvisAwaitingConfirmation=false
        saveJarvisCashbookEntry(jarvisCashbookAmount,jarvisCashbookDescription,jarvisCashbookEntryType)
       }
      }
      else->{
       jarvisReply=when(jarvisPendingActionType){"feedback_reply"->"Bhai, "+jarvisPendingFeedbackCustomer+" ke feedback ka reply pending hai. Sirf 'haan confirm' ya 'cancel' boliye.";"product_update"->"Bhai, "+jarvisPendingProductName+" ka "+(if(jarvisPendingProductField=="price")"rate" else "stock")+" update pending hai. Sirf 'haan confirm' ya 'cancel' boliye."; "order_status"->"Bhai, order #"+jarvisPendingOrderNumber+" ka status update pending hai. Sirf 'haan confirm' ya 'cancel' boliye.";"payment_received"->"Bhai, order #"+jarvisPendingPaymentOrderNumber+" (₹"+jarvisPendingPaymentAmount+") ka payment PAID mark karna pending hai. Confirm tabhi karein jab paise sach mein receive hue hon.";"shop_toggle"->"Bhai, shop "+(if(jarvisPendingShopOpen==true)"OPEN" else "CLOSED")+" karna pending hai. Ek baar haan confirm ya cancel boliye.";"prep_minutes"->"Bhai, extra preparation time "+(jarvisPendingPrepMinutes?.toString()?: "invalid")+" minute set karna pending hai. Sirf haan confirm ya cancel boliye.";"offer_toggle"->"Bhai, offer "+jarvisPendingOfferTitle+" ka status update pending hai. Ek baar haan confirm ya cancel boliye.";"category_visibility"->"Bhai, category "+jarvisPendingCategoryName+" ko "+(if(jarvisPendingCategoryActive==true)"SHOW" else "HIDE")+" karna pending hai. Sirf haan confirm ya cancel boliye.";"catalog_visibility"->"Bhai, "+jarvisPendingVisibilityName+" ko "+(if(jarvisPendingVisibilityActive==true)"SHOW" else "HIDE")+" karna pending hai. Sirf haan confirm ya cancel boliye.";"service_toggle"->"Bhai, "+(when(jarvisPendingServiceField){"delivery_orders_enabled"->"Home delivery";"pickup_orders_enabled"->"Pickup";"schedule_enabled"->"Scheduled orders";else->"Busy mode"})+" ko "+(if(jarvisPendingServiceEnabled==true)"ON" else "OFF")+" karna pending hai. Sirf haan confirm ya cancel boliye.";"complaint_status"->"Bhai, complaint #"+jarvisPendingComplaintNumber+" ko "+jarvisPendingComplaintStatus.replace("_"," ")+" karna pending hai. Sirf haan confirm ya cancel boliye.";"review_status"->"Bhai, "+jarvisPendingReviewCustomer+" ka review "+jarvisPendingReviewStatus+" karna pending hai. Sirf haan confirm ya cancel boliye.";"feedback_status"->"Bhai, "+jarvisPendingFeedbackStatusCustomer+" ka feedback "+jarvisPendingFeedbackStatus+" mark karna pending hai. Sirf haan confirm ya cancel boliye.";"customer_notice"->"Bhai, customer notice update pending hai. Sirf haan confirm ya cancel boliye.";"debtor_entry"->"Bhai, "+jarvisPendingDebtorEntry?.optString("customer_name")+" ka debtor ledger entry confirm karna pending hai.";"inventory_purchase"->"Bhai, "+jarvisPendingInventoryPurchase?.optString("supplier_name")+" ka inventory purchase confirm karna pending hai.";"supplier_payment"->"Bhai, "+jarvisPendingSupplierPayment?.optString("supplier_name")+" ko ₹"+jarvisPendingSupplierPayment?.optDouble("amount")+" supplier payment confirm karna pending hai.";"counter_sale"->"Bhai, ₹"+jarvisPendingCounterSale?.optDouble("total")+" ka Counter bill confirm karna pending hai. Confirm ya cancel boliye.";else->"Bhai, ₹"+jarvisCashbookAmount+" "+jarvisCashbookDescription+" ki entry pending hai. Sirf 'haan confirm' ya 'cancel' boliye."}
       jarvisStatus="Waiting for one final confirmation"
       if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_wait_confirm")
      }
     }
    }else{
     val activeSession=session
     if(activeSession==null){
      jarvisReply="SHAHRUKH BHAI, pehle Admin login karein. Koi action nahi hua."
      jarvisStatus="Admin login required"
      if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_login_required")
     }else{
      try{
       val interpreted=withContext(Dispatchers.IO){api.jarvisInterpret(jarvisTranscript,activeSession)}
       val intent=interpreted.optString("intent")
       val prepCommand=spoken.contains("prep")||spoken.contains("preparation")||spoken.contains("taiyari")||spoken.contains("तैयारी")||spoken.contains("extra time")||spoken.contains("order preparation")
       val prepAmount=Regex("([0-9]{1,3})\\s*(?:minute|minutes|min|मिनट)").find(spoken)?.groupValues?.get(1)?.toIntOrNull()
       val noticeCommand=spoken.contains("customer notice")||spoken.contains("notice set")||spoken.contains("notice update")||spoken.contains("notice change")||spoken.contains("notice laga")||spoken.contains("notice hata")||spoken.contains("notice clear")||spoken.contains("notice remove")
       if(noticeCommand){
        val clearNotice=listOf("notice hata","notice clear","notice remove","notice band","notice delete").any{spoken.contains(it)}
        val noticeMarker=if(spoken.contains("customer notice"))Regex("(?i)customer\\s+notice").find(jarvisTranscript)?.value?:"customer notice" else Regex("(?i)notice").find(jarvisTranscript)?.value?:"notice"
        var noticeText=jarvisTranscript.substringAfter(noticeMarker,"").trim().trimStart(':','-',' ')
        noticeText=noticeText.replace(Regex("(?i)^(?:set|update|change|laga|lagao|laga\\s+do|set\\s+karo|update\\s+karo|kar\\s+do)\\b\\s*"),"").trim().trim('"','“','”')
        if(clearNotice)noticeText=""
        if(!clearNotice&&noticeText.length<3){jarvisReply="Bhai, customer notice ka poora exact message boliye. Example: customer notice set karo, aaj dukaan 5 baje band hogi.";message=jarvisReply;jarvisStatus="Customer notice text required • no change"}
        else if(noticeText.length>300){jarvisReply="Bhai, customer notice 300 characters se chhota rakhein. Abhi "+noticeText.length+" characters hain; kuch save nahi hua.";message=jarvisReply;jarvisStatus="Customer notice too long • no change"}
        else{jarvisPendingActionType="customer_notice";jarvisPendingCustomerNotice=noticeText;jarvisAwaitingConfirmation=true;showJarvisCashbookConfirm=false;jarvisReply=if(noticeText.isBlank())"Bhai, customer notice clear karna hai? Customer ko current notice nahi dikhega. Ek baar haan confirm boliye." else "Bhai, customer notice ye set karna hai: "+noticeText+". Customer website par ye message dikhega. Ek baar haan confirm boliye; cancel par kuch save nahi hoga.";message=jarvisReply;jarvisStatus="Customer notice preview • one final confirmation required"}
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_notice_preview")
       }else if(prepCommand&&prepAmount!=null){
        val current=extraPrep.toIntOrNull()?:0
        val desired=when{listOf("badha","badhā","increase","add","zyada","ज्यादा","बढ़ा").any{spoken.contains(it)}->current+prepAmount;listOf("ghata","kam","decrease","reduce","कम","घटा").any{spoken.contains(it)}->current-prepAmount;else->prepAmount}
        if(desired !in 0..120){jarvisReply="Bhai, extra preparation time 0 se 120 minute ke beech hona chahiye. Current value "+current+" minute hai; koi change nahi hua.";message=jarvisReply;jarvisStatus="Preparation time out of range • no change"}
        else{jarvisPendingActionType="prep_minutes";jarvisPendingPrepMinutes=desired;jarvisAwaitingConfirmation=true;showJarvisCashbookConfirm=false;jarvisReply="Bhai, extra preparation time "+current+" se "+desired+" minute karna hai? Ek baar 'haan confirm' boliye. Cancel bolenge to kuch save nahi hoga.";message=jarvisReply;jarvisStatus="Preparation time preview • one final confirmation required"}
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_prep_preview")
       }else if(intent=="cashbook_entry"){
        val amount=interpreted.optDouble("amount",0.0)
        val entryType=interpreted.optString("entry_type")
        val description=interpreted.optString("description").trim()
        val needs=interpreted.optBoolean("needs_clarification")||amount<=0.0||entryType !in setOf("income","expense")||description.isBlank()
        if(needs){
         jarvisReply=interpreted.optString("clarification").ifBlank{"Bhai, amount, kharcha ya income, aur kis cheez ki entry hai ye clear kar dein."}
         message=jarvisReply
         jarvisStatus="Cashbook details clarification required"
        }else{
         jarvisPendingActionType="cashbook"
         jarvisCashbookAmount=String.format(Locale.US,"%.2f",amount)
         jarvisCashbookDescription=description
         jarvisCashbookEntryType=entryType
         jarvisCashbookPendingAmount=jarvisCashbookAmount
         jarvisCashbookPendingDescription=description
         jarvisAwaitingConfirmation=true
         showJarvisCashbookConfirm=false
         jarvisReply="Bhai, ₹"+jarvisCashbookAmount+" "+(if(entryType=="income")"income" else "expense")+" • "+description+". Kya ye sahi hai? Sirf ek baar 'haan confirm' boliye."
         message=jarvisReply
         jarvisStatus="One final voice confirmation required"
        }
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_preview")
       }else if(intent=="cashbook_summary"){
        val today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString()
        try{
         val rows=withContext(Dispatchers.IO){api.adminTable("store_cashbook_entries","entry_type,amount,is_voided",session!!,"&business_date=eq."+today+"&is_voided=eq.false&order=created_at.desc&limit=1000")}
         val entries=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}
         val income=entries.filter{it.optString("entry_type")=="income"}.sumOf{it.optDouble("amount",0.0)}
         val expense=entries.filter{it.optString("entry_type")=="expense"}.sumOf{it.optDouble("amount",0.0)}
         jarvisReply="Aaj ka Cashbook ("+today+"): Income ₹"+String.format(Locale.US,"%.2f",income)+", Expense ₹"+String.format(Locale.US,"%.2f",expense)+", Net ₹"+String.format(Locale.US,"%.2f",income-expense)+". Total "+entries.size+" entries."
         jarvisStatus="Cashbook summary loaded"
        }catch(e:Exception){jarvisReply="Cashbook summary load nahi hua: "+(e.message?:"error");jarvisStatus="Cashbook summary failed"}
        message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_cashbook_summary")
       }else if(intent=="review_reply"){
        val target=interpreted.optString("target").trim()
        val replyText=interpreted.optString("reply_text").trim()
        val confidence=interpreted.optDouble("confidence",0.0)
        if(interpreted.optBoolean("needs_clarification")||confidence<0.65||target.isBlank()||replyText.isBlank()){
         jarvisReply=interpreted.optString("clarification").ifBlank{"Bhai, kis customer ke feedback ka jawab dena hai aur kya likhna hai, ye clear kar dein."}
         message=jarvisReply
         jarvisStatus="Feedback reply details required"
        }else{
         val targetNorm=target.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]")," ").replace(Regex("\\s+")," ").trim()
         val targetDigits=target.filter{it.isDigit()}
         val matches=customerFeedback.filter{row->
          val name=row.optString("customer_name").lowercase(Locale.ROOT).trim()
          val mobile=row.optString("customer_mobile").filter{it.isDigit()}
          val feedbackText=row.optString("message").lowercase(Locale.ROOT)
          (targetDigits.length>=10&&mobile==targetDigits)||
           (name.length>=3&&(name==targetNorm||name.contains(targetNorm)||targetNorm.contains(name)))||
           (targetNorm.length>=5&&feedbackText.contains(targetNorm))
         }
         if(matches.size!=1){
          val possible=matches.take(3).joinToString(", "){it.optString("customer_name").ifBlank{"Customer"}}
          jarvisReply=if(matches.isEmpty())"Bhai, is naam ya detail se koi exact customer feedback nahi mila. Agar aap product review ka reply keh rahe hain, wahan abhi sirf approve/reject hai; reply save nahi hua. Customer feedback ke liye naam ya mobile batayein." else "Bhai, ek se zyada feedback match hue: $possible. Sahi customer ka naam ya mobile batayein."
          message=jarvisReply
          jarvisStatus="Feedback target ambiguous • no reply saved"
         }else{
          val row=matches.single()
          jarvisPendingActionType="feedback_reply"
          jarvisPendingFeedbackId=row.optString("id")
          jarvisPendingFeedbackCustomer=row.optString("customer_name").ifBlank{"Customer"}
          jarvisPendingFeedbackMessage=row.optString("message").take(180)
          jarvisPendingFeedbackReply=replyText.take(1000)
          jarvisAwaitingConfirmation=true
          showJarvisCashbookConfirm=false
          jarvisReply="Bhai, "+jarvisPendingFeedbackCustomer+" ke feedback '"+jarvisPendingFeedbackMessage.take(100)+"' ka jawab '"+jarvisPendingFeedbackReply+"' save karna hai? Ek baar 'haan confirm' boliye."
          message=jarvisReply
          jarvisStatus="Feedback reply preview • one final confirmation required"
         }
        }
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_feedback_preview")
       }else if(intent=="debtor_entry"){
        val entry=interpreted.optJSONObject("debtor_entry")
        val name=entry?.optString("customer_name").orEmpty().trim()
        val mobile=entry?.optString("customer_mobile").orEmpty().filter(Char::isDigit)
        val type=entry?.optString("entry_type").orEmpty()
        val amount=entry?.optDouble("amount",Double.NaN)?:Double.NaN
        val description=entry?.optString("description").orEmpty().trim()
        val problem=when{
         interpreted.optBoolean("needs_clarification")->interpreted.optString("clarification").ifBlank{"Customer ka exact naam, mobile number, udhaar/payment aur amount clear karein."}
         name.length<2->"Customer ka exact naam batayein."
         mobile.length !in 10..15->"Customer ka 10-15 digit mobile number bhi batayein, taaki sahi ledger mein entry ho."
         type !in setOf("debit","payment")->"Ye naya udhaar hai ya payment jama hui hai? Clear karein."
         !amount.isFinite()||amount<=0->"Udhaar/payment amount valid positive number mein batayein."
         description.length<2->"Entry ka reason/description batayein."
         else->""
        }
        if(problem.isNotBlank()){jarvisReply="Bhai, "+problem+" Koi ledger entry save nahi hui.";jarvisStatus="Debtor details required • no write"}
        else{
         val plan=JSONObject().put("client_request_id",UUID.randomUUID().toString()).put("customer_name",name).put("customer_mobile",mobile).put("entry_type",type).put("amount",amount).put("description",description)
         jarvisPendingDebtorEntry=plan;jarvisPendingActionType="debtor_entry";jarvisAwaitingConfirmation=true;showJarvisCashbookConfirm=false
         jarvisReply="Debtor ledger preview: "+name+" • "+mobile+" • "+(if(type=="debit")"naya udhaar" else "jama payment")+" ₹"+String.format(Locale.US,"%.2f",amount)+" • "+description+". Ek baar haan confirm boliye."
         jarvisStatus="Debtor ledger preview • one final confirmation required"
        }
        message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_debtor_preview")
       }else if(intent=="debtor_balance"){
        val balance=interpreted.optJSONObject("debtor_balance");val target=balance?.optString("target").orEmpty().trim()
        if(interpreted.optBoolean("needs_clarification")||target.isBlank()){jarvisReply=interpreted.optString("clarification").ifBlank{"Customer ka exact naam ya mobile number batayein."};jarvisStatus="Debtor lookup details required"}
        else try{
         val digits=target.filter(Char::isDigit)
         val byMobile=digits.length in 10..15
         val rows=withContext(Dispatchers.IO){api.adminDebtorBalances(session!!,if(byMobile)digits else null)}
         val matches=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.filter{row->if(byMobile)row.optString("customer_mobile")==digits else row.optString("customer_name").trim().equals(target,true)}
         val groups=matches.groupBy{it.optString("customer_mobile")}
         if(groups.size!=1)jarvisReply=if(groups.isEmpty())"Bhai, "+target+" ka outstanding debtor ledger record nahi mila." else "Bhai, "+target+" naam se multiple customers mile. Exact mobile number boliye."
         else{
          val latest=matches.maxByOrNull{it.optString("created_at")}!!
          val currentBalance=if(latest.has("balance"))latest.optDouble("balance",0.0) else latest.optDouble("balance_after",0.0)
          jarvisReply=latest.optString("customer_name")+" ka current bakaya ₹"+String.format(Locale.US,"%.2f",currentBalance)+" hai."
         }
         jarvisStatus="Debtor balance lookup complete"
        }catch(e:Exception){jarvisReply="Debtor balance load nahi hua: "+(e.message?:"error");jarvisStatus="Debtor lookup failed"}
        message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_debtor_balance")
       }else if(intent=="supplier_balance"){
        val target=interpreted.optJSONObject("supplier_balance")?.optString("target").orEmpty().trim()
        if(interpreted.optBoolean("needs_clarification")||target.length<2){jarvisReply=interpreted.optString("clarification").ifBlank{"Supplier ka exact naam batayein."};jarvisStatus="Supplier balance lookup details required"}
        else try{
         val rows=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchases","supplier_name,invoice_number,total_amount,paid_amount,pending_amount,purchase_date",session!!,"&pending_amount=gt.0&order=purchase_date.desc&limit=1000")}
         val matches=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.filter{it.optString("supplier_name").trim().equals(target,true)}
         if(matches.isEmpty())jarvisReply=target+" ka koi outstanding supplier balance nahi mila."
         else{
          val outstanding=matches.sumOf{it.optDouble("pending_amount",0.0)}
          val detail=matches.take(5).joinToString("; "){it.optString("invoice_number").ifBlank{"Invoice not set"}+" ₹"+String.format(Locale.US,"%.2f",it.optDouble("pending_amount"))}
          jarvisReply=target+" ka total supplier outstanding ₹"+String.format(Locale.US,"%.2f",outstanding)+" hai. Open invoices: "+matches.size+". "+detail
         }
         jarvisStatus="Supplier outstanding lookup complete"
        }catch(e:Exception){jarvisReply="Supplier balance load nahi hua: "+(e.message?:"error");jarvisStatus="Supplier balance lookup failed"}
        message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_supplier_balance")
       }else if(intent=="inventory_purchase"){
        val purchase=interpreted.optJSONObject("inventory_purchase");val rawItems=purchase?.optJSONArray("items")?:JSONArray()
        val supplier=purchase?.optString("supplier_name").orEmpty().trim();val method=purchase?.optString("payment_method").orEmpty()
        val paid=purchase?.optDouble("paid_amount",Double.NaN)?:Double.NaN
        var problem=if(interpreted.optBoolean("needs_clarification"))interpreted.optString("clarification").ifBlank{"Supplier, items, quantity, purchase cost aur payment details clear karein."} else ""
        val lines=JSONArray();var total=0.0
        if(problem.isBlank()&&(supplier.length<2||method !in setOf("cash","upi","bank","credit")))problem="Supplier ka naam aur cash/UPI/bank/credit payment method batayein."
        if(problem.isBlank()&&(!paid.isFinite()||paid<0))problem=if(method=="credit")"Credit purchase ke liye paid amount zero hona chahiye." else "Supplier ko abhi kitna payment diya, woh amount batayein."
        if(problem.isBlank()&&rawItems.length()==0)problem="Purchase ke products, quantity aur per-unit purchase cost batayein."
        if(problem.isBlank())for(i in 0 until rawItems.length()){
         val item=rawItems.optJSONObject(i)?:continue;val name=item.optString("product_name").trim()
         val qty=item.optDouble("quantity",Double.NaN);val cost=item.optDouble("unit_cost",Double.NaN)
         val matches=products.filter{p->listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku")).any{it.isNotBlank()&&it.trim().equals(name,true)}}
         if(name.isBlank()||!qty.isFinite()||qty<=0||!cost.isFinite()||cost<0){problem="Har item ka exact product, positive quantity aur valid purchase cost chahiye.";break}
         if(matches.size!=1){problem=if(matches.isEmpty())"Purchase product '"+name+"' exact match nahi hua." else "Purchase product '"+name+"' multiple match hua; SKU batayein.";break}
         val p=matches.single()
         if((0 until lines.length()).any{lines.optJSONObject(it)?.optString("product_id")==p.optString("id")}){problem="Same product ko purchase list mein do baar na boliye; quantity combine karke boliye.";break}
         val unit=p.optString("unit").ifBlank{"piece"};val before=p.optDouble("stock_qty",0.0)
         lines.put(JSONObject().put("product_id",p.optString("id")).put("product_name",p.optString("name_en").ifBlank{p.optString("name_hi")}).put("unit",unit).put("quantity",qty).put("unit_cost",cost).put("stock_before",before))
         total+=kotlin.math.round(qty*cost*100.0)/100.0
        }
        total=kotlin.math.round(total*100.0)/100.0
        if(problem.isBlank()&&(total<=0||paid>total+0.009))problem="Paid amount purchase total se zyada nahi ho sakta; total ₹"+String.format(Locale.US,"%.2f",total)+"."
        if(problem.isBlank()&&method=="credit"&&paid!=0.0)problem="Credit purchase mein paid amount zero hona chahiye."
        if(problem.isNotBlank()){jarvisReply="Bhai, "+problem+" Koi purchase ya stock update nahi hua.";jarvisStatus="Purchase details required • no write"}
        else{
         val date=purchase?.optString("purchase_date").orEmpty().ifBlank{java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString()}
         val plan=JSONObject().put("client_request_id",UUID.randomUUID().toString()).put("supplier_name",supplier).put("invoice_number",purchase?.optString("invoice_number").orEmpty()).put("purchase_date",date).put("payment_method",method).put("paid_amount",paid).put("notes",purchase?.optString("notes").orEmpty()).put("items",lines).put("total_amount",total)
         jarvisPendingInventoryPurchase=plan;jarvisPendingActionType="inventory_purchase";jarvisAwaitingConfirmation=true;showJarvisCashbookConfirm=false
         val summary=(0 until lines.length()).joinToString(", "){i->val x=lines.getJSONObject(i);x.optString("product_name")+" × "+x.optDouble("quantity")+" @ ₹"+x.optDouble("unit_cost")}
         jarvisReply="Purchase preview: "+supplier+" • "+summary+" • Total ₹"+String.format(Locale.US,"%.2f",total)+" • Paid ₹"+String.format(Locale.US,"%.2f",paid)+" • "+method.uppercase(Locale.US)+". Stock badhega aur paid amount Cashbook expense mein jayega. Ek baar haan confirm boliye."
         jarvisStatus="Inventory purchase preview • one final confirmation required"
        }
        message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_purchase_preview")
       }else if(intent=="supplier_payment"){
        val payment=interpreted.optJSONObject("supplier_payment")
        val supplier=payment?.optString("supplier_name").orEmpty().trim()
        val invoice=payment?.optString("invoice_number").orEmpty().trim()
        val amount=payment?.optDouble("amount",Double.NaN)?:Double.NaN
        val method=payment?.optString("payment_method").orEmpty()
        val notes=payment?.optString("notes").orEmpty()
        var problem=if(interpreted.optBoolean("needs_clarification"))interpreted.optString("clarification").ifBlank{"Supplier, payment amount aur cash/UPI/bank method clear karein."}else ""
        if(problem.isBlank()&&(supplier.length<2||!amount.isFinite()||amount<=0||method !in setOf("cash","upi","bank")))problem="Supplier ka exact naam, positive payment amount aur cash/UPI/bank method batayein."
        if(problem.isBlank()){
         val purchases=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchases","id,supplier_name,invoice_number,total_amount,paid_amount,pending_amount,purchase_date",session!!,"&pending_amount=gt.0&order=purchase_date.desc&limit=1000")}
         val open=(0 until purchases.length()).mapNotNull{purchases.optJSONObject(it)}.filter{row->row.optString("supplier_name").trim().equals(supplier,true)&&(invoice.isBlank()||row.optString("invoice_number").trim().equals(invoice,true))}
         if(open.isEmpty())problem="Is supplier/invoice ka koi outstanding purchase nahi mila."
         else if(open.size!=1)problem="Is supplier ke "+open.size+" outstanding purchases mile. Exact invoice number batayein."
         else{
          val purchase=open.single();val pending=purchase.optDouble("pending_amount",0.0);val paidBefore=purchase.optDouble("paid_amount",0.0)
          if(amount>pending+0.009)problem="Supplier ka pending ₹"+String.format(Locale.US,"%.2f",pending)+" hai; payment isse zyada nahi ho sakti."
          else{
           val plan=JSONObject().put("client_request_id",UUID.randomUUID().toString()).put("purchase_id",purchase.optString("id")).put("supplier_name",supplier).put("invoice_number",purchase.optString("invoice_number")).put("amount",amount).put("payment_method",method).put("notes",notes).put("paid_before",paidBefore).put("pending_before",pending)
           jarvisPendingSupplierPayment=plan;jarvisPendingActionType="supplier_payment";jarvisAwaitingConfirmation=true;showJarvisCashbookConfirm=false
           jarvisReply="Supplier payment preview: "+purchase.optString("supplier_name")+" • Invoice "+purchase.optString("invoice_number").ifBlank{"not set"}+" • Payment ₹"+String.format(Locale.US,"%.2f",amount)+" • "+method.uppercase(Locale.US)+" • Naya pending ₹"+String.format(Locale.US,"%.2f",pending-amount)+". Cashbook expense bhi banega. Ek baar haan confirm boliye."
           jarvisStatus="Supplier payment preview • one final confirmation required"
          }
         }
        }
        if(problem.isNotBlank()){jarvisReply="Bhai, "+problem+" Koi supplier payment save nahi hui.";jarvisStatus="Supplier payment details required • no write"}
        message=jarvisReply;if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_supplier_payment_preview")
       }else if(intent=="counter_sale"){
        val sale=interpreted.optJSONObject("counter_sale")
        val rawItems=sale?.optJSONArray("items")?:JSONArray()
        val method=sale?.optString("payment_method").orEmpty()
        val status=sale?.optString("payment_status").orEmpty()
        val customer=sale?.optString("customer_name").orEmpty().trim()
        val mobile=sale?.optString("customer_mobile").orEmpty().trim()
        var problem=""
        val lines=JSONArray()
        var total=0.0
        if(interpreted.optBoolean("needs_clarification")||sale==null||rawItems.length()==0||method !in setOf("cash","upi","card","credit")||status !in setOf("paid","pending"))problem=interpreted.optString("clarification").ifBlank{"Bhai, bill ke items, quantity aur payment method/status clear kar dein."}
        else if(status=="pending"&&(customer.length<2||mobile.filter(Char::isDigit).length !in 10..15))problem="Udhaar/pending bill ke liye customer ka naam aur 10-15 digit mobile zaroori hai."
        else if(method=="credit"&&status!="pending")problem="Credit bill ka payment status pending hona chahiye."
        else{
         for(i in 0 until rawItems.length()){
          val item=rawItems.optJSONObject(i)?:continue
          val name=item.optString("product_name").trim()
          val qty=item.optDouble("quantity",Double.NaN)
          val matches=products.filter{p->listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku")).any{it.isNotBlank()&&it.trim().equals(name,true)}}
          if(name.isBlank()||!qty.isFinite()||qty<=0){problem="Har item ka exact product naam aur positive quantity chahiye.";break}
          if(matches.size!=1){problem=if(matches.isEmpty())"Product '"+name+"' exact match nahi hua. Product ka poora naam boliye." else "Product '"+name+"' ke multiple matches hain. Exact SKU/naam batayein.";break}
          val p=matches.single()
          val unit=p.optString("unit").ifBlank{"piece"}
          val stock=p.optDouble("stock_qty",0.0)
          val price=p.optDouble("price",Double.NaN)
          if(!p.optBoolean("is_available",true)){problem="Product '"+name+"' abhi customer store mein available nahi hai.";break}
          if(!price.isFinite()||price<0){problem="Product '"+name+"' ka current selling price valid nahi hai.";break}
          if(qty>stock+0.0001){problem="Product '"+name+"' ka stock "+stock+" "+unit+" hai, requested quantity "+qty+" hai.";break}
          val pricing=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","pricing_mode,single_unit_price,bundle_quantity,bundle_price,custom_weight_enabled",session!!,"&product_id=eq."+p.optString("id")+"&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,price,is_active",session!!,"&product_id=eq."+p.optString("id")+"&is_active=eq.true&order=sort_order.asc"))}
          val pr=pricing.first.optJSONObject(0)
          val weightOptions=(0 until pricing.second.length()).mapNotNull{pricing.second.optJSONObject(it)}.filter{it.optString("option_kind")=="weight"}
          if(pr?.optBoolean("custom_weight_enabled")==true||weightOptions.isNotEmpty()){problem="Product '"+name+"' ke pack/weight options configured hain. Exact pack/weight select karne ke liye Counter screen use karein; guessed rate se bill nahi banaya.";break}
          val single=if(pr?.optString("pricing_mode")=="quantity")pr.optDouble("single_unit_price",price) else price
          val bundleQty=if(pr?.optString("pricing_mode")=="quantity")pr.optInt("bundle_quantity") else 0
          val bundlePrice=pr?.optDouble("bundle_price")?:0.0
          val wholeQty=qty.toInt()
          val lineTotal=if(pr?.optString("pricing_mode")=="quantity"&&qty==wholeQty.toDouble()&&bundleQty>1&&bundlePrice>=0) (wholeQty/bundleQty)*bundlePrice+(wholeQty%bundleQty)*single else qty*single
          val effectivePrice=lineTotal/qty
          lines.put(JSONObject().put("product_id",p.optString("id")).put("product_name",p.optString("name_en").ifBlank{p.optString("name_hi")}).put("unit",unit).put("quantity",qty).put("unit_price",effectivePrice).put("is_custom",false))
          total+=lineTotal
         }
        }
        if(problem.isNotBlank()){jarvisReply="Bhai, "+problem+" Koi bill save nahi hua.";jarvisStatus="Counter bill details required • no sale"}
        else{
         val plan=JSONObject().put("client_bill_id",java.util.UUID.randomUUID().toString()).put("customer_name",customer).put("customer_mobile",mobile).put("payment_method",method).put("payment_status",status).put("notes",sale?.optString("notes").orEmpty().ifBlank{"JARVIS counter bill"}).put("items",lines).put("total",total)
         jarvisPendingCounterSale=plan
         jarvisPendingActionType="counter_sale"
         jarvisAwaitingConfirmation=true
         showJarvisCashbookConfirm=false
         val summary=(0 until lines.length()).joinToString(", "){idx->val row=lines.getJSONObject(idx);row.optString("product_name")+" × "+row.optDouble("quantity")+" "+row.optString("unit")}
         jarvisReply="Counter bill preview: "+summary+". Total ₹"+String.format(Locale.US,"%.2f",total)+". Customer "+customer.ifBlank{"Walk-in"}+". Payment "+method.uppercase(Locale.US)+" / "+status+". Ek baar 'haan confirm' boliye; stock tabhi deduct hoga."
         jarvisStatus="Counter bill preview • one final confirmation required"
        }
        message=jarvisReply
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_counter_preview")
       }else if(intent=="catalog_action"){
        val action=interpreted.optJSONObject("catalog_action")
        val kind=action?.optString("kind").orEmpty()
        val fields=action?.optJSONObject("fields")?:JSONObject()
        val target=action?.optString("target").orEmpty().trim()
        val plan=JSONObject().put("kind",kind)
        fun productMatches(n:String)=products.filter{p->listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku")).any{it.isNotBlank()&&it.trim().equals(n.trim(),true)}}
        fun categoryMatches(n:String)=categories.filter{c->listOf(c.optString("name_en"),c.optString("name_hi"),c.optString("slug")).any{it.isNotBlank()&&it.trim().equals(n.trim(),true)}}
        fun bannerMatches(n:String)=banners.filter{it.optString("title").trim().equals(n.trim(),true)}
        fun slugOf(n:String)=n.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"),"-").trim('-')
        fun txt(k:String)=fields.optString(k).trim().takeUnless{it=="null"}.orEmpty()
        fun num(k:String):Double?=if(fields.has(k)&&!fields.isNull(k)){fields.optDouble(k,Double.NaN).takeIf{it.isFinite()}}else null
        var problem=""
        var preview=""
        when(kind){
         "product_create"->{
          val name=txt("name_en");val price=num("price");val stock=num("stock_qty")?:0.0;val slug=slugOf(name);val catName=txt("category_name");val cats=if(catName.isBlank())emptyList() else categoryMatches(catName)
          if(name.length<2||price==null||price<0||stock<0)problem="Product add karne ke liye English name, valid selling price aur zero ya positive stock chahiye."
          else if(slug.isBlank()||products.any{it.optString("slug").equals(slug,true)})problem="Product ka naam/slug blank hai ya pehle se maujood hai."
          else if(catName.isNotBlank()&&cats.size!=1)problem="Category '"+catName+"' exact match nahi hui."
          else{
           val body=JSONObject().put("name_en",name).put("name_hi",txt("name_hi")).put("slug",slug).put("price",price).put("stock_qty",stock).put("unit",txt("unit").ifBlank{"piece"}).put("is_available",true).put("description_hi",txt("description_hi")).put("description_en",txt("description_en")).put("brand",txt("brand").ifBlank{JSONObject.NULL}).put("sku",txt("sku").ifBlank{JSONObject.NULL}).put("purchase_cost",num("purchase_cost")?:JSONObject.NULL).put("expires_on",txt("expires_on").ifBlank{JSONObject.NULL}).put("image_url",txt("image_url").ifBlank{JSONObject.NULL}).put("category_id",if(cats.isEmpty())JSONObject.NULL else cats.single().optString("id"))
           plan.put("table","store_products").put("body",body).put("lookup_field","slug").put("lookup_value",slug)
           preview="Naya product '"+name+"' • rate ₹"+price+" • stock "+stock+" "+body.optString("unit")+" add karna hai."
          }
         }
         "product_update","product_archive"->{
          val matches=if(target.isBlank())emptyList() else productMatches(target)
          if(matches.size!=1)problem=if(matches.isEmpty())"Exact product nahi mila. Poora naam ya SKU boliye." else "Multiple products match hue. Exact SKU ya poora naam boliye."
          else{
           val p=matches.single();val body=JSONObject()
           if(kind=="product_archive")body.put("is_available",false) else{
            for(k in listOf("name_en","name_hi","price","stock_qty","unit","brand","sku","purchase_cost","description_hi","description_en","expires_on","image_url"))if(fields.has(k))body.put(k,fields.opt(k))
            if(fields.has("category_name")){val cats=categoryMatches(txt("category_name"));if(cats.size!=1)problem="Category '"+txt("category_name")+"' exact match nahi hui." else body.put("category_id",cats.single().optString("id"))}
            if(body.has("price")&&(!body.optDouble("price",Double.NaN).isFinite()||body.optDouble("price")<0))problem="Selling price zero ya positive hona chahiye."
            if(body.has("stock_qty")&&(!body.optDouble("stock_qty",Double.NaN).isFinite()||body.optDouble("stock_qty")<0))problem="Stock quantity zero ya positive honi chahiye."
            if(body.length()==0&&problem.isBlank())problem="Product ki kaunsi detail badalni hai, clear nahi hua."
           }
           if(problem.isBlank()){plan.put("table","store_products").put("target_id",p.optString("id")).put("body",body);preview=if(kind=="product_archive")"Product '"+p.optString("name_en")+"' ko customer store se hide karna hai; permanent delete nahi hoga." else "Product '"+p.optString("name_en")+"' ki details update karni hain: "+body.toString()}
          }
         }
         "category_create"->{
          val name=txt("name_en");val parentName=txt("parent_name");val slug=slugOf(name);val parents=if(parentName.isBlank())emptyList() else categoryMatches(parentName)
          if(name.length<2||slug.isBlank())problem="Category ka English naam clear boliye."
          else if(categories.any{it.optString("slug").equals(slug,true)})problem="Is category ka naam pehle se maujood hai."
          else if(parentName.isNotBlank()&&(parents.size!=1||parents.single().optString("parent_id").isNotBlank()&&parents.single().optString("parent_id")!="null"))problem="Subcategory ke liye exact main category ka naam boliye."
          else{
           val body=JSONObject().put("name_en",name).put("name_hi",txt("name_hi")).put("slug",slug).put("parent_id",if(parents.isEmpty())JSONObject.NULL else parents.single().optString("id")).put("description_hi",txt("description_hi")).put("description_en",txt("description_en"))
           plan.put("table","store_categories").put("body",body).put("lookup_field","slug").put("lookup_value",slug)
           preview=if(parents.isEmpty())"Main category '"+name+"' add karni hai." else "Subcategory '"+name+"' ko '"+parentName+"' ke andar add karni hai."
          }
         }
         "category_update","category_archive"->{
          val matches=if(target.isBlank())emptyList() else categoryMatches(target)
          if(matches.size!=1)problem=if(matches.isEmpty())"Exact category nahi mili." else "Multiple categories match hui; exact naam batayein."
          else{
           val c=matches.single();val body=JSONObject()
           if(kind=="category_archive")body.put("is_active",false) else{
            for(k in listOf("name_en","name_hi","description_hi","description_en"))if(fields.has(k))body.put(k,fields.optString(k))
            if(fields.has("parent_name")){val pn=txt("parent_name");val parents=if(pn.isBlank())emptyList() else categoryMatches(pn);if(pn.isBlank())body.put("parent_id",JSONObject.NULL) else if(parents.size!=1||parents.single().optString("id")==c.optString("id")||parents.single().optString("parent_id").isNotBlank()&&parents.single().optString("parent_id")!="null")problem="Parent ek alag main category honi chahiye." else body.put("parent_id",parents.single().optString("id"))}
            if(body.length()==0&&problem.isBlank())problem="Category ki detail clear nahi hui."
            if(body.has("name_en")){val slug=slugOf(body.optString("name_en"));if(slug.isBlank()||categories.any{it.optString("id")!=c.optString("id")&&it.optString("slug").equals(slug,true)})problem="Naya category naam/slug valid ya unique nahi hai." else body.put("slug",slug)}
           }
           if(problem.isBlank()){plan.put("table","store_categories").put("target_id",c.optString("id")).put("body",body);preview=if(kind=="category_archive")"Category '"+c.optString("name_en")+"' hide karni hai; record delete nahi hoga." else "Category '"+c.optString("name_en")+"' update karni hai: "+body.toString()}
          }
         }
          "banner_create"->{
           val title=txt("title");val image=txt("image_url");val placement=txt("placement").ifBlank{"home_hero"};val sort=num("sort_order")?:0.0
           if(title.length<2||!image.startsWith("https://")||placement !in setOf("home_hero","home_middle","category")||sort%1.0!=0.0)problem="Banner ke liye title, existing HTTPS image URL, valid placement aur whole-number sort order chahiye."
           else if(banners.any{it.optString("title").trim().equals(title,true)})problem="Same title ka banner pehle se hai; exact existing banner update karein."
           else{
            val body=JSONObject().put("title",title).put("subtitle",txt("subtitle")).put("image_url",image).put("mobile_image_url",txt("mobile_image_url").ifBlank{JSONObject.NULL}).put("link_url",txt("link_url").ifBlank{JSONObject.NULL}).put("placement",placement).put("sort_order",sort.toInt()).put("is_active",if(fields.has("is_active"))fields.optBoolean("is_active") else true)
            plan.put("table","store_banners").put("body",body).put("lookup_field","title").put("lookup_value",title)
            preview="Naya banner '"+title+"' ko "+placement+" placement par add karna hai."
           }
          }
          "banner_update","banner_archive"->{
           val matches=if(target.isBlank())emptyList() else bannerMatches(target)
           if(matches.size!=1)problem=if(matches.isEmpty())"Exact banner title nahi mila." else "Multiple banners match hue; exact title batayein."
           else{
            val row=matches.single();val body=JSONObject()
            if(kind=="banner_archive")body.put("is_active",false) else{
             for(k in listOf("title","subtitle","image_url","mobile_image_url","link_url","placement","sort_order","is_active"))if(fields.has(k))body.put(k,fields.opt(k))
             if(body.has("image_url")&&!body.optString("image_url").startsWith("https://"))problem="Banner image URL HTTPS hona chahiye."
             if(body.has("placement")&&body.optString("placement") !in setOf("home_hero","home_middle","category"))problem="Placement home_hero, home_middle ya category hona chahiye."
             if(body.has("sort_order")&&body.optDouble("sort_order",Double.NaN)%1.0!=0.0)problem="Banner sort order whole number hona chahiye."
             if(body.length()==0&&problem.isBlank())problem="Banner ki kaunsi detail badalni hai, clear nahi hua."
            }
            if(problem.isBlank()){plan.put("table","store_banners").put("target_id",row.optString("id")).put("body",body);preview=if(kind=="banner_archive")"Banner '"+row.optString("title")+"' ko website se hide karna hai; delete nahi hoga." else "Banner '"+row.optString("title")+"' update karna hai."}
           }
          }
         "offer_create"->{
          val title=txt("title");val description=txt("description");val code=txt("code").uppercase(Locale.ROOT);val rewardName=txt("reward_product_name")
          val offerKind=txt("offer_kind");val minimum=num("minimum_order");val rewardPrice=num("reward_price")
          val starts=txt("starts_at");val ends=txt("ends_at")
          val rewardMatches=if(rewardName.isBlank())emptyList() else productMatches(rewardName)
          val startInstant=if(starts.isBlank())null else runCatching{java.time.OffsetDateTime.parse(starts).toInstant()}.getOrNull()
          val endInstant=if(ends.isBlank())null else runCatching{java.time.OffsetDateTime.parse(ends).toInstant()}.getOrNull()
          val datesValid=(starts.isBlank()||startInstant!=null)&&(ends.isBlank()||endInstant!=null)&&(startInstant==null||endInstant==null||endInstant.isAfter(startInstant))
          if(title.length<3||minimum==null||minimum<0||rewardPrice==null||rewardPrice<0||offerKind !in setOf("discounted_product","free_product")||(offerKind=="free_product"&&rewardPrice!=0.0))problem="Offer title, minimum cart, offer type aur valid reward price clear boliye. Free offer ka reward price zero hona chahiye."
          else if(rewardMatches.size!=1||!rewardMatches.single().optBoolean("is_available",true))problem="Reward product ka exact naam boliye; product customer store par active hona chahiye."
          else if(code.isNotBlank()&&(!Regex("^[A-Z0-9-]{3,20}$").matches(code)||offers.any{it.optString("code").equals(code,true)}))problem="Offer code unique ho aur 3-20 characters A-Z, 0-9 ya hyphen use kare."
          else if(!datesValid)problem="Offer start/end time valid ISO timestamp with timezone mein boliye; end time start ke baad ho."
          else if(minimum*100%1.0!=0.0||rewardPrice*100%1.0!=0.0)problem="Minimum cart aur reward price maximum 2 decimal places tak rakhein."
          else{
           val product=rewardMatches.single()
           plan.put("table","store_offers").put("client_request_id",java.util.UUID.randomUUID().toString()).put("title",title).put("description",description).put("code",code).put("starts_at",starts).put("ends_at",ends).put("minimum_order",minimum).put("offer_kind",offerKind).put("reward_product_id",product.optString("id")).put("reward_product_name",product.optString("name_en").ifBlank{product.optString("name_hi")}).put("reward_price",rewardPrice).put("is_first_order_only",fields.optBoolean("is_first_order_only",false))
           preview="Naya active offer '"+title+"' banana hai. Minimum cart ₹"+String.format(Locale.US,"%.2f",minimum)+" · Reward "+plan.optString("reward_product_name")+" · "+offerKind+" · Price ₹"+String.format(Locale.US,"%.2f",rewardPrice)+". Purana active offer deactivate hoga."
          }
         }
         "festival_save"->{
          val title=txt("title");val startDate=action?.optString("start_date").orEmpty();val endDate=action?.optString("end_date").orEmpty();val names=action?.optJSONArray("product_names")?:JSONArray();val ids=mutableListOf<String>();val missing=mutableListOf<String>()
          for(i in 0 until names.length()){val n=names.optString(i);val matches=productMatches(n);if(matches.size==1)ids.add(matches.single().optString("id"))else missing.add(n)}
          val dateOk=Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(startDate)&&Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(endDate)&&runCatching{!java.time.LocalDate.parse(startDate).isAfter(java.time.LocalDate.parse(endDate))}.getOrDefault(false)
          if(title.length<3||!dateOk||ids.isEmpty()||missing.isNotEmpty())problem="Festival title, valid YYYY-MM-DD dates aur exact product names chahiye. Unmatched: "+missing.joinToString(", ")
          else{
           val matches=if(target.isBlank())emptyList() else festivalRows.filter{it.optString("title").equals(target,true)}
           if(target.isNotBlank()&&matches.size!=1)problem="Existing festival update ke liye exact title nahi mila."
           else{plan.put("campaign_id",matches.singleOrNull()?.optString("id")?:JSONObject.NULL).put("title",title).put("subtitle",txt("subtitle")).put("image_url",txt("image_url")).put("start_date",startDate).put("end_date",endDate).put("is_active",if(fields.has("is_active"))fields.optBoolean("is_active") else true).put("sort_order",action?.optInt("sort_order",0)?:0).put("product_ids",JSONArray(ids));preview="Festival '"+title+"' ko "+startDate+" se "+endDate+" tak "+ids.size+" products ke saath save karna hai."}
          }
         }
         else->problem="Ye catalog action abhi supported nahi hai."
        }
        if(problem.isNotBlank()){jarvisReply="Bhai, "+problem+" Koi change save nahi hua.";jarvisStatus="Catalog details required • no change"}
        else{jarvisPendingCatalogAction=plan;jarvisAwaitingConfirmation=true;showJarvisCashbookConfirm=false;jarvisReply="Bhai, "+preview+" Ek baar 'haan confirm' boliye. Cancel par kuch save nahi hoga.";jarvisStatus="Catalog action preview • one final confirmation required"}
        message=jarvisReply
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_catalog_preview")
       }else if(intent=="clarify"){
        jarvisReply=interpreted.optString("clarification").ifBlank{"Bhai, command thoda clear boliye. Main galat action nahi karunga."}
        message=jarvisReply
        jarvisStatus="JARVIS needs clarification"
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_clarification")
       }else{
        val destination=interpreted.optString("navigation")
        if(destination in adminTabs)tab=destination
        answerJarvis(jarvisTranscript,textCommandAllowed)
        message=jarvisReply
       }
      }catch(e:Exception){
       val spokenText=jarvisTranscript.lowercase(Locale.ROOT)
       val looksCashbook=(spokenText.contains("cashbook")||spokenText.contains("cash book")||spokenText.contains("hisab kitab")||spokenText.contains("hisaab kitab"))&&Regex("[0-9]+").containsMatchIn(spokenText)
       if(looksCashbook){
        jarvisReply="Bhai, JARVIS AI se connection nahi ho paya. Koi entry save nahi hui. Network check karke dobara boliye."
        message=jarvisReply
        jarvisStatus="JARVIS AI unavailable • no action performed"
        if(jarvisTtsReady)jarvisTts?.speak(jarvisReply,TextToSpeech.QUEUE_FLUSH,null,"jarvis_ai_unavailable")
       }else answerJarvis(jarvisTranscript,textCommandAllowed)
      }
     }
    }
   }
  }
 }

 val activeDataFailures=when(tab){
  "Dashboard"->failedAdminSections.intersect(setOf("Orders","Products","Complaints","Counter history"))
  "Orders","Customers"->failedAdminSections.intersect(setOf("Orders"))
  "Products"->failedAdminSections.intersect(setOf("Products"))
  "Categories"->failedAdminSections.intersect(setOf("Categories"))
  "Banners"->failedAdminSections.intersect(setOf("Banners"))
  "Offers"->failedAdminSections.intersect(setOf("Offers"))
  "Delivery"->failedAdminSections.intersect(setOf("Orders","Shop settings","Delivery settings"))
  "Counter"->failedAdminSections.intersect(setOf("Products","Counter history"))
  "Inventory"->failedAdminSections.intersect(setOf("Products","Inventory settings"))
  "Reports"->failedAdminSections.intersect(setOf("Orders","Counter history"))
  "Complaints"->failedAdminSections.intersect(setOf("Complaints"))
  "Reviews"->failedAdminSections.intersect(setOf("Reviews"))
  "Feedback"->failedAdminSections.intersect(setOf("Feedback"))
  "Settings"->failedAdminSections.intersect(setOf("Shop settings","Delivery settings","Payment settings","Theme"))
  else->emptySet()
 }
 fun openPricingEditor(product:JSONObject){
  val ss=session?:return
  pricingProduct=product;pricingLoaded=false;pricingLoadError=false;pricingMode="weight";pricingOptionsText="";pricingCustomEnabled=false;pricingRateKg="";pricingMinGrams="100";pricingMaxGrams="1000";pricingStepGrams="50";pricingSinglePrice=product.optString("price");pricingBundleQty="2";pricingBundlePrice=""
  scope.launch{try{
   val data=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","*",ss,"&product_id=eq.${product.optString("id")}&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,mrp,is_active,sort_order",ss,"&product_id=eq.${product.optString("id")}&is_active=eq.true&order=sort_order.asc"))}
   data.first.optJSONObject(0)?.let{o->pricingMode=o.optString("pricing_mode","weight");pricingCustomEnabled=o.optBoolean("custom_weight_enabled");pricingRateKg=o.optString("custom_weight_rate_per_kg","");pricingMinGrams=o.optString("custom_weight_min_grams","100");pricingMaxGrams=o.optString("custom_weight_max_grams","1000");pricingStepGrams=o.optString("custom_weight_step_grams","50");pricingSinglePrice=o.optString("single_unit_price",product.optString("price"));pricingBundleQty=o.optString("bundle_quantity","2");pricingBundlePrice=o.optString("bundle_price","")}
   val rows=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)}
   pricingOptionsText=rows.joinToString(","){o->"${o.optString("label")}:${o.optString("price")}"}
   if(pricingOptionsText.isBlank()&&pricingMode=="weight")pricingOptionsText="100g:20,250g:45,500g:90,1kg:170"
   pricingLoaded=true;pricingLoadError=false
  }catch(e:Exception){pricingLoadError=true;pricingLoaded=false;message=e.message?: "Pricing details load nahi hue"}}
 }
 fun savePricingEditor(){
  val ss=session?:return;val product=pricingProduct?:return;val productId=product.optString("id")
  val optionParts=pricingOptionsText.split(",").map{it.trim()}.filter{it.isNotBlank()}
  val parsed=optionParts.mapNotNull{part->val pair=part.split(":");if(pair.size!=2)null else {val label=pair[0].trim();val price=pair[1].trim().toDoubleOrNull();if(label.isBlank()||price==null||price<0)null else {val clean=label.lowercase().replace(" ","");val grams=when{clean.endsWith("kg")->(clean.removeSuffix("kg").toDoubleOrNull()?.times(1000))?.toInt();clean.endsWith("g")->clean.removeSuffix("g").toIntOrNull();else->null};JSONObject().put("product_id",productId).put("option_kind",if(grams!=null)"weight" else if(pricingMode=="bundle")"bundle" else "unit").put("label",label).put("weight_grams",grams?:JSONObject.NULL).put("price",price).put("mrp",JSONObject.NULL).put("sort_order",0).put("is_active",true)}}}
  if(pricingMode=="weight"&&(parsed.isEmpty()||parsed.size!=optionParts.size||parsed.any{it.isNull("weight_grams")})){message="Har weight option sahi bharein; format: 100g:20, 500g:90, 1kg:170. Koi entry skip nahi hogi.";return}
  if(pricingMode=="bundle"&&(parsed.size!=optionParts.size||pricingBundleQty.toIntOrNull()==null||pricingBundleQty.toInt()<2||pricingBundlePrice.toDoubleOrNull()==null||pricingBundlePrice.toDouble()<0)){message="Bundle quantity, price aur har optional pack entry sahi bharein.";return}
  if(pricingMode=="single_unit"&&(pricingSinglePrice.toDoubleOrNull()==null||pricingSinglePrice.toDouble()<0)){message="Single unit price zero ya positive number hona chahiye.";return}
  if(pricingCustomEnabled){val rate=pricingRateKg.toDoubleOrNull();val min=pricingMinGrams.toIntOrNull();val max=pricingMaxGrams.toIntOrNull();val step=pricingStepGrams.toIntOrNull();if(rate==null||rate<=0||min==null||min<=0||step==null||step<=0||(pricingMaxGrams.isNotBlank()&&max==null)||(max!=null&&max<min)){message="Custom weight mein positive rate, minimum, step aur minimum se bada maximum dein.";return}}
  scope.launch{pricingSaving=true;try{
   withContext(Dispatchers.IO){
    val existing=api.adminTable("store_product_pricing","product_id",ss,"&product_id=eq.$productId&limit=1")
    val pricing=JSONObject().put("product_id",productId).put("pricing_mode",pricingMode).put("custom_weight_enabled",pricingCustomEnabled).put("custom_weight_rate_per_kg",pricingRateKg.toDoubleOrNull()?:JSONObject.NULL).put("custom_weight_min_grams",pricingMinGrams.toIntOrNull()?:100).put("custom_weight_max_grams",pricingMaxGrams.toIntOrNull()?:JSONObject.NULL).put("custom_weight_step_grams",pricingStepGrams.toIntOrNull()?:50).put("single_unit_price",pricingSinglePrice.toDoubleOrNull()?:JSONObject.NULL).put("bundle_quantity",pricingBundleQty.toIntOrNull()?:JSONObject.NULL).put("bundle_price",pricingBundlePrice.toDoubleOrNull()?:JSONObject.NULL)
    if(existing.length()>0)api.adminPatchWhere("store_product_pricing","product_id=eq.$productId",pricing,ss) else api.adminInsert("store_product_pricing",pricing,ss)
    api.adminPatchWhere("store_product_price_options","product_id=eq.$productId&is_active=eq.true",JSONObject().put("is_active",false),ss)
    if(pricingMode=="weight"||pricingMode=="bundle")parsed.forEachIndexed{index,row->row.put("sort_order",index);api.adminInsert("store_product_price_options",row,ss)}
    if(pricingMode=="bundle")api.adminInsert("store_product_price_options",JSONObject().put("product_id",productId).put("option_kind","bundle").put("label","${pricingBundleQty} pieces").put("weight_grams",JSONObject.NULL).put("price",pricingBundlePrice.toDouble()).put("mrp",JSONObject.NULL).put("sort_order",parsed.size).put("is_active",true),ss)
   }
   pricingProduct=null;message="Product pack pricing saved.";loadAll(ss)
  }catch(e:Exception){message=e.message?: "Pricing save failed"}finally{pricingSaving=false}}
 }
 fun loadAdminNotifications(s:StoreSession){
  if(adminNotificationsLoading)return
  adminNotificationsLoading=true
  adminNotificationsError=false
  scope.launch{
   try{
    val response=withContext(Dispatchers.IO){api.adminNotifications(s)}
    val rows=response.optJSONArray("notifications")?:JSONArray()
    adminNotifications=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}
   }catch(e:Exception){adminNotificationsError=true}
   finally{adminNotificationsLoading=false}
  }
 }
 fun updateAdminNotification(action:String,id:String){
  val s=session?:return
  scope.launch{try{withContext(Dispatchers.IO){api.adminNotifications(s,action,id)};loadAdminNotifications(s)}catch(e:Exception){message=e.message?: "Notification update nahi hui"}}
 }
 fun toggleAdminFlag(table:String,row:JSONObject,field:String){val s=session?:return;scope.launch{try{withContext(Dispatchers.IO){api.adminPatch(table,row.optString("id"),JSONObject().put(field,!row.optBoolean(field)),s)};message="Saved.";loadAll(s)}catch(e:Exception){message=e.message?: "Update failed"}}}
 fun moveCategory(row:JSONObject,direction:Int){
  val ss=session?:return
  scope.launch{val sorted=categories.sortedBy{it.optInt("sort_order")};val index=sorted.indexOfFirst{it.optString("id")==row.optString("id")};val target=index+direction;if(index<0||target !in sorted.indices)return@launch;val other=sorted[target];try{withContext(Dispatchers.IO){api.adminPatch("store_categories",row.optString("id"),JSONObject().put("sort_order",other.optInt("sort_order")),ss);api.adminPatch("store_categories",other.optString("id"),JSONObject().put("sort_order",row.optInt("sort_order")),ss)};loadAll(ss)}catch(e:Exception){message=e.message?: "Category order update failed"}}
 }
 fun shouldNotifyCustomerForStatus(status:String)=status in setOf("accepted","processing","out_for_delivery","completed","cancelled","rejected")
 suspend fun notifyCustomerForStatus(id:String,status:String,s:StoreSession):Boolean {
  if(!shouldNotifyCustomerForStatus(status))return true
  return runCatching{val result=withContext(Dispatchers.IO){api.sendOrderStatusNotification(id,s)};result.optInt("sent",0)>0&&result.optInt("failed",0)==0}.getOrDefault(false)
 }
 fun runOrderAction(order:JSONObject,status:String){
  if(status in setOf("out_for_delivery","completed")&&order.isNull("packing_verified_at")){message="Pehle Packaging Verification complete karein; sabhi items pack hone chahiye.";return}
  val s=session?:return;val id=order.optString("id")
  scope.launch{busy=true;try{
   withContext(Dispatchers.IO){api.adminUpdateOrderStatus(id,status,s)}
   orders=orders.map{row->if(row.optString("id")==id)JSONObject(row.toString()).put("order_status",status) else row}
   selectedOrder?.takeIf{it.optString("id")==id}?.let{selectedOrder=JSONObject(it.toString()).put("order_status",status)}
   if(status=="out_for_delivery"&&order.optString("order_type")=="home_delivery")trackingOrderId=id
   selectedOrder=null;otp=""
   val notified=notifyCustomerForStatus(id,status,s)
   message=if(shouldNotifyCustomerForStatus(status)&&!notified) "Order #${order.optString("order_number")} updated, but customer notification could not be sent." else "Order #${order.optString("order_number")} updated: $status"
   loadAll(s)
  }catch(e:Exception){message=e.message?: "Order update nahi hua"}finally{busy=false}}
 }
 jarvisRunOrderAction={order,status->runOrderAction(order,status)}
 DisposableEffect(lifecycleOwner,session?.userId,session?.accessToken){
  val activeSession=session
  val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
   if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME&&activeSession!=null){
    FirebaseMessaging.getInstance().token.addOnSuccessListener{token->
     val fcmPrefs=context.getSharedPreferences("store_fcm",android.content.Context.MODE_PRIVATE)
     val lastToken=fcmPrefs.getString("registered_token",null)
     val lastAt=fcmPrefs.getLong("registered_at",0L)
     if(lastToken!=token||System.currentTimeMillis()-lastAt>=6*60*60*1000L||fcmPrefs.getString("pending_token",null)==token){
      scope.launch{
       val registered=runCatching{withContext(Dispatchers.IO){api.registerFcmToken(token,role="admin",session=activeSession)}}.isSuccess
       if(registered)fcmPrefs.edit().putString("registered_token",token).putLong("registered_at",System.currentTimeMillis()).remove("pending_token").apply()
      }
     }
    }
   }
  }
  lifecycleOwner.lifecycle.addObserver(observer)
  onDispose{lifecycleOwner.lifecycle.removeObserver(observer)}
 }
 LaunchedEffect(sessionRestoreAttempt,secureSessionPrefs){
  val securePrefs=secureSessionPrefs
  if(securePrefs==null){
   message="Secure login storage phone par open nahi ho paayi. App restart karke dobara try karein; store data safe hai."
   canRetrySessionRestore=false
   sessionRestoring=false
   return@LaunchedEffect
  }
  val savedRefreshToken=runCatching{securePrefs.getString("refresh_token",null)}.getOrNull()
  try{
   if(!savedRefreshToken.isNullOrBlank()){
    canRetrySessionRestore=true
    val restored=withContext(Dispatchers.IO){api.refreshSession(savedRefreshToken)}
    securePrefs.edit().putString("refresh_token",restored.refreshToken).apply()
    session=restored
    FirebaseMessaging.getInstance().token.addOnSuccessListener{token->
     scope.launch{runCatching{withContext(Dispatchers.IO){api.registerFcmToken(token,role="admin",session=restored)}}}
    }
    loadAll(restored)
   }
  }catch(e:Exception){
   val failure=e.message.orEmpty()
   val refreshRejected=Regex("Store API (400|401|403):").containsMatchIn(failure)||failure.contains("invalid_grant",ignoreCase=true)||failure.contains("refresh token",ignoreCase=true)
   if(refreshRejected){securePrefs.edit().clear().apply();canRetrySessionRestore=false;message="Saved admin session expired. Please login again."}
   else{canRetrySessionRestore=!securePrefs.getString("refresh_token",null).isNullOrBlank();message="Internet/server connection se session restore nahi hua. Internet check karke Retry karein; saved login safe hai."}
  }finally{sessionRestoring=false}
 }
 if(sessionRestoring){
  Box(Modifier.fillMaxSize(),contentAlignment=androidx.compose.ui.Alignment.Center){
   Column(horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
    CircularProgressIndicator()
    Text("Restoring secure admin session…",color=MaterialTheme.colorScheme.secondary)
   }
  }
 }else if(session==null){
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),verticalArrangement=Arrangement.Center){
   StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(28.dp)){
    Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
     Text("YASEEN",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
     Text("KIRANA STORE  •  ADMIN",style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.secondary)
     Spacer(Modifier.height(12.dp));Text("Secure Admin Login",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
     OutlinedTextField(email,{email=it},Modifier.fillMaxWidth(),label={Text("Admin email")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email))
     OutlinedTextField(password,{password=it},Modifier.fillMaxWidth(),label={Text("Password")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),visualTransformation=if(passwordVisible)androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),trailingIcon={TextButton(onClick={passwordVisible=!passwordVisible}){Text(if(passwordVisible)"Hide" else "Show")}})
     Button(enabled=secureSessionPrefs!=null&&!busy&&email.isNotBlank()&&password.isNotBlank(),onClick={busy=true;scope.launch{try{val s=withContext(Dispatchers.IO){api.signIn(email.trim(),password)};secureSessionPrefs?.edit()?.putString("refresh_token",s.refreshToken)?.apply();session=s;FirebaseMessaging.getInstance().token.addOnSuccessListener{t->scope.launch{runCatching{withContext(Dispatchers.IO){api.registerFcmToken(t,role="admin",session=s)}}}};loadAll(s)}catch(e:Exception){message=e.message?: "Login failed"}finally{busy=false}}},modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(busy)"Please wait..." else "Secure Login")}
     Text(message,Modifier.padding(top=4.dp),color=if(message=="Authorized admin account se login karein.")MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
     if(canRetrySessionRestore)TextButton(onClick={sessionRestoring=true;sessionRestoreAttempt++},enabled=!busy){Text("Retry saved admin login")}
    }
   }
  }
 }else{
  Scaffold(modifier=Modifier.fillMaxSize(),topBar={TopAppBar(colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=0.97f),titleContentColor=MaterialTheme.colorScheme.onSurface,actionIconContentColor=MaterialTheme.colorScheme.primary),title={Column{Text("Yaseen Kirana Store",fontWeight=FontWeight.Bold);Text("ADMIN CONTROL PANEL",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)}},actions={TextButton(onClick={loadAll(session!!)},enabled=!adminDataLoading){Text(if(adminDataLoading)"Loading…" else "Refresh")};TextButton(onClick={secureSessionPrefs?.edit()?.clear()?.apply();session=null;password="";passwordVisible=false}){Text("Logout")}})},bottomBar={NavigationBar(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=0.97f),tonalElevation=8.dp){adminTabs.take(5).forEach{t->NavigationBarItem(selected=tab==t,onClick={tab=t;if(t=="Products")session?.let{refreshAdminProducts(it)}},icon={Text(when(t){"Dashboard"->"⌂";"Orders"->"▣";"Products"->"▤";"Categories"->"▦";else->"★"})},label={Text(t)})}}}){pad->
   Column(Modifier.fillMaxSize().padding(pad)){
    if(adminDataLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
     OutlinedTextField(value=jarvisTextCommand,onValueChange={jarvisTextCommand=it.take(500)},modifier=Modifier.weight(1f),singleLine=true,enabled=!jarvisCashbookSaving,placeholder={Text("JARVIS ko command likhein…")},keyboardOptions=KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Send),keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSend={val command=jarvisTextCommand.trim();if(command.isNotBlank()&&!jarvisCashbookSaving){jarvisTranscript=command;jarvisLastHandled="";jarvisTextCommand="";jarvisTextCommandPending=true;jarvisStatus="Text command samajh raha hoon…"}}))
     TextButton(onClick={val command=jarvisTextCommand.trim();if(command.isNotBlank()&&!jarvisCashbookSaving){jarvisTranscript=command;jarvisLastHandled="";jarvisTextCommand="";jarvisTextCommandPending=true;jarvisStatus="Text command samajh raha hoon…"}},enabled=jarvisTextCommand.isNotBlank()&&!jarvisCashbookSaving){Text("Send")}
     OutlinedButton(onClick={if(jarvisEnabled)startJarvisListening() else tab="Settings"},enabled=!jarvisCashbookSaving){Text(if(jarvisEnabled)"🎙 Mic" else "Mic")}
    }
    LazyRow(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),contentPadding=PaddingValues(horizontal=2.dp)){items(adminTabs.drop(5)){t->FilterChip(selected=tab==t,onClick={tab=t;if(t=="Inventory"||t=="Counter")session?.let{refreshAdminProducts(it)}},label={Text(t)})}}
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=2.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
     AnimatedContent(targetState=if(activeDataFailures.isNotEmpty()) "$tab data adhura hai: ${activeDataFailures.joinToString()}. Retry karein." else message,label="admin-action-feedback"){feedback->Text(feedback,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=if(activeDataFailures.isNotEmpty())MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,maxLines=2)}
     if(activeDataFailures.isNotEmpty()||loadFailed)TextButton(onClick={loadAll(session!!)},enabled=!adminDataLoading){Text(if(adminDataLoading)"Loading…" else "Retry $tab")}
    }
    Box(Modifier.weight(1f).fillMaxWidth()){
    AnimatedContent(targetState = tab, transitionSpec = { if (storeMotion.reducedMotion) fadeIn(animationSpec = tween(0)) togetherWith fadeOut(animationSpec = tween(0)) else (slideInHorizontally(initialOffsetX = { it / 7 }, animationSpec = tween(storeMotion.entranceDurationMs)) + fadeIn(animationSpec = tween(storeMotion.entranceDurationMs))) togetherWith (slideOutHorizontally(targetOffsetX = { -it / 10 }, animationSpec = tween((storeMotion.entranceDurationMs * 3 / 4).coerceAtLeast(1))) + fadeOut(animationSpec = tween((storeMotion.entranceDurationMs * 3 / 4).coerceAtLeast(1)))) }, label = "admin-main-screen-transition") { currentTab ->
     when(currentTab){
     "Dashboard"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
      item{StoreGlassSurface(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("YASEEN KIRANA STORE",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);Text("Store overview",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("Live snapshot from the latest loaded store data.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onPrimaryContainer)}}}
      item { AdminJarvisDashboardCard(
       enabled=jarvisEnabled,
       status=jarvisStatus,
       transcript=jarvisTranscript,
       reply=jarvisReply,
       onEnabledChange={enabled->
        if(enabled){
         if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
          jarvisEnabled=true
          jarvisPrefs.edit().putBoolean("enabled_v1",true).apply()
          jarvisStatus="JARVIS ON • Tap mic to speak"
          if(jarvisTtsReady)jarvisTts?.speak("Hi Shahrukh Bhai. Main taiyaar hoon. Bataiye aaj dukaan mein kya karna hai?",TextToSpeech.QUEUE_FLUSH,null,"jarvis_welcome")
         }else jarvisAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }else{
         jarvisEnabled=false
         jarvisPrefs.edit().putBoolean("enabled_v1",false).apply()
         jarvisStatus="JARVIS OFF • Microphone inactive"
         runCatching{jarvisTts?.stop()}
        }
       },
       onStartListening={startJarvisListening()},
       onAnswer={command->answerJarvis(command)},
       onOpenVoiceSettings={tab="Settings"},
       onClear={jarvisTranscript="";jarvisLastHandled="";jarvisReply=""}
      )}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){StorePremiumSurface(Modifier.weight(1f).clickable{tab="Orders"},shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Total Orders",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=orders.size,label="dashboard-orders-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}};StorePremiumSurface(Modifier.weight(1f).clickable{tab="Products"},shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Products",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=products.size,label="dashboard-products-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){StorePremiumSurface(Modifier.weight(1f).clickable{tab="Orders";orderStatusFilter="new"},shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Pending Orders",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=orders.count{it.optString("order_status") in listOf("new","accepted","processing")},label="dashboard-pending-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}};StorePremiumSurface(Modifier.weight(1f).clickable{tab="Complaints"},shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Complaints",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=complaints.size,label="dashboard-complaints-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}}
      item { AdminBusinessSnapshot(orders=orders,counterSales=counterSales,money=money) }
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){StorePremiumSurface(Modifier.weight(1f).clickable{tab="Categories"}.animateContentSize(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Categories",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=categories.size,label="dashboard-categories-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}};StorePremiumSurface(Modifier.weight(1f).clickable{tab="Inventory"}.animateContentSize(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Low Stock",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=products.count{it.optDouble("stock_qty",0.0)<=(lowStockThreshold.toDoubleOrNull()?:5.0)},label="dashboard-low-stock-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){StorePremiumSurface(Modifier.weight(1f).clickable{tab="Counter"},shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Offline Billing",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);Text("Open →",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}};StorePremiumSurface(Modifier.weight(1f).clickable{tab="Reports"},shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Sales Report",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);Text("Open →",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}
      item{Text("Order status",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){listOf("new","accepted","processing","out_for_delivery","completed","cancelled").forEach{st->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(st.replace('_',' ').replaceFirstChar{it.uppercase()});Text(orders.count{it.optString("order_status")==st}.toString(),fontWeight=FontWeight.Bold)}}}}
      item{Text("Quick access",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){adminTabs.drop(1).chunked(2).forEach{pair->Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){pair.forEach{dest->AnimatedVisibility(visible=true,enter=fadeIn()+slideInVertically(initialOffsetY={it/5}),modifier=Modifier.weight(1f)){StorePremiumSurface(modifier=Modifier.fillMaxWidth().heightIn(min=58.dp).clickable{tab=dest;if(dest=="Inventory"||dest=="Counter")session?.let{refreshAdminProducts(it)}},shape=RoundedCornerShape(14.dp)){Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(when(dest){"Orders"->"📦";"Customers"->"👥";"Products"->"🛍️";"Categories"->"🗂️";"Banners"->"🖼️";"Offers"->"🎁";"Festivals"->"🎉";"WhatsApp Import"->"💬";"Delivery"->"🚚";"Counter"->"🧾";"Inventory"->"📊";"Reports"->"📈";"Cashbook"->"📒";"Complaints"->"📝";"Reviews"->"⭐";"Feedback"->"💭";"Notifications"->"🔔";else->"⚙️"},style=MaterialTheme.typography.titleMedium);Text(dest,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.labelLarge);Text("Open →",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)}}}};if(pair.size==1)Spacer(Modifier.weight(1f))}}}}
     }
     "Customers"->{
      val customerGroups=orders.filter{it.optString("customer_mobile").isNotBlank()}.groupBy{it.optString("customer_mobile")}.entries.filter{entry->
       customerSearch.isBlank()||entry.key.contains(customerSearch,true)||entry.value.any{it.optString("customer_name").contains(customerSearch,true)}
      }.sortedByDescending{entry->entry.value.maxOfOrNull{it.optString("created_at")}?: ""}
      LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
       item{Text("Customer Directory",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Order records se unique customers aur unki purchase history.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
       item{OutlinedTextField(customerSearch,{customerSearch=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search customer name or mobile")})}
       item{Text("${customerGroups.size} customers found",style=MaterialTheme.typography.labelMedium)}
       items(customerGroups){entry->
        val customerOrders=entry.value.sortedByDescending{it.optString("created_at")}
        val latest=customerOrders.first()
        val totalSpend=customerOrders.sumOf{it.optDouble("total",0.0)}
        StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
         Text(latest.optString("customer_name").ifBlank{"Customer"},style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
         Text(entry.key)
         Text("${customerOrders.size} orders • Total ₹${String.format(Locale.US,"%.2f",totalSpend)}")
         Text("Latest: #${latest.optString("order_number")} • ${latest.optString("order_status").replace('_',' ')}",style=MaterialTheme.typography.bodySmall)
         TextButton(onClick={orderSearch=entry.key;orderStatusFilter="all";tab="Orders"}){Text("View customer orders")}
        }}
       }
       if(customerGroups.isEmpty())item{Text("Is search ke liye customer record nahi mila.",color=MaterialTheme.colorScheme.secondary)}
      }
     }
     "Orders"->LazyColumn(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
      item{OutlinedTextField(orderSearch,{orderSearch=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search order number, customer or mobile")})};item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){LazyRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(5.dp),contentPadding=PaddingValues(horizontal=2.dp)){items(listOf("all","new","accepted","processing","out_for_delivery","completed","cancelled")){st->FilterChip(selected=orderStatusFilter==st,onClick={orderStatusFilter=st},label={Text(if(st=="all")"All (${orders.size})" else "$st (${orders.count{it.optString("order_status")==st}})")})}};TextButton(onClick={val visible=orders.filter{o->(orderStatusFilter=="all"||o.optString("order_status")==orderStatusFilter)&&(orderSearch.isBlank()||o.optString("order_number").contains(orderSearch,true)||o.optString("customer_name").contains(orderSearch,true)||o.optString("customer_mobile").contains(orderSearch,true))};selectedOrderIds=if(selectedOrderIds.size==visible.size)emptySet() else visible.map{it.optString("id")}.toSet()},enabled=orders.isNotEmpty()){Text("Select")}}}
      item{
       val visibleOrders=orders.filter{o->(orderStatusFilter=="all"||o.optString("order_status")==orderStatusFilter)&&(orderSearch.isBlank()||o.optString("order_number").contains(orderSearch,true)||o.optString("customer_name").contains(orderSearch,true)||o.optString("customer_mobile").contains(orderSearch,true))}
       Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(selectedOrderIds.isNotEmpty()){
         Text("Selected: ${selectedOrderIds.size}",style=MaterialTheme.typography.labelMedium)
         Button(enabled=!busy&&orders.any{it.optString("id") in selectedOrderIds&&it.optString("order_status")=="new"},onClick={
          val s=session?:return@Button
          val targets=orders.filter{it.optString("id") in selectedOrderIds&&it.optString("order_status")=="new"}
          scope.launch{busy=true;var notificationFailures=0;try{targets.forEach{o->withContext(Dispatchers.IO){api.adminUpdateOrderStatus(o.optString("id"),"accepted",s)};if(!notifyCustomerForStatus(o.optString("id"),"accepted",s))notificationFailures++};selectedOrderIds=emptySet();message=targets.size.toString()+" new orders accepted."+(if(notificationFailures>0)" $notificationFailures customer notifications failed." else "");loadAll(s)}catch(e:Exception){message=e.message?: "Bulk accept failed";loadAll(s)}finally{busy=false}}
         },modifier=Modifier.fillMaxWidth()){Text("Accept selected new orders")}
         val advanceTargets=orders.filter{o->o.optString("id") in selectedOrderIds&&when(o.optString("order_status")){"new","accepted"->true;"processing"->!o.isNull("packing_verified_at");else->false}}
         val deliveryCount=advanceTargets.count{it.optString("order_status")=="processing"&&it.optString("order_type")=="home_delivery"}
         val pickupCount=advanceTargets.count{it.optString("order_status")=="processing"&&it.optString("order_type")=="pickup"}
         OutlinedButton(enabled=!busy&&advanceTargets.isNotEmpty(),onClick={
          val s=session?:return@OutlinedButton
          scope.launch{busy=true;var changed=0;var notificationFailures=0;try{
           advanceTargets.forEach{o->
            val next=when(o.optString("order_status")){"new"->"accepted";"accepted"->"processing";"processing"->if(o.optString("order_type")=="home_delivery")"out_for_delivery" else "completed";else->null}
            if(next!=null){withContext(Dispatchers.IO){api.adminUpdateOrderStatus(o.optString("id"),next,s)};if(!notifyCustomerForStatus(o.optString("id"),next,s))notificationFailures++;changed++}
           }
           selectedOrderIds=emptySet();message="${changed} selected orders advanced. Delivery: ${deliveryCount} sent out, pickup: ${pickupCount} completed."+(if(notificationFailures>0)" $notificationFailures customer notifications failed." else "");loadAll(s)
          }catch(e:Exception){message="${changed} orders updated before error: ${e.message?: "Bulk advance failed"}";loadAll(s)}
          finally{busy=false}
         }
         },modifier=Modifier.fillMaxWidth()){Text("Advance selected eligible orders (${advanceTargets.size})")}
        }
       }
      }
      items(orders.filter{o->(orderStatusFilter=="all"||o.optString("order_status")==orderStatusFilter)&&(orderSearch.isBlank()||o.optString("order_number").contains(orderSearch,true)||o.optString("customer_name").contains(orderSearch,true)||o.optString("customer_mobile").contains(orderSearch,true))}){o->val st=o.optString("order_status");Column(Modifier.fillMaxWidth()){AnimatedVisibility(visible=true,enter=fadeIn(animationSpec=tween(220))+slideInVertically(initialOffsetY={it/12},animationSpec=tween(220)),label="admin-order-card-enter"){StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=o.optString("id") in selectedOrderIds,onCheckedChange={checked->selectedOrderIds=if(checked)selectedOrderIds+o.optString("id") else selectedOrderIds-o.optString("id")});Text("Order #${o.optString("order_number")}",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)};AssistChip(onClick={selectedOrder=o},label={AnimatedContent(targetState=st,label="admin-order-status"){status->Text(status.replace('_',' '))}})}
       val orderQr = remember(o.optString("id"), o.optString("order_number")) { createOrderQrBitmap("YKS|ORDER|" + o.optString("id") + "|" + o.optString("order_number")) }
       orderQr?.let { qr -> StoreGlassSurface(Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(8.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){Image(bitmap=qr.asImageBitmap(),contentDescription="Order QR code",modifier=Modifier.size(96.dp));Text("ORDER QR",style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.secondary)}} }
       Text("${o.optString("customer_name")} • ${o.optString("customer_mobile")}")
       Text(if(o.optString("order_type")=="pickup")"Pickup • ${o.optString("pickup_time")}" else o.optString("delivery_address"),style=MaterialTheme.typography.bodySmall);if(o.optString("order_type")=="home_delivery"&&o.optString("delivery_slot_label").isNotBlank())Text("Delivery slot • ${o.optString("delivery_slot_label")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
       Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=9.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(verticalArrangement=Arrangement.spacedBy(2.dp)){Text("ORDER TOTAL",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onPrimaryContainer);Text(money.format(o.optDouble("total")),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.ExtraBold,color=MaterialTheme.colorScheme.onPrimaryContainer)};Column(horizontalAlignment=androidx.compose.ui.Alignment.End,verticalArrangement=Arrangement.spacedBy(2.dp)){Text(o.optString("payment_method").uppercase(Locale.US),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onPrimaryContainer);Text(o.optString("payment_status").replace('_',' '),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onPrimaryContainer)}}}
       val lines=o.optJSONArray("items")?:JSONArray();for(i in 0 until minOf(lines.length(),4)){val x=lines.optJSONObject(i)?:JSONObject();Text("• ${x.optString("product_name")} × ${x.optString("quantity")}",style=MaterialTheme.typography.bodySmall)}
       Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){TextButton(onClick={selectedOrder=o}){Text(if(st=="accepted"||st=="processing")"Details / Packing" else "Details / Bill")};when(st){"new"->Button(enabled=!busy,onClick={runOrderAction(o,"accepted")}){Text("Accept")};"accepted"->Button(enabled=!busy,onClick={runOrderAction(o,"processing")}){Text("Mark Prepared")};"processing"->{Button(enabled=!busy&&!o.isNull("packing_verified_at"),onClick={if(o.optString("order_type")=="home_delivery")runOrderAction(o,"out_for_delivery")else runOrderAction(o,"completed")}){Text(if(o.isNull("packing_verified_at"))"Packing Pending" else if(o.optString("order_type")=="home_delivery")"Out for Delivery" else "Complete Pickup")}};"out_for_delivery"->OutlinedButton(onClick={selectedOrder=o;otp=""}){Text("Verify OTP")}}
       }
      }}}}}
     }
     "Products"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{OutlinedTextField(productSearch,{productSearch=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search product, SKU / barcode or keyword")});Text("${products.size} products in catalogue",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Button(onClick={selectedProductImageUri=null;showAddProduct=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Product")};OutlinedButton(onClick={bulkCategoryId=categories.firstOrNull()?.optString("id").orEmpty();bulkPriceDrafts.clear();bulkStockDrafts.clear();bulkAvailabilityDrafts.clear();categories.firstOrNull()?.let{cat->products.filter{it.optString("category_id")==cat.optString("id")}.forEach{p->val id=p.optString("id");bulkPriceDrafts[id]=p.optString("price");bulkStockDrafts[id]=p.optString("stock_qty");bulkAvailabilityDrafts[id]=p.optBoolean("is_available",true)}}},modifier=Modifier.fillMaxWidth(),enabled=categories.isNotEmpty()){Text("Category-wise Bulk Price & Stock")}}
      items(products.filter { p ->
       productSearch.isBlank() || productSearch.trim().split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.any { term ->
        listOf(p.optString("name_en"), p.optString("name_hi"), p.optString("sku"), p.optString("search_keywords")).any { field -> field.contains(term, true) }
       }
      }) { p ->
       StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape=RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
         Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(12.dp), verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
          if (p.optString("image_url").isNotBlank() && p.optString("image_url") != "null") {
           Surface(Modifier.size(68.dp), shape=RoundedCornerShape(14.dp), color=MaterialTheme.colorScheme.surfaceVariant) {
            AsyncImage(model=p.optString("image_url"), contentDescription=p.optString("name_hi").ifBlank{p.optString("name_en")}, modifier=Modifier.fillMaxSize(), contentScale=androidx.compose.ui.layout.ContentScale.Crop)
           }
          } else {
           Surface(Modifier.size(68.dp), shape=RoundedCornerShape(14.dp), color=MaterialTheme.colorScheme.surfaceVariant) {
            Box(contentAlignment=androidx.compose.ui.Alignment.Center) { Text("📦",style=MaterialTheme.typography.headlineSmall) }
           }
          }
          Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(3.dp)) {
           Text(p.optString("name_hi").ifBlank { p.optString("name_en") }, fontWeight=FontWeight.Bold, style=MaterialTheme.typography.titleMedium)
           Text("₹${p.optString("price")}  •  Stock ${p.optString("stock_qty")} ${p.optString("unit")}", style=MaterialTheme.typography.bodyMedium, color=MaterialTheme.colorScheme.onSurfaceVariant)
           if (p.optString("sku").isNotBlank()) Text("SKU: ${p.optString("sku")}", style=MaterialTheme.typography.labelSmall, color=MaterialTheme.colorScheme.secondary)
          }
          Surface(shape=RoundedCornerShape(50), color=if(p.optBoolean("is_available")) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
           Text(if(p.optBoolean("is_available")) "ACTIVE" else "HIDDEN", Modifier.padding(horizontal=10.dp, vertical=6.dp), style=MaterialTheme.typography.labelSmall, fontWeight=FontWeight.Bold, color=if(p.optBoolean("is_available")) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
          }
         }
         HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
         Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
          TextButton(onClick={
           selectedProductImageUri=null;editProduct=p;editPrice=p.optString("price");editStock=p.optString("stock_qty");editNameEn=p.optString("name_en").takeUnless{it=="null"}.orEmpty();editNameHi=p.optString("name_hi").takeUnless{it=="null"}.orEmpty();editDescription=p.optString("description_hi").takeUnless{it=="null"}.orEmpty();editImageUrl=p.optString("image_url").takeUnless{it=="null"}.orEmpty();editUnit=p.optString("unit","piece").takeUnless{it=="null"}.orEmpty();editMrp=p.optString("mrp").takeUnless{it=="null"}.orEmpty();editSku=p.optString("sku").takeUnless{it=="null"}.orEmpty();editPurchaseCost=p.optString("purchase_cost").takeUnless{it=="null"}.orEmpty();editExpiry=p.optString("expires_on").takeUnless{it=="null"}.orEmpty();editKeywords=(p.optJSONArray("search_keywords")?.let{arr->(0 until arr.length()).mapNotNull{idx->arr.optString(idx).takeIf{v->v.isNotBlank()&&v!="null"}}.joinToString(", ")}?:p.optString("search_keywords").takeUnless{it=="null"}.orEmpty())
          }) { Text("Quick Edit") }
          TextButton(onClick={openPricingEditor(p)}) { Text("Pricing") }
          TextButton(onClick={toggleAdminFlag("store_products",p,"is_available")}) { Text(if(p.optBoolean("is_available")) "Hide" else "Show") }
         }
        }
       }
      }
     }
     "Categories"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{Button(onClick={newCategoryEn="";newCategoryHi="";newCategorySlug="";newCategoryParentId="";newCategoryDescriptionHi="";newCategoryDescriptionEn="";showAddCategory=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Category / Subcategory")};Text("Main category aur uske neeche subcategory banayein. Change storefront order with arrows.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      items(categories.sortedBy { it.optInt("sort_order") }) { row ->
       StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape=RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
         Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
          Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(3.dp)) {
           Text(row.optString("name_hi").ifBlank { row.optString("name_en") }, fontWeight=FontWeight.Bold, style=MaterialTheme.typography.titleMedium)
           Text((if(row.optString("parent_id").isNotBlank() && row.optString("parent_id")!="null") "↳ Subcategory • " else "Main category • ")+"Storefront order: ${row.optInt("sort_order")}", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Surface(shape=RoundedCornerShape(50), color=if(row.optBoolean("is_active")) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
           Text(if(row.optBoolean("is_active")) "ACTIVE" else "HIDDEN", Modifier.padding(horizontal=10.dp, vertical=6.dp), style=MaterialTheme.typography.labelSmall, fontWeight=FontWeight.Bold, color=if(row.optBoolean("is_active")) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
          }
         }
         HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
         Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
          Row(horizontalArrangement=Arrangement.spacedBy(2.dp)) {
           TextButton(onClick={moveCategory(row,-1)}) { Text("↑") }
           TextButton(onClick={moveCategory(row,1)}) { Text("↓") }
          }
          TextButton(onClick={editingCategory=row;categoryDescriptionDraft=row.optString("description_hi");categoryDescriptionEnDraft=row.optString("description_en");categoryImageDraft=row.optString("image_url");categoryParentDraft=row.optString("parent_id").takeUnless{it=="null"}.orEmpty();selectedProductImageUri=null}) { Text("Edit details") }
          TextButton(onClick={toggleAdminFlag("store_categories",row,"is_active")}) { Text(if(row.optBoolean("is_active")) "Hide" else "Show") }
         }
        }
       }
      }
     }
     "Banners"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Button(onClick={showAddBanner=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Banner")}};items(banners){row->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(row.optString("title"),fontWeight=FontWeight.Bold);Text(row.optString("subtitle"),style=MaterialTheme.typography.bodySmall);Text("${row.optString("placement")} • Order ${row.optInt("sort_order")} • "+if(row.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};Column{TextButton(onClick={selectedBannerImageUri=null;editBanner=row;editBannerTitle=row.optString("title");editBannerSubtitle=row.optString("subtitle");editBannerImage=row.optString("image_url");editBannerMobileImage=row.optString("mobile_image_url");editBannerLink=row.optString("link_url");editBannerPlacement=row.optString("placement","home_hero");editBannerSort=row.optString("sort_order","0")}){Text("Edit")};TextButton(onClick={toggleAdminFlag("store_banners",row,"is_active")}){Text(if(row.optBoolean("is_active",true))"Deactivate" else "Activate")}}}}}}
     "Offers"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Button(onClick={showAddOffer=true;newOfferTitle="";newOfferDescription="";newOfferMinimum="500";newOfferRewardPrice="0";newOfferKind="discounted_product";newOfferProductId="";newOfferCode="";newOfferStartsAt="";newOfferEndsAt=""},modifier=Modifier.fillMaxWidth()){Text("＋ Add / Replace Active Offer")}};items(offers){row->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(row.optString("title"),fontWeight=FontWeight.Bold);Text(row.optString("description"),style=MaterialTheme.typography.bodySmall);Text(if(row.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};TextButton(onClick={toggleAdminFlag("store_offers",row,"is_active")}){Text(if(row.optBoolean("is_active",true))"Deactivate" else "Activate")}}}}}
     "Delivery"->LazyColumn(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{DeliverySlotManager(api,session!!){message=it}};item{Text("Live Delivery Control",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Shop map origin: $shopLatitude, $shopLongitude");Text("Out for Delivery par location sharing automatically start hoti hai.");if(ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED&&ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){Text("Live location ke liye app ko Location permission dein.",color=MaterialTheme.colorScheme.error);OutlinedButton(onClick={deliveryLocationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))},modifier=Modifier.fillMaxWidth()){Text("Grant location permission")}}};items(orders.filter{it.optString("order_status")=="out_for_delivery"&&it.optString("order_type")=="home_delivery"}){o->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Order #${o.optString("order_number")} • ${o.optString("customer_name")}",fontWeight=FontWeight.Bold);Text(o.optString("delivery_address"),style=MaterialTheme.typography.bodyMedium);Button(onClick={trackingOrderId=if(trackingOrderId==o.optString("id"))null else o.optString("id")}){Text(if(trackingOrderId==o.optString("id"))"Stop location sharing" else "Start live location sharing")};Text(if(trackingOrderId==o.optString("id"))"Location sharing active while this screen remains open." else "Tap to share current delivery location.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}}}
     "Counter"->Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
      StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("OFFLINE POS • ADMIN",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);Text("Offline Sale / Counter Billing",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Fast counter checkout • product, barcode, custom items aur payment ek jagah.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
      if(jarvisEnabled){ElevatedCard(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp)){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("JARVIS Voice Billing",fontWeight=FontWeight.Bold);Text("Boliye: 2 kilo shakkar, 5 kilo chawal. JARVIS bill preview banayega; save aap manually confirm karenge.",style=MaterialTheme.typography.bodySmall);if(jarvisCounterStatus.isNotBlank())Text(jarvisCounterStatus,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary);Button(onClick={startJarvisListening()},modifier=Modifier.fillMaxWidth()){Text("🎙 Speak items for bill")}}}}
      StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("CUSTOMER DETAILS",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);OutlinedTextField(counterName,{counterName=it},Modifier.fillMaxWidth(),label={Text("Customer name (optional)")});OutlinedTextField(counterMobile,{counterMobile=it.filter(Char::isDigit).take(15)},Modifier.fillMaxWidth(),label={Text("Mobile (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone));OutlinedTextField(counterNotes,{counterNotes=it},Modifier.fillMaxWidth(),label={Text("Bill notes (optional)")},singleLine=true)}}
      Text("ADD STORE PRODUCT",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
      OutlinedTextField(counterProductSearch,{counterProductSearch=it;counterMenu=true},Modifier.fillMaxWidth(),label={Text("Product Search • Name / SKU / Barcode")},singleLine=true)
       Box{OutlinedButton(onClick={counterMenu=true},modifier=Modifier.fillMaxWidth()){Text(counterProduct?.optString("name_hi").orEmpty().ifBlank{counterProduct?.optString("name_en")?: "Select product"})};DropdownMenu(expanded=counterMenu,onDismissRequest={counterMenu=false}){products.filter{p->p.optBoolean("is_available",true)&&(counterProductSearch.isBlank()||listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku")).any{it.contains(counterProductSearch.trim(),true)})}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={counterProduct=p;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterMenu=false;counterPricingLoading=true;scope.launch{try{val data=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","product_id,pricing_mode,single_unit_price,bundle_quantity,bundle_price,custom_weight_enabled,custom_weight_rate_per_kg,custom_weight_min_grams,custom_weight_max_grams,custom_weight_step_grams",session!!,"&product_id=eq.${p.optString("id")}&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,is_active,sort_order",session!!,"&product_id=eq.${p.optString("id")}&is_active=eq.true&order=sort_order.asc"))};counterProductPricing=data.first.optJSONObject(0);counterWeightOptions=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)}.filter{it.optString("option_kind")=="weight"}}catch(e:Exception){message="Product pricing load nahi hui: ${e.message?: "Try again"}"}finally{counterPricingLoading=false}}})}}}
      OutlinedTextField(counterQty,{counterQty=it},Modifier.fillMaxWidth(),label={Text("Quantity / Packs")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        if(counterWeightOptions.isNotEmpty()||counterProductPricing?.optBoolean("custom_weight_enabled")==true){
         val chosenWeight=counterWeightOptions.firstOrNull{it.optString("id")==counterWeightChoice}
         Box{OutlinedButton(onClick={counterWeightMenu=true},modifier=Modifier.fillMaxWidth()){Text(chosenWeight?.optString("label")?:if(counterWeightChoice=="custom")"Custom weight" else "Select weight / pack rate")};DropdownMenu(expanded=counterWeightMenu,onDismissRequest={counterWeightMenu=false}){DropdownMenuItem(text={Text("Regular unit rate")},onClick={counterWeightChoice="";counterWeightMenu=false});counterWeightOptions.forEach{option->DropdownMenuItem(text={Text(option.optString("label")+" · ₹"+money.format(option.optDouble("price")))},onClick={counterWeightChoice=option.optString("id");counterWeightMenu=false})};if(counterProductPricing?.optBoolean("custom_weight_enabled")==true)DropdownMenuItem(text={Text("Custom grams")},onClick={counterWeightChoice="custom";counterWeightMenu=false})}}
         if(counterWeightChoice=="custom")OutlinedTextField(counterWeightGrams,{counterWeightGrams=it.filter(Char::isDigit).take(5)},modifier=Modifier.fillMaxWidth(),label={Text("Custom weight in grams")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
        }
       counterProductPricing?.let{pr->if(pr.optString("pricing_mode")=="quantity"){val q=counterQty.toIntOrNull()?:1;val single=pr.optDouble("single_unit_price",counterProduct?.optDouble("price")?:0.0);val bundleQty=pr.optInt("bundle_quantity");val bundlePrice=pr.optDouble("bundle_price");val total=if(q>0&&bundleQty>1&&bundlePrice>=0)q/bundleQty*bundlePrice+(q%bundleQty)*single else q*single;Text("Single ₹${"%.2f".format(Locale.US,single)} · $bundleQty pieces ₹${"%.2f".format(Locale.US,bundlePrice)} · Total ₹${"%.2f".format(Locale.US,total)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}else if(pr.optBoolean("custom_weight_enabled"))Text("Custom weight rate ₹${"%.2f".format(Locale.US,pr.optDouble("custom_weight_rate_per_kg"))} / kg",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}?:run{if(counterPricingLoading)Text("Product pricing load ho rahi hai...",style=MaterialTheme.typography.bodySmall)}
       Button(enabled=counterProduct!=null&&counterQty.toDoubleOrNull()!=null&&counterQty.toDouble()>0&&!counterPricingLoading&&(counterWeightChoice!="custom"||counterWeightGrams.toIntOrNull()!=null),onClick={val p=counterProduct!!;val quantity=counterQty.toDouble();val pr=counterProductPricing;val selected=counterWeightOptions.firstOrNull{it.optString("id")==counterWeightChoice};val unit:String;val unitPrice:Double;if(selected!=null){unit=selected.optString("label",p.optString("unit","piece"));unitPrice=selected.optDouble("price",p.optDouble("price"))}else if(counterWeightChoice=="custom"){val grams=counterWeightGrams.toIntOrNull()?:0;val min=pr?.optInt("custom_weight_min_grams",100)?:100;val max=pr?.optInt("custom_weight_max_grams",0)?:0;val step=(pr?.optInt("custom_weight_step_grams",50)?:50).coerceAtLeast(1);if(grams<min||(max>0&&grams>max)||(grams-min)%step!=0){message="Weight allowed range aur step ke hisaab se bharein.";return@Button};unit="${grams}g";unitPrice=kotlin.math.round(pr!!.optDouble("custom_weight_rate_per_kg")*grams/10.0)/100.0}else{unit=p.optString("unit","piece");val single=if(pr?.optString("pricing_mode")=="quantity")pr.optDouble("single_unit_price",p.optDouble("price")) else p.optDouble("price");val bundleQty=if(pr?.optString("pricing_mode")=="quantity")pr.optInt("bundle_quantity") else 0;val bundlePrice=pr?.optDouble("bundle_price")?:0.0;val wholeQty=quantity.toInt();val tiered=pr?.optString("pricing_mode")=="quantity"&&quantity==wholeQty.toDouble()&&bundleQty>1&&bundlePrice>=0;val total=if(tiered)wholeQty/bundleQty*bundlePrice+(wholeQty%bundleQty)*single else quantity*single;unitPrice=total/quantity};val line=JSONObject().put("product_id",p.optString("id")).put("product_name",p.optString("name_hi").ifBlank{p.optString("name_en")}).put("unit",unit).put("quantity",quantity).put("unit_price",unitPrice);counterLines=counterLines+line;counterProduct=null;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterQty="1"}){Text("Add product to bill")}
       OutlinedButton(onClick={
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener{barcode->
                val code=barcode.rawValue.orEmpty().trim()
                if(code.isBlank()){message="Barcode read nahi ho paya. Dobara scan karein."}
                else scope.launch {
                    val product=products.firstOrNull{it.optString("sku").equals(code,true)}
                    if(product!=null){
                        counterProduct=product;counterProductSearch=code;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterPricingLoading=true
                        try{
                            val data=withContext(Dispatchers.IO){
                                Pair(
                                    api.adminTable("store_product_pricing","product_id,pricing_mode,single_unit_price,bundle_quantity,bundle_price,custom_weight_enabled,custom_weight_rate_per_kg,custom_weight_min_grams,custom_weight_max_grams,custom_weight_step_grams",session!!,"&product_id=eq.${product.optString("id")}&limit=1"),
                                    api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,is_active,sort_order",session!!,"&product_id=eq.${product.optString("id")}&is_active=eq.true&order=sort_order.asc")
                                )
                            }
                            counterProductPricing=data.first.optJSONObject(0)
                            counterWeightOptions=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)}.filter{it.optString("option_kind")=="weight"}
                            message="Barcode product mil gaya. Pack/rate select karke Add product to bill dabayein."
                        }catch(e:Exception){message="Product pricing load nahi hui: ${e.message?: "Retry karein"}"}
                        finally{counterPricingLoading=false}
                    }else{
                        counterCustomBarcode=code
                        val prefs=context.getSharedPreferences("admin_counter_barcode_cache",0)
                        val cache=runCatching{JSONObject(prefs.getString("items","{}")?:"{}")}.getOrDefault(JSONObject())
                        var saved=cache.optJSONObject(code)
                        if(saved==null){
                            saved=runCatching{
                                withContext(Dispatchers.IO){
                                    api.adminTable("store_counter_barcode_items","barcode,product_name,unit,unit_price",session!!,"&barcode=eq.${java.net.URLEncoder.encode(code,"UTF-8")}&limit=1").optJSONObject(0)
                                }
                            }.getOrNull()
                        }
                        val savedRow=saved
                        if(savedRow!=null){
                            cache.put(code,JSONObject(savedRow.toString()));prefs.edit().putString("items",cache.toString()).apply()
                            counterLines=counterLines+JSONObject().put("product_name",savedRow.optString("product_name")).put("unit",savedRow.optString("unit","piece")).put("quantity",1).put("unit_price",savedRow.optDouble("unit_price")).put("is_custom",true)
                            message="Saved barcode: ${savedRow.optString("product_name")} bill mein add ho gaya."
                            runCatching{withContext(Dispatchers.IO){api.upsertCounterBarcode(code,savedRow.optString("product_name"),savedRow.optString("unit","piece"),savedRow.optDouble("unit_price"),session!!)}}
                        }else{
                            counterCustomName="";counterCustomUnit="piece";counterCustomQty="1";counterCustomPrice=""
                            val openFoodFacts=withContext(Dispatchers.IO){lookupOpenFoodFactsBarcode(code)}
                            if(openFoodFacts!=null){
                                counterCustomName=openFoodFacts.optString("product_name")
                                counterCustomUnit=openFoodFacts.optString("unit","piece")
                                message="Free product database se naam mila. Apni shop ka selling price bharein, phir Add custom item karein."
                            }else message="Naya barcode mila. Item ka naam aur apni shop ka price ek baar bharein; agli baar auto add hoga."
                        }
                    }
                }
            }
            .addOnCanceledListener{message="Barcode scan cancelled."}
            .addOnFailureListener{message=it.message?: "Barcode scanner unavailable."}
    },modifier=Modifier.fillMaxWidth()){Text("Scan product barcode (SKU / saved custom barcode)")}
        Text("CUSTOM ITEM & BARCODE",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
        OutlinedTextField(counterCustomBarcode,{counterCustomBarcode=it},Modifier.fillMaxWidth(),label={Text("Barcode (optional · scan or enter)")},singleLine=true)
        OutlinedTextField(counterCustomName,{counterCustomName=it},Modifier.fillMaxWidth(),label={Text("Custom item name")},singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(counterCustomQty,{counterCustomQty=it},Modifier.weight(1f),label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true);OutlinedTextField(counterCustomUnit,{counterCustomUnit=it},Modifier.weight(1f),label={Text("Unit")},singleLine=true)}
        OutlinedTextField(counterCustomPrice,{counterCustomPrice=it},Modifier.fillMaxWidth(),label={Text("Custom unit price ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
        Button(enabled=counterCustomName.isNotBlank()&&counterCustomQty.toDoubleOrNull()?.let{it.isFinite()&&it>0}==true&&counterCustomUnit.isNotBlank()&&counterCustomPrice.toDoubleOrNull()?.let{it.isFinite()&&it>=0}==true,onClick={val barcode=counterCustomBarcode.trim();val itemName=counterCustomName.trim();val itemUnit=counterCustomUnit.trim();val itemPrice=counterCustomPrice.toDouble();counterLines=counterLines+JSONObject().put("product_name",itemName).put("unit",itemUnit).put("quantity",counterCustomQty.toDouble()).put("unit_price",itemPrice).put("is_custom",true);if(barcode.isNotBlank()){val row=JSONObject().put("barcode",barcode).put("product_name",itemName).put("unit",itemUnit).put("unit_price",itemPrice);val prefs=context.getSharedPreferences("admin_counter_barcode_cache",0);val cache=runCatching{JSONObject(prefs.getString("items","{}")?:"{}")}.getOrDefault(JSONObject());cache.put(barcode,row);prefs.edit().putString("items",cache.toString()).apply();scope.launch{try{withContext(Dispatchers.IO){api.upsertCounterBarcode(barcode,itemName,itemUnit,itemPrice,session!!)};message="Custom item bill mein add hua aur barcode cloud mein save ho gaya."}catch(e:Exception){message="Item bill mein add hua. Barcode is device par save hai; cloud sync failed: ${e.message?: "retry later"}"}}};counterCustomBarcode="";counterCustomName="";counterCustomQty="1";counterCustomUnit="piece";counterCustomPrice=""}){Text("Add custom item")}
        OutlinedTextField(counterPreviousBalance,{counterPreviousBalance=it.filter{ch->ch.isDigit()||ch=='.'}.let{raw->val dot=raw.indexOf('.');if(dot<0)raw else raw.substring(0,dot+1)+raw.substring(dot+1).replace(".","")}},Modifier.fillMaxWidth(),label={Text("Pichla Bakaya (optional · ₹)")},placeholder={Text("Nahi hai to blank chhodein")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                Column(Modifier.animateContentSize(),verticalArrangement=Arrangement.spacedBy(8.dp)){counterLines.forEachIndexed{index,line->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(line.optString("product_name"),fontWeight=FontWeight.SemiBold);Text(if(line.optBoolean("is_custom"))"Custom item" else "Catalogue product",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)};TextButton(onClick={counterLines=counterLines.filterIndexed{itemIndex,_->itemIndex!=index}}){Text("Remove")}}
          Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(line.optString("quantity"),{raw->val q=raw.toDoubleOrNull();if(q!=null&&q.isFinite()&&q>0)counterLines=counterLines.toMutableList().also{it[index]=JSONObject(line.toString()).put("quantity",q)}},Modifier.weight(1f),label={Text("Qty")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(line.optString("unit_price"),{raw->val price=raw.toDoubleOrNull();if(price!=null&&price.isFinite()&&price>=0)counterLines=counterLines.toMutableList().also{it[index]=JSONObject(line.toString()).put("unit_price",price)}},Modifier.weight(1f),label={Text("Rate ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
          Text("Line total: "+money.format(line.optDouble("quantity")*line.optDouble("unit_price")),fontWeight=FontWeight.Bold)
        }}}}
        Button(enabled=counterLines.isNotEmpty()&&(counterPreviousBalance.isBlank()||counterPreviousBalance.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&!busy,onClick={val previousDue=counterPreviousBalance.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0.0}?:0.0;val total=counterLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}+previousDue;val items=JSONArray();counterLines.forEach{items.put(JSONObject(it.toString()))};val breakdown=JSONArray();listOf("cash" to counterSplitCash,"upi" to counterSplitUpi,"card" to counterSplitCard,"credit" to counterSplitCredit).forEach{(method,raw)->raw.toDoubleOrNull()?.takeIf{it>0.0}?.let{breakdown.put(JSONObject().put("method",method).put("amount",it))}};val held=JSONObject().put("customer_name",counterName).put("customer_mobile",counterMobile).put("payment_method",counterMethod).put("payment_status",counterPayment).put("payment_breakdown",breakdown.toString()).put("notes",counterNotes).put("previous_balance",previousDue).put("items",items.toString()).put("total",total);heldCounterBills.add(0,held);persistHeldCounterBills();counterLines=emptyList();counterPreviousBalance="";counterName="";counterMobile="";counterNotes="";counterMethod="cash";counterSplitCash="0";counterSplitUpi="0";counterSplitCard="0";counterSplitCredit="0";message="Bill hold ho gaya."},modifier=Modifier.fillMaxWidth()){Text("Hold Current Bill")}
        if(heldCounterBills.isNotEmpty()){
         Text("Held Bills ("+heldCounterBills.size+")",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
         heldCounterBills.forEachIndexed{index,held->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(held.optString("customer_name").ifBlank{"Walk-in Customer"},fontWeight=FontWeight.Bold);Text(JSONArray(held.optString("items","[]")).length().toString()+" items · "+money.format(held.optDouble("total")),style=MaterialTheme.typography.bodySmall);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
          Button(enabled=counterLines.isEmpty()&&!busy,onClick={val items=JSONArray(held.optString("items","[]"));counterLines=(0 until items.length()).mapNotNull{items.optJSONObject(it)?.let{row->JSONObject(row.toString())}};counterName=held.optString("customer_name");counterMobile=held.optString("customer_mobile");counterPreviousBalance=held.optString("previous_balance","").takeIf{it!="0"&&it!="0.0"}?: "";counterNotes=held.optString("notes");counterMethod=held.optString("payment_method","cash");counterPayment=held.optString("payment_status","paid");val rows=JSONArray(held.optString("payment_breakdown","[]"));counterSplitCash=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.firstOrNull{it.optString("method")=="cash"}?.optString("amount")?:"0";counterSplitUpi=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.firstOrNull{it.optString("method")=="upi"}?.optString("amount")?:"0";counterSplitCard=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.firstOrNull{it.optString("method")=="card"}?.optString("amount")?:"0";counterSplitCredit=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.firstOrNull{it.optString("method")=="credit"}?.optString("amount")?:"0";heldCounterBills.removeAt(index);persistHeldCounterBills();message="Held bill resume ho gaya."}){Text("Resume")}
          TextButton(onClick={heldCounterBills.removeAt(index);persistHeldCounterBills()}){Text("Delete")}
         }}}}
        }

       val counterPreviousBalanceValid=counterPreviousBalance.isBlank()||counterPreviousBalance.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true;val counterPreviousBalanceAmount=counterPreviousBalance.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0.0}?:0.0;val counterBillTotal=counterLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}+counterPreviousBalanceAmount;val counterSplitRows=listOf("cash" to counterSplitCash,"upi" to counterSplitUpi,"card" to counterSplitCard,"credit" to counterSplitCredit).mapNotNull{(method,raw)->raw.toDoubleOrNull()?.takeIf{it>0.0}?.let{method to it}};val counterSplitTotal=counterSplitRows.sumOf{it.second};val counterSplitHasCredit=counterSplitRows.any{it.first=="credit"};val counterSplitValid=counterSplitRows.size>=2&&kotlin.math.abs(counterSplitTotal-counterBillTotal)<0.01
       val counterQrPayableAmount=if(counterMethod=="split"){counterSplitUpi.toDoubleOrNull()?.takeIf{it>0.0}?:counterBillTotal}else counterBillTotal;val counterBillUpiPayload=remember(counterBillTotal,counterQrPayableAmount,counterMethod,upiId,payeeName,upiEnabled){if(upiEnabled&&counterQrPayableAmount.isFinite()&&counterQrPayableAmount>0)createUpiPaymentPayload(upiId,payeeName,counterQrPayableAmount,"Yaseen Kirana counter bill") else null}
       val counterBillUpiQr=remember(counterBillUpiPayload){counterBillUpiPayload?.let(::createOrderQrBitmap)}
       StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("BILL SUMMARY",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);Text("Items subtotal: ₹"+ "%.2f".format(Locale.US,counterLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}),style=MaterialTheme.typography.bodySmall);if(counterPreviousBalanceAmount>0.0)Text("Pichla Bakaya: ₹"+ "%.2f".format(Locale.US,counterPreviousBalanceAmount),style=MaterialTheme.typography.bodySmall);Text("Grand total: ₹"+ "%.2f".format(Locale.US,counterBillTotal),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);if(!counterPreviousBalanceValid)Text("Pichla bakaya valid amount mein bharein ya blank chhodein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)}}
       if(counterBillTotal>0.0 && counterQrPayableAmount>0.0){
        StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(14.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
         Text("Counter Bill UPI QR",fontWeight=FontWeight.Bold)
         if(counterBillUpiQr!=null){
          Image(bitmap=counterBillUpiQr.asImageBitmap(),contentDescription="UPI QR for optional payment of counter bill",modifier=Modifier.size(190.dp))
          Text("Scan karke ₹"+ "%.2f".format(Locale.US,counterQrPayableAmount)+" UPI se pay karein.",style=MaterialTheme.typography.bodyMedium)
          Text(if(counterMethod=="split")"Split bill mein QR sirf UPI wale hissa ka hai. Baaki payment breakdown alag rahega." else "Yeh optional UPI QR hai. Cash / Card / Udhar selection change nahi hota; customer chahe to isi QR se UPI pay kar sakta hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
         }
         else Text(if(!upiEnabled)"UPI payments Settings mein disabled hain." else if(counterMethod=="split"&&counterQrPayableAmount<=0)"Split payment mein UPI amount enter karein." else "UPI QR ke liye Settings mein valid UPI ID save karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
        }}
       }
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Generate UPI QR for any amount",fontWeight=FontWeight.Bold)
        OutlinedTextField(value=counterQrAmount,onValueChange={counterQrAmount=it.filter{ch->ch.isDigit()||ch=='.'}.let{raw->val dot=raw.indexOf('.');if(dot<0)raw else raw.substring(0,dot+1)+raw.substring(dot+1).replace(".","")}},modifier=Modifier.fillMaxWidth(),label={Text("Amount in ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        OutlinedTextField(value=upiQrCustomerName,onValueChange={upiQrCustomerName=it.take(60)},modifier=Modifier.fillMaxWidth(),label={Text("Customer name (optional)")},singleLine=true)
        OutlinedTextField(value=upiQrPurpose,onValueChange={upiQrPurpose=it.take(70)},modifier=Modifier.fillMaxWidth(),label={Text("Payment note (optional, e.g. Purani Udhari)")},singleLine=true)
        val customCounterAmount=counterQrAmount.toDoubleOrNull()
        val customCounterPayload=remember(counterQrAmount,upiId,payeeName,upiEnabled){if(upiEnabled&&customCounterAmount!=null)createUpiPaymentPayload(upiId,payeeName,customCounterAmount,"Yaseen Kirana custom payment") else null}
        val customCounterQr=remember(customCounterPayload){customCounterPayload?.let(::createOrderQrBitmap)}
        Button(enabled=upiEnabled&&customCounterAmount!=null&&customCounterAmount.isFinite()&&customCounterAmount>0.0&&upiId.isNotBlank(),onClick={val amount=customCounterAmount!!;val note=(listOf(upiQrPurpose.trim(),upiQrCustomerName.trim()).filter{it.isNotBlank()}.joinToString(" - ").ifBlank{"Yaseen Kirana Store Payment"}).take(80);val payload=createUpiPaymentPayload(upiId,payeeName,amount,note);if(payload!=null){shareableUpiQrBitmap=createShareableUpiQrBitmap(payload,amount,upiQrCustomerName.trim(),upiQrPurpose.trim(),upiId);showCounterCustomQr=true;upiQrImageMessage="High-quality QR image ready."}else upiQrImageMessage="Valid UPI ID aur amount check karein."},modifier=Modifier.fillMaxWidth()){Text("Generate QR Image")}
        if(showCounterCustomQr){if(shareableUpiQrBitmap!=null){
          Image(bitmap=shareableUpiQrBitmap!!.asImageBitmap(),contentDescription="High-resolution shareable UPI payment QR image",modifier=Modifier.fillMaxWidth().heightIn(max=390.dp).align(androidx.compose.ui.Alignment.CenterHorizontally))
          Text("Amount: ₹"+ "%.2f".format(Locale.US,customCounterAmount!!),modifier=Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally),fontWeight=FontWeight.Bold)
          Text("QR image 1200 × 1480 PNG · original UPI amount encoded",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
           OutlinedButton(onClick={upiQrImageSaveLauncher.launch("yaseen-kirana-upi-"+customCounterAmount!!.toInt()+".png")},modifier=Modifier.weight(1f)){Text("Save PNG")}
           Button(onClick={runCatching{
             val file=File(context.cacheDir,"yaseen-kirana-upi-"+System.currentTimeMillis()+".png")
             file.outputStream().use{shareableUpiQrBitmap!!.compress(Bitmap.CompressFormat.PNG,100,it)}
             val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
             val send=Intent(Intent.ACTION_SEND).apply{type="image/png";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_SUBJECT,"Yaseen Kirana Store UPI Payment");putExtra(Intent.EXTRA_TEXT,"UPI payment QR · ₹"+String.format(Locale.US,"%.2f",customCounterAmount!!));addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)}
             context.startActivity(Intent.createChooser(send,"Share UPI QR image"))
           }.onFailure{upiQrImageMessage="Share failed: "+(it.message?:"unknown error")}},modifier=Modifier.weight(1f)){Text("Share Image")}
          }
          if(upiQrImageMessage.isNotBlank())Text(upiQrImageMessage,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
          Text("WhatsApp par original quality ke liye PNG ko Document ke roop mein share karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
         }else Text("Amount enter karein aur Settings mein UPI ID enable/save karein.",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
       }}

       if(counterReceipt.isNotBlank())OutlinedButton(onClick={val share=Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,counterReceipt)};context.startActivity(Intent.createChooser(share,"Share counter receipt"))},modifier=Modifier.fillMaxWidth()){Text("Share last receipt")}
       if(counterReceipt.isNotBlank())StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(12.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){Image(bitmap=counterReceiptLogo.asImageBitmap(),contentDescription="Yaseen Kirana Store bill logo",modifier=Modifier.fillMaxWidth().heightIn(max=180.dp));Text(counterReceipt,modifier=Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodySmall);if(counterReceiptQr!=null&&counterReceiptQrAmount>0.0){Divider();Text("Scan & Pay via UPI · ₹"+ "%.2f".format(Locale.US,counterReceiptQrAmount),fontWeight=FontWeight.Bold);Image(bitmap=counterReceiptQr!!.asImageBitmap(),contentDescription="UPI QR printed on counter receipt",modifier=Modifier.size(220.dp));Text("Scan karke UPI app mein payee aur amount verify karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}}
       if(counterReceipt.isNotBlank())OutlinedButton(onClick={counterReceiptPdfLauncher.launch("Yaseen_Counter_Receipt.pdf")},modifier=Modifier.fillMaxWidth()){Text("Save / Print Counter Receipt PDF")}
       if(counterReceipt.isNotBlank())OutlinedButton(onClick={runCatching{val bitmap=createAdminReceiptBitmap(counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount);PrintHelper(context).apply{scaleMode=PrintHelper.SCALE_MODE_FIT}.printBitmap("Yaseen Counter Receipt",bitmap)}.onFailure{message="Print dialog open nahi hua: "+(it.message?: "Try again")}},modifier=Modifier.fillMaxWidth()){Text("Print Counter Receipt")}
       if(counterReceipt.isNotBlank())OutlinedButton(onClick={counterReceiptImageLauncher.launch("Yaseen_Counter_Receipt.png")},modifier=Modifier.fillMaxWidth()){Text("Save Receipt Image")}
       if(counterReceipt.isNotBlank())OutlinedButton(onClick={runCatching{val file=File(context.cacheDir,"yaseen_counter_receipt_"+System.currentTimeMillis()+".pdf");file.outputStream().use{writeAdminReceiptPdf(it,counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount)};val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);val share=Intent(Intent.ACTION_SEND).apply{type="application/pdf";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store ka bill");addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)};context.startActivity(Intent.createChooser(share,"Share counter receipt PDF"))}.onFailure{message="Receipt PDF share nahi hui: "+(it.message?: "Try again")}},modifier=Modifier.fillMaxWidth()){Text("Share Receipt PDF / WhatsApp")}
        if(counterReceipt.isNotBlank())OutlinedButton(onClick={runCatching{val bitmap=createAdminReceiptBitmap(counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount);val file=File(context.cacheDir,"yaseen_counter_receipt_"+System.currentTimeMillis()+".png");file.outputStream().use{out->bitmap.compress(Bitmap.CompressFormat.PNG,100,out)};val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);val share=Intent(Intent.ACTION_SEND).apply{type="image/png";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store ka bill");addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)};context.startActivity(Intent.createChooser(share,"Share receipt image"))}.onFailure{message="Receipt image share nahi hui: "+(it.message?: "Try again")}},modifier=Modifier.fillMaxWidth()){Text("Share Receipt Image / WhatsApp")}
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=counterMethod=="cash",onClick={counterMethod="cash"},label={Text("Cash")});FilterChip(selected=counterMethod=="upi",onClick={counterMethod="upi";counterPayment="pending"},label={Text("UPI")});FilterChip(selected=counterMethod=="card",onClick={counterMethod="card"},label={Text("Card")});FilterChip(selected=counterMethod=="credit",onClick={counterMethod="credit";counterPayment="pending"},label={Text("Udhar")});FilterChip(selected=counterMethod=="split",onClick={counterMethod="split"},label={Text("Split")})}
      if(counterMethod!="split")Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=counterPayment=="paid",onClick={counterPayment="paid"},label={Text("Paid")});FilterChip(selected=counterPayment=="pending",onClick={counterPayment="pending"},label={Text("Pending")})}
        if(counterMethod=="split"){
         Text("Split Payment Breakdown",fontWeight=FontWeight.SemiBold)
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(counterSplitCash,{counterSplitCash=it},modifier=Modifier.weight(1f),label={Text("Cash ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(counterSplitUpi,{counterSplitUpi=it},modifier=Modifier.weight(1f),label={Text("UPI ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(counterSplitCard,{counterSplitCard=it},modifier=Modifier.weight(1f),label={Text("Card ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(counterSplitCredit,{counterSplitCredit=it},modifier=Modifier.weight(1f),label={Text("Udhaar ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
         Text("Split total: ₹"+ "%.2f".format(Locale.US,counterSplitTotal)+" / Bill: ₹"+ "%.2f".format(Locale.US,counterBillTotal)+" · "+if(counterSplitValid){if(counterSplitHasCredit||counterSplitRows.any{it.first=="upi"})"UPI / Udhaar verification pending" else "Fully paid"}else "Amounts bill total ke barabar rakhein",style=MaterialTheme.typography.bodySmall,color=if(counterSplitValid)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){Button(enabled=(counterLines.isNotEmpty()||counterPreviousBalanceAmount>0.0)&&counterPreviousBalanceValid&&!busy&&(counterMethod!="split"||counterSplitValid),modifier=Modifier.weight(1f),onClick={val s=session!!;scope.launch{busy=true;val pendingLines=counterLines.map{JSONObject(it.toString())};val billTotal=pendingLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}+counterPreviousBalanceAmount;val receiptItems=pendingLines.joinToString("\n"){line->"${line.optString("product_name")} × ${line.optString("quantity")} = ₹${"%.2f".format(Locale.US,line.optDouble("quantity")*line.optDouble("unit_price"))}"};val arr=JSONArray();pendingLines.forEach{arr.put(it)};val paymentBreakdown=JSONArray();if(counterMethod=="split")counterSplitRows.forEach{(method,amount)->paymentBreakdown.put(JSONObject().put("method",method).put("amount",amount))};val paymentStatus=if(counterMethod=="split"){if(counterSplitHasCredit||counterSplitRows.any{it.first=="upi"})"pending" else "paid"}else counterPayment;val entry=JSONObject().put("client_bill_id",UUID.randomUUID().toString()).put("customer_name",counterName).put("customer_mobile",counterMobile).put("payment_method",counterMethod).put("payment_status",paymentStatus).put("payment_breakdown",paymentBreakdown.toString()).put("notes",counterNotes.trim()).put("previous_balance",counterPreviousBalanceAmount).put("items",arr.toString());pendingCounterBills.add(entry);persistPendingCounterBills();counterLines=emptyList();counterPreviousBalance="";counterName="";counterMobile="";fun buildReceipt(number:String):String{val dateText=java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a",Locale("en","IN")).format(java.util.Date());val invoice="YKS-"+java.text.SimpleDateFormat("yyyyMMdd",Locale.US).format(java.util.Date())+"-"+number;val status=if(counterMethod=="split"){if(counterSplitHasCredit||counterSplitRows.any{it.first=="upi"})"PENDING" else "PAID"}else counterPayment.uppercase(Locale.US);return buildString{append("OFFLINE COUNTER BILL\n");append("Invoice: "+invoice+"\n");append("Bill No: "+number+"\n");append("Date: "+dateText+"\n");append("Customer: "+entry.optString("customer_name").ifBlank{"Walk-in Customer"}+"\n");if(entry.optString("customer_mobile").isNotBlank())append("Mobile: "+entry.optString("customer_mobile")+"\n");append("----------------------------------------\n");pendingLines.forEach{line->val qty=line.optDouble("quantity");val rate=line.optDouble("unit_price");append(line.optString("product_name")+"\n");append("  "+qty+" "+line.optString("unit")+" × ₹"+String.format(Locale.US,"%.2f",rate)+" = ₹"+String.format(Locale.US,"%.2f",qty*rate)+"\n")};if(counterPreviousBalanceAmount>0.0)append("Pichla Bakaya: ₹"+String.format(Locale.US,"%.2f",counterPreviousBalanceAmount)+"\n");append("----------------------------------------\n");append("TOTAL: ₹"+String.format(Locale.US,"%.2f",billTotal)+"\n");append("Payment: "+counterMethod.uppercase(Locale.US)+" · "+status+"\n");if(counterNotes.isNotBlank())append("Note: "+counterNotes+"\n");if(counterMethod=="split"&&counterSplitRows.isNotEmpty())append("Breakdown: "+counterSplitRows.joinToString(" + "){it.first.uppercase(Locale.US)+" ₹"+String.format(Locale.US,"%.2f",it.second)}+"\n");append("Thank you! Visit again.")}};counterReceiptQr=counterBillUpiQr;counterReceiptQrAmount=if(counterReceiptQr!=null)counterQrPayableAmount else 0.0;counterReceipt=buildReceipt("LOCAL-"+entry.getString("client_bill_id").take(6).uppercase(Locale.US));try{val result=withContext(Dispatchers.IO){if(counterMethod=="split")api.createCounterSaleSplit(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("notes"),arr,paymentBreakdown,counterPreviousBalanceAmount,s)else api.createCounterSale(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("payment_method"),entry.optString("payment_status"),entry.optString("notes"),arr,counterPreviousBalanceAmount,s)};pendingCounterBills.removeAll{it.optString("client_bill_id")==entry.optString("client_bill_id")};persistPendingCounterBills();val billNo=result.optString("counter_number");val splitNote=if(counterMethod=="split")"\nPayment Breakdown: "+counterSplitRows.joinToString(" + "){it.first.uppercase(Locale.US)+" ₹"+ "%.2f".format(Locale.US,it.second)}else "";counterReceiptQr=counterBillUpiQr;counterReceiptQrAmount=if(counterReceiptQr!=null)counterQrPayableAmount else 0.0;counterReceipt=buildReceipt(billNo);counterSplitCash="0";counterSplitUpi="0";counterSplitCard="0";counterSplitCredit="0";message="Counter bill #$billNo saved."}catch(e:Exception){message="Bill offline queue mein safe hai. Counter se naya bill bana sakte hain; pending ko Sync Pending Bills se retry karein. ${e.message?: ""}"}finally{busy=false}}}){Text("Save Counter Bill")};OutlinedButton(enabled=!busy&&(counterLines.isNotEmpty()||counterPreviousBalance.isNotBlank()||counterPreviousBalanceAmount>0.0||counterName.isNotBlank()||counterMobile.isNotBlank()||counterNotes.isNotBlank()),onClick={counterLines=emptyList();counterPreviousBalance="";counterName="";counterMobile="";counterNotes="";counterMethod="cash";counterPayment="paid";counterSplitCash="0";counterSplitUpi="0";counterSplitCard="0";counterSplitCredit="0";counterReceipt=""},modifier=Modifier.weight(1f)){Text("Clear Bill")}}
       if(pendingCounterBills.isNotEmpty()){StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Pending offline bills: ${pendingCounterBills.size}",fontWeight=FontWeight.Bold);Text("Bills device par safe saved hain. Retry mein same bill ID use hogi.",style=MaterialTheme.typography.bodySmall);Button(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val count=syncPendingCounterBills(ss);message="$count pending counter bill(s) synced."}catch(e:Exception){message="Sync ruk gaya; baaki bills queue mein safe hain. ${e.message?: ""}"}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("Sync Pending Bills")}}}}
       Text("Recent counter bills",fontWeight=FontWeight.SemiBold)
       counterSales.take(10).forEach{sale->StorePremiumSurface(Modifier.fillMaxWidth().clickable{selectedCounterSale=JSONObject(sale.toString())},shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text("Bill #${sale.optString("counter_number")}",fontWeight=FontWeight.Bold);Text(sale.optString("customer_name").ifBlank{"Walk-in"}+" • "+sale.optString("payment_method").uppercase(Locale.US)+" • "+sale.optString("payment_status"),style=MaterialTheme.typography.bodySmall)};Text("₹${sale.optString("total")}",fontWeight=FontWeight.Bold)};Text(if(sale.isNull("packing_verified_at"))"📦 Packing pending · Tap to verify" else "✓ Packing verified · ${sale.optInt("packing_bag_count")} theli/katte",style=MaterialTheme.typography.labelSmall,color=if(sale.isNull("packing_verified_at"))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)}}}
     }
            "Festivals"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
       item{Text("Festival Campaign Manager",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Festival banner, dates aur selected products manage karein. Sirf active date range wale campaigns Customer app mein dikhenge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
       item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Saved campaigns",fontWeight=FontWeight.SemiBold);TextButton(enabled=!festivalLoading,onClick={val ss=session!!;scope.launch{festivalLoading=true;festivalError="";try{val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(ss)};festivalRows=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}}catch(e:Exception){festivalError=e.message?: "Load failed"}finally{festivalLoading=false}}}){Text(if(festivalLoading)"Loading…" else "Refresh")}}}
       if(festivalError.isNotBlank())item{Text(festivalError,color=MaterialTheme.colorScheme.error)}
       items(festivalRows,key={it.optString("id")}){row->StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(row.optString("title"),fontWeight=FontWeight.Bold);Text("${row.optString("start_date")} to ${row.optString("end_date")} • ${row.optJSONArray("store_festival_campaign_products")?.length()?:0} products • "+if(row.optBoolean("is_active"))"Active" else "Inactive",style=MaterialTheme.typography.bodySmall);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){TextButton(onClick={selectedFestivalImageUri=null;festivalEditId=row.optString("id");festivalTitle=row.optString("title");festivalSubtitle=row.optString("subtitle");festivalImageUrl=row.optString("image_url");festivalStartDate=row.optString("start_date");festivalEndDate=row.optString("end_date");festivalSortOrder=row.optString("sort_order","0");festivalActive=row.optBoolean("is_active");val links=row.optJSONArray("store_festival_campaign_products")?:JSONArray();festivalSelectedProducts=(0 until links.length()).mapNotNull{links.optJSONObject(it)?.optString("product_id")}.toSet()}){Text("Edit")};TextButton(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminPatch("store_festival_campaigns",row.optString("id"),JSONObject().put("is_active",!row.optBoolean("is_active")).put("updated_at",java.time.OffsetDateTime.now().toString()),ss)};val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(ss)};festivalRows=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)};message="Festival campaign status updated."}catch(e:Exception){festivalError=e.message?: "Status update failed"}finally{busy=false}}}){Text(if(row.optBoolean("is_active"))"Deactivate" else "Activate")}}}}}
       item{HorizontalDivider();Text(if(festivalEditId.isBlank())"Create festival campaign" else "Edit festival campaign",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
       item{OutlinedTextField(festivalTitle,{festivalTitle=it.take(100)},Modifier.fillMaxWidth(),label={Text("Festival title")},singleLine=true)}
       item{OutlinedTextField(festivalSubtitle,{festivalSubtitle=it.take(240)},Modifier.fillMaxWidth(),label={Text("Subtitle (optional)")})}
       item{OutlinedButton(onClick={festivalImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedFestivalImageUri==null)"Choose festival image from gallery" else "Festival image selected • choose another")};if(selectedFestivalImageUri!=null){AsyncImage(model=selectedFestivalImageUri,contentDescription="Selected festival image preview",modifier=Modifier.fillMaxWidth().height(150.dp),contentScale=androidx.compose.ui.layout.ContentScale.Crop);Text("Selected image will upload securely when campaign is saved.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}else if(festivalImageUrl.isNotBlank())AsyncImage(model=festivalImageUrl,contentDescription="Festival campaign preview",modifier=Modifier.fillMaxWidth().height(150.dp),contentScale=androidx.compose.ui.layout.ContentScale.Crop);OutlinedTextField(festivalImageUrl,{festivalImageUrl=it},Modifier.fillMaxWidth(),label={Text("Or paste campaign image URL")},singleLine=true)}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(festivalStartDate,{festivalStartDate=it},Modifier.weight(1f),label={Text("Start YYYY-MM-DD")},singleLine=true);OutlinedTextField(festivalEndDate,{festivalEndDate=it},Modifier.weight(1f),label={Text("End YYYY-MM-DD")},singleLine=true)}}
       item{OutlinedTextField(festivalSortOrder,{festivalSortOrder=it.filter{ch->ch.isDigit()||ch=='-'}.take(6)},Modifier.fillMaxWidth(),label={Text("Sort order")},singleLine=true);Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(festivalActive,{festivalActive=it});Text("Campaign active")}}
       item{Text("Select available products (${festivalSelectedProducts.size})",fontWeight=FontWeight.SemiBold)}
       items(products.filter{it.optBoolean("is_available",true)},key={"festival-"+it.optString("id")}){p->Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=p.optString("id") in festivalSelectedProducts,onCheckedChange={checked->festivalSelectedProducts=if(checked)festivalSelectedProducts+p.optString("id") else festivalSelectedProducts-p.optString("id")});Column(Modifier.weight(1f)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")});Text("₹${p.optString("price")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(enabled=!busy&&festivalTitle.trim().length>=3&&festivalStartDate.isNotBlank()&&festivalEndDate.isNotBlank()&&festivalSelectedProducts.isNotEmpty(),modifier=Modifier.weight(1f),onClick={val ss=session!!;scope.launch{busy=true;festivalError="";try{val uploadedFestivalUrl=selectedFestivalImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("festivals/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",ss)}};val result=withContext(Dispatchers.IO){api.saveFestivalCampaign(ss,festivalEditId.takeIf{it.isNotBlank()},festivalTitle.trim(),festivalSubtitle.trim(),uploadedFestivalUrl?:festivalImageUrl.trim(),festivalStartDate.trim(),festivalEndDate.trim(),festivalActive,festivalSortOrder.toIntOrNull()?:0,festivalSelectedProducts.toList())};if(!result.optBoolean("ok")&&result.optString("campaign_id").isBlank())throw IOException("Campaign save confirm nahi hua.");val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(ss)};festivalRows=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)};festivalEditId="";festivalTitle="";festivalSubtitle="";festivalImageUrl="";selectedFestivalImageUri=null;festivalStartDate="";festivalEndDate="";festivalSortOrder="0";festivalActive=true;festivalSelectedProducts=emptySet();message="Festival campaign saved successfully."}catch(e:Exception){festivalError=e.message?: "Campaign save failed"}finally{busy=false}}}){Text(if(busy)"Saving…" else if(festivalEditId.isBlank())"Save campaign" else "Update campaign")};OutlinedButton(enabled=!busy,onClick={festivalEditId="";festivalTitle="";festivalSubtitle="";festivalImageUrl="";selectedFestivalImageUri=null;festivalStartDate="";festivalEndDate="";festivalSortOrder="0";festivalActive=true;festivalSelectedProducts=emptySet()}){Text("Clear")}}}
      }
      "WhatsApp Import"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
       item{Text("WhatsApp Order Import",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Customer ka WhatsApp message paste karein. App product names aur quantities suggest karega; order banane se pehle har item verify karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
       item{OutlinedTextField(waRawMessage,{waRawMessage=it},Modifier.fillMaxWidth(),label={Text("Paste WhatsApp order message")},minLines=3)}
       item{Button(enabled=waRawMessage.isNotBlank(),onClick={val parsed=waRawMessage.split(Regex("[\\n,;]+")).map{it.trim()}.filter{it.isNotBlank()}.map{line->val left=Regex("^([0-9]+(?:\\.[0-9]+)?)\\s*[x×*]\\s*(.+)$",RegexOption.IGNORE_CASE).find(line);val right=Regex("^(.+?)\\s*[x×*]\\s*([0-9]+(?:\\.[0-9]+)?)$",RegexOption.IGNORE_CASE).find(line);val qty=left?.groupValues?.get(1)?:right?.groupValues?.get(2)?: "1";val name=left?.groupValues?.get(2)?:right?.groupValues?.get(1)?:line;val normalized=name.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]")," ").replace(Regex("\\s+")," ").trim();val candidates=products.filter{it.optBoolean("is_available",true)}.map{p->val hay=listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("search_keywords"),p.optString("brand")).joinToString(" ").lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]")," ").replace(Regex("\\s+")," ").trim();val qTokens=normalized.split(" ").filter{it.length>1}.toSet();val hTokens=hay.split(" ").toSet();val score=if(normalized==hay)1.0 else if(hay.contains(normalized)||normalized.contains(hay))0.9 else if(qTokens.isEmpty())0.0 else qTokens.intersect(hTokens).size.toDouble()/qTokens.size;p to score}.sortedByDescending{it.second};val matched=if(candidates.firstOrNull()?.second?.let{it>=0.65}==true&&(candidates.size==1||candidates[0].second-candidates[1].second>=0.15))candidates[0].first.optString("id") else "";WhatsAppImportLine(name,matched,qty)};waLines=parsed;waStatus="${parsed.count{it.productId.isNotBlank()}} / ${parsed.size} items auto-matched. Create se pehle verify karein."}){Text("Parse & Match items")}}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(waCustomerName,{waCustomerName=it},Modifier.weight(1f),label={Text("Customer name")},singleLine=true);OutlinedTextField(waCustomerMobile,{waCustomerMobile=it.filter{ch->ch.isDigit()||ch=='+'}.take(16)},Modifier.weight(1f),label={Text("Mobile")},singleLine=true)}}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=waOrderType=="home_delivery",onClick={waOrderType="home_delivery";waSelectedSlotId=""},label={Text("Home delivery")});FilterChip(selected=waOrderType=="pickup",onClick={waOrderType="pickup";waSelectedSlotId=""},label={Text("Pickup")})}}
       if(waOrderType=="home_delivery")item{OutlinedTextField(waDeliveryAddress,{waDeliveryAddress=it},Modifier.fillMaxWidth(),label={Text("Delivery address")},minLines=2)}
       if(waOrderType=="pickup"&&!waSlotsEnabled)item{OutlinedTextField(waPickupTime,{waPickupTime=it},Modifier.fillMaxWidth(),label={Text("Pickup time")},singleLine=true)}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=waPaymentMethod=="cash",onClick={waPaymentMethod="cash"},label={Text("Cash")});FilterChip(selected=waPaymentMethod=="upi",onClick={waPaymentMethod="upi"},label={Text("UPI")})}}
       if(waSlotsLoading)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
       if(waSlotsEnabled)item{Box{OutlinedButton(onClick={waSlotMenu=true},modifier=Modifier.fillMaxWidth(),enabled=waSlots.isNotEmpty()){Text(waSlots.firstOrNull{it.id==waSelectedSlotId}?.displayLabel()?: "Select delivery/pickup slot")};DropdownMenu(expanded=waSlotMenu,onDismissRequest={waSlotMenu=false}){waSlots.forEach{slot->DropdownMenuItem(text={Text(slot.displayLabel())},onClick={waSelectedSlotId=slot.id;waSlotMenu=false})}}}}
       if(waSlotsEnabled&&waSlots.isEmpty())item{Text("Is order type ke liye abhi koi slot available nahi hai.",color=MaterialTheme.colorScheme.error)}
       item{OutlinedTextField(waCustomerNote,{waCustomerNote=it},Modifier.fillMaxWidth(),label={Text("Customer note (optional)")})}
       item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Order items (${waLines.size})",fontWeight=FontWeight.SemiBold);TextButton(onClick={waLines=waLines+WhatsAppImportLine("","", "1")}){Text("Add item")}}}
       items(waLines.indices.toList(),key={it}){index->val line=waLines[index];val waProductId=line.productId;LaunchedEffect(waProductId){if(waProductId.isNotBlank()&&!waPriceOptions.containsKey(waProductId)){try{val ss=session!!;val data=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","custom_weight_enabled",ss,"&product_id=eq.$waProductId&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,is_active,sort_order",ss,"&product_id=eq.$waProductId&is_active=eq.true&order=sort_order.asc"))};waPriceOptions[waProductId]=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)};waCustomWeightEnabled[waProductId]=data.first.optJSONObject(0)?.optBoolean("custom_weight_enabled",false)?:false}catch(e:Exception){waPriceOptions[waProductId]=emptyList();waCustomWeightEnabled[waProductId]=false;waStatus="Pricing options load nahi hui: ${e.message?:"Retry product selection"}"}}};val lineOptions=waPriceOptions[waProductId].orEmpty();StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text(line.rawName.ifBlank{"Choose product"},fontWeight=FontWeight.SemiBold);Box{OutlinedButton(onClick={waProductMenuIndex=index},modifier=Modifier.fillMaxWidth()){Text(products.firstOrNull{it.optString("id")==line.productId}?.optString("name_hi").takeUnless{it.isNullOrBlank()}?:products.firstOrNull{it.optString("id")==line.productId}?.optString("name_en")?:"Select matched product")};DropdownMenu(expanded=waProductMenuIndex==index,onDismissRequest={waProductMenuIndex=null}){products.filter{it.optBoolean("is_available",true)}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(productId=p.optString("id"),rawName=row.rawName.ifBlank{p.optString("name_en")},optionId="",grams="")else row};waProductMenuIndex=null})}}};if(lineOptions.isNotEmpty())Box{OutlinedButton(onClick={waOptionMenuIndex=index},modifier=Modifier.fillMaxWidth()){Text(lineOptions.firstOrNull{it.optString("id")==line.optionId}?.let{it.optString("label")+" • ₹"+it.optString("price")}?:"Base / loose price")};DropdownMenu(expanded=waOptionMenuIndex==index,onDismissRequest={waOptionMenuIndex=null}){DropdownMenuItem(text={Text("Base / loose price")},onClick={waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(optionId="")else row};waOptionMenuIndex=null});lineOptions.forEach{option->DropdownMenuItem(text={Text(option.optString("label")+" • ₹"+option.optString("price"))},onClick={waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(optionId=option.optString("id"),grams="")else row};waOptionMenuIndex=null})}}};if(waCustomWeightEnabled[waProductId]==true)OutlinedTextField(line.grams,{value->waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(grams=value.filter{ch->ch.isDigit()}.take(6),optionId=if(value.isNotBlank())"" else row.optionId)else row}},Modifier.fillMaxWidth(),label={Text("Loose weight (grams, optional)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){OutlinedTextField(line.quantity,{value->waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(quantity=value.filter{ch->ch.isDigit()||ch=='.'}.take(10))else row}},Modifier.weight(1f),label={Text("Quantity")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));TextButton(onClick={waLines=waLines.filterIndexed{idx,_->idx!=index}}){Text("Remove")}};Text(if(line.productId.isBlank())"Product match required" else "Matched • verify quantity and product",style=MaterialTheme.typography.labelSmall,color=if(line.productId.isBlank())MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)}}}
       item{Text(waStatus,style=MaterialTheme.typography.bodySmall,color=if(waStatus.contains("fail",true)||waStatus.contains("error",true))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)}
       item{Button(enabled=!busy&&waCustomerName.trim().length>=2&&waCustomerMobile.filter(Char::isDigit).length in 10..15&&waLines.isNotEmpty()&&waLines.all{it.productId.isNotBlank()&&(it.quantity.toDoubleOrNull()?:0.0)>0.0}&&(waOrderType!="home_delivery"||waDeliveryAddress.trim().length>=8)&&(!waSlotsEnabled||waSelectedSlotId.isNotBlank())&&(waOrderType!="pickup"||waSlotsEnabled||waPickupTime.isNotBlank()),modifier=Modifier.fillMaxWidth(),onClick={val ss=session!!;scope.launch{busy=true;waStatus="Creating verified WhatsApp order…";try{val itemArray=JSONArray();waLines.forEach{line->if(line.grams.isNotBlank()&&((line.grams.toIntOrNull()?:0)<=0||waCustomWeightEnabled[line.productId]!=true))throw IOException("Loose grams sirf custom-weight enabled product ke liye positive whole number mein bharein.");if(line.grams.isNotBlank()&&line.optionId.isNotBlank())throw IOException("Pack option aur loose grams ek saath select nahi kar sakte.");itemArray.put(JSONObject().put("product_id",line.productId).put("quantity",line.quantity.toDouble()).put("option_id",line.optionId.takeIf{it.isNotBlank()}?:JSONObject.NULL).put("custom_weight_grams",line.grams.toIntOrNull()?:JSONObject.NULL))};val selectedSlot=waSlots.firstOrNull{it.id==waSelectedSlotId};val payload=JSONObject().put("p_customer_name",waCustomerName.trim()).put("p_customer_mobile",waCustomerMobile.filter(Char::isDigit)).put("p_order_type",waOrderType).put("p_delivery_address",if(waOrderType=="home_delivery")waDeliveryAddress.trim() else JSONObject.NULL).put("p_pickup_time",if(waOrderType=="pickup")if(waSlotsEnabled)selectedSlot?.let{it.slotDate+" "+it.startTime}?:JSONObject.NULL else waPickupTime.trim() else JSONObject.NULL).put("p_payment_method",waPaymentMethod).put("p_customer_note",listOf("WhatsApp import",waCustomerNote.trim(),waRawMessage.trim().take(1200).takeIf{it.isNotBlank()}?.let{"Original message: $it"}).filterNotNull().filter{it.isNotBlank()}.joinToString(" • ")).put("p_items",itemArray).put("p_packing_preference",JSONObject()).put("p_delivery_slot_id",if(waSlotsEnabled)waSelectedSlotId else JSONObject.NULL);val result=withContext(Dispatchers.IO){api.createWhatsAppOrder(ss,payload)};if(result.optString("order_id").isBlank())throw IOException("Order confirmation ID missing.");waStatus="WhatsApp order #${result.optString("order_number")} successfully created.";waLines=emptyList();waRawMessage="";waCustomerNote="";loadAll(ss)}catch(e:Exception){waStatus=e.message?: "WhatsApp order create nahi hua."}finally{busy=false}}}){Text(if(busy)"Creating order…" else "Verify & Create Store Order")}}
      }
"Inventory"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Text("Inventory & Low Stock Alerts",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);OutlinedTextField(lowStockThreshold,{lowStockThreshold=it.filter(Char::isDigit).take(6)},label={Text("Low-stock threshold")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));Button(enabled=lowStockThreshold.toIntOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminPatch("store_inventory_settings","1",JSONObject().put("low_stock_threshold",lowStockThreshold.toInt()),ss)};message="Inventory threshold saved.";loadAll(ss)}catch(e:Exception){message=e.message?: "Threshold save failed"}finally{busy=false}}}){Text("Save threshold")}};item{LaunchedEffect(tab){if(tab=="Inventory"){restockRequestsLoading=true;restockRequestsError="";try{restockRequests=withContext(Dispatchers.IO){api.adminTable("store_restock_alerts","id,product_id,customer_mobile,status,created_at,sent_at",session!!,"&order=created_at.desc&limit=100")}}catch(e:Exception){restockRequestsError=e.message?: "Requests load nahi hui"}finally{restockRequestsLoading=false}}};Column(verticalArrangement=Arrangement.spacedBy(8.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Customer Product-Available Requests",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text("Notify Me requests aur notification status",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};TextButton(enabled=!restockRequestsLoading,onClick={val ss=session!!;scope.launch{restockRequestsLoading=true;restockRequestsError="";try{restockRequests=withContext(Dispatchers.IO){api.adminTable("store_restock_alerts","id,product_id,customer_mobile,status,created_at,sent_at",ss,"&order=created_at.desc&limit=100")}}catch(e:Exception){restockRequestsError=e.message?: "Requests load nahi hui"}finally{restockRequestsLoading=false}}}){Text("Refresh")}};if(restockRequestsLoading)LinearProgressIndicator(Modifier.fillMaxWidth());if(restockRequestsError.isNotBlank())Text(restockRequestsError,color=MaterialTheme.colorScheme.error);if(restockRequests.length()==0&&!restockRequestsLoading)Text("Abhi koi customer stock alert request nahi hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);for(i in 0 until restockRequests.length()){val alert=restockRequests.optJSONObject(i)?:continue;val product=products.firstOrNull{it.optString("id")==alert.optString("product_id")};StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(product?.optString("name_hi").takeUnless{it.isNullOrBlank()}?:product?.optString("name_en")?:"Product",fontWeight=FontWeight.Bold);Text("Customer: "+alert.optString("customer_mobile"),style=MaterialTheme.typography.bodySmall);Text("Requested: "+alert.optString("created_at").take(10),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)};AssistChip(onClick={},label={Text(if(alert.optString("status")=="sent")"Notified" else "Pending")})}}}}};items(products.filter{it.optDouble("stock_qty")<=(lowStockThreshold.toDoubleOrNull()?:5.0)||(!it.isNull("expires_on")&&it.optString("expires_on").isNotBlank())}){p->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);AnimatedContent(targetState=p.optString("stock_qty"),label="admin-inventory-stock"){stock->Text("Stock: $stock • ${p.optString("unit")}")};if(p.optString("expires_on").isNotBlank())Text("Expiry: ${p.optString("expires_on")}")}}}}
     "Cashbook"->CashbookScreen(api,session!!){message=it}
     "Reports"->LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
      item{
       val reportDateFormat=remember{java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US)}
       val reportMonthStart=remember{Calendar.getInstance().apply{set(Calendar.DAY_OF_MONTH,1)}}
       var from by remember{mutableStateOf(reportDateFormat.format(reportMonthStart.time))}
       var to by remember{mutableStateOf(reportDateFormat.format(Calendar.getInstance().time))}
       Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Sales & Profit Report",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Text("Paid online orders aur counter sales ka date-wise summary.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
         OutlinedTextField(from,{from=it},modifier=Modifier.weight(1f),label={Text("From date")},singleLine=true)
         OutlinedTextField(to,{to=it},modifier=Modifier.weight(1f),label={Text("To date")},singleLine=true)
        }
        val validReportDates = runCatching { val start=java.time.LocalDate.parse(from); val end=java.time.LocalDate.parse(to); !end.isBefore(start) }.getOrDefault(false)
        Button(enabled=!busy&&!reportLoading&&validReportDates,onClick={scope.launch{reportLoading=true;reportError=false;try{report=withContext(Dispatchers.IO){api.adminSalesReport(from,to,session!!)};message="Sales report loaded"}catch(e:Exception){reportError=true;reportErrorMessage=e.message?: "Report load nahi hui. Dobara koshish karein.";message=reportErrorMessage}finally{reportLoading=false}}},modifier=Modifier.fillMaxWidth()){Text(if(reportLoading)"Loading report…" else if(reportError)"Retry Sales Report" else "Load Sales Report")}
        if(!validReportDates) Text("Valid date range enter karein. End date, start date se pehle nahi ho sakti.",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        if(reportError) Text(reportErrorMessage,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
       }
      }
      report?.let{data->
       item{
        val revenue=data.optDouble("revenue",0.0)
        val orderCount=data.optInt("order_count",0)
        val average=data.optDouble("average_order",0.0)
        val gross=data.optDouble("gross_profit_estimate",0.0)
        val missing=data.optInt("missing_cost_lines",0)
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
         Text("Report: ${data.optString("from")} to ${data.optString("to")}",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
          StorePremiumSurface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Paid revenue",style=MaterialTheme.typography.labelMedium);Text(money.format(revenue),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
          StorePremiumSurface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Paid orders",style=MaterialTheme.typography.labelMedium);Text(orderCount.toString(),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
         }
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
          StorePremiumSurface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Average order",style=MaterialTheme.typography.labelMedium);Text(money.format(average),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
          StorePremiumSurface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Estimated gross profit",style=MaterialTheme.typography.labelMedium);Text(money.format(gross),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=if(gross>=0)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)}}
         }
         StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
          Text("Revenue breakdown",fontWeight=FontWeight.Bold)
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Item revenue");Text(money.format(data.optDouble("item_revenue",0.0)))}
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Delivery revenue");Text(money.format(data.optDouble("delivery_revenue",0.0)))}
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Known product cost");Text(money.format(data.optDouble("known_cost",0.0)))}
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Lines missing purchase cost");Text(missing.toString())}
          if(missing>0)Text("Profit estimate incomplete hai: kuch products ka purchase cost record nahi hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
         }}
        }
       }
       item{
        val top=data.optJSONArray("top_products")?:JSONArray()
        StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
         Text("Top products",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
         if(top.length()==0)Text("Is date range mein product sales nahi mili.",style=MaterialTheme.typography.bodySmall)
         for(i in 0 until top.length()){
          val p=top.optJSONObject(i)?:continue
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
           Column(Modifier.weight(1f)){Text("${i+1}. ${p.optString("product_name")}",fontWeight=FontWeight.Medium);Text("Qty: ${p.optString("quantity")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
           Text(money.format(p.optDouble("revenue",0.0)),fontWeight=FontWeight.SemiBold)
          }
         }
        }}
       }
       item{
        val daily=data.optJSONArray("daily")?:JSONArray()
        StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
         Text("Daily sales",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
         if(daily.length()==0)Text("Daily data available nahi hai.",style=MaterialTheme.typography.bodySmall)
         for(i in 0 until daily.length()){
          val d=daily.optJSONObject(i)?:continue
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
           Text(d.optString("report_date")+" • "+d.optString("orders")+" orders",style=MaterialTheme.typography.bodySmall)
           Text(money.format(d.optDouble("revenue",0.0)),fontWeight=FontWeight.Medium)
          }
         }
        }}
       }
      }
     }
     "Reviews"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{Text("Product Reviews Approval",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Completed-order customers ke reviews approve ya reject karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      item{TextButton(onClick={loadAll(session!!)}){Text("Refresh Reviews")}}
      items(reviews){r->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
       val product=products.firstOrNull{it.optString("id")==r.optString("product_id")}
       Text("${product?.optString("name_hi").orEmpty().ifBlank{product?.optString("name_en")?:r.optString("product_id")}} • ${"★".repeat(r.optInt("rating").coerceIn(0,5))}",fontWeight=FontWeight.Bold)
       Text("${r.optString("customer_name")} • ${r.optString("customer_mobile")}")
       Text("Order: ${r.optString("order_id")} • ${r.optString("created_at")}",style=MaterialTheme.typography.bodySmall)
       Text(r.optString("review_text"))
       Text("Status: ${r.optString("status")}",style=MaterialTheme.typography.labelMedium)
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        if(r.optString("status")!="approved")TextButton(onClick={scope.launch{try{withContext(Dispatchers.IO){api.adminPatch("store_product_reviews",r.optString("id"),JSONObject().put("status","approved"),session!!)};loadAll(session!!);message="Review approved."}catch(e:Exception){message=e.message?: "Review update failed"}}}){Text("Approve")}
        if(r.optString("status")!="rejected")TextButton(onClick={scope.launch{try{withContext(Dispatchers.IO){api.adminPatch("store_product_reviews",r.optString("id"),JSONObject().put("status","rejected"),session!!)};loadAll(session!!);message="Review rejected."}catch(e:Exception){message=e.message?: "Review update failed"}}}){Text("Reject")}
       }
      }}}
      if(reviews.isEmpty())item{Text("Abhi koi product review nahi hai.",color=MaterialTheme.colorScheme.secondary)}
     }
     "Feedback"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Customer Feedback",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Website aur app se aaye customer suggestions aur ratings.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};TextButton(enabled=!adminDataLoading,onClick={loadAll(session!!)}){Text("Refresh")}}}
      items(customerFeedback,key={it.optString("id")}){row->
       val id=row.optString("id")
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
          Column(Modifier.weight(1f)){Text(row.optString("customer_name"),fontWeight=FontWeight.Bold);Text(row.optString("customer_mobile").ifBlank{"Mobile not shared"},style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
          AssistChip(onClick={},label={Text(row.optString("status","new").replace("_"," "))})
         }
         Text(row.optString("feedback_type").replace("_"," ").replaceFirstChar{it.uppercase()}+" • "+"★".repeat(row.optInt("rating").coerceIn(0,5)),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
         Text(row.optString("message"),style=MaterialTheme.typography.bodyMedium)
         if(row.optString("order_id").isNotBlank())Text("Linked order: "+row.optString("order_id"),style=MaterialTheme.typography.labelSmall)
         Text(row.optString("created_at").replace("T"," ").take(16),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
         OutlinedTextField(value=feedbackReplyDrafts[id]?:row.optString("admin_reply"),onValueChange={feedbackReplyDrafts[id]=it.take(1000)},modifier=Modifier.fillMaxWidth(),label={Text("Admin reply (optional)")},minLines=2)
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
          TextButton(enabled=!busy,onClick={val s=session?:return@TextButton;val reply=feedbackReplyDrafts[id]?:row.optString("admin_reply");scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminPatch("store_customer_feedback",id,JSONObject().put("status","reviewed").put("admin_reply",if(reply.trim().isBlank())JSONObject.NULL else reply.trim()).put("updated_at",java.time.Instant.now().toString()),s)};val pushAttempt=if(reply.trim().isNotBlank())runCatching{withContext(Dispatchers.IO){api.sendFeedbackReplyNotification(id,s)}}else null;val push=pushAttempt?.getOrNull();val pushFailure=push?.optJSONArray("failures")?.optJSONObject(0);val pushDetail=pushAttempt?.exceptionOrNull()?.message?:pushFailure?.optString("error_code")?.takeIf{it.isNotBlank()};message=if(reply.trim().isBlank())"Feedback reviewed." else if((push?.optInt("sent",0)?:0)>0&&(push?.optInt("failed",0)?:0)==0)"Feedback reply saved • Customer push sent." else "Feedback reply saved • FCM sent ${push?.optInt("sent",0)?:0}, failed ${push?.optInt("failed",0)?:0}."+(pushDetail?.let{" $it"}?:"");loadAll(s)}catch(e:Exception){message=e.message?: "Feedback update failed"}finally{busy=false}}}){Text("Save & Review")}
          TextButton(enabled=!busy,onClick={val s=session?:return@TextButton;val reply=feedbackReplyDrafts[id]?:row.optString("admin_reply");scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminPatch("store_customer_feedback",id,JSONObject().put("status","resolved").put("admin_reply",if(reply.trim().isBlank())JSONObject.NULL else reply.trim()).put("updated_at",java.time.Instant.now().toString()),s)};val pushAttempt=if(reply.trim().isNotBlank())runCatching{withContext(Dispatchers.IO){api.sendFeedbackReplyNotification(id,s)}}else null;val push=pushAttempt?.getOrNull();val pushFailure=push?.optJSONArray("failures")?.optJSONObject(0);val pushDetail=pushAttempt?.exceptionOrNull()?.message?:pushFailure?.optString("error_code")?.takeIf{it.isNotBlank()};message=if(reply.trim().isBlank())"Feedback marked resolved." else if((push?.optInt("sent",0)?:0)>0&&(push?.optInt("failed",0)?:0)==0)"Feedback resolved • Customer push sent." else "Feedback resolved • FCM sent ${push?.optInt("sent",0)?:0}, failed ${push?.optInt("failed",0)?:0}."+(pushDetail?.let{" $it"}?:"");loadAll(s)}catch(e:Exception){message=e.message?: "Feedback update failed"}finally{busy=false}}}){Text("Mark Resolved")}
         }
        }
       }
      }
      if(customerFeedback.isEmpty())item{Text("Abhi koi customer feedback nahi aaya.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
     }
     "Complaints"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Complaints • ${complaints.size}",fontWeight=FontWeight.Bold);TextButton(enabled=!adminDataLoading,onClick={val ss=session?:return@TextButton;scope.launch{adminDataLoading=true;try{complaints=withContext(Dispatchers.IO){val rows=api.adminComplaints(ss);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}};message="Complaints refreshed • ${complaints.size} records";loadFailed=false}catch(e:Exception){message="Complaints refresh failed: ${e.message?: "Please retry"}";loadFailed=true}finally{adminDataLoading=false}}}){Text("Refresh complaints")}}};if(complaintsLoadError)item{Column(verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Complaint data load nahi hui. Purana data safe rakha hai; dobara try karein.",color=MaterialTheme.colorScheme.error);OutlinedButton(enabled=!adminDataLoading,onClick={val ss=session?:return@OutlinedButton;scope.launch{adminDataLoading=true;try{complaints=withContext(Dispatchers.IO){val rows=api.adminComplaints(ss);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}};complaintsLoadError=false;message="Complaints refreshed • ${complaints.size} records"}catch(e:Exception){complaintsLoadError=true;message="Complaints refresh failed: ${e.message?: "Please retry"}"}finally{adminDataLoading=false}}}){Text("Retry complaints")}}};if(complaints.isEmpty()&&!complaintsLoadError)item{Text("Abhi koi complaint record nahi hai.")};items(complaints){c->StorePremiumSurface(Modifier.fillMaxWidth().padding(bottom=8.dp),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(12.dp)){Text("Complaint #${c.optString("complaint_number")} • ${c.optString("status")}",fontWeight=FontWeight.Bold);Text("${c.optString("customer_name")} • ${c.optString("customer_mobile")}");Text(c.optString("item_name"));Text(c.optString("description"));c.optString("photo_url").takeIf{it.startsWith("http")}?.let{photo->AsyncImage(model=photo,contentDescription="Customer complaint photo",modifier=Modifier.fillMaxWidth().height(180.dp))};Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("received","under_review","resolved","rejected").forEach{status->TextButton(onClick={val ss=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminUpdateComplaint(c.optString("id"),status,c.optString("admin_note"),ss)};message="Complaint #${c.optString("complaint_number")} updated.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Complaint update failed"}}}){Text(status.replace("_"," "))}}}}}}}
     "Settings"->LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
      item{Text("Shop & Store Settings",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
      item{StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp)){
       Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
         Column(Modifier.weight(1f)){Text("YASEEN AI • JARVIS",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Personal store assistant • SHAHRUKH BHAI",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
         Switch(checked=jarvisEnabled,onCheckedChange={enabled->
          if(enabled){
           if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){jarvisEnabled=true;jarvisPrefs.edit().putBoolean("enabled_v1",true).apply();jarvisStatus="JARVIS ON • Tap mic to speak";if(jarvisTtsReady)jarvisTts?.speak("Hi Shahrukh Bhai. Main taiyaar hoon. Bataiye aaj dukaan mein kya karna hai?",TextToSpeech.QUEUE_FLUSH,null,"jarvis_welcome")}
           else jarvisAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
          }else{jarvisEnabled=false;jarvisPrefs.edit().putBoolean("enabled_v1",false).apply();jarvisStatus="JARVIS OFF • Microphone inactive";runCatching{jarvisTts?.stop()}}
         })
        }
        Text(if(jarvisEnabled)"JARVIS ON hai. Microphone sirf Mic button dabane par use hoga; background listening nahi hogi." else "JARVIS OFF hai. Microphone aur voice response inactive rahenge.",style=MaterialTheme.typography.bodySmall)
        Text(jarvisStatus,style=MaterialTheme.typography.labelMedium,color=if(jarvisEnabled)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
        Button(onClick={startJarvisListening()},enabled=jarvisEnabled,modifier=Modifier.fillMaxWidth()){
         Text("🎙  SHAHRUKH BHAI • JARVIS SE BAAT KAREIN")
        }
        if(jarvisTranscript.isNotBlank()){
         Text("Aapne kaha:",fontWeight=FontWeight.SemiBold)
         Text(jarvisTranscript,style=MaterialTheme.typography.bodyLarge)
         if(jarvisReply.isNotBlank()){Text("JARVIS:",fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary);Text(jarvisReply,style=MaterialTheme.typography.bodyLarge)}
         TextButton(onClick={jarvisTranscript="";jarvisLastHandled="";jarvisReply=""}){Text("Clear")}
        }
        Text("Voice style: Calm Hindi • Normal speed (1.0x) • Phone TTS voice preference",style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
         OutlinedButton(onClick={runCatching{context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))}},modifier=Modifier.fillMaxWidth()){
          Text("Choose / Download Hindi Male Voice")
         }
         Text("JARVIS pehle installed Male Hindi voice model choose karta hai aur offline voice ko priority deta hai. Agar phone mein male Hindi model nahi hai to deep-pitch Hindi fallback chalega. Neeche se Hindi voice download/select karke JARVIS ko male model mil sakta hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
         Text("JARVIS store commands, Hindi voice capture aur voice replies ke saath kaam karta hai. Mic sirf aapke tap par active hota hai; background listening nahi hoti.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
       }
      }}
      item{Text("Delivery map • Shop starting point",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{Text("Ye saved location har home-delivery order ke map ka starting point hogi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      item{OutlinedTextField(shopLatitude,{shopLatitude=it},Modifier.fillMaxWidth(),label={Text("Shop latitude")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{OutlinedTextField(shopLongitude,{shopLongitude=it},Modifier.fillMaxWidth(),label={Text("Shop longitude")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{OutlinedButton(onClick={try{val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;if(!fine&&!coarse){message="Location permission allow karein, phir dobara try karein."}else{val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager;val providers=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).filter{runCatching{lm.isProviderEnabled(it)}.getOrDefault(false)};val loc=providers.mapNotNull{runCatching{lm.getLastKnownLocation(it)}.getOrNull()}.maxByOrNull{it.time};if(loc==null)message="Current location nahi mili. Shop par khade hokar GPS on karein ya coordinates manually bharein." else{shopLatitude=loc.latitude.toString();shopLongitude=loc.longitude.toString();message="Shop location current GPS se set ho gayi. Save Store Settings dabayein."}}}catch(e:Exception){message=e.message?: "Location read nahi ho payi."}},modifier=Modifier.fillMaxWidth()){Text("Use this device current location")}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Shop open");Switch(shopOpen,{shopOpen=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Home delivery orders");Switch(deliveryOrdersEnabled,{deliveryOrdersEnabled=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Pickup orders");Switch(pickupOrdersEnabled,{pickupOrdersEnabled=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Scheduled opening hours");Switch(scheduleEnabled,{scheduleEnabled=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Busy mode");Switch(busyMode,{busyMode=it})}}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(openingTime,{openingTime=it},Modifier.weight(1f),label={Text("Opens HH:mm")});OutlinedTextField(closingTime,{closingTime=it},Modifier.weight(1f),label={Text("Closes HH:mm")})}}
      item{OutlinedTextField(extraPrep,{extraPrep=it},Modifier.fillMaxWidth(),label={Text("Extra preparation minutes")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))}
      item{OutlinedTextField(customerNotice,{customerNotice=it},Modifier.fillMaxWidth(),label={Text("Customer notice")})}
      item{OutlinedTextField(closedMessage,{closedMessage=it},Modifier.fillMaxWidth(),label={Text("Closed message")})}
      item{OutlinedTextField(pauseUntil,{pauseUntil=it},Modifier.fillMaxWidth(),label={Text("Temporary pause until (ISO date/time, blank = off)")})}
      item{Text("Holiday dates (optional)",fontWeight=FontWeight.SemiBold)}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(holidayStart,{holidayStart=it},Modifier.weight(1f),label={Text("Start YYYY-MM-DD")});OutlinedTextField(holidayEnd,{holidayEnd=it},Modifier.weight(1f),label={Text("End YYYY-MM-DD")})}}
      item{
       Button(enabled=!busy,onClick={
        val ss=session
        if(ss==null)message="Admin session nahi mila. Dobara login karein."
        else scope.launch{
         busy=true
         try{
          val stamp=java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("UTC")}.format(java.util.Date())
          val toggleOnly=JSONObject().put("shop_open",shopOpen).put("updated_at",stamp)
          withContext(Dispatchers.IO){api.adminPatch("store_shop_control","1",toggleOnly,ss)}
          message=if(shopOpen)"Shop status saved • Shop OPEN." else "Shop status saved • Shop CLOSED. New customer orders should now be blocked."
          loadAll(ss)
         }catch(e:Exception){message="Shop open/close save failed: ${e.message?: "Please retry."}"}
         finally{busy=false}
        }
       },modifier=Modifier.fillMaxWidth()){
        Text(if(busy)"Saving shop status..." else "Save Shop Open / Close")
       }
      }
       item{Text("Website Theme",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
       item{OutlinedTextField(themePrimary,{themePrimary=it},Modifier.fillMaxWidth(),label={Text("Primary colour (hex)")})}
       item{OutlinedTextField(themeAccent,{themeAccent=it},Modifier.fillMaxWidth(),label={Text("Accent colour (hex)")})}
       item{OutlinedTextField(themeBackground,{themeBackground=it},Modifier.fillMaxWidth(),label={Text("Background colour (hex)")})}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=themeMode=="light",onClick={themeMode="light"},label={Text("Light")});FilterChip(selected=themeMode=="dark",onClick={themeMode="dark"},label={Text("Dark")})}}
       item{Text("Background pattern",fontWeight=FontWeight.SemiBold)}
       item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("plain","gradient","shapes","dots").forEach{value->FilterChip(selected=themePattern==value,onClick={themePattern=value},label={Text(value.replaceFirstChar{it.uppercase()})})}}}
       item{Text("Product card shape",fontWeight=FontWeight.SemiBold)}
       item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("rounded","square","soft").forEach{value->FilterChip(selected=themeCard==value,onClick={themeCard=value},label={Text(value.replaceFirstChar{it.uppercase()})})}}}
       item{Text("Button shape",fontWeight=FontWeight.SemiBold)}
       item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("rounded","pill","square").forEach{value->FilterChip(selected=themeButton==value,onClick={themeButton=value},label={Text(value.replaceFirstChar{it.uppercase()})})}}}
       item{Text("Quick theme presets",fontWeight=FontWeight.SemiBold)}
       item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=themePrimary=="#173d32"&&themePattern=="plain",onClick={themePrimary="#173d32";themeAccent="#c9a96e";themeBackground="#f5f3ed";themeMode="light";themePattern="plain";themeCard="rounded";themeButton="rounded";themeFont="Arial"},label={Text("Classic Green")});FilterChip(selected=themePrimary=="#2364aa",onClick={themePrimary="#2364aa";themeAccent="#79c8e8";themeBackground="#f1f7fc";themeMode="light";themePattern="gradient"},label={Text("Ocean Blue")})}
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=themePrimary=="#c85d20",onClick={themePrimary="#c85d20";themeAccent="#f2b544";themeBackground="#fff7ed";themeMode="light";themePattern="shapes"},label={Text("Fresh Orange")});FilterChip(selected=themePrimary=="#7045a5",onClick={themePrimary="#7045a5";themeAccent="#d7b5f5";themeBackground="#f7f3fc";themeMode="light";themePattern="dots"},label={Text("Royal Purple")})}
        FilterChip(selected=themePrimary=="#24352e",onClick={themePrimary="#24352e";themeAccent="#d4b36d";themeBackground="#202923";themeMode="dark";themePattern="gradient"},label={Text("Midnight Dark")})
       }}
       item{Text("Font style",fontWeight=FontWeight.SemiBold)}
       item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("Arial","Georgia","system").forEach{value->FilterChip(selected=themeFont==value,onClick={themeFont=value},label={Text(value)})}}}
       item{Text("Top header text controls",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
       item{OutlinedTextField(headerTagline,{headerTagline=it.take(70)},Modifier.fillMaxWidth(),label={Text("Brand tagline")},singleLine=true)}
       item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Show brand tagline");Switch(headerTaglineEnabled,{headerTaglineEnabled=it})}}
       item{OutlinedTextField(headerNote,{headerNote=it.take(70)},Modifier.fillMaxWidth(),label={Text("Header right-side note")},singleLine=true)}
       item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Show header note");Switch(headerNoteEnabled,{headerNoteEnabled=it})}}
       item{Divider()}
       item{Text("Homepage bottom intro banner",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
       item{OutlinedTextField(homeIntroEyebrow,{homeIntroEyebrow=it.take(90)},Modifier.fillMaxWidth(),label={Text("Small heading / tagline")},singleLine=true)}
       item{OutlinedTextField(homeIntroTitle,{homeIntroTitle=it.take(140)},Modifier.fillMaxWidth(),label={Text("Main heading")},singleLine=true)}
       item{OutlinedTextField(homeIntroDescription,{homeIntroDescription=it.take(500)},Modifier.fillMaxWidth(),label={Text("Description / paragraph")},minLines=3)}
       item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Show homepage intro banner");Switch(homeIntroEnabled,{homeIntroEnabled=it})}}
       item{
        val primaryPreview=runCatching{androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(themePrimary.trim()))}.getOrDefault(MaterialTheme.colorScheme.primary)
        val accentPreview=runCatching{androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(themeAccent.trim()))}.getOrDefault(MaterialTheme.colorScheme.secondary)
        val backgroundPreview=runCatching{androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(themeBackground.trim()))}.getOrDefault(MaterialTheme.colorScheme.surface)
        StoreGlassSurface(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){
         Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
          Text("Live theme preview",fontWeight=FontWeight.Bold,color=primaryPreview)
          if(headerTaglineEnabled)Text(headerTagline,color=accentPreview,style=MaterialTheme.typography.labelSmall)
          if(headerNoteEnabled)Text(headerNote,color=primaryPreview,style=MaterialTheme.typography.bodySmall)
          Text("Yaseen Kirana Store",color=primaryPreview,fontWeight=FontWeight.Bold)
          if(homeIntroEnabled){Text(homeIntroEyebrow,color=accentPreview,fontWeight=FontWeight.SemiBold);Text(homeIntroTitle,color=primaryPreview,style=MaterialTheme.typography.titleMedium);Text(homeIntroDescription,color=primaryPreview,style=MaterialTheme.typography.bodySmall)}
          Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
           Button(onClick={},colors=ButtonDefaults.buttonColors(containerColor=primaryPreview)){Text("Shop now")}
           Text("Offer highlight",color=accentPreview,fontWeight=FontWeight.Bold)
          }
          Text("Pattern: $themePattern • Card: $themeCard • Button: $themeButton • Font: $themeFont",color=primaryPreview,style=MaterialTheme.typography.bodySmall)
          Text(if(themeMode=="dark")"Dark mode selected" else "Light mode selected",color=primaryPreview,style=MaterialTheme.typography.bodySmall)
         }
        }
       }
       item{
        Button(enabled=!busy,onClick={
         val ss=session
         val hexPattern=Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")
         if(!hexPattern.matches(themePrimary.trim())||!hexPattern.matches(themeAccent.trim())||!hexPattern.matches(themeBackground.trim())){
          message="Theme colours valid HEX format mein dein, jaise #173D32."
         }else if(ss==null){
          message="Admin session nahi mila. Dobara login karein."
         }else scope.launch{
          busy=true
          try{
           val stamp=java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("UTC")}.format(java.util.Date())
           val themeRow=withContext(Dispatchers.IO){api.adminTable("store_site_theme","theme",ss,"&id=eq.1&limit=1")}.optJSONObject(0)
            ?:throw IllegalStateException("Website theme row nahi mila. Save nahi hua.")
           val mergedTheme=themeRow.optJSONObject("theme")?.let{JSONObject(it.toString())}?:JSONObject()
           val values=JSONObject()
            .put("primary",themePrimary.trim()).put("accent",themeAccent.trim()).put("background",themeBackground.trim())
            .put("mode",themeMode).put("pattern",themePattern).put("card",themeCard).put("button",themeButton).put("font",themeFont.trim())
            .put("headerTagline",headerTagline.trim()).put("headerTaglineEnabled",headerTaglineEnabled)
            .put("headerNote",headerNote.trim()).put("headerNoteEnabled",headerNoteEnabled)
            .put("homeIntroEyebrow",homeIntroEyebrow.trim()).put("homeIntroTitle",homeIntroTitle.trim())
            .put("homeIntroDescription",homeIntroDescription.trim()).put("homeIntroEnabled",homeIntroEnabled)
           val keys=values.keys()
           while(keys.hasNext()){val key=keys.next();mergedTheme.put(key,values.get(key))}
           withContext(Dispatchers.IO){api.adminPatch("store_site_theme","1",JSONObject().put("theme",mergedTheme).put("updated_at",stamp),ss)}
           val check=withContext(Dispatchers.IO){api.adminTable("store_site_theme","theme",ss,"&id=eq.1&limit=1")}.optJSONObject(0)?.optJSONObject("theme")
             ?:throw IllegalStateException("Save ke baad website theme verify nahi ho paya.")
           val verifyKeys=values.keys()
           while(verifyKeys.hasNext()){val key=verifyKeys.next();if(!check.has(key)||check.opt(key).toString()!=values.opt(key).toString())throw IllegalStateException("Theme field '$key' database mein verify nahi hua.")}
           message="Header text aur Homepage Intro Banner settings successfully saved."
           loadAll(ss)
          }catch(e:Exception){message="Website Theme save failed: ${e.message?: "Please retry."}"}
          finally{busy=false}
         }
        },modifier=Modifier.fillMaxWidth()){
         Text(if(busy)"Saving website theme..." else "Save Website Theme & Header")
        }
       }
       item{Divider()}
      item{Divider()}
      item{Text("Delivery & Payment",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Home delivery available");Switch(deliveryEnabled,{deliveryEnabled=it})}}
      item{OutlinedTextField(deliveryCharge,{deliveryCharge=it},Modifier.fillMaxWidth(),label={Text("Delivery charge ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{OutlinedTextField(freeDeliveryMinimum,{freeDeliveryMinimum=it},Modifier.fillMaxWidth(),label={Text("Free delivery above ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{OutlinedTextField(minimumDeliveryOrder,{minimumDeliveryOrder=it},Modifier.fillMaxWidth(),label={Text("Minimum delivery order (blank = none)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("UPI enabled");Switch(upiEnabled,{upiEnabled=it})}}
      item{OutlinedTextField(upiId,{upiId=it},Modifier.fillMaxWidth(),label={Text("UPI ID")})}
      item{OutlinedTextField(payeeName,{payeeName=it},Modifier.fillMaxWidth(),label={Text("UPI payee name")})}
      item{
       Button(enabled=!busy,onClick={
        val latitude=shopLatitude.toDoubleOrNull()
        val longitude=shopLongitude.toDoubleOrNull()
        val charge=deliveryCharge.toDoubleOrNull()
        val freeMinimum=freeDeliveryMinimum.toDoubleOrNull()
        val minOrder=minimumDeliveryOrder.takeIf{it.isNotBlank()}?.toDoubleOrNull()
        val prepMinutes=extraPrep.toIntOrNull()
        val timePattern=Regex("^([01]?[0-9]|2[0-3]):[0-5][0-9]$")
        fun strictDate(value:String,pattern:String):Boolean{val format=java.text.SimpleDateFormat(pattern,Locale.US).apply{isLenient=false;timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata")};val position=java.text.ParsePosition(0);val parsed=format.parse(value,position);return parsed!=null&&position.index==value.length}
        val pauseValue=pauseUntil.trim()
        val normalizedPause=when{
         pauseValue.isBlank()->null
         strictDate(pauseValue,"yyyy-MM-dd")->pauseValue
         strictDate(pauseValue,"yyyy-MM-dd'T'HH:mm:ss.SSSXXX")->pauseValue
         strictDate(pauseValue,"yyyy-MM-dd'T'HH:mm:ssXXX")->pauseValue
         strictDate(pauseValue,"yyyy-MM-dd'T'HH:mm")->java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata")}.format(java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm",Locale.US).apply{isLenient=false;timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata")}.parse(pauseValue)!!)
         strictDate(pauseValue,"yyyy-MM-dd HH:mm")->java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata")}.format(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).apply{isLenient=false;timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata")}.parse(pauseValue)!!)
         else->"INVALID"
        }
        val validHolidayStart=holidayStart.isBlank()||strictDate(holidayStart.trim(),"yyyy-MM-dd")
        val validHolidayEnd=holidayEnd.isBlank()||strictDate(holidayEnd.trim(),"yyyy-MM-dd")
        val validationError=when{
         latitude==null||!latitude.isFinite()||latitude !in -90.0..90.0 -> "Shop latitude -90 se 90 ke beech valid number hona chahiye."
         longitude==null||!longitude.isFinite()||longitude !in -180.0..180.0 -> "Shop longitude -180 se 180 ke beech valid number hona chahiye."
         charge==null||!charge.isFinite()||charge<0.0 -> "Delivery charge mein zero ya positive amount enter karein."
         freeMinimum==null||!freeMinimum.isFinite()||freeMinimum<0.0 -> "Free delivery minimum mein valid amount enter karein."
         !minimumDeliveryOrder.isBlank()&&(minOrder==null||!minOrder.isFinite()||minOrder<0.0) -> "Minimum delivery order blank ya valid positive amount hona chahiye."
         prepMinutes==null||prepMinutes<0 -> "Extra preparation minutes mein zero ya positive whole number enter karein."
         normalizedPause=="INVALID" -> "Temporary pause date/time valid format mein dein: YYYY-MM-DD ya YYYY-MM-DD HH:mm (24-hour)."
         !validHolidayStart||!validHolidayEnd -> "Holiday dates valid YYYY-MM-DD format mein dein."
         holidayStart.isNotBlank()!=holidayEnd.isNotBlank() -> "Holiday range ke liye start aur end dono dates bharna zaroori hai."
         holidayStart.isNotBlank()&&holidayStart.trim()>holidayEnd.trim() -> "Holiday start date, end date se pehle ya same honi chahiye."
         scheduleEnabled&&(!timePattern.matches(openingTime.trim())||!timePattern.matches(closingTime.trim())||openingTime.trim()>=closingTime.trim()) -> "Schedule ON hai: valid opening aur closing time dein; closing time opening ke baad honi chahiye."
         upiEnabled&&!Regex("^[A-Za-z0-9._-]+@[A-Za-z0-9.-]+$").matches(upiId.trim()) -> "UPI enabled hai: valid UPI ID enter karein, jaise name@bank."
         upiEnabled&&payeeName.isBlank() -> "UPI enabled hai: UPI payee name khaali nahi ho sakta."
         else -> null
        }
        if(validationError!=null){message=validationError}
        else{
         val ss=session
         if(ss==null){message="Admin session nahi mila. Dobara login karein."}
         else scope.launch{
          busy=true
          val savedSections=mutableListOf<String>()
          try{
           val timestamp=java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("UTC")}.format(java.util.Date())
            fun putIfChanged(patch:JSONObject, current:JSONObject, key:String, value:Any) {
             val old=current.opt(key)
             val same=when {
              old==null -> false
              old===JSONObject.NULL && value===JSONObject.NULL -> true
              old is Number && value is Number -> old.toDouble()==value.toDouble()
              else -> old.toString()==value.toString()
             }
             if(!same) patch.put(key,value)
            }
            // Compare against the latest server row and send only fields the admin changed.
            val currentShop=withContext(Dispatchers.IO){api.adminTable("store_shop_control","*",ss,"&id=eq.1&limit=1")}.optJSONObject(0)?:JSONObject()
            val currentDelivery=withContext(Dispatchers.IO){api.adminTable("store_delivery_settings","*",ss,"&id=eq.1&limit=1")}.optJSONObject(0)?:JSONObject()
            val currentPayment=withContext(Dispatchers.IO){api.adminTable("store_payment_settings","*",ss,"&id=eq.1&limit=1")}.optJSONObject(0)?:JSONObject()

            val shopValues=JSONObject().put("shop_open",shopOpen).put("shop_latitude",latitude!!).put("shop_longitude",longitude!!)
             .put("delivery_orders_enabled",deliveryOrdersEnabled).put("pickup_orders_enabled",pickupOrdersEnabled)
             .put("schedule_enabled",scheduleEnabled).put("busy_mode",busyMode).put("pause_until",normalizedPause?:JSONObject.NULL)
             .put("opening_time",openingTime.trim()).put("closing_time",closingTime.trim()).put("extra_prep_minutes",prepMinutes!!)
             .put("customer_notice",customerNotice).put("closed_message",closedMessage)
             .put("holiday_start",if(holidayStart.isBlank())JSONObject.NULL else holidayStart.trim())
             .put("holiday_end",if(holidayEnd.isBlank())JSONObject.NULL else holidayEnd.trim())
            val shopPatch=JSONObject()
            listOf("shop_open","shop_latitude","shop_longitude","delivery_orders_enabled","pickup_orders_enabled","schedule_enabled","busy_mode","pause_until","opening_time","closing_time","extra_prep_minutes","customer_notice","closed_message","holiday_start","holiday_end").forEach{key->putIfChanged(shopPatch,currentShop,key,shopValues.get(key))}
            if(shopPatch.length()>0){shopPatch.put("id",1).put("updated_at",timestamp);withContext(Dispatchers.IO){api.adminUpsertById("store_shop_control",shopPatch,ss)};savedSections.add("Shop")}

            val deliveryValues=JSONObject().put("delivery_enabled",deliveryEnabled).put("delivery_charge",charge!!).put("free_delivery_minimum",freeMinimum!!).put("minimum_order_amount",minOrder?:JSONObject.NULL)
            val deliveryPatch=JSONObject()
            listOf("delivery_enabled","delivery_charge","free_delivery_minimum","minimum_order_amount").forEach{key->putIfChanged(deliveryPatch,currentDelivery,key,deliveryValues.get(key))}
            if(deliveryPatch.length()>0){deliveryPatch.put("id",1).put("updated_at",timestamp);withContext(Dispatchers.IO){api.adminUpsertById("store_delivery_settings",deliveryPatch,ss)};savedSections.add("Delivery")}

            val paymentValues=JSONObject().put("upi_enabled",upiEnabled).put("upi_id",upiId.trim()).put("payee_name",payeeName.trim())
            val paymentPatch=JSONObject()
            listOf("upi_enabled","upi_id","payee_name").forEach{key->putIfChanged(paymentPatch,currentPayment,key,paymentValues.get(key))}
            if(paymentPatch.length()>0){paymentPatch.put("id",1).put("updated_at",timestamp);withContext(Dispatchers.IO){api.adminUpsertById("store_payment_settings",paymentPatch,ss)};savedSections.add("Payment")}

            if(savedSections.isEmpty())message="Koi nayi change nahi mili. Existing settings bilkul waise hi rakhi gayi hain."
            else message="Only changed settings saved: ${savedSections.joinToString()}."
            loadAll(ss)
          }catch(ex:Exception){
           message=if(savedSections.isEmpty())"Settings save failed: ${ex.message?: "Please check connection and retry."}" else "Partially saved: ${savedSections.joinToString()}. Remaining settings failed: ${ex.message?: "Please retry."}"
          }finally{busy=false}
         }
        }
       },modifier=Modifier.fillMaxWidth()){
        Text(if(busy)"Saving settings..." else "Save Store Settings")
       }
      }
     }
     "Notifications"->LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
      item{Text("Customer Broadcast",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
      item{val enabled=NotificationManagerCompat.from(context).areNotificationsEnabled();StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text(if(enabled)"Device notifications are enabled" else "Device notifications are turned off",fontWeight=FontWeight.Bold,color=if(enabled)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error);Text("Naye order ke push alerts ke liye Android settings mein Yaseen Store Admin notifications allow rakhein.",style=MaterialTheme.typography.bodySmall);OutlinedButton(onClick={context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))},modifier=Modifier.fillMaxWidth()){Text("Open Android notification settings")}}}}
      item{OutlinedTextField(campaignTitle,{campaignTitle=it},Modifier.fillMaxWidth(),label={Text("Notification title")})}
      item{OutlinedTextField(campaignBody,{campaignBody=it},Modifier.fillMaxWidth(),label={Text("Message")},minLines=3)}
      item{Button(enabled=campaignTitle.isNotBlank()&&campaignBody.isNotBlank()&&!busy,onClick={scope.launch{busy=true;try{withContext(Dispatchers.IO){api.sendCampaign(campaignTitle,campaignBody,session!!)};message="Notification campaign request sent.";campaignTitle="";campaignBody="";loadAdminNotifications(session!!)}catch(e:Exception){message=e.message?: "Send failed"}finally{busy=false}}}){Text("Send Notification")}}
      item{Divider()}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Notification History",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);TextButton(onClick={loadAdminNotifications(session!!)},enabled=!adminNotificationsLoading){Text(if(adminNotificationsLoading)"Loading…" else "Refresh")}}}
      if(adminNotificationsLoading) item{LinearProgressIndicator(Modifier.fillMaxWidth())}
      if(adminNotificationsError) item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Notification history load nahi hui. Connection check karke retry karein.",color=MaterialTheme.colorScheme.error);OutlinedButton(onClick={loadAdminNotifications(session!!)},enabled=!adminNotificationsLoading,modifier=Modifier.fillMaxWidth()){Text("Retry notification history")}}}
      if(adminNotifications.isEmpty()&&!adminNotificationsLoading&&!adminNotificationsError) item{Text("Abhi notification history khaali hai.",color=MaterialTheme.colorScheme.secondary)}
      items(adminNotifications){n->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
       Text(n.optString("title"),fontWeight=FontWeight.Bold)
       Text(n.optString("body"))
       Text(n.optString("created_at"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Text(if(n.optBoolean("is_read"))"Read" else "Unread",style=MaterialTheme.typography.labelSmall);if(!n.optBoolean("is_read"))TextButton(onClick={updateAdminNotification("mark-read",n.optString("id"))}){Text("Mark read")};TextButton(onClick={updateAdminNotification("delete",n.optString("id"))}){Text("Delete")}}
      }}}
     }
    
     }
    }
    }
   }
  }
 }
 LaunchedEffect(tab,session?.userId){if(tab=="Notifications")session?.let{loadAdminNotifications(it)}}
  LaunchedEffect(tab,session?.userId){if(tab=="Festivals"){val ss=session?:return@LaunchedEffect;festivalLoading=true;festivalError="";try{val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(ss)};festivalRows=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}}catch(e:Exception){festivalError=e.message?: "Festival campaigns load nahi hui."}finally{festivalLoading=false}}}
  LaunchedEffect(tab,waOrderType,session?.userId){if(tab=="WhatsApp Import"){val ss=session?:return@LaunchedEffect;waSlotsLoading=true;try{val result=withContext(Dispatchers.IO){api.availableSlots(waOrderType,ss.accessToken)};waSlotsEnabled=result.enabled;waSlots=result.slots;waSelectedSlotId=waSlots.firstOrNull()?.id.orEmpty()}catch(e:Exception){waSlotsEnabled=false;waSlots=emptyList();waStatus="Time slots load nahi hue: ${e.message?: "Retry karein."}"}finally{waSlotsLoading=false}}}
 LaunchedEffect(selectedOrder?.optString("id")){val arr=selectedOrder?.optJSONArray("items")?:JSONArray();billDraft=(0 until arr.length()).mapNotNull{arr.optJSONObject(it)?.let{v->JSONObject(v.toString())}};billRevisionReason="";showBillEditor=false}
 LaunchedEffect(trackingOrderId,orders){if(trackingOrderId!=null&&orders.none{it.optString("id")==trackingOrderId&&it.optString("order_status")=="out_for_delivery"})trackingOrderId=null}
 DisposableEffect(trackingOrderId,session){val id=trackingOrderId;val s=session;var listener:LocationListener?=null;val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager;val hasFine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;val hasCoarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;if(id!=null&&s!=null&&(hasFine||hasCoarse)){listener=object:LocationListener{override fun onLocationChanged(location:Location){scope.launch{runCatching{withContext(Dispatchers.IO){api.adminUpdateDeliveryLocation(id,location.latitude,location.longitude,s)}}}}};val providers=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).filter{provider->runCatching{lm.isProviderEnabled(provider)}.getOrDefault(false)};providers.mapNotNull{provider->runCatching{lm.getLastKnownLocation(provider)}.getOrNull()}.maxByOrNull{it.time}?.let{last->scope.launch{runCatching{withContext(Dispatchers.IO){api.adminUpdateDeliveryLocation(id,last.latitude,last.longitude,s)}}}};providers.forEach{provider->runCatching{lm.requestLocationUpdates(provider,15000L,15f,listener!!)}}};onDispose{listener?.let{runCatching{lm.removeUpdates(it)}}}}
 LaunchedEffect(selectedOrder?.optString("id")){
  selectedOrder?.let{order->
   val saved=order.optJSONArray("packing_checklist")?:JSONArray()
   val state=mutableMapOf<String,Boolean>()
   for(i in 0 until saved.length()){val row=saved.optJSONObject(i)?:continue;val itemId=row.optString("item_id");if(itemId.isNotBlank())state[itemId]=row.optDouble("packed_quantity",0.0)>=row.optDouble("ordered_quantity",0.0)}
   val lines=order.optJSONArray("items")?:JSONArray()
   for(i in 0 until lines.length()){val line=lines.optJSONObject(i)?:continue;val itemId=line.optString("id");if(itemId.isNotBlank()&&!state.containsKey(itemId))state[itemId]=false}
   packingDraft=state
   packingBagCount=order.optString("packing_bag_count","0").ifBlank{"0"}
   packingNote=order.optString("packing_note","")
  }
 }
 if(selectedOrder!=null){val o=selectedOrder!!;AlertDialog(onDismissRequest={selectedOrder=null},title={Text("Order #${o.optString("order_number")}")},text={Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)){StoreGlassSurface(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Customer: ${o.optString("customer_name")} • ${o.optString("customer_mobile")}",fontWeight=FontWeight.SemiBold);Text("Status: ${o.optString("order_status")}",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);Text("Address: ${o.optString("delivery_address")}");Text("Total: ₹${o.optString("total")}",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}};
 if(o.optString("order_status") in listOf("accepted","processing")){
  val packLines=o.optJSONArray("items")?:JSONArray()
  Text("📦 Packaging Verification",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
  Text("Har product ko theli/katte mein rakhne ke baad tick karein. Packed quantity order quantity ke barabar honi chahiye.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  for(i in 0 until packLines.length()){
   val line=packLines.optJSONObject(i)?:continue
   val itemId=line.optString("id")
   val qty=line.optDouble("quantity",0.0)
   Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
    Checkbox(checked=packingDraft[itemId]==true,onCheckedChange={checked->packingDraft=packingDraft.toMutableMap().apply{put(itemId,checked)}})
    Column(Modifier.weight(1f)){Text(line.optString("product_name"),fontWeight=FontWeight.SemiBold);Text("Ordered: ${line.optString("quantity")} ${line.optString("unit")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
    Text(if(packingDraft[itemId]==true)"Packed" else "Pending",style=MaterialTheme.typography.labelSmall,color=if(packingDraft[itemId]==true)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
   }
  }
  OutlinedTextField(packingBagCount,{packingBagCount=it.filter(Char::isDigit).take(4)},modifier=Modifier.fillMaxWidth(),label={Text("Theli / katte ki ginti")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
  OutlinedTextField(packingNote,{packingNote=it.take(300)},modifier=Modifier.fillMaxWidth(),label={Text("Packing note (optional)")},singleLine=false,minLines=2)
  val packedCount=packLines.let{arr->(0 until arr.length()).count{idx->val line=arr.optJSONObject(idx)?:JSONObject();packingDraft[line.optString("id")]==true}}
  Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){Text("Packing progress:",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold);AnimatedContent(targetState=packedCount,label="order-packing-progress-count"){count->Text("$count / ${packLines.length()} items",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}
  Button(enabled=!busy&&packLines.length()>0,onClick={
   val bags=packingBagCount.toIntOrNull()?:0
   if(bags !in 0..1000){message="Theli/katte ki ginti 0 se 1000 ke beech dalein."}else{
    val checklist=JSONArray()
    for(idx in 0 until packLines.length()){val line=packLines.optJSONObject(idx)?:continue;val id=line.optString("id");val qty=line.optDouble("quantity",0.0);checklist.put(JSONObject().put("item_id",id).put("packed_quantity",if(packingDraft[id]==true)qty else 0.0))}
    val s=session!!
    scope.launch{busy=true;try{
     val saved=withContext(Dispatchers.IO){api.adminUpdateOrderPacking(o.optString("id"),checklist,bags,packingNote,s)}
     val updated=JSONObject(o.toString()).put("packing_checklist",saved.optJSONArray("packing_checklist")?:JSONArray()).put("packing_bag_count",bags).put("packing_note",packingNote)
     if(saved.isNull("packing_verified_at"))updated.put("packing_verified_at",JSONObject.NULL) else updated.put("packing_verified_at",saved.optString("packing_verified_at"))
     selectedOrder=updated
     orders=orders.map{row->if(row.optString("id")==o.optString("id"))JSONObject(row.toString()).put("packing_checklist",updated.optJSONArray("packing_checklist")?:JSONArray()).put("packing_bag_count",bags).put("packing_note",packingNote).put("packing_verified_at",updated.opt("packing_verified_at")) else row}
     message=if(saved.optBoolean("packing_complete"))"✓ Packaging complete. Ab Out for Delivery allow hai." else "Packing progress save ho gaya. Kuch items abhi pending hain."
    }catch(e:Exception){message=e.message?: "Packing save nahi hui"}finally{busy=false}}
   }
  },modifier=Modifier.fillMaxWidth()){Text(if(busy)"Saving..." else "Save Packing Checklist")}
  if(!o.isNull("packing_verified_at"))Text("✓ Packing verified at ${o.optString("packing_verified_at")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
 }
 if(o.optString("order_status")=="out_for_delivery"){Text("Delivery OTP verification");OutlinedTextField(otp,{otp=it.filter(Char::isDigit).take(8)},label={Text("Enter delivery OTP")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))};if(showBillEditor){Text("Bill editor • quantity, unit price aur item remove",fontWeight=FontWeight.Bold);OutlinedTextField(value=billRevisionReason,onValueChange={billRevisionReason=it},modifier=Modifier.fillMaxWidth(),label={Text("Customer ko dikhne wala revision reason")},placeholder={Text("Jaise: Stock kam tha, isliye quantity revise ki hai.")},minLines=2);billDraft.forEachIndexed{index,x->Column{Text(x.optString("product_name"),fontWeight=FontWeight.SemiBold);Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){OutlinedTextField(x.optString("quantity"),{v->billDraft=billDraft.mapIndexed{j,item->if(j==index)JSONObject(item.toString()).put("quantity",v) else item}},Modifier.weight(1f),label={Text("Qty")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(x.optString("unit_price"),{v->billDraft=billDraft.mapIndexed{j,item->if(j==index)JSONObject(item.toString()).put("unit_price",v) else item}},Modifier.weight(1f),label={Text("Unit price")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));TextButton(enabled=billDraft.size>1,onClick={billDraft=billDraft.filterIndexed{j,_->j!=index}}){Text("Remove")}}}};Text("Tip: kisi item ki quantity 0 karne par woh item save ke waqt remove ho jayega. Kam se kam ek item bill mein rehna zaroori hai.",style=MaterialTheme.typography.bodySmall)} }},confirmButton={Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){if(o.optString("order_status") !in listOf("completed","cancelled")){if(!showBillEditor){TextButton(onClick={showBillEditor=true}){Text("Edit Bill")}}else TextButton(onClick={val s=session!!;scope.launch{try{val items=JSONArray();billDraft.forEach{line->val quantity=line.optString("quantity").toDoubleOrNull()?:throw IllegalArgumentException("Quantity valid number honi chahiye.");val unitPrice=line.optString("unit_price").toDoubleOrNull()?:throw IllegalArgumentException("Unit price valid number honi chahiye.");if(quantity<0||unitPrice<0)throw IllegalArgumentException("Quantity negative nahi ho sakti aur price zero ya usse zyada hona chahiye.");if(quantity>0){if(line.optString("product_name").isBlank()||line.optString("unit").isBlank())throw IllegalArgumentException("Product name aur unit missing hai.");items.put(JSONObject(line.toString()).put("quantity",quantity).put("unit_price",unitPrice))}};if(items.length()==0)throw IllegalArgumentException("Bill mein kam se kam ek item rehna chahiye. Last item remove nahi kar sakte.");if(billRevisionReason.isBlank())throw IllegalArgumentException("Customer ko batane ke liye bill revision ka reason likhein.");val saved=withContext(Dispatchers.IO){api.adminEditBill(o.optString("id"),items,billRevisionReason.trim(),s)};val billNotice=runCatching{withContext(Dispatchers.IO){api.sendBillRevisionNotification(o.optString("id"),s)}}.getOrNull();message="Bill updated • New total ₹${saved.optString("total")}"+if(billNotice==null||billNotice.optInt("sent",0)<=0||billNotice.optInt("failed",0)>0)" • Customer notification could not be confirmed; check registered FCM token." else " • Customer notified.";selectedOrder=null;loadAll(s)}catch(e:Exception){message=e.message?: "Bill update failed"}}}){Text("Save Bill")}};if(o.optString("payment_status")=="pending"){TextButton(onClick={val ss=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminUpdatePaymentStatus(o.optString("id"),"paid",ss)};message="Payment marked as received.";selectedOrder=null;loadAll(ss)}catch(ex:Exception){message=ex.message?: "Payment update failed"}}}){Text("Mark Paid")}};if(o.optString("order_status")=="out_for_delivery"){Button(onClick={val s=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminVerifyOtp(o.optString("id"),otp,s)};val completedNotice=notifyCustomerForStatus(o.optString("id"),"completed",s);message=if(completedNotice)"OTP verified. Order completed • Customer notified." else "OTP verified. Order completed, but customer notification could not be confirmed.";selectedOrder=null;otp="";trackingOrderId=null;loadAll(s)}catch(e:Exception){message=e.message?: "OTP verify failed"}}},enabled=otp.length>=4){Text("Verify OTP")}};if(o.optString("order_status") in listOf("new","accepted","processing")){TextButton(onClick={selectedOrder=null;runOrderAction(o,"cancelled")}){Text("Cancel Order")}}}},dismissButton={TextButton(onClick={selectedOrder=null}){Text("Close")}})}
 LaunchedEffect(selectedCounterSale?.optString("id")){
  selectedCounterSale?.let{sale->
   val s=session
   if(s!=null)try{
    val rows=withContext(Dispatchers.IO){api.adminTable("store_counter_sale_items","id,sale_id,product_name,unit,quantity",s,"&sale_id=eq.${sale.optString("id")}&order=created_at.asc")}
    counterPackingLines=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)?.let{row->JSONObject(row.toString())}}
    val saved=sale.optJSONArray("packing_checklist")?:JSONArray()
    val state=mutableMapOf<String,Boolean>()
    for(i in 0 until saved.length()){val row=saved.optJSONObject(i)?:continue;val id=row.optString("item_id");state[id]=row.optDouble("packed_quantity",0.0)>=row.optDouble("ordered_quantity",0.0)}
    counterPackingLines.forEach{line->state.putIfAbsent(line.optString("id"),false)}
    counterPackingDraft=state
    counterPackingBagCount=sale.optString("packing_bag_count","0").ifBlank{"0"}
    counterPackingNote=sale.optString("packing_note","")
   }catch(e:Exception){message=e.message?: "Counter bill items load nahi hue";counterPackingLines=emptyList()}
  }
 }
 if(selectedCounterSale!=null){
  val sale=selectedCounterSale!!
  AlertDialog(onDismissRequest={selectedCounterSale=null},title={Text("Counter Bill #${sale.optString("counter_number")} • Packaging")},text={
   Column(Modifier.heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Text("Har item ko theli/katte mein rakhne ke baad tick karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
    if(counterPackingLines.isEmpty())Text("Is bill ke items load nahi hue. Close karke dobara kholein.",color=MaterialTheme.colorScheme.error)
    counterPackingLines.forEach{line->
     val id=line.optString("id")
     Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
      Checkbox(checked=counterPackingDraft[id]==true,onCheckedChange={checked->counterPackingDraft=counterPackingDraft.toMutableMap().apply{put(id,checked)}})
      Column(Modifier.weight(1f)){Text(line.optString("product_name"),fontWeight=FontWeight.SemiBold);Text("Qty: ${line.optString("quantity")} ${line.optString("unit")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      Text(if(counterPackingDraft[id]==true)"Packed" else "Pending",style=MaterialTheme.typography.labelSmall,color=if(counterPackingDraft[id]==true)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
     }
    }
    OutlinedTextField(counterPackingBagCount,{counterPackingBagCount=it.filter(Char::isDigit).take(4)},modifier=Modifier.fillMaxWidth(),label={Text("Theli / katte ki ginti")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
    OutlinedTextField(counterPackingNote,{counterPackingNote=it.take(300)},modifier=Modifier.fillMaxWidth(),label={Text("Packing note (optional)")},minLines=2)
    val packed=counterPackingLines.count{counterPackingDraft[it.optString("id")]==true}
    Text("Packing progress: $packed / ${counterPackingLines.size} items",fontWeight=FontWeight.Bold)
    if(!sale.isNull("packing_verified_at"))Text("✓ Packing verified at ${sale.optString("packing_verified_at")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
   }
  },confirmButton={
   Button(enabled=!busy&&counterPackingLines.isNotEmpty(),onClick={
    val bags=counterPackingBagCount.toIntOrNull()?:0
    if(bags !in 0..1000){message="Theli/katte ki ginti 0 se 1000 ke beech dalein."}
    else{
     val checklist=JSONArray()
     counterPackingLines.forEach{line->val qty=line.optDouble("quantity",0.0);checklist.put(JSONObject().put("item_id",line.optString("id")).put("packed_quantity",if(counterPackingDraft[line.optString("id")]==true)qty else 0.0))}
     val s=session!!
     scope.launch{busy=true;try{
      val saved=withContext(Dispatchers.IO){api.adminRpc("admin_update_counter_sale_packing",s,JSONObject().put("p_sale_id",sale.optString("id")).put("p_checklist",checklist).put("p_bag_count",bags).put("p_note",counterPackingNote))}
      val updated=JSONObject(sale.toString()).put("packing_checklist",saved.optJSONArray("packing_checklist")?:JSONArray()).put("packing_bag_count",bags).put("packing_note",counterPackingNote)
      if(saved.isNull("packing_verified_at"))updated.put("packing_verified_at",JSONObject.NULL) else updated.put("packing_verified_at",saved.optString("packing_verified_at"))
      counterSales=counterSales.map{row->if(row.optString("id")==sale.optString("id"))updated else row}
      selectedCounterSale=updated
      message=if(saved.optBoolean("packing_complete"))"✓ Counter bill packing complete." else "Packing progress save ho gaya. Kuch items pending hain."
     }catch(e:Exception){message=e.message?: "Counter packing save nahi hui"}finally{busy=false}}
    }
   }){Text(if(busy)"Saving..." else "Save Packing Checklist")}
  },dismissButton={TextButton(onClick={selectedCounterSale=null}){Text("Close")}})
 }
 if(showAddOffer){AlertDialog(onDismissRequest={showAddOffer=false},title={Text("Create Active Offer")},text={Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(newOfferTitle,{newOfferTitle=it},label={Text("Offer title")});OutlinedTextField(newOfferDescription,{newOfferDescription=it},label={Text("Description")},minLines=2);OutlinedTextField(newOfferCode,{newOfferCode=it},label={Text("Offer code (optional)")});OutlinedTextField(newOfferStartsAt,{newOfferStartsAt=it},label={Text("Start date & time (optional)")},placeholder={Text("2026-12-06T10:00:00+05:30")},singleLine=true);OutlinedTextField(newOfferEndsAt,{newOfferEndsAt=it},label={Text("End date & time (optional)")},placeholder={Text("2026-12-07T22:00:00+05:30")},singleLine=true);Text("Format: YYYY-MM-DDTHH:mm:ss+05:30 (India time). Dono fields blank rakhen to offer ki koi date limit nahi hogi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){TextButton(onClick={newOfferStartsAt=java.time.OffsetDateTime.now().withSecond(0).withNano(0).toString()}){Text("Start now")};TextButton(onClick={newOfferEndsAt=java.time.OffsetDateTime.now().plusDays(1).withSecond(0).withNano(0).toString()}){Text("End in 24h")};TextButton(onClick={newOfferStartsAt="";newOfferEndsAt=""}){Text("Clear dates")}};OutlinedTextField(newOfferMinimum,{newOfferMinimum=it},label={Text("Minimum cart value")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=newOfferKind=="discounted_product",onClick={newOfferKind="discounted_product"},label={Text("Discounted")});FilterChip(selected=newOfferKind=="free_product",onClick={newOfferKind="free_product"},label={Text("Free")})};Box{OutlinedButton(onClick={offerProductMenu=true},modifier=Modifier.fillMaxWidth()){Text(products.firstOrNull{it.optString("id")==newOfferProductId}?.optString("name_hi").orEmpty().ifBlank{products.firstOrNull{it.optString("id")==newOfferProductId}?.optString("name_en")?:"Select reward product"})};DropdownMenu(expanded=offerProductMenu,onDismissRequest={offerProductMenu=false}){products.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={newOfferProductId=p.optString("id");offerProductMenu=false})}}};OutlinedTextField(newOfferRewardPrice,{newOfferRewardPrice=it},label={Text("Reward price (₹)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("First order only");Switch(newOfferFirstOrderOnly,{newOfferFirstOrderOnly=it})};Text("Customer must manually add/claim the reward; it will not be auto-added.",style=MaterialTheme.typography.bodySmall)}},confirmButton={Button(enabled=newOfferTitle.isNotBlank()&&newOfferMinimum.toDoubleOrNull()!=null&&newOfferRewardPrice.toDoubleOrNull()!=null&&newOfferProductId.isNotBlank()&&!busy,onClick={val normalizedCode=newOfferCode.trim().uppercase();if(normalizedCode.isNotBlank()&&!Regex("[A-Z0-9-]{3,20}").matches(normalizedCode)){message="Offer code 3-20 characters ka ho; sirf A-Z, 0-9 aur hyphen use karein.";return@Button};if(normalizedCode.isNotBlank()&&offers.any{it.optString("code").trim().equals(normalizedCode,true)}){message="Ye offer code pehle se use ho raha hai. Unique code enter karein.";return@Button};val startText=newOfferStartsAt.trim();val endText=newOfferEndsAt.trim();val startInstant=if(startText.isBlank())null else runCatching{java.time.OffsetDateTime.parse(startText).toInstant()}.getOrElse{message="Start time valid ISO date/time aur timezone ke saath enter karein.";return@Button};val endInstant=if(endText.isBlank())null else runCatching{java.time.OffsetDateTime.parse(endText).toInstant()}.getOrElse{message="End time valid ISO date/time aur timezone ke saath enter karein.";return@Button};if(startInstant!=null&&endInstant!=null&&!endInstant.isAfter(startInstant)){message="Offer end time, start time ke baad hona chahiye.";return@Button};val ss=session!!;scope.launch{busy=true;try{offers.filter{it.optBoolean("is_active")}.forEach{old->withContext(Dispatchers.IO){api.adminPatch("store_offers",old.optString("id"),JSONObject().put("is_active",false),ss)}};val body=JSONObject().put("title",newOfferTitle.trim()).put("description",newOfferDescription.trim()).put("minimum_order",newOfferMinimum.toDouble()).put("offer_kind",newOfferKind).put("reward_product_id",newOfferProductId).put("reward_price",newOfferRewardPrice.toDouble()).put("is_first_order_only",newOfferFirstOrderOnly).put("code",normalizedCode.ifBlank{JSONObject.NULL}).put("starts_at",startText.ifBlank{JSONObject.NULL}).put("ends_at",endText.ifBlank{JSONObject.NULL}).put("is_active",true);withContext(Dispatchers.IO){api.adminInsert("store_offers",body,ss)};showAddOffer=false;message="Active offer created. Previous offer deactivated.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Offer save failed"}finally{busy=false}}}){Text("Save Offer")}},dismissButton={TextButton(onClick={showAddOffer=false}){Text("Cancel")}})}
 if(editBanner!=null){val row=editBanner!!;AlertDialog(onDismissRequest={if(!busy){editBanner=null;selectedBannerImageUri=null}},title={Text("Edit Banner")},text={Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(editBannerTitle,{editBannerTitle=it},label={Text("Title")});OutlinedTextField(editBannerSubtitle,{editBannerSubtitle=it},label={Text("Subtitle")});OutlinedTextField(editBannerImage,{editBannerImage=it},label={Text("Image URL")});OutlinedButton(onClick={bannerImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedBannerImageUri==null)"Choose banner image from gallery" else "Banner photo selected")};OutlinedTextField(editBannerMobileImage,{editBannerMobileImage=it},label={Text("Mobile image URL (optional)")});OutlinedTextField(editBannerLink,{editBannerLink=it},label={Text("Link URL (optional)")});OutlinedTextField(editBannerPlacement,{editBannerPlacement=it},label={Text("Placement")});OutlinedTextField(editBannerSort,{editBannerSort=it},label={Text("Sort order")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))}},confirmButton={Button(enabled=editBannerTitle.isNotBlank()&&(selectedBannerImageUri!=null||editBannerImage.startsWith("https://"))&&editBannerSort.toIntOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val uploadedBannerUrl=selectedBannerImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("banners/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",ss)}};val body=JSONObject().put("title",editBannerTitle.trim()).put("subtitle",editBannerSubtitle.trim()).put("image_url",uploadedBannerUrl?:editBannerImage.trim()).put("mobile_image_url",editBannerMobileImage.ifBlank{JSONObject.NULL}).put("link_url",editBannerLink.ifBlank{JSONObject.NULL}).put("placement",editBannerPlacement.ifBlank{"home_hero"}).put("sort_order",editBannerSort.toInt());withContext(Dispatchers.IO){api.adminPatch("store_banners",row.optString("id"),body,ss)};editBanner=null;selectedBannerImageUri=null;message="Banner updated.";loadAll(ss)}catch(e:Exception){message=e.message?: "Banner update failed"}finally{busy=false}}}){Text("Save Banner")}},dismissButton={TextButton(enabled=!busy,onClick={editBanner=null;selectedBannerImageUri=null}){Text("Cancel")}})}
 if(showAddBanner){AlertDialog(onDismissRequest={if(!busy){showAddBanner=false;selectedBannerImageUri=null}},title={Text("Add Banner")},text={Column(Modifier.heightIn(max=520.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(newBannerTitle,{newBannerTitle=it},label={Text("Title")});OutlinedTextField(newBannerSubtitle,{newBannerSubtitle=it},label={Text("Subtitle")});OutlinedTextField(newBannerImage,{newBannerImage=it},label={Text("Image URL")});OutlinedButton(onClick={bannerImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedBannerImageUri==null)"Choose banner image from gallery" else "Banner photo selected")};OutlinedTextField(newBannerMobileImage,{newBannerMobileImage=it},label={Text("Mobile image URL (optional)")});OutlinedTextField(newBannerLink,{newBannerLink=it},label={Text("Link URL (optional)")});OutlinedTextField(newBannerPlacement,{newBannerPlacement=it},label={Text("Placement: home_hero / home_middle / category")});OutlinedTextField(newBannerSort,{newBannerSort=it},label={Text("Sort order")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))}},confirmButton={Button(enabled=newBannerTitle.isNotBlank()&&(selectedBannerImageUri!=null||newBannerImage.startsWith("https://"))&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val uploadedBannerUrl=selectedBannerImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("banners/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",ss)}};withContext(Dispatchers.IO){api.adminInsert("store_banners",JSONObject().put("title",newBannerTitle.trim()).put("subtitle",newBannerSubtitle.trim()).put("image_url",uploadedBannerUrl?:newBannerImage.trim()).put("mobile_image_url",newBannerMobileImage.ifBlank{JSONObject.NULL}).put("link_url",newBannerLink.ifBlank{JSONObject.NULL}).put("placement",newBannerPlacement.ifBlank{"home_hero"}).put("sort_order",newBannerSort.toIntOrNull()?:0),ss)};showAddBanner=false;selectedBannerImageUri=null;newBannerTitle="";newBannerSubtitle="";newBannerImage="";newBannerMobileImage="";newBannerLink="";newBannerPlacement="home_hero";newBannerSort="0";message="Banner added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Banner save failed"}finally{busy=false}}}){Text("Save Banner")}},dismissButton={TextButton(enabled=!busy,onClick={showAddBanner=false;selectedBannerImageUri=null}){Text("Cancel")}})}
 if(showAddProduct){AlertDialog(onDismissRequest={showAddProduct=false},title={Text("Add Product")},text={Column(Modifier.heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(newProductEn,{newProductEn=it},label={Text("English product name")});OutlinedTextField(newProductHi,{newProductHi=it},label={Text("Hindi product name")});OutlinedTextField(newProductSlug,{newProductSlug=it},label={Text("Unique slug")});Box{OutlinedButton(onClick={newProductCategoryMenu=true},modifier=Modifier.fillMaxWidth()){Text(categories.firstOrNull{it.optString("id")==newProductCategoryId}?.optString("name_hi").orEmpty().ifBlank{categories.firstOrNull{it.optString("id")==newProductCategoryId}?.optString("name_en")?:"Select category"})};DropdownMenu(expanded=newProductCategoryMenu,onDismissRequest={newProductCategoryMenu=false}){categories.sortedWith(compareBy<JSONObject>{it.optString("parent_id").takeUnless{v->v=="null"}.orEmpty()}.thenBy{it.optInt("sort_order")}).forEach{cat->val isSub=cat.optString("parent_id").isNotBlank()&&cat.optString("parent_id")!="null";DropdownMenuItem(text={Text((if(isSub)"↳ " else "")+cat.optString("name_hi").ifBlank{cat.optString("name_en")})},onClick={newProductCategoryId=cat.optString("id");newProductCategoryMenu=false})}}};OutlinedButton(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val cat=categories.firstOrNull{it.optString("id")==newProductCategoryId};val fields=JSONObject().put("name_en",newProductEn).put("name_hi",newProductHi).put("brand","").put("unit",newProductUnit).put("category_en",cat?.optString("name_en")?:"").put("category_hi",cat?.optString("name_hi")?:"").put("keywords",newProductKeywords);val result=withContext(Dispatchers.IO){api.generateStoreDescription("product",fields,ss)};newProductDesc=result.getString("hi");newProductDescEn=result.getString("en");message="Hindi aur English product description ready. Save se pehle review karein."}catch(ex:Exception){message=ex.message?: "AI description generate nahi hui."}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("✨ Generate Hindi + English Description")};OutlinedTextField(newProductDesc,{newProductDesc=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(newProductDescEn,{newProductDescEn=it},label={Text("English description")},minLines=2);OutlinedTextField(newProductPrice,{newProductPrice=it},label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductStock,{newProductStock=it},label={Text("Opening stock")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductUnit,{newProductUnit=it},label={Text("Unit")});OutlinedButton(onClick={productImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedProductImageUri==null)"Choose product photo from gallery" else "Photo selected • choose another")};AnimatedVisibility(visible=selectedProductImageUri!=null,enter=fadeIn()+slideInVertically(initialOffsetY={it/4})){Column(verticalArrangement=Arrangement.spacedBy(5.dp)){AsyncImage(model=selectedProductImageUri,contentDescription="Selected product photo preview",modifier=Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop);Text("Selected photo preview • Upload hoga jab aap Save Product dabayenge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}};OutlinedTextField(newProductImage,{newProductImage=it},label={Text("Or paste image URL")});OutlinedTextField(newProductSku,{newProductSku=it},label={Text("SKU / Barcode")});OutlinedTextField(newProductPurchaseCost,{newProductPurchaseCost=it},label={Text("Purchase cost per unit")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductExpiry,{newProductExpiry=it},label={Text("Expiry date YYYY-MM-DD (optional)")});OutlinedTextField(newProductKeywords,{newProductKeywords=it},label={Text("Search keywords")})}},confirmButton={Button(enabled=newProductEn.isNotBlank()&&newProductPrice.toDoubleOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val slug=newProductSlug.ifBlank{newProductEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')};val uploadedImageUrl=selectedProductImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("products/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",ss)}};val body=JSONObject().put("name_en",newProductEn.trim()).put("name_hi",newProductHi.trim()).put("slug",slug).put("category_id",if(newProductCategoryId.isBlank())JSONObject.NULL else newProductCategoryId).put("description_hi",newProductDesc).put("description_en",newProductDescEn).put("price",newProductPrice.toDouble()).put("stock_qty",newProductStock.toDoubleOrNull()?:0.0).put("unit",newProductUnit.ifBlank{"piece"}).put("image_url",uploadedImageUrl?:newProductImage.ifBlank{JSONObject.NULL}).put("sku",newProductSku.ifBlank{JSONObject.NULL}).put("purchase_cost",newProductPurchaseCost.toDoubleOrNull()?:JSONObject.NULL).put("expires_on",newProductExpiry.ifBlank{JSONObject.NULL}).put("search_keywords",JSONArray(newProductKeywords.split(Regex("[,،]")).map{it.trim()}.filter{it.isNotBlank()}.distinct()));withContext(Dispatchers.IO){api.adminInsert("store_products",body,ss)};showAddProduct=false;selectedProductImageUri=null;newProductEn="";newProductHi="";newProductSlug="";newProductCategoryId="";newProductPrice="";newProductStock="0";newProductDesc="";newProductDescEn="";newProductImage="";newProductSku="";newProductPurchaseCost="";newProductExpiry="";newProductKeywords="";message="Product added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Product save failed"}finally{busy=false}}}){Text("Save Product")}},dismissButton={TextButton(onClick={showAddProduct=false}){Text("Cancel")}})}
 if(showAddCategory){
  AlertDialog(
   onDismissRequest={if(!busy)showAddCategory=false},
   title={Text("Add Category / Subcategory")},
   text={Column(Modifier.fillMaxWidth().heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
    OutlinedTextField(newCategoryEn,{newCategoryEn=it},label={Text("English name")})
    OutlinedTextField(newCategoryHi,{newCategoryHi=it},label={Text("Hindi name")})
    OutlinedTextField(newCategorySlug,{newCategorySlug=it},label={Text("Slug")})
    Box{
     OutlinedButton(onClick={newCategoryParentMenu=true},modifier=Modifier.fillMaxWidth()){
      Text(if(newCategoryParentId.isBlank())"Main Category (no parent)" else categories.firstOrNull{it.optString("id")==newCategoryParentId}?.optString("name_hi").orEmpty().ifBlank{categories.firstOrNull{it.optString("id")==newCategoryParentId}?.optString("name_en")?:"Select parent"})
     }
     DropdownMenu(expanded=newCategoryParentMenu,onDismissRequest={newCategoryParentMenu=false}){
      DropdownMenuItem(text={Text("Main Category (no parent)")},onClick={newCategoryParentId="";newCategoryParentMenu=false})
      categories.filter{it.optString("parent_id").isBlank()||it.isNull("parent_id")}.forEach{cat->
       DropdownMenuItem(text={Text(cat.optString("name_hi").ifBlank{cat.optString("name_en")})},onClick={newCategoryParentId=cat.optString("id");newCategoryParentMenu=false})
      }
     }
    }
    Text("Parent select karoge to subcategory banegi. Third level supported nahi hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);OutlinedButton(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val parent=categories.firstOrNull{it.optString("id")==newCategoryParentId};val kind=if(newCategoryParentId.isBlank())"category" else "subcategory";val fields=JSONObject().put("name_en",newCategoryEn).put("name_hi",newCategoryHi).put("parent_en",parent?.optString("name_en")?:"").put("parent_hi",parent?.optString("name_hi")?:"");val result=withContext(Dispatchers.IO){api.generateStoreDescription(kind,fields,ss)};newCategoryDescriptionHi=result.getString("hi");newCategoryDescriptionEn=result.getString("en");message="Hindi aur English category description ready. Save se pehle review karein."}catch(ex:Exception){message=ex.message?: "AI description generate nahi hui."}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("✨ Generate Hindi + English Description")};OutlinedTextField(newCategoryDescriptionHi,{newCategoryDescriptionHi=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(newCategoryDescriptionEn,{newCategoryDescriptionEn=it},label={Text("English description")},minLines=2)
   }},
   confirmButton={Button(enabled=newCategoryEn.isNotBlank()&&!busy,onClick={
    val ss=session!!
    scope.launch{busy=true;try{
     val slug=newCategorySlug.ifBlank{newCategoryEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')}
     val parent=categories.firstOrNull{it.optString("id")==newCategoryParentId}
     if(parent?.optString("parent_id").orEmpty().isNotBlank()&&parent?.optString("parent_id")!="null")throw IOException("Subcategory ko main category ke andar hi rakhein.")
     val body=JSONObject().put("name_en",newCategoryEn.trim()).put("name_hi",newCategoryHi.trim()).put("slug",slug).put("parent_id",if(newCategoryParentId.isBlank())JSONObject.NULL else newCategoryParentId).put("description_hi",newCategoryDescriptionHi).put("description_en",newCategoryDescriptionEn)
     withContext(Dispatchers.IO){api.adminInsert("store_categories",body,ss)}
     showAddCategory=false;newCategoryEn="";newCategoryHi="";newCategorySlug="";newCategoryParentId=""
     message="Category added.";loadAll(ss)
    }catch(ex:Exception){message=ex.message?: "Category save failed"}finally{busy=false}}
   }){Text("Save Category")}},
   dismissButton={TextButton(enabled=!busy,onClick={showAddCategory=false}){Text("Cancel")}}
  )
 }
 if(editingCategory!=null){
  val category=editingCategory!!
  AlertDialog(
   onDismissRequest={if(!busy){editingCategory=null;selectedProductImageUri=null}},
   title={Text("Edit category details")},
   text={Column(Modifier.fillMaxWidth().heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Text(category.optString("name_hi").ifBlank{category.optString("name_en")},fontWeight=FontWeight.Bold)
    Box{
     OutlinedButton(onClick={categoryParentMenu=true},modifier=Modifier.fillMaxWidth()){
      Text(if(categoryParentDraft.isBlank())"Main Category (no parent)" else categories.firstOrNull{it.optString("id")==categoryParentDraft}?.optString("name_hi").orEmpty().ifBlank{categories.firstOrNull{it.optString("id")==categoryParentDraft}?.optString("name_en")?:"Select parent"})
     }
     DropdownMenu(expanded=categoryParentMenu,onDismissRequest={categoryParentMenu=false}){
      DropdownMenuItem(text={Text("Main Category (no parent)")},onClick={categoryParentDraft="";categoryParentMenu=false})
      categories.filter{(it.optString("parent_id").isBlank()||it.isNull("parent_id"))&&it.optString("id")!=category.optString("id")}.forEach{cat->
       DropdownMenuItem(text={Text(cat.optString("name_hi").ifBlank{cat.optString("name_en")})},onClick={categoryParentDraft=cat.optString("id");categoryParentMenu=false})
      }
     }
    }
    OutlinedButton(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val parent=categories.firstOrNull{it.optString("id")==categoryParentDraft};val kind=if(categoryParentDraft.isBlank())"category" else "subcategory";val fields=JSONObject().put("name_en",category.optString("name_en")).put("name_hi",category.optString("name_hi")).put("parent_en",parent?.optString("name_en")?:"").put("parent_hi",parent?.optString("name_hi")?:"");val result=withContext(Dispatchers.IO){api.generateStoreDescription(kind,fields,ss)};categoryDescriptionDraft=result.getString("hi");categoryDescriptionEnDraft=result.getString("en");message="Hindi aur English category description ready. Save se pehle review karein."}catch(ex:Exception){message=ex.message?: "AI description generate nahi hui."}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("✨ Generate Hindi + English Description")};OutlinedTextField(categoryDescriptionDraft,{categoryDescriptionDraft=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(categoryDescriptionEnDraft,{categoryDescriptionEnDraft=it},label={Text("English description")},minLines=2)
    OutlinedTextField(categoryImageDraft,{categoryImageDraft=it},label={Text("Category image URL")})
    OutlinedButton(onClick={productImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedProductImageUri!=null)"Change selected photo" else "Choose category photo")}
    if(selectedProductImageUri!=null)Text("New photo selected; it will upload when saved.",style=MaterialTheme.typography.bodySmall)
   }},
   confirmButton={Button(enabled=!busy,onClick={
    val ss=session!!
    scope.launch{busy=true;try{
     val uploadedUrl=selectedProductImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("categories/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",ss)}}
     val parent=categories.firstOrNull{it.optString("id")==categoryParentDraft}
     if(parent?.optString("parent_id").orEmpty().isNotBlank()&&parent?.optString("parent_id")!="null")throw IOException("Third-level categories are not supported.")
     if(categories.any{it.optString("parent_id")==category.optString("id")}&&categoryParentDraft.isNotBlank())throw IOException("Main category ke andar subcategories hain; ise subcategory nahi bana sakte.")
     val body=JSONObject().put("description_hi",categoryDescriptionDraft.trim()).put("description_en",categoryDescriptionEnDraft.trim()).put("image_url",(uploadedUrl?:categoryImageDraft.trim()).ifBlank{JSONObject.NULL}).put("parent_id",if(categoryParentDraft.isBlank())JSONObject.NULL else categoryParentDraft)
     withContext(Dispatchers.IO){api.adminPatch("store_categories",category.optString("id"),body,ss)}
     editingCategory=null;selectedProductImageUri=null;message="Category details saved.";loadAll(ss)
    }catch(e:Exception){message=e.message?: "Category update failed"}finally{busy=false}}
   }){Text("Save category")}},
   dismissButton={TextButton(enabled=!busy,onClick={editingCategory=null;selectedProductImageUri=null}){Text("Cancel")}}
  )
 }
 if(showJarvisCashbookConfirm){
  AlertDialog(
   onDismissRequest={if(!jarvisCashbookSaving){showJarvisCashbookConfirm=false;jarvisAwaitingConfirmation=false}},
   title={Text("JARVIS • Cashbook entry confirm karein")},
   text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
    Text("Entry type: "+(if(jarvisCashbookEntryType=="income")"Income / Jama" else "Expense / Kharcha"),fontWeight=FontWeight.SemiBold)
    Text("Amount: ₹$jarvisCashbookAmount",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
    Text("Category: ${jarvisCashbookDescription.ifBlank{"General expense"}}")
    Text("Date: "+java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString(),style=MaterialTheme.typography.bodySmall)
    Text("Confirm karne par shared Yaseen Kirana Store Cashbook mein entry save hogi. Voice command se bina aapki confirmation ke kuch save nahi hota.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   }},
   confirmButton={Button(enabled=!jarvisCashbookSaving,onClick={jarvisAwaitingConfirmation=false;saveJarvisCashbookEntry(jarvisCashbookAmount,jarvisCashbookDescription,jarvisCashbookEntryType)}){Text(if(jarvisCashbookSaving)"Saving…" else "Confirm & Save")}},
   dismissButton={TextButton(enabled=!jarvisCashbookSaving,onClick={showJarvisCashbookConfirm=false;jarvisAwaitingConfirmation=false;jarvisCashbookPendingAmount="";jarvisCashbookPendingDescription=""}){Text("Cancel")}}
  )
 }
 if(bulkCategoryId.isNotBlank()){val bulkCategory=categories.firstOrNull{it.optString("id")==bulkCategoryId};val categoryProducts=products.filter{it.optString("category_id")==bulkCategoryId};AlertDialog(onDismissRequest={if(!bulkSaving)bulkCategoryId=""},title={Text("Category-wise Quick Manager")},text={Column(Modifier.heightIn(max=540.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Box{OutlinedButton(onClick={bulkCategoryMenu=true},modifier=Modifier.fillMaxWidth()){Text(bulkCategory?.optString("name_hi").orEmpty().ifBlank{bulkCategory?.optString("name_en")?:"Select category"})};DropdownMenu(expanded=bulkCategoryMenu,onDismissRequest={bulkCategoryMenu=false}){categories.forEach{cat->DropdownMenuItem(text={Text(cat.optString("name_hi").ifBlank{cat.optString("name_en")})},onClick={bulkCategoryId=cat.optString("id");bulkPriceDrafts.clear();bulkStockDrafts.clear();bulkAvailabilityDrafts.clear();products.filter{it.optString("category_id")==bulkCategoryId}.forEach{p->val id=p.optString("id");bulkPriceDrafts[id]=p.optString("price");bulkStockDrafts[id]=p.optString("stock_qty");bulkAvailabilityDrafts[id]=p.optBoolean("is_available",true)};bulkCategoryMenu=false})}}}
  Text("${categoryProducts.size} products • Price, stock aur availability ek saath edit karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  Text("Price aur stock zero ya usse zyada finite numbers hone chahiye.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  Column(verticalArrangement=Arrangement.spacedBy(8.dp)){categoryProducts.forEach{p->val id=p.optString("id");StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(value=bulkPriceDrafts[id]?:p.optString("price"),onValueChange={bulkPriceDrafts[id]=it},modifier=Modifier.weight(1f),label={Text("Price ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(value=bulkStockDrafts[id]?:p.optString("stock_qty"),onValueChange={bulkStockDrafts[id]=it},modifier=Modifier.weight(1f),label={Text("Stock")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text(if(bulkAvailabilityDrafts[id]?:p.optBoolean("is_available",true))"Active on store" else "Hidden from store");Switch(checked=bulkAvailabilityDrafts[id]?:p.optBoolean("is_available",true),onCheckedChange={bulkAvailabilityDrafts[id]=it})}}}}}
 }},confirmButton={Button(enabled=!bulkSaving&&categoryProducts.isNotEmpty()&&categoryProducts.all{p->val price=(bulkPriceDrafts[p.optString("id")]?:p.optString("price")).toDoubleOrNull();val stock=(bulkStockDrafts[p.optString("id")]?:p.optString("stock_qty")).toDoubleOrNull();price!=null&&price.isFinite()&&price>=0.0&&stock!=null&&stock.isFinite()&&stock>=0.0},onClick={val ss=session?:return@Button;val targets=categoryProducts.filter{p->val id=p.optString("id");bulkPriceDrafts[id]!=p.optString("price")||bulkStockDrafts[id]!=p.optString("stock_qty")||(bulkAvailabilityDrafts[id]?:p.optBoolean("is_available",true))!=p.optBoolean("is_available",true)};scope.launch{bulkSaving=true;var updatedCount=0;try{withContext(Dispatchers.IO){for(p in targets){val id=p.optString("id");api.adminPatch("store_products",id,JSONObject().put("price",(bulkPriceDrafts[id]?:p.optString("price")).toDouble()).put("stock_qty",(bulkStockDrafts[id]?:p.optString("stock_qty")).toDouble()).put("is_available",bulkAvailabilityDrafts[id]?:p.optBoolean("is_available",true)),ss);updatedCount++}};val restocked=targets.filter{p->p.optDouble("stock_qty",0.0)<=0.0&&(bulkStockDrafts[p.optString("id")]?.toDoubleOrNull()?:p.optDouble("stock_qty",0.0))>0.0&&(bulkAvailabilityDrafts[p.optString("id")]?:p.optBoolean("is_available",true))};val restockSent=runCatching{withContext(Dispatchers.IO){restocked.sumOf{api.notifyRestockAlerts(it.optString("id"),ss).optInt("sent",0)}}}.getOrDefault(-1);bulkCategoryId="";message="${updatedCount} products updated."+if(restockSent>0)" • $restockSent restock notifications sent" else if(restockSent<0)" • Restock notification delivery could not be confirmed" else "";loadAll(ss)}catch(e:Exception){message=if(updatedCount>0)"${updatedCount}/${targets.size} products saved before error: ${e.message?: "Bulk update failed"}. Server data is being refreshed; review and retry remaining changes." else e.message?: "Bulk update failed";runCatching{loadAll(ss)}.onFailure{refreshError->message += " Server refresh also failed: ${refreshError.message?: "retry later"}."}}finally{bulkSaving=false}}}){Text(if(bulkSaving)"Saving..." else "Save all changes")}},dismissButton={TextButton(enabled=!bulkSaving,onClick={bulkCategoryId=""}){Text("Cancel")}})}
 if(pricingProduct!=null){AlertDialog(onDismissRequest={if(!pricingSaving)pricingProduct=null},title={Text("Pack & Weight Pricing • ${pricingProduct?.optString("name_hi").orEmpty()}")},text={Column(Modifier.heightIn(max=560.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)){
  if(!pricingLoaded){Text(if(pricingLoadError)"Pricing details load nahi hue. Save disabled hai; retry karein." else "Existing pricing load ho rahi hai…",color=if(pricingLoadError)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary);if(pricingLoadError)TextButton(onClick={pricingProduct?.let{openPricingEditor(it)}}){Text("Retry loading pricing")}}
  Text("Pricing mode")
  Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("weight" to "Weight packs","single_unit" to "Single unit","bundle" to "Bundle").forEach{(v,l)->FilterChip(selected=pricingMode==v,onClick={pricingMode=v},label={Text(l)})}}
  if(pricingMode=="weight"){Text("Pack options: label:price, comma separated");OutlinedTextField(pricingOptionsText,{pricingOptionsText=it},Modifier.fillMaxWidth(),label={Text("100g:20, 250g:45, 500g:90, 1kg:170")},minLines=2);Text("Existing options are replaced when saved.",style=MaterialTheme.typography.bodySmall)}
  if(pricingMode=="single_unit"){OutlinedTextField(pricingSinglePrice,{pricingSinglePrice=it},label={Text("Single unit price (₹)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
  if(pricingMode=="bundle"){
   OutlinedTextField(value=pricingBundleQty,onValueChange={pricingBundleQty=it},label={Text("Pieces in bundle")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
   OutlinedTextField(value=pricingBundlePrice,onValueChange={pricingBundlePrice=it},label={Text("Bundle price (₹)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
   Text("Optional extra bundle options (label:price)")
   OutlinedTextField(value=pricingOptionsText,onValueChange={pricingOptionsText=it},label={Text("e.g. 2 pack:50, 5 pack:115")},minLines=2)
  }
  Divider();Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(pricingCustomEnabled,{pricingCustomEnabled=it});Text("Allow custom weight")}
  if(pricingCustomEnabled){OutlinedTextField(pricingRateKg,{pricingRateKg=it},label={Text("Rate per kg (₹)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(pricingMinGrams,{pricingMinGrams=it},Modifier.weight(1f),label={Text("Min grams")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));OutlinedTextField(pricingMaxGrams,{pricingMaxGrams=it},Modifier.weight(1f),label={Text("Max grams")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))};OutlinedTextField(pricingStepGrams,{pricingStepGrams=it},label={Text("Step grams")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))}
 }},confirmButton={Button(enabled=pricingLoaded&&!pricingLoadError&&!pricingSaving,onClick={savePricingEditor()}){Text(if(pricingSaving)"Saving..." else if(!pricingLoaded)"Loading…" else "Save Pricing")}},dismissButton={TextButton(enabled=!pricingSaving,onClick={pricingProduct=null}){Text("Cancel")}})}
 if(editProduct!=null){val p=editProduct!!;AlertDialog(onDismissRequest={if(!busy){editProduct=null;selectedProductImageUri=null}},title={Text("Quick Edit • ${p.optString("name_hi").ifBlank{p.optString("name_en")}}")},text={Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(editNameEn,{editNameEn=it},Modifier.fillMaxWidth(),label={Text("English name")});OutlinedTextField(editNameHi,{editNameHi=it},Modifier.fillMaxWidth(),label={Text("Hindi name")});OutlinedTextField(editDescription,{editDescription=it},Modifier.fillMaxWidth(),label={Text("Hindi description")},minLines=2);OutlinedButton(onClick={editDescription=buildHindiProductDescription(editNameHi.ifBlank{editNameEn},editUnit,editKeywords)},modifier=Modifier.fillMaxWidth()){Text("Hindi description taiyar karein")};OutlinedTextField(editPrice,{editPrice=it},Modifier.fillMaxWidth(),label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editMrp,{editMrp=it},Modifier.fillMaxWidth(),label={Text("MRP (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editStock,{editStock=it},Modifier.fillMaxWidth(),label={Text("Stock quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editUnit,{editUnit=it},Modifier.fillMaxWidth(),label={Text("Unit")});OutlinedButton(onClick={productImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedProductImageUri==null)"Choose replacement photo from gallery" else "New photo selected • choose another")};AnimatedVisibility(visible=selectedProductImageUri!=null,enter=fadeIn()+slideInVertically(initialOffsetY={it/4})){Column(verticalArrangement=Arrangement.spacedBy(5.dp)){AsyncImage(model=selectedProductImageUri,contentDescription="Replacement product photo preview",modifier=Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop);Text("New photo preview • Existing photo sirf successful Save ke baad replace hogi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}};OutlinedTextField(editImageUrl,{editImageUrl=it},Modifier.fillMaxWidth(),label={Text("Or paste image URL")});OutlinedTextField(editSku,{editSku=it},Modifier.fillMaxWidth(),label={Text("SKU / Barcode")});OutlinedTextField(editPurchaseCost,{editPurchaseCost=it},Modifier.fillMaxWidth(),label={Text("Purchase cost per unit")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editExpiry,{editExpiry=it},Modifier.fillMaxWidth(),label={Text("Expiry date YYYY-MM-DD (optional)")});OutlinedTextField(editKeywords,{editKeywords=it},Modifier.fillMaxWidth(),label={Text("Search keywords")})}},confirmButton={Button(enabled=!busy&&editNameEn.isNotBlank()&&(editPrice.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editStock.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editMrp.isBlank()||editMrp.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editPurchaseCost.isBlank()||editPurchaseCost.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editExpiry.isBlank()||runCatching{java.time.LocalDate.parse(editExpiry.trim())}.isSuccess)&&(editImageUrl.isBlank()||editImageUrl.startsWith("https://")),onClick={scope.launch{busy=true;try{val uploadedImageUrl=selectedProductImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("products/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",session!!)}};val body=JSONObject().put("name_en",editNameEn.trim()).put("name_hi",editNameHi.trim()).put("description_hi",editDescription).put("price",editPrice.toDouble()).put("mrp",editMrp.toDoubleOrNull()?:JSONObject.NULL).put("stock_qty",editStock.toDouble()).put("unit",editUnit.ifBlank{"piece"}).put("image_url",uploadedImageUrl?:editImageUrl.ifBlank{JSONObject.NULL}).put("sku",editSku.ifBlank{JSONObject.NULL}).put("purchase_cost",editPurchaseCost.toDoubleOrNull()?:JSONObject.NULL).put("expires_on",editExpiry.ifBlank{JSONObject.NULL}).put("search_keywords",JSONArray(editKeywords.split(Regex("[,،]")).map{it.trim()}.filter{it.isNotBlank()}.distinct()));val savedRows=withContext(Dispatchers.IO){JSONArray(api.adminPatch("store_products",p.optString("id"),body,session!!))};val savedProduct=savedRows.optJSONObject(0)?:throw IOException("Save response mein updated product nahi mila. Dobara try karein.");if(savedProduct.optString("name_en")!=editNameEn.trim()||kotlin.math.abs(savedProduct.optDouble("price")-editPrice.toDouble())>0.009||kotlin.math.abs(savedProduct.optDouble("stock_qty")-editStock.toDouble())>0.009)throw IOException("Database ne updated values confirm nahi ki. Product ko dobara load karke check karein.");products=products.map{if(it.optString("id")==p.optString("id"))JSONObject(savedProduct.toString()) else it};val oldStock=p.optDouble("stock_qty",0.0);val newStock=editStock.toDoubleOrNull()?:0.0;val restockSent=if(oldStock<=0.0&&newStock>0.0&&p.optBoolean("is_available",true))runCatching{withContext(Dispatchers.IO){api.notifyRestockAlerts(p.optString("id"),session!!).optInt("sent",0)}}.getOrDefault(-1) else 0;editProduct=null;selectedProductImageUri=null;message="Product updated."+if(restockSent>0)" • $restockSent restock notifications sent" else if(restockSent<0)" • Restock notification delivery could not be confirmed" else "";loadAll(session!!)}catch(e:Exception){message=e.message?: "Save failed"}finally{busy=false}}}){Text(if(busy)"Saving..." else "Save Changes")}},dismissButton={TextButton(enabled=!busy,onClick={editProduct=null;selectedProductImageUri=null}){Text("Cancel")}})}
}


@Composable
private fun AdminJarvisDashboardCard(
 enabled:Boolean,
 status:String,
 transcript:String,
 reply:String,
 onEnabledChange:(Boolean)->Unit,
 onStartListening:()->Unit,
 onAnswer:(String)->Unit,
 onOpenVoiceSettings:()->Unit,
 onClear:()->Unit
){
 StorePremiumSurface(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp)){
  Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
     Text("YASEEN AI • JARVIS",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
     Text("Aapka voice store assistant",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
     Text(if(enabled)"SHAHRUKH BHAI, JARVIS ready hai." else "JARVIS abhi band hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
    }
    Switch(checked=enabled,onCheckedChange=onEnabledChange)
   }
   Text(if(enabled)"Voice ON • Mic sirf button dabane par chalega. Background listening band hai." else "Voice OFF • Mic aur JARVIS voice replies inactive hain.",style=MaterialTheme.typography.bodySmall)
   Button(onClick=onStartListening,enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("🎙  SHAHRUKH BHAI • JARVIS SE BAAT KAREIN")}
   Text("Quick voice commands",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
    listOf("Low stock" to "low stock","Pending orders" to "pending orders").forEach{(label,command)->
     OutlinedButton(onClick={onAnswer(command)},enabled=enabled,modifier=Modifier.weight(1f)){Text(label,maxLines=1)}
    }
   }
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
    listOf("Aaj ki sales" to "aaj ki sales report","Reviews" to "reviews ka summary").forEach{(label,command)->
     OutlinedButton(onClick={onAnswer(command)},enabled=enabled,modifier=Modifier.weight(1f)){Text(label,maxLines=1)}
    }
   }
   Text(status,style=MaterialTheme.typography.labelMedium,color=if(enabled)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
   if(transcript.isNotBlank()){
    Text("Aapne kaha: $transcript",style=MaterialTheme.typography.bodyMedium)
    if(reply.isNotBlank())Text("JARVIS: $reply",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.primary)
   }
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
    OutlinedButton(onClick=onOpenVoiceSettings,modifier=Modifier.weight(1f)){Text("Voice settings")}
    OutlinedButton(onClick=onClear,enabled=transcript.isNotBlank()||reply.isNotBlank(),modifier=Modifier.weight(1f)){Text("Clear chat")}
   }
  }
 }
}

@Composable
private fun AdminBusinessSnapshot(orders:List<JSONObject>,counterSales:List<JSONObject>,money:java.text.NumberFormat){
 val storeZone=java.time.ZoneId.of("Asia/Kolkata")
 val today=java.time.LocalDate.now(storeZone)
 val todayOrders=orders.filter{o->runCatching{java.time.Instant.parse(o.optString("created_at")).atZone(storeZone).toLocalDate()==today}.getOrDefault(false)}
 val completedOrders=orders.filter{it.optString("order_status")=="completed"}
 val completedRevenue=completedOrders.sumOf{it.optDouble("total",0.0)}
 val counterRevenue=counterSales.sumOf{it.optDouble("subtotal",0.0)}
 val uniqueCustomers=orders.map{it.optString("customer_mobile")}.filter{it.isNotBlank()}.distinct().size
 val averageCompleted=if(completedOrders.isEmpty())0.0 else completedRevenue/completedOrders.size
 Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
  Text("Business snapshot",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
   StorePremiumSurface(Modifier.weight(1f).animateContentSize(),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Today's orders",style=MaterialTheme.typography.labelMedium);Text(todayOrders.size.toString(),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)}}
   StorePremiumSurface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Customers",style=MaterialTheme.typography.labelMedium);Text(uniqueCustomers.toString(),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)}}
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
   StorePremiumSurface(Modifier.weight(1f).animateContentSize(),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Completed order sales",style=MaterialTheme.typography.labelMedium);Text(money.format(completedRevenue),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
   StorePremiumSurface(Modifier.weight(1f),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp)){Text("Recent counter sales (last 30 bills)",style=MaterialTheme.typography.labelMedium);Text(money.format(counterRevenue),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
  }
  StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp)){Text("Average completed order value",style=MaterialTheme.typography.labelMedium);Text(money.format(averageCompleted),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Based on ${completedOrders.size} completed orders. Counter sales shown separately.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
 }
}
private fun writeAdminReceiptPdf(output: java.io.OutputStream, rawText: String, logo: Bitmap? = null, qr: Bitmap? = null, qrAmount: Double = 0.0) {
    val pageWidth = 320
    val margin = 18f
    val contentWidth = pageWidth - margin * 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK; textSize = 9.5f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL) }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    val wrappedLines = buildList {
        rawText.lines().forEach { source ->
            if (source.isEmpty()) { add(""); return@forEach }
            var remaining = source
            while (remaining.isNotEmpty()) {
                val count = paint.breakText(remaining, true, contentWidth, null).coerceAtLeast(1)
                var split = count
                if (count < remaining.length) {
                    val space = remaining.lastIndexOf(' ', count - 1)
                    if (space > 0) split = space
                }
                add(remaining.substring(0, split).trimEnd())
                remaining = remaining.substring(split).trimStart()
            }
        }
    }
    val lineHeight = 14f
    val logoHeight = if (logo != null && !logo.isRecycled) minOf(180f, logo.height * (contentWidth / logo.width)) else 0f
    val qrBlockHeight = if (qr != null && qrAmount > 0.0 && !qr.isRecycled) 174f else 0f
    val headerHeight = if (logoHeight > 0f) logoHeight + 34f else 48f
    val pageHeight = (margin * 2 + headerHeight + wrappedLines.size * lineHeight + qrBlockHeight + 20f).toInt().coerceAtLeast(420)
    val document = PdfDocument()
    try {
        val page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
        val canvas = page.canvas
        canvas.drawColor(Color.WHITE)
        var y = margin
        if (logo != null && !logo.isRecycled) {
            val scale = minOf(contentWidth / logo.width, 180f / logo.height)
            val w = (logo.width * scale).toInt().coerceAtLeast(1)
            val h = (logo.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(logo, w, h, true)
            canvas.drawBitmap(scaled, (pageWidth - w) / 2f, y, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (scaled !== logo) scaled.recycle()
            y += h + 12f
        } else {
            canvas.drawText("YASEEN KIRANA STORE", margin, y + 16f, titlePaint)
            y += 30f
        }
        canvas.drawText("OFFLINE COUNTER BILL", margin, y + 10f, titlePaint)
        y += 24f
        wrappedLines.forEach { line -> canvas.drawText(line, margin, y + lineHeight - 3f, paint); y += lineHeight }
        if (qr != null && qrAmount > 0.0 && !qr.isRecycled) {
            val qrSize = 132
            val scaledQr = Bitmap.createScaledBitmap(qr, qrSize, qrSize, true)
            canvas.drawBitmap(scaledQr, (pageWidth - qrSize) / 2f, y + 8f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (scaledQr !== qr) scaledQr.recycle()
            val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 11f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
            canvas.drawText("Scan & Pay UPI  ₹" + String.format(Locale.US, "%.2f", qrAmount), pageWidth / 2f, y + qrSize + 24f, amountPaint)
        }
        document.finishPage(page)
        document.writeTo(output)
    } finally {
        document.close()
    }
}
private fun prepareProductImage(context:android.content.Context,uri:Uri):ByteArray {
 val source=context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it)}?:throw IOException("Selected photo read nahi ho payi.")
 val maxSide=1600
 val scale=minOf(1f,maxSide.toFloat()/maxOf(source.width,source.height))
 val bitmap=if(scale<1f)Bitmap.createScaledBitmap(source,(source.width*scale).toInt().coerceAtLeast(1),(source.height*scale).toInt().coerceAtLeast(1),true) else source
 val output=ByteArrayOutputStream()
 if(!bitmap.compress(Bitmap.CompressFormat.JPEG,84,output))throw IOException("Photo compress nahi ho payi.")
 if(bitmap!==source)bitmap.recycle()
 source.recycle()
 val bytes=output.toByteArray()
 if(bytes.size>5*1024*1024)throw IOException("Photo 5 MB se badi hai. Chhoti image select karein.")
 return bytes
}

@Composable private fun SimpleAdminList(rows:List<JSONObject>,primary:String,secondary:String,onToggle:(JSONObject)->Unit){
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){items(rows){x->StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(x.optString(primary).ifBlank{x.optString(secondary)},fontWeight=FontWeight.Bold);if(x.has(secondary))Text(x.optString(secondary),style=MaterialTheme.typography.bodySmall);Text(if(x.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};if(x.has("is_active"))TextButton(onClick={onToggle(x)}){Text(if(x.optBoolean("is_active"))"Deactivate" else "Activate")}}}}}
}
