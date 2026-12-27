package app.freesheet

import java.io.ByteArrayInputStream
import java.io.StringReader
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

const val HEADING = '\u0001'
const val BULLET = '\u0002'
const val QUOTE = '\u0003'

/** Reads RSS and Atom feeds into stories. Only https links are kept. */
object FeedParser {
    fun parse(data: ByteArray, outlet: Outlet): List<Story> {
        val handler = Handler(outlet)
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        factory.newSAXParser().parse(InputSource(ByteArrayInputStream(data)), handler)
        return handler.stories.distinctBy { it.link }
    }

    private const val MEDIA = "http://search.yahoo.com/mrss/"

    private class Handler(private val outlet: Outlet) : DefaultHandler() {
        val stories = mutableListOf<Story>()
        private val text = StringBuilder()
        private var depth = 0
        private var itemDepth = -1
        private var title = ""
        private var link = ""
        private var short = ""
        private var long = ""
        private var creator = ""
        private var published: Long? = null
        private var updated: Long? = null
        private val topics = mutableSetOf<Topic>()
        private var picture: String? = null
        private var pictureWidth = -1

        // Feeds have no need of outside files, so never fetch any.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String, name: String, qName: String, a: Attributes) {
            depth++
            if (itemDepth < 0) {
                if (name == "item" || name == "entry") {
                    itemDepth = depth
                    title = ""; link = ""; short = ""; long = ""; creator = ""
                    published = null; updated = null; topics.clear(); picture = null; pictureWidth = -1
                }
                return
            }
            if (depth == itemDepth + 1) text.clear()
            val url = a.getValue("url")
            when {
                name == "link" && a.getValue("href") != null ->
                    if (link.isEmpty() && (a.getValue("rel") ?: "alternate") == "alternate") link = a.getValue("href")
                name == "enclosure" && a.getValue("type").orEmpty().startsWith("image/") -> offer(url, 0)
                uri == MEDIA && name == "thumbnail" -> offer(url, a.getValue("width")?.toIntOrNull() ?: 0)
                uri == MEDIA && name == "content" && isPicture(a, url) -> offer(url, a.getValue("width")?.toIntOrNull() ?: 0)
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (itemDepth > 0 && depth > itemDepth) text.append(ch, start, length)
        }

        override fun endElement(uri: String, name: String, qName: String) {
            if (itemDepth > 0 && depth == itemDepth + 1 && uri != MEDIA) {
                val value = text.toString().trim()
                when (name) {
                    "title" -> title = value
                    "link" -> if (link.isEmpty()) link = value
                    "description", "summary" -> short = value
                    "encoded", "content" -> long = value
                    "creator" -> creator = value
                    "pubDate", "published", "date" -> published = published ?: parseTime(value)
                    "category" -> outlet.labels[value]?.let { topics += it }
                    "updated" -> updated = parseTime(value)
                }
            } else if (depth == itemDepth) {
                finish()
                itemDepth = -1
            }
            depth--
        }

        private fun offer(url: String?, width: Int) {
            if (url != null && url.startsWith("https://") && width > pictureWidth) {
                picture = url
                pictureWidth = width
            }
        }

        private fun isPicture(a: Attributes, url: String?): Boolean {
            val type = a.getValue("type").orEmpty()
            return a.getValue("medium") == "image" || type.startsWith("image/") ||
                type.isEmpty() && a.getValue("medium") == null && url != null && PICTURE_NAME.containsMatchIn(url)
        }

        private fun finish() {
            val address = tidyLink(link) ?: return
            val headline = plainText(title)
            if (headline.isEmpty() || PAID_FOR.containsMatchIn(headline) || SIGN_UP.containsMatchIn(headline) || outlet.skip?.containsMatchIn(address) == true) return
            val body = if (plainText(short).length >= 20) short else long
            val image = picture ?: pictureIn(short + long)
            val full = if (outlet.licence != null) fullText(long) else ""
            stories += Story(
                outlet = outlet.id,
                title = headline,
                link = address,
                // NASA's picture of the day arrives with the page's menu in place of a summary.
                summary = if (outlet.summary && !short.startsWith("APOD Science")) summarise(body) else "",
                picture = if (outlet.pictures) image else null,
                time = published ?: updated,
                topics = topics.toSet(),
                body = full,
                author = if (full.isEmpty()) "" else creditsIn(long).ifEmpty { plainText(creator).let { if (it.isEmpty()) "" else "Written by $it" } },
            )
        }
    }

