package in.yaseenkirana.customer
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import in.yaseenkirana.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

class MainActivity:ComponentActivity(){ override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{StoreTheme{CustomerScreen()}}} }
@Composable private fun CustomerScreen(){
 val api=remember{StoreApi()}; var products by remember{mutableStateOf(emptyList<StoreProduct>())}; var categories by remember{mutableStateOf(emptyList<StoreCategory>())}
 var query by remember{mutableStateOf("")}; var info by remember{mutableStateOf("Rozmarra ka samaan, bharose ke saath.")}; var loading by remember{mutableStateOf(true)}
 LaunchedEffect(Unit){try{products=withContext(Dispatchers.IO){api.products()};categories=withContext(Dispatchers.IO){api.categories()};info="${products.size} products • ${categories.size} categories"}catch(e:Exception){info="Store connection: ${e.message}"}finally{loading=false}}
 Scaffold(bottomBar={NavigationBar{listOf("Home","Categories","My Orders","Cart").forEachIndexed{index,label->NavigationBarItem(selected=index==0,onClick={info="$label section ko agle implementation step mein connect kiya ja raha hai"},icon={Text(listOf("⌂","▦","▣","🛒")[index])},label={Text(label)})}}}){pad->
 LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
 item{Spacer(Modifier.height(8.dp));Text("YASEEN KIRANA STORE",style=MaterialTheme.typography.headlineSmall,color=MaterialTheme.colorScheme.primary);Text("PURE • FRESH • TRUSTED",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.labelSmall);Text("Har din ki zaroorat, ek hi jagah",style=MaterialTheme.typography.titleLarge)}
 item{OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("Atta, dal, oil ya product search karein")},singleLine=true)}
 item{Text(info,style=MaterialTheme.typography.bodySmall)}
 if(loading)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
 if(categories.isNotEmpty())item{Text("Categories",style=MaterialTheme.typography.titleLarge)}
 items(categories){c->ElevatedCard(Modifier.fillMaxWidth(),onClick={query=c.nameEn}){Text(if(c.nameHi.isNotBlank())c.nameHi else c.nameEn,Modifier.padding(14.dp))}}
 item{Text("Popular Products",style=MaterialTheme.typography.titleLarge)}
 items(products.filter{it.nameEn.contains(query,true)||it.nameHi.contains(query,true)||it.descriptionHi.contains(query,true)},key={it.id}){p->
 ElevatedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
 Text(if(p.nameHi.isNotBlank())p.nameHi else p.nameEn,style=MaterialTheme.typography.titleMedium)
 if(p.descriptionHi.isNotBlank())Text(p.descriptionHi,style=MaterialTheme.typography.bodySmall)
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("₹"+NumberFormat.getNumberInstance(Locale("en","IN")).format(p.price)+" / "+p.unit);Text(if(p.available)"Available" else "Out of stock",color=MaterialTheme.colorScheme.primary)}
 Button(onClick={info="${p.nameEn}: cart & checkout are being integrated"}){Text("Add to cart")}
 }}
 }
 }
 }
}
