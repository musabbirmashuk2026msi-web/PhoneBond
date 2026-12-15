package com.phonebond

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import kotlinx.coroutines.launch
import com.phonebond.notification.NotificationCapturePolicy
import com.phonebond.core.model.NotificationCategory
import com.phonebond.backend.DeviceRegistrationRepository
import com.phonebond.backend.DeviceRegistrationFailure
import com.phonebond.backend.PairingRepository
import com.phonebond.backend.PairingRole
import com.phonebond.backend.PendingPairing
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment

class MainActivity : ComponentActivity() {
    private var notificationAccessEnabled by mutableStateOf(false)
    private var notificationDisplayAllowed by mutableStateOf(false)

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
                        notificationDisplayAllowed = notificationDisplayAllowed,
                        onOpenNotificationAccess = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onRequestNotificationPermission = {
                            requestNotificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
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
            "enabled_notification_listeners"
        ).orEmpty()
        notificationAccessEnabled = enabledListeners.split(':')
            .any { component ->
                ComponentName.unflattenFromString(component)?.packageName == packageName
            }
        notificationDisplayAllowed = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            notificationDisplayAllowed = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
}

@androidx.compose.runtime.Composable
private fun Dashboard(
    notificationAccessEnabled: Boolean,
    notificationDisplayAllowed: Boolean,
    onOpenNotificationAccess: () -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    var showHistory by remember { mutableStateOf(false) }
    var showPairing by remember { mutableStateOf(false) }
    if (showHistory) {
        NotificationHistory(onBack = { showHistory = false })
        return
    }
    if (showPairing) {
        PairingScreen(onBack = { showPairing = false })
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
        StatusCard(
            title = "Remote notification display",
            status = if (notificationDisplayAllowed) "Allowed" else "Not allowed",
            details = if (notificationDisplayAllowed) {
                "PhoneBond can show notifications received from a paired device."
            } else {
                "Local encrypted history still works, but remote notifications will not appear until Android notification permission is granted."
            }
        )
        if (!notificationDisplayAllowed && android.os.Build.VERSION.SDK_INT >= 33) {
            Button(onClick = onRequestNotificationPermission, modifier = Modifier.fillMaxWidth()) {
                Text("Allow PhoneBond notifications")
            }
        }

        ApplicationSelection()
        Button(onClick = { showHistory = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Notification history")
        }
        Button(onClick = { showPairing = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Pair and manage devices")
        }
        DeviceRegistrationCard()

        StatusCard(
            title = "Device pairing",
            status = "Manage in pairing",
            details = "Create or scan a time-limited QR offer, compare the safety number, and confirm on both devices."
        )
        StatusCard(
            title = "Synchronization",
            status = "Ready when paired",
            details = "Captured notifications are encrypted for each confirmed peer and queued locally. Delivery requires the configured Supabase relay and network access."
        )
        Text(
            text = "Privacy",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "PhoneBond does not request SMS or accessibility permissions. Notification access is enabled in Android settings; camera permission is used only for QR scanning, and notification permission only for remote display.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@androidx.compose.runtime.Composable
private fun PairingScreen(onBack: () -> Unit) {
        val context = LocalContext.current
        val repository = remember { PairingRepository(context) }
        val scope = rememberCoroutineScope()
        var pending by remember { mutableStateOf<PendingPairing?>(null) }
        var devices by remember { mutableStateOf(emptyList<com.phonebond.database.PairedDeviceEntity>()) }
        var status by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        var safetyVerified by remember { mutableStateOf(false) }
        var revokeTarget by remember { mutableStateOf<com.phonebond.database.PairedDeviceEntity?>(null) }

        val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
            val contents = result.contents ?: return@rememberLauncherForActivityResult
            busy = true
            status = null
            scope.launch {
                try {
                    pending = repository.claimOffer(contents)
                    status = "Offer claimed. Compare the safety number on both devices."
                    safetyVerified = false
                } catch (failure: Exception) {
                    status = "Could not claim that pairing offer (${failure.javaClass.simpleName})."
                } finally {
                    busy = false
                }
            }
        }

        LaunchedEffect(Unit) {
            try {
                pending = repository.getPending()
                devices = repository.listPairedDevices()
            } catch (_: Exception) {
                status = "Could not load local pairing state."
            }
        }
        val qrBitmap = remember(pending?.offer) {
            pending?.takeIf { it.role == PairingRole.INITIATOR }?.let {
                createPairingQr(it.offer)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onClick = onBack) { Text("Back") }
            Text("Pair and manage devices", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Pair only with someone who can compare the same safety number in person. The QR contains a short-lived, single-use secret.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Register this phone on the dashboard before pairing. The backend must be configured and reachable.",
                style = MaterialTheme.typography.bodySmall
            )
            if (pending == null) {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        status = null
                        scope.launch {
                            try {
                                pending = repository.createOffer()
                                status = "Show this QR code to the other PhoneBond device."
                            } catch (failure: Exception) {
                                status = "Could not create pairing offer (${failure.javaClass.simpleName}). Check backend configuration."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "Working…" else "Create pairing QR")
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        scanner.launch(
                            ScanOptions()
                                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt("Scan a PhoneBond pairing QR")
                                .setBeepEnabled(false)
                                .setOrientationLocked(false)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Scan pairing QR")
                }
            }

            pending?.let { active ->
                Text(
                    if (active.role == PairingRole.INITIATOR) "Pairing offer" else "Pairing request",
                    style = MaterialTheme.typography.titleLarge
                )
                if (active.role == PairingRole.INITIATOR && qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Time-limited PhoneBond pairing QR code",
                        modifier = Modifier
                            .size(260.dp)
                            .align(Alignment.CenterHorizontally)
                    )
                    Text(
                        "Expires ${java.time.Instant.ofEpochMilli(active.expiresAtEpochMs)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (active.peerDeviceId == null) {
                    Text("Waiting for the peer to scan this offer.")
                }
                active.safetyNumber?.let { number ->
                    StatusCard(
                        title = "Safety number",
                        status = "Compare on both devices",
                        details = number
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = safetyVerified,
                            onCheckedChange = { safetyVerified = it }
                        )
                        Text("The safety number matches on both devices")
                    }
                    Button(
                        enabled = safetyVerified && !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val progress = repository.confirmSafetyNumber()
                                    pending = repository.getPending()
                                    status = if (progress.status == "confirmed") {
                                        "Pairing confirmed and saved on this device."
                                    } else {
                                        "Confirmation recorded. Waiting for the other device."
                                    }
                                    if (pending == null) devices = repository.listPairedDevices()
                                    safetyVerified = false
                                } catch (failure: Exception) {
                                    status = "Could not confirm pairing (${failure.javaClass.simpleName})."
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Confirm safety number")
                    }
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val progress = repository.refreshPending()
                                pending = repository.getPending()
                                if (pending == null) devices = repository.listPairedDevices()
                                status = if (progress.status == "confirmed") {
                                    "Pairing confirmed and saved on this device."
                                } else {
                                    "Pairing status: ${progress.status}."
                                }
                            } catch (failure: Exception) {
                                status = "Could not refresh pairing status (${failure.javaClass.simpleName})."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Refresh pairing status")
                }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                repository.cancelPending()
                                pending = null
                                status = "Pairing cancelled."
                            } catch (failure: Exception) {
                                status = "Could not cancel pairing (${failure.javaClass.simpleName})."
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("Cancel pairing")
                }
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

            Text("Paired devices", style = MaterialTheme.typography.titleLarge)
            if (devices.isEmpty()) Text("No confirmed devices are saved on this phone.")
            devices.forEach { device ->
                StatusCard(
                    title = device.displayName,
                    status = "Paired",
                    details = "ID ${device.deviceId}\nSafety number ${device.safetyNumber}"
                )
                OutlinedButton(onClick = { revokeTarget = device }) {
                    Text("Unpair ${device.displayName}")
                }
            }
        }

        revokeTarget?.let { device ->
            AlertDialog(
                onDismissRequest = { revokeTarget = null },
                title = { Text("Unpair device?") },
                text = { Text("This revokes relay access and removes this device from local pairing records.") },
                confirmButton = {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            revokeTarget = null
                            busy = true
                            scope.launch {
                                try {
                                    repository.revokePeer(device.deviceId)
                                    devices = repository.listPairedDevices()
                                    status = "Device unpaired."
                                } catch (failure: Exception) {
                                    status = "Could not unpair device (${failure.javaClass.simpleName})."
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    ) { Text("Unpair") }
                },
                dismissButton = {
                    TextButton(onClick = { revokeTarget = null }) { Text("Keep paired") }
                }
            )
        }
    }

private fun createPairingQr(value: String): Bitmap = QRCodeWriter()
    .encode(value, BarcodeFormat.QR_CODE, 720, 720)
    .let { matrix ->
        Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val pixels = IntArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
            }
            bitmap.setPixels(pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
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
                    } catch (failure: DeviceRegistrationFailure) {
                        status = failure.message
                    } catch (_: java.io.IOException) {
                        status = "Could not reach Supabase. Check your internet connection and try again."
                    } catch (failure: Exception) {
                        status = "Registration could not complete because of a local app or device error. Check available storage and try again."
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
        var retentionDays by remember { mutableStateOf(policy.retentionDays()) }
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
        Text("Local history retention", style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(7, 30, 90).forEach { days ->
                TextButton(
                    onClick = {
                        retentionDays = days
                        policy.setRetentionDays(days)
                    }
                ) {
                    Text(
                        "${days}d",
                        fontWeight = if (retentionDays == days) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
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
                Box {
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
            TextButton(
                onClick = {
                    scope.launch {
                        val deleted = runCatching {
                            withContext(Dispatchers.IO) {
                                EncryptedDatabaseProvider(context).use { provider ->
                                    provider.database.notificationRecords().delete(record.messageId)
                                }
                            }
                        }
                        deleted.onSuccess {
                            history = history.filterNot { it.messageId == record.messageId }
                        }
                        deleted.onFailure { error = "Could not delete that history record." }
                    }
                }
            ) {
                Text("Delete")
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
