package app.freesheet

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

const val HOUR = 3_600_000L
const val AGENT = "Freesheet/0.12 (personal feed reader; Android)"
private const val FRESH_FOR = 15 * 60_000L
private const val KEEP_FOR = 72 * HOUR
private const val KEEP_SLOW_FOR = 240 * HOUR
private const val RARE_COUNTS_AS = 20 * HOUR
private const val PAGE_SIZE = 80

// What moves a story up Today. The Topics screen explains these to the reader.
const val FOLLOWED_HOURS = 6
const val PER_OUTLET_HOURS = 2
const val MOST_EXTRA_OUTLETS = 4

private fun ageOf(s: Story, now: Long) = (now - (s.time ?: (now - 24 * HOUR))).coerceAtLeast(0)

/**
 * The order of the front page: newest first, but each story already shown from an outlet
 * makes that outlet's next one count as [step] older (three hours, or a day on category pages), so no outlet can fill the page.
 * A story counts as newer by its [lift].
 * Stories last for [keep], but an outlet that publishes rarely keeps its newest for up to ten days.
 */
fun arrange(stories: List<Story>, now: Long, keep: Long = KEEP_FOR, step: Long = 3 * HOUR, lift: (Story) -> Long = { 0 }): List<Story> {
    fun realAge(s: Story) = ageOf(s, now)
    // A rare outlet's older story counts as 20 hours old, or busy outlets would push it off the end.
    fun age(s: Story) = realAge(s).let { if (it > keep) RARE_COUNTS_AS else it } - lift(s)
    val kept = stories.sortedBy(::realAge).groupBy { outletName(it.outlet) }.mapValues { (_, own) ->
        own.filter { realAge(it) <= keep }.ifEmpty { own.take(1).filter { realAge(it) <= KEEP_SLOW_FOR } }
            .map { it to age(it) }.sortedBy { it.second }
    }

    fun order(first: Story?): List<Story> {
        val queues = kept.mapValues { (_, own) -> ArrayDeque(own.filter { it.first !== first }) }
        val shown = HashMap<String, Int>()
        val page = ArrayList<Story>()
        fun add(name: String, s: Story) { shown.merge(name, 1, Int::plus); page += s }
        if (first != null) add(outletName(first.outlet), first)
        while (page.size < PAGE_SIZE) {
            // Two in a row is the most an outlet gets while any other still has a story.
            val last = page.takeLast(2).map { outletName(it.outlet) }
            val resting = last.firstOrNull()?.takeIf { last.size == 2 && last[1] == it }
            val waiting = queues.filterValues { it.isNotEmpty() }
            val (name, queue) = waiting.filterKeys { it != resting }.ifEmpty { waiting }.entries
                .minByOrNull { (name, q) -> q.first().second + step * (shown[name] ?: 0) } ?: break
            add(name, queue.removeFirst().first)
        }
        return page
    }

    val page = order(null)
    // The top story is the first of the leading five that has a picture. The rest is ordered again around it.
    val lead = page.take(5).firstOrNull { it.picture != null }
    return if (lead == null || lead === page[0]) page else order(lead)
}

/** How one outlet's feed is doing. */
data class Health(
    val lastGood: Long? = null,
    val problem: String? = null,
    val failures: Int = 0,
    val etag: String? = null,
    val modified: String? = null,
)

data class Desk(
    /** Everything recent the outlets sent. [page] is the part of it on the front page. */
    val stories: List<Story> = emptyList(),
    val health: Map<String, Health> = emptyMap(),
    val checked: Long? = null,
    val since: Long? = null,
    val loading: Boolean = false,
    val offline: Boolean = false,
    /** Which stories are about the same event: a group number for each link that has company. */
    val groups: Map<String, Int> = emptyMap(),
    /** Topics the reader follows, which come higher on the All page. */
    val following: Set<Topic> = emptySet(),
) {
    /** Each story once, with the categories of every feed it came in. */
    private val once: List<Story> by lazy {
        stories.groupBy { it.link }.values.map { same -> same.first().copy(topics = same.flatMap(::topicsOf).toSet()) }
    }
    /** Groups of reports to compare, earliest first. Counted from the stories left, so switching an outlet off can end one. */
    private val together: Map<Int, List<Story>> by lazy {
        once.filter { it.link in groups }.groupBy { groups.getValue(it.link) }.filterValues(::isCoverage)
            .mapValues { (_, own) -> own.sortedBy { it.time } }
    }

    /** All reports of the event [link] is about, or none if there is nothing to compare it with. */
    fun coverage(link: String): List<Story> = groups[link]?.let { together[it] }.orEmpty()

    /** One story stands for each group: the newest report on this page. */
    private fun joined(stories: List<Story>): List<Story> {
        val (grouped, single) = stories.partition { coverage(it.link).isNotEmpty() }
        return single + grouped.groupBy { groups.getValue(it.link) }.map { (g, own) ->
            reportsIn(own).ifEmpty { reportsIn(together.getValue(g)) }.maxBy { it.time ?: 0 }
        }
    }

    /** The topics that lift a story, counting every report it stands for. */
    fun followed(s: Story): List<Topic> = if (following.isEmpty()) emptyList() else
        (coverage(s.link).flatMap { it.topics } + s.topics).toSet().intersect(following).sorted()

    private fun lift(s: Story): Long {
        val others = (voicesIn(coverage(s.link)) - 1).coerceIn(0, MOST_EXTRA_OUTLETS)
        return HOUR * ((if (followed(s).isEmpty()) 0 else FOLLOWED_HOURS) + others * PER_OUTLET_HOURS)
    }

    val page: List<Story> by lazy { arrange(joined(once), checked ?: 0, lift = ::lift) }

    /** A category page. It reaches back ten days, because some categories have little that is free. */
    private val topicPages: Map<Topic, List<Story>> by lazy {
        Topic.entries.associateWith { t -> arrange(joined(once.filter { t in it.topics }), checked ?: 0, KEEP_SLOW_FOR, 24 * HOUR) }
    }

    fun page(topic: Topic?): List<Story> = if (topic == null) page else topicPages.getValue(topic)
}

