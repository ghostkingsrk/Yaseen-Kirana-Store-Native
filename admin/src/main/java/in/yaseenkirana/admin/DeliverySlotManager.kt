package com.yaseen.kirana.admin

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Composable
fun DeliverySlotManager(api: StoreApi, session: StoreSession, onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now(ZoneId.of("Asia/Kolkata")) }
    var enabled by remember { mutableStateOf(false) }
    var advanceDays by remember { mutableStateOf("7") }
    var orderType by remember { mutableStateOf("home_delivery") }
    var slotDate by remember { mutableStateOf(today.toString()) }
    var startTime by remember { mutableStateOf("09:00") }
    var endTime by remember { mutableStateOf("12:00") }
    var capacity by remember { mutableStateOf("5") }
    var slots by remember { mutableStateOf(emptyList<JSONObject>()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun loadSlots() {
        scope.launch {
            loading = true
            error = ""
            try {
                val result = withContext(Dispatchers.IO) {
                    val settings = api.adminTable("store_delivery_slot_settings", "id,enabled,advance_days", session, "&id=eq.1&limit=1")
                    val rows = api.adminTable("store_delivery_slots", "id,order_type,slot_date,start_time,end_time,capacity,is_active", session, "&slot_date=gte.$today&order=slot_date.asc,start_time.asc&limit=100")
                    Pair(settings, rows)
                }
                result.first.optJSONObject(0)?.let {
                    enabled = it.optBoolean("enabled", false)
                    advanceDays = it.optString("advance_days", "7")
                }
                slots = (0 until result.second.length()).mapNotNull { result.second.optJSONObject(it) }
            } catch (e: Exception) {
                error = e.message ?: "Time slots load nahi hue."
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(session.userId, session.accessToken) { loadSlots() }

    StorePremiumSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Delivery & Pickup Time Slots", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Customer checkout par available slot select karega. Capacity full hone par slot automatically unavailable ho jayega.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Enable time slot selection", fontWeight = FontWeight.SemiBold)
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }
            OutlinedTextField(value = advanceDays, onValueChange = { advanceDays = it.filter(Char::isDigit).take(2) }, modifier = Modifier.fillMaxWidth(), label = { Text("Advance booking days (1–30)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            Button(
                enabled = !saving && (advanceDays.toIntOrNull()?.let { it in 1..30 } == true),
                onClick = {
                    scope.launch {
                        saving = true
                        try {
                            val body = JSONObject().put("id", 1).put("enabled", enabled).put("advance_days", advanceDays.toInt()).put("updated_at", java.time.Instant.now().toString())
                            withContext(Dispatchers.IO) { api.adminUpsertById("store_delivery_slot_settings", body, session) }
                            onMessage("Time slot settings save ho gayi.")
                            loadSlots()
                        } catch (e: Exception) { onMessage(e.message ?: "Settings save nahi hui.") }
                        finally { saving = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (saving) "Saving…" else "Save Slot Settings") }

            HorizontalDivider()
            Text("Create Time Slot", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = orderType == "home_delivery", onClick = { orderType = "home_delivery" }, label = { Text("Home Delivery") })
                FilterChip(selected = orderType == "pickup", onClick = { orderType = "pickup" }, label = { Text("Store Pickup") })
            }
            OutlinedTextField(value = slotDate, onValueChange = { slotDate = it.take(10) }, modifier = Modifier.fillMaxWidth(), label = { Text("Slot date (YYYY-MM-DD)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = startTime, onValueChange = { startTime = it.take(5) }, modifier = Modifier.weight(1f), label = { Text("Start (HH:mm)") }, singleLine = true)
                OutlinedTextField(value = endTime, onValueChange = { endTime = it.take(5) }, modifier = Modifier.weight(1f), label = { Text("End (HH:mm)") }, singleLine = true)
            }
            OutlinedTextField(value = capacity, onValueChange = { capacity = it.filter(Char::isDigit).take(4) }, modifier = Modifier.fillMaxWidth(), label = { Text("Maximum orders in this slot (1–500)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            Button(
                enabled = !saving && validSlot(slotDate, startTime, endTime, capacity, today, advanceDays),
                onClick = {
                    scope.launch {
                        saving = true
                        try {
                            val body = JSONObject().put("order_type", orderType).put("slot_date", slotDate).put("start_time", startTime).put("end_time", endTime).put("capacity", capacity.toInt()).put("is_active", true).put("created_by", session.userId)
                            withContext(Dispatchers.IO) { api.adminInsert("store_delivery_slots", body, session) }
                            onMessage("Time slot add ho gaya.")
                            loadSlots()
                        } catch (e: Exception) { onMessage(e.message ?: "Time slot add nahi hua.") }
                        finally { saving = false }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("＋ Add Time Slot") }

            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Upcoming Slots", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { loadSlots() }, enabled = !loading) { Text("Refresh") }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotBlank()) {
                StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Slots load nahi hue", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        OutlinedButton(onClick = { loadSlots() }, enabled = !loading) { Text("Retry") }
                    }
                }
            }
            if (!loading && slots.isEmpty() && error.isBlank()) {
                StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("No upcoming slots", fontWeight = FontWeight.SemiBold)
                        Text("Customer booking ke liye naya delivery ya pickup slot add karein.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
            slots.forEach { slot ->
                StorePremiumSurface(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(if (slot.optString("order_type") == "pickup") "Store Pickup" else "Home Delivery", fontWeight = FontWeight.SemiBold)
                            Text("${slot.optString("slot_date")} • ${slot.optString("start_time").take(5)}–${slot.optString("end_time").take(5)}", style = MaterialTheme.typography.bodySmall)
                            Text("Capacity: ${slot.optInt("capacity")} • ${if (slot.optBoolean("is_active")) "Active" else "Inactive"}", style = MaterialTheme.typography.labelSmall, color = if (slot.optBoolean("is_active")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                        }
                        TextButton(enabled = !saving, onClick = {
                            scope.launch {
                                saving = true
                                try {
                                    val next = !slot.optBoolean("is_active")
                                    withContext(Dispatchers.IO) { api.adminPatch("store_delivery_slots", slot.optString("id"), JSONObject().put("is_active", next), session) }
                                    onMessage(if (next) "Slot activate ho gaya." else "Slot deactivate ho gaya.")
                                    loadSlots()
                                } catch (e: Exception) { onMessage(e.message ?: "Slot update nahi hua.") }
                                finally { saving = false }
                            }
                        }) { Text(if (slot.optBoolean("is_active")) "Deactivate" else "Activate") }
                    }
                }
            }
        }
    }
}

private fun validSlot(date: String, start: String, end: String, capacity: String, today: LocalDate, advanceDays: String): Boolean {
    return try {
        val d = LocalDate.parse(date)
        val from = LocalTime.parse(start)
        val to = LocalTime.parse(end)
        val days = advanceDays.toInt()
        d >= today && d <= today.plusDays(days.toLong()) && from < to && capacity.toInt() in 1..500 && days in 1..30
    } catch (_: Exception) { false }
}
