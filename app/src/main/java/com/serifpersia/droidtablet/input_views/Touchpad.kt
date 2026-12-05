package com.serifpersia.droidtablet.input_views

import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.serifpersia.droidtablet.DT
import com.serifpersia.droidtablet.InputMode
import com.serifpersia.droidtablet.MainViewModel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun Touchpad(mainViewModel: MainViewModel = viewModel()) {
    val ui = mainViewModel.uiState.collectAsState().value
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("osu_touchpad", android.content.Context.MODE_PRIVATE) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var activePointerId by remember { mutableIntStateOf(MotionEvent.INVALID_POINTER_ID) }
    var areaWPct by remember { mutableIntStateOf(prefs.getInt("area_w", 100).coerceIn(10, 100)) }
    var areaHPct by remember { mutableIntStateOf(prefs.getInt("area_h", 100).coerceIn(10, 100)) }
    var fps by remember { mutableFloatStateOf(0f) }
    var packets by remember { mutableIntStateOf(0) }
    var lastSec by remember { mutableStateOf(System.nanoTime()) }
    var lastX by remember { mutableIntStateOf(16383) }
    var lastY by remember { mutableIntStateOf(16383) }
    var locked by remember { mutableStateOf(prefs.getBoolean("locked", false)) }
    var burnShift by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(10 * 60_000L)
            burnShift = Offset(((-3..3).random()).toFloat(), ((-3..3).random()).toFloat())
        }
    }

    fun saveArea() { prefs.edit().putInt("area_w", areaWPct).putInt("area_h", areaHPct).apply() }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            val now = System.nanoTime()
            val dt = (now - lastSec) / 1_000_000_000f
            if (dt > 0f) { fps = packets / dt; packets = 0; lastSec = now }
        }
    }

    val view = LocalView.current
    Box(modifier = Modifier.fillMaxSize().background(DT.Bg).onSizeChanged { viewSize = it }) {
        Canvas(modifier = Modifier.fillMaxSize().pointerInteropFilter { ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                runCatching { view.requestUnbufferedDispatch(ev) }
            }
            if (viewSize.width <= 0 || viewSize.height <= 0) return@pointerInteropFilter true
            val vw = viewSize.width.toFloat(); val vh = viewSize.height.toFloat()
            val w = vw * (areaWPct / 100f); val h = vh * (areaHPct / 100f)
            val left = (vw - w) / 2f; val top = (vh - h) / 2f
            fun norm(x: Float, y: Float): Pair<Float, Float>? {
                if (x < left || x > left + w || y < top || y > top + h) return null
                return ((x - left) / w).coerceIn(0f, 1f) to ((y - top) / h).coerceIn(0f, 1f)
            }
            fun sendSample(idx: Int, down: Boolean) {
                norm(ev.getX(idx), ev.getY(idx))?.let { (nx, ny) ->
                    lastX = (nx * 32767f).roundToInt(); lastY = (ny * 32767f).roundToInt()
                    mainViewModel.sendPoint(nx, ny, down); packets++
                }
            }
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { activePointerId = ev.getPointerId(0); sendSample(0, true) }
                MotionEvent.ACTION_MOVE -> {
                    if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                        val idx = ev.findPointerIndex(activePointerId)
                        if (idx >= 0) {
                            for (h in 0 until ev.historySize) norm(ev.getHistoricalX(idx, h), ev.getHistoricalY(idx, h))?.let { (nx, ny) ->
                                lastX = (nx * 32767f).roundToInt(); lastY = (ny * 32767f).roundToInt()
                                mainViewModel.sendPoint(nx, ny, true); packets++
                            }
                            sendSample(idx, true)
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> { if (ev.getPointerId(ev.actionIndex) == activePointerId) { sendSample(ev.actionIndex, false); activePointerId = MotionEvent.INVALID_POINTER_ID } }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (activePointerId != MotionEvent.INVALID_POINTER_ID) { val idx = ev.findPointerIndex(activePointerId); if (idx >= 0) sendSample(idx, false) }; activePointerId = MotionEvent.INVALID_POINTER_ID }
            }
            true
        }) {
            val vw = size.width; val vh = size.height
            val w = vw * (areaWPct / 100f); val h = vh * (areaHPct / 100f)
            val left = (vw - w) / 2f; val top = (vh - h) / 2f
            drawRect(DT.Pink, topLeft = Offset(left, top), size = Size(w, h), style = Stroke(3f))
        }

        Text("FPS: ${"%.1f".format(fps)}  $areaWPct% x $areaHPct%", color = DT.Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopStart).padding(start = (72f + burnShift.x).coerceAtLeast(0f).dp, top = (8f + burnShift.y).coerceAtLeast(0f).dp))
        Text(if (ui.mode == InputMode.UDP) ui.udpStatus else "USB HID", color = DT.Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = (8f + burnShift.y).coerceAtLeast(0f).dp))

        if (!locked) {
            Row(modifier = Modifier.align(Alignment.TopCenter).padding(top = (8f + burnShift.y).coerceAtLeast(0f).dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val btnColors = ButtonDefaults.buttonColors(containerColor = DT.SurfaceHigh, contentColor = DT.Text)
                Button(onClick = { mainViewModel.closePad() }, colors = btnColors, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) { Text("Back") }
            }
        }

        Column(modifier = Modifier.align(Alignment.CenterStart).padding(start = (36f + burnShift.x).coerceAtLeast(0f).dp, top = burnShift.y.coerceAtLeast(0f).dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val btnColors = ButtonDefaults.buttonColors(containerColor = DT.SurfaceHigh, contentColor = DT.Text)
            val mod = Modifier.width(52.dp)
            Button(onClick = { locked = !locked; prefs.edit().putBoolean("locked", locked).apply() }, modifier = mod, colors = btnColors, contentPadding = PaddingValues(0.dp)) { Text(if (locked) "U" else "LK", fontSize = 11.sp) }
            if (!locked) {
                Button(onClick = { areaWPct = (areaWPct - 5).coerceAtLeast(10); saveArea() }, modifier = mod, colors = btnColors, contentPadding = PaddingValues(0.dp)) { Text("W-", fontSize = 11.sp) }
                Button(onClick = { areaWPct = (areaWPct + 5).coerceAtMost(100); saveArea() }, modifier = mod, colors = btnColors, contentPadding = PaddingValues(0.dp)) { Text("W+", fontSize = 11.sp) }
                Button(onClick = { areaHPct = (areaHPct - 5).coerceAtLeast(10); saveArea() }, modifier = mod, colors = btnColors, contentPadding = PaddingValues(0.dp)) { Text("H-", fontSize = 11.sp) }
                Button(onClick = { areaHPct = (areaHPct + 5).coerceAtMost(100); saveArea() }, modifier = mod, colors = btnColors, contentPadding = PaddingValues(0.dp)) { Text("H+", fontSize = 11.sp) }
            }
            val clickColors = ButtonDefaults.buttonColors(containerColor = DT.Pink, contentColor = DT.Text)
            Button(onClick = { mainViewModel.sendUsbButton(0x01, lastX.toShort(), lastY.toShort()); mainViewModel.sendUsbButton(0x00, lastX.toShort(), lastY.toShort()) }, modifier = mod, colors = clickColors, contentPadding = PaddingValues(0.dp)) { Text("L", fontSize = 12.sp) }
            Button(onClick = { mainViewModel.sendUsbButton(0x02, lastX.toShort(), lastY.toShort()); mainViewModel.sendUsbButton(0x00, lastX.toShort(), lastY.toShort()) }, modifier = mod, colors = clickColors, contentPadding = PaddingValues(0.dp)) { Text("R", fontSize = 12.sp) }
        }
    }
}
