package com.han.linka

/**
 * Display-only key legends. Myanmar vowel/medial signs are combining
 * marks; Han wants them shown on a dotted circle (\u25CC) like Unicode
 * charts, e.g. \u25CC\u102c, \u25CC\u103a. This only changes what the
 * key / hint / popup / preview draws \u2014 the committed output text
 * never contains the dotted circle.
 */
object KeyLabelLogic {
    const val DOTTED_CIRCLE = "\u25CC"

    fun display(label: String): String {
        if (label.isEmpty() || label.startsWith(DOTTED_CIRCLE)) return label
        val type = Character.getType(label[0])
        return if (type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
        ) DOTTED_CIRCLE + label else label
    }
}
