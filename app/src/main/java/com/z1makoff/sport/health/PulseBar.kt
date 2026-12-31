@file:SuppressLint("MissingPermission")
package com.z1makoff.sport.health

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import com.z1makoff.sport.core.pulseUnreliable
import android.os.ParcelUuid
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun PulseBar(rest:Boolean, restDone:Boolean=false, gym:Boolean=true) {
    val context=LocalContext.current
    val service=remember { Intent(context,PulseService::class.java) }
    val state by PulseService.state.collectAsState()
    val restStart by PulseService.restStartedAt.collectAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(rest) { PulseService.resting.value=rest }
    LaunchedEffect(restDone) { PulseService.restDone.value=restDone }
    LaunchedEffect(gym) { PulseService.voice.value=gym }
    DisposableEffect(Unit) {
        onDispose {
            PulseService.resting.value=false
            PulseService.restDone.value=false
            PulseService.voice.value=true
            context.stopService(service)
        }
    }
    // The wrist reads low during a set and the first minute after it: dim the number and say so.
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(rest,restStart) { while (rest) { now=SystemClock.elapsedRealtime(); delay(1000) } }
    val restMs=if (rest && restStart>0) now-restStart else 0L
    val dim=gym && state.bpm!=null && pulseUnreliable(true,rest,restMs)
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        TextButton(onClick={open=true},modifier=Modifier.weight(1f)) {
            Text("♥  ${state.message}" + if (dim) " · на запястье занижает" else "",style=MaterialTheme.typography.titleSmall,
                color=if (dim) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=0.6f) else androidx.compose.ui.graphics.Color.Unspecified)
        }
        if (state.active) TextButton(onClick={context.stopService(service)}) { Text("Отключить") }
    }
    if (!open) return
    val prefs=remember { context.getSharedPreferences("health_sync",Context.MODE_PRIVATE) }
    var threshold by remember { mutableStateOf(prefs.getInt("threshold",0).takeIf { it>0 }?.toString().orEmpty()) }
    var scanning by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val devices=remember { mutableStateMapOf<String,String>() }
    val permissions=if (Build.VERSION.SDK_INT>=31) arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (permissions.all { p-> it[p]==true }) scanning=true else note="Разрешите поиск Bluetooth-устройств в настройках Android."
    }
    if (scanning) {
        DisposableEffect(Unit) {
            val callback=object:ScanCallback() {
                override fun onScanResult(callbackType:Int,result:ScanResult) {
                    try {
                        devices[result.device.address]=result.scanRecord?.deviceName ?: result.device.name ?: "Датчик пульса"
                    } catch (_:SecurityException) { scanning=false; note="Проверьте разрешения Bluetooth." }
                }
                override fun onScanFailed(errorCode:Int) { scanning=false; note="Поиск недоступен. Повторите позже." }
            }
            val scanner=runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner }.getOrNull()
            try {
                checkNotNull(scanner).startScan(listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(heartUuid("180d"))).build()),
                    ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback)
            } catch (_:Exception) { scanning=false; note="Включите Bluetooth и проверьте доступ." }
            onDispose { runCatching { scanner?.stopScan(callback) } }
        }
        LaunchedEffect(Unit) {
            delay(15000)
            scanning=false
            if (devices.isEmpty()) note="Датчик не найден. Включите Broadcast HR на браслете и повторите поиск."
        }
    }
    AlertDialog(onDismissRequest={open=false},title={Text("Пульс по Bluetooth")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("На Charge 6 смахните вниз и включите Broadcast HR. Подтвердите подключение на браслете. При выходе из тренировки связь отключится.")
            if (!state.active) {
                OutlinedButton(enabled=!scanning,onClick={
                    note=""; devices.clear()
                    if (permissions.all { context.checkSelfPermission(it)==PackageManager.PERMISSION_GRANTED }) scanning=true
                    else request.launch(permissions)
                }) { Text(if(scanning) "Поиск…" else "Найти датчик") }
                for ((address,name) in devices) TextButton(onClick={
                    scanning=false
                    try {
                        context.startForegroundService(Intent(service).putExtra("device",address))
                        open=false
                    } catch (_:Exception) { note="Не удалось подключиться. Проверьте Bluetooth." }
                }) { Text("$name · ${address.takeLast(5)}") }
                if (note.isNotEmpty()) Text(note)
            }
            OutlinedTextField(threshold,{ threshold=it.filter(Char::isDigit).take(3) },label={Text("Порог, уд/мин")},singleLine=true)
            Text("Озвучить снижение до выбранного пульса во время отдыха, но не раньше 60 секунд: сразу после подхода браслет занижает пульс. Если отдых кончился, а пульс выше порога, приложение предложит отдохнуть дольше. Пустое поле отключает голос.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={ TextButton(enabled=threshold.isEmpty() || (threshold.toIntOrNull() ?: 0) in 1..300,onClick={
        prefs.edit().putInt("threshold",threshold.toIntOrNull() ?: 0).apply(); open=false
    }) { Text("Сохранить порог") } },dismissButton={TextButton(onClick={open=false}){Text("Закрыть")}})
}