sealed interface Reply {
    data class Fresh(val stories: List<Story>, val etag: String?, val modified: String?) : Reply
    data object Unchanged : Reply
    data class Failed(val reason: String, val noNetwork: Boolean) : Reply
}

fun readLimited(input: InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16_384)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        out.write(buffer, 0, n)
        if (out.size() > limit) throw IOException("Too large")
    }
}

fun fetchFeed(outlet: Outlet, health: Health): Reply {
    var connection: HttpURLConnection? = null
    return try {
        connection = (URL(outlet.feed).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 15_000
            useCaches = false
            setRequestProperty("User-Agent", AGENT)
            setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*;q=0.5")
            health.etag?.let { setRequestProperty("If-None-Match", it) }
            health.modified?.let { setRequestProperty("If-Modified-Since", it) }
        }
        when (val code = connection.responseCode) {
            304 -> Reply.Unchanged
            200 -> {
                var data = connection.inputStream.use { readLimited(it, 8_000_000) }
                if (data.size > 2 && data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()) {
                    data = GZIPInputStream(ByteArrayInputStream(data)).use { readLimited(it, 16_000_000) }
                }
                val stories = FeedParser.parse(data, outlet)
                if (stories.isEmpty()) Reply.Failed("The feed had no stories in it", false)
                else Reply.Fresh(stories, connection.getHeaderField("ETag"), connection.getHeaderField("Last-Modified"))
            }
            403, 429 -> Reply.Failed("The outlet refused the request ($code)", false)
            404, 410 -> Reply.Failed("The feed has moved or closed ($code)", false)
            else -> Reply.Failed("The outlet's server had a problem ($code)", false)
        }
    } catch (e: java.net.SocketTimeoutException) {
        Reply.Failed("The outlet took too long to answer", false)
    } catch (e: java.net.UnknownHostException) {
        Reply.Failed("Could not find the outlet's address", true)
    } catch (e: java.net.ConnectException) {
        Reply.Failed("Could not connect to the outlet", true)
    } catch (e: IOException) {
        Reply.Failed("The connection was interrupted", true)
    } catch (e: org.xml.sax.SAXException) {
        Reply.Failed("The feed could not be read", false)
    } finally {
        connection?.disconnect()
    }
}

/** Combines what the outlets answered with what was there before. Pure, so it can be tested. */
fun merge(before: Desk, replies: Map<String, Reply>, now: Long): Desk {
    // With no connection every outlet fails at once. That is the phone's problem, not theirs.
    val offline = replies.isNotEmpty() && replies.values.all { it is Reply.Failed && it.noNetwork }
    if (offline) return before.copy(loading = false, offline = true)
    val stories = before.stories.groupBy { it.outlet }.toMutableMap()
    val health = before.health.toMutableMap()
    for ((id, reply) in replies) {
        val old = health[id] ?: Health()
        health[id] = when (reply) {
            is Reply.Fresh -> {
                stories[id] = reply.stories
                Health(now, null, old.failures, reply.etag, reply.modified)
            }
            Reply.Unchanged -> old.copy(lastGood = now, problem = null)
            is Reply.Failed -> old.copy(problem = reply.reason, failures = old.failures + 1)
        }
    }
    val kept = stories.values.flatten().filter { ageOf(it, now) <= KEEP_SLOW_FOR }
    return Desk(kept, health, now, before.since ?: now, groups = findGroups(kept))
}

fun Story.toJson(): JSONObject = JSONObject().put("o", outlet).put("t", title).put("l", link).put("s", summary)
    .putOpt("p", picture).putOpt("w", time).putOpt("b", body.ifEmpty { null }).putOpt("a", author.ifEmpty { null })
    .putOpt("k", topics.takeIf { it.isNotEmpty() }?.let { k -> JSONArray(k.map(Topic::name)) })

