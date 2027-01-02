package com.han.linka.panels

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.han.linka.Icon
import com.han.linka.Palette
import com.han.linka.UnitConverterLogic

/**
 * Unit converter panel (v2.71): category chips, from/to unit
 * chips with swap, live result, own numeric keypad. Header
 * insert button (and tapping the result) inserts
 * "1 km = 0.62137119 mi" into the text field.
 */
object UnitConverterPanel {

    class State {
        var categoryId: String = "length"
        var fromId: String = "km"
        var toId: String = "mi"
        var input: String = "1"

        fun setCategory(id: String) {
            val cat = UnitConverterLogic.category(id)
            categoryId = cat.id
            fromId = cat.defaultFrom
            toId = cat.defaultTo
        }

        fun swap() {
            val tmp = fromId
            fromId = toId
            toId = tmp
        }
    }

    interface Host {
        val context: Context
        val palette: Palette
        fun dp(value: Int): Int
        fun rounded(color: Int, radiusDp: Int, stroke: Int? = null):
            android.graphics.drawable.GradientDrawable
        fun panelHeader(title: String, icon: Icon?, actionIcon: Icon?,
            actionDesc: String, onAction: () -> Unit): View
        fun attachPressEffect(view: View)
        fun feedback()
        fun insert(text: String)
        fun close()
        fun rebuild()
    }

