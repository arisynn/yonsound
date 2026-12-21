package com.yonsound.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yonsound.app.ui.components.SegmentedOptionBar
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.LocalYonsoundStrings
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.engine.api.IdentityStage
import com.yonsound.engine.api.ProxyEndpoint
import com.yonsound.engine.api.ProxyType
import com.yonsound.engine.api.RouteHealth

@Composable
internal fun ProxySettingsCard(
    settings: ProxySettings,
    busy: Boolean,
    routeHealth: RouteHealth,
    onSettingsChange: (ProxySettings, () -> Unit) -> Unit,
    embeddedInGroup: Boolean = false
) {
    val strings = LocalYonsoundStrings.current
    var managing by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf<Int?>(null) }

    val innerContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedDualStateIcon(
                icon = YonsoundIcons.Dual.PublicGlobe,
                active = settings.enabled,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    strings.t("Proxy cadangan", "Backup proxy"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                val statusText = buildString {
                    append(strings.t("${settings.endpoints.size} tersimpan", "${settings.endpoints.size} saved"))
                    if (settings.enabled && routeHealth.identityStage == IdentityStage.PROXY) {
                        append(strings.t(" · Aktif", " · Active"))
                        routeHealth.activeProxyLabel?.let { append(" ($it)") }
                    }
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (settings.enabled && routeHealth.identityStage == IdentityStage.PROXY) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SettingsPillButton(
                text = strings.t("Kelola", "Manage"),
                enabled = !busy,
                onClick = { if (!busy) managing = true }
            )
            CompactSettingsSwitch(
                checked = settings.enabled,
                enabled = !busy,
                onCheckedChange = { onSettingsChange(settings.copy(enabled = it)) {} },
                contentDescription = strings.t("Proxy cadangan", "Backup proxy")
            )
        }
    }

    if (embeddedInGroup) {
        innerContent()
    } else {
        SettingsGroupCard { innerContent() }
    }

    val index = editIndex
    if (index != null) {
        val endpoint = settings.endpoints.getOrNull(index)
        ProxyEditor(
            endpoint = endpoint,
            otherEndpoints = settings.endpoints.filterIndexed { itemIndex, _ -> itemIndex != index },
            busy = busy,
            onDismiss = { editIndex = null },
            onSave = { updated ->
                val endpoints = settings.endpoints.toMutableList()
                if (endpoint == null) endpoints.add(updated) else endpoints[index] = updated
                onSettingsChange(settings.copy(endpoints = endpoints)) { editIndex = null }
            }
        )
    } else if (managing) {
        YonsoundGlassDialog(onDismissRequest = { managing = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = YonsoundIcons.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        strings.t("Proxy cadangan", "Backup proxy"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (settings.endpoints.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f))
                                .padding(14.dp)
                        ) {
                            Text(
                                strings.t("Belum ada proxy tersimpan.", "No saved proxies yet."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    settings.endpoints.forEachIndexed { itemIndex, endpoint ->
                        val host = if (':' in endpoint.host) "[${endpoint.host}]" else endpoint.host
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f))
                                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    "$host:${endpoint.port}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        endpoint.type.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            val editInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                onClick = { editIndex = itemIndex },
                                enabled = !busy,
                                interactionSource = editInteraction,
                                modifier = Modifier.pressBounceScale(editInteraction, pressedScale = 0.88f)
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Edit,
                                    interactionSource = editInteraction,
                                    contentDescription = strings.t("Edit proxy $host", "Edit proxy $host")
                                )
                            }
                            val delInteraction = remember { MutableInteractionSource() }
                            IconButton(
                                enabled = !busy,
                                interactionSource = delInteraction,
                                modifier = Modifier.pressBounceScale(delInteraction, pressedScale = 0.88f),
                                onClick = {
                                    val endpoints = settings.endpoints.filterIndexed { i, _ -> i != itemIndex }
                                    onSettingsChange(settings.copy(endpoints = endpoints)) {}
                                }
                            ) {
                                PressableDualStateIcon(
                                    icon = YonsoundIcons.Dual.Delete,
                                    interactionSource = delInteraction,
                                    contentDescription = strings.t("Hapus proxy $host", "Delete proxy $host"),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val closeInteraction = remember { MutableInteractionSource() }
                    val addInteraction = remember { MutableInteractionSource() }
                    TextButton(
                        onClick = { managing = false },
                        interactionSource = closeInteraction,
                        modifier = Modifier.pressBounceScale(closeInteraction, pressedScale = 0.94f)
                    ) { Text(strings.close) }
                    Button(
                        onClick = { editIndex = -1 },
                        enabled = !busy,
                        interactionSource = addInteraction,
                        shape = CircleShape,
                        modifier = Modifier.pressBounceScale(addInteraction, pressedScale = 0.95f)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Add,
                            interactionSource = addInteraction,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(strings.t("Tambah proxy", "Add proxy"))
                    }
                }
            }
        }
    }
}

