import SwiftUI
import XCTest
@testable import Freesheet

/// The Android app's tests, in the same order, so the two can be compared.
final class FreesheetTests: XCTestCase {
    private let plain = Outlet("a", "A", "https://a.example/feed")
    private let now = 1_800_000_000_000

    private func make(_ outlet: String, _ title: String, _ link: String, _ summary: String = "", _ picture: String? = nil, _ time: Int? = nil) -> Story {
        Story(outlet: outlet, title: title, link: link, summary: summary, picture: picture, time: time)
    }

    private func story(_ outlet: String, _ hours: Int, _ n: Int = 0, picture: String? = nil) -> Story {
        make(outlet, "\(outlet) \(hours) \(n)", "https://\(outlet).example/\(hours)/\(n)", "", picture, now - hours * hour)
    }

    private func parse(_ xml: String, _ outlet: Outlet? = nil) throws -> [Story] { try FeedParser.parse(Data(xml.utf8), outlet ?? plain) }
    private func again<T: Codable>(_ value: T) throws -> T { try JSONDecoder().decode(T.self, from: JSONEncoder().encode(value)) }
    private func collected(_ sent: [Story], _ at: Int? = nil) -> Desk {
        merge(Desk(), Dictionary(grouping: sent, by: \.outlet).mapValues { .fresh($0, etag: nil, modified: nil) }, now: at ?? now)
    }

    private func with(_ choices: Choices = Choices(), _ how: (inout Choices) -> Void) -> Choices {
        var c = choices
        how(&c)
        return c
    }

    private func outlet(_ change: (inout Draft) -> Void) -> Outlet {
        var d = Draft()
        change(&d)
        return Outlet("a", "A", "https://a.example/feed", pictures: d.pictures, summary: d.summary, skip: d.skip, licence: d.licence)
    }

    private struct Draft { var pictures = true, summary = true, skip: Rx?, licence: Licence? }

    private let rss = """
        <?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/">
        <channel><title>Channel</title><link>https://a.example</link>
        <item><title>Tom &amp;amp; Jerry&#8217;s day</title><link>http://a.example/1?utm_source=rss&amp;id=7#top</link>
        <pubDate>Sun, 27 Dec 2026 09:30:00 GMT</pubDate>
        <description><![CDATA[<p>Two animals went out for the day &amp; came home.</p><p>The post Tom appeared first on A.</p>]]></description>
        <media:content url="https://a.example/small.jpg" medium="image" width="100"><media:title>Not the title</media:title></media:content>
        <media:content url="https://a.example/big.jpg" medium="image" width="900"/></item>
        <item><title>Bad link</title><link>javascript:alert(1)</link></item>
        <item><title>From the body</title><link>https://a.example/2</link><pubDate>Sat, 26 Dec 2026 20:30:00 EST</pubDate>
        <content:encoded><![CDATA[<figure><img src="https://a.example/in.png"/><figcaption>Caption</figcaption></figure><p>Words from the story itself, long enough.</p>]]></content:encoded></item>
        </channel></rss>
        """

    func testReadsRss() throws {
        let s = try parse(rss)
        XCTAssertEqual(s.count, 2)
        XCTAssertEqual(s[0].title, "Tom & Jerry’s day")
        XCTAssertEqual(s[0].link, "https://a.example/1?id=7")
        XCTAssertEqual(s[0].summary, "Two animals went out for the day & came home.")
        XCTAssertEqual(s[0].picture, "https://a.example/big.jpg")
        XCTAssertEqual(s[0].time, 1_798_363_800_000)
        XCTAssertEqual(s[1].summary, "Words from the story itself, long enough.")
        XCTAssertEqual(s[1].picture, "https://a.example/in.png")
        XCTAssertEqual(s[1].time, 1_798_335_000_000)
    }

    func testReadsAtom() throws {
        let s = try parse("""
            <feed xmlns="http://www.w3.org/2005/Atom"><entry><title type="html">One &lt;em&gt;two&lt;/em&gt;</title>
            <link rel="self" href="https://a.example/self"/><link rel="alternate" href="https://a.example/x"/>
            <updated>2026-12-27T10:00:00Z</updated><published>2026-12-27T09:30:00+00:00</published><summary>Short but useful summary.</summary></entry></feed>
            """)
        XCTAssertEqual(s.count, 1)
        XCTAssertEqual(s[0].title, "One two")
        XCTAssertEqual(s[0].link, "https://a.example/x")
        XCTAssertEqual(s[0].time, 1_798_363_800_000)
    }

