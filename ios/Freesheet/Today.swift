import SwiftUI

struct TodayScreen: View {
    let home: Home
    let go: (Route) -> Void
    @Environment(\.now) private var now
    @State private var topic: Topic?
    @State private var position = ScrollPosition()

    private var outletsOn: Int { publishers.count { home.choices.isOn($0.name) } }

    private var note: String {
        guard let checked = home.desk.checked else { return "" }
        return home.desk.offline ? "No connection. Showing stories from \(clock(checked, now))." : "Checked at \(clock(checked, now)). Pull down to check again."
    }

    var body: some View {
        let page = home.front.page(topic)
        ScrollView {
            LazyVStack(spacing: 0, pinnedViews: .sectionHeaders) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(weekday(now)).small()
                    Title("Freesheet")
                    if !note.isEmpty { Text(note).small().padding(.top, 2) }
                }
                .leading().edge().padding(.top, 16).padding(.bottom, 6)
                .accessibilityElement(children: .combine)
                // Pulling down is awkward with a screen reader, so checking is also in its actions menu.
                .accessibilityAction(named: "Check for news") { Task { await home.refresh(force: true) } }
                .announced(note)

                Section {
                    if page.isEmpty { empty }
                    ForEach(Array(page.enumerated()), id: \.element.link) { i, story in
                        let reports = reportsIn(home.front.coverage(story.link)).count
                        let follow = topic == nil ? home.front.followed(story) : []
                        if i > 0 { Rule().edge() }
                        Button { open(story) } label: {
                            if i == 0 { Lead(story: story, reports: reports, follow: follow) } else { StoryRow(story: story, reports: reports, follow: follow) }
                        }
                        .buttonStyle(Quietly())
                    }
                    if !page.isEmpty {
                        Rule().edge()
                        Text("You have reached the end.").words().leading().edge().padding(.vertical, 20)
                    }
                } header: {
                    TopicBar(current: $topic)
                }
            }
        }
        .scrollPosition($position)
        .onChange(of: topic) { position.scrollTo(edge: .top) }
        // The order changes, so start from the top or the stories that moved up go unseen.
        .onChange(of: home.choices.following) { position.scrollTo(edge: .top) }
        .refreshable { await Task { await home.refresh(force: true) }.value }
        .paperTop()
    }

    private func open(_ story: Story) {
        let reports = home.front.coverage(story.link)
        go(reports.isEmpty ? .story(story) : .compare(reports, link: story.link))
    }

    private var empty: some View {
        let desk = home.desk
        let (title, text) = if outletsOn == 0 {
            ("Every outlet is off", "Switch some on in Sources to see their stories.")
        } else if desk.loading {
            ("Collecting today's stories", "Asking \(outletsOn) outlets for their latest. This takes a few seconds.")
        } else if desk.offline {
            ("No connection", "Connect to the internet, then try again.")
        } else if let topic {
            ("No stories yet", "Nothing in \(topic.label) from the last ten days. Its outlets may be off in Sources.")
        } else {
            ("No stories yet", "None of the outlets answered with recent stories.")
        }
        return VStack(alignment: .leading, spacing: 16) {
            Text(title).headline(24)
            Text(text).words()
            if desk.loading && outletsOn > 0 { ProgressView().controlSize(.large) }
            if !desk.loading && outletsOn > 0 {
                Button("Try again") { Task { await home.refresh(force: true) } }.buttonStyle(Filled())
            }
        }
        .leading().edge().padding(.top, 40).announced(title)
    }
}

extension View {
    /// Paper behind the page, and behind the clock so stories do not show through it.
    func paperTop() -> some View {
        safeAreaInset(edge: .top, spacing: 0) { Color.paper.frame(height: 0).background(Color.paper, ignoresSafeAreaEdges: .top) }
            .background(Color.paper.ignoresSafeArea())
    }
}

private struct TopicBar: View {
    @Binding var current: Topic?

