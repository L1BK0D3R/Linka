package com.han.linka

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/**
 * Unit converter (v2.71, WM-style tool): length, weight,
 * temperature, volume, area, speed, time and data. Pure logic,
 * Android-free for JVM tests. Every unit carries its factor to the
 * category base unit; temperature is affine (offset + scale) so it
 * converts through Celsius instead.
 */
object UnitConverterLogic {

    data class UnitDef(
        val id: String,
        /** Short symbol shown on chips / in inserted text. */
        val symbol: String,
        val label: String,
        /** Multiply by this to get the category base unit. */
        val toBase: Double
    )

    data class Category(
        val id: String,
        val label: String,
        val units: List<UnitDef>,
        val defaultFrom: String,
        val defaultTo: String
    ) {
        fun unit(id: String): UnitDef =
            units.firstOrNull { it.id == id } ?: units.first()
    }

    private fun u(id: String, symbol: String, label: String,
        toBase: Double) = UnitDef(id, symbol, label, toBase)

    val categories: List<Category> = listOf(
        Category("length", "Length", listOf(
            u("mm", "mm", "Millimetre", 0.001),
            u("cm", "cm", "Centimetre", 0.01),
            u("m", "m", "Metre", 1.0),
            u("km", "km", "Kilometre", 1000.0),
            u("in", "in", "Inch", 0.0254),
            u("ft", "ft", "Foot", 0.3048),
            u("yd", "yd", "Yard", 0.9144),
            u("mi", "mi", "Mile", 1609.344)
        ), "km", "mi"),
        Category("weight", "Weight", listOf(
            u("mg", "mg", "Milligram", 0.000001),
            u("g", "g", "Gram", 0.001),
            u("kg", "kg", "Kilogram", 1.0),
            u("t", "t", "Tonne", 1000.0),
            u("oz", "oz", "Ounce", 0.028349523125),
            u("lb", "lb", "Pound", 0.45359237),
            // Myanmar viss (ပိဿာ) = 1.63293 kg; tical (ကျပ်သား) = viss/100.
            u("viss", "viss", "Viss (ပိဿာ)", 1.63293),
            u("tical", "tical", "Tical (ကျပ်သား)", 0.0163293)
        ), "kg", "lb"),
        Category("temperature", "Temperature", listOf(
            u("c", "°C", "Celsius", 1.0),
            u("f", "°F", "Fahrenheit", 1.0),
            u("k", "K", "Kelvin", 1.0)
        ), "c", "f"),
        Category("volume", "Volume", listOf(
            u("ml", "ml", "Millilitre", 0.001),
            u("l", "L", "Litre", 1.0),
            u("m3", "m³", "Cubic metre", 1000.0),
            u("tsp", "tsp", "Teaspoon", 0.00492892159375),
            u("tbsp", "tbsp", "Tablespoon", 0.01478676478125),
            u("cup", "cup", "Cup", 0.2365882365),
            u("floz", "fl oz", "Fluid ounce", 0.0295735295625),
            u("gal", "gal", "Gallon (US)", 3.785411784)
        ), "l", "gal"),
        Category("area", "Area", listOf(
            u("cm2", "cm²", "Square centimetre", 0.0001),
            u("m2", "m²", "Square metre", 1.0),
            u("ha", "ha", "Hectare", 10000.0),
            u("km2", "km²", "Square kilometre", 1000000.0),
            u("ft2", "ft²", "Square foot", 0.09290304),
            u("acre", "acre", "Acre", 4046.8564224),
            u("mi2", "mi²", "Square mile", 2589988.110336)
        ), "m2", "ft2"),
        Category("speed", "Speed", listOf(
            u("ms", "m/s", "Metres per second", 1.0),
            u("kmh", "km/h", "Kilometres per hour", 1000.0 / 3600.0),
            u("mph", "mph", "Miles per hour", 0.44704),
            u("kn", "kn", "Knot", 1852.0 / 3600.0)
        ), "kmh", "mph"),
        Category("time", "Time", listOf(
            u("s", "s", "Second", 1.0),
            u("min", "min", "Minute", 60.0),
            u("h", "h", "Hour", 3600.0),
            u("day", "day", "Day", 86400.0),
            u("week", "week", "Week", 604800.0)
        ), "h", "min"),
        Category("data", "Data", listOf(
            u("b", "B", "Byte", 1.0),
            u("kb", "KB", "Kilobyte", 1000.0),
            u("mb", "MB", "Megabyte", 1000000.0),
            u("gb", "GB", "Gigabyte", 1000000000.0),
            u("tb", "TB", "Terabyte", 1000000000000.0),
            u("kib", "KiB", "Kibibyte", 1024.0),
            u("mib", "MiB", "Mebibyte", 1048576.0),
            u("gib", "GiB", "Gibibyte", 1073741824.0)
        ), "mb", "gb")
    )