    func testRespectsWhatAnOutletAllows() throws {
        let s = try parse(rss, outlet { $0.pictures = false; $0.summary = false })[0]
        XCTAssertNil(s.picture)
        XCTAssertEqual(s.summary, "")
    }

    func testNeverReadsOutsideFiles() {
        let evil = #"<!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]><rss><channel><item><title>T &x;</title><link>https://a.example/1</link></item></channel></rss>"#
        XCTAssertTrue(((try? parse(evil)) ?? []).allSatisfy { $0.title == "T" })
    }

    func testReadsTwoDigitYears() {
        XCTAssertNotNil(FeedParser.parseTime("Sun, 27 Dec 26 09:39:51 +0000"))
        XCTAssertEqual(FeedParser.parseTime("Sun, 27 Dec 2026 09:39:51 GMT"), FeedParser.parseTime("Sun, 27 Dec 26 09:39:51 +0000"))
    }

    func testShortensLongText() {
        let s = FeedParser.summarise(String(repeating: "word ", count: 200))
        XCTAssertTrue(s.count <= 261 && s.hasSuffix("word…"))
    }

    func testOneOutletCannotFillThePage() {
        let page = arrange((0..<30).map { story("busy", 0, $0) } + [story("slow", 5)], now: now)
        XCTAssertLessThanOrEqual(page.firstIndex { $0.outlet == "slow" } ?? 99, 2)
    }

    func testNobodyGetsThreeInARowWhileOthersWait() {
        let page = arrange((0..<20).map { story("busy", 0, $0) } + (0..<6).map { story("slow", 34 + $0, $0, picture: "https://slow.example/p.jpg") }, now: now)
        let names = page.map(\.outlet)
        XCTAssertEqual(names[0], "slow")
        XCTAssertEqual(Set(page).count, 26)
        let untilSlowRunsOut = Array(names[...names.lastIndex(of: "slow")!])
        XCTAssertFalse((2..<untilSlowRunsOut.count).contains { Set(untilSlowRunsOut[($0 - 2)...$0]).count == 1 })
    }

    func testCategoryPagesRotateOutlets() {
        func s(_ feed: String, _ hours: Int, _ n: Int) -> Story { make(feed, "\(feed) \(n)", "https://x.example/\(feed)/\(n)", "", nil, now - hours * hour) }
        let sent = (0..<40).map { s("nationcymru", $0, $0) } + (0..<19).map { s("govuk", 34 + $0, $0) } + (0..<10).map { s("fullfact", 88 + $0, $0) }
        let top = Front(collected(sent)).page(.uk).prefix(12)
        XCTAssertEqual(top[0].outlet, "nationcymru")
        XCTAssertLessThanOrEqual(top.count { $0.outlet == "nationcymru" }, 6)
        XCTAssertEqual(Set(top.map(\.outlet)).count, 3)
    }

    func testDropsOldStoriesAndLeadsWithAPicture() {
        let page = arrange([story("a", 1), story("b", 2, picture: "https://b.example/p.jpg"), story("a", 100)], now: now)
        XCTAssertEqual(page.map(\.outlet), ["b", "a"])
    }

    func testRareOutletKeepsItsNewestStory() {
        let page = arrange([story("a", 1), story("rare", 200), story("rare", 220), story("gone", 300)], now: now)
        XCTAssertEqual(page.map(\.title), ["a 1 0", "rare 200 0"])
    }

    func testBusyOutletsDoNotPushOutARareOne() {
        let busy = (1...8).flatMap { o in (0..<50).map { story("busy\(o)", $0 / 5, $0) } }
        let desk = collected(busy + [story("rare", 213)])
        XCTAssertEqual(Front(desk).page.count, 80)
        XCTAssertTrue(Front(desk).page.contains { $0.outlet == "rare" })
        // An outlet that answers "unchanged" keeps every story, not only those that fitted on the page.
        XCTAssertEqual(merge(desk, ["busy1": .unchanged], now: now + hour).stories.count, 401)
    }

