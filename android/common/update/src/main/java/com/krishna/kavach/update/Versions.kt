package com.krishna.kavach.update

/** x.y or x.y.z version compare (a "-beta.N" suffix is ignored). Pure, unit-tested. */
object Versions {

    fun parse(v: String?): List<Int>? {
        val core = v?.trim()?.substringBefore('-') ?: return null
        val parts = core.split('.')
        if (parts.size !in 2..3) return null
        val nums = parts.map { it.toIntOrNull() ?: return null }
        if (nums.any { it < 0 }) return null
        return nums + List(3 - nums.size) { 0 }
    }

    /** Negative, zero or positive like compareTo; unparseable versions sort lowest. */
    fun compare(a: String?, b: String?): Int {
        val pa = parse(a)
        val pb = parse(b)
        if (pa == null || pb == null) return (if (pa == null) 0 else 1) - (if (pb == null) 0 else 1)
        for (i in 0 until 3) if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        return 0
    }

    fun isNewer(remote: String?, current: String?): Boolean =
        parse(remote) != null && compare(remote, current) > 0
}
