@file:Suppress("DEPRECATION")
package com.z1makoff.sport.health

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.Intent
import android.os.*
import androidx.core.app.NotificationCompat
import com.z1makoff.sport.audio.Cues
import com.z1makoff.sport.core.pulseReadyCue
import com.z1makoff.sport.core.pulseStillHigh
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID

internal fun heartUuid(code:String):UUID = UUID.fromString("0000$code-0000-1000-8000-00805f9b34fb")

internal fun decodePulse(packet:ByteArray):Int? {
    if (packet.size < 2) return null
    val flags=packet[0].toInt()
    if (flags and 6 == 4) return null // supports skin contact, but no contact detected
    val low=packet[1].toInt() and 255
    val high=if (flags and 1 == 0) 0 else packet.getOrNull(2)?.toInt()?.and(255) ?: return null
    return (low + (high shl 8)).takeIf { it in 1..300 }
}

internal data class SensorState(val message:String="Подключить пульс", val bpm:Int?=null,
    val timestamp:Long=0, val active:Boolean=false)

@SuppressLint("MissingPermission")
class PulseService: Service() {
    companion object {
        internal val state=MutableStateFlow(SensorState())
        internal val resting=MutableStateFlow(false)
        /** The rest timer ran out (it is still on screen as "Пора!"). */
        internal val restDone=MutableStateFlow(false)
        /** Voice for the pulse threshold; off in timed bodyweight workouts, where the wrist lags. */
        internal val voice=MutableStateFlow(true)
        /** When the current rest started (elapsedRealtime), 0 = not resting. */
        internal val restStartedAt=MutableStateFlow(0L)
        private const val CHANNEL="live-heart-rate"
        private const val STOP="stop-pulse"
    }
    private val handler=Handler(Looper.getMainLooper())
    private var link:BluetoothGatt?=null
    private var address:String?=null
    private var retries=0
    private var previous:Int?=null
    private var announced=false
    private var doneHandled=false
    private var restLengthMs=0L
    private var cues:Cues?=null
    private var last=0L
    private fun show(label:String) { state.value=SensorState(label,active=true) }

    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?, flags:Int, startId:Int):Int {
        if (intent?.action==STOP || intent==null) { stopSelf(); return START_NOT_STICKY }
        address=intent.getStringExtra("device")
        val stop=PendingIntent.getService(this,1,Intent(this,PulseService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL,"Пульс с браслета",NotificationManager.IMPORTANCE_LOW))
        val notification=NotificationCompat.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("Sport · пульс по Bluetooth")
            .setContentText("Связь с датчиком во время тренировки").setOngoing(true)
            .addAction(0,"Отключить",stop).build()
        try {
            startForeground(6214,notification)
            retries=0
            connect()
        } catch (_:Exception) { fail("Проверьте Bluetooth и разрешения") }
        return START_NOT_STICKY
    }

    private fun fail(text:String) {
        state.value=SensorState(text)
        stopSelf()
    }
    private fun closeLink() {
        val old=link
        link=null
        runCatching { old?.disconnect() }
        runCatching { old?.close() }
    }
    private fun reconnect() {
        closeLink()
        handler.removeCallbacksAndMessages(null)
        if (++retries > 3) { fail("Нет сигнала · повторить"); return }
        show("Нет сигнала · переподключение $retries/3")
        handler.postDelayed({ connect() }, retries*2500L)
    }
    private fun connect() {
        closeLink()
        val device=try { getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address) }
            catch (_:Exception) { null }
        if (device==null) { fail("Датчик недоступен"); return }
        show("Подключение…")
        last=SystemClock.elapsedRealtime()
        previous=null
        try {
            link=device.connectGatt(this,false,callbacks,BluetoothDevice.TRANSPORT_LE)
            handler.postDelayed(watchdog,2000)
        } catch (_:Exception) { fail("Проверьте разрешения Bluetooth") }
    }
    private val watchdog=object:Runnable {
        override fun run() {
            val age=SystemClock.elapsedRealtime()-last
            if (age>=25000) { reconnect(); return }
            if (age>=10000) show("Сигнал устарел")
            tick()
            if (restDone.value && !doneHandled) {
                doneHandled=true
                val bpm=state.value.bpm.takeIf { age<10000 }
                if (voice.value && pulseStillHigh(restLengthMs,bpm,limit())) cues?.say("Пульс $bpm, ещё высокий. Можно добавить 30 секунд")
            }
            if (!restDone.value) doneHandled=false
            handler.postDelayed(this,2000)
        }
    }

    private fun limit()=getSharedPreferences("health_sync",MODE_PRIVATE).getInt("threshold",0)

    /** Keeps track of when the rest started and how long it was when the timer ran out. */
    private fun tick() {
        val now=SystemClock.elapsedRealtime()
        if (resting.value) {
            if (restStartedAt.value==0L) restStartedAt.value=now
            restLengthMs=now-restStartedAt.value
        } else {
            if (!restDone.value) restLengthMs=0
            restStartedAt.value=0L
            announced=false
        }
    }

    private fun packet(value:ByteArray) {
        val bpm=decodePulse(value) ?: return
        last=SystemClock.elapsedRealtime()
        retries=0
        state.value=SensorState("$bpm уд/мин",bpm,last,true)
        val limit=limit()
        tick()
        // Never in the first 60 s of rest: the wrist reads low right after a set.
        if (voice.value && resting.value && pulseReadyCue(restLengthMs,bpm,limit,announced)) {
            cues?.say("Пульс $bpm")
            announced=true
        }
        if (limit>0 && cues==null) cues=Cues(this)
        previous=bpm
    }

    private fun dispatch(gatt:BluetoothGatt,action:()->Unit) {
        handler.post {
            if (link===gatt) try { action() } catch (_:Exception) { reconnect() }
        }
    }
    private val callbacks=object:BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt:BluetoothGatt,status:Int,newState:Int)=dispatch(gatt) {
            if (status!=BluetoothGatt.GATT_SUCCESS || newState==BluetoothProfile.STATE_DISCONNECTED) reconnect()
            else if (newState==BluetoothProfile.STATE_CONNECTED && !gatt.discoverServices()) reconnect()
        }
        override fun onServicesDiscovered(gatt:BluetoothGatt,status:Int)=dispatch(gatt) {
            val hr=gatt.getService(heartUuid("180d"))?.getCharacteristic(heartUuid("2a37"))
            val cccd=hr?.getDescriptor(heartUuid("2902"))
            if (hr==null || cccd==null) { fail("Нет службы пульса · включите Broadcast HR"); return@dispatch }
            if (!gatt.setCharacteristicNotification(hr,true)) { reconnect(); return@dispatch }
            val bytes=BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            val ok=if (Build.VERSION.SDK_INT>=33) gatt.writeDescriptor(cccd,bytes)==BluetoothStatusCodes.SUCCESS
            else { cccd.value=bytes; gatt.writeDescriptor(cccd) }
            if (!ok) reconnect() else show("Ожидание пульса…")
        }
        override fun onDescriptorWrite(gatt:BluetoothGatt,descriptor:BluetoothGattDescriptor,status:Int)=dispatch(gatt) {
            if (status!=BluetoothGatt.GATT_SUCCESS) reconnect()
        }
        override fun onCharacteristicChanged(gatt:BluetoothGatt,characteristic:BluetoothGattCharacteristic) {
            val bytes=characteristic.value?.clone() ?: return
            dispatch(gatt) { packet(bytes) }
        }
        override fun onCharacteristicChanged(gatt:BluetoothGatt,characteristic:BluetoothGattCharacteristic,value:ByteArray) =
            dispatch(gatt) { packet(value) }
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        closeLink()
        cues?.release()
        if (state.value.active) state.value=SensorState()
        super.onDestroy()
    }
}
