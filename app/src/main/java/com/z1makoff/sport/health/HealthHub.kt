package com.z1makoff.sport.health

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.health.connect.client.*
import androidx.health.connect.client.permission.HealthPermission
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.z1makoff.sport.SportApp
import com.z1makoff.sport.body.WeightEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.text.DateFormat
import java.util.Date

@Composable
fun HealthAction(weights: List<WeightEntity>) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Google Health") }
    if (!open) return
    HealthWindow("Google Health", { open = false }) {
        val app = LocalContext.current.applicationContext as SportApp
        val context = LocalContext.current
        val state by ActivitySync.status.collectAsState()
        val scope = rememberCoroutineScope()
        var refresh by remember { mutableIntStateOf(0) }
        var perms by remember { mutableStateOf(emptySet<String>()) }
        var available by remember { mutableStateOf<Int?>(null) }
        var features by remember { mutableStateOf<HealthConnectFeatures?>(null) }
        var message by remember { mutableStateOf("") }
        var reading by rememberSaveable { mutableStateOf(false) }
        var pending by rememberSaveable { mutableStateOf("") }
        var working by remember { mutableStateOf(false) }
        var period by remember { mutableStateOf<Channel?>(null) }
        fun runJob(block: suspend () -> String) {
            working = true
            message = ""
            scope.launch {
                try { message = block() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "Не удалось выполнить действие. Проверьте доступ и повторите." }
                finally { working = false }
            }
        }
        val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { result ->
            refresh++
            val kind = Channel.entries.find { it.name == pending }
            val source = Source.entries.find { it.name == pending }
            if (kind != null && (result + perms).containsAll(kind.permissions)) {
                runJob { ActivitySync.configure(app,kind,true); "Включено для новых изменений." }
            } else if (source != null && source.permission in result + perms) {
                Insights.select(app,source,true)
            } else if (result.isEmpty()) message = "Доступ не выдан. Измените разрешения в Health Connect."
            pending = ""
        }
        fun ask(name: String, permissions: Set<String>) {
            pending = name
            try { request.launch(permissions - perms) }
            catch (_: Exception) { message = "Откройте настройки Health Connect и проверьте разрешения." }
        }
        LifecycleResumeEffect(Unit) {
            refresh++
            onPauseOrDispose { }
        }
        LaunchedEffect(refresh) {
            try {
                available = HealthConnectClient.getSdkStatus(app)
                if (available == HealthConnectClient.SDK_AVAILABLE) {
                    val client = HealthConnectClient.getOrCreate(app)
                    features = client.features
                    perms = client.permissionController.getGrantedPermissions()
                    Insights.refresh(app)
                    ActivitySync.drain(app)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Не удалось проверить доступ к Health Connect." }
        }
        fun launchSettings(intent: Intent) {
            try { context.startActivity(intent) }
            catch (_: Exception) { message = "Откройте Health Connect в настройках Android." }
        }
        when (available) {
            null -> Text("Проверяем доступ…")
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                Button(onClick = { launchSettings(Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"))) }) { Text("Установить или обновить Health Connect") }
            HealthConnectClient.SDK_AVAILABLE -> {
                Text("Подключите Health Connect в Google Health и разрешите нужные категории.",style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!reading,{ reading=false },label={ Text("Передача") })
                    FilterChip(reading,{ reading=true },label={ Text("Данные Fitbit") })
                }
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message)
                if (reading) {
                    Text("Показатели из Health Connect появятся в разделе «Тело». Источниками могут быть Fitbit и другие подключённые приложения.")
                    val selected by Insights.selected.collectAsState()
                    for (s in Source.entries) {
                        val checked = s in selected && s.permission in perms
                        Toggle(s.label,checked,!working) { on ->
                            if (on && s.permission !in perms) ask(s.name,setOf(s.permission))
                            else Insights.select(app,s,on)
                        }
                    }
                    if (features?.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE &&
                        HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY !in perms)
                        TextButton(onClick = { ask("", setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)) }) { Text("Разрешить историю старше 30 дней") }
                } else {
                    WeightAction(weights)
                    Text("Передаются новые записи, исправления и удаления. Историю можно выбрать отдельно. Для тренировок проверяем совпадения с браслетом.",style = MaterialTheme.typography.bodySmall)
                    for (k in Channel.entries) {
                        val t = state[k] ?: Transfer()
                        HorizontalDivider()
                        Toggle(k.label,t.active,!working) { on ->
                            if (on && !perms.containsAll(k.permissions)) ask(k.name,k.permissions)
                            else runJob {
                                ActivitySync.configure(app,k,on)
                                if (on) "Включено для новых изменений." else "Отправка остановлена. Ранее переданные данные сохранены."
                            }
                        }
                        if (!t.active) continue
                        if (!perms.containsAll(k.permissions)) TextButton(onClick = { ask(k.name,k.permissions) }) { Text("Вернуть доступ") }
                        val last = if (t.last > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(t.last)) else "передач ещё нет"
                        Text(if (t.busy) "Проверяем…" else "В очереди ${t.waiting} · $last",style = MaterialTheme.typography.bodySmall)
                        t.issue?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                        for (conflict in t.conflicts) {
                            Text("Совпадение · ${conflict.description}")
                            Text("Оставить только внешнюю запись или передать обе? Локальный дневник сохранится.",style=MaterialTheme.typography.bodySmall)
                            for (keep in listOf(false,true)) TextButton(onClick = {
                                runJob { ActivitySync.choose(app,k,conflict.id,keep); ActivitySync.drain(app); "Выбор применён." }
                            }) { Text(if (keep) "Оставить обе" else "Только внешнюю в Health Connect") }
                        }
                        TextButton(onClick = { period=k },enabled=!working) { Text("Передать за период…") }
                    }
                    if (state.any { it.key != Channel.FOOD && it.value.active } &&
                        features?.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE &&
                        HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND !in perms)
                        TextButton(onClick = { ask("",setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)) }) { Text("Разрешить проверку совпадений в фоне") }
                    if (state.values.any { it.active }) Button(onClick = {
                        runJob { ActivitySync.drain(app); "Проверка завершена. Результаты указаны по категориям." }
                    },enabled=!working) { Text("Синхронизировать сейчас") }
                }
                TextButton(onClick = { launchSettings(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }) { Text("Разрешения Health Connect") }
                var info by remember { mutableStateOf(false) }
                TextButton(onClick = { info = !info }) { Text("Как используются данные") }
                if (info) Text(policy,style=MaterialTheme.typography.bodySmall)
                period?.let { k -> PeriodDialog(k,{period=null}) { from,to ->
                    period=null
                    runJob { ActivitySync.history(app,k,from,to); ActivitySync.drain(app); "Период обработан. Проверьте очередь." }
                } }
            }
            else -> Text("Health Connect недоступен. Дневник продолжит работать локально.")
        }
    }
}

@Composable
internal fun Toggle(label:String, checked:Boolean, enabled:Boolean=true, change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked,enabled,Role.Switch,change),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,null,enabled=enabled)
    }
}

