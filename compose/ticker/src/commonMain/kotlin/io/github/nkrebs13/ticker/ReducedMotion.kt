package io.github.nkrebs13.ticker

/** Whether the user asked for less motion where Compose may not reflect it in `MotionDurationScale`. */
internal expect fun prefersReducedMotion(): Boolean
