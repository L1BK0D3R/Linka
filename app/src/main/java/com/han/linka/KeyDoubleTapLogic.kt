package com.han.linka

/** Double-tap secondary policy for Myanmar layout keys. */
object KeyDoubleTapLogic {
    /** Quick second tap window; a pause longer than this repeats the
     *  base character normally (မမ typed slowly stays မမ). */
    const val WINDOW_MS = 320L

    /**
     * Every Myanmar-layout key with a secondary (hint) character swaps
     * to that secondary on a quick double tap — consonants and digits
     * included, not just combining signs. English/PC keys always
     * repeat their base character; their alternates stay on the
     * long-press popup.
     */
    fun shouldSwap(
        isMyanmarLayout: Boolean,
        hasSecondary: Boolean,
        previousMatches: Boolean,
        withinWindow: Boolean
    ): Boolean = isMyanmarLayout && hasSecondary && previousMatches && withinWindow

    /**
     * The secondary to swap to for a second tap at the same physical
     * key position, or null. Same-position matters because Shift
     * turns off after the first tap: the key under the finger then
     * shows the normal-layer character, which is exactly the shifted
     * key's secondary (tap ဍ twice -> ဈ, not ဍဈ). A different key
     * whose output merely equals the previous secondary (မ then အ)
     * must never swap.
     */
    fun replacementFor(
        keyOutput: String,
        lastOutput: String,
        lastSecondary: String?,
        samePosition: Boolean
    ): String? {
        if (!samePosition || lastSecondary.isNullOrEmpty()) return null
        if (lastSecondary == lastOutput) return null
        return if (keyOutput == lastOutput || keyOutput == lastSecondary)
            lastSecondary else null
    }

    /**
     * Whether the text before the cursor ends with what the first tap
     * inserted. Auto ာ/ါ (and ော/ေါ) may have inserted the other
     * form, which still counts as that key's own character.
     */
    /**
     * A medial can be reordered before a vowel suffix by Myanmar Smart
     * Input (e.g. ရေ + ျ becomes ရျေ). In that case the inserted key
     * output is not the final code point, so match the complete suffix.
     */
    private fun reorderedMedialLength(before: String, output: String): Int {
        if (output.length != 1 || output[0] !in MyanmarEInputLogic.MEDIALS) {
            return 0
        }
        val suffix = MyanmarEInputLogic.activeSyllableSuffix(before) ?: return 0
        val medialEnd = before.length - suffix.length
        return if (before.substring(0, medialEnd).endsWith(output)) {
            output.length + suffix.length
        } else 0
    }

    fun insertedMatches(before: String?, output: String, autoAa: Boolean): Boolean {
        if (before == null || output.isEmpty()) return false
        if (before.endsWith(output)) return true
        if (reorderedMedialLength(before, output) > 0) return true
        if (!autoAa) return false
        return when (output) {
            "ါ" -> before.endsWith("ာ")
            "ာ" -> before.endsWith("ါ")
            "ေါ" -> before.endsWith("ော")
            "ော" -> before.endsWith("ေါ")
            else -> false
        }
    }

    /**
     * For a reordered medial, return the replacement tail with the
     * original vowel/tone suffix restored after the secondary medial.
     * Example: before=ရျေ့, output=ျ, secondary=ှ -> ရှေ့.
     */
    fun reorderedMedialReplacement(
        before: String?,
        output: String,
        secondary: String
    ): String? {
        if (before == null) return null
        val total = reorderedMedialLength(before, output)
        if (total == 0) return null
        val suffix = MyanmarEInputLogic.activeSyllableSuffix(before) ?: return null
        return secondary + suffix
    }

    /** Number of UTF-16 code units to remove before inserting the secondary. */
    fun replacementDeleteCount(before: String?, output: String, autoAa: Boolean): Int {
        if (!insertedMatches(before, output, autoAa) || before == null) return 0
        return reorderedMedialLength(before, output).takeIf { it > 0 } ?: output.length
    }

