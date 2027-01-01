package com.han.linka

/**
 * OTP (one-time code) detection + in-memory store (v2.50).
 *
 * Privacy contract: a detected code lives ONLY in process memory
 * (OtpStore), never in SharedPreferences, files, clipboard history
 * or logs. It expires after [OtpLogic.EXPIRY_MS], is consumed on
 * paste/dismiss, and the message text it came from is never kept —
 * extraction returns just the code and the caller drops the text.
 */
object OtpLogic {

    /** Chip lifetime: long enough to switch apps, short enough to
     *  not linger. Most OTPs themselves expire in 5–10 minutes. */
    const val EXPIRY_MS = 10 * 60 * 1000L

    enum class Source { SMS, EMAIL }

    data class Entry(val code: String, val source: Source, val atMs: Long) {
        fun isLive(nowMs: Long): Boolean =
            nowMs - atMs in 0..EXPIRY_MS
        fun label(): String =
            (if (source == Source.SMS) "SMS code " else "Email code ") + code
    }

    // Context words that mark a number as a one-time code. A bare
    // number alone (price, phone, date) is never enough.
    private val KEYWORDS = listOf(
        "otp", "one-time", "one time", "onetime",
        "verification code", "verify code", "verification",
        "security code", "authentication code", "auth code",
        "confirmation code", "confirm code", "login code",
        "access code", "passcode", "pin code", "your code",
        "code is", "code:", "enter code", "enter the code",
        "2fa", "two-factor", "two factor", "temporary code",
        "sign-in code", "sign in code", "signin code", "otp code",
        "one-time code", "verification pin", "temporary password",
        "code expires", "enter this code", "use this code", "pin is",
        "ကုဒ်", "အတည်ပြု", "လုံခြုံရေး", "တစ်ကြိမ်သုံး"
    )

    private val MYANMAR_DIGITS = "၀၁၂၃၄၅၆၇၈၉"

    fun normalizeDigits(text: String): String = buildString(text.length) {
        for (c in text) {
            val i = MYANMAR_DIGITS.indexOf(c)
            append(if (i >= 0) '0' + i else c)
        }
    }

    // Google-style prefixed codes: "G-123456".
    private val PREFIXED = Regex("""\b[A-Za-z]-(\d{4,8})\b""")

    // Numeric codes, optionally grouped: 123456 / 123 456 / 123-456.
    // Boundaries reject longer digit runs (phone numbers, amounts).
    private val NUMERIC = Regex(
        """(?<!\d)(\d{3,4})[ -](\d{3,4})(?!\d)|(?<!\d)(\d{4,8})(?!\d)""")

    // Alphanumeric codes (must mix letters and digits, uppercase
    // as sent): "A1B2C3". Only accepted next to a keyword.
    private val ALPHANUMERIC = Regex(
        """(?<![A-Za-z0-9])(?=[A-Z0-9]*\d)(?=[A-Z0-9]*[A-Z])[A-Z0-9]{4,8}(?![A-Za-z0-9])""")

