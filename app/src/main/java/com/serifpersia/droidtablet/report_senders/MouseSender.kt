package com.serifpersia.droidtablet.report_senders

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue

class MouseSender(val devicePath: String) {
    private val queue = ArrayBlockingQueue<ByteArray>(1)

    @Volatile private var stream: FileOutputStream? = null

    suspend fun start(onSuccess: () -> Unit, onException: (e: IOException) -> Unit) = withContext(Dispatchers.IO) {
        while (true) {
            deliver(queue.take(), onSuccess, onException)
        }
    }

    fun sendAbsoluteReport(x: Short, y: Short) {
        sendButton(button = 0, x = x, y = y)
    }

    fun sendButton(button: Int, x: Short, y: Short) {
        val clampedX = x.toInt().coerceIn(0, 32767)
        val clampedY = y.toInt().coerceIn(0, 32767)

        val report = byteArrayOf(
            0x01,
            (button and 0x07).toByte(),
            clampedX.toLowByte(),
            clampedX.toHighByte(),
            clampedY.toLowByte(),
            clampedY.toHighByte(),
        )

        // Capacity of one: a newer report replaces one that hasn't been sent yet.
        queue.clear()
        queue.offer(report)
    }

    private fun deliver(report: ByteArray, onSuccess: () -> Unit, onException: (e: IOException) -> Unit) {
        var lastError: IOException? = null

        try {
            write(report)
            onSuccess()
            return
        } catch (e: IOException) {
            lastError = e
            resetStream()

            if (!isTransient(e)) {
                onException(e)
                return
            }
        }

        repeat(20) {
            Thread.sleep(100)
            try {
                write(report)
                onSuccess()
                return
            } catch (e: IOException) {
                lastError = e
                resetStream()
            }
        }

        onException(lastError ?: FileNotFoundException("Could not write to $devicePath after 20 retries"))
    }

    private fun write(report: ByteArray) {
        val out = stream ?: FileOutputStream(devicePath).also { stream = it }
        out.write(report)
        out.flush()
    }

    private fun resetStream() {
        runCatching { stream?.close() }
        stream = null
    }

    private fun isTransient(e: IOException): Boolean {
        if (e is FileNotFoundException) return true

        val errno = (e.cause as? android.system.ErrnoException)?.errno ?: return false
        val name = android.system.OsConstants.errnoName(errno)

        return name == "ENODEV" || name == "ENXIO" || name == "ESHUTDOWN" || name == "EIO"
    }

    private fun Int.toLowByte(): Byte = toByte()

    private fun Int.toHighByte(): Byte = (shr(8) and 0xFF).toByte()
}
