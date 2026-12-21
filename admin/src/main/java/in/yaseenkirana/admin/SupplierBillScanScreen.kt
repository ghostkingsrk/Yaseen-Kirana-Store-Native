package com.yaseen.kirana.admin

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yaseen.kirana.core.StoreApi
import com.yaseen.kirana.core.StoreSession
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SupplierBillScanScreen(api:StoreApi,session:StoreSession,onMessage:(String)->Unit){
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var photoUri by remember{mutableStateOf<Uri?>(null)}
 var captureUri by remember{mutableStateOf<Uri?>(null)}
 var supplier by remember{mutableStateOf("")}
 var scanning by remember{mutableStateOf(false)}
 var saving by remember{mutableStateOf(false)}
 var status by remember{mutableStateOf("Bill ki photo scan karein. AI sirf supplier ka naam pehchanega; original bill bilkul waise hi save hoga.")}
 var statusError by remember{mutableStateOf(false)}
 var history by remember{mutableStateOf(emptyList<JSONObject>())}
 fun setStatus(value:String,error:Boolean=false){status=value;statusError=error}
 suspend fun refreshHistory(){
  val rows=withContext(Dispatchers.IO){api.adminTable("store_supplier_bill_scans","id,supplier_name,storage_path,original_file_name,mime_type,created_at",session,"&order=created_at.desc&limit=60")}
  history=(0 until rows.length()).mapNotNull{rows.optJSONObject(it)}
 }
 suspend fun identifySupplier(uri:Uri){
  scanning=true;setStatus("AI bill ka header read kar raha hai…")
  try{
   val bytes=withContext(Dispatchers.IO){context.contentResolver.openInputStream(uri)?.use{it.readBytes()}?:throw IllegalStateException("Bill photo read nahi hui.")}
   require(bytes.size<=9*1024*1024){"Bill photo 9 MB se chhoti honi chahiye."}
   val mime=context.contentResolver.getType(uri)?.lowercase(Locale.ROOT)?.takeIf{it in setOf("image/jpeg","image/png","image/webp")}?: "image/jpeg"
   val encoded=Base64.encodeToString(bytes,Base64.NO_WRAP)
   val result=withContext(Dispatchers.IO){api.identifySupplierFromBill(encoded,mime,session)}
   supplier=result.optString("supplier_name").trim()
   if(supplier.isNotBlank())setStatus("AI supplier name pehchan gaya. Naam check karein aur Save Original Bill dabayein.")
   else setStatus("AI naam confidently nahi pehchan paaya. Supplier name manually enter karke save karein.")
  }catch(e:Exception){setStatus((e.message?: "AI scan fail hua.")+" Supplier name manually enter kar sakte hain.",true)}
  finally{scanning=false}
 }
 val cameraLauncher=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
  val uri=captureUri
  if(ok&&uri!=null){photoUri=uri;supplier="";scope.launch{identifySupplier(uri)}}else setStatus("Camera capture cancel ho gaya.")
 }
 val galleryLauncher=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
  if(uri!=null){photoUri=uri;supplier="";scope.launch{identifySupplier(uri)}}
 }
 LaunchedEffect(Unit){runCatching{refreshHistory()}.onFailure{setStatus(it.message?: "Saved bills load nahi hue.",true)}}
 val cameraAction:()->Unit={
  runCatching{val file=File(context.cacheDir,"supplier-bill-"+UUID.randomUUID()+".jpg");val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);captureUri=uri;cameraLauncher.launch(uri)}
   .onFailure{setStatus(it.message?: "Camera open nahi hua.",true)}
  Unit
 }
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text("Supplier Bill Scan",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
  Text("Scan ke baad AI sirf supplier ka naam nikalega. Original bill private storage mein save hoga. Product, quantity, rate, purchase, stock, supplier balance ya cashbook auto-update nahi honge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  Card{Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
    Button(onClick=cameraAction,enabled=!scanning&&!saving,modifier=Modifier.weight(1f)){Text("📷 Scan Bill")}
    OutlinedButton(onClick={galleryLauncher.launch("image/*")},enabled=!scanning&&!saving,modifier=Modifier.weight(1f)){Text("Choose Photo")}
   }
   photoUri?.let{AsyncImage(model=it,contentDescription="Original supplier bill photo",modifier=Modifier.fillMaxWidth().heightIn(max=320.dp))}
   OutlinedTextField(value=supplier,onValueChange={supplier=it},modifier=Modifier.fillMaxWidth(),label={Text("Supplier Name · AI detected, editable")},singleLine=true)
   if(scanning)LinearProgressIndicator(Modifier.fillMaxWidth())
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
    Button(onClick={
     if(saving)return@Button
     scope.launch{
      saving=true
      try{
       val uri=photoUri?:throw IllegalStateException("Pehle bill scan karein.")
       require(supplier.trim().length>=2){"Supplier name confirm karein."}
       val bytes=withContext(Dispatchers.IO){context.contentResolver.openInputStream(uri)?.use{it.readBytes()}?:throw IllegalStateException("Original photo read nahi hui.")}
       require(bytes.size<=9*1024*1024){"Bill photo 9 MB se chhoti honi chahiye."}
       val mime=context.contentResolver.getType(uri)?.lowercase(Locale.ROOT)?.takeIf{it in setOf("image/jpeg","image/png","image/webp")}?: "image/jpeg"
       val ext=when(mime){"image/png"->"png";"image/webp"->"webp";else->"jpg"}
       val path=session.userId+"/"+UUID.randomUUID()+"."+ext
       withContext(Dispatchers.IO){api.uploadSupplierBill(path,bytes,mime,session);api.saveSupplierBillScan(supplier.trim(),path,"supplier-bill."+ext,mime,session)}
       setStatus("Original bill private archive mein save ho gaya. Koi purchase ya stock change nahi hua.")
       onMessage("Original supplier bill saved.")
       refreshHistory()
      }catch(e:Exception){setStatus(e.message?: "Original bill save nahi hua.",true)}
      finally{saving=false}
     }
    },enabled=!saving&&!scanning&&photoUri!=null,modifier=Modifier.weight(1f)){Text(if(saving)"Saving…" else "Save Original Bill")}
    OutlinedButton(onClick={
     runCatching{
      val uri=photoUri?:throw IllegalStateException("Pehle bill scan karein.")
      val send=Intent(Intent.ACTION_SEND).apply{
       type=context.contentResolver.getType(uri)?: "image/jpeg"
       putExtra(Intent.EXTRA_STREAM,uri)
       putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store · Original supplier bill · Supplier: "+supplier.ifBlank{"Not entered"})
       addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
       clipData=ClipData.newUri(context.contentResolver,"Original supplier bill",uri)
      }
      context.startActivity(Intent.createChooser(send,"Share original bill"))
      setStatus("Original bill share sheet mein ready hai. Koi purchase entry nahi hui.")
     }.onFailure{setStatus(it.message?: "Bill share nahi hua.",true)}
    },enabled=!scanning&&photoUri!=null,modifier=Modifier.weight(1f)){Text("Share Original")}
   }
   OutlinedButton(onClick={photoUri=null;supplier="";setStatus("Ready. Agla supplier bill scan karein.")},enabled=!saving,modifier=Modifier.fillMaxWidth()){Text("Clear")}
  }}
  Text(status,color=if(statusError)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.bodySmall)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Saved Original Bills",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);TextButton(onClick={scope.launch{runCatching{refreshHistory()}.onFailure{setStatus(it.message?: "Refresh failed.",true)}}}){Text("Refresh")}}
  if(history.isEmpty())Text("Abhi koi original bill save nahi hai.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  history.forEach{row->
   Card{Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
    Column(Modifier.weight(1f)){Text(row.optString("supplier_name"),fontWeight=FontWeight.Bold);Text(row.optString("original_file_name"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Text(row.optString("created_at").take(10),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
    OutlinedButton(onClick={
     scope.launch{runCatching{val url=withContext(Dispatchers.IO){api.supplierBillSignedUrl(row.optString("storage_path"),session)};context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{setStatus(it.message?: "Original bill open nahi hua.",true)}}
    }){Text("View Original")}
   }}
  }
 }
}
