package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

val DAY_NAMES = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
val PERIOD_OPTIONS = listOf("AM", "PM")

enum class MedicineForm(val wireName: String) {
    PILL("Pill"),
    CAPSULE("Capsule"),
    LIQUID("Liquid"),
    INHALER("Inhaler"),
    INJECTION("Injection"),
    OTHER("Other");

    companion object {
        val allWireNames: List<String> = entries.map { it.wireName }
        fun fromWire(raw: String): MedicineForm =
            entries.firstOrNull { it.wireName.equals(raw, ignoreCase = true) } ?: OTHER
    }
}

enum class DoseInstruction(val wireName: String) {
    NONE("None"),
    BEFORE_FOOD("Before food"),
    AFTER_FOOD("After food"),
    WITH_WATER("With water"),
    EMPTY_STOMACH("Empty Stomach");

    companion object {
        val allWireNames: List<String> = entries.map { it.wireName }
        fun fromWire(raw: String): DoseInstruction =
            entries.firstOrNull { it.wireName.equals(raw, ignoreCase = true) } ?: NONE
    }
}

object DoseStatus {
    const val TAKEN = "taken"
    const val SKIPPED = "skipped"
}

@Keep
@IgnoreExtraProperties
data class Medicine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val dosage: String = "",
    val hour: Long = 8L,
    val minute: Long = 0L,
    val ampm: String = "AM",
    val days: List<String> = emptyList(),
    val type: String = MedicineForm.PILL.wireName,
    val instruction: String = DoseInstruction.NONE.wireName,
    val enabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun formattedTime(): String {
        val hr = hour.coerceIn(1L, 12L)
        val min = minute.coerceIn(0L, 59L)
        val period = if (ampm == "PM") "PM" else "AM"
        return String.format(Locale.US, "%02d:%02d %s", hr, min, period)
    }

    fun hour24(): Int {
        val h12 = (hour.toInt().coerceIn(1, 12)) % 12
        return if (ampm == "PM") h12 + 12 else h12
    }

    fun minutesSinceMidnight(): Int = hour24() * 60 + minute.toInt().coerceIn(0, 59)

    fun formEnum(): MedicineForm = MedicineForm.fromWire(type)

    fun instructionEnum(): DoseInstruction = DoseInstruction.fromWire(instruction)

    fun daysSummary(): String =
        if (days.size == 7) "Every day"
        else DAY_NAMES.filter { it in days }.joinToString(", ")
}

@Keep
@IgnoreExtraProperties
data class DoseLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val medicineId: String = "",
    val dateKey: String = "",
    val status: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

data class MedicineDraft(
    val id: String? = null,
    val name: String = "",
    val dosage: String = "",
    val hourText: String = "8",
    val minuteText: String = "00",
    val ampm: String = "AM",
    val days: Set<String> = emptySet(),
    val type: String = MedicineForm.PILL.wireName,
    val instruction: String = DoseInstruction.NONE.wireName,
    val enabled: Boolean = true,
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

object DateKeys {
    private fun isoFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private fun monthDayFormat() = SimpleDateFormat("MMM d", Locale.US)

    fun todayKey(): String = isoFormat().format(Calendar.getInstance().time)

    fun keyFor(calendar: Calendar): String = isoFormat().format(calendar.time)

    fun parse(dateKey: String): Calendar {
        val cal = Calendar.getInstance()
        val parsed = runCatching { isoFormat().parse(dateKey) }.getOrNull()
        if (parsed != null) {
            cal.time = parsed
        }
        cal.set(Calendar.HOUR_OF_DAY, 12)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal
    }

    fun dayShortName(dateKey: String): String {
        val cal = parse(dateKey)
        val idx = (cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY).coerceIn(0, 6)
        return DAY_NAMES[idx]
    }

    fun dayNumber(dateKey: String): Int = parse(dateKey).get(Calendar.DAY_OF_MONTH)

    fun displayMonthDay(dateKey: String): String = monthDayFormat().format(parse(dateKey).time)

    fun weekWindowAround(centerDateKey: String): List<String> {
        val base = parse(centerDateKey)
        base.add(Calendar.DAY_OF_YEAR, -3)
        return List(7) { idx ->
            val cal = base.clone() as Calendar
            cal.add(Calendar.DAY_OF_YEAR, idx)
            keyFor(cal)
        }
    }
}