fun storyFromJson(o: JSONObject) = Story(
    o.getString("o"), o.getString("t"), o.getString("l"), o.getString("s"), o.text("p"), o.number("w"),
    topicsFrom(o.optJSONArray("k")), o.text("b").orEmpty(), o.text("a").orEmpty(),
)

fun Desk.toJson(): String = JSONObject().apply {
    put("checked", checked); put("since", since)
    put("stories", JSONArray(stories.map { it.toJson().putOpt("g", groups[it.link]) }))
    put("health", JSONObject().also { all ->
        health.forEach { (id, h) ->
            all.put(id, JSONObject().putOpt("good", h.lastGood).putOpt("problem", h.problem).put("failures", h.failures)
                .putOpt("etag", h.etag).putOpt("modified", h.modified))
        }
    })
}.toString()

private fun JSONObject.text(key: String) = if (has(key)) getString(key) else null
private fun JSONObject.number(key: String) = if (has(key)) getLong(key) else null

fun topicsFrom(names: JSONArray?): Set<Topic> =
    if (names == null) emptySet() else List(names.length()) { names.getString(it) }.mapNotNull { n -> Topic.entries.find { it.name == n } }.toSet()

fun deskFromJson(json: String): Desk {
    val o = JSONObject(json)
    val list = o.getJSONArray("stories")
    val h = o.getJSONObject("health")
    val known = OUTLETS.map { it.id }.toSet()
    return Desk(
        stories = List(list.length()) { list.getJSONObject(it) }
            .map(::storyFromJson)
            .filter { it.outlet in known },
        health = h.keys().asSequence().filter { it in known }.associateWith {
            val x = h.getJSONObject(it)
            Health(x.number("good"), x.text("problem"), x.getInt("failures"), x.text("etag"), x.text("modified"))
        },
        checked = o.number("checked"),
        since = o.number("since"),
        groups = List(list.length()) { list.getJSONObject(it) }.filter { it.has("g") && it.getString("o") in known }.associate { it.getString("l") to it.getInt("g") },
    )
}

/** Holds the stories, keeps a copy on the phone and refreshes them. */
class NewsDesk(private val file: File, private val choices: StateFlow<Choices>, private val scope: CoroutineScope) {
    private val state = MutableStateFlow(Desk(loading = true))
    val desk: StateFlow<Desk> = state
    private val lock = Mutex()
    private var loaded = false
    private val refreshing = AtomicBoolean()

    /** Reads the copy on the phone, without asking the outlets for anything. */
    suspend fun load() = lock.withLock { read() }

    private fun read() {
        if (loaded) return
        val saved = runCatching { deskFromJson(file.readText()) }.getOrNull()
        if (saved != null) state.value = saved
        loaded = true
    }

    /**
     * Checks the feeds of the outlets that are on. Without [force] it does nothing if they were checked in the last
     * 15 minutes. With [added] it waits its turn, then checks only feeds that have been missed, such as those of an
     * outlet just switched on.
     */
    fun refresh(force: Boolean, added: Boolean = false): Job =
        scope.launch(Dispatchers.IO) {
            // A second check while one is running would only repeat it.
            if (!added && !refreshing.compareAndSet(false, true)) return@launch
            lock.lock()
            try {
                read()
                val before = state.value
                val now = System.currentTimeMillis()
                val on = OUTLETS.filter { choices.value.isOn(it.name) }
                val feeds = when {
                    added -> on.filter { o -> before.health[o.id]?.lastGood.let { it == null || now - it !in 0..FRESH_FOR } }
                    // Outlets that arrived with an update of the app need not wait for the next check.
                    !force && before.checked != null && now - before.checked in 0..FRESH_FOR -> on.filter { it.id !in before.health }
                    else -> on
                }
                if (feeds.isEmpty()) {
                    state.update { it.copy(loading = false) }
                    return@launch
                }
                state.update { it.copy(loading = true) }
                // An unchanged reply is only useful if the stories it refers to are still here.
                // Stories kept by a version of the app that did not read them in full must be sent again.
                val held = before.stories.filter { licenceOf(it.outlet) == null || it.body.isNotEmpty() }.map { it.outlet }.toSet()
                val replies = coroutineScope {
                    feeds.map { o ->
                        val h = (before.health[o.id] ?: Health()).let { if (o.id in held) it else it.copy(etag = null, modified = null) }
                        async { o.id to fetchFeed(o, h) }
                    }.awaitAll().toMap()
                }
                val after = merge(before, replies, System.currentTimeMillis())
                    .let { if (feeds.size < on.size && before.checked != null) it.copy(checked = before.checked) else it }
                state.value = after
                if (!after.offline) save(after)
            } catch (e: CancellationException) {
                throw e
            } finally {
                state.update { it.copy(loading = false) }
                lock.unlock()
                if (!added) refreshing.set(false)
            }
        }

    private fun save(desk: Desk) { replaceFile(file, desk.toJson()) }
}
