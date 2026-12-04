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
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
  setContent{StoreTheme{AdminScreen()}}
  val prefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
  if(!prefs.getBoolean("location_requested_v1",false)){prefs.edit().putBoolean("location_requested_v1",true).apply();locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))}
  if(Build.VERSION.SDK_INT>=33&&!prefs.getBoolean("notification_requested_v1",false)){prefs.edit().putBoolean("notification_requested_v1",true).apply();notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)}
 }
}

private val adminTabs=listOf("Orders","Products","Categories","Banners","Offers","Delivery","Counter","Inventory","Reports","Complaints","Notifications")
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AdminScreen(){
 val context=LocalContext.current;val api=remember{StoreApi()};val scope=rememberCoroutineScope()
 var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var session by remember{mutableStateOf<StoreSession?>(null)}
 var tab by remember{mutableStateOf("Orders")};var busy by remember{mutableStateOf(false)};var message by remember{mutableStateOf("Authorized admin account se login karein.")}
 var orders by remember{mutableStateOf(emptyList<JSONObject>())};var products by remember{mutableStateOf(emptyList<JSONObject>())};var categories by remember{mutableStateOf(emptyList<JSONObject>())};var banners by remember{mutableStateOf(emptyList<JSONObject>())};var offers by remember{mutableStateOf(emptyList<JSONObject>())};var complaints by remember{mutableStateOf(emptyList<JSONObject>())}
 var selectedOrder by remember{mutableStateOf<JSONObject?>(null)};var billDraft by remember{mutableStateOf(emptyList<JSONObject>())};var otp by remember{mutableStateOf("")};var editProduct by remember{mutableStateOf<JSONObject?>(null)};var editPrice by remember{mutableStateOf("")};var editStock by remember{mutableStateOf("")}
 var trackingOrderId by remember{mutableStateOf<String?>(null)};var counterMenu by remember{mutableStateOf(false)};var counterProduct by remember{mutableStateOf<JSONObject?>(null)};var counterQty by remember{mutableStateOf("1")};var counterName by remember{mutableStateOf("")};var counterMobile by remember{mutableStateOf("")};var counterMethod by remember{mutableStateOf("cash")};var counterPayment by remember{mutableStateOf("paid")};var counterLines by remember{mutableStateOf(emptyList<JSONObject>())};var report by remember{mutableStateOf<JSONObject?>(null)};var campaignTitle by remember{mutableStateOf("")};var campaignBody by remember{mutableStateOf("")}
 var showAddCategory by remember{mutableStateOf(false)};var newCategoryEn by remember{mutableStateOf("")};var newCategoryHi by remember{mutableStateOf("")};var newCategorySlug by remember{mutableStateOf("")};var showAddProduct by remember{mutableStateOf(false)};var newProductEn by remember{mutableStateOf("")};var newProductHi by remember{mutableStateOf("")};var newProductSlug by remember{mutableStateOf("")};var newProductPrice by remember{mutableStateOf("")};var newProductStock by remember{mutableStateOf("0")};var newProductUnit by remember{mutableStateOf("piece")};var newProductDesc by remember{mutableStateOf("")};var newProductImage by remember{mutableStateOf("")}
 val money=remember{NumberFormat.getCurrencyInstance(Locale("en","IN")).apply{maximumFractionDigits=2}}
 fun loadAll(s:StoreSession){
  scope.launch{busy=true;try{
   val result=withContext(Dispatchers.IO){
    listOf(api.adminOrders(s),api.adminTable("store_products","id,name_en,name_hi,price,mrp,unit,stock_qty,is_available,category_id,image_url,expires_on",s),api.adminTable("store_categories","id,name_en,name_hi,is_active,sort_order",s),api.adminTable("store_banners","id,title,subtitle,is_active,sort_order",s),api.adminTable("store_offers","id,title,description,minimum_order,offer_kind,reward_price,is_active,is_first_order_only",s),api.adminTable("store_complaints","id,complaint_number,order_number,customer_name,customer_mobile,item_name,complaint_type,description,status,admin_note,created_at",s))
   }
   orders=(0 until result[0].length()).mapNotNull{result[0].optJSONObject(it)}
   products=(0 until result[1].length()).mapNotNull{result[1].optJSONObject(it)}
   categories=(0 until result[2].length()).mapNotNull{result[2].optJSONObject(it)}
   banners=(0 until result[3].length()).mapNotNull{result[3].optJSONObject(it)}
   offers=(0 until result[4].length()).mapNotNull{result[4].optJSONObject(it)}
   complaints=(0 until result[5].length()).mapNotNull{result[5].optJSONObject(it)}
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
   Button(enabled=!busy&&email.isNotBlank()&&password.isNotBlank(),onClick={busy=true;scope.launch{try{val s=withContext(Dispatchers.IO){api.signIn(email.trim(),password)};session=s;FirebaseMessaging.getInstance().token.addOnSuccessListener{t->scope.launch{runCatching{withContext(Dispatchers.IO){api.registerFcmToken(t,role="admin",session=s)}}}};loadAll(s)}catch(e:Exception){message=e.message?: "Login failed"}finally{busy=false}}},modifier=Modifier.fillMaxWidth().padding(top=14.dp)){Text(if(busy)"Please wait..." else "Secure Login")}
   Text(message,Modifier.padding(top=12.dp),color=MaterialTheme.colorScheme.error)
  }
 }else{
  Scaffold(topBar={TopAppBar(title={Column{Text("Yaseen Kirana Store",fontWeight=FontWeight.Bold);Text("ADMIN CONTROL PANEL",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)}},actions={TextButton(onClick={loadAll(session!!)},enabled=!busy){Text("Refresh")};TextButton(onClick={session=null;password=""}){Text("Logout")}})},bottomBar={NavigationBar{adminTabs.take(5).forEach{t->NavigationBarItem(selected=tab==t,onClick={tab=t},icon={Text(when(t){"Orders"->"▣";"Products"->"▤";"Categories"->"▦";"Banners"->"▧";else->"★"})},label={Text(t)})}}}){pad->
   Column(Modifier.fillMaxSize().padding(pad)){
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){adminTabs.drop(5).forEach{t->FilterChip(selected=tab==t,onClick={tab=t},label={Text(t)})}}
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
     "Products"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Button(onClick={showAddProduct=true},modifier=Modifier.fillMaxWidth()){Text("＋ Add Product")}};items(products){p->ElevatedCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);Text("₹${p.optString("price")} • Stock ${p.optString("stock_qty")} • ${p.optString("unit")}",style=MaterialTheme.typography.bodySmall);Text(if(p.optBoolean("is_available"))"Active" else "Hidden",style=MaterialTheme.typography.labelSmall)};Column{TextButton(onClick={editProduct=p;editPrice=p.optString("price");editStock=p.optString("stock_qty")}){Text("Quick Edit")};TextButton(onClick={toggleAdminFlag("store_products",p,"is_available")}){Text(if(p.optBoolean("is_available"))"Hide" else "Show")}}}}}}
     "Categories"->Column{Button(onClick={showAddCategory=true},modifier=Modifier.fillMaxWidth().padding(12.dp)){Text("＋ Add Category")};SimpleAdminList(categories,"name_hi","name_en"){row->toggleAdminFlag("store_categories",row,"is_active")}}
     "Banners"->SimpleAdminList(banners,"title","subtitle"){row->toggleAdminFlag("store_banners",row,"is_active")}
     "Offers"->SimpleAdminList(offers,"title","description"){row->toggleAdminFlag("store_offers",row,"is_active")}
     "Delivery"->LazyColumn(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Text("Live Delivery Control",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text("Shop location: 25.777084, 73.318581");Text("Location sharing sirf Out for Delivery order ke liye active rahegi.")};items(orders.filter{it.optString("order_status")=="out_for_delivery"&&it.optString("order_type")=="home_delivery"}){o->ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text("Order #${o.optString("order_number")} • ${o.optString("customer_name")}",fontWeight=FontWeight.Bold);Text(o.optString("delivery_address"));Button(onClick={trackingOrderId=if(trackingOrderId==o.optString("id"))null else o.optString("id")}){Text(if(trackingOrderId==o.optString("id"))"Stop location sharing" else "Start live location sharing")};Text(if(trackingOrderId==o.optString("id"))"Location sharing active while this screen remains open." else "Tap to share current delivery location.")}}}}
     "Counter"->Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
      Text("Offline Sale / Counter Billing",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
      OutlinedTextField(counterName,{counterName=it},Modifier.fillMaxWidth(),label={Text("Customer name (optional)")})
      OutlinedTextField(counterMobile,{counterMobile=it.filter(Char::isDigit).take(15)},Modifier.fillMaxWidth(),label={Text("Mobile (optional)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
      Box{OutlinedButton(onClick={counterMenu=true},modifier=Modifier.fillMaxWidth()){Text(counterProduct?.optString("name_hi").orEmpty().ifBlank{counterProduct?.optString("name_en")?: "Select product"})};DropdownMenu(expanded=counterMenu,onDismissRequest={counterMenu=false}){products.filter{it.optBoolean("is_available",true)}.forEach{p->DropdownMenuItem(text={Text(p.optString("name_hi").ifBlank{p.optString("name_en")})},onClick={counterProduct=p;counterMenu=false})}}}
      OutlinedTextField(counterQty,{counterQty=it},Modifier.fillMaxWidth(),label={Text("Quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
      Button(enabled=counterProduct!=null&&counterQty.toDoubleOrNull()!=null&&counterQty.toDouble()>0,onClick={val p=counterProduct!!;val line=JSONObject().put("product_id",p.optString("id")).put("product_name",p.optString("name_hi").ifBlank{p.optString("name_en")}).put("unit",p.optString("unit","piece")).put("quantity",counterQty.toDouble()).put("unit_price",p.optDouble("price"));counterLines=counterLines+line;counterProduct=null;counterQty="1"}){Text("Add item to bill")}
      LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){items(counterLines){line->Text("${line.optString("product_name")} × ${line.optString("quantity")}  ₹${line.optString("unit_price")}")}}
      Text("Bill total: ₹"+counterLines.sumOf{it.optDouble("quantity")*it.optDouble("unit_price")}.let{"%.2f".format(Locale.US,it)},fontWeight=FontWeight.Bold)
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=counterMethod=="cash",onClick={counterMethod="cash"},label={Text("Cash")});FilterChip(selected=counterMethod=="upi",onClick={counterMethod="upi"},label={Text("UPI")});FilterChip(selected=counterMethod=="card",onClick={counterMethod="card"},label={Text("Card")})}
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=counterPayment=="paid",onClick={counterPayment="paid"},label={Text("Paid")});FilterChip(selected=counterPayment=="pending",onClick={counterPayment="pending"},label={Text("Pending")})}
      Button(enabled=counterLines.isNotEmpty()&&!busy,onClick={val s=session!!;scope.launch{busy=true;try{val arr=JSONArray();counterLines.forEach{arr.put(it)};val result=withContext(Dispatchers.IO){api.createCounterSale(java.util.UUID.randomUUID().toString(),counterName,counterMobile,counterMethod,counterPayment,"Counter APK",arr,s)};message="Counter bill #${result.optString("counter_number")} saved.";counterLines=emptyList();counterName="";counterMobile=""}catch(e:Exception){message=e.message?: "Counter bill save nahi hua"}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("Save Counter Bill")}
     }
     "Inventory"->LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){item{Text("Low Stock & Expiry Alerts",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)};items(products.filter{it.optDouble("stock_qty")<=5||(!it.isNull("expires_on")&&it.optString("expires_on").isNotBlank())}){p->ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text(p.optString("name_hi").ifBlank{p.optString("name_en")},fontWeight=FontWeight.Bold);Text("Stock: ${p.optString("stock_qty")} • ${p.optString("unit")}");if(p.optString("expires_on").isNotBlank())Text("Expiry: ${p.optString("expires_on")}")}}}}
     "Reports"->Column(Modifier.padding(16.dp)){var from by remember{mutableStateOf("2026-12-01")};var to by remember{mutableStateOf("2026-12-31")};OutlinedTextField(from,{from=it},label={Text("From (YYYY-MM-DD)")});OutlinedTextField(to,{to=it},label={Text("To (YYYY-MM-DD)")});Button(onClick={scope.launch{try{report=withContext(Dispatchers.IO){api.adminSalesReport(from,to,session!!)};message="Sales report loaded"}catch(e:Exception){message=e.message?: "Report error"}}}){Text("Load Sales Report")};report?.let{Text(it.toString())}}
     "Complaints"->LazyColumn(Modifier.padding(12.dp)){items(complaints){c->ElevatedCard(Modifier.fillMaxWidth().padding(bottom=8.dp)){Column(Modifier.padding(12.dp)){Text("Complaint #${c.optString("complaint_number")} • ${c.optString("status")}",fontWeight=FontWeight.Bold);Text("${c.optString("customer_name")} • ${c.optString("customer_mobile")}");Text(c.optString("item_name"));Text(c.optString("description"))}}}}
     "Notifications"->Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){Text("Customer Broadcast",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);OutlinedTextField(campaignTitle,{campaignTitle=it},Modifier.fillMaxWidth(),label={Text("Notification title")});OutlinedTextField(campaignBody,{campaignBody=it},Modifier.fillMaxWidth(),label={Text("Message")},minLines=3);Button(enabled=campaignTitle.isNotBlank()&&campaignBody.isNotBlank()&&!busy,onClick={scope.launch{busy=true;try{withContext(Dispatchers.IO){api.sendCampaign(campaignTitle,campaignBody,session!!)};message="Notification campaign request sent."}catch(e:Exception){message=e.message?: "Send failed"}finally{busy=false}}}){Text("Send Notification")}}
    }
   }
  }
 }
 LaunchedEffect(selectedOrder?.optString("id")){val arr=selectedOrder?.optJSONArray("items")?:JSONArray();billDraft=(0 until arr.length()).mapNotNull{arr.optJSONObject(it)?.let{v->JSONObject(v.toString())}}}
 LaunchedEffect(trackingOrderId,orders){if(trackingOrderId!=null&&orders.none{it.optString("id")==trackingOrderId&&it.optString("order_status")=="out_for_delivery"})trackingOrderId=null}
 DisposableEffect(trackingOrderId,session){val id=trackingOrderId;val s=session;var listener:LocationListener?=null;val lm=context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager;if(id!=null&&s!=null&&ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){listener=object:LocationListener{override fun onLocationChanged(location:Location){scope.launch{runCatching{withContext(Dispatchers.IO){api.adminUpdateDeliveryLocation(id,location.latitude,location.longitude,s)}}}}};runCatching{lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,15000L,15f,listener!!)} };onDispose{listener?.let{runCatching{lm.removeUpdates(it)}}}}
 if(selectedOrder!=null){val o=selectedOrder!!;AlertDialog(onDismissRequest={selectedOrder=null},title={Text("Order #${o.optString("order_number")}")},text={Column(Modifier.heightIn(max=480.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){Text("Customer: ${o.optString("customer_name")} • ${o.optString("customer_mobile")}");Text("Status: ${o.optString("order_status")}");Text("Address: ${o.optString("delivery_address")}");Text("Total: ₹${o.optString("total")}");if(o.optString("order_status")=="out_for_delivery"){Text("Delivery OTP verification");OutlinedTextField(otp,{otp=it.filter(Char::isDigit).take(8)},label={Text("Enter delivery OTP")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))};Text("Bill editor • quantity and unit price",fontWeight=FontWeight.Bold);billDraft.forEachIndexed{index,x->Column{Text(x.optString("product_name"),fontWeight=FontWeight.SemiBold);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(x.optString("quantity"),{v->billDraft=billDraft.mapIndexed{j,item->if(j==index)JSONObject(item.toString()).put("quantity",v) else item}},Modifier.weight(1f),label={Text("Qty")});OutlinedTextField(x.optString("unit_price"),{v->billDraft=billDraft.mapIndexed{j,item->if(j==index)JSONObject(item.toString()).put("unit_price",v) else item}},Modifier.weight(1f),label={Text("Unit price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}}};Text("Revised total is calculated by the secure database function.",style=MaterialTheme.typography.bodySmall)}},confirmButton={Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){if(o.optString("order_status") !in listOf("completed","cancelled")){TextButton(onClick={val s=session!!;scope.launch{try{val items=JSONArray();billDraft.forEach{items.put(JSONObject(it.toString()).put("quantity",it.optString("quantity").toDouble()).put("unit_price",it.optString("unit_price").toDouble()))};withContext(Dispatchers.IO){api.adminEditBill(o.optString("id"),items,"Revised from Admin APK",s)};message="Bill updated; customer notification saved.";selectedOrder=null;loadAll(s)}catch(e:Exception){message=e.message?: "Bill update failed"}}}){Text("Save Bill")}};if(o.optString("order_status")=="out_for_delivery"){Button(onClick={val s=session!!;scope.launch{try{withContext(Dispatchers.IO){api.adminVerifyOtp(o.optString("id"),otp,s);api.sendOrderStatusNotification(o.optString("id"),s)};message="OTP verified. Order completed.";selectedOrder=null;loadAll(s)}catch(e:Exception){message=e.message?: "OTP verify failed"}}},enabled=otp.length>=4){Text("Verify OTP")}};if(o.optString("order_status") in listOf("new","accepted","processing")){TextButton(onClick={selectedOrder=null;runOrderAction(o,"cancelled")}){Text("Cancel Order")}}}},dismissButton={TextButton(onClick={selectedOrder=null}){Text("Close")}})}
 if(showAddProduct){AlertDialog(onDismissRequest={showAddProduct=false},title={Text("Add Product")},text={Column(Modifier.heightIn(max=500.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){OutlinedTextField(newProductEn,{newProductEn=it},label={Text("English product name")});OutlinedTextField(newProductHi,{newProductHi=it},label={Text("Hindi product name")});OutlinedTextField(newProductSlug,{newProductSlug=it},label={Text("Unique slug")});OutlinedTextField(newProductDesc,{newProductDesc=it},label={Text("Hindi description")},minLines=2);OutlinedTextField(newProductPrice,{newProductPrice=it},label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductStock,{newProductStock=it},label={Text("Opening stock")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(newProductUnit,{newProductUnit=it},label={Text("Unit")});OutlinedTextField(newProductImage,{newProductImage=it},label={Text("Image URL")})}},confirmButton={Button(enabled=newProductEn.isNotBlank()&&newProductPrice.toDoubleOrNull()!=null&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val slug=newProductSlug.ifBlank{newProductEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')};val body=JSONObject().put("name_en",newProductEn.trim()).put("name_hi",newProductHi.trim()).put("slug",slug).put("description_hi",newProductDesc).put("price",newProductPrice.toDouble()).put("stock_qty",newProductStock.toDoubleOrNull()?:0.0).put("unit",newProductUnit.ifBlank{"piece"}).put("image_url",newProductImage.ifBlank{JSONObject.NULL});withContext(Dispatchers.IO){api.adminInsert("store_products",body,ss)};showAddProduct=false;newProductEn="";newProductHi="";newProductSlug="";newProductPrice="";newProductStock="0";newProductDesc="";newProductImage="";message="Product added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Product save failed"}finally{busy=false}}}){Text("Save Product")}},dismissButton={TextButton(onClick={showAddProduct=false}){Text("Cancel")}})}
 if(showAddCategory){AlertDialog(onDismissRequest={showAddCategory=false},title={Text("Add Category")},text={Column{OutlinedTextField(newCategoryEn,{newCategoryEn=it},label={Text("English name")});OutlinedTextField(newCategoryHi,{newCategoryHi=it},label={Text("Hindi name")});OutlinedTextField(newCategorySlug,{newCategorySlug=it},label={Text("Slug")})}},confirmButton={Button(enabled=newCategoryEn.isNotBlank()&&!busy,onClick={val ss=session!!;scope.launch{busy=true;try{val slug=newCategorySlug.ifBlank{newCategoryEn.lowercase().replace(Regex("[^a-z0-9]+"),"-").trim('-')};withContext(Dispatchers.IO){api.adminInsert("store_categories",JSONObject().put("name_en",newCategoryEn.trim()).put("name_hi",newCategoryHi.trim()).put("slug",slug),ss)};showAddCategory=false;newCategoryEn="";newCategoryHi="";newCategorySlug="";message="Category added.";loadAll(ss)}catch(ex:Exception){message=ex.message?: "Category save failed"}finally{busy=false}}}){Text("Save Category")}},dismissButton={TextButton(onClick={showAddCategory=false}){Text("Cancel")}})}
 if(editProduct!=null){val p=editProduct!!;AlertDialog(onDismissRequest={editProduct=null},title={Text("Quick Edit Product")},text={Column{Text(p.optString("name_en"));OutlinedTextField(editPrice,{editPrice=it},label={Text("Selling price")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal));OutlinedTextField(editStock,{editStock=it},label={Text("Stock quantity")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}},confirmButton={Button(onClick={scope.launch{try{val body=JSONObject().put("price",editPrice.toDouble()).put("stock_qty",editStock.toDouble());withContext(Dispatchers.IO){api.adminPatch("store_products",p.optString("id"),body,session!!)};editProduct=null;loadAll(session!!)}catch(e:Exception){message=e.message?: "Save failed"}}}){Text("Save")}},dismissButton={TextButton(onClick={editProduct=null}){Text("Cancel")}})}
}

@Composable private fun SimpleAdminList(rows:List<JSONObject>,primary:String,secondary:String,onToggle:(JSONObject)->Unit){
 LazyColumn(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){items(rows){x->ElevatedCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(x.optString(primary).ifBlank{x.optString(secondary)},fontWeight=FontWeight.Bold);if(x.has(secondary))Text(x.optString(secondary),style=MaterialTheme.typography.bodySmall);Text(if(x.optBoolean("is_active",true))"Active" else "Inactive",style=MaterialTheme.typography.labelSmall)};if(x.has("is_active"))TextButton(onClick={onToggle(x)}){Text(if(x.optBoolean("is_active"))"Deactivate" else "Activate")}}}}}
}
