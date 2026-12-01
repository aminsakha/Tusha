package com.example.tusha.ui.transactions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.tusha.R
import com.example.tusha.data.local.Tag
import com.example.tusha.data.sms.Direction
import com.example.tusha.ui.components.Glyph
import com.example.tusha.ui.components.Panel
import com.example.tusha.ui.components.TushaTextField

@Composable
internal fun EntryCategories(
    direction: Direction?,
    tags: List<Tag>,
    selectedId: String?,
    busy: Boolean,
    onSelect: (String) -> Unit,
    onCreate: (String, Direction, (String) -> Unit) -> Unit,
) {
    var showAll by rememberSaveable(direction) { mutableStateOf(false) }
    var adding by rememberSaveable(direction) { mutableStateOf(false) }
    var name by rememberSaveable(direction) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current

    Panel {
        Text("دسته‌بندی", style = MaterialTheme.typography.titleMedium)
        if (direction == null) {
            Text("ابتدا جهت گردش را انتخاب کنید.", style = MaterialTheme.typography.bodySmall)
            return@Panel
        }
        val visibleTags = if (showAll) tags else {
            val quickTags = tags.take(8)
            if (quickTags.any { it.id == selectedId }) quickTags
            else quickTags + tags.filter { it.id == selectedId }
        }
        FlowRow(
            Modifier.fillMaxWidth().animateContentSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visibleTags.forEach { tag ->
                FilterChip(
                    selected = tag.id == selectedId,
                    onClick = { onSelect(tag.id) },
                    enabled = !busy,
                    label = { Text(tag.name) },
                )
            }
            SuggestionChip(
                onClick = { adding = true },
                enabled = !busy && !adding,
                icon = { Glyph(R.drawable.ic_add, modifier = Modifier.size(18.dp)) },
                label = { Text("دستهٔ جدید") },
            )
        }
        if (showAll || tags.size > visibleTags.size) {
            TextButton(onClick = { showAll = !showAll }) {
                Text(if (showAll) "دسته‌های کمتر" else "همهٔ دسته‌ها")
            }
        }
        AnimatedVisibility(visible = adding) {
            val focus = remember { FocusRequester() }
            val submit: () -> Unit = {
                if (!busy && name.isNotBlank()) {
                    onCreate(name.trim(), direction) { id ->
                        onSelect(id)
                        adding = false
                        name = ""
                        keyboard?.hide()
                    }
                }
            }
            LaunchedEffect(focus) {
                focus.requestFocus()
                keyboard?.show()
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TushaTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("نام دستهٔ جدید") },
                    singleLine = true,
                    readOnly = busy,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = submit, enabled = !busy && name.isNotBlank()) { Text("افزودن") }
                    TextButton(onClick = {
                        adding = false
                        name = ""
                        keyboard?.hide()
                    }, enabled = !busy) { Text("انصراف") }
                }
            }
        }
    }
}
