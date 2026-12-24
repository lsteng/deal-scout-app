package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.reminder.DealReminderScheduler
import com.example.ui.DealScoutApp
import com.example.ui.theme.DealScoutTheme
import com.example.viewmodel.DealViewModel
import com.example.viewmodel.DealViewModelFactory
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics

class MainActivity : ComponentActivity() {

    private var deepLinkDealId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        initFirebaseTelemetry()
        DealReminderScheduler.ensureNotificationChannel(this)
        deepLinkDealId = intent?.getStringExtra(DealReminderScheduler.EXTRA_DEAL_ID)

        setContent {
            DealScoutTheme {
                val vm: DealViewModel = viewModel(
                    factory = DealViewModelFactory(application),
                )
                DealScoutApp(
                    viewModel = vm,
                    initialDealId = deepLinkDealId,
                    onConsumeInitialDealId = { deepLinkDealId = null },
                )
            }
        }
    }

    @SuppressLint("HardwareIds")
    private fun initFirebaseTelemetry() {
        runCatching {
            val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
                ?.takeIf { it.isNotBlank() }
            val analytics = FirebaseAnalytics.getInstance(this)
            val crashlytics = FirebaseCrashlytics.getInstance()
            if (androidId != null) {
                analytics.setUserId(androidId)
                crashlytics.setUserId(androidId)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(DealReminderScheduler.EXTRA_DEAL_ID)?.let { dealId ->
            deepLinkDealId = dealId
        }
    }
}
