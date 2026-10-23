package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.OsType
import com.example.model.PcProfile
import com.example.ui.theme.PulseBorder
import com.example.ui.theme.PulseCardBgElevated
import com.example.ui.theme.PulseCyan
import com.example.ui.theme.TextMutedDark
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark

@Composable
fun ProfileEditDialog(
    initialProfile: PcProfile? = null,
    onSave: (PcProfile) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialProfile?.name ?: "Desktop PC") }
    var host by remember { mutableStateOf(initialProfile?.host ?: "192.168.1.100") }
    var agentPort by remember { mutableStateOf((initialProfile?.agentPort ?: 5000).toString()) }
    var vlcPort by remember { mutableStateOf((initialProfile?.vlcPort ?: 8080).toString()) }
    var vlcPassword by remember { mutableStateOf(initialProfile?.vlcPassword ?: "") }
    var macAddress by remember { mutableStateOf(initialProfile?.macAddress ?: "") }
    var osType by remember { mutableStateOf(initialProfile?.osType ?: OsType.WINDOWS) }
    var isDefault by remember { mutableStateOf(initialProfile?.isDefault ?: false) }

    var hostError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("profile_edit_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PulseCyan.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = if (initialProfile == null) "Add PC Profile" else "Edit PC Profile",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Computer Name") },
                    placeholder = { Text("e.g. Living Room Gaming PC") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pc_name_input"),
                    colors = textFieldColors()
                )

                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it.trim()
                        hostError = host.isBlank()
                    },
                    label = { Text("IP Address or Hostname") },
                    placeholder = { Text("192.168.1.xxx") },
                    isError = hostError,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pc_host_input"),
                    colors = textFieldColors()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = agentPort,
                        onValueChange = { agentPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Agent Port") },
                        placeholder = { Text("5000") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("pc_agent_port_input"),
                        colors = textFieldColors()
                    )

                    OutlinedTextField(
                        value = vlcPort,
                        onValueChange = { vlcPort = it.filter { ch -> ch.isDigit() } },
                        label = { Text("VLC Port") },
                        placeholder = { Text("8080") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("pc_vlc_port_input"),
                        colors = textFieldColors()
                    )
                }

                OutlinedTextField(
                    value = vlcPassword,
                    onValueChange = { vlcPassword = it },
                    label = { Text("VLC Web Password") },
                    placeholder = { Text("Password in VLC Preferences") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pc_vlc_password_input"),
                    colors = textFieldColors()
                )

                OutlinedTextField(
                    value = macAddress,
                    onValueChange = { macAddress = it.trim() },
                    label = { Text("MAC Address (Optional, for WOL)") },
                    placeholder = { Text("00:1A:2B:3C:4D:5E") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pc_mac_input"),
                    colors = textFieldColors()
                )

                // OS Selector
                Text(
                    text = "OPERATING SYSTEM",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OsType.values().forEach { type ->
                        val isSelected = osType == type
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                                .clickable { osType = type }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (type) {
                                    OsType.WINDOWS -> "Windows"
                                    OsType.LINUX -> "Linux"
                                    OsType.MACOS -> "macOS"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = if (isSelected) PulseCyan else TextMutedDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        }
                    }
                }

                // Default Checkbox
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isDefault = !isDefault }
                        .padding(vertical = 4.dp)
                ) {
                    Checkbox(
                        checked = isDefault,
                        onCheckedChange = { isDefault = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = PulseCyan,
                            checkmarkColor = Color.Black
                        )
                    )
                    Text(
                        text = "Set as default target PC",
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (host.isBlank()) {
                        hostError = true
                        return@Button
                    }
                    val validAgentPort = agentPort.toIntOrNull() ?: 5000
                    val validVlcPort = vlcPort.toIntOrNull() ?: 8080
                    val profile = PcProfile(
                        id = initialProfile?.id ?: 0L,
                        name = name.ifBlank { "My PC" },
                        host = host,
                        agentPort = validAgentPort,
                        vlcPort = validVlcPort,
                        vlcPassword = vlcPassword,
                        macAddress = macAddress,
                        osType = osType,
                        isDefault = isDefault
                    )
                    onSave(profile)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = PulseCyan, contentColor = Color.Black),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Text("Save Profile", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = PulseCyan,
    unfocusedBorderColor = PulseBorder,
    focusedLabelColor = PulseCyan,
    unfocusedLabelColor = TextMutedDark,
    focusedTextColor = TextPrimaryDark,
    unfocusedTextColor = TextPrimaryDark,
    cursorColor = PulseCyan
)
