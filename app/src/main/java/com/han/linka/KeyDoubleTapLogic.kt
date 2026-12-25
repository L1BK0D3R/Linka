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
}
