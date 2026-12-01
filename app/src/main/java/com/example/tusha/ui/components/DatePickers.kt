@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.tusha.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.tusha.data.finance.dateLabel
import com.example.tusha.data.finance.DateWindow
import com.example.tusha.data.finance.gregorian
import com.example.tusha.data.finance.jalali
import com.example.tusha.data.finance.Tehran
import io.github.faridsolgi.date_picker.view.PersianDatePicker
import io.github.faridsolgi.date_picker.view.rememberPersianDatePickerState
import io.github.faridsolgi.date_range_picker.PersianDateRangePicker
import io.github.faridsolgi.date_range_picker.rememberPersianDateRangePickerState
import io.github.faridsolgi.persiandatetime.domain.PersianDateTime
import io.github.faridsolgi.share.PersianDatePickerDialog
import java.time.LocalDate

private fun LocalDate.toPicker(): PersianDateTime? {
    val j = jalali(this)
    return runCatching { PersianDateTime(j.jalaliYear, j.jalaliMonth, j.jalaliDay) }.getOrNull()
}

private fun PersianDateTime.toGregorian() = gregorian(year, month, day)

@Composable
fun ChooseDate(selected: LocalDate?, onDismiss: () -> Unit, onSelect: (LocalDate) -> Unit) {
    val state = rememberPersianDatePickerState(initialSelectedDate = selected?.toPicker(),
        initialDisplayedDate = (selected ?: LocalDate.now(Tehran)).toPicker(), yearRange = 1300..1500)
    val date = state.selectedDate?.toGregorian()
    PersianDatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { date?.let(onSelect) }, enabled = date != null) { Text("انتخاب") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
    ) {
        PersianDatePicker(state = state, showModeToggle = false, headline = {
            Text(date?.let(::dateLabel) ?: "روز را انتخاب کنید", Modifier.padding(16.dp),
                style = MaterialTheme.typography.titleLarge)
        })
    }
}

@Composable
fun ChooseRange(selected: DateWindow?, onDismiss: () -> Unit, onSelect: (DateWindow) -> Unit) {
    val state = rememberPersianDateRangePickerState(
        initialSelectedStartDate = selected?.start?.toPicker(),
        initialSelectedEndDate = selected?.endExclusive?.minusDays(1)?.toPicker(),
        initialDisplayedMonth = (selected?.start ?: LocalDate.now(Tehran)).toPicker(),
        yearRange = 1300..1500,
    )
    val start = state.selectedStartDate?.toGregorian()
    val end = state.selectedEndDate?.toGregorian()
    val range = if (start != null && end != null && !end.isBefore(start)) DateWindow(start, end.plusDays(1)) else null
    PersianDatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { range?.let(onSelect) }, enabled = range != null) { Text("اعمال بازه") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
    ) {
        PersianDateRangePicker(state = state, showModeToggle = false, headline = {
            val label = when {
                range != null -> rangeLabel(range)
                start != null -> dateLabel(start)
                else -> "ابتدا و انتهای بازه را انتخاب کنید"
            }
            Text(label, Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        })
    }
}
