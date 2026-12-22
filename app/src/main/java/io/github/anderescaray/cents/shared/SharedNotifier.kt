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
                        .setContentIntent(spaceIntent(appContext, id))
                        .build()
                manager.notify("space:$id", 0, notification)
            }
        }

        private fun SpaceNews.line(context: Context): String =
            when (alert) {
                SpaceAlert.MEMBER -> {
                    context.getString(R.string.sh_news_member, who)
                }

                SpaceAlert.PAYMENT -> {
                    context.getString(R.string.sh_news_payment, who, euros(cents))
                }

                SpaceAlert.EXPENSE -> {
                    if (title.isBlank()) {
                        context.getString(R.string.sh_news_unnamed, who, euros(cents))
                    } else {
                        context.getString(R.string.sh_news_expense, who, title, euros(cents))
                    }
                }
            }

        /** What the owner said they would put into [space], on the day they said. */
        @SuppressLint("MissingPermission")
        internal fun remind(
            space: Space,
            cents: Long,
        ) {
            if (!notificationsAllowed(appContext)) return
            val context = AppLanguages.applyTo(appContext)
            ensureChannel(context)
            val body = context.getString(R.string.hh_reminder, euros(cents))
            val notification =
                NotificationCompat
                    .Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_shared_people)
                    .setContentTitle(space.name)
                    .setContentText(body)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setAutoCancel(true)
                    .setContentIntent(spaceIntent(appContext, space.id))
                    .build()
            NotificationManagerCompat.from(context).notify("contribution:${space.id}", 0, notification)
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

/** Opens [space] when a notification about it is tapped. */
internal fun spaceIntent(
    context: Context,
    space: String,
): PendingIntent {
    val intent =
        Intent(context, MainActivity::class.java).apply {
            action = "${SharedNotifier.EXTRA_OPEN_SPACE}.$space"
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(SharedNotifier.EXTRA_OPEN_SPACE, space)
        }
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getActivity(context, 0, intent, flags)
}
