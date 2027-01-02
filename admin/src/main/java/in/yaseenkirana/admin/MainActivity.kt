package com.yaseen.kirana.admin

import android.Manifest
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.border
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.common.InputImage
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import android.os.CancellationSignal
import android.widget.Toast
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
    data class ReceiptItem(val number: String, val name: String, val values: List<String>)
    val rawLines = receipt.lines()
    val gridIndex = rawLines.indexOfFirst { it.contains("ITEM GRID") }
    val headerLines = (if (gridIndex >= 0) rawLines.take(gridIndex) else rawLines.take(5))
        .filter { it.isNotBlank() && !it.startsWith("OFFLINE COUNTER BILL") }
    val items = mutableListOf<ReceiptItem>()
    val footerLines = mutableListOf<String>()
    var index = (if (gridIndex >= 0) gridIndex + 1 else 0)
    while (index < rawLines.size) {
        val line = rawLines[index].trim()
        if (line.matches(Regex("^\\d+\\.\\s*.+"))) {
            val match = Regex("^(\\d+)\\.\\s*(.*)$").find(line)
            val number = match?.groupValues?.getOrNull(1) ?: (items.size + 1).toString()
            val name = match?.groupValues?.getOrNull(2).orEmpty()
            val detail = rawLines.getOrNull(index + 1).orEmpty().trim()
            val values = if (detail.startsWith("Qty:", true)) {
                detail.removePrefix("Qty:").split(Regex("\\s*\\|\\s*")).map { it.trim() }
            } else emptyList()
            items.add(ReceiptItem(number, name, values))
            index += if (values.isNotEmpty()) 2 else 1
        } else {
            if (line.isNotBlank() && !line.startsWith("No. |") && !line.startsWith("Qty |") && !line.startsWith("---")) footerLines.add(line)
            index++
        }
    }

    val width = 720
    val scale = 3
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 45, 38); textSize = 15f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL) }
    val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(80, 88, 80); textSize = 12f; typeface = Typeface.DEFAULT }
    val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 12f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(201, 169, 110); strokeWidth = 1.4f }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(237, 243, 237) }
    fun wrap(value: String, paint: Paint, maxWidth: Float): List<String> {
        if (value.isBlank()) return listOf("")
        val out = mutableListOf<String>()
        var remaining = value.trim()
        while (remaining.isNotEmpty()) {
            val count = paint.breakText(remaining, true, maxWidth, null).coerceAtLeast(1)
            var cut = count
            if (count < remaining.length) {
                val space = remaining.lastIndexOf(' ', count - 1)
                if (space > 0) cut = space
            }
            out.add(remaining.substring(0, cut).trim())
            remaining = remaining.substring(cut).trim()
        }
        return out.ifEmpty { listOf("") }
    }
    val receiptLogo = logo?.takeUnless { it.isRecycled }
    val logoScale = if (receiptLogo != null) minOf(330f / receiptLogo.width, 92f / receiptLogo.height, 1f) else 0f
    val logoWidth = if (receiptLogo != null) (receiptLogo.width * logoScale).toInt().coerceAtLeast(1) else 0
    val logoHeight = if (receiptLogo != null) (receiptLogo.height * logoScale).toInt().coerceAtLeast(1) else 0
    val itemLayouts = items.map { item ->
        val nameLines = wrap(item.name, textPaint, 184f)
        val valueCells = listOf(
            item.number,
            "",
            item.values.getOrNull(0)?.removePrefix(" ").orEmpty(),
            item.values.getOrNull(1).orEmpty(),
            item.values.getOrNull(2).orEmpty(),
            item.values.getOrNull(3).orEmpty(),
            item.values.getOrNull(4).orEmpty()
        )
        nameLines to valueCells
    }
    val headerTop = 30f
    val columnWidths = floatArrayOf(34f, 200f, 62f, 66f, 80f, 94f, 136f)
    val metadataBottom = 154f + headerLines.sumOf { wrap(it, smallPaint, 420f).size }.toFloat() * 18f
    val tableTop = maxOf(270f, metadataBottom + 20f)
    val rowHeights = itemLayouts.map { (nameLines, cells) ->
        val valueLineCount = (2..6).maxOfOrNull { column ->
            wrap(cells[column], smallPaint, columnWidths[column] - 5f).size
        } ?: 1
        22f + maxOf(nameLines.size, valueLineCount) * 19f
    }
    val footerHeight = footerLines.sumOf { wrap(it, textPaint, 650f).size * 22 }.toFloat()
    val height = (tableTop + 42f + rowHeights.sum() + 24f + footerHeight + 55f).toInt().coerceAtLeast(500)
    val bitmap = Bitmap.createBitmap(width * scale, height * scale, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale.toFloat(), scale.toFloat())
    canvas.drawColor(Color.rgb(255, 253, 248))
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(201, 169, 110); style = Paint.Style.STROKE; strokeWidth = 2f }
    canvas.drawRoundRect(10f, 10f, width - 10f, height - 10f, 18f, 18f, border)

    if (receiptLogo != null) {
        val dst = android.graphics.RectF(28f, headerTop, 28f + logoWidth, headerTop + logoHeight)
        canvas.drawBitmap(receiptLogo, android.graphics.Rect(0, 0, receiptLogo.width, receiptLogo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
    canvas.drawText("YASEEN KIRANA STORE", 30f, 132f, boldPaint)
    var metaY = 154f
    headerLines.forEach { line ->
        val wrapped = wrap(line, smallPaint, 420f)
        wrapped.forEach { canvas.drawText(it, 30f, metaY, smallPaint); metaY += 18f }
    }
    if (qr != null && qrAmount > 0.0 && !qr.isRecycled) {
        val qrSize = 156f
        val qrRect = android.graphics.Rect(0, 0, qr.width, qr.height)
        val qrDst = android.graphics.RectF(520f, 34f, 520f + qrSize, 34f + qrSize)
        canvas.drawBitmap(qr, qrRect, qrDst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 17f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        canvas.drawText("Scan & Pay ₹" + String.format(Locale.US, "%.2f", qrAmount), 598f, 210f, amountPaint)
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(23, 61, 50); textSize = 10.5f; textAlign = Paint.Align.CENTER }
        canvas.drawText("पेमेंट के बाद स्क्रीनशॉट जरूर भेजें", 598f, 226f, notePaint)
        canvas.drawText("THANKS 🙏🏻", 598f, 241f, notePaint)
    }

    val xs = floatArrayOf(24f, 58f, 258f, 320f, 386f, 466f, 560f, 696f)
    val tableWidth = xs.last() - xs.first()
    var y = tableTop
    canvas.drawRoundRect(xs.first(), y, xs.last(), y + 38f, 7f, 7f, fillPaint)
    val labels = listOf("No.", "Product Name", "Qty", "Kg/Piece", "MRP", "Selling Price", "Amount")
    labels.forEachIndexed { i, label ->
        val lines = wrap(label, headerPaint, xs[i + 1] - xs[i] - 6f)
        lines.take(2).forEachIndexed { j, t ->
            val p = Paint(headerPaint).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText(t, (xs[i] + xs[i + 1]) / 2f, y + 15f + j * 13f, p)
        }
    }
    y += 38f
    canvas.drawLine(xs.first(), y, xs.last(), y, linePaint)
    itemLayouts.forEachIndexed { itemIndex, (nameLines, cells) ->
        val rowHeight = rowHeights[itemIndex]
        val baseY = y + 18f
        val center = Paint(textPaint).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(cells[0], (xs[0] + xs[1]) / 2f, baseY, center)
        nameLines.forEachIndexed { j, name -> canvas.drawText(name, xs[1] + 5f, baseY + j * 18f, textPaint) }
        for (column in 2..6) {
            val cellText = cells[column]
            val cellLines = wrap(cellText, smallPaint, xs[column + 1] - xs[column] - 5f)
            cellLines.forEachIndexed { j, value ->
                val p = Paint(smallPaint).apply { textAlign = Paint.Align.CENTER }
                canvas.drawText(value, (xs[column] + xs[column + 1]) / 2f, baseY + j * 15f, p)
            }
        }
        y += rowHeight
        canvas.drawLine(xs.first(), y, xs.last(), y, linePaint)
    }
    for (x in xs) canvas.drawLine(x, tableTop, x, y, linePaint)
    y += 24f
    footerLines.forEach { line ->
        val isTotal = line.contains("TOTAL", true) || line.contains("Savings", true) || line.contains("MRP", true)
        val p = if (isTotal) boldPaint else textPaint
        wrap(line, p, 650f).forEach { canvas.drawText(it, 32f, y, p); y += if (isTotal) 25f else 22f }
    }
    return bitmap
}

private fun buildHistoricalCounterReceipt(sale:JSONObject,items:List<JSONObject>):String {
 val dateText=runCatching{java.time.OffsetDateTime.parse(sale.optString("created_at")).format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a",Locale("en","IN")))}.getOrDefault(sale.optString("created_at").replace("T"," ").take(16))
 var totalWeightGrams=0.0;var totalPieces=0.0;var totalMrp=0.0;var totalSavings=0.0
 return buildString{
  append("OFFLINE COUNTER BILL\nInvoice: YKS-"+sale.optString("counter_number")+"\nBill No: "+sale.optString("counter_number")+"\nDate: "+dateText+"\nCustomer: "+sale.optString("customer_name").ifBlank{"Walk-in Customer"}+"\n")
  if(sale.optString("customer_mobile").isNotBlank())append("Mobile: "+sale.optString("customer_mobile")+"\n")
  append("ITEM GRID (7 COLUMNS)\nNo. | Product Name\nQty | Kg/Piece | MRP | Selling Price | Amount\n----------------------------------------\n")
  items.forEachIndexed{index,item->
   val qty=item.optDouble("quantity",0.0);val unit=item.optString("unit","Pcs").ifBlank{"Pcs"};val unitNorm=unit.trim().lowercase(Locale.US)
   val match=Regex("^([0-9]+(?:[.][0-9]+)?)\\s*(kg|kgs|kilogram|kilograms|g|gm|gms|gram|grams)$").find(unitNorm)
   when{match!=null->totalWeightGrams+=(match.groupValues[1].toDoubleOrNull()?:0.0)*qty*if(match.groupValues[2] in setOf("kg","kgs","kilogram","kilograms"))1000.0 else 1.0;unitNorm in setOf("kg","kgs","kilogram","kilograms")->totalWeightGrams+=qty*1000.0;unitNorm in setOf("g","gm","gms","gram","grams")->totalWeightGrams+=qty;else->totalPieces+=qty}
   val selling=item.optDouble("unit_price",0.0);val mrp=item.optDouble("mrp_snapshot",0.0);val amount=qty*selling
   totalMrp+=if(mrp>0.0)mrp*qty else amount;totalSavings+=(mrp-selling).coerceAtLeast(0.0)*qty
   append((index+1).toString()+". "+item.optString("product_name")+"\n")
   append("Qty: "+String.format(Locale.US,"%.3f",qty).trimEnd('0').trimEnd('.')+" | "+unit+" | "+(if(mrp>0.0)"₹"+String.format(Locale.US,"%.2f",mrp) else "—")+" | ₹"+String.format(Locale.US,"%.2f",selling)+" | ₹"+String.format(Locale.US,"%.2f",amount)+"\n----------------------------------------\n")
  }
  if(totalWeightGrams>0.0)append("Total Weight: "+String.format(Locale.US,"%.3f",totalWeightGrams/1000.0)+" kg\n")
  if(totalPieces>0.0)append("Total Pieces: "+String.format(Locale.US,"%.3f",totalPieces)+"\n")
  append("Total MRP: ₹"+String.format(Locale.US,"%.2f",totalMrp)+"\nDiscount / Savings: ₹"+String.format(Locale.US,"%.2f",totalSavings)+"\n")
  if(sale.optDouble("previous_balance",0.0)>0.0)append("Pichla Bakaya: ₹"+String.format(Locale.US,"%.2f",sale.optDouble("previous_balance"))+"\n")
  append("----------------------------------------\nGRAND TOTAL: ₹"+String.format(Locale.US,"%.2f",sale.optDouble("total"))+"\nPayment: "+sale.optString("payment_method").uppercase(Locale.US)+" · "+sale.optString("payment_status").uppercase(Locale.US)+"\n")
  val breakdown=sale.optJSONArray("payment_breakdown")?:JSONArray()
  if(breakdown.length()>0)append("Breakdown: "+(0 until breakdown.length()).mapNotNull{breakdown.optJSONObject(it)?.let{row->row.optString("method").uppercase(Locale.US)+" ₹"+String.format(Locale.US,"%.2f",row.optDouble("amount"))}}.joinToString(" + ")+"\n")
  if(sale.optString("notes").isNotBlank())append("Note: "+sale.optString("notes")+"\n")
  append("Thank you! Visit again.")
 }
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

class MainActivity:FragmentActivity(){
 private var adminLockRequired=true
 private var adminAuthInProgress=false
 private var adminBiometricPrompt:BiometricPrompt?=null
 fun requestAdminBiometricSetting(enabled:Boolean,onResult:(Boolean)->Unit){
  if(adminAuthInProgress){onResult(false);return}
  val availability=BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
  if(availability!=BiometricManager.BIOMETRIC_SUCCESS){
   Toast.makeText(this,"Registered fingerprint available nahi hai; setting change nahi hui.",Toast.LENGTH_LONG).show()
   onResult(false);return
  }
  adminAuthInProgress=true
  val prompt=BiometricPrompt(this,ContextCompat.getMainExecutor(this),object:BiometricPrompt.AuthenticationCallback(){
   override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){
    super.onAuthenticationSucceeded(result)
    adminAuthInProgress=false
    getSharedPreferences("admin_permissions",MODE_PRIVATE).edit().putBoolean("admin_biometric_lock_enabled_v1",enabled).apply()
    adminLockRequired=enabled
    window.decorView.alpha=1f
    onResult(true)
   }
   override fun onAuthenticationError(errorCode:Int,errString:CharSequence){
    super.onAuthenticationError(errorCode,errString)
    adminAuthInProgress=false
    onResult(false)
    if(errorCode!=BiometricPrompt.ERROR_NEGATIVE_BUTTON&&errorCode!=BiometricPrompt.ERROR_USER_CANCELED&&errorCode!=BiometricPrompt.ERROR_CANCELED)
     Toast.makeText(this@MainActivity,"Fingerprint verify nahi hua; setting purani hi rahegi.",Toast.LENGTH_SHORT).show()
   }
  })
  val info=BiometricPrompt.PromptInfo.Builder().setTitle("Yaseen Store Admin").setSubtitle(if(enabled)"Biometric App Lock ON karne ke liye verify karein" else "Biometric App Lock OFF karne ke liye verify karein").setNegativeButtonText("Cancel").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build()
  prompt.authenticate(info)
 }
 private fun authenticateAdminOwner(){
  if(!adminLockRequired||adminAuthInProgress||isFinishing||isDestroyed)return
  val biometricManager=BiometricManager.from(this)
  val availability=biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
  if(availability!=BiometricManager.BIOMETRIC_SUCCESS){
   Toast.makeText(this,"Admin kholne ke liye registered fingerprint available hona chahiye.",Toast.LENGTH_LONG).show()
   return
  }
  adminAuthInProgress=true
  val prompt=BiometricPrompt(this,ContextCompat.getMainExecutor(this),object:BiometricPrompt.AuthenticationCallback(){
   override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){
    super.onAuthenticationSucceeded(result)
    adminAuthInProgress=false
    adminLockRequired=false
    window.decorView.alpha=1f
   }
   override fun onAuthenticationError(errorCode:Int,errString:CharSequence){
    super.onAuthenticationError(errorCode,errString)
    adminAuthInProgress=false
    adminLockRequired=true
    window.decorView.alpha=0f
    if(errorCode!=BiometricPrompt.ERROR_NEGATIVE_BUTTON&&errorCode!=BiometricPrompt.ERROR_USER_CANCELED&&errorCode!=BiometricPrompt.ERROR_CANCELED){
     Toast.makeText(this@MainActivity,"Fingerprint verify nahi hua. Admin locked hai.",Toast.LENGTH_SHORT).show()
    }
   }
  })
  adminBiometricPrompt=prompt
  val promptInfo=BiometricPrompt.PromptInfo.Builder()
   .setTitle("Yaseen Store Admin")
   .setSubtitle("Admin app unlock karne ke liye fingerprint verify karein")
   .setNegativeButtonText("Cancel")
   .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
   .build()
  prompt.authenticate(promptInfo)
 }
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
  val biometricPrefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
  if(!biometricPrefs.contains("admin_biometric_lock_enabled_v1"))biometricPrefs.edit().putBoolean("admin_biometric_lock_enabled_v1",true).apply()
  adminLockRequired=biometricPrefs.getBoolean("admin_biometric_lock_enabled_v1",true)
  window.decorView.alpha=if(adminLockRequired)0f else 1f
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
       Button(
        onClick={
         val shareIntent=Intent(Intent.ACTION_SEND).apply {
          type="text/plain"
          putExtra(Intent.EXTRA_SUBJECT,"Yaseen Store Admin crash report")
          putExtra(Intent.EXTRA_TEXT,previousReport)
         }
         startActivity(Intent.createChooser(shareIntent,"Crash report share karein"))
        },
        modifier=Modifier.fillMaxWidth()
       ) { Text("Report share karein") }
       Spacer(Modifier.height(8.dp))
       OutlinedButton(
        onClick={crashReportFile.delete();recreate()},
        modifier=Modifier.fillMaxWidth()
       ) { Text("Report band karke Admin kholen") }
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
  adminLockRequired=getSharedPreferences("admin_permissions",MODE_PRIVATE).getBoolean("admin_biometric_lock_enabled_v1",true)
  if(adminLockRequired&&!adminAuthInProgress)authenticateAdminOwner() else if(!adminLockRequired)window.decorView.alpha=1f
  if(Build.VERSION.SDK_INT>=33){
   val prefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
   val allowed=ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
   if(allowed){prefs.edit().putBoolean("notification_help_dismissed_v1",false).apply();showNotificationHelp=false}
   else if(!notificationPermissionRequestInFlight&&prefs.getBoolean("notification_requested_v1",false)&&!prefs.getBoolean("notification_help_dismissed_v1",false))showNotificationHelp=true
  }
 }
 override fun onPause(){
  val enabled=getSharedPreferences("admin_permissions",MODE_PRIVATE).getBoolean("admin_biometric_lock_enabled_v1",true)
  if(enabled&&!adminAuthInProgress){
   adminLockRequired=true
   window.decorView.alpha=0f
  }else if(!enabled){
   adminLockRequired=false
   window.decorView.alpha=1f
  }
  super.onPause()
 }
 override fun onNewIntent(intent:android.content.Intent){
  super.onNewIntent(intent);setIntent(intent)
  setContent{
   StoreTheme{
    Box(Modifier.fillMaxSize()){
     AdminScreen(intent.getStringExtra("order_id"), intent.getStringExtra("feedback_id"))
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
private val adminTabs=listOf("Dashboard","Orders","Customers","Customer Accounts","Khata Management","Products","Categories","Banners","Offers","Festivals","WhatsApp Import","Delivery","Counter","Inventory","Reports","Cashbook","Complaints","Reviews","Feedback","Notifications","Settings","Supplier Khata")
private fun adminQuickSearchMatches(destination:String,query:String):Boolean{
 val q=query.trim().lowercase()
 if(q.isBlank())return true
 val aliases=when(destination){
  "Orders"->"order booking delivery"
  "Customers"->"customer grahak"
  "Customer Accounts"->"customer account login pin reset device session recovery"
  "Khata Management"->"khata udhar udhaar mera khata balance"
  "Products"->"product saman maal item"
  "Categories"->"category varg"
  "Banners"->"banner image photo"
  "Offers"->"offer discount chhoot"
  "Festivals"->"festival tyohar"
  "WhatsApp Import"->"whatsapp message import"
  "Delivery"->"delivery ghar pahunchana"
  "Counter"->"counter billing bill offline sale"
  "Inventory"->"inventory stock maal"
  "Reports"->"report sales profit bikri"
  "Cashbook"->"cash book roz ka hisab"
  "Complaints"->"complaint shikayat"
  "Reviews"->"review rating"
  "Feedback"->"feedback rai"
  "Notifications"->"notification suchna"
  "Settings"->"setting configuration"
  "Supplier Khata"->"supplier bill scan invoice purchase khata bills"
  else->""
 }

 return destination.contains(q,true)||aliases.contains(q)
}

@Composable
private fun AdminDashboardActionSurface(
 modifier: Modifier = Modifier,
 onClick: () -> Unit,
 content: @Composable () -> Unit
) {
 var isFocused by remember { mutableStateOf(false) }
 val shape = RoundedCornerShape(18.dp)
 StorePremiumSurface(
  modifier = modifier.onFocusChanged { isFocused = it.isFocused }.clickable(onClick = onClick),
  shape = shape
 ) {
  Box(Modifier.fillMaxWidth()) {
   content()
   if (isFocused) Box(Modifier.matchParentSize().border(2.dp, ComposeColor(0xFFC9A96E), shape))
  }
 }
}


@Composable
private fun AdminSmartReorderSuggestions(products: List<JSONObject>, threshold: Int) {
 val safeThreshold=threshold.coerceAtLeast(0).toDouble()
 val targetStock=(safeThreshold*2.0).coerceAtLeast(1.0)
 val suggestions=products.mapNotNull { product ->
  val stock=product.optDouble("stock_qty",0.0).takeIf { it.isFinite() } ?: 0.0
  if(stock>safeThreshold) null else Triple(product,stock,(targetStock-stock).coerceAtLeast(0.0))
 }.sortedWith(compareBy<Triple<JSONObject,Double,Double>> { it.second }.thenByDescending { it.third }).take(12)
 StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
  Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
   Text("Smart Reorder Suggestions",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
   Text("Rule-based estimate: stock ko low-stock threshold ke 2× target tak laane ka suggestion. Purchase cost available ho tabhi estimate dikhega.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   if(suggestions.isEmpty()) {
    Text("Abhi koi product low-stock threshold par nahi hai.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.secondary)
   } else suggestions.forEach { (product,stock,reorderQty) ->
    val name=product.optString("name_hi").ifBlank { product.optString("name_en").ifBlank { "Unnamed product" } }
    val unit=product.optString("unit").ifBlank { "unit" }
    val purchaseCost=product.optDouble("purchase_cost",Double.NaN)
    Column(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
     Text(name,fontWeight=FontWeight.SemiBold)
     Text("Current stock: ${String.format(Locale.US,"%.2f",stock)} $unit • Target: ${String.format(Locale.US,"%.2f",targetStock)} $unit",style=MaterialTheme.typography.bodySmall)
     Text("Suggested top-up: ${String.format(Locale.US,"%.2f",reorderQty)} $unit",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
     if(purchaseCost.isFinite()&&purchaseCost>0.0) Text("Approx. purchase cost: ₹${String.format(Locale.US,"%.2f",purchaseCost*reorderQty)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
    }
    if(product!=suggestions.last().first) Divider(color=MaterialTheme.colorScheme.outlineVariant)
   }
   Text("Suggestions only — supplier pack size, actual demand aur budget check karke Admin manually purchase decide kare. Koi stock ya order automatically change nahi hota.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
  }
 }
}

@Composable
private fun AdminSupplierPurchaseDraft(products: List<JSONObject>, threshold: Int) {
 val safeThreshold=threshold.coerceAtLeast(0).toDouble()
 val target=(safeThreshold*2.0).coerceAtLeast(1.0)
 val rows=products.mapNotNull { product ->
  val stock=product.optDouble("stock_qty",0.0).takeIf { it.isFinite() } ?: 0.0
  if(stock>safeThreshold) null else {
   val qty=(target-stock).coerceAtLeast(0.0)
   val cost=product.optDouble("purchase_cost",Double.NaN)
   Triple(product,qty,if(cost.isFinite()&&cost>0.0)cost*qty else Double.NaN)
  }
 }.filter { it.second>0.0 }.sortedBy { it.first.optString("name_en").lowercase(Locale.ROOT) }
 val estimated=rows.map{it.third}.filter{it.isFinite()}.sum()
 val missingCost=rows.count{!it.third.isFinite()}
 StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
  Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
   Text("Supplier Purchase List · Draft",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
   Text("Low-stock products se manually review karne ke liye purchase draft. Supplier mapping product record mein available nahi hai, isliye yeh supplier-wise PO nahi hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   if(rows.isEmpty()) Text("Purchase draft ke liye abhi low-stock item nahi hai.",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.secondary)
   else {
    rows.forEachIndexed { index,row ->
     val product=row.first
     val name=product.optString("name_hi").ifBlank{product.optString("name_en").ifBlank{"Unnamed product"}}
     val unit=product.optString("unit").ifBlank{"unit"}
     Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
      Text(name,fontWeight=FontWeight.SemiBold)
      Text("Order qty suggestion: "+String.format(Locale.US,"%.2f",row.second)+" $unit",style=MaterialTheme.typography.bodySmall)
      Text(if(row.third.isFinite())"Estimated line cost: ₹"+String.format(Locale.US,"%.2f",row.third) else "Purchase cost missing — estimate unavailable",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
     }
     if(index<rows.lastIndex) Divider(color=MaterialTheme.colorScheme.outlineVariant)
    }
    Text("Known-cost estimate: ₹"+String.format(Locale.US,"%.2f",estimated),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
    if(missingCost>0) Text("$missingCost item(s) ka purchase cost missing hai; total actual purchase amount isse zyada ho sakta hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
   }
   Text("Yeh sirf draft hai. Supplier ko order dena, purchase entry, cashbook aur stock update manually confirm karein. Is screen se koi transaction save nahi hota.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
  }
 }
}

@Composable
private fun AdminBusinessInsights(products: List<JSONObject>, threshold: Int, restockRequests: JSONArray) {
 val low=products.count{(it.optDouble("stock_qty",0.0).takeIf{v->v.isFinite()}?:0.0)<=threshold.coerceAtLeast(0)}
 val missingCost=products.count{val cost=it.optDouble("purchase_cost",Double.NaN);!cost.isFinite()||cost<=0.0}
 val demand=products.mapNotNull { product ->
  val id=product.optString("id")
  val count=(0 until restockRequests.length()).count{restockRequests.optJSONObject(it)?.optString("product_id")==id}
  if(count>0) product to count else null
 }.sortedByDescending{it.second}.take(3)
 StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
  Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
   Text("Smart Business Insights",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
   Text("Available inventory aur customer Notify Me requests par based simple rules — sales forecast ya AI prediction nahi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   Text("• $low product(s) low-stock threshold par hain.",style=MaterialTheme.typography.bodyMedium)
   Text("• $missingCost product(s) ka purchase cost missing/invalid hai; profit estimate incomplete ho sakta hai.",style=MaterialTheme.typography.bodyMedium)
   if(demand.isEmpty()) Text("• Abhi restock request history mein demand signal nahi mila.",style=MaterialTheme.typography.bodyMedium)
   else {
    Text("Customer restock interest:",fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.bodySmall)
    demand.forEach{(product,count)->Text("• "+product.optString("name_hi").ifBlank{product.optString("name_en").ifBlank{"Product"}}+" — $count request(s)",style=MaterialTheme.typography.bodySmall)}
   }
   Text("Action: pehle customer requests aur expiry check karein, phir supplier price/budget compare karke purchase decide karein.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
  }
 }
}


@Composable
private fun AdminHindiBusinessAdvice(products: List<JSONObject>, threshold: Int, restockRequests: JSONArray) {
 val safeThreshold=threshold.coerceAtLeast(0).toDouble()
 val lowStock=products.filter { (it.optDouble("stock_qty",0.0).takeIf{v->v.isFinite()}?:0.0)<=safeThreshold }
 val missingCost=products.count { val cost=it.optDouble("purchase_cost",Double.NaN); !cost.isFinite() || cost<=0.0 }
 val interested=products.mapNotNull { product ->
  val id=product.optString("id")
  val requests=(0 until restockRequests.length()).count { restockRequests.optJSONObject(it)?.optString("product_id")==id }
  if(requests>0) product to requests else null
 }.sortedByDescending { it.second }
 val today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"))
 val expiring=products.mapNotNull { product ->
  val date=runCatching { java.time.LocalDate.parse(product.optString("expires_on")) }.getOrNull()
  if(date!=null && !date.isBefore(today) && !date.isAfter(today.plusDays(7))) product to date else null
 }.sortedBy { it.second }
 val advice=mutableListOf<Pair<String,String>>()
 if(lowStock.isNotEmpty()) {
  val names=lowStock.take(3).joinToString(", ") { it.optString("name_hi").ifBlank { it.optString("name_en").ifBlank{"उत्पाद"} } }
  advice.add("स्टॉक पहले जाँचें" to "$names${if(lowStock.size>3) " और ${lowStock.size-3} अन्य" else ""} का स्टॉक कम है। खरीद से पहले वास्तविक गिनती और सप्लायर का भाव मिलाएँ।")
 }
 if(expiring.isNotEmpty()) {
  val names=expiring.take(3).joinToString(", ") { it.first.optString("name_hi").ifBlank { it.first.optString("name_en").ifBlank{"उत्पाद"} } }
  advice.add("एक्सपायरी पर ध्यान दें" to "$names${if(expiring.size>3) " और ${expiring.size-3} अन्य" else ""} अगले 7 दिनों में एक्सपायर हो सकते हैं। पहले बैच/तारीख जाँचें और जरूरत हो तो बिक्री/रिटर्न की योजना बनाएँ।")
 }
 if(interested.isNotEmpty()) {
  val names=interested.take(3).joinToString(", ") { it.first.optString("name_hi").ifBlank { it.first.optString("name_en").ifBlank{"उत्पाद"} } }
  advice.add("ग्राहक की मांग देखें" to "$names के लिए Notify Me अनुरोध आए हैं। खरीद से पहले अनुरोधों की संख्या, मौजूदा स्टॉक और सप्लायर उपलब्धता मिलाएँ।")
 }
 if(missingCost>0) advice.add("खरीद लागत पूरी करें" to "$missingCost उत्पादों की खरीद लागत उपलब्ध नहीं है। सही लागत भरने से मार्जिन और खरीद अनुमान बेहतर होंगे।")
 if(advice.isEmpty()) advice.add("अच्छा काम जारी रखें" to "अभी उपलब्ध स्टॉक, एक्सपायरी और ग्राहक अनुरोधों में कोई खास चेतावनी नहीं मिली। नियमित गिनती और खरीद लागत अपडेट रखें।")
 StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
  Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
   Text("Smart Hindi Business Advice",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
   Text("आपके मौजूदा स्टॉक, एक्सपायरी, खरीद लागत और ग्राहक Notify Me अनुरोधों पर आधारित नियम-आधारित सुझाव — AI भविष्यवाणी नहीं।",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   advice.take(4).forEachIndexed { index,item ->
    Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
     Text(item.first,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
     Text(item.second,style=MaterialTheme.typography.bodyMedium)
    }
    if(index<minOf(advice.size,4)-1) Divider(color=MaterialTheme.colorScheme.outlineVariant)
   }
   Text("ये सुझाव हैं, अपने आप कोई खरीद, स्टॉक या कैशबुक बदलाव नहीं होता। फैसला लेने से पहले वास्तविक रिकॉर्ड जाँचें।",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
  }
 }
}

@Composable
private fun AdminEmptyState(
 title: String,
 description: String,
 icon: String = "✦",
 modifier: Modifier = Modifier
) {
 StorePremiumSurface(modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)) {
  Column(
   Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=20.dp),
   horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,
   verticalArrangement=Arrangement.spacedBy(6.dp)
  ) {
   Text(icon,style=MaterialTheme.typography.headlineMedium,color=MaterialTheme.colorScheme.primary)
   Text(title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
   Text(description,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary,textAlign=TextAlign.Center)
  }
 }
}

private class AdminKhataQuickState {
 val udharSearch=mutableStateOf("")
 val udharSelectedMobile=mutableStateOf("")
 val udharAmount=mutableStateOf("")
 val udharDescription=mutableStateOf("")
 val udharSaving=mutableStateOf(false)
 val jamaSearch=mutableStateOf("")
 val jamaSelectedMobile=mutableStateOf("")
 val jamaAmount=mutableStateOf("")
 val jamaDescription=mutableStateOf("")
 val jamaSaving=mutableStateOf(false)
}

private class AdminKhataScreenState {
 var khataAdminData by mutableStateOf(JSONObject())
 var khataAdminBalances by mutableStateOf(emptyList<JSONObject>())
 var khataAdminLoading by mutableStateOf(false)
 var khataAdminMessage by mutableStateOf("")
 var khataAdminRefresh by mutableIntStateOf(0)
 val khataQuickState=AdminKhataQuickState()
 var khataManualName by mutableStateOf("")
 var khataManualMobile by mutableStateOf("")
 var khataManualType by mutableStateOf("debit")
 var khataManualAmount by mutableStateOf("")
 var khataManualDescription by mutableStateOf("Shopkeeper entry")
 var khataCreateName by mutableStateOf("")
 var khataCreateMobile by mutableStateOf("")
 var khataCreatePin by mutableStateOf("")
 var khataCreateInFlight by mutableStateOf(false)
 var khataApprovedSearch by mutableStateOf("")
 var khataNameAccountSearch by mutableStateOf("")
 var khataNameAccountName by mutableStateOf("")
 var khataNameAccountSelectedId by mutableStateOf("")
 var khataNameEntryType by mutableStateOf("debit")
 var khataNameEntryAmount by mutableStateOf("")
 var khataNameEntryDescription by mutableStateOf("Shopkeeper entry")
 var khataNameEntrySavedId by mutableStateOf("")
 var khataNameEntryRequestId by mutableStateOf("")
 var khataReceiptPickerEntryId by mutableStateOf("")
 var khataEntryReceiptUri by mutableStateOf<android.net.Uri?>(null)
 val khataResetPins=mutableStateMapOf<String,String>()
 val khataLimitInputs=mutableStateMapOf<String,String>()
 val khataReminderTimes=mutableStateMapOf<String,String>()
 val khataReminderEnabled=mutableStateMapOf<String,Boolean>()
 val khataActionInFlightIds=mutableStateMapOf<String,Boolean>()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@NonRestartableComposable
private fun AdminScreen(initialOrderId:String?=null, initialFeedbackId:String?=null){
 val context=LocalContext.current;
 var adminBiometricEnabled by remember(context){mutableStateOf(context.getSharedPreferences("admin_permissions",0).getBoolean("admin_biometric_lock_enabled_v1",true))}
 val storeMotion=LocalStoreMotion.current
 val api=remember{StoreApi()};val scope=rememberCoroutineScope();var selectedProductImageUri by remember{mutableStateOf<Uri?>(null)};val productImagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->selectedProductImageUri=uri};var selectedBannerImageUri by remember{mutableStateOf<Uri?>(null)};val bannerImagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->selectedBannerImageUri=uri};var selectedFestivalImageUri by remember{mutableStateOf<Uri?>(null)};val festivalImagePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->selectedFestivalImageUri=uri};var pendingDeliveryLocationOrderId by remember{mutableStateOf<String?>(null)};var awaitingDeliveryGpsOrderId by remember{mutableStateOf<String?>(null)};var deliveryPermissionResult by remember{mutableStateOf<Boolean?>(null)};val deliveryLocationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){result->deliveryPermissionResult=result.values.any{it}}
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
 var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var passwordVisible by remember{mutableStateOf(false)};var session by remember{mutableStateOf<StoreSession?>(null)};var newProductEn by remember{mutableStateOf("")};var newProductKeywords by remember{mutableStateOf("")};var editNameEn by remember{mutableStateOf("")};var editNameHi by remember{mutableStateOf("")};var editDescription by remember{mutableStateOf("")};var editImageUrl by remember{mutableStateOf("")};var editUnit by remember{mutableStateOf("piece")};var editUnitMenu by remember{mutableStateOf(false)};var editMrp by remember{mutableStateOf("")}
 var adminDataLoading by remember{mutableStateOf(false)};val adminWidgetPrefs=remember(context){context.getSharedPreferences("admin_dashboard_widgets_v1",android.content.Context.MODE_PRIVATE)};val defaultAdminWidgets=listOf("Orders","Counter","Inventory","Khata Management","Reports","Supplier Khata");var selectedAdminWidgets by remember{mutableStateOf(adminWidgetPrefs.getString("selected_widgets",defaultAdminWidgets.joinToString("|"))!!.split("|").filter{it in adminTabs.drop(1)}.distinct())};var showAddAdminWidgets by remember{mutableStateOf(false)};var tab by remember{mutableStateOf((context as? android.app.Activity)?.intent?.getStringExtra("admin_widget_tab")?.takeIf{it in adminTabs} ?: "Dashboard")};var adminQuickSearch by remember{mutableStateOf("")};var customerSearch by remember{mutableStateOf("")};var orderSearch by remember{mutableStateOf("")};var productSearch by remember{mutableStateOf("")};var orderStatusFilter by remember{mutableStateOf("all")};var paymentStatusFilter by remember{mutableStateOf("all")};var appliedOrderStatusFilter by remember{mutableStateOf("all")};var appliedPaymentStatusFilter by remember{mutableStateOf("all")};var selectedOrderIds by remember{mutableStateOf(setOf<String>())};val adminActionInFlight=remember{mutableStateMapOf<String,Boolean>()};var busy by remember{mutableStateOf(false)};var loadFailed by remember{mutableStateOf(false)};var failedAdminSections by remember{mutableStateOf(emptySet<String>())};var message by remember{mutableStateOf("Authorized admin account se login karein.")}
 val khataState=remember{AdminKhataScreenState()};var orders by remember{mutableStateOf(emptyList<JSONObject>())};var counterSales by remember{mutableStateOf(emptyList<JSONObject>())};var adminNotifications by remember{mutableStateOf(emptyList<JSONObject>())};var adminNotificationsLoading by remember{mutableStateOf(false)};var adminNotificationsError by remember{mutableStateOf(false)};var products by remember{mutableStateOf(emptyList<JSONObject>())};var categories by remember{mutableStateOf(emptyList<JSONObject>())};var banners by remember{mutableStateOf(emptyList<JSONObject>())};var offers by remember{mutableStateOf(emptyList<JSONObject>())};var complaints by remember{mutableStateOf(emptyList<JSONObject>())};var complaintsLoadError by remember{mutableStateOf(false)};var reviews by remember{mutableStateOf(emptyList<JSONObject>())};var customerFeedback by remember{mutableStateOf(emptyList<JSONObject>())};val feedbackReplyDrafts=remember{mutableStateMapOf<String,String>()}
 suspend fun uploadKhataEntryReceipt(entryId:String,uri:android.net.Uri,ss:StoreSession){
  if(entryId.isBlank())throw IOException("Entry ID nahi mili; receipt upload nahi ho payi.")
  val bytes=withContext(Dispatchers.IO){
   var bitmap=try{
    if(android.os.Build.VERSION.SDK_INT>=28){
     val source=android.graphics.ImageDecoder.createSource(context.contentResolver,uri)
     android.graphics.ImageDecoder.decodeBitmap(source){decoder,info,_->
      val width=info.size.width
      val height=info.size.height
      if(width<=0||height<=0)throw IOException("Selected bill image valid nahi hai.")
      val scale=minOf(1f,1440f/maxOf(width,height).toFloat())
      decoder.setTargetSize((width*scale).toInt().coerceAtLeast(1),(height*scale).toInt().coerceAtLeast(1))
      decoder.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
     }
    }else{
     val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
     context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)}?:throw IOException("Receipt photo read nahi ho payi.")
     if(bounds.outWidth<=0||bounds.outHeight<=0)throw IOException("Selected file valid image nahi hai. JPG/PNG/WEBP photo select karein.")
     var sample=1
     while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1440)sample*=2
     val options=BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.RGB_565}
     context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)}?:throw IOException("Receipt photo decode nahi ho payi.")
    }
   }catch(e:Exception){throw IOException("Photo read/decode fail hua: ${e.message?:e.javaClass.simpleName}",e)}
   if(bitmap.width<=0||bitmap.height<=0)throw IOException("Selected bill photo empty hai.")
   try{
    var quality=78
    var output=ByteArrayOutputStream()
    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,quality,output))throw IOException("Receipt photo JPEG mein convert nahi hui.")
    var attempts=0
    while(output.size()>1_500_000&&maxOf(bitmap.width,bitmap.height)>640&&attempts<6){
     val scaled=Bitmap.createScaledBitmap(bitmap,(bitmap.width*0.82f).toInt().coerceAtLeast(1),(bitmap.height*0.82f).toInt().coerceAtLeast(1),true)
     if(scaled!==bitmap)bitmap.recycle()
     bitmap=scaled
     quality=(quality-6).coerceAtLeast(50)
     output=ByteArrayOutputStream()
     if(!bitmap.compress(Bitmap.CompressFormat.JPEG,quality,output))throw IOException("Receipt photo compress nahi hui.")
     attempts++
    }
    if(output.size()>1_800_000)throw IOException("Photo abhi bhi badi hai. Gallery se chhoti/clear photo select karein.")
    output.toByteArray()
   }finally{if(!bitmap.isRecycled)bitmap.recycle()}
  }
  if(bytes.isEmpty())throw IOException("Receipt photo empty hai.")
  val encoded=android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)
  val result=withContext(Dispatchers.IO){api.customerKhata("admin-upload-receipt",JSONObject().put("entry_id",entryId).put("mime_type","image/jpeg").put("image_base64",encoded),ss)}
  if(!result.optBoolean("ok"))throw IOException(result.optString("error","Receipt photo upload nahi hui."))
  if(result.optJSONObject("entry")?.optString("id")!=entryId)throw IOException("Receipt upload response mein ledger link verify nahi hua. Retry karein; amount dobara add nahi hoga.")
 }

 val khataEntryReceiptPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->khataState.khataEntryReceiptUri=uri}
 val khataReceiptPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
  val entryId=khataState.khataReceiptPickerEntryId
  if(uri!=null&&entryId.isNotBlank())scope.launch{
   khataState.khataAdminLoading=true
   try{
    val ss=session?:throw IOException("Admin session expire ho gaya.")
    uploadKhataEntryReceipt(entryId,uri,ss)
    khataState.khataAdminMessage="Receipt photo upload aur ledger se link verify ho gaya. 30 din baad permanently delete hogi."
    khataState.khataAdminRefresh++
   }catch(e:Exception){khataState.khataAdminMessage="Receipt attach nahi hui: "+(e.message?: "Dobara try karein.")}
   finally{khataState.khataAdminLoading=false;khataState.khataReceiptPickerEntryId=""}
  }
 }
 var selectedOrder by remember{mutableStateOf<JSONObject?>(null)};var orderReceiptDraft by remember{mutableStateOf("")};var orderReceiptQr by remember{mutableStateOf<Bitmap?>(null)};var orderReceiptQrAmount by remember{mutableStateOf(0.0)};var packingDraft by remember{mutableStateOf(emptyMap<String,Boolean>())};var packingBagCount by remember{mutableStateOf("0")};var packingNote by remember{mutableStateOf("")};var selectedCounterSale by remember{mutableStateOf<JSONObject?>(null)};var counterPackingLines by remember{mutableStateOf(emptyList<JSONObject>())};var counterPackingDraft by remember{mutableStateOf(emptyMap<String,Boolean>())};var counterPackingBagCount by remember{mutableStateOf("0")};var counterPackingNote by remember{mutableStateOf("")};var showBillEditor by remember{mutableStateOf(false)};var billDraft by remember{mutableStateOf(emptyList<JSONObject>())};var billRevisionReason by remember{mutableStateOf("")};var otp by remember{mutableStateOf("")};var editProduct by remember{mutableStateOf<JSONObject?>(null)};var pricingProduct by remember{mutableStateOf<JSONObject?>(null)};var pricingMode by remember{mutableStateOf("weight")};var pricingOptionsText by remember{mutableStateOf("100g:20,250g:45,500g:90,1kg:170")};var pricingCustomEnabled by remember{mutableStateOf(false)};var pricingRateKg by remember{mutableStateOf("")};var pricingMinGrams by remember{mutableStateOf("100")};var pricingMaxGrams by remember{mutableStateOf("1000")};var pricingStepGrams by remember{mutableStateOf("50")};var pricingSinglePrice by remember{mutableStateOf("")};var pricingBundleQty by remember{mutableStateOf("2")};var pricingBundlePrice by remember{mutableStateOf("")};var pricingSaving by remember{mutableStateOf(false)};var pricingLoaded by remember{mutableStateOf(false)};var pricingLoadError by remember{mutableStateOf(false)};var editPrice by remember{mutableStateOf("")};var editStock by remember{mutableStateOf("")};var editSku by remember{mutableStateOf("")};var editPurchaseCost by remember{mutableStateOf("")};var editExpiry by remember{mutableStateOf("")};var editKeywords by remember{mutableStateOf("")}
 var pendingCounterBills=remember(context){mutableStateListOf<JSONObject>().apply{try{val raw=context.getSharedPreferences("admin_counter_queue",0).getString("pending_bills","[]")?:"[]";val saved=JSONArray(raw);for(i in 0 until saved.length())saved.optJSONObject(i)?.let{add(JSONObject(it.toString()))}}catch(_:Exception){}}}
 fun persistPendingCounterBills(){val arr=JSONArray();pendingCounterBills.forEach{arr.put(it)};context.getSharedPreferences("admin_counter_queue",0).edit().putString("pending_bills",arr.toString()).apply()}
 suspend fun syncPendingCounterBills(s:StoreSession):Int{var synced=0;for(entry in pendingCounterBills.toList()){val previousBalance=entry.optDouble("previous_balance",0.0);val result=withContext(Dispatchers.IO){if(entry.optString("payment_method")=="split")api.createCounterSaleSplit(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("notes","Counter APK"),JSONArray(entry.optString("items","[]")),JSONArray(entry.optString("payment_breakdown","[]")),previousBalance,s)else api.createCounterSale(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("payment_method"),entry.optString("payment_status"),entry.optString("notes","Counter APK"),JSONArray(entry.optString("items","[]")),previousBalance,s)};val id=entry.getString("client_bill_id");pendingCounterBills.removeAll{it.optString("client_bill_id")==id};persistPendingCounterBills();synced++;val billNo=result.optString("counter_number");if(billNo.isNotBlank())message="Pending counter bill #$billNo synced."};return synced}
 var trackingOrderId by remember{mutableStateOf<String?>(null)};LaunchedEffect(deliveryPermissionResult,pendingDeliveryLocationOrderId){
  val result=deliveryPermissionResult
  val id=pendingDeliveryLocationOrderId
  if(result!=null){
   if(result&&id!=null){
    val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
    val enabled=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).any{runCatching{lm.isProviderEnabled(it)}.getOrDefault(false)}
    if(enabled){
     trackingOrderId=id
     message="Location permission mil gayi. Live location sharing start ho gayi."
     pendingDeliveryLocationOrderId=null
    }else{
     awaitingDeliveryGpsOrderId=id
     pendingDeliveryLocationOrderId=null
     message="Phone Location on karein; wapas aate hi delivery sharing automatically start ho jayegi."
     runCatching{context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
    }
   }else{
    message="Order Out for Delivery ho gaya, lekin location permission nahi mili. App settings mein Location allow karein."
    pendingDeliveryLocationOrderId=null
   }
   deliveryPermissionResult=null
  }
 };
 DisposableEffect(lifecycleOwner,awaitingDeliveryGpsOrderId){
  val orderId=awaitingDeliveryGpsOrderId
  val observer=LifecycleEventObserver{_,event->
   if(event==Lifecycle.Event.ON_RESUME&&orderId!=null){
    val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
    val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
    val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
    val enabled=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).any{runCatching{lm.isProviderEnabled(it)}.getOrDefault(false)}
    if((fine||coarse)&&enabled){
     trackingOrderId=orderId
     awaitingDeliveryGpsOrderId=null
     message="Live delivery location automatically start ho gayi."
    }
   }
  }
  lifecycleOwner.lifecycle.addObserver(observer)
  onDispose{lifecycleOwner.lifecycle.removeObserver(observer)}
 };
