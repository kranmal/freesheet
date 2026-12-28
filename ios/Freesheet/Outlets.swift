import Foundation

enum Topic: String, CaseIterable, Codable, Hashable {
    case uk, world, india, tech, sport, business, stocks, money, crypto, metals, science, howTo

    var label: String {
        switch self {
        case .uk: "UK"
        case .howTo: "How-to"
        default: rawValue.prefix(1).uppercased() + rawValue.dropFirst()
        }
    }
}

struct Licence: Hashable {
    let name: String
    let link: String
}

/// One feed from a news outlet. An outlet with several feeds has several entries with the same `name`, told apart
/// by `section`. `pictures` is false where the outlet says its pictures are not covered by its reuse terms,
/// `summary` is false where only the headline and link should be shown.
struct Outlet {
    let id: String
    let name: String
    let feed: String
    var topics: Set<Topic> = []
    var section = "Main"
    var pictures = true
    var summary = true
    /// Categories for the labels the feed puts on each story, for feeds that cover everything.
    var labels: [String: Topic] = [:]
    /// Its stories are written by AI from other outlets' reporting, which the app says wherever they appear.
    var aiWritten = false
    /// Links in the feed that lead to something other than a story, such as a sign-up form.
    var skip: Rx?
    /// Set where a licence lets the app show the outlet's stories in full, which also makes them readable offline.
    var licence: Licence?

    init(
        _ id: String, _ name: String, _ feed: String, _ topics: Set<Topic> = [], section: String = "Main", pictures: Bool = true,
        summary: Bool = true, aiWritten: Bool = false, labels: [String: Topic] = [:], skip: Rx? = nil, licence: Licence? = nil
    ) {
        self.id = id; self.name = name; self.feed = feed; self.topics = topics; self.section = section
        self.pictures = pictures; self.summary = summary; self.aiWritten = aiWritten
        self.labels = labels; self.skip = skip; self.licence = licence
    }
}