    /**
     * Extract a one-time code from a message/notification text, or
     * null. Requires OTP context (a keyword near the code, or a
     * prefixed G- style code) so prices, phone numbers, dates and
     * order numbers never raise the chip.
     */
    fun extract(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val text = normalizeDigits(rawText)

        PREFIXED.find(text)?.let { return it.groupValues[1] }

        val lower = text.lowercase()
        val keywordRanges = mutableListOf<IntRange>()
        for (kw in KEYWORDS) {
            var from = 0
            while (true) {
                val i = lower.indexOf(kw, from)
                if (i < 0) break
                keywordRanges += i until i + kw.length
                from = i + kw.length
            }
        }
        if (keywordRanges.isEmpty()) return null

        // Candidate codes with their distance to the nearest keyword.
        data class Candidate(val code: String, val distance: Int)
        val candidates = mutableListOf<Candidate>()
        fun consider(code: String, range: IntRange) {
            if (code.length !in 4..8) return
            // A 4-digit year next to "code" is still a year when it
            // looks like one and nothing else supports it; keep it
            // only if it is very close to the keyword.
            val distance = keywordRanges.minOf { kw ->
                when {
                    range.last < kw.first -> kw.first - range.last
                    kw.last < range.first -> range.first - kw.last
                    else -> 0
                }
            }
            if (distance <= 48) candidates += Candidate(code, distance)
        }
        for (m in NUMERIC.findAll(text)) {
            val grouped = m.groupValues[1] + m.groupValues[2]
            val code = if (grouped.isNotEmpty()) grouped else m.groupValues[3]
            // Reject amounts/dates glued to currency or slashes.
            val before = text.getOrNull(m.range.first - 1)
            val after = text.getOrNull(m.range.last + 1)
            if (before == '$' || before == '/' || after == '/' ||
                after == '%') continue
            consider(code, m.range)
        }
        for (m in ALPHANUMERIC.findAll(text)) {
            // Pure numbers already covered; this is letter+digit.
            consider(m.value, m.range)
        }
        // Closest to a keyword wins; ties prefer the longer code
        // (6-digit OTP over a stray 4-digit year).
        return candidates
            .sortedWith(compareBy<Candidate> { it.distance }
                .thenByDescending { it.code.length })
            .firstOrNull()?.code
    }

    /** Known mail apps whose notifications may carry email OTPs.
     *  The notification listener ignores everything else, so other
     *  apps' notifications are never even read for codes. */
    private val EMAIL_PACKAGES = setOf(
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail",
        "com.samsung.android.email.provider",
        "com.fsck.k9",
        "org.thunderbird.android",
        "com.protonmail.android",
        "ch.protonmail.android",
        "com.zoho.mail",
        "com.tencent.androidqqmail",
        "ru.mail.mailapp",
        "com.my.mail",
        "me.bluemail.mail",
        "com.readdle.spark",
        "com.edison.mail"
    )

    fun isEmailSource(packageName: String?, category: String?): Boolean {
        if (packageName == null) return false
        if (packageName in EMAIL_PACKAGES) return true
        // Android notification category "email" from any mail app.
        return category == "email"
    }
}

/**
 * In-memory OTP holder. Process-lifetime only: killing the app
 * clears the code. No persistence, no logging of the code.
 */
object OtpStore {
    private val lock = Any()
    private var entry: OtpLogic.Entry? = null
    // Code just pasted/dismissed: suppress re-arming the same code
    // (e.g. the recent-SMS re-check finding the same message).
    private var consumedCode: String? = null
    private var consumedAtMs = 0L
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        synchronized(lock) { listeners += listener }
    }

    fun removeListener(listener: () -> Unit) {
        synchronized(lock) { listeners -= listener }
    }

    private fun notifyListeners() {
        val copy = synchronized(lock) { listeners.toList() }
        copy.forEach { runCatching { it() } }
    }

    /** Offer message text; returns true if a live code was armed. */
    fun offerText(
        text: String?, source: OtpLogic.Source, atMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val code = OtpLogic.extract(text) ?: return false
        return offer(OtpLogic.Entry(code, source, atMs), nowMs)
    }

    fun offer(
        candidate: OtpLogic.Entry,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        synchronized(lock) {
            if (!candidate.isLive(nowMs)) return false
            if (candidate.code == consumedCode &&
                nowMs - consumedAtMs <= OtpLogic.EXPIRY_MS) return false
            val existing = entry
            // Keep the newest code; an older re-check never replaces
            // a fresher one.
            if (existing != null && existing.isLive(nowMs) &&
                existing.atMs > candidate.atMs) return false
            if (existing == candidate) return false
            entry = candidate
        }
        notifyListeners()
        return true
    }

    fun current(nowMs: Long = System.currentTimeMillis()): OtpLogic.Entry? {
        synchronized(lock) {
            val e = entry ?: return null
            if (!e.isLive(nowMs)) {
                entry = null
                return null
            }
            return e
        }
    }

    /** Paste/dismiss: clear and remember (in memory only) so the
     *  same message cannot re-arm the chip. */
    fun consume(code: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (entry?.code == code) entry = null
            consumedCode = code
            consumedAtMs = nowMs
        }
        notifyListeners()
    }
}
