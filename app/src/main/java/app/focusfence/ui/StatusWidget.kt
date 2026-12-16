package app.focusfence.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.focusfence.MainActivity
import app.focusfence.R
import app.focusfence.data.GoalStore
import app.focusfence.dns.Goals
import app.focusfence.dns.HomeStatus

/**
 * Home-screen widget: whether protection is working, and today's goals as a count. No goal text, site or partner name:
 * a home screen is seen by whoever picks the phone up. Tapping opens the app; it changes nothing itself.
 */
class StatusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)

    companion object {
        /** Redraws every placed widget. Cheap when none is placed. */
        fun refresh(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(context, StatusWidget::class.java))
                if (ids.isNotEmpty()) draw(context, manager, ids)
            }
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val overall = Health.overall(context)
            val goals = GoalStore.all(context)
            val (done, due) = Goals.today(goals, GoalStore.today())
            val views = RemoteViews(context.packageName, R.layout.widget_status)
            views.setTextViewText(R.id.widgetTitle, context.getString(
                when (overall) {
                    HomeStatus.Overall.PROTECTED -> R.string.hero_on
                    HomeStatus.Overall.PAUSED -> R.string.hero_paused
                    HomeStatus.Overall.CHECKS_BROKEN -> R.string.hero_checks
                    HomeStatus.Overall.FILTER_PROBLEM -> R.string.hero_problem
                    HomeStatus.Overall.OFF -> R.string.hero_off
                },
            ))
            views.setImageViewResource(
                R.id.widgetIcon,
                if (overall == HomeStatus.Overall.PROTECTED) R.drawable.ic_check_circle else R.drawable.ic_alert_circle,
            )
            views.setTextViewText(
                R.id.widgetGoals,
                if (goals.isEmpty()) context.getString(R.string.widget_no_goals) else context.getString(R.string.widget_goals, done, due),
            )
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, open)
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }
}
