package com.example.reminders

import java.util.Calendar

data class ParsedReminder(
    val task: String,
    val dueAtMillis: Long
)

object ReminderParser {
    private val relativeRegex = Regex(
        """in\s+(\d+)\s*(sec|second|min|minute|hour|hr)s?\b""",
        RegexOption.IGNORE_CASE
    )
    private val clock24Or12Regex = Regex(
        """at\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val prefixCleanupRegex = Regex(
        """^(?:to|about)\s+""",
        RegexOption.IGNORE_CASE
    )
    private val remindPhraseRegex = Regex(
        """\bremind\s+me\b""",
        RegexOption.IGNORE_CASE
    )

    fun tryParse(text: String, nowMillis: Long = System.currentTimeMillis()): ParsedReminder? {
        val lower = text.lowercase()
        if (!lower.contains("remind")) return null

        val relMatch = relativeRegex.find(text)
        if (relMatch != null) {
            val amount = relMatch.groupValues[1].toLongOrNull() ?: return null
            if (amount <= 0L) return null
            val unit = relMatch.groupValues[2].lowercase()
            val durationMillis = when {
                unit.startsWith("sec") -> amount * 1_000L
                unit.startsWith("hour") || unit.startsWith("hr") -> amount * 3_600_000L
                else -> amount * 60_000L
            }

            val task = cleanTask(
                text.replace(remindPhraseRegex, "")
                    .replace(relMatch.value, "")
            ).ifEmpty { "Check in with Aura" }

            return ParsedReminder(
                task = task,
                dueAtMillis = nowMillis + durationMillis
            )
        }

        val timeMatch = clock24Or12Regex.find(text)
        if (timeMatch != null) {
            val rawHour = timeMatch.groupValues[1].toIntOrNull() ?: return null
            val minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
            val amPm = timeMatch.groupValues[3].lowercase()

            if (minute !in 0..59) return null
            val hour24 = when {
                amPm == "pm" && rawHour in 1..11 -> rawHour + 12
                amPm == "am" && rawHour == 12 -> 0
                amPm.isNotEmpty() && rawHour in 1..12 -> rawHour
                amPm.isEmpty() && rawHour in 0..23 -> rawHour
                else -> return null
            }

            // Require either ":MM" or "am/pm" so "remind me at 5" without am/pm isn't ambiguous unless explicit
            if (timeMatch.groupValues[2].isEmpty() && amPm.isEmpty()) return null

            val calendar = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= nowMillis) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            val task = cleanTask(
                text.replace(remindPhraseRegex, "")
                    .replace(timeMatch.value, "")
            ).ifEmpty { "Scheduled task" }

            return ParsedReminder(
                task = task,
                dueAtMillis = calendar.timeInMillis
            )
        }

        return null
    }

    private fun cleanTask(raw: String): String {
        return raw.trim()
            .replace(Regex("""\s+"""), " ")
            .replace(prefixCleanupRegex, "")
            .trim()
    }
}
