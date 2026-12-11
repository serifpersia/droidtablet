package com.serifpersia.droidtablet.hid

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.serifpersia.droidtablet.BuildConfig
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import timber.log.Timber
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption

class HidGadgetService : RootService() {
    init {
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
            Shell.enableVerboseLogging = true
        }
    }

    private val messenger: Messenger = Messenger(
        Handler(Looper.getMainLooper(), Handler.Callback { message -> handle(message) })
    )

    private fun handle(message: Message): Boolean {
        if (message.what != MSG_CREATE) {
            Timber.w("Ignoring unsupported gadget message: ${message.what}")
            return false
        }

        val config = readConfig(message) ?: return false

        try {
            GadgetBuilder(config).enable()
        } catch (e: Exception) {
            Timber.e(e, "Gadget setup failed")
        }

        return true
    }

    private fun readConfig(message: Message): GadgetConfig? {
        val data = message.data.apply {
            classLoader = GadgetConfig::class.java.classLoader
        }

        val config: GadgetConfig? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelable(KEY_CONFIG, GadgetConfig::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelable(KEY_CONFIG)
        }

        if (config == null) {
            Timber.e("Gadget request arrived without a config")
        }

        return config
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    companion object {
        const val MSG_CREATE = 1
        const val KEY_CONFIG = "gadget_config"
    }
}

private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

// Generic boot keyboard plus consumer-control report descriptor.
private val KEYBOARD_DESCRIPTOR = bytes(
    0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01, 0x75, 0x01, 0x95, 0x08, 0x05, 0x07, 0x19, 0xE0,
    0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x81, 0x02, 0x75, 0x01, 0x95, 0x08, 0x81, 0x03, 0x95, 0x02,
    0x75, 0x08, 0x15, 0x00, 0x25, 0xFF, 0x05, 0x07, 0x19, 0x00, 0x29, 0xFF, 0x81, 0x00, 0xC0, 0x05,
    0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, 0x02, 0x75, 0x10, 0x95, 0x01, 0x26, 0xFF, 0x07, 0x19, 0x00,
    0x2A, 0xFF, 0x07, 0x81, 0x00, 0xC0
)

// Absolute pointer (tablet) descriptor: buttons, 16-bit X/Y in the 0..32767 range.
private val TOUCHPAD_DESCRIPTOR = bytes(
    0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x01, 0x09, 0x01, 0xA1, 0x00, 0x05, 0x09, 0x19, 0x01,
    0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02, 0x95, 0x01, 0x75, 0x05,
    0x81, 0x03, 0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x00, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95,
    0x02, 0x81, 0x02, 0xC0, 0xC0
)

private class GadgetBuilder(private val config: GadgetConfig) {
    private val rootDir = File("/config/usb_gadget")
    private val gadgetDir = pickGadgetDir()
    private val udcFile = File(gadgetDir, "UDC")
    private val configsDir = File(gadgetDir, "configs/b.1")
    private val functionsDir = File(gadgetDir, "functions")

    private val hidFunctions = listOf(
        HidFunction("hid.keyboard", protocol = 1, subclass = 1, reportLength = 4, descriptor = KEYBOARD_DESCRIPTOR),
        HidFunction("hid.touchpad", protocol = 0, subclass = 0, reportLength = 6, descriptor = TOUCHPAD_DESCRIPTOR),
    )

    private class HidFunction(
        val name: String,
        val protocol: Int,
        val subclass: Int,
        val reportLength: Int,
        val descriptor: ByteArray,
    )

    fun enable() {
        if (isAlreadySetUp() && File("/dev/hidg1").exists()) {
            Timber.i("HID gadget is already configured")
            return
        }

        // Avoid deleting functions (hidg_unbind panic seen on this kernel). But we must
        // rebind UDC when /dev/hidg* nodes are missing, or the kernel won't create them.
        ensureStrings()
        hidFunctions.forEach { ensureFunction(it) }
        attachToConfiguration()

        val bound = runCatching { udcFile.readText().trim() }.getOrNull().orEmpty()
        val needRebind = !File("/dev/hidg1").exists()
        if (needRebind && bound.isNotEmpty()) setController("")
        val active = runCatching { udcFile.readText().trim() }.getOrNull().orEmpty()
        if (active.isEmpty()) {
            val controller = currentController()
            if (controller.isNotEmpty()) setController(controller)
        }
    }

