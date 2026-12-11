package com.example.musicplayer.ui.settings

// Context: Renders persisted application preferences and setting actions.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(settingsRepository: AppSettingsRepository, onBack: () -> Unit) {
    val themeMode by settingsRepository.themeMode.collectAsStateWithLifecycle()
    val defaultShuffle by settingsRepository.defaultShuffle.collectAsStateWithLifecycle()
    val defaultRepeat by settingsRepository.defaultRepeatMode.collectAsStateWithLifecycle()
    val scanOnStartup by settingsRepository.scanOnStartup.collectAsStateWithLifecycle()
    var repeatMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.headlineSmall)
        }

        Spacer(Modifier.height(20.dp))
        SectionTitle("Appearance")
        Text(
            "Choose how Drop looks. System default follows your device theme.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.selectableGroup()) {
            AppThemeMode.entries.forEach { option ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = themeMode == option,
                            role = Role.RadioButton,
                            onClick = { settingsRepository.setThemeMode(option) },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = themeMode == option, onClick = null)
                    Text(option.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        SectionTitle("Playback")
        SettingSwitch(
            title = "Shuffle new queues",
            subtitle = "Start newly played lists in shuffle mode.",
            checked = defaultShuffle,
            onCheckedChange = settingsRepository::setDefaultShuffle,
        )
        Box {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { repeatMenuExpanded = true }
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Default repeat mode", style = MaterialTheme.typography.bodyLarge)
                    Text(defaultRepeat.label, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { repeatMenuExpanded = true }) { Text("Change") }
            }
            DropdownMenu(expanded = repeatMenuExpanded, onDismissRequest = { repeatMenuExpanded = false }) {
                DefaultRepeatMode.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            settingsRepository.setDefaultRepeatMode(option)
                            repeatMenuExpanded = false
                        },
                    )
                }
            }
        }
        Text(
            "Playback defaults apply when a new queue starts. Current playback is not interrupted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        SectionTitle("Library")
        SettingSwitch(
            title = "Scan library on startup",
            subtitle = "Refresh local audio and video files when the app opens and storage access is granted.",
            checked = scanOnStartup,
            onCheckedChange = settingsRepository::setScanOnStartup,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