    var body: some View {
        ScrollViewReader { bar in
            ScrollView(.horizontal) {
                HStack(spacing: 4) {
                    ForEach([nil] + Topic.allCases, id: \.self) { topic in
                        let on = topic == current
                        Button { current = topic } label: {
                            Text(topic?.label ?? "All").print(15, on ? .paper : .soft, .semibold).fixedSize()
                                .padding(.horizontal, 12).padding(.vertical, 7)
                                .background(on ? Color.ink : .clear, in: .rect(cornerRadius: 6))
                                .frame(minHeight: 48).contentShape(.rect)
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 16)
            }
            .scrollIndicators(.hidden)
            .onChange(of: current) { withAnimation { bar.scrollTo(current, anchor: .center) } }
        }
        .padding(.vertical, 4)
        .background(Color.paper)
    }
}

struct Lead: View {
    let story: Story
    var reports = 0
    var follow: [Topic] = []
    @Environment(\.now) private var now

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let picture = story.picture { FeedPicture(url: picture, width: 1200).aspectRatio(1.9, contentMode: .fit).rounded() }
            Text(story.title).headline(29)
            if !story.summary.isEmpty { Text(story.summary).words().lineLimit(3) }
            Text(byline(story, now)).small()
            Marks(reports: reports, follow: follow)
        }
        .multilineTextAlignment(.leading).leading().edge().padding(.top, 8).padding(.bottom, 20)
    }
}

struct StoryRow: View {
    let story: Story
    var reports = 0
    var follow: [Topic] = []
    @Environment(\.now) private var now
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        // With very large text there is no room for a picture beside it.
        HStack(alignment: .top, spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                Text(story.title).headline(20)
                Text(byline(story, now)).small()
                Marks(reports: reports, follow: follow)
            }
            .leading()
            if let picture = story.picture, !size.isAccessibilitySize { FeedPicture(url: picture, width: 320).frame(width: 96, height: 84).rounded() }
        }
        .multilineTextAlignment(.leading).edge().padding(.vertical, 18)
    }
}

/// Says why a story is higher than its age alone would put it, and whether it stands for several reports.
private struct Marks: View {
    let reports: Int
    let follow: [Topic]

    var body: some View {
        if !follow.isEmpty { Text("You follow " + follow.map(\.label).joined(separator: " and ")).print(13, .leaf, .semibold) }
        if reports > 0 {
            Flow(gap: 10) {
                Badge("\(reports) free reports")
                Text("Compare coverage").small().padding(.vertical, 4)
            }
        }
    }
}

struct CompareScreen: View {
    let home: Home
    let group: [Story]
    let link: String
    let go: (Route) -> Void
    @Environment(\.now) private var now
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let group = group.filter { !home.choices.isReported($0.link) }
        let reports = reportsIn(group)
        let ai = group.filter { isAiWritten($0.outlet) }.map { outletName($0.outlet) }.distinct { $0 }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 16) {
                    Text((group.first { $0.link == link } ?? reports.last ?? group.last)?.title ?? "").headline(31).accessibilityAddTraits(.isHeader)
                    Text(
                        "\(reports.count) free \(reports.count == 1 ? "report" : "reports"), earliest first. Outlets that charge are left out."
                            + ai.map { " The \($0) version is written by AI from other outlets' reporting." }.joined()
                    ).words()
                }
                .edge().padding(.top, 8).padding(.bottom, 16)
                ForEach(group, id: \.link) { story in
                    Rule().edge()
                    Button { go(.story(story)) } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            ViewThatFits(in: .horizontal) {
                                HStack { name(story); Spacer(minLength: 12); time(story) }
                                VStack(alignment: .leading) { name(story); time(story) }
                            }
                            Text(story.title).headline(20)
                        }
                        .multilineTextAlignment(.leading).leading().edge().padding(.vertical, 16)
                    }
                    .buttonStyle(Quietly())
                }
            }
        }
        .background(Color.paper.ignoresSafeArea())
        .navigationTitle("Compare coverage").navigationBarTitleDisplayMode(.inline)
        .onAppear { if group.isEmpty { dismiss() } }
    }

    private func name(_ story: Story) -> some View { Text(source(story)).print(13, .leaf, .semibold) }
    @ViewBuilder private func time(_ story: Story) -> some View { if let time = story.time { Text(clock(time, now)).small() } }
}
