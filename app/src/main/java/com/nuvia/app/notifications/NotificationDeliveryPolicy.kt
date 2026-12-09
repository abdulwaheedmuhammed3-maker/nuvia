package com.nuvia.app.notifications

internal data class NotificationDeliveryPlan(
    val showIsland: Boolean,
    val canPostQuietCopy: Boolean
) {
    fun shouldPostQuietCopy(islandWasShown: Boolean): Boolean =
        canPostQuietCopy && (!showIsland || islandWasShown)
}

internal fun planNotificationDelivery(
    isManagedApp: Boolean,
    islandEnabled: Boolean,
    replacementEnabled: Boolean,
    preserveOriginal: Boolean,
    quietCopyReady: Boolean
): NotificationDeliveryPlan {
    val eligible = isManagedApp && !preserveOriginal
    if (!eligible) {
        return NotificationDeliveryPlan(showIsland = false, canPostQuietCopy = false)
    }

    // The Island has its own notification channel. A blocked quiet-copy channel must not
    // suppress the Island; it only means the original app notification must remain in shade.
    val showIsland = islandEnabled
    return NotificationDeliveryPlan(
        showIsland = showIsland,
        canPostQuietCopy = quietCopyReady && (showIsland || replacementEnabled)
    )
}

/** Clear a mirrored card for every source removal except the cancellation Nuvia performs itself. */
internal fun shouldRemoveMirrorForSourceRemoval(
    removalReason: Int,
    listenerCancelReason: Int
): Boolean = removalReason != listenerCancelReason

/** Only low/min channels are safe for mirroring without another heads-up banner. */
internal fun isQuietCopyChannelImportanceSafe(
    importance: Int,
    lowImportance: Int,
    minImportance: Int
): Boolean = importance == lowImportance || importance == minImportance

/** Never dismiss the source alert unless both Nuvia notification submissions succeeded. */
internal fun shouldCancelSourceNotification(
    mirrorPostSucceeded: Boolean,
    appSummaryPostSucceeded: Boolean
): Boolean = mirrorPostSucceeded && appSummaryPostSucceeded