    fun build(host: Host, state: State): View {
        val cat = UnitConverterLogic.category(state.categoryId)
        val container = LinearLayout(host.context).apply {
            orientation = LinearLayout.VERTICAL
        }
        fun insertResult() {
            val line = UnitConverterLogic.resultLine(
                state.categoryId, state.input, state.fromId, state.toId)
            if (line != null) {
                host.insert(line)
                host.close()
            }
        }
        container.addView(host.panelHeader(
            "Unit converter", Icon.RULER, Icon.INSERT,
            "Insert result") { insertResult() })

        // Category chips.
        container.addView(chipRow(host, UnitConverterLogic.categories.map {
            it.label to (it.id == state.categoryId)
        }) { index ->
            state.setCategory(UnitConverterLogic.categories[index].id)
            host.rebuild()
        })

        // From unit chips + swap.
        container.addView(unitRow(host, "From", cat, state.fromId,
            swap = true) { unitId ->
            if (unitId == null) state.swap() else state.fromId = unitId
            host.rebuild()
        })
        // To unit chips.
        container.addView(unitRow(host, "To", cat, state.toId,
            swap = false) { unitId ->
            if (unitId != null) state.toId = unitId
            host.rebuild()
        })

        // Value + live result.
        val value = UnitConverterLogic.parseInput(state.input)
        val result = value?.let {
            UnitConverterLogic.convert(
                state.categoryId, it, state.fromId, state.toId)
        }
        container.addView(TextView(host.context).apply {
            text = "${state.input.ifBlank { "0" }} " +
                cat.unit(state.fromId).symbol
            contentDescription = "Value: $text"
            textSize = 24f
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setTextColor(host.palette.keyText)
            setPadding(host.dp(14), host.dp(2), host.dp(14), 0)
        })
        container.addView(TextView(host.context).apply {
            text = if (result != null)
                "= ${UnitConverterLogic.format(result)} " +
                    cat.unit(state.toId).symbol
            else ""
            contentDescription = "Result: $text. Tap to insert"
            textSize = 19f
            gravity = Gravity.END
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(host.palette.accent)
            setPadding(host.dp(14), 0, host.dp(14), host.dp(2))
            host.attachPressEffect(this)
            setOnClickListener { host.feedback(); insertResult() }
        })

        // Numeric keypad.
        val rows = listOf(
            listOf("7", "8", "9", "⌫"),
            listOf("4", "5", "6", "C"),
            listOf("1", "2", "3", "+/-"),
            listOf("0", "00", ".", "⏎")
        )
        for (rowKeys in rows) {
            val row = LinearLayout(host.context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                setPadding(host.dp(4), host.dp(1), host.dp(4), host.dp(1))
            }
            for (key in rowKeys) {
                val isInsert = key == "⏎"
                val isOperator = key in listOf("⌫", "C", "+/-")
                row.addView(TextView(host.context).apply {
                    text = key
                    contentDescription = when (key) {
                        "⌫" -> "Delete"
                        "C" -> "Clear"
                        "+/-" -> "Plus minus"
                        "⏎" -> "Insert result"
                        else -> key
                    }
                    textSize = if (isOperator || isInsert) 18f else 22f
                    gravity = Gravity.CENTER
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL)
                    setTextColor(when {
                        isInsert -> host.palette.onAccent
                        isOperator -> host.palette.accent
                        else -> host.palette.keyText
                    })
                    background = host.rounded(when {
                        isInsert -> host.palette.accent
                        isOperator -> host.palette.accentContainer
                        else -> host.palette.keyBackground
                    }, 16, host.palette.outline)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                    ).apply {
                        setMargins(host.dp(3), host.dp(2),
                            host.dp(3), host.dp(2))
                    }
                    host.attachPressEffect(this)
                    setOnClickListener {
                        host.feedback()
                        if (isInsert) {
                            insertResult()
                        } else if (key == "00") {
                            state.input = UnitConverterLogic.appendKey(
                                UnitConverterLogic.appendKey(
                                    state.input, "0"), "0")
                            host.rebuild()
                        } else {
                            state.input = UnitConverterLogic.appendKey(
                                state.input, key)
                            host.rebuild()
                        }
                    }
                })
            }
            container.addView(row)
        }
        return container
    }

    /** Scrollable chip row; selected chip is accent-filled. */
    private fun chipRow(host: Host, items: List<Pair<String, Boolean>>,
        onPick: (Int) -> Unit): View {
        val row = LinearLayout(host.context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(host.dp(6), host.dp(2), host.dp(6), host.dp(2))
        }
        items.forEachIndexed { index, (label, selected) ->
            row.addView(TextView(host.context).apply {
                text = label
                contentDescription = label
                textSize = 13.5f
                typeface = Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                isSingleLine = true
                setTextColor(if (selected) host.palette.onAccent
                    else host.palette.keyText)
                background = host.rounded(
                    if (selected) host.palette.accent
                    else host.palette.specialKeyBackground, 18)
                setPadding(host.dp(12), host.dp(7), host.dp(12), host.dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(host.dp(3), 0, host.dp(3), 0) }
                host.attachPressEffect(this)
                setOnClickListener { host.feedback(); onPick(index) }
            })
        }
        return HorizontalScrollView(host.context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** Label + unit chips; null pick = swap tapped (From row only). */
    private fun unitRow(host: Host, label: String,
        cat: UnitConverterLogic.Category, selectedId: String,
        swap: Boolean, onPick: (String?) -> Unit): View {
        val outer = LinearLayout(host.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        outer.addView(TextView(host.context).apply {
            text = label
            textSize = 13f
            setTextColor(host.palette.mutedText)
            setPadding(host.dp(14), 0, host.dp(2), 0)
            layoutParams = LinearLayout.LayoutParams(
                host.dp(44), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        val chips = chipRow(host, cat.units.map {
            it.symbol to (it.id == selectedId)
        }) { index -> onPick(cat.units[index].id) }
        chips.layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        outer.addView(chips)
        if (swap) {
            outer.addView(TextView(host.context).apply {
                text = "⇅"
                contentDescription = "Swap units"
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(host.palette.accent)
                background = host.rounded(
                    host.palette.accentContainer, 14)
                layoutParams = LinearLayout.LayoutParams(
                    host.dp(44), host.dp(36)
                ).apply { setMargins(0, 0, host.dp(8), 0) }
                host.attachPressEffect(this)
                setOnClickListener { host.feedback(); onPick(null) }
            })
        }
        return outer
    }
}
