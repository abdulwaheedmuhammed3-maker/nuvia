package com.nuvia.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationDisplayTextTest {

    @Test
    fun usesApplicationNameWhenNotificationHasNoTitle() {
        val result = resolveNotificationDisplayText(
            appName = "Calendar",
            titleCandidates = listOf("", null),
            messageCandidates = listOf("Meeting starts soon")
        )

        assertEquals("Calendar", result.title)
        assertEquals("Meeting starts soon", result.message)
    }

    @Test
    fun selectsFirstUsefulTextFromExpandedAndMessagingLayouts() {
        val result = resolveNotificationDisplayText(
            appName = "Messages",
            titleCandidates = listOf(null, "Conversation"),
            messageCandidates = listOf("Ada: Are you on your way? · Ben: Yes", "Short preview")
        )

        assertEquals("Conversation", result.title)
        assertEquals("Ada: Are you on your way? · Ben: Yes", result.message)
    }

    @Test
    fun neverDropsATextlessNotification() {
        val result = resolveNotificationDisplayText(
            appName = "Delivery",
            titleCandidates = listOf(" ", null),
            messageCandidates = listOf(null, "  ")
        )

        assertEquals("Delivery", result.title)
        assertEquals("New notification", result.message)
    }
}
