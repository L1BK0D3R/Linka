package com.han.linka

/**
 * Shared visual tuning for the native keyboard surface.
 *
 * Keep these values deliberately restrained: the keyboard should feel
 * responsive and tactile without distracting from fast everyday typing.
 * These metrics do not affect key geometry, hit targets, or input logic.
 */
object KeyboardVisualMetrics {
    const val KEY_RADIUS_DP = 8
    const val KEY_ELEVATION_DP = 1.25f

    const val PRESS_SCALE = 0.96f
    const val PRESS_IN_MS = 55L
    const val PRESS_OUT_MS = 115L

    const val PRESS_RING_SIZE_DP = 36
    const val PRESS_RING_STROKE_DP = 2
    const val PRESS_RING_ALPHA = 0.58f
    const val PRESS_RING_SCALE = 1.75f
    const val PRESS_RING_DURATION_MS = 280L

    const val SETTINGS_CARD_RADIUS_DP = 22
}
