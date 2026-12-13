package com.phonebond

import android.os.Bundle
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Checkbox
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import com.phonebond.notification.NotificationCapturePolicy

class MainActivity : ComponentActivity() {
    private var notificationAccessEnabled by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshNotificationAccess()
        setContent {
            val colors = if (isSystemInDarkTheme()) {
                darkColorScheme()
            } else {
                lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Dashboard(
                        notificationAccessEnabled = notificationAccessEnabled,
                        onOpenNotificationAccess = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationAccess()
    }

    private fun refreshNotificationAccess() {
        val enabledListeners = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_NOTIFICATION_LISTENERS
        ).orEmpty()
        notificationAccessEnabled = enabledListeners.split(':')
            .any { component ->
                ComponentName.unflattenFromString(component)?.packageName == packageName
            }
    }
}

@androidx.compose.runtime.Composable
private fun Dashboard(
    notificationAccessEnabled: Boolean,
    onOpenNotificationAccess: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "PhoneBond",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Two phones. One connected experience.",
            style = MaterialTheme.typography.bodyLarge
        )

        StatusCard(
            title = "Notification access",
            status = if (notificationAccessEnabled) "Enabled" else "Not enabled",
            details = if (notificationAccessEnabled) {
                "Android grants PhoneBond access to notifications. Review app and category choices in Settings."
            } else {
                "No notification content is being captured. Enable access only after reviewing the privacy information."
            }
        )
        if (!notificationAccessEnabled) {
            Button(
                onClick = onOpenNotificationAccess,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open notification access settings")
            }
        }

        ApplicationSelection()

        StatusCard(
            title = "Device pairing",
            status = "Not available yet",
            details = "QR pairing and device authentication have not been implemented in this build."
        )
        StatusCard(
            title = "Synchronization",
            status = "Inactive",
            details = "No notifications are captured, stored, or transmitted by this build."
        )
        Text(
            text = "Privacy",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "PhoneBond does not request SMS or accessibility permissions. " +
                "This build requests notification access only from the Android settings screen.",
            style = MaterialTheme.typography.bodyMedium
        )
    }

    @androidx.compose.runtime.Composable
    private fun ApplicationSelection() {
        val context = LocalContext.current
        val policy = remember { NotificationCapturePolicy(context) }
        val initialSettings = remember { policy.read() }
        var selectedPackages by remember {
            mutableStateOf(initialSettings.selectedPackages)
        }
        var excludeSensitive by remember {
            mutableStateOf(initialSettings.excludeSensitive)
        }
        val applications = remember {
            runCatching {
                context.packageManager
                    .getInstalledApplications(PackageManager.GET_META_DATA)
                    .filter { it.enabled && it.packageName != context.packageName }
                    .sortedBy {
                        context.packageManager
                            .getApplicationLabel(it)
                            .toString()
                            .lowercase()
                    }
            }.getOrDefault(emptyList())
        }

        Text(
            text = "Notification applications",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "With no apps selected, no notifications are captured. Select only applications you explicitly authorize.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Checkbox(
                checked = excludeSensitive,
                onCheckedChange = {
                    excludeSensitive = it
                    policy.setExcludeSensitive(it)
                }
            )
            Text("Exclude OTP and banking notifications")
        }
        applications.take(100).forEach { application ->
            val label = runCatching {
                context.packageManager.getApplicationLabel(application).toString()
            }.getOrDefault(application.packageName)
            val checked = application.packageName in selectedPackages
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { enabled ->
                        selectedPackages = if (enabled) {
                            selectedPackages + application.packageName
                        } else {
                            selectedPackages - application.packageName
                        }
                        policy.setSelectedPackages(selectedPackages)
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, fontWeight = FontWeight.Medium)
                    Text(application.packageName, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun StatusCard(title: String, status: String, details: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(status, color = MaterialTheme.colorScheme.primary)
            }
            Text(details, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
