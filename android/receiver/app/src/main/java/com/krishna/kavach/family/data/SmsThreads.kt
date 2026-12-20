package com.krishna.kavach.family.data

/** One conversation: every SMS with one contact, oldest first (chat order). */
data class SmsThread(
    val key: String,
    val address: String,
    val messages: List<SmsItem>
) {
    val count: Int get() = messages.size
    val last: SmsItem get() = messages.last()
}

/**
 * Pure conversation grouping for the SMS screen (unit-tested, no Android types).
 * Mirrors Kavach Desktop's groupThreads in src/shared/format.js.
 */
object SmsThreads {

    private val PHONE = Regex("^[+\\d\\s\\-().]+$")
    private val OPERATOR_PREFIX = Regex("^[A-Z]{2}-")
    private val TYPE_SUFFIX = Regex("-[A-Z]$")

    /**
     * Key that groups one contact however the phone wrote it:
     * phone numbers -> last 10 digits; Indian sender IDs without the operator
     * prefix/suffix ("VM-HDFCBK-S" == "AX-HDFCBK"); blank -> "unknown".
     */
    fun key(address: String?): String {
        val a = address?.trim().orEmpty()
        if (a.isEmpty()) return "unknown"
        if (PHONE.matches(a) && a.any { it.isDigit() }) {
            val digits = a.filter { it.isDigit() }
            return "n:" + if (digits.length > 10) digits.takeLast(10) else digits
        }
        val id = a.uppercase().replace(OPERATOR_PREFIX, "").replace(TYPE_SUFFIX, "")
        return "s:" + id.lowercase().replace(Regex("\\s+"), "")
    }

    /** Pending server time (null ts) counts as newest. */
    private fun sortTs(m: SmsItem): Long = m.ts ?: Long.MAX_VALUE

    /** Threads newest first; messages inside each thread oldest first. */
    fun group(items: List<SmsItem>): List<SmsThread> =
        items.groupBy { key(it.address) }
            .map { (k, list) ->
                val sorted = list.sortedWith(compareBy<SmsItem>({ sortTs(it) }, { it.id }))
                SmsThread(k, SmsFormat.counterpart(sorted.last().address), sorted)
            }
            .sortedWith(compareByDescending<SmsThread> { sortTs(it.last) }.thenBy { it.key })

    /** One-line preview of the last message; "Sent: " when the child sent it. */
    fun snippet(last: SmsItem?, max: Int = 60): String {
        if (last == null) return ""
        val body = last.body.replace(Regex("\\s+"), " ").trim()
        val cut = if (body.length > max) body.take(max - 1) + "…" else body
        return (if (last.type == "out") "Sent: " else "") + cut
    }
}
