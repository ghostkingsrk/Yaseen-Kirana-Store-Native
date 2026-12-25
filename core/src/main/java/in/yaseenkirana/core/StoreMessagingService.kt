package com.yaseen.kirana.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class StoreMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (!packageName.endsWith(".admin")) {
            val prefs = getSharedPreferences("yaseen_customer", Context.MODE_PRIVATE)
            // A customer token is linked only after the device has a valid order-access proof.
            // Keep rotated tokens pending until that proof is available.
            prefs.edit().putString("pending_fcm_token", token).apply()
            val mobile = prefs.getString("mobile", null)?.filter(Char::isDigit)
            val orderId = prefs.getString("last_order_id", null)
            val accessKey = prefs.getString("order_access_key", null)
            val khataPrefs = runCatching {
                val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                EncryptedSharedPreferences.create(this, "customer_khata_session", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
            }.getOrNull()
            val khataSession = khataPrefs?.getString("session_token", null)
            val khataMobile = khataPrefs?.getString("customer_mobile", null)?.filter(Char::isDigit)
            if (!khataSession.isNullOrBlank() && !khataMobile.isNullOrBlank()) {
                Thread {
                    runCatching {
                        StoreApi().registerFcmToken(token, role = "customer", customerMobile = khataMobile,
                            khataSessionToken = khataSession)
                    }.onSuccess {
                        prefs.edit().putString("registered_fcm_token", token)
                            .putLong("fcm_registered_at", System.currentTimeMillis())
                            .remove("pending_fcm_token").apply()
                    }
                }.start()
            } else if (!mobile.isNullOrBlank() && !orderId.isNullOrBlank() && !accessKey.isNullOrBlank()) {
                Thread {
                    runCatching {
                        StoreApi().registerFcmToken(token, role = "customer", customerMobile = mobile,
                            orderId = orderId, accessKey = accessKey)
                    }.onSuccess {
                        prefs.edit().putString("registered_fcm_token", token)
                            .putLong("fcm_registered_at", System.currentTimeMillis())
                            .remove("pending_fcm_token").apply()
                    }
                }.start()
            }
        } else {
            getSharedPreferences("store_fcm", Context.MODE_PRIVATE).edit().putString("pending_token", token).apply()
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title ?: message.data["title"] ?: "Yaseen Kirana Store"
        val body = message.notification?.body ?: message.data["body"] ?: "Aapke order ka update aaya hai."
        val orderId = message.data["order_id"].orEmpty()
        showNotification(title, body, message.data)
    }

    private fun showNotification(title: String, body: String, data: Map<String, String>) {
        val channelId = "yaseen_orders"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Order updates", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Yaseen Kirana Store order notifications"
                enableVibration(true)
            })
        }
        val isAdmin = packageName.endsWith(".admin")
        val activityClass = if (isAdmin) "com.yaseen.kirana.admin.MainActivity" else "com.yaseen.kirana.customer.MainActivity"
        val targetUrl = data["url"].orEmpty()
        val targetUri = runCatching { Uri.parse(targetUrl) }.getOrDefault(Uri.EMPTY)
        val orderId = data["order_id"].orEmpty().ifBlank { targetUri.getQueryParameter("order").orEmpty() }
        val feedbackId = data["feedback_id"].orEmpty().ifBlank { targetUri.getQueryParameter("feedback").orEmpty() }
        val productId = data["product_id"].orEmpty().ifBlank { targetUri.getQueryParameter("product").orEmpty() }
        val intent = Intent().setClassName(this, activityClass).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (orderId.isNotBlank()) putExtra("order_id", orderId)
            if (feedbackId.isNotBlank()) putExtra("feedback_id", feedbackId)
            if (productId.isNotBlank()) putExtra("product_id", productId)
            if (!isAdmin && targetUri.getQueryParameter("open") == "khata") putExtra("open_khata", true)
            putExtra("notification_title", title)
            putExtra("notification_body", body)
            if (targetUrl.isNotBlank()) putExtra("notification_url", targetUrl)
        }
        val notificationKey = feedbackId.ifBlank { orderId }.ifBlank { productId }.ifBlank { targetUrl }.ifBlank { title + body }
        val notificationId = notificationKey.hashCode()
        val pending = PendingIntent.getActivity(this, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(notificationId, notification) }
    }
}
