package com.han.linka

/**
 * Myanmar ေ (U+1031) input modes — pure, Android-free.
 *
 * ေ renders before its consonant but is stored after it
 * (ကေ = U+1000 U+1031). Two mutually exclusive modes, chosen by
 * Settings -> Typing -> Myanmar Smart Input Mode (default OFF):
 *
 * OFF (canonical order): plain commits only. Type the consonant
 * first, then ေ: က then ေ -> ကေ. No smart reordering at all.
 *
 * ON (pre-vowel / visual order, Gboard-like): ေ is typed BEFORE
 * its consonant and reordered behind it: ေ then က -> ကေ.
 * Strict order: ေ typed immediately after a bare consonant
 * cluster is NOT inserted into the editor. It is held invisibly
 * for exactly one following key: a medial or a ော-forming
 * vowel (ာ/ါ/ံ/့) completes that syllable (က+ေ+ာ+ြ -> ကြော,
 * က+ေ+ျ -> ကျေ); a following consonant takes it as ITS
 * pre-vowel and is committed consonant+ေ in canonical order
 * (ရေပြ+ေ+လ -> ရေပြလေ, က+ေ+က -> ကကေ — the ေ belongs to
 * the second consonant, never the first); any other next input
 * (space, cursor move, selection) drops it, so က+ေ alone
 * stays က with nothing inserted. A ေ typed after a completed
 * syllable / space /
 * punctuation is pending for the next consonant (visual order);
 * right after a completed ေ-syllable it is provisional
 * (possible duplicate) and dropped if no consonant follows.
 *
 * Late medial reordering (ON): a medial typed after a vowel
 * suffix moves before the COMPLETE suffix of the active
 * syllable (ကော+ြ -> ကြော, ပျော, ကျာ), parsed by
 * [activeSyllableSuffix]; only that exact suffix is deleted and
 * recommitted once. Existing text outside the active syllable
 * is never reordered; no global normalization.
 */
object MyanmarEInputLogic {
    const val E: Char = '\u1031' // ေ

    /** Base consonants ေ can attach to (incl. independent အ). */
    val CONSONANTS: Set<Char> =
        "ကခဂဃငစဆဇဈညဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ".toSet()

    /** Medials that belong between consonant and vowel. */
    val MEDIALS: Set<Char> = "ျြွှ".toSet()

    /** Dependent vowel/tone signs a late medial must precede. */
    val DEPENDENT_VOWELS: Set<Char> =
        "\u102C\u102B\u102D\u102E\u102F\u1030\u1032\u1036\u1037".toSet() // ာ ါ ိ ီ ု ူ ဲ ံ ့

    /** Signs that can form the vowel suffix of an active syllable
     *  (dependent vowels + ေ + asat ္ + visarga း). */
    val SUFFIX_SIGNS: Set<Char> = DEPENDENT_VOWELS + E + '\u103A' + '\u1038'

    enum class Action {
        /** Commit [Decision.commit] if set, else the output. */
        COMMIT,
        /** Delete the pending ေ, commit consonant+ေ (canonical). */
        REORDER_PENDING_E,
        /** Drop the input (duplicate, or strict-order rejected ေ). */
        IGNORE,
        /** Delete the provisional pending ေ, then commit output. */
        DROP_PROVISIONAL_THEN_COMMIT,
        /** Delete [Decision.deleteCount] chars (the exact active
         *  suffix), then commit [Decision.commit] once. */
        REORDER_SUFFIX,
    }

    /**
     * [pendingE]: a committed ေ waiting for its consonant.
     * [provisionalE]: pending right after a completed ေ-syllable.
     * [heldE]: strict-order ေ after a bare consonant, NOT in the
     * editor; resolves on an immediately following medial /
     * ော-forming vowel (that syllable) or consonant (that
     * consonant's pre-vowel), dropped by anything else.
     */
    data class State(
        val pendingE: Boolean = false,
        val provisionalE: Boolean = false,
        val heldE: Boolean = false,
    )

    data class Decision(
        val action: Action,
        val state: State,
        val deleteCount: Int = 0,
        val commit: String? = null,
    )

    private val CLEARED = State()

    /** Index where the consonant cluster ending at [endExclusive]
     *  starts, or -1: consonant (+medials), allowing a stacked
     *  consonant (္+consonant) before it. */
    private fun clusterStart(before: String, endExclusive: Int): Int {
        var i = endExclusive - 1
        while (i >= 0 && before[i] in MEDIALS) i--
        if (i < 0 || before[i] !in CONSONANTS) return -1
        // Stacked base: …consonant+္+this consonant(+medials).
        if (i >= 2 && before[i - 1] == '\u1039' && before[i - 2] in CONSONANTS) {
            var j = i - 3
            while (j >= 0 && before[j] in MEDIALS) j--
            if (j >= 0 && before[j] in CONSONANTS) return j
            return i - 2
        }
        return i
    }

