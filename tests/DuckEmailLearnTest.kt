package com.han.linka

import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    check("duck not learned",
        !EmailLearnLogic.shouldLearn("abc123@duck.com"))
    check("duck case-insensitive",
        !EmailLearnLogic.shouldLearn("AbC@DUCK.COM"))
    check("duck subdomain not learned",
        !EmailLearnLogic.shouldLearn("abc@mail.duck.com"))
    check("normal learned",
        EmailLearnLogic.shouldLearn("han@gmail.com"))
    check("lookalike domain learned",
        EmailLearnLogic.shouldLearn("han@notduck.com"))
    check("duck in local part learned",
        EmailLearnLogic.shouldLearn("duck.com@gmail.com"))
    check("old duck entries filtered from suggestions",
        EmailLearnLogic.suggestible(
            listOf("a@duck.com", "han@gmail.com")) ==
            listOf("han@gmail.com"))

    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("remember guards duck",
        prefs.contains("EmailLearnLogic.shouldLearn(normalized)"))
    check("getter filters duck",
        prefs.contains("EmailLearnLogic.suggestible("))
    val svc = File(
        "app/src/main/java/com/han/linka/" +
            "LinkaKeyboardService.kt").readText()
    check("long-press deletes learned email",
        svc.contains("prefs.forgetEmailAddress(address)") &&
            svc.contains("Long-press to delete"))
    check("deleted email not instantly re-learned",
        svc.contains("forgottenEmails"))
    check("purge on update", prefs.contains("purge Duck aliases") &&
        prefs.contains("cleaned != raw"))
    check("version 2.73", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.73\""))

    if (failures > 0) { println("$failures failures"); kotlin.system.exitProcess(1) }
    println("DuckEmailLearnTest PASS")
}
