package com.serifpersia.droidtablet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.serifpersia.droidtablet.input_views.Touchpad

@Composable
private fun DarkDialog(title: String, text: String, confirm: String, dismiss: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        containerColor = DT.Surface,
        titleContentColor = DT.Text,
        textContentColor = DT.Muted,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = DT.Pink) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss, color = DT.Muted) } },
        onDismissRequest = onDismiss
    )
}

@Composable
fun MainScreen() {
    DroidTabletTheme {
        val mainViewModel: MainViewModel = viewModel()
        val uiState = mainViewModel.uiState.collectAsState().value

        if (!uiState.showPad) {
            ConnectionScreen(mainViewModel)
            return@DroidTabletTheme
        }

        Box(modifier = Modifier.fillMaxSize().background(DT.Bg)) {
            Touchpad(mainViewModel)

            if (uiState.mode == InputMode.USB && uiState.missingCharacterDevice) {
                DarkDialog(
                    title = "Create HID gadget?",
                    text = "Create HID gadget for absolute tablet?\n\n",
                    confirm = "Create",
                    dismiss = "Back",
                    onConfirm = { mainViewModel.createGadget() },
                    onDismiss = { mainViewModel.closePad() }
                )
            } else if (uiState.mode == InputMode.USB && uiState.isCharacterDevicePermissionsBroken != null) {
                val p = uiState.isCharacterDevicePermissionsBroken.orEmpty()
                DarkDialog(
                    title = "Fix HID permissions?",
                    text = "SELinux/permissions block $p. Fix with root?",
                    confirm = "Fix",
                    dismiss = "Back",
                    onConfirm = { mainViewModel.fixCharacterDevicePermissions(p) },
                    onDismiss = { mainViewModel.closePad() }
                )
            }
        }
    }
}
