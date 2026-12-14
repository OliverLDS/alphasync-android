package com.alphasync.android

import java.math.BigDecimal
import java.text.NumberFormat
import kotlin.math.abs

private data class ResearchDisplayUnit(
    val label: String,
    val spokenLabel: String = label,
    val power: Int = 0,
    val shared: Boolean = false,
)

private fun researchDisplayUnit(raw: String, magnitude: Double): ResearchDisplayUnit = when (raw.lowercase()) {
    "usd trillions" -> when {
        magnitude >= 1.0 || magnitude == 0.0 -> ResearchDisplayUnit("\$tn", "trillions of U.S. dollars", shared = true)
        magnitude >= 0.001 -> ResearchDisplayUnit("\$bn", "billions of U.S. dollars", power = 3, shared = true)
        else -> ResearchDisplayUnit("\$mn", "millions of U.S. dollars", power = 6, shared = true)
    }
    "basis points", "bp" -> ResearchDisplayUnit("bp", "basis points", shared = true)
    "thousands" -> ResearchDisplayUnit("k", "thousands", shared = true)
    "index (base 100)" -> ResearchDisplayUnit("base 100", "index with base 100", shared = true)
    "standardized beta" -> ResearchDisplayUnit("beta", "standardized beta", shared = true)
    "percentage points", "pp" -> ResearchDisplayUnit("pp", "percentage points")
    else -> ResearchDisplayUnit(raw, shared = raw != "%")
}

internal data class ResearchBriefDisplay(
    val title: String,
    val spokenTitle: String?,
    val latest: String?,
    val previous: String?,
    val change: String?,
    val spokenChange: String?,
)

internal fun formatResearchBriefRow(row: BriefRow, format: NumberFormat): ResearchBriefDisplay {
    val magnitude = maxOf(abs(row.latest?.value ?: 0.0), abs(row.previous?.value ?: 0.0))
    val observationUnit = researchDisplayUnit(row.unit, magnitude)
    val changeUnit = researchDisplayUnit(row.changeUnit, magnitude)
    val sharedChange = observationUnit.shared && observationUnit == changeUnit
    fun observationText(observation: BriefObservation?): String? = observation?.let {
        val value = BigDecimal.valueOf(it.value).scaleByPowerOfTen(observationUnit.power)
        val suffix = if (observationUnit.shared) "" else observationUnit.label
        "${formatResearchBriefValue(format, value, suffix)}\n${it.date}"
    }
    val changeValue = row.change?.let { BigDecimal.valueOf(it).scaleByPowerOfTen(changeUnit.power) }
    val change = changeValue?.let {
        formatResearchBriefValue(format, it, if (sharedChange) "" else changeUnit.label, signed = true)
    }
    return ResearchBriefDisplay(
        title = if (observationUnit.shared) "${row.label} (${observationUnit.label})" else row.label,
        spokenTitle = if (observationUnit.shared && observationUnit.spokenLabel != observationUnit.label) {
            "${row.label}, ${observationUnit.spokenLabel}"
        } else null,
        latest = observationText(row.latest),
        previous = observationText(row.previous),
        change = change,
        spokenChange = if (changeValue != null && !sharedChange && changeUnit.spokenLabel != changeUnit.label) {
            formatResearchBriefValue(format, changeValue, changeUnit.spokenLabel, signed = true)
        } else null,
    )
}

internal fun formatResearchBriefValue(
    format: NumberFormat,
    value: BigDecimal,
    unit: String,
    signed: Boolean = false,
): String {
    val magnitude = format.format(value.abs())
    val number = when {
        magnitude == format.format(0) -> magnitude
        value.signum() < 0 -> format.format(value)
        signed -> "+$magnitude"
        else -> magnitude
    }
    return when (unit) {
        "%" -> "$number%"
        "" -> number
        else -> "$number $unit"
    }
}

internal data class ResearchPanelAxis(
    val high: String,
    val low: String?,
    val unit: String,
    val spokenUnit: String,
    val exponent: Int = 0,
    val baseline: String? = null,
)

internal fun formatResearchPanelAxis(low: Double, high: Double, rawUnit: String): ResearchPanelAxis {
    val unit = researchDisplayUnit(rawUnit, maxOf(abs(low), abs(high)))
    val min = BigDecimal.valueOf(low).scaleByPowerOfTen(unit.power)
    val max = BigDecimal.valueOf(high).scaleByPowerOfTen(unit.power)
    val format = NumberFormat.getNumberInstance().apply {
        maximumFractionDigits = 3
        isGroupingUsed = false
    }
    val zero = format.format(0)
    fun axis(minimum: BigDecimal, maximum: BigDecimal, exponent: Int): ResearchPanelAxis? {
        val lower = format.format(minimum)
        val upper = format.format(maximum)
        if (lower.length > 8 || upper.length > 8 ||
            (minimum.signum() != 0 && format.format(minimum.abs()) == zero) ||
            (maximum.signum() != 0 && format.format(maximum.abs()) == zero) ||
            (minimum.compareTo(maximum) != 0 && lower == upper)
        ) return null
        return ResearchPanelAxis(upper, lower.takeIf { it != upper }, unit.label, unit.spokenLabel, exponent)
    }
    axis(min, max, 0)?.let { return it }
    val largest = maxOf(min.abs(), max.abs())
    val exponent = largest.precision() - largest.scale() - 1
    axis(min.scaleByPowerOfTen(-exponent), max.scaleByPowerOfTen(-exponent), exponent)?.let { return it }

    // A shared origin keeps labels distinct when the values are close relative to their magnitude.
    val range = max.subtract(min)
    val rangeExponent = range.precision() - range.scale() - 1
    val highLabel = format.format(range.scaleByPowerOfTen(-rangeExponent))
    val baseline = min.stripTrailingZeros().toString()
    return ResearchPanelAxis(highLabel, zero, unit.label, unit.spokenLabel, rangeExponent, baseline)
}
