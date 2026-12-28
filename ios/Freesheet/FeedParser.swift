import Foundation

let heading: Character = "\u{1}"
let bullet: Character = "\u{2}"
let quote: Character = "\u{3}"

/// Reads RSS and Atom feeds into stories. Only https links are kept.
enum FeedParser {
    struct NotAFeed: Error {}

    static func parse(_ data: Data, _ outlet: Outlet) throws -> [Story] {
        let reader = Reader(outlet)
        let parser = XMLParser(data: data)
        parser.shouldProcessNamespaces = true
        // Feeds have no need of outside files, so never fetch any.
        parser.shouldResolveExternalEntities = false
        parser.externalEntityResolvingPolicy = .never
        parser.delegate = reader
        guard parser.parse() else { throw NotAFeed() }
        return reader.stories.distinct { $0.link }
    }

    private static let media = "http://search.yahoo.com/mrss/"

    private final class Reader: NSObject, XMLParserDelegate {
        private let outlet: Outlet
        var stories: [Story] = []
        private var text = ""
        private var depth = 0
        private var itemDepth = -1
        private var title = ""
        private var link = ""
        private var short = ""
        private var long = ""
        private var creator = ""
        private var published: Int?
        private var updated: Int?
        private var topics: Set<Topic> = []
        private var picture: String?
        private var pictureWidth = -1

        init(_ outlet: Outlet) { self.outlet = outlet }

        func parser(_ parser: XMLParser, didStartElement name: String, namespaceURI uri: String?, qualifiedName: String?, attributes a: [String: String]) {
            depth += 1
            if itemDepth < 0 {
                if name == "item" || name == "entry" {
                    itemDepth = depth
                    title = ""; link = ""; short = ""; long = ""; creator = ""
                    published = nil; updated = nil; topics = []; picture = nil; pictureWidth = -1
                }
                return
            }
            if depth == itemDepth + 1 { text = "" }
            let url = a["url"]
            let width = Int(a["width"] ?? "") ?? 0
            if name == "link", let href = a["href"] {
                if link.isEmpty && (a["rel"] ?? "alternate") == "alternate" { link = href }
            } else if name == "enclosure" && (a["type"] ?? "").hasPrefix("image/") {
                offer(url, 0)
            } else if uri == media && name == "thumbnail" {
                offer(url, width)
            } else if uri == media && name == "content" && isPicture(a, url) {
                offer(url, width)
            }
        }

        func parser(_ parser: XMLParser, foundCharacters string: String) {
            if itemDepth > 0 && depth > itemDepth { text += string }
        }

        func parser(_ parser: XMLParser, foundCDATA block: Data) {
            if itemDepth > 0 && depth > itemDepth { text += String(decoding: block, as: UTF8.self) }
        }

        func parser(_ parser: XMLParser, didEndElement name: String, namespaceURI uri: String?, qualifiedName: String?) {
            if itemDepth > 0 && depth == itemDepth + 1 && uri != media {
                let value = text.trimmed
                switch name {
                case "title": title = value
                case "link": if link.isEmpty { link = value }
                case "description", "summary": short = value
                case "encoded", "content": long = value
                case "creator": creator = value
                case "pubDate", "published", "date": published = published ?? parseTime(value)
                case "category": if let topic = outlet.labels[value] { topics.insert(topic) }
                case "updated": updated = parseTime(value)
                default: break
                }
            } else if depth == itemDepth {
                finish()
                itemDepth = -1
            }
            depth -= 1
        }

        private func offer(_ url: String?, _ width: Int) {
            if let url, url.hasPrefix("https://"), width > pictureWidth {
                picture = url
                pictureWidth = width
            }
        }

        private func isPicture(_ a: [String: String], _ url: String?) -> Bool {
            let type = a["type"] ?? ""
            if a["medium"] == "image" || type.hasPrefix("image/") { return true }
            guard type.isEmpty, a["medium"] == nil, let url else { return false }
            return pictureName.found(in: url)
        }

        private func finish() {
            guard let address = tidyLink(link) else { return }
            let headline = plainText(title)
            if headline.isEmpty || paidFor.found(in: headline) || signUp.found(in: headline) || outlet.skip?.found(in: address) == true { return }
            let body = plainText(short).count >= 20 ? short : long
            let full = outlet.licence != nil ? fullText(long) : ""
            var author = ""
            if !full.isEmpty {
                author = creditsIn(long)
                let writer = plainText(creator)
                if author.isEmpty && !writer.isEmpty { author = "Written by \(writer)" }
            }
            stories.append(Story(
                outlet: outlet.id,
                title: headline,
                link: address,
                // NASA's picture of the day arrives with the page's menu in place of a summary.
                summary: outlet.summary && !short.hasPrefix("APOD Science") ? summarise(body) : "",
                picture: outlet.pictures ? picture ?? pictureIn(short + long) : nil,
                time: published ?? updated,
                topics: topics,
                body: full,
                author: author
            ))
        }
    }

