package com.kutlu.yapilacaklar

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate

/** Ana ekran widget'ı: salon gününde sıradaki set ve sayaç, diğer günlerde günün planı. */
class SportWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, manager: AppWidgetManager, ids: IntArray) = update(ctx)

    companion object {
        private val BUTTONS = listOf(R.id.widget_button1, R.id.widget_button2, R.id.widget_button3)

        private fun component(ctx: Context) = ComponentName(ctx, SportWidget::class.java)

        /** Telefonun "ana ekrana ekle" penceresini açar; desteklenmiyorsa false. */
        fun pin(ctx: Context): Boolean = AppWidgetManager.getInstance(ctx).run {
            isRequestPinAppWidgetSupported && requestPinAppWidget(component(ctx), null, null)
        }

        fun update(ctx: Context) {
            val manager = AppWidgetManager.getInstance(ctx)
            if (manager.getAppWidgetIds(component(ctx)).isEmpty()) return
            val card = SportTimer.card(ctx) ?: dayCard(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_sport)
            v.setTextViewText(R.id.widget_title, card.title)
            v.setTextViewText(R.id.widget_text, card.text)
            v.setOnClickPendingIntent(R.id.widget_root, openSport(ctx))
            v.setViewVisibility(R.id.widget_time, if (card.until == null) View.GONE else View.VISIBLE)
            val base = SystemClock.elapsedRealtime() + (card.until ?: 0L) - System.currentTimeMillis()
            v.setChronometer(R.id.widget_time, base, null, card.until != null)
            v.setChronometerCountDown(R.id.widget_time, true)
            v.setViewVisibility(R.id.widget_buttons, if (card.buttons.isEmpty()) View.GONE else View.VISIBLE)
            BUTTONS.forEachIndexed { i, id ->
                val button = card.buttons.getOrNull(i)
                v.setViewVisibility(id, if (button == null) View.GONE else View.VISIBLE)
                if (button != null) {
                    v.setTextViewText(id, button.first)
                    v.setOnClickPendingIntent(id, button.second)
                }
            }
            manager.updateAppWidget(component(ctx), v)
        }

        /** Antrenman yokken veya bittiğinde günün planı ve yarın. */
        private fun dayCard(ctx: Context): SportTimer.Card {
            val plan = SportStore.loadPlan(ctx)
            val today = LocalDate.now()
            val tomorrow = "Yarın: " + (plan.day(today.plusDays(1))?.title ?: "plan yok")
            val day = plan.day(today) ?: return SportTimer.Card("Program henüz başlamadı", tomorrow)
            return when {
                today.toString() in SportStore.loadDone(ctx) -> SportTimer.Card("✓ Bugünkü spor tamam", tomorrow)
                day.kind == SportKind.WALK -> SportTimer.Card(
                    day.title, tomorrow, buttons = listOf("Yapıldı" to sportBroadcast(ctx, ACTION_DONE, today.toString())),
                )
                else -> SportTimer.Card(day.title, tomorrow)
            }
        }
    }
}
