package com.example.tusha.ui.reports

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.tusha.data.finance.Totals
import com.example.tusha.R
import com.example.tusha.ui.components.Glyph
import com.example.tusha.data.finance.dateLabel
import com.example.tusha.data.finance.toman
import com.example.tusha.ui.theme.*
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Scroll
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerVisibilityListener
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.TextComponent
import com.patrykandpatrick.vico.compose.common.vicoTheme
import com.patrykandpatrick.vico.compose.pie.PieChart
import com.patrykandpatrick.vico.compose.pie.PieChartHost
import com.patrykandpatrick.vico.compose.pie.PieSize
import com.patrykandpatrick.vico.compose.pie.data.PieChartModelProducer
import com.patrykandpatrick.vico.compose.pie.data.pieModel
import com.patrykandpatrick.vico.compose.pie.rememberPieChart
import java.math.BigInteger
import java.time.LocalDate

private val incomeColor = Color(0xFF538444)
private val expenseColor = Magenta
private val palette = listOf(incomeColor, Sky, Sun, Magenta, Color(0xFF6371A9), Leaf)

@Composable
fun Trend(values: List<Pair<LocalDate, Totals>>) {
    if (values.none { it.second.income.signum() > 0 || it.second.expense.signum() > 0 }) {
        Text("برای این بازه تراکنش تأییدشده‌ای وجود ندارد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(values) {
        producer.runTransaction {
            columnModel {
                val days = values.map { it.first.toEpochDay() }
                series(days, values.map { it.second.income.toBigDecimal().movePointLeft(1) })
                series(days, values.map { it.second.expense.toBigDecimal().movePointLeft(1) })
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Legend("درآمد", incomeColor)
        Legend("هزینه", expenseColor)
    }
    ProvideVicoTheme(vicoTheme.copy(columnCartesianLayerColors = listOf(incomeColor, expenseColor))) {
        val style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        var selectedDay by remember { mutableStateOf<LocalDate?>(null) }
        val markerListener = remember {
            object : CartesianMarkerVisibilityListener {
                override fun onShown(marker: CartesianMarker, targets: List<CartesianMarker.Target>) {
                    selectedDay = targets.firstOrNull()?.x?.toLong()?.let(LocalDate::ofEpochDay)
                }

                override fun onUpdated(marker: CartesianMarker, targets: List<CartesianMarker.Target>) {
                    onShown(marker, targets)
                }

                override fun onHidden(marker: CartesianMarker) {
                    selectedDay = null
                }
            }
        }
        val selected = values.firstOrNull { it.first == selectedDay }
        Box {
            // Vico 3.3.1 maps pointer X in the opposite direction from RTL columns.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                CartesianChartHost(
                    chart = rememberCartesianChart(
                        rememberColumnCartesianLayer(columnCollectionSpacing = 9.dp),
                        marker = trendMarker,
                        markerVisibilityListener = markerListener,
                        markerController = CartesianMarkerController.rememberToggleOnTap(),
                        bottomAxis = HorizontalAxis.rememberBottom(
                            label = remember(style) { TextComponent(textStyle = style) },
                            valueFormatter = remember { CartesianValueFormatter { _, x, _ ->
                                dateLabel(LocalDate.ofEpochDay(x.toLong())).substringAfter('/')
                            } },
                            itemPlacer = HorizontalAxis.ItemPlacer.aligned(
                                spacing = { if (values.size > 35) 3 else (values.size + 5) / 6 },
                            ),
                            guideline = null,
                        ),
                    ),
                    modelProducer = producer,
                    scrollState = rememberVicoScrollState(scrollEnabled = values.size > 35, initialScroll = Scroll.Absolute.End),
                    modifier = Modifier.fillMaxWidth(),
                    chartAreaHeight = 150.dp,
                )
            }
            TrendTooltip(selected, Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
        }
    }
}

private val trendMarker = object : CartesianMarker {}

@Composable
private fun TrendTooltip(selection: Pair<LocalDate, Totals>?, modifier: Modifier) {
    var lastSelection by remember { mutableStateOf(selection) }
    SideEffect { if (selection != null) lastSelection = selection }
    AnimatedVisibility(
        visible = selection != null,
        modifier = modifier,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(100)),
    ) {
        val (day, totals) = selection ?: lastSelection ?: return@AnimatedVisibility
        val shape = MaterialTheme.shapes.medium
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.inverseOnSurface) {
            // Keep the overlay transparent to touch so the chart can receive taps beneath it.
            Column(
                Modifier
                    .shadow(2.dp, shape)
                    .background(MaterialTheme.colorScheme.inverseSurface, shape)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(dateLabel(day), style = MaterialTheme.typography.labelMedium)
                Text("درآمد · ${toman(totals.income)} تومان", style = MaterialTheme.typography.labelMedium)
                Text("هزینه · ${toman(totals.expense)} تومان", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
fun Categories(
    values: List<Pair<String, BigInteger>>,
    onCategory: ((String, List<String>) -> Unit)? = null,
) {
    if (values.isEmpty()) {
        Text("هزینهٔ تأییدشده‌ای در این بازه ثبت نشده است.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val producer = remember { PieChartModelProducer() }
    val slices = remember(values) {
        if (values.size <= palette.size) values else values.take(palette.size - 1) +
            ("دسته‌های دیگر" to values.drop(palette.size - 1).fold(BigInteger.ZERO) { sum, pair -> sum + pair.second })
    }
    LaunchedEffect(slices) {
        producer.runTransaction { pieModel { series(slices.map { it.second }) } }
    }
    PieChartHost(
        chart = rememberPieChart(
            sliceProvider = PieChart.SliceProvider.series(palette.map { PieChart.Slice(Fill(it)) }),
            innerSize = PieSize.Inner.fixed(90.dp), spacing = 3.dp,
        ),
        modelProducer = producer,
        modifier = Modifier.fillMaxWidth().height(154.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        slices.forEachIndexed { index, (name, value) ->
            val row = Modifier.fillMaxWidth()
            val action = if (onCategory == null) row else row
                .clickable(role = Role.Button) {
                    val members = if (values.size > palette.size && index == slices.lastIndex) {
                        values.drop(index).map { it.first }
                    } else listOf(name)
                    onCategory(name, members)
                }
                .heightIn(min = 48.dp)
            Row(action, horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Legend(name, palette[index], Modifier.weight(1f))
                Text("${toman(value)} تومان", style = MaterialTheme.typography.labelLarge)
                if (onCategory != null) {
                    Glyph(R.drawable.ic_back, modifier = Modifier.size(18.dp).scale(-1f, 1f))
                }
            }
        }
    }
}

@Composable
private fun Legend(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
