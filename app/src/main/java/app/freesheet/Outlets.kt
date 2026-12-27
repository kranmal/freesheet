package app.freesheet

import app.freesheet.Topic.*

enum class Topic(val label: String) {
    UK("UK"), WORLD("World"), INDIA("India"), TECH("Tech"), SPORT("Sport"), BUSINESS("Business"), STOCKS("Stocks"),
    MONEY("Money"), CRYPTO("Crypto"), METALS("Metals"), SCIENCE("Science"), HOW_TO("How-to"),
}

/**
 * One feed from a news outlet. An outlet with several feeds has several entries with the same [name], told apart
 * by [section]. [pictures] is false where the outlet says its pictures are not covered by its reuse terms,
 * [summary] is false where only the headline and link should be shown.
 */
data class Outlet(
    val id: String,
    val name: String,
    val feed: String,
    val topics: Set<Topic> = emptySet(),
    val section: String = "Main",
    val pictures: Boolean = true,
    val summary: Boolean = true,
    /** Categories for the labels the feed puts on each story, for feeds that cover everything. */
    val labels: Map<String, Topic> = emptyMap(),
    /** Its stories are written by AI from other outlets' reporting, which the app says wherever they appear. */
    val aiWritten: Boolean = false,
    /** Links in the feed that lead to something other than a story, such as a sign-up form. */
    val skip: Regex? = null,
    /** Set where a licence lets the app show the outlet's stories in full, which also makes them readable offline. */
    val licence: Licence? = null,
)

data class Licence(val name: String, val link: String)