    /**
     * How to apply a double tap whose base sign and secondary sign can
     * BOTH belong to the same syllable (v2.79). [deleteCount] chars
     * before the cursor are removed, then [commit] is inserted —
     * through commitChar when [viaCommitChar] (so auto ာ/ါ sees the
     * medial), raw otherwise. An empty [commit] with deleteCount 0
     * is a deliberate no-op: the syllable already has both signs.
     */
    data class CoOccurringPlan(
        val deleteCount: Int,
        val commit: String,
        val viaCommitChar: Boolean = false,
    )

    // Pairs where the secondary is typed AFTER the base in canonical
    // order, so a double tap ADDS it and keeps the base:
    //   ပြ + double-ြ -> ပြဲ (not ပဲ), ကျ -> ကျှ, ကွ -> ကွာ, ကံ -> ကံ့.
    private val APPEND_PAIRS = mapOf(
        "ြ" to "ဲ", "ျ" to "ှ", "ွ" to "ါ", "ံ" to "့",
    )

    // The same four pairs typed in the other order. These do NOT
    // complete the syllable (v2.80): double-tapping ါ is how ွ is
    // typed, so ကာ + double-ါ must swap to ကွ, not auto-complete
    // to ကွာ (Han's report). Same for က့ + double-့ -> ကံ. They
    // are listed only so an already-complete syllable stays a
    // no-op instead of a corrupting swap (ကွာ + double-ါ must
    // not become ကွွ). ကွာ/ကံ့/ကြဲ/ကျှ are still reachable via
    // the append direction (ကွ + double-ွ, ပြ + double-ြ …).
    private val INSERT_BEFORE_PAIRS = mapOf(
        "ဲ" to "ြ", "ှ" to "ျ", "ါ" to "ွ", "့" to "ံ",
    )

