package io.github.chinmay28.countroster.core.ui

/**
 * Secondary units — port of apps/web/src/lib/units.ts and
 * packages/core's parseSecondaryUnit. A value kept in grams is read in
 * pounds and ounces; nothing about the stored value changes.
 */
object Units {
    data class Part(val label: String, val per: Double)
    data class Preset(val label: String, val unit: String, val factor: Double)

    private const val MAX_LENGTH = 40
    private const val MAX_PARTS = 3
    private val subdivisionRe = Regex("""^(\d+(?:\.\d+)?)\s*([^\d\s].*)$""")

    fun parseSecondaryUnit(spec: String): List<Part>? {
        if (spec.length > MAX_LENGTH) return null
        val raw = spec.split("+")
        if (raw.size > MAX_PARTS) return null
        val parts = mutableListOf<Part>()
        raw.forEachIndexed { i, r ->
            val text = r.trim()
            if (text.isEmpty()) return null
            if (i == 0) {
                parts += Part(text, 1.0)
            } else {
                val m = subdivisionRe.matchEntire(text) ?: return null
                val per = m.groupValues[1].toDoubleOrNull() ?: return null
                if (per.isInfinite() || per <= 0) return null
                parts += Part(m.groupValues[2].trim(), per)
            }
        }
        return parts
    }

    private const val G_TO_LB = 0.002204622621848776
    private const val ML_TO_FLOZ = 0.0338140227018

    private val GROUPS: List<Pair<List<String>, List<Preset>>> = listOf(
        listOf("g", "gram", "grams", "gm", "gms") to listOf(
            Preset("pounds + ounces", "lb+16oz", G_TO_LB),
            Preset("pounds", "lb", G_TO_LB),
            Preset("ounces", "oz", 0.03527396194958041),
            Preset("kilograms", "kg", 0.001),
        ),
        listOf("kg", "kgs", "kilogram", "kilograms") to listOf(
            Preset("pounds + ounces", "lb+16oz", 2.204622621848776),
            Preset("pounds", "lb", 2.204622621848776),
            Preset("stone + pounds", "st+14lb", 0.15747304441777),
            Preset("grams", "g", 1000.0),
        ),
        listOf("lb", "lbs", "pound", "pounds") to listOf(
            Preset("kilograms", "kg", 0.45359237),
            Preset("grams", "g", 453.59237),
            Preset("ounces", "oz", 16.0),
        ),
        listOf("oz", "ounce", "ounces") to listOf(
            Preset("grams", "g", 28.349523125),
            Preset("pounds + ounces", "lb+16oz", 0.0625),
        ),
        listOf("ml", "millilitre", "millilitres", "milliliter", "milliliters") to listOf(
            Preset("fluid ounces", "fl oz", ML_TO_FLOZ),
            Preset("cups", "cups", 0.00422675283773),
            Preset("litres", "L", 0.001),
        ),
        listOf("l", "litre", "litres", "liter", "liters") to listOf(
            Preset("gallons", "gal", 0.264172052358),
            Preset("fluid ounces", "fl oz", 33.8140227018),
            Preset("millilitres", "ml", 1000.0),
        ),
        listOf("cup", "cups") to listOf(
            Preset("millilitres", "ml", 236.5882365),
            Preset("fluid ounces", "fl oz", 8.0),
        ),
        listOf("km", "kilometre", "kilometres", "kilometer", "kilometers") to listOf(
            Preset("miles", "mi", 0.621371192237),
            Preset("metres", "m", 1000.0),
        ),
        listOf("mi", "mile", "miles") to listOf(Preset("kilometres", "km", 1.609344)),
        listOf("m", "metre", "metres", "meter", "meters") to listOf(
            Preset("feet + inches", "ft+12in", 3.28083989501),
            Preset("feet", "ft", 3.28083989501),
            Preset("kilometres", "km", 0.001),
        ),
        listOf("cm", "centimetre", "centimetres", "centimeter", "centimeters") to listOf(
            Preset("feet + inches", "ft+12in", 0.0328083989501),
            Preset("inches", "in", 0.393700787402),
        ),
        listOf("in", "inch", "inches") to listOf(
            Preset("centimetres", "cm", 2.54),
            Preset("feet + inches", "ft+12in", 1.0 / 12),
        ),
        listOf("ft", "foot", "feet") to listOf(
            Preset("metres", "m", 0.3048),
            Preset("centimetres", "cm", 30.48),
        ),
        listOf("kcal", "cal", "calorie", "calories") to listOf(Preset("kilojoules", "kJ", 4.184)),
    )

    fun presetsFor(unit: String?): List<Preset> {
        val key = unit.orEmpty().trim().lowercase()
        if (key.isEmpty()) return emptyList()
        return GROUPS.firstOrNull { key in it.first }?.second.orEmpty()
    }

    private fun formatParts(converted: Double, parts: List<Part>): String {
        val sign = if (converted < 0) "-" else ""
        val sizes = parts.indices.map { i -> parts.drop(i + 1).fold(1.0) { acc, p -> acc * p.per } }
        var rest = Format.round2(Math.abs(converted) * sizes[0])
        val segments = mutableListOf<String>()
        parts.forEachIndexed { i, part ->
            val size = sizes[i]
            if (i == parts.size - 1) {
                val last = Format.round2(rest / size)
                if (last != 0.0) segments += "${Format.num(last)} ${part.label}"
                return@forEachIndexed
            }
            val whole = Math.floor(rest / size)
            rest -= whole * size
            if (whole != 0.0) segments += "${Format.num(whole)} ${part.label}"
        }
        if (segments.isEmpty()) return "0 ${parts[0].label}"
        return sign + segments.joinToString(" ")
    }

    /** The value read in the tracker's secondary unit, or null when it has none. */
    fun formatSecondary(kind: String, secondaryUnit: String?, secondaryFactor: Double?, value: Double): String? {
        if (kind == "duration" || kind == "boolean") return null
        val spec = secondaryUnit?.trim()
        if (spec.isNullOrEmpty() || secondaryFactor == null || secondaryFactor.isInfinite() || secondaryFactor.isNaN()) return null
        val parts = parseSecondaryUnit(spec) ?: return null
        val converted = value * secondaryFactor
        if (parts.size == 1) return Format.formatNumber(converted, parts[0].label)
        return formatParts(converted, parts)
    }
}
