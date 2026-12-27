package app.freesheet

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val Condensed = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold))
fun headline(size: Int, line: Int) =
    TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = line.sp, color = Ink)
val Small get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = Quiet)
val Body get() = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = Soft)
val Rounded = RoundedCornerShape(6.dp)

class MainActivity : ComponentActivity() {
    /** The story tapped in the widget, until it is shown. */
    private var asked by mutableStateOf<String?>(null)

    // The release build uses the phone's own settings. The debug build can pretend others, to test large text.
    override fun attachBaseContext(base: Context) = super.attachBaseContext(look(base))

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        // Coming back through the recent apps list repeats the old intent.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) intent.getStringExtra(STORY)?.let { asked = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = resources.configuration.isNightModeActive
        val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) take(intent)
        val home = Home.of(this)
        if (home.shelf.state.value.mornings) MorningJob.planIfNeeded(this)
        setContent {
            MaterialTheme(
                (if (dark) darkColorScheme() else lightColorScheme()).copy(
                    primary = Green, onPrimary = OnGreen, background = Paper, surface = Paper, onSurface = Ink, surfaceContainerHigh = Card, onSurfaceVariant = Green,
                ),
            ) { App(home, asked) { asked = null } }
        }
    }
}

@Composable
private fun App(home: Home, asked: String?, shown: () -> Unit) {
    val news = home.news
    val store = home.choices
    val context = LocalContext.current
    val shelf by home.shelf.state.collectAsStateWithLifecycle()
    var reading by rememberSaveable { mutableStateOf(false) }
    val desk by news.desk.collectAsStateWithLifecycle()
    val choices by store.choices.collectAsStateWithLifecycle()
    val wanted = remember(desk, choices.off, choices.reports, choices.following, choices.hidden) { desk.without(choices) }
    var tab by rememberSaveable { mutableStateOf("today") }
    var openLink by rememberSaveable { mutableStateOf<String?>(null) }
    // Holds the open story itself, so a refresh that drops it from the page does not close it.
    var open by remember { mutableStateOf<Story?>(null) }
    // The group being compared, by the story that stood for it. Held like the open story.
    var compareLink by rememberSaveable { mutableStateOf<String?>(null) }
    var compared by remember { mutableStateOf<List<Story>>(emptyList()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var topic by rememberSaveable { mutableStateOf<Topic?>(null) }
    // A fresh position for each category, kept while a story is open.
    val list = rememberSaveable(topic, saver = LazyListState.Saver) { LazyListState() }
    LifecycleResumeEffect(Unit) {
        now = System.currentTimeMillis()
        news.refresh(force = false)
        onPauseOrDispose { }
    }
    LaunchedEffect(desk.checked, desk.loading, now) { if (!desk.loading && !desk.offline) home.editionIfDue() }
    LaunchedEffect(desk.checked) {
        while (true) { now = System.currentTimeMillis(); delay(60_000) }
    }
    val story = openLink?.let { link -> open?.takeIf { it.link == link } ?: shelf.find(link) ?: desk.stories.firstOrNull { it.link == link } }

    val group = compareLink?.let { link -> compared.ifEmpty { wanted.coverage(link) }.filter { !choices.isReported(it.link) } }.orEmpty()
    val show = { s: Story -> open = s; openLink = s.link }
    // Only a story already here can be opened this way, so another app cannot send in an address of its own.
    LaunchedEffect(asked, desk.stories, desk.loading) {
        if (asked == null) return@LaunchedEffect
        val s = desk.stories.firstOrNull { it.link == asked }
        if (s == null && desk.loading) return@LaunchedEffect
        tab = "today"; compareLink = null; reading = false; openLink = null
        if (s != null) show(s)
        shown()
    }

    val edition = shelf.edition.takeIf { reading }
    // A fresh position for each edition, kept while one of its stories is open.
    val editionList = rememberSaveable(shelf.edition?.day, saver = LazyListState.Saver) { LazyListState() }

    // Read out by a screen reader when the screen changes.
    val screen = when {
        story != null -> "Story"
        group.isNotEmpty() -> "Compare coverage"
        edition != null -> "Morning edition"
        else -> tab.replaceFirstChar(Char::uppercase)
    }
    Box(Modifier.fillMaxSize().background(Paper).semantics { paneTitle = screen }) {
        if (story != null) {
            BackHandler { openLink = null }
            StoryScreen(
                story, now, choices, shelf,
                save = { home.shelf.change { it.toggle(story) } },
                resize = { home.shelf.change { it.copy(textSize = (it.textSize + 1) % 3) } },
                opened = { store.change { it.open(story) } },
                report = { asked -> store.change { if (asked) it.report(story, System.currentTimeMillis()) else it.undo(story.link) } },
            ) { openLink = null }
        } else if (group.isNotEmpty()) {
            BackHandler { compareLink = null }
            CompareScreen(group, compareLink, now, show) { compareLink = null }
        } else if (edition != null) {
            BackHandler { reading = false }
            EditionScreen(edition, shelf.mornings, now, editionList, show) { reading = false }
        } else {
            BackHandler(tab != "today" || topic != null) { if (tab != "today") tab = "today" else topic = null }
            Column {
                Box(Modifier.weight(1f)) {
                    if (tab == "today") TodayScreen(wanted, PUBLISHERS.keys.count(choices::isOn), now, list, topic, { topic = it }, { news.refresh(force = true) }) {
                        val reports = wanted.coverage(it.link)
                        if (reports.isEmpty()) show(it) else { compared = reports; compareLink = it.link }
                    }
                    else if (tab == "topics") TopicsScreen(desk, choices) { how ->
                        store.change(how)
                        // The order changes, so start from the top or the stories that moved up go unseen.
                        list.requestScrollToItem(0)
                    }
                    else if (tab == "saved") SavedScreen(
                        shelf, now,
                        mornings = { on ->
                            home.shelf.change { it.copy(mornings = on) }
                            if (on) MorningJob.planIfNeeded(context) else MorningJob.cancel(context)
                        },
                        start = { editionList.requestScrollToItem(0); reading = true }, open = show,
                    )
                    else SourcesScreen(desk, choices, now, { link -> store.change { it.undo(link) } }) { name, on ->
                        store.change { it.turn(name, on) }
                        if (on) news.refresh(force = false, added = true)
                    }
                }
                Tabs(tab) { tab = it }
            }
        }
    }
}

@Composable
private fun Tabs(current: String, choose: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Card).navigationBarsPadding().selectableGroup()) {
        listOf(Triple("today", "Today", R.drawable.ic_today), Triple("topics", "Topics", R.drawable.ic_topics), Triple("sources", "Sources", R.drawable.ic_sources), Triple("saved", "Saved", R.drawable.ic_save)).forEach { (id, name, icon) ->
            val colour = if (id == current) Green else Quiet
            Column(
                Modifier.weight(1f).selectable(id == current, role = Role.Tab) { choose(id) }.padding(vertical = 12.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(icon), null, Modifier.size(24.dp), colour)
                Text(name, Modifier.padding(horizontal = 4.dp), colour, TextAutoSize.StepBased(10.sp, 13.sp, 0.5.sp), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = headline(38, 42))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayScreen(desk: Desk, outlets: Int, now: Long, list: LazyListState, topic: Topic?, choose: (Topic?) -> Unit, refresh: () -> Unit, open: (Story) -> Unit) {
    val page = desk.page(topic)
    PullToRefreshBox(desk.loading, refresh, Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = 20.dp, bottom = 28.dp)) {
            item("top") {
                val zone = ZoneId.systemDefault()
                val day = remember(now / HOUR, zone) {
                    LocalDate.ofInstant(Instant.ofEpochMilli(now), zone).format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK))
                }
                // Pulling down is awkward with a screen reader, so checking is also in its actions menu.
                Column(Edge.padding(bottom = 6.dp).semantics(mergeDescendants = true) { customActions = listOf(CustomAccessibilityAction("Check for news") { refresh(); true }) }) {
                    Text(day, style = Small)
                    Title("Freesheet")
                    val note = when {
                        desk.offline && desk.checked != null -> "No connection. Showing stories from ${clock(desk.checked, now)}."
                        desk.checked != null -> "Checked at ${clock(desk.checked, now)}. Pull down to check again."
                        else -> null
                    }
                    if (note != null) Text(note, Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Small)
                }
            }
            stickyHeader("topics") { Topics(topic, choose) }
            if (page.isEmpty()) item("empty") {
                Column(Edge.padding(top = 40.dp), Arrangement.spacedBy(16.dp)) {
                    Text(
                        if (outlets == 0) "Every outlet is off" else if (desk.loading) "Collecting today's stories" else if (desk.offline) "No connection" else "No stories yet",
                        style = headline(24, 28),
                    )
                    Text(
                        if (outlets == 0) "Switch some on in Sources to see their stories."
                        else if (desk.loading) "Asking $outlets outlets for their latest. This takes a few seconds."
                        else if (desk.offline) "Connect to the internet, then try again." else if (topic == null) "None of the outlets answered with recent stories." else "Nothing in ${topic.label} from the last ten days. Its outlets may be off in Sources.",
                        style = Body,
                    )
                    if (!desk.loading && outlets > 0) Button(refresh, colors = ButtonDefaults.buttonColors(Green)) { Text("Try again", fontSize = 16.sp) }
                }
            }
            itemsIndexed(page, key = { _, s -> s.link }, contentType = { i, _ -> if (i == 0) "lead" else "row" }) { i, s ->
                if (i > 0) HorizontalDivider(Edge, color = Rule)
                val reports = reportsIn(desk.coverage(s.link)).size
                val follow = if (topic == null) desk.followed(s) else emptyList()
                if (i == 0) Lead(s, now, reports, follow) { open(s) } else StoryRow(s, now, reports, follow) { open(s) }
            }
            if (page.isNotEmpty()) item("end") {
                HorizontalDivider(Edge, color = Rule)
                Text("You have reached the end.", Edge.padding(top = 20.dp), style = Body)
            }
        }
    }
}