    func testFailureKeepsOldStoriesAndIsCounted() {
        let first = collected([story("a", 1), story("b", 1)])
        let next = merge(first, ["a": .failed("Refused", noNetwork: false), "b": .unchanged], now: now + hour)
        XCTAssertEqual(next.stories.count, 2)
        XCTAssertEqual(next.health["a"]?.failures, 1)
        XCTAssertEqual(next.health["a"]?.lastGood, now)
        XCTAssertEqual(next.health["b"]?.lastGood, now + hour)
    }

    func testNoConnectionIsNotTheOutletsFault() {
        let next = merge(collected([story("a", 1)]), ["a": .failed("x", noNetwork: true)], now: now + hour)
        XCTAssertTrue(next.offline)
        XCTAssertEqual(next.health["a"]?.failures, 0)
        XCTAssertEqual(next.checked, now)
    }

    func testSortsStoriesIntoCategories() {
        func s(_ feed: String, _ link: String, _ title: String = "Title", _ hours: Int = 1) -> Story { make(feed, title, link, "", nil, now - hours * hour) }
        let page = Front(collected([s("npr", "x"), s("npr-sport", "x"), s("engadget", "b", "Bitcoin falls"), s("moneysavingexpert", "m", "Title", 200), s("moneysavingexpert", "n", "Title", 210)]))
        XCTAssertEqual(page.page.count { $0.link == "x" }, 1)
        XCTAssertEqual(page.page(.sport).map(\.link), ["x"])
        XCTAssertEqual(page.page(.world).map(\.link), ["x"])
        XCTAssertEqual(page.page(.crypto).map(\.link), ["b"])
        XCTAssertEqual(page.page(.money).count, 2)
        // How-to has no feed of its own; its stories are found by their headlines.
        XCTAssertEqual(Topic.allCases.filter { t in !outlets.contains { $0.topics.contains(t) } }, [.howTo])
        XCTAssertEqual(Set(outlets.map(\.id)).count, outlets.count)
    }

    func testSurvivesSaving() throws {
        let id = outlets[0].id
        let desk = merge(Desk(), [id: .fresh([story(id, 1), make(id, "No date", "https://x.example/", "s")], etag: "tag", modified: nil)], now: now)
        XCTAssertEqual(try again(desk), desk)
    }

    func testUsesAFeedsOwnLabels() throws {
        let sent = try parse("""
            <rss><channel><item><title>Kick off</title><link>https://p.example/1</link><category>Culture &amp; Sport</category><category>Sport</category></item>
            <item><title>Chips</title><link>https://p.example/2</link><category>AI &amp; Tech</category></item></channel></rss>
            """, outlets.first { $0.id == "pollar" })
        let page = Front(try again(collected(sent)))
        XCTAssertEqual(page.page(.sport).map(\.title), ["Kick off"])
        XCTAssertEqual(page.page(.tech).map(\.title), ["Chips"])
        XCTAssertEqual(page.page.count, 2)
    }

    func testIgnoresImagesThatOnlyCountReaders() throws {
        func picture(_ body: String) throws -> String? {
            try parse("<rss><channel><item><title>T</title><link>https://a.example/1</link><description><![CDATA[\(body)]]></description></item></channel></rss>")[0].picture
        }
        let counter = "<img src='https://a.example/images/tracking/rss-pixel.png?story=1' />"
        XCTAssertNil(try picture(counter))
        XCTAssertNil(try picture("<img src='https://a.example/c.gif' width='1' height='1'/>"))
        XCTAssertEqual(try picture(counter + "<img width='1200' src='https://a.example/real.jpg'>"), "https://a.example/real.jpg")
    }

    func testFindsMetalsNewsInOtherFeeds() {
        func metals(_ title: String) -> Bool { topicsOf(about("rnz", title)).contains(.metals) }
        for t in ["Gold price nears record", "Silver miners rally", "Copper tariffs loom", "The price of gold explained", "China curbs rare earths"] { XCTAssertTrue(metals(t), t) }
        for t in ["Gold medal for Team GB", "Silver wedding for the royals", "Lithium-ion battery fire", "Platinum jubilee"] { XCTAssertFalse(metals(t), t) }
    }

