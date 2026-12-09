package com.nuvia.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationGroupingPolicyTest {

    @Test
    fun eachSourceAppGetsItsOwnStableNotificationGroup() {
        val first = sourceNotificationGroupKey("com.snapchat.android")
        val second = sourceNotificationGroupKey("com.twitter.android")
        assertEquals(first, sourceNotificationGroupKey("com.snapchat.android"))
        assertNotEquals(first, second)
    }

    @Test
    fun eachSourceAppGetsADistinctSummaryIdentity() {
        val first = sourceNotificationSummaryTag("com.snapchat.android")
        val second = sourceNotificationSummaryTag("com.twitter.android")
        assertEquals(first, sourceNotificationSummaryTag("com.snapchat.android"))
        assertNotEquals(first, second)
    }

    @Test
    fun summaryNotificationIdsAreNonNegativeAndDeterministic() {
        val first = sourceNotificationSummaryId("com.snapchat.android")
        assertEquals(first, sourceNotificationSummaryId("com.snapchat.android"))
        assertTrue(first >= 0)
    }
}
