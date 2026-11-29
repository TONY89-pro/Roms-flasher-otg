package com.rango.flasher

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

enum class BgMode { AURORA, DARK, AMOLED }

enum class StatusKey { NO_DEVICE, ASK_PERMISSION, CONNECTED, CANT_OPEN, DETACHED }

/** Idioma global: L.t("texto en español", "text in English"). */
object L {
    var en by mutableStateOf(false)
    fun t(es: String, enText: String): String = if (en) enText else es
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.rango.flasher.USB_PERMISSION"
        private val KNOWN_PARTITIONS = listOf("boot", "init_boot", "vendor_boot", "dtbo", "recovery", "vbmeta")
    }

    private val prefs = app.getSharedPreferences("rango", Context.MODE_PRIVATE)

    var statusKey by mutableStateOf(StatusKey.NO_DEVICE)
        private set
    var connected by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    var fileName by mutableStateOf<String?>(null)
        private set
    var fileSize by mutableStateOf(0L)
        private set
    var info by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var bgMode by mutableStateOf(BgMode.AURORA)
        private set
    var partition by mutableStateOf("boot")
    val log = mutableStateListOf<String>()

    private var fileUri by mutableStateOf<Uri?>(null)
    private var device: FastbootDevice? = null
    private var usbName: String? = null

    init {
        L.en = prefs.getString("lang", null)?.let { it == "en" }
            ?: (Locale.getDefault().language != "es")
        bgMode = runCatching { BgMode.valueOf(prefs.getString("bg", "AURORA") ?: "AURORA") }
            .getOrDefault(BgMode.AURORA)
    }

    val status: String
        get() = when (statusKey) {
            StatusKey.NO_DEVICE -> L.t(
                "Conecta un teléfono en modo fastboot con un cable OTG",
                "Connect a phone in fastboot mode with an OTG cable"
            )
            StatusKey.ASK_PERMISSION -> L.t(
                "Acepta el permiso USB que aparece en pantalla",
                "Accept the USB permission prompt on screen"
            )
            StatusKey.CONNECTED -> L.t("Conectado en modo fastboot", "Connected in fastboot mode")
            StatusKey.CANT_OPEN -> L.t(
                "No pude abrir el teléfono (cierra otras apps USB y reconecta)",
                "Couldn't open the phone (close other USB apps and reconnect)"
            )
            StatusKey.DETACHED -> L.t("Teléfono desconectado", "Phone disconnected")
        }

    val canFlash: Boolean
        get() = connected && !busy && fileUri != null && partition.isNotBlank()

    private val ctx get() = getApplication<Application>()

    fun setEnglish(value: Boolean) {
        L.en = value
        prefs.edit().putString("lang", if (value) "en" else "es").apply()
    }

    fun setBg(mode: BgMode) {
        bgMode = mode
        prefs.edit().putString("bg", mode.name).apply()
    }

    fun addLog(msg: String) {
        log.add(msg)
        if (log.size > 500) repeat(100) { log.removeAt(0) }
    }

    /** Busca un teléfono en fastboot, pide permiso USB y lo abre. */
    fun refresh() {
        if (busy) return
        val manager = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        val dev = manager.deviceList.values.firstOrNull { FastbootDevice.isFastboot(it) }
        if (dev == null) {
            disconnect()
            statusKey = StatusKey.NO_DEVICE
            return
        }
        if (device != null && usbName == dev.deviceName) return
        if (!manager.hasPermission(dev)) {
            statusKey = StatusKey.ASK_PERMISSION
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(
                ctx, 0, Intent(ACTION_USB_PERMISSION).setPackage(ctx.packageName), flags
            )
            manager.requestPermission(dev, pi)
            return
        }
        val d = FastbootDevice.open(manager, dev)
        if (d == null) {
            statusKey = StatusKey.CANT_OPEN
            return
        }
        device = d
        usbName = dev.deviceName
        connected = true
        statusKey = StatusKey.CONNECTED
        launchOp(L.t("leer información", "reading info")) { loadInfo(it) }
    }

    fun onDetached() {
        disconnect()
        statusKey = StatusKey.DETACHED
    }

    private fun disconnect() {
        device?.close()
        device = null
        usbName = null
        connected = false
        info = emptyList()
    }

    private fun loadInfo(d: FastbootDevice) {
        val keys = listOf(
            "product", "variant", "current-slot", "unlocked", "is-userspace", "max-download-size"
        )
        val out = mutableListOf<Pair<String, String>>()
        for (k in keys) {
            val v = d.getVar(k)
            if (!v.isNullOrBlank()) out += k to v
        }
        info = out
    }

    private fun launchOp(title: String, block: (FastbootDevice) -> Unit) {
        val d = device
        if (d == null) {
            addLog(L.t("✖ No hay ningún teléfono conectado", "✖ No phone connected"))
            return
        }
        if (busy) return
        busy = true
        progress = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                addLog("▶ $title")
                block(d)
                addLog(L.t("✔ listo", "✔ done"))
            } catch (e: Exception) {
                addLog("✖ ${e.message ?: e.toString()}")
            } finally {
                busy = false
                progress = null
            }
        }
    }

    fun pickFile(uri: Uri) {
        var name = "imagen.img"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = c.getString(ni) ?: name
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        if (size <= 0) {
            addLog(L.t("✖ No pude leer el tamaño del archivo", "✖ Couldn't read the file size"))
            return
        }
        fileUri = uri
        fileName = name
        fileSize = size
        val guess = name.substringBeforeLast('.').lowercase()
        if (guess in KNOWN_PARTITIONS) partition = guess
    }

    private fun parseSize(s: String?): Long? {
        if (s == null) return null
        val t = s.trim()
        return if (t.startsWith("0x", true)) t.substring(2).toLongOrNull(16) else t.toLongOrNull()
    }

    fun flash() {
        val uri = fileUri ?: return
        val part = partition.trim()
        val size = fileSize
        launchOp("flash $part") { d ->
            val max = parseSize(d.getVar("max-download-size"))
            if (max != null && size > max) {
                throw FastbootException(
                    L.t(
                        "La imagen (${size / 1_048_576} MB) supera el máximo del teléfono (${max / 1_048_576} MB). Aún no se soporta trocear imágenes.",
                        "The image (${size / 1_048_576} MB) exceeds the phone's maximum (${max / 1_048_576} MB). Splitting images is not supported yet."
                    )
                )
            }
            val input = ctx.contentResolver.openInputStream(uri)
                ?: throw FastbootException(L.t("No pude abrir el archivo", "Couldn't open the file"))
            input.use { d.download(it, size) { sent -> progress = sent.toFloat() / size } }
            addLog(L.t("Escribiendo en $part…", "Writing to $part…"))
            val r = d.command("flash:$part", 120_000) { addLog(it) }
            if (r.status != "OKAY") throw FastbootException(r.text.ifBlank { "FAIL" })
        }
    }

    fun reboot(cmd: String) = launchOp(cmd) { d ->
        try {
            d.command(cmd, 5_000) { addLog(it) }
        } finally {
            disconnect()
        }
    }

    fun getAll() = launchOp("getvar all") { d -> d.command("getvar:all", 20_000) { addLog(it) } }
}
