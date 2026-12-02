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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    var importedProfilePath by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var connected by remember { mutableStateOf(false) }
    var pendingConnectProfile by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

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
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            pendingConnectProfile?.let(::startVpn)
        }
        pendingConnectProfile = null
    }

    val profilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val directory = File(context.filesDir, "profiles").apply { mkdirs() }
                        val safeName = (uri.lastPathSegment ?: "profile.yaml")
                            .substringAfterLast('/')
                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                            .ifBlank { "profile.yaml" }
                        val target = File(directory, safeName)
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Unable to open selected file")
                        target.absolutePath
                    }
                }.onSuccess {
                    importedProfilePath = it
                    importError = null
                }.onFailure {
                    importError = it.message ?: "Profile import failed"
                }
            }
        }
    }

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
                    profilePath = importedProfilePath,
                    connected = connected,
                    onConnect = { path ->
                        pendingConnectProfile = path
                        val prepare = VpnService.prepare(context)
                        if (prepare == null) startVpn(path) else vpnPermission.launch(prepare)
                    },
                    onDisconnect = {
                        context.startService(
                            Intent(context, NyanpasuVpnService::class.java)
                                .setAction(NyanpasuVpnService.ACTION_STOP)
                        )
                        connected = false
                    }
                )
                1 -> ProfilesScreen(
                    importedProfilePath = importedProfilePath,
                    importError = importError,
                    onImport = {
                        profilePicker.launch(arrayOf("application/yaml", "text/yaml", "text/plain", "*/*"))
                    }
                )
                2 -> PlaceholderScreen("Traffic", "Live traffic and connection inspection will be added next.")
                else -> PlaceholderScreen("Settings", "VPN mode, DNS, routing and core settings will live here.")
            }
        }
    }
}

@Composable
private fun HomeScreen(
    profilePath: String?,
    connected: Boolean,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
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
                    Text(if (connected) "VPN is starting / connected" else "VPN is disconnected",
                        style = MaterialTheme.typography.titleLarge)
                    Text(if (profilePath == null) "Import a Mihomo YAML profile to connect."
                        else "Profile: ${File(profilePath).name}")
                    if (connected) {
                        Button(onClick = onDisconnect) { Text("Disconnect") }
                    } else {
                        Button(
                            onClick = { profilePath?.let(onConnect) },
                            enabled = profilePath != null
                        ) { Text("Connect") }
                    }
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
            MetricCard("Active profile", profilePath?.let { File(it).name } ?: "No profile selected",
                Modifier.fillMaxWidth())
        }
        item {
            Text(
                "Traffic counters and live VPN state will be connected to the Mihomo event stream in the next step.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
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
    importedProfilePath: String?,
    importError: String?,
    onImport: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Profiles", style = MaterialTheme.typography.headlineMedium)
        Text("Import a local Mihomo YAML configuration.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onImport) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text(" Import YAML")
        }
        if (importedProfilePath != null) {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Selected profile", style = MaterialTheme.typography.labelLarge)
                    Text(File(importedProfilePath).name, style = MaterialTheme.typography.titleMedium)
                    Text("Stored in private app storage. The VPN service copies it into Mihomo's config directory.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (importError != null) {
            Text(importError, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun PlaceholderScreen(title: String, description: String) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
