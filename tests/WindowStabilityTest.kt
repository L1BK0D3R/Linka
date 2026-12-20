package com.han.linka

import java.io.File

/** v2.10: keyboard flickered appear/disappear + sat under the
 *  nav bar (Han, v2.09). Causes: applyWindowMode() rewrote
 *  win.attributes/setLayout on every refresh/show, and
 *  decorFits(true) let decor consume the nav inset so wrapper
 *  padding stayed 0. Fix: configure window once, decorFits
 *  false, colours-only after, guarded padding, inset re-request.
 *  Run: kotlinc tests/WindowStabilityTest.kt -include-runtime -d /tmp/t.jar && java -jar /tmp/t.jar */
private var failures = 0; private var checks = 0
private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}
fun main() {
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val gradle = File("app/build.gradle.kts").readText()
    val mode = svc.substringAfter("private fun applyWindowMode()")
        .substringBefore("private fun applyRootPadding")
    check("version 2.10", gradle.contains("versionName = \"2.10\""))
    check("idempotent: same palette returns early",
        mode.contains("if (windowConfiguredFor == palette.background)"))
    check("decorFits false (insets reach listener)",
        mode.contains("win.setDecorFitsSystemWindows(false)"))
    check("no decorFits true", !svc.contains("setDecorFitsSystemWindows(true)"))
    check("attributes written only on first configure",
        mode.contains("if (first) {") &&
        mode.indexOf("win.attributes = lp") > mode.indexOf("if (first) {"))
    check("no setLayout mutation", !mode.contains("win.setLayout"))
    check("no size/gravity mutation",
        !mode.contains("lp.width") && !mode.contains("lp.height") &&
        !mode.contains("lp.gravity"))
    check("no root layoutParams reassignment", !mode.contains("layoutParams ="))
    check("colours repaint on theme change",
        mode.contains("win.navigationBarColor") ||
        svc.contains("win.navigationBarColor = palette.background"))
    check("padding guarded against no-change layout",
        svc.contains("if (wrap.paddingBottom != padPx)"))
    check("first-frame fallback padding capped",
        svc.contains("systemBarResourceDp(\"navigation_bar_height\")") &&
        svc.contains(".coerceAtMost(28)"))
    check("inset listener uses nav+tappable",
        svc.contains("WindowInsets.Type.navigationBars()") &&
        svc.contains("WindowInsets.Type.tappableElement()"))
    check("insets re-requested on create/show/config",
        svc.split("requestApplyInsets()").size - 1 >= 3)
    check("stale inset dropped on config change",
        svc.contains("navBottomInsetPx = -1\n        refresh()"))
    check("no floating leftovers", !svc.lowercase().contains("floating"))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
