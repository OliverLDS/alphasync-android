package com.alphasync.android

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.pow

private data class ResearchDisplayUnit(
    val label: String,
    val spokenLabel: String = label,
    val power: Int = 0,
    val shared: Boolean = false,
)

private fun researchDisplayUnit(raw: String, magnitude: Double): ResearchDisplayUnit = when (raw.lowercase()) {
    "usd trillions" -> currencyUnit("\$", "U.S. dollars", 12, magnitude)
    "usd billions" -> currencyUnit("\$", "U.S. dollars", 9, magnitude)
    "eur trillions" -> currencyUnit("€", "euros", 12, magnitude)
    "basis points", "bp" -> ResearchDisplayUnit("bp", "basis points", shared = true)
    "thousands" -> ResearchDisplayUnit("k", "thousands", shared = true)
    "index (base 100)" -> ResearchDisplayUnit("base 100", "index with base 100", shared = true)
    "index points" -> ResearchDisplayUnit("index pts", "index points", shared = true)
    "standardized beta" -> ResearchDisplayUnit("beta", "standardized beta", shared = true)
    "percentage points", "pp" -> ResearchDisplayUnit("pp", "percentage points")
    else -> ResearchDisplayUnit(raw, shared = raw != "%")
}

private fun currencyUnit(symbol: String, currency: String, sourcePower: Int, magnitude: Double): ResearchDisplayUnit {
    val displayPower = when {
        magnitude == 0.0 -> sourcePower
        magnitude >= 10.0.pow(12 - sourcePower) -> 12
        magnitude >= 10.0.pow(9 - sourcePower) -> 9
        else -> 6
    }
    val (suffix, name) = when (displayPower) {
        12 -> "tn" to "trillions"
        9 -> "bn" to "billions"
        else -> "mn" to "millions"
    }
    return ResearchDisplayUnit("$symbol$suffix", "$name of $currency", sourcePower - displayPower, shared = true)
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
    val relative = row.relativeChangePct
    val changeValue = (relative ?: row.change)?.let {
        BigDecimal.valueOf(it).scaleByPowerOfTen(if (relative == null) changeUnit.power else 0)
    }
    val change = changeValue?.let {
        val suffix = when {
            relative != null -> "%"
            sharedChange -> ""
            else -> changeUnit.label
        }
        formatResearchBriefValue(format, it, suffix, signed = true)
    }
    return ResearchBriefDisplay(
        title = if (observationUnit.shared) "${row.label} (${observationUnit.label})" else row.label,
        spokenTitle = if (observationUnit.shared && observationUnit.spokenLabel != observationUnit.label) {
            "${row.label}, ${observationUnit.spokenLabel}"
        } else null,
        latest = observationText(row.latest),
        previous = observationText(row.previous),
        change = change,
        spokenChange = if (relative == null && changeValue != null && !sharedChange &&
            changeUnit.spokenLabel != changeUnit.label
        ) {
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
    val exponent: Int,
    val baseline: String?,
    private val dataLowFraction: Float,
    private val dataHighFraction: Float,
) {
    fun position(dataFraction: Float): Float =
        dataLowFraction + dataFraction * (dataHighFraction - dataLowFraction)
}

private fun decimalExponent(value: BigDecimal): Int =
    value.precision() - value.scale() - 1

internal fun formatResearchPanelAxis(low: Double, high: Double, rawUnit: String): ResearchPanelAxis {
    val unit = researchDisplayUnit(rawUnit, maxOf(abs(low), abs(high)))
    val min = BigDecimal.valueOf(low).scaleByPowerOfTen(unit.power)
    val max = BigDecimal.valueOf(high).scaleByPowerOfTen(unit.power)
    val format = NumberFormat.getNumberInstance().apply {
        maximumFractionDigits = 3
        isGroupingUsed = false
    }
    fun axis(
        minimum: BigDecimal,
        maximum: BigDecimal,
        exponent: Int,
        baseline: String? = null,
    ): ResearchPanelAxis? {
        val span = maximum.subtract(minimum)
        val flat = span.signum() == 0
        if (flat && maximum.signum() != 0 && decimalExponent(maximum) < -3 ||
            !flat && decimalExponent(span) < -3
        ) return null
        val digits = if (flat) 3 else (1 - decimalExponent(span)).coerceIn(0, 3)
        val lower = minimum.setScale(digits, RoundingMode.FLOOR)
        val upper = maximum.setScale(digits, RoundingMode.CEILING)
        val lowerLabel = format.format(lower)
        val upperLabel = format.format(upper)
        if (lowerLabel.length > 8 || upperLabel.length > 8) return null
        val chartSpan = upper.subtract(lower)
        fun position(value: BigDecimal): Float = if (chartSpan.signum() == 0) {
            0.5f
        } else {
            value.subtract(lower).divide(chartSpan, MathContext.DECIMAL64).toFloat()
        }
        return ResearchPanelAxis(
            upperLabel, lowerLabel.takeIf { it != upperLabel }, unit.label, unit.spokenLabel,
            exponent, baseline, position(minimum), position(maximum),
        )
    }
    axis(min, max, 0)?.let { return it }
    val largest = maxOf(min.abs(), max.abs())
    val exponent = decimalExponent(largest)
    axis(min.scaleByPowerOfTen(-exponent), max.scaleByPowerOfTen(-exponent), exponent)?.let { return it }

    val range = max.subtract(min)
    val rangeExponent = decimalExponent(range)
    val baseline = min.stripTrailingZeros().toString()
    return checkNotNull(axis(BigDecimal.ZERO, range.scaleByPowerOfTen(-rangeExponent), rangeExponent, baseline))
}
