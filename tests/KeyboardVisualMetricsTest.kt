package com.han.linka

fun main() {
    val m = KeyboardVisualMetrics
    check(m.KEY_RADIUS_DP in 6..12) { "key radius stays compact and rounded" }
    check(m.KEY_ELEVATION_DP in 1f..2f) { "key elevation remains subtle" }
    check(m.PRESS_SCALE in 0.94f..0.99f) { "press scale remains restrained" }
    check(m.PRESS_IN_MS in 35L..90L) { "press-in remains responsive" }
    check(m.PRESS_OUT_MS in 80L..180L) { "press-out remains smooth" }
    check(m.PRESS_RING_SIZE_DP in 32..40) { "press ring stays within key area" }
    check(m.PRESS_RING_STROKE_DP in 1..3) { "press ring stroke remains subtle" }
    check(m.PRESS_RING_ALPHA in 0.4f..0.7f) { "press ring is not overpowering" }
    check(m.PRESS_RING_SCALE in 1.4f..2f) { "press ring expansion remains controlled" }
    check(m.PRESS_RING_DURATION_MS in 220L..360L) { "press ring duration remains brief" }
    check(m.SETTINGS_CARD_RADIUS_DP in 18..26) { "settings cards use a consistent modern radius" }
    println("11 keyboard visual metric checks passed")
}
