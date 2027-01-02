package com.han.linka

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure backup rules (v2): which settings may travel in a backup
 * file, and password encryption for the secret keys.
 *
 * Settings are an allowlist, never a dump: stale/debug/permission
 * keys and the floating frame (device-specific geometry) stay out,
 * and secrets only ever travel inside the encrypted section.
 */
object BackupLogic {
    /** Setting key -> type tag: 'b' Boolean, 'i' Int, 's' String
     *  (string lists are stored as one \u0001-joined String). */
    val SETTINGS_ALLOWLIST: Map<String, Char> = mapOf(
        // Appearance
        "theme_mode" to 's', "accent" to 'i', "settings_language" to 's', "key_borders" to 'b',
        "key_preview" to 'b', "key_press_effect" to 'b',
        "label_size_en" to 'i', "label_size_my" to 'i',
        "suggestion_text_size_sp" to 'i', "suggestion_animation" to 'b',
        "emoji_size_percent" to 'i', "emoji_panel_height_dp" to 'i',
        "search_results_height_dp" to 'i',
        // Per-panel height deltas (v2.61 drag handles)
        "panel_height_delta_tools_dp" to 'i',
        "panel_height_delta_clipboard_dp" to 'i',
        "panel_height_delta_ai_dp" to 'i',
        "panel_height_delta_saved_dp" to 'i',
        "panel_height_delta_edit_dp" to 'i',
        "panel_height_delta_translate_dp" to 'i',
        "panel_height_delta_sticker_dp" to 'i',
        "panel_height_delta_password_dp" to 'i',
        "panel_height_delta_duck_dp" to 'i',
        "panel_height_delta_notepad_dp" to 'i',
        "panel_height_delta_dictionary_dp" to 'i',
        "panel_height_delta_snippets_dp" to 'i',
        "panel_height_delta_calculator_dp" to 'i',
        "panel_height_delta_units_dp" to 'i',
        "toolbar_round_chips" to 'b', "toolbar_icon_size_dp" to 'i',
        "number_row" to 'b',
        // Customizer
        "keyboard_height_percent" to 'i', "key_height_dp" to 'i',
        "key_spacing_h_dp" to 'i', "key_spacing_v_dp" to 'i',
        "keyboard_width_percent" to 'i',
        // Toolbar pin/order
        "toolbar_tools" to 's',
        // Typing
        "autocorrect" to 'b', "suggestions" to 'b',
        "next_word_prediction" to 'b', "emoji_suggestions" to 'b',
        "learned_emoji" to 's',
        "auto_capitalize" to 'b', "double_space" to 'b',
        "auto_space_after_punctuation" to 'b', "auto_aa" to 'b',
        "myanmar_smart_input" to 'b', "long_press_ms" to 'i',
        "double_tap_window_ms" to 'i',
        "whatsapp_enter_newline" to 'b', "quick_paste" to 'b', "otp_chip" to 'b',
        "language" to 's',
        // Currency converter (rates cache itself is not backed up)
        "currency_enabled" to 'b', "currency_default_target" to 's',
        "currency_overrides" to 's',
        // Floating: mode only, never the frame geometry
        "floating_mode" to 'b',
        // AI / translate
        "ai_tone" to 's', "gemini_model" to 's',
        "translate_source" to 's', "translate_target" to 's',
        "translate_mode" to 's', "translate_pinned" to 's',
        "translate_recent" to 's', "emoji_recent_searches" to 's',
        // PC layout
        "pc_layout" to 'b', "pc_function_row" to 'b',
        "pc_return_language" to 's',
        // Vibration / sound
        "vibration" to 'b', "vibration_intensity" to 'i',
        "sound_v2" to 'b', "sound_volume" to 'i',
        "key_sound_pack" to 's',
        // Password generator
        "password_length" to 'i', "password_numbers" to 'b',
        "password_symbols" to 'b', "password_uppercase" to 'b'
    )

    /** Secret pref keys: only inside the encrypted section, ever. */
    val SECRET_KEYS: List<String> =
        listOf("gemini_api_key", "duck_email_token", "gif_api_key")

    /** Keys that must never be exported (stale/debug/permission/
     *  device geometry). Kept explicit so tests can pin them out. */
    val EXCLUDED_KEYS: List<String> = listOf(
        "last_update_check", "mic_asked", "photos_asked",
        "setup_wizard_completed", "pc_event", "clip_event",
        "voice_last_event", "autofill_event", "autofill_log",
        "github_token", "gif_provider",
        "floating_x_dp", "floating_y_dp",
        "floating_width_dp", "floating_scale"
    )

    /**
     * Keeps only allowlisted entries whose value type matches the
     * declared tag. Used on both export (from SharedPreferences)
     * and import (from an untrusted backup file).
     */
    fun filterSettings(values: Map<String, Any?>): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((key, value) in values) {
            val ok = when (SETTINGS_ALLOWLIST[key]) {
                'b' -> value is Boolean
                'i' -> value is Int
                's' -> value is String
                else -> false
            }
            if (ok && value != null) {
                out[key] = when {
                    key == "double_tap_window_ms" && value is Int ->
                        value.coerceIn(200, 600)
                    // Panel height deltas from a foreign backup are
                    // clamped to the drag range (v2.61).
                    PanelHeightLogic.isPrefKey(key) && value is Int ->
                        PanelHeightLogic.clampedDelta(value)
                    // Unknown pack id from a newer/foreign backup
                    // falls back to Click; removed synthesised
                    // pack ids map to the closest recording.
                    key == "key_sound_pack" && value is String ->
                        KeySoundLogic.fromId(value).id
                    else -> value
                }
            }
        }
        return out
    }

    // ---- Secret encryption: PBKDF2-HMAC-SHA256 + AES-256-GCM ----

    const val PBKDF2_ITERATIONS = 310_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    data class Encrypted(
        val salt: String, val iv: String, val data: String,
        val iterations: Int
    )

    fun encrypt(password: String, plaintext: String): Encrypted {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE, deriveKey(password, salt, PBKDF2_ITERATIONS),
            GCMParameterSpec(GCM_TAG_BITS, iv))
        val data = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val enc = Base64.getEncoder()
        return Encrypted(
            enc.encodeToString(salt), enc.encodeToString(iv),
            enc.encodeToString(data), PBKDF2_ITERATIONS)
    }

    /** Null on wrong password or corrupt data (GCM tag check). */
    fun decrypt(password: String, encrypted: Encrypted): String? {
        // Refuse absurd iteration counts from a hostile file.
        if (encrypted.iterations !in 50_000..2_000_000) return null
        return try {
            val dec = Base64.getDecoder()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                deriveKey(password, dec.decode(encrypted.salt),
                    encrypted.iterations),
                GCMParameterSpec(GCM_TAG_BITS, dec.decode(encrypted.iv)))
            String(cipher.doFinal(dec.decode(encrypted.data)),
                Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    private fun deriveKey(
        password: String, salt: ByteArray, iterations: Int
    ): SecretKeySpec {
        val spec = PBEKeySpec(
            password.toCharArray(), salt, iterations, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }
}
