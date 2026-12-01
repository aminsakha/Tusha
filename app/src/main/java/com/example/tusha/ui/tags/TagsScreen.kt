package com.example.tusha.ui.tags

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.tusha.R
import com.example.tusha.data.local.Tag
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.sms.Direction
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.components.*
import java.util.UUID
import kotlin.math.abs

@Composable
fun TagsScreen(ledger: Ledger, vm: TushaViewModel) {
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val busy by vm.saving.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragCenter by remember { mutableFloatStateOf(0f) }
    val groups = remember(ledger.tags) { ledger.tags.filterNot(Tag::archived).groupBy(Tag::direction) }
    val archivedTags = remember(ledger.tags) { ledger.tags.filter(Tag::archived) }
    val currentGroups by rememberUpdatedState(groups)
    val currentTags by rememberUpdatedState(ledger.tagsById)
    val targetId by remember(listState) {
        derivedStateOf {
            val source = draggedId?.let(currentTags::get) ?: return@derivedStateOf null
            val dragGroup = currentGroups[source.direction].orEmpty()
            val ids = dragGroup.mapTo(hashSetOf(), Tag::id)
            listState.layoutInfo.visibleItemsInfo
                .filter { it.key in ids }
                .minByOrNull { abs(it.offset + it.size / 2f - dragCenter) }
                ?.key as? String
        }
    }
    LaunchedEffect(draggedId) {
        val source = draggedId?.let(currentTags::get) ?: return@LaunchedEffect
        val tags = currentGroups[source.direction]?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val info = listState.layoutInfo
            val edge = (info.viewportEndOffset - info.viewportStartOffset) * 0.15f
            val top = info.viewportStartOffset + edge
            val bottom = info.viewportEndOffset - edge
            val scroll = dragCenter - dragCenter.coerceIn(top, bottom)
            if (scroll != 0f) {
                val boundary = if (scroll < 0f) tags.first() else tags.last()
                val item = info.visibleItemsInfo.firstOrNull { it.key == boundary.id }
                val step = scroll.coerceIn(-96f, 96f) * 0.2f
                val limit = item?.let { it.offset + it.size / 2f - if (step < 0f) top else bottom }
                val distance = when {
                    limit == null -> step
                    step < 0f -> step.coerceAtLeast(limit.coerceAtMost(0f))
                    else -> step.coerceAtMost(limit.coerceAtLeast(0f))
                }
                if (distance != 0f) listState.scrollBy(distance)
            }
        }
    }
    Page(state = listState) {
        item { Section("دسته‌های تراکنش", "دسته‌ها را از دستگیره بکشید. دو دستهٔ فعال اول هر جهت در اعلان‌ها نمایش داده می‌شوند.") }
        item { Button(onClick = { edit = "new" }, modifier = Modifier.fillMaxWidth()) { Text("دستهٔ جدید") } }
        for ((direction, tags) in groups.entries.sortedBy { it.key?.ordinal ?: Direction.entries.size }) {
            item { Section(directionName(direction)) }
            items(tags, key = { it.id }) { tag ->
                val dragged = tag.id == draggedId
                val isTarget = draggedId != null && targetId == tag.id
                val index = tags.indexOf(tag)
                val handleColor = MaterialTheme.colorScheme.onSurfaceVariant
                val container = LocalPinnableContainer.current
                SwipeToArchive(
                    modifier = if (dragged) Modifier.zIndex(1f).graphicsLayer {
                        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tag.id }
                        if (item != null) translationY = dragCenter - item.offset - item.size / 2f
                    } else Modifier.animateItem(),
                    busy = busy,
                    enabled = draggedId == null,
                    onArchive = { vm.archiveTag(tag.id) },
                ) {
                    Panel(
                        color = if (isTarget || dragged) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tag.name, style = MaterialTheme.typography.titleMedium)
                                if (tag.favorite) Text("محبوب", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { edit = tag.id }) { Text("ویرایش") }
                            Canvas(
                                Modifier.size(48.dp).semantics {
                                    contentDescription = "تغییر جایگاه ${tag.name}"
                                    customActions = if (busy) emptyList() else listOfNotNull(
                                        tags.getOrNull(index - 1)?.let { previous ->
                                            CustomAccessibilityAction("انتقال به بالا") { vm.moveTag(tag.id, previous.id); true }
                                        },
                                        tags.getOrNull(index + 1)?.let { next ->
                                            CustomAccessibilityAction("انتقال به پایین") { vm.moveTag(tag.id, next.id); true }
                                        },
                                    )
                                }.pointerInput(tag.id, busy, container) {
                                    if (busy) return@pointerInput
                                    var pin: PinnableContainer.PinnedHandle? = null
                                    try {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tag.id }
                                                if (item != null && draggedId == null) {
                                                    pin = container?.pin()
                                                    dragCenter = item.offset + item.size / 2f
                                                    draggedId = tag.id
                                                }
                                            },
                                            onVerticalDrag = { change, delta ->
                                                if (draggedId == tag.id) {
                                                    change.consume()
                                                    dragCenter += delta
                                                }
                                            },
                                            onDragEnd = {
                                                if (draggedId == tag.id) {
                                                    val target = targetId
                                                    draggedId = null
                                                    if (target != null && target != tag.id) vm.moveTag(tag.id, target)
                                                }
                                                pin?.release()
                                                pin = null
                                            },
                                            onDragCancel = {
                                                if (draggedId == tag.id) draggedId = null
                                                pin?.release()
                                                pin = null
                                            },
                                        )
                                    } finally {
                                        if (draggedId == tag.id) draggedId = null
                                        pin?.release()
                                    }
                                },
                            ) {
                                val halfWidth = 8.dp.toPx()
                                val gap = 3.dp.toPx()
                                for (y in listOf(center.y - gap, center.y + gap)) {
                                    drawLine(handleColor, Offset(center.x - halfWidth, y),
                                        Offset(center.x + halfWidth, y), 2.dp.toPx(), StrokeCap.Round)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (archivedTags.isNotEmpty()) {
            item {
                OutlinedButton(
                    onClick = { showArchived = !showArchived },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (showArchived) "پنهان کردن دسته‌های بایگانی‌شده" else "دسته‌های بایگانی‌شده") }
            }
            if (showArchived) items(archivedTags, key = { "archived-${it.id}" }) { tag ->
                Panel(Modifier.animateItem()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tag.name, style = MaterialTheme.typography.titleMedium)
                            Text(directionName(tag.direction), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { edit = tag.id }, enabled = !busy) { Text("ویرایش") }
                    }
                }
            }
        }
    }
    edit?.let { id ->
        val existing = ledger.tagsById[id]
        val newId = rememberSaveable(id) { UUID.randomUUID().toString() }
        var name by rememberSaveable(id) { mutableStateOf(existing?.name.orEmpty()) }
        var favorite by rememberSaveable(id) { mutableStateOf(existing?.favorite ?: false) }
        var archived by rememberSaveable(id) { mutableStateOf(existing?.archived ?: false) }
        var direction by rememberSaveable(id) { mutableStateOf(if (existing == null) Direction.DEBIT else existing.direction) }
        AlertDialog(
            onDismissRequest = { edit = null }, title = { Text(if (existing == null) "دستهٔ جدید" else "ویرایش دسته") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TushaTextField(name, { name = it.take(40) }, label = { Text("نام دسته") }, singleLine = true)
                    Select("", direction, Direction.entries + listOf(null), ::directionName) { direction = it }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("محبوب", Modifier.weight(1f)); Switch(favorite, { favorite = it }, enabled = !archived)
                    }
                    if (existing != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("بایگانی", Modifier.weight(1f)); Switch(archived, { archived = it })
                    }
                }
            },
            confirmButton = { Button(onClick = {
                vm.saveTag(Tag(existing?.id ?: newId, name, favorite, archived, direction)) { edit = null }
            }, enabled = !busy && name.isNotBlank()) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("انصراف") } },
        )
    }
}

@Composable
private fun SwipeToArchive(
    modifier: Modifier,
    busy: Boolean,
    enabled: Boolean,
    onArchive: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { it * 0.6f })
    LaunchedEffect(busy) {
        if (!busy && state.settledValue != SwipeToDismissBoxValue.Settled) state.reset()
    }
    SwipeToDismissBox(
        state = state,
        modifier = modifier.clip(MaterialTheme.shapes.large).semantics {
            if (enabled && !busy) {
                customActions = listOf(CustomAccessibilityAction("بایگانی دسته") { onArchive(); true })
            }
        },
        enableDismissFromEndToStart = false,
        gesturesEnabled = enabled && !busy,
        onDismiss = { if (!busy) onArchive() },
        backgroundContent = {
            if (state.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(start = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
    ) { content() }
}

private fun directionName(direction: Direction?) = when (direction) {
    Direction.DEBIT -> "برداشت"
    Direction.CREDIT -> "واریز"
    null -> "واریز و برداشت"
}
