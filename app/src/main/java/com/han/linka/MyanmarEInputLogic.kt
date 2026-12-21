package com.han.linka

/**
 * Flexible Myanmar ေ (U+1031) input — pure, Android-free.
 *
 * ေ renders before its consonant but is stored after it
 * (ကေ = U+1000 U+1031). The keyboard already reordered a
 * word-initial ေ+consonant; flexible mode (opt-in, default off)
 * extends that to any position so both typing orders produce the
 * same canonical text:
 *   ေ then က  ->  ကေ      က then ေ  ->  ကေ
 *
 * Mid-word visual order is ambiguous from text alone (in ကေကေ the
 * second ေ could be a duplicate or the next syllable's vowel), so
 * the service tracks a pending state instead of guessing from the
 * text: a ေ that did not attach to a preceding bare consonant is
 * "pending" for the next consonant. A pending ေ typed right after
 * a completed ေ-syllable is provisional — if the next input is not
 * a consonant it is removed again, so a duplicated ေ never stays.
 * A pending ေ anywhere else (start, after space/punctuation/other
 * vowel) is kept as typed, matching pre-existing behaviour.
 */
object MyanmarEInputLogic {
    const val E: Char = '\u1031' // ေ

    /** Base consonants ေ can attach to (incl. independent အ). */
    val CONSONANTS: Set<Char> =
        "ကခဂဃငစဆနဇဈဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ".toSet()

    /** Medials that belong between consonant and ေ (ကျေ = က+ျ+ေ). */
    val MEDIALS: Set<Char> = "ျြွှ".toSet()

    enum class Action {
        /** Commit [output] unchanged. */
        COMMIT,
        /** Delete the pending ေ, commit consonant+ေ (canonical). */
        REORDER_PENDING_E,
        /** Delete the trailing ေ, commit medial+ေ (canonical). */
        MEDIAL_BEFORE_E,
        /** Drop the input (duplicate ေ). */
        IGNORE,
        /** Delete the provisional pending ေ, then commit output. */
        DROP_PROVISIONAL_THEN_COMMIT,
    }

    data class State(val pendingE: Boolean = false, val provisionalE: Boolean = false)

    data class Decision(val action: Action, val state: State)

    private val CLEARED = State()

    /** True when [before] ends with a bare consonant cluster that a
     *  following ေ would attach to: consonant (+medials/stacked
     *  sign ္+consonant), with no vowel sign yet. */
    fun endsWithBareConsonant(before: String): Boolean {
        if (before.isEmpty()) return false
        var i = before.length - 1
        while (i >= 0 && before[i] in MEDIALS) i--
        if (i < 0) return false
        if (before[i] in CONSONANTS) {
            // င်္က style stack: consonant preceded by ္ is still a base.
            return true
        }
        return false
    }

    /** True when [before] ends with consonant(+medials)+ေ. */
    fun endsWithESyllable(before: String): Boolean {
        if (before.length < 2 || before.last() != E) return false
        return endsWithBareConsonant(before.dropLast(1))
    }

    /**
     * Decide one key output. [before] is text before the cursor,
     * [state] the pending state from the previous key. Only call
     * when flexible mode is enabled; disabled mode keeps the old
     * path untouched. [hasSelection] forces a plain commit (the
     * selection is replaced, nothing is reordered).
     */
    fun decide(
        output: String,
        before: String,
        state: State,
        hasSelection: Boolean = false,
    ): Decision {
        if (hasSelection) return Decision(Action.COMMIT, CLEARED)
        val single = output.singleOrNull()
        return when {
            single == E -> when {
                // Second ေ while one is already pending: duplicate.
                state.pendingE && before.lastOrNull() == E ->
                    Decision(Action.IGNORE, state)
                // Attaches to the bare consonant just typed: က+ေ.
                endsWithBareConsonant(before) ->
                    Decision(Action.COMMIT, CLEARED)
                // Standalone: pending for the next consonant.
                // Provisional only when it follows a completed
                // ေ-syllable (possible duplicate, resolved later).
                else -> Decision(
                    Action.COMMIT,
                    State(pendingE = true, provisionalE = endsWithESyllable(before)),
                )
            }
            single != null && single in CONSONANTS -> {
                if (state.pendingE && before.lastOrNull() == E) {
                    Decision(Action.REORDER_PENDING_E, CLEARED)
                } else {
                    // Pending state no longer matches the text
                    // (cursor moved etc.): never steal a ေ.
                    Decision(Action.COMMIT, CLEARED)
                }
            }
            single != null && single in MEDIALS -> {
                // ကေ+ျ typed late still means ကျေ; a medial alone
                // has no other reading. Skip if already present.
                val cluster = before.dropLast(1)
                if (endsWithESyllable(before) && single !in cluster.takeLast(3)) {
                    Decision(Action.MEDIAL_BEFORE_E, CLEARED)
                } else {
                    Decision(Action.COMMIT, CLEARED)
                }
            }
            else -> {
                if (state.provisionalE && before.lastOrNull() == E) {
                    Decision(Action.DROP_PROVISIONAL_THEN_COMMIT, CLEARED)
                } else {
                    Decision(Action.COMMIT, CLEARED)
                }
            }
        }
    }

    /** Non-character action (space/enter/switch/cursor): a
     *  provisional pending ေ is dropped, anything else is kept.
     *  Returns true when the caller must delete one char first. */
    fun dropProvisionalOnOtherAction(before: String, state: State): Boolean =
        state.provisionalE && before.lastOrNull() == E
}

/**
 * Language (globe) key tap vs long-press — pure decision so the
 * no-double-switch rule is testable. The touch handler fires the
 * long-press runnable at the threshold and marks the press
 * consumed; release then does nothing.
 */
object LanguageKeyLogic {
    enum class Action { SWITCH_LANGUAGE, SHOW_INPUT_METHOD_PICKER, NONE }

    fun onRelease(longPressFired: Boolean, cancelled: Boolean): Action = when {
        cancelled -> Action.NONE
        longPressFired -> Action.NONE // picker already shown on hold
        else -> Action.SWITCH_LANGUAGE
    }

    fun onLongPress(alreadyFired: Boolean): Action =
        if (alreadyFired) Action.NONE else Action.SHOW_INPUT_METHOD_PICKER
}