    func testFindsStockMarketAndIndiaNewsInOtherFeeds() {
        func topics(_ title: String) -> Set<Topic> { topicsOf(about("rnz", title)) }
        for t in ["FTSE 100 hits record", "European stocks rise", "Nvidia shares jump nearly 12%", "Sensex slips", "Nifty 2027 outlook", "What the stock market did"] { XCTAssertTrue(topics(t).contains(.stocks), t) }
        for t in ["Cod stocks collapse", "Shop stocks up for winter", "Your Roku got some nifty new features", "Singer shares photo of baby", "Family shares grief"] { XCTAssertFalse(topics(t).contains(.stocks), t) }
        XCTAssertEqual(topicsOf(about("moneytothemasses", "Best Junior stocks and shares ISA (JISA)")), [.money])
        XCTAssertEqual(topicsOf(about("theblock", "Bitcoin slides as tokenized stocks grow")), [.crypto])
        XCTAssertEqual(topicsOf(about("investingnews", "Top 5 ASX Gold Stocks in 2026")), [.metals])
        XCTAssertEqual(topicsOf(about("euronews-markets", "Will the precious metals bull market return?")), [.metals])
        for t in ["India beat Sri Lanka", "Modi visits Paris", "EU and India's trade deal"] { XCTAssertTrue(topics(t).contains(.india), t) }
        for t in ["Indiana votes", "Indian Wells final", "Modified crops"] { XCTAssertFalse(topics(t).contains(.india), t) }
    }

    func testDropsAdvertsAndSignUpPages() throws {
        let items = [("Symposium Sponsored: A chief talks", "a"), ("Press release: We launch", "b"), ("State-sponsored hackers hit bank", "c"), ("Gold report", "free-report-online/gold")]
            .map { "<item><title>\($0)</title><link>https://a.example/\($1)</link></item>" }.joined()
        XCTAssertEqual(try parse("<rss><channel>\(items)</channel></rss>", outlet { $0.skip = Rx("/free-report") }).map(\.title), ["State-sponsored hackers hit bank"])
    }

    func testDropsNewsletterSignUps() throws {
        func kept(_ title: String) throws -> Bool { try !parse("<rss><channel><item><title>\(title)</title><link>https://a.example/1</link></item></channel></rss>").isEmpty }
        for t in ["Get stronger in 2027. Sign up for our 5-day Guide to Building Strength", "Subscribe to the Morning newsletter"] { XCTAssertFalse(try kept(t), t) }
        for t in ["Forensic Science Regulator newsletter: number 8", "Thousands sign up for army reserve", "Why people subscribe to streaming"] { XCTAssertTrue(try kept(t), t) }
    }

    func testKeepsBbcLinksUnchanged() {
        let link = "https://www.bbc.co.uk/news/a?at_medium=RSS&at_campaign=rss"
        XCTAssertEqual(FeedParser.tidyLink(link), link)
    }

    private var three: [Story] {
        [make("npr", "One", "https://x.example/1", "", nil, now), make("npr-sport", "Two", "https://x.example/2", "", nil, now), make("rnz", "Three", "https://x.example/3", "", nil, now)]
    }

    func testSwitchingOffHidesEveryFeedOfAnOutlet() {
        let desk = collected(three)
        let off = with { $0.turn("NPR", on: false) }
        XCTAssertEqual(Front(desk.without(off)).page.map(\.title), ["Three"])
        XCTAssertEqual(Front(desk.without(off)).page(.sport).count, 0)
        XCTAssertEqual(Front(desk.without(with(off) { $0.turn("NPR", on: true) })).page.count, 3)
    }

    func testReportedStoryIsHiddenUntilUndone() {
        let desk = collected(three), sent = three
        let c = with { $0.open(sent[0]); $0.open(sent[0]); $0.open(sent[2]); $0.report(sent[0], now: now); $0.report(sent[0], now: now) }
        XCTAssertEqual(c.openedCount, 2)
        XCTAssertEqual(c.reports.count, 1)
        XCTAssertTrue(c.wasOpened(sent[0]) && !c.wasOpened(sent[1]))
        XCTAssertEqual(Set(Front(desk.without(c)).page.map(\.title)), ["Two", "Three"])
        XCTAssertEqual(Front(desk.without(with(c) { $0.undo(sent[0].link) })).page.count, 3)
    }

