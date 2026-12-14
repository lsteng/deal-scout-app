package com.example.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DealReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val dealId = intent.getStringExtra(DealReminderScheduler.EXTRA_DEAL_ID) ?: return
        val title = intent.getStringExtra(DealReminderScheduler.EXTRA_DEAL_TITLE) ?: "收藏優惠商品"
        val price = intent.getStringExtra(DealReminderScheduler.EXTRA_DEAL_PRICE).orEmpty()
        val store = intent.getStringExtra(DealReminderScheduler.EXTRA_DEAL_STORE).orEmpty()
        val dateRange = intent.getStringExtra(DealReminderScheduler.EXTRA_DEAL_DATE).orEmpty()

        DealReminderScheduler.showDealNotification(
            context = context,
            dealId = dealId,
            title = title,
            priceSummary = price,
            storeName = store,
            dateRangeText = dateRange,
        )
    }
}