var counterProductSearch by remember{mutableStateOf("")};var counterMenu by remember{mutableStateOf(false)};var counterProduct by remember{mutableStateOf<JSONObject?>(null)};var counterProductPricing by remember{mutableStateOf<JSONObject?>(null)};var counterPricingLoading by remember{mutableStateOf(false)};var counterQty by remember{mutableStateOf("1")};var counterName by remember{mutableStateOf("")};var counterMobile by remember{mutableStateOf("")};var counterNotes by remember{mutableStateOf("")};var counterPreviousBalance by remember{mutableStateOf("")};var counterMethod by remember{mutableStateOf("cash")};var counterPayment by remember{mutableStateOf("paid")};var counterLines by remember{mutableStateOf(emptyList<JSONObject>())};var counterCustomBarcode by remember{mutableStateOf("")};var counterCustomName by remember{mutableStateOf("")};var counterCustomQty by remember{mutableStateOf("1")};var counterCustomUnit by remember{mutableStateOf("piece")};var counterCustomUnitMenu by remember{mutableStateOf(false)};var counterCustomPrice by remember{mutableStateOf("")};var counterCustomDirectAmount by remember{mutableStateOf("")};var counterCustomLooseWeight by remember{mutableStateOf(false)};var counterCustomGrams by remember{mutableStateOf("450")};var counterCustomRatePerKg by remember{mutableStateOf("")};var counterReceipt by remember{mutableStateOf("")};var counterReceiptQr by remember{mutableStateOf<Bitmap?>(null)};var counterReceiptQrAmount by remember{mutableStateOf(0.0)};var counterQrAmount by remember{mutableStateOf("")};var upiQrCustomerName by remember{mutableStateOf("")};var upiQrPurpose by remember{mutableStateOf("")};var shareableUpiQrBitmap by remember{mutableStateOf<Bitmap?>(null)};var upiQrImageMessage by remember{mutableStateOf("")};var counterWeightOptions by remember{mutableStateOf(emptyList<JSONObject>())};var counterWeightChoice by remember{mutableStateOf("")};var counterWeightGrams by remember{mutableStateOf("250")};var counterWeightMenu by remember{mutableStateOf(false)};var counterSplitCash by remember{mutableStateOf("0")};var counterSplitUpi by remember{mutableStateOf("0")};var counterSplitCard by remember{mutableStateOf("0")};var counterSplitCredit by remember{mutableStateOf("0")};var heldCounterBills=remember(context){mutableStateListOf<JSONObject>().apply{try{val saved=JSONArray(context.getSharedPreferences("admin_counter_held_bills",0).getString("held_bills","[]")?:"[]");for(i in 0 until saved.length())saved.optJSONObject(i)?.let{add(JSONObject(it.toString()))}}catch(_:Exception){}}};
  fun persistHeldCounterBills(){val arr=JSONArray();heldCounterBills.forEach{arr.put(it)};context.getSharedPreferences("admin_counter_held_bills",0).edit().putString("held_bills",arr.toString()).apply()}
  var showCounterCustomQr by remember{mutableStateOf(false)};var report by remember{mutableStateOf<JSONObject?>(null)};var reportLoading by remember{mutableStateOf(false)};var reportError by remember{mutableStateOf(false)};var reportErrorMessage by remember{mutableStateOf("")};var campaignTitle by remember{mutableStateOf("")};var campaignBody by remember{mutableStateOf("")}
 val counterReceiptLogo=remember(context){BitmapFactory.decodeResource(context.resources,com.yaseen.kirana.core.R.drawable.yaseen_kirana_bill_logo)}
  var counterScanBeepPlayer by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
  fun playCounterScanBeep(success:Boolean=true){
   try{
    counterScanBeepPlayer?.let{previous->
     runCatching{if(previous.isPlaying)previous.stop()}
     runCatching{previous.release()}
    }
    counterScanBeepPlayer=null
    val soundResource=if(success)R.raw.counter_scan_success else R.raw.counter_scan_error
    val player=android.media.MediaPlayer.create(context,soundResource)
    if(player==null){
     android.util.Log.e("CounterScanBeep","Shared WAV could not be opened")
     return
    }
    counterScanBeepPlayer=player
    player.setVolume(1f,1f)
    player.setOnCompletionListener{completed->
     if(counterScanBeepPlayer===completed)counterScanBeepPlayer=null
     completed.release()
    }
    player.setOnErrorListener{failed,what,extra->
     android.util.Log.e("CounterScanBeep","Shared WAV playback failed: $what/$extra")
     if(counterScanBeepPlayer===failed)counterScanBeepPlayer=null
     failed.release()
     true
    }
    player.start()
   }catch(e:Exception){
    android.util.Log.e("CounterScanBeep","Shared WAV playback failed",e)
   }
  }
  suspend fun processCounterBarcode(code:String){
   val product=products.firstOrNull{it.optBoolean("is_available",true)&&it.optString("sku").trim().equals(code,true)}
   if(product!=null){
    counterProduct=product;counterProductSearch=code;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterPricingLoading=true
    try{
     val data=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","product_id,pricing_mode,single_unit_price,bundle_quantity,bundle_price,custom_weight_enabled,custom_weight_rate_per_kg,custom_weight_min_grams,custom_weight_max_grams,custom_weight_step_grams",session!!,"&product_id=eq."+product.optString("id")+"&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,mrp,is_active,sort_order",session!!,"&product_id=eq."+product.optString("id")+"&is_active=eq.true&order=sort_order.asc"))}
     val pricing=data.first.optJSONObject(0);val weightOptions=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)}.filter{it.optString("option_kind")=="weight"}
     counterProductPricing=pricing;counterWeightOptions=weightOptions
     if(weightOptions.isEmpty()&&pricing?.optBoolean("custom_weight_enabled")!=true&&product.optString("unit").lowercase(Locale.US) !in setOf("kg","kgs","kilogram","kilograms","g","gm","gms","gram","grams")){
      val unitPrice=if(pricing?.optString("pricing_mode")=="quantity")pricing.optDouble("single_unit_price",product.optDouble("price")) else product.optDouble("price")
      val existingIndex=counterLines.indexOfFirst{it.optString("product_id")==product.optString("id")};if(existingIndex>=0){val updated=JSONObject(counterLines[existingIndex].toString());val newQty=updated.optDouble("quantity",1.0)+1.0;updated.put("quantity",newQty);if(pricing?.optString("pricing_mode")=="quantity"){val single=pricing.optDouble("single_unit_price",product.optDouble("price"));val bundleQty=pricing.optInt("bundle_quantity");val bundlePrice=pricing.optDouble("bundle_price");val total=if(newQty%1.0==0.0&&bundleQty>1&&bundlePrice>=0.0)newQty.toInt()/bundleQty*bundlePrice+(newQty.toInt()%bundleQty)*single else newQty*single;updated.put("unit_price",total/newQty)};counterLines=counterLines.toMutableList().also{it[existingIndex]=updated}}else counterLines=counterLines+JSONObject().put("product_id",product.optString("id")).put("product_name",product.optString("name_hi").ifBlank{product.optString("name_en")}).put("unit",product.optString("unit","piece")).put("quantity",1).put("unit_price",unitPrice)
      counterProduct=null;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterQty="1";counterProductSearch=""
      message="✓ "+product.optString("name_hi").ifBlank{product.optString("name_en")}+" · ₹"+String.format(Locale.US,"%.2f",unitPrice)+" bill mein add ho gaya."
     }else{
      message=if(product.optString("unit").lowercase(Locale.US) in setOf("kg","kgs","kilogram","kilograms","g","gm","gms","gram","grams")) "Barcode mil gaya. Seedha grams type karein aur Add product to bill dabayein." else "Barcode mil gaya. Is product ke pack/weight options hain — pack select karke Add product to bill dabayein."
     }
     playCounterScanBeep(true)
    }catch(e:Exception){message="Product pricing load nahi hui: "+(e.message?: "Retry karein");playCounterScanBeep(false)}
    finally{counterPricingLoading=false}
    return
   }
   counterCustomBarcode=code
   val prefs=context.getSharedPreferences("admin_counter_barcode_cache",0)
   val cache=runCatching{JSONObject(prefs.getString("items","{}")?:"{}")}.getOrDefault(JSONObject())
   var saved=cache.optJSONObject(code)
   if(saved==null)saved=runCatching{withContext(Dispatchers.IO){api.adminTable("store_counter_barcode_items","barcode,product_name,unit,unit_price",session!!,"&barcode=eq."+java.net.URLEncoder.encode(code,"UTF-8")+"&limit=1").optJSONObject(0)}}.getOrNull()
   val savedRow=saved
   if(savedRow!=null){
    cache.put(code,JSONObject(savedRow.toString()));prefs.edit().putString("items",cache.toString()).apply()
    val customIndex=counterLines.indexOfFirst{it.optString("product_name")==savedRow.optString("product_name")&&it.optString("unit","piece")==savedRow.optString("unit","piece")&&it.optDouble("unit_price")==savedRow.optDouble("unit_price")};if(customIndex>=0){val updated=JSONObject(counterLines[customIndex].toString());updated.put("quantity",updated.optDouble("quantity",1.0)+1.0);counterLines=counterLines.toMutableList().also{it[customIndex]=updated}}else counterLines=counterLines+JSONObject().put("product_name",savedRow.optString("product_name")).put("unit",savedRow.optString("unit","piece")).put("quantity",1).put("unit_price",savedRow.optDouble("unit_price")).put("is_custom",true)
    message="✓ Saved barcode: "+savedRow.optString("product_name")+" bill mein add ho gaya."
    playCounterScanBeep(true)
   }else{
    counterCustomName="";counterCustomUnit="piece";counterCustomQty="1";counterCustomPrice=""
    val openFoodFacts=withContext(Dispatchers.IO){lookupOpenFoodFactsBarcode(code)}
    if(openFoodFacts!=null){counterCustomName=openFoodFacts.optString("product_name");counterCustomUnit=openFoodFacts.optString("unit","piece");message="Barcode mila. Naam database se aaya; apni shop ka price bharein."}
    else message="Unknown barcode. Item ka naam aur apni shop ka price ek baar bharein."
    playCounterScanBeep(false)
   }
  }
  val upiQrImageSaveLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->val bitmap=shareableUpiQrBitmap;if(uri!=null&&bitmap!=null){runCatching{context.contentResolver.openOutputStream(uri)?.use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}.onSuccess{upiQrImageMessage="High-quality PNG image saved."}.onFailure{upiQrImageMessage="Image save failed: "+(it.message?:"unknown error")}}};
   var counterOcrPhotoFile by remember { mutableStateOf<File?>(null) }
   var productScanTarget by remember { mutableStateOf("counter") }
  val counterOcrPhotoLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
    val photoFile=counterOcrPhotoFile
    if(result.resultCode==android.app.Activity.RESULT_OK&&photoFile!=null&&photoFile.exists()){
     scope.launch{
      try{
       message="Packet text read ho raha hai..."
       val recognized=withContext(Dispatchers.IO){
        val inputImage=InputImage.fromFilePath(context,Uri.fromFile(photoFile))
        val latinRecognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val devanagariRecognizer=TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        try{
         val latinText=runCatching{Tasks.await(latinRecognizer.process(inputImage)).text}.getOrDefault("")
         val devanagariText=runCatching{Tasks.await(devanagariRecognizer.process(inputImage)).text}.getOrDefault("")
         listOf(latinText,devanagariText).maxByOrNull{it.count{ch->ch.isLetterOrDigit()}}.orEmpty()
        }finally{latinRecognizer.close();devanagariRecognizer.close()}
       }.trim()
       if(recognized.isBlank()){
        message="Packet ka text clear nahi mila. Roshni badhakar photo dobara lein."
        playCounterScanBeep(false)
       }else{
        when(productScanTarget){
         "add"->{val lines=recognized.lines().map{it.trim()}.filter{it.isNotBlank()};val nameLine=lines.firstOrNull{it.any(Char::isLetter)}.orEmpty();newProductEn=nameLine.take(100).ifBlank{recognized.take(100)};newProductKeywords=listOf(newProductKeywords,recognized.replace(Regex("[\\r\\n]+")," ").take(240)).filter{it.isNotBlank()}.distinct().joinToString(", ");message="Packet text name/keywords mein fill hua. Weight (250g/500g) ko verify karke name ya keywords mein rakhein."}
         "edit"->{val lines=recognized.lines().map{it.trim()}.filter{it.isNotBlank()};val nameLine=lines.firstOrNull{it.any(Char::isLetter)}.orEmpty();editNameEn=nameLine.take(100).ifBlank{recognized.take(100)};editKeywords=listOf(editKeywords,recognized.replace(Regex("[\\r\\n]+")," ").take(240)).filter{it.isNotBlank()}.distinct().joinToString(", ");message="Packet text existing product ke name/keywords mein fill hua. Save se pehle verify karein."}
         else->{counterProductSearch=recognized.take(160);counterMenu=true;message="Packet text aur weight ke multiple matches check karein. Sahi name/weight wala product manually select karein."}
        }
        playCounterScanBeep(true)
       }
      }catch(e:Exception){message="Packet text scan fail hua: ${e.message?:"Dobara try karein."}";playCounterScanBeep(false)}finally{photoFile.delete()}
     }
    }else if(result.resultCode==android.app.Activity.RESULT_CANCELED){counterOcrPhotoFile?.delete()}else{message="Camera se packet photo nahi mil paayi.";counterOcrPhotoFile?.delete()}
   };
  val orderReceiptPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->if(uri!=null&&orderReceiptDraft.isNotBlank()){runCatching{context.contentResolver.openOutputStream(uri)?.use{writeAdminReceiptPdf(it,orderReceiptDraft,counterReceiptLogo,orderReceiptQr,orderReceiptQrAmount)}?:throw IOException("PDF destination open nahi hua.")}.onSuccess{message="Customer order invoice PDF saved."}.onFailure{message="Invoice PDF save failed: "+(it.message?: "Retry karein.")}}};
  val counterReceiptPdfLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->if(uri!=null&&counterReceipt.isNotBlank()){runCatching{context.contentResolver.openOutputStream(uri)?.use{writeAdminReceiptPdf(it,counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount)}?:throw IOException("PDF file create nahi ho payi.")}.onSuccess{message="Counter receipt PDF saved."}.onFailure{message="PDF save failed: ${it.message?: "Please retry."}"}}};
  val counterReceiptImageLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->if(uri!=null&&counterReceipt.isNotBlank()){runCatching{val bitmap=createAdminReceiptBitmap(counterReceipt,counterReceiptLogo,counterReceiptQr,counterReceiptQrAmount);try{context.contentResolver.openOutputStream(uri)?.use{if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,it))throw IOException("Receipt image encode nahi hui.")}?:throw IOException("Image destination open nahi hua.")}finally{bitmap.recycle()}}.onSuccess{message="Counter receipt image saved."}.onFailure{message="Image save failed: ${it.message?: "Please retry."}"}}};
   var festivalRows by remember{mutableStateOf(emptyList<JSONObject>())};var festivalLoading by remember{mutableStateOf(false)};var festivalError by remember{mutableStateOf("")};var festivalEditId by remember{mutableStateOf("")};var festivalTitle by remember{mutableStateOf("")};var festivalSubtitle by remember{mutableStateOf("")};var festivalImageUrl by remember{mutableStateOf("")};var festivalStartDate by remember{mutableStateOf("")};var festivalEndDate by remember{mutableStateOf("")};var festivalSortOrder by remember{mutableStateOf("0")};var festivalActive by remember{mutableStateOf(true)};var festivalSelectedProducts by remember{mutableStateOf(setOf<String>())}
  var waRawMessage by remember{mutableStateOf("")};var waCustomerName by remember{mutableStateOf("")};var waCustomerMobile by remember{mutableStateOf("")};var waOrderType by remember{mutableStateOf("home_delivery")};var waDeliveryAddress by remember{mutableStateOf("")};var waPickupTime by remember{mutableStateOf("")};var waPaymentMethod by remember{mutableStateOf("cash")};var waCustomerNote by remember{mutableStateOf("")};var waLines by remember{mutableStateOf(emptyList<WhatsAppImportLine>())};var waStatus by remember{mutableStateOf("")};var waSlotsEnabled by remember{mutableStateOf(false)};var waSlots by remember{mutableStateOf(emptyList<StoreDeliverySlot>())};var waSelectedSlotId by remember{mutableStateOf("")};var waSlotsLoading by remember{mutableStateOf(false)};var waSlotMenu by remember{mutableStateOf(false)};var waProductMenuIndex by remember{mutableStateOf<Int?>(null)};var waOptionMenuIndex by remember{mutableStateOf<Int?>(null)};val waPriceOptions=remember{mutableStateMapOf<String,List<JSONObject>>()};val waCustomWeightEnabled=remember{mutableStateMapOf<String,Boolean>()}
