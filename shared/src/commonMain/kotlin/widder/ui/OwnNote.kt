package widder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs

/** The user's own words on [about], kept under [key]: shown, and a tap away from being changed. */
@Composable
fun OwnNote(vm: AppViewModel, key: String, about: String, color: Color, modifier: Modifier = Modifier) {
    var editing by remember(key) { mutableStateOf(false) }
    val saved = vm.ownNote(key)
    if (!editing) {
        if (saved.isEmpty()) {
            SmallButton("+ Notiz zu $about", { editing = true }, color = color)
        } else {
            Column(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Notiz bearbeiten") { editing = true }.padding(vertical = 6.dp)) {
                Text("Deine Notiz zu $about", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color)
                Text(saved, style = MaterialTheme.typography.bodyLarge)
            }
        }
        return
    }
    var text by remember(key) { mutableStateOf(saved) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(key) { focus.requestFocus() }
    LaunchedEffect(text) {
        delay(500)
        vm.saveOwnNote(key, text)
    }
    DisposableEffect(key) { onDispose { vm.saveOwnNote(key, text) } }
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus).noShortcuts(vm), maxLines = 5,
            label = { Text("Deine Notiz zu $about") }, placeholder = { Text("Woran erkennst du es?") },
        )
        SmallButton("Fertig", { editing = false }, color = color)
    }
}

/** A swipe across: -1 to what came before (the finger moves right), 1 to what comes after. */
@Composable
fun Modifier.swipeSideways(onSwipe: (Int) -> Unit): Modifier {
    val swiped by rememberUpdatedState(onSwipe)
    return pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = { if (abs(moved) > 56.dp.toPx()) swiped(if (moved > 0) -1 else 1) },
        ) { change, by ->
            change.consume()
            moved += by
        }
    }
}
