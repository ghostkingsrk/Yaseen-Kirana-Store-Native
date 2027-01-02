package com.yaseen.kirana.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.security.MessageDigest

data class StoreSession(val accessToken:String,val refreshToken:String,val userId:String)
data class StoreDeliverySlot(val id:String,val slotDate:String,val startTime:String,val endTime:String,val capacity:Int,val remaining:Int) {
 fun displayLabel():String = "$slotDate • $startTime–$endTime • $remaining left"
}
data class StoreSlotAvailability(val enabled:Boolean,val advanceDays:Int,val slots:List<StoreDeliverySlot>)
data class StoreFestivalCampaign(val id:String,val title:String,val subtitle:String?,val imageUrl:String?,val startDate:String,val endDate:String,val productIds:Set<String>)
data class StoreProductReview(val id:String,val productId:String,val customerName:String,val rating:Int,val reviewText:String,val createdAt:String)
data class StorePhotoMatch(val productId:String,val confidence:Double,val reason:String)
data class StoreProduct(val id:String,val nameEn:String,val nameHi:String,val descriptionHi:String,val price:Double,val mrp:Double?,val unit:String,val imageUrl:String?,val categoryId:String?,val available:Boolean,val stockQty:Double=0.0,val expiresOn:String?=null,val searchKeywords:String?=null,val sku:String?=null,val brand:String?=null,val descriptionEn:String="")
data class StoreCategory(val id:String,val nameEn:String,val nameHi:String,val imageUrl:String?,val parentId:String?=null)
data class StoreBanner(val id:String,val title:String?,val subtitle:String?,val imageUrl:String,val mobileImageUrl:String?,val linkUrl:String?)
data class StoreOffer(val id:String,val title:String,val description:String?,val minimumOrder:Double,val firstOrderOnly:Boolean,val offerKind:String,val rewardProductId:String?,val rewardPrice:Double,val code:String?=null,val startsAt:String?=null,val endsAt:String?=null)
data class StorePriceOption(val id:String,val productId:String,val kind:String,val label:String,val weightGrams:Int?,val price:Double,val mrp:Double?)
data class StoreProductPricing(val mode:String,val customWeightEnabled:Boolean,val ratePerKg:Double?,val minGrams:Int,val maxGrams:Int?,val stepGrams:Int,val singleUnitPrice:Double?,val bundleQuantity:Int?,val bundlePrice:Double?)

internal fun apiRetryDelayMillis(retryIndex:Int):Long = (250L shl retryIndex.coerceIn(0,3)).coerceAtMost(2000L)

private fun validateJpegPngWebpUpload(bytes:ByteArray,contentType:String,maxBytes:Int,label:String) {
 require(bytes.isNotEmpty()) { "${label} file empty hai." }
 require(bytes.size<=maxBytes) { "${label} file ${maxBytes/(1024*1024)} MB se chhoti honi chahiye." }
 val type=contentType.substringBefore(';').trim().lowercase()
 val valid=when(type) {
  "image/jpeg" -> bytes.size>=3 && bytes[0]==0xFF.toByte() && bytes[1]==0xD8.toByte() && bytes[2]==0xFF.toByte()
  "image/png" -> bytes.size>=8 && bytes.sliceArray(0..7).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A))
  "image/webp" -> bytes.size>=12 && String(bytes,0,4,Charsets.US_ASCII)=="RIFF" && String(bytes,8,4,Charsets.US_ASCII)=="WEBP"
  else -> false
 }
 require(valid) { "${label} sirf valid JPEG, PNG ya WEBP file ho sakti hai." }
}
internal fun validateProductImageUpload(bytes:ByteArray,contentType:String) =
 validateJpegPngWebpUpload(bytes,contentType,10*1024*1024,"Product image")
internal fun validateSupplierBillUpload(bytes:ByteArray,contentType:String) =
 validateJpegPngWebpUpload(bytes,contentType,9*1024*1024,"Supplier bill")