    /** The first real picture in the text. Some feeds hide a one-dot image there that only counts readers. */
    private fun pictureIn(html: String): String? = IMG.findAll(html)
        .filterNot { ONE_DOT.containsMatchIn(it.value) }
        .map { decodeEntities(it.groupValues[1]) }
        .firstOrNull { it.startsWith("https://") && !COUNTER.containsMatchIn(it) }

    private val ONE_DOT = Regex("""\b(width|height)=["']?[01]["'\s/>]""", RegexOption.IGNORE_CASE)
    private val COUNTER = Regex("""/tracking/|[-_/.]pixel\b""", RegexOption.IGNORE_CASE)
    private val PICTURE_NAME = Regex("""\.(jpe?g|png|webp|avif)(\?|$)""", RegexOption.IGNORE_CASE)
    private val IMG = Regex("""<img\b[^>]*?\bsrc=["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val HIDDEN = Regex("""<(script|style|figure|figcaption)\b.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TAG = Regex("<[^>]*>")
    private val SPACE = Regex("""[\s\u00A0]+""")
    private val ENTITY = Regex("""&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});""")
    private val SIGN_OFF = Regex("""\s*(The post .{0,300} (appeared first|first appeared) on .*|Continue reading\W*|Read more\W*|\[(…|\.\.\.)])$""")
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "ndash" to "–", "mdash" to "—",
        "hellip" to "…", "pound" to "£", "euro" to "€", "eacute" to "é", "egrave" to "è", "copy" to "©",
    )

    fun decodeEntities(s: String): String = ENTITY.replace(s) { m ->
        val e = m.groupValues[1]
        val code = when {
            e.startsWith("#x") -> e.drop(2).toInt(16)
            e.startsWith("#") -> e.drop(1).toInt()
            else -> return@replace NAMED[e] ?: m.value
        }
        if (Character.isValidCodePoint(code) && code > 0) String(Character.toChars(code)) else ""
    }

    /** Text without tags. Decoded twice because some feeds escape their entities twice. */
    fun plainText(html: String): String {
        val bare = TAG.replace(HIDDEN.replace(html, " "), " ")
        return SPACE.replace(decodeEntities(decodeEntities(bare)), " ").trim()
    }

