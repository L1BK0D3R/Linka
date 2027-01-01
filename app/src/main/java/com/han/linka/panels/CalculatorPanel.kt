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
import com.han.linka.CalculatorLogic
import com.han.linka.Icon
import com.han.linka.Palette

/**
 * Calculator panel, extracted from the service (WM stage 3,
 * panel-per-file, gradual). Behaviour identical to v2.40; the
 * service only supplies [Host] services and owns [State].
 */
object CalculatorPanel {

    class State {
        var expr: String = ""
        var history: List<String> = emptyList()
    }

    interface Host {
        val context: Context
        val palette: Palette
        fun dp(value: Int): Int
        fun rounded(color: Int, radiusDp: Int, stroke: Int? = null): android.graphics.drawable.GradientDrawable
        fun chip(label: String, onClick: () -> Unit): TextView
        fun panelHeader(title: String, icon: Icon?, actionIcon: Icon?,
            actionDesc: String, onAction: () -> Unit): View
        fun attachPressEffect(view: View)
        fun feedback()
        fun insert(text: String)
        fun close()
        fun rebuild()
    }

    fun build(host: Host, state: State): View {
        val container = LinearLayout(host.context).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(host.panelHeader("Calculator", Icon.CALCULATOR, Icon.INSERT, "Insert result") {
            val result = CalculatorLogic.preview(state.expr)
            if (result.isNotEmpty()) {
                host.insert(result)
                host.close()
            }
        })
        val preview = CalculatorLogic.preview(state.expr)
        container.addView(TextView(host.context).apply {
            text = state.expr.ifBlank { "0" }
            contentDescription = "Expression: ${state.expr.ifBlank { "0" }}"
            textSize = 24f
            gravity = Gravity.END
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.START
            setTextColor(host.palette.keyText)
            setPadding(host.dp(14), host.dp(2), host.dp(14), 0)
        })
        container.addView(TextView(host.context).apply {
            text = if (preview.isNotEmpty() &&
                CalculatorLogic.normalizeDigits(state.expr)
                    .replace(" ", "") != preview.replace(",", "")) {
                "= $preview"
            } else ""
            contentDescription = "Result: $preview"
            textSize = 17f
            gravity = Gravity.END
            setTextColor(host.palette.accent)
            setPadding(host.dp(14), 0, host.dp(14), host.dp(2))
        })
        if (state.history.isNotEmpty()) {
            // History chips scroll; the Clear history button stays
            // pinned at the right so it is always reachable.
            // Long-press a chip to delete just that entry.
            val historyRow = LinearLayout(host.context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val historyBar = LinearLayout(host.context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            historyBar.addView(HorizontalScrollView(host.context).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(historyRow)
            })
            historyBar.addView(host.chip("Clear history") {
                state.history = emptyList()
                host.rebuild()
            }.apply {
                contentDescription = "Clear calculator history"
            })
            container.addView(historyBar)
            for (item in state.history) {
                historyRow.addView(host.chip(
                    CalculatorLogic.historyLabel(item)) {
                    state.expr = item.substringAfterLast("= ").trim()
                        .replace(",", "")
                    host.rebuild()
                }.apply {
                    contentDescription =
                        "${CalculatorLogic.historyLabel(item)}. " +
                            "Long-press to delete"
                    setOnLongClickListener {
                        host.feedback()
                        state.history = state.history.filter { it != item }
                        host.rebuild()
                        true
                    }
                })
            }
        }
        val rows = listOf(
            listOf("C", "(", ")", "⌫", "÷"),
            listOf("7", "8", "9", "×", "√"),
            listOf("4", "5", "6", "-", "x²"),
            listOf("1", "2", "3", "+", "%"),
            listOf("+/-", "0", ".", "π", "=")
        )
        for (rowKeys in rows) {
            val row = LinearLayout(host.context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                setPadding(host.dp(4), host.dp(1), host.dp(4), host.dp(1))
            }
            for (key in rowKeys) {
                val isEquals = key == "="
                val isOperator = key in listOf(
                    "C", "(", ")", "⌫", "÷", "×", "√", "-", "x²",
                    "+", "%", "+/-", "π")
                row.addView(TextView(host.context).apply {
                    text = key
                    contentDescription = when (key) {
                        "⌫" -> "Delete"
                        "÷" -> "Divide"
                        "×" -> "Multiply"
                        "√" -> "Square root"
                        "x²" -> "Square"
                        "+/-" -> "Plus minus"
                        "=" -> "Equals"
                        else -> key
                    }
                    textSize = if (isOperator || isEquals) 20f else 22f
                    gravity = Gravity.CENTER
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL)
                    setTextColor(when {
                        isEquals -> host.palette.onAccent
                        isOperator -> host.palette.accent
                        else -> host.palette.keyText
                    })
                    background = host.rounded(when {
                        isEquals -> host.palette.accent
                        isOperator -> host.palette.accentContainer
                        else -> host.palette.keyBackground
                    }, 16, host.palette.outline)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                    ).apply { setMargins(host.dp(3), host.dp(2), host.dp(3), host.dp(2)) }
                    host.attachPressEffect(this)
                    setOnClickListener {
                        host.feedback()
                        if (key == "=") {
                            val result =
                                CalculatorLogic.preview(state.expr)
                            if (result.isNotEmpty()) {
                                val entry = CalculatorLogic
                                    .historyEntry(state.expr, result)
                                state.history = (listOf(entry) +
                                    state.history.filter { it != entry })
                                    .take(10)
                                state.expr = result.replace(",", "")
                            }
                        } else {
                            state.expr = CalculatorLogic.appendKey(
                                state.expr, key)
                        }
                        host.rebuild()
                    }
                })
            }
            container.addView(row)
        }
        return container
    }
}