val Edge = Modifier.padding(horizontal = 20.dp)

@Composable
private fun Topics(current: Topic?, choose: (Topic?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Paper).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp).selectableGroup(),
        Arrangement.spacedBy(4.dp),
    ) {
        (listOf<Topic?>(null) + Topic.entries).forEach { t ->
            val on = t == current
            Box(
                Modifier.heightIn(min = 48.dp).selectable(on, role = Role.Tab) { choose(t) }.padding(vertical = 6.dp),
                Alignment.Center,
            ) {
                Text(
                    t?.label ?: "All",
                    Modifier.background(if (on) Ink else Color.Transparent, Rounded).padding(horizontal = 12.dp, vertical = 7.dp),
                    color = if (on) Paper else Soft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private fun byline(s: Story, now: Long) = outletName(s.outlet) + (if (isAiWritten(s.outlet)) ", written by AI" else "") + (s.time?.let { ", " + ago(it, now) } ?: "")

@Composable
fun Lead(s: Story, now: Long, reports: Int, follow: List<Topic>, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).then(Edge).padding(top = 8.dp, bottom = 20.dp), Arrangement.spacedBy(10.dp)) {
        if (s.picture != null) FeedPicture(s.picture, 1080, Modifier.fillMaxWidth().aspectRatio(1.9f).clip(Rounded))
        Text(s.title, style = headline(29, 33))
        if (s.summary.isNotEmpty()) Text(s.summary, style = Body, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(byline(s, now), style = Small)
        Following(follow)
        if (reports > 0) Coverage(reports)
    }
}

/** Says why a story is higher than its age alone would put it. */
@Composable
private fun Following(topics: List<Topic>) {
    if (topics.isNotEmpty()) Text("You follow " + topics.joinToString(" and ") { it.label }, style = Small.copy(color = Green, fontWeight = FontWeight.SemiBold))
}

/** Marks a story that stands for several reports. */
@Composable
private fun Coverage(reports: Int) = FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
    Text(
        "$reports free reports", Modifier.background(Yellow, RoundedCornerShape(4.dp)).padding(8.dp, 4.dp),
        color = Print, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
    )
    Text("Compare coverage", style = Small)
}

@Composable
private fun CompareScreen(group: List<Story>, link: String?, now: Long, open: (Story) -> Unit, back: () -> Unit) {
    val reports = reportsIn(group)
    val ai = group.filter { isAiWritten(it.outlet) }.map { outletName(it.outlet) }.distinct()
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp)) {
        item("top") {
            IconButton(back, Modifier.padding(start = 8.dp).size(48.dp)) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Ink) }
            Column(Edge.padding(top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
                Text((group.firstOrNull { it.link == link } ?: reports.lastOrNull() ?: group.last()).title, Modifier.semantics { heading() }, style = headline(31, 35))
                Text(
                    "${reports.size} free ${if (reports.size == 1) "report" else "reports"}, earliest first. Outlets that charge are left out." +
                        ai.joinToString("") { " The $it version is written by AI from other outlets' reporting." },
                    style = Body,
                )
            }
        }
        items(group, key = { it.link }) { s ->
            HorizontalDivider(Edge, color = Rule)
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(s) }.then(Edge).padding(vertical = 16.dp), Arrangement.spacedBy(6.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(outletName(s.outlet) + if (isAiWritten(s.outlet)) ", written by AI" else "", Modifier.padding(end = 12.dp), color = Green, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                    if (s.time != null) Text(clock(s.time, now), style = Small)
                }
                Text(s.title, style = headline(20, 24))
            }
        }
    }
}

