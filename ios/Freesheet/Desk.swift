import Foundation

/// In milliseconds, like all times here.
let hour = 3_600_000
let keepFor = 72 * hour
private let keepSlowFor = 240 * hour
private let rareCountsAs = 20 * hour
private let pageSize = 80

// What moves a story up Today. The Topics screen explains these to the reader.
let followedHours = 6
let perOutletHours = 2
let mostExtraOutlets = 4

private func ageOf(_ s: Story, _ now: Int) -> Int { max(now - (s.time ?? (now - 24 * hour)), 0) }

/// The order of the front page: newest first, but each story already shown from an outlet
/// makes that outlet's next one count as `step` older (three hours, or a day on category pages), so no outlet can fill the page.
/// A story counts as newer by its `lift`.
/// Stories last for `keep`, but an outlet that publishes rarely keeps its newest for up to ten days.
func arrange(_ stories: [Story], now: Int, keep: Int = keepFor, step: Int = 3 * hour, lift: (Story) -> Int = { _ in 0 }) -> [Story] {
    struct Queue {
        let name: String
        var waiting: [(story: Story, age: Int)]
        var next = 0
        var shown = 0
    }
    // A rare outlet's older story counts as 20 hours old, or busy outlets would push it off the end.
    let kept = stories.sortedDown { -ageOf($0, now) }.grouped { outletName($0.outlet) }.map { name, all in
        var own = all.filter { ageOf($0, now) <= keep }
        if own.isEmpty { own = all.prefix(1).filter { ageOf($0, now) <= keepSlowFor } }
        let aged = own.map { s in
            let age = ageOf(s, now)
            return (story: s, age: (age > keep ? rareCountsAs : age) - lift(s))
        }
        return Queue(name: name, waiting: aged.sortedDown { -$0.age })
    }

    func order(_ first: Story?) -> [Story] {
        var queues = kept
        var page: [Story] = []
        var last: [Int] = []
        func add(_ q: Int, _ s: Story) {
            queues[q].shown += 1
            page.append(s)
            last = last.suffix(1) + [q]
        }
        if let first, let q = queues.firstIndex(where: { $0.name == outletName(first.outlet) }) {
            if let place = queues[q].waiting.firstIndex(where: { $0.story == first }) { queues[q].waiting.remove(at: place) }
            add(q, first)
        }
        while page.count < pageSize {
            // Two in a row is the most an outlet gets while any other still has a story.
            let resting = last.count == 2 && last[0] == last[1] ? last[0] : nil
            let waiting = queues.indices.filter { queues[$0].next < queues[$0].waiting.count }
            let others = waiting.filter { $0 != resting }
            func place(_ q: Int) -> Int { queues[q].waiting[queues[q].next].age + step * queues[q].shown }
            guard let q = (others.isEmpty ? waiting : others).min(by: { place($0) < place($1) }) else { break }
            let story = queues[q].waiting[queues[q].next].story
            queues[q].next += 1
            add(q, story)
        }
        return page
    }

    let page = order(nil)
    // The top story is the first of the leading five that has a picture. The rest is ordered again around it.
    guard let lead = page.prefix(5).firstIndex(where: { $0.picture != nil }), lead > 0 else { return page }
    return order(page[lead])
}

/// How one outlet's feed is doing.
struct Health: Codable, Equatable {
    var lastGood: Int?
    var problem: String?
    var failures = 0
    var etag: String?
    var modified: String?
}

struct Desk: Codable, Equatable {
    /// Everything recent the outlets sent. `Front.page` is the part of it on the front page.
    var stories: [Story] = []
    var health: [String: Health] = [:]
    var checked: Int?
    var since: Int?
    /// Which stories are about the same event: a group number for each link that has company.
    var groups: [String: Int] = [:]
    var loading = false
    var offline = false
    /// Topics the reader follows, which come higher on the All page.
    var following: Set<Topic> = []

    // The rest is only true while the app runs, or is kept with the reader's choices.
    private enum CodingKeys: CodingKey { case stories, health, checked, since, groups }
}

