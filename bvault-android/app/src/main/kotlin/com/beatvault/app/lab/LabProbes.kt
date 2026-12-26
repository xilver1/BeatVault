package com.beatvault.app.lab

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

/** A USB device as Android lists it: hubs themselves are not listed, what hangs from them is. */
data class UsbEntry(val path: String, val vid: Int, val pid: Int, val product: String?, val kinds: List<String>) {
    val label get() = "%04x:%04x %s [%s]".format(vid, pid, product ?: "?", kinds.joinToString(","))
}

fun usbDevices(context: Context): List<UsbEntry> {
    val manager = context.getSystemService(UsbManager::class.java) ?: return emptyList()
    return manager.deviceList.values.map { it.toEntry() }.sortedBy { it.path }
}

private fun UsbDevice.toEntry(): UsbEntry {
    val kinds = (0 until interfaceCount).map { getInterface(it) }.map { i ->
        when (i.interfaceClass) {
            UsbConstants.USB_CLASS_AUDIO -> when (i.interfaceSubclass) {
                1 -> "audio-control"
                2 -> "audio"
                3 -> "midi"
                else -> "audio?"
            }
            UsbConstants.USB_CLASS_HID -> "hid"
            UsbConstants.USB_CLASS_MASS_STORAGE -> "almacenamiento"
            UsbConstants.USB_CLASS_HUB -> "hub"
            UsbConstants.USB_CLASS_VENDOR_SPEC -> "propia"
            else -> "clase ${i.interfaceClass}"
        }
    }.distinct()
    // Without permission some versions refuse even the name.
    val product = runCatching { productName }.getOrNull()
    return UsbEntry(deviceName, vendorId, productId, product, kinds)
}

/** Charge, power coming in or going out, and heat. */
data class Power(
    val percent: Int,
    val charging: Boolean,
    val plug: String,
    val millivolts: Int,
    /** Positive: entering the battery. */
    val milliamps: Int,
    val celsius: Double,
    val thermal: String,
    /** 1.0 is where Android starts slowing the phone down; null when not known. */
    val headroom: Float?,
)

fun power(context: Context): Power? {
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val manager = context.getSystemService(BatteryManager::class.java)
    val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val plug = when (battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
        0 -> "ninguno"
        BatteryManager.BATTERY_PLUGGED_AC -> "cargador"
        BatteryManager.BATTERY_PLUGGED_USB -> "usb"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "inalámbrico"
        BatteryManager.BATTERY_PLUGGED_DOCK -> "base"
        else -> "otro"
    }
    val powerManager = context.getSystemService(PowerManager::class.java)
    val thermal = if (Build.VERSION.SDK_INT >= 29) thermalName(powerManager.currentThermalStatus) else "?"
    val headroom = if (Build.VERSION.SDK_INT >= 30) powerManager.getThermalHeadroom(10).takeIf { !it.isNaN() } else null
    return Power(
        percent = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
        plug = plug,
        millivolts = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0),
        milliamps = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000,
        celsius = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0,
        thermal = thermal,
        headroom = headroom,
    )
}

fun thermalName(status: Int) = when (status) {
    PowerManager.THERMAL_STATUS_NONE -> "normal"
    PowerManager.THERMAL_STATUS_LIGHT -> "templado"
    PowerManager.THERMAL_STATUS_MODERATE -> "caliente"
    PowerManager.THERMAL_STATUS_SEVERE -> "muy caliente"
    PowerManager.THERMAL_STATUS_CRITICAL, PowerManager.THERMAL_STATUS_EMERGENCY, PowerManager.THERMAL_STATUS_SHUTDOWN -> "crítico"
    else -> "?"
}

/** The outputs a DJ could use; the earpiece and the like are left out. */
fun audioOutputs(context: Context): List<AudioDeviceInfo> =
    context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { it.type !in hiddenOutputs }

// Plain numbers, the same on every version.
@SuppressLint("InlinedApi")
private val hiddenOutputs = setOf(
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    AudioDeviceInfo.TYPE_TELEPHONY,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
    AudioDeviceInfo.TYPE_BUS,
    AudioDeviceInfo.TYPE_FM,
    AudioDeviceInfo.TYPE_IP,
)

