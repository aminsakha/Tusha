package com.example.tusha.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.example.tusha.R
import com.example.tusha.data.finance.amountDisplay
import com.example.tusha.data.finance.amountOffsets
import com.example.tusha.data.finance.amountWords
import com.example.tusha.data.finance.normalizeAmount
import com.example.tusha.data.finance.parseToman
import com.example.tusha.data.finance.parseWholeToman
import com.example.tusha.data.finance.persianDigits

@Composable
fun TushaAmountTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    fractional: Boolean = false,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.headlineSmall,
) {
    val parsed = if (fractional) parseToman(value) else parseWholeToman(value)
    val invalid = value.isNotBlank() && parsed == null
    val words = when {
        parsed != null && fractional -> amountWords(parsed / 10, (parsed % 10).toInt())
        parsed != null -> amountWords(parsed)
        else -> null
    }
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TushaTextField(
            value = value,
            onValueChange = { onValueChange(normalizeAmount(it).take(30)) },
            label = { Text(label) },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = true,
            isError = invalid,
            textStyle = textStyle.copy(
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Right,
                textDirection = TextDirection.Ltr,
            ),
            leadingIcon = if (enabled && value.isNotEmpty()) ({
                IconButton(onClick = { onValueChange("") }) {
                    Surface(shape = CircleShape, color = colors.surfaceContainerHighest, contentColor = colors.onSurfaceVariant) {
                        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                            Glyph(R.drawable.ic_close, "پاک کردن مبلغ", Modifier.size(16.dp))
                        }
                    }
                }
            }) else null,
            trailingIcon = {
                Text("تومان", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge)
            },
            keyboardOptions = KeyboardOptions(keyboardType = if (fractional) KeyboardType.Decimal else KeyboardType.Number),
            visualTransformation = AmountTransformation,
        )
        val supporting = if (invalid) "مبلغ معتبر وارد کنید." else words
        if (supporting != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = if (invalid) colors.errorContainer else colors.surfaceContainerLow,
                contentColor = if (invalid) colors.onErrorContainer else colors.onSurfaceVariant,
            ) {
                Text(
                    supporting,
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private val AmountTransformation = VisualTransformation { text ->
    val value = text.text
    val display = amountDisplay(value)
    val offsets = if (display == value) OffsetMapping.Identity else {
        val (forward, reverse) = amountOffsets(value, display)
        object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = forward[offset]
            override fun transformedToOriginal(offset: Int) = reverse[offset]
        }
    }
    TransformedText(AnnotatedString(display.persianDigits()), offsets)
}
