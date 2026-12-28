import Foundation

/// A story the user said asked them to pay.
struct Report: Codable, Hashable {
    var link: String
    var outlet: String
    var title: String
    var time: Int
}

/// What the user decided. Kept apart from the stories, which come and go. Outlets are named as in `publishers`.
struct Choices: Codable, Equatable {
    var off: Set<String> = []
    /// Newest first.
    var reports: [Report] = []
    /// Which stories were opened at each outlet, as numbers made from their links, so this is no readable history.
    var opened: [String: Set<Int32>] = [:]
    var following: Set<Topic> = []
    /// Words and phrases that hide a story, in the order they were added.
    var hidden: [String] = []

    var openedCount: Int { opened.values.reduce(0) { $0 + $1.count } }

    func isOn(_ outlet: String) -> Bool { !off.contains(outlet) }
    func isReported(_ link: String) -> Bool { reports.contains { $0.link == link } }
    func wasOpened(_ s: Story) -> Bool { opened[outletName(s.outlet)]?.contains(number(s.link)) == true }

    mutating func turn(_ outlet: String, on: Bool) {
        if on { off.remove(outlet) } else { off.insert(outlet) }
    }

    mutating func follow(_ topic: Topic, on: Bool) {
        if on { following.insert(topic) } else { following.remove(topic) }
    }

    /// Ignores a word that is empty, too short to be safe, or already there.
    mutating func hide(_ word: String) {
        let w = String(word.split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(40)).trimmed
        if canHide(w) && !hidden.contains(where: { plain($0) == plain(w) }) { hidden.append(w) }
    }

    mutating func stopHiding(_ word: String) { hidden.removeAll { $0 == word } }

    mutating func open(_ s: Story) { opened[outletName(s.outlet), default: []].insert(number(s.link)) }

    mutating func report(_ s: Story, now: Int) {
        if !isReported(s.link) { reports.insert(Report(link: s.link, outlet: outletName(s.outlet), title: s.title, time: now), at: 0) }
    }

    mutating func undo(_ link: String) { reports.removeAll { $0.link == link } }
}

extension Choices {
    /// Reads files from other versions too: what is missing keeps its first value.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        off = try c.decodeIfPresent(Set<String>.self, forKey: .off) ?? []
        reports = try c.decodeIfPresent([Report].self, forKey: .reports) ?? []
        opened = try c.decodeIfPresent([String: Set<Int32>].self, forKey: .opened) ?? [:]
        following = try topics(c.decodeIfPresent([String].self, forKey: .following))
        hidden = try c.decodeIfPresent([String].self, forKey: .hidden) ?? []
    }
}

/// Topics by name, without any this version does not know.
func topics(_ names: [String]?) -> Set<Topic> { Set((names ?? []).compactMap(Topic.init(rawValue:))) }

/// A number for a link that stays the same from one day to the next, which Swift's own hash does not.
private func number(_ link: String) -> Int32 { link.utf16.reduce(0) { 31 &* $0 &+ Int32($1) } }

/// One letter alone would hide far too much.
func canHide(_ word: String) -> Bool { word.trimmed.count > 1 && word.contains { $0.isLetter || $0.isNumber } }

private let marks = Rx(#"\p{M}+"#)
private func plain(_ text: String) -> String {
    marks.replace(text.decomposedStringWithCanonicalMapping, with: "").replacingOccurrences(of: "\u{2019}", with: "'").lowercased()
}

/// Tells whether a story uses one of the words. Whole words only, so "war" leaves "warm" alone, but plurals count.
func hider(_ words: [String]) -> (Story) -> Bool {
    if words.isEmpty { return { _ in false } }
    let any = words.map { NSRegularExpression.escapedPattern(for: plain($0)) }.joined(separator: "|")
    let rx = Rx(#"(?<![\p{L}\p{N}])("# + any + #")(e?s)?(?![\p{L}\p{N}])"#)
    return { rx.found(in: plain($0.title + " \n " + $0.summary)) }
}

extension Desk {
    /// The desk as the reader wants it: no outlets that are off, stories that asked for payment or hidden words.
    func without(_ c: Choices) -> Desk {
        let reported = Set(c.reports.map(\.link))
        let hides = hider(c.hidden)
        var desk = self
        desk.stories = stories.filter { c.isOn(outletName($0.outlet)) && !reported.contains($0.link) && !hides($0) }
        desk.following = c.following
        return desk
    }
}
