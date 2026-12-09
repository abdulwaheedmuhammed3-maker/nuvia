package com.nuvia.app.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeliveryPolicyTest {

    @Test
    fun unmanagedAppsAreNeverReplaced() {
        val plan = planNotificationDelivery(
            isManagedApp = false,
            islandEnabled = true,
            replacementEnabled = true,
            preserveOriginal = false,
            quietCopyReady = true
        )

        assertFalse(plan.showIsland)
        assertFalse(plan.canPostQuietCopy)
        assertFalse(plan.shouldPostQuietCopy(islandWasShown = true))
    }

    @Test
    fun criticalNotificationsRemainWithTheirSourceApp() {
        val plan = planNotificationDelivery(
            isManagedApp = true,
            islandEnabled = true,
            replacementEnabled = true,
            preserveOriginal = true,
            quietCopyReady = true
        )

        assertFalse(plan.showIsland)
        assertFalse(plan.canPostQuietCopy)
    }

    @Test
    fun islandModeStillShowsWhenQuietCopyChannelIsUnavailable() {
        val blockedQuietCopy = planNotificationDelivery(
            isManagedApp = true,
            islandEnabled = true,
            replacementEnabled = false,
            preserveOriginal = false,
            quietCopyReady = false
        )

        assertTrue(blockedQuietCopy.showIsland)
        assertFalse(blockedQuietCopy.canPostQuietCopy)
        assertFalse(blockedQuietCopy.shouldPostQuietCopy(islandWasShown = true))

        val ready = planNotificationDelivery(
            isManagedApp = true,
            islandEnabled = true,
            replacementEnabled = false,
            preserveOriginal = false,
            quietCopyReady = true
        )

        assertTrue(ready.showIsland)
        assertTrue(ready.shouldPostQuietCopy(islandWasShown = true))
        assertFalse(ready.shouldPostQuietCopy(islandWasShown = false))
    }

    @Test
    fun replacementOnlyModeStillNeedsAReadyQuietCopyChannel() {
        val blockedQuietCopy = planNotificationDelivery(
            isManagedApp = true,
            islandEnabled = false,
            replacementEnabled = true,
            preserveOriginal = false,
            quietCopyReady = false
        )

        assertFalse(blockedQuietCopy.showIsland)
        assertFalse(blockedQuietCopy.canPostQuietCopy)
    }

    @Test
    fun replacementOnlyModeWorksWithoutIsland() {
        val plan = planNotificationDelivery(
            isManagedApp = true,
            islandEnabled = false,
            replacementEnabled = true,
            preserveOriginal = false,
            quietCopyReady = true
        )

        assertFalse(plan.showIsland)
        assertTrue(plan.shouldPostQuietCopy(islandWasShown = false))
    }

    @Test
    fun sourceRemovalClearsMirrorExceptWhenNuviaCancelsTheSource() {
        assertFalse(shouldRemoveMirrorForSourceRemoval(1, 1))
        assertTrue(shouldRemoveMirrorForSourceRemoval(2, 1))
        assertTrue(shouldRemoveMirrorForSourceRemoval(8, 1))
        assertTrue(shouldRemoveMirrorForSourceRemoval(-1, 1))
    }



    @Test
    fun quietCopyChannelAcceptsOnlyLowOrMinimumImportance() {
        assertTrue(isQuietCopyChannelImportanceSafe(2, lowImportance = 2, minImportance = 1))
        assertTrue(isQuietCopyChannelImportanceSafe(1, lowImportance = 2, minImportance = 1))
        assertFalse(isQuietCopyChannelImportanceSafe(3, lowImportance = 2, minImportance = 1))
        assertFalse(isQuietCopyChannelImportanceSafe(4, lowImportance = 2, minImportance = 1))
    }


    @Test
    fun sourceIsCancelledOnlyAfterBothNuviaNotificationsAreSubmitted() {
        assertTrue(shouldCancelSourceNotification(mirrorPostSucceeded = true, appSummaryPostSucceeded = true))
        assertFalse(shouldCancelSourceNotification(mirrorPostSucceeded = false, appSummaryPostSucceeded = true))
        assertFalse(shouldCancelSourceNotification(mirrorPostSucceeded = true, appSummaryPostSucceeded = false))
        assertFalse(shouldCancelSourceNotification(mirrorPostSucceeded = false, appSummaryPostSucceeded = false))
    }

}
