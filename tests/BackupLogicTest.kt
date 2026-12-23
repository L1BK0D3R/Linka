package com.han.linka

import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // Crypto roundtrip + wrong password.
    val plain = """{"gemini_api_key":"test-key-123","duck_email_token":"tok"}"""
    val enc = BackupLogic.encrypt("correct horse battery", plain)
    check("roundtrip",
        BackupLogic.decrypt("correct horse battery", enc) == plain)
    check("wrong password null",
        BackupLogic.decrypt("wrong password", enc) == null)
    check("empty password null", BackupLogic.decrypt("", enc) == null)
    val enc2 = BackupLogic.encrypt("correct horse battery", plain)
    check("random salt/iv",
        enc.salt != enc2.salt && enc.iv != enc2.iv && enc.data != enc2.data)
    check("ciphertext hides plaintext",
        !enc.data.contains("test-key") && !enc.salt.contains("test"))
    check("strong iterations", enc.iterations >= 300_000)
    check("tampered data null", BackupLogic.decrypt(
        "correct horse battery",
        enc.copy(data = enc.data.dropLast(4) + "AAAA")) == null)
    check("absurd iterations refused", BackupLogic.decrypt(
        "correct horse battery", enc.copy(iterations = 1)) == null)

    // Allowlist: settings in, secrets/stale/debug/frame out.
    val filtered = BackupLogic.filterSettings(mapOf(
        "theme_mode" to "dark", "accent" to 123, "autocorrect" to true,
        "toolbar_tools" to "clipboard\u0001edit",
        "floating_mode" to true, "ai_tone" to "casual",
        "gemini_model" to "gemini-3.5-flash-lite",
        "translate_pinned" to "my\u0001en",
        "password_length" to 20, "double_tap_window_ms" to 250,
        // must be dropped:
        "gemini_api_key" to "secret", "duck_email_token" to "secret",
        "gif_api_key" to "secret", "floating_x_dp" to 10,
        "floating_width_dp" to 300, "last_update_check" to 99L,
        "mic_asked" to true, "setup_wizard_completed" to true,
        "pc_event" to "x", "autofill_log" to "x",
        "github_token" to "x", "unknown_key" to "x"))
    check("allowlisted kept", filtered.size == 10 &&
        filtered["theme_mode"] == "dark" && filtered["accent"] == 123 &&
        filtered["double_tap_window_ms"] == 250)
    check("double-tap window included in backup allowlist",
        BackupLogic.SETTINGS_ALLOWLIST["double_tap_window_ms"] == 'i' &&
            filtered["double_tap_window_ms"] == 250)
    check("double-tap window import is range-limited",
        BackupLogic.filterSettings(mapOf("double_tap_window_ms" to 999))[
            "double_tap_window_ms"] == 600)
    check("secrets dropped", BackupLogic.SECRET_KEYS.none { it in filtered })
    check("excluded dropped",
        BackupLogic.EXCLUDED_KEYS.none { it in filtered })
    check("allowlist/excluded disjoint",
        BackupLogic.SETTINGS_ALLOWLIST.keys
            .intersect(BackupLogic.EXCLUDED_KEYS.toSet()).isEmpty())
    check("secrets not allowlisted",
        BackupLogic.SECRET_KEYS.none {
            it in BackupLogic.SETTINGS_ALLOWLIST })
    // Type mismatches from a hostile/corrupt file are dropped.
    val mismatched = BackupLogic.filterSettings(mapOf(
        "theme_mode" to 42, "accent" to "blue",
        "autocorrect" to "yes", "vibration" to true))
    check("type mismatch dropped",
        mismatched == mapOf<String, Any>("vibration" to true))

    // Wiring: v2 export, v1 import compat, popup flow.
    val features = File(
        "app/src/main/java/com/han/linka/Features.kt").readText()
    check("export version 2", features.contains("put(\"version\", 2)"))
    check("settings exported", features.contains("put(\"settings\""))
    check("emoji recents exported",
        features.contains("put(\"emojiRecents\""))
    check("secrets only encrypted",
        features.contains("secretsEncrypted") &&
            !features.contains("put(\"secrets\""))
    check("v1 compat: settings optional",
        features.contains("optJSONObject(\"settings\")"))
    check("wrong password skips keys",
        features.contains("API keys skipped"))
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("export popup with skip",
        settings.contains("showExportPasswordDialog") &&
            settings.contains("\"Skip\""))
    check("import popup only if encrypted",
        settings.contains("hasEncryptedSecrets") &&
            settings.contains("showImportPasswordDialog"))
    if (failures > 0) throw AssertionError("$failures failures")
    println("BackupLogicTest PASS")
}