@SuppressLint("InlinedApi")
fun describe(device: AudioDeviceInfo): String {
    val type = when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "altavoz del móvil"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB (cascos)"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB (accesorio)"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "jack"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "micrófono del móvil"
        AudioDeviceInfo.TYPE_TELEPHONY -> "llamadas"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "interna"
        else -> if (Build.VERSION.SDK_INT >= 31 && device.type in setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)) {
            "Bluetooth LE"
        } else {
            "tipo ${device.type}"
        }
    }
    val channels = device.channelCounts.takeIf { it.isNotEmpty() }?.joinToString("/") ?: "?"
    val rates = device.sampleRates.takeIf { it.isNotEmpty() }?.joinToString("/") ?: "cualquiera"
    return "$type «${device.productName}» canales=$channels Hz=$rates id=${device.id}"
}

/**
 * Opens every MIDI controller Android offers, as it appears, and hands each message over with
 * the time Android gives it. Nothing is asked of the user: Android shares USB MIDI by itself.
 */
class MidiWatch(
    context: Context,
    private val log: LabLog,
    /** Once a controller can be written to: after it is plugged in, or comes back from a reset. */
    private val onOpened: () -> Unit = {},
    private val onMessage: (ByteArray, Long) -> Unit,
) {
    private val manager = if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_MIDI)) {
        context.getSystemService(MidiManager::class.java)
    } else {
        null
    }
    private val handler = Handler(Looper.getMainLooper())
    private val open = LinkedHashMap<Int, MidiDevice>()
    private val inputs = LinkedHashMap<Int, MidiInputPort>()

    val available get() = manager != null

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            log.add("midi", "aparece ${name(device)}")
            openDevice(device)
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            log.add("midi", "desaparece ${name(device)}")
            inputs.remove(device.id)?.runCatching { close() }
            open.remove(device.id)?.runCatching { close() }
        }
    }

    /** What is open, for the screen. */
    fun names(): List<String> = open.values.map { name(it.info) }

    fun start() {
        val manager = manager ?: run {
            log.add("midi", "este móvil no tiene MIDI")
            return
        }
        @Suppress("DEPRECATION")
        manager.registerDeviceCallback(callback, handler)
        @Suppress("DEPRECATION")
        val devices = manager.devices
        log.add("midi", "al empezar: ${devices.size} dispositivo(s)")
        devices.forEach(::openDevice)
    }

    fun stop() {
        manager?.unregisterDeviceCallback(callback)
        inputs.values.forEach { it.runCatching { close() } }
        open.values.forEach { it.runCatching { close() } }
        inputs.clear()
        open.clear()
    }

    /** To every controller open: lights, or the question of where the faders are. */
    fun send(bytes: ByteArray) {
        if (inputs.isEmpty()) log.add("midi", "no hay a quién mandar ${bytes.hex()}")
        inputs.values.forEach { port ->
            runCatching { port.send(bytes, 0, bytes.size) }.onFailure { log.add("midi", "no se pudo mandar: $it") }
        }
    }

    private fun openDevice(info: MidiDeviceInfo) {
        val manager = manager ?: return
        if (info.id in open) return
        log.add("midi", "abriendo ${name(info)} entradas=${info.inputPortCount} salidas=${info.outputPortCount}")
        manager.openDevice(info, { device ->
            if (device == null) {
                log.add("midi", "no se pudo abrir ${name(info)}")
                return@openDevice
            }
            open[info.id] = device
            for (port in 0 until info.outputPortCount) {
                val parser = MidiParser()
                device.openOutputPort(port)?.connect(object : MidiReceiver() {
                    override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
                        parser.feed(msg, offset, count).forEach { onMessage(it, timestamp) }
                    }
                })
            }
            if (info.inputPortCount > 0) device.openInputPort(0)?.let { inputs[info.id] = it }
            log.add("midi", "abierto ${name(info)}")
            onOpened()
        }, handler)
    }

    private fun name(info: MidiDeviceInfo): String {
        val p = info.properties
        val type = when (info.type) {
            MidiDeviceInfo.TYPE_USB -> "USB"
            MidiDeviceInfo.TYPE_BLUETOOTH -> "Bluetooth"
            MidiDeviceInfo.TYPE_VIRTUAL -> "virtual"
            else -> "?"
        }
        val name = p.getString(MidiDeviceInfo.PROPERTY_NAME) ?: p.getString(MidiDeviceInfo.PROPERTY_PRODUCT) ?: "sin nombre"
        return "«$name» ($type)"
    }
}