/// Outlets that showed no paywall when tested on 27 December 2026 and whose terms allow personal use of the feed.
/// Keep in step with Outlets.kt in the Android app.
let outlets: [Outlet] = [
    // BBC terms let people use its feeds unchanged and credited. Its photos need permission.
    Outlet("bbc-uk", "BBC News", "https://feeds.bbci.co.uk/news/uk/rss.xml", [.uk], section: "UK", pictures: false),
    Outlet("bbc-world", "BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml", [.world], section: "World", pictures: false),
    Outlet("bbc-business", "BBC News", "https://feeds.bbci.co.uk/news/business/rss.xml", [.business], section: "Business", pictures: false),
    Outlet("bbc-tech", "BBC News", "https://feeds.bbci.co.uk/news/technology/rss.xml", [.tech], section: "Tech", pictures: false),
    Outlet("bbc-science", "BBC News", "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", [.science], section: "Science", pictures: false),
    Outlet("bbc-sport", "BBC Sport", "https://feeds.bbci.co.uk/sport/rss.xml", [.sport], pictures: false),
    Outlet("fullfact", "Full Fact", "https://fullfact.org/feed/", [.uk]),
    Outlet("conversation", "The Conversation", "https://theconversation.com/uk/articles.atom", pictures: false),
    Outlet("conversation-uk", "The Conversation", "https://theconversation.com/uk/politics/articles.atom", [.uk], section: "Politics", pictures: false),
    Outlet("conversation-business", "The Conversation", "https://theconversation.com/uk/business/articles.atom", [.business], section: "Business", pictures: false),
    // Each story page viewed carries this licence. It excludes pictures, and commercial use.
    Outlet(
        "opendemocracy", "openDemocracy", "https://www.opendemocracy.net/feed/", [.uk, .world],
        licence: Licence(name: "CC BY-NC 4.0", link: "https://creativecommons.org/licenses/by-nc/4.0/")
    ),
    // Open Government Licence.
    Outlet("govuk", "GOV.UK", "https://www.gov.uk/search/news-and-communications.atom", [.uk]),
    // Its terms page says new terms are on the way, so only headlines and links until they appear.
    Outlet("nationcymru", "Nation.Cymru", "https://nation.cymru/feed/", [.uk], pictures: false, summary: false),
    Outlet("euronews", "Euronews", "https://www.euronews.com/rss", [.world]),
    Outlet("euronews-business", "Euronews", "https://www.euronews.com/rss?level=vertical&name=business", [.business], section: "Business"),
    Outlet("france24", "France 24", "https://www.france24.com/en/rss", [.world]),
    Outlet("france24-uk", "France 24", "https://www.france24.com/en/tag/united-kingdom/rss", [.uk], section: "UK"),
    Outlet("france24-sport", "France 24", "https://www.france24.com/en/sport/rss", [.sport], section: "Sport"),
    Outlet("france24-business", "France 24", "https://www.france24.com/en/business-tech/rss", [.business], section: "Business"),
    Outlet("rnz", "RNZ", "https://www.rnz.co.nz/rss/national.xml", [.world]),
    Outlet("rnz-sport", "RNZ", "https://www.rnz.co.nz/rss/sport.xml", [.sport], section: "Sport"),
    Outlet("rnz-business", "RNZ", "https://www.rnz.co.nz/rss/business.xml", [.business], section: "Business"),
    Outlet(
        "globalvoices", "Global Voices", "https://globalvoices.org/feed/", [.world], pictures: false,
        licence: Licence(name: "CC BY 3.0", link: "https://creativecommons.org/licenses/by/3.0/")
    ),
    Outlet(
        "pollar", "Pollar", "https://pollar.news/en/feed.xml", aiWritten: true,
        labels: [
            "Sport": .sport, "Business": .business, "Economy": .business, "AI & Tech": .tech, "Climate": .science,
            "Geopolitics": .world, "Diplomacy": .world, "Conflicts": .world, "Government": .world, "Domestic": .world,
        ]
    ),
    // Its feed page allows personal, non-commercial use and asks to be credited by this name. Its business feed is
    // left out because it leads to NDTV Profit, which sells subscriptions.
    Outlet("ndtv-india", "NDTV.com", "https://feeds.feedburner.com/ndtvnews-india-news", [.india], section: "India"),
    Outlet("bbc-india", "BBC News", "https://feeds.bbci.co.uk/news/world/asia/india/rss.xml", [.india], section: "India", pictures: false),
    Outlet("france24-india", "France 24", "https://www.france24.com/en/tag/india/rss", [.india], section: "India"),
    Outlet(
        "globalvoices-india", "Global Voices", "https://globalvoices.org/-/world/south-asia/india/feed/", [.india], section: "India", pictures: false,
        licence: Licence(name: "CC BY 3.0", link: "https://creativecommons.org/licenses/by/3.0/")
    ),
    // CC BY-ND 4.0 for its stories; pictures carry their own licences.
    Outlet("mongabay-india", "Mongabay India", "https://india.mongabay.com/feed/", [.india, .science], pictures: false),
    Outlet("euronews-markets", "Euronews", "https://www.euronews.com/rss?level=tag&name=markets", [.stocks], section: "Markets"),
    Outlet("npr", "NPR", "https://feeds.npr.org/1001/rss.xml", [.world]),
    Outlet("npr-sport", "NPR", "https://feeds.npr.org/1055/rss.xml", [.sport], section: "Sport"),
    Outlet("npr-business", "NPR", "https://feeds.npr.org/1006/rss.xml", [.business], section: "Business"),
    Outlet("pbs", "PBS News", "https://www.pbs.org/newshour/feeds/rss/headlines", [.world]),
    Outlet("pbs-economy", "PBS News", "https://www.pbs.org/newshour/feeds/rss/economy", [.business], section: "Economy"),
    Outlet("propublica", "ProPublica", "https://www.propublica.org/feeds/propublica/main", [.world], pictures: false, summary: false),
    Outlet("techcrunch", "TechCrunch", "https://techcrunch.com/feed/", [.tech]),
    Outlet("techcrunch-crypto", "TechCrunch", "https://techcrunch.com/category/cryptocurrency/feed/", [.crypto], section: "Crypto"),
    // Its terms ask that its feed is used only in a feed reader, which this is.
    Outlet("theblock", "The Block", "https://www.theblock.co/rss.xml", [.crypto]),
    Outlet("protos", "Protos", "https://protos.com/feed/", [.crypto]),
    Outlet("cryptonews", "crypto.news", "https://crypto.news/feed/", [.crypto]),
    // Personal, non-commercial use only for these two, so headlines and links. The first also sends report sign-ups.
    Outlet(
        "investingnews", "Investing News Network", "https://investingnews.com/feed/", [.metals], pictures: false, summary: false,
        skip: Rx(#"/free-report|outlook/?$"#)
    ),
    Outlet("canadianmining", "Canadian Mining Journal", "https://www.canadianminingjournal.com/feed/", [.metals], pictures: false, summary: false),
    Outlet("engadget", "Engadget", "https://www.engadget.com/rss.xml", [.tech]),
    Outlet("bleepingcomputer", "BleepingComputer", "https://www.bleepingcomputer.com/feed/", [.tech]),
    Outlet("moneysavingexpert", "MoneySavingExpert", "https://www.moneysavingexpert.com/news/feeds/news.rss", [.money]),
    Outlet("moneytothemasses", "Money To The Masses", "https://moneytothemasses.com/feed", [.money]),
    Outlet("sciencedaily", "ScienceDaily", "https://www.sciencedaily.com/rss/top/science.xml", [.science]),
    Outlet("nasa", "NASA", "https://www.nasa.gov/feed/", [.science]),
    Outlet("carbonbrief", "Carbon Brief", "https://www.carbonbrief.org/feed/", [.science]),
    Outlet("grist", "Grist", "https://grist.org/feed/", [.science], pictures: false),
]

private let byId = Dictionary(uniqueKeysWithValues: outlets.map { ($0.id, $0) })

struct Publisher: Identifiable {
    let name: String
    let feeds: [Outlet]
    var id: String { name }
}

/// The outlets by name, each with all its feeds, in the order they are listed.
let publishers: [Publisher] = outlets.grouped { $0.name }.map { Publisher(name: $0.key, feeds: $0.items) }

func outletName(_ id: String) -> String { byId[id]?.name ?? id }
func licenceOf(_ id: String) -> Licence? { byId[id]?.licence }
func isAiWritten(_ id: String) -> Bool { byId[id]?.aiWritten == true }

struct Story: Codable, Hashable {
    var outlet: String
    var title: String
    var link: String
    var summary = ""
    var picture: String?
    /// When the outlet published it, in milliseconds since 1970; nil if the feed does not say.
    var time: Int?
    /// From the feed's own labels. The feed's categories are added by `topicsOf`.
    var topics: Set<Topic> = []
    /// The whole story, only from outlets with a `Licence`. See `FeedParser.fullText`.
    var body = ""
    /// Who wrote it, as the credit should read. Only set with `body`.
    var author = ""
}

private let cryptoWords = Rx(#"\b(bitcoin|crypto(currency|currencies)?|ethereum|stablecoins?|blockchain|dogecoin|XRP)\b"#, .caseInsensitive)

/// Gold and silver only next to a market word, or every medal and wedding would count.
private let metalWords = Rx(
    #"\b((gold|silver|platinum) (prices?|bullion|bars?|miners?|mines?|mining|reserves|rally|futures|markets?|stocks|demand|climbs|slips|hits (a )?(new )?record)"#
        + #"|prices? of (gold|silver|platinum|copper)|bullion|precious metals?|palladium|copper|lithium(?![- ]ion)|rare[- ]earths?|critical minerals?|iron ore|nickel|cobalt|uranium)\b"#,
    .caseInsensitive)

/// Not fish stocks, or a shop that stocks something. "Shares" only counts where a price moves, or every shared photo would.
private let stockWords = Rx(
    #"\b(FTSE|Dow Jones|Nasdaq|S&P 500|Wall Street|Sensex|(?-i:Nifty)|Nikkei|stock (markets?|exchanges?)|equities|IPOs?"#
        + #"|(?<!\b(fish|cod|food|blood|vaccine|fuel|housing) )stocks(?! (up|shelves|of)\b)"#
        + #"|shares (rise|fall|jump|slump|soar|tumble|drop|slide|surge|sink|climb|plunge|rally|gain|dip|up|down|hit|mixed)|share prices?)\b"#,
    .caseInsensitive)

/// Guides to savings accounts, which belong under Money.
private let isaWords = Rx(#"\b(ISAs?|JISAs?|[Ss]tocks and [Ss]hares)\b"#)

/// Advice added after the news in a headline, such as "Firm hacked – how to protect your data".
private let adviceWords = Rx(#"[-–—:] how to\b"#, .caseInsensitive)

private let indiaWords = Rx(#"\b(India|New Delhi|Mumbai|Modi)\b"#)

/// Headlines that open or present themselves as a guide. "Firm hacked: how to protect your data" is still news.
private let guide = Rx(#"^how to\b|\bhere[’']s (how to|what to do)\b|^(the )?\d+ (things|tips|(best |easy |simple )?ways)\b|\bguide (to|for)\b"#, .caseInsensitive)

func isGuide(_ title: String) -> Bool { guide.found(in: title) }

/// Categories come from the feed a story arrived in. Few free outlets have a feed for some of them, so words count too.
func topicsOf(_ s: Story) -> Set<Topic> {
    var all = (byId[s.outlet]?.topics ?? []).union(s.topics)
    if isGuide(s.title) || adviceWords.found(in: s.title) { all.insert(.howTo) }
    for (topic, words) in [(Topic.crypto, cryptoWords), (.metals, metalWords), (.stocks, stockWords), (.india, indiaWords)]
    where words.found(in: s.title) { all.insert(topic) }
    // Crypto roundups, lists of mining shares and savings guides have their own tabs, and would crowd out the stock market.
    if all.contains(.crypto) || all.contains(.metals) || isaWords.found(in: s.title) { all.remove(.stocks) }
    return all
}
