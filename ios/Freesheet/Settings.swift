import SwiftUI

struct TopicsScreen: View {
    let home: Home
    @State private var adding = false
    @State private var word = ""
    @Environment(\.dynamicTypeSize) private var size

    private var hiding: String {
        if home.choices.hidden.isEmpty { return "Stories that use these words in the headline or summary are left out." }
        let count = home.desk.stories.filter(hider(home.choices.hidden)).distinct { $0.link }.count
        return switch count {
        case 0: "Nothing is hidden right now."
        case 1: "Hiding 1 story right now."
        default: "Hiding \(count) stories right now."
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Title("Topics")
                Text("Following a topic brings it higher in Today. Your choices stay on this phone.").words()
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: size.isAccessibilitySize ? 1 : 2), spacing: 12) {
                    ForEach(Topic.allCases, id: \.self) { card($0) }
                }
                Heading("Words you never want to see").padding(.top, 8)
                let hiding = hiding
                Text(hiding).words().announced(hiding)
                Flow {
                    ForEach(home.choices.hidden, id: \.self) { word in
                        Button { home.change { $0.stopHiding(word) } } label: {
                            Text("\(word)  \u{00D7}").print(15, .ink).padding(.horizontal, 18).padding(.vertical, 8).frame(minHeight: 48)
                                .overlay(Capsule().stroke(Color.quiet)).contentShape(.capsule)
                        }
                        .buttonStyle(.plain).accessibilityLabel("Stop hiding \(word)")
                    }
                    Button("Add a word") { word = ""; adding = true }.buttonStyle(Filled(fill: .tint, text: .ink))
                }
                Heading("How Today is ordered").padding(.top, 8)
                ForEach([
                    "Newest first.",
                    "A topic you follow counts as \(followedHours) hours newer.",
                    "An event counts as \(perOutletHours) hours newer for each extra outlet that reports it, up to \(mostExtraOutlets * perOutletHours) hours.",
                    "Each story already shown from an outlet makes its next one count as 3 hours older, so no outlet fills the page.",
                    "The top story is the first of the leading five that has a picture.",
                    "This is the All page. The other pages show one topic each, newest first, taking turns between outlets.",
                ], id: \.self) { Text($0).words() }
            }
            .leading().edge().padding(.top, 24).padding(.bottom, 28)
        }
        .paperTop()
        .alert("Hide a word", isPresented: $adding) {
            TextField("Word or phrase", text: $word)
            Button("Cancel", role: .cancel) {}
            Button("Hide it") { home.change { $0.hide(word) } }.disabled(!canHide(word))
        } message: {
            Text("A whole word or a short phrase. Capitals make no difference, and plurals are hidden too.")
        }
    }

    private func card(_ topic: Topic) -> some View {
        let on = home.choices.following.contains(topic)
        let change = Binding(get: { on }, set: { new in home.change { $0.follow(topic, on: new) } })
        return Button { change.wrappedValue.toggle() } label: {
            VStack(alignment: .leading, spacing: 10) {
                Text(topic.label).headline(21, on ? .onLeaf : .ink)
                Text(on ? "Following" : "Tap to follow").print(13, on ? .onLeaf : .quiet, .medium)
            }
            .padding(14).frame(maxWidth: .infinity, minHeight: 84, alignment: .topLeading).background(on ? Color.leaf : .card).rounded()
        }
        .buttonStyle(Quietly())
        .accessibilityRepresentation { Toggle("Follow \(topic.label)", isOn: change) }
    }
}

struct SourcesScreen: View {
    let home: Home
    @Environment(\.now) private var now

    var body: some View {
        let desk = home.desk, choices = home.choices
        let newest = desk.stories.reduce(into: [String: Int]()) { all, s in
            if let time = s.time { all[outletName(s.outlet)] = max(all[outletName(s.outlet)] ?? time, time) }
        }
        // Outlets that asked for payment come first, as those are the ones to decide about.
        let names = publishers.sortedDown { p in choices.reports.count { $0.outlet == p.name } }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 8) {
                    Title("Sources")
                    Text("These \(publishers.count) outlets are free to read. They showed no paywall when checked on 27 December 2026, apart from GOV.UK, a government site that was not checked. Switch off any you don't want.").words()
                    Text("Stories opened: \(choices.openedCount). Asked you to pay: \(choices.reports.count). Failed feed checks: \(desk.health.values.reduce(0) { $0 + $1.failures }).")
                        .print(15, .ink, .semibold)
                }
                .padding(.top, 24).padding(.bottom, 16)
                if !choices.reports.isEmpty {
                    Heading("Stories that asked you to pay").padding(.vertical, 10)
                    ForEach(choices.reports, id: \.link) { report in
                        Rule()
                        HStack(spacing: 12) {
                            VStack(alignment: .leading) {
                                Text(report.title).print(15, .ink)
                                Text("\(report.outlet), reported \(ago(report.time, now))").small()
                            }
                            .leading()
                            Button("Undo") { home.change { $0.undo(report.link) } }.buttonStyle(Worded())
                        }
                        .padding(.vertical, 8)
                    }
                    Heading("Outlets").padding(.top, 20).padding(.bottom, 10)
                }
                ForEach(names) { publisher in
                    Rule()
                    OutletRow(publisher: publisher, home: home, newest: newest[publisher.name])
                }
                Rule()
                Heading("Left out").padding(.top, 20).padding(.bottom, 10)
                Text("These charge, or carry code for a pay or sign-up wall: Big Issue, The Verge, Belfast Live, The Independent, The Standard, Mirror, Manchester Evening News, WalesOnline and Inside Climate News.").words()
            }
            .edge().padding(.bottom, 28)
        }
        .paperTop()
    }
}

private struct OutletRow: View {
    let publisher: Publisher
    let home: Home
    let newest: Int?
    @Environment(\.now) private var now

    var body: some View {
        let name = publisher.name, choices = home.choices
        let on = choices.isOn(name)
        // The feed with a problem if there is one, so trouble in any section shows.
        let feed = publisher.feeds.first { home.desk.health[$0.id]?.problem != nil } ?? publisher.feeds[0]
        let health = home.desk.health[feed.id]
        let asked = choices.reports.count { $0.outlet == name }
        Toggle(isOn: Binding(get: { on }, set: { new in
            home.change { $0.turn(name, on: new) }
            if new { Task { await home.refresh(force: false, added: true) } }
        })) {
            VStack(alignment: .leading, spacing: 2) {
                Text(name).print(17, .ink, .semibold)
                if publisher.feeds.contains(where: \.aiWritten) { Text("Written by AI from other outlets' reporting").small() }
                Text(status(feed)).small()
                if asked > 0 { Badge("\(asked) of \(max(asked, choices.opened[name]?.count ?? 0)) opened asked you to pay").padding(.top, 4) }
                if on && health?.problem != nil { Badge("Feed problem").padding(.top, 4) }
            }
        }
        .tint(.leaf).padding(.vertical, 12)
    }

    private func status(_ feed: Outlet) -> String {
        guard home.choices.isOn(publisher.name) else { return "Off" }
        guard let health = home.desk.health[feed.id] else { return "Not checked yet" }
        if let problem = health.problem {
            let section = publisher.feeds.count > 1 ? "\(feed.section) feed: " : ""
            return section + problem + (health.lastGood.map { ". Last worked \(ago($0, now))." } ?? ".")
        }
        return newest.map { "Newest story \(ago($0, now))" } ?? "Working, nothing new in ten days"
    }
}
