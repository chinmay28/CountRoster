package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinmay28.countroster.core.backup.JsJson
import io.github.chinmay28.countroster.core.domain.TrackerField
import io.github.chinmay28.countroster.core.ui.FieldAnswers

/**
 * EntryFieldsInput.tsx: one control per custom field — pills for a choice
 * or a flag, a number box, a text box. Every one can be left blank: no field
 * is ever mandatory. Tapping a selected pill clears it again.
 */
@Composable
fun FieldsInput(fields: List<TrackerField>, answers: Map<String, Any?>, onChange: (Map<String, Any?>) -> Unit, accent: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (f in fields) {
            val current = answers[f.id]
            val set: (Any?) -> Unit = { v -> onChange(answers + (f.id to v)) }
            when (f.kind) {
                "choice" -> Column {
                    FieldLabel(f.name)
                    Flow {
                        f.options.forEachIndexed { i, o ->
                            Pill(o.label, current == o.id, { set(if (current == o.id) null else o.id) }, FieldAnswers.sliceColor(o.color, i))
                        }
                    }
                }
                "flag" -> Column {
                    FieldLabel(f.name)
                    Flow {
                        val on = (current as? Number)?.toDouble()
                        Pill("Yes", on == 1.0, { set(if (on == 1.0) null else 1) }, accent)
                        Pill("No", on == 0.0, { set(if (on == 0.0) null else 0) }, accent)
                    }
                }
                "number" -> Field(
                    f.name + (f.unit?.let { " ($it)" } ?: ""),
                    (current as? Number)?.let { JsJson.numberString(it.toDouble()) } ?: (current as? String).orEmpty(),
                    { s -> set(s.ifBlank { null }) },
                    number = true,
                )
                else -> Field(f.name, (current as? String).orEmpty(), { set(it.ifEmpty { null }) })
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = LocalTokens.current.muted))
}

/** Number answers are edited as text; turn them into numbers for the log/patch body. */
fun normalizeAnswers(fields: List<TrackerField>, answers: Map<String, Any?>): Map<String, Any?> =
    answers.mapValues { (id, v) ->
        if (v is String && fields.firstOrNull { it.id == id }?.kind == "number") v.trim().toDoubleOrNull() ?: v else v
    }
