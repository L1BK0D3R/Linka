package com.han.linka

/**
 * Keyboard activation gate (v2.29): Linka must be both enabled in
 * Android's input-method settings AND selected as the current input
 * method. Until both are true the setup screen/banner stays visible
 * on every Settings open — a previously "finished" wizard or a deep
 * link must never hide an incomplete setup.
 */
object SetupGateLogic {
    enum class State { NEEDS_ENABLE, NEEDS_SELECT, READY }

    fun state(enabled: Boolean, selected: Boolean): State = when {
        !enabled -> State.NEEDS_ENABLE
        !selected -> State.NEEDS_SELECT
        else -> State.READY
    }

    fun isComplete(enabled: Boolean, selected: Boolean): Boolean =
        state(enabled, selected) == State.READY

    /** Page Settings must open on, given the requested deep link. */
    fun openingPage(
        enabled: Boolean,
        selected: Boolean,
        requestedPage: String?,
        wizardCompleted: Boolean
    ): String? = when {
        !isComplete(enabled, selected) -> "Setup"
        requestedPage != null -> requestedPage
        !wizardCompleted -> "Setup"
        else -> null
    }

    /** DEFAULT_INPUT_METHOD is "package/class"; match package exactly. */
    fun isSelectedPackage(defaultInputMethod: String?, packageName: String): Boolean =
        defaultInputMethod?.substringBefore('/') == packageName
}
