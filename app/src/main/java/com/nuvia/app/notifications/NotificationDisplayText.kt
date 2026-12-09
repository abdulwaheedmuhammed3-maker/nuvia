package com.nuvia.app.notifications

internal data class NotificationDisplayText(
    val title: String,
    val message: String
)

/**
 * Selects useful display text from the different layouts Android apps use for notifications.
 * Keep this pure so the fallback behaviour is covered by JVM unit tests.
 */
internal fun resolveNotificationDisplayText(
    appName: String,
    titleCandidates: List<String?>,
    messageCandidates: List<String?>
): NotificationDisplayText {
    val title = titleCandidates.firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
        ?: appName.trim().ifEmpty { "Notification" }
    val message = messageCandidates.firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
        ?: "New notification"
    return NotificationDisplayText(title = title, message = message)
}
