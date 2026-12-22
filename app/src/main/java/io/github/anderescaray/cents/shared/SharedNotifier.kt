package io.github.anderescaray.cents.shared

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.anderescaray.cents.MainActivity
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.language.AppLanguages
import io.github.anderescaray.cents.ui.notifications.notificationsAllowed
import javax.inject.Inject

/**
 * Tells the owner what the others did. Written on this phone from what this phone decrypted: the
 * service never knows there was anything to say, let alone what.
 */
class SharedNotifier
    @Inject
    constructor(
        @param:ApplicationContext private val appContext: Context,
    ) {
        /** Permission is asked by [notificationsAllowed], which lint cannot follow. */
        @SuppressLint("MissingPermission")
        internal fun notify(news: List<SpaceNews>) {
            if (news.isEmpty() || !notificationsAllowed(appContext)) return
            val context = AppLanguages.applyTo(appContext)
            val manager = NotificationManagerCompat.from(context)
            ensureChannel(context)
            // One notification a space, however much happened in it.
            news.groupBy { it.space.id }.forEach { (id, items) ->
                val lines = items.map { it.line(context) }
                val style = NotificationCompat.InboxStyle().also { style -> lines.forEach(style::addLine) }
                val hidden =
                    NotificationCompat
                        .Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_shared_people)
                        .setContentTitle(context.getString(R.string.app_name))
                        .setContentText(context.getString(R.string.sh_news_public))
                        .build()
                val notification =
                    NotificationCompat
                        .Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_shared_people)
                        .setContentTitle(items.first().space.name)
                        .setContentText(lines.first())
                        .setStyle(style)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .setPublicVersion(hidden)
                        .setAutoCancel(true)
                        .setContentIntent(intentFor(id))
                        .build()
                manager.notify("space:$id", 0, notification)
            }
        }

        private fun SpaceNews.line(context: Context): String =
            when (alert) {
                SpaceAlert.MEMBER -> context.getString(R.string.sh_news_member, who)
                SpaceAlert.PAYMENT -> context.getString(R.string.sh_news_payment, who, euros(cents))
                SpaceAlert.EXPENSE -> context.getString(R.string.sh_news_expense, who, title, euros(cents))
            }

        private fun intentFor(space: String): PendingIntent {
            val intent =
                Intent(appContext, MainActivity::class.java).apply {
                    action = "$EXTRA_OPEN_SPACE.$space"
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_SPACE, space)
                }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getActivity(appContext, 0, intent, flags)
        }

        private fun ensureChannel(context: Context) {
            val channel =
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.sh_news_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        companion object {
            const val EXTRA_OPEN_SPACE = "io.github.anderescaray.cents.OPEN_SPACE"
            private const val CHANNEL_ID = "shared_spaces"
        }
    }