    func testChoicesSurviveSavingAndRestart() throws {
        let c = with { $0.open(three[0]); $0.report(three[0], now: now); $0.turn("RNZ", on: false); $0.follow(.science, on: true); $0.hide("royal family") }
        XCTAssertEqual(try JSONDecoder().decode(Choices.self, from: Data(#"{"off":["NPR"],"reports":[],"opened":{}}"#.utf8)).off, ["NPR"])
        let file = try folder().appending(path: "choices.json")
        XCTAssertNil(Store<Choices>(file: file).read())
        XCTAssertTrue(Store<Choices>(file: file).write(c))
        XCTAssertEqual(Store<Choices>(file: file).read(), c)
    }

    private func folder() throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: folder) }
        return folder
    }

    private func about(_ feed: String, _ title: String, _ hours: Int = 1, _ summary: String = "") -> Story {
        make(feed, title, "https://\(feed).example/\(title.replacingOccurrences(of: " ", with: "-"))", summary, nil, now - hours * hour)
    }

    private var filler: [Story] {
        ["Swifts nest further north", "Bank holds interest rate", "New museum opens in Leeds", "Rover finds clay on Mars", "Phone maker recalls chargers", "Farmers face dry spring", "Orchestra names conductor", "Rail fares frozen again"]
            .enumerated().map { about("grist", $1, 5 + $0) }
    }

    private func deskOf(_ s: Story...) -> Desk { collected(s + filler) }
    private var bbc: Story { about("bbc-world", "Earthquake kills dozens in northern Chile", 6) }
    private var france: Story { about("france24", "Chile earthquake: dozens killed in the north", 4) }
    private var npr: Story { about("npr", "Dozens killed as earthquake strikes northern Chile", 2) }
    private var pollar: Story { about("pollar", "Northern Chile earthquake leaves dozens killed", 1) }

    func testJoinsReportsOfOneEvent() throws {
        let desk = deskOf(bbc, france, npr, pollar, about("rnz", "Chile wins football final in Santiago", 3))
        let front = Front(desk)
        let cards = front.page.filter { !front.coverage($0.link).isEmpty }
        // The newest report stands for the group, not the AI rewrite, and the rest are not repeated on the page.
        XCTAssertEqual(cards.map(\.outlet), ["npr"])
        XCTAssertEqual(front.page.count, filler.count + 2)
        XCTAssertEqual(front.coverage(npr.link).map(\.outlet), ["bbc-world", "france24", "npr", "pollar"])
        XCTAssertEqual(reportsIn(front.coverage(npr.link)).count, 3)
        XCTAssertEqual(front.page(.world).count { !front.coverage($0.link).isEmpty }, 1)
        XCTAssertEqual(try again(desk), desk)
    }

    func testComparesOnlySeparateOrganisations() {
        var sport = npr, old = bbc
        sport.outlet = "bbc-sport"
        old.time = now - 60 * hour
        XCTAssertEqual(Front(deskOf(bbc, npr)).coverage(npr.link).count, 2)
        XCTAssertEqual(Front(deskOf(npr, pollar)).coverage(npr.link).count, 0)
        XCTAssertEqual(Front(deskOf(bbc, sport)).coverage(npr.link).count, 0)
        XCTAssertEqual(Front(deskOf(old, npr)).coverage(npr.link).count, 0)
        // Switching outlets off ends the group and leaves the last story on its own.
        let alone = Front(deskOf(bbc, france).without(with { $0.turn("BBC News", on: false) }))
        XCTAssertEqual(alone.coverage(france.link).count, 0)
        XCTAssertTrue(alone.page.contains { $0.link == france.link })
    }