class StoreApi {
 private val http=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).writeTimeout(30,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
 private val photoSearchHttp=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(135,TimeUnit.SECONDS).writeTimeout(30,TimeUnit.SECONDS).callTimeout(140,TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
 private val khataUploadHttp=OkHttpClient.Builder().connectTimeout(30,TimeUnit.SECONDS).readTimeout(90,TimeUnit.SECONDS).writeTimeout(90,TimeUnit.SECONDS).callTimeout(120,TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
 private val jsonType="application/json; charset=utf-8".toMediaType()
 private fun call(path:String,token:String?=null,method:String="GET",body:String?=null,prefer:String?=null,range:IntRange?=null):String {
  val b=Request.Builder().url("${StoreConfig.SUPABASE_URL}/$path").addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY).addHeader("Authorization","Bearer ${token?:StoreConfig.SUPABASE_PUBLISHABLE_KEY}").addHeader("Origin","https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev")
  if(!prefer.isNullOrBlank())b.addHeader("Prefer",prefer)
  if(range!=null){b.addHeader("Range-Unit","items");b.addHeader("Range","${range.first}-${range.last}")}
  when(method){"POST"->b.post((body?:"{}").toRequestBody(jsonType));"PATCH"->b.patch((body?:"{}").toRequestBody(jsonType));else->b.get()}
  val request=b.build()
  val canRetry=method=="GET"
  var attempt=0
  while(true) {
   var result:String?=null
   var failure:IOException?=null
   var retryDelay:Long?=null
   try {
    http.newCall(request).execute().use { response ->
     val payload=response.body?.string().orEmpty()
     if(response.isSuccessful) result=payload
     else if(canRetry && response.code in setOf(408,429,500,502,503,504) && attempt<2) {
      retryDelay=response.header("Retry-After")?.toLongOrNull()?.coerceIn(0,2)?.times(1000L) ?: apiRetryDelayMillis(attempt)
     } else failure=IOException("Store API ${response.code}: $payload")
    }
   } catch(error:IOException) {
    if(canRetry && attempt<2) retryDelay=apiRetryDelayMillis(attempt) else throw error
   }
   if(result!=null)return result
   if(retryDelay!=null) {
    try { Thread.sleep(retryDelay) } catch(interrupted:InterruptedException) {
     Thread.currentThread().interrupt()
     throw IOException("Store API retry interrupted.",interrupted)
    }
    attempt++
    continue
   }
   throw failure ?: IOException("Store API request failed.")
  }
 }
 fun deliveryRoute(startLat:Double,startLng:Double,endLat:Double,endLng:Double):JSONArray? {
  val url="https://router.project-osrm.org/route/v1/driving/$startLng,$startLat;$endLng,$endLat?overview=full&geometries=geojson"
  val request=Request.Builder().url(url).get().build()
  return http.newCall(request).execute().use { response ->
   if(!response.isSuccessful)return@use null
   val body=response.body?.string().orEmpty()
   val routes=JSONObject(body).optJSONArray("routes")?:return@use null
   val geometry=routes.optJSONObject(0)?.optJSONObject("geometry")?:return@use null
   geometry.optJSONArray("coordinates")
  }
 }
 fun publicStoreSettings():JSONObject {
  val executor=Executors.newFixedThreadPool(3)
  try {
   val shopTask=executor.submit(Callable {
    JSONArray(call("rest/v1/store_shop_control?select=shop_open,shop_latitude,shop_longitude,delivery_orders_enabled,pickup_orders_enabled,schedule_enabled,opening_time,closing_time,busy_mode,extra_prep_minutes,customer_notice,closed_message,pause_until,holiday_start,holiday_end&id=eq.1")).optJSONObject(0)?:JSONObject()
   })
   val deliveryTask=executor.submit(Callable {
    JSONArray(call("rest/v1/store_delivery_settings?select=delivery_enabled,delivery_charge,free_delivery_minimum,minimum_order_amount&id=eq.1")).optJSONObject(0)?:JSONObject()
   })
   val paymentTask=executor.submit(Callable {
    JSONArray(call("rest/v1/store_payment_settings?select=upi_enabled,upi_id,payee_name&id=eq.1")).optJSONObject(0)?:JSONObject()
   })
   return JSONObject().put("shop",shopTask.get()).put("delivery",deliveryTask.get()).put("payment",paymentTask.get())
  } finally {
   executor.shutdownNow()
  }
 }
 fun publicSiteTheme():JSONObject {
  val rows=JSONArray(call("rest/v1/store_site_theme?select=theme&id=eq.1"))
  return rows.optJSONObject(0)?.optJSONObject("theme")?:JSONObject()
 }
 private fun pagedArray(path:String,pageSize:Int=500):JSONArray {
  require(pageSize in 1..1000) { "Invalid page size." }
  val all=JSONArray()
  var start=0
  while(true) {
   val page=JSONArray(call(path,range=start..(start+pageSize-1)))
   for(index in 0 until page.length()) all.put(page.get(index))
   if(page.length()<pageSize) break
   start+=pageSize
  }
  return all
 }
 fun products():List<StoreProduct> {
  val a=pagedArray("rest/v1/store_products?select=id,name_en,name_hi,description_hi,description_en,price,mrp,unit,image_url,category_id,is_available,stock_qty,expires_on,search_keywords,sku,brand&is_available=eq.true&order=sort_order.asc,name_en.asc,id.asc")
  return (0 until a.length()).map { i->a.getJSONObject(i).let { o->StoreProduct(o.getString("id"),o.optString("name_en"),o.optString("name_hi"),o.optString("description_hi"),o.optDouble("price"),if(o.isNull("mrp"))null else o.optDouble("mrp"),o.optString("unit","piece"),o.optString("image_url").takeIf{v->v.isNotBlank()},o.optString("category_id").takeIf{v->v.isNotBlank()},o.optBoolean("is_available",true),o.optDouble("stock_qty",0.0),o.optString("expires_on").takeIf{v->v.isNotBlank() && v!="null"},o.optString("search_keywords").takeIf{v->v.isNotBlank() && v!="null"},o.optString("sku").takeIf{v->v.isNotBlank() && v!="null"},o.optString("brand").takeIf{v->v.isNotBlank() && v!="null"},o.optString("description_en")) } }
 }
 fun approvedProductReviews():JSONArray = pagedArray("rest/v1/store_product_reviews?select=id,product_id,rating,customer_name,review_text,created_at&status=eq.approved&order=created_at.desc,id.desc")
 fun categories():List<StoreCategory> {
  val a=pagedArray("rest/v1/store_categories?select=id,name_en,name_hi,image_url,parent_id&is_active=eq.true&order=sort_order.asc,id.asc")
  return (0 until a.length()).map { i->a.getJSONObject(i).let{o->StoreCategory(o.getString("id"),o.optString("name_en"),o.optString("name_hi"),o.optString("image_url").takeIf{v->v.isNotBlank()},o.optString("parent_id").takeIf{v->v.isNotBlank()&&v!="null"})} }
 }
 fun banners():List<StoreBanner> {
  val a=pagedArray("rest/v1/store_banners?select=id,title,subtitle,image_url,mobile_image_url,link_url&is_active=eq.true&order=sort_order.asc,id.asc")
  return (0 until a.length()).map { i->a.getJSONObject(i).let{o->StoreBanner(o.getString("id"),o.optString("title").takeIf{v->v.isNotBlank()},o.optString("subtitle").takeIf{v->v.isNotBlank()},o.optString("image_url"),o.optString("mobile_image_url").takeIf{v->v.isNotBlank()},o.optString("link_url").takeIf{v->v.isNotBlank()})} }
 }
 fun offers():List<StoreOffer> {
  val a=pagedArray("rest/v1/store_offers?select=id,title,description,minimum_order,is_first_order_only,offer_kind,reward_product_id,reward_price,code,starts_at,ends_at&is_active=eq.true&order=sort_order.asc,id.asc")
  return (0 until a.length()).map { i->a.getJSONObject(i).let{o->StoreOffer(o.getString("id"),o.optString("title"),o.optString("description").takeIf{v->v.isNotBlank()},o.optDouble("minimum_order"),o.optBoolean("is_first_order_only"),o.optString("offer_kind"),o.optString("reward_product_id").takeIf{v->v.isNotBlank()},o.optDouble("reward_price"),o.optString("code").takeIf{v->v.isNotBlank()},o.optString("starts_at").takeIf{v->v.isNotBlank()},o.optString("ends_at").takeIf{v->v.isNotBlank()})} }
 }
 fun priceOptions(productId:String):List<StorePriceOption> {
  val a=JSONArray(call("rest/v1/store_product_price_options?select=id,product_id,option_kind,label,weight_grams,price,mrp&product_id=eq.$productId&is_active=eq.true&order=sort_order.asc"))
  return (0 until a.length()).map { i->a.getJSONObject(i).let{o->StorePriceOption(o.getString("id"),o.getString("product_id"),o.optString("option_kind"),o.optString("label"),if(o.isNull("weight_grams"))null else o.optInt("weight_grams"),o.optDouble("price"),if(o.isNull("mrp"))null else o.optDouble("mrp"))} }
 }
 fun productPricing(productId:String):StoreProductPricing? {
  val a=JSONArray(call("rest/v1/store_product_pricing?select=pricing_mode,custom_weight_enabled,custom_weight_rate_per_kg,custom_weight_min_grams,custom_weight_max_grams,custom_weight_step_grams,single_unit_price,bundle_quantity,bundle_price&product_id=eq.$productId&limit=1"))
  if(a.length()==0)return null
  val o=a.getJSONObject(0)
  return StoreProductPricing(o.optString("pricing_mode","weight"),o.optBoolean("custom_weight_enabled"),if(o.isNull("custom_weight_rate_per_kg"))null else o.optDouble("custom_weight_rate_per_kg"),o.optInt("custom_weight_min_grams",100),if(o.isNull("custom_weight_max_grams"))null else o.optInt("custom_weight_max_grams"),o.optInt("custom_weight_step_grams",50),if(o.isNull("single_unit_price"))null else o.optDouble("single_unit_price"),if(o.isNull("bundle_quantity"))null else o.optInt("bundle_quantity"),if(o.isNull("bundle_price"))null else o.optDouble("bundle_price"))
 }
 fun registerFcmToken(token:String,role:String="customer",customerMobile:String?=null,session:StoreSession?=null,orderId:String?=null,accessKey:String?=null,feedbackId:String?=null,khataSessionToken:String?=null,customerAccountSessionToken:String?=null):JSONObject {
  val payload=JSONObject().put("action","register").put("role",role).put("platform","android").put("token",token)
  if(customerMobile!=null) payload.put("customer_mobile",customerMobile)
  if(orderId!=null) payload.put("order_id",orderId)
  if(accessKey!=null) payload.put("access_key",accessKey)
  if(feedbackId!=null) payload.put("feedback_id",feedbackId)
  if(khataSessionToken!=null) payload.put("khata_session_token",khataSessionToken)
  if(!customerAccountSessionToken.isNullOrBlank()) payload.put("customer_account_session_token",customerAccountSessionToken)
  return JSONObject(call("functions/v1/yaseen-fcm",session?.accessToken,"POST",payload.toString()))
 }
 fun sendFeedbackCreatedNotification(feedbackId:String):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",method="POST",body=JSONObject().put("action","feedback-created").put("feedback_id",feedbackId).toString()))
 fun sendFeedbackReplyNotification(feedbackId:String,session:StoreSession):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","feedback-reply").put("feedback_id",feedbackId).toString()))
 fun sendKhataEntryNotification(clientRequestId:String,session:StoreSession):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","khata-entry").put("client_request_id",clientRequestId).toString()))
 fun sendKhataReceiptDeletedNotification(entryId:String,session:StoreSession):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","khata-receipt-deleted").put("entry_id",entryId).toString()))
 fun signIn(email:String,password:String):StoreSession {
  val o=JSONObject(call("auth/v1/token?grant_type=password",method="POST",body=JSONObject().put("email",email).put("password",password).toString()))
  return StoreSession(o.getString("access_token"),o.optString("refresh_token"),o.getJSONObject("user").getString("id"))
 }
 fun refreshSession(refreshToken:String):StoreSession {
  require(refreshToken.isNotBlank()) { "Saved admin session is missing. Please login again." }
  val o=JSONObject(call("auth/v1/token?grant_type=refresh_token",method="POST",body=JSONObject().put("refresh_token",refreshToken).toString()))
  val userId=o.optJSONObject("user")?.optString("id").orEmpty()
  if(userId.isBlank()) throw IOException("Admin session refresh did not return a valid user.")
  val rotatedRefreshToken=o.optString("refresh_token").takeIf{it.isNotBlank()}?:throw IOException("Admin session refresh did not return a rotated refresh token.")
  return StoreSession(o.getString("access_token"),rotatedRefreshToken,userId)
 }
 fun adminOrders(session:StoreSession):JSONArray {
  val raw=call("rest/v1/rpc/admin_list_store_orders",session.accessToken,"POST","{}")
  return if(raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("orders")?:JSONArray().put(JSONObject(raw))
 }
 fun submitComplaint(orderId:String,orderNumber:String,mobile:String,itemName:String,type:String,description:String,accessKey:String,photoBytes:ByteArray?=null,photoMimeType:String="image/jpeg"):JSONObject {
  require(accessKey.length >= 32) { "Customer device access key missing. My Orders refresh karein." }
  val builder=MultipartBody.Builder().setType(MultipartBody.FORM)
   .addFormDataPart("order_id",orderId).addFormDataPart("order_number",orderNumber)
   .addFormDataPart("mobile",mobile).addFormDataPart("access_key",accessKey).addFormDataPart("item_name",itemName)
   .addFormDataPart("complaint_type",type).addFormDataPart("description",description)
  if(photoBytes!=null) builder.addFormDataPart("photo","complaint_photo",photoBytes.toRequestBody(photoMimeType.toMediaType()))
  val body=builder.build()
  val request=Request.Builder().url("${StoreConfig.SUPABASE_URL}/functions/v1/store-complaints")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer ${StoreConfig.SUPABASE_PUBLISHABLE_KEY}").post(body).build()
  http.newCall(request).execute().use { response -> val raw=response.body?.string().orEmpty();if(!response.isSuccessful)throw IOException("Complaint API ${response.code}: $raw");return JSONObject(raw) }
 }
 fun customerComplaintHistory(mobile:String,orderNumber:String,accessKey:String):JSONArray {
  require(mobile.filter(Char::isDigit).length in 10..15) { "Customer mobile number invalid hai. My Orders refresh karein." }
  require(accessKey.length >= 32) { "Customer device access key missing. My Orders refresh karein." }
  val parsedOrderNumber = orderNumber.toLongOrNull()
    ?: throw IOException("Order number invalid hai. My Orders refresh karein.")
  val raw = call("functions/v1/store-complaints",method="POST",body=JSONObject().put("action","customer-list").put("mobile",mobile).put("order_number",parsedOrderNumber).put("access_key",accessKey).toString())
  val response = try { JSONObject(raw) } catch (e: Exception) {
    throw IOException("Complaint API ka response JSON format mein nahi hai.", e)
  }
  return response.optJSONArray("complaints")
    ?: throw IOException("Complaint API ne complaints list nahi bheji: " + response.optString("error").ifBlank { "invalid response" })
 }
 fun adminComplaints(session:StoreSession):JSONArray {
  val response=JSONObject(call("functions/v1/store-complaints",session.accessToken,"POST",JSONObject().put("action","admin-list").toString()))
  return response.optJSONArray("complaints") ?: throw IOException("Complaints API response mein complaints list missing hai: ${response.optString("error").ifBlank { "invalid response" }}")
 }
 fun adminUpdateComplaint(id:String,status:String,note:String,session:StoreSession)=
  JSONObject(call("functions/v1/store-complaints",session.accessToken,"POST",JSONObject().put("action","admin-update").put("id",id).put("status",status).put("admin_note",note).toString()))
 fun customerNotifications(mobile:String,accessKey:String,action:String="list-customer",id:String?=null):JSONObject {
  require(mobile.filter(Char::isDigit).length in 10..15 && accessKey.length >= 32) { "Customer device access key missing. My Orders refresh karein." }
  val payload=JSONObject().put("action",action).put("mobile",mobile).put("access_key",accessKey).put("role","customer")
  if(id!=null) payload.put("id",id)
  return JSONObject(call("functions/v1/store-notifications",method="POST",body=payload.toString()))
 }
 fun adminNotifications(session:StoreSession,action:String="list-admin",id:String?=null):JSONObject {
  val payload=JSONObject().put("action",action).put("role","admin")
  if(id!=null) payload.put("id",id)
  return JSONObject(call("functions/v1/store-notifications",session.accessToken,"POST",payload.toString()))
 }
 fun bindCustomerOrderAccess(id:String,mobile:String,accessKey:String,sessionHash:String)=JSONObject(call("rest/v1/rpc/bind_customer_order_access",method="POST",body=JSONObject().put("p_order_id",id).put("p_mobile",mobile).put("p_access_key",accessKey).put("p_customer_session_hash",sessionHash).toString()))
 fun customerOrders(mobile:String,accessKey:String)=JSONArray(call("rest/v1/rpc/get_customer_store_orders_secure",method="POST",body=JSONObject().put("p_mobile",mobile).put("p_access_key",accessKey).toString()))
 fun cancelOrder(id:String,mobile:String,accessKey:String)=JSONObject(call("rest/v1/rpc/customer_cancel_store_order_secure",method="POST",body=JSONObject().put("p_order_id",id).put("p_mobile",mobile).put("p_access_key",accessKey).toString()))
 fun placeOrder(payload:JSONObject)=JSONObject(call("rest/v1/rpc/place_store_order_with_offer_and_delivery_slot",method="POST",body=payload.toString()))
 fun submitProductReview(orderId:String,productId:String,mobile:String,rating:Int,review:String,sessionHash:String,guestAccessKey:String=""):JSONObject =
  JSONObject(call("rest/v1/rpc/submit_store_product_review",method="POST",body=JSONObject().put("p_order_id",orderId).put("p_product_id",productId).put("p_mobile",mobile).put("p_rating",rating).put("p_review",review).put("p_customer_session_hash",sessionHash).put("p_guest_access_key",guestAccessKey).toString()))
 fun subscribeRestockAlert(productId:String,mobile:String):JSONObject =
  JSONObject(call("rest/v1/rpc/subscribe_store_restock_alert",method="POST",body=JSONObject().put("p_product_id",productId).put("p_mobile",mobile).toString()))

 fun adminRpc(name:String,session:StoreSession,args:JSONObject=JSONObject()):JSONObject =
  JSONObject(call("rest/v1/rpc/$name",session.accessToken,"POST",args.toString()))
 fun adminDebtorBalances(session:StoreSession,mobile:String?=null):JSONArray =
  JSONArray(call("rest/v1/rpc/admin_get_debtor_balances",session.accessToken,"POST",JSONObject().put("p_customer_mobile",mobile?.takeIf{it.isNotBlank()}?:JSONObject.NULL).toString()))
 fun customerAccount(action:String,payload:JSONObject=JSONObject(),sessionToken:String?=null,adminSession:StoreSession?=null):JSONObject {
  val body=JSONObject(payload.toString()).put("action",action)
  if(!sessionToken.isNullOrBlank())body.put("session_token",sessionToken)
  return JSONObject(call("functions/v1/customer-account",adminSession?.accessToken,"POST",body.toString()))
 }
 fun customerAccountSessionHash(sessionToken:String):String {
  require(sessionToken.length in 40..100) { "Customer session invalid hai." }
  return MessageDigest.getInstance("SHA-256").digest(sessionToken.toByteArray(Charsets.UTF_8))
   .joinToString("") { "%02x".format(it) }
 }
 fun placeOrderForAccount(payload:JSONObject,sessionToken:String):JSONObject {
  val args=JSONObject()
   .put("p_session_hash",customerAccountSessionHash(sessionToken))
   .put("p_order_type",payload.optString("p_order_type"))
   .put("p_delivery_address",payload.opt("p_delivery_address")?:JSONObject.NULL)
   .put("p_pickup_time",payload.opt("p_pickup_time")?:JSONObject.NULL)
   .put("p_payment_method",payload.optString("p_payment_method"))
   .put("p_customer_note",payload.opt("p_customer_note")?:JSONObject.NULL)
   .put("p_items",payload.optJSONArray("p_items")?:JSONArray())
   .put("p_customer_latitude",payload.opt("p_customer_latitude")?:JSONObject.NULL)
   .put("p_customer_longitude",payload.opt("p_customer_longitude")?:JSONObject.NULL)
   .put("p_claim_offer",payload.optBoolean("p_claim_offer",false))
   .put("p_offer_id",payload.opt("p_offer_id")?:JSONObject.NULL)
   .put("p_packing_preference",payload.optJSONObject("p_packing_preference")?:JSONObject())
   .put("p_delivery_slot_id",payload.opt("p_delivery_slot_id")?:JSONObject.NULL)
  return JSONObject(call("rest/v1/rpc/place_store_order_with_account_and_offer_and_delivery_slot",method="POST",body=args.toString()))
 }
 fun customerKhata(action:String,payload:JSONObject=JSONObject(),session:StoreSession?=null):JSONObject {
  val body=JSONObject(payload.toString()).put("action",action)
  if(action!="admin-upload-receipt") return JSONObject(call("functions/v1/customer-khata",session?.accessToken,"POST",body.toString()))
  val request=Request.Builder()
   .url(StoreConfig.SUPABASE_URL.trimEnd('/')+"/functions/v1/customer-khata")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer "+(session?.accessToken?:StoreConfig.SUPABASE_PUBLISHABLE_KEY))
   .addHeader("Origin","https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev")
   .post(body.toString().toRequestBody(jsonType))
   .build()
  return khataUploadHttp.newCall(request).execute().use { response ->
   val raw=response.body?.string().orEmpty()
   if(!response.isSuccessful)throw IOException("Khata receipt upload API ${response.code}: $raw")
   if(raw.isBlank())throw IOException("Khata receipt upload ne empty response diya.")
   JSONObject(raw)
  }
 }
 fun sendKhataReminder(customerId:String,session:StoreSession):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","khata-reminder").put("customer_id",customerId).toString()))
 fun adminUpdatePaymentStatus(id:String,status:String,session:StoreSession):JSONObject {
  require(id.isNotBlank()) { "Order ID missing hai. Payment status update nahi ho sakta." }
  require(status in setOf("paid","pending")) { "Invalid payment status." }
  val response=call(
   "rest/v1/store_orders?id=eq.$id",
   session.accessToken,
   "PATCH",
   JSONObject().put("payment_status",status).toString(),
   prefer="return=representation"
  )
  val rows=runCatching { JSONArray(response) }
   .getOrElse { throw IOException("Payment status response invalid: $response") }
  val updated=rows.optJSONObject(0)
   ?: throw IOException("Payment status save nahi hua: server ne matching order update nahi kiya. Refresh karke dobara try karein.")
  val saved=updated.optString("payment_status")
  if(saved!=status) throw IOException("Payment status mismatch: expected $status but server returned $saved.")
  return JSONObject().put("ok",true).put("payment_status",saved).put("order",updated)
 }
 fun adminUpdateOrderStatus(id:String,status:String,session:StoreSession):JSONObject {
  require(status in setOf("new","accepted","processing","out_for_delivery","completed","cancelled")) { "Invalid order status." }
  val request=Request.Builder()
   .url("${StoreConfig.SUPABASE_URL}/rest/v1/store_orders?id=eq.$id")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer ${session.accessToken}")
   .addHeader("Origin","https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev")
   .addHeader("Prefer","return=representation")
   .patch(JSONObject().put("order_status",status).toString().toRequestBody(jsonType))
   .build()
  http.newCall(request).execute().use { response ->
   val raw=response.body?.string().orEmpty()
   if(!response.isSuccessful) throw IOException("Order status API ${response.code}: $raw")
   val rows=runCatching { JSONArray(raw) }.getOrElse { throw IOException("Order status response invalid: $raw") }
   val updated=rows.optJSONObject(0) ?: throw IOException("Order status save nahi hua: server ne koi matching order update nahi kiya. Please refresh and retry.")
   val saved=updated.optString("order_status")
   if(saved!=status) throw IOException("Order status mismatch: expected $status but server returned $saved.")
   return JSONObject().put("ok",true).put("order_status",saved).put("order",updated)
  }
 }
 fun adminUpdateOrderPacking(id:String,checklist:JSONArray,bagCount:Int,note:String,session:StoreSession):JSONObject =
  adminRpc("admin_update_order_packing",session,JSONObject().put("p_order_id",id).put("p_checklist",checklist).put("p_bag_count",bagCount).put("p_note",note))

 fun adminEditBill(id:String,items:JSONArray,reason:String,session:StoreSession):JSONObject {
  val result=adminRpc("admin_edit_store_order_bill",session,JSONObject().put("p_order_id",id).put("p_items",items).put("p_reason",reason))
  if(!result.optBoolean("ok")) throw IOException(result.optString("error").ifBlank { "Server ne bill update confirm nahi kiya." })
  return result
 }
 fun sendCampaign(title:String,body:String,session:StoreSession)=
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","campaign").put("title",title).put("body",body).toString()))
 fun notifyRestockAlerts(productId:String,session:StoreSession):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","restock-notify").put("product_id",productId).toString()))
 fun sendOrderCreatedNotification(id:String):JSONObject =
  JSONObject(call("functions/v1/yaseen-fcm",method="POST",body=JSONObject().put("action","order-created").put("order_id",id).toString()))
 fun sendOrderStatusNotification(id:String,session:StoreSession)=
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","order-status").put("order_id",id).toString()))
 fun sendBillRevisionNotification(id:String,session:StoreSession)=
  JSONObject(call("functions/v1/yaseen-fcm",session.accessToken,"POST",JSONObject().put("action","bill-revised").put("order_id",id).toString()))
 fun adminVerifyOtp(id:String,otp:String,session:StoreSession)=
  adminRpc("admin_verify_delivery_otp",session,JSONObject().put("p_order_id",id).put("p_otp",otp))
 fun adminUpdateDeliveryLocation(id:String,lat:Double,lng:Double,session:StoreSession)=
  adminRpc("admin_update_delivery_location",session,JSONObject().put("p_order_id",id).put("p_latitude",lat).put("p_longitude",lng))
 fun createCounterSale(clientBillId:String,name:String,mobile:String,method:String,paymentStatus:String,notes:String,items:JSONArray,previousBalance:Double,session:StoreSession)=adminRpc("create_counter_sale_with_balance",session,JSONObject().put("p_client_bill_id",clientBillId).put("p_customer_name",name).put("p_customer_mobile",mobile).put("p_payment_method",method).put("p_payment_status",paymentStatus).put("p_notes",notes).put("p_items",items).put("p_previous_balance",previousBalance))
 fun createCounterSaleSplit(clientBillId:String,name:String,mobile:String,notes:String,items:JSONArray,paymentBreakdown:JSONArray,previousBalance:Double,session:StoreSession)=adminRpc("create_counter_sale_split_with_balance",session,JSONObject().put("p_client_bill_id",clientBillId).put("p_customer_name",name).put("p_customer_mobile",mobile).put("p_notes",notes).put("p_items",items).put("p_payment_breakdown",paymentBreakdown).put("p_previous_balance",previousBalance))
 fun adminSalesReport(from:String,to:String,session:StoreSession)=
  adminRpc("admin_get_sales_report",session,JSONObject().put("p_from",from).put("p_to",to))
 fun adminFestivalCampaigns(session:StoreSession):JSONArray =
  adminTable("store_festival_campaigns","id,title,subtitle,image_url,start_date,end_date,is_active,sort_order,store_festival_campaign_products(product_id)",session,"&order=start_date.desc")

 fun saveFestivalCampaign(session:StoreSession,campaignId:String?,title:String,subtitle:String,imageUrl:String,startDate:String,endDate:String,isActive:Boolean,sortOrder:Int,productIds:List<String>):JSONObject {
  val ids=JSONArray();productIds.forEach{ids.put(it)}
  val body=JSONObject().put("p_campaign_id",campaignId?.takeIf{it.isNotBlank()}?:JSONObject.NULL)
   .put("p_title",title).put("p_subtitle",subtitle.ifBlank{JSONObject.NULL})
   .put("p_image_url",imageUrl.ifBlank{JSONObject.NULL}).put("p_start_date",startDate)
   .put("p_end_date",endDate).put("p_is_active",isActive).put("p_sort_order",sortOrder).put("p_product_ids",ids)
  return adminRpc("admin_save_store_festival_campaign",session,body)
 }

 fun createWhatsAppOrder(session:StoreSession,payload:JSONObject):JSONObject =
  adminRpc("admin_create_whatsapp_order",session,payload)

 fun adminTable(table:String,select:String,session:StoreSession,filter:String=""):JSONArray =
  JSONArray(call("rest/v1/$table?select=$select$filter",session.accessToken))
 fun upsertCounterBarcode(barcode:String,name:String,unit:String,price:Double,session:StoreSession):String =
  call("rest/v1/store_counter_barcode_items?on_conflict=barcode",session.accessToken,"POST",JSONObject().put("barcode",barcode).put("product_name",name).put("unit",unit).put("unit_price",price).toString(),prefer="resolution=merge-duplicates,return=representation")
 fun adminUpsertById(table:String,body:JSONObject,session:StoreSession):String {
  val response=call("rest/v1/$table?on_conflict=id",session.accessToken,"POST",body.toString(),prefer="resolution=merge-duplicates,return=representation")
  val updated=JSONArray(response)
  if(updated.length()==0)throw IOException("No database row was inserted or updated for $table (id=${body.optString("id")}). Check table schema and admin permissions.")
  return response
 }
 fun adminPatch(table:String,id:String,body:JSONObject,session:StoreSession):String {
  val response=call("rest/v1/$table?id=eq.$id",session.accessToken,"PATCH",body.toString(),prefer="return=representation")
  val updated=JSONArray(response)
  if(updated.length()==0)throw IOException("No database row was updated for $table (id=$id). Check the settings row and admin permissions.")
  return response
 }
 fun adminPatchWhere(table:String,filter:String,body:JSONObject,session:StoreSession):String =
  call("rest/v1/$table?$filter",session.accessToken,"PATCH",body.toString())
 fun adminInsert(table:String,body:JSONObject,session:StoreSession):String =
  call("rest/v1/$table",session.accessToken,"POST",body.toString())

 fun generateStoreDescription(kind:String,fields:JSONObject,session:StoreSession):JSONObject {
  val payload=JSONObject(fields.toString()).put("kind",kind)
  return JSONObject(call("functions/v1/store-description-generator",session.accessToken,"POST",payload.toString()))
 }

 fun identifySupplierFromBill(imageBase64:String,mimeType:String,session:StoreSession):JSONObject {
  val payload=JSONObject().put("image_base64",imageBase64).put("mime_type",mimeType)
  return JSONObject(call("functions/v1/supplier-bill-name",session.accessToken,"POST",payload.toString()))
 }
 fun uploadSupplierBill(path:String,bytes:ByteArray,contentType:String,session:StoreSession) {
  validateSupplierBillUpload(bytes,contentType)
  require(path.isNotBlank() && !path.contains("..") && !path.startsWith("/")) { "Supplier bill storage path invalid hai." }
  val request=Request.Builder().url("${StoreConfig.SUPABASE_URL}/storage/v1/object/supplier-bills/$path")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer ${session.accessToken}")
   .addHeader("Content-Type",contentType)
   .put(bytes.toRequestBody(contentType.toMediaType())).build()
  http.newCall(request).execute().use { response ->
   val raw=response.body?.string().orEmpty()
   if(!response.isSuccessful)throw IOException("Original bill upload ${response.code}: $raw")
  }
 }
 fun deleteSupplierBill(path:String,session:StoreSession) {
  val encoded=path.split("/").joinToString("/") { java.net.URLEncoder.encode(it,"UTF-8").replace("+","%20") }
  val request=Request.Builder().url("${StoreConfig.SUPABASE_URL}/storage/v1/object/supplier-bills/$encoded")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer ${session.accessToken}")
   .delete().build()
  http.newCall(request).execute().use { response ->
   val raw=response.body?.string().orEmpty()
   if(!response.isSuccessful)throw IOException("Uploaded supplier bill cleanup ${response.code}: $raw")
  }
 }
 fun saveSupplierBillScan(supplierId:String,supplierName:String,path:String,fileName:String,mimeType:String,session:StoreSession):String {
  val safeSupplierId=supplierId.trim()
  val safeSupplierName=supplierName.trim()
  require(safeSupplierId.isNotBlank()) { "Supplier select nahi hua. Bill save rok diya gaya." }
  require(safeSupplierName.isNotBlank()) { "Supplier ka naam missing hai. Bill save rok diya gaya." }
  require(path.isNotBlank() && fileName.isNotBlank()) { "Original bill file details missing hain." }
  val payload=JSONObject()
   .put("supplier_id",safeSupplierId)
   .put("supplier_name",safeSupplierName)
   .put("storage_path",path)
   .put("original_file_name",fileName)
   .put("mime_type",mimeType)
   .put("created_by",session.userId)
  return call("rest/v1/store_supplier_bill_scans",session.accessToken,"POST",payload.toString(),prefer="return=representation")
 }
 fun supplierBillSignedUrl(path:String,session:StoreSession):String {
  val encoded=path.split("/").joinToString("/") { java.net.URLEncoder.encode(it,"UTF-8").replace("+","%20") }
  val response=JSONObject(call("storage/v1/object/sign/supplier-bills/$encoded",session.accessToken,"POST",JSONObject().put("expiresIn",3600).toString()))
  val signed=response.optString("signedURL")
  if(signed.isBlank())throw IOException("Signed bill URL nahi mili.")
  return when {
   signed.startsWith("http") -> signed
   signed.startsWith("/storage/v1/") -> StoreConfig.SUPABASE_URL+signed
   signed.startsWith("/") -> StoreConfig.SUPABASE_URL+"/storage/v1"+signed
   else -> StoreConfig.SUPABASE_URL+"/storage/v1/"+signed.trimStart('/')
  }
 }
 fun downloadSupplierBill(path:String,session:StoreSession):ByteArray {
  val encoded=path.split("/").joinToString("/") { java.net.URLEncoder.encode(it,"UTF-8").replace("+","%20") }
  val request=Request.Builder().url("${StoreConfig.SUPABASE_URL}/storage/v1/object/supplier-bills/$encoded")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer ${session.accessToken}").get().build()
  http.newCall(request).execute().use { response ->
   val bytes=response.body?.bytes()?:ByteArray(0)
   if(!response.isSuccessful||bytes.isEmpty())throw IOException("Original supplier bill download ${response.code} fail hua.")
   return bytes
  }
 }
 fun uploadProductImage(path:String,bytes:ByteArray,contentType:String,session:StoreSession):String {
  validateProductImageUpload(bytes,contentType)
  val request=Request.Builder().url("${StoreConfig.SUPABASE_URL}/storage/v1/object/product-images/$path")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer ${session.accessToken}")
   .addHeader("Content-Type",contentType)
   .addHeader("Cache-Control","3600")
   .put(bytes.toRequestBody(contentType.toMediaType())).build()
  http.newCall(request).execute().use { response ->
   val raw=response.body?.string().orEmpty()
   if(!response.isSuccessful)throw IOException("Product image upload ${response.code}: $raw")
  }
  return "${StoreConfig.SUPABASE_URL}/storage/v1/object/public/product-images/$path"
 }
 fun adminDelete(table:String,id:String,session:StoreSession):String =
  call("rest/v1/$table?id=eq.$id",session.accessToken,"PATCH",JSONObject().put("is_active",false).toString())
 private fun indiaToday():String = java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US).apply { timeZone=java.util.TimeZone.getTimeZone("Asia/Kolkata") }.format(java.util.Date())



 fun availableSlots(orderType:String,token:String?=null):StoreSlotAvailability {
  val body=JSONObject().put("p_order_type",orderType).put("p_from",indiaToday())
  val result=JSONObject(call("rest/v1/rpc/get_available_store_slots",token,"POST",body.toString()))
  val array=result.optJSONArray("slots")?:JSONArray()
  val slots=(0 until array.length()).mapNotNull { i->array.optJSONObject(i)?.let { o->
   StoreDeliverySlot(o.optString("id"),o.optString("slot_date"),o.optString("start_time").take(5),o.optString("end_time").take(5),o.optInt("capacity"),o.optInt("remaining"))
  }}
  return StoreSlotAvailability(result.optBoolean("enabled"),result.optInt("advance_days",7),slots)
 }


 fun festivalCampaigns():List<StoreFestivalCampaign> {
  val today=indiaToday()
  val path="rest/v1/store_festival_campaigns?select=id,title,subtitle,image_url,start_date,end_date,sort_order,store_festival_campaign_products(product_id)&is_active=eq.true&start_date=lte.$today&end_date=gte.$today&order=sort_order.asc"
  val rows=JSONArray(call(path))
  return (0 until rows.length()).mapNotNull { i->rows.optJSONObject(i)?.let { o->
   val links=o.optJSONArray("store_festival_campaign_products")?:JSONArray()
   val ids=(0 until links.length()).mapNotNull { j->links.optJSONObject(j)?.optString("product_id")?.takeIf{v->v.isNotBlank()} }.toSet()
   StoreFestivalCampaign(o.getString("id"),o.optString("title"),o.optString("subtitle").takeIf{v->v.isNotBlank()},o.optString("image_url").takeIf{v->v.isNotBlank()},o.optString("start_date"),o.optString("end_date"),ids)
  }}
 }


 fun productReviews(productId:String):List<StoreProductReview> {
  val rows=JSONArray(call("rest/v1/store_product_reviews?select=id,product_id,customer_name,rating,review_text,created_at&product_id=eq.$productId&status=eq.approved&order=created_at.desc&limit=20"))
  return (0 until rows.length()).mapNotNull { i->rows.optJSONObject(i)?.let{o->
   StoreProductReview(o.optString("id"),o.optString("product_id"),o.optString("customer_name","Customer"),o.optInt("rating"),o.optString("review_text"),o.optString("created_at"))
  }}
 }


 fun submitFeedback(name:String,mobile:String,type:String,rating:Int,message:String,orderId:String?=null,sessionHash:String="",guestAccessKey:String=""):JSONObject =
  JSONObject(call("rest/v1/rpc/submit_store_customer_feedback",method="POST",body=JSONObject().put("p_customer_name",name).put("p_customer_mobile",if(mobile.isBlank()) JSONObject.NULL else mobile).put("p_feedback_type",type).put("p_rating",rating).put("p_message",message).put("p_order_id",orderId?:JSONObject.NULL).put("p_customer_session_hash",sessionHash).put("p_guest_access_key",guestAccessKey).toString()))


 private fun compressCataloguePhoto(url:String):String {
  val imageUri=try { URI(url) } catch (_:Exception) { throw IOException("Catalogue product photo URL invalid hai.") }
  val projectUri=URI(StoreConfig.SUPABASE_URL)
  if(imageUri.scheme!=projectUri.scheme || imageUri.host!=projectUri.host ||
    !imageUri.path.startsWith("/storage/v1/object/public/product-images/")) {
   throw IOException("Catalogue product photo approved store bucket se nahi hai.")
  }
  val request=Request.Builder().url(url).get().build()
  val original=photoSearchHttp.newCall(request).execute().use { response->
   if(!response.isSuccessful)throw IOException("Catalogue ki ek product photo load nahi hui.")
   val bytes=response.body?.bytes()?:throw IOException("Catalogue product photo empty hai.")
   if(bytes.isEmpty() || bytes.size>12_000_000)throw IOException("Catalogue product photo size supported limit se badi hai.")
   bytes
  }
  val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
  BitmapFactory.decodeByteArray(original,0,original.size,bounds)
  if(bounds.outWidth<=0 || bounds.outHeight<=0)throw IOException("Catalogue product photo decode nahi hui.")
  var sample=1
  while(maxOf(bounds.outWidth,bounds.outHeight)/sample>768)sample*=2
  val options=BitmapFactory.Options().apply { inSampleSize=sample; inPreferredConfig=Bitmap.Config.ARGB_8888 }
  var bitmap=BitmapFactory.decodeByteArray(original,0,original.size,options)
    ?:throw IOException("Catalogue product photo decode nahi hui.")
  val whiteBackground=Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888)
  Canvas(whiteBackground).apply { drawColor(Color.WHITE); drawBitmap(bitmap,0f,0f,null) }
  bitmap.recycle()
  bitmap=whiteBackground
  if(maxOf(bitmap.width,bitmap.height)>512) {
   val scale=512.0/maxOf(bitmap.width,bitmap.height)
   val scaled=Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true)
   if(scaled!==bitmap)bitmap.recycle()
   bitmap=scaled
  }
  var compressed=ByteArrayOutputStream().use { output->
   if(!bitmap.compress(Bitmap.CompressFormat.JPEG,62,output))throw IOException("Catalogue product photo compress nahi hui.")
   output.toByteArray()
  }
  if(compressed.size>60_000) {
   val scale=minOf(1.0,384.0/maxOf(bitmap.width,bitmap.height))
   val smaller=Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true)
   if(smaller!==bitmap)bitmap.recycle()
   bitmap=smaller
   compressed=ByteArrayOutputStream().use { output->
    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,55,output))throw IOException("Catalogue product photo compress nahi hui.")
    output.toByteArray()
   }
  }
  bitmap.recycle()
  if(compressed.isEmpty() || compressed.size>60_000)throw IOException("Catalogue product photo ko safe size mein compress nahi kiya ja saka.")
  return Base64.encodeToString(compressed,Base64.NO_WRAP)
 }

 fun searchProductsByPhoto(imageBase64:String,products:List<StoreProduct>,categories:List<StoreCategory>):List<StorePhotoMatch> {
  require(imageBase64.isNotBlank()) { "Photo missing hai. Dobara select karein." }
  val categoryNames=categories.associate { it.id to (it.nameHi.ifBlank { it.nameEn }) }
  val photoProducts=products.filter { !it.imageUrl.isNullOrBlank() }.take(250)
  if(photoProducts.isEmpty())throw IOException("Abhi koi available product photo se match karne ke liye nahi hai.")
  val executor=Executors.newFixedThreadPool(4)
  val catalogue=JSONArray()
  try {
   val futures=executor.invokeAll(photoProducts.map { product->
    Callable { product to compressCataloguePhoto(product.imageUrl!!) }
   })
   futures.forEach { future->
    val (p,photoBase64)=future.get()
    val keywords=p.searchKeywords.orEmpty().split(Regex("[,;|\\s]+")).map { it.trim() }.filter { it.isNotBlank() }.distinct().take(12)
    catalogue.put(JSONObject()
     .put("id",p.id)
     .put("name_en",p.nameEn.take(100))
     .put("name_hi",p.nameHi.take(100))
     .put("brand",p.brand.orEmpty().take(80))
     .put("category",p.categoryId?.let { categoryNames[it] }.orEmpty().take(80))
     .put("keywords",JSONArray(keywords.map { it.take(40) }))
     .put("image_url",p.imageUrl.orEmpty().take(2048))
     .put("image_base64",photoBase64))
   }
  } catch(e:Exception) {
   val cause=e.cause
   throw IOException(cause?.message?:e.message?:"Catalogue product photos prepare nahi ho paayi.")
  } finally {
   executor.shutdownNow()
  }
  val payload=JSONObject().put("image_base64",imageBase64).put("mime_type","image/jpeg").put("products",catalogue)
  val body=payload.toString()
  if(body.toByteArray(Charsets.UTF_8).size>19_000_000)throw IOException("Catalogue photos ka combined size bahut bada hai. Admin ko product photos optimize karni hongi.")
  val request=Request.Builder()
   .url(StoreConfig.SUPABASE_URL.trimEnd('/')+"/functions/v1/store-photo-search-v2")
   .addHeader("apikey",StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Authorization","Bearer "+StoreConfig.SUPABASE_PUBLISHABLE_KEY)
   .addHeader("Origin","https://yaseen-kirana-store-website.shahrukhkhan16805.workers.dev")
   .post(body.toRequestBody(jsonType))
   .build()
  val responseText=photoSearchHttp.newCall(request).execute().use { response->
   val responseBody=response.body?.string().orEmpty()
   if(!response.isSuccessful) {
    val message=try { JSONObject(responseBody).optString("error") } catch (_:Exception) { "" }
    throw IOException(message.ifBlank { "Photo search service "+response.code+": request fail ho gayi." })
   }
   responseBody
  }
  val result=JSONObject(responseText)
  val matches=result.optJSONArray("matches")?:JSONArray()
  return (0 until matches.length()).mapNotNull { i->matches.optJSONObject(i)?.let{o->
   StorePhotoMatch(o.optString("product_id"),o.optDouble("confidence").coerceIn(0.0,1.0),o.optString("reason").take(160))
  }}.filter { match -> products.any { it.id==match.productId } }.sortedByDescending { it.confidence }.take(6)
 }
 fun adminUpsertSettings(table:String,body:JSONObject,session:StoreSession):JSONObject {
  val response=call("rest/v1/$table?on_conflict=id",session.accessToken,"POST",body.toString(),"resolution=merge-duplicates,return=representation")
  val rows=JSONArray(response)
  if(rows.length()==0)throw IOException("Settings $table save verify nahi hua: database ne koi row return nahi ki.")
  return rows.getJSONObject(0)
 }
}
