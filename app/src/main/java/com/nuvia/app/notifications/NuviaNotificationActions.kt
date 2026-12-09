package com.nuvia.app.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.nuvia.app.data.NotificationRecord
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the source notification's original content action available to Nuvia's
 * in-app notification centre while the notification listener process is alive.
 * If Android has reclaimed the PendingIntent, opening the source app is the safe fallback.
 */
object NuviaNotificationActions {
    private val contentIntents = ConcurrentHashMap<String, PendingIntent>()

    fun remember(key: String, pendingIntent: PendingIntent?) {
        if (pendingIntent == null) {
            contentIntents.remove(key)
        } else {
            contentIntents[key] = pendingIntent
        }
    }

    fun forget(key: String) {
        contentIntents.remove(key)
    }

    fun clear() {
        contentIntents.clear()
    }

    fun open(context: Context, record: NotificationRecord) {
        val openedOriginal = runCatching {
            contentIntents[record.key]?.send()
            contentIntents.containsKey(record.key)
        }.getOrDefault(false)

        if (!openedOriginal) {
            runCatching {
                val launchIntent = context.packageManager
                    .getLaunchIntentForPackage(record.packageName)
                    ?: return@runCatching
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
            }
        }
    }
}
