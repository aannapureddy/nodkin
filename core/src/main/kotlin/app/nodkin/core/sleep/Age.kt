package app.nodkin.core.sleep

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Age as shown to the parent. Prediction counts completed months instead, from the due date for early babies. */
sealed interface Age {
    data object NotBornYet : Age
    data class Days(val count: Int) : Age
    data class Weeks(val count: Int) : Age
    data class Months(val count: Int) : Age

    companion object {
        fun of(birth: LocalDate, today: LocalDate): Age {
            val days = ChronoUnit.DAYS.between(birth, today)
            val months = ChronoUnit.MONTHS.between(birth, today)
            return when {
                days < 0 -> NotBornYet
                days < 14 -> Days(days.toInt())
                months < 4 -> Weeks((days / 7).toInt())
                else -> Months(months.toInt())
            }
        }
    }
}