    func testFollowingAndCoverageMoveStoriesUpAsPromised() {
        let desk = deskOf(about("rnz", "Kiwi wins race", 1), about("nasa", "Telescope sees star", 6), about("engadget", "Laptop review", 9))
        func order(_ d: Desk) -> [String] { Front(d).page.map(\.outlet).filter { $0 != "grist" } }
        XCTAssertEqual(order(desk), ["rnz", "nasa", "engadget"])
        let science = desk.without(with { $0.follow(.science, on: true) })
        XCTAssertEqual(order(science)[0], "nasa")
        let front = Front(science)
        XCTAssertEqual(front.followed(front.page.first { $0.outlet == "nasa" }!), [.science])
        // Nine hours old less six is still older than one hour.
        XCTAssertEqual(order(desk.without(with { $0.follow(.tech, on: true) }))[0], "rnz")
        // Three organisations: 3 hours old, less 4 for the two extra, beats a lone story of 2 hours.
        var later = npr
        later.time = now - 3 * hour
        XCTAssertEqual(order(deskOf(bbc, france, later, about("rnz", "Kiwi wins race", 2)))[0], "npr")
    }

    func testHidesWholeWordsAndPlurals() {
        func hides(_ word: String, _ title: String, _ summary: String = "") -> Bool { hider(with { $0.hide(word) }.hidden)(about("rnz", title, 1, summary)) }
        XCTAssertTrue(hides("celebrity", "Celebrity chef quits") && hides("quiz", "x", "Our big quizes") && hides("Transfer  rumour", "All the transfer rumours"))
        XCTAssertTrue(hides("Beyonce", "Beyonc\u{e9} tours") && hides("king's", "The King\u{2019}s speech") && hides("C++", "Learn C++ today"))
        XCTAssertFalse(hides("war", "A warm day for software") || hides("a", "A day") || hides("  ", "A day"))
        XCTAssertEqual(with { $0.hide("War"); $0.hide("war ") }.hidden, ["War"])
        XCTAssertEqual(with { $0.hide("War"); $0.stopHiding("War") }.hidden, [])
        XCTAssertEqual(Front(deskOf(bbc, france, npr, pollar).without(with { $0.hide("earthquake") })).page.count, filler.count)
    }

    private func full(_ html: String, _ from: Outlet? = nil) throws -> Story {
        try parse(
            "<rss xmlns:content=\"http://purl.org/rss/1.0/modules/content/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><channel><item><title>T</title><link>https://a.example/1</link><dc:creator>Guest</dc:creator><content:encoded><![CDATA[\(html)]]></content:encoded></item></channel></rss>",
            from ?? outlet { $0.licence = Licence(name: "CC", link: "https://c.example") }
        )[0]
    }

    private let padding = "<p>" + String(repeating: "Plain words. ", count: 90) + "</p>"

    func testReadsLicensedStoriesInFull() throws {
        let s = try full(
            "<p class='originally-published'><small>Originally published on X</small></p><div class=\"wp-caption\"><img src=\"https://a.example/i.jpg\"/><p class=\"wp-caption-text\">A caption</p></div>"
                + "<p>One <a href='x'>lin</a>ked\nword &amp; more.</p><h3>Part two</h3>Loose words<ul><li>First</li><li>Second</li></ul><blockquote><p>Said this.</p><p>And that.</p></blockquote>\(padding)"
                + "<div class='gv-rss-footer'><div class='text-credits-section'><span>Written by</span> <a href='y'>Ada</a></div><div class='text-credits-section'><span>Translated by</span> <a>Bo</a></div></div>"
        )
        XCTAssertEqual(
            s.body.components(separatedBy: "\n").dropLast(),
            ["One linked word & more.", "\(heading)Part two", "Loose words", "\(bullet)First", "\(bullet)Second", "\(quote)Said this.", "\(quote)And that."]
        )
        XCTAssertEqual(s.author, "Written by Ada. Translated by Bo")
        XCTAssertEqual(try full(padding).author, "Written by Guest")
        XCTAssertEqual(try again(s), s)
    }

    func testShowsNoFullTextWithoutALicence() throws {
        XCTAssertEqual(try full(padding, plain).body, "")
        for start in [
            "<p>This article was republished on Global Voices with permission.</p>",
            "<p>An edited version is republished here under a content partnership.</p>",
            "<p>This piece is co-published with another site.</p>",
        ] { XCTAssertEqual(try full(start + padding).body, "", start) }
        XCTAssertEqual(try full("<p>Only the start.</p>").body, "")
        XCTAssertEqual(try full("<!--kg-card-begin: html--><div data-audio-gate>Listen <p>now</p></div><!--kg-card-end: html--><p>Hello.</p>\(padding)").body.components(separatedBy: "\n")[0], "Hello.")
        XCTAssertEqual(Set(outlets.filter { $0.licence != nil }.map(\.name)), ["Global Voices", "openDemocracy"])
    }

