package com.yaseen.kirana.admin

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.yaseen.kirana.core.StoreApi
import com.yaseen.kirana.core.StoreSession
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SupplierScanProduct(val id:String,val nameEn:String,val nameHi:String,val unit:String)
private data class SupplierScanItem(val productId:String="",val quantity:String="1",val unitCost:String="0",val source:String="Manual item")

@Composable
fun SupplierBillScanScreen(api:StoreApi,session:StoreSession,onMessage:(String)->Unit){
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var photoUri by remember{mutableStateOf<Uri?>(null)}
 var captureUri by remember{mutableStateOf<Uri?>(null)}
 var supplier by remember{mutableStateOf("")}
 var invoice by remember{mutableStateOf("")}
 var purchaseDate by remember{mutableStateOf(LocalDate.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ISO_LOCAL_DATE))}
 var paid by remember{mutableStateOf("0")}
 var method by remember{mutableStateOf("credit")}
 var notes by remember{mutableStateOf("")}
 var ocrText by remember{mutableStateOf("")}
 var ocrTotal by remember{mutableStateOf("")}
 var products by remember{mutableStateOf(emptyList<SupplierScanProduct>())}
 var history by remember{mutableStateOf(emptyList<JSONObject>())}
 val rows=remember{mutableStateListOf<SupplierScanItem>()}
 var expandedRow by remember{mutableIntStateOf(-1)}
 var scanning by remember{mutableStateOf(false)}
 var saving by remember{mutableStateOf(false)}
 var loading by remember{mutableStateOf(false)}
 var status by remember{mutableStateOf("Bill ki photo scan karein. OCR suggestions ko confirm karne se pehle original bill se milayein.")}
 var statusError by remember{mutableStateOf(false)}
 fun normalize(value:String)=value.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
 fun numbers(line:String)=Regex("\\d+(?:,\\d{3})*(?:\\.\\d+)?").findAll(line).mapNotNull{it.value.replace(",","").toDoubleOrNull()}.toList()
 fun parseOcr(text:String){
  val lines=text.lines().map{it.trim()}.filter{it.isNotBlank()}
  Regex("(?i)(?:invoice|inv\\.?|bill)\\s*(?:no\\.?|number|#)?\\s*[:\\-]?\\s*([A-Z0-9][A-Z0-9/\\-]{2,})").find(text)?.groupValues?.getOrNull(1)?.let{if(invoice.isBlank())invoice=it}
  Regex("\\b(\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}|20\\d{2}[/.\\-]\\d{1,2}[/.\\-]\\d{1,2})\\b").find(text)?.groupValues?.getOrNull(1)?.let{raw->
   runCatching{val p=raw.split(Regex("[/.\\-]"));if(p[0].length==4)LocalDate.of(p[0].toInt(),p[1].toInt(),p[2].toInt()) else LocalDate.of((if(p[2].length==2)"20"+p[2] else p[2]).toInt(),p[1].toInt(),p[0].toInt())}.getOrNull()?.let{purchaseDate=it.format(DateTimeFormatter.ISO_LOCAL_DATE)}
  }
  Regex("(?i)(?:grand\\s*total|net\\s*amount|invoice\\s*total|total\\s*amount|total)\\s*[:\\-]?\\s*(?:₹|rs\\.?|inr)?\\s*([\\d,]+(?:\\.\\d{1,2})?)").findAll(text).lastOrNull()?.groupValues?.getOrNull(1)?.replace(",","")?.let{ocrTotal=it}
  if(supplier.isBlank())lines.firstOrNull{!Regex("(?i)(tax invoice|invoice|bill no|gstin|date|phone|mobile|address|cash memo)").containsMatchIn(it)&&it.count(Char::isLetter)>=3}?.let{supplier=it.take(120)}
  val suggestions=mutableListOf<SupplierScanItem>()
  lines.forEach{line->
   val n=normalize(line)
   val product=products.firstOrNull{p->val en=normalize(p.nameEn);val hi=normalize(p.nameHi);(en.length>2&&n.contains(en))||(hi.length>2&&n.contains(hi))}?:return@forEach
   val nums=numbers(line);val qty=if(nums.size>=2&&nums[0]>0)nums[0] else 1.0
   val cost=when{nums.size>=3->if(nums[1]>0)nums[1] else nums[2]/qty;nums.size==2->nums[1];nums.size==1->nums[0];else->0.0}
   suggestions.add(SupplierScanItem(product.id,qty.toString(),cost.toString(),line))
  }
  if(suggestions.isNotEmpty()){rows.clear();rows.addAll(suggestions.distinctBy{it.productId+":"+it.source})}
 }
 suspend fun refreshData(){
  loading=true
  try{
   val loaded=withContext(Dispatchers.IO){api.adminTable("store_products","id,name_en,name_hi,unit",session,"&is_available=eq.true&order=name_en.asc&limit=1000")}
   products=(0 until loaded.length()).mapNotNull{i->loaded.optJSONObject(i)?.let{o->SupplierScanProduct(o.optString("id"),o.optString("name_en"),o.optString("name_hi"),o.optString("unit","piece"))}}
   val purchases=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchases","id,supplier_name,invoice_number,purchase_date,total_amount,paid_amount,pending_amount,payment_method,created_at",session,"&order=created_at.desc&limit=40")}
   history=(0 until purchases.length()).mapNotNull{i->purchases.optJSONObject(i)}
   if(products.isEmpty())status="Catalogue mein active products nahi mile. Pehle products add/activate karein."
  }catch(e:Exception){status=e.message?: "Supplier scan data load nahi hua.";statusError=true}
  finally{loading=false}
 }
 suspend fun runOcr(uri:Uri){
  scanning=true;status="On-device OCR chal raha hai…";statusError=false
  try{
   val input=withContext(Dispatchers.IO){InputImage.fromFilePath(context,uri)}
   val latin=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
   val hindi=TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
   val text=try{
    val result=withContext(Dispatchers.IO){val a=Tasks.await(latin.process(input));val b=Tasks.await(hindi.process(input));listOf(a.text,b.text)}
    result.flatMap{it.lines()}.map{it.trim()}.filter{it.isNotBlank()}.distinctBy{normalize(it)}.joinToString("\n")
   }finally{latin.close();hindi.close()}
   ocrText=text;parseOcr(text)
   status=if(text.isBlank())"Text read nahi hua. Clear photo lein ya details manually bharein." else "Scan complete. Supplier, invoice, date aur item values verify karein. Abhi purchase/stock save nahi hua."
   statusError=text.isBlank()
  }catch(e:Exception){status="OCR scan fail hua: "+(e.message?: "Photo dobara lein.");statusError=true}
  finally{scanning=false}
 }
 val cameraLauncher=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
  val uri=captureUri
  if(ok&&uri!=null){photoUri=uri;scope.launch{runOcr(uri)}}else status="Camera capture cancel ho gaya."
 }
 val galleryLauncher=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
  if(uri!=null){photoUri=uri;scope.launch{runOcr(uri)}}
 }
 LaunchedEffect(Unit){refreshData()}
 val cameraAction:()->Unit={
  runCatching{val file=File(context.cacheDir,"supplier-bill-"+UUID.randomUUID()+".jpg");val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file);captureUri=uri;cameraLauncher.launch(uri)}
   .onFailure{status=it.message?: "Camera open nahi hua.";statusError=true}
  Unit
 }
 val computed=rows.sumOf{(it.quantity.toDoubleOrNull()?:0.0)*(it.unitCost.toDoubleOrNull()?:0.0)}
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text("Supplier Bill Scan",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
  Text("Camera photo ka OCR phone par hi chalega; photo upload nahi hogi. Scan se draft banta hai. Admin confirm karega tabhi stock, purchase aur supplier balance update honge.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  Card{Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
   Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
    Button(onClick=cameraAction,enabled=!scanning,modifier=Modifier.weight(1f)){Text("📷 Camera Scan")}
    OutlinedButton(onClick={galleryLauncher.launch("image/*")},enabled=!scanning,modifier=Modifier.weight(1f)){Text("Choose Photo")}
   }
   photoUri?.let{AsyncImage(model=it,contentDescription="Supplier bill photo",modifier=Modifier.fillMaxWidth().heightIn(max=260.dp))}
   OutlinedButton(onClick={
    runCatching{
     val itemLines=rows.mapIndexed{index,row->val product=products.firstOrNull{it.id==row.productId};(index+1).toString()+". "+(product?.nameEn?: "Product not selected")+" — "+row.quantity+" × ₹"+row.unitCost}
     val total=rows.sumOf{(it.quantity.toDoubleOrNull()?:0.0)*(it.unitCost.toDoubleOrNull()?:0.0)}
     val shareText=buildString{
      appendLine("Yaseen Kirana Store · Supplier Bill")
      appendLine("Supplier: "+supplier.ifBlank{"Not entered"})
      appendLine("Invoice: "+invoice.ifBlank{"Not entered"})
      appendLine("Date: "+purchaseDate)
      appendLine("Items:")
      if(itemLines.isEmpty())appendLine("No verified catalogue items yet.") else itemLines.forEach{appendLine(it)}
      appendLine("Items total: ₹"+String.format(Locale.US,"%.2f",total))
      appendLine("OCR bill total: ₹"+ocrTotal.ifBlank{"Not entered"})
      append("Shared for reference only. Purchase, stock, supplier balance and cashbook are unchanged.")
     }
     val send=Intent(Intent.ACTION_SEND)
     val billUri=photoUri
     if(billUri!=null){
      send.type=context.contentResolver.getType(billUri)?: "image/jpeg"
      send.putExtra(Intent.EXTRA_STREAM,billUri)
      send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      send.clipData=ClipData.newUri(context.contentResolver,"Supplier bill",billUri)
     }else send.type="text/plain"
     send.putExtra(Intent.EXTRA_TEXT,shareText)
     context.startActivity(Intent.createChooser(send,"Share supplier bill"))
    }.onFailure{status=it.message?: "Bill share nahi hua.";statusError=true}
    Unit
   },modifier=Modifier.fillMaxWidth()){Text("Share Bill on WhatsApp")}

   if(scanning)LinearProgressIndicator(Modifier.fillMaxWidth())
  }}
  OutlinedTextField(supplier,{supplier=it},Modifier.fillMaxWidth(),label={Text("Supplier Name")},singleLine=true)
  OutlinedTextField(invoice,{invoice=it},Modifier.fillMaxWidth(),label={Text("Invoice Number")},singleLine=true)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
   OutlinedTextField(purchaseDate,{purchaseDate=it},Modifier.weight(1f),label={Text("Purchase Date YYYY-MM-DD")},singleLine=true)
   OutlinedTextField(ocrTotal,{ocrTotal=it},Modifier.weight(1f),label={Text("OCR Total ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
  }
  OutlinedTextField(ocrText,{ocrText=it},Modifier.fillMaxWidth(),label={Text("OCR Text · editable")},minLines=3,maxLines=7)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Verify Items",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);TextButton(onClick={rows.add(SupplierScanItem())}){Text("+ Add item")}}
  if(rows.isEmpty())Text("OCR matching ke baad products yahan aayenge. Manually add bhi kar sakte hain.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  rows.forEachIndexed{index,row->
   Card{Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Item "+(index+1),fontWeight=FontWeight.Bold);TextButton(onClick={rows.removeAt(index)}){Text("Remove")}}
    Box{
     OutlinedButton(onClick={expandedRow=if(expandedRow==index)-1 else index},modifier=Modifier.fillMaxWidth()){
      val selected=products.firstOrNull{it.id==row.productId};Text(selected?.let{it.nameHi.ifBlank{it.nameEn}+" · "+it.unit}?: "Select catalogue product")
     }
     DropdownMenu(expanded=expandedRow==index,onDismissRequest={expandedRow=-1},modifier=Modifier.heightIn(max=300.dp)){
      products.forEach{p->DropdownMenuItem(text={Text(p.nameHi.ifBlank{p.nameEn}+" · "+p.unit)},onClick={rows[index]=row.copy(productId=p.id,source="Manual selection · "+p.nameEn);expandedRow=-1})}
     }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
     OutlinedTextField(row.quantity,{rows[index]=row.copy(quantity=it)},Modifier.weight(1f),label={Text("Quantity")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
     OutlinedTextField(row.unitCost,{rows[index]=row.copy(unitCost=it)},Modifier.weight(1f),label={Text("Cost / unit ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
    }
    if(row.source.isNotBlank())Text("OCR: "+row.source,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
   }}
  }
  Card{Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
   Text("Items Total: "+String.format(Locale.US,"₹%.2f",computed),fontWeight=FontWeight.Bold)
   if((ocrTotal.toDoubleOrNull()?:0.0)>0.0)Text("OCR bill total ₹$ocrTotal · Difference ₹"+String.format(Locale.US,"%.2f",kotlin.math.abs((ocrTotal.toDoubleOrNull()?:0.0)-computed)),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)
  }}
  Text("Payment & Supplier Balance",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
   OutlinedTextField(paid,{paid=it},Modifier.weight(1f),label={Text("Paid Now ₹")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
   var methodMenu by remember{mutableStateOf(false)}
   Box(Modifier.weight(1f)){
    OutlinedButton(onClick={methodMenu=true},modifier=Modifier.fillMaxWidth()){Text(method.uppercase())}
    DropdownMenu(expanded=methodMenu,onDismissRequest={methodMenu=false}){listOf("credit","cash","upi","bank").forEach{DropdownMenuItem(text={Text(it.uppercase())},onClick={method=it;methodMenu=false})}}
   }
  }
  OutlinedTextField(notes,{notes=it},Modifier.fillMaxWidth(),label={Text("Notes (optional)")},singleLine=true)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
   OutlinedButton(onClick={supplier="";invoice="";purchaseDate=LocalDate.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ISO_LOCAL_DATE);paid="0";method="credit";notes="";ocrText="";ocrTotal="";photoUri=null;rows.clear();status="Draft cleared. No purchase or stock changed.";statusError=false},enabled=!saving,modifier=Modifier.weight(1f)){Text("Clear Draft")}
   Button(onClick={
    if(saving)return@Button
    scope.launch{
     saving=true
     try{
      require(supplier.trim().length>=2){"Supplier name required."}
      val date=LocalDate.parse(purchaseDate.trim())
      require(rows.isNotEmpty()){"Add at least one product item."}
      val items=JSONArray()
      rows.forEachIndexed{i,r->
       require(products.any{it.id==r.productId}){"Item "+(i+1)+": select a catalogue product."}
       val q=r.quantity.toDoubleOrNull();val cost=r.unitCost.toDoubleOrNull()
       require(q!=null&&q.isFinite()&&q>0.0&&cost!=null&&cost.isFinite()&&cost>=0.0){"Item "+(i+1)+": check quantity and unit cost."}
       items.put(JSONObject().put("product_id",r.productId).put("quantity",q).put("unit_cost",cost))
      }
      val total=rows.sumOf{(it.quantity.toDoubleOrNull()?:0.0)*(it.unitCost.toDoubleOrNull()?:0.0)}
      val paidValue=paid.toDoubleOrNull()?:0.0
      require(total>0.0){"Purchase total zero se zyada hona chahiye."}
      require(paidValue.isFinite()&&paidValue>=0.0&&paidValue<=total){"Paid amount purchase total ke andar hona chahiye."}
      require(method in setOf("cash","upi","bank","credit")){"Invalid payment method."}
      require(method!="credit"||paidValue==0.0){"Credit purchase ke liye paid amount zero rakhein."}
      if(invoice.isNotBlank()){
       val existing=withContext(Dispatchers.IO){api.adminTable("store_inventory_purchases","id,supplier_name,invoice_number",session,"&order=created_at.desc&limit=500")}
       val duplicate=(0 until existing.length()).any{i->existing.optJSONObject(i)?.let{o->normalize(o.optString("supplier_name"))==normalize(supplier)&&normalize(o.optString("invoice_number"))==normalize(invoice)}==true}
       require(!duplicate){"Ye supplier invoice pehle se record hai. Duplicate stock add nahi hoga."}
      }
      val payload=JSONObject().put("p_client_request_id",UUID.randomUUID().toString()).put("p_supplier_name",supplier.trim()).put("p_invoice_number",invoice.trim().ifBlank{JSONObject.NULL}).put("p_purchase_date",date.toString()).put("p_payment_method",method).put("p_paid_amount",paidValue).put("p_notes",notes.trim().ifBlank{JSONObject.NULL}).put("p_items",items)
      val result=withContext(Dispatchers.IO){api.adminRpc("admin_record_inventory_purchase",session,payload)}
      require(result.optBoolean("ok")){"Purchase save verify nahi hua."}
      status="Purchase saved · Total ₹"+String.format(Locale.US,"%.2f",result.optDouble("total_amount"))+" · Paid ₹"+String.format(Locale.US,"%.2f",result.optDouble("paid_amount"))+" · Supplier pending ₹"+String.format(Locale.US,"%.2f",result.optDouble("pending_amount"))+". Stock update confirmed."
      statusError=false;invoice="";ocrText="";ocrTotal="";photoUri=null;paid="0";notes="";rows.clear();refreshData()
      onMessage("Supplier purchase saved. Stock and supplier balance updated.")
     }catch(e:Exception){status=e.message?: "Purchase save failed";statusError=true}
     finally{saving=false}
    }
   },enabled=!saving&&!scanning&&rows.isNotEmpty(),modifier=Modifier.weight(1f)){Text(if(saving)"Saving…" else "Confirm Purchase")}
  }
  Text(status,color=if(statusError)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.bodySmall)
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Recent Supplier Purchases",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold);TextButton(onClick={scope.launch{refreshData()}}){Text("Refresh")}}
  if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
  history.forEach{h->Card{Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(h.optString("supplier_name"),fontWeight=FontWeight.Bold);Text((h.optString("invoice_number").ifBlank{"No invoice"})+" · "+h.optString("purchase_date"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.secondary)};Column{Text(String.format(Locale.US,"₹%.2f",h.optDouble("total_amount")),fontWeight=FontWeight.Bold);Text("Pending ₹"+String.format(Locale.US,"%.2f",h.optDouble("pending_amount")),style=MaterialTheme.typography.bodySmall)}}}}
 }
}
