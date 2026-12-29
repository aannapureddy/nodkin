package app.nodkin.core.feed

import kotlin.math.roundToLong

/** [step] is what the plus and minus buttons add. [check] is the most that isn't questioned as a typing mistake. */
enum class VolumeUnit(val ml: Double, val step: Double, val check: Double) {
    ML(1.0, 10.0, 500.0),
    OZ(29.57, 0.5, 17.0),
}

/** What the baby drank, in the unit it was entered in. */
data class Amount(val value: Double, val unit: VolumeUnit) {
    /** The nearest whole step in another unit, or unchanged in its own. */
    fun to(other: VolumeUnit): Amount =
        if (other == unit) this else Amount((value * unit.ml / other.ml / other.step).roundToLong() * other.step, other)

    fun plus(steps: Int): Amount = copy(value = (value + steps * unit.step).coerceAtLeast(0.0))

    companion object {
        /** Adds up a mix of units, then rounds to 1 ml or 0.1 oz. */
        fun total(amounts: List<Amount>, unit: VolumeUnit): Amount {
            val exact = amounts.sumOf { it.value * it.unit.ml } / unit.ml
            val value = if (unit == VolumeUnit.ML) exact.roundToLong().toDouble() else (exact * 10).roundToLong() / 10.0
            return Amount(value, unit)
        }
    }
}
