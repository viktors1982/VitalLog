package com.vitallog.health.util

import com.vitallog.health.data.model.UnitSystem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatWeight(kg: Float, units: UnitSystem): String = when (units) {
        UnitSystem.METRIC -> String.format(Locale.US, "%.1f kg", kg)
        UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f lb", kg * 2.2046226f)
    }

    fun formatWeightDelta(deltaKg: Float, units: UnitSystem): String = when (units) {
        UnitSystem.METRIC -> String.format(Locale.US, "%+.2f kg/wk", deltaKg)
        UnitSystem.IMPERIAL -> String.format(Locale.US, "%+.2f lb/wk", deltaKg * 2.2046226f)
    }

    fun formatTemperature(celsius: Float, units: UnitSystem): String = when (units) {
        UnitSystem.METRIC -> String.format(Locale.US, "%.2f °C", celsius)
        UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f °F", celsius * 9f / 5f + 32f)
    }

    fun formatDurationMin(totalMin: Int): String {
        val h = totalMin / 60
        val m = totalMin % 60
        return "${h}h ${m}m"
    }

    fun formatTimestampShort(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        return SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(epochMs))
    }

    fun formatDateShort(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(epochMs))
    }

    /**
     * Parses floating-point numeric input supporting both dot (`.`) and European/Latvian comma (`,`) decimals,
     * rejecting NaN and Infinity.
     */
    fun parseLocaleFloat(raw: String): Float? =
        raw.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }
}
