import Foundation

/// How alike two stories, or two groups of them, must be on average to count as the same event. Set on 804 real
/// stories: below 0.36 different events started to be joined. A missed join does less harm than a wrong one.
let sameEvent = 0.36
private let apart = 48 * hour

private let common = Set("""
    a about after again against all also am amid among an and any are around as at back be because been before being
    between both but by can could day days did do does during each even ever every few first for from get gets go going had has have he her here
    him his how if in into is it its just last latest like live made make makes many may might more most much my near new news next no not
    now of off on one only or other our out over own people per report reports said say says see set she should since so some still story such
    take takes than that the their them then there these they this those through time to today told too two three four five under
    until up update us use very video want was watch way we week weeks well were what when where which while who why will with would year
    years yet you your
    """.split(whereSeparator: \.isWhitespace).map(String.init))
private let wordBreak = Rx(#"[^\p{L}\p{N}]+"#)
private let accent = Rx(#"\p{M}+"#)
private let possessive = Rx(#"['’]s\b"#)

/// The telling words of a text, with plurals and verb endings trimmed so "strikes" and "strike" agree.
func wordsOf(_ text: String) -> [String] {
    var plain = accent.replace(text.decomposedStringWithCanonicalMapping, with: "")
    for (from, to) in [("U.S.", "America"), ("US ", "America "), ("U.K.", "UK")] { plain = plain.replacingOccurrences(of: from, with: to) }
    return wordBreak.replace(possessive.replace(plain.lowercased(), with: ""), with: " ")
        .split(separator: " ").map(String.init)
        .filter { $0.count > 1 && !common.contains($0) }
        .map(stem)
}

private func stem(_ w: String) -> String {
    let n = w.count
    var s = w
    if n > 5 && w.hasSuffix("ies") {
        s = w.dropLast(3) + "y"
    } else if n > 6 && w.hasSuffix("ing") {
        s.removeLast(3)
    } else if n > 5 && (w.hasSuffix("ed") || w.hasSuffix("shes") || w.hasSuffix("ches") || w.hasSuffix("sses")) {
        s.removeLast(2)
    } else if n > 3 && w.hasSuffix("s") && !w.hasSuffix("ss") {
        s.removeLast()
    }
    if s.hasSuffix("e") { s.removeLast() }
    return s
}

/// Finds reports of the same event, on the phone. Each story becomes its telling words, where a word few stories
/// use counts for more. Returns a group number for the link of each story that has company.
func findGroups(_ stories: [Story], alike: Double = sameEvent, trace: ((Story, Story, Double) -> Void)? = nil) -> [String: Int] {
    let all = stories.distinct { $0.link }
    var numbers: [String: Int] = [:]
    // How many stories use each word.
    var spread: [Int] = []
    let counts = all.map { s in
        var c: [Int: Double] = [:]
        for (words, weight) in [(wordsOf(s.title), 2.0), (wordsOf(s.summary), 1.0)] {
            for word in words {
                let number = numbers[word] ?? spread.count
                if number == spread.count { numbers[word] = number; spread.append(0) }
                c[number, default: 0] += weight
            }
        }
        for number in c.keys { spread[number] += 1 }
        // In order, so the sums come out the same each time.
        return c.sorted { $0.key < $1.key }
    }
    // Repeating a word adds little, and each story ends up the same length whatever its outlet's style.
    let vectors = counts.map { c in
        let v = c.map { (word: $0.key, x: (1 + log($0.value)) * log(Double(all.count + 1) / Double(spread[$0.key]))) }
        let size = max(v.reduce(0) { $0 + $1.x * $1.x }.squareRoot(), 1e-9)
        return v.map { (word: $0.word, x: $0.x / size) }
    }
    var users = [[(story: Int, x: Double)]](repeating: [], count: spread.count)
    for (i, v) in vectors.enumerated() { for (word, x) in v { users[word].append((i, x)) } }

    var score = [[Int: Double]](repeating: [:], count: all.count)
    var pairs: [(i: Int, j: Int, x: Double)] = []
    for (i, v) in vectors.enumerated() {
        guard let a = all[i].time else { continue }
        var sums: [Int: (x: Double, shared: Int)] = [:]
        for (word, x) in v {
            for (j, y) in users[word].reversed() {
                if j <= i { break }
                sums[j, default: (0, 0)].x += x * y
                sums[j]!.shared += 1
            }
        }
        for (j, sum) in sums {
            // One word in common says little, however rare it is.
            guard let b = all[j].time, abs(a - b) <= apart, sum.shared >= 2 else { continue }
            score[i][j] = sum.x
            score[j][i] = sum.x
            if sum.x >= alike { pairs.append((i, j, sum.x)) }
            trace?(all[i], all[j], sum.x)
        }
    }

    // Join the most alike pair first. Whole groups are compared, so a chain of loose links cannot tie two events together.
    pairs.sort { ($1.x, $0.i, $0.j) < ($0.x, $1.i, $1.j) }
    var group = Array(all.indices)
    var members = all.indices.map { [$0] }
    for (i, j, _) in pairs where group[i] != group[j] {
        let a = members[group[i]], b = members[group[j]]
        let total = a.reduce(0) { sum, x in b.reduce(sum) { $0 + (score[x][$1] ?? 0) } }
        if total / Double(a.count * b.count) < alike { continue }
        members[group[j]] = []
        members[group[i]] = a + b
        for x in b { group[x] = group[i] }
    }
    var result: [String: Int] = [:]
    for (g, own) in members.enumerated() where own.count > 1 { for x in own { result[all[x].link] = g } }
    return result
}

/// Two parts of one organisation are one voice.
private func voice(_ s: Story) -> String {
    let name = outletName(s.outlet)
    return name.hasPrefix("BBC ") ? "BBC" : name
}

/// The reports in a group, leaving out AI rewrites, which add no reporting of their own.
func reportsIn(_ group: [Story]) -> [Story] { group.filter { !isAiWritten($0.outlet) } }

/// How many organisations did their own report.
func voicesIn(_ group: [Story]) -> Int { Set(reportsIn(group).map(voice)).count }

/// Worth comparing only if at least two organisations did their own report.
func isCoverage(_ group: [Story]) -> Bool { voicesIn(group) > 1 }
