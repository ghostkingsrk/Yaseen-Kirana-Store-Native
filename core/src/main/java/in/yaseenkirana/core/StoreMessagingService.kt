package com.yaseen.kirana.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class StoreMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)

        if (packageName.endsWith(".admin")) {
            // The admin token must be registered with a valid Supabase admin session.
            // Keep it pending; AdminScreen retries registration after login and while active.
            getSharedPreferences("store_fcm", Context.MODE_PRIVATE)
                .edit().putString("pending_token", token).apply()
            return
        }

        val prefs = getSharedPreferences("yaseen_customer", Context.MODE_PRIVATE)
        // Save first so a temporary network failure never loses the rotated token.
        prefs.edit().putString("pending_fcm_token", token).apply()

        val mobile = prefs.getString("mobile", null)?.filter(Char::isDigit)
        // These are the canonical keys used by the current Native main customer checkout.
        val orderId = prefs.getString("notification_order_id", null)
        val accessKey = prefs.getString("order_access_key", null)
        if (mobile.isNullOrBlank() || mobile.length < 10 ||
            orderId.isNullOrBlank() || accessKey.isNullOrBlank()) return

        Thread {
            runCatching {
                StoreApi().registerFcmToken(
                    token,
                    role = "customer",
                    customerMobile = mobile,
                    orderId = orderId,
                    accessKey = accessKey
                )
            }.onSuccess {
                prefs.edit()
                    .putString("registered_fcm_token", token)
                    .putLong("fcm_registered_at", System.currentTimeMillis())
                    .remove("pending_fcm_token")
                    .apply()
            }
            // On failure the pending token remains and the next app resume/order
            // registration attempt can retry without losing the device token.
        }.start()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title ?: message.data["title"] ?: "Yaseen Kirana Store"
        val body = message.notification?.body ?: message.data["body"] ?: "Aapke order ka update aaya hai."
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
        val intent = Intent().setClassName(this, activityClass).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data["order_id"]?.let { putExtra("order_id", it) }
            data["url"]?.let { putExtra("notification_url", it) }
        }
        val notificationId = (data["order_id"] ?: title).hashCode()
        val pending = PendingIntent.getActivity(
            this, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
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
