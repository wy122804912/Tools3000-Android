package com.tools3000.android.feature.devtools.engine

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class TimestampConversion(
    val epochSeconds: Long,
    val epochMillis: Long,
    val unitDetected: String, // "秒" | "毫秒"
    val localText: String,
    val utcText: String,
    val isoUtc: String,
)

object TimestampEngine {
    private val displayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val displayMsFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val acceptedDatePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
    )

    fun fromEpochInput(
        raw: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<TimestampConversion> = runCatching {
        val cleaned = raw.trim()
        require(cleaned.isNotEmpty()) { "请输入时间戳" }
        val num = cleaned.toLongOrNull() ?: throw IllegalArgumentException("时间戳必须为整数")
        val digits = kotlin.math.abs(num).toString().length
        val isMillis = digits >= 12
        val instant = if (isMillis) Instant.ofEpochMilli(num) else Instant.ofEpochSecond(num)
        val localFmt = if (isMillis) displayMsFormatter else displayFormatter
        TimestampConversion(
            epochSeconds = instant.epochSecond,
            epochMillis = instant.toEpochMilli(),
            unitDetected = if (isMillis) "毫秒" else "秒",
            localText = instant.atZone(zoneId).format(localFmt),
            utcText = instant.atZone(ZoneOffset.UTC).format(localFmt),
            isoUtc = instant.toString(),
        )
    }

    fun fromDateTimeInput(
        raw: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<TimestampConversion> = runCatching {
        val cleaned = raw.trim()
        require(cleaned.isNotEmpty()) { "请输入日期时间" }

        val instant = runCatching { Instant.parse(cleaned) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(cleaned).toInstant() }.getOrNull()
            ?: runCatching {
                LocalDate.parse(cleaned, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                    .atStartOfDay(zoneId)
                    .toInstant()
            }.getOrNull()
            ?: parseLocalDateTime(cleaned, zoneId)
            ?: throw IllegalArgumentException("支持格式：yyyy-MM-dd HH:mm:ss、yyyy-MM-dd 或 ISO-8601")

        TimestampConversion(
            epochSeconds = instant.epochSecond,
            epochMillis = instant.toEpochMilli(),
            unitDetected = "日期",
            localText = instant.atZone(zoneId).format(displayFormatter),
            utcText = instant.atZone(ZoneOffset.UTC).format(displayFormatter),
            isoUtc = instant.toString(),
        )
    }

    fun startOfTodayEpochMillis(zoneId: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): Long =
        now.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()

    fun formatInstantLocal(instant: Instant, zoneId: ZoneId = ZoneId.systemDefault()): String =
        instant.atZone(zoneId).format(displayFormatter)

    private fun parseLocalDateTime(raw: String, zoneId: ZoneId): Instant? {
        for (fmt in acceptedDatePatterns) {
            val dt = runCatching { LocalDateTime.parse(raw, fmt) }.getOrNull()
            if (dt != null) return dt.atZone(zoneId).toInstant()
        }
        return null
    }
}