    /**
     * Audit of every Myanmar double-tap pair (both layers): only the
     * four sign pairs above co-occur in one syllable. Every other
     * pair is mutually exclusive (ိ/ီ, ်/္) or a standalone
     * consonant/digit/independent vowel (မ/၎င်း, ဈ/၁, ေ/ဗ, ု/ဒ,
     * ာ/ဦ, ၊/။ …), so those keep the plain replace behaviour and
     * this returns null for them. Also null when the base sign is
     * standalone (no syllable to complete — plain toggle), or when
     * a vowel suffix already occupies the syllable (ကြော +
     * double-ြ stays the old toggle, ပြဲေ is not a syllable).
     */
    fun coOccurringPlan(
        before: String?,
        output: String,
        secondary: String,
        autoAa: Boolean,
    ): CoOccurringPlan? {
        if (before.isNullOrEmpty()) return null
        val append = APPEND_PAIRS[output] == secondary
        val insertBefore = INSERT_BEFORE_PAIRS[output] == secondary
        // Asat on a complete syllable (လိုက် + double-်): no-op,
        // never swap to stacked ္. Bare ကက် + double-် still
        // swaps to က္ (typing stacked consonants).
        if (output == "်" && secondary == "္") {
            val body = before.dropLast(1)
            val hasVowel = body.takeLastWhile {
                it in MyanmarEInputLogic.CONSONANTS ||
                    it in MyanmarEInputLogic.MEDIALS ||
                    it in MyanmarEInputLogic.SUFFIX_SIGNS
            }.any { it in MyanmarEInputLogic.DEPENDENT_VOWELS ||
                it == MyanmarEInputLogic.E }
            return if (before.endsWith("်") && hasVowel)
                CoOccurringPlan(0, "") else null
        }
        if (!append && !insertBefore) return null

        // Medial already before a vowel suffix: the syllable is
        // complete, so NEVER append (v2.82). ရျေ + double-ျ must
        // swap to ရှေ, not add ှ (ရျှေ). Medial->medial swaps
        // plainly via reorderedMedialReplacement (ျ<->ှ); a
        // vowel/tone secondary (ြ->ဲ, ွ->ါ) is a no-op because
        // the syllable already has its vowel (ကြော, ကွေ, ပြဲ,
        // ကွာ stay as-is).
        val reordered = reorderedMedialLength(before, output)
        if (reordered > 0) {
            val suffix = MyanmarEInputLogic.activeSyllableSuffix(before)
                ?: return null
            val secondaryVariant = secondary == "ါ" &&
                (suffix == "ာ" || suffix == "ါ")
            if (suffix == secondary || secondaryVariant) {
                return CoOccurringPlan(0, "")
            }
            if (secondary.length == 1 &&
                secondary[0] in MyanmarEInputLogic.MEDIALS) {
                return null // plain medial swap
            }
            return CoOccurringPlan(0, "")
        }

        // The base sign must be the trailing character (ါ may have
        // been auto-converted to ာ). Count duplicates: with Smart
        // Input off, ပြ + pause + ြ inserts a second ြ (ပြြ); the
        // double tap that follows must still land on ပြဲ, so extra
        // copies are deleted, never kept.
        val baseChars = if (output == "ါ") setOf('ာ', 'ါ')
            else setOf(output[0])
        if (before.last() !in baseChars) return null
        var duplicates = 0
        while (duplicates < before.length &&
            before[before.length - 1 - duplicates] in baseChars) {
            duplicates++
        }
        val context = before.dropLast(duplicates)
        if (context.isEmpty()) return null // standalone sign: toggle
        val prev = context.last()
        val consonants = MyanmarEInputLogic.CONSONANTS
        val medials = MyanmarEInputLogic.MEDIALS
        // Syllable already contains the secondary sign (ပြဲ typed
        // via the shift ဲ key, ကွာ, ကံ့, ကျှ): keep it as-is.
        // Current syllable only: suffix signs + medials + one base
        // consonant (plus a stacked consonant before it). Earlier
        // syllables in the same word must not count (ကွာကာ +
        // double-ါ still swaps the last syllable to ကွာကွ).
        var syllableStart = context.length
        while (syllableStart > 0 &&
            (context[syllableStart - 1] in medials ||
                context[syllableStart - 1] in
                    MyanmarEInputLogic.SUFFIX_SIGNS)) {
            syllableStart--
        }
        if (syllableStart > 0 && context[syllableStart - 1] in consonants) {
            syllableStart--
            if (syllableStart >= 2 && context[syllableStart - 1] == '္' &&
                context[syllableStart - 2] in consonants) {
                syllableStart -= 2
            }
        }
        val syllable = context.substring(syllableStart)
        if (secondary[0] in syllable &&
            syllable.any { it in consonants }) {
            return CoOccurringPlan(0, "")
        }
        // Append validity (v2.82): ြ+ဲ only on ya-yit consonants
        // and ျ+ှ only where both medials can stack. လြ +
        // double-ြ swaps to လဲ (လြဲ is not a syllable); ရျ +
        // double-ျ swaps to ရှ. ပြဲ / ကျှ still append.
        if (append && (output == "ြ" || output == "ျ")) {
            val base = syllable.firstOrNull { it in consonants }
            val allowed = if (output == "ြ") "ကခဂငပဖဗမ"
                else "ကခဂစဆဇတထပဖဗမလသ"
            if (base == null || base !in allowed) return null
        }
        return when {
            // Medial base: must hang on a consonant cluster with no
            // vowel yet (ပြ, ကျ, ကွ, ကြွ). A vowel before the medial
            // (ကာြ, Smart off) is not a syllable to complete.
            output in listOf("ြ", "ျ", "ွ") -> {
                if (prev !in consonants && prev !in medials) null
                else CoOccurringPlan(duplicates - 1, secondary,
                    viaCommitChar = true)
            }
            // ံ base follows a consonant/medial/vowel (ကံ, ကုံ, ကြံ).
            output == "ံ" -> {
                if (prev in consonants || prev in medials ||
                    prev in MyanmarEInputLogic.SUFFIX_SIGNS) {
                    CoOccurringPlan(duplicates - 1, secondary,
                        viaCommitChar = true)
                } else null
            }
            // Insert-before (ကာ + double-ါ, က့ + double-့, ကဲ,
            // ကှ): plain swap to the secondary (ကွ, ကံ, ကြ, ကျ).
            // The already-complete no-op above is the only
            // exception. autoAa is unused here now.
            else -> null
        }
    }
}
