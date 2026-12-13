package com.phonebond

import android.os.Bundle
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.phonebond.database.EncryptedDatabaseProvider
import com.phonebond.database.NotificationRecordEntity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import com.phonebond.notification.NotificationCapturePolicy
import com.phonebond.core.model.NotificationCategory
import com.phonebond.backend.DeviceRegistrationRepository
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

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
    var showHistory by remember { mutableStateOf(false) }
    if (showHistory) {
        NotificationHistory(onBack = { showHistory = false })
        return
    }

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
        Button(onClick = { showHistory = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Notification history")
        }
        DeviceRegistrationCard()

        StatusCard(
            title = "Device pairing",
            status = "Not available yet",
            details = "QR pairing and device authentication have not been implemented in this build."
        )
        StatusCard(
            title = "Synchronization",
            status = "Inactive",
            details = "Notifications are stored locally in encrypted history. Device pairing and forwarding are not yet connected."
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

}

@androidx.compose.runtime.Composable
private fun DeviceRegistrationCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var registering by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Backend device registration", style = MaterialTheme.typography.titleMedium)
        Text(
            "Registration requires your Supabase URL and public anon key. It sends only the device ID and public keys.",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(
            enabled = !registering,
            onClick = {
                registering = true
                status = null
                scope.launch {
                    try {
                        status = DeviceRegistrationRepository(context).register()
                    } catch (failure: Exception) {
                        status = "Registration failed (${failure.javaClass.simpleName}). Check backend configuration and connection."
                    } finally {
                        registering = false
                    }
                }
            }
        ) {
            Text(if (registering) "Registering…" else "Register this device")
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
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
        var includedCategories by remember {
            mutableStateOf(initialSettings.includedCategories)
        }
        var categoryOverrides by remember {
            mutableStateOf(initialSettings.categoryOverrides)
        }
        val applications = remember {
            context.packageManager
                .getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { it.enabled && it.packageName != context.packageName }
                .sortedBy {
                    context.packageManager
                        .getApplicationLabel(it)
                        .toString()
                        .lowercase()
                }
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
        Text("Notification categories", style = MaterialTheme.typography.titleSmall)
        NotificationCategory.entries.forEach { category ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = category in includedCategories,
                    onCheckedChange = { enabled ->
                        includedCategories = if (enabled) {
                            includedCategories + category
                        } else {
                            includedCategories - category
                        }
                        policy.setIncludedCategories(includedCategories)
                    }
                )
                Text(category.displayName)
            }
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
                var categoryMenuOpen by remember(application.packageName) {
                    mutableStateOf(false)
                }
                androidx.compose.material3.Box {
                    TextButton(onClick = { categoryMenuOpen = true }) {
                        Text(
                            categoryOverrides[application.packageName]?.displayName
                                ?: "Other"
                        )
                    }
                    DropdownMenu(
                        expanded = categoryMenuOpen,
                        onDismissRequest = { categoryMenuOpen = false }
                    ) {
                        NotificationCategory.entries.forEach { category ->
                            DropdownMenuItem(
                                text = { Text(category.displayName) },
                                onClick = {
                                    categoryOverrides =
                                        categoryOverrides + (application.packageName to category)
                                    policy.setCategoryOverride(application.packageName, category)
                                    categoryMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }
        }
}

@androidx.compose.runtime.Composable
private fun NotificationHistory(onBack: () -> Unit) {
    val context = LocalContext.current
    var history by remember { mutableStateOf<List<NotificationRecordEntity>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                EncryptedDatabaseProvider(context).use { provider ->
                    provider.database.notificationRecords().getRecent(100)
                }
            }
        }
        result.onSuccess { history = it }
        result.onFailure { error = "Encrypted history is unavailable on this device." }
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = onBack) { Text("Back") }
        Text("Notification history", style = MaterialTheme.typography.headlineMedium)
        TextButton(
            onClick = {
                scope.launch {
                    val cleared = runCatching {
                        withContext(Dispatchers.IO) {
                            EncryptedDatabaseProvider(context).use { provider ->
                                provider.database.notificationRecords().clear()
                            }
                        }
                    }
                    cleared.onSuccess { history = emptyList() }
                    cleared.onFailure { error = "Could not clear encrypted history." }
                }
            },
            enabled = history.isNotEmpty()
        ) {
            Text("Clear all history")
        }
        if (loading) Text("Loading encrypted local history…")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!loading && error == null && history.isEmpty()) {
            Text("No notifications have been stored.")
        }
        history.forEach { record ->
            StatusCard(
                title = "${record.appName} · ${record.category}",
                status = if (record.isRemote) "Remote" else "This device",
                details = listOf(record.title, record.content)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
            )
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
