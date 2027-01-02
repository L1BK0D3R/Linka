// v2.71: unit converter panel/tool.
import com.han.linka.Panel
import com.han.linka.PanelHeightLogic
import com.han.linka.ToolRegistry
import com.han.linka.UnitConverterLogic
import java.io.File
import kotlin.math.abs

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}
fun near(name: String, got: Double, want: Double, eps: Double = 1e-9) =
    check("$name ($got vs $want)", abs(got - want) <= eps)

fun main() {
    val c = UnitConverterLogic
    check("8 categories", c.categories.size == 8)
    check("category ids", c.categories.map { it.id } == listOf(
        "length", "weight", "temperature", "volume", "area",
        "speed", "time", "data"))
    check("defaults valid", c.categories.all { cat ->
        cat.units.any { it.id == cat.defaultFrom } &&
            cat.units.any { it.id == cat.defaultTo } &&
            cat.defaultFrom != cat.defaultTo })
    check("unique unit ids per category", c.categories.all { cat ->
        cat.units.map { it.id }.distinct().size == cat.units.size })

    near("1 km in mi", c.convert("length", 1.0, "km", "mi"),
        0.621371192237334, 1e-12)
    near("1 mi in km", c.convert("length", 1.0, "mi", "km"), 1.609344)
    near("12 in = 1 ft", c.convert("length", 12.0, "in", "ft"), 1.0)
    near("1 kg in lb", c.convert("weight", 1.0, "kg", "lb"),
        2.2046226218487757, 1e-12)
    near("1 viss in kg", c.convert("weight", 1.0, "viss", "kg"), 1.63293)
    near("100 tical = 1 viss",
        c.convert("weight", 100.0, "tical", "viss"), 1.0, 1e-9)
    near("0 C in F", c.convert("temperature", 0.0, "c", "f"), 32.0)
    near("100 C in F", c.convert("temperature", 100.0, "c", "f"), 212.0)
    near("-40 C = -40 F", c.convert("temperature", -40.0, "c", "f"), -40.0)
    near("32 F in C", c.convert("temperature", 32.0, "f", "c"), 0.0)
    near("0 C in K", c.convert("temperature", 0.0, "c", "k"), 273.15)
    near("1 gal in L", c.convert("volume", 1.0, "gal", "l"), 3.785411784)
    near("1000 ml = 1 L", c.convert("volume", 1000.0, "ml", "l"), 1.0)
    near("1 acre in m2", c.convert("area", 1.0, "acre", "m2"),
        4046.8564224)
    near("100 kmh in mph", c.convert("speed", 100.0, "kmh", "mph"),
        62.1371192237334, 1e-9)
    near("1 week in h", c.convert("time", 1.0, "week", "h"), 168.0)
    near("1 GiB in MB", c.convert("data", 1.0, "gib", "mb"),
        1073.741824, 1e-9)
    near("same unit identity", c.convert("length", 5.0, "m", "m"), 5.0)
    near("round trip", c.convert("weight",
        c.convert("weight", 3.5, "kg", "oz"), "oz", "kg"), 3.5, 1e-12)

    check("parse blank", c.parseInput("") == null)
    check("parse minus", c.parseInput("-") == null)
    check("parse dot", c.parseInput(".") == null)
    check("parse grouped", c.parseInput("1,234.5") == 1234.5)
    check("format int", c.format(1000.0) == "1,000")
    check("format zero", c.format(0.0) == "0")
    check("format trim", c.format(0.621371192237334) == "0.62137119")
    check("format neg", c.format(-1234.5) == "-1,234.5")
    check("result line", c.resultLine("length", "1", "km", "mi") ==
        "1 km = 0.62137119 mi")
    check("result line temp",
        c.resultLine("temperature", "100", "c", "f") == "100 °C = 212 °F")
    check("result line blank", c.resultLine("length", "", "km", "mi") == null)

    check("key digit", c.appendKey("1", "2") == "12")
    check("key leading zero", c.appendKey("0", "5") == "5")
    check("key dot once", c.appendKey("1.5", ".") == "1.5")
    check("key dot empty", c.appendKey("", ".") == "0.")
    check("key sign", c.appendKey("5", "+/-") == "-5")
    check("key sign back", c.appendKey("-5", "+/-") == "5")
    check("key backspace", c.appendKey("12", "⌫") == "1")
    check("key clear", c.appendKey("12", "C") == "")
    check("key cap", c.appendKey("123456789012345", "6") ==
        "123456789012345")

    // Wiring: registry, panel, height, backup, service, settings.
    check("registry units", ToolRegistry.byId("units")?.panel == "UNITS")
    check("17 tools", ToolRegistry.all.size == 17)
    check("panel adjustable", PanelHeightLogic.isAdjustable(Panel.UNITS))
    check("height pref key", PanelHeightLogic.prefKey(Panel.UNITS) ==
        "panel_height_delta_units_dp")
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("catalog units", svc.contains(
        "ToolbarTool(\"units\", \"Unit converter\", Icon.RULER, Panel.UNITS)"))
    check("showPanel units",
        svc.contains("Panel.UNITS -> buildUnitConverterPanel()"))
    check("units height", svc.contains("panel == Panel.UNITS -> panelHeightDp() +"))
    check("backup height key", File(
        "app/src/main/java/com/han/linka/BackupLogic.kt").readText()
        .contains("\"panel_height_delta_units_dp\""))
    check("settings icon", File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
        .contains("\"units\" -> Icon.RULER"))
    check("ruler icon drawn", File(
        "app/src/main/java/com/han/linka/Icons.kt").readText()
        .contains("Icon.RULER ->"))
    check("version 2.78", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.78\""))

    println("UnitConverterTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
