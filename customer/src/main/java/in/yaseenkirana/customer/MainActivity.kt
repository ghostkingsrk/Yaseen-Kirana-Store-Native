package com.yaseen.kirana.customer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.speech.RecognizerIntent
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import android.location.LocationManager
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject


private val grocerySearchAliases = mapOf(
    "atta" to listOf("aata", "aataa", "आटा", "flour", "wheat flour"),
    "aata" to listOf("atta", "आटा", "flour"),
    "sugar" to listOf("chini", "cheeni", "shakkar", "sakkar", "चीनी", "शक्कर"),
    "chini" to listOf("sugar", "cheeni", "shakkar", "चीनी"),
    "shakkar" to listOf("sugar", "chini", "शक्कर", "चीनी"),
    "dal" to listOf("daal", "दाल", "pulse", "pulses"),
    "daal" to listOf("dal", "दाल", "pulses"),
    "rice" to listOf("chawal", "chaval", "चावल"),
    "chawal" to listOf("rice", "चावल"),
    "oil" to listOf("tel", "तेल"),
    "salt" to listOf("namak", "नमक"),
    "turmeric" to listOf("haldi", "हल्दी"),
    "haldi" to listOf("turmeric", "हल्दी"),
    "coriander" to listOf("dhania", "धनिया"),
    "jeera" to listOf("cumin", "जीरा"),
    "gehu" to listOf("gehun", "गेहूं", "गेहूँ", "wheat"),
    "ghee" to listOf("घी", "clarified butter"),
    "milk" to listOf("doodh", "दूध"),
    "tea" to listOf("chai", "चाय"),
    "soap" to listOf("sabun", "साबुन"),
    "biscuit" to listOf("cookie", "बिस्कुट"),
    "onion" to listOf("pyaz", "प्याज"),
    "potato" to listOf("aloo", "आलू"),
    "tomato" to listOf("tamatar", "टमाटर"),
    "paneer" to listOf("पनीर"),
    "curd" to listOf("dahi", "दही", "yogurt")
)
private fun normalizeGroceryText(value:String):String =
    value.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]")," ").replace(Regex("\\s+")," ").trim()
private fun editDistanceAtMostOne(a:String,b:String):Boolean {
    if(kotlin.math.abs(a.length-b.length)>1)return false
    if(a==b)return true
    var i=0;var j=0;var edits=0
    while(i<a.length&&j<b.length){
        if(a[i]==b[j]){i++;j++}else{edits++;if(edits>1)return false;if(a.length>b.length)i++ else if(b.length>a.length)j++ else {i++;j++}}
    }
    if(i<a.length||j<b.length)edits++
    return edits<=1
}
private fun matchesGrocerySearch(product:StoreProduct,query:String):Boolean {
    val terms=normalizeGroceryText(query).split(" ").filter{it.isNotBlank()}
    if(terms.isEmpty())return true
    val words=normalizeGroceryText(listOf(product.nameEn,product.nameHi,product.descriptionHi,product.brand.orEmpty()).joinToString(" ")).split(" ").filter{it.isNotBlank()}
    return terms.all { term ->
        val reverseVariants=grocerySearchAliases.filterValues { aliases -> aliases.any { normalizeGroceryText(it)==term } }.keys
        val variants=(grocerySearchAliases[term]?:emptyList())+reverseVariants+term
        variants.any { alias -> words.any { word -> word.contains(alias)||alias.contains(word)||(minOf(word.length,alias.length)>=4&&editDistanceAtMostOne(word,alias)) } }
    }
}
private data class StoreCartLine(val productId:String,val optionId:String?,val customWeightGrams:Int?,val quantity:Int)
private data class StoreCartLineEntry(val key:String,val line:StoreCartLine,val product:StoreProduct)
private fun storeCartLineKey(productId:String,optionId:String?,grams:Int?) = productId + "|" + (optionId ?: "") + "|" + (grams?.toString() ?: "")

private fun compressPhotoBitmapBase64(source:Bitmap):String {
    val scale=minOf(1f,1024f/maxOf(source.width,source.height).toFloat())
    val bitmap=if(scale<1f)Bitmap.createScaledBitmap(source,(source.width*scale).toInt().coerceAtLeast(1),(source.height*scale).toInt().coerceAtLeast(1),true) else source
    val out=ByteArrayOutputStream()
    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,82,out))throw IOException("Photo compress nahi ho payi.")
    if(bitmap!==source)bitmap.recycle()
    return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)
}