    /// The first real picture in the text. Some feeds hide a one-dot image there that only counts readers.
    private static func pictureIn(_ html: String) -> String? {
        for match in img.matches(in: html) where !oneDot.found(in: match[0]) {
            let address = decodeEntities(match[1])
            if address.hasPrefix("https://") && !counter.found(in: address) { return address }
        }
        return nil
    }

    private static let oneDot = Rx(#"\b(width|height)=["']?[01]["'\s/>]"#, .caseInsensitive)
    private static let counter = Rx(#"/tracking/|[-_/.]pixel\b"#, .caseInsensitive)
    private static let pictureName = Rx(#"\.(jpe?g|png|webp|avif)(\?|$)"#, .caseInsensitive)
    private static let img = Rx(#"<img\b[^>]*?\bsrc=["']([^"']+)["'][^>]*>"#, .caseInsensitive)
    private static let hidden = Rx(#"<(script|style|figure|figcaption)\b.*?</\1>"#, [.caseInsensitive, .dotAll])
    private static let tag = Rx("<[^>]*>")
    private static let space = Rx(#"[\s\u00A0]+"#)
    private static let entity = Rx("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});")
    private static let signOff = Rx(#"\s*(The post .{0,300} (appeared first|first appeared) on .*|Continue reading\W*|Read more\W*|\[(…|\.\.\.)\])$"#)
    private static let named = [
        "amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " ",
        "rsquo": "’", "lsquo": "‘", "rdquo": "”", "ldquo": "“", "ndash": "–", "mdash": "—",
        "hellip": "…", "pound": "£", "euro": "€", "eacute": "é", "egrave": "è", "copy": "©",
    ]

    static func decodeEntities(_ s: String) -> String {
        guard s.contains("&") else { return s }
        return entity.replace(s) { m in
            let e = m[1]
            let code: UInt32?
            if e.hasPrefix("#x") {
                code = UInt32(e.dropFirst(2), radix: 16)
            } else if e.hasPrefix("#") {
                code = UInt32(e.dropFirst())
            } else {
                return named[e] ?? m[0]
            }
            guard let code, code > 0, let scalar = Unicode.Scalar(code) else { return "" }
            return String(Character(scalar))
        }
    }

    /// Text without tags. Decoded twice because some feeds escape their entities twice.
    static func plainText(_ html: String) -> String {
        let bare = tag.replace(hidden.replace(html, with: " "), with: " ")
        return space.replace(decodeEntities(decodeEntities(bare)), with: " ").trimmed
    }

    private static let embed = Rx(#"<(iframe|svg|button|noscript)\b.*?</\1>"#, [.caseInsensitive, .dotAll])
    /// A box that offers an audio version, which openDemocracy puts before the story.
    private static let audio = Rx("<!--kg-card-begin: html-->(?:(?!<!--kg-card-end).)*?data-audio-gate.*?<!--kg-card-end: html-->", [.caseInsensitive, .dotAll])
    private static let aside = Rx(#"<p\b[^>]*class=["'][^"']*(wp-caption-text|originally-published)[^>]*>.*?</p>"#, .caseInsensitive)
    private static let quoted = Rx(#"<blockquote\b[^>]*>(.*?)</blockquote>"#, .caseInsensitive)
    private static let newLine = Rx(#"<p\b[^>]*>|<br\s*/?>"#, .caseInsensitive)
    private static let blockEnd = Rx(#"</?(p|div|ul|ol|li|h[1-6]|tr|hr|blockquote)\b[^>]*>|<br\s*/?>"#, .caseInsensitive)
    private static let head = Rx(#"<h[1-6]\b[^>]*>"#, .caseInsensitive)
    private static let item = Rx(#"<li\b[^>]*>"#, .caseInsensitive)
    private static let credit = Rx(#"<div class=["']text-credits-section["']>(.*?)</div>"#, [.caseInsensitive, .dotAll])
    /// Some stories are lent by a partner. The licence may not cover those, so they are not shown in full.
    private static let lent = Rx(#"\b(re)?(published|printed|posted|produced)\b[^.\n]{0,160}\b(permission|partnership|agreement)\b|\bco-published (with|by)\b|all rights reserved"#, .caseInsensitive)

    private static func creditsIn(_ html: String) -> String {
        credit.matches(in: html)
            .map { plainText($0[1]).replacingOccurrences(of: " ,", with: ",") }
            .filter { !$0.isEmpty }
            .joined(separator: ". ")
    }

    /// Every word of a story, one paragraph to a line. A line that is not plain text starts with `heading`, `bullet`
    /// or `quote`. Empty if the feed has only part of the story or the story is on loan from elsewhere.
    static func fullText(_ html: String) -> String {
        let marks: Set<Character> = [heading, bullet, quote]
        let whole = space.replace(html.before("<div class='gv-rss-footer'>"), with: " ")
        let words = [audio, hidden, embed, aside].reduce(whole) { $1.replace($0, with: " ") }
        let quotes = quoted.replace(words) { m in "\n\(quote)" + newLine.replace(m[1], with: "\n\(quote)") + "\n" }
        let marked = blockEnd.replace(item.replace(head.replace(quotes, with: "\n\(heading)"), with: "\n\(bullet)"), with: "\n")
        let lines = tag.replace(marked, with: "").split(separator: "\n").compactMap { line -> String? in
            let first = line.first { !$0.isWhitespace }
            let mark = first.flatMap { marks.contains($0) ? String($0) : nil } ?? ""
            let text = space.replace(decodeEntities(line.filter { !marks.contains($0) }), with: " ").trimmed
            return text.isEmpty ? nil : mark + text
        }
        let text = lines.joined(separator: "\n")
        return text.count < 1000 || lent.found(in: text) ? "" : text
    }

    static func summarise(_ html: String, limit: Int = 260) -> String {
        let text = signOff.replace(plainText(html), with: "").trimmed
        if text.count <= limit { return text }
        let start = text.prefix(limit + 1)
        var cut = text.prefix(limit)
        if let gap = start.lastIndex(of: " "), start.distance(from: start.startIndex, to: gap) > limit / 2 { cut = start[..<gap] }
        while let last = cut.last, " ,;:–-.".contains(last) { cut.removeLast() }
        return cut + "…"
    }

    /// Adverts sent as stories. "State-sponsored hackers" is news, so the word alone is not enough.
    private static let paidFor = Rx(#"\bsponsored\s*:|^\W*(sponsored|press release|partner content|advertorial)\b"#, .caseInsensitive)

    /// Requests to join the outlet's own mailing list. "Thousands sign up for army" and a published newsletter are news.
    private static let signUp = Rx(#"\b(sign[- ]up|subscribe) (for|to) (our\b|[^.:]{0,30}\bnewsletters?\b)"#, .caseInsensitive)

    /// The address without tracking labels, or nil if it is not a secure web address.
    static func tidyLink(_ raw: String) -> String? {
        var link = raw.trimmed
        if link.hasPrefix("http://") { link = "https://" + link.dropFirst(7) }
        if !link.hasPrefix("https://") || link.contains(where: \.isWhitespace) { return nil }
        let base = link.before("#")
        let kept = (base.after("?") ?? "").split(separator: "&").filter { !$0.hasPrefix("utm_") }
        return base.before("?") + (kept.isEmpty ? "" : "?" + kept.joined(separator: "&"))
    }

    private static let webTime = Rx(#"^(\d{4})-(\d\d)-(\d\d)T(\d\d):(\d\d)(?::(\d\d)(?:\.(\d{1,9}))?)?(Z|[+-]\d\d:?\d\d)$"#, .caseInsensitive)
    private static let mailTime = Rx(#"^(?:[a-z]+,\s*)?(\d{1,2})\s+([a-z]{3})\s+(\d{4}|\d\d)\s+(\d\d):(\d\d)(?::(\d\d))?\s+([a-z]{1,3}|[+-]\d\d:?\d\d)$"#, .caseInsensitive)
    private static let months = ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"]
    /// Hours from Greenwich.
    private static let zones = ["GMT": 0, "UTC": 0, "UT": 0, "Z": 0, "EST": -5, "EDT": -4, "CST": -6, "CDT": -5, "PST": -8, "PDT": -7, "BST": 1]

    /// Milliseconds since 1970, or nil if the text is not a time.
    static func parseTime(_ raw: String) -> Int? {
        let s = raw.trimmed
        if let m = webTime.matches(in: s).first {
            let thousandths = Int((m[7] + "000").prefix(3)) ?? 0
            return moment(Int(m[1]), Int(m[2]), Int(m[3]), m[4], m[5], m[6], m[8]).map { $0 + thousandths }
        }
        guard let m = mailTime.matches(in: s).first, let month = months.firstIndex(of: m[2].lowercased()), let year = Int(m[3]) else { return nil }
        return moment(year < 100 ? 2000 + year : year, month + 1, Int(m[1]), m[4], m[5], m[6], m[7])
    }

    private static func moment(_ year: Int?, _ month: Int?, _ day: Int?, _ hour: String, _ minute: String, _ second: String, _ zone: String) -> Int? {
        guard let year, let month, let day, let hour = Int(hour), let minute = Int(minute), let offset = offset(zone),
              (1...12).contains(month), day >= 1, hour < 24, minute < 60 else { return nil }
        let second = Int(second) ?? 0
        let leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        let lengths = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
        guard second < 60, day <= lengths[month - 1] else { return nil }
        let before = year - 1
        let days = before * 365 + before / 4 - before / 100 + before / 400 - 719_162 + lengths.prefix(month - 1).reduce(0, +) + day - 1
        return ((days * 24 + hour) * 60 + minute - offset) * 60_000 + second * 1000
    }

    /// Minutes from Greenwich.
    private static func offset(_ zone: String) -> Int? {
        if let hours = zones[zone.uppercased()] { return hours * 60 }
        let digits = zone.filter(\.isNumber)
        guard digits.count == 4, let number = Int(digits) else { return nil }
        let minutes = number / 100 * 60 + number % 100
        return zone.hasPrefix("-") ? -minutes : minutes
    }
}
