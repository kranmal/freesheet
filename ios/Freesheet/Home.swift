import BackgroundTasks
import Observation
import SwiftUI
import WidgetKit

private let freshFor = 15 * 60_000

/// What the screens and the morning job share. One for the whole app, so work in progress outlives the screen that asked for it.
@MainActor @Observable
final class Home {
    static let shared = Home()

    private(set) var desk = Desk(loading: true)
    private(set) var choices: Choices
    private(set) var shelf: Shelf
    /// The pages, without what the reader does not want.
    private(set) var front = Front()

    @ObservationIgnored private let deskFile = Store<Desk>(file: filesFolder.appending(path: "desk.json"))
    @ObservationIgnored private let choicesFile = Store<Choices>(file: filesFolder.appending(path: "choices.json"))
    @ObservationIgnored private let shelfFile = Store<Shelf>(file: filesFolder.appending(path: "shelf.json"))
    @ObservationIgnored private var loading: Task<Void, Never>?
    @ObservationIgnored private var drawing: Task<Void, Never>?
    @ObservationIgnored private var lastCheck: Task<Void, Never>?
    @ObservationIgnored private var fullCheck: Task<Void, Never>?

    private init() {
        choices = choicesFile.read() ?? Choices()
        shelf = shelfFile.read() ?? Shelf()
    }

    // MARK: What the reader decides

    func change(_ how: (inout Choices) -> Void) {
        var new = choices
        how(&new)
        if new == choices { return }
        // Opening a story changes no page, so the pages need not be made again.
        let same = new.off == choices.off && new.reports == choices.reports && new.following == choices.following && new.hidden == choices.hidden
        choices = new
        choicesFile.write(new)
        if !same { redraw() }
    }

    func changeShelf(_ how: (inout Shelf) -> Void) {
        let old = shelf
        how(&shelf)
        if shelf == old { return }
        shelfFile.write(shelf)
        if old.saved.map(\.picture) != shelf.saved.map(\.picture) || old.edition != shelf.edition {
            Task { await keepPictures() }
        }
    }

    /// The story with this link, if the phone still has it.
    func find(_ link: String) -> Story? { shelf.find(link) ?? desk.stories.first { $0.link == link } }

    // MARK: The news

    /// Reads the copy on the phone, without asking the outlets for anything.
    func load() async {
        if loading == nil {
            loading = Task {
                let file = deskFile
                let known = Set(outlets.map(\.id))
                let saved = await Task.detached { () -> Desk? in
                    guard var desk = file.read() else { return nil }
                    desk.stories.removeAll { !known.contains($0.outlet) }
                    desk.health = desk.health.filter { known.contains($0.key) }
                    return desk
                }.value
                if let saved {
                    desk = saved
                    redraw()
                    await drawing?.value
                } else {
                    desk.loading = false
                }
            }
        }
        await loading?.value
    }

    /// Checks the feeds of the outlets that are on. Without `force` it does nothing if they were checked in the last
    /// 15 minutes. With `added` it waits its turn, then checks only feeds that have been missed, such as those of an
    /// outlet just switched on. Returns when the check is over.
    func refresh(force: Bool, added: Bool = false) async {
        // A second check while one is running would only repeat it.
        if !added, let fullCheck { return await fullCheck.value }
        let before = lastCheck
        let task = Task {
            await before?.value
            await load()
            await check(force: force, added: added)
            if !added { fullCheck = nil }
        }
        lastCheck = task
        if !added { fullCheck = task }
        await task.value
    }