    private var london: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "Europe/London")!
        return c
    }

    private func at(_ time: String) -> Int {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = london.timeZone
        format.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
        return milliseconds(format.date(from: time)!)
    }

    func testEditionHasTwelveNewStories() {
        let morning = at("2027-01-15T07:30:00")
        let sent = (1...40).map { make("grist", "Story \($0)", "https://g.example/\($0)", "", nil, morning - $0 * hour / 4) }
        var desk = Desk()
        desk.stories = sent
        desk.checked = morning
        let opened = with { $0.open(sent[1]) }
        let first = makeEdition(Front(desk), opened, last: nil, now: morning, london)!
        XCTAssertEqual(first.stories.count, 12)
        XCTAssertFalse(first.stories.contains(sent[1]))
        let second = makeEdition(Front(desk), opened, last: first, now: morning, london)!
        XCTAssertTrue(Set(first.stories).isDisjoint(with: second.stories))
        desk.checked = morning - 2 * hour
        XCTAssertNil(makeEdition(Front(desk), opened, last: nil, now: morning, london))
        var empty = Desk()
        empty.checked = morning
        XCTAssertNil(makeEdition(Front(empty), opened, last: nil, now: morning, london))
    }

    func testEditionLeavesOutHowToGuides() {
        let guides = [
            "How to wall mount a TV without any wires showing", "Keep getting emails after you've unsubscribed? Here's what to do",
            "Here\u{2019}s how to avoid the costs of holiday bargains", "3 things to consider when buying a new Samsung phone", "A parent's guide to AI holiday gifts",
        ]
        let news = [
            "Investment firm AJ Bell hit by 'security incident' \u{2013} how to protect your data if you've been affected", "Here's how much SiriusXM cost in 2020",
            "UK's Burnham wants to scrap House of Lords. Here's what that means", "Why the UK is dithering over what to do about e-scooters",
        ]
        XCTAssertEqual(guides.filter { !isGuide($0) } + news.filter(isGuide), [])
        let morning = at("2027-01-15T07:30:00")
        var desk = Desk()
        desk.stories = (guides + news).enumerated().map { make("grist", $1, "https://g.example/\($0)", "", nil, morning - $0 * hour / 4) }
        desk.checked = morning
        let front = Front(desk)
        XCTAssertEqual(Set(makeEdition(front, Choices(), last: nil, now: morning, london)!.stories.map(\.title)), Set(news))
        XCTAssertEqual(front.page.count, 9)
        // The section also takes advice attached to news, which stays in the edition too.
        XCTAssertEqual(Set(front.page(.howTo).map(\.title)), Set(guides + [news[0]]))
    }

    func testEditionIsDueOnceADayFromSeven() {
        let made = Shelf(edition: Edition(day: today(at("2027-01-15T07:05:00"), london), at: 0, stories: []))
        XCTAssertFalse(Shelf().editionDue(at("2027-01-15T06:59:00"), london))
        XCTAssertTrue(Shelf().editionDue(at("2027-01-15T07:00:00"), london))
        XCTAssertFalse(made.editionDue(at("2027-01-15T22:00:00"), london))
        XCTAssertFalse(made.editionDue(at("2027-01-16T06:00:00"), london))
        XCTAssertTrue(made.editionDue(at("2027-01-16T07:10:00"), london))
        XCTAssertFalse(Shelf(mornings: false).editionDue(at("2027-01-15T09:00:00"), london))
        XCTAssertEqual(untilMorning(at("2027-01-15T05:00:00"), london), 2 * hour)
        XCTAssertEqual(untilMorning(at("2027-01-15T07:00:00"), london), 24 * hour)
        // The night the clocks go forward is an hour shorter.
        XCTAssertEqual(untilMorning(at("2027-03-27T22:00:00"), london), 8 * hour)
    }

    func testSavedStoriesSurvive() throws {
        let a = three[0]
        var b = three[1]
        b.body = "Words"
        b.author = "Written by Ada"
        var shelf = Shelf(edition: Edition(day: 5, at: 6, stories: [a]), mornings: false, textSize: 2)
        shelf.toggle(a)
        shelf.toggle(b)
        XCTAssertEqual(shelf.saved.map(\.link), [b.link, a.link])
        XCTAssertEqual(try again(shelf), shelf)
        shelf.toggle(b)
        XCTAssertEqual(shelf.saved.map(\.link), [a.link])
        XCTAssertEqual(try JSONDecoder().decode(Shelf.self, from: Data("{}".utf8)), Shelf())
    }

    func testUnreadableFileIsSetAside() throws {
        let file = try folder().appending(path: "shelf.json")
        try Data("{broken".utf8).write(to: file)
        XCTAssertNil(Store<Shelf>(file: file).read())
        XCTAssertEqual(try String(contentsOf: file.appendingPathExtension("unreadable"), encoding: .utf8), "{broken")
    }

    func testColourPairsAreReadableDayAndNight() {
        for style in [UIUserInterfaceStyle.light, .dark] {
            func light(_ c: Color) -> Double {
                var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0
                UIColor(c).resolvedColor(with: UITraitCollection(userInterfaceStyle: style)).getRed(&r, green: &g, blue: &b, alpha: nil)
                func part(_ v: CGFloat) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
                return 0.2126 * part(r) + 0.7152 * part(g) + 0.0722 * part(b)
            }
            let pairs: [(Color, Color)] = [
                (.ink, .paper), (.soft, .paper), (.quiet, .paper), (.leaf, .paper), (.ink, .card), (.quiet, .card), (.leaf, .card), (.soft, .card),
                (.ink, .tint), (.leaf, .tint), (.onLeaf, .leaf), (.paper, .ink), (.print, .marker),
            ]
            for (i, (a, b)) in pairs.enumerated() {
                let (dim, bright) = (min(light(a), light(b)), max(light(a), light(b)))
                XCTAssertGreaterThanOrEqual((bright + 0.05) / (dim + 0.05), 4.5, "pair \(i), \(style == .dark ? "night" : "day")")
            }
        }
    }

    func testWidgetAddressesOnlyOpenStories() {
        let link = "https://a.example/1?a=b&c=d+e#f"
        XCTAssertEqual(TopStories.link(in: TopStories.Item(title: "", outlet: "", link: link).address!), link)
        XCTAssertNil(TopStories.link(in: URL(string: "https://a.example/?link=x")!))
        XCTAssertNil(WebPage("file:///etc/passwd"))
        XCTAssertNil(WebPage("tel:123"))
    }

    /// Reads every real feed once with the app's own code. Run with TEST_RUNNER_FREESHEET_LIVE=1 set for xcodebuild.
    func testRealFeeds() async throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["FREESHEET_LIVE"] == "1")
        let t = milliseconds()
        let replies = await withTaskGroup(of: (String, Reply).self) { group in
            for o in outlets { group.addTask { (o.id, await fetchFeed(o, Health())) } }
            return await group.reduce(into: [String: Reply]()) { $0[$1.0] = $1.1 }
        }
        for o in outlets {
            guard case .fresh(let s, let etag, let modified)? = replies[o.id] else {
                XCTFail("\(o.id): \(String(describing: replies[o.id]))")
                continue
            }
            let newest = s.compactMap(\.time).max()
            XCTAssertNotNil(newest, "\(o.id) has no dates")
            XCTAssertFalse(s.contains { $0.title.contains("<") || ($0.title + $0.summary).contains("&#") }, o.id)
            print("LIVE \(o.id): \(s.count) stories, newest \(newest.map { (t - $0) / hour } ?? -1) h, pictures \(s.count { $0.picture != nil }), summaries \(s.count { $0.summary.count > 20 }), tag \(etag != nil || modified != nil) | \(s[0].title.prefix(50))")
        }
        let front = Front(merge(Desk(), replies, now: t))
        print("LIVE page of \(front.page.count): " + front.page.prefix(14).map { outletName($0.outlet) }.joined(separator: ", "))
        for k in Topic.allCases { print("LIVE topic \(k.label): \(front.page(k).count) stories") }
        for s in front.page where !front.coverage(s.link).isEmpty { print("LIVE group: " + front.coverage(s.link).map { "\(outletName($0.outlet)): \($0.title.prefix(60))" }.joined(separator: " / ")) }
    }
}
