package com.han.linka
// Pure JVM test: kotlinc FloatingLogic.kt tests/FloatingLogicTest.kt -include-runtime -d /tmp/fl.jar && java -jar /tmp/fl.jar
fun main() {
    var n = 0
    fun check(cond: Boolean, msg: String) { n++; if (!cond) error("FAIL: $msg") }
    val d = FloatingLogic.defaultFrame(400, 800, 320, 24)
    check(d.widthDp == 344, "default 86% width")
    check(d.xDp == 28, "default centred")
    check(d.yDp + 320 <= 800 - 24, "default above nav")
    check(d.scalePercent == 100, "default scale")
    // drag boundaries
    check(FloatingLogic.dragged(d, -999, 0, 400, 800, 320, 24).xDp == 8, "left clamp")
    check(FloatingLogic.dragged(d, 999, 0, 400, 800, 320, 24).xDp == 400 - 344 - 8, "right clamp")
    check(FloatingLogic.dragged(d, 0, -9999, 400, 800, 320, 24).yDp == 8, "top clamp")
    check(FloatingLogic.dragged(d, 0, 9999, 400, 800, 320, 24).yDp == 800 - 24 - 320 - 8, "bottom clamp above nav")
    // invalid saved / rotation / small screen
    val inv = FloatingLogic.clamp(FloatingLogic.Frame(-500, 99999, 99999, 999), 400, 800, 320, 24)
    check(inv.widthDp == 384 && inv.scalePercent == 110 && inv.xDp == 8, "invalid clamped")
    val land = FloatingLogic.clamp(d, 800, 400, 320, 0)
    check(land.yDp + 320 <= 400, "landscape fits")
    val tiny = FloatingLogic.defaultFrame(200, 400, 320, 0)
    check(tiny.widthDp <= 184, "tiny screen width")
    // resize proportional + limits + left anchor
    val r = FloatingLogic.resized(d, -86, false, 400, 800, 320, 24)
    check(r.widthDp == 258 && r.scalePercent == 75, "resize proportional 344->258 scale 75")
    val rMax = FloatingLogic.resized(d, 9999, false, 400, 800, 320, 24)
    check(rMax.scalePercent == 110 && rMax.widthDp <= 384, "resize max scale cap")
    val rMin = FloatingLogic.resized(d, -9999, false, 400, 800, 320, 24)
    check(rMin.scalePercent == 70 && rMin.widthDp >= 240, "resize min")
    val left = FloatingLogic.resized(d, 44, true, 400, 800, 320, 24)
    check(left.xDp + left.widthDp == d.xDp + d.widthDp, "left grip right edge anchored")
    // repeated resize drift-free-ish
    var f = d; repeat(10) { f = FloatingLogic.resized(f, -10, false, 400, 800, 320, 24) }
    repeat(10) { f = FloatingLogic.resized(f, 10, false, 400, 800, 320, 24) }
    check(kotlin.math.abs(f.widthDp - d.widthDp) <= 12, "resize roundtrip drift small: ${f.widthDp}")
    println("FloatingLogicTest $n/$n PASS")
}
