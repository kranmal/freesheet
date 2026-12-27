package app.freesheet

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** A story the user said asked them to pay. */
data class Report(val link: String, val outlet: String, val title: String, val time: Long)

/** What the user decided. Kept apart from the stories, which come and go. Outlets are named as in [PUBLISHERS]. */
data class Choices(
    val off: Set<String> = emptySet(),
    /** Newest first. */
    val reports: List<Report> = emptyList(),
    /** Which stories were opened at each outlet, as numbers made from their links, so this is no readable history. */
    val opened: Map<String, Set<Int>> = emptyMap(),
    val following: Set<Topic> = emptySet(),
    /** Words and phrases that hide a story, in the order they were added. */
    val hidden: List<String> = emptyList(),
) {
    val openedCount: Int get() = opened.values.sumOf { it.size }

    fun isOn(outlet: String) = outlet !in off
    fun isReported(link: String) = reports.any { it.link == link }
    fun wasOpened(s: Story) = s.link.hashCode() in opened[outletName(s.outlet)].orEmpty()

    fun turn(outlet: String, on: Boolean) = copy(off = if (on) off - outlet else off + outlet)

    fun follow(topic: Topic, on: Boolean) = copy(following = if (on) following + topic else following - topic)

    /** Ignores a word that is empty, too short to be safe, or already there. */
    fun hide(word: String): Choices {
        val w = word.trim().replace(Regex("\\s+"), " ").take(40)
        return if (!canHide(w) || hidden.any { plain(it) == plain(w) }) this else copy(hidden = hidden + w)
    }

    fun stopHiding(word: String) = copy(hidden = hidden - word)

    fun open(s: Story): Choices {
        val name = outletName(s.outlet)
        return copy(opened = opened + (name to opened[name].orEmpty() + s.link.hashCode()))
    }

    fun report(s: Story, now: Long) =
        if (isReported(s.link)) this else copy(reports = listOf(Report(s.link, outletName(s.outlet), s.title, now)) + reports)

    fun undo(link: String) = copy(reports = reports.filter { it.link != link })
}

/** One letter alone would hide far too much. */
fun canHide(word: String) = word.trim().length > 1 && word.any(Char::isLetterOrDigit)

private val MARKS = Regex("\\p{M}+")
private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").replace('\u2019', '\'').lowercase()

/** Tells whether a story uses one of the words. Whole words only, so "war" leaves "warm" alone, but plurals count. */
fun hider(words: List<String>): (Story) -> Boolean {
    if (words.isEmpty()) return { false }
    val any = Regex("(?<![\\p{L}\\p{N}])(" + words.joinToString("|") { Regex.escape(plain(it)) } + ")(e?s)?(?![\\p{L}\\p{N}])")
    return { any.containsMatchIn(plain(it.title + " \n " + it.summary)) }
}

/** The desk as the reader wants it: no outlets that are off, stories that asked for payment or hidden words. */
fun Desk.without(c: Choices): Desk {
    val reported = c.reports.map { it.link }.toSet()
    val hides = hider(c.hidden)
    return copy(stories = stories.filter { c.isOn(outletName(it.outlet)) && it.link !in reported && !hides(it) }, following = c.following)
}

fun Choices.toJson(): String = JSONObject()
    .put("off", JSONArray(off.toList()))
    .put("follow", JSONArray(following.map(Topic::name)))
    .put("hide", JSONArray(hidden))
    .put("reports", JSONArray(reports.map { JSONObject().put("l", it.link).put("o", it.outlet).put("t", it.title).put("w", it.time) }))
    .put("opened", JSONObject().also { all -> opened.forEach { (name, links) -> all.put(name, JSONArray(links.toList())) } })
    .toString()

fun choicesFromJson(json: String): Choices {
    val o = JSONObject(json)
    val off = o.getJSONArray("off")
    val reports = o.getJSONArray("reports")
    val opened = o.getJSONObject("opened")
    return Choices(
        off = List(off.length()) { off.getString(it) }.toSet(),
        reports = List(reports.length()) { reports.getJSONObject(it) }
            .map { Report(it.getString("l"), it.getString("o"), it.getString("t"), it.getLong("w")) },
        opened = opened.keys().asSequence().associateWith { name ->
            val links = opened.getJSONArray(name)
            List(links.length()) { links.getInt(it) }.toSet()
        },
        // Missing in files from before version 0.4.
        following = topicsFrom(o.optJSONArray("follow")),
        hidden = o.optJSONArray("hide")?.let { h -> List(h.length()) { h.getString(it) } }.orEmpty(),
    )
}

/** Holds something the reader decided and writes each change to the phone. The files are small, so they are read straight away. */
open class Store<T>(private val file: File, private val scope: CoroutineScope, empty: T, read: (String) -> T, private val write: (T) -> String) {
    private val held = MutableStateFlow(
        runCatching { read(file.readText()) }.getOrElse {
            // A file that cannot be read is set aside, not written over.
            if (file.length() > 0) file.renameTo(File(file.path + ".unreadable"))
            empty
        },
    )
    val state: StateFlow<T> = held
    private val writing = Mutex()

    fun change(how: (T) -> T) {
        held.update(how)
        scope.launch(Dispatchers.IO) { writing.withLock { replaceFile(file, write(held.value)) } }
    }
}

class ChoiceStore(file: File, scope: CoroutineScope) : Store<Choices>(file, scope, Choices(), ::choicesFromJson, Choices::toJson) {
    val choices: StateFlow<Choices> get() = state
}

/** Writes beside the file first, so a crash part way leaves the old one whole. */
fun replaceFile(file: File, text: String): Boolean = runCatching {
    val part = File(file.path + ".part")
    part.writeText(text)
    Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}.isSuccess
