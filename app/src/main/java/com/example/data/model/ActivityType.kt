package com.example.data.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.*

enum class ActivityType(
    val displayName: String,
    val emoji: String,
    val color: Color
) {
    ASSIGNMENT("Assignment", "📝", CategoryAssignmentColor),
    QUIZ("Quiz", "⚡", CategoryQuizColor),
    GDB("GDB", "💬", CategoryGdbColor),
    PRACTICAL("Practical", "🧪", CategoryPracticalColor),
    CHALLAN("Challan", "💳", CategoryChallanColor),
    OTHER("Activity", "📌", CategoryOtherColor);

    val fullLabel: String
        get() = "$emoji $displayName"

    val isCoreTracked: Boolean
        get() = this == ASSIGNMENT || this == QUIZ || this == GDB || this == PRACTICAL

    companion object {
        fun isCoreTrackedLabel(typeStr: String?): Boolean {
            val trimmed = typeStr?.trim().orEmpty()
            return trimmed.equals("Assignment", ignoreCase = true) ||
                trimmed.equals("Quiz", ignoreCase = true) ||
                trimmed.equals("GDB", ignoreCase = true) ||
                trimmed.equals("Practical", ignoreCase = true)
        }

        fun fromString(typeStr: String?, title: String? = "", url: String? = ""): ActivityType {
            val text = "${typeStr.orEmpty()} ${title.orEmpty()} ${url.orEmpty()}".lowercase()
            return when {
                text.contains("assignment") -> ASSIGNMENT
                text.contains("quiz") -> QUIZ
                text.contains("gdb") || text.contains("discussion") || text.contains("activitytype=gdb") -> GDB
                text.contains("practical") || text.contains("lab") || text.contains("301p") -> PRACTICAL
                text.contains("challan") || text.contains("fee") -> CHALLAN
                else -> OTHER
            }
        }
    }
}