    private val EMBED = Regex("""<(iframe|svg|button|noscript)\b.*?</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    /** A box that offers an audio version, which openDemocracy puts before the story. */
    private val AUDIO = Regex("""<!--kg-card-begin: html-->(?:(?!<!--kg-card-end).)*?data-audio-gate.*?<!--kg-card-end: html-->""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ASIDE = Regex("""<p\b[^>]*class=["'][^"']*(wp-caption-text|originally-published)[^>]*>.*?</p>""", RegexOption.IGNORE_CASE)
    private val QUOTED = Regex("""<blockquote\b[^>]*>(.*?)</blockquote>""", RegexOption.IGNORE_CASE)
    private val NEW_LINE = Regex("""<p\b[^>]*>|<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val BLOCK_END = Regex("""</?(p|div|ul|ol|li|h[1-6]|tr|hr|blockquote)\b[^>]*>|<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val HEAD = Regex("""<h[1-6]\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ITEM = Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val CREDIT = Regex("""<div class=["']text-credits-section["']>(.*?)</div>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    /** Some stories are lent by a partner. The licence may not cover those, so they are not shown in full. */
    private val LENT = Regex("""\b(re)?(published|printed|posted|produced)\b[^.\n]{0,160}\b(permission|partnership|agreement)\b|\bco-published (with|by)\b|all rights reserved""", RegexOption.IGNORE_CASE)

    private fun creditsIn(html: String) = CREDIT.findAll(html).map { plainText(it.groupValues[1]).replace(" ,", ",") }.filter { it.isNotEmpty() }.joinToString(". ")

    /**
     * Every word of a story, one paragraph to a line. A line that is not plain text starts with [HEADING], [BULLET]
     * or [QUOTE]. Empty if the feed has only part of the story or the story is on loan from elsewhere.
     */
    fun fullText(html: String): String {
        val whole = SPACE.replace(html.substringBefore("<div class='gv-rss-footer'>"), " ")
        val words = ASIDE.replace(EMBED.replace(HIDDEN.replace(AUDIO.replace(whole, " "), " "), " "), " ")
        val quoted = QUOTED.replace(words) { m -> "\n$QUOTE" + NEW_LINE.replace(m.groupValues[1], "\n$QUOTE") + "\n" }
        val marked = BLOCK_END.replace(ITEM.replace(HEAD.replace(quoted, "\n$HEADING"), "\n$BULLET"), "\n")
        val lines = TAG.replace(marked, "").split('\n').mapNotNull { line ->
            val mark = line.trimStart().take(1).filter { it == HEADING || it == BULLET || it == QUOTE }
            val text = SPACE.replace(decodeEntities(line.filter { it != HEADING && it != BULLET && it != QUOTE }), " ").trim()
            if (text.isEmpty()) null else mark + text
        }
        val text = lines.joinToString("\n")
        return if (text.length < 1000 || LENT.containsMatchIn(text)) "" else text
    }

    fun summarise(html: String, limit: Int = 260): String {
        val text = SIGN_OFF.replace(plainText(html), "").trim()
        if (text.length <= limit) return text
        val cut = text.lastIndexOf(' ', limit).takeIf { it > limit / 2 } ?: limit
        return text.take(cut).trimEnd(' ', ',', ';', ':', '–', '-', '.') + "…"
    }

    /** Adverts sent as stories. "State-sponsored hackers" is news, so the word alone is not enough. */
    private val PAID_FOR = Regex("""\bsponsored\s*:|^\W*(sponsored|press release|partner content|advertorial)\b""", RegexOption.IGNORE_CASE)

    /** Requests to join the outlet's own mailing list. "Thousands sign up for army" and a published newsletter are news. */
    private val SIGN_UP = Regex("""\b(sign[- ]up|subscribe) (for|to) (our\b|[^.:]{0,30}\bnewsletters?\b)""", RegexOption.IGNORE_CASE)

    /** The address without tracking labels, or null if it is not a secure web address. */
    fun tidyLink(raw: String): String? {
        val link = raw.trim().let { if (it.startsWith("http://")) "https://" + it.drop(7) else it }
        if (!link.startsWith("https://") || link.any { it.isWhitespace() }) return null
        val base = link.substringBefore('#')
        val kept = base.substringAfter('?', "").split('&')
            .filter { it.isNotEmpty() && !it.startsWith("utm_") }
        return base.substringBefore('?') + if (kept.isEmpty()) "" else kept.joinToString("&", "?")
    }

    private val MAIL_TIME = DateTimeFormatter.ofPattern("d MMM [yyyy][yy] HH:mm[:ss] Z", Locale.ENGLISH)
    private val ZONES = mapOf(
        "GMT" to "+0000", "UTC" to "+0000", "UT" to "+0000", "Z" to "+0000", "EST" to "-0500", "EDT" to "-0400",
        "CST" to "-0600", "CDT" to "-0500", "PST" to "-0800", "PDT" to "-0700", "BST" to "+0100",
    )

    fun parseTime(raw: String): Long? {
        val s = raw.trim()
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        val words = s.substringAfter(", ").split(SPACE).toMutableList()
        words[words.lastIndex] = ZONES[words.last()] ?: words.last().replace(":", "")
        return runCatching { OffsetDateTime.parse(words.joinToString(" "), MAIL_TIME).toInstant().toEpochMilli() }.getOrNull()
    }
}
