package dev.hearth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType

/** A labelled single or multi line text box in the Hearth style. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    secret: Boolean = false,
    number: Boolean = false,
    lines: Int = 1,
    mono: Boolean = false,
    /** When set, the box keeps its own text (reset when the key changes) so slow saves never move the cursor. */
    key: Any? = null,
) {
    var local by remember(key) { mutableStateOf(value) }
    val shown = if (key != null) local else value
    val change: (String) -> Unit = { local = it; onChange(it) }
    Column(modifier) {
        Text(label, style = HearthType.Label)
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(HearthColors.Card2, HearthShapeSmall)
                .border(1.dp, HearthColors.Border2, HearthShapeSmall).padding(horizontal = 14.dp, vertical = 13.dp),
        ) {
            val style = (if (mono) HearthType.Mono else HearthType.Body).copy(color = HearthColors.Text)
            if (shown.isEmpty() && hint != null) Text(hint, style = style.copy(color = HearthColors.Faint))
            BasicTextField(
                shown, change, Modifier.fillMaxWidth(),
                textStyle = style, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else lines + 4,
                cursorBrush = SolidColor(HearthColors.Mint),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = when { secret -> KeyboardType.Password; number -> KeyboardType.Number; else -> KeyboardType.Text }),
            )
        }
    }
}
