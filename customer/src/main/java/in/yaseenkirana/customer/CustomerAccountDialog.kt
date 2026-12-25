package com.yaseen.kirana.customer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.yaseen.kirana.core.StoreApi

@Composable
internal fun CustomerAccountDialog(
    api: StoreApi,
    initialMode: String = "login",
    onDismiss: () -> Unit,
    onAuthenticated: (String, String, String) -> Unit,
) {
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var name by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var resetCode by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val title = when (mode) {
        "register" -> "Create shopping account"
        "recover" -> "Forgot PIN?"
        "setpin" -> "Set new PIN"
        else -> "Customer login"
    }
    val description = when (mode) {
        "register" -> "Website aur Customer APK par ek hi account use karein."
        "recover" -> "Request Admin ko bhejein. Dukaan par identity verify hone ke baad reset code milega."
        "setpin" -> "Admin se mila one-time reset code enter karein."
        else -> "Mobile number aur 6-digit PIN se login karein."
    }

    fun submit() {
        if (busy) return
        val cleanMobile = mobile.filter(Char::isDigit)
        if (cleanMobile.length != 10) {
            message = "10-digit mobile number enter karein."
            return
        }
        if (mode == "register" || mode == "setpin" || mode == "login") {
            if (!Regex("^[0-9]{6}$").matches(pin)) {
                message = "PIN exactly 6 digits ka hona chahiye."
                return
            }
        }
        if ((mode == "register" || mode == "setpin") && pin != confirmPin) {
            message = "Dono PIN match nahi kar rahe."
            return
        }
        if (mode == "register" && name.trim().length !in 2..120) {
            message = "Naam 2 se 120 characters ka hona chahiye."
            return
        }
        if (mode == "setpin" && !Regex("^[0-9]{12}$").matches(resetCode)) {
            message = "Admin ka 12-digit reset code enter karein."
            return
        }

        busy = true
        message = ""
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when (mode) {
                        "register" -> api.customerAccount(
                            "register",
                            JSONObject()
                                .put("customer_name", name.trim())
                                .put("customer_mobile", cleanMobile)
                                .put("pin", pin)
                                .put("platform", "android")
                                .put("device_label", "Customer Android")
                        )
                        "recover" -> api.customerAccount(
                            "request-pin-reset",
                            JSONObject().put("customer_mobile", cleanMobile).put("channel", "customer_app")
                        )
                        "setpin" -> api.customerAccount(
                            "complete-pin-reset",
                            JSONObject().put("customer_mobile", cleanMobile).put("reset_code", resetCode).put("new_pin", pin)
                        )
                        else -> api.customerAccount(
                            "login",
                            JSONObject()
                                .put("customer_mobile", cleanMobile)
                                .put("pin", pin)
                                .put("platform", "android")
                                .put("device_label", "Customer Android")
                        )
                    }
                }
                if (!result.optBoolean("ok")) {
                    if (mode == "register" && result.optString("code") == "ACCOUNT_EXISTS") {
                        mode = "login"
                        pin = ""
                        confirmPin = ""
                        message = "Is mobile ka account pehle se hai. Login karein."
                    } else {
                        message = result.optString("error", result.optString("message", "Request complete nahi hui."))
                    }
                } else when (mode) {
                    "register", "login" -> {
                        val token = result.optString("session_token")
                        val customerName = result.optString("customer_name")
                        val customerMobile = result.optString("customer_mobile")
                        if (token.length < 40 || result.optString("customer_id").isBlank()) {
                            message = "Secure account session response incomplete hai."
                        } else {
                            onAuthenticated(token, customerName, customerMobile)
                        }
                    }
                    "recover" -> {
                        mode = "setpin"
                        message = "Agar account maujood hai to request Admin ko bhej di gayi hai. Verification ke baad Admin se code lein."
                    }
                    "setpin" -> {
                        mode = "login"
                        pin = ""
                        confirmPin = ""
                        resetCode = ""
                        message = "PIN update ho gaya. Ab naye PIN se login karein."
                    }
                }
            } catch (e: Exception) {
                message = e.message ?: "Customer account service abhi available nahi hai."
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (mode == "register") {
                    OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Full name") }, singleLine = true)
                }
                OutlinedTextField(
                    mobile, { mobile = it.filter(Char::isDigit).take(10) }, Modifier.fillMaxWidth(),
                    label = { Text("Mobile number") }, supportingText = { Text("${mobile.length}/10 digits") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true
                )
                if (mode == "setpin") {
                    OutlinedTextField(resetCode, { resetCode = it.filter(Char::isDigit).take(12) }, Modifier.fillMaxWidth(), label = { Text("Admin one-time reset code") }, supportingText = { Text("${resetCode.length}/12 digits") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
                if (mode != "recover") {
                    OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text(if (mode == "setpin") "New 6-digit PIN" else "6-digit PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
                if (mode == "register" || mode == "setpin") {
                    OutlinedTextField(confirmPin, { confirmPin = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text("Confirm 6-digit PIN") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
                if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall, color = if (message.contains("ho gaya") || message.contains("bhej di gayi")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = ::submit, enabled = !busy) {
                Text(if (busy) "Please wait..." else when (mode) {
                    "register" -> "Create account"
                    "recover" -> "Send reset request"
                    "setpin" -> "Set new PIN"
                    else -> "Login & continue"
                })
            }
        },
        dismissButton = {
            Column {
                when (mode) {
                    "login" -> {
                        TextButton(onClick = { mode = "register"; message = "" }, enabled = !busy) { Text("Create account") }
                        TextButton(onClick = { mode = "recover"; message = "" }, enabled = !busy) { Text("Forgot PIN?") }
                    }
                    "register" -> TextButton(onClick = { mode = "login"; message = "" }, enabled = !busy) { Text("Already registered? Login") }
                    "recover" -> TextButton(onClick = { mode = "login"; message = "" }, enabled = !busy) { Text("Back to login") }
                    else -> TextButton(onClick = { mode = "login"; message = "" }, enabled = !busy) { Text("Back to login") }
                }
                TextButton(onClick = onDismiss, enabled = !busy) { Text("Close") }
            }
        }
    )
}
