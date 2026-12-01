package com.example.tusha.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.tusha.R
import com.example.tusha.data.sms.Bank

private data class BankColors(val tint: Color, val border: Color)

private val bankColors = mapOf(
    Bank.PASARGAD to BankColors(Color(0xFFFFEBC2), Color(0xFFE6CE99)),
    Bank.WEPOD to BankColors(Color(0xFFD8F4E6), Color(0xFFB8DDC8)),
    Bank.BLU to BankColors(Color(0xFFDDEEFF), Color(0xFFBCD6EE)),
)

@Composable
fun BankCard(bank: Bank, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val brand = bankColors[bank]
    val start = colors.surfaceContainerLowest
    val dark = start.luminance() < 0.1f
    val tint = when {
        brand == null -> colors.surfaceContainerLow
        dark -> lerp(start, brand.tint, 0.14f)
        else -> brand.tint
    }
    val gradient = Brush.linearGradient(listOf(start, start, tint))
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = start,
        contentColor = colors.onSurface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, if (dark) colors.outlineVariant else brand?.border ?: colors.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        val card = Modifier.fillMaxWidth().background(gradient)
        val interaction = if (onClick == null) card else card.clickable(role = Role.Button, onClick = onClick)
        Column(interaction.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
fun BankLogo(bank: Bank, size: Dp = 46.dp) {
    val logo = when (bank) {
        Bank.PASARGAD -> R.drawable.bank_pasargad
        Bank.WEPOD -> R.drawable.bank_wepod
        Bank.BLU -> R.drawable.bank_blu
        Bank.CASH, Bank.OTHER -> null
    }
    Surface(
        modifier = Modifier.size(size),
        shape = MaterialTheme.shapes.small,
        color = if (logo != null) Color.White else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        if (logo != null) {
            Image(painterResource(logo), contentDescription = null, contentScale = ContentScale.Fit)
        } else {
            Box(contentAlignment = Alignment.Center) {
                Glyph(if (bank == Bank.CASH) R.drawable.ic_notification else R.drawable.ic_history)
            }
        }
    }
}
