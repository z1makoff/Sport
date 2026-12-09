package com.z1makoff.sport.ui.backup

import android.app.PendingIntent
import android.content.Context
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.backup.Backup
import com.z1makoff.sport.backup.DriveAuth
import kotlinx.coroutines.launch
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val state by Backup.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        when (val r = DriveAuth.fromIntent(app, res.data)) {
            is DriveAuth.Result.Token -> Backup.onConnected(app, r.token)
            is DriveAuth.Result.NeedsConsent -> message = "Доступ не выдан"
            is DriveAuth.Result.Failed -> message = r.message
        }
    }
    fun ask(intent: PendingIntent) = consent.launch(IntentSenderRequest.Builder(intent.intentSender).build())
    fun connect() = scope.launch {
        message = null
        when (val r = DriveAuth.authorize(app)) {
            is DriveAuth.Result.Token -> Backup.onConnected(app, r.token)
            is DriveAuth.Result.NeedsConsent -> ask(r.intent)
            is DriveAuth.Result.Failed -> message = r.message
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) Backup.exportToFile(app, uri)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Backup.importFromFile(app, uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Резервная копия", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val busy = state.progress != null
            if (busy) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.progress!!, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            val err = message ?: state.lastError
            if (err != null && !busy) {
                // Selectable, so the package name and SHA-1 can be copied.
                SelectionContainer {
                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }

            Section("Google Drive") {
                if (!state.connected) {
                    Text(
                        "Тренировки, вес, калории и твои ежедневные фото и видео сохраняются в папку «Sport backup» " +
                            "на твоём Google Drive. Ставишь приложение на новый телефон, входишь в тот же Google и всё возвращается. " +
                            "В Google Фото ничего не попадает.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = { connect() }, enabled = !busy) { Text("Подключить Google Drive") }
                } else {
                    Text(state.email ?: "Google подключён", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (state.lastBackupAt > 0) "Последняя копия: ${formatWhen(context, state.lastBackupAt)}"
                        else "Копий с этого телефона ещё нет",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.needsSignIn) {
                        Button(onClick = { connect() }, enabled = !busy) { Text("Войти в Google снова") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Автоматически")
                            Text(
                                "После выхода из приложения и раз в 12 часов, когда есть интернет",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = state.auto, onCheckedChange = { Backup.setAuto(app, it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Backup.backupNow(app) }, enabled = !busy) { Text("Сохранить сейчас") }
                        OutlinedButton(onClick = { confirmRestore = true }, enabled = !busy) { Text("Восстановить") }
                    }
                    TextButton(onClick = { Backup.disconnect(app) }, enabled = !busy) { Text("Отключить Google Drive") }
                }
            }

            Section("Файл") {
                Text(
                    "Полная копия в один .zip без настройки Google: можно сохранить в «Загрузки» или выбрать Google Диск в окне сохранения.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { export.launch("sport-backup-${DateFormat.format("yyyy-MM-dd", Date())}.zip") },
                        enabled = !busy,
                    ) { Text("Сохранить в файл") }
                    OutlinedButton(onClick = { confirmImport = true }, enabled = !busy) { Text("Из файла") }
                }
            }
        }
    }

    state.remoteFoundAt?.let { at ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Найдена копия") },
            text = { Text("В Google Drive есть копия от ${formatWhen(context, at)}. Восстановить её на этот телефон? Текущие данные на телефоне будут заменены.") },
            confirmButton = { TextButton(onClick = { Backup.restoreFromDrive(app) }) { Text("Восстановить") } },
            dismissButton = { TextButton(onClick = { Backup.startFresh(app) }) { Text("Нет, начать с этого телефона") } },
        )
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Восстановить из Google Drive?") },
            text = { Text("Данные на телефоне заменятся последней копией из Drive, приложение перезапустится. Фото и видео только добавятся.") },
            confirmButton = { TextButton(onClick = { confirmRestore = false; Backup.restoreFromDrive(app) }) { Text("Восстановить") } },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Отмена") } },
        )
    }
    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text("Восстановить из файла?") },
            text = { Text("Данные на телефоне заменятся данными из файла, приложение перезапустится.") },
            confirmButton = {
                TextButton(onClick = { confirmImport = false; importer.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Выбрать файл") }
            },
            dismissButton = { TextButton(onClick = { confirmImport = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

private fun formatWhen(context: Context, time: Long): String =
    DateFormat.getMediumDateFormat(context).format(Date(time)) + " " + DateFormat.getTimeFormat(context).format(Date(time))
