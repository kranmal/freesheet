import SwiftUI

@main
struct FreesheetApp: App {
    /// The tests run inside the app, and must not ask the outlets for anything.
    private let testing = ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil

    var body: some Scene {
        WindowGroup {
            if testing { Color.paper } else { RootView(home: .shared) }
        }
        .backgroundTask(.appRefresh(MorningJob.id)) { await MorningJob.run() }
    }
}

enum Place: Hashable { case today, topics, sources, saved }

enum Route: Hashable {
    /// Holds the story itself, so a check that drops it from the page does not close it.
    case story(Story)
    case compare([Story], link: String)
    case edition
}

struct RootView: View {
    let home: Home
    @Environment(\.scenePhase) private var phase
    @State private var place = Place.today
    @State private var todayPath: [Route] = []
    @State private var savedPath: [Route] = []
    @State private var now = milliseconds()

    var body: some View {
        TabView(selection: $place) {
            Tab("Today", systemImage: "newspaper", value: .today) {
                stack($todayPath) { TodayScreen(home: home) { todayPath.append($0) } }
            }
            Tab("Topics", systemImage: "square.grid.2x2", value: .topics) { TopicsScreen(home: home) }
            Tab("Sources", systemImage: "antenna.radiowaves.left.and.right", value: .sources) { SourcesScreen(home: home) }
            Tab("Saved", systemImage: "bookmark", value: .saved) {
                stack($savedPath) { SavedScreen(home: home) { savedPath.append($0) } }
            }
        }
        .tint(.leaf)
        .environment(\.now, now)
        .onChange(of: phase, initial: true) {
            guard phase == .active else { return }
            now = milliseconds()
            Task { await home.refresh(force: false); settle() }
        }
        .onChange(of: home.desk.checked) { settle() }
        .task {
            if home.shelf.mornings { MorningJob.plan() }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                settle()
            }
        }
        .onOpenURL { address in
            guard let link = TopStories.link(in: address) else { return }
            Task { await open(link) }
        }
    }

    private func stack(_ path: Binding<[Route]>, @ViewBuilder _ root: () -> some View) -> some View {
        NavigationStack(path: path) {
            root().toolbarVisibility(.hidden, for: .navigationBar).navigationDestination(for: Route.self) { route in
                switch route {
                case .story(let story): StoryScreen(home: home, story: story)
                case .compare(let group, let link): CompareScreen(home: home, group: group, link: link) { path.wrappedValue.append($0) }
                case .edition: EditionScreen(home: home) { path.wrappedValue.append($0) } close: { path.wrappedValue = [] }
                }
            }
        }
    }

    private func settle() {
        now = milliseconds()
        if !home.desk.loading && !home.desk.offline { home.editionIfDue() }
    }

    /// Only a story already here can be opened this way, so another app cannot send in an address of its own.
    private func open(_ link: String) async {
        await home.load()
        place = .today
        todayPath = home.desk.stories.first { $0.link == link }.map { [.story($0)] } ?? []
    }
}
