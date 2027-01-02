import com.han.linka.OtpLogic
import com.han.linka.OtpStore
import java.io.File

var failures = 0
fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
    else println("ok: $name")
}

fun main() {
    // Extraction: real OTP shapes.
    check("sms otp", OtpLogic.extract(
        "Your OTP is 123456. Do not share it.") == "123456")
    check("verification code", OtpLogic.extract(
        "1234 is your verification code") == "1234")
    check("grouped", OtpLogic.extract(
        "Your security code is 123 456") == "123456")
    check("hyphen grouped", OtpLogic.extract(
        "Enter code 123-456 to continue") == "123-456".replace("-", ""))
    check("google prefixed", OtpLogic.extract(
        "G-654321 is your Google verification code") == "654321")
    check("myanmar digits", OtpLogic.extract(
        "သင့် OTP ကုဒ်မှာ ၁၂၃၄၅၆ ဖြစ်သည်") == "123456")
    check("alphanumeric", OtpLogic.extract(
        "Your access code: A1B2C3") == "A1B2C3")
    check("email style", OtpLogic.extract(
        "Sign-in code\nUse 987654 to finish signing in. " +
            "This code expires in 10 minutes.") == "987654")
    check("closest wins", OtpLogic.extract(
        "Order 2027 confirmed. Your OTP is 445566.") == "445566")

    // Rejection: no OTP context / not a code.
    check("price no chip", OtpLogic.extract(
        "You paid QAR 1234 at Lulu. Balance 5678.") == null)
    check("phone no chip", OtpLogic.extract(
        "Call me on 55123456 tomorrow") == null)
    check("date no chip", OtpLogic.extract(
        "Meeting on 2027-01-01 at 1230") == null)
    check("plain number no chip", OtpLogic.extract(
        "Your parcel 123456 has shipped") == null)
    check("empty", OtpLogic.extract("") == null)
    check("null", OtpLogic.extract(null) == null)

    // Email source gating.
    check("gmail", OtpLogic.isEmailSource("com.google.android.gm", null))
    check("outlook", OtpLogic.isEmailSource(
        "com.microsoft.office.outlook", null))
    check("category email", OtpLogic.isEmailSource(
        "com.example.mailapp", "email"))
    check("chat app ignored", !OtpLogic.isEmailSource(
        "com.whatsapp", "msg"))
    check("null package", !OtpLogic.isEmailSource(null, "email"))

    // Store: expiry, consume suppression, newest wins.
    val t0 = 1_000_000L
    check("offer", OtpStore.offerText(
        "Your OTP is 111222", OtpLogic.Source.SMS, t0, t0))
    check("current", OtpStore.current(t0 + 1000)?.code == "111222")
    check("label", OtpStore.current(t0)?.label() == "SMS code 111222")
    check("older does not replace", !OtpStore.offerText(
        "Your OTP is 999888", OtpLogic.Source.SMS, t0 - 5000, t0))
    check("expired", OtpStore.current(
        t0 + OtpLogic.EXPIRY_MS + 1) == null)
    check("re-offer after expiry", OtpStore.offerText(
        "Your OTP is 333444", OtpLogic.Source.EMAIL, t0, t0))
    check("email label", OtpStore.current(t0)?.label() ==
        "Email code 333444")
    OtpStore.consume("333444", t0)
    check("consumed clears", OtpStore.current(t0) == null)
    check("consumed suppresses re-arm", !OtpStore.offerText(
        "Your OTP is 333444", OtpLogic.Source.EMAIL, t0, t0 + 1000))

    // Wiring / privacy asserts.
    val manifest = File("app/src/main/AndroidManifest.xml").readText()
    check("manifest sms perms",
        manifest.contains("android.permission.RECEIVE_SMS") &&
        manifest.contains("android.permission.READ_SMS"))
    check("manifest receiver+listener",
        manifest.contains("SmsOtpReceiver") &&
        manifest.contains("OtpNotificationListener") &&
        manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("chip wired", service.contains("addOtpChips") &&
        service.contains("checkRecentSmsOtp"))
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("settings permissions", settings.contains("requestSmsOtp") &&
        settings.contains("requestNotificationAccess"))
    check("setup walkthrough steps",
        settings.contains("\"8\", \"SMS OTP codes\"") &&
        settings.contains("\"9\", \"Email OTP codes\""))
    val logic = File(
        "app/src/main/java/com/han/linka/OtpLogic.kt").readText()
    check("no storage/log of code",
        !logic.contains("SharedPreferences") &&
        !logic.contains("Log.") &&
        !logic.contains("putString"))
    check("version 2.74", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.74\""))

    if (failures > 0) { println("$failures FAILURES"); kotlin.system.exitProcess(1) }
    println("OtpChipTest ALL PASS")
}
