package dev.rusonix.app

import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class YouTubeHomePlaybackTest {
    private val runner = InstrumentationRegistry.getInstrumentation()

    @Test fun homeTilePlaysInNativeQueueWhileDeviceSleeps() {
        assumeTrue(Build.VERSION.SDK_INT >= 29 && InstrumentationRegistry.getArguments().getString("youtubeExplore") == "true")
        val screen = ActivityScenario.launch(MainActivity::class.java)
        try {
            if (!runner.targetContext.getSharedPreferences("google_identity", 0).getBoolean("welcomeSeen", false)) {
                clickText("Continue as guest")
            }
            lateinit var model: RusonixModel
            screen.onActivity { model = ViewModelProvider(it)[RusonixModel::class.java] }
            val title = runBlocking { withTimeout(45000) { model.featuredVideos.first { it.values.flatten().any { row -> row.kind == DiscoveryKind.VIDEO } }.values.flatten().first { it.kind == DiscoveryKind.VIDEO }.title } }
            clickText(title)
            runBlocking { withTimeout(65000) { model.player.first { it.playing && it.current?.title == title && it.items.size > 1 } } }
            val before = model.playbackPosition.value
            runner.uiAutomation.executeShellCommand("input keyevent 223").close()
            try {
                runBlocking { withTimeout(12000) { model.playbackPosition.first { it > before + 2000 } } }
            } finally { runner.uiAutomation.executeShellCommand("input keyevent 224").close() }
        } finally { screen.close() }
    }

    private fun clickText(label: String) {
        val until = SystemClock.elapsedRealtime() + 30000
        while (SystemClock.elapsedRealtime() < until) {
            val root = runner.uiAutomation.rootInActiveWindow
            val node = root?.let { findLabel(it, label) }
            if (node != null) {
                val bounds = android.graphics.Rect()
                node.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) {
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                            bounds.exactCenterX(), bounds.exactCenterY(), 0)
                        event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                        runner.uiAutomation.injectInputEvent(event, true)
                        event.recycle()
                    }
                    return
                }
            }
            SystemClock.sleep(300)
        }
        fail("Missing clickable item: $label")
    }

    private fun findLabel(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child -> findLabel(child, label) }?.let { return it }
        }
        return null
    }

}
