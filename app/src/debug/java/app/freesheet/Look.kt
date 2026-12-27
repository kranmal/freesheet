package app.freesheet

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/** Pretends the text size and mode in the file look.txt, for example "2.0 day". Without the file, the phone's own settings hold. */
fun look(base: Context): Context {
    val words = runCatching { base.filesDir.resolve("look.txt").readText().trim().split(' ') }.getOrNull() ?: return base
    val c = Configuration(base.resources.configuration)
    c.fontScale = words[0].toFloat()
    val night = if (words[1] == "night") Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    c.uiMode = c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night
    return base.createConfigurationContext(c)
}

/** Draws the widget at three heights with the stories on the phone. */
class WidgetLook : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(look(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val desk = runCatching { deskFromJson(filesDir.resolve("desk.json").readText()) }.getOrDefault(Desk())
        val dp = resources.displayMetrics.density
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF8899AA.toInt()); setPadding(40, 160, 40, 40) }
        for (h in listOf(300f, 200f, 110f)) {
            val box = FrameLayout(this)
            column.addView(box, LinearLayout.LayoutParams((360 * dp).toInt(), (h * dp).toInt()).apply { bottomMargin = 40 })
            // The launcher makes this choice of size itself; repeated here because there is no launcher.
            box.addView(StoriesWidget.viewsFor(this, desk.page.take(3), desk.checked, h).apply(this, box))
        }
        setContentView(ScrollView(this).apply { addView(column) })
    }
}