@Composable
internal fun HealthWindow(title:String,close:()->Unit, content:@Composable ColumnScope.()->Unit) {
    Dialog(close, properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick=close) { Text("Закрыть") }
                }
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
            }
        }
    }
}

@Composable
private fun PeriodDialog(k:Channel,close:()->Unit,send:(LocalDate,LocalDate)->Unit) {
    var from by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(6).toString()) }
    var to by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    val a = runCatching { LocalDate.parse(from) }.getOrNull()
    val b = runCatching { LocalDate.parse(to) }.getOrNull()
    val valid = a!=null && b!=null && a<=b && b<=LocalDate.now()
    AlertDialog(onDismissRequest=close,title={ Text(k.label) },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row { for (days in listOf(7,30,90)) TextButton(onClick={
                from=LocalDate.now().minusDays(days-1L).toString(); to=LocalDate.now().toString()
            }) { Text("$days дн.") } }
            OutlinedTextField(from,{from=it},label={ Text("С · ГГГГ-ММ-ДД") },singleLine=true)
            OutlinedTextField(to,{to=it},label={ Text("По · ГГГГ-ММ-ДД") },singleLine=true)
            if (!valid) Text("Проверьте даты",color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(onClick={send(a!!,b!!)},enabled=valid){Text("Передать")}},
        dismissButton={TextButton(onClick=close){Text("Отмена")}})
}
