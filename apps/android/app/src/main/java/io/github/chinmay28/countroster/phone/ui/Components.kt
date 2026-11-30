package io.github.chinmay28.countroster.phone.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.ui.Format
import java.time.LocalDate
import java.time.LocalDateTime

/** `.card`: surface, hairline border, 12 px radius, 1 rem padding. */
@Composable
fun WebCard(
    modifier: Modifier = Modifier,
    topAccent: Color? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalTokens.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = t.surface,
        border = BorderStroke(1.dp, t.border),
        shadowElevation = 1.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            if (topAccent != null) Box(Modifier.fillMaxWidth().height(4.dp).background(topAccent))
            Column(Modifier.padding(padding), content = content)
        }
    }
}

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = LocalTokens.current.text), modifier = modifier)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = LocalTokens.current.text),
        modifier = modifier.padding(bottom = 8.dp),
    )
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, size: Int = 14, mono: Boolean = false) {
    Text(
        text,
        style = TextStyle(fontSize = size.sp, color = LocalTokens.current.muted, fontFamily = if (mono) Mono else null),
        modifier = modifier,
    )
}

@Composable
fun ErrorText(text: String) {
    Text(text, style = TextStyle(fontSize = 14.sp, color = LocalTokens.current.danger))
}

enum class BtnKind { DEFAULT, PRIMARY, DANGER, GHOST }

/** `.btn` and its variants. [tint] fills a primary button with a tracker's colour. */
@Composable
fun WebButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.DEFAULT,
    enabled: Boolean = true,
    small: Boolean = false,
    tint: String? = null,
) {
    val t = LocalTokens.current
    val pad = if (small) PaddingValues(horizontal = 10.dp, vertical = 2.dp) else PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    val textStyle = TextStyle(fontSize = if (small) 13.sp else 15.sp, fontWeight = if (kind == BtnKind.PRIMARY) FontWeight.SemiBold else FontWeight.Normal)
    when (kind) {
        BtnKind.PRIMARY -> Button(
            onClick, modifier, enabled = enabled, contentPadding = pad, shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = tint?.let(::hexColor) ?: t.primary,
                contentColor = tint?.let(::inkOn) ?: t.primaryInk,
            ),
        ) { Text(text, style = textStyle) }
        BtnKind.GHOST -> TextButton(onClick, modifier, enabled = enabled, contentPadding = pad) {
            Text(text, style = textStyle.copy(color = t.text))
        }
        else -> OutlinedButton(
            onClick, modifier, enabled = enabled, contentPadding = pad, shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, if (kind == BtnKind.DANGER) t.danger else t.border),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = t.surface, contentColor = if (kind == BtnKind.DANGER) t.danger else t.text),
        ) { Text(text, style = textStyle) }
    }
}

/** A labelled text input, the web's `.field`. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    number: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    error: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = minLines,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        modifier = modifier.fillMaxWidth(),
    )
}

/** A select (`<select>`): a read-only field opening a menu of [options]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Select(label: String, value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == value }?.second ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((v, text) in options) {
                DropdownMenuItem(text = { Text(text) }, onClick = { onChange(v); open = false })
            }
        }
    }
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Checkbox(checked, onChange)
        Text(label, style = TextStyle(fontSize = 15.sp, color = LocalTokens.current.text))
    }
}

/** A pill (`.pill`): selectable, tinted when on. */
@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, color: String? = null) {
    val t = LocalTokens.current
    val fill = if (selected) (color?.let(::hexColor) ?: t.primary) else t.surface
    Text(
        text,
        style = TextStyle(fontSize = 14.sp, color = if (selected) (color?.let(::inkOn) ?: t.primaryInk) else t.text),
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(fill)
            .border(1.dp, if (selected) fill else t.border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** A read-only answer chip on an entry row. */
@Composable
fun AnswerChip(text: String, color: String?) {
    val t = LocalTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).border(1.dp, t.border, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        if (color != null) Box(Modifier.size(8.dp).clip(CircleShape).background(hexColor(color)))
        Text(text, style = TextStyle(fontSize = 12.sp, color = t.muted), modifier = Modifier.padding(start = if (color != null) 4.dp else 0.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Flow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
fun Actions(content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/**
 * "When (optional)": empty means now. Opens the platform's date and time
 * pickers, like the web's datetime-local input.
 */
@Composable
fun WhenField(label: String, value: LocalDateTime?, onChange: (LocalDateTime?) -> Unit) {
    val context = LocalContext.current
    val t = LocalTokens.current
    fun pick() {
        val start = value ?: LocalDateTime.now()
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                onChange(LocalDateTime.of(y, m + 1, d, h, min))
            }, start.hour, start.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).show()
    }
    Column(Modifier.fillMaxWidth()) {
        Muted(label, size = 13)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                value?.let { Format.datetimeInputLabel(it, LocalDate.now()) } ?: "Now",
                style = TextStyle(fontSize = 15.sp, color = t.text),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).border(1.dp, t.border, RoundedCornerShape(12.dp))
                    .clickable { pick() }.padding(horizontal = 12.dp, vertical = 12.dp),
            )
            if (value != null) TextButton(onClick = { onChange(null) }) { Text("Now") }
        }
    }
}

/** A thin horizontal share bar (breakdowns, target progress). */
@Composable
fun ShareBar(ratio: Double, color: Color, modifier: Modifier = Modifier) {
    val t = LocalTokens.current
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(t.border)) {
        Box(Modifier.fillMaxWidth(ratio.coerceIn(0.0, 1.0).toFloat()).height(6.dp).background(color))
    }
}