/** Outlets that showed no paywall when tested on 27 December 2026 and whose terms allow personal use of the feed. */
val OUTLETS = listOf(
    // BBC terms let people use its feeds unchanged and credited. Its photos need permission.
    Outlet("bbc-uk", "BBC News", "https://feeds.bbci.co.uk/news/uk/rss.xml", setOf(UK), "UK", pictures = false),
    Outlet("bbc-world", "BBC News", "https://feeds.bbci.co.uk/news/world/rss.xml", setOf(WORLD), "World", pictures = false),
    Outlet("bbc-business", "BBC News", "https://feeds.bbci.co.uk/news/business/rss.xml", setOf(BUSINESS), "Business", pictures = false),
    Outlet("bbc-tech", "BBC News", "https://feeds.bbci.co.uk/news/technology/rss.xml", setOf(TECH), "Tech", pictures = false),
    Outlet("bbc-science", "BBC News", "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", setOf(SCIENCE), "Science", pictures = false),
    Outlet("bbc-sport", "BBC Sport", "https://feeds.bbci.co.uk/sport/rss.xml", setOf(SPORT), pictures = false),
    Outlet("fullfact", "Full Fact", "https://fullfact.org/feed/", setOf(UK)),
    Outlet("conversation", "The Conversation", "https://theconversation.com/uk/articles.atom", pictures = false),
    Outlet("conversation-uk", "The Conversation", "https://theconversation.com/uk/politics/articles.atom", setOf(UK), "Politics", pictures = false),
    Outlet("conversation-business", "The Conversation", "https://theconversation.com/uk/business/articles.atom", setOf(BUSINESS), "Business", pictures = false),
    // Each story page viewed carries this licence. It excludes pictures, and commercial use.
    Outlet(
        "opendemocracy", "openDemocracy", "https://www.opendemocracy.net/feed/", setOf(UK, WORLD),
        licence = Licence("CC BY-NC 4.0", "https://creativecommons.org/licenses/by-nc/4.0/"),
    ),
    // Open Government Licence.
    Outlet("govuk", "GOV.UK", "https://www.gov.uk/search/news-and-communications.atom", setOf(UK)),
    // Its terms page says new terms are on the way, so only headlines and links until they appear.
    Outlet("nationcymru", "Nation.Cymru", "https://nation.cymru/feed/", setOf(UK), pictures = false, summary = false),
    Outlet("euronews", "Euronews", "https://www.euronews.com/rss", setOf(WORLD)),
    Outlet("euronews-business", "Euronews", "https://www.euronews.com/rss?level=vertical&name=business", setOf(BUSINESS), "Business"),
    Outlet("france24", "France 24", "https://www.france24.com/en/rss", setOf(WORLD)),
    Outlet("france24-uk", "France 24", "https://www.france24.com/en/tag/united-kingdom/rss", setOf(UK), "UK"),
    Outlet("france24-sport", "France 24", "https://www.france24.com/en/sport/rss", setOf(SPORT), "Sport"),
    Outlet("france24-business", "France 24", "https://www.france24.com/en/business-tech/rss", setOf(BUSINESS), "Business"),
    Outlet("rnz", "RNZ", "https://www.rnz.co.nz/rss/national.xml", setOf(WORLD)),
    Outlet("rnz-sport", "RNZ", "https://www.rnz.co.nz/rss/sport.xml", setOf(SPORT), "Sport"),
    Outlet("rnz-business", "RNZ", "https://www.rnz.co.nz/rss/business.xml", setOf(BUSINESS), "Business"),
    Outlet(
        "globalvoices", "Global Voices", "https://globalvoices.org/feed/", setOf(WORLD), pictures = false,
        licence = Licence("CC BY 3.0", "https://creativecommons.org/licenses/by/3.0/"),
    ),
    Outlet(
        "pollar", "Pollar", "https://pollar.news/en/feed.xml", aiWritten = true,
        labels = mapOf(
            "Sport" to SPORT, "Business" to BUSINESS, "Economy" to BUSINESS, "AI & Tech" to TECH, "Climate" to SCIENCE,
            "Geopolitics" to WORLD, "Diplomacy" to WORLD, "Conflicts" to WORLD, "Government" to WORLD, "Domestic" to WORLD,
        ),
    ),
    // Its feed page allows personal, non-commercial use and asks to be credited by this name. Its business feed is
    // left out because it leads to NDTV Profit, which sells subscriptions.
    Outlet("ndtv-india", "NDTV.com", "https://feeds.feedburner.com/ndtvnews-india-news", setOf(INDIA), "India"),
    Outlet("bbc-india", "BBC News", "https://feeds.bbci.co.uk/news/world/asia/india/rss.xml", setOf(INDIA), "India", pictures = false),
    Outlet("france24-india", "France 24", "https://www.france24.com/en/tag/india/rss", setOf(INDIA), "India"),
    Outlet(
        "globalvoices-india", "Global Voices", "https://globalvoices.org/-/world/south-asia/india/feed/", setOf(INDIA), "India", pictures = false,
        licence = Licence("CC BY 3.0", "https://creativecommons.org/licenses/by/3.0/"),
    ),
    // CC BY-ND 4.0 for its stories; pictures carry their own licences.
    Outlet("mongabay-india", "Mongabay India", "https://india.mongabay.com/feed/", setOf(INDIA, SCIENCE), pictures = false),
    Outlet("euronews-markets", "Euronews", "https://www.euronews.com/rss?level=tag&name=markets", setOf(STOCKS), "Markets"),
    Outlet("npr", "NPR", "https://feeds.npr.org/1001/rss.xml", setOf(WORLD)),
    Outlet("npr-sport", "NPR", "https://feeds.npr.org/1055/rss.xml", setOf(SPORT), "Sport"),
    Outlet("npr-business", "NPR", "https://feeds.npr.org/1006/rss.xml", setOf(BUSINESS), "Business"),
    Outlet("pbs", "PBS News", "https://www.pbs.org/newshour/feeds/rss/headlines", setOf(WORLD)),
    Outlet("pbs-economy", "PBS News", "https://www.pbs.org/newshour/feeds/rss/economy", setOf(BUSINESS), "Economy"),
    Outlet("propublica", "ProPublica", "https://www.propublica.org/feeds/propublica/main", setOf(WORLD), pictures = false, summary = false),
    Outlet("techcrunch", "TechCrunch", "https://techcrunch.com/feed/", setOf(TECH)),
    Outlet("techcrunch-crypto", "TechCrunch", "https://techcrunch.com/category/cryptocurrency/feed/", setOf(CRYPTO), "Crypto"),
    // Its terms ask that its feed is used only in a feed reader, which this is.
    Outlet("theblock", "The Block", "https://www.theblock.co/rss.xml", setOf(CRYPTO)),
    Outlet("protos", "Protos", "https://protos.com/feed/", setOf(CRYPTO)),
    Outlet("cryptonews", "crypto.news", "https://crypto.news/feed/", setOf(CRYPTO)),
    // Personal, non-commercial use only for these two, so headlines and links. The first also sends report sign-ups.
    Outlet(
        "investingnews", "Investing News Network", "https://investingnews.com/feed/", setOf(METALS), pictures = false, summary = false,
        skip = Regex("/free-report|outlook/?$"),
    ),
    Outlet("canadianmining", "Canadian Mining Journal", "https://www.canadianminingjournal.com/feed/", setOf(METALS), pictures = false, summary = false),
    Outlet("engadget", "Engadget", "https://www.engadget.com/rss.xml", setOf(TECH)),
    Outlet("bleepingcomputer", "BleepingComputer", "https://www.bleepingcomputer.com/feed/", setOf(TECH)),
    Outlet("moneysavingexpert", "MoneySavingExpert", "https://www.moneysavingexpert.com/news/feeds/news.rss", setOf(MONEY)),
    Outlet("moneytothemasses", "Money To The Masses", "https://moneytothemasses.com/feed", setOf(MONEY)),
    Outlet("sciencedaily", "ScienceDaily", "https://www.sciencedaily.com/rss/top/science.xml", setOf(SCIENCE)),
    Outlet("nasa", "NASA", "https://www.nasa.gov/feed/", setOf(SCIENCE)),
    Outlet("carbonbrief", "Carbon Brief", "https://www.carbonbrief.org/feed/", setOf(SCIENCE)),
    Outlet("grist", "Grist", "https://grist.org/feed/", setOf(SCIENCE), pictures = false),
)