@Composable
fun StoryRow(s: Story, now: Long, reports: Int, follow: List<Topic>, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).then(Edge).padding(vertical = 18.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Text(s.title, style = headline(20, 24))
            Text(byline(s, now), style = Small)
            Following(follow)
            if (reports > 0) Coverage(reports)
        }
        if (s.picture != null) FeedPicture(s.picture, 320, Modifier.size(96.dp, 84.dp).clip(Rounded))
    }
}

@Composable
private fun StoryScreen(s: Story, now: Long, choices: Choices, shelf: Shelf, save: () -> Unit, resize: () -> Unit, opened: () -> Unit, report: (Boolean) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        val licence = licenceOf(s.outlet).takeIf { s.body.isNotEmpty() }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
            IconButton(back, Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Ink) }
            Spacer(Modifier.weight(1f))
            if (licence != null) TextButton(resize, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Change text size" }) {
                Text("Aa", style = headline(20, 24))
            }
            val saved = shelf.isSaved(s.link)
            IconButton(save, Modifier.size(48.dp)) {
                Icon(painterResource(if (saved) R.drawable.ic_saved else R.drawable.ic_save), if (saved) "Remove from saved" else "Save story", tint = Green)
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
            if (s.picture != null) FeedPicture(s.picture, 1080, Modifier.fillMaxWidth().aspectRatio(1.77f).clip(Rounded))
            Text(byline(s, now), color = Green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(s.title, Modifier.semantics { heading() }, style = headline(32, 36))
            if (licence != null) {
                FullStory(s, licence, shelf.textSize, { if (openPage(context as Activity, s.link)) opened() }) { openPage(context as Activity, licence.link) }
                return@Column
            }
            if (s.summary.isNotEmpty()) Text(s.summary, color = Soft, fontSize = 17.sp, lineHeight = 26.sp)
            Button(
                { if (openPage(context as Activity, s.link)) opened() },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(Green),
            ) {
                Text("Read at ${outletName(s.outlet)}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Icon(painterResource(R.drawable.ic_open), null, Modifier.size(20.dp))
            }
            Text("Opens on their own site, in a browser tab, with any adverts they show.", style = Small)
            // Asked only once the story has been opened, as nobody can tell before that.
            val reported = choices.isReported(s.link)
            if (reported || choices.wasOpened(s)) {
                Row(Modifier.fillMaxWidth().background(Tint, Rounded).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Text(
                        if (reported) "Story hidden. ${outletName(s.outlet)} is marked in Sources." else "Did this story ask you to pay?",
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = Ink, fontSize = 15.sp, lineHeight = 20.sp,
                    )
                    TextButton({ report(!reported) }, Modifier.heightIn(min = 48.dp)) {
                        Text(if (reported) "Undo" else "It did", color = Green, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TopicsScreen(desk: Desk, choices: Choices, change: ((Choices) -> Choices) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    val hiding = remember(desk.stories, choices.hidden) { desk.stories.filter(hider(choices.hidden)).distinctBy { it.link }.size }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 28.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        Title("Topics")
        Text("Following a topic brings it higher in Today. Your choices stay on this phone.", style = Body)
        Topic.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { t ->
                    val on = t in choices.following
                    Column(
                        Modifier.weight(1f).clip(Rounded).background(if (on) Green else Card)
                            .toggleable(on, role = Role.Switch) { now -> change { it.follow(t, now) } }.heightIn(min = 84.dp).padding(14.dp),
                        Arrangement.spacedBy(10.dp),
                    ) {
                        Text(t.label, style = headline(21, 25), color = if (on) OnGreen else Ink)
                        Text(if (on) "Following" else "Tap to follow", color = if (on) OnGreen else Quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Words you never want to see", Modifier.padding(top = 8.dp).semantics { heading() }, style = headline(22, 26))
        Text(
            when {
                choices.hidden.isEmpty() -> "Stories that use these words in the headline or summary are left out."
                hiding == 0 -> "Nothing is hidden right now."
                hiding == 1 -> "Hiding 1 story right now."
                else -> "Hiding $hiding stories right now."
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = Body,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.hidden.forEach { word ->
                OutlinedButton(
                    { change { it.stopHiding(word) } },
                    Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Stop hiding $word" }, border = BorderStroke(1.dp, SwitchOff),
                ) { Text("$word  \u00D7", color = Ink, fontSize = 15.sp) }
            }
            Button({ adding = true }, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(Tint, Ink)) {
                Text("Add a word", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text("How Today is ordered", Modifier.padding(top = 8.dp).semantics { heading() }, style = headline(22, 26))
        listOf(
            "Newest first.",
            "A topic you follow counts as $FOLLOWED_HOURS hours newer.",
            "An event counts as $PER_OUTLET_HOURS hours newer for each extra outlet that reports it, up to ${MOST_EXTRA_OUTLETS * PER_OUTLET_HOURS} hours.",
            "Each story already shown from an outlet makes its next one count as 3 hours older, so no outlet fills the page.",
            "The top story is the first of the leading five that has a picture.",
        ).forEach { Text(it, style = Body) }
        Text("This is the All page. The other pages show one topic each, newest first, taking turns between outlets.", style = Body)
    }
    if (adding) AddWord({ adding = false }) { word -> change { it.hide(word) }; adding = false }
}

@Composable
private fun AddWord(close: () -> Unit, add: (String) -> Unit) {
    var word by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val ready = canHide(word)
    AlertDialog(
        close,
        title = { Text("Hide a word", style = headline(24, 28)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text("A whole word or a short phrase. Capitals make no difference, and plurals are hidden too.", style = Body)
                OutlinedTextField(
                    word, { word = it.take(40) }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("Word or phrase") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { if (ready) add(word) },
                )
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton({ add(word) }, enabled = ready) { Text("Hide it", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(close) { Text("Cancel", fontSize = 16.sp) } },
    )
}

@Composable
private fun SourcesScreen(desk: Desk, choices: Choices, now: Long, undo: (String) -> Unit, turn: (String, Boolean) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(top = 28.dp, bottom = 28.dp)) {
        item("top") {
            Column(Edge.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                Title("Sources")
                Text(
                    "These ${PUBLISHERS.size} outlets are free to read. They showed no paywall when checked on 27 December 2026, apart from GOV.UK, a government site that was not checked. Switch off any you don't want.",
                    style = Body,
                )
                val failed = desk.health.values.sumOf { it.failures }
                Text(
                    "Stories opened: ${choices.openedCount}. Asked you to pay: ${choices.reports.size}. Failed feed checks: $failed.",
                    style = Body.copy(color = Ink, fontWeight = FontWeight.SemiBold),
                )
            }
        }
        if (choices.reports.isNotEmpty()) {
            item("reports") { Heading("Stories that asked you to pay") }
            items(choices.reports, key = { "report " + it.link }) { r ->
                HorizontalDivider(Edge, color = Rule)
                Row(Edge.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.title, color = Ink, fontSize = 15.sp, lineHeight = 20.sp)
                        Text("${r.outlet}, reported ${ago(r.time, now)}", style = Small)
                    }
                    TextButton({ undo(r.link) }, Modifier.heightIn(min = 48.dp)) {
                        Text("Undo", color = Green, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            item("outlets") { Heading("Outlets") }
        }
        // Outlets that asked for payment come first, as those are the ones to decide about.
        val names = PUBLISHERS.keys.sortedByDescending { n -> choices.reports.count { it.outlet == n } }
        items(names, key = { it }) { name -> OutletRow(name, desk, choices, now) { turn(name, it) } }
        item("left out") {
            HorizontalDivider(Edge, color = Rule)
            Heading("Left out")
            Text(
                "These charge, or carry code for a pay or sign-up wall: Big Issue, The Verge, Belfast Live, The Independent, The Standard, Mirror, Manchester Evening News, WalesOnline and Inside Climate News.",
                Edge, style = Body,
            )
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Edge.padding(top = 20.dp, bottom = 10.dp).semantics { heading() }, style = headline(22, 26))

@Composable
private fun OutletRow(name: String, desk: Desk, choices: Choices, now: Long, turn: (Boolean) -> Unit) {
    val feeds = PUBLISHERS.getValue(name)
    val on = choices.isOn(name)
    // The feed with a problem if there is one, so trouble in any section shows.
    val feed = feeds.firstOrNull { desk.health[it.id]?.problem != null } ?: feeds.first()
    val h = desk.health[feed.id]
    val newest = remember(desk.stories, name) { desk.stories.filter { outletName(it.outlet) == name }.mapNotNull { it.time }.maxOrNull() }
    val asked = choices.reports.count { it.outlet == name }
    HorizontalDivider(Edge, color = Rule)
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = turn).then(Edge).padding(vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (feeds.any { it.aiWritten }) Text("Written by AI from other outlets' reporting", style = Small)
            Text(
                when {
                    !on -> "Off"
                    h == null -> "Not checked yet"
                    h.problem != null -> (if (feeds.size > 1) "${feed.section} feed: " else "") + h.problem + (h.lastGood?.let { ". Last worked ${ago(it, now)}." } ?: ".")
                    newest != null -> "Newest story ${ago(newest, now)}"
                    else -> "Working, nothing new in ten days"
                },
                style = Small,
            )
            if (asked > 0) Badge("$asked of ${maxOf(asked, choices.opened[name].orEmpty().size)} opened asked you to pay")
            if (on && h?.problem != null) Badge("Feed problem")
        }
        GreenSwitch(on)
    }
}

/** Shows a state. The row it sits in takes the tap. */
@Composable
fun GreenSwitch(on: Boolean, onYellow: Boolean = false) = Switch(
    on, null,
    colors = SwitchDefaults.colors(
        checkedTrackColor = if (onYellow) PrintGreen else Green, checkedThumbColor = if (onYellow) Color.White else OnGreen,
        uncheckedTrackColor = if (onYellow) PrintOff else SwitchOff, uncheckedThumbColor = Color.White, uncheckedBorderColor = if (onYellow) PrintOff else SwitchOff,
    ),
)

@Composable
private fun Badge(text: String) = Text(
    text, Modifier.padding(top = 4.dp).background(Yellow, RoundedCornerShape(4.dp)).padding(8.dp, 4.dp),
    color = Print, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
)
fun ago(time: Long, now: Long): String {
    val minutes = ((now - time) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / 1440} days ago"
    }
}

fun day(time: Long): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK))

fun clock(time: Long, now: Long): String {
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochMilli(time).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return at.format(DateTimeFormatter.ofPattern(if (at.toLocalDate() == today) "HH:mm" else "HH:mm 'on' d MMMM", Locale.UK))
}

/** Opens the outlet's page in a browser tab over the app. False if the phone has no browser. */
private fun openPage(activity: Activity, link: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
        .putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", Paper.toArgb())
    return try {
        activity.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(activity, "No browser found on this phone", Toast.LENGTH_LONG).show()
        false
    }
}
