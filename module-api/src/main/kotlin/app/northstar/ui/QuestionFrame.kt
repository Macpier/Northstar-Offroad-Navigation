package app.northstar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager

/**
 * The remote's frame around a question inside a list ("Delete?" in place of the bin): it moves to the answer that changes
 * nothing ([no]) and afterwards back to the button that [asked]. Otherwise the button takes the frame along when it goes.
 */
class QuestionFrame internal constructor() {
    val no = FocusRequester()
    val asked = FocusRequester()
}

/** [open]: the question is shown. By touch nothing happens. */
@Composable
fun rememberQuestionFrame(open: Boolean): QuestionFrame {
    val frame = remember { QuestionFrame() }
    val input = LocalInputModeManager.current
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open != wasOpen && input.inputMode == InputMode.Keyboard) {
            withFrameNanos { } // the other buttons are there
            runCatching { (if (open) frame.no else frame.asked).requestFocus() }
        }
        wasOpen = open
    }
    return frame
}