var bulkCategoryId by remember{mutableStateOf("")};var bulkCategoryMenu by remember{mutableStateOf(false)};val bulkPriceDrafts=remember{mutableStateMapOf<String,String>()};val bulkStockDrafts=remember{mutableStateMapOf<String,String>()};val bulkAvailabilityDrafts=remember{mutableStateMapOf<String,Boolean>()};var bulkSaving by remember{mutableStateOf(false)};var showAddCategory by remember{mutableStateOf(false)};var editingCategory by remember{mutableStateOf<JSONObject?>(null)};var categoryDescriptionDraft by remember{mutableStateOf("")};var categoryDescriptionEnDraft by remember{mutableStateOf("")};var newCategoryDescriptionHi by remember{mutableStateOf("")};var newCategoryDescriptionEn by remember{mutableStateOf("")};var categoryImageDraft by remember{mutableStateOf("")};var categoryParentDraft by remember{mutableStateOf("")};var newCategoryEn by remember{mutableStateOf("")};var newCategoryHi by remember{mutableStateOf("")};var newCategorySlug by remember{mutableStateOf("")};var newCategoryParentId by remember{mutableStateOf("")};var newCategoryParentMenu by remember{mutableStateOf(false)};var categoryParentMenu by remember{mutableStateOf(false)};var showAddProduct by remember{mutableStateOf(false)};var newProductUnitMenu by remember{mutableStateOf(false)};var newProductHi by remember{mutableStateOf("")};var newProductSlug by remember{mutableStateOf("")};var newProductPrice by remember{mutableStateOf("")};var newProductStock by remember{mutableStateOf("0")};var newProductSku by remember{mutableStateOf("")};var newProductPurchaseCost by remember{mutableStateOf("")};var newProductExpiry by remember{mutableStateOf("")};var newProductUnit by remember{mutableStateOf("piece")};var newProductDesc by remember{mutableStateOf("")};var newProductDescEn by remember{mutableStateOf("")};var newProductImage by remember{mutableStateOf("")};var newProductCategoryId by remember{mutableStateOf("")};var newProductCategoryMenu by remember{mutableStateOf(false)};var editBanner by remember{mutableStateOf<JSONObject?>(null)};var editBannerTitle by remember{mutableStateOf("")};var editBannerSubtitle by remember{mutableStateOf("")};var editBannerImage by remember{mutableStateOf("")};var editBannerMobileImage by remember{mutableStateOf("")};var editBannerLink by remember{mutableStateOf("")};var editBannerPlacement by remember{mutableStateOf("home_hero")};var editBannerSort by remember{mutableStateOf("0")};var showAddBanner by remember{mutableStateOf(false)};var newBannerTitle by remember{mutableStateOf("")};var newBannerSubtitle by remember{mutableStateOf("")};var newBannerImage by remember{mutableStateOf("")};var newBannerMobileImage by remember{mutableStateOf("")};var newBannerLink by remember{mutableStateOf("")};var newBannerPlacement by remember{mutableStateOf("home_hero")};var newBannerSort by remember{mutableStateOf("0")};var showAddOffer by remember{mutableStateOf(false)};var newOfferTitle by remember{mutableStateOf("")};var newOfferDescription by remember{mutableStateOf("")};var newOfferMinimum by remember{mutableStateOf("500")};var newOfferRewardPrice by remember{mutableStateOf("0")};var newOfferKind by remember{mutableStateOf("discounted_product")};var newOfferProductId by remember{mutableStateOf("")};var newOfferFirstOrderOnly by remember{mutableStateOf(false)};var newOfferCode by remember{mutableStateOf("")};var newOfferStartsAt by remember{mutableStateOf("")};var newOfferEndsAt by remember{mutableStateOf("")};var offerProductMenu by remember{mutableStateOf(false)};var shopControl by remember{mutableStateOf(JSONObject())};var shopLatitude by remember{mutableStateOf("25.777084")};var shopLongitude by remember{mutableStateOf("73.318581")};var deliverySettings by remember{mutableStateOf(JSONObject())};var paymentSettings by remember{mutableStateOf(JSONObject())};var themePrimary by remember{mutableStateOf("#173d32")};var themeAccent by remember{mutableStateOf("#c9a96e")};var themeBackground by remember{mutableStateOf("#f5f3ed")};var themeMode by remember{mutableStateOf("light")};var themePattern by remember{mutableStateOf("plain")};var themeCard by remember{mutableStateOf("rounded")};var themeButton by remember{mutableStateOf("rounded")};var themeFont by remember{mutableStateOf("Arial")};var headerTagline by remember{mutableStateOf("EVERYDAY ESSENTIALS · TRUSTED SHOPPING")};var headerTaglineEnabled by remember{mutableStateOf(true)};var headerNote by remember{mutableStateOf("Aapki apni neighbourhood store")};var headerNoteEnabled by remember{mutableStateOf(true)};var homeIntroEyebrow by remember{mutableStateOf("YOUR NEIGHBOURHOOD STORE")};var homeIntroTitle by remember{mutableStateOf("Roz ki zaroorat, ab aasaan shopping.")};var homeIntroDescription by remember{mutableStateOf("Quality groceries, daily essentials aur bharosemand shopping — sab ek jagah.")};var homeIntroEnabled by remember{mutableStateOf(true)};var shopOpen by remember{mutableStateOf(true)};var deliveryOrdersEnabled by remember{mutableStateOf(true)};var pickupOrdersEnabled by remember{mutableStateOf(true)};var scheduleEnabled by remember{mutableStateOf(false)};var busyMode by remember{mutableStateOf(false)};var openingTime by remember{mutableStateOf("09:00")};var closingTime by remember{mutableStateOf("21:00")};var extraPrep by remember{mutableStateOf("0")};var customerNotice by remember{mutableStateOf("")};var closedMessage by remember{mutableStateOf("")};var pauseUntil by remember{mutableStateOf("")};var holidayStart by remember{mutableStateOf("")};var holidayEnd by remember{mutableStateOf("")};var lowStockThreshold by remember{mutableStateOf("5")};var restockRequests by remember{mutableStateOf(JSONArray())};var restockRequestsLoading by remember{mutableStateOf(false)};var restockRequestsError by remember{mutableStateOf("")};var deliveryEnabled by remember{mutableStateOf(true)};var deliveryCharge by remember{mutableStateOf("20")};var freeDeliveryMinimum by remember{mutableStateOf("800")};var minimumDeliveryOrder by remember{mutableStateOf("")};var upiEnabled by remember{mutableStateOf(true)};var upiId by remember{mutableStateOf("")};var payeeName by remember{mutableStateOf("Yaseen Kirana Store")}
 val money=remember{NumberFormat.getCurrencyInstance(Locale("en","IN")).apply{maximumFractionDigits=2}}
 var lastBackPressedAt by remember{mutableLongStateOf(0L)}
 BackHandler(enabled=true){if(tab!="Dashboard"){tab="Dashboard";lastBackPressedAt=0L}else{val now=System.currentTimeMillis();if(now-lastBackPressedAt<2000L){(context as? FragmentActivity)?.finish()}else{lastBackPressedAt=now;android.widget.Toast.makeText(context,"Exit ke liye dobara Back dabayein",android.widget.Toast.LENGTH_SHORT).show()}}}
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
   if(loaded[0].isSuccess){val latestOrders=(0 until data(0).length()).mapNotNull{data(0).optJSONObject(it)};if(latestOrders.size!=orders.size||latestOrders.indices.any{latestOrders[it].toString()!=orders[it].toString()})orders=latestOrders}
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


 LaunchedEffect(tab,session?.accessToken,khataState.khataAdminRefresh){
  val ss=session
  if(tab=="Khata Management"&&ss!=null){
   khataState.khataAdminLoading=true
   try{
    val data=withContext(Dispatchers.IO){api.customerKhata("admin-list",JSONObject(),ss)}
    val balances=withContext(Dispatchers.IO){api.adminDebtorBalances(ss)}
    khataState.khataAdminData=data
    khataState.khataAdminBalances=(0 until balances.length()).mapNotNull{balances.optJSONObject(it)}
    khataState.khataAdminMessage="Khata records updated."
   }catch(e:Exception){khataState.khataAdminMessage=e.message?:"Khata records load nahi hue."}
   finally{khataState.khataAdminLoading=false}
  }
 }
 val activeDataFailures=when(tab){
  "Dashboard"->failedAdminSections.intersect(setOf("Orders","Products","Complaints","Counter history"))
  "Orders","Customers"->failedAdminSections.intersect(setOf("Orders"))
  "Customer Accounts"->emptySet()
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
 fun toggleAdminFlag(table:String,row:JSONObject,field:String){val s=session?:return;val actionKey="flag:"+table+":"+row.optString("id")+":"+field;if(adminActionInFlight[actionKey]==true)return;adminActionInFlight[actionKey]=true;message="Saving…";scope.launch{try{withContext(Dispatchers.IO){api.adminPatch(table,row.optString("id"),JSONObject().put(field,!row.optBoolean(field)),s)};message="Saved.";loadAll(s)}catch(e:Exception){message=e.message?: "Update failed"}finally{adminActionInFlight.remove(actionKey)}}}
 fun moveCategory(row:JSONObject,direction:Int){
  val ss=session?:return
  val actionKey="category-order"
  if(adminActionInFlight[actionKey]==true)return
  val sorted=categories.sortedBy{it.optInt("sort_order")};val index=sorted.indexOfFirst{it.optString("id")==row.optString("id")};val target=index+direction;if(index<0||target !in sorted.indices)return;val other=sorted[target]
  adminActionInFlight[actionKey]=true;message="Saving category order…"
  scope.launch{try{withContext(Dispatchers.IO){api.adminPatch("store_categories",row.optString("id"),JSONObject().put("sort_order",other.optInt("sort_order")),ss);api.adminPatch("store_categories",other.optString("id"),JSONObject().put("sort_order",row.optInt("sort_order")),ss)};loadAll(ss)}catch(e:Exception){message=e.message?: "Category order update failed"}finally{adminActionInFlight.remove(actionKey)}}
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
   val updatedOrder=JSONObject(order.toString()).put("order_status",status)
   selectedOrder?.takeIf{it.optString("id")==id}?.let{selectedOrder=updatedOrder}
   if(status=="out_for_delivery"&&order.optString("order_type")=="home_delivery"){selectedOrder=updatedOrder;otp="";val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;if(fine||coarse){val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager;val enabled=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).any{runCatching{lm.isProviderEnabled(it)}.getOrDefault(false)};if(enabled)trackingOrderId=id else{trackingOrderId=null;awaitingDeliveryGpsOrderId=id;message="Phone Location on karein; wapas aate hi delivery sharing automatically start ho jayegi.";runCatching{context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}}}else{pendingDeliveryLocationOrderId=id;deliveryLocationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))}}else{selectedOrder=null;otp=""}
   val notified=notifyCustomerForStatus(id,status,s)
   if(status!="out_for_delivery"||order.optString("order_type")!="home_delivery")message=if(shouldNotifyCustomerForStatus(status)&&!notified) "Order #${order.optString("order_number")} updated, but customer notification could not be sent." else "Order #${order.optString("order_number")} updated: $status"
   else if(shouldNotifyCustomerForStatus(status)&&!notified)message="Order #${order.optString("order_number")} updated, but customer notification could not be sent."
   loadAll(s)
  }catch(e:Exception){message=e.message?: "Order update nahi hua"}finally{busy=false}}
 }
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
    val tokenSaved=withContext(Dispatchers.IO){securePrefs.edit().putString("refresh_token",restored.refreshToken).commit()};if(!tokenSaved)throw IOException("Rotated admin refresh token secure storage mein save nahi hua. Login dobara karein.")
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
     Button(enabled=secureSessionPrefs!=null&&!busy&&email.isNotBlank()&&password.isNotBlank(),onClick={busy=true;scope.launch{try{val s=withContext(Dispatchers.IO){api.signIn(email.trim(),password)};val tokenSaved=withContext(Dispatchers.IO){secureSessionPrefs?.edit()?.putString("refresh_token",s.refreshToken)?.commit()==true};if(!tokenSaved)throw IOException("Admin refresh token secure storage mein save nahi hua. Login dobara try karein.");session=s;FirebaseMessaging.getInstance().token.addOnSuccessListener{t->scope.launch{runCatching{withContext(Dispatchers.IO){api.registerFcmToken(t,role="admin",session=s)}}}};loadAll(s)}catch(e:Exception){message=e.message?: "Login failed"}finally{busy=false}}},modifier=Modifier.fillMaxWidth().padding(top=8.dp)){Text(if(busy)"Please wait..." else "Secure Login")}
     Text(message,Modifier.padding(top=4.dp),color=if(message=="Authorized admin account se login karein.")MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
     if(canRetrySessionRestore)TextButton(onClick={sessionRestoring=true;sessionRestoreAttempt++},enabled=!busy){Text("Retry saved admin login")}
    }
   }
  }
 }else{
  Scaffold(modifier=Modifier.fillMaxSize(),topBar={TopAppBar(modifier=Modifier.border(1.dp,MaterialTheme.colorScheme.outlineVariant.copy(alpha=0.8f),RoundedCornerShape(bottomStart=16.dp,bottomEnd=16.dp)),colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=0.98f),titleContentColor=MaterialTheme.colorScheme.onSurface,actionIconContentColor=MaterialTheme.colorScheme.primary),title={Column{Text("Yaseen Kirana Store",fontWeight=FontWeight.Bold);Text("ADMIN CONTROL PANEL",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)}},actions={TextButton(onClick={loadAll(session!!)},enabled=!adminDataLoading){Text(if(adminDataLoading)"Loading…" else "Refresh")};TextButton(onClick={secureSessionPrefs?.edit()?.clear()?.apply();session=null;password="";passwordVisible=false}){Text("Logout")}})},bottomBar={NavigationBar(modifier=Modifier.border(1.dp,MaterialTheme.colorScheme.outlineVariant.copy(alpha=0.85f),RoundedCornerShape(topStart=18.dp,topEnd=18.dp)),containerColor=MaterialTheme.colorScheme.surface.copy(alpha=0.98f),tonalElevation=10.dp){adminTabs.take(5).forEach{t->NavigationBarItem(selected=tab==t,onClick={tab=t;if(t=="Products")session?.let{refreshAdminProducts(it)}},colors=NavigationBarItemDefaults.colors(selectedIconColor=MaterialTheme.colorScheme.primary,selectedTextColor=MaterialTheme.colorScheme.primary,indicatorColor=MaterialTheme.colorScheme.primary.copy(alpha=0.12f),unselectedIconColor=MaterialTheme.colorScheme.onSurfaceVariant,unselectedTextColor=MaterialTheme.colorScheme.onSurfaceVariant),icon={Text(when(t){"Dashboard"->"⌂";"Orders"->"▣";"Products"->"▤";"Categories"->"▦";else->"★"})},label={Text(t)})}}}){pad->
   Column(Modifier.fillMaxSize().padding(pad)){
    if(adminDataLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
    LazyRow(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),contentPadding=PaddingValues(horizontal=2.dp)){items(adminTabs.drop(5),key={it}){t->FilterChip(selected=tab==t,onClick={tab=t;if(t=="Inventory"||t=="Counter")session?.let{refreshAdminProducts(it)}},label={Text(t)})}}
    OutlinedTextField(value=adminQuickSearch,onValueChange={adminQuickSearch=it},modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),singleLine=true,leadingIcon={Text("⌕")},trailingIcon={if(adminQuickSearch.isNotBlank())TextButton(onClick={adminQuickSearch=""}){Text("Clear")}},placeholder={Text("Search Admin features: Orders, Khata, Stock, Bill Scan…")},label={Text("Quick feature search")})
    if(adminQuickSearch.isNotBlank()){val matches=adminTabs.drop(1).filter{adminQuickSearchMatches(it,adminQuickSearch)};LazyRow(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){items(matches,key={it}){dest->AssistChip(onClick={tab=dest;adminQuickSearch="";if(dest=="Inventory"||dest=="Counter")session?.let{refreshAdminProducts(it)}},label={Text(dest)})}}}
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=2.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
     AnimatedContent(targetState=if(activeDataFailures.isNotEmpty()) "$tab data adhura hai: ${activeDataFailures.joinToString()}. Retry karein." else message,label="admin-action-feedback"){feedback->Text(feedback,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=if(activeDataFailures.isNotEmpty())MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,maxLines=2)}
     if(activeDataFailures.isNotEmpty()||loadFailed)TextButton(onClick={loadAll(session!!)},enabled=!adminDataLoading){Text(if(adminDataLoading)"Loading…" else "Retry $tab")}
    }
    Box(Modifier.weight(1f).fillMaxWidth()){
    AnimatedContent(targetState = tab, transitionSpec = { if (storeMotion.reducedMotion) fadeIn(animationSpec = tween(0)) togetherWith fadeOut(animationSpec = tween(0)) else (slideInHorizontally(initialOffsetX = { it / 7 }, animationSpec = tween(storeMotion.entranceDurationMs)) + fadeIn(animationSpec = tween(storeMotion.entranceDurationMs))) togetherWith (slideOutHorizontally(targetOffsetX = { -it / 10 }, animationSpec = tween((storeMotion.entranceDurationMs * 3 / 4).coerceAtLeast(1))) + fadeOut(animationSpec = tween((storeMotion.entranceDurationMs * 3 / 4).coerceAtLeast(1)))) }, label = "admin-main-screen-transition") { currentTab ->
     when(currentTab){
     "Dashboard"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
      item{StoreGlassSurface(modifier=Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("YASEEN KIRANA STORE",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);Text("Store overview",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("Live snapshot from the latest loaded store data.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onPrimaryContainer)}}}
      item{Column(verticalArrangement=Arrangement.spacedBy(10.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("My Widgets",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("${selectedAdminWidgets.size} shortcuts • Customize your dashboard",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};Button(onClick={showAddAdminWidgets=true}){Text("+ Add Widgets")}}
       if(selectedAdminWidgets.isEmpty())AdminEmptyState("No widgets selected","Add Widgets par tap karke favourite Admin shortcuts chunein.","▦")
       selectedAdminWidgets.chunked(2).forEach{pair->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){pair.forEach{widget->val metric=when(widget){"Orders"->"${orders.size} orders";"Counter"->"${counterSales.size} bills";"Inventory"->"${products.count{it.optDouble("stock_qty",0.0)<=(lowStockThreshold.toDoubleOrNull()?:5.0)}} low stock";"Products"->"${products.size} products";"Categories"->"${categories.size} categories";"Complaints"->"${complaints.size} complaints";"Feedback"->"${customerFeedback.size} messages";"Reviews"->"${reviews.size} reviews";"Khata Management"->"Manage balances";"Reports"->"View sales";"Supplier Khata"->"Scan / manage bills";else->"Open feature"};AdminDashboardActionSurface(Modifier.weight(1f).heightIn(min=86.dp).animateContentSize(),onClick={tab=widget;if(widget=="Inventory"||widget=="Counter"||widget=="Products")session?.let{refreshAdminProducts(it)}}){Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(when(widget){"Orders"->"📦";"Counter"->"🧾";"Inventory"->"📊";"Khata Management"->"📒";"Reports"->"📈";"Supplier Khata"->"🧾";"Products"->"🛍️";"Categories"->"🗂️";"Delivery"->"🚚";"Offers"->"🎁";"Notifications"->"🔔";"Feedback"->"💭";"Reviews"->"⭐";else->"▦"},style=MaterialTheme.typography.headlineSmall);Text(widget,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall);Text(metric,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)}}};if(pair.size==1)Spacer(Modifier.weight(1f))}}
      }}
      if(showAddAdminWidgets){item{AlertDialog(onDismissRequest={showAddAdminWidgets=false},title={Text("Customize My Widgets",fontWeight=FontWeight.Bold)},text={Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)){
 Text("Select shortcuts. Arrows se order badlein. Remove karne se original feature delete nahi hoga.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
 adminTabs.drop(1).forEach{feature->
  val selected=feature in selectedAdminWidgets
  val index=selectedAdminWidgets.indexOf(feature)
  Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
   Checkbox(checked=selected,onCheckedChange={checked->
    selectedAdminWidgets=if(checked)selectedAdminWidgets+feature else selectedAdminWidgets-feature
    adminWidgetPrefs.edit().putString("selected_widgets",selectedAdminWidgets.joinToString("|")).apply()
   })
   Text(feature,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
   if(selected){
    TextButton(onClick={if(index>0){
     val moved=selectedAdminWidgets.toMutableList();val value=moved.removeAt(index);moved.add(index-1,value);selectedAdminWidgets=moved
     adminWidgetPrefs.edit().putString("selected_widgets",moved.joinToString("|")).apply()
    }},enabled=index>0){Text("↑")}
    TextButton(onClick={if(index<selectedAdminWidgets.lastIndex){
     val moved=selectedAdminWidgets.toMutableList();val value=moved.removeAt(index);moved.add(index+1,value);selectedAdminWidgets=moved
     adminWidgetPrefs.edit().putString("selected_widgets",moved.joinToString("|")).apply()
    }},enabled=index<selectedAdminWidgets.lastIndex){Text("↓")}
   }
  }
 }
}},confirmButton={TextButton(onClick={showAddAdminWidgets=false}){Text("Done")}},dismissButton={TextButton(onClick={selectedAdminWidgets=defaultAdminWidgets;adminWidgetPrefs.edit().putString("selected_widgets",defaultAdminWidgets.joinToString("|")).apply()}){Text("Reset default")}})}}

      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Orders"}){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Total Orders",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=orders.size,label="dashboard-orders-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}};AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Products"}){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Products",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=products.size,label="dashboard-products-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Orders";orderStatusFilter="new"}){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Pending Orders",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=orders.count{it.optString("order_status") in listOf("new","accepted","processing")},label="dashboard-pending-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}};AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Complaints"}){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Complaints",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=complaints.size,label="dashboard-complaints-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}}
      item { AdminBusinessSnapshot(orders=orders,counterSales=counterSales,money=money) }
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Categories"}){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Categories",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=categories.size,label="dashboard-categories-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}};AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Inventory"}){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Low Stock",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);AnimatedContent(targetState=products.count{it.optDouble("stock_qty",0.0)<=(lowStockThreshold.toDoubleOrNull()?:5.0)},label="dashboard-low-stock-count"){count->Text(count.toString(),style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}}
       item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Counter"}){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Offline Billing",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);Text("Open →",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}};AdminDashboardActionSurface(Modifier.weight(1f).animateContentSize(),onClick={tab="Reports"}){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Sales Report",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.secondary);Text("Open →",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)}}}}
      item{Text("Order status",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){listOf("new","accepted","processing","out_for_delivery","completed","cancelled").forEach{st->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(st.replace('_',' ').replaceFirstChar{it.uppercase()});AnimatedContent(targetState=orders.count{it.optString("order_status")==st},label="dashboard-status-$st"){count->Text(count.toString(),fontWeight=FontWeight.Bold)}}}}}
      item{Text("Quick access",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{val filteredAdminTabs=adminTabs.drop(1).filter{adminQuickSearchMatches(it,adminQuickSearch)};Column(verticalArrangement=Arrangement.spacedBy(8.dp)){if(filteredAdminTabs.isEmpty())AdminEmptyState("No matching Admin feature","Feature ka naam chhota ya doosre keyword se search karein, jaise Stock, Bill Scan ya Khata.","⌕");filteredAdminTabs.chunked(2).forEach{pair->Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){pair.forEach{dest->AnimatedVisibility(visible=true,enter=fadeIn()+slideInVertically(initialOffsetY={it/5}),modifier=Modifier.weight(1f)){AdminDashboardActionSurface(modifier=Modifier.fillMaxWidth().heightIn(min=78.dp).animateContentSize(),onClick={tab=dest;if(dest=="Inventory"||dest=="Counter")session?.let{refreshAdminProducts(it)}}){Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(when(dest){"Orders"->"📦";"Customers"->"👥";"Products"->"🛍️";"Categories"->"🗂️";"Banners"->"🖼️";"Offers"->"🎁";"Festivals"->"🎉";"WhatsApp Import"->"💬";"Delivery"->"🚚";"Counter"->"🧾";"Inventory"->"📊";"Reports"->"📈";"Cashbook"->"📒";"Supplier Khata"->"📷";"Khata Management"->"📒";"Complaints"->"📝";"Reviews"->"⭐";"Feedback"->"💭";"Notifications"->"🔔";else->"⚙️"},style=MaterialTheme.typography.headlineSmall);Text(dest,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall);Text("Open feature  →",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)}}}};if(pair.size==1)Spacer(Modifier.weight(1f))}}}}
     }
     "Customers"->{
      val customerGroups=orders.filter{it.optString("customer_mobile").isNotBlank()}.groupBy{it.optString("customer_mobile")}.entries.filter{entry->
       customerSearch.isBlank()||entry.key.contains(customerSearch,true)||entry.value.any{it.optString("customer_name").contains(customerSearch,true)}
      }.sortedByDescending{entry->entry.value.maxOfOrNull{it.optString("created_at")}?: ""}
      LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
       item{Text("Customer Directory",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Order records se unique customers aur unki purchase history.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
       item{OutlinedTextField(customerSearch,{customerSearch=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search customer name or mobile")})}
       item{Text("${customerGroups.size} customers found",style=MaterialTheme.typography.labelMedium)}
       items(customerGroups,key={it.key}){entry->
        val customerOrders=entry.value.sortedByDescending{it.optString("created_at")}
        val latest=customerOrders.first()
        val totalSpend=customerOrders.sumOf{it.optDouble("total",0.0)}
        StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
         Text(latest.optString("customer_name").ifBlank{"Customer"},style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
         Text(entry.key)
         Text("${customerOrders.size} orders • Total ₹${String.format(Locale.US,"%.2f",totalSpend)}")
         Text("Latest: #${latest.optString("order_number")} • ${latest.optString("order_status").replace('_',' ')}",style=MaterialTheme.typography.bodySmall)
         TextButton(onClick={orderSearch=entry.key;orderStatusFilter="all";tab="Orders"}){Text("View customer orders")}
        }}
       }
       if(customerGroups.isEmpty())item{AdminEmptyState(if(customerSearch.isBlank())"No customer history yet" else "No matching customers",if(customerSearch.isBlank())"Customer orders aane par unki purchase history yahan dikhegi." else "Naam ya mobile spelling check karein, ya search clear karke dobara dekhein.","♙")}
      }
     }
     "Customer Accounts"->{val ss=session;if(ss==null)AdminEmptyState("Admin login required","Customer Account Center kholne ke liye Admin session zaroori hai.","🔐") else CustomerAccountsScreen(api,ss)}
     "Khata Management"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
      item{Text("Khata Management",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("Customer udhaar registrations, pending requests aur manual entries.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      val accessRows=khataState.khataAdminData.optJSONArray("access_requests")?:JSONArray()
      val pendingAccess=(0 until accessRows.length()).mapNotNull{accessRows.optJSONObject(it)}.filter{it.optString("status")=="pending"}
      item{Column(verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Customer Khata Access Requests · "+pendingAccess.size,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text("Customer ke phone se aayi request. Customer ko saamne verify karke hi us device ko approve karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
      if(pendingAccess.isEmpty())item{AdminEmptyState("No device approvals pending","Nayi customer device access request aayegi to yahan review ke liye dikhegi.","✓")}
      items(pendingAccess,key={it.optString("id")}){request->
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(request.optString("customer_name"),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Text(request.optString("customer_mobile")+" · "+request.optString("platform").uppercase()+" · "+request.optString("device_label"),style=MaterialTheme.typography.bodySmall)
        Text("Requested: "+request.optString("created_at").take(16).replace("T"," "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
         val accessKey="device-access:"+request.optString("id");val accessBusy=khataState.khataActionInFlightIds[accessKey]==true
         Button(enabled=!accessBusy,onClick={if(khataState.khataActionInFlightIds[accessKey]!=true){khataState.khataActionInFlightIds[accessKey]=true;scope.launch{try{val ss=session?:return@launch;val result=withContext(Dispatchers.IO){api.customerKhata("admin-review-access",JSONObject().put("request_id",request.optString("id")).put("decision","approve"),ss)};if(!result.optBoolean("ok"))throw IOException(result.optString("error","Access approval fail hui."));khataState.khataAdminMessage="Customer device approve ho gaya.";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Approve nahi hua."}finally{khataState.khataActionInFlightIds.remove(accessKey)}}}}){Text(if(accessBusy)"Saving…" else "Approve Device")}
         OutlinedButton(enabled=!accessBusy,onClick={if(khataState.khataActionInFlightIds[accessKey]!=true){khataState.khataActionInFlightIds[accessKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-review-access",JSONObject().put("request_id",request.optString("id")).put("decision","reject"),ss)};khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Reject nahi hua."}finally{khataState.khataActionInFlightIds.remove(accessKey)}}}}){Text(if(accessBusy)"Saving…" else "Reject")}
        }
       }}
      }
      item{
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Create Customer Khata",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Text("Admin yahan account banaye. Customer QR scan karke isi mobile aur PIN se isi account mein login karega; duplicate account nahi banega.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        OutlinedTextField(khataState.khataCreateName,{khataState.khataCreateName=it},Modifier.fillMaxWidth(),label={Text("Customer name")},singleLine=true)
        OutlinedTextField(khataState.khataCreateMobile,{khataState.khataCreateMobile=it.filter(Char::isDigit).take(10)},Modifier.fillMaxWidth(),label={Text("10-digit mobile")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true)
        OutlinedTextField(khataState.khataCreatePin,{khataState.khataCreatePin=it.filter(Char::isDigit).take(6)},Modifier.fillMaxWidth(),label={Text("Initial 6-digit PIN")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),singleLine=true)
        Button(enabled=khataState.khataCreateName.trim().length>=2&&khataState.khataCreateMobile.length==10&&khataState.khataCreatePin.length==6&&!khataState.khataAdminLoading&&!khataState.khataCreateInFlight,onClick={if(!khataState.khataCreateInFlight){khataState.khataCreateInFlight=true;scope.launch{try{val ss=session?:return@launch;val result=withContext(Dispatchers.IO){api.customerKhata("admin-create-customer",JSONObject().put("customer_name",khataState.khataCreateName.trim()).put("customer_mobile",khataState.khataCreateMobile).put("pin",khataState.khataCreatePin),ss)};if(!result.optBoolean("ok"))throw IOException(result.optString("error","Is mobile ka account pehle se maujood hai."));khataState.khataCreateName="";khataState.khataCreateMobile="";khataState.khataCreatePin="";khataState.khataAdminMessage="Customer Khata create aur approve ho gaya. Customer isi mobile + PIN se login karega.";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Customer Khata create nahi hua."}finally{khataState.khataCreateInFlight=false}}}},modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataCreateInFlight)"Creating Khata…" else "Create Approved Khata")}
       }}
      }
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Pending registrations",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);TextButton(enabled=!khataState.khataAdminLoading,onClick={khataState.khataAdminRefresh++}){Text("Refresh")}}}
      val customers=khataState.khataAdminData.optJSONArray("customers")?:JSONArray()
      val pendingCustomers=(0 until customers.length()).mapNotNull{customers.optJSONObject(it)}.filter{it.optString("status")=="pending"}
      if(pendingCustomers.isEmpty())item{AdminEmptyState("No registrations pending","Nayi Khata registration request aane par yahan approve ya reject kar sakte hain.","✓")}
      items(pendingCustomers,key={it.optString("id")}){customer->
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(customer.optString("customer_name"),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text(customer.optString("customer_mobile"),style=MaterialTheme.typography.bodyMedium);Text("Identity dukaan par confirm karne ke baad approve karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){val reviewKey="registration:"+customer.optString("id");val reviewBusy=khataState.khataActionInFlightIds[reviewKey]==true;Button(enabled=!reviewBusy,onClick={if(khataState.khataActionInFlightIds[reviewKey]!=true){khataState.khataActionInFlightIds[reviewKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-customer-status",JSONObject().put("customer_id",customer.optString("id")).put("status","approved"),ss)};khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Approve nahi hua."}finally{khataState.khataActionInFlightIds.remove(reviewKey)}}}}){Text(if(reviewBusy)"Saving…" else "Approve")};OutlinedButton(enabled=!reviewBusy,onClick={if(khataState.khataActionInFlightIds[reviewKey]!=true){khataState.khataActionInFlightIds[reviewKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-customer-status",JSONObject().put("customer_id",customer.optString("id")).put("status","rejected"),ss)};khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Reject nahi hua."}finally{khataState.khataActionInFlightIds.remove(reviewKey)}}}}){Text(if(reviewBusy)"Saving…" else "Reject")}}
       }}
      }
      item{Text("Pending udhaar requests",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      val requests=khataState.khataAdminData.optJSONArray("requests")?:JSONArray()
      val pendingRequests=(0 until requests.length()).mapNotNull{requests.optJSONObject(it)}.filter{it.optString("status")=="pending"}
      if(pendingRequests.isEmpty())item{AdminEmptyState("No udhaar requests pending","Customer ki nayi udhaar request aayegi to amount aur details yahan review ke liye milengi.","₹")}
      items(pendingRequests,key={it.optString("id")}){request->
       val customer=request.optJSONObject("customer")?:JSONObject()
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(customer.optString("customer_name","Customer")+" · ₹"+String.format(Locale.US,"%.2f",request.optDouble("amount")),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Text(customer.optString("customer_mobile")+" · "+request.optString("description"),style=MaterialTheme.typography.bodySmall)
        Text(request.optString("created_at").take(16).replace("T"," "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){val requestKey="udhaar-request:"+request.optString("id");val requestBusy=khataState.khataActionInFlightIds[requestKey]==true;Button(enabled=!requestBusy,onClick={if(khataState.khataActionInFlightIds[requestKey]!=true){khataState.khataActionInFlightIds[requestKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-review-request",JSONObject().put("request_id",request.optString("id")).put("decision","approve"),ss)};khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Request approve nahi hui."}finally{khataState.khataActionInFlightIds.remove(requestKey)}}}}){Text(if(requestBusy)"Saving…" else "Approve + Add")};OutlinedButton(enabled=!requestBusy,onClick={if(khataState.khataActionInFlightIds[requestKey]!=true){khataState.khataActionInFlightIds[requestKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-review-request",JSONObject().put("request_id",request.optString("id")).put("decision","reject"),ss)};khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Request reject nahi hui."}finally{khataState.khataActionInFlightIds.remove(requestKey)}}}}){Text(if(requestBusy)"Saving…" else "Reject")}}
       }}
      }
      item{Column(verticalArrangement=Arrangement.spacedBy(7.dp)){Text("Registered Khata Customers · PIN Recovery",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text("${(0 until customers.length()).count{customers.optJSONObject(it)?.optString("status")=="approved"}} approved customers • Search se seedha customer par jaayein",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);OutlinedTextField(khataState.khataApprovedSearch,{khataState.khataApprovedSearch=it},Modifier.fillMaxWidth(),label={Text("Naam ya mobile se Khata search")},singleLine=true,leadingIcon={Text("⌕")});if(khataState.khataApprovedSearch.isNotBlank())TextButton(onClick={khataState.khataApprovedSearch=""}){Text("Clear search")}}}
      val approvedCustomers=(0 until customers.length()).mapNotNull{customers.optJSONObject(it)}.filter{it.optString("status")=="approved"}.filter{customer->val query=khataState.khataApprovedSearch.trim();query.isBlank()||customer.optString("customer_name").contains(query,true)||customer.optString("customer_mobile").contains(query,true)}.sortedBy{it.optString("customer_name").lowercase(Locale.ROOT)}
      if(approvedCustomers.isEmpty())item{AdminEmptyState("No approved Khata customers","Customer ko approve ya create karne ke baad PIN recovery aur reminder controls yahan dikhenge.","♙")}
      items(approvedCustomers,key={it.optString("id")}){customer->
       val customerId=customer.optString("id")
       val pinValue=khataState.khataResetPins[customerId].orEmpty()
       val customerMobile=customer.optString("customer_mobile")
       val customerBalance=khataState.khataAdminBalances.firstOrNull{it.optString("customer_mobile")==customerMobile}?.optDouble("balance",0.0)?:0.0
       val limitText=khataState.khataLimitInputs[customerId]?:customer.optString("credit_limit","200").ifBlank{"200"}
       val reminderTime=khataState.khataReminderTimes[customerId]?:customer.optString("reminder_time","19:00").take(5)
       val reminderOn=khataState.khataReminderEnabled[customerId]?:customer.optBoolean("reminder_enabled",true)
       val creditLimit=customer.optDouble("credit_limit",200.0)
       val lastReminderSent=customer.optString("last_reminder_sent_at")
       val todayReminderDate=java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US).apply{timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata")}.format(java.util.Date())
       val reminderSentToday=lastReminderSent.startsWith(todayReminderDate)
       val reminderPhone=customerMobile.filter(Char::isDigit).let{if(it.length==10)"91"+it else it}
       val reminderText=if(customerBalance>=creditLimit) "Namaste "+customer.optString("customer_name")+" ji, Yaseen Kirana Store ke hisaab se aapka ₹"+String.format(Locale.US,"%.2f",customerBalance)+" udhaar baki hai aur aapki ₹"+String.format(Locale.US,"%.2f",creditLimit)+" ki limit poori ho gayi hai. Kripya pehle purana balance jama karein, uske baad naya udhaar mil sakega. Dhanyavaad." else "Namaste "+customer.optString("customer_name")+" ji, Yaseen Kirana Store ke hisaab se aapka ₹"+String.format(Locale.US,"%.2f",customerBalance)+" udhaar baki hai. Kripya suvidha anusar payment jama karein. Dhanyavaad."
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
         Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(customer.optString("customer_name"),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium);Text(customer.optString("customer_mobile"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
         Surface(shape=RoundedCornerShape(50),color=MaterialTheme.colorScheme.primaryContainer){Text("APPROVED",Modifier.padding(horizontal=9.dp,vertical=5.dp),style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onPrimaryContainer)}
        }
        Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp),color=MaterialTheme.colorScheme.secondaryContainer){
         Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
          Column(verticalArrangement=Arrangement.spacedBy(2.dp)){Text("OUTSTANDING",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSecondaryContainer);Text("₹"+String.format(Locale.US,"%.2f",customerBalance),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.ExtraBold,color=MaterialTheme.colorScheme.onSecondaryContainer)}
          Column(horizontalAlignment=androidx.compose.ui.Alignment.End,verticalArrangement=Arrangement.spacedBy(2.dp)){Text("CREDIT LIMIT",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSecondaryContainer);Text("₹"+String.format(Locale.US,"%.2f",creditLimit),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onSecondaryContainer)}
         }
        }
        OutlinedTextField(limitText,{khataState.khataLimitInputs[customerId]=it.filter{ch->ch.isDigit()||ch=='.'}.take(10)},Modifier.fillMaxWidth(),label={Text("Udhaari limit ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
        OutlinedTextField(reminderTime,{khataState.khataReminderTimes[customerId]=it.filter{ch->ch.isDigit()||ch==':'}.take(5)},Modifier.fillMaxWidth(),label={Text("WhatsApp reminder time (HH:MM IST)")},singleLine=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Reminder enabled");Switch(checked=reminderOn,onCheckedChange={khataState.khataReminderEnabled[customerId]=it})}
        Button(enabled=limitText.toDoubleOrNull()!=null&&limitText.toDoubleOrNull()!!>=0.0&&limitText.toDoubleOrNull()!!<=100000.0&&Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(reminderTime)&&!khataState.khataAdminLoading&&khataState.khataActionInFlightIds["settings:"+customerId]!=true,onClick={val actionKey="settings:"+customerId;if(khataState.khataActionInFlightIds[actionKey]!=true){khataState.khataActionInFlightIds[actionKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-update-customer-settings",JSONObject().put("customer_id",customerId).put("credit_limit",limitText.toDouble()).put("reminder_time",reminderTime).put("reminder_enabled",reminderOn),ss)};khataState.khataAdminMessage="Credit limit aur reminder settings save ho gayi.";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?: "Khata settings save nahi hui."}finally{khataState.khataActionInFlightIds.remove(actionKey)}}}},modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataActionInFlightIds["settings:"+customerId]==true)"Saving…" else "Save Limit & Reminder")}
        if(customerBalance>0.0){
         val reminderActionKey="app-reminder:"+customerId
         val reminderBusy=khataState.khataActionInFlightIds[reminderActionKey]==true
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
          Button(enabled=reminderOn,onClick={runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/"+reminderPhone+"?text="+Uri.encode(reminderText))))}.onFailure{khataState.khataAdminMessage=it.message?: "WhatsApp open nahi hua."}} ,modifier=Modifier.weight(1f)){Text("WhatsApp Reminder")}
           OutlinedButton(
            enabled=reminderOn&&!reminderSentToday&&!khataState.khataAdminLoading&&!reminderBusy,
            onClick={if(!reminderBusy){khataState.khataActionInFlightIds[reminderActionKey]=true;scope.launch{
             try{
              val ss=session?:return@launch
              val result=withContext(Dispatchers.IO){api.sendKhataReminder(customerId,ss)}
              val sent=result.optInt("sent",0)
              val failed=result.optInt("failed",0)
              val statusMessage=if(sent>0){
               "Customer APK par reminder notification bhej diya. ($sent device)"+(if(failed>0) " · $failed failed" else "")
              }else{
               result.optString("message").ifBlank{"Customer APK ka active notification device nahi mila. Reminder send nahi hua."}
              }
              khataState.khataAdminMessage=statusMessage
              if(sent>0)khataState.khataAdminRefresh++
             }catch(e:Exception){
              khataState.khataAdminMessage=e.message?: "App reminder send nahi hua."
             }finally{khataState.khataActionInFlightIds.remove(reminderActionKey)}
            }}},
            modifier=Modifier.weight(1f)
           ){Text(if(reminderBusy)"Sending…" else if(reminderSentToday)"Sent Today" else "Send App Reminder")}
         }
         if(lastReminderSent.isNotBlank())Text("Last marked sent: "+lastReminderSent.take(16).replace("T"," "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
        }
        OutlinedTextField(pinValue,{khataState.khataResetPins[customerId]=it.filter(Char::isDigit).take(6)},Modifier.fillMaxWidth(),label={Text("New 6-digit PIN")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),singleLine=true)
        Button(enabled=pinValue.length==6&&!khataState.khataAdminLoading&&khataState.khataActionInFlightIds["pin:"+customerId]!=true,onClick={val actionKey="pin:"+customerId;if(khataState.khataActionInFlightIds[actionKey]!=true){khataState.khataActionInFlightIds[actionKey]=true;scope.launch{try{val ss=session?:return@launch;withContext(Dispatchers.IO){api.customerKhata("admin-reset-pin",JSONObject().put("customer_id",customerId).put("new_pin",pinValue),ss)};khataState.khataResetPins[customerId]="";khataState.khataAdminMessage="PIN reset ho gaya. Customer ko naya PIN secure tareeke se de dein.";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"PIN reset nahi hua."}finally{khataState.khataActionInFlightIds.remove(actionKey)}}}},modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataActionInFlightIds["pin:"+customerId]==true)"Resetting…" else "Reset Customer PIN")}
       }}
      }
      item{
       val quickSelectedCustomer=approvedCustomers.firstOrNull{it.optString("customer_mobile")==khataState.khataQuickState.udharSelectedMobile.value}
       val quickMatches=approvedCustomers.filter{customer->val query=khataState.khataQuickState.udharSearch.value.trim();query.isBlank()||customer.optString("customer_name").contains(query,true)||customer.optString("customer_mobile").contains(query)}.take(6)
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
        Text("Quick Udhar Entry",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Text("Approved customer ka Khata ek baar select karein. Phir sirf amount likhkar udhaar add karein; naam aur mobile dobara nahi bharna padega.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        if(quickSelectedCustomer==null){
         OutlinedTextField(khataState.khataQuickState.udharSearch.value,{khataState.khataQuickState.udharSearch.value=it},Modifier.fillMaxWidth(),label={Text("Customer naam ya mobile search karein")},singleLine=true)
         if(quickMatches.isEmpty())AdminEmptyState("No matching Khata customer","Pehle customer ka Khata create/approve karein, ya naam/mobile search badlein.","₹")
         quickMatches.forEach{customer->
          val mobile=customer.optString("customer_mobile")
          val balance=khataState.khataAdminBalances.firstOrNull{it.optString("customer_mobile")==mobile}?.optDouble("balance",0.0)?:0.0
          Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha=0.45f)).clickable{khataState.khataQuickState.udharSelectedMobile.value=mobile;khataState.khataQuickState.udharSearch.value=customer.optString("customer_name")}.padding(11.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
           Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){Text(customer.optString("customer_name"),fontWeight=FontWeight.SemiBold);Text(mobile+" · Baaki ₹"+String.format(Locale.US,"%.2f",balance),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
           Text("Select",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
          }
         }
        }else{
         val mobile=quickSelectedCustomer.optString("customer_mobile")
         val balance=khataState.khataAdminBalances.firstOrNull{it.optString("customer_mobile")==mobile}?.optDouble("balance",0.0)?:0.0
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
          Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(quickSelectedCustomer.optString("customer_name"),fontWeight=FontWeight.Bold);Text(mobile+" · Current baaki ₹"+String.format(Locale.US,"%.2f",balance),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
          TextButton(onClick={khataState.khataQuickState.udharSelectedMobile.value="";khataState.khataQuickState.udharSearch.value=""}){Text("Change")}
         }
         Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
          listOf("10","20","50","100").forEach{amount->FilterChip(selected=khataState.khataQuickState.udharAmount.value==amount,onClick={khataState.khataQuickState.udharAmount.value=amount},label={Text("₹$amount")})}
         }
         OutlinedTextField(khataState.khataQuickState.udharAmount.value,{khataState.khataQuickState.udharAmount.value=it.filter{ch->ch.isDigit()||ch=='.'}.take(10)},Modifier.fillMaxWidth(),label={Text("Amount (₹)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
          OutlinedTextField(khataState.khataQuickState.udharDescription.value,{khataState.khataQuickState.udharDescription.value=it.take(240)},Modifier.fillMaxWidth(),label={Text("Kya samaan diya? (Optional)")},placeholder={Text("Jaise Aata 5kg, Tel 1L, Biscuit")},singleLine=true)
         TextButton(onClick={khataEntryReceiptPicker.launch("image/*")}){Text(if(khataState.khataEntryReceiptUri==null)"＋ Add bill photo (optional)" else "✓ Bill photo selected · Change")}
         Button(enabled=!khataState.khataQuickState.udharSaving.value&&!khataState.khataAdminLoading&&(khataState.khataQuickState.udharAmount.value.toDoubleOrNull()?:0.0)>0.0&&(khataState.khataQuickState.udharAmount.value.toDoubleOrNull()?:0.0)<=10000000.0,onClick={
          val amount=khataState.khataQuickState.udharAmount.value.toDoubleOrNull()?:0.0
          val customerName=quickSelectedCustomer.optString("customer_name").trim()
          val customerMobile=quickSelectedCustomer.optString("customer_mobile")
          val ss=session
          if(ss==null||customerName.length<2||customerMobile.length!=10||!amount.isFinite()||amount<=0.0||amount>10000000.0){khataState.khataAdminMessage="Customer aur valid amount check karein.";return@Button}
          scope.launch{
           khataState.khataQuickState.udharSaving.value=true
           try{
            val clientRequestId=java.util.UUID.randomUUID().toString()
            val savedEntry=withContext(Dispatchers.IO){api.adminRpc("admin_add_debtor_ledger_entry",ss,JSONObject().put("p_client_request_id",clientRequestId).put("p_customer_name",customerName).put("p_customer_mobile",customerMobile).put("p_entry_type","debit").put("p_amount",amount).put("p_description",khataState.khataQuickState.udharDescription.value.trim().ifBlank{"Quick Udhar"}))};khataState.khataEntryReceiptUri?.let{uploadKhataEntryReceipt(savedEntry.optString("id"),it,ss)};khataState.khataEntryReceiptUri=null;
            val push=runCatching{withContext(Dispatchers.IO){api.sendKhataEntryNotification(clientRequestId,ss)}}.getOrNull()
            khataState.khataAdminMessage="₹"+String.format(Locale.US,"%.2f",amount)+" "+customerName+" ke Khata mein add ho gaya."+(if((push?.optInt("sent")?:0)>0)" · FCM ne device ko accept kiya." else " · Customer FCM device abhi linked/available nahi.")
            khataState.khataQuickState.udharAmount.value=""
             khataState.khataQuickState.udharDescription.value=""
            khataState.khataAdminRefresh++
           }catch(e:Exception){khataState.khataAdminMessage=e.message?:"Quick udhaar add nahi hua."}
           finally{khataState.khataQuickState.udharSaving.value=false}
          }
         },modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataQuickState.udharSaving.value)"Adding…" else "＋ Add Udhar ₹"+(khataState.khataQuickState.udharAmount.value.toDoubleOrNull()?.let{String.format(Locale.US,"%.2f",it)}?:""))}
        }
       }}
      }
      item{
       val jamaSelectedCustomer=approvedCustomers.firstOrNull{it.optString("customer_mobile")==khataState.khataQuickState.jamaSelectedMobile.value}
       val jamaMatches=approvedCustomers.filter{customer->val query=khataState.khataQuickState.jamaSearch.value.trim();query.isBlank()||customer.optString("customer_name").contains(query,true)||customer.optString("customer_mobile").contains(query)}.take(6)
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
        Text("Quick Jama Entry",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Text("Payment milne par approved customer select karein aur sirf jama amount enter karein. Naam aur mobile dobara nahi bharna padega.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        if(jamaSelectedCustomer==null){
         OutlinedTextField(khataState.khataQuickState.jamaSearch.value,{khataState.khataQuickState.jamaSearch.value=it},Modifier.fillMaxWidth(),label={Text("Customer naam ya mobile search karein")},singleLine=true)
         if(jamaMatches.isEmpty())AdminEmptyState("No matching Khata customer","Approved customer ka naam ya mobile number search karein.","₹")
         jamaMatches.forEach{customer->
          val mobile=customer.optString("customer_mobile")
          val balance=khataState.khataAdminBalances.firstOrNull{it.optString("customer_mobile")==mobile}?.optDouble("balance",0.0)?:0.0
          Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha=0.45f)).clickable{khataState.khataQuickState.jamaSelectedMobile.value=mobile;khataState.khataQuickState.jamaSearch.value=customer.optString("customer_name")}.padding(11.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
           Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){Text(customer.optString("customer_name"),fontWeight=FontWeight.SemiBold);Text(mobile+" · Baaki ₹"+String.format(Locale.US,"%.2f",balance),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
           Text("Select",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
          }
         }
        }else{
         val mobile=jamaSelectedCustomer.optString("customer_mobile")
         val balance=khataState.khataAdminBalances.firstOrNull{it.optString("customer_mobile")==mobile}?.optDouble("balance",0.0)?:0.0
         Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
          Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(jamaSelectedCustomer.optString("customer_name"),fontWeight=FontWeight.Bold);Text(mobile+" · Current baaki ₹"+String.format(Locale.US,"%.2f",balance),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
          TextButton(onClick={khataState.khataQuickState.jamaSelectedMobile.value="";khataState.khataQuickState.jamaSearch.value=""}){Text("Change")}
         }
         Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
          listOf("10","20","50","100").forEach{amount->FilterChip(selected=khataState.khataQuickState.jamaAmount.value==amount,onClick={khataState.khataQuickState.jamaAmount.value=amount},label={Text("₹"+amount)})}
         }
         OutlinedTextField(khataState.khataQuickState.jamaAmount.value,{khataState.khataQuickState.jamaAmount.value=it.filter{ch->ch.isDigit()||ch=='.'}.take(10)},Modifier.fillMaxWidth(),label={Text("Jama amount ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
          OutlinedTextField(khataState.khataQuickState.jamaDescription.value,{khataState.khataQuickState.jamaDescription.value=it.take(240)},Modifier.fillMaxWidth(),label={Text("Payment detail (Optional)")},placeholder={Text("Jaise UPI, Cash, PhonePe, Google Pay")},singleLine=true)
         TextButton(onClick={khataEntryReceiptPicker.launch("image/*")}){Text(if(khataState.khataEntryReceiptUri==null)"＋ Add bill photo (optional)" else "✓ Bill photo selected · Change")}
         Button(enabled=!khataState.khataQuickState.jamaSaving.value&&(khataState.khataQuickState.jamaAmount.value.toDoubleOrNull()?:0.0)>0.0&&(khataState.khataQuickState.jamaAmount.value.toDoubleOrNull()?:0.0)<=10000000.0,onClick={
          val amount=khataState.khataQuickState.jamaAmount.value.toDoubleOrNull()?:0.0
          val customerName=jamaSelectedCustomer.optString("customer_name").trim()
          val customerMobile=jamaSelectedCustomer.optString("customer_mobile")
          val ss=session
          if(ss==null||customerName.length<2||customerMobile.length!=10||!amount.isFinite()||amount<=0.0||amount>10000000.0){khataState.khataAdminMessage="Customer aur valid Jama amount check karein.";return@Button}
          scope.launch{
           khataState.khataQuickState.jamaSaving.value=true
           try{
            val clientRequestId=java.util.UUID.randomUUID().toString()
            val savedEntry=withContext(Dispatchers.IO){api.adminRpc("admin_add_debtor_ledger_entry",ss,JSONObject().put("p_client_request_id",clientRequestId).put("p_customer_name",customerName).put("p_customer_mobile",customerMobile).put("p_entry_type","payment").put("p_amount",amount).put("p_description",khataState.khataQuickState.jamaDescription.value.trim().ifBlank{"Quick Jama"}))};khataState.khataEntryReceiptUri?.let{uploadKhataEntryReceipt(savedEntry.optString("id"),it,ss)};khataState.khataEntryReceiptUri=null;
            val push=runCatching{withContext(Dispatchers.IO){api.sendKhataEntryNotification(clientRequestId,ss)}}.getOrNull()
            khataState.khataAdminMessage="₹"+String.format(Locale.US,"%.2f",amount)+" "+customerName+" ke Khata mein jama ho gaya."+(if((push?.optInt("sent")?:0)>0)" · FCM ne device ko accept kiya." else " · Customer FCM device abhi linked/available nahi.")
            khataState.khataQuickState.jamaAmount.value=""
             khataState.khataQuickState.jamaDescription.value=""
            khataState.khataAdminRefresh++
           }catch(e:Exception){khataState.khataAdminMessage=e.message?:"Quick Jama save nahi hua."}
           finally{khataState.khataQuickState.jamaSaving.value=false}
          }
         },modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataQuickState.jamaSaving.value)"Saving…" else "＋ Add Jama ₹"+(khataState.khataQuickState.jamaAmount.value.toDoubleOrNull()?.let{String.format(Locale.US,"%.2f",it)}?:""))}
        }
       }}
      }
      item{Text("Manual Khata Entry",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text("Customer bhool jaye toh tum yahan se udhaar ya jama add kar sakte ho.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      item{
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedTextField(khataState.khataManualName,{khataState.khataManualName=it},Modifier.fillMaxWidth(),label={Text("Customer name")},singleLine=true)
        OutlinedTextField(khataState.khataManualMobile,{khataState.khataManualMobile=it.filter(Char::isDigit).take(10)},Modifier.fillMaxWidth(),label={Text("10-digit mobile")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=khataState.khataManualType=="debit",onClick={khataState.khataManualType="debit"},label={Text("Udhaar +")});FilterChip(selected=khataState.khataManualType=="payment",onClick={khataState.khataManualType="payment"},label={Text("Jama −")})}
        OutlinedTextField(khataState.khataManualAmount,{khataState.khataManualAmount=it.filter{ch->ch.isDigit()||ch=='.'}.take(10)},Modifier.fillMaxWidth(),label={Text("Amount ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
        OutlinedTextField(khataState.khataManualDescription,{khataState.khataManualDescription=it.take(240)},Modifier.fillMaxWidth(),label={Text("Details")},singleLine=true)
        TextButton(onClick={khataEntryReceiptPicker.launch("image/*")}){Text(if(khataState.khataEntryReceiptUri==null)"＋ Add bill photo (optional)" else "✓ Bill photo selected · Change")}
        Button(enabled=khataState.khataManualName.trim().length>=2&&khataState.khataManualMobile.length==10&&(khataState.khataManualAmount.toDoubleOrNull()?:0.0)>0.0&&!khataState.khataAdminLoading&&khataState.khataActionInFlightIds["manual-ledger"]!=true,onClick={val actionKey="manual-ledger";if(khataState.khataActionInFlightIds[actionKey]!=true){khataState.khataActionInFlightIds[actionKey]=true;scope.launch{try{val ss=session?:return@launch;val clientRequestId=java.util.UUID.randomUUID().toString();val savedEntry=withContext(Dispatchers.IO){api.adminRpc("admin_add_debtor_ledger_entry",ss,JSONObject().put("p_client_request_id",clientRequestId).put("p_customer_name",khataState.khataManualName.trim()).put("p_customer_mobile",khataState.khataManualMobile).put("p_entry_type",khataState.khataManualType).put("p_amount",khataState.khataManualAmount.toDouble()).put("p_description",khataState.khataManualDescription.ifBlank{"Shopkeeper entry"}))};khataState.khataEntryReceiptUri?.let{uploadKhataEntryReceipt(savedEntry.optString("id"),it,ss)};khataState.khataEntryReceiptUri=null;val push=runCatching{withContext(Dispatchers.IO){api.sendKhataEntryNotification(clientRequestId,ss)}}.getOrNull();khataState.khataAdminMessage="Manual Khata entry save ho gayi."+(if((push?.optInt("sent")?:0)>0)" · FCM ne device ko accept kiya." else " · Customer FCM device abhi linked/available nahi.");khataState.khataManualAmount="";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?:"Khata entry nahi hui. Save status verify karke hi dobara try karein."}finally{khataState.khataActionInFlightIds.remove(actionKey)}}}},modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataActionInFlightIds["manual-ledger"]==true)"Saving…" else "Save Khata Entry")}
       }}
      }
      item{
       val nameAccounts=khataState.khataAdminData.optJSONArray("name_accounts")?:JSONArray()
       val selectedNameAccount=(0 until nameAccounts.length()).mapNotNull{nameAccounts.optJSONObject(it)}.firstOrNull{it.optString("id")==khataState.khataNameAccountSelectedId}
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
        Text("Name-only Khata · Mobile number nahi hai",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Text("Bina mobile phone wale customer ka account sirf naam se banayein. Har account ka alag ID rahega; same naam hone par bhi hisaab mix nahi hoga.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        OutlinedTextField(khataState.khataNameAccountName,{khataState.khataNameAccountName=it.take(120)},Modifier.fillMaxWidth(),label={Text("Customer name")},singleLine=true)
        Button(enabled=khataState.khataNameAccountName.trim().length>=2&&!khataState.khataAdminLoading&&khataState.khataActionInFlightIds["create-name-account"]!=true,onClick={val actionKey="create-name-account";if(khataState.khataActionInFlightIds[actionKey]!=true){khataState.khataActionInFlightIds[actionKey]=true;scope.launch{try{val ss=session?:return@launch;val result=withContext(Dispatchers.IO){api.customerKhata("admin-create-name-account",JSONObject().put("customer_name",khataState.khataNameAccountName.trim()),ss)};if(!result.optBoolean("ok"))throw IOException(result.optString("error","Name-only Khata create nahi hua."));khataState.khataNameAccountSelectedId=result.optJSONObject("account")?.optString("id").orEmpty();khataState.khataNameAccountName="";khataState.khataAdminMessage="Name-only Khata create ho gaya.";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?: "Name-only Khata create nahi hua."}finally{khataState.khataActionInFlightIds.remove(actionKey)}}}},modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataActionInFlightIds["create-name-account"]==true)"Creating…" else "＋ Create Name-only Khata")}
        Text("Existing Name-only Accounts · ${nameAccounts.length()}",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
        OutlinedTextField(khataState.khataNameAccountSearch,{khataState.khataNameAccountSearch=it},Modifier.fillMaxWidth(),label={Text("Naam ya account ID se search")},singleLine=true,leadingIcon={Text("⌕")})
        val filteredNameAccounts=(0 until nameAccounts.length()).mapNotNull{nameAccounts.optJSONObject(it)}.filter{account->val query=khataState.khataNameAccountSearch.trim();query.isBlank()||account.optString("customer_name").contains(query,true)||account.optString("id").contains(query,true)}
        if(filteredNameAccounts.isEmpty())Text(if(nameAccounts.length()==0)"Abhi koi name-only account nahi hai." else "Is search ka account nahi mila.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        filteredNameAccounts.forEach{account->
         val accountId=account.optString("id")
         val balance=khataState.khataAdminBalances.firstOrNull{it.optString("manual_account_id")==accountId}?.optDouble("balance",0.0)?:0.0
         Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if(khataState.khataNameAccountSelectedId==accountId)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha=0.4f)).clickable{if(khataState.khataNameEntryRequestId.isBlank()&&khataState.khataNameEntrySavedId.isBlank()&&khataState.khataNameAccountSelectedId!=accountId){khataState.khataNameAccountSelectedId=accountId;khataState.khataNameEntryRequestId="";khataState.khataEntryReceiptUri=null}}.padding(10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
          Column(Modifier.weight(1f)){Text(account.optString("customer_name"),fontWeight=FontWeight.SemiBold);Text("No mobile · #"+accountId.take(8)+" · Baaki ₹"+String.format(Locale.US,"%.2f",balance),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
          Text(if(khataState.khataNameAccountSelectedId==accountId)"Selected" else "Select",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
         }
        }
        if(selectedNameAccount!=null){
         Text("Entry for "+selectedNameAccount.optString("customer_name"),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=khataState.khataNameEntryType=="debit",onClick={khataState.khataNameEntryType="debit"},enabled=khataState.khataNameEntryRequestId.isBlank(),label={Text("Udhaar +")});FilterChip(selected=khataState.khataNameEntryType=="payment",onClick={khataState.khataNameEntryType="payment"},enabled=khataState.khataNameEntryRequestId.isBlank(),label={Text("Jama −")})}
         OutlinedTextField(khataState.khataNameEntryAmount,{khataState.khataNameEntryAmount=it.filter{ch->ch.isDigit()||ch=='.'}.take(10)},Modifier.fillMaxWidth(),enabled=khataState.khataNameEntryRequestId.isBlank(),label={Text("Amount ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
         OutlinedTextField(khataState.khataNameEntryDescription,{khataState.khataNameEntryDescription=it.take(240)},Modifier.fillMaxWidth(),enabled=khataState.khataNameEntryRequestId.isBlank(),label={Text("Details")},singleLine=true)
         TextButton(enabled=khataState.khataNameEntrySavedId.isBlank()&&khataState.khataNameEntryRequestId.isBlank(),onClick={khataEntryReceiptPicker.launch("image/*")}){Text(if(khataState.khataEntryReceiptUri==null)"＋ Add bill photo (optional)" else "✓ Bill photo selected · Change")}
         if(khataState.khataNameEntrySavedId.isNotBlank())Text("Entry save ho chuki hai. Photo retry karein; dobara ledger entry create nahi hogi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
          if(khataState.khataNameEntrySavedId.isNotBlank())TextButton(onClick={khataState.khataNameEntrySavedId="";khataState.khataEntryReceiptUri=null;khataState.khataNameEntryAmount="";khataState.khataAdminMessage="Ledger entry save hai. Photo baad mein Khata Receipt Photos section se attach kar sakte hain."}){Text("Skip photo for now")}
         Button(enabled=!khataState.khataAdminLoading&&(if(khataState.khataNameEntrySavedId.isNotBlank())khataState.khataEntryReceiptUri!=null else khataState.khataNameAccountSelectedId.isNotBlank()&&(khataState.khataNameEntryAmount.toDoubleOrNull()?:0.0)>0.0),onClick={scope.launch{
          khataState.khataAdminLoading=true
          try{
           val ss=session?:throw IOException("Admin session expire ho gaya.")
           if(khataState.khataNameEntrySavedId.isNotBlank()){
            uploadKhataEntryReceipt(khataState.khataNameEntrySavedId,khataState.khataEntryReceiptUri?:throw IOException("Receipt photo select karein."),ss)
            khataState.khataEntryReceiptUri=null;khataState.khataNameEntrySavedId="";khataState.khataNameEntryRequestId="";khataState.khataNameEntryAmount="";khataState.khataAdminMessage="Khata entry aur receipt photo dono save ho gaye.";khataState.khataAdminRefresh++
           }else{
            val requestId=khataState.khataNameEntryRequestId.ifBlank{java.util.UUID.randomUUID().toString().also{khataState.khataNameEntryRequestId=it}}
            val result=withContext(Dispatchers.IO){api.customerKhata("admin-add-name-entry",JSONObject().put("account_id",khataState.khataNameAccountSelectedId).put("client_request_id",requestId).put("entry_type",khataState.khataNameEntryType).put("amount",khataState.khataNameEntryAmount.toDouble()).put("description",khataState.khataNameEntryDescription.ifBlank{"Shopkeeper entry"}),ss)}
            if(!result.optBoolean("ok"))throw IOException(result.optString("error","Name-only entry save nahi hui."))
            val entryId=result.optString("id")
            if(entryId.isBlank())throw IOException("Entry ID response mein nahi mili. Refresh karke ledger verify karein.")
            khataState.khataNameEntrySavedId=entryId;khataState.khataNameEntryRequestId="";khataState.khataAdminRefresh++
            val uri=khataState.khataEntryReceiptUri
            if(uri!=null){
             try{uploadKhataEntryReceipt(entryId,uri,ss);khataState.khataEntryReceiptUri=null;khataState.khataNameEntrySavedId="";khataState.khataNameEntryAmount="";khataState.khataAdminMessage="Khata entry aur receipt photo dono save ho gaye."}
             catch(photoError:Exception){khataState.khataAdminMessage="Entry save ho gayi, photo upload fail hui: "+(photoError.message?:"Photo retry karein.")}
            }else{khataState.khataNameEntrySavedId="";khataState.khataNameEntryRequestId="";khataState.khataNameEntryAmount="";khataState.khataAdminMessage="Name-only Khata entry save ho gayi."}
           }
          }catch(e:Exception){khataState.khataAdminMessage=e.message?: "Khata save nahi ho paya."}
          finally{khataState.khataAdminLoading=false}
         }},modifier=Modifier.fillMaxWidth()){Text(if(khataState.khataNameEntrySavedId.isNotBlank())"Retry Photo Upload" else if(khataState.khataNameEntryRequestId.isNotBlank())"Retry Save (same request)" else "Save Name-only Khata Entry")}
        }
       }}
      }
      item{Text("Attach Bill to Existing Entry",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text("Yahan sirf purani entry ka bill/photo upload hota hai. Koi nayi amount entry nahi banegi aur balance bilkul nahi badlega. Receipt private rahegi aur upload ke 30 din baad permanently delete hogi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      val khataReceiptRows=(0 until (khataState.khataAdminData.optJSONArray("ledger_entries")?.length()?:0)).mapNotNull{khataState.khataAdminData.optJSONArray("ledger_entries")?.optJSONObject(it)}
      items(khataReceiptRows,key={it.optString("id")}){row->
       val entryId=row.optString("id")
       val receiptDeleteKey="receipt-delete:"+entryId
       val receiptDeleteBusy=khataState.khataActionInFlightIds[receiptDeleteKey]==true
       val receiptPath=if(row.isNull("receipt_storage_path"))"" else row.optString("receipt_storage_path").trim();val hasReceipt=receiptPath.isNotBlank()&&receiptPath!="null"
       var confirmDeleteReceipt by remember(entryId){mutableStateOf(false)}
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(row.optString("customer_name")+" · ₹"+String.format(Locale.US,"%.2f",row.optDouble("amount")),fontWeight=FontWeight.Bold)
        Text((if(row.optString("manual_account_id").isNotBlank())"Name-only account" else "Mobile: "+row.optString("customer_mobile"))+" · "+(if(row.optString("entry_type")=="debit")"Udhaar" else "Jama")+" · "+row.optString("created_at").take(16).replace("T"," "),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        Surface(shape=RoundedCornerShape(10.dp),color=if(hasReceipt)MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.fillMaxWidth()){Text(if(hasReceipt)"Receipt expires: "+row.optString("receipt_expires_at").take(16).replace("T"," ") else if(row.optString("receipt_deleted_at").isNotBlank())"Deleted by Shopkeeper: "+row.optString("receipt_deleted_at").take(16).replace("T"," ") else "No receipt attached",modifier=Modifier.padding(horizontal=10.dp,vertical=7.dp),style=MaterialTheme.typography.labelSmall,color=if(hasReceipt)MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
         if(hasReceipt)TextButton(enabled=!khataState.khataAdminLoading,onClick={scope.launch{try{val ss=session?:return@launch;val result=withContext(Dispatchers.IO){api.customerKhata("admin-view-receipt",JSONObject().put("entry_id",entryId),ss)};val url=result.optString("receipt_url");if(url.isBlank())throw IOException(result.optString("error","Receipt open nahi hui."));context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)))}catch(e:Exception){khataState.khataAdminMessage=e.message?: "Receipt open nahi hui."}}}){Text("View")}
         TextButton(enabled=!khataState.khataAdminLoading,onClick={khataState.khataReceiptPickerEntryId=entryId;khataReceiptPicker.launch(arrayOf("image/*"))}){Text(if(hasReceipt)"Replace Bill Photo" else "Attach Bill Only")}
         if(hasReceipt)TextButton(enabled=!khataState.khataAdminLoading,onClick={confirmDeleteReceipt=true}){Text("Delete Photo",color=MaterialTheme.colorScheme.error)}
        }
       }}
       if(confirmDeleteReceipt)androidx.compose.material3.AlertDialog(
        onDismissRequest={confirmDeleteReceipt=false},
        title={Text("Delete receipt photo?")},
        text={Text("Sirf is entry ki photo delete hogi. Customer history mein deletion status rahega; amount aur balance unchanged rahenge.")},
        confirmButton={TextButton(enabled=!receiptDeleteBusy,onClick={if(!receiptDeleteBusy){khataState.khataActionInFlightIds[receiptDeleteKey]=true;scope.launch{try{val ss=session?:return@launch;val result=withContext(Dispatchers.IO){api.customerKhata("admin-delete-receipt",JSONObject().put("entry_id",entryId),ss)};if(!result.optBoolean("ok"))throw IOException(result.optString("error","Receipt delete nahi hui."));val push=runCatching{withContext(Dispatchers.IO){api.sendKhataReceiptDeletedNotification(entryId,ss)}}.getOrNull();khataState.khataAdminMessage=if((push?.optInt("sent")?:0)>0)"Receipt photo delete ho gayi; customer ko notification bhej di." else "Receipt photo delete ho gayi; customer history mein status save hai, push deliver nahi hui ya device linked nahi hai.";khataState.khataAdminRefresh++}catch(e:Exception){khataState.khataAdminMessage=e.message?: "Receipt delete nahi hui."}finally{khataState.khataActionInFlightIds.remove(receiptDeleteKey);confirmDeleteReceipt=false}}}}){Text(if(receiptDeleteBusy)"Deleting…" else "Delete Photo",color=MaterialTheme.colorScheme.error)}},
        dismissButton={TextButton(onClick={confirmDeleteReceipt=false}){Text("Cancel")}}
       )
      }
      item{Text("Outstanding Customer Ledger",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      items(khataState.khataAdminBalances,key={if(it.optString("account_type")=="name_only")it.optString("manual_account_id") else it.optString("customer_mobile")}){balance->
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(16.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(balance.optString("customer_name"),fontWeight=FontWeight.Bold);Text(if(balance.optString("account_type")=="name_only")"No mobile · Name-only account" else balance.optString("customer_mobile"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};Text("₹"+String.format(Locale.US,"%.2f",balance.optDouble("balance")),fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.error)}}
      }
      item{Text(khataState.khataAdminMessage,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
     }
     "Orders"->LazyColumn(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
      item {
       // Orders filter presentation polish only; filtering and order actions remain unchanged.
       StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
       Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
         value=orderSearch,
         onValueChange={orderSearch=it},
         modifier=Modifier.fillMaxWidth(),
         singleLine=true,
         label={Text("Search order number, customer or mobile")}
        )
        Row(
         Modifier.fillMaxWidth(),
         horizontalArrangement=Arrangement.spacedBy(6.dp),
         verticalAlignment=androidx.compose.ui.Alignment.CenterVertically
        ) {
         LazyRow(
          Modifier.weight(1f),
          horizontalArrangement=Arrangement.spacedBy(5.dp),
          contentPadding=PaddingValues(horizontal=2.dp)
         ) {
          items(listOf("all","new","accepted","processing","out_for_delivery","completed","cancelled"), key = { it }) { status ->
           FilterChip(
            selected=orderStatusFilter==status,
            onClick={orderStatusFilter=status},
            label={
             Text(
              if(status=="all") "All (${orders.size})"
              else "${status.replace('_',' ')} (${orders.count{it.optString("order_status")==status}})"
             )
            }
           )
          }
         }
         LazyRow(
          Modifier.weight(1f),
          horizontalArrangement=Arrangement.spacedBy(5.dp),
          contentPadding=PaddingValues(horizontal=2.dp)
         ) {
          items(listOf("all","pending","paid","failed"), key = { it }) { payment ->
           FilterChip(
            selected=paymentStatusFilter==payment,
            onClick={paymentStatusFilter=payment},
            label={
             Text(
              when(payment) {
               "all" -> "Any payment (${orders.size})"
               "pending" -> "Pending payment (${orders.count{it.optString("payment_status","pending")=="pending"}})"
               "paid" -> "Paid (${orders.count{it.optString("payment_status")=="paid"}})"
               else -> "Failed (${orders.count{it.optString("payment_status")=="failed"}})"
              }
             )
            }
           )
          }
         }
        }
        Row(
         Modifier.fillMaxWidth(),
         horizontalArrangement=Arrangement.spacedBy(8.dp),
         verticalAlignment=androidx.compose.ui.Alignment.CenterVertically
        ) {
         Button(
          onClick={
           appliedOrderStatusFilter=orderStatusFilter
           appliedPaymentStatusFilter=paymentStatusFilter
           selectedOrderIds=emptySet()
          },
          modifier=Modifier.weight(1f).heightIn(min=42.dp)
         ) { Text("Apply Filters") }
         OutlinedButton(
          onClick={
           orderStatusFilter="all"
           paymentStatusFilter="all"
           appliedOrderStatusFilter="all"
           appliedPaymentStatusFilter="all"
           selectedOrderIds=emptySet()
          },
          modifier=Modifier.weight(1f).heightIn(min=42.dp)
         ) { Text("Clear") }
         TextButton(
          onClick={
           val visible=orders.filter { order ->
            (appliedOrderStatusFilter=="all"||order.optString("order_status")==appliedOrderStatusFilter) &&
            (appliedPaymentStatusFilter=="all"||order.optString("payment_status","pending")==appliedPaymentStatusFilter) &&
            (orderSearch.isBlank()||order.optString("order_number").contains(orderSearch,true)||order.optString("customer_name").contains(orderSearch,true)||order.optString("customer_mobile").contains(orderSearch,true))
           }
           selectedOrderIds=if(selectedOrderIds.size==visible.size) emptySet() else visible.map{it.optString("id")}.toSet()
          },
          enabled=orders.isNotEmpty()
         ) { Text("Select") }
        }
       }
       }
      }
      item{
       val visibleOrders=orders.filter{o->(appliedOrderStatusFilter=="all"||o.optString("order_status")==appliedOrderStatusFilter)&&(appliedPaymentStatusFilter=="all"||o.optString("payment_status","pending")==appliedPaymentStatusFilter)&&(orderSearch.isBlank()||o.optString("order_number").contains(orderSearch,true)||o.optString("customer_name").contains(orderSearch,true)||o.optString("customer_mobile").contains(orderSearch,true))}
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
      item {
       val visibleOrders=orders.filter{o->(appliedOrderStatusFilter=="all"||o.optString("order_status")==appliedOrderStatusFilter)&&(appliedPaymentStatusFilter=="all"||o.optString("payment_status","pending")==appliedPaymentStatusFilter)&&(orderSearch.isBlank()||o.optString("order_number").contains(orderSearch,true)||o.optString("customer_name").contains(orderSearch,true)||o.optString("customer_mobile").contains(orderSearch,true))}
       if(visibleOrders.isEmpty()) StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) { Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) { Text("📦",style=MaterialTheme.typography.displaySmall);Text(if(orders.isEmpty())"No orders yet" else "No orders match these filters",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text(if(orders.isEmpty())"New customer orders will appear here when received." else "Search ya status/payment filters clear karke dobara dekhein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center);if(orders.isNotEmpty()) OutlinedButton(onClick={orderSearch="";orderStatusFilter="all";paymentStatusFilter="all";appliedOrderStatusFilter="all";appliedPaymentStatusFilter="all";selectedOrderIds=emptySet()}){Text("Clear search & filters")}} }
      }
      items(orders.filter{o->(appliedOrderStatusFilter=="all"||o.optString("order_status")==appliedOrderStatusFilter)&&(appliedPaymentStatusFilter=="all"||o.optString("payment_status","pending")==appliedPaymentStatusFilter)&&(orderSearch.isBlank()||o.optString("order_number").contains(orderSearch,true)||o.optString("customer_name").contains(orderSearch,true)||o.optString("customer_mobile").contains(orderSearch,true))},key={it.optString("id")}){o->val st=o.optString("order_status");Column(Modifier.fillMaxWidth().animateItem()){AnimatedVisibility(visible=true,enter=fadeIn(animationSpec=tween(220))+slideInVertically(initialOffsetY={it/12},animationSpec=tween(220)),label="admin-order-card-enter"){StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=o.optString("id") in selectedOrderIds,onCheckedChange={checked->selectedOrderIds=if(checked)selectedOrderIds+o.optString("id") else selectedOrderIds-o.optString("id")});Text("Order #${o.optString("order_number")}",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)};AssistChip(onClick={selectedOrder=o},label={AnimatedContent(targetState=st,label="admin-order-status"){status->Text(status.replace('_',' '))}})}
       // Order-identification QR removed from the order card. Payment QR is shown only in bill/payment sections.
       Text("${o.optString("customer_name")} • ${o.optString("customer_mobile")}")
       val createdLabel=o.optString("created_at").replace("T"," ").take(16)
       if(createdLabel.isNotBlank())Text("Placed • $createdLabel",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
       Text(if(o.optString("order_type")=="pickup")"Pickup • ${o.optString("pickup_time")}" else o.optString("delivery_address"),style=MaterialTheme.typography.bodySmall);if(o.optString("order_type")=="home_delivery"&&o.optString("delivery_slot_label").isNotBlank())Text("Delivery slot • ${o.optString("delivery_slot_label")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
       Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=9.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(verticalArrangement=Arrangement.spacedBy(2.dp)){Text("ORDER TOTAL",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onPrimaryContainer);Text(money.format(o.optDouble("total")),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.ExtraBold,color=MaterialTheme.colorScheme.onPrimaryContainer)};Column(horizontalAlignment=androidx.compose.ui.Alignment.End,verticalArrangement=Arrangement.spacedBy(2.dp)){Text(o.optString("payment_method").uppercase(Locale.US),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onPrimaryContainer);Text(o.optString("payment_status").replace('_',' '),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onPrimaryContainer)}}}
       val lines=o.optJSONArray("items")?:JSONArray();for(i in 0 until minOf(lines.length(),4)){val x=lines.optJSONObject(i)?:JSONObject();Text("• ${x.optString("product_name")} × ${x.optString("quantity")}",style=MaterialTheme.typography.bodySmall)}
       Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){TextButton(onClick={selectedOrder=o}){Text(if(st=="accepted"||st=="processing")"Details / Packing" else "Details / Bill")};when(st){"new"->Button(enabled=!busy,onClick={runOrderAction(o,"accepted")}){Text("Accept")};"accepted"->Button(enabled=!busy,onClick={runOrderAction(o,"processing")}){Text("Mark Prepared")};"processing"->{Button(enabled=!busy&&!o.isNull("packing_verified_at"),onClick={if(o.optString("order_type")=="home_delivery")runOrderAction(o,"out_for_delivery")else runOrderAction(o,"completed")}){Text(if(o.isNull("packing_verified_at"))"Packing Pending" else if(o.optString("order_type")=="home_delivery")"Out for Delivery" else "Complete Pickup")}};"out_for_delivery"->OutlinedButton(onClick={selectedOrder=o;otp=""}){Text("Verify OTP")}}
       }
      }}}}}
     }
     "Products"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{OutlinedTextField(productSearch,{productSearch=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search product, SKU / barcode or keyword")});Text("${products.size} products in catalogue",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Button(onClick={selectedProductImageUri=null;showAddProduct=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Product")};OutlinedButton(onClick={bulkCategoryId=categories.firstOrNull()?.optString("id").orEmpty();bulkPriceDrafts.clear();bulkStockDrafts.clear();bulkAvailabilityDrafts.clear();categories.firstOrNull()?.let{cat->products.filter{it.optString("category_id")==cat.optString("id")}.forEach{p->val id=p.optString("id");bulkPriceDrafts[id]=p.optString("price");bulkStockDrafts[id]=p.optString("stock_qty");bulkAvailabilityDrafts[id]=p.optBoolean("is_available",true)}}},modifier=Modifier.fillMaxWidth(),enabled=categories.isNotEmpty()){Text("Category-wise Bulk Price & Stock")}}
      item { val visibleProducts=products.filter { p -> productSearch.isBlank() || productSearch.trim().split(Regex("[\\\\s,;]+")).filter { it.isNotBlank() }.any { term -> listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku"),p.optString("search_keywords")).any { field -> field.contains(term,true) } } }; if(visibleProducts.isEmpty()) StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) { Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) { Text("🛍️",style=MaterialTheme.typography.displaySmall);Text(if(products.isEmpty())"Catalogue is empty" else "No matching products",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text(if(products.isEmpty())"Add your first product to start managing the store catalogue." else "Product name, Hindi name, SKU ya keyword se search karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center);if(products.isNotEmpty()) OutlinedButton(onClick={productSearch=""}){Text("Clear product search")}} } }
      items(products.filter { p ->
       productSearch.isBlank() || productSearch.trim().split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.any { term ->
        listOf(p.optString("name_en"), p.optString("name_hi"), p.optString("sku"), p.optString("search_keywords")).any { field -> field.contains(term, true) }
       }
      }, key = { it.optString("id") }) { p ->
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape=RoundedCornerShape(20.dp)) {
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
          val productFlagKey="flag:store_products:"+p.optString("id")+":is_available";val productFlagBusy=adminActionInFlight[productFlagKey]==true;TextButton(enabled=!productFlagBusy,onClick={toggleAdminFlag("store_products",p,"is_available")}) { Text(if(productFlagBusy)"Saving…" else if(p.optBoolean("is_available")) "Hide" else "Show") }
         }
        }
       }
      }
     }
     "Categories"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{Button(onClick={newCategoryEn="";newCategoryHi="";newCategorySlug="";newCategoryParentId="";newCategoryDescriptionHi="";newCategoryDescriptionEn="";showAddCategory=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Category / Subcategory")};Text("Main category aur uske neeche subcategory banayein. Change storefront order with arrows.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      if(categories.isEmpty())item{AdminEmptyState("No categories yet","Add Category / Subcategory se storefront ki product categories banana shuru karein.","▦")};items(categories.sortedBy { it.optInt("sort_order") }, key = { it.optString("id") }) { row ->
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape=RoundedCornerShape(20.dp)) {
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
           TextButton(enabled=adminActionInFlight["category-order"]!=true,onClick={moveCategory(row,-1)}) { Text(if(adminActionInFlight["category-order"]==true)"Saving…" else "↑") }
           TextButton(enabled=adminActionInFlight["category-order"]!=true,onClick={moveCategory(row,1)}) { Text(if(adminActionInFlight["category-order"]==true)"Saving…" else "↓") }
          }
          TextButton(onClick={editingCategory=row;categoryDescriptionDraft=row.optString("description_hi");categoryDescriptionEnDraft=row.optString("description_en");categoryImageDraft=row.optString("image_url");categoryParentDraft=row.optString("parent_id").takeUnless{it=="null"}.orEmpty();selectedProductImageUri=null}) { Text("Edit details") }
          TextButton(onClick={toggleAdminFlag("store_categories",row,"is_active")}) { Text(if(row.optBoolean("is_active")) "Hide" else "Show") }
         }
        }
       }
      }
     }
     "Banners"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Button(onClick={showAddBanner=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Banner")}};if(banners.isEmpty())item{AdminEmptyState("No banners added","Add Banner se customer storefront ke home section ke liye banner set karein.","▧")};items(banners,key={it.optString("id")}){row->StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(row.optString("title"),fontWeight=FontWeight.Bold);Text(row.optString("subtitle"),style=MaterialTheme.typography.bodySmall);Text("${row.optString("placement")} • Order ${row.optInt("sort_order")} • "+if(row.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};Column{TextButton(onClick={selectedBannerImageUri=null;editBanner=row;editBannerTitle=row.optString("title");editBannerSubtitle=row.optString("subtitle");editBannerImage=row.optString("image_url");editBannerMobileImage=row.optString("mobile_image_url");editBannerLink=row.optString("link_url");editBannerPlacement=row.optString("placement","home_hero");editBannerSort=row.optString("sort_order","0")}){Text("Edit")};TextButton(onClick={toggleAdminFlag("store_banners",row,"is_active")}){Text(if(row.optBoolean("is_active",true))"Deactivate" else "Activate")}}}}}}
     "Offers"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Button(onClick={showAddOffer=true;newOfferTitle="";newOfferDescription="";newOfferMinimum="500";newOfferRewardPrice="0";newOfferKind="discounted_product";newOfferProductId="";newOfferCode="";newOfferStartsAt="";newOfferEndsAt=""},modifier=Modifier.fillMaxWidth()){Text("＋ Add / Replace Active Offer")}};if(offers.isEmpty())item{AdminEmptyState("No offers configured","Add or replace an offer to publish a customer promotion. Existing single-active-offer behavior is unchanged.","◇")};items(offers,key={it.optString("id")}){row->StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(row.optString("title"),fontWeight=FontWeight.Bold);Text(row.optString("description"),style=MaterialTheme.typography.bodySmall);Text(if(row.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};TextButton(onClick={toggleAdminFlag("store_offers",row,"is_active")}){Text(if(row.optBoolean("is_active",true))"Deactivate" else "Activate")}}}}}
     "Delivery"->LazyColumn(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{DeliverySlotManager(api,session!!){message=it}};item{Text("Live Delivery Control",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Shop map origin: $shopLatitude, $shopLongitude");Text("Out for Delivery par location sharing automatically start hoti hai.");if(ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED&&ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){Text("Live location ke liye app ko Location permission dein.",color=MaterialTheme.colorScheme.error);OutlinedButton(onClick={deliveryLocationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))},modifier=Modifier.fillMaxWidth()){Text("Grant location permission")}}};items(orders.filter{it.optString("order_status")=="out_for_delivery"&&it.optString("order_type")=="home_delivery"},key={it.optString("id")}){o->StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("Order #${o.optString("order_number")} • ${o.optString("customer_name")}",fontWeight=FontWeight.Bold);Text(o.optString("delivery_address"),style=MaterialTheme.typography.bodyMedium);Button(onClick={trackingOrderId=if(trackingOrderId==o.optString("id"))null else o.optString("id")}){Text(if(trackingOrderId==o.optString("id"))"Stop location sharing" else "Start live location sharing")};Text(if(trackingOrderId==o.optString("id"))"Location sharing active while this screen remains open." else "Tap to share current delivery location.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}}}
     "Counter"->Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
      StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text("OFFLINE POS • ADMIN",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);Text("Offline Sale / Counter Billing",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Fast counter checkout • product, barcode, custom items aur payment ek jagah.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
      
      StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("CUSTOMER DETAILS",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold);OutlinedTextField(counterName,{counterName=it},Modifier.fillMaxWidth(),label={Text("Customer name (optional)")});OutlinedTextField(counterMobile,{counterMobile=it.filter(Char::isDigit).take(15)},Modifier.fillMaxWidth(),label={Text("Mobile (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone));OutlinedTextField(counterNotes,{counterNotes=it},Modifier.fillMaxWidth(),label={Text("Bill notes (optional)")},singleLine=true)}}
      Text("ADD STORE PRODUCT",modifier=Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha=0.38f),RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=10.dp),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
      OutlinedTextField(counterProductSearch,{counterProductSearch=it;counterMenu=true},Modifier.fillMaxWidth(),label={Text("Product Search • Name / SKU / Barcode")},singleLine=true,keyboardOptions=KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Done),keyboardActions=androidx.compose.foundation.text.KeyboardActions(onDone={val code=counterProductSearch.trim();if(code.isNotBlank())scope.launch{processCounterBarcode(code)}}))
       Box{OutlinedButton(onClick={counterMenu=true},modifier=Modifier.fillMaxWidth()){Text(counterProduct?.optString("name_hi").orEmpty().ifBlank{counterProduct?.optString("name_en")?: "Select product"})};DropdownMenu(expanded=counterMenu,onDismissRequest={counterMenu=false}){products.filter{p->p.optBoolean("is_available",true)&&(counterProductSearch.isBlank()||listOf(p.optString("name_en"),p.optString("name_hi"),p.optString("sku")).any{it.contains(counterProductSearch.trim(),true)})}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={counterProduct=p;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterMenu=false;counterPricingLoading=true;scope.launch{try{val data=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","product_id,pricing_mode,single_unit_price,bundle_quantity,bundle_price,custom_weight_enabled,custom_weight_rate_per_kg,custom_weight_min_grams,custom_weight_max_grams,custom_weight_step_grams",session!!,"&product_id=eq.${p.optString("id")}&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,mrp,is_active,sort_order",session!!,"&product_id=eq.${p.optString("id")}&is_active=eq.true&order=sort_order.asc"))};counterProductPricing=data.first.optJSONObject(0);counterWeightOptions=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)}.filter{it.optString("option_kind")=="weight"}}catch(e:Exception){message="Product pricing load nahi hui: ${e.message?: "Try again"}"}finally{counterPricingLoading=false}}})}}}
      OutlinedTextField(counterQty,{counterQty=it},Modifier.fillMaxWidth(),label={Text("Quantity / Packs")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
        if(counterWeightOptions.isNotEmpty()||counterProductPricing?.optBoolean("custom_weight_enabled")==true){
         val chosenWeight=counterWeightOptions.firstOrNull{it.optString("id")==counterWeightChoice}
         Box{OutlinedButton(onClick={counterWeightMenu=true},modifier=Modifier.fillMaxWidth()){Text(chosenWeight?.optString("label")?:if(counterWeightChoice=="custom")"Custom weight" else "Select weight / pack rate")};DropdownMenu(expanded=counterWeightMenu,onDismissRequest={counterWeightMenu=false}){DropdownMenuItem(text={Text("Regular unit rate")},onClick={counterWeightChoice="";counterWeightMenu=false});counterWeightOptions.forEach{option->DropdownMenuItem(text={Text(option.optString("label")+" · ₹"+money.format(option.optDouble("price")))},onClick={counterWeightChoice=option.optString("id");counterWeightMenu=false})};if(counterProductPricing?.optBoolean("custom_weight_enabled")==true)DropdownMenuItem(text={Text("Custom grams")},onClick={counterWeightChoice="custom";counterWeightMenu=false})}}
         if(counterProductPricing?.optBoolean("custom_weight_enabled")==true||counterProduct?.optString("unit")?.lowercase(Locale.US) in setOf("kg","kgs","kilogram","kilograms","g","gm","gms","gram","grams"))OutlinedTextField(counterWeightGrams,{counterWeightGrams=it.filter(Char::isDigit).take(5);if(it.isNotBlank())counterWeightChoice="custom"},modifier=Modifier.fillMaxWidth(),label={Text("Seedha weight likhein (grams) — jaise 450")},placeholder={Text("450")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
        }
       counterProductPricing?.let{pr->if(pr.optString("pricing_mode")=="quantity"){val q=counterQty.toIntOrNull()?:1;val single=pr.optDouble("single_unit_price",counterProduct?.optDouble("price")?:0.0);val bundleQty=pr.optInt("bundle_quantity");val bundlePrice=pr.optDouble("bundle_price");val total=if(q>0&&bundleQty>1&&bundlePrice>=0)q/bundleQty*bundlePrice+(q%bundleQty)*single else q*single;Text("Single ₹${"%.2f".format(Locale.US,single)} · $bundleQty pieces ₹${"%.2f".format(Locale.US,bundlePrice)} · Total ₹${"%.2f".format(Locale.US,total)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}else if(pr.optBoolean("custom_weight_enabled"))Text("Custom weight rate ₹${"%.2f".format(Locale.US,pr.optDouble("custom_weight_rate_per_kg"))} / kg",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}?:run{if(counterPricingLoading)Text("Product pricing load ho rahi hai...",style=MaterialTheme.typography.bodySmall)}
       Button(enabled=counterProduct!=null&&counterQty.toDoubleOrNull()!=null&&counterQty.toDouble()>0&&!counterPricingLoading&&(counterWeightChoice!="custom"||counterWeightGrams.toIntOrNull()!=null),onClick={val p=counterProduct!!;val quantity=counterQty.toDouble();val pr=counterProductPricing;val selected=counterWeightOptions.firstOrNull{it.optString("id")==counterWeightChoice};val unit:String;val unitPrice:Double;if(selected!=null){unit=selected.optString("label",p.optString("unit","piece"));unitPrice=selected.optDouble("price",p.optDouble("price"))}else if(counterWeightChoice=="custom"){val grams=counterWeightGrams.toIntOrNull()?:0;val hasCustomConfig=pr?.optBoolean("custom_weight_enabled")==true;val min=if(hasCustomConfig)pr?.optInt("custom_weight_min_grams",100)?:100 else 1;val max=if(hasCustomConfig)pr?.optInt("custom_weight_max_grams",0)?:0 else 0;val step=(if(hasCustomConfig)pr?.optInt("custom_weight_step_grams",50)?:50 else 1).coerceAtLeast(1);if(grams<min||(max>0&&grams>max)||(grams-min)%step!=0){message="Weight allowed range aur step ke hisaab se bharein.";return@Button};unit="${grams}g";val baseUnit=p.optString("unit").lowercase(Locale.US);val gramBase=baseUnit in setOf("g","gm","gms","gram","grams");val ratePerKg=(pr?.optDouble("custom_weight_rate_per_kg")?:0.0).takeIf{it>0.0}?:if(gramBase)p.optDouble("price")*1000.0 else p.optDouble("price");unitPrice=if(gramBase)p.optDouble("price")*grams else kotlin.math.round(ratePerKg*grams/10.0)/100.0}else{unit=p.optString("unit","piece");val single=if(pr?.optString("pricing_mode")=="quantity")pr.optDouble("single_unit_price",p.optDouble("price")) else p.optDouble("price");val bundleQty=if(pr?.optString("pricing_mode")=="quantity")pr.optInt("bundle_quantity") else 0;val bundlePrice=pr?.optDouble("bundle_price")?:0.0;val wholeQty=quantity.toInt();val tiered=pr?.optString("pricing_mode")=="quantity"&&quantity==wholeQty.toDouble()&&bundleQty>1&&bundlePrice>=0;val total=if(tiered)wholeQty/bundleQty*bundlePrice+(wholeQty%bundleQty)*single else quantity*single;unitPrice=total/quantity};val baseMrp=p.optDouble("mrp",0.0);val mrpSnapshot=when{selected!=null->selected.optDouble("mrp",0.0).takeIf{it>0.0};counterWeightChoice=="custom"->if(baseMrp>0.0&&p.optString("unit").lowercase(Locale.US) in setOf("kg","kgs","kilogram","kilograms"))baseMrp*(counterWeightGrams.toIntOrNull()?:0)/1000.0 else if(baseMrp>0.0&&p.optString("unit").lowercase(Locale.US) in setOf("g","gm","gms","gram","grams"))baseMrp*(counterWeightGrams.toIntOrNull()?:0) else null;else->baseMrp.takeIf{it>0.0}};val line=JSONObject().put("product_id",p.optString("id")).put("product_name",p.optString("name_hi").ifBlank{p.optString("name_en")}).put("unit",unit).put("quantity",quantity).put("unit_price",unitPrice).put("mrp_snapshot",mrpSnapshot?:JSONObject.NULL);counterLines=counterLines+line;counterProduct=null;counterProductPricing=null;counterWeightOptions=emptyList();counterWeightChoice="";counterQty="1"}){Text("Add product to bill")}
       OutlinedButton(onClick={
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener{barcode->
                val code=barcode.rawValue.orEmpty().trim()
                if(code.isBlank()){message="Barcode read nahi ho paya. Dobara scan karein.";playCounterScanBeep(false)}
                else scope.launch{processCounterBarcode(code)}
            }
            .addOnCanceledListener{message="Barcode scan cancelled."}
            .addOnFailureListener{message=it.message?: "Barcode scanner unavailable."}
    },modifier=Modifier.fillMaxWidth()){Text("Scan product barcode (SKU / saved custom barcode)")}
        OutlinedButton(onClick={runCatching{val photoFile=File(context.cacheDir,"counter-ocr-${UUID.randomUUID()}.jpg");counterOcrPhotoFile=photoFile;val photoUri=FileProvider.getUriForFile(context,"${context.packageName}.fileprovider",photoFile);val captureIntent=Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT,photoUri).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION);if(captureIntent.resolveActivity(context.packageManager)==null)throw IOException("Camera app available nahi hai.");counterOcrPhotoLauncher.launch(captureIntent)}.onFailure{message="Camera start nahi hua: ${it.message?:"Retry karein."}"}},modifier=Modifier.fillMaxWidth()){Text("Scan packet text (barcode nahi hai)")}
        Text("Text scan OCR se packet par likha product name read karke catalog match suggest karega. Result ko bill mein add karne se pehle confirm karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
        Text("CUSTOM ITEM & BARCODE",modifier=Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha=0.38f),RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=10.dp),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
        OutlinedTextField(counterCustomBarcode,{counterCustomBarcode=it},Modifier.fillMaxWidth(),label={Text("Barcode (optional · scan or enter)")},singleLine=true)
        OutlinedTextField(counterCustomName,{counterCustomName=it},Modifier.fillMaxWidth(),label={Text("Custom item name")},singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(counterCustomQty,{counterCustomQty=it},Modifier.weight(1f),label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,enabled=!counterCustomLooseWeight);Box(Modifier.weight(1f)){OutlinedButton(enabled=!counterCustomLooseWeight,onClick={counterCustomUnitMenu=true},modifier=Modifier.fillMaxWidth()){Text(counterCustomUnit+" ▾")};DropdownMenu(expanded=counterCustomUnitMenu,onDismissRequest={counterCustomUnitMenu=false}){DropdownMenuItem(text={Text("piece")},onClick={counterCustomUnit="piece";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("kg")},onClick={counterCustomUnit="kg";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("gram")},onClick={counterCustomUnit="gram";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("ltr")},onClick={counterCustomUnit="ltr";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("ml")},onClick={counterCustomUnit="ml";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("packet")},onClick={counterCustomUnit="packet";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("bottle")},onClick={counterCustomUnit="bottle";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("dozen")},onClick={counterCustomUnit="dozen";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("box")},onClick={counterCustomUnit="box";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("bag")},onClick={counterCustomUnit="bag";counterCustomUnitMenu=false});DropdownMenuItem(text={Text("Other (custom)")},onClick={counterCustomUnit="Other (custom)";counterCustomUnitMenu=false})}}}
        OutlinedTextField(counterCustomDirectAmount,{counterCustomDirectAmount=it},Modifier.fillMaxWidth(),label={Text("Direct Bill Amount ₹ (optional)")},placeholder={Text("Jaise 50 — quantity/rate skip karein")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=counterCustomLooseWeight,onCheckedChange={counterCustomLooseWeight=it;if(it){counterCustomUnit="g";counterCustomQty="1"}else{counterCustomUnit="piece";counterCustomQty="1"}},);Text("Loose Weight (grams) — rate ₹/kg se automatic amount")}
        if(counterCustomLooseWeight){Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(counterCustomGrams,{counterCustomGrams=it},Modifier.weight(1f),label={Text("Loose weight (grams)")},placeholder={Text("450")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true);OutlinedTextField(counterCustomRatePerKg,{counterCustomRatePerKg=it},Modifier.weight(1f),label={Text("Rate per Kg ₹")},placeholder={Text("120")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)};Text("Bill amount: ₹"+String.format(Locale.US,"%.2f",((counterCustomGrams.toDoubleOrNull()?:0.0)*(counterCustomRatePerKg.toDoubleOrNull()?:0.0)/1000.0)),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Bold)}else{OutlinedTextField(counterCustomPrice,{counterCustomPrice=it},Modifier.fillMaxWidth(),label={Text("Custom unit price ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)}
        Button(enabled=counterCustomName.isNotBlank()&&(if(counterCustomDirectAmount.isNotBlank())counterCustomDirectAmount.toDoubleOrNull()?.let{it.isFinite()&&it>0}==true else if(counterCustomLooseWeight)counterCustomGrams.toDoubleOrNull()?.let{it.isFinite()&&it>0&&it%1.0==0.0}==true&&counterCustomRatePerKg.toDoubleOrNull()?.let{it.isFinite()&&it>=0}==true else counterCustomQty.toDoubleOrNull()?.let{it.isFinite()&&it>0}==true&&counterCustomUnit.isNotBlank()&&counterCustomPrice.toDoubleOrNull()?.let{it.isFinite()&&it>=0}==true),onClick={val barcode=counterCustomBarcode.trim();val itemName=counterCustomName.trim();val directAmount=counterCustomDirectAmount.toDoubleOrNull();val hasDirectAmount=counterCustomDirectAmount.isNotBlank();val itemUnit=if(counterCustomLooseWeight)counterCustomGrams.toDouble().toInt().toString()+"g" else counterCustomUnit.trim();val itemQty=if(hasDirectAmount)1.0 else if(counterCustomLooseWeight)1.0 else counterCustomQty.toDouble();val itemPrice=if(hasDirectAmount)directAmount!! else if(counterCustomLooseWeight)counterCustomRatePerKg.toDouble()*counterCustomGrams.toDouble()/1000.0 else counterCustomPrice.toDouble();val barcodeUnit=if(counterCustomLooseWeight)"kg" else itemUnit;val barcodePrice=if(counterCustomLooseWeight)counterCustomRatePerKg.toDouble() else itemPrice;counterLines=counterLines+JSONObject().put("product_name",itemName).put("unit",itemUnit).put("quantity",itemQty).put("unit_price",itemPrice).put("is_custom",true);if(barcode.isNotBlank()){val row=JSONObject().put("barcode",barcode).put("product_name",itemName).put("unit",barcodeUnit).put("unit_price",barcodePrice);val prefs=context.getSharedPreferences("admin_counter_barcode_cache",0);val cache=runCatching{JSONObject(prefs.getString("items","{}")?:"{}")}.getOrDefault(JSONObject());cache.put(barcode,row);prefs.edit().putString("items",cache.toString()).apply();scope.launch{try{withContext(Dispatchers.IO){api.upsertCounterBarcode(barcode,itemName,itemUnit,itemPrice,session!!)};message="Custom item bill mein add hua aur barcode cloud mein save ho gaya."}catch(e:Exception){message="Item bill mein add hua. Barcode is device par save hai; cloud sync failed: ${e.message?: "retry later"}"}}};counterCustomBarcode="";counterCustomName="";counterCustomQty="1";counterCustomUnit="piece";counterCustomPrice="";counterCustomDirectAmount="";counterCustomLooseWeight=false;counterCustomGrams="450";counterCustomRatePerKg=""}){Text("Add custom item")}
        OutlinedTextField(counterPreviousBalance,{counterPreviousBalance=it.filter{ch->ch.isDigit()||ch=='.'}.let{raw->val dot=raw.indexOf('.');if(dot<0)raw else raw.substring(0,dot+1)+raw.substring(dot+1).replace(".","")}},Modifier.fillMaxWidth(),label={Text("Pichla Bakaya (optional · ₹)")},placeholder={Text("Nahi hai to blank chhodein")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                Column(Modifier.animateContentSize(),verticalArrangement=Arrangement.spacedBy(8.dp)){counterLines.forEachIndexed{index,line->key("${line.optString("product_name")}:$index"){var quantityDraft by remember{mutableStateOf(TextFieldValue(line.optString("quantity")))};StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(line.optString("product_name"),fontWeight=FontWeight.SemiBold);Text(if(line.optBoolean("is_custom"))"Custom item" else "Catalogue product",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)};TextButton(onClick={counterLines=counterLines.filterIndexed{itemIndex,_->itemIndex!=index}}){Text("Remove")}}
          Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){OutlinedTextField(value=quantityDraft,onValueChange={raw->quantityDraft=raw;counterLines=counterLines.toMutableList().also{it[index]=JSONObject(line.toString()).put("quantity",raw.text)}},modifier=Modifier.weight(1f),label={Text("Qty")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(line.optString("unit_price"),{raw->counterLines=counterLines.toMutableList().also{it[index]=JSONObject(line.toString()).put("unit_price",raw)}},Modifier.weight(1f),label={Text("Rate ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
          Text("Line total: "+money.format(line.optDouble("quantity")*line.optDouble("unit_price")),fontWeight=FontWeight.Bold)
        }}}}}
        Button(enabled=counterLines.isNotEmpty()&&counterLines.all{line->line.optString("quantity").toDoubleOrNull()?.let{it.isFinite()&&it>0.0}==true&&line.optString("unit_price").toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true}&&(counterPreviousBalance.isBlank()||counterPreviousBalance.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&!busy,onClick={val previousDue=counterPreviousBalance.toDoubleOrNull()?.takeIf{it.isFinite()&&it>0.0}?:0.0;val total=counterLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}+previousDue;val items=JSONArray();counterLines.forEach{items.put(JSONObject(it.toString()))};val breakdown=JSONArray();listOf("cash" to counterSplitCash,"upi" to counterSplitUpi,"card" to counterSplitCard,"credit" to counterSplitCredit).forEach{(method,raw)->raw.toDoubleOrNull()?.takeIf{it>0.0}?.let{breakdown.put(JSONObject().put("method",method).put("amount",it))}};val held=JSONObject().put("customer_name",counterName).put("customer_mobile",counterMobile).put("payment_method",counterMethod).put("payment_status",counterPayment).put("payment_breakdown",breakdown.toString()).put("notes",counterNotes).put("previous_balance",previousDue).put("items",items.toString()).put("total",total);heldCounterBills.add(0,held);persistHeldCounterBills();counterLines=emptyList();counterPreviousBalance="";counterName="";counterMobile="";counterNotes="";counterMethod="cash";counterSplitCash="0";counterSplitUpi="0";counterSplitCard="0";counterSplitCredit="0";message="Bill hold ho gaya."},modifier=Modifier.fillMaxWidth()){Text("Hold Current Bill")}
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
       if(counterReceipt.isNotBlank())StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.fillMaxWidth().padding(12.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){Image(bitmap=counterReceiptLogo.asImageBitmap(),contentDescription="Yaseen Kirana Store bill logo",modifier=Modifier.fillMaxWidth().heightIn(max=180.dp));Text(counterReceipt,modifier=Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodySmall);if(counterReceiptQr!=null&&counterReceiptQrAmount>0.0){Divider();Text("Scan & Pay via UPI · ₹"+ "%.2f".format(Locale.US,counterReceiptQrAmount),fontWeight=FontWeight.Bold);Image(bitmap=counterReceiptQr!!.asImageBitmap(),contentDescription="UPI QR printed on counter receipt",modifier=Modifier.size(220.dp));Text("Scan karke UPI app mein payee aur amount verify karein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Text("अगर आप ने पेमेंट कर दिया है तो आप स्क्रीन शॉट जरूर सेंड करे..। THANKS 🙏🏻",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary,textAlign=TextAlign.Center)}}}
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
       Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){Button(enabled=(counterLines.isNotEmpty()||counterPreviousBalanceAmount>0.0)&&counterPreviousBalanceValid&&!busy&&(counterMethod!="split"||counterSplitValid),modifier=Modifier.weight(1f),onClick={val s=session!!;scope.launch{busy=true;val pendingLines=counterLines.map{JSONObject(it.toString())};val billTotal=pendingLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}+counterPreviousBalanceAmount;val receiptItems=pendingLines.joinToString("\n"){line->"${line.optString("product_name")} × ${line.optString("quantity")} = ₹${"%.2f".format(Locale.US,line.optDouble("quantity")*line.optDouble("unit_price"))}"};val arr=JSONArray();pendingLines.forEach{arr.put(it)};val paymentBreakdown=JSONArray();if(counterMethod=="split")counterSplitRows.forEach{(method,amount)->paymentBreakdown.put(JSONObject().put("method",method).put("amount",amount))};val paymentStatus=if(counterMethod=="split"){if(counterSplitHasCredit||counterSplitRows.any{it.first=="upi"})"pending" else "paid"}else counterPayment;val entry=JSONObject().put("client_bill_id",UUID.randomUUID().toString()).put("customer_name",counterName).put("customer_mobile",counterMobile).put("payment_method",counterMethod).put("payment_status",paymentStatus).put("payment_breakdown",paymentBreakdown.toString()).put("notes",counterNotes.trim()).put("previous_balance",counterPreviousBalanceAmount).put("items",arr.toString());pendingCounterBills.add(entry);persistPendingCounterBills();counterLines=emptyList();counterPreviousBalance="";counterName="";counterMobile="";fun buildReceipt(number:String):String{val dateText=java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a",Locale("en","IN")).format(java.util.Date());val invoice="YKS-"+java.text.SimpleDateFormat("yyyyMMdd",Locale.US).format(java.util.Date())+"-"+number;val status=if(counterMethod=="split"){if(counterSplitHasCredit||counterSplitRows.any{it.first=="upi"})"PENDING" else "PAID"}else counterPayment.uppercase(Locale.US);val totalWeightGrams=pendingLines.sumOf{line->val unit=line.optString("unit").trim().lowercase(Locale.US);val qty=line.optDouble("quantity");val match=Regex("^([0-9]+(?:[.][0-9]+)?)\\s*(kg|kgs|kilogram|kilograms|g|gm|gms|gram|grams)$").find(unit);when{match!=null->(match.groupValues[1].toDoubleOrNull()?:0.0)*qty*if(match.groupValues[2] in setOf("kg","kgs","kilogram","kilograms"))1000.0 else 1.0;unit in setOf("kg","kgs","kilogram","kilograms")->qty*1000.0;unit in setOf("g","gm","gms","gram","grams")->qty;else->0.0}};val totalPieces=pendingLines.sumOf{line->val unit=line.optString("unit").trim().lowercase(Locale.US);if(Regex("^[0-9]+(?:[.][0-9]+)?\\s*(kg|kgs|kilogram|kilograms|g|gm|gms|gram|grams)$").matches(unit)||unit in setOf("kg","kgs","kilogram","kilograms","g","gm","gms","gram","grams"))0.0 else line.optDouble("quantity")};return buildString{append("OFFLINE COUNTER BILL\n");append("Invoice: "+invoice+"\n");append("Bill No: "+number+"\n");append("Date: "+dateText+"\n");append("Customer: "+entry.optString("customer_name").ifBlank{"Walk-in Customer"}+"\n");if(entry.optString("customer_mobile").isNotBlank())append("Mobile: "+entry.optString("customer_mobile")+"\n");append("ITEM GRID (7 COLUMNS)\n");append("No. | Product Name\n");append("Qty | Kg/Piece | MRP | Selling Price | Amount\n");append("----------------------------------------\n");var totalMrp=0.0;var totalSavings=0.0;pendingLines.forEachIndexed{index,line->val qty=line.optDouble("quantity");val rate=line.optDouble("unit_price");val amount=qty*rate;val mrp=line.optDouble("mrp_snapshot",line.optDouble("mrp",line.optDouble("product_mrp",0.0)));val unit=line.optString("unit","Pcs").ifBlank{"Pcs"};val mrpAmount=if(mrp>0)mrp*qty else amount;totalMrp+=mrpAmount;totalSavings+=(mrpAmount-amount).coerceAtLeast(0.0);append((index+1).toString()+". "+line.optString("product_name")+"\n");append("Qty: "+line.optString("quantity")+" | "+unit+" | "+(if(mrp>0)"₹"+String.format(Locale.US,"%.2f",mrp) else "—")+" | ₹"+String.format(Locale.US,"%.2f",rate)+" | ₹"+String.format(Locale.US,"%.2f",amount)+"\n");append("----------------------------------------\n")};if(totalWeightGrams>0.0)append("Total Weight: "+String.format(Locale.US,"%.3f",totalWeightGrams/1000.0)+" kg\n");if(totalPieces>0.0)append("Total Pieces: "+String.format(Locale.US,"%.3f",totalPieces)+"\n");append("Total MRP: ₹"+String.format(Locale.US,"%.2f",totalMrp)+"\n");append("Discount / Savings: ₹"+String.format(Locale.US,"%.2f",totalSavings)+"\n");if(counterPreviousBalanceAmount>0.0)append("Pichla Bakaya: ₹"+String.format(Locale.US,"%.2f",counterPreviousBalanceAmount)+"\n");append("----------------------------------------\n");append("GRAND TOTAL: ₹"+String.format(Locale.US,"%.2f",billTotal)+"\n");append("Payment: "+counterMethod.uppercase(Locale.US)+" · "+status+"\n");if(counterNotes.isNotBlank())append("Note: "+counterNotes+"\n");if(counterMethod=="split"&&counterSplitRows.isNotEmpty())append("Breakdown: "+counterSplitRows.joinToString(" + "){it.first.uppercase(Locale.US)+" ₹"+String.format(Locale.US,"%.2f",it.second)}+"\n");append("Thank you! Visit again.")}};counterReceiptQr=counterBillUpiQr;counterReceiptQrAmount=if(counterReceiptQr!=null)counterQrPayableAmount else 0.0;counterReceipt=buildReceipt("LOCAL-"+entry.getString("client_bill_id").take(6).uppercase(Locale.US));try{val result=withContext(Dispatchers.IO){if(counterMethod=="split")api.createCounterSaleSplit(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("notes"),arr,paymentBreakdown,counterPreviousBalanceAmount,s)else api.createCounterSale(entry.getString("client_bill_id"),entry.optString("customer_name"),entry.optString("customer_mobile"),entry.optString("payment_method"),entry.optString("payment_status"),entry.optString("notes"),arr,counterPreviousBalanceAmount,s)};pendingCounterBills.removeAll{it.optString("client_bill_id")==entry.optString("client_bill_id")};persistPendingCounterBills();val billNo=result.optString("counter_number");val splitNote=if(counterMethod=="split")"\nPayment Breakdown: "+counterSplitRows.joinToString(" + "){it.first.uppercase(Locale.US)+" ₹"+ "%.2f".format(Locale.US,it.second)}else "";counterReceiptQr=counterBillUpiQr;counterReceiptQrAmount=if(counterReceiptQr!=null)counterQrPayableAmount else 0.0;counterReceipt=buildReceipt(billNo);counterSplitCash="0";counterSplitUpi="0";counterSplitCard="0";counterSplitCredit="0";message="Counter bill #$billNo saved."}catch(e:Exception){message="Bill offline queue mein safe hai. Counter se naya bill bana sakte hain; pending ko Sync Pending Bills se retry karein. ${e.message?: ""}"}finally{busy=false}}}){Text("Save Counter Bill")};OutlinedButton(enabled=!busy&&(counterLines.isNotEmpty()||counterPreviousBalance.isNotBlank()||counterPreviousBalanceAmount>0.0||counterName.isNotBlank()||counterMobile.isNotBlank()||counterNotes.isNotBlank()),onClick={counterLines=emptyList();counterPreviousBalance="";counterName="";counterMobile="";counterNotes="";counterMethod="cash";counterPayment="paid";counterSplitCash="0";counterSplitUpi="0";counterSplitCard="0";counterSplitCredit="0";counterReceipt=""},modifier=Modifier.weight(1f)){Text("Clear Bill")}}
       if(pendingCounterBills.isNotEmpty()){StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text("Pending offline bills: ${pendingCounterBills.size}",fontWeight=FontWeight.Bold);Text("Bills device par safe saved hain. Retry mein same bill ID use hogi.",style=MaterialTheme.typography.bodySmall);Button(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val count=syncPendingCounterBills(ss);message="$count pending counter bill(s) synced."}catch(e:Exception){message="Sync ruk gaya; baaki bills queue mein safe hain. ${e.message?: ""}"}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("Sync Pending Bills")}}}}
       Text("Recent counter bills",fontWeight=FontWeight.SemiBold)
       counterSales.take(10).forEach{sale->
        var counterBillFocused by remember(sale.optString("id")){mutableStateOf(false)}
        StorePremiumSurface(
         Modifier.fillMaxWidth().onFocusChanged{counterBillFocused=it.isFocused}.clickable{selectedCounterSale=JSONObject(sale.toString())},
         shape=RoundedCornerShape(20.dp)
        ){
         Box(Modifier.fillMaxWidth()){
          Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
           Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            Column(Modifier.weight(1f)){
             Text("Bill #${sale.optString("counter_number")}",fontWeight=FontWeight.Bold)
             Text(sale.optString("customer_name").ifBlank{"Walk-in"}+" • "+sale.optString("payment_method").uppercase(Locale.US)+" • "+sale.optString("payment_status"),style=MaterialTheme.typography.bodySmall)
            }
            Text("₹${sale.optString("total")}",fontWeight=FontWeight.Bold)
           }
           Text(if(sale.isNull("packing_verified_at"))"📦 Packing pending · Tap to verify" else "✓ Packing verified · ${sale.optInt("packing_bag_count")} theli/katte",style=MaterialTheme.typography.labelSmall,color=if(sale.isNull("packing_verified_at"))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
          }
          if(counterBillFocused)Box(Modifier.matchParentSize().border(2.dp,ComposeColor(0xFFC9A96E),RoundedCornerShape(20.dp)))
         }
        }
       }
     }
            "Festivals"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
       item{Text("Festival Campaign Manager",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Festival banner, dates aur selected products manage karein. Sirf active date range wale campaigns Customer app mein dikhenge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
       item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Saved campaigns",fontWeight=FontWeight.SemiBold);TextButton(enabled=!festivalLoading,onClick={val ss=session!!;scope.launch{festivalLoading=true;festivalError="";try{val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(ss)};festivalRows=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}}catch(e:Exception){festivalError=e.message?: "Load failed"}finally{festivalLoading=false}}}){Text(if(festivalLoading)"Loading…" else "Refresh")}}}
       if(festivalError.isNotBlank())item{Text(festivalError,color=MaterialTheme.colorScheme.error)}
       items(festivalRows,key={it.optString("id")}){row->StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(row.optString("title"),fontWeight=FontWeight.Bold);Text("${row.optString("start_date")} to ${row.optString("end_date")} • ${row.optJSONArray("store_festival_campaign_products")?.length()?:0} products • "+if(row.optBoolean("is_active"))"Active" else "Inactive",style=MaterialTheme.typography.bodySmall);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){TextButton(onClick={selectedFestivalImageUri=null;festivalEditId=row.optString("id");festivalTitle=row.optString("title");festivalSubtitle=row.optString("subtitle");festivalImageUrl=row.optString("image_url");festivalStartDate=row.optString("start_date");festivalEndDate=row.optString("end_date");festivalSortOrder=row.optString("sort_order","0");festivalActive=row.optBoolean("is_active");val links=row.optJSONArray("store_festival_campaign_products")?:JSONArray();festivalSelectedProducts=(0 until links.length()).mapNotNull{links.optJSONObject(it)?.optString("product_id")}.toSet()}){Text("Edit")};TextButton(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminPatch("store_festival_campaigns",row.optString("id"),JSONObject().put("is_active",!row.optBoolean("is_active")).put("updated_at",java.time.OffsetDateTime.now().toString()),ss)};val rows=withContext(Dispatchers.IO){api.adminFestivalCampaigns(ss)};festivalRows=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)};message="Festival campaign status updated."}catch(e:Exception){festivalError=e.message?: "Status update failed"}finally{busy=false}}}){Text(if(row.optBoolean("is_active"))"Deactivate" else "Activate")}}}}}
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
       items(waLines.indices.toList(),key={it}){index->val line=waLines[index];val waProductId=line.productId;LaunchedEffect(waProductId){if(waProductId.isNotBlank()&&!waPriceOptions.containsKey(waProductId)){try{val ss=session!!;val data=withContext(Dispatchers.IO){Pair(api.adminTable("store_product_pricing","custom_weight_enabled",ss,"&product_id=eq.$waProductId&limit=1"),api.adminTable("store_product_price_options","id,option_kind,label,weight_grams,price,mrp,is_active,sort_order",ss,"&product_id=eq.$waProductId&is_active=eq.true&order=sort_order.asc"))};waPriceOptions[waProductId]=(0 until data.second.length()).mapNotNull{data.second.optJSONObject(it)};waCustomWeightEnabled[waProductId]=data.first.optJSONObject(0)?.optBoolean("custom_weight_enabled",false)?:false}catch(e:Exception){waPriceOptions[waProductId]=emptyList();waCustomWeightEnabled[waProductId]=false;waStatus="Pricing options load nahi hui: ${e.message?:"Retry product selection"}"}}};val lineOptions=waPriceOptions[waProductId].orEmpty();StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text(line.rawName.ifBlank{"Choose product"},fontWeight=FontWeight.SemiBold);Box{OutlinedButton(onClick={waProductMenuIndex=index},modifier=Modifier.fillMaxWidth()){Text(products.firstOrNull{it.optString("id")==line.productId}?.optString("name_hi").takeUnless{it.isNullOrBlank()}?:products.firstOrNull{it.optString("id")==line.productId}?.optString("name_en")?:"Select matched product")};DropdownMenu(expanded=waProductMenuIndex==index,onDismissRequest={waProductMenuIndex=null}){products.filter{it.optBoolean("is_available",true)}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(productId=p.optString("id"),rawName=row.rawName.ifBlank{p.optString("name_en")},optionId="",grams="")else row};waProductMenuIndex=null})}}};if(lineOptions.isNotEmpty())Box{OutlinedButton(onClick={waOptionMenuIndex=index},modifier=Modifier.fillMaxWidth()){Text(lineOptions.firstOrNull{it.optString("id")==line.optionId}?.let{it.optString("label")+" • ₹"+it.optString("price")}?:"Base / loose price")};DropdownMenu(expanded=waOptionMenuIndex==index,onDismissRequest={waOptionMenuIndex=null}){DropdownMenuItem(text={Text("Base / loose price")},onClick={waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(optionId="")else row};waOptionMenuIndex=null});lineOptions.forEach{option->DropdownMenuItem(text={Text(option.optString("label")+" • ₹"+option.optString("price"))},onClick={waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(optionId=option.optString("id"),grams="")else row};waOptionMenuIndex=null})}}};if(waCustomWeightEnabled[waProductId]==true)OutlinedTextField(line.grams,{value->waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(grams=value.filter{ch->ch.isDigit()}.take(6),optionId=if(value.isNotBlank())"" else row.optionId)else row}},Modifier.fillMaxWidth(),label={Text("Loose weight (grams, optional)")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){OutlinedTextField(line.quantity,{value->waLines=waLines.mapIndexed{idx,row->if(idx==index)row.copy(quantity=value.filter{ch->ch.isDigit()||ch=='.'}.take(10))else row}},Modifier.weight(1f),label={Text("Quantity")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));TextButton(onClick={waLines=waLines.filterIndexed{idx,_->idx!=index}}){Text("Remove")}};Text(if(line.productId.isBlank())"Product match required" else "Matched • verify quantity and product",style=MaterialTheme.typography.labelSmall,color=if(line.productId.isBlank())MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)}}}
       item{Text(waStatus,style=MaterialTheme.typography.bodySmall,color=if(waStatus.contains("fail",true)||waStatus.contains("error",true))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)}
       item{Button(enabled=!busy&&waCustomerName.trim().length>=2&&waCustomerMobile.filter(Char::isDigit).length in 10..15&&waLines.isNotEmpty()&&waLines.all{it.productId.isNotBlank()&&(it.quantity.toDoubleOrNull()?:0.0)>0.0}&&(waOrderType!="home_delivery"||waDeliveryAddress.trim().length>=8)&&(!waSlotsEnabled||waSelectedSlotId.isNotBlank())&&(waOrderType!="pickup"||waSlotsEnabled||waPickupTime.isNotBlank()),modifier=Modifier.fillMaxWidth(),onClick={val ss=session!!;scope.launch{busy=true;waStatus="Creating verified WhatsApp order…";try{val itemArray=JSONArray();waLines.forEach{line->if(line.grams.isNotBlank()&&((line.grams.toIntOrNull()?:0)<=0||waCustomWeightEnabled[line.productId]!=true))throw IOException("Loose grams sirf custom-weight enabled product ke liye positive whole number mein bharein.");if(line.grams.isNotBlank()&&line.optionId.isNotBlank())throw IOException("Pack option aur loose grams ek saath select nahi kar sakte.");itemArray.put(JSONObject().put("product_id",line.productId).put("quantity",line.quantity.toDouble()).put("option_id",line.optionId.takeIf{it.isNotBlank()}?:JSONObject.NULL).put("custom_weight_grams",line.grams.toIntOrNull()?:JSONObject.NULL))};val selectedSlot=waSlots.firstOrNull{it.id==waSelectedSlotId};val payload=JSONObject().put("p_customer_name",waCustomerName.trim()).put("p_customer_mobile",waCustomerMobile.filter(Char::isDigit)).put("p_order_type",waOrderType).put("p_delivery_address",if(waOrderType=="home_delivery")waDeliveryAddress.trim() else JSONObject.NULL).put("p_pickup_time",if(waOrderType=="pickup")if(waSlotsEnabled)selectedSlot?.let{it.slotDate+" "+it.startTime}?:JSONObject.NULL else waPickupTime.trim() else JSONObject.NULL).put("p_payment_method",waPaymentMethod).put("p_customer_note",listOf("WhatsApp import",waCustomerNote.trim(),waRawMessage.trim().take(1200).takeIf{it.isNotBlank()}?.let{"Original message: $it"}).filterNotNull().filter{it.isNotBlank()}.joinToString(" • ")).put("p_items",itemArray).put("p_packing_preference",JSONObject()).put("p_delivery_slot_id",if(waSlotsEnabled)waSelectedSlotId else JSONObject.NULL);val result=withContext(Dispatchers.IO){api.createWhatsAppOrder(ss,payload)};if(result.optString("order_id").isBlank())throw IOException("Order confirmation ID missing.");waStatus="WhatsApp order #${result.optString("order_number")} successfully created.";waLines=emptyList();waRawMessage="";waCustomerNote="";loadAll(ss)}catch(e:Exception){waStatus=e.message?: "WhatsApp order create nahi hua."}finally{busy=false}}}){Text(if(busy)"Creating order…" else "Verify & Create Store Order")}}
      }
"Inventory"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Text("Inventory & Low Stock Alerts",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);OutlinedTextField(lowStockThreshold,{lowStockThreshold=it.filter(Char::isDigit).take(6)},label={Text("Low-stock threshold")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));Button(enabled=lowStockThreshold.toIntOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminPatch("store_inventory_settings","1",JSONObject().put("low_stock_threshold",lowStockThreshold.toInt()),ss)};message="Inventory threshold saved.";loadAll(ss)}catch(e:Exception){message=e.message?: "Threshold save failed"}finally{busy=false}}}){Text("Save threshold")}};item{LaunchedEffect(tab){if(tab=="Inventory"){restockRequestsLoading=true;restockRequestsError="";try{restockRequests=withContext(Dispatchers.IO){api.adminTable("store_restock_alerts","id,product_id,customer_mobile,status,created_at,sent_at",session!!,"&order=created_at.desc&limit=100")}}catch(e:Exception){restockRequestsError=e.message?: "Requests load nahi hui"}finally{restockRequestsLoading=false}}};Column(verticalArrangement=Arrangement.spacedBy(8.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Customer Product-Available Requests",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);Text("Notify Me requests aur notification status",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};TextButton(enabled=!restockRequestsLoading,onClick={val ss=session!!;scope.launch{restockRequestsLoading=true;restockRequestsError="";try{restockRequests=withContext(Dispatchers.IO){api.adminTable("store_restock_alerts","id,product_id,customer_mobile,status,created_at,sent_at",ss,"&order=created_at.desc&limit=100")}}catch(e:Exception){restockRequestsError=e.message?: "Requests load nahi hui"}finally{restockRequestsLoading=false}}}){Text("Refresh")}};if(restockRequestsLoading)LinearProgressIndicator(Modifier.fillMaxWidth());if(restockRequestsError.isNotBlank())Text(restockRequestsError,color=MaterialTheme.colorScheme.error);if(restockRequests.length()==0&&!restockRequestsLoading&&restockRequestsError.isBlank())AdminEmptyState("No stock alert requests","Customer kisi out-of-stock product par Notify Me dabayega to request yahan dikhegi.","↗");for(i in 0 until restockRequests.length()){val alert=restockRequests.optJSONObject(i)?:continue;val product=products.firstOrNull{it.optString("id")==alert.optString("product_id")};StoreGlassSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){Text(product?.optString("name_hi").takeUnless{it.isNullOrBlank()}?:product?.optString("name_en")?:"Product",fontWeight=FontWeight.Bold);Text("Customer: "+alert.optString("customer_mobile"),style=MaterialTheme.typography.bodySmall);Text("Requested: "+alert.optString("created_at").take(10),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)};AssistChip(onClick={},label={Text(if(alert.optString("status")=="sent")"Notified" else "Pending")})}}}}};item{AdminSmartReorderSuggestions(products,lowStockThreshold.toIntOrNull()?:5)};item{AdminSupplierPurchaseDraft(products,lowStockThreshold.toIntOrNull()?:5)};item{AdminBusinessInsights(products,lowStockThreshold.toIntOrNull()?:5,restockRequests)};item{AdminHindiBusinessAdvice(products,lowStockThreshold.toIntOrNull()?:5,restockRequests)};items(products.filter{it.optDouble("stock_qty")<=(lowStockThreshold.toDoubleOrNull()?:5.0)||(!it.isNull("expires_on")&&it.optString("expires_on").isNotBlank())},key={"inventory-"+it.optString("id")}){p->StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);AnimatedContent(targetState=p.optString("stock_qty"),label="admin-inventory-stock"){stock->Text("Stock: $stock • ${p.optString("unit")}")};if(p.optString("expires_on").isNotBlank())Text("Expiry: ${p.optString("expires_on")}")}}}}
     "Cashbook"->CashbookScreen(api,session!!){message=it}
     "Supplier Khata"->SupplierBillScanScreen(api,session!!){message=it}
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
         if(top.length()==0)AdminEmptyState("No product sales in this range","Date range badal kar dobara report load karein.","▤")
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
         if(daily.length()==0)AdminEmptyState("No daily breakdown available","Selected date range mein daily sales rows nahi mili.","▥")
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
      items(reviews,key={it.optString("id")}){r->StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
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
      if(reviews.isEmpty())item{AdminEmptyState("No product reviews yet","Customer product review bhejega to rating aur reply options yahan dikhenge.","☆")}
     }
     "Feedback"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Customer Feedback",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Website aur app se aaye customer suggestions aur ratings.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};TextButton(enabled=!adminDataLoading,onClick={loadAll(session!!)}){Text("Refresh")}}}
      items(customerFeedback,key={it.optString("id")}){row->
       val id=row.optString("id")
       StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){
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
      if(customerFeedback.isEmpty())item{AdminEmptyState("No customer feedback yet","Customer feedback submit karega to uska message aur reply controls yahan dikhenge.","♡")}
     }
     "Complaints"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Complaints • ${complaints.size}",fontWeight=FontWeight.Bold);TextButton(enabled=!adminDataLoading,onClick={val ss=session?:return@TextButton;scope.launch{adminDataLoading=true;try{complaints=withContext(Dispatchers.IO){val rows=api.adminComplaints(ss);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}};message="Complaints refreshed • ${complaints.size} records";loadFailed=false}catch(e:Exception){message="Complaints refresh failed: ${e.message?: "Please retry"}";loadFailed=true}finally{adminDataLoading=false}}}){Text("Refresh complaints")}}};if(complaintsLoadError)item{Column(verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Complaint data load nahi hui. Purana data safe rakha hai; dobara try karein.",color=MaterialTheme.colorScheme.error);OutlinedButton(enabled=!adminDataLoading,onClick={val ss=session?:return@OutlinedButton;scope.launch{adminDataLoading=true;try{complaints=withContext(Dispatchers.IO){val rows=api.adminComplaints(ss);(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}};complaintsLoadError=false;message="Complaints refreshed • ${complaints.size} records"}catch(e:Exception){complaintsLoadError=true;message="Complaints refresh failed: ${e.message?: "Please retry"}"}finally{adminDataLoading=false}}}){Text("Retry complaints")}}};if(complaints.isEmpty()&&!complaintsLoadError)item{StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){Text("📝",style=MaterialTheme.typography.headlineMedium);Text("No complaints to review",fontWeight=FontWeight.Bold);Text("Customer complaint submit karega to uski details aur resolution actions yahan milenge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary,textAlign=TextAlign.Center)}}};items(complaints,key={it.optString("id")}){c->StorePremiumSurface(Modifier.fillMaxWidth().animateItem().padding(bottom=8.dp),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(12.dp)){Text("Complaint #${c.optString("complaint_number")} • ${c.optString("status")}",fontWeight=FontWeight.Bold);Text("${c.optString("customer_name")} • ${c.optString("customer_mobile")}");Text(c.optString("item_name"));Text(c.optString("description"));c.optString("photo_url").takeIf{it.startsWith("http")}?.let{photo->AsyncImage(model=photo,contentDescription="Customer complaint photo",modifier=Modifier.fillMaxWidth().height(180.dp))};Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("received","under_review","resolved","rejected").forEach{status->TextButton(onClick={val ss=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminUpdateComplaint(c.optString("id"),status,c.optString("admin_note"),ss)};message="Complaint #${c.optString("complaint_number")} updated.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Complaint update failed"}}}){Text(status.replace("_"," "))}}}}}}}
     "Settings"->LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
      item{Text("Shop & Store Settings",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
      item{StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        Column(Modifier.weight(1f)){Text("Admin Biometric App Lock",fontWeight=FontWeight.Bold);Text(if(adminBiometricEnabled)"Fingerprint required when Admin opens or returns from background." else "Biometric lock is OFF. Admin opens without fingerprint.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
        Switch(checked=adminBiometricEnabled,onCheckedChange={enabled->
         val activity=context as? MainActivity
         if(activity==null)message="Security setting update nahi ho payi."
         else activity.requestAdminBiometricSetting(enabled){verified->if(verified){adminBiometricEnabled=enabled;message=if(enabled)"Admin biometric lock ON ho gaya." else "Admin biometric lock OFF ho gaya."}}
        })
       }
       Text("ON/OFF badalne ke liye registered fingerprint zaroori hai. Default setting ON hai; Customer App par koi asar nahi.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
      }}}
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
      if(adminNotifications.isEmpty()&&!adminNotificationsLoading&&!adminNotificationsError) item{AdminEmptyState("No notification history yet","Aapke bheje gaye customer broadcasts aur unka status yahan dikhega.","♢")}
      items(adminNotifications,key={it.optString("id")}){n->StorePremiumSurface(Modifier.fillMaxWidth().animateItem(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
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
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
  TextButton(modifier=Modifier.weight(1f),onClick={runCatching{
   orderReceiptDraft=buildAdminOrderReceiptText(o)
   val amount=o.optDouble("total",0.0)
   val pending=o.optString("payment_status","pending").lowercase(Locale.US)!="paid" && o.optString("order_status")!="cancelled"
   val payload=if(pending&&upiEnabled&&amount>0.0)createUpiPaymentPayload(upiId,payeeName,amount,"Yaseen Kirana order "+o.optString("order_number")) else null
   orderReceiptQr=payload?.let(::createOrderQrBitmap)
   orderReceiptQrAmount=if(payload!=null)amount else 0.0
   orderReceiptPdfLauncher.launch("Yaseen_Order_"+o.optString("order_number").ifBlank{"Invoice"}+".pdf")
  }.onFailure{message="Invoice PDF start nahi hui: "+(it.message?: "Retry karein.")}}){Text("Save Invoice PDF")}
  TextButton(modifier=Modifier.weight(1f),onClick={runCatching{
   val receipt=buildAdminOrderReceiptText(o)
   val amount=o.optDouble("total",0.0)
   val pending=o.optString("payment_status","pending").lowercase(Locale.US)!="paid" && o.optString("order_status")!="cancelled"
   val payload=if(pending&&upiEnabled&&amount>0.0)createUpiPaymentPayload(upiId,payeeName,amount,"Yaseen Kirana order "+o.optString("order_number")) else null
   val qr=payload?.let(::createOrderQrBitmap)
   val file=File(context.cacheDir,"yaseen_order_invoice_"+System.currentTimeMillis()+".pdf")
   try {
    file.outputStream().use{writeAdminReceiptPdf(it,receipt,counterReceiptLogo,qr,if(payload!=null)amount else 0.0)}
    val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
    val share=Intent(Intent.ACTION_SEND).apply{type="application/pdf";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store order invoice #"+o.optString("order_number"));addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)}
    context.startActivity(Intent.createChooser(share,"Share order invoice PDF"))
   } finally { qr?.recycle() }
  }.onFailure{message="Invoice share nahi hui: "+(it.message?: "Retry karein.")}}){Text("Share Invoice")}
 }
 if(o.optString("order_status")=="out_for_delivery"&&o.optString("order_type")=="home_delivery"){val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager;val gpsEnabled=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).any{runCatching{lm.isProviderEnabled(it)}.getOrDefault(false)};Text("🚚 Delivery location",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);if(trackingOrderId==o.optString("id"))Text("✓ Live location sharing active.",color=MaterialTheme.colorScheme.primary)else if(!fine&&!coarse){Text("Location permission chahiye. Allow karte hi sharing start ho jayegi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Button(onClick={pendingDeliveryLocationOrderId=o.optString("id");deliveryLocationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))},modifier=Modifier.fillMaxWidth()){Text("Allow & Start Location")}}else if(!gpsEnabled){Text("Phone ka GPS / Location off hai. On karke isi screen par wapas aayein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error);Button(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}},modifier=Modifier.fillMaxWidth()){Text("Enable Phone Location")}}else{Text("Location sharing start nahi hui. Dobara start karein.",style=MaterialTheme.typography.bodySmall);Button(onClick={trackingOrderId=o.optString("id")},modifier=Modifier.fillMaxWidth()){Text("Start Location")}}};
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
    val rows=withContext(Dispatchers.IO){api.adminTable("store_counter_sale_items","id,sale_id,product_name,unit,quantity,unit_price,mrp_snapshot",s,"&sale_id=eq.${sale.optString("id")}&order=created_at.asc")}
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
         HorizontalDivider()
     Text("Old bill receipt",fontWeight=FontWeight.Bold)
     Text("Saved bill ke items aur amounts se receipt banegi. Isse sale ya payment update nahi hoga.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
     Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
      OutlinedButton(enabled=counterPackingLines.isNotEmpty(),modifier=Modifier.weight(1f),onClick={counterReceipt=buildHistoricalCounterReceipt(sale,counterPackingLines);val breakdown=sale.optJSONArray("payment_breakdown")?:JSONArray();val due=if(sale.optString("payment_status")=="paid")0.0 else if(sale.optString("payment_method")=="upi")sale.optDouble("total") else if(sale.optString("payment_method")=="split")(0 until breakdown.length()).sumOf{breakdown.optJSONObject(it)?.takeIf{row->row.optString("method")=="upi"}?.optDouble("amount",0.0)?:0.0}else 0.0;val payload=if(upiEnabled&&due>0.0)createUpiPaymentPayload(upiId,payeeName,due,"Counter Bill #"+sale.optString("counter_number"))else null;counterReceiptQr=payload?.let(::createOrderQrBitmap);counterReceiptQrAmount=if(payload!=null)due else 0.0;selectedCounterSale=null;message="Old bill receipt opened below. Saved sale unchanged."}){Text("View Bill")}
      OutlinedButton(enabled=counterPackingLines.isNotEmpty(),modifier=Modifier.weight(1f),onClick={runCatching{val receipt=buildHistoricalCounterReceipt(sale,counterPackingLines);val breakdown=sale.optJSONArray("payment_breakdown")?:JSONArray();val due=if(sale.optString("payment_status")=="paid")0.0 else if(sale.optString("payment_method")=="upi")sale.optDouble("total") else if(sale.optString("payment_method")=="split")(0 until breakdown.length()).sumOf{breakdown.optJSONObject(it)?.takeIf{row->row.optString("method")=="upi"}?.optDouble("amount",0.0)?:0.0}else 0.0;val payload=if(upiEnabled&&due>0.0)createUpiPaymentPayload(upiId,payeeName,due,"Counter Bill #"+sale.optString("counter_number"))else null;val bitmap=createAdminReceiptBitmap(receipt,counterReceiptLogo,payload?.let(::createOrderQrBitmap),if(payload!=null)due else 0.0);val file=File(context.cacheDir,"yaseen_counter_bill_"+sale.optString("counter_number")+"_"+System.currentTimeMillis()+".png");file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);val send=Intent(Intent.ACTION_SEND).apply{type="image/png";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store Counter Bill #"+sale.optString("counter_number"));addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)};context.startActivity(Intent.createChooser(send,"Share old counter bill image"))}.onFailure{message="Old bill image share nahi hui: "+(it.message?:"Try again")}}){Text("Share Image")}
     }
     OutlinedButton(enabled=counterPackingLines.isNotEmpty(),modifier=Modifier.fillMaxWidth(),onClick={runCatching{val receipt=buildHistoricalCounterReceipt(sale,counterPackingLines);val breakdown=sale.optJSONArray("payment_breakdown")?:JSONArray();val due=if(sale.optString("payment_status")=="paid")0.0 else if(sale.optString("payment_method")=="upi")sale.optDouble("total") else if(sale.optString("payment_method")=="split")(0 until breakdown.length()).sumOf{breakdown.optJSONObject(it)?.takeIf{row->row.optString("method")=="upi"}?.optDouble("amount",0.0)?:0.0}else 0.0;val payload=if(upiEnabled&&due>0.0)createUpiPaymentPayload(upiId,payeeName,due,"Counter Bill #"+sale.optString("counter_number"))else null;val file=File(context.cacheDir,"yaseen_counter_bill_"+sale.optString("counter_number")+"_"+System.currentTimeMillis()+".pdf");file.outputStream().use{writeAdminReceiptPdf(it,receipt,counterReceiptLogo,payload?.let(::createOrderQrBitmap),if(payload!=null)due else 0.0)};val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);val send=Intent(Intent.ACTION_SEND).apply{type="application/pdf";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store Counter Bill #"+sale.optString("counter_number"));addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)};context.startActivity(Intent.createChooser(send,"Share old counter bill PDF"))}.onFailure{message="Old bill PDF share nahi hui: "+(it.message?:"Try again")}}){Text("Share PDF / WhatsApp")}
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
 if(showAddProduct){AlertDialog(onDismissRequest={showAddProduct=false},title={Text("Add Product")},text={Column(Modifier.heightIn(max=500.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(newProductEn,{newProductEn=it},label={Text("English product name")});OutlinedTextField(newProductHi,{newProductHi=it},label={Text("Hindi product name")});OutlinedTextField(newProductSlug,{newProductSlug=it},label={Text("Unique slug")});Box{OutlinedButton(onClick={newProductCategoryMenu=true},modifier=Modifier.fillMaxWidth()){Text(categories.firstOrNull{it.optString("id")==newProductCategoryId}?.optString("name_hi").orEmpty().ifBlank{categories.firstOrNull{it.optString("id")==newProductCategoryId}?.optString("name_en")?:"Select category"})};DropdownMenu(expanded=newProductCategoryMenu,onDismissRequest={newProductCategoryMenu=false}){categories.sortedWith(compareBy<JSONObject>{it.optString("parent_id").takeUnless{v->v=="null"}.orEmpty()}.thenBy{it.optInt("sort_order")}).forEach{cat->val isSub=cat.optString("parent_id").isNotBlank()&&cat.optString("parent_id")!="null";DropdownMenuItem(text={Text((if(isSub)"↳ " else "")+cat.optString("name_hi").ifBlank{cat.optString("name_en")})},onClick={newProductCategoryId=cat.optString("id");newProductCategoryMenu=false})}}};OutlinedButton(enabled=!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val cat=categories.firstOrNull{it.optString("id")==newProductCategoryId};val fields=JSONObject().put("name_en",newProductEn).put("name_hi",newProductHi).put("brand","").put("unit",newProductUnit).put("category_en",cat?.optString("name_en")?:"").put("category_hi",cat?.optString("name_hi")?:"").put("keywords",newProductKeywords);val result=withContext(Dispatchers.IO){api.generateStoreDescription("product",fields,ss)};newProductDesc=result.getString("hi");newProductDescEn=result.getString("en");message="Hindi aur English product description ready. Save se pehle review karein."}catch(ex:Exception){message=ex.message?: "AI description generate nahi hui."}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("✨ Generate Hindi + English Description")};OutlinedTextField(newProductDesc,{newProductDesc=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(newProductDescEn,{newProductDescEn=it},label={Text("English description")},minLines=2);OutlinedTextField(newProductPrice,{newProductPrice=it},label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductStock,{newProductStock=it},label={Text("Opening stock")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Box(Modifier.fillMaxWidth()){OutlinedButton(onClick={newProductUnitMenu=true},modifier=Modifier.fillMaxWidth()){Text("Unit: $newProductUnit ▾")};DropdownMenu(expanded=newProductUnitMenu,onDismissRequest={newProductUnitMenu=false}){listOf("piece","kg","gram","ltr","ml","packet","bottle","dozen","box","bag","Other (custom)").forEach{unit->DropdownMenuItem(text={Text(unit)},onClick={newProductUnit=unit;newProductUnitMenu=false})}}};OutlinedButton(onClick={productImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedProductImageUri==null)"Choose product photo from gallery" else "Photo selected • choose another")};AnimatedVisibility(visible=selectedProductImageUri!=null,enter=fadeIn()+slideInVertically(initialOffsetY={it/4})){Column(verticalArrangement=Arrangement.spacedBy(5.dp)){AsyncImage(model=selectedProductImageUri,contentDescription="Selected product photo preview",modifier=Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop);Text("Selected photo preview • Upload hoga jab aap Save Product dabayenge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}};OutlinedTextField(newProductImage,{newProductImage=it},label={Text("Or paste image URL")});OutlinedTextField(newProductSku,{newProductSku=it},label={Text("SKU / Barcode")});OutlinedButton(enabled=!busy,onClick={GmsBarcodeScanning.getClient(context).startScan().addOnSuccessListener{barcode->val code=barcode.rawValue.orEmpty().trim();if(code.isNotBlank()){newProductSku=code;message="Barcode SKU field mein fill ho gaya."}else message="Barcode read nahi hua."}.addOnCanceledListener{message="Barcode scan cancelled."}.addOnFailureListener{message=it.message?:"Barcode scanner unavailable."}},modifier=Modifier.fillMaxWidth()){Text("▦ Scan barcode")};OutlinedButton(enabled=!busy,onClick={productScanTarget="add";runCatching{val photoFile=File(context.cacheDir,"product-ocr-${UUID.randomUUID()}.jpg");counterOcrPhotoFile=photoFile;val photoUri=FileProvider.getUriForFile(context,"${context.packageName}.fileprovider",photoFile);val intent=Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT,photoUri).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION);if(intent.resolveActivity(context.packageManager)==null)throw IOException("Camera app available nahi hai.");counterOcrPhotoLauncher.launch(intent)}.onFailure{message="Camera start nahi hua: ${it.message?: "Retry karein."}"}},modifier=Modifier.fillMaxWidth()){Text("▧ Read packet name (no barcode)")};OutlinedTextField(newProductPurchaseCost,{newProductPurchaseCost=it},label={Text("Purchase cost per unit")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductExpiry,{newProductExpiry=it},label={Text("Expiry date YYYY-MM-DD (optional)")});OutlinedTextField(newProductKeywords,{newProductKeywords=it},label={Text("Search keywords")})}},confirmButton={Button(enabled=newProductEn.isNotBlank()&&newProductPrice.toDoubleOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val slug=newProductSlug.ifBlank{newProductEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')};val uploadedImageUrl=selectedProductImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("products/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",ss)}};val body=JSONObject().put("name_en",newProductEn.trim()).put("name_hi",newProductHi.trim()).put("slug",slug).put("category_id",if(newProductCategoryId.isBlank())JSONObject.NULL else newProductCategoryId).put("description_hi",newProductDesc).put("description_en",newProductDescEn).put("price",newProductPrice.toDouble()).put("stock_qty",newProductStock.toDoubleOrNull()?:0.0).put("unit",newProductUnit.ifBlank{"piece"}).put("image_url",uploadedImageUrl?:newProductImage.ifBlank{JSONObject.NULL}).put("sku",newProductSku.ifBlank{JSONObject.NULL}).put("purchase_cost",newProductPurchaseCost.toDoubleOrNull()?:JSONObject.NULL).put("expires_on",newProductExpiry.ifBlank{JSONObject.NULL}).put("search_keywords",JSONArray(newProductKeywords.split(Regex("[,،]")).map{it.trim()}.filter{it.isNotBlank()}.distinct()));withContext(Dispatchers.IO){api.adminInsert("store_products",body,ss)};showAddProduct=false;selectedProductImageUri=null;newProductEn="";newProductHi="";newProductSlug="";newProductCategoryId="";newProductPrice="";newProductStock="0";newProductDesc="";newProductDescEn="";newProductImage="";newProductSku="";newProductPurchaseCost="";newProductExpiry="";newProductKeywords="";newProductUnit="piece";newProductUnitMenu=false;message="Product added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Product save failed"}finally{busy=false}}}){Text("Save Product")}},dismissButton={TextButton(onClick={showAddProduct=false}){Text("Cancel")}})}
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
 if(editProduct!=null){val p=editProduct!!;AlertDialog(onDismissRequest={if(!busy){editProduct=null;selectedProductImageUri=null}},title={Text("Quick Edit • ${p.optString("name_hi").ifBlank{p.optString("name_en")}}")},text={Column(Modifier.fillMaxWidth().heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(editNameEn,{editNameEn=it},Modifier.fillMaxWidth(),label={Text("English name")});OutlinedTextField(editNameHi,{editNameHi=it},Modifier.fillMaxWidth(),label={Text("Hindi name")});OutlinedTextField(editDescription,{editDescription=it},Modifier.fillMaxWidth(),label={Text("Hindi description")},minLines=2);OutlinedButton(onClick={editDescription=buildHindiProductDescription(editNameHi.ifBlank{editNameEn},editUnit,editKeywords)},modifier=Modifier.fillMaxWidth()){Text("Hindi description taiyar karein")};OutlinedTextField(editPrice,{editPrice=it},Modifier.fillMaxWidth(),label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editMrp,{editMrp=it},Modifier.fillMaxWidth(),label={Text("MRP (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editStock,{editStock=it},Modifier.fillMaxWidth(),label={Text("Stock quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Box(Modifier.fillMaxWidth()){OutlinedButton(onClick={editUnitMenu=true},modifier=Modifier.fillMaxWidth()){Text("Unit: $editUnit ▾")};DropdownMenu(expanded=editUnitMenu,onDismissRequest={editUnitMenu=false}){DropdownMenuItem(text={Text("piece")},onClick={editUnit="piece";editUnitMenu=false});DropdownMenuItem(text={Text("kg")},onClick={editUnit="kg";editUnitMenu=false});DropdownMenuItem(text={Text("gram")},onClick={editUnit="gram";editUnitMenu=false});DropdownMenuItem(text={Text("ltr")},onClick={editUnit="ltr";editUnitMenu=false});DropdownMenuItem(text={Text("ml")},onClick={editUnit="ml";editUnitMenu=false});DropdownMenuItem(text={Text("packet")},onClick={editUnit="packet";editUnitMenu=false});DropdownMenuItem(text={Text("bottle")},onClick={editUnit="bottle";editUnitMenu=false});DropdownMenuItem(text={Text("dozen")},onClick={editUnit="dozen";editUnitMenu=false});DropdownMenuItem(text={Text("box")},onClick={editUnit="box";editUnitMenu=false});DropdownMenuItem(text={Text("bag")},onClick={editUnit="bag";editUnitMenu=false});DropdownMenuItem(text={Text("Other (custom)")},onClick={editUnit="Other (custom)";editUnitMenu=false})}};OutlinedButton(onClick={productImagePicker.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(if(selectedProductImageUri==null)"Choose replacement photo from gallery" else "New photo selected • choose another")};AnimatedVisibility(visible=selectedProductImageUri!=null,enter=fadeIn()+slideInVertically(initialOffsetY={it/4})){Column(verticalArrangement=Arrangement.spacedBy(5.dp)){AsyncImage(model=selectedProductImageUri,contentDescription="Replacement product photo preview",modifier=Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)),contentScale=androidx.compose.ui.layout.ContentScale.Crop);Text("New photo preview • Existing photo sirf successful Save ke baad replace hogi.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}};OutlinedTextField(editImageUrl,{editImageUrl=it},Modifier.fillMaxWidth(),label={Text("Or paste image URL")});OutlinedTextField(editSku,{editSku=it},Modifier.fillMaxWidth(),label={Text("SKU / Barcode")});OutlinedButton(enabled=!busy,onClick={GmsBarcodeScanning.getClient(context).startScan().addOnSuccessListener{barcode->val code=barcode.rawValue.orEmpty().trim();if(code.isNotBlank()){editSku=code;message="Barcode existing product ke SKU field mein fill ho gaya."}else message="Barcode read nahi hua."}.addOnCanceledListener{message="Barcode scan cancelled."}.addOnFailureListener{message=it.message?:"Barcode scanner unavailable."}},modifier=Modifier.fillMaxWidth()){Text("▦ Scan barcode")};OutlinedTextField(editPurchaseCost,{editPurchaseCost=it},Modifier.fillMaxWidth(),label={Text("Purchase cost per unit")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editExpiry,{editExpiry=it},Modifier.fillMaxWidth(),label={Text("Expiry date YYYY-MM-DD (optional)")});OutlinedTextField(editKeywords,{editKeywords=it},Modifier.fillMaxWidth(),label={Text("Search keywords")})}},confirmButton={Button(enabled=!busy&&editNameEn.isNotBlank()&&(editPrice.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editStock.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editMrp.isBlank()||editMrp.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editPurchaseCost.isBlank()||editPurchaseCost.toDoubleOrNull()?.let{it.isFinite()&&it>=0.0}==true)&&(editExpiry.isBlank()||runCatching{java.time.LocalDate.parse(editExpiry.trim())}.isSuccess)&&(editImageUrl.isBlank()||editImageUrl.startsWith("https://")),onClick={scope.launch{busy=true;try{val uploadedImageUrl=selectedProductImageUri?.let{uri->withContext(Dispatchers.IO){api.uploadProductImage("products/${UUID.randomUUID()}.jpg",prepareProductImage(context,uri),"image/jpeg",session!!)}};val body=JSONObject().put("name_en",editNameEn.trim()).put("name_hi",editNameHi.trim()).put("description_hi",editDescription).put("price",editPrice.toDouble()).put("mrp",editMrp.toDoubleOrNull()?:JSONObject.NULL).put("stock_qty",editStock.toDouble()).put("unit",editUnit.ifBlank{"piece"}).put("image_url",uploadedImageUrl?:editImageUrl.ifBlank{JSONObject.NULL}).put("sku",editSku.ifBlank{JSONObject.NULL}).put("purchase_cost",editPurchaseCost.toDoubleOrNull()?:JSONObject.NULL).put("expires_on",editExpiry.ifBlank{JSONObject.NULL}).put("search_keywords",JSONArray(editKeywords.split(Regex("[,،]")).map{it.trim()}.filter{it.isNotBlank()}.distinct()));val savedRows=withContext(Dispatchers.IO){JSONArray(api.adminPatch("store_products",p.optString("id"),body,session!!))};val savedProduct=savedRows.optJSONObject(0)?:throw IOException("Save response mein updated product nahi mila. Dobara try karein.");if(savedProduct.optString("name_en")!=editNameEn.trim()||kotlin.math.abs(savedProduct.optDouble("price")-editPrice.toDouble())>0.009||kotlin.math.abs(savedProduct.optDouble("stock_qty")-editStock.toDouble())>0.009)throw IOException("Database ne updated values confirm nahi ki. Product ko dobara load karke check karein.");products=products.map{if(it.optString("id")==p.optString("id"))JSONObject(savedProduct.toString()) else it};val oldStock=p.optDouble("stock_qty",0.0);val newStock=editStock.toDoubleOrNull()?:0.0;val restockSent=if(oldStock<=0.0&&newStock>0.0&&p.optBoolean("is_available",true))runCatching{withContext(Dispatchers.IO){api.notifyRestockAlerts(p.optString("id"),session!!).optInt("sent",0)}}.getOrDefault(-1) else 0;editProduct=null;selectedProductImageUri=null;message="Product updated."+if(restockSent>0)" • $restockSent restock notifications sent" else if(restockSent<0)" • Restock notification delivery could not be confirmed" else "";loadAll(session!!)}catch(e:Exception){message=e.message?: "Save failed"}finally{busy=false}}}){Text(if(busy)"Saving..." else "Save Changes")}},dismissButton={TextButton(enabled=!busy,onClick={editProduct=null;selectedProductImageUri=null}){Text("Cancel")}})}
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
 Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
   Text("Business snapshot",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
   Text(today.format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy",java.util.Locale.ENGLISH)),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
   StorePremiumSurface(Modifier.weight(1f).animateContentSize(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){Text("Today's orders",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary);Text(todayOrders.size.toString(),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)}}
   StorePremiumSurface(Modifier.weight(1f).animateContentSize(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){Text("Customers",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary);Text(uniqueCustomers.toString(),style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)}}
  }
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
   StorePremiumSurface(Modifier.weight(1f).animateContentSize(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){Text("Completed order sales",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary);Text(money.format(completedRevenue),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
   StorePremiumSurface(Modifier.weight(1f).animateContentSize(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){Text("Recent counter sales (last 30 bills)",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary);Text(money.format(counterRevenue),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}}
  }
  StorePremiumSurface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)){Column(Modifier.padding(12.dp)){Text("Average completed order value",style=MaterialTheme.typography.labelMedium);Text(money.format(averageCompleted),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Based on ${completedOrders.size} completed orders. Counter sales shown separately.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
 }
}
private fun buildAdminOrderReceiptText(order: JSONObject): String {
    val orderNumber = order.optString("order_number").ifBlank { order.optString("id").take(8).uppercase(Locale.US) }
    val date = order.optString("created_at").replace("T", " ").take(16)
    val customer = order.optString("customer_name").ifBlank { "Customer" }
    val mobile = order.optString("customer_mobile")
    val address = order.optString("delivery_address")
    val orderType = order.optString("order_type").replace('_', ' ').uppercase(Locale.US)
    val lines = order.optJSONArray("items") ?: JSONArray()
    val out = StringBuilder()
    out.append("ORDER INVOICE\n")
    out.append("Bill No: ").append(orderNumber).append("\n")
    if (date.isNotBlank()) out.append("Date: ").append(date).append("\n")
    out.append("Customer: ").append(customer).append("\n")
    if (mobile.isNotBlank()) out.append("Mobile: ").append(mobile).append("\n")
    out.append("Order Type: ").append(orderType).append("\n")
    if (orderType == "PICKUP" && order.optString("pickup_time").isNotBlank()) out.append("Pickup: ").append(order.optString("pickup_time")).append("\n")
    if (address.isNotBlank()) out.append("Address: ").append(address).append("\n")
    if (order.optString("delivery_slot_label").isNotBlank()) out.append("Delivery Slot: ").append(order.optString("delivery_slot_label")).append("\n")
    out.append("ITEM GRID (7 COLUMNS)\n")
    out.append("No. | Product Name\n")
    out.append("Qty | Kg/Piece | MRP | Selling Price | Amount\n")
    out.append("----------------------------------------\n")
    var totalMrp = 0.0
    var totalSavings = 0.0
    var totalKg = 0.0
    var totalPieces = 0.0
    var itemsSubtotal = 0.0
    for (i in 0 until lines.length()) {
        val item = lines.optJSONObject(i) ?: continue
        val name = item.optString("product_name").ifBlank { "Item" }
        val qty = item.optDouble("quantity", 0.0).coerceAtLeast(0.0)
        val unit = item.optString("unit", "Pcs").ifBlank { "Pcs" }
        val selling = item.optDouble("unit_price", item.optDouble("price", 0.0)).coerceAtLeast(0.0)
        val mrp = item.optDouble("mrp", item.optDouble("product_mrp", 0.0)).coerceAtLeast(0.0)
        val amount = item.optDouble("line_total", item.optDouble("total", qty * selling)).takeIf { it >= 0.0 } ?: (qty * selling)
        val unitLower = unit.trim().lowercase(Locale.US)
        val sized = Regex("""(\d+(?:\.\d+)?)\s*(kg|kgs|g|gm|gram|grams)\b""").find(unitLower)
        val weightFactor = when {
            sized != null -> sized.groupValues[1].toDoubleOrNull()?.let { it * if (sized.groupValues[2].startsWith("kg")) 1.0 else 0.001 }
            unitLower in listOf("kg", "kgs") -> 1.0
            unitLower in listOf("g", "gm", "gram", "grams") -> 0.001
            else -> null
        }
        if (weightFactor != null) totalKg += qty * weightFactor else totalPieces += qty
        val mrpAmount = if (mrp > 0.0) mrp * qty else amount
        totalMrp += mrpAmount
        totalSavings += (mrpAmount - amount).coerceAtLeast(0.0)
        itemsSubtotal += amount
        out.append(i + 1).append(". ").append(name).append("\n")
        out.append("Qty: ").append(String.format(Locale.US, "%.3f", qty).trimEnd('0').trimEnd('.'))
            .append(" | ").append(unit).append(" | ").append(if (mrp > 0.0) "₹" + String.format(Locale.US, "%.2f", mrp) else "—")
            .append(" | ₹").append(String.format(Locale.US, "%.2f", selling))
            .append(" | ₹").append(String.format(Locale.US, "%.2f", amount)).append("\n")
        out.append("------------------------------------\n")
    }
    val total = order.optDouble("total", itemsSubtotal).coerceAtLeast(0.0)
    val adjustment = total - itemsSubtotal
    out.append("Total Weight: ").append(String.format(Locale.US, "%.3f", totalKg)).append(" Kg")
        .append(" | Total Pieces: ").append(String.format(Locale.US, "%.2f", totalPieces)).append("\n")
    out.append("Total MRP: ₹").append(String.format(Locale.US, "%.2f", totalMrp)).append("\n")
    out.append("Discount / Savings: ₹").append(String.format(Locale.US, "%.2f", totalSavings)).append("\n")
    out.append("Items Subtotal: ₹").append(String.format(Locale.US, "%.2f", itemsSubtotal)).append("\n")
    if (adjustment > 0.009) out.append("Delivery / Other Charges: ₹").append(String.format(Locale.US, "%.2f", adjustment)).append("\n")
    else if (adjustment < -0.009) out.append("Order Adjustment: ₹").append(String.format(Locale.US, "%.2f", adjustment)).append("\n")
    out.append("GRAND TOTAL: ₹").append(String.format(Locale.US, "%.2f", total)).append("\n")
    out.append("Payment: ").append(order.optString("payment_method").replace('_', ' ').uppercase(Locale.US))
        .append(" / ").append(order.optString("payment_status", "pending").replace('_', ' ').uppercase(Locale.US)).append("\n")
    out.append("Thank You • Visit Again • Pali Home Delivery")
    return out.toString()
}

private fun writeAdminReceiptPdf(output: java.io.OutputStream, rawText: String, logo: Bitmap? = null, qr: Bitmap? = null, qrAmount: Double = 0.0) {
    val receiptBitmap = createAdminReceiptBitmap(rawText, logo, qr, qrAmount)
    // Match the 148 mm A5 receipt width used by the web counter print layout.
    // The source bitmap is rendered at 3x logical resolution, so this keeps
    // the PDF sharp while avoiding an oversized 254 mm-wide print page.
    val pageWidth = 420
    val pageHeight = ((receiptBitmap.height.toFloat() / 3f) * (pageWidth.toFloat() / 720f)).toInt().coerceAtLeast(420)
    val document = PdfDocument()
    try {
        val page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
        page.canvas.drawColor(Color.WHITE)
        page.canvas.drawBitmap(
            receiptBitmap,
            android.graphics.Rect(0, 0, receiptBitmap.width, receiptBitmap.height),
            android.graphics.RectF(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat()),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        document.finishPage(page)
        document.writeTo(output)
    } finally {
        document.close()
        receiptBitmap.recycle()
    }
}
private fun prepareProductImage(context:android.content.Context,uri:Uri):ByteArray {
 val maxSide=1600
 val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
 context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)}
  ?:throw IOException("Selected photo read nahi ho payi.")
 if(bounds.outWidth<=0||bounds.outHeight<=0)throw IOException("Selected photo valid image nahi hai.")
 val largestSide=maxOf(bounds.outWidth,bounds.outHeight)
 var sampleSize=1
 while(largestSide/sampleSize>maxSide*2&&sampleSize<=Int.MAX_VALUE/2)sampleSize*=2
 val decodeOptions=BitmapFactory.Options().apply{inSampleSize=sampleSize}
 val source=context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,decodeOptions)}
  ?:throw IOException("Selected photo decode nahi ho payi.")
 var scaled:Bitmap?=null
 try{
  val scale=minOf(1f,maxSide.toFloat()/maxOf(source.width,source.height))
  val bitmap=if(scale<1f)Bitmap.createScaledBitmap(source,(source.width*scale).toInt().coerceAtLeast(1),(source.height*scale).toInt().coerceAtLeast(1),true).also{scaled=it}else source
  val output=ByteArrayOutputStream()
  if(!bitmap.compress(Bitmap.CompressFormat.JPEG,84,output))throw IOException("Photo compress nahi ho payi.")
  val bytes=output.toByteArray()
  if(bytes.size>5*1024*1024)throw IOException("Photo 5 MB se badi hai. Chhoti image select karein.")
  return bytes
 }finally{
  if(scaled!=null&&scaled!==source&&!scaled!!.isRecycled)scaled!!.recycle()
  if(!source.isRecycled)source.recycle()
 }
}

@Composable private fun SimpleAdminList(rows:List<JSONObject>,primary:String,secondary:String,onToggle:(JSONObject)->Unit){
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  items(rows){x->
   var rowFocused by remember { mutableStateOf(false) }
   val rowShape = RoundedCornerShape(20.dp)
   StorePremiumSurface(
    Modifier.fillMaxWidth().onFocusChanged { rowFocused = it.hasFocus }.animateItem().animateContentSize(),
    shape = rowShape
   ){
    Box(Modifier.fillMaxWidth()){
     Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){
      Column(Modifier.weight(1f)){
       Text(x.optString(primary).ifBlank{x.optString(secondary)},fontWeight=FontWeight.Bold)
       if(x.has(secondary))Text(x.optString(secondary),style=MaterialTheme.typography.bodySmall)
       Text(if(x.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)
      }
      if(x.has("is_active"))TextButton(onClick={onToggle(x)}){Text(if(x.optBoolean("is_active"))"Deactivate" else "Activate")}
     }
     if(rowFocused)Box(Modifier.matchParentSize().border(2.dp,ComposeColor(0xFFC9A96E),rowShape))
    }
   }
  }
 }
}

// Reusable premium Admin workspace surfaces. Visual helpers only; data/actions remain untouched.
private fun adminPremiumPanelModifier(): Modifier = Modifier
    .clip(RoundedCornerShape(20.dp))
    .border(1.dp, ComposeColor(0xFFE3E8DE), RoundedCornerShape(20.dp))
    .background(Brush.linearGradient(listOf(ComposeColor(0xFFFFFFFF), ComposeColor(0xFFF7F9F3))))

private fun adminPremiumRowModifier(): Modifier = Modifier
    .clip(RoundedCornerShape(15.dp))
    .border(1.dp, ComposeColor(0xFFE5E9DF), RoundedCornerShape(15.dp))
    .background(ComposeColor(0xFFFCFDF9))

private fun adminPremiumActionModifier(): Modifier = Modifier
    .clip(RoundedCornerShape(13.dp))
    .border(1.dp, ComposeColor(0xFFDCE5DA), RoundedCornerShape(13.dp))