    /** True when [before] ends with a bare consonant cluster
     *  (consonant+medials, no vowel sign yet). */
    fun endsWithBareConsonant(before: String): Boolean =
        before.isNotEmpty() && before.last() !in SUFFIX_SIGNS &&
            clusterStart(before, before.length) >= 0 &&
            // Cluster must reach the end (no trailing non-medial).
            before.substring(clusterStart(before, before.length))
                .all { it in CONSONANTS || it in MEDIALS || it == '\u1039' }

    /** True when [before] ends with consonant(+medials)+ေ. */
    fun endsWithESyllable(before: String): Boolean =
        before.length >= 2 && before.last() == E &&
            endsWithBareConsonant(before.dropLast(1))

    /** The dependent-vowel suffix of the active syllable at the
     *  end of [before] (e.g. "ော" in ကော, "ာ" in ကာ, "ေ" in
     *  ကေ), or null when there is no consonant cluster + suffix.
     *  The cluster itself is never part of the suffix. */
    fun activeSyllableSuffix(before: String): String? {
        var i = before.length
        while (i > 0 && before[i - 1] in SUFFIX_SIGNS) i--
        if (i == before.length) return null
        if (clusterStart(before, i) < 0) return null
        return before.substring(i)
    }

    /** Medials already present in the active cluster of [before]
     *  (cluster = text before its vowel suffix). */
    private fun clusterMedials(before: String): Set<Char> {
        val suffix = activeSyllableSuffix(before)
        val clusterEnd = before.length - (suffix?.length ?: 0)
        val start = clusterStart(before, clusterEnd)
        if (start < 0) return emptySet()
        return before.substring(start, clusterEnd).filter { it in MEDIALS }.toSet()
    }

