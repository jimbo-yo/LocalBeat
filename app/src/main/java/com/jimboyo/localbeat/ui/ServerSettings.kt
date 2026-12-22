package com.jimboyo.localbeat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.server.ServerStatus
import com.jimboyo.localbeat.server.TunnelLinkState

/** Settings → Music server (Connected edition only). */
@Composable
fun ServerSettingsScreen(ui: Ui, lib: Library) {
    val server = ui.app.server ?: return
    val settings by server.settings.collectAsStateWithLifecycle()
    val status by server.status.collectAsStateWithLifecycle()
    val off by server.offline.collectAsStateWithLifecycle()
    val tunnelState by server.tunnelState.collectAsStateWithLifecycle()
    val tunnelEndpoint by server.tunnelEndpoint.collectAsStateWithLifecycle()
    var address by remember(settings.address) { mutableStateOf(settings.address) }
    var username by remember(settings.username) { mutableStateOf(settings.username) }
    var password by remember(settings.password) { mutableStateOf(settings.password) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    val tun = settings.tunnel
    var showAdvanced by rememberSaveable(tun != null) { mutableStateOf(tun == null) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Use music server", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Connect with a one-time invite link or your own OpenSubsonic server",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(settings.enabled, { on -> server.update(settings.copy(enabled = on, address = address, username = username, password = password)) })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { showInviteDialog = true }) {
                    Text(if (settings.enabled && settings.username.isNotBlank()) "Join with a new invite…" else "Join with an invite…")
                }
            }
            if (showInviteDialog) {
                val existing = settings.takeIf { it.enabled && it.username.isNotBlank() }?.username
                JoinInviteDialog(
                    server = server,
                    initialText = "",
                    alreadyConnectedAs = existing,
                    onDismiss = { showInviteDialog = false },
                    onClaimed = { device ->
                        showInviteDialog = false
                        ui.app.settings.markOnboardingDone()
                        ui.toast("Connected as $device")
                    },
                )
            }

            if (tun != null && settings.enabled) {
                val highLevelLine = when (tunnelState) {
                    TunnelLinkState.ConnectedLan -> "Home network"
                    TunnelLinkState.ConnectedPublic -> "Away from home"
                    TunnelLinkState.Stalled -> "Can't reach the music server — if this device was removed, ask for a new invite."
                    TunnelLinkState.Connecting -> "Connecting…"
                    TunnelLinkState.Off -> "Ready"
                }
                Text(
                    highLevelLine,
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (tunnelState == TunnelLinkState.Stalled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (settings.enabled || off.bytes > 0L) {
                KeptStorageCard(ui = ui, lib = lib, showManageButton = true)
            }

            if (!settings.enabled) return@Column

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Use mobile data", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Off: on mobile data the music server counts as not connected, and only the music on this phone shows and plays.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(settings.useMobileData, { on -> server.update(settings.copy(useMobileData = on)) })
            }
            if (settings.useMobileData) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("FLAC on mobile data", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "On: CD rips play as FLAC on wired headphones and Android Auto on mobile data too, with no limit: " +
                                "about 300–450 MB an hour. Off: Opus, about 70 MB an hour. Never FLAC while roaming or with Data Saver on.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(settings.flacOnMobileData, { on -> server.update(settings.copy(flacOnMobileData = on)) })
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Sound when the connection changes", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Short tone when the music server disconnects or reconnects (after 2 min steady).",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(settings.connectionSound, { on -> server.update(settings.copy(connectionSound = on)) })
            }

            HorizontalDivider(Modifier.padding(top = 8.dp))
            Row(
                Modifier.fillMaxWidth().clickable { showAdvanced = !showAdvanced }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Manual & diagnostics",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (showAdvanced) "Collapse manual & diagnostics" else "Expand manual & diagnostics",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (showAdvanced) {
                val dirty = address != settings.address || username != settings.username || password != settings.password
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        address, { address = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Address") }, placeholder = { Text("http://10.8.0.1:4533") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Username") })
                    OutlinedTextField(
                        password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                )
                            }
                        },
                    )
                    if (dirty) {
                        Text(
                            "Unsaved changes — tap Connect to apply",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { server.update(settings.copy(address = address, username = username, password = password)) },
                            enabled = address.isNotBlank(),
                        ) { Text("Connect") }
                        OutlinedButton(onClick = server::refresh, enabled = status is ServerStatus.Connected || status is ServerStatus.Failed) { Text("Refresh") }
                    }
                    Text(
                        when (val s = status) {
                            ServerStatus.Off -> "Not connected"
                            ServerStatus.Connecting -> "Connecting…"
                            is ServerStatus.Connected -> "Connected: ${s.name} ${s.version}, ${plural(s.songs, "song")}" +
                                if (s.extensions.isEmpty()) "" else " · ${s.extensions.size} OpenSubsonic extensions"
                            is ServerStatus.Failed -> s.message
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (status is ServerStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (tun != null) {
                        val tunnelLine = when (tunnelState) {
                            TunnelLinkState.ConnectedLan -> {
                                val ep = formatTunnelEndpoint(tun.endpointLan, tunnelEndpoint)
                                if (ep != null) "Built-in tunnel: connected (home network) — $ep"
                                else "Built-in tunnel: connected (home network)"
                            }
                            TunnelLinkState.ConnectedPublic -> {
                                val ep = formatTunnelEndpoint(tun.endpointPublic, tunnelEndpoint)
                                if (ep != null) "Built-in tunnel: connected (away from home) — $ep"
                                else "Built-in tunnel: connected (away from home)"
                            }
                            TunnelLinkState.Stalled -> "Built-in tunnel: stalled"
                            TunnelLinkState.Connecting -> "Built-in tunnel: connecting…"
                            TunnelLinkState.Off -> "Built-in tunnel: ready"
                        }
                        Text(
                            tunnelLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        configuredEndpointsLine(tun.endpointLan, tun.endpointPublic)?.let { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun formatTunnelEndpoint(configured: String?, active: String?): String? {
    val cfg = configured?.trim().orEmpty()
    val act = active?.trim().orEmpty()
    return when {
        cfg.isNotEmpty() && act.isNotEmpty() -> if (cfg.equals(act, ignoreCase = true)) act else "$cfg ($act)"
        act.isNotEmpty() -> act
        cfg.isNotEmpty() -> cfg
        else -> null
    }
}

internal fun configuredEndpointsLine(lan: String?, pub: String?): String? {
    val l = lan?.trim().orEmpty()
    val p = pub?.trim().orEmpty()
    return when {
        l.isNotEmpty() && p.isNotEmpty() -> "Endpoints: home $l · away $p"
        p.isNotEmpty() -> "Endpoint: $p"
        l.isNotEmpty() -> "Endpoint: $l"
        else -> null
    }
}