    private fun pickGadgetDir(): File {
        val candidates = buildList {
            if (config.gadgetFsPath.isNotBlank()) add(File(config.gadgetFsPath))
            add(File(rootDir, "g1"))
            add(File(rootDir, "g2"))
        }

        candidates.firstOrNull { it.isDirectory }?.let { return it }

        val dirs = rootDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        return dirs.firstOrNull { File(it, "UDC").isFile } ?: dirs.firstOrNull() ?: candidates.first()
    }

    private fun isAlreadySetUp(): Boolean {
        val functionsReady = hidFunctions.all { fn ->
            val length = runCatching {
                File(functionsDir, "${fn.name}/report_length").readText().trim().toInt()
            }.getOrNull()

            length == fn.reportLength &&
                Files.isSymbolicLink(File(configsDir, fn.name).toPath()) &&
                File(functionsDir, fn.name).isDirectory
        }

        val activeController = runCatching { udcFile.readText().trim() }.getOrNull()

        return functionsReady && udcFile.isFile && !activeController.isNullOrEmpty()
    }

    private fun ensureFunction(fn: HidFunction) {
        val dir = File(functionsDir, fn.name)
        dir.mkdirs()

        writeIfDifferent(File(dir, "protocol"), fn.protocol.toString())
        writeIfDifferent(File(dir, "subclass"), fn.subclass.toString())
        runCatching {
            if (File(dir, "interval_fs").exists()) {
                writeIfDifferent(File(dir, "interval_fs"), "1")
                writeIfDifferent(File(dir, "interval_hs"), "4")
            } else if (File(dir, "interval").exists()) {
                writeIfDifferent(File(dir, "interval"), "1")
            }
        }
        runCatching { writeIfDifferent(File(dir, "no_out_endpoint"), "1") }
            .onFailure { Timber.w(it, "Could not disable OUT endpoint for ${fn.name}") }
        writeIfDifferent(File(dir, "report_length"), fn.reportLength.toString())

        val desc = File(dir, "report_desc")
        val current = runCatching { desc.readBytes() }.getOrNull()
        if (current == null || !current.contentEquals(fn.descriptor)) {
            desc.writeBytes(fn.descriptor)
        }
    }

    private fun ensureStrings() {
        val stringsDir = File(gadgetDir, "strings/0x409")
        runCatching { stringsDir.mkdirs() }
        runCatching { writeIfDifferent(File(stringsDir, "manufacturer"), "serifpersia") }
        runCatching { writeIfDifferent(File(stringsDir, "product"), "DroidTablet HID") }
    }

    private fun writeIfDifferent(file: File, value: String) {
        val current = runCatching { file.readText().trim() }.getOrNull()
        if (current != value) file.writeText(value)
    }

    private fun attachToConfiguration() {
        configsDir.mkdirs()

        for (fn in hidFunctions) {
            val link = File(configsDir, fn.name)
            if (link.exists()) continue

            runCatching {
                Files.createSymbolicLink(link.toPath(), File(functionsDir, fn.name).toPath())
            }.onFailure { Timber.w(it, "Could not link ${fn.name} into the USB configuration") }
        }
    }

    private fun detachConfigLinks(): List<Pair<File, File>> {
        configsDir.mkdirs()
        val saved = mutableListOf<Pair<File, File>>()

        configsDir.listFiles()?.forEach { entry ->
            if (!Files.isSymbolicLink(entry.toPath())) return@forEach

            runCatching {
                val target = entry.toPath().toRealPath().toFile()
                Files.deleteIfExists(entry.toPath())
                saved += entry to target
            }.onFailure { Timber.w(it, "Could not detach configuration link ${entry.name}") }
        }

        return saved
    }

    private fun restore(links: List<Pair<File, File>>) {
        links.forEach { (link, target) ->
            runCatching {
                Files.createSymbolicLink(link.toPath(), target.toPath())
            }.onFailure { Timber.e(it, "Could not restore configuration link ${link.name}") }
        }
    }

    private fun setController(name: String) {
        val text = name.ifEmpty { "\n" }
        Files.write(
            udcFile.toPath(),
            text.toByteArray(),
            StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.SYNC,
        )
    }

    private fun currentController(): String {
        val controllers = File("/sys/class/udc").listFiles()?.toList().orEmpty()
        if (controllers.isEmpty()) return ""
        if (controllers.size == 1) return controllers.first().name

        val linked = controllers.filter { Files.isSymbolicLink(it.toPath()) }
        return (linked.firstOrNull() ?: controllers.first()).name
    }
}
