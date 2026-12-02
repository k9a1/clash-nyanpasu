package org.nyanpasu.android

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.nyanpasu.android.ui.NyanpasuTheme
import org.nyanpasu.android.vpn.NyanpasuVpnService
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NyanpasuTheme { NyanpasuApp() } }
    }
}

private data class AppDestination(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val destinations = listOf(
    AppDestination("Home", Icons.Default.Home),
    AppDestination("Profiles", Icons.Default.AccountTree),
    AppDestination("Traffic", Icons.Default.Analytics),
    AppDestination("Settings", Icons.Default.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NyanpasuApp() {
    var selectedTab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ProfileStore(context) }
    val profiles = remember { mutableStateListOf<ProfileEntry>().apply { addAll(store.all()) } }
    var activeId by remember { mutableStateOf(store.activeId()) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var pendingConnectProfile by remember { mutableStateOf<String?>(null) }

    fun reload() {
        profiles.clear()
        profiles.addAll(store.all())
        activeId = store.activeId()
    }

    fun startVpn(profilePath: String) {
        val intent = Intent(context, NyanpasuVpnService::class.java)
            .setAction(NyanpasuVpnService.ACTION_START)
            .putExtra(NyanpasuVpnService.EXTRA_PROFILE_PATH, profilePath)
        ContextCompat.startForegroundService(context, intent)
        connected = true
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) pendingConnectProfile?.let(::startVpn)
        pendingConnectProfile = null
    }

    val profilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { withContext(Dispatchers.IO) { store.importLocal(context, uri) } }
                .onSuccess { reload(); operationError = null }
                .onFailure { operationError = it.message ?: "Profile import failed" }
            busy = false
        }
    }

    val activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Clash Nyanpasu") }) },
        bottomBar = {
            NavigationBar {
                destinations.forEachIndexed { index, destination ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) }
                    )
                }
            }
        }
    ) { padding ->
        Surface(Modifier.fillMaxSize().padding(padding)) {
            when (selectedTab) {
                0 -> HomeScreen(
                    profile = activeProfile,
                    connected = connected,
                    onConnect = { profile ->
                        pendingConnectProfile = profile.path
                        val prepare = VpnService.prepare(context)
                        if (prepare == null) startVpn(profile.path) else vpnPermission.launch(prepare)
                    },
                    onDisconnect = {
                        context.startService(Intent(context, NyanpasuVpnService::class.java).setAction(NyanpasuVpnService.ACTION_STOP))
                        connected = false
                    },
                    onProfiles = { selectedTab = 1 }
                )
                1 -> ProfilesScreen(
                    profiles = profiles,
                    activeId = activeId,
                    busy = busy,
                    error = operationError,
                    onImport = { profilePicker.launch(arrayOf("application/yaml", "text/yaml", "text/plain", "*/*")) },
                    onAddSubscription = { name, url ->
                        scope.launch {
                            busy = true
                            runCatching { withContext(Dispatchers.IO) { store.addSubscription(name, url) } }
                                .onSuccess { reload(); operationError = null }
                                .onFailure { operationError = it.message ?: "Subscription download failed" }
                            busy = false
                        }
                    },
                    onRefresh = { entry ->
                        scope.launch {
                            busy = true
                            runCatching { withContext(Dispatchers.IO) { store.refresh(entry) } }
                                .onSuccess { reload(); operationError = null }
                                .onFailure { operationError = it.message ?: "Subscription update failed" }
                            busy = false
                        }
                    },
                    onSelect = { store.setActive(it); reload() },
                    onDelete = { store.delete(it); reload() },
                    onClearError = { operationError = null }
                )
                2 -> TrafficScreen()
                else -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun HomeScreen(
    profile: ProfileEntry?,
    connected: Boolean,
    onConnect: (ProfileEntry) -> Unit,
    onDisconnect: () -> Unit,
    onProfiles: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("Overview", style = MaterialTheme.typography.headlineMedium)
            Text("Your proxy workspace", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (connected) "VPN service requested" else "VPN is disconnected", style = MaterialTheme.typography.titleLarge)
                    Text(profile?.name ?: "No profile selected")
                    if (connected) Button(onClick = onDisconnect) { Text("Disconnect") }
                    else Button(onClick = { profile?.let(onConnect) }, enabled = profile != null) { Text("Connect") }
                    if (profile == null) OutlinedButton(onClick = onProfiles) { Text("Add profile or subscription") }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetricCard("Download", "—", Modifier.weight(1f))
                MetricCard("Upload", "—", Modifier.weight(1f))
            }
        }
        item {
            Text("Live traffic counters and connection state are not wired yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ProfilesScreen(
    profiles: List<ProfileEntry>,
    activeId: String?,
    busy: Boolean,
    error: String?,
    onImport: () -> Unit,
    onAddSubscription: (String, String) -> Unit,
    onRefresh: (ProfileEntry) -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearError: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var subscriptionName by remember { mutableStateOf("") }
    var subscriptionUrl by remember { mutableStateOf("") }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add subscription") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = subscriptionName, onValueChange = { subscriptionName = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = subscriptionUrl, onValueChange = { subscriptionUrl = it }, label = { Text("Subscription URL") }, placeholder = { Text("https://example.com/subscribe?...") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Text("The URL is downloaded directly and stored in app-private storage. Use a trusted provider link.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = subscriptionUrl.startsWith("https://") || subscriptionUrl.startsWith("http://"), onClick = {
                    onAddSubscription(subscriptionName.ifBlank { "Subscription" }, subscriptionUrl.trim())
                    subscriptionName = ""; subscriptionUrl = ""; showAddDialog = false
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Profiles & subscriptions", style = MaterialTheme.typography.headlineMedium)
            Text("Import a local YAML file or download a Mihomo configuration from a subscription URL.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onImport, enabled = !busy) {
                    Icon(Icons.Default.Add, contentDescription = null); Text(" Import YAML")
                }
                OutlinedButton(onClick = { showAddDialog = true }, enabled = !busy) {
                    Icon(Icons.Default.Add, contentDescription = null); Text(" Subscription")
                }
            }
        }
        if (busy) item { Text("Working…", color = MaterialTheme.colorScheme.primary) }
        if (error != null) item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(error, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = onClearError) { Text("OK") }
                }
            }
        }
        if (profiles.isEmpty()) item {
            Card { Column(Modifier.padding(16.dp)) { Text("No profiles yet"); Text("Add a subscription URL or import a YAML file.", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        }
        items(profiles, key = { it.id }) { profile ->
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium)
                            Text(if (profile.sourceUrl != null) "Subscription" else "Local YAML", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (profile.id == activeId) Text("ACTIVE", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (profile.id != activeId) OutlinedButton(onClick = { onSelect(profile.id) }) { Text("Use") }
                        if (profile.sourceUrl != null) OutlinedButton(onClick = { onRefresh(profile) }, enabled = !busy) {
                            Icon(Icons.Default.Refresh, contentDescription = null); Text(" Update")
                        }
                        TextButton(onClick = { onDelete(profile.id) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrafficScreen() {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Traffic", style = MaterialTheme.typography.headlineMedium)
        Text("Live traffic, active connections and per-app statistics are not connected to Mihomo yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("vpn_settings", android.content.Context.MODE_PRIVATE) }
    var dns by remember { mutableStateOf(prefs.getString("dns", "1.1.1.1") ?: "1.1.1.1") }
    var mtu by remember { mutableStateOf(prefs.getInt("mtu", 1500).toFloat()) }
    var ipv6 by remember { mutableStateOf(prefs.getBoolean("ipv6", true)) }
    var allowBypass by remember { mutableStateOf(prefs.getBoolean("allowBypass", false)) }

    LazyColumn(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
            Text("VPN tunnel configuration", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("DNS server", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = dns, onValueChange = {
                    dns = it
                    prefs.edit().putString("dns", it).apply()
                }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("1.1.1.1") })
                Text("IPv4 DNS resolver used by the VPN interface.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TUN MTU: ${mtu.toInt()}", style = MaterialTheme.typography.titleMedium)
                Slider(value = mtu, onValueChange = {
                    mtu = it
                    prefs.edit().putInt("mtu", it.toInt()).apply()
                }, valueRange = 1280f..9000f, steps = 71)
            }
        }
        item {
            SettingSwitch("IPv6 routing", "Create IPv6 TUN address and default route.", ipv6) {
                ipv6 = it; prefs.edit().putBoolean("ipv6", it).apply()
            }
        }
        item {
            SettingSwitch("Allow bypass", "Allow apps to bypass the VPN when Android app routing is added.", allowBypass) {
                allowBypass = it; prefs.edit().putBoolean("allowBypass", it).apply()
            }
        }
        item {
            Text("Changes apply to the next VPN connection. DNS and MTU are used by the current TUN setup. App-level routing and bypass controls are not implemented yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
