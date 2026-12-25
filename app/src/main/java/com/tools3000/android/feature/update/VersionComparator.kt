package com.tools3000.android.feature.update

object VersionComparator {
    private data class ParsedVersion(
        val core: List<Int>,
        val preRelease: List<String>,
    )

    fun isNewer(remoteTag: String, currentVersion: String): Boolean =
        compare(remoteTag, currentVersion) > 0

    fun compare(a: String, b: String): Int {
        val va = parse(a)
        val vb = parse(b)

        val maxCore = maxOf(va.core.size, vb.core.size)
        for (i in 0 until maxCore) {
            val na = va.core.getOrElse(i) { 0 }
            val nb = vb.core.getOrElse(i) { 0 }
            if (na != nb) return na.compareTo(nb)
        }

        // 正式版 > 预发布版（如 0.1.0 > 0.1.0-m1）
        val aPre = va.preRelease
        val bPre = vb.preRelease
        if (aPre.isEmpty() && bPre.isEmpty()) return 0
        if (aPre.isEmpty()) return 1
        if (bPre.isEmpty()) return -1

        val maxPre = maxOf(aPre.size, bPre.size)
        for (i in 0 until maxPre) {
            if (i >= aPre.size) return -1
            if (i >= bPre.size) return 1
            val cmp = comparePreSegment(aPre[i], bPre[i])
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun parse(raw: String): ParsedVersion {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val noBuild = cleaned.substringBefore('+')
        val dashIdx = noBuild.indexOf('-')
        val corePart = if (dashIdx >= 0) noBuild.substring(0, dashIdx) else noBuild
        val prePart = if (dashIdx >= 0) noBuild.substring(dashIdx + 1) else ""

        val core = corePart.split('.').map { seg -> seg.toIntOrNull() ?: 0 }
        val pre = if (prePart.isBlank()) emptyList() else prePart.split('.', '-').filter { it.isNotBlank() }
        return ParsedVersion(core, pre)
    }

    private fun comparePreSegment(sa: String, sb: String): Int {
        val na = sa.toIntOrNull()
        val nb = sb.toIntOrNull()
        if (na != null && nb != null) return na.compareTo(nb)
        val alphaNumA = splitAlphaNum(sa)
        val alphaNumB = splitAlphaNum(sb)
        if (alphaNumA.first == alphaNumB.first && alphaNumA.second != null && alphaNumB.second != null) {
            return alphaNumA.second!!.compareTo(alphaNumB.second!!)
        }
        return sa.compareTo(sb, ignoreCase = true)
    }

    private fun splitAlphaNum(s: String): Pair<String, Int?> {
        val match = Regex("^([a-zA-Z]+)(\\d+)$").matchEntire(s) ?: return s.lowercase() to null
        return match.groupValues[1].lowercase() to match.groupValues[2].toIntOrNull()
    }
}