private fun compressPhotoBytes(context:android.content.Context,uri:Uri):ByteArray {
    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it,null,bounds) }
    if(bounds.outWidth<=0||bounds.outHeight<=0)throw IOException("Photo read nahi ho payi.")
    val sample=maxOf(1,maxOf(bounds.outWidth,bounds.outHeight)/2048)
    val options=BitmapFactory.Options().apply{inSampleSize=sample}
    val source=context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it,null,options) }?:throw IOException("Photo open nahi hui.")
    val scale=minOf(1f,1024f/maxOf(source.width,source.height).toFloat())
    val bitmap=if(scale<1f)Bitmap.createScaledBitmap(source,(source.width*scale).toInt().coerceAtLeast(1),(source.height*scale).toInt().coerceAtLeast(1),true) else source
    val out=ByteArrayOutputStream()
    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,82,out))throw IOException("Photo compress nahi ho payi.")
    if(bitmap!==source)bitmap.recycle()
    source.recycle()
    return out.toByteArray()
}
private fun compressPhotoBase64(context:android.content.Context,uri:Uri):String =
    Base64.encodeToString(compressPhotoBytes(context,uri),Base64.NO_WRAP)

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StoreTheme { CustomerScreen(intent.getStringExtra("order_id")) } }
        val prefs = getSharedPreferences("customer_permissions", MODE_PRIVATE)
        if (!prefs.getBoolean("requested_v1", false)) {
            prefs.edit().putBoolean("requested_v1", true).apply()
            val requested = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
            permissionLauncher.launch(requested.toTypedArray())
        }
    }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); setContent { StoreTheme { CustomerScreen(intent.getStringExtra("order_id")) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomerScreen(initialOrderId: String? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("yaseen_customer", android.content.Context.MODE_PRIVATE) }
    val customerAccessKey = remember { (prefs.getString("order_access_key", null) ?: java.util.UUID.randomUUID().toString().replace("-", "") + java.util.UUID.randomUUID().toString().replace("-", "")).also { prefs.edit().putString("order_access_key", it).apply() } }
    val api = remember { StoreApi() }
    fun lastKnownCoordinates(): Pair<Double?, Double?> { return try { val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager; val fine=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED; val coarse=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED; if(!fine&&!coarse) return Pair(null,null); Configuration.getInstance().userAgentValue=context.packageName; val loc=listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER).mapNotNull{provider->runCatching{lm.getLastKnownLocation(provider)}.getOrNull()}.maxByOrNull{it.time}; Pair(loc?.latitude,loc?.longitude) } catch(_:Exception){Pair(null,null)} }
    val scope = rememberCoroutineScope()
    var products by remember { mutableStateOf(emptyList<StoreProduct>()) }
    var categories by remember { mutableStateOf(emptyList<StoreCategory>()) }
    var banners by remember { mutableStateOf(emptyList<StoreBanner>()) }
    var offers by remember { mutableStateOf(emptyList<StoreOffer>()) }
    var festivalCampaigns by remember { mutableStateOf(emptyList<StoreFestivalCampaign>()) }
    var storeSettings by remember { mutableStateOf(JSONObject()) }
    var claimedOfferId by remember { mutableStateOf<String?>(null) }
    var priceOptions by remember { mutableStateOf<Map<String, List<StorePriceOption>>>(emptyMap()) }
    var productPricing by remember { mutableStateOf<Map<String, StoreProductPricing>>(emptyMap()) }
    val customWeights = remember { mutableStateMapOf<String, String>() }
    val selectedOptions = remember { mutableStateMapOf<String, String>() }
    var expandedOptionsFor by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var brandFilter by remember { mutableStateOf<String?>(null) }
    var budgetLimit by remember { mutableStateOf("") }
    var showBrandMenu by remember { mutableStateOf(false) }
    var photoSearchActive by remember { mutableStateOf(false) }
    var photoSearchBusy by remember { mutableStateOf(false) }
    var photoSearchMessage by remember { mutableStateOf("") }
    var photoMatches by remember { mutableStateOf(emptyList<StorePhotoMatch>()) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var detailProduct by remember { mutableStateOf<StoreProduct?>(null) }
    var detailReviews by remember { mutableStateOf(emptyList<StoreProductReview>()) }
    var reviewsLoading by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) }
    val homeListState = rememberLazyListState()
    var info by remember { mutableStateOf("Rozmarra ka samaan, bharose ke saath.") }
    var loading by remember { mutableStateOf(true) }
    val cartLines = remember { mutableStateMapOf<String, StoreCartLine>() }
    var cartLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { val options = JSONObject(prefs.getString("cart_options", "{}") ?: "{}"); options.keys().forEach { selectedOptions[it] = options.optString(it) } }
        runCatching { val weights = JSONObject(prefs.getString("cart_weights", "{}") ?: "{}"); weights.keys().forEach { customWeights[it] = weights.optString(it) } }
        runCatching {
            val savedV2 = prefs.getString("cart_v2", null)
            if (!savedV2.isNullOrBlank()) {
                val array = JSONArray(savedV2)
                for (i in 0 until array.length()) {
                    val row = array.optJSONObject(i) ?: continue
                    val productId = row.optString("product_id")
                    val optionId = if (row.isNull("option_id")) null else row.optString("option_id").takeIf { it.isNotBlank() }
                    val grams = if (row.isNull("custom_weight_grams")) null else row.optInt("custom_weight_grams")
                    val quantity = row.optInt("quantity").coerceAtLeast(0)
                    if (productId.isNotBlank() && quantity > 0) cartLines[storeCartLineKey(productId, optionId, grams)] = StoreCartLine(productId, optionId, grams, quantity)
                }
            } else {
                val saved = prefs.getString("cart", null)
                if (!saved.isNullOrBlank()) {
                    val old = JSONObject(saved)
                    old.keys().forEach { productId ->
                        val quantity = old.optInt(productId).coerceAtLeast(0)
                        val optionId = selectedOptions[productId]
                        val grams = if (optionId == null) customWeights[productId]?.toIntOrNull() else null
                        if (quantity > 0) cartLines[storeCartLineKey(productId, optionId, grams)] = StoreCartLine(productId, optionId, grams, quantity)
                    }
                }
            }
        }
        cartLoaded = true
        if (!initialOrderId.isNullOrBlank()) activeTab = 2
    }
    LaunchedEffect(cartLines.toMap(), cartLoaded) {
        if (cartLoaded) prefs.edit().putString("cart_v2", JSONArray().apply {
            cartLines.values.forEach { line ->
                put(JSONObject().put("product_id", line.productId).put("option_id", line.optionId ?: JSONObject.NULL)
                    .put("custom_weight_grams", line.customWeightGrams ?: JSONObject.NULL).put("quantity", line.quantity))
            }
        }.toString()).remove("cart").apply()
    }
    LaunchedEffect(selectedOptions.toMap(), customWeights.toMap(), cartLoaded) {
        if (cartLoaded) prefs.edit().putString("cart_options", JSONObject().apply { selectedOptions.forEach { (k,v) -> put(k,v) } }.toString())
            .putString("cart_weights", JSONObject().apply { customWeights.forEach { (k,v) -> put(k,v) } }.toString()).apply()
    }
    val money = remember { NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 } }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) { query = spoken; selectedCategory = null; photoSearchActive = false }
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            photoSearchBusy = true
            photoSearchMessage = "Photo se products match ho rahe hain…"
            scope.launch {
                try {
                    val encoded = withContext(Dispatchers.IO) { compressPhotoBase64(context, uri) }
                    val matches = withContext(Dispatchers.IO) { api.searchProductsByPhoto(encoded, products) }
                    photoMatches = matches
                    photoSearchActive = true
                    query = ""
                    selectedCategory = null
                    photoSearchMessage = if (matches.isEmpty()) "Is photo se exact matching product nahi mila. Dusri photo try karein." else "${matches.size} matching products mile. Photo match ko confirm karke product choose karein."
                } catch (e: Exception) { photoSearchMessage = e.message ?: "Photo search nahi ho payi."; photoSearchActive = false }
                finally { photoSearchBusy = false }
            }
        }
    }
    val cameraPhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            photoSearchBusy = true
            photoSearchMessage = "Camera photo se products match ho rahe hain…"
            scope.launch {
                try {
                    val encoded = withContext(Dispatchers.Default) { compressPhotoBitmapBase64(bitmap) }
                    val matches = withContext(Dispatchers.IO) { api.searchProductsByPhoto(encoded, products) }
                    photoMatches = matches
                    photoSearchActive = true
                    query = ""
                    selectedCategory = null
                    photoSearchMessage = if (matches.isEmpty()) "Is photo se exact matching product nahi mila. Dusri photo try karein." else "${matches.size} matching products mile. Photo match ko confirm karke product choose karein."
                } catch (e: Exception) { photoSearchMessage = e.message ?: "Camera photo search nahi ho payi."; photoSearchActive = false }
                finally { photoSearchBusy = false }
            }
        }
    }
    val productHeaderIndex = 3 + (if (loading) 1 else 0) + (if (banners.isNotEmpty()) 1 else 0) + (if (offers.isNotEmpty()) 1 else 0) + (if (categories.isNotEmpty()) 1 else 0)

    LaunchedEffect(Unit) {
        val linkedMobile = prefs.getString("mobile", null)
        val linkedOrderId = prefs.getString("notification_order_id", null)
        if (!linkedMobile.isNullOrBlank() && !linkedOrderId.isNullOrBlank()) {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                prefs.edit().putString("pending_fcm_token", token).apply()
                Thread {
                    runCatching {
                        api.registerFcmToken(token, role = "customer", customerMobile = linkedMobile,
                            orderId = linkedOrderId, accessKey = customerAccessKey)
                    }.onSuccess {
                        prefs.edit()
                            .putString("registered_fcm_token", token)
                            .putLong("fcm_registered_at", System.currentTimeMillis())
                            .remove("pending_fcm_token")
                            .apply()
                    }
                }.start()
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val result = withContext(Dispatchers.IO) {
                listOf(api.products(), api.categories(), api.banners(), api.offers(), api.publicStoreSettings())
            }
            @Suppress("UNCHECKED_CAST")
            products = result[0] as List<StoreProduct>
            categories = result[1] as List<StoreCategory>
            banners = result[2] as List<StoreBanner>
            offers = result[3] as List<StoreOffer>
            storeSettings = result[4] as JSONObject
            info = "${products.size} products • ${categories.size} categories"
        } catch (e: Exception) {
            info = "Store connection: ${e.message ?: "Please try again"}"
        } finally { loading = false }
    }

    val filtered = products.filter { p ->
        val minPackPrice = priceOptions[p.id].orEmpty().map { it.price }.plus(p.price).filter { it > 0 }.minOrNull() ?: p.price
        (selectedCategory == null || p.categoryId == selectedCategory) &&
        (query.isBlank() || matchesGrocerySearch(p, query)) &&
        (brandFilter == null || p.brand.equals(brandFilter, ignoreCase = true)) &&
        (budgetLimit.toDoubleOrNull()?.let { minPackPrice <= it } ?: true) &&
        (!photoSearchActive || photoMatches.any { it.productId == p.id })
    }
    LaunchedEffect(products) {
        if (products.isNotEmpty()) {
            val loaded = withContext(Dispatchers.IO) {
                products.associate { product -> product.id to runCatching { api.priceOptions(product.id) }.getOrDefault(emptyList()) }
            }
            val pricing = withContext(Dispatchers.IO) {
                products.mapNotNull { product -> runCatching { api.productPricing(product.id) }.getOrNull()?.let { product.id to it } }.toMap()
            }
            priceOptions = loaded
            productPricing = pricing
        }
    }
    fun effectivePrice(product: StoreProduct): Double {
        val selectedOption = priceOptions[product.id].orEmpty().firstOrNull { it.id == selectedOptions[product.id] }
        if (selectedOption != null) return selectedOption.price
        val pricing = productPricing[product.id]
        val grams = customWeights[product.id]?.toIntOrNull() ?: pricing?.minGrams ?: 100
        val weightRate = pricing?.ratePerKg
        if (pricing?.customWeightEnabled == true && weightRate != null) return weightRate * grams / 1000.0
        return product.price
    }
    fun effectiveLabel(product: StoreProduct): String {
        val selectedOption = priceOptions[product.id].orEmpty().firstOrNull { it.id == selectedOptions[product.id] }
        if (selectedOption != null) return selectedOption.label
        val pricing = productPricing[product.id]
        if (pricing?.customWeightEnabled == true) return (customWeights[product.id]?.toIntOrNull() ?: pricing.minGrams).toString() + " g"
        return product.unit
    }
    fun cartLineUnitPrice(product: StoreProduct, line: StoreCartLine): Double {
        val option = priceOptions[product.id].orEmpty().firstOrNull { it.id == line.optionId }
        if (option != null) return option.price
        val pricing = productPricing[product.id]
        val ratePerKg = pricing?.ratePerKg
        if (line.customWeightGrams != null && ratePerKg != null) return ratePerKg * line.customWeightGrams / 1000.0
        if (line.customWeightGrams == null && pricing?.customWeightEnabled == true && ratePerKg != null) return ratePerKg * pricing.minGrams / 1000.0
        return pricing?.singleUnitPrice ?: product.price
    }
    fun cartLineLabel(product: StoreProduct, line: StoreCartLine): String {
        val option = priceOptions[product.id].orEmpty().firstOrNull { it.id == line.optionId }
        if (option != null) return option.label
        val pricing = productPricing[product.id]
        if (line.customWeightGrams != null || pricing?.customWeightEnabled == true) return (line.customWeightGrams ?: pricing?.minGrams ?: 100).toString() + " g"
        return product.unit
    }
    fun cartLineTotal(product: StoreProduct, line: StoreCartLine): Double {
        val option = priceOptions[product.id].orEmpty().firstOrNull { it.id == line.optionId }
        if (option != null) return option.price * line.quantity
        val pricing = productPricing[product.id]
        val ratePerKg = pricing?.ratePerKg
        if (pricing?.customWeightEnabled == true && ratePerKg != null) {
            return ratePerKg * (line.customWeightGrams ?: pricing.minGrams) / 1000.0 * line.quantity
        }
        val singlePrice = pricing?.singleUnitPrice
        val bundleQty = pricing?.bundleQuantity
        val bundlePrice = pricing?.bundlePrice
        if (pricing?.mode == "quantity" && singlePrice != null && bundleQty != null && bundlePrice != null) {
            val bundleCount = line.quantity / bundleQty
            val remainder = line.quantity % bundleQty
            return bundleCount * bundlePrice + remainder * singlePrice
        }
        return product.price * line.quantity
    }
    fun addToCart(product: StoreProduct) {
        val optionId = selectedOptions[product.id]
        val pricing = productPricing[product.id]
        val grams = if (optionId == null && pricing?.customWeightEnabled == true) customWeights[product.id]?.toIntOrNull() ?: pricing.minGrams else null
        val key = storeCartLineKey(product.id, optionId, grams)
        val old = cartLines[key]
        cartLines[key] = StoreCartLine(product.id, optionId, grams, (old?.quantity ?: 0) + 1)
    }
    fun cartQuantityFor(productId: String) = cartLines.values.filter { it.productId == productId }.sumOf { it.quantity }
    fun adjustCartLine(key: String, delta: Int) {
        val line = cartLines[key] ?: return
        val next = line.quantity + delta
        if (next <= 0) cartLines.remove(key) else cartLines[key] = line.copy(quantity = next)
    }
    val cartLineItems = cartLines.entries.mapNotNull { (key, line) ->
        products.firstOrNull { it.id == line.productId }?.let { StoreCartLineEntry(key, line, it) }
    }
    val cartCount = cartLines.values.sumOf { it.quantity }
    val cartTotal = cartLineItems.sumOf { cartLineTotal(it.product, it.line) }
    val claimedOffer = offers.firstOrNull { it.id == claimedOfferId }
    val payableCartTotal = cartTotal + (claimedOffer?.rewardPrice ?: 0.0)
    val shopSettings = storeSettings.optJSONObject("shop") ?: JSONObject()
    val deliverySettings = storeSettings.optJSONObject("delivery") ?: JSONObject()
    val paymentSettings = storeSettings.optJSONObject("payment") ?: JSONObject()
    val shopIsOpen = shopSettings.optBoolean("shop_open", true)
    val homeDeliveryAvailable = shopIsOpen && shopSettings.optBoolean("delivery_orders_enabled", true) && deliverySettings.optBoolean("delivery_enabled", true)
    val pickupAvailable = shopIsOpen && shopSettings.optBoolean("pickup_orders_enabled", true)
    val upiAvailable = paymentSettings.optBoolean("upi_enabled", true)
    LaunchedEffect(cartTotal, claimedOfferId, offers) { if (claimedOffer != null && cartTotal < claimedOffer.minimumOrder) claimedOfferId = null }
    var showCheckout by remember { mutableStateOf(false) }
    var checkoutBusy by remember { mutableStateOf(false) }
    var checkoutMessage by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var customerMobile by remember { mutableStateOf(prefs.getString("mobile", "") ?: "") }
    var deliveryAddress by remember { mutableStateOf("") }
    var pickupTime by remember { mutableStateOf("") }
    var customerNote by remember { mutableStateOf("") }
    var orderType by remember { mutableStateOf("home_delivery") }
    var slotAvailability by remember { mutableStateOf(StoreSlotAvailability(false, 7, emptyList())) }
    var selectedSlotId by remember { mutableStateOf<String?>(null) }
    var slotLoading by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackType by remember { mutableStateOf("service") }
    var feedbackRating by remember { mutableIntStateOf(5) }
    var feedbackText by remember { mutableStateOf("") }
    var feedbackBusy by remember { mutableStateOf(false) }
    val deliveryFeeEstimate = if (orderType == "home_delivery" && payableCartTotal < deliverySettings.optDouble("free_delivery_minimum", 800.0)) deliverySettings.optDouble("delivery_charge", 20.0) else 0.0
    var paymentMethod by remember { mutableStateOf("cash") }
    var customerOrders by remember { mutableStateOf(emptyList<JSONObject>()) }
    var complaintOrder by remember { mutableStateOf<JSONObject?>(null) }
    var complaintItemName by remember { mutableStateOf("") }
    var complaintType by remember { mutableStateOf("damaged") }
    var complaintDescription by remember { mutableStateOf("") }
    var complaintPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var complaintBusy by remember { mutableStateOf(false) }
    val complaintPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> complaintPhotoUri = uri }
    var ordersLoading by remember { mutableStateOf(false) }
    var ordersMessage by remember { mutableStateOf("Registered mobile number daal kar apne orders dekhein.") }
    var reviewTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reviewRating by remember { mutableIntStateOf(5) }
    var reviewText by remember { mutableStateOf("") }
    var reviewBusy by remember { mutableStateOf(false) }

    LaunchedEffect(orderType, showCheckout) {
        if (showCheckout) {
            slotLoading = true
            selectedSlotId = null
            try { slotAvailability = withContext(Dispatchers.IO) { api.availableSlots(orderType) } }
            catch (e: Exception) { slotAvailability = StoreSlotAvailability(false, 7, emptyList()); checkoutMessage = e.message ?: "Time slots load nahi ho paye." }
            finally { slotLoading = false }
        }
    }

    LaunchedEffect(Unit) { runCatching { festivalCampaigns = withContext(Dispatchers.IO) { api.festivalCampaigns() } } }
    LaunchedEffect(detailProduct?.id) { val id = detailProduct?.id; if (id != null) { reviewsLoading = true; detailReviews = try { withContext(Dispatchers.IO) { api.productReviews(id) } } catch (_: Exception) { emptyList() }; reviewsLoading = false } else { detailReviews = emptyList() } }

    LaunchedEffect(activeTab, customerMobile) { if (activeTab == 2 && customerMobile.length >= 10) { while (true) { try { val raw = withContext(Dispatchers.IO) { api.customerOrders(customerMobile, customerAccessKey) }; customerOrders = (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }.sortedByDescending { it.optString("id") == initialOrderId }; ordersMessage = "Orders updated automatically." } catch (_: Exception) { }; delay(15000) } } }

    Scaffold(
        topBar = { TopAppBar(title = { Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Image(painterResource(com.yaseen.kirana.core.R.drawable.yaseen_main_logo), contentDescription = null, modifier = Modifier.size(42.dp)); Column { Text("Yaseen Kirana Store", fontWeight = FontWeight.Bold); Text("Daily essentials • Home delivery", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary) } } }, actions = { TextButton(onClick = { activeTab = 3 }) { Text("Cart $cartCount") } }) },
        bottomBar = {
            NavigationBar {
                listOf("Home", "Categories", "My Orders", "Cart").forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = activeTab == index,
                        onClick = { activeTab = index },
                        icon = { Text(listOf("⌂", "▦", "▣", "🛒")[index]) },
                        label = { Text(if (index == 3 && cartCount > 0) "$label ($cartCount)" else label) }
                    )
                }
            }
        }
    ) { padding ->
        when (activeTab) {
            3 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("Your Cart", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                if (cartLineItems.isEmpty()) item { Text("Cart abhi khaali hai. Home se products add karein.") }
                items(cartLineItems, key = { it.key }) { entry ->
                    val p = entry.product
                    val line = entry.line
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (p.nameHi.isNotBlank()) p.nameHi else p.nameEn, fontWeight = FontWeight.SemiBold)
                            Text("${cartLineLabel(p, line)} • ${money.format(cartLineUnitPrice(p, line))} each", style = MaterialTheme.typography.bodySmall)
                            Text("Line total: ${money.format(cartLineTotal(p, line))}", fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                OutlinedButton(onClick = { adjustCartLine(entry.key, -1) }) { Text("−") }
                                Text("${line.quantity}")
                                Button(onClick = { adjustCartLine(entry.key, 1) }) { Text("+") }
                            }
                        }
                    }
                }
                if (cartLineItems.isNotEmpty()) {
                    if (claimedOffer != null) item { Text("Claimed offer: ${claimedOffer.title} • Reward price ${money.format(claimedOffer.rewardPrice)}", color = MaterialTheme.colorScheme.primary) }
                    item { Text("Total: ${money.format(payableCartTotal)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    item { Button(onClick = { showCheckout = true; checkoutMessage = "" }, Modifier.fillMaxWidth()) { Text("Proceed to Checkout") } }
                    item { Text(if (shopIsOpen) "Shop is open" else shopSettings.optString("closed_message", "Shop abhi band hai."), color = if (shopIsOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold) }
                if (shopSettings.optString("customer_notice").isNotBlank()) item { Text(shopSettings.optString("customer_notice"), style = MaterialTheme.typography.bodySmall) }
                item { Text(info, style = MaterialTheme.typography.bodySmall) }
                }
            }
            2 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("My Orders", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                item { OutlinedTextField(customerMobile, { customerMobile = it.filter(Char::isDigit).take(15) }, Modifier.fillMaxWidth(), label = { Text("Registered mobile number") }, singleLine = true) }
                item {
                    Button(enabled = !ordersLoading && customerMobile.length >= 10, onClick = {
                        ordersLoading = true
                        scope.launch {
                            try {
                                val raw = withContext(Dispatchers.IO) { api.customerOrders(customerMobile, customerAccessKey) }
                                customerOrders = (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
                                ordersMessage = if (customerOrders.isEmpty()) "Is mobile number par koi order nahi mila." else customerOrders.size.toString() + " orders mile."
                            } catch (e: Exception) { ordersMessage = e.message ?: "Orders load nahi ho paye." }
                            finally { ordersLoading = false }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (ordersLoading) "Loading..." else "Find my orders") }
                }
                item { Text(ordersMessage, style = MaterialTheme.typography.bodySmall) }
                items(customerOrders, key = { it.optString("id") }) { order ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Order #" + order.optString("order_number"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Status: " + order.optString("order_status").replace("_", " ") + " • Total: ₹" + order.optString("total"))
                            val history = order.optJSONArray("status_history") ?: JSONArray()
                            if (history.length() > 0) { Text("Order timeline", fontWeight = FontWeight.SemiBold); for (h in 0 until history.length()) { val event = history.optJSONObject(h) ?: JSONObject(); Text("• " + event.optString("status").replace("_", " ") + "  " + event.optString("changed_at"), style = MaterialTheme.typography.bodySmall) } }
                            val delivery = order.optJSONObject("delivery_location")
                            if (order.optString("order_status") == "out_for_delivery" && delivery != null) { Text("Live delivery location • " + delivery.optString("updated_at"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold); DeliveryMiniMap(delivery.optDouble("latitude"), delivery.optDouble("longitude"), order.optDouble("customer_latitude"), order.optDouble("customer_longitude")) }
                            Text(if (order.optString("order_type") == "pickup") "Pickup: " + order.optString("pickup_time") else order.optString("delivery_address"), style = MaterialTheme.typography.bodySmall)
                            val otp = order.optString("delivery_otp")
                            if (otp.isNotBlank() && otp != "null") Text("Delivery OTP: " + otp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            val itemArray = order.optJSONArray("items") ?: JSONArray()
                            for (i in 0 until itemArray.length()) {
                                val line = itemArray.optJSONObject(i) ?: JSONObject()
                                Text(line.optString("product_name") + " × " + line.optString("quantity") + " • ₹" + line.optString("line_total"))
                                TextButton(onClick = { complaintOrder = order; complaintItemName = line.optString("product_name"); complaintDescription = ""; complaintType = "damaged"; complaintPhotoUri = null }) { Text("Report an issue") }
                                if (order.optString("order_status") in listOf("delivered", "completed") && line.optString("product_id").isNotBlank()) {
                                    TextButton(onClick = { reviewTarget = order.optString("id") to line.optString("product_id"); reviewRating = 5; reviewText = "" }) { Text("Write a review") }
                                }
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
            1 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("Shop by Category", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                if (categories.isEmpty() && !loading) item { Text("Abhi categories available nahi hain.") }
                items(categories, key = { it.id }) { c ->
                    ElevatedCard(Modifier.fillMaxWidth().clickable {
                        selectedCategory = c.id
                        activeTab = 0
                        scope.launch { homeListState.animateScrollToItem(productHeaderIndex) }
                    }) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (!c.imageUrl.isNullOrBlank()) AsyncImage(model = c.imageUrl, contentDescription = c.nameHi.ifBlank { c.nameEn }, modifier = Modifier.size(88.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                            else Box(Modifier.size(88.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { Text("🛒", style = MaterialTheme.typography.headlineMedium) }
                            Column(Modifier.weight(1f)) {
                                Text(c.nameHi.ifBlank { c.nameEn }, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                Text("Is category ke products dekhein", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                            }
                            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            else -> LazyColumn(state = homeListState, modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Har din ki zaroorat, ek hi jagah", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Ghar ki shopping ab aur aasaan", style = MaterialTheme.typography.bodyMedium)
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it; photoSearchActive = false }, Modifier.weight(1f), label = { Text("Atta, dal, oil ya product search karein") }, singleLine = true)
                        IconButton(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Product ka naam boliye")
                            }
                            runCatching { voiceLauncher.launch(intent) }.onFailure { photoSearchMessage = "Voice search is device par available nahi hai." }
                        }) { Text("🎙️") }
                        IconButton(onClick = { photoPicker.launch("image/*") }, enabled = !photoSearchBusy) { Text("📁") }
                        IconButton(onClick = { cameraPhoto.launch(null) }, enabled = !photoSearchBusy) { Text(if (photoSearchBusy) "…" else "📷") }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box {
                            OutlinedButton(onClick = { showBrandMenu = true }) { Text(brandFilter ?: "All brands") }
                            DropdownMenu(expanded = showBrandMenu, onDismissRequest = { showBrandMenu = false }) {
                                DropdownMenuItem(text = { Text("All brands") }, onClick = { brandFilter = null; showBrandMenu = false })
                                products.mapNotNull { it.brand?.trim()?.takeIf { brand -> brand.isNotBlank() } }.distinct().sorted().forEach { brand ->
                                    DropdownMenuItem(text = { Text(brand) }, onClick = { brandFilter = brand; showBrandMenu = false })
                                }
                            }
                        }
                        OutlinedTextField(budgetLimit, { budgetLimit = it.filter { ch -> ch.isDigit() || ch == '.' }.take(8) }, Modifier.weight(1f), label = { Text("Max budget ₹") }, singleLine = true)
                    }
                }
                item { OutlinedButton(onClick = { showFeedbackDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("⭐ Share your shopping feedback") } }
                if (photoSearchMessage.isNotBlank()) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(photoSearchMessage, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        if (photoSearchActive) TextButton(onClick = { photoSearchActive = false; photoMatches = emptyList(); photoSearchMessage = "" }) { Text("Clear photo") }
                    }
                }
                item { Text(info, style = MaterialTheme.typography.bodySmall) }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (festivalCampaigns.isNotEmpty()) item {
                    Text("Festival Shopping", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(festivalCampaigns, key = { it.id }) { campaign ->
                            ElevatedCard(Modifier.width(250.dp).clickable { photoSearchActive = false; query = ""; selectedCategory = null; info = "${campaign.title}: ${campaign.productIds.size} special products"; photoMatches = campaign.productIds.map { StorePhotoMatch(it, 1.0, "Festival selection") }; photoSearchActive = true }) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!campaign.imageUrl.isNullOrBlank()) AsyncImage(model = campaign.imageUrl, contentDescription = campaign.title, modifier = Modifier.fillMaxWidth().height(110.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                    Text(campaign.title, fontWeight = FontWeight.Bold)
                                    campaign.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                    Text("${campaign.productIds.size} selected products • ${campaign.endDate}", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                if (banners.isNotEmpty()) item {
                    Text("Offers & Highlights", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(banners, key = { it.id }) { b ->
                            ElevatedCard(Modifier.width(270.dp), shape = RoundedCornerShape(16.dp)) {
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
                if (offers.isNotEmpty()) item {
                    Text("Active Offer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    offers.take(1).forEach { offer ->
                        ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                            Text(offer.title, fontWeight = FontWeight.Bold)
                            offer.description?.let { Text(it) }
                            Text("Minimum cart: ${money.format(offer.minimumOrder)} • Reward: ${money.format(offer.rewardPrice)}")
                            val alreadyClaimed = claimedOfferId == offer.id
                            Button(enabled = alreadyClaimed || (offer.rewardProductId != null && cartTotal >= offer.minimumOrder), onClick = { claimedOfferId = if (alreadyClaimed) null else offer.id; info = if (alreadyClaimed) "Offer removed." else "Offer manually claimed. Reward will be included at checkout." }) { Text(if (alreadyClaimed) "Remove claimed offer" else "Add offer to cart") }
                        } }
                    }
                }
                if (categories.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Shop by Category", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { activeTab = 1 }) { Text("View all") }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(categories, key = { it.id }) { c ->
                            ElevatedCard(Modifier.width(116.dp).clickable {
                                selectedCategory = c.id
                                scope.launch { homeListState.animateScrollToItem(productHeaderIndex) }
                            }, shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!c.imageUrl.isNullOrBlank()) AsyncImage(model = c.imageUrl, contentDescription = c.nameHi.ifBlank { c.nameEn }, modifier = Modifier.fillMaxWidth().height(86.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                                    else Box(Modifier.fillMaxWidth().height(86.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { Text("🛒", style = MaterialTheme.typography.headlineMedium) }
                                    Text(c.nameHi.ifBlank { c.nameEn }, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                }
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(if (selectedCategory == null) "Popular Products" else categories.firstOrNull { it.id == selectedCategory }?.let { it.nameHi.ifBlank { it.nameEn } } ?: "Category Products", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (selectedCategory != null) TextButton(onClick = { selectedCategory = null }) { Text("Show all") }
                    }
                }
                items(filtered, key = { it.id }) { p ->
                    ElevatedCard(Modifier.fillMaxWidth().clickable { detailProduct = p }, shape = RoundedCornerShape(18.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (!p.imageUrl.isNullOrBlank()) AsyncImage(model = p.imageUrl, contentDescription = p.nameHi.ifBlank { p.nameEn }, modifier = Modifier.size(104.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (p.nameHi.isNotBlank()) p.nameHi else p.nameEn, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (!p.brand.isNullOrBlank()) Text("Brand: ${p.brand}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            if (p.descriptionHi.isNotBlank()) Text(p.descriptionHi, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("${money.format(effectivePrice(p))} / ${effectiveLabel(p)}")
                                Text(if (p.available) "Available" else "Out of stock", color = MaterialTheme.colorScheme.primary)
                            }
                            if (productPricing[p.id]?.customWeightEnabled == true && selectedOptions[p.id] == null) {
                                val pricing = productPricing[p.id]!!
                                OutlinedTextField(value = customWeights[p.id] ?: pricing.minGrams.toString(), onValueChange = { customWeights[p.id] = it.filter(Char::isDigit).take(5) }, label = { Text("Weight in grams (min ${pricing.minGrams})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                val maxGrams = pricing.maxGrams
                                val quickWeights = listOf(pricing.minGrams, 250, 500, 750, 1000).distinct().filter { grams ->
                                    grams >= pricing.minGrams && (maxGrams == null || grams <= maxGrams) &&
                                        pricing.stepGrams > 0 && (grams - pricing.minGrams) % pricing.stepGrams == 0
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(quickWeights) { grams -> FilterChip(selected = (customWeights[p.id]?.toIntOrNull() ?: pricing.minGrams) == grams, onClick = { customWeights[p.id] = grams.toString() }, label = { Text(if (grams >= 1000 && grams % 1000 == 0) "${grams / 1000} kg" else "${grams} g") }) }
                                }
                                Text("₹${money.format(effectivePrice(p))} for ${effectiveLabel(p)}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (priceOptions[p.id].orEmpty().isNotEmpty()) {
                                Box {
                                    OutlinedButton(onClick = { expandedOptionsFor = p.id }) {
                                        Text("Choose pack: " + (priceOptions[p.id].orEmpty().firstOrNull { it.id == selectedOptions[p.id] }?.label ?: if (productPricing[p.id]?.customWeightEnabled == true) "Loose weight" else "Select"))
                                    }
                                    DropdownMenu(expanded = expandedOptionsFor == p.id, onDismissRequest = { expandedOptionsFor = null }) {
                                        if (productPricing[p.id]?.customWeightEnabled == true) {
                                            DropdownMenuItem(text = { Text("Loose weight (by grams)") }, onClick = { selectedOptions.remove(p.id); expandedOptionsFor = null })
                                        }
                                        priceOptions[p.id].orEmpty().forEach { option ->
                                            DropdownMenuItem(text = { Text("${option.label} • ${money.format(option.price)}") }, onClick = { selectedOptions[p.id] = option.id; expandedOptionsFor = null })
                                        }
                                    }
                                }
                            }
                            val weightRule = productPricing[p.id]
                            val chosenGrams = customWeights[p.id]?.toIntOrNull() ?: weightRule?.minGrams ?: 100
                            val maximumGrams = weightRule?.maxGrams
                            val weightStep = weightRule?.stepGrams ?: 50
                            val weightValid = selectedOptions[p.id] != null || weightRule?.customWeightEnabled != true || (chosenGrams >= weightRule.minGrams && (maximumGrams == null || chosenGrams <= maximumGrams) && weightStep > 0 && (chosenGrams - weightRule.minGrams) % weightStep == 0)
                            if (!weightValid) Text("Weight allowed range/step se match nahi karta.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { if (p.available && weightValid) { addToCart(p); info = "${p.nameEn} cart mein add ho gaya." } }, enabled = p.available && weightValid) {
                                val quantityInCart = cartQuantityFor(p.id)
                                Text(if (quantityInCart > 0) "Add more • $quantityInCart" else "Add to cart")
                            }
                            }
                        }
                    }
                }
                if (!loading && filtered.isEmpty()) item { Text("Koi product nahi mila. Search badal kar dekhein.") }
            }
        }
    }
    if (showCheckout) {
        AlertDialog(
            onDismissRequest = { if (!checkoutBusy) showCheckout = false },
            title = { Text("Place your order") },
            text = {
                Column(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(customerName, { customerName = it }, Modifier.fillMaxWidth(), label = { Text("Customer name") }, singleLine = true)
                    OutlinedTextField(customerMobile, { customerMobile = it.filter(Char::isDigit).take(15) }, Modifier.fillMaxWidth(), label = { Text("Mobile number") }, singleLine = true)
                    Text("Order type")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (homeDeliveryAvailable) FilterChip(selected = orderType == "home_delivery", onClick = { orderType = "home_delivery" }, label = { Text("Home delivery") })
                        if (pickupAvailable) FilterChip(selected = orderType == "pickup", onClick = { orderType = "pickup" }, label = { Text("Pickup") })
                    }
                    if (orderType == "home_delivery") {
                        OutlinedTextField(deliveryAddress, { deliveryAddress = it }, Modifier.fillMaxWidth(), label = { Text("Full delivery address") }, minLines = 2)
                    }
                    if (slotLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (slotAvailability.enabled) {
                        Text(if (orderType == "pickup") "Choose store pickup time" else "Choose home delivery time", fontWeight = FontWeight.SemiBold)
                        slotAvailability.slots.groupBy { it.slotDate }.forEach { (date, slots) ->
                            Text(date, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                            slots.forEach { slot -> FilterChip(selected = selectedSlotId == slot.id, onClick = { selectedSlotId = slot.id }, label = { Text("${slot.startTime}–${slot.endTime} • ${slot.remaining} left") }) }
                        }
                        if (slotAvailability.slots.isEmpty()) Text("Abhi koi available slot nahi hai. Baad mein try karein.", color = MaterialTheme.colorScheme.error)
                    } else if (orderType == "pickup") {
                        OutlinedTextField(pickupTime, { pickupTime = it }, Modifier.fillMaxWidth(), label = { Text("Pickup arrival time") }, singleLine = true)
                    }
                    Text("Payment")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = paymentMethod == "cash", onClick = { paymentMethod = "cash" }, label = { Text("Cash") })
                        if (upiAvailable) FilterChip(selected = paymentMethod == "upi", onClick = { paymentMethod = "upi" }, label = { Text("UPI") })
                    }
                    OutlinedTextField(customerNote, { customerNote = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") }, minLines = 1)
                    Text("Items total: " + money.format(payableCartTotal))
                    if (orderType == "home_delivery") Text("Delivery charge: " + money.format(deliveryFeeEstimate))
                    Text("Estimated payable: " + money.format(payableCartTotal + deliveryFeeEstimate), fontWeight = FontWeight.Bold)
                    if (paymentMethod == "upi") Text("UPI: " + paymentSettings.optString("upi_id") + " • " + paymentSettings.optString("payee_name"), style = MaterialTheme.typography.bodySmall)
                    if (checkoutMessage.isNotBlank()) Text(checkoutMessage, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(enabled = !checkoutBusy && cartLineItems.isNotEmpty() && shopIsOpen && (if (orderType == "home_delivery") homeDeliveryAvailable else pickupAvailable) && (!slotAvailability.enabled || (selectedSlotId != null && slotAvailability.slots.any { it.id == selectedSlotId && it.remaining > 0 })) && (if (orderType == "pickup" && !slotAvailability.enabled) pickupTime.isNotBlank() else true) && (paymentMethod != "upi" || (upiAvailable && paymentSettings.optString("upi_id").isNotBlank())), onClick = {
                    prefs.edit().putString("mobile", customerMobile).apply()
                    checkoutBusy = true
                    checkoutMessage = ""
                    scope.launch {
                        try {
                            val itemsJson = JSONArray()
                            cartLineItems.forEach { entry ->
                                val line = JSONObject().put("product_id", entry.product.id).put("quantity", entry.line.quantity)
                                entry.line.optionId?.let { line.put("option_id", it) }
                                if (entry.line.customWeightGrams != null) line.put("custom_weight_grams", entry.line.customWeightGrams)
                                else if (entry.line.optionId == null && productPricing[entry.product.id]?.customWeightEnabled == true) {
                                    line.put("custom_weight_grams", productPricing[entry.product.id]?.minGrams ?: 100)
                                }
                                itemsJson.put(line)
                            }
                            val payload = JSONObject()
                                .put("p_customer_name", customerName.trim())
                                .put("p_customer_mobile", customerMobile)
                                .put("p_order_type", orderType)
                                .put("p_delivery_address", if (orderType == "home_delivery") deliveryAddress.trim() else "")
                                .put("p_pickup_time", if (orderType == "pickup") pickupTime.trim() else "")
                                .put("p_payment_method", paymentMethod)
                                .put("p_customer_note", customerNote.trim())
                                .put("p_items", itemsJson)
                                .put("p_claim_offer", claimedOfferId != null)
                                .put("p_offer_id", claimedOfferId ?: JSONObject.NULL)
                                .put("p_delivery_slot_id", selectedSlotId ?: JSONObject.NULL)
                                .put("p_customer_latitude", lastKnownCoordinates().first?.let{it} ?: JSONObject.NULL)
                                .put("p_customer_longitude", lastKnownCoordinates().second?.let{it} ?: JSONObject.NULL)
                            val result = withContext(Dispatchers.IO) {
                                val placed = api.placeOrder(payload)
                                val orderId = placed.optString("order_id")
                                if (orderId.isNotBlank()) {
                                    api.bindCustomerOrderAccess(orderId, customerMobile, customerAccessKey)
                                    prefs.edit().putString("mobile", customerMobile)
                                        .putString("notification_order_id", orderId).apply()
                                }
                                placed
                            }
                            val linkedOrderId = result.optString("order_id")
                            if (linkedOrderId.isNotBlank()) {
                                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                                    Thread {
                                        runCatching {
                                            api.registerFcmToken(token, role = "customer", customerMobile = customerMobile,
                                                orderId = linkedOrderId, accessKey = customerAccessKey)
                                        }.onSuccess {
                                            prefs.edit()
                                                .putString("registered_fcm_token", token)
                                                .putLong("fcm_registered_at", System.currentTimeMillis())
                                                .remove("pending_fcm_token")
                                                .apply()
                                        }
                                    }.start()
                                }
                            }
                            if (paymentMethod == "upi") {
                                val upiUri = Uri.Builder().scheme("upi").authority("pay")
                                    .appendQueryParameter("pa", paymentSettings.optString("upi_id"))
                                    .appendQueryParameter("pn", paymentSettings.optString("payee_name", "Yaseen Kirana Store"))
                                    .appendQueryParameter("am", result.optString("total"))
                                    .appendQueryParameter("cu", "INR")
                                    .appendQueryParameter("tn", "Yaseen order #${result.optString("order_number")}")
                                    .build()
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, upiUri)) }
                            }
                            cartLines.clear()
                            selectedOptions.clear()
                            customWeights.clear()
                            claimedOfferId = null
                            checkoutMessage = "Order #" + result.optString("order_number") + " place ho gaya."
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
    if (showFeedbackDialog) {
        AlertDialog(onDismissRequest = { if (!feedbackBusy) showFeedbackDialog = false }, title = { Text("Shopping feedback") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aapka feedback hamari dukaan ko behtar banata hai.")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("service", "delivery", "product", "suggestion", "other").forEach { type -> FilterChip(selected = feedbackType == type, onClick = { feedbackType = type }, label = { Text(type.replaceFirstChar { it.uppercase() }) }) } }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (1..5).forEach { rating -> FilterChip(selected = feedbackRating == rating, onClick = { feedbackRating = rating }, label = { Text("★".repeat(rating)) }) } }
                OutlinedTextField(feedbackText, { feedbackText = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text("Your feedback") }, minLines = 3)
            }
        }, confirmButton = { Button(enabled = !feedbackBusy && feedbackText.trim().length >= 3, onClick = {
            feedbackBusy = true
            scope.launch { try { withContext(Dispatchers.IO) { api.submitFeedback(customerName.ifBlank { "Customer" }, customerMobile, feedbackType, feedbackRating, feedbackText.trim()) }; feedbackText = ""; showFeedbackDialog = false; info = "Thank you! Aapka feedback submit ho gaya." } catch (e: Exception) { info = e.message ?: "Feedback submit nahi hua." } finally { feedbackBusy = false } }
        }) { Text(if (feedbackBusy) "Submitting…" else "Submit feedback") } }, dismissButton = { TextButton(onClick = { showFeedbackDialog = false }, enabled = !feedbackBusy) { Text("Cancel") } })
    }
    if (reviewTarget != null) {
        AlertDialog(
            onDismissRequest = { if (!reviewBusy) reviewTarget = null },
            title = { Text("Rate this product") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Aapka verified order review submit karega.")
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { rating ->
                            FilterChip(selected = reviewRating == rating, onClick = { reviewRating = rating }, label = { Text("★".repeat(rating)) })
                        }
                    }
                    OutlinedTextField(reviewText, { reviewText = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Your review (optional)") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(enabled = !reviewBusy && customerMobile.filter(Char::isDigit).length >= 10, onClick = {
                    val target = reviewTarget ?: return@Button
                    reviewBusy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { api.submitProductReview(target.first, target.second, customerMobile, reviewRating, reviewText.trim()) }
                            reviewTarget = null
                            reviewText = ""
                            info = "Thank you! Aapka product review submit ho gaya; approval ke baad dikhega."
                        } catch (e: Exception) {
                            info = e.message ?: "Review submit nahi ho paya."
                        } finally { reviewBusy = false }
                    }
                }) { Text(if (reviewBusy) "Submitting…" else "Submit review") }
            },
            dismissButton = { TextButton(onClick = { reviewTarget = null }, enabled = !reviewBusy) { Text("Cancel") } }
        )
    }
    if (detailProduct != null) {
        val product = detailProduct!!
        val detailPricing = productPricing[product.id]
        val detailMaxGrams = detailPricing?.maxGrams
        val detailGrams = customWeights[product.id]?.toIntOrNull() ?: detailPricing?.minGrams ?: 100
        val detailWeightValid = selectedOptions[product.id] != null || detailPricing?.customWeightEnabled != true ||
            (detailGrams >= detailPricing.minGrams && (detailMaxGrams == null || detailGrams <= detailMaxGrams) &&
                detailPricing.stepGrams > 0 && (detailGrams - detailPricing.minGrams) % detailPricing.stepGrams == 0)
        AlertDialog(
            onDismissRequest = { detailProduct = null },
            title = { Text(product.nameHi.ifBlank { product.nameEn }, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!product.imageUrl.isNullOrBlank()) AsyncImage(model = product.imageUrl, contentDescription = product.nameHi.ifBlank { product.nameEn }, modifier = Modifier.fillMaxWidth().height(180.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    if (!product.brand.isNullOrBlank()) Text("Brand: ${product.brand}", style = MaterialTheme.typography.labelMedium)
                    Text(product.descriptionHi.ifBlank { product.nameEn })
                    if (priceOptions[product.id].orEmpty().isNotEmpty()) {
                        Box {
                            OutlinedButton(onClick = { expandedOptionsFor = product.id }) {
                                Text("Choose pack: " + (priceOptions[product.id].orEmpty().firstOrNull { it.id == selectedOptions[product.id] }?.label
                                    ?: if (detailPricing?.customWeightEnabled == true) "Loose weight" else "Select"))
                            }
                            DropdownMenu(expanded = expandedOptionsFor == product.id, onDismissRequest = { expandedOptionsFor = null }) {
                                if (detailPricing?.customWeightEnabled == true) {
                                    DropdownMenuItem(text = { Text("Loose weight (by grams)") }, onClick = { selectedOptions.remove(product.id); expandedOptionsFor = null })
                                }
                                priceOptions[product.id].orEmpty().forEach { option ->
                                    DropdownMenuItem(text = { Text(option.label + " • " + money.format(option.price)) }, onClick = { selectedOptions[product.id] = option.id; expandedOptionsFor = null })
                                }
                            }
                        }
                    }
                    if (detailPricing?.customWeightEnabled == true && selectedOptions[product.id] == null) {
                        OutlinedTextField(customWeights[product.id] ?: detailPricing.minGrams.toString(), { customWeights[product.id] = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(), label = { Text("Weight in grams (min " + detailPricing.minGrams + ")") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(detailPricing.minGrams, 250, 500, 750, 1000).distinct().filter { grams ->
                                grams >= detailPricing.minGrams && (detailMaxGrams == null || grams <= detailMaxGrams) &&
                                    detailPricing.stepGrams > 0 && (grams - detailPricing.minGrams) % detailPricing.stepGrams == 0
                            }.forEach { grams -> FilterChip(selected = detailGrams == grams, onClick = { customWeights[product.id] = grams.toString() }, label = { Text(if (grams >= 1000 && grams % 1000 == 0) (grams / 1000).toString() + " kg" else grams.toString() + " g") }) }
                        }
                    }
                    Text("Price: ${money.format(effectivePrice(product))} / ${effectiveLabel(product)}", fontWeight = FontWeight.Bold)
                    Text(if (product.available) "Available" else "Currently unavailable", color = if (product.available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Divider()
                    Text("Customer reviews", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (reviewsLoading) Text("Reviews load ho rahe hain…")
                    else if (detailReviews.isEmpty()) Text("Abhi is product ke approved reviews nahi hain.")
                    else detailReviews.forEach { review ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${review.customerName} • ${"★".repeat(review.rating.coerceIn(1,5))}", fontWeight = FontWeight.SemiBold)
                            Text(review.reviewText, style = MaterialTheme.typography.bodySmall)
                            Divider()
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = product.available && detailWeightValid, onClick = {
                    addToCart(product)
                    info = "${product.nameEn} cart mein add ho gaya."
                    detailProduct = null
                }) { Text("Add to cart") }
            },
            dismissButton = { TextButton(onClick = { detailProduct = null }) { Text("Close") } }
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
                OutlinedButton(onClick = { complaintPhotoPicker.launch("image/*") }, enabled = !complaintBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (complaintPhotoUri == null) "Attach complaint photo (optional)" else "Change complaint photo")
                }
                if (complaintPhotoUri != null) Text("Photo attached. It will be sent with your complaint.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }, confirmButton = { Button(enabled = !complaintBusy && complaintDescription.trim().length >= 5, onClick = {
            complaintBusy = true
            scope.launch { try {
                val photoBytes = complaintPhotoUri?.let { uri -> withContext(Dispatchers.IO) { compressPhotoBytes(context, uri) } }
                val result = withContext(Dispatchers.IO) {
                    api.submitComplaint(order.optString("id"), order.optString("order_number"), customerMobile, customerAccessKey,
                        complaintItemName, complaintType, complaintDescription.trim(), photoBytes)
                }
                ordersMessage = "Complaint #${result.optJSONObject("complaint")?.optString("complaint_number")} submitted successfully."
                complaintOrder = null
                complaintPhotoUri = null
            } catch (ex: Exception) { ordersMessage = ex.message ?: "Complaint submit nahi hui." } finally { complaintBusy = false } }
        }) { Text(if (complaintBusy) "Submitting..." else "Submit complaint") } }, dismissButton = { TextButton(onClick = { complaintOrder = null; complaintPhotoUri = null }, enabled = !complaintBusy) { Text("Cancel") } })
    }
}


@Composable
private fun DeliveryMiniMap(driverLat:Double,driverLng:Double,customerLat:Double,customerLng:Double){
 val context=LocalContext.current
 val map=remember(driverLat,driverLng,customerLat,customerLng){
  Configuration.getInstance().userAgentValue=context.packageName
  MapView(context).apply{
   setTileSource(TileSourceFactory.MAPNIK);setMultiTouchControls(true);controller.setZoom(12.5)
   val driver=GeoPoint(driverLat,driverLng);controller.setCenter(driver)
   overlays.add(Marker(this).apply{position=driver;title="Delivery partner"})
   overlays.add(Marker(this).apply{position=GeoPoint(25.777084,73.318581);title="Yaseen Kirana Store"})
   if(customerLat!=0.0&&customerLng!=0.0)overlays.add(Marker(this).apply{position=GeoPoint(customerLat,customerLng);title="Delivery address"})
  }
 }
 AndroidView(factory={map},modifier=Modifier.fillMaxWidth().height(190.dp))
 DisposableEffect(map){map.onResume();onDispose{map.onPause();map.onDetach()}}
}
