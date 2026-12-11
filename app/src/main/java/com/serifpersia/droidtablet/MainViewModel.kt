package com.serifpersia.droidtablet

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.serifpersia.droidtablet.hid.GadgetConfig
import com.serifpersia.droidtablet.hid.HidDeviceManager
import com.serifpersia.droidtablet.hid.RootAccess
import com.serifpersia.droidtablet.net.DiscoveryClient
import com.serifpersia.droidtablet.net.RawSender
import com.serifpersia.droidtablet.report_senders.MouseSender
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

enum class InputMode { UDP, USB }

data class FoundServer(val host: String, val ip: String, val port: Int)

data class MyUiState(
    val missingCharacterDevice: Boolean = false,
    val isCharacterDevicePermissionsBroken: String? = null,
    val isDeviceUnplugged: Boolean = false,
    val mode: InputMode = InputMode.UDP,
    val udpIp: String = "",
    val udpPort: Int = 3333,
    val udpConnected: Boolean = false,
    val udpStatus: String = "UDP: disconnected",
    val discoveredServers: List<FoundServer> = emptyList(),
    val showPad: Boolean = false,
    val hidStatus: String = "USB HID: ready",
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    @Volatile private var suppressAutoConnect = false
    private val prefs = application.getSharedPreferences("osu_touchpad", android.content.Context.MODE_PRIVATE)
    private val _uiState = MutableStateFlow(
        MyUiState(
            mode = if (prefs.getBoolean("usb_mode", false)) InputMode.USB else InputMode.UDP,
            udpIp = prefs.getString("udp_ip", "") ?: "",
            udpPort = prefs.getInt("udp_port", 3333),
            showPad = prefs.getBoolean("usb_mode", false),
        )
    )
    val uiState: StateFlow<MyUiState> = _uiState.asStateFlow()

    private val devices = HidDeviceManager.getInstance(application)
    private val gadgetConfig = GadgetConfig(
        gadgetFsPath = "/config/usb_gadget/g1",
        detachExistingLinks = false,
    )

    val touchpadSender = MutableStateFlow(MouseSender(HidDeviceManager.TOUCHPAD_PATH))
    val rawSender = RawSender(application.applicationContext).apply {
        callback = object : RawSender.Callback {
            override fun onConnected(ip: String) {
                _uiState.update { it.copy(udpConnected = true, udpStatus = "UDP: connected to $ip:${it.udpPort}", showPad = true) }
            }
            override fun onDisconnected(reason: String) {
                _uiState.update { it.copy(udpConnected = false, udpStatus = "UDP: $reason") }
            }
        }
    }
    private val discovery = DiscoveryClient().apply {
        callback = object : DiscoveryClient.Callback {
            override fun onFound(host: String, ip: String, port: Int) {
                val s = _uiState.value
                if (s.mode != InputMode.UDP) return
                val found = FoundServer(host, ip, port)
                _uiState.update { st ->
                    val list = st.discoveredServers.filterNot { it.ip == ip && it.port == port } + found
                    st.copy(discoveredServers = list)
                }
                val isSaved = s.udpIp.trim() == ip && s.udpPort == port && s.udpIp.isNotBlank()
                if (isSaved && !s.udpConnected && !suppressAutoConnect) connectUdp(ip, port)
            }
        }
    }

    init {
        if (_uiState.value.mode == InputMode.UDP) discovery.start() else anyCharacterDeviceMissing()
        viewModelScope.launch {
            touchpadSender.collectLatest { sender ->
                sender.start(
                    onSuccess = { _uiState.update { it.copy(missingCharacterDevice = false, isCharacterDevicePermissionsBroken = null, isDeviceUnplugged = false) } },
                    onException = { error -> handleWriteFailure(sender.devicePath, error) },
                )
            }
        }
    }

    fun setMode(mode: InputMode) {
        prefs.edit().putBoolean("usb_mode", mode == InputMode.USB).apply()
        suppressAutoConnect = false
        _uiState.update { it.copy(mode = mode, showPad = mode == InputMode.USB) }
        if (mode == InputMode.USB) { rawSender.disconnect(); discovery.stop(); anyCharacterDeviceMissing() } else discovery.start()
    }

    fun setUdp(ip: String, port: Int) {
        prefs.edit().putString("udp_ip", ip).putInt("udp_port", port).apply()
        _uiState.update { it.copy(udpIp = ip, udpPort = port) }
    }

    fun toggleUdp() {
        val s = _uiState.value
        if (rawSender.isConnected()) {
            suppressAutoConnect = true
            rawSender.disconnect()
        } else {
            connectUdp(s.udpIp.trim(), s.udpPort)
        }
    }

    fun connectUdp(ip: String, port: Int) {
        if (ip.isEmpty()) { _uiState.update { it.copy(udpStatus = "UDP: set IP") }; return }
        suppressAutoConnect = false
        setUdp(ip, port)
        _uiState.update { it.copy(udpStatus = "UDP: connecting...") }
        rawSender.configureAndConnect(ip, port)
    }

    fun openPad() { _uiState.update { it.copy(showPad = true) } }
    fun closePad() {
        suppressAutoConnect = true
        if (_uiState.value.mode == InputMode.UDP) rawSender.disconnect()
        _uiState.update { it.copy(showPad = false, udpConnected = false) }
    }

    fun sendPoint(nx: Float, ny: Float, down: Boolean) {
        val s = _uiState.value
        if (s.mode == InputMode.UDP) {
            rawSender.sendAbsolute(nx, ny, down)
        } else {
            val x = (nx.coerceIn(0f, 1f) * 32767f).toInt().toShort()
            val y = (ny.coerceIn(0f, 1f) * 32767f).toInt().toShort()
            touchpadSender.value.sendAbsoluteReport(x, y)
        }
    }

    fun sendButton(button: Int, x: Short, y: Short) {
        if (button == 0) {
            viewModelScope.launch { delay(50); dispatchButton(0, x, y) }
        } else {
            dispatchButton(button, x, y)
        }
    }

    private fun dispatchButton(button: Int, x: Short, y: Short) {
        if (_uiState.value.mode == InputMode.USB) {
            touchpadSender.value.sendButton(button, x, y)
        } else {
            rawSender.sendButton(button, x.toInt() / 32767f, y.toInt() / 32767f)
        }
    }

    fun createGadget() {
        if (!RootAccess.available()) {
            _uiState.update { it.copy(hidStatus = "USB HID: root required") }
            return
        }
        _uiState.update { it.copy(hidStatus = "USB HID: creating...") }
        viewModelScope.launch {
            val result = devices.createGadget(gadgetConfig)
            anyCharacterDeviceMissing()
            _uiState.update { it.copy(hidStatus = "USB HID: $result") }
        }
    }

    fun fixCharacterDevicePermissions(devicePath: String) {
        if (!RootAccess.available()) {
            Timber.w("Root is required to repair character device permissions")
            return
        }

        devices.grantAccess(devicePath)
    }

    fun anyCharacterDeviceMissing(): Boolean {
        val missing = devices.anyMissing()
        _uiState.update { it.copy(missingCharacterDevice = missing) }
        return missing
    }

    private fun handleWriteFailure(devicePath: String, error: IOException) {
        when {
            error is FileNotFoundException && !File(devicePath).exists() ->
                Timber.i("Character device '$devicePath' does not exist yet")

            error.message?.contains("errno 108", ignoreCase = true) == true -> {
                Timber.i("Character device was disconnected")
                _uiState.update { it.copy(isDeviceUnplugged = true) }
            }

            error.message?.contains("permission denied", ignoreCase = true) == true -> {
                Timber.i("Character device permissions are missing")
                _uiState.update { it.copy(isCharacterDevicePermissionsBroken = devicePath) }
            }

            error.message?.contains("enxio", ignoreCase = true) == true ->
                Timber.i("Gadget is disabled while its character device still exists")

            else -> {
                Timber.e(error)
                Timber.e("Unhandled character device write error")
            }
        }
    }

    override fun onCleared() {
        discovery.stop()
        rawSender.disconnect()
        super.onCleared()
    }
}



