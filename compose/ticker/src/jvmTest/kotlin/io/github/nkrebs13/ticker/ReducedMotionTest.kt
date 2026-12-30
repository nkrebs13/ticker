package io.github.nkrebs13.ticker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.MotionDurationScale
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

class ReducedMotionTest {
    @Test
    fun jumps_when_the_user_wants_no_motion() {
        val (soon, late) = change(NoMotion)
        assertContentEquals(late, soon)
    }

    @Test
    fun rolls_otherwise() {
        val (soon, late) = change(EmptyCoroutineContext)
        assertFalse(late.contentEquals(soon))
    }

    /** What a ticker shows one frame and three seconds after a change. */
    private fun change(context: CoroutineContext): Pair<ByteArray, ByteArray> {
        var text by mutableStateOf("$999.99")
        val scene = ImageComposeScene(200, 60, coroutineContext = context) { Ticker(text) }
        fun picture(millis: Long) = scene.render(millis * 1_000_000).encodeToData()!!.bytes
        picture(0)
        text = "$1,000.00"
        Snapshot.sendApplyNotifications()
        picture(16)
        val soon = picture(48)
        repeat(300) { picture(48L + it * 10) }
        return (soon to picture(3_100)).also { scene.close() }
    }

    private object NoMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
