package io.github.kurox313.roomtop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kurox313.roomtop.keyboard.KeyTarget
import io.github.kurox313.roomtop.keyboard.KeyboardController

/**
 * A text field that works with whichever keyboard is chosen in settings. With Roomtop's keyboard
 * it never summons the system one, so the two cannot fight (one cause of the "broken keyboard").
 */
@Composable
fun RoomtopTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboard: KeyboardController,
    windowId: String?,
    modifier: Modifier = Modifier,
    onSubmit: () -> Unit = {},
) {
    val shape = RoundedCornerShape(22.dp)
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val submit by rememberUpdatedState(onSubmit)
    val activeTarget by keyboard.target.collectAsState()

    if (keyboard.usesBuiltIn) {
        val target = remember {
            object : KeyTarget {
                override fun insert(text: String) = change(current + text)
                override fun backspace() {
                    if (current.isNotEmpty()) change(current.dropLast(1))
                }
                override fun enter() {
                    keyboard.hide()
                    submit()
                }
            }
        }
        DisposableEffect(Unit) {
            onDispose { if (keyboard.target.value === target) keyboard.hide() }
        }
        val focused = activeTarget === target
        Box(
            modifier
                .fillMaxWidth()
                .background(Color(0x33FFFFFF), shape)
                .border(if (focused) 2.dp else 0.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
                .clickable { keyboard.show(target, windowId) }
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Text(
                text = if (value.isEmpty()) placeholder else value + if (focused) "│" else "",
                color = if (value.isEmpty()) Color(0x99FFFFFF) else Color.White,
                fontSize = 18.sp,
                maxLines = 1,
            )
        }
    } else {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = modifier
                .fillMaxWidth()
                .background(Color(0x33FFFFFF), shape)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(placeholder, color = Color(0x99FFFFFF), fontSize = 18.sp)
                    inner()
                }
            },
        )
    }
}
