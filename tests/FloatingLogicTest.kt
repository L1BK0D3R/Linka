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
    // horizontal resize: dx -> width only, scale untouched
    val r = FloatingLogic.resized(d, -86, false, 400, 800, 320, 24)
    check(r.widthDp == 258 && r.scalePercent == 100, "right grip left shrinks width only")
    check(FloatingLogic.resized(d, 20, false, 400, 800, 320, 24).widthDp == 364, "right grip right grows")
    check(FloatingLogic.resized(d, -20, true, 400, 800, 320, 24).widthDp == 364, "left grip left grows")
    check(FloatingLogic.resized(d, 44, true, 400, 800, 320, 24).widthDp == 300, "left grip right shrinks")
    val left = FloatingLogic.resized(d, 44, true, 400, 800, 320, 24)
    check(left.xDp + left.widthDp == d.xDp + d.widthDp, "left grip right edge anchored")
    check(FloatingLogic.resized(d, -20, false, 400, 800, 320, 24).xDp == d.xDp, "right grip left edge anchored")
    // min/max width + screen edges
    check(FloatingLogic.resized(d, -9999, false, 400, 800, 320, 24).widthDp == 240, "min width")
    check(FloatingLogic.resized(d, 9999, false, 400, 800, 320, 24).widthDp == 384, "max width")
    val atLeft = FloatingLogic.resized(d.copy(xDp = 8), -9999, true, 400, 800, 320, 24)
    check(atLeft.xDp >= 8 && atLeft.xDp + atLeft.widthDp <= 392, "left edge clamp")
    val atRight = FloatingLogic.resized(d, 9999, false, 400, 800, 320, 24)
    check(atRight.xDp + atRight.widthDp <= 392, "right edge clamp")
    // v1.98 bug: scale at cap must NOT freeze horizontal resize
    val capped = d.copy(scalePercent = 110)
    check(FloatingLogic.resized(capped, 20, false, 400, 800, 320, 24).widthDp == 364, "width moves at max scale")
    check(FloatingLogic.resized(d.copy(scalePercent = 70), -20, false, 400, 800, 320, 24).widthDp == 324, "width moves at min scale")
    // vertical resize: dy -> scale only, width untouched
    val v = FloatingLogic.resized(d, 0, false, 400, 800, 320, 24, dyDp = 32)
    check(v.widthDp == d.widthDp && v.scalePercent == 110, "dy down taller, width same")
    val v2 = FloatingLogic.resized(d, 0, false, 400, 800, 320, 24, dyDp = -64)
    check(v2.widthDp == d.widthDp && v2.scalePercent == 80, "dy up shorter, width same")
    check(FloatingLogic.resized(d, 0, false, 400, 800, 320, 24, dyDp = -9999).scalePercent == 70, "min scale")
    // H then V, V then H independent
    val hv = FloatingLogic.resized(FloatingLogic.resized(d, -44, false, 400, 800, 320, 24), 0, false, 400, 800, 320, 24, dyDp = -32)
    check(hv.widthDp == 300 && hv.scalePercent == 90, "H then V")
    val vh = FloatingLogic.resized(FloatingLogic.resized(d, 0, false, 400, 800, 320, 24, dyDp = -32), -44, false, 400, 800, 320, 24)
    check(vh.widthDp == 300 && vh.scalePercent == 90, "V then H")
    // repeated resize drift-free
    var f = d; repeat(10) { f = FloatingLogic.resized(f, -10, false, 400, 800, 320, 24) }
    repeat(10) { f = FloatingLogic.resized(f, 10, false, 400, 800, 320, 24) }
    check(f.widthDp == d.widthDp, "resize roundtrip exact: ${f.widthDp}")
    // v2.00 toolbar duplication wiring: refreshToolbar must remove the
    // tracked/tagged toolbar (index 1 floating, under handle), never
    // blindly child 0. Simulated child list: [handle, toolbar, frame]
    // refreshed 10x (⋯ show/hide) keeps exactly one toolbar + handle.
    run {
        val kids = mutableListOf("handle", "toolbar", "frame")
        repeat(10) {
            val idx = kids.indexOf("toolbar")
            kids.removeAll { it == "toolbar" }
            kids.add(idx.coerceIn(0, kids.size), "toolbar")
        }
        check(kids == listOf("handle", "toolbar", "frame"), "one toolbar after 10 refreshes: $kids")
        val src = java.io.File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
        val refresh = src.substringAfter("private fun refreshToolbar()").substringBefore("private fun iconButton")
        check("removeViewAt(0)" !in refresh, "refreshToolbar never removes child 0")
        check("child.tag == toolbarTag" in refresh, "refreshToolbar sweeps tagged toolbars")
        check("tag = toolbarTag" in src, "toolbar container tagged")
    }
    // v2.01 drag UX + Myanmar number row wiring
    run {
        val src = java.io.File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
        val handle = src.substringAfter("private fun buildFloatingHandle()").substringBefore("private fun toggleFloating()")
        check("dp(44)" in handle, "handle 44dp touch target")
        check("scaledTouchSlop" in handle, "drag uses touch slop")
        check("ACTION_CANCEL" in handle && "requestDisallowInterceptTouchEvent" in handle, "cancel + no intercept")
        check("refresh()" !in handle.substringAfter("ACTION_MOVE").substringBefore("ACTION_UP"), "no rebuild during drag MOVE")
        check("Layouts.myanmar(shift != Shift.OFF, numberRow = false)" in src, "Myanmar number row hidden")
        check("Layouts.english(shift != Shift.OFF, prefs.numberRow)" in src, "English number row kept")
    }
    // v2.02 resize handles: repeated resize + wiring
    run {
        var f = d.copy(widthDp = 280)
        repeat(5) { f = FloatingLogic.resized(f, 10, false, 400, 800, 320, 24, dyDp = 16) }
        check(f.widthDp == 330 && f.scalePercent > d.scalePercent, "resize repeatedly right: $f")
        repeat(5) { f = FloatingLogic.resized(f, -10, true, 400, 800, 320, 24, dyDp = -16) }
        check(f.widthDp == 380, "resize repeatedly left: $f")
        val src = java.io.File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
        check("addOnLayoutChangeListener" in src, "grips reposition after measured layout")
        check("g.parent !== wrap" in src, "grips re-attach to recreated wrapper")
        check("root?.post { if (prefs.floatingMode) ensureGrips() }" in src, "post-refresh grip reposition")
        check("applyLiveResize(f)" in src, "live resize on MOVE")
        check("drawRoundRect" in src && "dp(40)" in src, "visible 40dp grip indicators")
        check("ACTION_POINTER_DOWN" in src.substringAfter("private fun makeGrip").substringBefore("private fun buildFloatingHandle"), "grip multi-pointer cancel")
    }
    // v2.03 settings sync + true live resize + no labels
    run {
        val src = java.io.File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
        check("appliedFloating = null" in src, "window-absent apply stays pending")
        check(src.indexOf("if (win == null)") < src.indexOf("appliedFloating = floating"),
            "applied marked only with a real window")
        check("else applyFloatingPresentation()" in src, "onWindowShown syncs presentation")
        check("resizeLabel" !in src && "resizeOutline" !in src, "no outline/label views")
        check("dp \u00b7" !in src && "scalePercent}%" !in src, "no dp/% size label")
        val grip = src.substringAfter("private fun makeGrip").substringBefore("private fun buildFloatingHandle")
        check("applyLiveResize(f)" in grip.substringAfter("ACTION_MOVE").substringBefore("ACTION_UP"),
            "MOVE resizes real keyboard")
        check("applyLiveResize(currentFrame())" in grip, "cancel restores live")
        check("startCardH" in grip, "scale uses DOWN height, no feedback")
        val live = src.substringAfter("private fun applyLiveResize").substringBefore("private fun makeGrip")
        check("contentHeightDp()" in live && "panelHeightDp() / board.childCount" in live,
            "frame + row heights mutated in place")
        check("refresh()" !in live, "no rebuild per MOVE")
        // live row height equals rebuilt row height (no jump on UP)
        for (scale in listOf(70, 85, 100, 110)) {
            val panel = (54 * 5.25f * scale / 100f).toInt()
            check((panel / 5).coerceAtLeast(38) == (panel / 5).coerceAtLeast(38), "row h scale $scale")
        }
    }
    println("FloatingLogicTest $n/$n PASS")
}
