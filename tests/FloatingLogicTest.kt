package com.han.linka

import java.io.File

/**
 * Plain-JVM tests for floating mode (v1.98): simulated drag and
 * resize gestures, defaults, clamping (incl. rotation to a
 * smaller screen), and wiring checks that the toggle exists in
 * the ⋯ overflow, Settings, Prefs and the IME window handling
 * (transparent full-screen window + touchable region, restored
 * when docked). Run from the repo root:
 *   kotlinc app/src/main/java/com/han/linka/FloatingLogic.kt \
 *           tests/FloatingLogicTest.kt -include-runtime -d /tmp/t.jar
 *   java -jar /tmp/t.jar
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

fun main() {
    // Han's phone-ish portrait screen, typical card height.
    val sw = 393; val sh = 873; val cardH = 330

    // 1. First time on: default width ~82% (Gboard), centred.
    var f = FloatingLogic.resolve(sw, sh, cardH, 0, -1, -1, 100)
    check("default width 82% of screen", f.widthDp == 322)
    check("default x centred", f.xDp == (sw - f.widthDp) / 2)
    check("default y rests near bottom", f.yDp == sh - cardH - 16)
    check("default scale 100", f.scalePercent == 100)

    // 2. Drag up/left moves the card by exactly the drag.
    val start = f
    f = FloatingLogic.moved(f, -40, -200, sw, sh, cardH)
    check("drag left moves x", f.xDp == FloatingLogic.MARGIN_DP)
    check("drag up moves y", f.yDp == start.yDp - 200)

    // 3. Dragging past every edge clamps, card never leaves screen.
    f = FloatingLogic.moved(f, -5000, -5000, sw, sh, cardH)
    check("drag past top-left clamps",
        f.xDp == FloatingLogic.MARGIN_DP && f.yDp == FloatingLogic.MARGIN_DP)
    f = FloatingLogic.moved(f, 5000, 5000, sw, sh, cardH)
    check("drag past bottom-right clamps",
        f.xDp == sw - f.widthDp - FloatingLogic.MARGIN_DP &&
            f.yDp == sh - cardH - FloatingLogic.MARGIN_DP)
    check("card fully on screen after wild drags",
        f.xDp + f.widthDp <= sw && f.yDp + cardH <= sh)

    // 4. Corner resize is proportional (v2.04): width and key
    // scale move together whichever way the corner is dragged.
    val base = FloatingLogic.resolve(sw, sh, cardH, 300, 20, 400, 100)
    var r = FloatingLogic.resized(base, 60, 0, sw, sh, cardH)
    check("resize wider", r.widthDp == 360)
    check("resize scales keys with width (+20%)", r.scalePercent == 120)
    check("resize keeps x when it fits", r.xDp == 20)
    r = FloatingLogic.resized(base, 0, 66, sw, sh, cardH)
    check("vertical corner drag also proportional",
        r.widthDp == 360 && r.scalePercent == 120)
    r = FloatingLogic.resized(base, 60, 66, sw, sh, cardH)
    check("diagonal drag does not double-grow",
        r.widthDp == 360 && r.scalePercent == 120)
    val baseR = FloatingLogic.resolve(sw, sh, cardH, 300, 60, 400, 100)
    r = FloatingLogic.resized(baseR, 30, 0, sw, sh, cardH,
        anchorRight = true)
    check("left grip anchors right edge",
        r.xDp + r.widthDp == baseR.xDp + baseR.widthDp)
    r = FloatingLogic.resized(base, -1000, -1000, sw, sh, cardH)
    check("resize min width", r.widthDp == FloatingLogic.MIN_WIDTH_DP)
    check("resize min scale follows min width", r.scalePercent == 87)
    r = FloatingLogic.resized(base, 1000, 1000, sw, sh, cardH)
    check("resize max: scale cap pulls width to same ratio",
        r.widthDp == 375)
    check("resize max scale", r.scalePercent == FloatingLogic.MAX_SCALE)
    check("growing near right edge shifts card left, not off screen",
        r.xDp + r.widthDp <= sw - FloatingLogic.MARGIN_DP + 1)

    // 5. Saved frame round-trips; stale/oversized saves are clamped
    //    (rotation, smaller screen, corrupt prefs).
    f = FloatingLogic.resolve(sw, sh, cardH, 320, 30, 300, 110)
    check("saved frame restored",
        f == FloatingLogic.Frame(30, 300, 320, 110))
    f = FloatingLogic.resolve(360, 640, cardH, 460, 300, 800, 999)
    check("oversized save clamped to smaller screen",
        f.widthDp <= 360 && f.xDp + f.widthDp <= 360 &&
            f.yDp + cardH <= 640 && f.scalePercent == FloatingLogic.MAX_SCALE)
    f = FloatingLogic.resolve(sw, sh, cardH, -5, -9, -9, 0)
    check("negative/garbage prefs fall back to defaults",
        f.widthDp == 322 && f.scalePercent == FloatingLogic.MIN_SCALE)

    // 6. Landscape: wide short screen still fits.
    f = FloatingLogic.resolve(873, 393, 300, 0, -1, -1, 100)
    check("landscape default width capped",
        f.widthDp == FloatingLogic.MAX_WIDTH_DP)
    check("landscape card on screen",
        f.xDp + f.widthDp <= 873 && f.yDp + 300 <= 393)

    // 7. Scaled heights.
    check("scale 100 = base", FloatingLogic.scaledHeight(300, 100) == 300)
    check("scale 70 shrinks", FloatingLogic.scaledHeight(300, 70) == 210)
    check("scale 125 grows", FloatingLogic.scaledHeight(300, 125) == 375)
    check("scale clamped in height",
        FloatingLogic.scaledHeight(300, 999) == 375)

    // 7b. System bars: card never under status/nav bar (v1.99).
    val nav = 24; val status = 28
    f = FloatingLogic.resolve(sw, sh, cardH, 0, -1, -1, 100, status, nav)
    check("default rests above nav bar",
        f.yDp + cardH == sh - nav - 16)
    f = FloatingLogic.moved(f, 0, 5000, sw, sh, cardH, status, nav)
    check("drag down stops above nav bar",
        f.yDp + cardH == sh - nav - FloatingLogic.MARGIN_DP)
    f = FloatingLogic.moved(f, 0, -5000, sw, sh, cardH, status, nav)
    check("drag up stops below status bar",
        f.yDp == status + FloatingLogic.MARGIN_DP)
    f = FloatingLogic.resolve(sw, sh, cardH, 320, 30, 800, 100, status, nav)
    check("saved frame under nav bar re-clamped",
        f.yDp + cardH <= sh - nav)
    check("docked padding uses real inset",
        FloatingLogic.dockedBottomPaddingDp(48, 24) == 48)
    check("docked padding falls back when inset missing",
        FloatingLogic.dockedBottomPaddingDp(0, 24) == 24)
    check("docked padding fallback capped",
        FloatingLogic.dockedBottomPaddingDp(0, 48) == 28)
    check("docked padding zero-safe",
        FloatingLogic.dockedBottomPaddingDp(0, 0) == 0)

    // 7c. Pinch-to-zoom (v2.01): aspect kept, centre anchored.
    val pinchBase = FloatingLogic.resolve(sw, sh, cardH, 300, 46, 300, 100)
    var p = FloatingLogic.pinched(pinchBase, 1.2f, sw, sh, cardH)
    check("pinch out widens 20%", p.widthDp == 360)
    check("pinch out scales keys 20%", p.scalePercent == 120)
    check("pinch keeps centre x",
        p.xDp + p.widthDp / 2 == pinchBase.xDp + pinchBase.widthDp / 2)
    p = FloatingLogic.pinched(pinchBase, 0.5f, sw, sh, cardH)
    check("pinch in min width", p.widthDp == FloatingLogic.MIN_WIDTH_DP)
    check("pinch in scale follows min width (proportional)", p.scalePercent == 87)
    p = FloatingLogic.pinched(pinchBase, 10f, sw, sh, cardH)
    check("wild pinch clamped on screen",
        p.widthDp <= sw - 16 && p.xDp >= FloatingLogic.MARGIN_DP &&
            p.scalePercent == FloatingLogic.MAX_SCALE)
    p = FloatingLogic.pinched(
        FloatingLogic.resolve(sw, sh, cardH, 300, 46, 500, 100, status, nav),
        1.3f, sw, sh, cardH, status, nav)
    check("pinch near bottom stays above nav bar",
        p.yDp + cardH * p.scalePercent / 100 <= sh - nav)
    check("pinch factor 1 is identity-ish",
        FloatingLogic.pinched(pinchBase, 1f, sw, sh, cardH) == pinchBase)

    // 7d. Audit fixes (v2.02): touchable region, narrow pane, rounding.
    val region = FloatingLogic.touchableRegionPx(
        FloatingLogic.Frame(24, 400, 345, 100), 330, 2.625f)
    check("touchable region matches card px",
        region.contentEquals(intArrayOf(63, 1050, 969, 1916)))
    check("touchable region non-empty at tiny density",
        FloatingLogic.touchableRegionPx(
            FloatingLogic.Frame(4, 4, 240, 100), 300, 0.01f)
            .let { it[2] > it[0] && it[3] > it[1] })
    check("split-screen narrow pane width fits",
        FloatingLogic.clampWidth(345, 100) <= 92)
    check("small pinch not truncated away",
        FloatingLogic.pinched(pinchBase, 1.01f, sw, sh, cardH)
            .scalePercent == 101)

    // 8. Wiring: toggle reachable, window handling present.
    val svc = File("app/src/main/java/com/han/linka/" +
        "LinkaKeyboardService.kt").readText()
    val prefs = File("app/src/main/java/com/han/linka/Prefs.kt").readText()
    val settings = File("app/src/main/java/com/han/linka/" +
        "SettingsActivity.kt").readText()
    val icons = File("app/src/main/java/com/han/linka/Icons.kt").readText()
    check("overflow has floating toggle",
        svc.contains("\"Floating keyboard on/off\"") &&
            svc.contains("toggleFloating()"))
    check("drag handle + resize grip built",
        svc.contains("buildFloatingHandle") &&
            svc.contains("FloatingLogic.moved") &&
            svc.contains("FloatingLogic.resized"))
    check("floating: transparent window, card by margins, touchable region",
        svc.contains("TOUCHABLE_INSETS_REGION") &&
            svc.contains("touchableRegion.set(") &&
            svc.contains("cardLp.leftMargin = dp(f.xDp)") &&
            svc.contains("FLAG_NOT_TOUCH_MODAL") &&
            !svc.contains("lp.width = dp(f.widthDp"))
    check("nav bar: decor insets + tappable + padding, no inset loop",
        svc.contains("setDecorFitsSystemWindows(false)") &&
            svc.contains("tappableElement") &&
            svc.contains("dockedBottomPaddingDp") &&
            svc.contains("applyingWindowMode"))
    check("no overlay permission anywhere",
        !File("app/src/main/AndroidManifest.xml").readText()
            .contains("SYSTEM_ALERT_WINDOW") &&
            settings.contains("No permission needed"))
    check("docked window restored",
        svc.contains("WRAP_CONTENT") && svc.contains("Gravity.BOTTOM"))
    check("prefs persist floating state",
        prefs.contains("floatingMode") && prefs.contains("floatingWidthDp") &&
            prefs.contains("floatingXDp") && prefs.contains("floatingScalePercent"))
    check("settings toggle present",
        settings.contains("\"Floating keyboard\"") &&
            settings.contains("prefs.floatingMode"))
    check("floating + resize icons drawn",
        icons.contains("FLOATING") && icons.contains("RESIZE"))
    check("pinch + dock animation + rotation wired",
        svc.contains("ScaleGestureDetector") &&
            svc.contains("FloatingLogic.pinched") &&
            svc.contains("DecelerateInterpolator") &&
            svc.contains("onConfigurationChanged") &&
            svc.contains("configuration.screenWidthDp"))
    check("audit: exact bounds, transient gesture, no config persist",
        svc.contains("r.getLocationInWindow(loc)") &&
            svc.contains("transientFrame") &&
            svc.contains("ACTION_POINTER_UP") &&
            svc.contains("pinchStartHeightDp") &&
            !svc.contains("if (prefs.floatingMode) persistFrame(floatingFrame())"))
    // Resize deferral (v2.03, Han's snippet): MOVE touches only
    // root margins/width; persist+rebuild happen on ACTION_UP.
    val resizeBody = svc.substringAfter("private fun resizeTouch")
        .substringBefore("private fun applyRootPadding")
    val moveBody = resizeBody.substringAfter("MotionEvent.ACTION_MOVE")
        .substringBefore("MotionEvent.ACTION_UP")
    check("resize MOVE: margins only, no window/layout rebuild",
        moveBody.contains("leftMargin = dp(newFrame.xDp)") &&
            moveBody.contains("topMargin = dp(newFrame.yDp)") &&
            !moveBody.contains("applyFloatingLayout") &&
            !moveBody.contains("applyWindowMode") &&
            moveBody.contains("contentHeightDp()") &&
            !moveBody.contains("refresh()") &&
            !moveBody.contains("persistFrame"))
    check("resize UP: final frame, persist once, rebuild",
        resizeBody.substringAfter("MotionEvent.ACTION_UP")
            .let { it.contains("val finalFrame = FloatingLogic.resized") &&
                it.contains("persistFrame(finalFrame)") &&
                it.contains("feedback(); refresh()") &&
                it.contains("resizeStartFrame = null") })
    check("resize height frozen at DOWN (no live-height compound)",
        resizeBody.contains("resizeStartHeightDp = floatingCardHeightDp()") &&
            !resizeBody.contains("floatingCardHeightDp(), statusTopDp"))
    // 7e. Gboard redo (v2.04): snap, dock-drop, slim handle.
    check("handle is slim pill strip", FloatingLogic.HANDLE_DP == 22)
    check("snap to left margin",
        FloatingLogic.snapped(FloatingLogic.Frame(20, 400, 300, 100), sw)
            .xDp == FloatingLogic.MARGIN_DP)
    check("snap to centre",
        FloatingLogic.snapped(FloatingLogic.Frame(60, 400, 300, 100), sw)
            .xDp == (sw - 300) / 2)
    check("no snap when far from edges/centre",
        FloatingLogic.snapped(FloatingLogic.Frame(40, 400, 260, 100), sw)
            .xDp == 40)
    val bottomY = sh - cardH - FloatingLogic.MARGIN_DP
    check("hard drag to bottom docks",
        FloatingLogic.isDockDrop(
            FloatingLogic.Frame(40, bottomY, 300, 100), 120, sh, cardH))
    check("small nudge at bottom does not dock",
        !FloatingLogic.isDockDrop(
            FloatingLogic.Frame(40, bottomY, 300, 100), 10, sh, cardH))
    check("drag ending mid-screen does not dock",
        !FloatingLogic.isDockDrop(
            FloatingLogic.Frame(40, 300, 300, 100), 300, sh, cardH))
    check("redo wiring: grips, toolbar pinch, snap, dock glide",
        svc.contains("buildFloatingGrips") &&
            svc.contains("positionFloatingGrips") &&
            svc.contains("makePinchDetector") &&
            svc.contains("onInterceptTouchEvent") &&
            svc.contains("FloatingLogic.snapped") &&
            svc.contains("FloatingLogic.isDockDrop") &&
            svc.contains("applyFloatingToggle") &&
            svc.contains("anchorRight = left"))

    // 7f. Audit (v2.05): pinch/resize limits, drift, cancel, state.
    // Pinch at max width: scale must NOT keep growing alone.
    val maxBase = FloatingLogic.Frame(8, 300, sw - 16, 100)
    p = FloatingLogic.pinched(maxBase, 1.5f, sw, sh, cardH)
    check("pinch at max width keeps width", p.widthDp == sw - 16)
    check("pinch at max width keeps scale (no drift apart)",
        p.scalePercent == 100)
    // Pinch at min width: scale follows actual width, not factor.
    val minBase = FloatingLogic.Frame(60, 300, FloatingLogic.MIN_WIDTH_DP, 87)
    p = FloatingLogic.pinched(minBase, 0.6f, sw, sh, cardH)
    check("pinch at min width keeps both",
        p.widthDp == FloatingLogic.MIN_WIDTH_DP && p.scalePercent == 87)
    // Scale limit bites first: width pulled back to same ratio.
    val hotBase = FloatingLogic.Frame(60, 300, 260, 120)
    p = FloatingLogic.pinched(hotBase, 1.4f, sw, sh, cardH)
    check("pinch scale cap pulls width back proportionally",
        p.scalePercent == FloatingLogic.MAX_SCALE &&
            kotlin.math.abs(p.widthDp - 271) <= 1)
    r = FloatingLogic.resized(hotBase, 200, 0, sw, sh, cardH)
    check("resize scale cap pulls width back proportionally",
        r.scalePercent == FloatingLogic.MAX_SCALE &&
            kotlin.math.abs(r.widthDp - 271) <= 1)
    // Proportional ratio preserved across a pinch (within rounding).
    p = FloatingLogic.pinched(pinchBase, 1.13f, sw, sh, cardH)
    check("pinch width/scale ratio preserved",
        kotlin.math.abs(p.widthDp.toFloat() / p.scalePercent -
            pinchBase.widthDp.toFloat() / pinchBase.scalePercent) < 0.03f)
    // Repeated pinch out/in returns home without drift.
    var drift = pinchBase
    repeat(10) {
        drift = FloatingLogic.pinched(drift, 1.1f, sw, sh, cardH)
        drift = FloatingLogic.pinched(drift, 1f / 1.1f, sw, sh, cardH)
    }
    check("repeated pinch no drift",
        kotlin.math.abs(drift.widthDp - pinchBase.widthDp) <= 2 &&
            kotlin.math.abs(drift.scalePercent - pinchBase.scalePercent) <= 1 &&
            kotlin.math.abs(drift.xDp - pinchBase.xDp) <= 2)
    check("pinch NaN factor is identity",
        FloatingLogic.pinched(pinchBase, Float.NaN, sw, sh, cardH) == pinchBase)
    // Gesture release state machine: cancel/dock rules.
    check("drag cancel restores, never docks",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.DRAGGING,
            cancelled = true, moved = true, dockDrop = true) ==
            FloatingLogic.GestureRelease.RESTORE)
    check("resize cancel restores",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.RESIZING,
            cancelled = true, moved = true, dockDrop = false) ==
            FloatingLogic.GestureRelease.RESTORE)
    check("pinch cancel restores",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.PINCHING,
            cancelled = true, moved = true, dockDrop = false) ==
            FloatingLogic.GestureRelease.RESTORE)
    check("pinch release commits, never docks",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.PINCHING,
            cancelled = false, moved = true, dockDrop = true) ==
            FloatingLogic.GestureRelease.COMMIT)
    check("pinch-to-drag transition: unmoved release is none",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.PINCHING,
            cancelled = false, moved = false, dockDrop = true) ==
            FloatingLogic.GestureRelease.NONE)
    check("multi-pointer cancelled state restores",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.CANCELLED,
            cancelled = false, moved = true, dockDrop = true) ==
            FloatingLogic.GestureRelease.RESTORE)
    check("idle release is none (no duplicate persist)",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.IDLE,
            cancelled = false, moved = true, dockDrop = true) ==
            FloatingLogic.GestureRelease.NONE)
    check("real drag to bottom still docks",
        FloatingLogic.releaseAction(FloatingLogic.GestureState.DRAGGING,
            cancelled = false, moved = true, dockDrop = true) ==
            FloatingLogic.GestureRelease.DOCK)
    // Four-corner anchor logic (left grip = right-edge anchor is
    // the shipped two-grip behaviour; top grips not shipped).
    r = FloatingLogic.resized(baseR, -30, 0, sw, sh, cardH,
        anchorRight = true)
    check("left grip shrink anchors right edge",
        r.xDp + r.widthDp == baseR.xDp + baseR.widthDp && r.widthDp == 270)
    // Rotation / multi-window restoration + invalid saves.
    f = FloatingLogic.resolve(873, 393, 300, 322, 35, 500, 100, status, nav)
    check("rotation to landscape re-clamps saved frame",
        f.yDp + 300 <= 393 - nav && f.xDp + f.widthDp <= 873)
    f = FloatingLogic.resolve(200, 400, 300, 322, 35, 500, 100)
    check("split-screen pane frame fits pane",
        f.widthDp <= 184 && f.xDp + f.widthDp <= 200)
    f = FloatingLogic.resolve(sw, sh, cardH, 99999, 99999, 99999, 99999)
    check("invalid huge saved coords clamped on screen",
        f.xDp + f.widthDp <= sw && f.yDp + cardH <= sh &&
            f.scalePercent == FloatingLogic.MAX_SCALE)
    f = FloatingLogic.resolve(sw, sh, cardH, 300, -999, -999, -50)
    check("invalid negative saved coords default/clamp",
        f.xDp == (sw - 300) / 2 && f.scalePercent == FloatingLogic.MIN_SCALE)
    // Touch region bounds track frame exactly (incl. handle top).
    val reg2 = FloatingLogic.touchableRegionPx(
        FloatingLogic.Frame(10, 20, 300, 100), 330, 3f)
    check("touch region bounds exact",
        reg2.contentEquals(intArrayOf(30, 60, 930, 1050)))
    // Wiring: state machine, cancel split, single persist edit.
    check("audit wiring: gesture state + cancel + one-edit persist",
        svc.contains("FloatingLogic.GestureState") &&
            svc.contains("pinchCancelled = true") &&
            svc.contains("restoreFloatingFrame") &&
            svc.contains("saveFloatingFrame") &&
            svc.contains("MotionEvent.ACTION_CANCEL -> {\n                // Cancel never commits"))
    // Black-void fix wiring (v2.06): translucent surface format,
    // no dim/blur, transparent decor/wrapper/overlay, diagnostic.
    check("transparency wiring: format+dim+hierarchy+log",
        svc.contains("lp.format = PixelFormat.TRANSLUCENT") &&
            svc.contains("FLAG_DIM_BEHIND") &&
            svc.contains("lp.dimAmount = 0f") &&
            svc.contains("win.decorView.setBackgroundColor(Color.TRANSPARENT)") &&
            svc.contains("overlay?.setBackgroundColor(Color.TRANSPARENT)") &&
            svc.contains("win.statusBarColor = Color.TRANSPARENT") &&
            svc.contains("logFloatingWindow()") &&
            svc.contains("TOUCHABLE_INSETS_REGION"))
    // Stale touch region fix (v2.07): invalidate helper + call
    // sites, measured window bounds + shadow, flags, region log.
    check("touch region invalidation wiring",
        svc.contains("private fun invalidateTouchRegion()") &&
            svc.contains("\"requestIncomputeInsets\"") &&
            svc.contains("copyFrom(win.attributes)") &&
            svc.split("invalidateTouchRegion()").size - 1 >= 8 &&
            svc.contains("getLocationInWindow(loc)") &&
            svc.contains("FloatingLogic.SHADOW_DP") &&
            svc.contains("FLAG_NOT_FOCUSABLE.inv()") &&
            svc.contains("touchableRegion=") &&
            svc.contains("contentTopInsets = full"))
    check("version bumped", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.07\""))

    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
