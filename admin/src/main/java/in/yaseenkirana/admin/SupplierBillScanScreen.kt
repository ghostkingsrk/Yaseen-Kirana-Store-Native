package com.yaseen.kirana.admin

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yaseen.kirana.core.StoreApi
import com.yaseen.kirana.core.StoreSession
import com.yaseen.kirana.core.StorePremiumSurface
import com.yaseen.kirana.core.StoreGlassSurface
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private suspend fun readSupplierBillBounded(context: android.content.Context, uri: Uri, mime: String): ByteArray = withContext(Dispatchers.IO) {
 val maxBytes=9*1024*1024
 val declaredSize=runCatching{context.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1L}.getOrDefault(-1L)
 require(declaredSize<=maxBytes){"Bill 9 MB se chhota hona chahiye."}
 val bytes=context.contentResolver.openInputStream(uri)?.use{input->
  val output=java.io.ByteArrayOutputStream()
  val buffer=ByteArray(8192)
  var total=0
  while(true){
   val count=input.read(buffer)
   if(count<0)break
   total+=count
   require(total<=maxBytes){"Bill 9 MB se chhota hona chahiye."}
   output.write(buffer,0,count)
  }
  output.toByteArray()
 }?:throw IllegalStateException("Original bill read nahi hui.")
 val valid=when(mime){
  "image/jpeg"->bytes.size>=3&&bytes[0]==0xff.toByte()&&bytes[1]==0xd8.toByte()&&bytes[2]==0xff.toByte()
  "image/png"->bytes.size>=8&&bytes[0]==0x89.toByte()&&bytes.copyOfRange(1,4).toString(Charsets.US_ASCII)=="PNG"&&bytes[4]==0x0d.toByte()&&bytes[5]==0x0a.toByte()&&bytes[6]==0x1a.toByte()&&bytes[7]==0x0a.toByte()
  "image/webp"->bytes.size>=12&&bytes.copyOfRange(0,4).toString(Charsets.US_ASCII)=="RIFF"&&bytes.copyOfRange(8,12).toString(Charsets.US_ASCII)=="WEBP"
  "application/pdf"->bytes.size>=5&&bytes.copyOfRange(0,5).toString(Charsets.US_ASCII)=="%PDF-"
  else->false
 }
 require(valid){"Bill ka actual file format selected type se match nahi karta. Original JPG, PNG, WebP ya PDF select karein."}
 bytes
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupplierBillScanScreen(api:StoreApi,session:StoreSession,onMessage:(String)->Unit){
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var photoUri by remember{mutableStateOf<Uri?>(null)}
 var captureUri by remember{mutableStateOf<Uri?>(null)}
 var supplierNameSuggestion by remember{mutableStateOf("")}
 var newSupplierName by remember{mutableStateOf("")}
 var selectedSupplierId by remember{mutableStateOf("")}
 var selectedSupplierName by remember{mutableStateOf("")}
 var scanning by remember{mutableStateOf(false)}
 var saving by remember{mutableStateOf(false)}
 var loading by remember{mutableStateOf(false)}
 var status by remember{mutableStateOf("Supplier Khata mein original bill save karein. Original file unchanged rahegi.") }
 var statusError by remember{mutableStateOf(false)}
 var suppliers by remember{mutableStateOf(emptyList<JSONObject>())}
 var history by remember{mutableStateOf(emptyList<JSONObject>())}
 var activeSupplierId by remember{mutableStateOf("")}
 var archiveSearch by remember{mutableStateOf("")}
 var supplierMenuExpanded by remember{mutableStateOf(false)}
 fun setStatus(value:String,error:Boolean=false){status=value;statusError=error}
 fun normalize(value:String)=value.trim().replace(Regex("\\s+")," ").lowercase(Locale.ROOT)
 fun originalFileName(uri:Uri):String{
  var name=uri.lastPathSegment?.substringAfterLast('/')?.takeIf{it.isNotBlank()}?: "supplier-bill"
  runCatching{context.contentResolver.query(uri,null,null,null,null)?.use{cursor->if(cursor.moveToFirst()){val i=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(i>=0)name=cursor.getString(i)?:name}}}
  return name
 }
 suspend fun refreshWorkspace(){
  loading=true
  try{
   val supplierRows=withContext(Dispatchers.IO){api.adminTable("store_suppliers","id,name,created_at",session,"&order=name.asc")}
   val billRows=withContext(Dispatchers.IO){api.adminTable("store_supplier_bill_scans","id,supplier_id,supplier_name,storage_path,original_file_name,mime_type,created_at",session,"&order=created_at.desc&limit=500")}
   suppliers=(0 until supplierRows.length()).mapNotNull{supplierRows.optJSONObject(it)}
   history=(0 until billRows.length()).mapNotNull{billRows.optJSONObject(it)}
   if(selectedSupplierId.isNotBlank()){
    val match=suppliers.firstOrNull{it.optString("id")==selectedSupplierId}
    if(match!=null)selectedSupplierName=match.optString("name")
   }
  }finally{loading=false}
 }
 suspend fun identifySupplier(uri:Uri){
  scanning=true;setStatus("AI bill ka supplier header read kar raha hai…")
  try{
   val mime=context.contentResolver.getType(uri)?.lowercase(Locale.ROOT)?: "image/jpeg"
   if(mime=="application/pdf"){setStatus("PDF original format mein rahega. PDF ke liye supplier manually select karein.");return}
   require(mime in setOf("image/jpeg","image/png","image/webp")){"JPG, PNG, WebP ya PDF bill select karein."}
   val bytes=readSupplierBillBounded(context,uri,mime)
   val encoded=Base64.encodeToString(bytes,Base64.NO_WRAP)
   val result=withContext(Dispatchers.IO){api.identifySupplierFromBill(encoded,mime,session)}
   val detected=result.optString("supplier_name").trim()
   supplierNameSuggestion=detected
   val existing=suppliers.firstOrNull{normalize(it.optString("name"))==normalize(detected)}
   if(existing!=null){selectedSupplierId=existing.optString("id");selectedSupplierName=existing.optString("name");newSupplierName=""}
   else if(detected.isNotBlank()){newSupplierName=detected;selectedSupplierId="";selectedSupplierName=""}
   if(detected.isNotBlank())setStatus("AI ne supplier suggest kiya: $detected. Existing Khata select karein ya Add New Supplier dabayein.")
   else setStatus("AI supplier identify nahi kar paaya. Existing Khata select karein ya naam manually add karein.")
  }catch(e:Exception){setStatus((e.message?: "AI scan fail hua.")+" Supplier manually select/add kar sakte hain.",true)}
  finally{scanning=false}
 }
 suspend fun addSupplier():JSONObject{
  val name=newSupplierName.trim()
  require(name.length>=2){"Naye supplier ka naam kam se kam 2 letters ka likhein."}
  val duplicate=suppliers.firstOrNull{normalize(it.optString("name"))==normalize(name)}
  if(duplicate!=null){selectedSupplierId=duplicate.optString("id");selectedSupplierName=duplicate.optString("name");newSupplierName="";setStatus("Supplier pehle se maujood hai; wahi Khata select kar diya.");return duplicate}
  val payload=JSONObject().put("name",name).put("created_by",session.userId)
  try{withContext(Dispatchers.IO){api.adminInsert("store_suppliers",payload,session)}}catch(e:Exception){
   if(e.message.orEmpty().contains("23505")||e.message.orEmpty().contains("duplicate",true)){
    refreshWorkspace()
    val match=suppliers.firstOrNull{normalize(it.optString("name"))==normalize(name)}
    if(match!=null){selectedSupplierId=match.optString("id");selectedSupplierName=match.optString("name");newSupplierName="";return match}
   }
   throw e
  }
  refreshWorkspace()
  val created=suppliers.firstOrNull{normalize(it.optString("name"))==normalize(name)}?:throw IllegalStateException("Supplier create hua lekin record reload nahi hua.")
  selectedSupplierId=created.optString("id");selectedSupplierName=created.optString("name");newSupplierName=""
  setStatus("Naya Supplier Khata create ho gaya. Ab bill save kar sakte hain.")
  return created
 }
 val cameraLauncher=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
  val uri=captureUri
  if(ok&&uri!=null){photoUri=uri;supplierNameSuggestion="";scope.launch{identifySupplier(uri)}}else setStatus("Camera capture cancel ho gaya.")
 }
 val galleryLauncher=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
  if(uri!=null){photoUri=uri;supplierNameSuggestion="";scope.launch{identifySupplier(uri)}}
 }
 LaunchedEffect(Unit){runCatching{refreshWorkspace()}.onFailure{setStatus(it.message?: "Supplier Khata load nahi hua.",true)}}
 val cameraAction:()->Unit={
  runCatching{val file=File(context.cacheDir,"supplier-bill-"+UUID.randomUUID()+".jpg");val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);captureUri=uri;cameraLauncher.launch(uri)}
   .onFailure{setStatus(it.message?: "Camera open nahi hua.",true)}
  Unit
 }
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  StoreGlassSurface(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp)){
   Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
    Text("Supplier Khata · Original Bills",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
    Text("Har supplier ka alag Khata. AI sirf supplier name suggest karega. Original photo/PDF byte-for-byte unchanged save hogi; stock, purchase, supplier balance ya cashbook auto-update nahi honge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   }
  }
  StorePremiumSurface(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(11.dp)){
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
    Button(onClick=cameraAction,enabled=!scanning&&!saving,modifier=Modifier.weight(1f)){Text("📷 Scan Bill")}
    OutlinedButton(onClick={galleryLauncher.launch("*/*")},enabled=!scanning&&!saving,modifier=Modifier.weight(1f)){Text("Choose Photo / PDF")}
   }
   photoUri?.let{uri->
    val mime=context.contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
    if(mime.startsWith("image/"))AsyncImage(model=uri,contentDescription="Original supplier bill",modifier=Modifier.fillMaxWidth().heightIn(max=300.dp))
    else Text("📄 "+originalFileName(uri),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.SemiBold)
   }
   ExposedDropdownMenuBox(expanded=supplierMenuExpanded,onExpandedChange={supplierMenuExpanded=it}){
    OutlinedTextField(value=selectedSupplierName,onValueChange={},readOnly=true,modifier=Modifier.menuAnchor().fillMaxWidth(),label={Text("Existing Supplier Khata")},placeholder={Text("Supplier select karein")},trailingIcon={ExposedDropdownMenuDefaults.TrailingIcon(expanded=supplierMenuExpanded)})
    ExposedDropdownMenu(expanded=supplierMenuExpanded,onDismissRequest={supplierMenuExpanded=false}){
     suppliers.forEach{s->DropdownMenuItem(text={Text(s.optString("name"))},onClick={selectedSupplierId=s.optString("id");selectedSupplierName=s.optString("name");newSupplierName="";supplierMenuExpanded=false})}
    }
   }
   OutlinedTextField(value=newSupplierName,onValueChange={newSupplierName=it},modifier=Modifier.fillMaxWidth(),label={Text("Naya Supplier · ek baar naam likhein")},singleLine=true)
   OutlinedButton(onClick={scope.launch{runCatching{addSupplier()}.onFailure{setStatus(it.message?: "Supplier create nahi hua.",true)}}},enabled=!saving&&!scanning&&newSupplierName.trim().length>=2,modifier=Modifier.fillMaxWidth()){Text("＋ Add New Supplier")}
   if(scanning)LinearProgressIndicator(Modifier.fillMaxWidth())
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
    Button(onClick={
     if(saving)return@Button
     scope.launch{
      saving=true
      try{
       val uri=photoUri?:throw IllegalStateException("Pehle bill scan karein.")
       require(selectedSupplierId.isNotBlank()){"Existing supplier select karein ya pehle naya supplier add karein."}
       val selectedSupplier=suppliers.firstOrNull{it.optString("id")==selectedSupplierId}
         ?:throw IllegalStateException("Selected supplier list mein nahi mila. Refresh karke dobara select karein.")
       val resolvedSupplierName=selectedSupplier.optString("name").trim()
       require(resolvedSupplierName.isNotBlank()){"Supplier ka naam blank hai. Supplier dobara select karein."}
       selectedSupplierName=resolvedSupplierName
       val mime=context.contentResolver.getType(uri)?.lowercase(Locale.ROOT)?.takeIf{it in setOf("image/jpeg","image/png","image/webp","application/pdf")}?:throw IllegalStateException("Sirf JPG, PNG, WebP ya PDF supported hai.")
       val bytes=readSupplierBillBounded(context,uri,mime)
       val ext=when(mime){"image/png"->"png";"image/webp"->"webp";"application/pdf"->"pdf";else->"jpg"}
       val path=session.userId+"/"+UUID.randomUUID()+"."+ext
       val fileName=originalFileName(uri)
       withContext(Dispatchers.IO){
        api.uploadSupplierBill(path,bytes,mime,session)
        try{api.saveSupplierBillScan(selectedSupplierId,resolvedSupplierName,path,fileName,mime,session)}
        catch(e:Exception){runCatching{api.deleteSupplierBill(path,session)};throw e}
       }
       setStatus("Original bill "+selectedSupplierName+" ke Khata mein save ho gaya. Original file unchanged hai.")
       onMessage("Original supplier bill saved.")
       refreshWorkspace()
       photoUri=null;supplierNameSuggestion=""
      }catch(e:Exception){setStatus(e.message?: "Original bill save nahi hua.",true)}
      finally{saving=false}
     }
    },enabled=!saving&&!scanning&&photoUri!=null,modifier=Modifier.weight(1f)){Text(if(saving)"Saving…" else "Save Original Bill")}
    OutlinedButton(onClick={
     runCatching{
      val uri=photoUri?:throw IllegalStateException("Pehle bill scan karein.")
      val mime=context.contentResolver.getType(uri)?: "image/jpeg"
      val send=Intent(Intent.ACTION_SEND).apply{
       type=mime
       putExtra(Intent.EXTRA_STREAM,uri)
       putExtra(Intent.EXTRA_TEXT,"Yaseen Kirana Store · Original supplier bill · Supplier: "+selectedSupplierName.ifBlank{"Not selected"})
       addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
       clipData=ClipData.newUri(context.contentResolver,"Original supplier bill",uri)
      }
      context.startActivity(Intent.createChooser(send,"Share original bill"))
      setStatus("Original bill share sheet mein ready hai. Koi purchase entry nahi hui.")
     }.onFailure{setStatus(it.message?: "Bill share nahi hua.",true)}
    },enabled=!scanning&&photoUri!=null,modifier=Modifier.weight(1f)){Text("Share Original")}
   }
   OutlinedButton(onClick={photoUri=null;newSupplierName="";supplierNameSuggestion="";setStatus("Ready. Agla original supplier bill scan karein.")},enabled=!saving,modifier=Modifier.fillMaxWidth()){Text("Clear")}
  }}
  StoreGlassSurface(modifier=Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(16.dp)){
   Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Text(status,color=if(statusError)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.bodySmall)
    if(statusError) OutlinedButton(onClick={scope.launch{runCatching{refreshWorkspace();setStatus("Supplier Khata aur original bill history refresh ho gayi.")}.onFailure{setStatus(it.message?: "Refresh failed.",true)}}},enabled=!loading,modifier=Modifier.fillMaxWidth()){Text(if(loading)"Refreshing…" else "Retry / Refresh Supplier Data")}
   }
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(activeSupplierId.isBlank())"Supplier Khata List" else "Supplier Bills",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);TextButton(enabled=!loading,onClick={scope.launch{runCatching{refreshWorkspace()}.onFailure{setStatus(it.message?: "Refresh failed.",true)}}}){Text("Refresh")}}
  OutlinedTextField(value=archiveSearch,onValueChange={archiveSearch=it},modifier=Modifier.fillMaxWidth(),label={Text("Search supplier / original bill")},placeholder={Text("Supplier name, file name, date ya PDF/JPG")},singleLine=true,leadingIcon={Text("⌕")})
  if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
  if(activeSupplierId.isNotBlank()){
   val supplier=suppliers.firstOrNull{it.optString("id")==activeSupplierId}
   TextButton(onClick={activeSupplierId=""}){Text("← All Suppliers")}
   Text(supplier?.optString("name").orEmpty(),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
   val query=archiveSearch.trim().lowercase(Locale.ROOT)
   val rows=history.filter{it.optString("supplier_id")==activeSupplierId&&(query.isBlank()||listOf(it.optString("original_file_name"),it.optString("created_at"),it.optString("mime_type")).any{field->field.lowercase(Locale.ROOT).contains(query)})}
   if(rows.isEmpty()&&!loading)StorePremiumSurface(modifier=Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(16.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Abhi koi original bill nahi",fontWeight=FontWeight.SemiBold);Text("Is supplier ka pehla original photo/PDF scan karke save karein. Stock ya purchase auto-update nahi hoga.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
   rows.forEach{row->
    var rowFocused by remember(row.optString("id")){mutableStateOf(false)}
    Box(Modifier.fillMaxWidth().onFocusChanged{rowFocused=it.hasFocus}){
     StorePremiumSurface(modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Row(Modifier.fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
      Column(Modifier.weight(1f)){Text(row.optString("original_file_name"),fontWeight=FontWeight.Bold);Text(row.optString("created_at").take(10),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary);Text(row.optString("mime_type"),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)}
      Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
       OutlinedButton(onClick={scope.launch{runCatching{val url=withContext(Dispatchers.IO){api.supplierBillSignedUrl(row.optString("storage_path"),session)};context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{setStatus(it.message?: "Original bill open nahi hua.",true)}}}){Text("View Original")}
       OutlinedButton(onClick={scope.launch{runCatching{
        val bytes=withContext(Dispatchers.IO){api.downloadSupplierBill(row.optString("storage_path"),session)}
        val fileName=row.optString("original_file_name").ifBlank{"supplier-bill"}
        val safeName=fileName.replace(Regex("[^A-Za-z0-9._-]"),"_").take(100).ifBlank{"supplier-bill"}
        val file=File(context.cacheDir,"shared-"+UUID.randomUUID()+"-"+safeName)
        withContext(Dispatchers.IO){file.writeBytes(bytes)}
        val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
        val mime=row.optString("mime_type").ifBlank{"application/octet-stream"}
        val send=Intent(Intent.ACTION_SEND).apply{type=mime;putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);clipData=ClipData.newUri(context.contentResolver,"Original supplier bill",uri)}
        context.startActivity(Intent.createChooser(send,"Share original bill"))
       }.onFailure{setStatus(it.message?: "Original bill share nahi hua.",true)}}}){Text("Share Original")}
      }
     }}
     if(rowFocused)Box(Modifier.matchParentSize().border(2.dp,MaterialTheme.colorScheme.primary,RoundedCornerShape(18.dp)))
    }
   }
  }else{
   if(suppliers.isEmpty()&&!loading)StorePremiumSurface(modifier=Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(16.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text("Supplier Khata abhi khaali hai",fontWeight=FontWeight.SemiBold);Text("Pehla bill scan karein, AI supplier naam suggest karega. Confirm karke supplier Khata create ya select kar sakte hain.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}}
   val query=archiveSearch.trim().lowercase(Locale.ROOT)
   val filteredSuppliers=suppliers.filter{query.isBlank()||it.optString("name").lowercase(Locale.ROOT).contains(query)||history.any{bill->bill.optString("supplier_id")==it.optString("id")&&listOf(bill.optString("original_file_name"),bill.optString("created_at"),bill.optString("mime_type")).any{field->field.lowercase(Locale.ROOT).contains(query)}}}
   if(filteredSuppliers.isEmpty()&&!loading)Text("Search se match hone wala supplier ya bill nahi mila.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   filteredSuppliers.forEach{supplier->
    val id=supplier.optString("id");val count=history.count{it.optString("supplier_id")==id}
    var supplierFocused by remember(id){mutableStateOf(false)}
    Box(Modifier.fillMaxWidth().onFocusChanged{supplierFocused=it.hasFocus}){
     Card(onClick={activeSupplierId=id},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),elevation=CardDefaults.cardElevation(defaultElevation=3.dp)){Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween){
      Column(Modifier.weight(1f)){Text(supplier.optString("name"),fontWeight=FontWeight.Bold);Text("$count original bills",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)}
      Text("›",style=MaterialTheme.typography.headlineMedium,color=MaterialTheme.colorScheme.primary)
     }}
     if(supplierFocused)Box(Modifier.matchParentSize().border(2.dp,MaterialTheme.colorScheme.primary,RoundedCornerShape(18.dp)))
    }
   }
  }
 }
}
