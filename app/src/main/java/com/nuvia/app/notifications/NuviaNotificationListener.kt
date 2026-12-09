package com.nuvia.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.RemoteInput as AndroidRemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.graphics.drawable.toBitmap
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import android.Manifest
import com.nuvia.app.R
import com.nuvia.app.data.NotificationRecord
import com.nuvia.app.data.NuviaStore

class NuviaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        createMirrorChannel()
        NuviaHyperIslandController.refreshPermanent(this)
        reconcileActiveNotifications()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        if (sbn.packageName == packageName) return

        val notification = sbn.notification ?: return
        val preserveOriginal = shouldPreserveOriginal(sbn)

        val appName = getAppName(sbn.packageName)
        val displayText = extractDisplayText(notification, appName)
        val title = displayText.title
        val message = displayText.message

        val hideContent = NuviaStore.isHideContentEnabled(this)
        val visibleTitle = if (hideContent) "New notification" else title
        val visibleMessage = if (hideContent) "Content hidden by Nuvia" else message

        if (!preserveOriginal) {
            captureNotification(sbn, appName, title, message)
        }

        val isManagedApp = NuviaStore.isPackageManaged(this, sbn.packageName)
        val deliveryPlan = planNotificationDelivery(
            isManagedApp = isManagedApp,
            islandEnabled = NuviaStore.isIslandEnabled(this),
            replacementEnabled = NuviaStore.isReplacementEnabled(this),
            preserveOriginal = preserveOriginal,
            quietCopyReady = canPostQuietCopies(this)
        )

        // The policy never emits an island for unmanaged, critical, or unsafe-to-mirror alerts.
        val islandShown = if (deliveryPlan.showIsland) {
            NuviaHyperIslandController.showNotification(
                context = this,
                sbn = sbn,
                appName = appName,
                title = visibleTitle,
                message = visibleMessage
            )
        } else {
            false
        }

        if (islandShown) {
            publishLauncherIslandEvent(
                event = "show",
                key = sbn.key,
                appPackage = sbn.packageName,
                appName = appName,
                title = visibleTitle,
                message = visibleMessage
            )
        }

        // In island mode, only replace the source after both the island and its quiet
        // shade copy have succeeded. Replacement-only mode remains independently available.
        if (deliveryPlan.shouldPostQuietCopy(islandShown)) {
            val replacementPosted = publishReplacement(sbn, appName, title, message)
            if (!replacementPosted && islandShown) {
                // Keep the successful Island card visible. The original source alert remains
                // active in Android's shade because Nuvia must never discard it without a copy.
                android.util.Log.w(TAG, "Quiet shade copy failed for ${sbn.packageName}; keeping the source alert and Island card")
            }
        }
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification?,
        rankingMap: RankingMap?,
        reason: Int
    ) {
        super.onNotificationRemoved(sbn, rankingMap, reason)
        if (sbn == null) return

        // Release native-island key mappings when Nuvia's own timed island notification expires.
        if (sbn.packageName == packageName) {
            // A mirrored shade card is posted by Nuvia with the original source key in its tag.
            // Dismissing that card should dismiss the matching item in Nuvia's own centre too.
            val mirrorTag = sbn.tag
            if (mirrorTag?.startsWith("nuvia:") == true) {
                val sourceKey = mirrorTag.removePrefix("nuvia:")
                NuviaStore.markNotificationInactive(this, sourceKey)
                NuviaNotificationActions.forget(sourceKey)
                val sourcePackage = sbn.notification.group
                    ?.takeIf { it.startsWith(GROUP_KEY_PREFIX) }
                    ?.removePrefix(GROUP_KEY_PREFIX)
                if (!sourcePackage.isNullOrBlank()) refreshSourceGroupSummary(sourcePackage)
            }
            if (sbn.tag == null) {
                if (sbn.id == NATIVE_PERMANENT_ID) {
                    // The native idle island is configured with a bounded system timeout.
                    // Reconcile it after Android removes it, but let refreshPermanent honour
                    // the current island toggle and notification/Focus permissions.
                    NuviaHyperIslandController.refreshPermanent(this)
                } else {
                    NuviaHyperIslandController.onNativeNotificationRemoved(sbn.id)
                }
            }
            return
        }

        // Nuvia's own cancelNotification() is the only source-removal event that
        // must leave its mirrored shade copy in place. All other removal reasons,
        // including snooze, channel/app disable, timeout and user dismissal, clear it.
        if (shouldRemoveMirrorForSourceRemoval(reason, REASON_LISTENER_CANCEL)) {
            NotificationManagerCompat.from(this).cancel("nuvia:${sbn.key}", sbn.id)
            NuviaHyperIslandController.dismiss(this, sbn.key)
            NuviaStore.markNotificationInactive(this, sbn.key)
            NuviaNotificationActions.forget(sbn.key)
            refreshSourceGroupSummary(sbn.packageName)
            publishLauncherIslandEvent(event = "dismiss", key = sbn.key)
        }
    }

    /**
     * Sends a small, explicit event to iLauncher so its home-screen island can
     * mirror Nuvia's active notification while the launcher is visible.
     * The actual Xiaomi HyperIsland remains Nuvia's native notification surface.
     */
    private fun publishLauncherIslandEvent(
        event: String,
        key: String,
        appPackage: String? = null,
        appName: String? = null,
        title: String? = null,
        message: String? = null
    ) {
        runCatching {
            val intent = Intent(ACTION_LAUNCHER_ISLAND_EVENT).apply {
                setPackage(LAUNCHER_PACKAGE)
                putExtra(EXTRA_EVENT, event)
                putExtra(EXTRA_KEY, key)
                appPackage?.let { putExtra(EXTRA_APP_PACKAGE, it) }
                appName?.let { putExtra(EXTRA_APP_NAME, it) }
                title?.let { putExtra(EXTRA_TITLE, it) }
                message?.let { putExtra(EXTRA_MESSAGE, it) }
            }
            sendBroadcast(intent)
        }
    }

    /**
     * Reconcile notifications that were already active when Android reconnects the listener.
     * This prevents Nuvia's centre from appearing empty after the OS recreates the listener.
     */
    private fun reconcileActiveNotifications() {
        runCatching {
            val active = activeNotifications.orEmpty()
            val sourceNotifications = active.filter { it.packageName != packageName }
            // A replaced source alert is represented by a quiet Nuvia-owned shade card.
            // Count that card's embedded source key as active during reconnect reconciliation.
            val activeKeys = active.mapNotNullTo(mutableSetOf()) { sbn ->
                when {
                    sbn.packageName != packageName -> sbn.key
                    sbn.tag?.startsWith("nuvia:") == true -> sbn.tag.removePrefix("nuvia:")
                    else -> null
                }
            }
            NuviaStore.reconcileActiveNotifications(this, activeKeys)
            active.asSequence()
                .filter { it.packageName == packageName }
                .mapNotNull { it.notification.group }
                .filter { it.startsWith(GROUP_KEY_PREFIX) }
                .map { it.removePrefix(GROUP_KEY_PREFIX) }
                .distinct()
                .forEach { refreshSourceGroupSummary(it) }
            sourceNotifications.forEach { sbn ->
                if (!shouldPreserveOriginal(sbn)) {
                    val notification = sbn.notification ?: return@forEach
                    val appName = getAppName(sbn.packageName)
                    val displayText = extractDisplayText(notification, appName)
                    captureNotification(sbn, appName, displayText.title, displayText.message)
                }
            }
        }
    }

    private fun extractDisplayText(
        notification: Notification,
        appName: String
    ): NotificationDisplayText {
        val extras = notification.extras ?: Bundle.EMPTY
        val conversationLines = extractMessagingLines(extras)
        val expandedLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.map { it.toString() }
            .orEmpty()
            .filter { it.isNotBlank() }

        return resolveNotificationDisplayText(
            appName = appName,
            titleCandidates = listOf(
                extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
            ),
            messageCandidates = listOf(
                conversationLines.takeLast(4).joinToString(" · ").ifBlank { null },
                extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                expandedLines.joinToString(" · ").ifBlank { null },
                extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString(),
                extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString(),
                extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
                notification.tickerText?.toString()
            )
        )
    }

    @Suppress("DEPRECATION")
    private fun extractMessagingLines(extras: Bundle): List<String> {
        fun readMessages(key: String): List<String> =
            extras.getParcelableArray(key).orEmpty().mapNotNull { parcelable ->
                val message = parcelable as? Bundle ?: return@mapNotNull null
                val text = message.getCharSequence("text")
                    ?.toString()?.trim().orEmpty()
                if (text.isBlank()) return@mapNotNull null
                val sender = message.getCharSequence("sender")
                    ?.toString()?.trim().orEmpty()
                if (sender.isBlank()) text else "$sender: $text"
            }

        return (readMessages(Notification.EXTRA_HISTORIC_MESSAGES) +
            readMessages(Notification.EXTRA_MESSAGES))
            .takeLast(8)
    }

    private fun captureNotification(
        sbn: StatusBarNotification,
        appName: String,
        title: String,
        message: String
    ) {
        if (title.isBlank() && message.isBlank()) return
        val hideContent = NuviaStore.isHideContentEnabled(this)
        NuviaNotificationActions.remember(sbn.key, sbn.notification.contentIntent)
        NuviaStore.saveNotification(
            this,
            NotificationRecord(
                key = sbn.key,
                packageName = sbn.packageName,
                appName = appName,
                title = if (hideContent) "New notification" else title.ifBlank { appName },
                message = if (hideContent) "Content hidden by Nuvia" else message,
                postedAt = sbn.postTime,
                hasActions = !sbn.notification.actions.isNullOrEmpty(),
                isActive = true
            )
        )
    }

    private fun shouldPreserveOriginal(sbn: StatusBarNotification): Boolean =
        shouldPreserveOriginalNotification(
            isOngoing = sbn.isOngoing,
            flags = sbn.notification.flags,
            category = sbn.notification.category
        )

    private fun publishReplacement(
        sbn: StatusBarNotification,
        appName: String,
        title: String,
        message: String
    ): Boolean {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false

        return try {
            createMirrorChannel()
            if (!isQuietMirrorChannelEnabled()) return false
            val original = sbn.notification
            val hideContent = NuviaStore.isHideContentEnabled(this)
            val visibleTitle = if (hideContent) "New notification" else title.ifBlank { appName }
            val visibleMessage = if (hideContent) "Content hidden by Nuvia" else message
            // The shade notification is technically posted by Nuvia, but use the source
            // application's launcher icon as its large/avatar icon so each card is identifiable.
            val sourceAppLargeIcon = runCatching {
                packageManager.getApplicationIcon(sbn.packageName).toBitmap(width = 96, height = 96)
            }.getOrNull()

            val builder = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nuvia_stat)
                .setLargeIcon(sourceAppLargeIcon)
                .setSubText(appName)
                .setGroup(sourceNotificationGroupKey(sbn.packageName))
                .setContentTitle(visibleTitle)
                .setContentText(visibleMessage)
                .setStyle(NotificationCompat.BigTextStyle().bigText(visibleMessage))
                .setContentIntent(original.contentIntent)
                .setDeleteIntent(original.deleteIntent)
                .setCategory(original.category)
                .setWhen(sbn.postTime)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)

            original.actions?.take(3)?.forEach { action ->
                // One app's unsupported action must not prevent its notification or Island card
                // from being delivered. Skip only the action that cannot be safely mirrored.
                runCatching {
                    val actionBuilder = NotificationCompat.Action.Builder(
                        R.drawable.ic_nuvia_stat,
                        action.title,
                        action.actionIntent
                    )

                    val remoteInputs = buildList {
                        addAll(action.remoteInputs.orEmpty())
                        addAll(action.dataOnlyRemoteInputs.orEmpty())
                    }.distinctBy { it.resultKey }
                    remoteInputs.forEach { input ->
                        actionBuilder.addRemoteInput(input.toCompatRemoteInput())
                    }
                    actionBuilder.setAllowGeneratedReplies(action.allowGeneratedReplies)
                    if (Build.VERSION.SDK_INT >= 28) {
                        val semanticAction = when (action.semanticAction) {
                            Notification.Action.SEMANTIC_ACTION_REPLY -> NotificationCompat.Action.SEMANTIC_ACTION_REPLY
                            Notification.Action.SEMANTIC_ACTION_MARK_AS_READ -> NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ
                            Notification.Action.SEMANTIC_ACTION_MARK_AS_UNREAD -> NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_UNREAD
                            Notification.Action.SEMANTIC_ACTION_DELETE -> NotificationCompat.Action.SEMANTIC_ACTION_DELETE
                            Notification.Action.SEMANTIC_ACTION_ARCHIVE -> NotificationCompat.Action.SEMANTIC_ACTION_ARCHIVE
                            Notification.Action.SEMANTIC_ACTION_MUTE -> NotificationCompat.Action.SEMANTIC_ACTION_MUTE
                            Notification.Action.SEMANTIC_ACTION_UNMUTE -> NotificationCompat.Action.SEMANTIC_ACTION_UNMUTE
                            Notification.Action.SEMANTIC_ACTION_THUMBS_UP -> NotificationCompat.Action.SEMANTIC_ACTION_THUMBS_UP
                            Notification.Action.SEMANTIC_ACTION_THUMBS_DOWN -> NotificationCompat.Action.SEMANTIC_ACTION_THUMBS_DOWN
                            Notification.Action.SEMANTIC_ACTION_CALL -> NotificationCompat.Action.SEMANTIC_ACTION_CALL
                            Notification.Action.SEMANTIC_ACTION_PLAY -> NotificationCompat.Action.SEMANTIC_ACTION_PLAY
                            Notification.Action.SEMANTIC_ACTION_PAUSE -> NotificationCompat.Action.SEMANTIC_ACTION_PAUSE
                            Notification.Action.SEMANTIC_ACTION_STOP -> NotificationCompat.Action.SEMANTIC_ACTION_STOP
                            else -> NotificationCompat.Action.SEMANTIC_ACTION_NONE
                        }
                        actionBuilder.setSemanticAction(semanticAction)
                    }
                    actionBuilder.addExtras(action.extras)
                    builder.addAction(actionBuilder.build())
                }.onFailure { error ->
                    android.util.Log.w(TAG, "Skipping unsupported action from ${sbn.packageName}", error)
                }
            }

            val replacementTag = "nuvia:${sbn.key}"
            // notify() is the authoritative post operation. Do not query
            // NotificationManager.activeNotifications here: that API is restricted and
            // can fail for an ordinary app, even though this service is a listener.
            NotificationManagerCompat.from(this).notify(replacementTag, sbn.id, builder.build())

            // The listener's activeNotifications snapshot may lag behind notify(). Supply
            // the just-posted child explicitly so the per-app summary can be posted now.
            val summaryPosted = refreshSourceGroupSummary(
                sourcePackage = sbn.packageName,
                sourceAppName = appName,
                latestTitle = visibleTitle,
                latestMessage = visibleMessage,
                latestContentIntent = original.contentIntent,
                latestPostTime = sbn.postTime,
                latestChildTag = replacementTag
            )
            if (!shouldCancelSourceNotification(
                    mirrorPostSucceeded = true,
                    appSummaryPostSucceeded = summaryPosted
                )
            ) {
                NotificationManagerCompat.from(this).cancel(replacementTag, sbn.id)
                return false
            }

            // Both Nuvia notifications have been submitted successfully. Now dismiss the
            // original source card so the user sees only the Nuvia Island plus the quiet
            // shade copy. Never wait for a later activeNotifications snapshot to do this.
            cancelNotification(sbn.key)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Keep mirrored shade cards separated by originating package. Android will still
     * attribute the publisher to Nuvia, but each group is labelled with the source app
     * and uses that app's launcher icon as the large icon.
     */
    private fun refreshSourceGroupSummary(
        sourcePackage: String,
        sourceAppName: String? = null,
        latestTitle: String? = null,
        latestMessage: String? = null,
        latestContentIntent: android.app.PendingIntent? = null,
        latestPostTime: Long? = null,
        latestChildTag: String? = null
    ): Boolean {
        return runCatching {
            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return@runCatching false
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return@runCatching false

            val groupKey = sourceNotificationGroupKey(sourcePackage)
            val summaryTag = sourceNotificationSummaryTag(sourcePackage)
            val summaryId = sourceNotificationSummaryId(sourcePackage)
            val children = activeNotifications.orEmpty()
                .filter {
                    it.notification.group == groupKey &&
                        it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
                }
            val latestIsAlreadyActive = latestChildTag != null &&
                children.any { it.tag == latestChildTag }
            val includeLatest = (!latestTitle.isNullOrBlank() || !latestMessage.isNullOrBlank()) &&
                !latestIsAlreadyActive
            val childCount = children.size + if (includeLatest) 1 else 0

            if (childCount == 0) {
                NotificationManagerCompat.from(this).cancel(summaryTag, summaryId)
                return@runCatching true
            }

            val appName = sourceAppName ?: getAppName(sourcePackage)
            val appIcon = runCatching {
                packageManager.getApplicationIcon(sourcePackage).toBitmap(width = 96, height = 96)
            }.getOrNull()
            val newestChild = children.maxByOrNull { it.postTime }
            val latestIsNewest = includeLatest && latestPostTime != null &&
                (newestChild == null || latestPostTime >= newestChild.postTime)
            val newestContentIntent = if (latestIsNewest) {
                latestContentIntent
            } else {
                newestChild?.notification?.contentIntent ?: latestContentIntent
            }
            val newestTime = maxOf(newestChild?.postTime ?: 0L, latestPostTime ?: 0L)
                .takeIf { it > 0L } ?: System.currentTimeMillis()
            val countText = "${childCount} notification${if (childCount == 1) "" else "s"}"
            val style = NotificationCompat.InboxStyle()
                .setBigContentTitle(appName)
                .setSummaryText(countText)

            // Include the just-posted item even if Android has not refreshed the listener's
            // activeNotifications snapshot yet.
            if (includeLatest) {
                val line = listOf(latestTitle, latestMessage)
                    .filterNotNull()
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (line.isNotBlank()) style.addLine(line)
            }

            children.sortedByDescending { it.postTime }
                .take(if (includeLatest) 5 else 6)
                .forEach { child ->
                    val extras = child.notification.extras
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                    val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                        .orEmpty()
                        .ifBlank { extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty() }
                    val line = listOf(title, text).filter { it.isNotBlank() }.joinToString(" · ")
                    if (line.isNotBlank()) style.addLine(line)
                }

            val summaryBuilder = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nuvia_stat)
                .setLargeIcon(appIcon)
                .setSubText(appName)
                .setContentTitle(appName)
                .setContentText(countText)
                .setStyle(style)
                .setGroup(groupKey)
                .setGroupSummary(true)
                .setNumber(childCount)
                .setWhen(newestTime)
                .setShowWhen(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(false)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            newestContentIntent?.let(summaryBuilder::setContentIntent)

            NotificationManagerCompat.from(this).notify(summaryTag, summaryId, summaryBuilder.build())
            // notify() has no synchronous acknowledgement; the call above returning without
            // SecurityException means the summary submission succeeded.
            true
        }.getOrDefault(false)
    }
    private fun AndroidRemoteInput.toCompatRemoteInput(): androidx.core.app.RemoteInput {
        val builder = androidx.core.app.RemoteInput.Builder(resultKey)
            .setLabel(label)
            .setChoices(choices)
            .setAllowFreeFormInput(allowFreeFormInput)
            .addExtras(extras)
        if (Build.VERSION.SDK_INT >= 29) {
            val editChoices = when (editChoicesBeforeSending) {
                AndroidRemoteInput.EDIT_CHOICES_BEFORE_SENDING_ENABLED ->
                    androidx.core.app.RemoteInput.EDIT_CHOICES_BEFORE_SENDING_ENABLED
                AndroidRemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED ->
                    androidx.core.app.RemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED
                else -> androidx.core.app.RemoteInput.EDIT_CHOICES_BEFORE_SENDING_AUTO
            }
            builder.setEditChoicesBeforeSending(editChoices)
        }
        allowedDataTypes?.forEach { builder.setAllowDataType(it, true) }
        return builder.build()
    }

    private fun isQuietMirrorChannelEnabled(): Boolean = canPostQuietCopies(this)

    private fun createMirrorChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Nuvia quiet notification copies",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Quiet copies retained in the notification shade while Nuvia's island handles pop-up alerts"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun getAppName(packageName: String): String = try {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName.substringAfterLast('.')
    }

    companion object {
        const val ACTION_LAUNCHER_ISLAND_EVENT =
            "com.ilauncher.android.action.NUVIA_ISLAND_EVENT"
        private const val LAUNCHER_PACKAGE = "com.ilauncher.android"
        private const val EXTRA_EVENT = "event"
        private const val EXTRA_KEY = "key"
        private const val EXTRA_APP_PACKAGE = "app_package"
        private const val EXTRA_APP_NAME = "app_name"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_MESSAGE = "message"

        private const val TAG = "NuviaNotificationListener"
        private const val CHANNEL_ID = "nuvia_replacements_v3"
        private const val GROUP_KEY_PREFIX = "nuvia-source:"
        private const val NATIVE_PERMANENT_ID = 9999

        fun canPostQuietCopies(context: Context): Boolean {
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            val channel = context.getSystemService(NotificationManager::class.java)
                .getNotificationChannel(CHANNEL_ID) ?: return false
            // Only a low/min-importance channel is safe to replace the source pop-up.
            return isQuietCopyChannelImportanceSafe(
                importance = channel.importance,
                lowImportance = NotificationManager.IMPORTANCE_LOW,
                minImportance = NotificationManager.IMPORTANCE_MIN
            )
        }
    }
}
