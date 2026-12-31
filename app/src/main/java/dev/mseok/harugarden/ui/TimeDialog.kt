@file:OptIn(ExperimentalMaterial3Api::class)

package dev.mseok.harugarden.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime

/** A clock to pick a time from, or two number fields where a clock does not fit. [onClear] adds a way to have no time at all. */
@Composable
fun TimeDialog(initial: LocalTime, title: String, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit, clearLabel: String = "알림 끄기", onClear: (() -> Unit)? = null) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = false)
    val density = LocalDensity.current
    val roomy = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } >= 560.dp && density.fontScale < 1.5f
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            // The largest style of this app is meant for counting in a workout and does not fit the fields of the clock.
            MaterialTheme(typography = MaterialTheme.typography.run { copy(displayLarge = displayMedium.copy(fontSize = 50.sp), displayMedium = displaySmall) }) {
                val colors = TimePickerDefaults.colors(periodSelectorSelectedContainerColor = gardenColors.leafSoft, periodSelectorSelectedContentColor = gardenColors.onLeafSoft)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { if (roomy) TimePicker(state, colors = colors) else TimeInput(state, colors = colors) }
            }
        },
        confirmButton = { TextButton({ onPick(LocalTime.of(state.hour, state.minute)) }) { Text("확인") } },
        dismissButton = { Row { if (onClear != null) TextButton(onClear) { Text(clearLabel) }; TextButton(onDismiss) { Text("닫기") } } },
    )
}
