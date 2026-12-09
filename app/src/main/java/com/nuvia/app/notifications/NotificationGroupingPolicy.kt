package com.nuvia.app.notifications

/** Stable Android notification group identifiers for each mirrored source application. */
internal fun sourceNotificationGroupKey(packageName: String): String =
    "nuvia-source:$packageName"

internal fun sourceNotificationSummaryTag(packageName: String): String =
    "nuvia-summary:$packageName"

/** Positive, stable ID; the unique tag prevents collisions between different source packages. */
internal fun sourceNotificationSummaryId(packageName: String): Int =
    packageName.hashCode() and 0x7fffffff
