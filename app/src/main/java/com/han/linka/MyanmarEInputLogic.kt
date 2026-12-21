package com.han.linka

/**
 * Myanmar ေ (U+1031) input modes — pure, Android-free.
 *
 * ေ renders before its consonant but is stored after it
 * (ကေ = U+1000 U+1031). Two mutually exclusive modes, chosen by
 * Settings -> Typing -> Myanmar Smart Input Mode (default OFF):
 *
 * OFF (canonical order): plain commits only. Type the consonant
 * first, then ေ: က then ေ -> ကေ. A ေ typed before a consonant is
 * left exactly as typed (no reordering).
 *
 * ON (pre-vowel / visual order, Gboard-like): every ေ is pending
 * for the NEXT consonant and is reordered behind it:
 * ေ then က -> ကေ. The after-consonant reading is disabled: in
 * က ေ က the ေ belongs to the second syllable -> ကကေ, never
 * ကေက. Mid-word visual order is ambiguous from text alone, so
 * the service tracks the pending state instead of guessing: a
 * pending ေ typed right after a completed ေ-syllable is
 * provisional (possible duplicate) and is dropped if no consonant
 * follows. Smart reordering also moves a late medial before its
 * vowel (ကေ+ျ -> ကျေ, ကာ+ျ -> ကျာ) and a vowel before a
 * preceding anusvara (ကံ+ု -> ကုံ). Only the active sequence at
 * the cursor is touched; existing text is never reordered.
 */
object MyanmarEInputLogic {
    const val E: Char = '\u1031' // ေ

    /** Base consonants ေ can attach to (incl. independent အ). */
    val CONSONANTS: Set<Char> =
        "ကခဂဃငစဆနဇဈဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ".toSet()

    /** Medials that belong between consonant and ေ (ကျေ = က+ျ+ေ). */
    val MEDIALS: Set<Char> = "ျြွှ".toSet()

    /** Dependent vowel/tone signs a late medial must precede. */
    val DEPENDENT_VOWELS: Set<Char> =
        "\u102C\u102B\u102D\u102E\u102F\u1030\u1032\u1036\u1037".toSet() // ာ ါ ိ ီ ု ူ ဲ ံ ့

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
        /** Delete the trailing mark, commit output + [Decision.trailing]. */
        REORDER_TRAILING,
    }

    data class State(val pendingE: Boolean = false, val provisionalE: Boolean = false)

    data class Decision(val action: Action, val state: State, val trailing: String = "")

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
     * [state] the pending state from the previous key.
     * [smartMode] false (default) = canonical order, plain commit;
     * true = pre-vowel ေ + smart reordering (see class doc).
     * [hasSelection] forces a plain commit (the selection is
     * replaced, nothing is reordered).
     */
    fun decide(
        output: String,
        before: String,
        state: State,
        hasSelection: Boolean = false,
        smartMode: Boolean = false,
    ): Decision {
        if (!smartMode || hasSelection) return Decision(Action.COMMIT, CLEARED)
        val single = output.singleOrNull()
        return when {
            single == E -> when {
                // Second ေ while one is already pending: duplicate.
                state.pendingE && before.lastOrNull() == E ->
                    Decision(Action.IGNORE, state)
                // Always pending for the next consonant, even right
                // after a bare consonant (after-order disabled).
                // Provisional only after a completed ေ-syllable
                // (possible duplicate, resolved by what follows).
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
                val last = before.lastOrNull()
                val cluster = before.dropLast(1)
                when {
                    last == single -> Decision(Action.IGNORE, CLEARED)
                    // ကေ+ျ typed late still means ကျေ. Skip a medial
                    // the cluster already has (duplicate).
                    endsWithESyllable(before) ->
                        if (single in cluster.takeLast(3)) {
                            Decision(Action.IGNORE, CLEARED)
                        } else {
                            Decision(Action.MEDIAL_BEFORE_E, CLEARED)
                        }
                    // ကာ+ျ -> ကျာ: medial before the vowel sign.
                    last != null && last in DEPENDENT_VOWELS &&
                        endsWithBareConsonant(cluster) ->
                        if (single in cluster.takeLast(3)) {
                            Decision(Action.IGNORE, CLEARED)
                        } else {
                            Decision(Action.REORDER_TRAILING, CLEARED, last.toString())
                        }
                    state.provisionalE && last == E ->
                        Decision(Action.DROP_PROVISIONAL_THEN_COMMIT, CLEARED)
                    else -> Decision(Action.COMMIT, CLEARED)
                }
            }
            single != null && single in DEPENDENT_VOWELS -> {
                val last = before.lastOrNull()
                when {
                    last == single -> Decision(Action.IGNORE, CLEARED)
                    // Duplicate provisional ေ then ာ: ကေ+ေ+ာ -> ကော.
                    state.provisionalE && last == E ->
                        Decision(Action.DROP_PROVISIONAL_THEN_COMMIT, CLEARED)
                    // Pending ေ then ာ/ါ/့…: က+ေ+ာ -> ကော (kept).
                    state.pendingE && last == E ->
                        Decision(Action.COMMIT, CLEARED)
                    // ကံ+ု/ူ/ိ -> ကုံ/ကူ႔-style canonical: vowel
                    // before anusvara.
                    last == 'ံ' && single in "\u102F\u1030\u102D\u102E" ->
                        Decision(Action.REORDER_TRAILING, CLEARED, "ံ")
                    else -> Decision(Action.COMMIT, CLEARED)
                }
            }
            single == '်' && before.lastOrNull() == '်' ->
                Decision(Action.IGNORE, CLEARED)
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
