package com.z1makoff.sport.health

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import com.z1makoff.sport.SportApp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.z1makoff.sport.body.WeightEntity
import com.z1makoff.sport.ui.theme.SportTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.text.DateFormat
import java.util.Date

internal const val policy = "Sport App записывает только выбранные категории в Health Connect. Вес, названия блюд, калории, тренировки, повторы и дистанции доступны другим приложениям с вашим разрешением. Для сопоставления тренировок читаются время, тип и источник. Статистика использует выбранные показатели Health Connect. Маршрут запрашивается отдельно. Фотографии, видео и заметки не передаются. Доступ и удаление данных доступны в настройках Health Connect."

class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SportTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
                        Text("Sport App и Health Connect", style = MaterialTheme.typography.titleLarge)
                        Text(policy, Modifier.padding(vertical = 16.dp))
                        Button(onClick = { finish() }) { Text("Закрыть") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WeightAction(weights: List<WeightEntity>) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text(if (WeightSync.status.collectAsState().value.enabled) "Вес · автоотправка включена" else "Вес · передать или настроить") }
    if (!open) return
    val context = LocalContext.current
    val app = context.applicationContext as SportApp
    val sync by WeightSync.status.collectAsState()
    var history by rememberSaveable { mutableStateOf(false) }
    var start by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(29).toString()) }
    var end by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<Int?>(null) }
    var granted by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    fun operation(block: suspend () -> String) {
        busy = true
        message = ""
        scope.launch {
            try { message = block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Не удалось выполнить действие. Проверьте доступ и даты." }
            finally { busy = false }
        }
    }
    var date by rememberSaveable { mutableStateOf<String?>(null) }
    val index = weights.indexOfFirst { it.date == date }.coerceAtLeast(0)
    val entry = weights.getOrNull(index)
    val permission = HealthPermission.getWritePermission(WeightRecord::class)
    val request = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) {
        refresh++
        message = if (permission in it) "" else "Доступ не выдан. Проверьте разрешения в Health Connect."
    }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    LaunchedEffect(refresh) {
        granted = false
        try {
            status = HealthConnectClient.getSdkStatus(context)
            if (status == HealthConnectClient.SDK_AVAILABLE) {
                granted = permission in HealthConnectClient.getOrCreate(context)
                    .permissionController.getGrantedPermissions()
                if (granted && sync.enabled && sync.count > 0) WeightSync.retry(app)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "Не удалось проверить доступ. Откройте Health Connect и повторите попытку."
        }
    }
    fun launchExternal(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            message = "Откройте Health Connect вручную через настройки Android."
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("Вес") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sync.enabled || granted) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("Автосинхронизация веса", Modifier.weight(1f))
                        Switch(checked = sync.enabled, enabled = !busy, onCheckedChange = { enabled ->
                            operation {
                                WeightSync.configure(app, enabled)
                                history = false
                                if (enabled) "Включено для новых изменений." else "Отключено. Очередь очищена."
                            }
                        })
                    }
                    Text("Новые записи, правки и удаления передаются после сохранения. Раз в сутки проверяем очередь. При отключении ожидающие изменения отменяются.", style = MaterialTheme.typography.bodySmall)
                    if (sync.last > 0) Text("Последняя передача · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(sync.last)), style = MaterialTheme.typography.bodySmall)
                    if (sync.enabled) {
                        sync.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (sync.count > 0) TextButton(enabled = granted && !busy, onClick = { WeightSync.retry(app) }) {
                            Text("Повторить отправку (${sync.count})")
                        }
                        if (granted) {
                            TextButton(enabled = !busy, onClick = { history = !history }) {
                                Text(if (history) "Скрыть период" else "Передать историю…")
                            }
                            if (history) {
                                OutlinedTextField(start, { start = it }, label = { Text("С · ГГГГ-ММ-ДД") }, singleLine = true)
                                OutlinedTextField(end, { end = it }, label = { Text("По · ГГГГ-ММ-ДД") }, singleLine = true)
                                val from = runCatching { LocalDate.parse(start) }.getOrNull()
                                val to = runCatching { LocalDate.parse(end) }.getOrNull()
                                val valid = from != null && to != null && from <= to && to <= LocalDate.now()
                                val count = weights.count { it.date in start..end }
                                Button(enabled = valid && !busy && count > 0, onClick = {
                                    operation {
                                        val queued = WeightSync.history(app, LocalDate.parse(start), LocalDate.parse(end))
                                        history = false
                                        "В очередь добавлено записей — $queued."
                                    }
                                }) { Text(if (valid) "Передать за период ($count)" else "Проверьте даты") }
                            }
                        }
                    }
                }
                when (status) {
                    null -> Text("Проверяем доступ…")
                    HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                        Text("Установите или обновите Health Connect.")
                        Button(onClick = {
                            launchExternal(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata")))
                        }) { Text("Открыть Google Play") }
                    }
                    HealthConnectClient.SDK_AVAILABLE -> {
                        Text("В Google Health подключите Health Connect и разрешите чтение веса.")
                        if (entry != null) {
                            var pick by remember { mutableStateOf(false) }
                            TextButton(onClick = { pick = true }) { Text("${entry.date} · ${entry.kg} кг ▾") }
                            if (pick) AlertDialog(onDismissRequest = { pick = false }, title = { Text("Выбрать запись") },
                                text = { androidx.compose.foundation.lazy.LazyColumn {
                                    items(weights.size) { i ->
                                        TextButton(onClick = { date = weights[i].date; pick = false; message = "" }) {
                                            Text("${weights[i].date} · ${weights[i].kg} кг")
                                        }
                                    }
                                } }, confirmButton = { TextButton(onClick = { pick = false }) { Text("Закрыть") } })

                            Row {
                                TextButton(enabled = !busy && index < weights.lastIndex, onClick = {
                                    date = weights[index + 1].date
                                    message = ""
                                }) { Text("← Раньше") }
                                TextButton(enabled = !busy && index > 0, onClick = {
                                    date = weights[index - 1].date
                                    message = ""
                                }) { Text("Позже →") }
                            }
                        } else Text("Сначала добавьте вес в разделе «Тело».")
                        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
                        Text("Для записи за прошлый день без времени измерения используем полдень.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            launchExternal(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                        }) { Text("Управление доступом") }
                    }
                    else -> Text("Health Connect недоступен на этом устройстве. Дневник работает локально.")
                }
                if (status != HealthConnectClient.SDK_AVAILABLE && message.isNotEmpty()) Text(message)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text("Закрыть") } },
        confirmButton = {
            if (status == HealthConnectClient.SDK_AVAILABLE && (entry != null || !granted)) {
                Button(enabled = !busy, onClick = {
                    if (!granted) {
                        try {
                            request.launch(setOf(permission))
                        } catch (_: Exception) {
                            message = "Разрешите запись веса в настройках Health Connect."
                        }
                        return@Button
                    }
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            entry ?: return@launch
                            WeightSync.manual(app, entry)
                            message = "Запись за ${entry.date} отправлена в Health Connect."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            message = "Не удалось передать вес. Проверьте дату, значение и доступ."
                            refresh++
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Отправляем…" else if (granted) "Передать вес" else "Разрешить запись") }
            }
        },
    )
}
