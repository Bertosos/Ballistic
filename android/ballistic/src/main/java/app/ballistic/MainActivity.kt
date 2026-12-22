package app.ballistic

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import app.ballistic.core.ClickDecoder
import app.ballistic.ui.BallisticApp
import app.ballistic.ui.BallisticTheme
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: BallisticViewModel by viewModels()
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val clicks = ClickDecoder()
    private val handler = Handler(Looper.getMainLooper())
    private val clickDeadline = Runnable {
        clicks.onDeadline(SystemClock.uptimeMillis())?.let(vm::remote)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vm.speaker = ::speak
        setContent {
            BallisticTheme {
                val playing = vm.screen is Screen.Play
                LaunchedEffect(playing) {
                    val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    if (playing) window.addFlags(flag) else window.clearFlags(flag)
                }
                LaunchedEffect(vm.options.announce) { if (vm.options.announce) startTts() }
                BallisticApp(vm)
            }
        }
    }

    // --------------------------------------------------------- Fernauslöser
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!vm.remoteActive || event.keyCode !in REMOTE_KEYS) return super.dispatchKeyEvent(event)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) clicks.onDown(event.eventTime)
            KeyEvent.ACTION_UP -> clicks.onUp(event.eventTime)
        }
        handler.removeCallbacks(clickDeadline)
        clicks.deadline?.let { handler.postAtTime(clickDeadline, it) }
        return true
    }

    // -------------------------------------------------------------- Ansage
    private fun startTts() {
        if (tts != null) return
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale.GERMAN
        }
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    override fun onStop() {
        handler.removeCallbacks(clickDeadline)
        clicks.reset()
        super.onStop()
    }

    override fun onDestroy() {
        vm.speaker = null
        tts?.shutdown()
        super.onDestroy()
    }

    private companion object {
        /** Was gängige Bluetooth-Auslöser, Headset-Knöpfe und Presenter senden. */
        val REMOTE_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
        )
    }
}
