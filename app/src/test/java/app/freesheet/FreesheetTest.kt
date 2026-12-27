package app.freesheet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class FreesheetTest {
    private val plain = Outlet("a", "A", "https://a.example/feed")
    private val now = 1_800_000_000_000L
    private fun story(outlet: String, hours: Int, n: Int = 0, picture: String? = null) =
        Story(outlet, "$outlet $hours $n", "https://$outlet.example/$hours/$n", "", picture, now - hours * HOUR)

    private val rss = """<?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/">
        <channel><title>Channel</title><link>https://a.example</link>
        <item><title>Tom &amp;amp; Jerry&#8217;s day</title><link>http://a.example/1?utm_source=rss&amp;id=7#top</link>
        <pubDate>Sun, 27 Dec 2026 09:30:00 GMT</pubDate>
        <description><![CDATA[<p>Two animals went out for the day &amp; came home.</p><p>The post Tom appeared first on A.</p>]]></description>
        <media:content url="https://a.example/small.jpg" medium="image" width="100"><media:title>Not the title</media:title></media:content>
        <media:content url="https://a.example/big.jpg" medium="image" width="900"/></item>
        <item><title>Bad link</title><link>javascript:alert(1)</link></item>
        <item><title>From the body</title><link>https://a.example/2</link><pubDate>Sat, 26 Dec 2026 20:30:00 EST</pubDate>
        <content:encoded><![CDATA[<figure><img src="https://a.example/in.png"/><figcaption>Caption</figcaption></figure><p>Words from the story itself, long enough.</p>]]></content:encoded></item>
        </channel></rss>"""

    @Test fun readsRss() {
        val s = FeedParser.parse(rss.toByteArray(), plain)
        assertEquals(2, s.size)
        assertEquals("Tom & Jerry’s day", s[0].title)
        assertEquals("https://a.example/1?id=7", s[0].link)
        assertEquals("Two animals went out for the day & came home.", s[0].summary)
        assertEquals("https://a.example/big.jpg", s[0].picture)
        assertEquals(1_798_363_800_000L, s[0].time)
        assertEquals("Words from the story itself, long enough.", s[1].summary)
        assertEquals("https://a.example/in.png", s[1].picture)
        assertEquals(1_798_335_000_000L, s[1].time)
    }

    @Test fun readsAtom() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><title type="html">One &lt;em&gt;two&lt;/em&gt;</title>
            <link rel="self" href="https://a.example/self"/><link rel="alternate" href="https://a.example/x"/>
            <updated>2026-12-27T10:00:00Z</updated><published>2026-12-27T09:30:00+00:00</published><summary>Short but useful summary.</summary></entry></feed>"""
        val s = FeedParser.parse(atom.toByteArray(), plain).single()
        assertEquals("One two", s.title)
        assertEquals("https://a.example/x", s.link)
        assertEquals(1_798_363_800_000L, s.time)
    }

    @Test fun respectsWhatAnOutletAllows() {
        val s = FeedParser.parse(rss.toByteArray(), plain.copy(pictures = false, summary = false))[0]
        assertNull(s.picture)
        assertEquals("", s.summary)
    }

    @Test fun neverReadsOutsideFiles() {
        val evil = """<!DOCTYPE r [<!ENTITY x SYSTEM "file:///C:/Windows/win.ini">]><rss><channel><item><title>T &x;</title><link>https://a.example/1</link></item></channel></rss>"""
        val titles = runCatching { FeedParser.parse(evil.toByteArray(), plain).map { it.title } }.getOrDefault(emptyList())
        assertTrue(titles.all { it == "T" })
    }

    @Test fun readsTwoDigitYears() =
        assertEquals(FeedParser.parseTime("Sun, 27 Dec 2026 09:39:51 GMT"), FeedParser.parseTime("Sun, 27 Dec 26 09:39:51 +0000")!!)

    @Test fun shortensLongText() {
        val s = FeedParser.summarise("word ".repeat(200))
        assertTrue(s.length <= 261 && s.endsWith("word…"))
    }

    @Test fun oneOutletCannotFillThePage() {
        val busy = List(30) { story("busy", 0, it) }
        val page = arrange(busy + story("slow", 5), now)
        assertTrue(page.indexOfFirst { it.outlet == "slow" } <= 2)
    }

    @Test fun nobodyGetsThreeInARowWhileOthersWait() {
        val page = arrange(List(20) { story("busy", 0, it) } + List(6) { story("slow", 34 + it, it, "https://slow.example/p.jpg") }, now)
        val names = page.map { it.outlet }
        assertEquals("slow", names[0])
        assertEquals(26, page.toSet().size)
        val untilSlowRunsOut = names.take(names.lastIndexOf("slow") + 1)
        assertTrue(untilSlowRunsOut.windowed(3).none { it.toSet().size == 1 })
    }

    @Test fun categoryPagesRotateOutlets() {
        fun s(feed: String, hours: Int, n: Int) = Story(feed, "$feed $n", "https://x.example/$feed/$n", "", null, now - hours * HOUR)
        val sent = List(40) { s("nationcymru", it, it) } + List(19) { s("govuk", 34 + it, it) } + List(10) { s("fullfact", 88 + it, it) }
        val top = merge(Desk(), sent.groupBy { it.outlet }.mapValues { Reply.Fresh(it.value, null, null) }, now).page(Topic.UK).take(12)
        assertEquals("nationcymru", top[0].outlet)
        assertTrue(top.count { it.outlet == "nationcymru" } <= 6)
        assertEquals(3, top.map { it.outlet }.toSet().size)
    }

    @Test fun dropsOldStoriesAndLeadsWithAPicture() {
        val page = arrange(listOf(story("a", 1), story("b", 2, picture = "https://b.example/p.jpg"), story("a", 100)), now)
        assertEquals(listOf("b", "a"), page.map { it.outlet })
    }

    @Test fun rareOutletKeepsItsNewestStory() {
        val page = arrange(listOf(story("a", 1), story("rare", 200), story("rare", 220), story("gone", 300)), now)
        assertEquals(listOf("a 1 0", "rare 200 0"), page.map { it.title })
    }

    @Test fun busyOutletsDoNotPushOutARareOne() {
        val busy = (1..8).flatMap { o -> List(50) { story("busy$o", it / 5, it) } }
        val desk = merge(Desk(), (busy + story("rare", 213)).groupBy { it.outlet }.mapValues { Reply.Fresh(it.value, "e", null) }, now)
        assertEquals(80, desk.page.size)
        assertTrue(desk.page.any { it.outlet == "rare" })
        // An outlet that answers "unchanged" keeps every story, not only those that fitted on the page.
        assertEquals(401, merge(desk, mapOf("busy1" to Reply.Unchanged), now + HOUR).stories.size)
    }

    @Test fun failureKeepsOldStoriesAndIsCounted() {
        val first = merge(Desk(), mapOf("a" to Reply.Fresh(listOf(story("a", 1)), "e", null), "b" to Reply.Fresh(listOf(story("b", 1)), null, null)), now)
        val next = merge(first, mapOf("a" to Reply.Failed("Refused", false), "b" to Reply.Unchanged), now + HOUR)
        assertEquals(2, next.stories.size)
        assertEquals(1, next.health.getValue("a").failures)
        assertEquals(now, next.health.getValue("a").lastGood)
        assertEquals(now + HOUR, next.health.getValue("b").lastGood)
    }

    @Test fun noConnectionIsNotTheOutletsFault() {
        val first = merge(Desk(), mapOf("a" to Reply.Fresh(listOf(story("a", 1)), null, null)), now)
        val next = merge(first, mapOf("a" to Reply.Failed("x", true)), now + HOUR)
        assertTrue(next.offline)
        assertEquals(0, next.health.getValue("a").failures)
        assertEquals(now, next.checked)
    }

    @Test fun sortsStoriesIntoCategories() {
        fun s(feed: String, link: String, title: String = "Title", hours: Int = 1) = Story(feed, title, link, "", null, now - hours * HOUR)
        val sent = listOf(s("npr", "x"), s("npr-sport", "x"), s("engadget", "b", "Bitcoin falls"), s("moneysavingexpert", "m", hours = 200), s("moneysavingexpert", "n", hours = 210))
        val desk = merge(Desk(), sent.groupBy { it.outlet }.mapValues { Reply.Fresh(it.value, null, null) }, now)
        assertEquals(1, desk.page.count { it.link == "x" })
        assertEquals(listOf("x"), desk.page(Topic.SPORT).map { it.link })
        assertEquals(listOf("x"), desk.page(Topic.WORLD).map { it.link })
        assertEquals(listOf("b"), desk.page(Topic.CRYPTO).map { it.link })
        assertEquals(2, desk.page(Topic.MONEY).size)
        // How-to has no feed of its own; its stories are found by their headlines.
        assertEquals(listOf(Topic.HOW_TO), Topic.entries.filter { t -> OUTLETS.none { t in it.topics } })
        assertEquals(OUTLETS.size, OUTLETS.map { it.id }.toSet().size)
    }

    @Test fun survivesSaving() {
        val id = OUTLETS[0].id
        val d = merge(Desk(), mapOf(id to Reply.Fresh(listOf(story(id, 1), Story(id, "No date", "https://x.example/", "s", null, null)), "tag", null)), now)
        assertEquals(d, deskFromJson(d.toJson()))
    }

    @Test fun usesAFeedsOwnLabels() {
        val pollar = OUTLETS.first { it.id == "pollar" }
        val feed = """<rss><channel><item><title>Kick off</title><link>https://p.example/1</link><category>Culture &amp; Sport</category><category>Sport</category></item>
            <item><title>Chips</title><link>https://p.example/2</link><category>AI &amp; Tech</category></item></channel></rss>"""
        val sent = FeedParser.parse(feed.toByteArray(), pollar)
        val desk = deskFromJson(merge(Desk(), mapOf("pollar" to Reply.Fresh(sent, null, null)), now).toJson())
        assertEquals(listOf("Kick off"), desk.page(Topic.SPORT).map { it.title })
        assertEquals(listOf("Chips"), desk.page(Topic.TECH).map { it.title })
        assertEquals(2, desk.page.size)
    }

    @Test fun ignoresImagesThatOnlyCountReaders() {
        fun picture(body: String) = FeedParser.parse("<rss><channel><item><title>T</title><link>https://a.example/1</link><description><![CDATA[$body]]></description></item></channel></rss>".toByteArray(), plain).single().picture
        val counter = "<img src='https://a.example/images/tracking/rss-pixel.png?story=1' />"
        assertNull(picture(counter))
        assertNull(picture("<img src='https://a.example/c.gif' width='1' height='1'/>"))
        assertEquals("https://a.example/real.jpg", picture(counter + "<img width='1200' src='https://a.example/real.jpg'>"))
    }

    @Test fun findsMetalsNewsInOtherFeeds() {
        fun metals(title: String) = Topic.METALS in topicsOf(about("rnz", title))
        assertTrue(listOf("Gold price nears record", "Silver miners rally", "Copper tariffs loom", "The price of gold explained", "China curbs rare earths").all(::metals))
        assertFalse(listOf("Gold medal for Team GB", "Silver wedding for the royals", "Lithium-ion battery fire", "Platinum jubilee").any(::metals))
    }

    @Test fun findsStockMarketAndIndiaNewsInOtherFeeds() {
        fun topics(title: String) = topicsOf(about("rnz", title))
        assertTrue(listOf("FTSE 100 hits record", "European stocks rise", "Nvidia shares jump nearly 12%", "Sensex slips", "Nifty 2027 outlook", "What the stock market did").all { Topic.STOCKS in topics(it) })
        assertFalse(listOf("Cod stocks collapse", "Shop stocks up for winter", "Your Roku got some nifty new features", "Singer shares photo of baby", "Family shares grief").any { Topic.STOCKS in topics(it) })
        assertEquals(setOf(Topic.MONEY), topicsOf(about("moneytothemasses", "Best Junior stocks and shares ISA (JISA)")))
        assertEquals(setOf(Topic.CRYPTO), topicsOf(about("theblock", "Bitcoin slides as tokenized stocks grow")))
        assertEquals(setOf(Topic.METALS), topicsOf(about("investingnews", "Top 5 ASX Gold Stocks in 2026")))
        assertEquals(setOf(Topic.METALS), topicsOf(about("euronews-markets", "Will the precious metals bull market return?")))
        assertTrue(listOf("India beat Sri Lanka", "Modi visits Paris", "EU and India's trade deal").all { Topic.INDIA in topics(it) })
        assertFalse(listOf("Indiana votes", "Indian Wells final", "Modified crops").any { Topic.INDIA in topics(it) })
    }

    /** The home screen refuses a widget that uses any other kind of view, and shows an error in its place. */
    @Test fun widgetUsesOnlyViewsTheHomeScreenAllows() {
        for (f in listOf("widget", "widget_row", "widget_sample")) {
            val used = Regex("<([A-Za-z.]+)").findAll(java.io.File("src/main/res/layout/$f.xml").readText()).map { it.groupValues[1] }.toSet()
            assertEquals(f, emptySet<String>(), used - setOf("LinearLayout", "FrameLayout", "RelativeLayout", "TextView", "ImageView"))
        }
    }

    @Test fun dropsAdvertsAndSignUpPages() {
        val items = listOf("Symposium Sponsored: A chief talks" to "a", "Press release: We launch" to "b", "State-sponsored hackers hit bank" to "c", "Gold report" to "free-report-online/gold")
            .joinToString("") { (t, l) -> "<item><title>$t</title><link>https://a.example/$l</link></item>" }
        val kept = FeedParser.parse("<rss><channel>$items</channel></rss>".toByteArray(), plain.copy(skip = Regex("/free-report")))
        assertEquals(listOf("State-sponsored hackers hit bank"), kept.map { it.title })
    }

    @Test fun dropsNewsletterSignUps() {
        fun kept(title: String) = FeedParser.parse("<rss><channel><item><title>$title</title><link>https://a.example/1</link></item></channel></rss>".toByteArray(), plain).isNotEmpty()
        assertFalse(listOf("Get stronger in 2027. Sign up for our 5-day Guide to Building Strength", "Subscribe to the Morning newsletter").any(::kept))
        assertTrue(listOf("Forensic Science Regulator newsletter: number 8", "Thousands sign up for army reserve", "Why people subscribe to streaming").all(::kept))
    }

    @Test fun keepsBbcLinksUnchanged() =
        assertEquals("https://www.bbc.co.uk/news/a?at_medium=RSS&at_campaign=rss", FeedParser.tidyLink("https://www.bbc.co.uk/news/a?at_medium=RSS&at_campaign=rss"))

    private fun two(): Pair<Desk, List<Story>> {
        val sent = listOf(
            Story("npr", "One", "https://x.example/1", "", null, now), Story("npr-sport", "Two", "https://x.example/2", "", null, now),
            Story("rnz", "Three", "https://x.example/3", "", null, now),
        )
        return merge(Desk(), sent.groupBy { it.outlet }.mapValues { Reply.Fresh(it.value, null, null) }, now) to sent
    }

    @Test fun switchingOffHidesEveryFeedOfAnOutlet() {
        val (desk, _) = two()
        val off = Choices().turn("NPR", false)
        assertEquals(listOf("Three"), desk.without(off).page.map { it.title })
        assertEquals(0, desk.without(off).page(Topic.SPORT).size)
        assertEquals(3, desk.without(off.turn("NPR", true)).page.size)
    }

    @Test fun reportedStoryIsHiddenUntilUndone() {
        val (desk, sent) = two()
        val c = Choices().open(sent[0]).open(sent[0]).open(sent[2]).report(sent[0], now).report(sent[0], now)
        assertEquals(2, c.openedCount)
        assertEquals(1, c.reports.size)
        assertTrue(c.wasOpened(sent[0]) && !c.wasOpened(sent[1]))
        assertEquals(setOf("Two", "Three"), desk.without(c).page.map { it.title }.toSet())
        assertEquals(3, desk.without(c.undo(sent[0].link)).page.size)
    }

    @Test fun choicesSurviveSavingAndRestart() {
        val c = Choices().open(two().second[0]).report(two().second[0], now).turn("RNZ", false).follow(Topic.SCIENCE, true).hide("royal family")
        assertEquals(setOf("NPR"), choicesFromJson("""{"off":["NPR"],"reports":[],"opened":{}}""").off)
        assertEquals(c, choicesFromJson(c.toJson()))
        val file = java.io.File.createTempFile("choices", ".json")
        try {
            val first = ChoiceStore(file, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
            assertEquals(Choices(), first.choices.value)
            first.change { c }
            val end = System.currentTimeMillis() + 3000
            while (file.length() == 0L && System.currentTimeMillis() < end) Thread.sleep(20)
            assertEquals(c, ChoiceStore(file, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)).choices.value)
        } finally { file.delete() }
    }

    private fun about(feed: String, title: String, hours: Int = 1, summary: String = "") = Story(feed, title, "https://$feed.example/${title.hashCode()}", summary, null, now - hours * HOUR)
    private val filler = listOf("Swifts nest further north", "Bank holds interest rate", "New museum opens in Leeds", "Rover finds clay on Mars", "Phone maker recalls chargers", "Farmers face dry spring", "Orchestra names conductor", "Rail fares frozen again")
        .mapIndexed { i, t -> about("grist", t, 5 + i) }
    private fun deskOf(vararg s: Story) = merge(Desk(), (s.toList() + filler).groupBy { it.outlet }.mapValues { Reply.Fresh(it.value, null, null) }, now)
    private val quake = arrayOf(
        about("bbc-world", "Earthquake kills dozens in northern Chile", 6), about("france24", "Chile earthquake: dozens killed in the north", 4),
        about("npr", "Dozens killed as earthquake strikes northern Chile", 2), about("pollar", "Northern Chile earthquake leaves dozens killed", 1),
    )

    @Test fun joinsReportsOfOneEvent() {
        val desk = deskOf(*quake, about("rnz", "Chile wins football final in Santiago", 3))
        val card = desk.page.single { desk.coverage(it.link).isNotEmpty() }
        // The newest report stands for the group, not the AI rewrite, and the rest are not repeated on the page.
        assertEquals("npr", card.outlet)
        assertEquals(filler.size + 2, desk.page.size)
        assertEquals(listOf("bbc-world", "france24", "npr", "pollar"), desk.coverage(card.link).map { it.outlet })
        assertEquals(3, reportsIn(desk.coverage(card.link)).size)
        assertEquals(1, desk.page(Topic.WORLD).count { desk.coverage(it.link).isNotEmpty() })
        assertEquals(desk, deskFromJson(desk.toJson()))
    }

    @Test fun comparesOnlySeparateOrganisations() {
        val (bbc, france, npr, pollar) = quake
        assertEquals(2, deskOf(bbc, npr).coverage(npr.link).size)
        assertEquals(0, deskOf(npr, pollar).coverage(npr.link).size)
        assertEquals(0, deskOf(bbc, npr.copy(outlet = "bbc-sport")).coverage(npr.link).size)
        assertEquals(0, deskOf(bbc.copy(time = now - 60 * HOUR), npr).coverage(npr.link).size)
        // Switching outlets off ends the group and leaves the last story on its own.
        val alone = deskOf(bbc, france).without(Choices().turn("BBC News", false))
        assertEquals(0, alone.coverage(france.link).size)
        assertTrue(alone.page.any { it.link == france.link })
    }

    @Test fun followingAndCoverageMoveStoriesUpAsPromised() {
        val plainDesk = deskOf(about("rnz", "Kiwi wins race", 1), about("nasa", "Telescope sees star", 6), about("engadget", "Laptop review", 9))
        fun order(d: Desk) = d.page.map { it.outlet }.filter { it != "grist" }
        assertEquals(listOf("rnz", "nasa", "engadget"), order(plainDesk))
        val science = plainDesk.without(Choices().follow(Topic.SCIENCE, true))
        assertEquals("nasa", order(science)[0])
        assertEquals(listOf(Topic.SCIENCE), science.followed(science.page.first { it.outlet == "nasa" }))
        // Nine hours old less six is still older than one hour.
        assertEquals("rnz", order(plainDesk.without(Choices().follow(Topic.TECH, true)))[0])
        // Three organisations: 3 hours old, less 4 for the two extra, beats a lone story of 2 hours.
        val event = deskOf(quake[0], quake[1], quake[2].copy(time = now - 3 * HOUR), about("rnz", "Kiwi wins race", 2))
        assertEquals("npr", order(event)[0])
    }

    @Test fun hidesWholeWordsAndPlurals() {
        fun hides(word: String, title: String, summary: String = "") = hider(Choices().hide(word).hidden)(about("rnz", title, 1, summary))
        assertTrue(hides("celebrity", "Celebrity chef quits") && hides("quiz", "x", "Our big quizes") && hides("Transfer  rumour", "All the transfer rumours"))
        assertTrue(hides("Beyonce", "Beyonc\u00e9 tours") && hides("king's", "The King\u2019s speech") && hides("C++", "Learn C++ today"))
        assertFalse(hides("war", "A warm day for software") || hides("a", "A day") || hides("  ", "A day"))
        assertEquals(listOf("War"), Choices().hide("War").hide("war ").hidden)
        assertEquals(emptyList<String>(), Choices().hide("War").stopHiding("War").hidden)
        assertEquals(filler.size, deskOf(*quake).without(Choices().hide("earthquake")).page.size)
    }

    private val licensed = plain.copy(licence = Licence("CC", "https://c.example"))
    private fun full(html: String, outlet: Outlet = licensed) = FeedParser.parse(
        "<rss xmlns:content=\"http://purl.org/rss/1.0/modules/content/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><channel><item><title>T</title><link>https://a.example/1</link><dc:creator>Guest</dc:creator><content:encoded><![CDATA[$html]]></content:encoded></item></channel></rss>".toByteArray(), outlet,
    ).single()
    private val padding = "<p>" + "Plain words. ".repeat(90) + "</p>"

    @Test fun readsLicensedStoriesInFull() {
        val s = full(
            "<p class='originally-published'><small>Originally published on X</small></p><div class=\"wp-caption\"><img src=\"https://a.example/i.jpg\"/><p class=\"wp-caption-text\">A caption</p></div>" +
                "<p>One <a href='x'>lin</a>ked\nword &amp; more.</p><h3>Part two</h3>Loose words<ul><li>First</li><li>Second</li></ul><blockquote><p>Said this.</p><p>And that.</p></blockquote>$padding" +
                "<div class='gv-rss-footer'><div class='text-credits-section'><span>Written by</span> <a href='y'>Ada</a></div><div class='text-credits-section'><span>Translated by</span> <a>Bo</a></div></div>",
        )
        assertEquals(listOf("One linked word & more.", "${HEADING}Part two", "Loose words", "${BULLET}First", "${BULLET}Second", "${QUOTE}Said this.", "${QUOTE}And that."), s.body.split('\n').dropLast(1))
        assertEquals("Written by Ada. Translated by Bo", s.author)
        assertEquals("Written by Guest", full(padding).author)
        assertEquals(s, storyFromJson(s.toJson()))
    }

    @Test fun showsNoFullTextWithoutALicence() {
        assertEquals("", full(padding, plain).body)
        assertEquals("", full("<p>Only the start.</p>").body)
        assertEquals("", full("<p>This article was republished on Global Voices with permission.</p>$padding").body)
        assertEquals("", full("<p>An edited version is republished here under a content partnership.</p>$padding").body)
        assertEquals("", full("<p>This piece is co-published with another site.</p>$padding").body)
        assertEquals("Hello.", full("<!--kg-card-begin: html--><div data-audio-gate>Listen <p>now</p></div><!--kg-card-end: html--><p>Hello.</p>$padding").body.lines()[0])
        assertEquals(setOf("Global Voices", "openDemocracy"), OUTLETS.filter { it.licence != null }.map { it.name }.toSet())
    }

    private val london = java.time.ZoneId.of("Europe/London")
    private fun at(time: String) = java.time.LocalDateTime.parse(time).atZone(london).toInstant().toEpochMilli()

    @Test fun editionHasTwelveNewStories() {
        val morning = at("2027-01-15T07:30:00")
        val sent = (1..40).map { Story("grist", "Story $it", "https://g.example/$it", "", null, morning - it * HOUR / 4) }
        val desk = Desk(sent, checked = morning)
        val opened = Choices().open(sent[1])
        val first = makeEdition(desk, opened, null, morning, london)!!
        assertEquals(12, first.stories.size)
        assertFalse(sent[1] in first.stories)
        val second = makeEdition(desk, opened, first, morning, london)!!
        assertEquals(emptySet<Story>(), first.stories.intersect(second.stories.toSet()))
        assertNull(makeEdition(desk.copy(checked = morning - 2 * HOUR), opened, null, morning, london))
        assertNull(makeEdition(Desk(checked = morning), opened, null, morning, london))
    }

    @Test fun editionLeavesOutHowToGuides() {
        val guides = listOf(
            "How to wall mount a TV without any wires showing", "Keep getting emails after you've unsubscribed? Here's what to do",
            "Here\u2019s how to avoid the costs of holiday bargains", "3 things to consider when buying a new Samsung phone", "A parent's guide to AI holiday gifts",
        )
        val news = listOf(
            "Investment firm AJ Bell hit by 'security incident' \u2013 how to protect your data if you've been affected", "Here's how much SiriusXM cost in 2020",
            "UK's Burnham wants to scrap House of Lords. Here's what that means", "Why the UK is dithering over what to do about e-scooters",
        )
        assertEquals(emptyList<String>(), guides.filterNot(::isGuide) + news.filter(::isGuide))
        val morning = at("2027-01-15T07:30:00")
        val desk = Desk((guides + news).mapIndexed { i, t -> Story("grist", t, "https://g.example/$i", "", null, morning - i * HOUR / 4) }, checked = morning)
        assertEquals(news.toSet(), makeEdition(desk, Choices(), null, morning, london)!!.stories.map { it.title }.toSet())
        assertEquals(9, desk.page.size)
        // The section also takes advice attached to news, which stays in the edition too.
        assertEquals(guides.toSet() + news[0], desk.page(Topic.HOW_TO).map { it.title }.toSet())
    }

    @Test fun editionIsDueOnceADayFromSeven() {
        val made = Shelf(edition = Edition(today(at("2027-01-15T07:05:00"), london), 0, emptyList()))
        assertFalse(Shelf().editionDue(at("2027-01-15T06:59:00"), london))
        assertTrue(Shelf().editionDue(at("2027-01-15T07:00:00"), london))
        assertFalse(made.editionDue(at("2027-01-15T22:00:00"), london))
        assertFalse(made.editionDue(at("2027-01-16T06:00:00"), london))
        assertTrue(made.editionDue(at("2027-01-16T07:10:00"), london))
        assertFalse(Shelf(mornings = false).editionDue(at("2027-01-15T09:00:00"), london))
        assertEquals(2 * HOUR, untilMorning(at("2027-01-15T05:00:00"), london))
        assertEquals(24 * HOUR, untilMorning(at("2027-01-15T07:00:00"), london))
        // The night the clocks go forward is an hour shorter.
        assertEquals(8 * HOUR, untilMorning(at("2027-03-27T22:00:00"), london))
    }

    @Test fun savedStoriesSurvive() {
        val (a, b) = two().second
        val shelf = Shelf().toggle(a).toggle(b.copy(body = "Words", author = "Written by Ada")).copy(textSize = 2, mornings = false, edition = Edition(5, 6, listOf(a)))
        assertEquals(listOf(b.link, a.link), shelf.saved.map { it.link })
        assertEquals(shelf, shelfFromJson(shelf.toJson()))
        assertEquals(listOf(a.link), shelf.toggle(b).saved.map { it.link })
        assertEquals(Shelf(), shelfFromJson(Shelf().toJson()))
    }

    @Test fun unreadableFileIsSetAside() {
        val folder = java.nio.file.Files.createTempDirectory("shelf").toFile()
        try {
            val file = java.io.File(folder, "shelf.json").apply { writeText("{broken") }
            assertEquals(Shelf(), ShelfStore(file, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)).state.value)
            assertEquals("{broken", java.io.File(folder, "shelf.json.unreadable").readText())
        } finally { folder.deleteRecursively() }
    }

    @Test fun colourPairsAreReadableDayAndNight() {
        fun light(c: androidx.compose.ui.graphics.Color): Double {
            fun part(v: Float) = if (v <= 0.04045f) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            return 0.2126 * part(c.red) + 0.7152 * part(c.green) + 0.0722 * part(c.blue)
        }
        fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color) =
            listOf(light(a), light(b)).sortedDescending().let { (x, y) -> (x + 0.05) / (y + 0.05) }
        try {
            for (night in listOf(false, true)) {
                dark = night
                val words = listOf(Ink to Paper, Soft to Paper, Quiet to Paper, Green to Paper, Ink to Card, Quiet to Card, Green to Card, Soft to Card, Ink to Tint, Green to Tint, OnGreen to Green, Paper to Ink, Print to Yellow)
                words.forEachIndexed { i, (a, b) -> assertTrue("pair $i, night $night: ${contrast(a, b)}", contrast(a, b) >= 4.5) }
                // Shapes such as switches need less.
                for ((a, b) in listOf(SwitchOff to Paper, PrintGreen to Yellow, PrintOff to Yellow)) assertTrue("night $night ${contrast(a, b)}", contrast(a, b) >= 3.0)
            }
        } finally { dark = false }
    }

    @Test fun widgetShowsFewerStoriesWhenTextIsLarge() {
        assertEquals(listOf(3, 2, 0), listOf(300f, 200f, 110f).map { storiesIn(it, 1f) })
        assertEquals(listOf(2, 1, 0), listOf(310f, 200f, 110f).map { storiesIn(it, 2f) })
    }

    @Test fun readingThePhonesCopyDoesNotBlockACheck() = kotlinx.coroutines.runBlocking {
        val folder = java.nio.file.Files.createTempDirectory("desk").toFile()
        try {
            val saved = two().first
            val file = java.io.File(folder, "desk.json").apply { writeText(saved.copy(checked = System.currentTimeMillis()).toJson()) }
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
            // Every outlet is off, so nothing is fetched.
            val off = kotlinx.coroutines.flow.MutableStateFlow(Choices(off = PUBLISHERS.keys))
            val news = NewsDesk(file, off, scope)
            news.load()
            assertEquals(3, news.desk.value.stories.size)
            repeat(3) { news.refresh(force = true).join() }
            assertFalse(news.desk.value.loading)
            assertEquals(3, news.desk.value.stories.size)
        } finally { folder.deleteRecursively(); Unit }
    }

    /** Reads every real feed once with the app's own code. Run with build.ps1 -Live. */
    @Test fun realFeeds() {
        assumeTrue(System.getenv("FREESHEET_LIVE") == "1")
        val t = System.currentTimeMillis()
        val replies = OUTLETS.parallelStream().map { it.id to fetchFeed(it, Health()) }.toList().toMap()
        val undated = mutableListOf<String>()
        for (o in OUTLETS) when (val r = replies.getValue(o.id)) {
            is Reply.Fresh -> {
                val newest = r.stories.mapNotNull { it.time }.maxOrNull()?.let { "${(t - it) / HOUR} h" } ?: "NO DATES".also { _ -> undated += o.id }
                println("LIVE ${o.id}: ${r.stories.size} stories, newest $newest, dated ${r.stories.count { it.time != null }}, pictures ${r.stories.count { it.picture != null }}, summaries ${r.stories.count { it.summary.length > 20 }}, tag ${r.etag != null || r.modified != null} | ${r.stories[0].title.take(50)} | ${r.stories[0].summary.take(90)}")
                assertFalse(r.stories.any { "<" in it.title || "&#" in it.title + it.summary })
            }
            else -> println("LIVE ${o.id}: $r")
        }
        val page = merge(Desk(), replies, t).page
        println("LIVE page of ${page.size}: " + page.take(14).joinToString { "${outletName(it.outlet)} ${(t - (it.time ?: t)) / HOUR}h" })
        val desk = merge(Desk(), replies, t)
        for (k in Topic.entries) println("LIVE topic ${k.label}: ${desk.page(k).size} stories, ${desk.page(k).count { t - (it.time ?: 0) < 48 * HOUR }} in 48h, " +
            desk.page(k).groupingBy { outletName(it.outlet) }.eachCount() + " | top: " + desk.page(k).take(12).joinToString { outletName(it.outlet) })
        desk.stories.filter { licenceOf(it.outlet) != null }.forEach { s ->
            val lines = s.body.split('\n')
            println("LIVE FULL ${s.body.length} chars, ${lines.size} lines, marks ${lines.groupingBy { it.firstOrNull()?.code?.takeIf { c -> c < 4 } ?: 0 }.eachCount()} | ${s.title.take(45)} | ${s.author} | ${lines.take(3).joinToString(" / ") { it.take(70) }} | ${lines.last().takeLast(60)}")
        }
        makeEdition(desk, Choices(), null, System.currentTimeMillis(), london)!!.stories.forEach { println("LIVE EDITION ${outletName(it.outlet)}: ${it.title.take(80)}") }
        val tries = listOf(
            "nothing" to Choices(), "Science, Tech" to Choices().follow(Topic.SCIENCE, true).follow(Topic.TECH, true),
            "UK" to Choices().follow(Topic.UK, true), "Crypto, Metals" to Choices().follow(Topic.CRYPTO, true).follow(Topic.METALS, true),
        )
        for (k in listOf(Topic.CRYPTO, Topic.METALS, Topic.INDIA, Topic.STOCKS, Topic.HOW_TO)) desk.page(k).take(22).forEach { println("LIVE ${k.label.uppercase()}   ${(t - (it.time ?: t)) / HOUR}h ${outletName(it.outlet)}: ${it.title.take(90)}") }
        for ((name, c) in tries) {
            val d = desk.without(c)
            println("LIVE ORDER following $name: ${d.page.take(20).count { d.followed(it).isNotEmpty() }} of the top 20 followed, ${d.page.take(20).map { outletName(it.outlet) }.toSet().size} outlets")
            d.page.take(16).forEach { println("LIVE ORDER   ${(t - (it.time ?: t)) / 360_000 / 10.0}h ${outletName(it.outlet)}, voices ${voicesIn(d.coverage(it.link))}, ${d.followed(it)}: ${it.title.take(70)}") }
        }
        println("LIVE counters: " + desk.stories.count { it.picture?.contains("pixel") == true } + ", NPR pictures: " + desk.stories.count { outletName(it.outlet) == "NPR" && it.picture != null })
        assertTrue(replies.values.all { it is Reply.Fresh })
        assertEquals(emptyList<String>(), undated)
    }

    /** Lists what gets joined on saved real stories, to be judged by eye. Set FREESHEET_JUDGE to the folder with the stories. */
    @Test fun showGroups() {
        val folder = System.getenv("FREESHEET_JUDGE").orEmpty()
        assumeTrue(folder.isNotEmpty())
        val seen = HashSet<String>()
        for (file in java.io.File(folder).listFiles { f -> f.name.matches(Regex("live-\\d+\\.json")) }!!.sorted()) {
            val stories = deskFromJson(file.readText()).stories.distinctBy { it.link }
            for (bar in listOf(SAME_EVENT)) {
                val scores = HashMap<Pair<String, String>, Double>()
                val groups = findGroups(stories, bar) { a, b, x -> scores[a.link to b.link] = x; scores[b.link to a.link] = x }
                val by = stories.filter { it.link in groups }.groupBy { groups.getValue(it.link) }.values
                    .filter(::isCoverage)
                println("GROUP ${file.name} bar $bar: ${by.size} groups, ${by.sumOf { it.size }} of ${stories.size} stories")
                val fresh = by.filter { g -> g.count { it.link !in seen } > 0 }
                fresh.map { g -> g to g.flatMap { a -> g.filter { it !== a }.map { b -> scores[a.link to b.link] ?: 0.0 } }.average() }.sortedBy { it.second }.forEach { (g, x) ->
                    println("GROUP $bar ${file.name} avg %.2f".format(x))
                    g.sortedBy { it.time }.forEach { println("GROUP    ${outletName(it.outlet)}: ${it.title} | ${it.summary.take(100)}") }
                }
            }
            seen += stories.map { it.link }
        }
    }

    /** Collects other sections of the same outlets, to judge joining on stories it was not tuned with. */
    @Test fun collectMore() {
        val folder = System.getenv("FREESHEET_COLLECT").orEmpty()
        assumeTrue(folder.isNotEmpty())
        val more = mapOf(
            "bbc-world" to listOf("world/europe", "world/africa", "world/asia", "world/middle_east", "world/us_and_canada", "world/latin_america", "politics", "health", "entertainment_and_arts").map { "https://feeds.bbci.co.uk/news/$it/rss.xml" },
            "france24" to listOf("europe", "africa", "asia-pacific", "middle-east", "americas", "france", "culture", "health").map { "https://www.france24.com/en/$it/rss" },
            "npr" to listOf(1004, 1014, 1003, 1128, 1007, 1019, 1008).map { "https://feeds.npr.org/$it/rss.xml" },
            "pbs" to listOf("politics", "world", "nation", "health", "science", "arts").map { "https://www.pbs.org/newshour/feeds/rss/$it" },
            "rnz" to listOf("world", "political", "pacific").map { "https://www.rnz.co.nz/rss/$it.xml" },
            "euronews" to listOf("my-europe", "culture", "green", "next", "health", "travel").map { "https://www.euronews.com/rss?level=vertical&name=$it" },
        )
        // One outlet after another within each list, so no site gets a burst of requests.
        val got = more.entries.toList().parallelStream().map { (id, feeds) ->
            feeds.flatMap { url ->
                val r = fetchFeed(OUTLETS.first { it.id == id }.copy(feed = url), Health())
                println("COLLECT $url ${(r as? Reply.Fresh)?.stories?.size ?: r}")
                (r as? Reply.Fresh)?.stories.orEmpty()
            }
        }.toList().flatten()
        java.io.File(folder, "live-2.json").writeText(Desk(got.distinctBy { it.link }, checked = System.currentTimeMillis()).toJson())
    }
}