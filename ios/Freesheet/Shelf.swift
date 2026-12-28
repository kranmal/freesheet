import Foundation

let editionSize = 12
private let editionHour = 7

/// A short list of stories with an end. `day` counts days since 1970, `at` is when the stories were collected.
struct Edition: Codable, Equatable {
    var day: Int
    var at: Int
    var stories: [Story]
}

/// What is kept for later: saved stories, newest first, and the latest morning edition.
struct Shelf: Codable, Equatable {
    var saved: [Story] = []
    var edition: Edition?
    /// Whether to make an edition every morning.
    var mornings = true
    /// 0, 1 or 2, for stories shown in full.
    var textSize = 0

    func isSaved(_ link: String) -> Bool { saved.contains { $0.link == link } }

    mutating func toggle(_ s: Story) {
        if isSaved(s.link) { saved.removeAll { $0.link == s.link } } else { saved.insert(s, at: 0) }
    }

    func find(_ link: String) -> Story? { (saved + (edition?.stories ?? [])).first { $0.link == link } }

    /// True from 07:00 until the day's edition exists.
    func editionDue(_ now: Int, _ calendar: Calendar) -> Bool {
        mornings && edition?.day != today(now, calendar) && calendar.component(.hour, from: date(now)) >= editionHour
    }
}

extension Shelf {
    /// Reads files from other versions too: what is missing keeps its first value.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        saved = try c.decodeIfPresent([Story].self, forKey: .saved) ?? []
        edition = try c.decodeIfPresent(Edition.self, forKey: .edition)
        mornings = try c.decodeIfPresent(Bool.self, forKey: .mornings) ?? true
        textSize = min(max(try c.decodeIfPresent(Int.self, forKey: .textSize) ?? 0, 0), 2)
    }
}

func date(_ milliseconds: Int) -> Date { Date(timeIntervalSince1970: Double(milliseconds) / 1000) }
func milliseconds(_ date: Date = .now) -> Int { Int((date.timeIntervalSince1970 * 1000).rounded(.down)) }

/// Days since 1970 on the calendar's own dates.
func today(_ now: Int, _ calendar: Calendar) -> Int {
    let when = date(now)
    return Int(((when.timeIntervalSince1970 + Double(calendar.timeZone.secondsFromGMT(for: when))) / 86_400).rounded(.down))
}

/// Milliseconds until the next 07:00.
func untilMorning(_ now: Int, _ calendar: Calendar) -> Int {
    let next = calendar.nextDate(after: date(now), matching: DateComponents(hour: editionHour, minute: 0, second: 0), matchingPolicy: .nextTime)
    return next.map { milliseconds($0) - now } ?? 24 * hour
}

/// The first twelve stories of Today, in its order, without how-to guides or any already opened or in the last edition.
/// `front` must hold only what the reader wants, as `without` gives. Nil if there is nothing recent to make it from.
func makeEdition(_ front: Front, _ choices: Choices, last: Edition?, now: Int, _ calendar: Calendar) -> Edition? {
    guard let at = front.checked, (0...hour).contains(now - at) else { return nil }
    let had = Set((last?.stories ?? []).map(\.link))
    let picked = front.page.filter { !had.contains($0.link) && !isGuide($0.title) && !choices.wasOpened($0) }.prefix(editionSize)
    return picked.isEmpty ? nil : Edition(day: today(now, calendar), at: at, stories: Array(picked))
}
