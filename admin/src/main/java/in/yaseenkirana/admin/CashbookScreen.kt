package com.yaseen.kirana.admin

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yaseen.kirana.core.StoreApi
import com.yaseen.kirana.core.StoreSession
import com.yaseen.kirana.core.StorePremiumSurface
import com.yaseen.kirana.core.StoreGlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.OffsetDateTime
import java.text.NumberFormat
import java.util.Locale

@Composable
fun CashbookScreen(api: StoreApi, session: StoreSession, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val money = remember { NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply { maximumFractionDigits = 2 } }
    var businessDate by remember { mutableStateOf(LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()) }
    var openingCash by remember { mutableStateOf("0") }
    var closingCash by remember { mutableStateOf("") }
    var dayId by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<JSONObject>()) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Stock Purchase") }
    var description by remember { mutableStateOf("") }
    var entryAmount by remember { mutableStateOf("") }
    var entryType by remember { mutableStateOf("expense") }
    var totalIncome by remember { mutableStateOf(0.0) }
    var totalExpenses by remember { mutableStateOf(0.0) }
    var confirmVoidEntryId by remember { mutableStateOf<String?>(null) }

    suspend fun loadSelectedDate() {
        if (runCatching { LocalDate.parse(businessDate) }.isFailure) {
            loadError = "Date YYYY-MM-DD format mein bharein."
            return
        }
        loading = true
        loadError = ""
        try {
            val loaded = withContext(Dispatchers.IO) {
                val dayRows = api.adminTable("store_cashbook_days", "id,business_date,opening_cash,closing_cash", session, "&business_date=eq.$businessDate&limit=1")
                val previousRows = if (dayRows.length() == 0) api.adminTable("store_cashbook_days", "business_date,closing_cash", session, "&business_date=lt.$businessDate&closing_cash=not.is.null&order=business_date.desc&limit=1") else JSONArray()
                val expenseRows = api.adminTable("store_cashbook_entries", "id,business_date,entry_type,category,description,amount,created_at,is_voided", session, "&business_date=eq.$businessDate&is_voided=eq.false&order=created_at.desc")
                Triple(dayRows, previousRows, expenseRows)
            }
            val day = loaded.first.optJSONObject(0)
            if (day != null) {
                dayId = day.optString("id")
                openingCash = day.optString("opening_cash", "0")
                closingCash = if (day.isNull("closing_cash")) "" else day.optString("closing_cash")
            } else {
                dayId = ""
                openingCash = loaded.second.optJSONObject(0)?.optString("closing_cash", "0") ?: "0"
                closingCash = ""
            }
            entries = (0 until loaded.third.length()).mapNotNull { loaded.third.optJSONObject(it) }
            totalExpenses = entries.filter { it.optString("entry_type") == "expense" }.sumOf { it.optDouble("amount", 0.0) }
            totalIncome = entries.filter { it.optString("entry_type") == "income" }.sumOf { it.optDouble("amount", 0.0) }
        } catch (e: Exception) {
            loadError = e.message ?: "Cashbook load nahi hua. Internet check karke retry karein."
        } finally {
            loading = false
        }
    }

    suspend fun ensureDayRow(): String {
        val opening = openingCash.toDoubleOrNull() ?: throw IllegalArgumentException("Opening cash valid amount hona chahiye.")
        require(opening >= 0.0) { "Opening cash negative nahi ho sakta." }
        if (dayId.isNotBlank()) {
            withContext(Dispatchers.IO) {
                api.adminPatch("store_cashbook_days", dayId, JSONObject().put("opening_cash", opening).put("updated_by", session.userId).put("updated_at", OffsetDateTime.now().toString()), session)
            }
            return dayId
        }
        withContext(Dispatchers.IO) {
            api.adminInsert("store_cashbook_days", JSONObject().put("business_date", businessDate).put("opening_cash", opening), session)
        }
        val saved = withContext(Dispatchers.IO) { api.adminTable("store_cashbook_days", "id", session, "&business_date=eq.$businessDate&limit=1") }
        return saved.optJSONObject(0)?.optString("id")?.also { dayId = it }
            ?: throw IllegalStateException("Cashbook day save hua, lekin verify nahi ho paya. Refresh karein.")
    }

    LaunchedEffect(businessDate, session.accessToken) { loadSelectedDate() }

    val opening = openingCash.toDoubleOrNull() ?: 0.0
    val closing = closingCash.toDoubleOrNull()
    val actualSale = closing?.let { it + totalExpenses - totalIncome - opening }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Daily Cashbook", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Website aur Admin APK ka shared hisaab. Roz ka opening galla, income, kharcha aur closing cash. Cash movement = closing + kharcha - income - opening.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        item {
            OutlinedTextField(
                value = businessDate,
                onValueChange = { businessDate = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Business date (YYYY-MM-DD)") },
                singleLine = true,
                supportingText = { Text("Date badalne par us din ka saved hisaab load hoga.") }
            )
        }
        if (loadError.isNotBlank()) item {
            StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cashbook load nahi hua", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                    Text(loadError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    OutlinedButton(onClick = { scope.launch { loadSelectedDate() } }, enabled = !loading) { Text("Retry") }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                StorePremiumSurface(Modifier.weight(1f), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Opening galla", style = MaterialTheme.typography.labelMedium)
                        Text(money.format(opening), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
                StorePremiumSurface(Modifier.weight(1f).animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(12.dp).animateContentSize()) {
                        Text("Total income", style = MaterialTheme.typography.labelMedium)
                        AnimatedContent(targetState=totalIncome,label="cashbook-total-income"){amount->Text(money.format(amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)}
                        AnimatedContent(targetState=totalExpenses,label="cashbook-total-expenses"){amount->Text("Total kharcha: " + money.format(amount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)}
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = openingCash,
                onValueChange = { openingCash = it.filter { ch -> ch.isDigit() || ch == '.' }.take(14) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Opening cash / subah galle mein paisa (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true
            )
            OutlinedTextField(
                value = closingCash,
                onValueChange = { closingCash = it.filter { ch -> ch.isDigit() || ch == '.' }.take(14) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Closing cash / din ke end mein galle mein paisa (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true
            )
            Button(
                enabled = !saving && !loading && closingCash.toDoubleOrNull() != null && closingCash.toDouble() >= 0.0 && openingCash.toDoubleOrNull() != null && openingCash.toDouble() >= 0.0,
                onClick = {
                    scope.launch {
                        saving = true
                        try {
                            val open = openingCash.toDouble()
                            val close = closingCash.toDouble()
                            val currentId = ensureDayRow()
                            withContext(Dispatchers.IO) {
                                api.adminPatch("store_cashbook_days", currentId, JSONObject()
                                    .put("opening_cash", open)
                                    .put("closing_cash", close)
                                    .put("updated_by", session.userId)
                                    .put("updated_at", OffsetDateTime.now().toString()), session)
                            }
                            onMessage("Closing cash save ho gaya. Actual sale: " + money.format(close + totalExpenses - open))
                            loadSelectedDate()
                        } catch (e: Exception) {
                            onMessage(e.message ?: "Closing cash save nahi hua.")
                        } finally { saving = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (saving) "Saving…" else "Save Closing Cash") }
        }
        item {
            StoreGlassSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Cash movement (calculated)", style = MaterialTheme.typography.labelLarge)
                    AnimatedContent(targetState=actualSale,label="cashbook-cash-movement"){amount->Text(amount?.let { money.format(it) } ?: "Closing cash save karne ke baad calculate hogi", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)}
                    Text("Formula: Closing cash + kharcha − income − opening cash.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item {
            StoreGlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("DAILY CASH CONTROL", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text("Add cashbook entry", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Income aur expense alag record honge. Void karne par audit record safe rahega.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { entryType = "expense" }, modifier = Modifier.weight(1f)) { Text(if (entryType == "expense") "✓ Expense" else "Expense") }
                OutlinedButton(onClick = { entryType = "income" }, modifier = Modifier.weight(1f)) { Text(if (entryType == "income") "✓ Income" else "Income") }
            }
            OutlinedTextField(category, { category = it }, Modifier.fillMaxWidth(), label = { Text(if (entryType == "expense") "Expense category" else "Income category") }, singleLine = true)
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("Details / note") }, singleLine = true)
            OutlinedTextField(entryAmount, { entryAmount = it.filter { ch -> ch.isDigit() || ch == '.' }.take(14) }, Modifier.fillMaxWidth(), label = { Text("Amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            Button(
                enabled = !saving && !loading && category.isNotBlank() && (entryAmount.toDoubleOrNull()?.let { it.isFinite() && it > 0.0 } == true),
                onClick = {
                    scope.launch {
                        saving = true
                        try {
                            ensureDayRow()
                            val amount = entryAmount.toDouble()
                            val payload = JSONObject().put("business_date", businessDate).put("entry_type", entryType)
                                .put("category", category.trim()).put("description", description.trim().ifBlank { category.trim() }).put("amount", amount)
                            withContext(Dispatchers.IO) { api.adminInsert("store_cashbook_entries", payload, session) }
                            entryAmount = ""
                            description = ""
                            onMessage(if (entryType == "income") "Income entry save ho gayi." else "Expense entry save ho gayi.")
                            loadSelectedDate()
                        } catch (e: Exception) {
                            onMessage(e.message ?: "Expense save nahi hua.")
                        } finally { saving = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (entryType == "income") "＋ Add Income" else "＋ Add Expense") }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Cashbook entries", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                AnimatedContent(targetState=entries.size,label="cashbook-entry-count"){count->Text(count.toString() + " entries", style = MaterialTheme.typography.labelMedium)}
            }
        }
        if (!loading && entries.isEmpty() && loadError.isBlank()) item {
            StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("No entries for this date", fontWeight = FontWeight.SemiBold)
                    Text("Income ya expense add karne par entries yahan dikhenगी.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        items(entries, key = { it.optString("id") }) { entry ->
            StorePremiumSurface(Modifier.fillMaxWidth().animateItem().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp).animateContentSize(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(entry.optString("category"), fontWeight = FontWeight.SemiBold)
                        Text(entry.optString("description"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        Text(entry.optString("created_at").replace("T", " ").take(16), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Column {
                        val isIncome = entry.optString("entry_type") == "income"
                        Text((if (isIncome) "+" else "−") + money.format(entry.optDouble("amount")), fontWeight = FontWeight.Bold, color = if (isIncome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        OutlinedButton(enabled = !saving, onClick = { confirmVoidEntryId = entry.optString("id") }) { Text("Void") }
                        if (confirmVoidEntryId == entry.optString("id")) {
                            AlertDialog(
                                onDismissRequest = { if (!saving) confirmVoidEntryId = null },
                                title = { Text(if (entry.optString("entry_type") == "income") "Income entry void karein?" else "Expense entry void karein?") },
                                text = { Text("Is entry ko hisaab se hata diya jayega, lekin audit record safe rahega. Yeh action undo nahi hoga.") },
                                confirmButton = {
                                    TextButton(enabled = !saving, onClick = {
                                        scope.launch {
                                            saving = true
                                            try {
                                                withContext(Dispatchers.IO) {
                                                    api.adminPatch("store_cashbook_entries", entry.optString("id"),
                                                        JSONObject().put("is_voided", true).put("voided_at", OffsetDateTime.now().toString()).put("voided_by", session.userId), session)
                                                }
                                                confirmVoidEntryId = null
                                                onMessage("Entry void kar di gayi. Record audit ke liye safe rahega.")
                                                loadSelectedDate()
                                            } catch (e: Exception) { onMessage(e.message ?: "Entry update nahi hui.") }
                                            finally { saving = false }
                                        }
                                    }) { Text("Void entry") }
                                },
                                dismissButton = { TextButton(enabled = !saving, onClick = { confirmVoidEntryId = null }) { Text("Cancel") } }
                            )
                        }
                    }
                }
            }
        }
        item {
            OutlinedButton(enabled = !loading && !saving, onClick = { scope.launch { loadSelectedDate() } }, modifier = Modifier.fillMaxWidth()) {
                Text(if (loading) "Loading…" else "Refresh Cashbook")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