private val byId = OUTLETS.associateBy { it.id }

/** The outlets by name, each with all its feeds. */
val PUBLISHERS: Map<String, List<Outlet>> = OUTLETS.groupBy { it.name }

fun outletName(id: String): String = byId[id]?.name ?: id
fun licenceOf(id: String): Licence? = byId[id]?.licence
fun isAiWritten(id: String): Boolean = byId[id]?.aiWritten == true

data class Story(
    val outlet: String,
    val title: String,
    val link: String,
    val summary: String,
    val picture: String?,
    /** When the outlet published it, in milliseconds; null if the feed does not say. */
    val time: Long?,
    /** From the feed's own labels. The feed's categories are added by [topicsOf]. */
    val topics: Set<Topic> = emptySet(),
    /** The whole story, only from outlets with a [Licence]. See [FeedParser.fullText]. */
    val body: String = "",
    /** Who wrote it, as the credit should read. Only set with [body]. */
    val author: String = "",
)

private val CRYPTO_WORDS = Regex("""\b(bitcoin|crypto(currency|currencies)?|ethereum|stablecoins?|blockchain|dogecoin|XRP)\b""", RegexOption.IGNORE_CASE)

/** Gold and silver only next to a market word, or every medal and wedding would count. */
private val METAL_WORDS = Regex(
    """\b((gold|silver|platinum) (prices?|bullion|bars?|miners?|mines?|mining|reserves|rally|futures|markets?|stocks|demand|climbs|slips|hits (a )?(new )?record)""" +
        """|prices? of (gold|silver|platinum|copper)|bullion|precious metals?|palladium|copper|lithium(?![- ]ion)|rare[- ]earths?|critical minerals?|iron ore|nickel|cobalt|uranium)\b""",
    RegexOption.IGNORE_CASE,
)

/** Not fish stocks, or a shop that stocks something. "Shares" only counts where a price moves, or every shared photo would. */
private val STOCK_WORDS = Regex(
    """\b(FTSE|Dow Jones|Nasdaq|S&P 500|Wall Street|Sensex|(?-i:Nifty)|Nikkei|stock (markets?|exchanges?)|equities|IPOs?""" +
        """|(?<!\b(fish|cod|food|blood|vaccine|fuel|housing) )stocks(?! (up|shelves|of)\b)""" +
        """|shares (rise|fall|jump|slump|soar|tumble|drop|slide|surge|sink|climb|plunge|rally|gain|dip|up|down|hit|mixed)|share prices?)\b""",
    RegexOption.IGNORE_CASE,
)

/** Guides to savings accounts, which belong under Money. */
private val ISA_WORDS = Regex("""\b(ISAs?|JISAs?|[Ss]tocks and [Ss]hares)\b""")

/** Advice added after the news in a headline, such as "Firm hacked – how to protect your data". */
private val ADVICE_WORDS = Regex("""[-–—:] how to\b""", RegexOption.IGNORE_CASE)

private val INDIA_WORDS = Regex("""\b(India|New Delhi|Mumbai|Modi)\b""")

/** Categories come from the feed a story arrived in. Few free outlets have a feed for some of them, so words count too. */
fun topicsOf(s: Story): Set<Topic> {
    val fromFeed = byId[s.outlet]?.topics.orEmpty() + s.topics
    val fromWords = listOf(CRYPTO to CRYPTO_WORDS, METALS to METAL_WORDS, STOCKS to STOCK_WORDS, INDIA to INDIA_WORDS)
    val howTo = setOfNotNull(HOW_TO.takeIf { isGuide(s.title) || ADVICE_WORDS.containsMatchIn(s.title) })
    val all = fromFeed + howTo + fromWords.filter { (_, words) -> words.containsMatchIn(s.title) }.map { it.first }
    // Crypto roundups, lists of mining shares and savings guides have their own tabs, and would crowd out the stock market.
    return if (CRYPTO in all || METALS in all || ISA_WORDS.containsMatchIn(s.title)) all - STOCKS else all
}