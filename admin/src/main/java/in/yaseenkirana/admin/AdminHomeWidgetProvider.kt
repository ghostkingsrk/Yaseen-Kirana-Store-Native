package com.yaseen.kirana.admin

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class AdminHomeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.admin_home_widget)
            views.setOnClickPendingIntent(R.id.widget_orders, openSection(context, "Orders", id, 1))
            views.setOnClickPendingIntent(R.id.widget_counter, openSection(context, "Counter", id, 2))
            views.setOnClickPendingIntent(R.id.widget_inventory, openSection(context, "Inventory", id, 3))
            views.setOnClickPendingIntent(R.id.widget_khata, openSection(context, "Khata Management", id, 4))
            views.setOnClickPendingIntent(R.id.widget_upi, openSection(context, "Counter", id, 6))
            views.setOnClickPendingIntent(R.id.widget_barcode, openSection(context, "Counter", id, 10))
            views.setOnClickPendingIntent(R.id.widget_products, openSection(context, "Products", id, 11))
            views.setOnClickPendingIntent(R.id.widget_supplier, openSection(context, "Supplier Khata", id, 7))
            views.setOnClickPendingIntent(R.id.widget_cashbook, openSection(context, "Cashbook", id, 8))
            views.setOnClickPendingIntent(R.id.widget_reports, openSection(context, "Reports", id, 9))
            views.setOnClickPendingIntent(R.id.widget_open_app, openSection(context, "Dashboard", id, 5))
            manager.updateAppWidget(id, views)
        }
    }

    private fun openSection(context: Context, tab: String, widgetId: Int, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("admin_widget_tab", tab)
        }
        return PendingIntent.getActivity(
            context, widgetId * 10 + requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, AdminHomeWidgetProvider::class.java))
            if (ids.isNotEmpty()) AdminHomeWidgetProvider().onUpdate(context, manager, ids)
        }
    }
}