/// The pages made from a desk. This takes a moment, so it is done once for each desk, away from the screen.
struct Front: Equatable {
    var page: [Story] = []
    private var topicPages: [Topic: [Story]] = [:]
    private var groups: [String: Int] = [:]
    /// Groups of reports to compare, earliest first. Counted from the stories left, so switching an outlet off can end one.
    private var together: [Int: [Story]] = [:]
    private var following: Set<Topic> = []
    private(set) var checked: Int?

    init() {}

    init(_ desk: Desk) {
        groups = desk.groups
        following = desk.following
        checked = desk.checked
        // Each story once, with the categories of every feed it came in.
        let once = desk.stories.grouped(\.link).map { _, same in
            var story = same[0]
            story.topics = same.reduce(into: []) { $0.formUnion(topicsOf($1)) }
            return story
        }
        for (g, own) in once.filter({ desk.groups[$0.link] != nil }).grouped({ desk.groups[$0.link]! }) where isCoverage(own) {
            together[g] = own.sortedDown { -($0.time ?? 0) }
        }
        let now = desk.checked ?? 0
        page = arrange(joined(once), now: now, lift: lift)
        // A category page reaches back ten days, because some categories have little that is free.
        for topic in Topic.allCases {
            topicPages[topic] = arrange(joined(once.filter { $0.topics.contains(topic) }), now: now, keep: keepSlowFor, step: 24 * hour)
        }
    }

    func page(_ topic: Topic?) -> [Story] { topic.map { topicPages[$0] ?? [] } ?? page }

    /// All reports of the event `link` is about, or none if there is nothing to compare it with.
    func coverage(_ link: String) -> [Story] { groups[link].flatMap { together[$0] } ?? [] }

    /// One story stands for each group: the newest report on this page.
    private func joined(_ stories: [Story]) -> [Story] {
        let grouped = stories.filter { !coverage($0.link).isEmpty }
        let single = stories.filter { coverage($0.link).isEmpty }
        return single + grouped.grouped { groups[$0.link]! }.compactMap { g, own in
            let here = reportsIn(own)
            return (here.isEmpty ? reportsIn(together[g] ?? []) : here).sortedDown { $0.time ?? 0 }.first
        }
    }

    /// The topics that lift a story, counting every report it stands for.
    func followed(_ s: Story) -> [Topic] {
        if following.isEmpty { return [] }
        let all = coverage(s.link).reduce(s.topics) { $0.union($1.topics) }
        return Topic.allCases.filter { all.contains($0) && following.contains($0) }
    }

    private func lift(_ s: Story) -> Int {
        let others = min(max(voicesIn(coverage(s.link)) - 1, 0), mostExtraOutlets)
        return hour * ((followed(s).isEmpty ? 0 : followedHours) + others * perOutletHours)
    }
}

enum Reply: Equatable {
    case fresh([Story], etag: String?, modified: String?)
    case unchanged
    case failed(String, noNetwork: Bool)
}

/// Combines what the outlets answered with what was there before. Pure, so it can be tested.
func merge(_ before: Desk, _ replies: [String: Reply], now: Int) -> Desk {
    // With no connection every outlet fails at once. That is the phone's problem, not theirs.
    let offline = !replies.isEmpty && replies.values.allSatisfy { if case .failed(_, noNetwork: true) = $0 { true } else { false } }
    var desk = before
    desk.loading = false
    desk.offline = offline
    if offline { return desk }
    var stories = Dictionary(grouping: before.stories, by: \.outlet)
    for (id, reply) in replies {
        var health = desk.health[id] ?? Health()
        switch reply {
        case let .fresh(new, etag, modified):
            stories[id] = new
            health = Health(lastGood: now, failures: health.failures, etag: etag, modified: modified)
        case .unchanged:
            health.lastGood = now
            health.problem = nil
        case let .failed(reason, _):
            health.problem = reason
            health.failures += 1
        }
        desk.health[id] = health
    }
    // In the order the outlets are listed, so the same news always gives the same page.
    let places = Dictionary(uniqueKeysWithValues: outlets.enumerated().map { ($1.id, $0) })
    desk.stories = stories.sorted { (places[$0.key] ?? .max, $0.key) < (places[$1.key] ?? .max, $1.key) }
        .flatMap(\.value).filter { ageOf($0, now) <= keepSlowFor }
    desk.checked = now
    desk.since = before.since ?? now
    desk.groups = findGroups(desk.stories)
    return desk
}
