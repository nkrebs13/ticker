package io.github.nkrebs13.ticker

import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

internal actual fun prefersReducedMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()
