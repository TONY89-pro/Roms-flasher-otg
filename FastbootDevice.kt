package com.rango.flasher

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.IOException
import java.io.InputStream

class FastbootException(message: String) : IOException(message)

/** Cliente mínimo del protocolo fastboot sobre USB (clase 0xFF, subclase 0x42, protocolo 3). */
class FastbootDevice private constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val inEp: UsbEndpoint,
    private val outEp: UsbEndpoint,
) {
    data class Response(val status: String, val text: String)

    companion object {
        private const val CLASS = 0xFF
        private const val SUBCLASS = 0x42
        private const val PROTOCOL = 3

        private fun findInterface(device: UsbDevice): UsbInterface? {
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == CLASS &&
                    intf.interfaceSubclass == SUBCLASS &&
                    intf.interfaceProtocol == PROTOCOL
                ) return intf
            }
            return null
        }

        fun isFastboot(device: UsbDevice) = findInterface(device) != null

        fun open(manager: UsbManager, device: UsbDevice): FastbootDevice? {
            val intf = findInterface(device) ?: return null
            var inE: UsbEndpoint? = null
            var outE: UsbEndpoint? = null
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) inE = ep else outE = ep
                }
            }
            if (inE == null || outE == null) return null
            val conn = manager.openDevice(device) ?: return null
            if (!conn.claimInterface(intf, true)) {
                conn.close()
                return null
            }
            return FastbootDevice(conn, intf, inE, outE)
        }
    }

    fun close() {
        try {
            connection.releaseInterface(usbInterface)
        } catch (_: Exception) {
        }
        connection.close()
    }

    /** Envía un comando y espera la respuesta final (OKAY / FAIL / DATA). Los INFO llegan a [onInfo]. */
    fun command(cmd: String, timeoutMs: Long = 10_000, onInfo: (String) -> Unit = {}): Response {
        val bytes = cmd.toByteArray(Charsets.US_ASCII)
        if (bytes.size > 64) throw FastbootException(L.t("Comando demasiado largo", "Command too long"))
        writeAll(bytes, bytes.size)
        return readResponse(timeoutMs, onInfo)
    }

    fun getVar(name: String): String? {
        val r = command("getvar:$name")
        return if (r.status == "OKAY") r.text else null
    }

    /** Sube [size] bytes al teléfono (comando download). Después se usa flash:<partición>. */
    fun download(input: InputStream, size: Long, onProgress: (Long) -> Unit) {
        val r = command("download:%08x".format(size))
        if (r.status != "DATA") throw FastbootException(L.t("El teléfono rechazó la descarga: ${r.text}", "The phone rejected the download: ${r.text}"))
        val buf = ByteArray(64 * 1024)
        var sent = 0L
        while (sent < size) {
            val want = minOf(buf.size.toLong(), size - sent).toInt()
            var read = 0
            while (read < want) {
                val k = input.read(buf, read, want - read)
                if (k < 0) throw FastbootException(L.t("El archivo terminó antes de tiempo", "The file ended unexpectedly"))
                read += k
            }
            writeAll(buf, read)
            sent += read
            onProgress(sent)
        }
        val end = readResponse(60_000) {}
        if (end.status != "OKAY") throw FastbootException(L.t("Falló la descarga: ${end.text}", "Download failed: ${end.text}"))
    }

    private fun writeAll(data: ByteArray, length: Int) {
        var off = 0
        while (off < length) {
            val n = connection.bulkTransfer(outEp, data, off, length - off, 10_000)
            if (n <= 0) throw FastbootException(L.t("Error USB al enviar datos", "USB error while sending data"))
            off += n
        }
    }

    private fun readResponse(timeoutMs: Long, onInfo: (String) -> Unit): Response {
        val buf = ByteArray(512)
        var deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val n = connection.bulkTransfer(inEp, buf, buf.size, 1000)
            if (n < 4) {
                if (System.currentTimeMillis() > deadline) throw FastbootException(L.t("Tiempo de espera agotado", "Timed out"))
                continue
            }
            val status = String(buf, 0, 4, Charsets.US_ASCII)
            val text = String(buf, 4, n - 4, Charsets.US_ASCII).trim()
            when (status) {
                "INFO", "TEXT" -> {
                    onInfo(text)
                    deadline = System.currentTimeMillis() + timeoutMs
                }
                "OKAY", "FAIL", "DATA" -> return Response(status, text)
                else -> throw FastbootException(L.t("Respuesta desconocida: $status", "Unknown response: $status"))
            }
        }
    }
}
