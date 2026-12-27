package app.freesheet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The extra that carries the link of a story tapped in the widget. */
const val STORY = "story"

/** The height in dp that the title bar and this many stories need, measured on a Pixel at normal and largest text. */
fun heightFor(stories: Int, text: Float): Float = 39 + 16 * text + stories * (26 + 46 * text)

/** How many stories fit below the title bar. With 0, one story is shown without the bar. */
fun storiesIn(height: Float, text: Float): Int = (3 downTo 1).firstOrNull { heightFor(it, text) <= height } ?: 0

/** The first three stories of Today on the home screen. Redrawn when the stories or the reader's choices change. */
class StoriesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val wait = goAsync()
        Home.of(context).drawWidget { wait.finish() }
    }

    companion object {
        private fun ids(context: Context) = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, StoriesWidget::class.java))
        fun isUsed(context: Context) = ids(context).isNotEmpty()

        fun draw(context: Context, stories: List<Story>, checked: Long?) {
            val used = ids(context)
            if (used.isNotEmpty()) AppWidgetManager.getInstance(context).updateAppWidget(used, views(context, stories, checked))
        }

        /** As many stories as fit the height, which shrinks as the phone's text size grows. */
        fun views(context: Context, stories: List<Story>, checked: Long?) =
            RemoteViews((0..stories.size.coerceIn(1, 3)).associate { n -> SizeF(100f, if (n == 0) 40f else heightFor(n, context.resources.configuration.fontScale)) to one(context, stories, n, checked) })

        /** The version of the widget for one height, as the launcher would choose it. */
        fun viewsFor(context: Context, stories: List<Story>, checked: Long?, height: Float) =
            one(context, stories, storiesIn(height, context.resources.configuration.fontScale), checked)

        private fun one(context: Context, stories: List<Story>, fit: Int, checked: Long?) = RemoteViews(context.packageName, R.layout.widget).apply {
            setViewVisibility(R.id.top, if (fit == 0) View.GONE else View.VISIBLE)
            // The day is always given, because the widget may be looked at long after it was drawn.
            setTextViewText(R.id.checked, checked?.let { DateTimeFormatter.ofPattern("EEE HH:mm", Locale.UK).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }.orEmpty())
            setContentDescription(R.id.checked, checked?.let { "Checked " + DateTimeFormatter.ofPattern("EEEE HH:mm", Locale.UK).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }.orEmpty())
            setOnClickPendingIntent(android.R.id.background, open(context, null, 0))
            setViewVisibility(R.id.empty, if (stories.isEmpty()) View.VISIBLE else View.GONE)
            removeAllViews(R.id.rows)
            stories.take(fit.coerceAtLeast(1)).forEachIndexed { i, s ->
                addView(R.id.rows, RemoteViews(context.packageName, R.layout.widget_row).apply {
                    setViewVisibility(R.id.line, if (fit == 0) View.GONE else View.VISIBLE)
                    setTextViewText(R.id.title, s.title)
                    setTextViewText(R.id.outlet, outletName(s.outlet) + if (isAiWritten(s.outlet)) ", written by AI" else "")
                    setOnClickPendingIntent(R.id.row, open(context, s.link, i + 1))
                })
            }
        }

        private fun open(context: Context, link: String?, code: Int): PendingIntent = PendingIntent.getActivity(
            context, code,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (link != null) putExtra(STORY, link) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