    private func check(force: Bool, added: Bool) async {
        let before = desk
        let now = milliseconds()
        func isFresh(_ time: Int?) -> Bool { time.map { (0...freshFor).contains(now - $0) } ?? false }
        let on = outlets.filter { choices.isOn($0.name) }
        let feeds = if added {
            on.filter { !isFresh(before.health[$0.id]?.lastGood) }
        } else if !force && isFresh(before.checked) {
            // Outlets that arrived with an update of the app need not wait for the next check.
            on.filter { before.health[$0.id] == nil }
        } else {
            on
        }
        if feeds.isEmpty { return }
        desk.loading = true
        // An unchanged reply is only useful if the stories it refers to are still here.
        // Stories that were not read in full must be sent again.
        let held = Set(before.stories.filter { licenceOf($0.outlet) == nil || !$0.body.isEmpty }.map(\.outlet))
        let file = deskFile
        // Time to finish, if the reader leaves the app meanwhile.
        let more = UIApplication.shared.beginBackgroundTask()
        let after = await Task.detached {
            let replies = await withTaskGroup(of: (String, Reply).self) { group in
                for outlet in feeds {
                    var health = before.health[outlet.id] ?? Health()
                    if !held.contains(outlet.id) { health.etag = nil; health.modified = nil }
                    group.addTask { [health] in (outlet.id, await fetchFeed(outlet, health)) }
                }
                return await group.reduce(into: [:]) { $0[$1.0] = $1.1 }
            }
            var after = merge(before, replies, now: milliseconds())
            if feeds.count < on.count, let checked = before.checked { after.checked = checked }
            if !after.offline { file.write(after) }
            return after
        }.value
        desk = after
        redraw()
        await drawing?.value
        UIApplication.shared.endBackgroundTask(more)
    }

    /// Makes the pages again, away from the screen.
    private func redraw() {
        drawing?.cancel()
        let desk = desk, choices = choices
        drawing = Task {
            let front = await Task.detached { Front(desk.without(choices)) }.value
            if Task.isCancelled { return await drawing?.value ?? () }
            self.front = front
            drawWidget()
        }
    }

    private func drawWidget() {
        guard let checked = front.checked else { return }
        let top = TopStories(
            stories: front.page.prefix(3).map {
                .init(title: $0.title, outlet: outletName($0.outlet) + (isAiWritten($0.outlet) ? ", written by AI" : ""), link: $0.link)
            },
            checked: date(checked)
        )
        if top == TopStories.read() { return }
        top.write()
        WidgetCenter.shared.reloadAllTimelines()
    }

    // MARK: The morning edition

    /// Makes today's edition from the stories already here, if it is due and they are recent. False if it is still due.
    @discardableResult
    func editionIfDue() -> Bool {
        let now = milliseconds()
        if !shelf.editionDue(now, .current) { return true }
        guard let made = makeEdition(front, choices, last: shelf.edition, now: now, .current) else { return false }
        changeShelf { $0.edition = made }
        return true
    }

    /// Checks the feeds, then makes the edition. False if it should be tried again.
    func collectEdition() async -> Bool {
        if !shelf.editionDue(milliseconds(), .current) { return true }
        await refresh(force: true)
        if !editionIfDue() { return false }
        await keepPictures()
        return true
    }

    /// Keeps the pictures of saved stories, and on Wi-Fi those of the edition, for reading without a connection.
    private func keepPictures() async {
        let saved = Set(shelf.saved.compactMap(\.picture))
        let all = saved.union((shelf.edition?.stories ?? []).compactMap(\.picture))
        await Pictures.shared.keepOnly(all, fetch: isMetered() ? saved : all)
    }
}

/// Collects the morning edition over Wi-Fi. iOS picks the moment, at or after 07:00.
enum MorningJob {
    static let id = "app.freesheet.morning"

    static func plan(after wait: Int? = nil) {
        let request = BGAppRefreshTaskRequest(identifier: id)
        request.earliestBeginDate = date(milliseconds() + (wait ?? untilMorning(milliseconds(), .current)))
        // Fails where the reader has turned background refresh off. The edition is then made when the app is opened.
        try? BGTaskScheduler.shared.submit(request)
    }

    static func cancel() { BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: id) }

    @MainActor static func run() async {
        guard Home.shared.shelf.mornings else { return }
        // Planned before the work, in case iOS stops it part way.
        plan(after: hour)
        if await isMetered() { return }
        if await Home.shared.collectEdition() { plan() }
    }
}