    fun category(id: String): Category =
        categories.firstOrNull { it.id == id } ?: categories.first()

    /** Convert [value] between two units of one category. */
    fun convert(categoryId: String, value: Double,
        fromId: String, toId: String): Double {
        val cat = category(categoryId)
        if (cat.id == "temperature") {
            val celsius = when (fromId) {
                "f" -> (value - 32.0) * 5.0 / 9.0
                "k" -> value - 273.15
                else -> value
            }
            return when (toId) {
                "f" -> celsius * 9.0 / 5.0 + 32.0
                "k" -> celsius + 273.15
                else -> celsius
            }
        }
        return value * cat.unit(fromId).toBase / cat.unit(toId).toBase
    }

    /** Parse the panel input; blank / "-" / "." mean no value yet. */
    fun parseInput(input: String): Double? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty() || cleaned == "-" || cleaned == "." ||
            cleaned == "-.") return null
        return cleaned.toDoubleOrNull()
    }

    /**
     * Human formatting: up to 8 significant digits, thousands
     * grouping, no trailing zeros, tiny/huge in compact form.
     */
    fun format(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "—"
        if (value == 0.0) return "0"
        val magnitude = abs(value)
        if (magnitude >= 1e12 || magnitude < 1e-6) {
            return String.format(java.util.Locale.US, "%.6g", value)
                .replace(Regex("0+(e[+-]?\\d+)$"), "$1")
                .replace(".e", "e")
        }
        val scaled = BigDecimal.valueOf(value)
            .setScale(8, RoundingMode.HALF_UP).stripTrailingZeros()
        val plain = scaled.toPlainString()
        val dot = plain.indexOf('.')
        val intPart = if (dot >= 0) plain.substring(0, dot) else plain
        val fracPart = if (dot >= 0) plain.substring(dot) else ""
        val grouped = StringBuilder()
        val digits = intPart.removePrefix("-")
        for ((i, ch) in digits.withIndex()) {
            if (i > 0 && (digits.length - i) % 3 == 0) grouped.append(',')
            grouped.append(ch)
        }
        return (if (intPart.startsWith("-")) "-" else "") +
            grouped.toString() + fracPart
    }

    /** Full line inserted into the text field, e.g. "1 km = 0.62137119 mi". */
    fun resultLine(categoryId: String, input: String,
        fromId: String, toId: String): String? {
        val value = parseInput(input) ?: return null
        val cat = category(categoryId)
        val result = convert(categoryId, value, fromId, toId)
        return "${format(value)} ${cat.unit(fromId).symbol} = " +
            "${format(result)} ${cat.unit(toId).symbol}"
    }

    /** Keypad editing for the input string. */
    fun appendKey(input: String, key: String): String = when (key) {
        "C" -> ""
        "⌫" -> input.dropLast(1)
        "+/-" -> if (input.startsWith("-")) input.drop(1) else "-$input"
        "." -> when {
            input.contains('.') -> input
            input.isEmpty() || input == "-" -> input + "0."
            else -> input + "."
        }
        else -> {
            val next = if (input == "0") key else input + key
            // Cap length so the display never overflows.
            if (next.replace("-", "").replace(".", "").length > 15)
                input else next
        }
    }
}