@Composable
private fun ProxyEditor(
    endpoint: ProxyEndpoint?,
    otherEndpoints: List<ProxyEndpoint>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (ProxyEndpoint) -> Unit
) {
    val strings = LocalYonsoundStrings.current
    var type by remember { mutableStateOf(endpoint?.type ?: ProxyType.HTTP) }
    var host by remember { mutableStateOf(endpoint?.host.orEmpty()) }
    var port by remember { mutableStateOf(endpoint?.port?.toString().orEmpty()) }
    var username by remember { mutableStateOf(endpoint?.username.orEmpty()) }
    var password by remember { mutableStateOf(endpoint?.password.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f),
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )

    YonsoundGlassDialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (endpoint == null) strings.t("Tambah proxy", "Add proxy") else strings.t("Edit proxy", "Edit proxy"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            SegmentedOptionBar(
                options = ProxyType.entries.map { it to it.name },
                selected = type,
                onSelect = { option ->
                    if (!busy) {
                        type = option
                        error = null
                    }
                }
            )

            OutlinedTextField(
                value = host,
                onValueChange = {
                    host = it
                    error = null
                },
                label = { Text(strings.t("Host atau alamat IP", "Host or IP address")) },
                singleLine = true,
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            OutlinedTextField(
                value = port,
                onValueChange = {
                    port = it
                    error = null
                },
                label = { Text("Port") },
                singleLine = true,
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            AnimatedVisibility(
                visible = type == ProxyType.HTTP,
                enter = expandVertically(spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(180, easing = YonsoundMotion.EmphasizedAccelerate)) + fadeOut(tween(140))
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            error = null
                        },
                        label = { Text(strings.t("Nama pengguna (opsional)", "Username (optional)")) },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            error = null
                        },
                        label = { Text(strings.t("Kata sandi (opsional)", "Password (optional)")) },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
            }

            AnimatedVisibility(
                visible = error != null,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
            ) {
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                val cancelInteraction = remember { MutableInteractionSource() }
                val saveInteraction = remember { MutableInteractionSource() }
                TextButton(
                    onClick = onDismiss,
                    enabled = !busy,
                    interactionSource = cancelInteraction,
                    modifier = Modifier.pressBounceScale(cancelInteraction, pressedScale = 0.94f)
                ) { Text(strings.cancel) }
                Button(
                    enabled = !busy,
                    interactionSource = saveInteraction,
                    shape = CircleShape,
                    modifier = Modifier.pressBounceScale(saveInteraction, pressedScale = 0.95f),
                    onClick = {
                        val validated = try {
                            validateProxyEndpoint(host, port, type, username, password, otherEndpoints)
                        } catch (invalid: IllegalArgumentException) {
                            error = invalid.message
                            return@Button
                        }
                        onSave(validated)
                    }
                ) { Text(strings.save) }
            }
        }
    }
}
