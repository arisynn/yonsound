package com.yonsound.app.ui.settings

import com.yonsound.app.ui.components.SegmentedOptionBar
import com.yonsound.app.ui.theme.AnimatedDualStateIcon
import com.yonsound.app.ui.theme.PastelClickableSurface
import com.yonsound.app.ui.theme.PressableDualStateIcon
import com.yonsound.app.ui.theme.YonsoundGlassDialog
import com.yonsound.app.ui.theme.YonsoundIcons
import com.yonsound.app.ui.theme.YonsoundMotion
import com.yonsound.app.ui.theme.liquidGlass
import com.yonsound.app.ui.theme.pressBounceScale
import com.yonsound.app.ui.theme.rememberGlassPalette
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    var managing by remember { mutableStateOf(false) }
    var editIndex by remember { mutableStateOf<Int?>(null) }
    val cardShape = RoundedCornerShape(18.dp)
    val manageInteraction = remember { MutableInteractionSource() }
    val managePalette = rememberGlassPalette()

    val innerContent: @Composable () -> Unit = {
        Column(
            modifier = if (embeddedInGroup) Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            else Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedDualStateIcon(
                    icon = YonsoundIcons.Dual.PublicGlobe,
                    active = settings.enabled,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Proxy cadangan", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    val statusText = buildString {
                        append("${settings.endpoints.size} tersimpan")
                        if (settings.enabled && routeHealth.identityStage == IdentityStage.PROXY) {
                            append(" · Aktif")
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
                PastelClickableSurface(
                    onClick = { if (!busy) managing = true },
                    interactionSource = manageInteraction,
                    enabled = !busy,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    pressedScale = 0.94f
                ) {
                    Text(
                        text = "Kelola",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Switch(
                    checked = settings.enabled,
                    enabled = !busy,
                    onCheckedChange = { onSettingsChange(settings.copy(enabled = it)) {} },
                    modifier = Modifier.semantics { contentDescription = "Proxy cadangan" }
                )
            }
        }
    }

    if (embeddedInGroup) {
        innerContent()
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .liquidGlass(shape = cardShape, borderWidth = 0.95.dp)
        ) {
            innerContent()
        }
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
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = YonsoundIcons.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text("Proxy cadangan", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (settings.endpoints.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Belum ada proxy tersimpan.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                    settings.endpoints.forEachIndexed { itemIndex, endpoint ->
                        val host = if (':' in endpoint.host) "[${endpoint.host}]" else endpoint.host
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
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
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            endpoint.type.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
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
                                        contentDescription = "Edit proxy $host"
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
                                        contentDescription = "Hapus proxy $host",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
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
                    ) { Text("Tutup") }
                    Button(
                        onClick = { editIndex = -1 },
                        enabled = !busy,
                        interactionSource = addInteraction,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.pressBounceScale(addInteraction, pressedScale = 0.95f)
                    ) {
                        PressableDualStateIcon(
                            icon = YonsoundIcons.Dual.Add,
                            interactionSource = addInteraction,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Tambah proxy")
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
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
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
                if (endpoint == null) "Tambah proxy" else "Edit proxy",
                style = MaterialTheme.typography.titleLarge,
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
                label = { Text("Host atau alamat IP") },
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
                        label = { Text("Nama pengguna (opsional)") },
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
                        label = { Text("Kata sandi (opsional)") },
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
                ) { Text("Batal") }
                Button(
                    enabled = !busy,
                    interactionSource = saveInteraction,
                    shape = RoundedCornerShape(14.dp),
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
                ) { Text("Simpan") }
            }
        }
    }
}
