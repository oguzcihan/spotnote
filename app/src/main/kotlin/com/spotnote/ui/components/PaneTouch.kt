package com.spotnote.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput

/** Reports every new contact, before the page itself handles it. */
internal fun Modifier.onPaneTouched(onTouched: (isPen: Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.filter { it.changedToDownIgnoreConsumed() }
            if (pressed.isNotEmpty()) {
                onTouched(pressed.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser })
            }
        }
    }
}
