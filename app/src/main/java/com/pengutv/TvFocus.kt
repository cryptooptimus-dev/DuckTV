package com.pengutv

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned

// Requesters exist only while their controls are attached. Persist the small logical ID instead.
internal class FocusRoute(private val last: MutableState<String?>) {
    var active: FocusRequester? = null
    var pending = true
    val target get() = last.value
    fun focused(id: String, requester: FocusRequester) {
        pending = false
        active = requester
        last.value = id
    }
}

internal val LocalRoute = staticCompositionLocalOf<FocusRoute?> { null }

@Composable
internal fun RouteContent(route: String, content: @Composable (FocusRoute) -> Unit) {
    val last = rememberSaveable { mutableStateOf<String?>(null) }
    val focus = remember(route) { FocusRoute(last) }
    CompositionLocalProvider(LocalRoute provides focus) { content(focus) }
}

internal fun Modifier.tvTarget(id: String, initial: Boolean = false): Modifier = composed {
    val route = LocalRoute.current ?: return@composed this
    val requester = remember(id) { FocusRequester() }
    DisposableEffect(route, requester) {
        onDispose { if (route.active === requester) route.active = null }
    }
    this.focusRequester(requester)
        .onFocusChanged { if (it.isFocused) route.focused(id, requester) }
        .onGloballyPositioned {
            if (route.pending && (route.target == id || (route.target == null && initial))) {
                route.pending = false
                requester.requestFocus()
            }
        }
}
