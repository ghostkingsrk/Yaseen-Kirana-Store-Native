package com.yaseen.kirana.customer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.yaseen.kirana.core.*
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StoreTheme { CustomerScreen() } }
        val prefs = getSharedPreferences("customer_permissions", MODE_PRIVATE)
        if (!prefs.getBoolean("requested_v1", false)) {
            prefs.edit().putBoolean("requested_v1", true).apply()
            val requested = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
            permissionLauncher.launch(requested.toTypedArray())
        }
    }
}

@Composable
private fun CustomerScreen() {
    val api = remember { StoreApi() }
    var products by remember { mutableStateOf(emptyList<StoreProduct>()) }
    var categories by remember { mutableStateOf(emptyList<StoreCategory>()) }
    var banners by remember { mutableStateOf(emptyList<StoreBanner>()) }
    var offers by remember { mutableStateOf(emptyList<StoreOffer>()) }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf("Rozmarra ka samaan, bharose ke saath.") }
    var loading by remember { mutableStateOf(true) }
    val cart = remember { mutableStateMapOf<String, Int>() }
    val money = remember { NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 } }

    LaunchedEffect(Unit) {
        try {
            val result = withContext(Dispatchers.IO) {
                listOf(api.products(), api.categories(), api.banners(), api.offers())
            }
            @Suppress("UNCHECKED_CAST")
            products = result[0] as List<StoreProduct>
            categories = result[1] as List<StoreCategory>
            banners = result[2] as List<StoreBanner>
            offers = result[3] as List<StoreOffer>
            info = "${products.size} products • ${categories.size} categories"
        } catch (e: Exception) {
            info = "Store connection: ${e.message ?: "Please try again"}"
        } finally { loading = false }
    }

    val filtered = products.filter { p ->
        (selectedCategory == null || p.categoryId == selectedCategory) &&
        (query.isBlank() || p.nameEn.contains(query, true) || p.nameHi.contains(query, true) || p.descriptionHi.contains(query, true))
    }
    val cartProducts = products.filter { (cart[it.id] ?: 0) > 0 }
    val cartCount = cart.values.sum()
    val cartTotal = cartProducts.sumOf { it.price * (cart[it.id] ?: 0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf("Home", "Categories", "My Orders", "Cart").forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = activeTab == index,
                        onClick = { activeTab = index; if (index == 2) info = "My Orders feature abhi implement ho raha hai." },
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
                if (cartProducts.isEmpty()) item { Text("Cart abhi khaali hai. Home se products add karein.") }
                items(cartProducts, key = { it.id }) { p ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(if (p.nameHi.isNotBlank()) p.nameHi else p.nameEn, fontWeight = FontWeight.SemiBold)
                                Text("${money.format(p.price)} / ${p.unit}")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { val n = (cart[p.id] ?: 1) - 1; if (n <= 0) cart.remove(p.id) else cart[p.id] = n }) { Text("−") }
                                Text("${cart[p.id] ?: 0}", Modifier.padding(top = 12.dp))
                                Button(onClick = { cart[p.id] = (cart[p.id] ?: 0) + 1 }) { Text("+") }
                            }
                        }
                    }
                }
                if (cartProducts.isNotEmpty()) {
                    item { Text("Total: ${money.format(cartTotal)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                    item { Button(onClick = { info = "Checkout integration next phase mein connect hoga." }, Modifier.fillMaxWidth()) { Text("Proceed to Checkout") } }
                    item { Text(info, style = MaterialTheme.typography.bodySmall) }
                }
            }
            2 -> Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("My Orders", style = MaterialTheme.typography.headlineSmall)
                Text("Order history, cancellation aur delivery tracking agle implementation phase mein connect honge.")
            }
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Image(painterResource(com.yaseen.kirana.core.R.drawable.yaseen_main_logo), contentDescription = "Yaseen Kirana Store", modifier = Modifier.fillMaxWidth().height(112.dp))
                    Text("Har din ki zaroorat, ek hi jagah", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Ghar ki shopping ab aur aasaan", style = MaterialTheme.typography.bodyMedium)
                }
                item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Atta, dal, oil ya product search karein") }, singleLine = true) }
                item { Text(info, style = MaterialTheme.typography.bodySmall) }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (banners.isNotEmpty()) item {
                    Text("Offers & Highlights", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(banners, key = { it.id }) { b ->
                            ElevatedCard(Modifier.width(270.dp), shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(b.title ?: "Yaseen Kirana Store", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    b.subtitle?.let { Text(it) }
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
                            Text("Minimum order: ${money.format(offer.minimumOrder)}")
                        } }
                    }
                }
                if (categories.isNotEmpty()) item {
                    Text("Categories", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selected = selectedCategory == null, onClick = { selectedCategory = null }, label = { Text("All") }) }
                        items(categories, key = { it.id }) { c ->
                            FilterChip(selected = selectedCategory == c.id, onClick = { selectedCategory = c.id }, label = { Text(if (c.nameHi.isNotBlank()) c.nameHi else c.nameEn) })
                        }
                    }
                }
                item { Text("Popular Products", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                items(filtered, key = { it.id }) { p ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (p.nameHi.isNotBlank()) p.nameHi else p.nameEn, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (p.descriptionHi.isNotBlank()) Text(p.descriptionHi, style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${money.format(p.price)} / ${p.unit}")
                                Text(if (p.available) "Available" else "Out of stock", color = MaterialTheme.colorScheme.primary)
                            }
                            Button(onClick = { if (p.available) { cart[p.id] = (cart[p.id] ?: 0) + 1; info = "${p.nameEn} cart mein add ho gaya." } }, enabled = p.available) {
                                Text(if ((cart[p.id] ?: 0) > 0) "Add more • ${cart[p.id]}" else "Add to cart")
                            }
                        }
                    }
                }
                if (!loading && filtered.isEmpty()) item { Text("Koi product nahi mila. Search badal kar dekhein.") }
            }
        }
    }
}