    /**
     * Decide one key output. [before] is text before the cursor,
     * [state] the state from the previous key. [smartMode] false
     * (default) = canonical order, plain commit; true = strict
     * pre-vowel ေ + smart reordering (see class doc).
     * [hasSelection] forces a plain commit. [autoAa] mirrors the
     * auto ာ/ါ preference for a held-ေ + ာ completion.
     */
    fun decide(
        output: String,
        before: String,
        state: State,
        hasSelection: Boolean = false,
        smartMode: Boolean = false,
        autoAa: Boolean = true,
    ): Decision {
        if (!smartMode || hasSelection) return Decision(Action.COMMIT, CLEARED)
        val single = output.singleOrNull()

        // Strict-order held ေ: resolve or drop on this key.
        if (state.heldE) {
            when {
                single == E -> return Decision(Action.IGNORE, state)
                single != null && single in MEDIALS -> {
                    if (single in clusterMedials(before)) {
                        return Decision(Action.IGNORE, CLEARED)
                    }
                    // က + held-ေ + ျ -> ကျေ (append medial+ေ).
                    return Decision(Action.COMMIT, CLEARED,
                        commit = "$single$E")
                }
                single != null && single in "\u102C\u102B\u1036\u1037" -> {
                    // က + held-ေ + ာ -> ကော (diphthong completion).
                    val vowel = if (single == '\u102C' || single == '\u102B') {
                        if (!autoAa) single
                        else {
                            val start = clusterStart(before, before.length)
                            val cluster = if (start >= 0)
                                before.substring(start) else ""
                            val base = cluster.firstOrNull { it in CONSONANTS }
                            val tall = cluster.none { it in MEDIALS } &&
                                base != null && base in "ခဂငဒပဝ"
                            if (tall) '\u102B' else '\u102C'
                        }
                    } else single
                    return Decision(Action.COMMIT, CLEARED,
                        commit = "$E$vowel")
                }
                single != null && single in CONSONANTS -> {
                    // Held ေ is the PRE-VOWEL of this next
                    // consonant: commit consonant+ေ canonical,
                    // e.g. ရေပြ + held-ေ + လ -> ရေပြလေ.
                    // Never attached to the previous consonant.
                    return Decision(Action.COMMIT, CLEARED,
                        commit = "$single$E")
                }
                // Anything else drops the held ေ and is processed
                // normally below with cleared state.
                else -> return decide(output, before, CLEARED,
                    hasSelection = false, smartMode = true, autoAa = autoAa)
            }
        }

        return when {
            single == E -> when {
                // Second ေ while one is already pending: duplicate.
                state.pendingE && before.lastOrNull() == E ->
                    Decision(Action.IGNORE, state)
                // Strict ON order: after a bare consonant cluster
                // ေ is NOT inserted; held for one resolving key.
                endsWithBareConsonant(before) ->
                    Decision(Action.IGNORE, State(heldE = true))
                // Otherwise pending for the next consonant;
                // provisional only after a completed ေ-syllable.
                else -> Decision(
                    Action.COMMIT,
                    State(pendingE = true, provisionalE = endsWithESyllable(before)),
                )
            }
            // Multi-char ော/ေါ key right after a completed
            // ေ-syllable: ကေ + ော -> ကော (no duplicate ေ).
            output.length == 2 && output[0] == E &&
                endsWithESyllable(before) ->
                Decision(Action.REORDER_SUFFIX, CLEARED,
                    deleteCount = 1, commit = output)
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
                val suffix = activeSyllableSuffix(before)
                when {
                    before.lastOrNull() == single ->
                        Decision(Action.IGNORE, CLEARED)
                    // Late medial before the complete vowel suffix:
                    // ကော+ြ -> ကြော, ကေ+ျ -> ကျေ, ကာ+ျ -> ကျာ.
                    suffix != null ->
                        if (single in clusterMedials(before)) {
                            Decision(Action.IGNORE, CLEARED)
                        } else {
                            // A medial makes ာ short (ပျော, ကျာ):
                            // normalize a tall ါ in the suffix.
                            Decision(Action.REORDER_SUFFIX, CLEARED,
                                deleteCount = suffix.length,
                                commit = single + if (autoAa)
                                    suffix.replace('\u102B', '\u102C')
                                else suffix)
                        }
                    state.provisionalE && before.lastOrNull() == E ->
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
                    // ကံ+ု/ူ/ိ/ီ -> ကုံ-style: vowel before anusvara.
                    last == 'ံ' && single in "\u102F\u1030\u102D\u102E" ->
                        Decision(Action.REORDER_SUFFIX, CLEARED,
                            deleteCount = 1, commit = "$singleံ")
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
     *  provisional pending ေ is dropped from the editor; a held
     *  strict-order ေ was never inserted, so nothing to delete.
     *  Returns true when the caller must delete one char first.
     *  Caller always clears the state. */
    fun dropProvisionalOnOtherAction(before: String, state: State): Boolean =
        state.provisionalE && before.lastOrNull() == E

    enum class BackspaceAction {
        /** Cancel held/preview \u1031 only; delete no real text.
         *  The consonant before it must stay (previously
         *  Backspace deleted that consonant and the composing
         *  preview \u1031 survived, shifting onto neighbours). */
        CANCEL_HELD_E,
        /** Delete exactly the trailing \u1031 sign (1 char),
         *  keeping its consonant, in every mode. Grapheme
         *  delete would take the whole syllable. */
        DELETE_E_ONLY,
        /** Ordinary grapheme/selection delete. */
        NORMAL,
    }

    fun backspaceAction(
        before: String,
        state: State,
        previewActive: Boolean = false,
        hasSelection: Boolean = false,
    ): BackspaceAction = when {
        hasSelection -> BackspaceAction.NORMAL
        state.heldE || previewActive -> BackspaceAction.CANCEL_HELD_E
        before.lastOrNull() == E -> BackspaceAction.DELETE_E_ONLY
        else -> BackspaceAction.NORMAL
    }

    /**
     * Auto ာ/ါ (and ော/ေါ) form selection (extracted from the
     * service in v2.81 so it is regression-tested): tall ါ after
     * ခဂငဒပဝ with no medial, short ာ otherwise. Never ADDS a
     * sign — typing ကွ must stay ကွ (v2.80).
     */
    fun resolveAutoAa(before: String, output: String, autoAa: Boolean): String {
        if (!autoAa ||
            (output != "ာ" && output != "ါ" && output != "ော" && output != "ေါ")) {
            return output
        }
        var medial = false
        var base: Char? = null
        var i = before.length - 1
        while (i >= 0) {
            val c = before[i]
            when {
                c in MEDIALS -> medial = true
                c == E -> Unit
                c in CONSONANTS -> { base = c; break }
                else -> break
            }
            i--
        }
        if (base == null) return output
        val tall = !medial && base in "ခဂငဒပဝ"
        return when (output) {
            "ာ", "ါ" -> if (tall) "ါ" else "ာ"
            else -> if (tall) "ေါ" else "ော"
        }
    }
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
