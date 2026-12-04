package com.yaseen.kirana.admin
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainActivity:ComponentActivity(){
 private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  setContent{StoreTheme{AdminScreen()}}
  if(Build.VERSION.SDK_INT>=33){
   val prefs=getSharedPreferences("admin_permissions",MODE_PRIVATE)
   if(!prefs.getBoolean("notification_requested_v1",false)){
    prefs.edit().putBoolean("notification_requested_v1",true).apply()
    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
   }
  }
 }
}
@Composable private fun AdminScreen(){
 val api=remember{StoreApi()};val scope=rememberCoroutineScope();var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var session by remember{mutableStateOf<StoreSession?>(null)}
 var orders by remember{mutableStateOf(JSONArray())};var status by remember{mutableStateOf("Authorized admin account se login karein.")};var busy by remember{mutableStateOf(false)}
 if(session==null){Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){
 Image(painterResource(com.yaseen.kirana.core.R.drawable.yaseen_main_logo),contentDescription="Yaseen Kirana Store",modifier=Modifier.fillMaxWidth().height(116.dp))
 Text("ADMIN CONTROL PANEL",color=MaterialTheme.colorScheme.secondary)
 OutlinedTextField(email,{email=it},Modifier.fillMaxWidth(),label={Text("Admin email")},singleLine=true);OutlinedTextField(password,{password=it},Modifier.fillMaxWidth(),label={Text("Password")},singleLine=true)
 Button(onClick={busy=true;scope.launch{try{val signedIn=withContext(Dispatchers.IO){api.signIn(email.trim(),password)};session=signedIn;status="Login successful";FirebaseMessaging.getInstance().token.addOnSuccessListener{token->scope.launch{runCatching{withContext(Dispatchers.IO){api.registerFcmToken(token,role="admin",session=signedIn)}}}}}catch(e:Exception){status=e.message?:"Login failed"}finally{busy=false}}},enabled=!busy&&email.isNotBlank()&&password.isNotBlank()){Text(if(busy)"Please wait..." else "Secure Login")}
 Text(status,style=MaterialTheme.typography.bodySmall)
 }}else{
 LaunchedEffect(session){try{orders=withContext(Dispatchers.IO){api.adminOrders(session!!)};status="${orders.length()} orders loaded"}catch(e:Exception){status=e.message?:"Orders load nahi hue"}}
 Column(Modifier.fillMaxSize().padding(16.dp)){Image(painterResource(com.yaseen.kirana.core.R.drawable.yaseen_main_logo),contentDescription="Yaseen Kirana Store",modifier=Modifier.fillMaxWidth().height(94.dp));Text("Orders • Delivery • Inventory • Reports");Text(status,Modifier.padding(vertical=10.dp))
 LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){items((0 until orders.length()).map{orders.optJSONObject(it)?:JSONObject()}){o->ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text("Order #${o.optString("order_number",o.optString("id"))}",style=MaterialTheme.typography.titleMedium);Text("${o.optString("customer_name")} • ${o.optString("customer_mobile")}");Text("Status: ${o.optString("order_status")} • ₹${o.optString("total")}");Text(o.optString("delivery_address"),style=MaterialTheme.typography.bodySmall)}}}}
 OutlinedButton(onClick={session=null;password=""}){Text("Logout")}
 }}
}
