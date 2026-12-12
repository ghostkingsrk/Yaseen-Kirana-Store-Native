package com.yaseen.kirana.admin

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

class MainActivity:ComponentActivity(){
 private val notificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){}
 private val locationPermission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){}
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  setContent{StoreTheme{AdminScreen(intent.getStringExtra("order_id"))}}
  val prefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
  if(!prefs.getBoolean("location_requested_v1",false)){prefs.edit().putBoolean("location_requested_v1",true).apply();locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))}
  if(Build.VERSION.SDK_INT>=33&&!prefs.getBoolean("notification_requested_v1",false)){prefs.edit().putBoolean("notification_requested_v1",true).apply();notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)}
 }
 override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent);setIntent(intent);setContent{StoreTheme{AdminScreen(intent.getStringExtra("order_id"))}}}
}

private val adminTabs=listOf("Orders","Products","Categories","Banners","Offers","Delivery","Counter","Inventory","Reports","Complaints","Notifications","Settings","Slots","Festival","Feedback","WhatsApp")
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AdminScreen(initialOrderId:String?=null){
 val context=LocalContext.current;val api=remember{StoreApi()};val scope=rememberCoroutineScope()
 var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var session by remember{mutableStateOf<StoreSession?>(null)};var editNameEn by remember{mutableStateOf("")};var editNameHi by remember{mutableStateOf("")};var editBrand by remember{mutableStateOf("")};var editDescription by remember{mutableStateOf("")};var editImageUrl by remember{mutableStateOf("")};var editUnit by remember{mutableStateOf("piece")};var editMrp by remember{mutableStateOf("")}
 var tab by remember{mutableStateOf("Orders")};var busy by remember{mutableStateOf(false)};var message by remember{mutableStateOf("Authorized admin account se login karein.")}
 LaunchedEffect(session?.accessToken) {
  val activeSession = session ?: return@LaunchedEffect
  val fcmPrefs = context.getSharedPreferences("store_fcm", android.content.Context.MODE_PRIVATE)
  while (true) {
   FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
    val lastToken = fcmPrefs.getString("registered_token", null)
    val lastAt = fcmPrefs.getLong("registered_at", 0L)
    val pendingToken = fcmPrefs.getString("pending_token", null)
    if (lastToken != token || System.currentTimeMillis() - lastAt >= 6 * 60 * 60 * 1000L || pendingToken == token) {
     scope.launch {
      val registered = runCatching {
       withContext(Dispatchers.IO) { api.registerFcmToken(token, role = "admin", session = activeSession) }
      }.isSuccess
      if (registered) {
       fcmPrefs.edit().putString("registered_token", token)
        .putLong("registered_at", System.currentTimeMillis())
        .remove("pending_token").apply()
      } else {
       fcmPrefs.edit().putString("pending_token", token).apply()
      }
     }
    }
   }
   delay(6 * 60 * 60 * 1000L)
  }
 }

 var orders by remember{mutableStateOf(emptyList<JSONObject>())};var products by remember{mutableStateOf(emptyList<JSONObject>())};var categories by remember{mutableStateOf(emptyList<JSONObject>())};var banners by remember{mutableStateOf(emptyList<JSONObject>())};var offers by remember{mutableStateOf(emptyList<JSONObject>())};var complaints by remember{mutableStateOf(emptyList<JSONObject>())}
 var selectedOrder by remember{mutableStateOf<JSONObject?>(null)};var billDraft by remember{mutableStateOf(emptyList<JSONObject>())};var otp by remember{mutableStateOf("")};var packingOrder by remember{mutableStateOf<JSONObject?>(null)};var packingDraft by remember{mutableStateOf(emptyList<JSONObject>())};var packingBags by remember{mutableStateOf("0")};var packingNote by remember{mutableStateOf("")};var editProduct by remember{mutableStateOf<JSONObject?>(null)};var editPrice by remember{mutableStateOf("")};var editStock by remember{mutableStateOf("")}
 var trackingOrderId by remember{mutableStateOf<String?>(null)};var counterMenu by remember{mutableStateOf(false)};var counterPackingOpen by remember{mutableStateOf(false)};var counterProduct by remember{mutableStateOf<JSONObject?>(null)};var counterQty by remember{mutableStateOf("1")};var counterWeightGrams by remember{mutableStateOf("")};var counterPricing by remember{mutableStateOf<StoreProductPricing?>(null)};var counterName by remember{mutableStateOf("")};var counterMobile by remember{mutableStateOf("")};var counterMethod by remember{mutableStateOf("cash")};var counterPayment by remember{mutableStateOf("paid")};var counterLines by remember{mutableStateOf(emptyList<JSONObject>())};var report by remember{mutableStateOf<JSONObject?>(null)};var campaignTitle by remember{mutableStateOf("")};var campaignBody by remember{mutableStateOf("")}
 var showAddCategory by remember{mutableStateOf(false)};var newCategoryEn by remember{mutableStateOf("")};var newCategoryHi by remember{mutableStateOf("")};var newCategorySlug by remember{mutableStateOf("")};var showAddProduct by remember{mutableStateOf(false)};var newProductEn by remember{mutableStateOf("")};var newProductHi by remember{mutableStateOf("")};var newProductBrand by remember{mutableStateOf("")};var newProductSlug by remember{mutableStateOf("")};var newProductPrice by remember{mutableStateOf("")};var newProductStock by remember{mutableStateOf("0")};var newProductUnit by remember{mutableStateOf("piece")};var newProductDesc by remember{mutableStateOf("")};var newProductImage by remember{mutableStateOf("")};var newProductCategoryId by remember{mutableStateOf("")};var newProductCategoryMenu by remember{mutableStateOf(false)};var showAddBanner by remember{mutableStateOf(false)};var newBannerTitle by remember{mutableStateOf("")};var newBannerSubtitle by remember{mutableStateOf("")};var newBannerImage by remember{mutableStateOf("")};var showAddOffer by remember{mutableStateOf(false)};var newOfferTitle by remember{mutableStateOf("")};var newOfferDescription by remember{mutableStateOf("")};var newOfferMinimum by remember{mutableStateOf("500")};var newOfferRewardPrice by remember{mutableStateOf("0")};var newOfferKind by remember{mutableStateOf("discounted_product")};var newOfferProductId by remember{mutableStateOf("")};var newOfferFirstOrderOnly by remember{mutableStateOf(false)};var offerProductMenu by remember{mutableStateOf(false)};var shopControl by remember{mutableStateOf(JSONObject())};var deliverySettings by remember{mutableStateOf(JSONObject())};var paymentSettings by remember{mutableStateOf(JSONObject())};var shopOpen by remember{mutableStateOf(true)};var deliveryOrdersEnabled by remember{mutableStateOf(true)};var pickupOrdersEnabled by remember{mutableStateOf(true)};var scheduleEnabled by remember{mutableStateOf(false)};var busyMode by remember{mutableStateOf(false)};var openingTime by remember{mutableStateOf("09:00")};var closingTime by remember{mutableStateOf("21:00")};var extraPrep by remember{mutableStateOf("0")};var customerNotice by remember{mutableStateOf("")};var closedMessage by remember{mutableStateOf("")};var holidayStart by remember{mutableStateOf("")};var holidayEnd by remember{mutableStateOf("")};var deliveryEnabled by remember{mutableStateOf(true)};var deliveryCharge by remember{mutableStateOf("20")};var freeDeliveryMinimum by remember{mutableStateOf("800")};var minimumDeliveryOrder by remember{mutableStateOf("")};var upiEnabled by remember{mutableStateOf(true)};var upiId by remember{mutableStateOf("")};var payeeName by remember{mutableStateOf("Yaseen Kirana Store")}
 val money=remember{NumberFormat.getCurrencyInstance(Locale("en","IN")).apply{maximumFractionDigits=2}}
 fun loadAll(s:StoreSession){
  scope.launch{busy=true;try{
   val result=withContext(Dispatchers.IO){
    listOf(api.adminOrders(s),api.adminTable("store_products","id,name_en,name_hi,brand,price,mrp,unit,stock_qty,is_available,category_id,image_url,expires_on",s),api.adminTable("store_categories","id,name_en,name_hi,is_active,sort_order",s),api.adminTable("store_banners","id,title,subtitle,is_active,sort_order",s),api.adminTable("store_offers","id,title,description,minimum_order,offer_kind,reward_price,is_active,is_first_order_only,reward_product_id",s),api.adminTable("store_complaints","id,complaint_number,order_number,customer_name,customer_mobile,item_name,complaint_type,description,status,admin_note,created_at",s),api.adminTable("store_shop_control","*",s,"&id=eq.1"),api.adminTable("store_delivery_settings","*",s,"&id=eq.1"),api.adminTable("store_payment_settings","*",s,"&id=eq.1"))
   }
   orders=(0 until result[0].length()).mapNotNull{result[0].optJSONObject(it)}
   products=(0 until result[1].length()).mapNotNull{result[1].optJSONObject(it)}
   categories=(0 until result[2].length()).mapNotNull{result[2].optJSONObject(it)}
   banners=(0 until result[3].length()).mapNotNull{result[3].optJSONObject(it)}
   offers=(0 until result[4].length()).mapNotNull{result[4].optJSONObject(it)}
   complaints=(0 until result[5].length()).mapNotNull{result[5].optJSONObject(it)}
   shopControl=result[6].optJSONObject(0)?:JSONObject();deliverySettings=result[7].optJSONObject(0)?:JSONObject();paymentSettings=result[8].optJSONObject(0)?:JSONObject()
   shopOpen=shopControl.optBoolean("shop_open",true);deliveryOrdersEnabled=shopControl.optBoolean("delivery_orders_enabled",true);pickupOrdersEnabled=shopControl.optBoolean("pickup_orders_enabled",true);scheduleEnabled=shopControl.optBoolean("schedule_enabled",false);busyMode=shopControl.optBoolean("busy_mode",false);openingTime=shopControl.optString("opening_time","09:00").take(5);closingTime=shopControl.optString("closing_time","21:00").take(5);extraPrep=shopControl.optString("extra_prep_minutes","0");customerNotice=shopControl.optString("customer_notice","");closedMessage=shopControl.optString("closed_message","");holidayStart=shopControl.optString("holiday_start","").take(10);holidayEnd=shopControl.optString("holiday_end","").take(10);deliveryEnabled=deliverySettings.optBoolean("delivery_enabled",true);deliveryCharge=deliverySettings.optString("delivery_charge","20");freeDeliveryMinimum=deliverySettings.optString("free_delivery_minimum","800");minimumDeliveryOrder=deliverySettings.optString("minimum_order_amount","");upiEnabled=paymentSettings.optBoolean("upi_enabled",true);upiId=paymentSettings.optString("upi_id","");payeeName=paymentSettings.optString("payee_name","Yaseen Kirana Store")
   if(!initialOrderId.isNullOrBlank()){selectedOrder=orders.firstOrNull{it.optString("id")==initialOrderId};tab="Orders"}
   message="Data refreshed • ${orders.size} orders • ${products.size} products"
  }catch(e:Exception){message=e.message?: "Data load nahi hua"}finally{busy=false}}
 }
 fun toggleAdminFlag(table:String,row:JSONObject,field:String){val s=session?:return;scope.launch{try{withContext(Dispatchers.IO){api.adminPatch(table,row.optString("id"),JSONObject().put(field,!row.optBoolean(field)),s)};message="Saved.";loadAll(s)}catch(e:Exception){message=e.message?: "Update failed"}}}
 fun runOrderAction(order:JSONObject,status:String){
  val s=session?:return;val id=order.optString("id")
  scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminUpdateOrderStatus(id,status,s);api.sendOrderStatusNotification(id,s)};message="Order #${order.optString("order_number")} updated: $status";loadAll(s)}catch(e:Exception){message=e.message?: "Order update nahi hua";busy=false}}
 }
 if(session==null){
  Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){
   Text("YASEEN",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Black,color=MaterialTheme.colorScheme.primary)
   Text("KIRANA STORE  •  ADMIN",style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.secondary)
   Spacer(Modifier.height(26.dp));Text("Secure Admin Login",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
   OutlinedTextField(email,{email=it},Modifier.fillMaxWidth(),label={Text("Admin email")},singleLine=true)
   OutlinedTextField(password,{password=it},Modifier.fillMaxWidth(),label={Text("Password")},singleLine=true)
   Button(enabled=!busy&&email.isNotBlank()&&password.isNotBlank(),onClick={busy=true;scope.launch{try{val s=withContext(Dispatchers.IO){api.signIn(email.trim(),password)};session=s;loadAll(s)}catch(e:Exception){message=e.message?: "Login failed"}finally{busy=false}}},modifier=Modifier.fillMaxWidth().padding(top=14.dp)){Text(if(busy)"Please wait..." else "Secure Login")}
   Text(message,Modifier.padding(top=12.dp),color=MaterialTheme.colorScheme.error)
  }
 }else{
  Scaffold(topBar={TopAppBar(title={Column{Text("Yaseen Kirana Store",fontWeight=FontWeight.Bold);Text("ADMIN CONTROL PANEL",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)}},actions={TextButton(onClick={loadAll(session!!)},enabled=!busy){Text("Refresh")};TextButton(onClick={session=null;password=""}){Text("Logout")}})},bottomBar={NavigationBar{adminTabs.take(5).forEach{t->NavigationBarItem(selected=tab==t,onClick={tab=t},icon={Text(when(t){"Orders"->"▣";"Products"->"▤";"Categories"->"▦";"Banners"->"▧";else->"★"})},label={Text(t)})}}}){pad->
   Column(Modifier.fillMaxSize().padding(pad)){
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=12.dp, vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){adminTabs.drop(5).forEach{t->FilterChip(selected=tab==t,onClick={tab=t},label={Text(t)})}}
    Text(message,Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=5.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
    when(tab){
     "Orders"->LazyColumn(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("new","accepted","processing","out_for_delivery","completed").forEach{st->AssistChip(onClick={message="Filter: $st"},label={Text("$st: "+orders.count{it.optString("order_status")==st})})}}}
      items(orders){o->val st=o.optString("order_status");ElevatedCard(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
       Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Order #${o.optString("order_number")}",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);AssistChip(onClick={selectedOrder=o},label={Text(st.replace('_',' '))})}
       Text("${o.optString("customer_name")} • ${o.optString("customer_mobile")}")
       Text(if(o.optString("order_type")=="pickup")"Pickup • ${o.optString("pickup_time")}" else o.optString("delivery_address"),style=MaterialTheme.typography.bodySmall)
       Text("Total: ${money.format(o.optDouble("total"))} • ${o.optString("payment_method")} / ${o.optString("payment_status")}",fontWeight=FontWeight.SemiBold)
       val lines=o.optJSONArray("items")?:JSONArray();for(i in 0 until minOf(lines.length(),4)){val x=lines.optJSONObject(i)?:JSONObject();Text("• ${x.optString("product_name")} × ${x.optString("quantity")}",style=MaterialTheme.typography.bodySmall)}
       Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){TextButton(onClick={selectedOrder=o}){Text("Details / Bill")};when(st){"new"->Button(enabled=!busy,onClick={runOrderAction(o,"accepted")}){Text("Accept")};"accepted"->Button(enabled=!busy,onClick={runOrderAction(o,"processing")}){Text("Processing")};"processing"->{Button(enabled=!busy,onClick={if(o.optString("order_type")=="home_delivery")runOrderAction(o,"out_for_delivery")else runOrderAction(o,"completed")}){Text(if(o.optString("order_type")=="home_delivery")"Out for Delivery" else "Complete Pickup")}};"out_for_delivery"->OutlinedButton(onClick={selectedOrder=o;otp=""}){Text("Verify OTP")}}
       }
      }}}
     }
     "Products"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Button(onClick={showAddProduct=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Product")}};items(products){p->ElevatedCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);if(p.optString("brand").isNotBlank())Text(p.optString("brand"),style=MaterialTheme.typography.labelSmall);Text("₹${p.optString("price")} • Stock ${p.optString("stock_qty")} • ${p.optString("unit")}",style=MaterialTheme.typography.bodySmall);Text(if(p.optBoolean("is_available"))"Active" else "Hidden",style=MaterialTheme.typography.labelSmall)};Column{TextButton(onClick={editProduct=p;editPrice=p.optString("price");editStock=p.optString("stock_qty");editNameEn=p.optString("name_en");editNameHi=p.optString("name_hi");editBrand=p.optString("brand");editDescription=p.optString("description_hi");editImageUrl=p.optString("image_url");editUnit=p.optString("unit","piece");editMrp=p.optString("mrp")}){Text("Quick Edit")};TextButton(onClick={toggleAdminFlag("store_products",p,"is_available")}){Text(if(p.optBoolean("is_available"))"Hide" else "Show")}}}}}}
     "Categories"->Column{Button(onClick={showAddCategory=true},modifier=Modifier.fillMaxWidth().padding(12.dp)){Text("＋ Add Category")};SimpleAdminList(categories,"name_hi","name_en"){row->toggleAdminFlag("store_categories",row,"is_active")}}
     "Banners"->Column{Button(onClick={showAddBanner=true},modifier=Modifier.fillMaxWidth().padding(12.dp)){Text("＋ Add Banner")};SimpleAdminList(banners,"title","subtitle"){row->toggleAdminFlag("store_banners",row,"is_active")}}
     "Offers"->Column{Button(onClick={showAddOffer=true;newOfferTitle="";newOfferDescription="";newOfferMinimum="500";newOfferRewardPrice="0";newOfferKind="discounted_product";newOfferProductId=""},modifier=Modifier.fillMaxWidth().padding(12.dp)){Text("＋ Add / Replace Active Offer")};SimpleAdminList(offers,"title","description"){row->toggleAdminFlag("store_offers",row,"is_active")}}
     "Delivery"->LazyColumn(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Text("Live Delivery Control",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Shop location: 25.777084, 73.318581");Text("Location sharing sirf Out for Delivery order ke liye active rahegi.")};items(orders.filter{it.optString("order_status")=="out_for_delivery"&&it.optString("order_type")=="home_delivery"}){o->ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text("Order #${o.optString("order_number")} • ${o.optString("customer_name")}",fontWeight=FontWeight.Bold);Text(o.optString("delivery_address"));Button(onClick={trackingOrderId=if(trackingOrderId==o.optString("id"))null else o.optString("id")}){Text(if(trackingOrderId==o.optString("id"))"Stop location sharing" else "Start live location sharing")};Text(if(trackingOrderId==o.optString("id"))"Location sharing active while this screen remains open." else "Tap to share current delivery location.")}}}}
     "Counter"->if(counterPackingOpen){Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Counter Bill Packing",fontWeight=FontWeight.Bold);TextButton(onClick={counterPackingOpen=false}){Text("Back to Billing")}};AdminCounterPackingPanel(api,session!!){message=it}}}else Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      Text("Offline Sale / Counter Billing",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
      OutlinedButton(onClick={counterPackingOpen=true},modifier=Modifier.fillMaxWidth()){Text("📦 Counter Bill Packing")}
      OutlinedTextField(counterName,{counterName=it},Modifier.fillMaxWidth(),label={Text("Customer name (optional)")})
      OutlinedTextField(counterMobile,{counterMobile=it.filter(Char::isDigit).take(15)},Modifier.fillMaxWidth(),label={Text("Mobile (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
      Box{OutlinedButton(onClick={counterMenu=true},modifier=Modifier.fillMaxWidth()){Text(counterProduct?.optString("name_hi").orEmpty().ifBlank{counterProduct?.optString("name_en")?: "Select product"})};DropdownMenu(expanded=counterMenu,onDismissRequest={counterMenu=false}){products.filter{it.optBoolean("is_available",true)}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={counterProduct=p;counterWeightGrams="";counterPricing=null;counterMenu=false;scope.launch{counterPricing=runCatching{withContext(Dispatchers.IO){api.productPricing(p.optString("id"))}}.getOrNull()}})}}}
      if(counterPricing?.customWeightEnabled==true){val pricing=counterPricing!!;val maxGrams=pricing.maxGrams;val ratePerKg=pricing.ratePerKg;OutlinedTextField(counterWeightGrams,{counterWeightGrams=it.filter(Char::isDigit).take(6)},Modifier.fillMaxWidth(),label={Text("Loose weight in grams (min ${pricing.minGrams} g)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf(100,250,500,750,1000).filter{g->g>=pricing.minGrams&&(maxGrams==null||g<=maxGrams)&&((g-pricing.minGrams)%pricing.stepGrams.coerceAtLeast(1)==0)}.forEach{g->FilterChip(selected=counterWeightGrams==g.toString(),onClick={counterWeightGrams=g.toString()},label={Text(if(g==1000)"1 kg" else "$g g")})}};val grams=counterWeightGrams.toIntOrNull();val valid=grams!=null&&grams>=pricing.minGrams&&(maxGrams==null||grams<=maxGrams)&&((grams-pricing.minGrams)%pricing.stepGrams.coerceAtLeast(1)==0);if(valid&&ratePerKg!=null)Text("Estimated loose amount: ₹"+String.format(Locale.US,"%.2f",ratePerKg*grams!!/1000.0),fontWeight=FontWeight.SemiBold)else Text("Weight min/max aur ${pricing.stepGrams} g step ke hisaab se bharein.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)}else OutlinedTextField(counterQty,{counterQty=it},Modifier.fillMaxWidth(),label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
      Button(enabled=counterProduct!=null&&if(counterPricing?.customWeightEnabled==true){val p=counterPricing!!;val maxGrams=p.maxGrams;val ratePerKg=p.ratePerKg;val g=counterWeightGrams.toIntOrNull();g!=null&&ratePerKg!=null&&g>=p.minGrams&&(maxGrams==null||g<=maxGrams)&&((g-p.minGrams)%p.stepGrams.coerceAtLeast(1)==0)}else counterQty.toDoubleOrNull()!=null&&counterQty.toDouble()>0,onClick={val p=counterProduct!!;val loose=counterPricing?.customWeightEnabled==true;val grams=counterWeightGrams.toIntOrNull();val line=JSONObject().put("product_id",p.optString("id")).put("product_name",p.optString("name_hi").ifBlank{p.optString("name_en")}).put("unit",if(loose)p.optString("unit","kg")else p.optString("unit","piece")).put("quantity",if(loose)grams!!.toDouble()/1000.0 else counterQty.toDouble()).put("unit_price",if(loose)counterPricing?.ratePerKg?:p.optDouble("price") else p.optDouble("price"));counterLines=counterLines+line;counterProduct=null;counterQty="1";counterWeightGrams="";counterPricing=null}){Text("Add item to bill")}
      LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){items(counterLines){line->Text("${line.optString("product_name")} × ${line.optString("quantity")}  ₹${line.optString("unit_price")}")}}
      Text("Bill total: ₹"+counterLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}.let{"%.2f".format(Locale.US,it)},fontWeight=FontWeight.Bold)
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=counterMethod=="cash",onClick={counterMethod="cash"},label={Text("Cash")});FilterChip(selected=counterMethod=="upi",onClick={counterMethod="upi"},label={Text("UPI")});FilterChip(selected=counterMethod=="card",onClick={counterMethod="card"},label={Text("Card")})}
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=counterPayment=="paid",onClick={counterPayment="paid"},label={Text("Paid")});FilterChip(selected=counterPayment=="pending",onClick={counterPayment="pending"},label={Text("Pending")})}
      Button(enabled=counterLines.isNotEmpty()&&!busy,onClick={val s=session!!;scope.launch{busy=true;try{val arr=JSONArray();counterLines.forEach{arr.put(it)};val result=withContext(Dispatchers.IO){api.createCounterSale(java.util.UUID.randomUUID().toString(),counterName,counterMobile,counterMethod,counterPayment,"Counter APK",arr,s)};message="Counter bill #${result.optString("counter_number")} saved.";counterLines=emptyList();counterName="";counterMobile=""}catch(e:Exception){message=e.message?: "Counter bill save nahi hua"}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("Save Counter Bill")}
     }
     "Inventory"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Text("Low Stock & Expiry Alerts",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)};items(products.filter{it.optDouble("stock_qty")<=5||(!it.isNull("expires_on")&&it.optString("expires_on").isNotBlank())}){p->ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);Text("Stock: ${p.optString("stock_qty")} • ${p.optString("unit")}");if(p.optString("expires_on").isNotBlank())Text("Expiry: ${p.optString("expires_on")}")}}}}
     "Reports"->Column(Modifier.padding(16.dp)){var from by remember{mutableStateOf("2026-12-01")};var to by remember{mutableStateOf("2026-12-31")};OutlinedTextField(from,{from=it},label={Text("From (YYYY-MM-DD)")});OutlinedTextField(to,{to=it},label={Text("To (YYYY-MM-DD)")});Button(onClick={scope.launch{try{report=withContext(Dispatchers.IO){api.adminSalesReport(from,to,session!!)};message="Sales report loaded"}catch(e:Exception){message=e.message?: "Report error"}}}){Text("Load Sales Report")};report?.let{Text(it.toString())}}
     "Complaints"->LazyColumn(Modifier.padding(12.dp)){items(complaints){c->ElevatedCard(Modifier.fillMaxWidth().padding(bottom=8.dp)){Column(Modifier.padding(12.dp)){Text("Complaint #${c.optString("complaint_number")} • ${c.optString("status")}",fontWeight=FontWeight.Bold);Text("${c.optString("customer_name")} • ${c.optString("customer_mobile")}");Text(c.optString("item_name"));Text(c.optString("description"));Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("received","under_review","resolved","rejected").forEach{status->TextButton(onClick={val ss=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminUpdateComplaint(c.optString("id"),status,c.optString("admin_note"),ss)};message="Complaint #${c.optString("complaint_number")} updated.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Complaint update failed"}}}){Text(status.replace("_"," "))}}}}}}}
     "Slots"->AdminSlotsPanel(api,session!!){message=it}
     "Festival"->AdminFestivalPanel(api,session!!,products,categories){message=it}
     "Feedback"->AdminFeedbackPanel(api,session!!){message=it}
     "WhatsApp"->AdminWhatsAppPanel(api,session!!,products){message=it}
     "Settings"->LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
      item{Text("Shop & Store Settings",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Shop open");Switch(shopOpen,{shopOpen=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Home delivery orders");Switch(deliveryOrdersEnabled,{deliveryOrdersEnabled=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Pickup orders");Switch(pickupOrdersEnabled,{pickupOrdersEnabled=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Scheduled opening hours");Switch(scheduleEnabled,{scheduleEnabled=it})}}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Busy mode");Switch(busyMode,{busyMode=it})}}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(openingTime,{openingTime=it},Modifier.weight(1f),label={Text("Opens HH:mm")});OutlinedTextField(closingTime,{closingTime=it},Modifier.weight(1f),label={Text("Closes HH:mm")})}}
      item{OutlinedTextField(extraPrep,{extraPrep=it},Modifier.fillMaxWidth(),label={Text("Extra preparation minutes")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))}
      item{OutlinedTextField(customerNotice,{customerNotice=it},Modifier.fillMaxWidth(),label={Text("Customer notice")})}
      item{OutlinedTextField(closedMessage,{closedMessage=it},Modifier.fillMaxWidth(),label={Text("Closed message")})}
      item{Text("Holiday dates (optional)",fontWeight=FontWeight.SemiBold)}
      item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(holidayStart,{holidayStart=it},Modifier.weight(1f),label={Text("Start YYYY-MM-DD")});OutlinedTextField(holidayEnd,{holidayEnd=it},Modifier.weight(1f),label={Text("End YYYY-MM-DD")})}}
      item{Divider()}
      item{Text("Delivery & Payment",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Home delivery available");Switch(deliveryEnabled,{deliveryEnabled=it})}}
      item{OutlinedTextField(deliveryCharge,{deliveryCharge=it},Modifier.fillMaxWidth(),label={Text("Delivery charge ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{OutlinedTextField(freeDeliveryMinimum,{freeDeliveryMinimum=it},Modifier.fillMaxWidth(),label={Text("Free delivery above ₹")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{OutlinedTextField(minimumDeliveryOrder,{minimumDeliveryOrder=it},Modifier.fillMaxWidth(),label={Text("Minimum delivery order (blank = none)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
      item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("UPI enabled");Switch(upiEnabled,{upiEnabled=it})}}
      item{OutlinedTextField(upiId,{upiId=it},Modifier.fillMaxWidth(),label={Text("UPI ID")})}
      item{OutlinedTextField(payeeName,{payeeName=it},Modifier.fillMaxWidth(),label={Text("UPI payee name")})}
      item{Button(enabled=!busy&&deliveryCharge.toDoubleOrNull()!=null&&freeDeliveryMinimum.toDoubleOrNull()!=null&&(minimumDeliveryOrder.isBlank()||minimumDeliveryOrder.toDoubleOrNull()!=null),onClick={val ss=session!!;scope.launch{busy=true;try{val shop=JSONObject().put("id",1).put("shop_open",shopOpen).put("delivery_orders_enabled",deliveryOrdersEnabled).put("pickup_orders_enabled",pickupOrdersEnabled).put("schedule_enabled",scheduleEnabled).put("busy_mode",busyMode).put("opening_time",openingTime).put("closing_time",closingTime).put("extra_prep_minutes",extraPrep.toIntOrNull()?:0).put("customer_notice",customerNotice).put("closed_message",closedMessage).put("holiday_start",if(holidayStart.isBlank())JSONObject.NULL else holidayStart).put("holiday_end",if(holidayEnd.isBlank())JSONObject.NULL else holidayEnd);val delivery=JSONObject().put("id",1).put("delivery_enabled",deliveryEnabled).put("delivery_charge",deliveryCharge.toDouble()).put("free_delivery_minimum",freeDeliveryMinimum.toDouble()).put("minimum_order_amount",minimumDeliveryOrder.toDoubleOrNull()?:JSONObject.NULL);val payment=JSONObject().put("id",1).put("upi_enabled",upiEnabled).put("upi_id",upiId.trim()).put("payee_name",payeeName.trim());withContext(Dispatchers.IO){api.adminUpsertSettings("store_shop_control",shop,ss);api.adminUpsertSettings("store_delivery_settings",delivery,ss);api.adminUpsertSettings("store_payment_settings",payment,ss)};message="Store settings saved and database-verified.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Settings save failed"}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("Save Store Settings")}}
     }
     "Notifications"->Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){Text("Customer Broadcast",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);OutlinedTextField(campaignTitle,{campaignTitle=it},Modifier.fillMaxWidth(),label={Text("Notification title")});OutlinedTextField(campaignBody,{campaignBody=it},Modifier.fillMaxWidth(),label={Text("Message")},minLines=3);Button(enabled=campaignTitle.isNotBlank()&&campaignBody.isNotBlank()&&!busy,onClick={scope.launch{busy=true;try{withContext(Dispatchers.IO){api.sendCampaign(campaignTitle,campaignBody,session!!)};message="Notification campaign request sent."}catch(e:Exception){message=e.message?: "Send failed"}finally{busy=false}}}){Text("Send Notification")}}
    }
   }
  }
 }
 LaunchedEffect(selectedOrder?.optString("id")){val arr=selectedOrder?.optJSONArray("items")?:JSONArray();billDraft=(0 until arr.length()).mapNotNull{arr.optJSONObject(it)?.let{v->JSONObject(v.toString())}}}
 LaunchedEffect(packingOrder?.optString("id")){
  val order=packingOrder
  if(order!=null){
   val items=order.optJSONArray("items")?:JSONArray()
   val saved=order.optJSONArray("packing_checklist")?:JSONArray()
   val byId=(0 until saved.length()).mapNotNull{saved.optJSONObject(it)}.associateBy{it.optString("item_id")}
   packingDraft=(0 until items.length()).mapNotNull{items.optJSONObject(it)?.let{item->
    val id=item.optString("id");val old=byId[id]
    JSONObject().put("item_id",id).put("product_name",item.optString("product_name")).put("unit",item.optString("unit")).put("ordered_quantity",item.optDouble("quantity")).put("packed_quantity",old?.optDouble("packed_quantity")?:0.0)
   }}
   packingBags=order.optString("packing_bag_count","0").ifBlank{"0"}
   packingNote=order.optString("packing_note","")
  }
 }

 LaunchedEffect(trackingOrderId,orders){if(trackingOrderId!=null&&orders.none{it.optString("id")==trackingOrderId&&it.optString("order_status")=="out_for_delivery"})trackingOrderId=null}
 DisposableEffect(trackingOrderId,session){val id=trackingOrderId;val s=session;var listener:LocationListener?=null;val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager;if(id!=null&&s!=null&&ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){listener=object:LocationListener{override fun onLocationChanged(location:Location){scope.launch{runCatching{withContext(Dispatchers.IO){api.adminUpdateDeliveryLocation(id,location.latitude,location.longitude,s)}}}}};runCatching{lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,15000L,15f,listener!!)} };onDispose{listener?.let{runCatching{lm.removeUpdates(it)}}}}
 if(packingOrder!=null){val o=packingOrder!!;AlertDialog(onDismissRequest={packingOrder=null},title={Text("📦 Packaging Verification • #"+o.optString("order_number"))},text={Column(Modifier.heightIn(max=480.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("Har item ko pack karne ke baad quantity verify karein.");packingDraft.forEachIndexed{index,row->val ordered=row.optDouble("ordered_quantity");val packed=row.optDouble("packed_quantity");ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(row.optString("product_name"),fontWeight=FontWeight.SemiBold);Text("Ordered: "+ordered+" "+row.optString("unit"));Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=packed==ordered&&ordered>0,onCheckedChange={checked->packingDraft=packingDraft.mapIndexed{i,x->if(i==index)JSONObject(x.toString()).put("packed_quantity",if(checked)ordered else 0.0)else x}});Text("Fully packed");OutlinedTextField(packed.toString().removeSuffix(".0"),{v->val n=v.toDoubleOrNull();if(n!=null&&n>=0&&n<=ordered)packingDraft=packingDraft.mapIndexed{i,x->if(i==index)JSONObject(x.toString()).put("packed_quantity",n)else x}},Modifier.weight(1f),label={Text("Packed qty")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}}}};OutlinedTextField(packingBags,{packingBags=it.filter(Char::isDigit).take(4)},Modifier.fillMaxWidth(),label={Text("Theli / katte ki ginti")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number));OutlinedTextField(packingNote,{packingNote=it.take(300)},Modifier.fillMaxWidth(),label={Text("Packing note (optional)")})}},confirmButton={Button(enabled=!busy&&packingDraft.isNotEmpty()&&packingDraft.all{val q=it.optDouble("packed_quantity");q>=0&&q<=it.optDouble("ordered_quantity")}&&packingBags.toIntOrNull()!=null&&(packingBags.toIntOrNull()?:-1)<=1000,onClick={val s=session!!;val id=o.optString("id");scope.launch{busy=true;try{val list=JSONArray();packingDraft.forEach{list.put(JSONObject().put("item_id",it.optString("item_id")).put("packed_quantity",it.optDouble("packed_quantity")))};val result=withContext(Dispatchers.IO){api.adminRpc("admin_update_order_packing",s,JSONObject().put("p_order_id",id).put("p_checklist",list).put("p_bag_count",packingBags.toInt()).put("p_note",packingNote))};message=if(result.optBoolean("packing_complete"))"✓ Packing verified. Ab dispatch/pickup complete kar sakte hain." else "Packing progress saved. Sabhi item quantity verify karna baaki hai.";packingOrder=null;loadAll(s)}catch(e:Exception){message=e.message?: "Packing save nahi hui"}finally{busy=false}}}){Text(if(busy)"Saving…" else "Save Packing Verification")}},dismissButton={TextButton(onClick={packingOrder=null}){Text("Close")}})}
 if(selectedOrder!=null){val o=selectedOrder!!;AlertDialog(onDismissRequest={selectedOrder=null},title={Text("Order #${o.optString("order_number")}")},text={Column(Modifier.heightIn(max=480.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){Text("Customer: ${o.optString("customer_name")} • ${o.optString("customer_mobile")}");Text("Status: ${o.optString("order_status")}");Text("Address: ${o.optString("delivery_address")}");Text("Total: ₹${o.optString("total")}");if(o.optString("order_status") !in listOf("completed","cancelled")){Button(onClick={packingOrder=o},modifier=Modifier.fillMaxWidth()){Text(if(o.optString("packing_verified_at").isNotBlank())"✓ Packing verified • View / Update" else "📦 Open Packaging Verification")}};if(o.optString("order_status")=="out_for_delivery"){Text("Delivery OTP verification");OutlinedTextField(otp,{otp=it.filter(Char::isDigit).take(8)},label={Text("Enter delivery OTP")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))};Text("Bill editor • quantity and unit price",fontWeight=FontWeight.Bold);billDraft.forEachIndexed{index,x->Column{Text(x.optString("product_name"),fontWeight=FontWeight.SemiBold);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(x.optString("quantity"),{v->billDraft=billDraft.mapIndexed{j,item->if(j==index)JSONObject(item.toString()).put("quantity",v) else item}},Modifier.weight(1f),label={Text("Qty")});OutlinedTextField(x.optString("unit_price"),{v->billDraft=billDraft.mapIndexed{j,item->if(j==index)JSONObject(item.toString()).put("unit_price",v) else item}},Modifier.weight(1f),label={Text("Unit price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}}};Text("Revised total is calculated by the secure database function.",style=MaterialTheme.typography.bodySmall)}},confirmButton={Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){if(o.optString("order_status") !in listOf("completed","cancelled")){TextButton(onClick={val s=session!!;scope.launch{try{val items=JSONArray();billDraft.forEach{items.put(JSONObject(it.toString()).put("quantity",it.optString("quantity").toDouble()).put("unit_price",it.optString("unit_price").toDouble()))};withContext(Dispatchers.IO){api.adminEditBill(o.optString("id"),items,"Revised from Admin APK",s)};message="Bill updated; customer notification saved.";selectedOrder=null;loadAll(s)}catch(e:Exception){message=e.message?: "Bill update failed"}}}){Text("Save Bill")}};if(o.optString("payment_status")=="pending"){TextButton(onClick={val ss=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminUpdatePaymentStatus(o.optString("id"),"paid",ss)};message="Payment marked as received.";selectedOrder=null;loadAll(ss)}catch(ex:Exception){message=ex.message?: "Payment update failed"}}}){Text("Mark Paid")}};if(o.optString("order_status")=="out_for_delivery"){Button(onClick={val s=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminVerifyOtp(o.optString("id"),otp,s);api.sendOrderStatusNotification(o.optString("id"),s)};message="OTP verified. Order completed.";selectedOrder=null;loadAll(s)}catch(e:Exception){message=e.message?: "OTP verify failed"}}},enabled=otp.length>=4){Text("Verify OTP")}};if(o.optString("order_status") in listOf("new","accepted","processing")){TextButton(onClick={selectedOrder=null;runOrderAction(o,"cancelled")}){Text("Cancel Order")}}}},dismissButton={TextButton(onClick={selectedOrder=null}){Text("Close")}})}
 if(showAddOffer){AlertDialog(onDismissRequest={showAddOffer=false},title={Text("Create Active Offer")},text={Column(Modifier.heightIn(max=480.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){OutlinedTextField(newOfferTitle,{newOfferTitle=it},label={Text("Offer title")});OutlinedTextField(newOfferDescription,{newOfferDescription=it},label={Text("Description")},minLines=2);OutlinedTextField(newOfferMinimum,{newOfferMinimum=it},label={Text("Minimum cart value")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=newOfferKind=="discounted_product",onClick={newOfferKind="discounted_product"},label={Text("Discounted")});FilterChip(selected=newOfferKind=="free_product",onClick={newOfferKind="free_product"},label={Text("Free")})};Box{OutlinedButton(onClick={offerProductMenu=true},modifier=Modifier.fillMaxWidth()){Text(products.firstOrNull{it.optString("id")==newOfferProductId}?.optString("name_hi").orEmpty().ifBlank{products.firstOrNull{it.optString("id")==newOfferProductId}?.optString("name_en")?:"Select reward product"})};DropdownMenu(expanded=offerProductMenu,onDismissRequest={offerProductMenu=false}){products.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={newOfferProductId=p.optString("id");offerProductMenu=false})}}};OutlinedTextField(newOfferRewardPrice,{newOfferRewardPrice=it},label={Text("Reward price (₹)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("First order only");Switch(newOfferFirstOrderOnly,{newOfferFirstOrderOnly=it})};Text("Customer must manually add/claim the reward; it will not be auto-added.",style=MaterialTheme.typography.bodySmall)}},confirmButton={Button(enabled=newOfferTitle.isNotBlank()&&newOfferMinimum.toDoubleOrNull()!=null&&newOfferRewardPrice.toDoubleOrNull()!=null&&newOfferProductId.isNotBlank()&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{offers.filter{it.optBoolean("is_active")}.forEach{old->withContext(Dispatchers.IO){api.adminPatch("store_offers",old.optString("id"),JSONObject().put("is_active",false),ss)}};val body=JSONObject().put("title",newOfferTitle.trim()).put("description",newOfferDescription.trim()).put("minimum_order",newOfferMinimum.toDouble()).put("offer_kind",newOfferKind).put("reward_product_id",newOfferProductId).put("reward_price",newOfferRewardPrice.toDouble()).put("is_first_order_only",newOfferFirstOrderOnly).put("is_active",true);withContext(Dispatchers.IO){api.adminInsert("store_offers",body,ss)};showAddOffer=false;message="Active offer created. Previous offer deactivated.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Offer save failed"}finally{busy=false}}}){Text("Save Offer")}},dismissButton={TextButton(onClick={showAddOffer=false}){Text("Cancel")}})}
 if(showAddBanner){AlertDialog(onDismissRequest={showAddBanner=false},title={Text("Add Banner")},text={Column{OutlinedTextField(newBannerTitle,{newBannerTitle=it},label={Text("Title")});OutlinedTextField(newBannerSubtitle,{newBannerSubtitle=it},label={Text("Subtitle")});OutlinedTextField(newBannerImage,{newBannerImage=it},label={Text("Image URL")})}},confirmButton={Button(enabled=newBannerTitle.isNotBlank()&&newBannerImage.startsWith("https://")&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{withContext(Dispatchers.IO){api.adminInsert("store_banners",JSONObject().put("title",newBannerTitle.trim()).put("subtitle",newBannerSubtitle.trim()).put("image_url",newBannerImage.trim()),ss)};showAddBanner=false;newBannerTitle="";newBannerSubtitle="";newBannerImage="";message="Banner added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Banner save failed"}finally{busy=false}}}){Text("Save Banner")}},dismissButton={TextButton(onClick={showAddBanner=false}){Text("Cancel")}})}
 if(showAddProduct){AlertDialog(onDismissRequest={showAddProduct=false},title={Text("Add Product")},text={Column(Modifier.heightIn(max=500.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(newProductEn,{newProductEn=it},label={Text("English product name")});OutlinedTextField(newProductHi,{newProductHi=it},label={Text("Hindi product name")});OutlinedTextField(newProductBrand,{newProductBrand=it},label={Text("Brand / Company (optional)")});OutlinedTextField(newProductSlug,{newProductSlug=it},label={Text("Unique slug")});Box{OutlinedButton(onClick={newProductCategoryMenu=true},modifier=Modifier.fillMaxWidth()){Text(categories.firstOrNull{it.optString("id")==newProductCategoryId}?.optString("name_hi").orEmpty().ifBlank{categories.firstOrNull{it.optString("id")==newProductCategoryId}?.optString("name_en")?:"Select category"})};DropdownMenu(expanded=newProductCategoryMenu,onDismissRequest={newProductCategoryMenu=false}){categories.forEach{cat->DropdownMenuItem(text={Text(cat.optString("name_hi").ifBlank{cat.optString("name_en")})},onClick={newProductCategoryId=cat.optString("id");newProductCategoryMenu=false})}}};OutlinedTextField(newProductDesc,{newProductDesc=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(newProductPrice,{newProductPrice=it},label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductStock,{newProductStock=it},label={Text("Opening stock")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductUnit,{newProductUnit=it},label={Text("Unit")});OutlinedTextField(newProductImage,{newProductImage=it},label={Text("Image URL")})}},confirmButton={Button(enabled=newProductEn.isNotBlank()&&newProductPrice.toDoubleOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val slug=newProductSlug.ifBlank{newProductEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')};val body=JSONObject().put("name_en",newProductEn.trim()).put("name_hi",newProductHi.trim()).put("brand",newProductBrand.trim().ifBlank{JSONObject.NULL}).put("slug",slug).put("category_id",if(newProductCategoryId.isBlank())JSONObject.NULL else newProductCategoryId).put("description_hi",newProductDesc).put("price",newProductPrice.toDouble()).put("stock_qty",newProductStock.toDoubleOrNull()?:0.0).put("unit",newProductUnit.ifBlank{"piece"}).put("image_url",newProductImage.ifBlank{JSONObject.NULL});withContext(Dispatchers.IO){api.adminInsert("store_products",body,ss)};showAddProduct=false;newProductEn="";newProductHi="";newProductBrand="";newProductSlug="";newProductCategoryId="";newProductPrice="";newProductStock="0";newProductDesc="";newProductImage="";message="Product added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Product save failed"}finally{busy=false}}}){Text("Save Product")}},dismissButton={TextButton(onClick={showAddProduct=false}){Text("Cancel")}})}
 if(showAddCategory){AlertDialog(onDismissRequest={showAddCategory=false},title={Text("Add Category")},text={Column{OutlinedTextField(newCategoryEn,{newCategoryEn=it},label={Text("English name")});OutlinedTextField(newCategoryHi,{newCategoryHi=it},label={Text("Hindi name")});OutlinedTextField(newCategorySlug,{newCategorySlug=it},label={Text("Slug")})}},confirmButton={Button(enabled=newCategoryEn.isNotBlank()&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val slug=newCategorySlug.ifBlank{newCategoryEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')};withContext(Dispatchers.IO){api.adminInsert("store_categories",JSONObject().put("name_en",newCategoryEn.trim()).put("name_hi",newCategoryHi.trim()).put("slug",slug),ss)};showAddCategory=false;newCategoryEn="";newCategoryHi="";newCategorySlug="";message="Category added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Category save failed"}finally{busy=false}}}){Text("Save Category")}},dismissButton={TextButton(onClick={showAddCategory=false}){Text("Cancel")}})}
 if(editProduct!=null){val p=editProduct!!;AlertDialog(onDismissRequest={editProduct=null},title={Text("Edit Product Details")},text={Column(Modifier.heightIn(max=520.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(editNameEn,{editNameEn=it},label={Text("English name")});OutlinedTextField(editNameHi,{editNameHi=it},label={Text("Hindi name")});OutlinedTextField(editBrand,{editBrand=it},label={Text("Brand / Company (optional)")});OutlinedTextField(editDescription,{editDescription=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(editPrice,{editPrice=it},label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editMrp,{editMrp=it},label={Text("MRP (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editStock,{editStock=it},label={Text("Stock quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editUnit,{editUnit=it},label={Text("Unit")});OutlinedTextField(editImageUrl,{editImageUrl=it},label={Text("Image URL")})}},confirmButton={Button(enabled=editNameEn.isNotBlank()&&editPrice.toDoubleOrNull()!=null&&editStock.toDoubleOrNull()!=null,onClick={scope.launch{try{val body=JSONObject().put("name_en",editNameEn.trim()).put("name_hi",editNameHi.trim()).put("brand",editBrand.trim().ifBlank{JSONObject.NULL}).put("description_hi",editDescription).put("price",editPrice.toDouble()).put("mrp",editMrp.toDoubleOrNull()?:JSONObject.NULL).put("stock_qty",editStock.toDouble()).put("unit",editUnit.ifBlank{"piece"}).put("image_url",editImageUrl.ifBlank{JSONObject.NULL});withContext(Dispatchers.IO){api.adminPatch("store_products",p.optString("id"),body,session!!)};editProduct=null;message="Product updated.";loadAll(session!!)}catch(e:Exception){message=e.message?: "Save failed"}}}){Text("Save Changes")}},dismissButton={TextButton(onClick={editProduct=null}){Text("Cancel")}})}
}


@Composable private fun AdminSlotsPanel(api:StoreApi,session:StoreSession,onMessage:(String)->Unit){
 val scope=rememberCoroutineScope()
 var rows by remember{mutableStateOf(emptyList<JSONObject>())}
 var enabled by remember{mutableStateOf(false)}
 var advanceDays by remember{mutableStateOf("7")}
 var orderType by remember{mutableStateOf("home_delivery")}
 var date by remember{mutableStateOf("")}
 var start by remember{mutableStateOf("09:00")}
 var end by remember{mutableStateOf("10:00")}
 var capacity by remember{mutableStateOf("5")}
 var busy by remember{mutableStateOf(false)}
 fun load(){scope.launch{try{val r=withContext(Dispatchers.IO){listOf(api.adminTable("store_delivery_slots","*",session,"&order=slot_date.asc,start_time.asc"),api.adminTable("store_delivery_slot_settings","*",session,"&id=eq.1"))};rows=(0 until r[0].length()).mapNotNull{r[0].optJSONObject(it)};val cfg=r[1].optJSONObject(0)?:JSONObject();enabled=cfg.optBoolean("enabled",false);advanceDays=cfg.optString("advance_days","7")}catch(e:Exception){onMessage(e.message?:"Slots load nahi hue")}}}
 LaunchedEffect(session.userId){load()}
 LazyColumn(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
  item{Text("Pickup & Delivery Time Slots",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
  item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Customer slot booking enabled");Switch(enabled,{enabled=it})}}
  item{OutlinedTextField(advanceDays,{advanceDays=it.filter(Char::isDigit).take(2)},Modifier.fillMaxWidth(),label={Text("Advance booking days (1–30)")})}
  item{Button(enabled=!busy&&advanceDays.toIntOrNull() in 1..30,onClick={busy=true;scope.launch{try{withContext(Dispatchers.IO){api.adminUpsertSettings("store_delivery_slot_settings",JSONObject().put("id",1).put("enabled",enabled).put("advance_days",advanceDays.toInt()),session)};onMessage("Slot booking settings saved.");load()}catch(e:Exception){onMessage(e.message?:"Settings save failed")}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("Save slot settings")}}
  item{Divider()}
  item{Text("Create time slot",fontWeight=FontWeight.Bold)}
  item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=orderType=="home_delivery",onClick={orderType="home_delivery"},label={Text("Home delivery")});FilterChip(selected=orderType=="pickup",onClick={orderType="pickup"},label={Text("Store pickup")})}}
  item{OutlinedTextField(date,{date=it},Modifier.fillMaxWidth(),label={Text("Date YYYY-MM-DD")},singleLine=true)}
  item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(start,{start=it},Modifier.weight(1f),label={Text("Start HH:mm")});OutlinedTextField(end,{end=it},Modifier.weight(1f),label={Text("End HH:mm")})}}
  item{OutlinedTextField(capacity,{capacity=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth(),label={Text("Maximum orders in this slot")})}
  item{Button(enabled=!busy&&date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))&&start.matches(Regex("\\d{2}:\\d{2}"))&&end.matches(Regex("\\d{2}:\\d{2}"))&&capacity.toIntOrNull() in 1..500,onClick={busy=true;scope.launch{try{withContext(Dispatchers.IO){api.adminInsert("store_delivery_slots",JSONObject().put("slot_date",date).put("start_time",start).put("end_time",end).put("capacity",capacity.toInt()).put("order_type",orderType).put("is_active",true),session)};onMessage("Time slot created.");load()}catch(e:Exception){onMessage(e.message?:"Slot create nahi hua")}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("＋ Add time slot")}}
  item{Divider()}
  item{Text("Existing slots",fontWeight=FontWeight.Bold)}
  items(rows,key={it.optString("id")}){slot->ElevatedCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(slot.optString("slot_date")+" • "+slot.optString("start_time").take(5)+"–"+slot.optString("end_time").take(5),fontWeight=FontWeight.Bold);Text(slot.optString("order_type").replace("_"," ")+" • Capacity "+slot.optString("capacity"),style=MaterialTheme.typography.bodySmall)};TextButton(enabled=slot.optBoolean("is_active",true),onClick={scope.launch{try{withContext(Dispatchers.IO){api.adminPatch("store_delivery_slots",slot.optString("id"),JSONObject().put("is_active",false),session)};onMessage("Slot deactivated.");load()}catch(e:Exception){onMessage(e.message?:"Slot update failed")}}}){Text("Deactivate")}}}}
 }
}


@Composable private fun AdminCounterPackingPanel(api:StoreApi,session:StoreSession,onMessage:(String)->Unit){
 val scope=rememberCoroutineScope()
 var sales by remember{mutableStateOf(emptyList<JSONObject>())}
 var selectedSale by remember{mutableStateOf<JSONObject?>(null)}
 var draft by remember{mutableStateOf(emptyList<JSONObject>())}
 var bags by remember{mutableStateOf("0")}
 var note by remember{mutableStateOf("")}
 var loading by remember{mutableStateOf(false)}
 var saving by remember{mutableStateOf(false)}
 fun loadSales(){
  scope.launch{
   loading=true
   try{
    val data=withContext(Dispatchers.IO){api.adminTable("store_counter_sales","*",session,"&order=created_at.desc&limit=30")}
    sales=(0 until data.length()).mapNotNull{data.optJSONObject(it)}
   }catch(e:Exception){onMessage(e.message?: "Counter bills load nahi hue")}
   finally{loading=false}
  }
 }
 LaunchedEffect(session.userId){loadSales()}
 Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("📦 Counter Bill Packaging",fontWeight=FontWeight.Bold);Text("Saved counter bills ki item-wise packing verify karein.",style=MaterialTheme.typography.bodySmall)}
   TextButton(enabled=!loading,onClick={loadSales()}){Text(if(loading)"Loading…" else "Refresh")}
  }
  if(sales.isEmpty()&&!loading)Text("Abhi koi counter bill nahi mila.",style=MaterialTheme.typography.bodySmall)
  LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
   items(sales){sale->
    ElevatedCard(Modifier.fillMaxWidth()){
     Row(Modifier.fillMaxWidth().padding(10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
      Column(Modifier.weight(1f)){
       Text("Bill #"+sale.optString("counter_number"),fontWeight=FontWeight.SemiBold)
       Text(sale.optString("customer_name").ifBlank{"Walk-in Customer"}+" • ₹"+sale.optString("total"),style=MaterialTheme.typography.bodySmall)
       Text(if(sale.optString("packing_verified_at").isNotBlank())"✓ Packing verified" else "Packing pending",style=MaterialTheme.typography.labelSmall,color=if(sale.optString("packing_verified_at").isNotBlank())MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
      }
      Button(enabled=!loading,onClick={
       selectedSale=sale;draft=emptyList();bags=sale.optInt("packing_bag_count",0).toString();note=sale.optString("packing_note")
       scope.launch{
        loading=true
        try{
         val items=withContext(Dispatchers.IO){api.adminTable("store_counter_sale_items","*",session,"&sale_id=eq.${sale.optString("id")}&order=created_at.asc")}
         val saved=sale.optJSONArray("packing_checklist")?:JSONArray()
         val byId=(0 until saved.length()).mapNotNull{saved.optJSONObject(it)}.associateBy{it.optString("item_id")}
         draft=(0 until items.length()).mapNotNull{items.optJSONObject(it)?.let{item->
          val id=item.optString("id");val old=byId[id]
          JSONObject().put("item_id",id).put("product_name",item.optString("product_name")).put("unit",item.optString("unit")).put("ordered_quantity",item.optDouble("quantity")).put("packed_quantity",old?.optDouble("packed_quantity")?:0.0)
         }}
        }catch(e:Exception){selectedSale=null;onMessage(e.message?: "Counter bill items load nahi hue")}
        finally{loading=false}
       }
      }){Text("Verify")}
     }
    }
   }
  }
 }
 if(selectedSale!=null){
  val sale=selectedSale!!
  AlertDialog(
   onDismissRequest={if(!saving)selectedSale=null},
   title={Text("📦 Counter Bill #"+sale.optString("counter_number"))},
   text={
    Column(Modifier.heightIn(max=480.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
     if(loading)Text("Bill items load ho rahe hain…")
     else{
      Text("Har item ki packed quantity verify karein.")
      draft.forEachIndexed{index,row->
       val ordered=row.optDouble("ordered_quantity");val packed=row.optDouble("packed_quantity")
       ElevatedCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
         Text(row.optString("product_name"),fontWeight=FontWeight.SemiBold)
         Text("Ordered: "+ordered+" "+row.optString("unit"),style=MaterialTheme.typography.bodySmall)
         Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
          Checkbox(checked=ordered>0&&packed==ordered,onCheckedChange={checked->draft=draft.mapIndexed{i,x->if(i==index)JSONObject(x.toString()).put("packed_quantity",if(checked)ordered else 0.0)else x}})
          Text("Fully packed")
          OutlinedTextField(packed.toString().removeSuffix(".0"),{v->val n=v.toDoubleOrNull();if(n!=null&&n>=0&&n<=ordered)draft=draft.mapIndexed{i,x->if(i==index)JSONObject(x.toString()).put("packed_quantity",n)else x}},Modifier.weight(1f),label={Text("Packed qty")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
         }
        }
       }
      }
      OutlinedTextField(bags,{bags=it.filter(Char::isDigit).take(4)},Modifier.fillMaxWidth(),label={Text("Theli / katte ki ginti")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
      OutlinedTextField(note,{note=it.take(300)},Modifier.fillMaxWidth(),label={Text("Packing note (optional)")})
     }
    }
   },
   confirmButton={
    Button(enabled=!saving&&!loading&&draft.isNotEmpty()&&draft.all{it.optDouble("packed_quantity")>=0&&it.optDouble("packed_quantity")<=it.optDouble("ordered_quantity")}&&bags.toIntOrNull()!=null&&(bags.toIntOrNull()?:-1)<=1000,onClick={
     val id=sale.optString("id");val ss=session
     scope.launch{
      saving=true
      try{
       val checklist=JSONArray();draft.forEach{checklist.put(JSONObject().put("item_id",it.optString("item_id")).put("packed_quantity",it.optDouble("packed_quantity")))}
       val result=withContext(Dispatchers.IO){api.adminRpc("admin_update_counter_sale_packing",ss,JSONObject().put("p_sale_id",id).put("p_checklist",checklist).put("p_bag_count",bags.toInt()).put("p_note",note))}
       onMessage(if(result.optBoolean("packing_complete"))"✓ Counter bill #${sale.optString("counter_number")} packing verified." else "Counter packing progress save hua; kuch items pending hain.")
       selectedSale=null;loadSales()
      }catch(e:Exception){onMessage(e.message?: "Counter packing save nahi hui")}
      finally{saving=false}
     }
    }){Text(if(saving)"Saving…" else "Save Packing Verification")}
   },
   dismissButton={TextButton(enabled=!saving,onClick={selectedSale=null}){Text("Close")}}
  )
 }
}

@Composable private fun AdminFeedbackPanel(api:StoreApi,session:StoreSession,onMessage:(String)->Unit){
 val scope=rememberCoroutineScope();var rows by remember{mutableStateOf(emptyList<JSONObject>())};val replies=remember{mutableStateMapOf<String,String>()};val statuses=remember{mutableStateMapOf<String,String>()};var busyId by remember{mutableStateOf<String?>(null)}
 fun load(){scope.launch{try{val a=withContext(Dispatchers.IO){api.adminTable("store_customer_feedback","*",session,"&order=created_at.desc")};rows=(0 until a.length()).mapNotNull{a.optJSONObject(it)};rows.forEach{x->replies.putIfAbsent(x.optString("id"),x.optString("admin_reply"));statuses.putIfAbsent(x.optString("id"),x.optString("status","new"))}}catch(e:Exception){onMessage(e.message?:"Feedback load nahi hua")}}}
 LaunchedEffect(session.userId){load()}
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
  item{Text("Customer Feedback",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text(rows.size.toString()+" feedback messages",style=MaterialTheme.typography.bodySmall)}
  items(rows,key={it.optString("id")}){x->val id=x.optString("id");ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text(x.optString("customer_name")+" • "+x.optString("rating")+" ★",fontWeight=FontWeight.Bold);Text(x.optString("feedback_type").replace("_"," ")+" • "+x.optString("created_at"));Text(x.optString("message"));Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf("new","reviewed","resolved").forEach{st->FilterChip(selected=statuses[id]==st,onClick={statuses[id]=st},label={Text(st)})}};OutlinedTextField(replies[id].orEmpty(),{replies[id]=it.take(1000)},Modifier.fillMaxWidth(),label={Text("Admin reply")});Button(enabled=busyId!=id,onClick={busyId=id;scope.launch{try{withContext(Dispatchers.IO){api.adminPatch("store_customer_feedback",id,JSONObject().put("status",statuses[id]?: "reviewed").put("admin_reply",replies[id].orEmpty().ifBlank{JSONObject.NULL}),session)};onMessage("Feedback response saved.");load()}catch(e:Exception){onMessage(e.message?:"Feedback update failed")}finally{busyId=null}}}){Text(if(busyId==id)"Saving…" else "Save response")}}}}
 }
}

@Composable private fun AdminFestivalPanel(api:StoreApi,session:StoreSession,products:List<JSONObject>,categories:List<JSONObject>,onMessage:(String)->Unit){
 val scope=rememberCoroutineScope();var rows by remember{mutableStateOf(emptyList<JSONObject>())};var title by remember{mutableStateOf("")};var subtitle by remember{mutableStateOf("")};var image by remember{mutableStateOf("")};var start by remember{mutableStateOf("")};var end by remember{mutableStateOf("")};val selected=remember{mutableStateListOf<String>()};var selectedCategoryId by remember{mutableStateOf<String?>(null)};var editingId by remember{mutableStateOf<String?>(null)};var campaignSortOrder by remember{mutableIntStateOf(0)};var campaignActive by remember{mutableStateOf(true)};var busy by remember{mutableStateOf(false)}
 fun load(){scope.launch{try{val a=withContext(Dispatchers.IO){api.adminTable("store_festival_campaigns","*",session,"&order=start_date.desc")};rows=(0 until a.length()).mapNotNull{a.optJSONObject(it)}}catch(e:Exception){onMessage(e.message?:"Festival campaigns load nahi hue")}}}
 LaunchedEffect(session.userId){load()}
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  item{Text(if(editingId==null)"Festival Shopping Mode" else "Edit Festival Campaign",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Campaign mein sirf active products select karein.",style=MaterialTheme.typography.bodySmall)}
  item{if(editingId!=null)OutlinedButton(onClick={editingId=null;campaignSortOrder=0;campaignActive=true;title="";subtitle="";image="";start="";end="";selected.clear()}){Text("Cancel editing")}}
  item{OutlinedTextField(title,{title=it},Modifier.fillMaxWidth(),label={Text("Festival name")})}
  item{OutlinedTextField(subtitle,{subtitle=it},Modifier.fillMaxWidth(),label={Text("Short subtitle")})}
  item{OutlinedTextField(image,{image=it},Modifier.fillMaxWidth(),label={Text("Festival image URL (optional)")})}
  item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(start,{start=it},Modifier.weight(1f),label={Text("Start YYYY-MM-DD")});OutlinedTextField(end,{end=it},Modifier.weight(1f),label={Text("End YYYY-MM-DD")})}}
  item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("Campaign active");Switch(campaignActive,{campaignActive=it})}}
  item{Text("Festival category",fontWeight=FontWeight.SemiBold)}
  item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=selectedCategoryId==null,onClick={selectedCategoryId=null},label={Text("All")});categories.forEach{cat->FilterChip(selected=selectedCategoryId==cat.optString("id"),onClick={selectedCategoryId=cat.optString("id")},label={Text(cat.optString("name_hi").ifBlank{cat.optString("name_en")})})}}}
  item{Text("Choose festival products • "+selected.size+" selected",fontWeight=FontWeight.SemiBold)}
  item{TextButton(enabled=selectedCategoryId!=null,onClick={val ids=products.filter{it.optBoolean("is_available",true)&&it.optString("category_id")==selectedCategoryId}.map{it.optString("id")};ids.forEach{if(!selected.contains(it))selected.add(it)}}){Text("Select all active products in this category")}}
  items(products.filter{it.optBoolean("is_available",true)&&(selectedCategoryId==null||it.optString("category_id")==selectedCategoryId)},key={it.optString("id")}){p->val id=p.optString("id");Row(Modifier.fillMaxWidth().clickable{if(selected.contains(id))selected.remove(id)else selected.add(id)}.padding(vertical=5.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=selected.contains(id),onCheckedChange={checked->if(checked)selected.add(id)else selected.remove(id)});Text(p.optString("name_hi").ifBlank{p.optString("name_en")})}}
  item{Button(enabled=!busy&&title.trim().length>=3&&start.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))&&end.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))&&selected.isNotEmpty(),onClick={busy=true;scope.launch{try{val ids=JSONArray();selected.forEach{ids.put(it)};val args=JSONObject().put("p_campaign_id",editingId?:JSONObject.NULL).put("p_title",title.trim()).put("p_subtitle",subtitle.trim()).put("p_image_url",image.trim()).put("p_start_date",start).put("p_end_date",end).put("p_is_active",campaignActive).put("p_sort_order",campaignSortOrder).put("p_product_ids",ids);withContext(Dispatchers.IO){api.adminRpc("admin_save_store_festival_campaign",session,args)};editingId=null;campaignSortOrder=0;campaignActive=true;title="";subtitle="";image="";start="";end="";selected.clear();onMessage("Festival campaign saved.");load()}catch(e:Exception){onMessage(e.message?:"Festival save failed")}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text(if(busy)"Saving…" else if(editingId==null)"Save festival campaign" else "Update festival campaign")}}
  item{Divider();Text("Existing campaigns",fontWeight=FontWeight.Bold)}
  items(rows,key={it.optString("id")}){x->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(x.optString("title"),fontWeight=FontWeight.SemiBold);Text(x.optString("start_date")+" to "+x.optString("end_date")+" • "+if(x.optBoolean("is_active"))"Active" else "Inactive",style=MaterialTheme.typography.bodySmall)};TextButton(onClick={editingId=x.optString("id");campaignSortOrder=x.optInt("sort_order",0);campaignActive=x.optBoolean("is_active",true);title=x.optString("title");subtitle=x.optString("subtitle");image=x.optString("image_url");start=x.optString("start_date");end=x.optString("end_date");selected.clear();scope.launch{try{val links=withContext(Dispatchers.IO){api.adminTable("store_festival_campaign_products","product_id",session,"&campaign_id=eq.${x.optString("id")}&order=sort_order.asc")};(0 until links.length()).forEach{i->links.optJSONObject(i)?.optString("product_id")?.takeIf{it.isNotBlank()}?.let{selected.add(it)}}}catch(e:Exception){onMessage(e.message?: "Festival products load nahi hue")}}}){Text("Edit")};if(x.optBoolean("is_active"))TextButton(onClick={scope.launch{try{withContext(Dispatchers.IO){api.adminPatch("store_festival_campaigns",x.optString("id"),JSONObject().put("is_active",false),session)};onMessage("Festival campaign deactivated.");load()}catch(e:Exception){onMessage(e.message?: "Campaign update failed")}}}){Text("Deactivate")}}}
 }
}

@Composable private fun AdminWhatsAppPanel(api:StoreApi,session:StoreSession,products:List<JSONObject>,onMessage:(String)->Unit){
 val scope=rememberCoroutineScope();var raw by remember{mutableStateOf("")};var name by remember{mutableStateOf("")};var mobile by remember{mutableStateOf("")};var address by remember{mutableStateOf("")};var pickupTime by remember{mutableStateOf("")};var orderType by remember{mutableStateOf("home_delivery")};var payment by remember{mutableStateOf("cash")};var selectedProduct by remember{mutableStateOf<JSONObject?>(null)};var qty by remember{mutableStateOf("1")};var menu by remember{mutableStateOf(false)};var lines by remember{mutableStateOf(emptyList<JSONObject>())};var busy by remember{mutableStateOf(false)};var slotAvailability by remember{mutableStateOf(StoreSlotAvailability(false,7,emptyList()))};var selectedSlotId by remember{mutableStateOf<String?>(null)};var slotLoading by remember{mutableStateOf(false)}
 LaunchedEffect(orderType){slotLoading=true;selectedSlotId=null;try{slotAvailability=withContext(Dispatchers.IO){api.availableSlots(orderType,session.accessToken)}}catch(e:Exception){slotAvailability=StoreSlotAvailability(false,7,emptyList());onMessage(e.message?:"Time slots load nahi hue")}finally{slotLoading=false}}
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  item{Text("WhatsApp Order → Store Order",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Customer ka WhatsApp message paste karein, har item manually match karke verify karein. Isse order tabhi banega jab aap confirm karenge.",style=MaterialTheme.typography.bodySmall)}
  item{OutlinedTextField(raw,{raw=it},Modifier.fillMaxWidth(),label={Text("Paste WhatsApp message")},minLines=3)}
  item{OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("Customer name")})}
  item{OutlinedTextField(mobile,{mobile=it.filter(Char::isDigit).take(15)},Modifier.fillMaxWidth(),label={Text("Mobile number")})}
  item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=orderType=="home_delivery",onClick={orderType="home_delivery"},label={Text("Home delivery")});FilterChip(selected=orderType=="pickup",onClick={orderType="pickup"},label={Text("Pickup")})}}
  if(orderType=="home_delivery")item{OutlinedTextField(address,{address=it},Modifier.fillMaxWidth(),label={Text("Delivery address")},minLines=2)} else if(!slotAvailability.enabled)item{OutlinedTextField(pickupTime,{pickupTime=it},Modifier.fillMaxWidth(),label={Text("Pickup time")})}
  item{if(slotLoading)LinearProgressIndicator(Modifier.fillMaxWidth()) else if(slotAvailability.enabled){Text(if(orderType=="pickup")"Choose store pickup slot" else "Choose home delivery slot",fontWeight=FontWeight.SemiBold);slotAvailability.slots.groupBy{it.slotDate}.forEach{(day,slots)->Text(day,style=MaterialTheme.typography.labelMedium);slots.forEach{slot->FilterChip(selected=selectedSlotId==slot.id,onClick={selectedSlotId=slot.id},label={Text("${slot.startTime}–${slot.endTime} • ${slot.remaining} left")})}};if(slotAvailability.slots.isEmpty())Text("Is type ka koi available slot nahi hai.",color=MaterialTheme.colorScheme.error)} }
  item{Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=payment=="cash",onClick={payment="cash"},label={Text("Cash")});FilterChip(selected=payment=="upi",onClick={payment="upi"},label={Text("UPI")})}}
  item{Box{OutlinedButton(onClick={menu=true},modifier=Modifier.fillMaxWidth()){Text(selectedProduct?.optString("name_hi").orEmpty().ifBlank{selectedProduct?.optString("name_en")?:"Select catalogue product"})};DropdownMenu(expanded=menu,onDismissRequest={menu=false}){products.filter{it.optBoolean("is_available",true)}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={selectedProduct=p;menu=false})}}}}
  item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(qty,{qty=it.filter{ch->ch.isDigit()||ch=='.'}},Modifier.weight(1f),label={Text("Quantity")});Button(enabled=selectedProduct!=null&&qty.toDoubleOrNull()!=null&&qty.toDouble()>0,onClick={val p=selectedProduct!!;lines=lines+JSONObject().put("product_id",p.optString("id")).put("quantity",qty.toDouble());selectedProduct=null;qty="1"}){Text("Add item")}}}
  items(lines.size){i->val line=lines[i];val p=products.firstOrNull{it.optString("id")==line.optString("product_id")};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text((p?.optString("name_hi").orEmpty().ifBlank{p?.optString("name_en")?:"Product"})+" × "+line.optString("quantity"));TextButton(onClick={lines=lines.filterIndexed{idx,_->idx!=i}}){Text("Remove")}}}
  item{Text("Verified items: "+lines.size+" • Catalogue pricing/stock server par dobara validate hoga.",fontWeight=FontWeight.SemiBold)}
  item{Button(enabled=!busy&&!slotLoading&&name.trim().length>=2&&mobile.filter(Char::isDigit).length>=10&&lines.isNotEmpty()&&(orderType=="pickup"||address.trim().length>=5)&&(if(slotAvailability.enabled)selectedSlotId!=null&&slotAvailability.slots.any{it.id==selectedSlotId&&it.remaining>0}else orderType!="pickup"||pickupTime.isNotBlank()),onClick={busy=true;scope.launch{try{val arr=JSONArray();lines.forEach{arr.put(it)};val args=JSONObject().put("p_customer_name",name.trim()).put("p_customer_mobile",mobile).put("p_order_type",orderType).put("p_delivery_address",if(orderType=="home_delivery")address.trim() else "").put("p_pickup_time",if(orderType=="pickup"&&!slotAvailability.enabled)pickupTime.trim() else "").put("p_payment_method",payment).put("p_customer_note","WhatsApp: "+raw.take(1500)).put("p_items",arr).put("p_packing_preference",JSONObject()).put("p_delivery_slot_id",selectedSlotId?:JSONObject.NULL);val result=withContext(Dispatchers.IO){api.adminRpc("admin_create_whatsapp_order",session,args)};onMessage("WhatsApp order #"+result.optString("order_number")+" created. Check Orders before accepting.");raw="";lines=emptyList()}catch(e:Exception){onMessage(e.message?:"WhatsApp order convert nahi hua")}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text(if(busy)"Creating order…" else "Create WhatsApp order")}}
 }
}

@Composable private fun SimpleAdminList(rows:List<JSONObject>,primary:String,secondary:String,onToggle:(JSONObject)->Unit){
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){items(rows){x->ElevatedCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(x.optString(primary).ifBlank{x.optString(secondary)},fontWeight=FontWeight.Bold);if(x.has(secondary))Text(x.optString(secondary),style=MaterialTheme.typography.bodySmall);Text(if(x.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};if(x.has("is_active"))TextButton(onClick={onToggle(x)}){Text(if(x.optBoolean("is_active"))"Deactivate" else "Activate")}}}}}
}
