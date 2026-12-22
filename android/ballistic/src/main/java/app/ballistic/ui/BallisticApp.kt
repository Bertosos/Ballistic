package app.ballistic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import app.ballistic.BallisticViewModel
import app.ballistic.Screen

@Composable
fun BallisticApp(vm: BallisticViewModel) {
    val screen = vm.screen
    BackHandler(enabled = screen != Screen.Home) { vm.back() }
    AppFrame {
        when (screen) {
            Screen.Home -> HomeScreen(
                matches = vm.matches,
                unreadable = vm.unreadable,
                onNew = { vm.open(Screen.Setup) },
                onOpen = { vm.open(if (it.match.isOver) Screen.Stats(it.id) else Screen.Play(it.id)) },
            )
            Screen.Setup -> SetupScreen(
                last = vm.lastConfig,
                options = vm.options,
                onOptions = vm::updateOptions,
                onBack = { vm.back() },
                onStart = vm::start,
            )
            is Screen.Play -> vm.entry(screen.id)?.let { entry ->
                MatchScreen(
                    match = entry.match,
                    options = vm.options,
                    onOptions = vm::updateOptions,
                    onPoint = { vm.point(entry.id, it) },
                    onFault = { vm.fault(entry.id) },
                    onUndo = { vm.undo(entry.id) },
                    onAnnotate = { vm.annotate(entry.id, it) },
                    onStats = { vm.open(Screen.Stats(entry.id)) },
                    onBack = { vm.back() },
                )
            }
            is Screen.Stats -> vm.entry(screen.id)?.let { entry ->
                StatsScreen(entry, onBack = { vm.back() }, onDelete = { vm.delete(entry.id) })
            }
        }
    }
}

/** Hintergrund bis unter die Systemleisten, Inhalt daneben. */
@Composable
fun AppFrame(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
    }
}
