package com.yaseen.kirana.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yaseen.kirana.core.StoreApi
import com.yaseen.kirana.core.StoreSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun CustomerAccountsScreen(api: StoreApi, session: StoreSession) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var customers by remember { mutableStateOf(JSONArray()) }
    var requests by remember { mutableStateOf(JSONArray()) }
    var sessions by remember { mutableStateOf(JSONArray()) }
    var khataLinks by remember { mutableStateOf(JSONArray()) }
    var khataAccounts by remember { mutableStateOf(JSONArray()) }
    var auditLogs by remember { mutableStateOf(JSONArray()) }
    var selectedCustomerId by remember { mutableStateOf("") }
    var selectedKhataId by remember { mutableStateOf("") }
    var customerMenuExpanded by remember { mutableStateOf(false) }
    var khataMenuExpanded by remember { mutableStateOf(false) }
    var successMessage by remember { mutableStateOf("") }
    var issuedCode by remember { mutableStateOf("") }
    var issuedFor by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch {
            loading = true
            error = ""
            successMessage = ""
            try {
                val result = withContext(Dispatchers.IO) {
                    api.customerAccount("admin-list", adminSession = session)
                }
                if (!result.optBoolean("ok")) error = result.optString("error", "Customer accounts load nahi hue.")
                else {
                    customers = result.optJSONArray("customers") ?: JSONArray()
                    requests = result.optJSONArray("reset_requests") ?: JSONArray()
                    sessions = result.optJSONArray("sessions") ?: JSONArray()
                    khataLinks = result.optJSONArray("khata_links") ?: JSONArray()
                    khataAccounts = result.optJSONArray("khata_accounts") ?: JSONArray()
                    auditLogs = result.optJSONArray("audit_logs") ?: JSONArray()
                    if (selectedCustomerId.isBlank() && customers.length() > 0) selectedCustomerId = customers.optJSONObject(0)?.optString("id").orEmpty()
                    val linkedIds = (0 until khataLinks.length()).mapNotNull { khataLinks.optJSONObject(it)?.optString("khata_account_id") }.toSet()
                    val availableIds = (0 until khataAccounts.length()).mapNotNull { khataAccounts.optJSONObject(it)?.takeIf { row -> row.optString("id") !in linkedIds }?.optString("id") }.toSet()
                    if (selectedKhataId !in availableIds) selectedKhataId = availableIds.firstOrNull().orEmpty()
                }
            } catch (e: Exception) {
                error = e.message ?: "Customer Account service abhi available nahi hai."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(session.accessToken) { refresh() }

    fun perform(action: String, payload: JSONObject, success: String) {
        scope.launch {
            loading = true
            error = ""
            try {
                val result = withContext(Dispatchers.IO) {
                    api.customerAccount(action, payload, adminSession = session)
                }
                if (!result.optBoolean("ok")) {
                    error = result.optString("error", "Action complete nahi hua.")
                } else {
                    if (action == "admin-issue-pin-reset") {
                        issuedCode = result.optString("reset_code")
                        issuedFor = payload.optString("request_id")
                    } else {
                        successMessage = if (result.has("audit_logged") && !result.optBoolean("audit_logged")) "$success Audit log save nahi hua; Admin ko technical check karna hoga." else success
                    }
                    refresh()
                }
            } catch (e: Exception) {
                error = e.message ?: "Action complete nahi hua."
            } finally {
                loading = false
            }
        }
    }

    val linkedKhataIds = (0 until khataLinks.length()).mapNotNull { khataLinks.optJSONObject(it)?.optString("khata_account_id") }.toSet()
    val availableKhataRows = (0 until khataAccounts.length()).mapNotNull { khataAccounts.optJSONObject(it) }.filter { it.optString("id") !in linkedKhataIds }
    val customerRows = (0 until customers.length()).mapNotNull { customers.optJSONObject(it) }
        .filter {
            search.isBlank() ||
                it.optString("customer_name").contains(search, true) ||
                it.optString("customer_mobile").contains(search, true)
        }
    val pendingRequests = (0 until requests.length()).mapNotNull { requests.optJSONObject(it) }
        .filter { it.optString("status") == "pending" }
    val activeSessions = (0 until sessions.length()).mapNotNull { sessions.optJSONObject(it) }
        .filter { it.isNull("revoked_at") && it.optString("expires_at") > java.time.Instant.now().toString() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Customer Account Center", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Shopping login, PIN recovery aur device sessions ka Admin control.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
                TextButton(onClick = { refresh() }, enabled = !loading) { Text("Refresh") }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryCard("Accounts", customers.length().toString(), Modifier.weight(1f))
                SummaryCard("PIN requests", pendingRequests.size.toString(), Modifier.weight(1f))
                SummaryCard("Active devices", activeSessions.size.toString(), Modifier.weight(1f))
            }
        }
        if (loading) item { CircularProgressIndicator() }
        if (successMessage.isNotBlank()) item {
            Card(Modifier.fillMaxWidth()) { Text(successMessage, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.primary) }
        }
        if (error.isNotBlank()) item {
            Card(Modifier.fillMaxWidth()) {
                Text(error, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error)
            }
        }
        if (issuedCode.isNotBlank()) item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("One-time PIN reset code", fontWeight = FontWeight.Bold)
                    SelectionContainer { Text(issuedCode, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary) }
                    Text("Customer ko verified identity ke baad hi code dein. Code 15 minutes ke liye valid hai; customer new PIN set karega.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { issuedCode = ""; issuedFor = "" }) { Text("Hide code") }
                }
            }
        }
        item { Text("Customer accounts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item {
            OutlinedTextField(
                value = search, onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search name or mobile") }
            )
        }
        if (customerRows.isEmpty() && !loading) item {
            Text("No account records available. Backend connection/deployment check karein.", color = MaterialTheme.colorScheme.secondary)
        }
        items(customerRows, key = { it.optString("id") }) { customer ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(customer.optString("customer_name", "Customer"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(customer.optString("customer_mobile"))
                    Text("Status: ${customer.optString("status")}  •  Failed PIN attempts: ${customer.optInt("failed_attempts")}", style = MaterialTheme.typography.bodySmall)
                    Text("Last login: ${customer.optString("last_login_at").ifBlank { "Never" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item {
            Text("PIN reset requests · ${pendingRequests.size} pending", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Customer ki identity verify karne ke baad hi reset code issue karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        items(pendingRequests, key = { "reset-" + it.optString("id") }) { request ->
            val customer = request.optJSONObject("customer")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(customer?.optString("customer_name").orEmpty().ifBlank { "Customer" }, fontWeight = FontWeight.Bold)
                    Text(customer?.optString("customer_mobile").orEmpty())
                    Text("Requested: ${request.optString("created_at")} · ${request.optString("request_channel")}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !loading,
                            onClick = { perform("admin-issue-pin-reset", JSONObject().put("request_id", request.optString("id")), "Reset code issued.") }
                        ) { Text("Verify & issue code") }
                        OutlinedButton(
                            enabled = !loading,
                            onClick = { perform("admin-reject-pin-reset", JSONObject().put("request_id", request.optString("id")).put("admin_note", "Admin ne request reject ki."), "PIN reset request rejected.") }
                        ) { Text("Reject") }
                    }
                }
            }
        }
        item { Text("Customer device sessions · ${sessions.length()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        items((0 until sessions.length()).mapNotNull { sessions.optJSONObject(it) }.filter { it.isNull("revoked_at") }, key = { "session-" + it.optString("id") }) { device ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(device.optString("device_label", "Customer device"), fontWeight = FontWeight.Bold)
                    Text("${device.optString("platform").uppercase()} · Last active: ${device.optString("last_seen_at")}", style = MaterialTheme.typography.bodySmall)
                    Text("Expires: ${device.optString("expires_at")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    OutlinedButton(
                        enabled = !loading,
                        onClick = { perform("admin-revoke-session", JSONObject().put("session_id", device.optString("id")), "Customer session revoked.") }
                    ) { Text("Revoke session") }
                }
            }
        }
        item {
            Text("Link approved Khata account", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Sirf verified shopping account ko existing approved Khata se manually link karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { customerMenuExpanded = true }, enabled = !loading && customers.length() > 0, modifier = Modifier.fillMaxWidth()) {
                    val selected = (0 until customers.length()).mapNotNull { customers.optJSONObject(it) }.firstOrNull { it.optString("id") == selectedCustomerId }
                    Text(selected?.let { "Customer: ${it.optString("customer_name")} · ${it.optString("customer_mobile")}" } ?: "Select shopping account")
                }
                DropdownMenu(expanded = customerMenuExpanded, onDismissRequest = { customerMenuExpanded = false }) {
                    (0 until customers.length()).mapNotNull { customers.optJSONObject(it) }.forEach { row ->
                        DropdownMenuItem(text = { Text("${row.optString("customer_name")} · ${row.optString("customer_mobile")}") }, onClick = { selectedCustomerId = row.optString("id"); customerMenuExpanded = false })
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { khataMenuExpanded = true }, enabled = !loading && availableKhataRows.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    val selected = availableKhataRows.firstOrNull { it.optString("id") == selectedKhataId }
                    Text(selected?.let { "Khata: ${it.optString("customer_name")} · ${it.optString("customer_mobile")}" } ?: "Select approved Khata account")
                }
                DropdownMenu(expanded = khataMenuExpanded, onDismissRequest = { khataMenuExpanded = false }) {
                    availableKhataRows.forEach { row ->
                        DropdownMenuItem(text = { Text("${row.optString("customer_name")} · ${row.optString("customer_mobile")}") }, onClick = { selectedKhataId = row.optString("id"); khataMenuExpanded = false })
                    }
                }
            }
            Button(onClick = { perform("admin-link-khata", JSONObject().put("customer_account_id", selectedCustomerId).put("khata_account_id", selectedKhataId), "Khata account successfully linked.") }, enabled = !loading && selectedCustomerId.isNotBlank() && selectedKhataId.isNotBlank()) { Text("Verify & link Khata") }
            if (availableKhataRows.isEmpty()) Text("No unlinked approved Khata account available for linking.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        item {
            Text("Khata account links · ${khataLinks.length()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Shopping account aur Khata alag permissions hain. Yahan existing approved/pending links ka status dikhaya jayega; is screen se automatic Khata approval nahi hota.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        items((0 until khataLinks.length()).mapNotNull { khataLinks.optJSONObject(it) }, key = { "khata-" + it.optString("id") }) { link ->
            val customer = link.optJSONObject("customer")
            val khata = link.optJSONObject("khata")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(customer?.optString("customer_name").orEmpty().ifBlank { "Customer" }, fontWeight = FontWeight.Bold)
                    Text("Shopping: ${customer?.optString("customer_mobile").orEmpty()} · Khata: ${khata?.optString("customer_mobile").orEmpty()}")
                    Text("Link status: ${link.optString("status")}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Text("Account activity history · ${auditLogs.length()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Admin actions ka audit record. PIN ya reset code kabhi history mein store nahi hota.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        items((0 until auditLogs.length()).mapNotNull { auditLogs.optJSONObject(it) }, key = { "audit-" + it.optString("id") }) { entry ->
            val customer = entry.optJSONObject("customer")
            val actionLabel = when (entry.optString("action")) {
                "pin_reset_issued" -> "PIN reset code issued"
                "pin_reset_rejected" -> "PIN reset request rejected"
                "session_revoked" -> "Customer device session revoked"
                "khata_link_created" -> "Khata account linked"
                else -> "Account action"
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(actionLabel, fontWeight = FontWeight.Bold)
                    Text(customer?.let { "${it.optString("customer_name")} · ${it.optString("customer_mobile")}" } ?: "Customer record unavailable", style = MaterialTheme.typography.bodySmall)
                    Text(entry.optString("created_at"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        if (auditLogs.length() == 0) item { Text("Abhi koi Admin account activity record nahi hai.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SummaryCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}
