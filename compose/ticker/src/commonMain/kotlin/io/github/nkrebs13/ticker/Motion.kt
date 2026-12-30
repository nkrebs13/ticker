package io.github.nkrebs13.ticker

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import kotlin.math.abs

/** A number that animates to its target and keeps its speed when the target changes midway. */
internal class Motion(initial: Float) {
    var value = initial
        private set
    var target = initial
        private set
    private var velocity = 0f
    private var animation: TargetBasedAnimation<Float, AnimationVector1D>? = null
    private var startNanos = 0L

    val isRunning: Boolean get() = animation != null

    fun animateTo(target: Float, spec: FiniteAnimationSpec<Float>, nowNanos: Long) {
        if (target == this.target) return
        this.target = target
        animation = TargetBasedAnimation(spec, Float.VectorConverter, value, target, AnimationVector1D(velocity))
        startNanos = nowNanos
    }

    /** Moves the value and its target alike. Call [animateTo] next. */
    fun shiftBy(distance: Float) {
        value += distance
        target += distance
    }

    fun snapTo(value: Float) {
        this.value = value
        target = value
        velocity = 0f
        animation = null
    }

    fun settle() = snapTo(target)

    fun advanceTo(nowNanos: Long, durationScale: Float) {
        val animation = animation ?: return
        if (startNanos == NEXT_FRAME) startNanos = nowNanos
        val playTime = ((nowNanos - startNanos) / durationScale).toLong().coerceAtLeast(0)
        value = animation.getValueFromNanos(playTime)
        velocity = animation.getVelocityVectorFromNanos(playTime).value
        val isInPlace = abs(value - target) < IN_PLACE && abs(velocity) < IN_PLACE
        if (isInPlace || animation.isFinishedFromNanos(playTime)) settle()
    }
}

/** Stands for the time of the next frame. */
internal const val NEXT_FRAME = Long.MIN_VALUE

private const val IN_PLACE = 0.01f
