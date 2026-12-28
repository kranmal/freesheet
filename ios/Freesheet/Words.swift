import Foundation

/// A regular expression that is known to be right when the app is built.
struct Rx: @unchecked Sendable {
    struct Options: OptionSet {
        let rawValue: Int
        static let caseInsensitive = Options(rawValue: 1)
        static let dotAll = Options(rawValue: 2)
    }

    private let regex: NSRegularExpression

    init(_ pattern: String, _ options: Options = []) {
        var flags: NSRegularExpression.Options = []
        if options.contains(.caseInsensitive) { flags.insert(.caseInsensitive) }
        if options.contains(.dotAll) { flags.insert(.dotMatchesLineSeparators) }
        do {
            regex = try NSRegularExpression(pattern: pattern, options: flags)
        } catch {
            preconditionFailure("Bad pattern: \(pattern)")
        }
    }

    func found(in text: String) -> Bool {
        regex.firstMatch(in: text, range: NSRange(location: 0, length: text.utf16.count)) != nil
    }

    /// The groups of every match. The first is the whole match; one that took no part is empty.
    func matches(in text: String) -> [[String]] {
        let whole = text as NSString
        return regex.matches(in: text, range: NSRange(location: 0, length: whole.length)).map { groups($0, whole) }
    }

    func replace(_ text: String, with other: String) -> String {
        regex.stringByReplacingMatches(
            in: text, range: NSRange(location: 0, length: text.utf16.count),
            withTemplate: NSRegularExpression.escapedTemplate(for: other)
        )
    }

    func replace(_ text: String, _ change: ([String]) -> String) -> String {
        let whole = text as NSString
        var result = ""
        var end = 0
        for match in regex.matches(in: text, range: NSRange(location: 0, length: whole.length)) {
            result += whole.substring(with: NSRange(location: end, length: match.range.location - end))
            result += change(groups(match, whole))
            end = match.range.location + match.range.length
        }
        return result + whole.substring(from: end)
    }

    private func groups(_ match: NSTextCheckingResult, _ whole: NSString) -> [String] {
        (0..<match.numberOfRanges).map { i in
            let range = match.range(at: i)
            return range.location == NSNotFound ? "" : whole.substring(with: range)
        }
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }

    /// The part before the first `mark`, or all of it if there is none.
    func before(_ mark: String) -> String {
        guard let range = range(of: mark, options: .literal) else { return self }
        return String(self[..<range.lowerBound])
    }

    /// The part after the first `mark`, or nil if there is none.
    func after(_ mark: String) -> String? {
        guard let range = range(of: mark, options: .literal) else { return nil }
        return String(self[range.upperBound...])
    }
}

extension Sequence {
    /// Groups that keep the order in which their keys first came.
    func grouped<Key: Hashable>(_ key: (Element) -> Key) -> [(key: Key, items: [Element])] {
        var places: [Key: Int] = [:]
        var groups: [(key: Key, items: [Element])] = []
        for item in self {
            let k = key(item)
            if let place = places[k] {
                groups[place].items.append(item)
            } else {
                places[k] = groups.count
                groups.append((k, [item]))
            }
        }
        return groups
    }

    /// The first of each kind, in order.
    func distinct<Key: Hashable>(by key: (Element) -> Key) -> [Element] {
        var seen = Set<Key>()
        return filter { seen.insert(key($0)).inserted }
    }

    /// Highest first. Items with the same value keep their order, which Swift's own sort does not promise.
    func sortedDown<Value: Comparable>(by value: (Element) -> Value) -> [Element] {
        let ranked: [(place: Int, value: Value, item: Element)] = enumerated().map { ($0.offset, value($0.element), $0.element) }
        return ranked.sorted { a, b in a.value == b.value ? a.place < b.place : a.value > b.value }.map { $0.item }
    }
}
