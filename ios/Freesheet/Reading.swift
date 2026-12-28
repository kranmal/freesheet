import SwiftUI

struct StoryScreen: View {
    let home: Home
    let story: Story
    @Environment(\.now) private var now
    @State private var page: WebPage?

    var body: some View {
        let licence = story.body.isEmpty ? nil : licenceOf(story.outlet)
        let saved = home.shelf.isSaved(story.link)
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if let picture = story.picture { FeedPicture(url: picture, width: 1200).aspectRatio(1.77, contentMode: .fit).rounded() }
                Text(byline(story, now)).print(14, .leaf, .semibold)
                Text(story.title).headline(32).accessibilityAddTraits(.isHeader)
                if let licence {
                    FullStory(story: story, licence: licence, textSize: home.shelf.textSize, original: read) { page = WebPage(licence.link) }
                } else {
                    teaser
                }
            }
            .leading().edge().padding(.top, 8).padding(.bottom, 28)
        }
        .background(Color.paper.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if licence != nil {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { home.changeShelf { $0.textSize = ($0.textSize + 1) % 3 } } label: { Image(systemName: "textformat.size") }
                        .accessibilityLabel("Change text size")
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button { home.changeShelf { $0.toggle(story) } } label: { Image(systemName: saved ? "bookmark.fill" : "bookmark") }
                    .accessibilityLabel(saved ? "Remove from saved" : "Save story")
            }
        }
        .fullScreenCover(item: $page) { Browser(url: $0.url).ignoresSafeArea() }
    }

    private func read() {
        guard let web = WebPage(story.link) else { return }
        page = web
        home.change { $0.open(story) }
    }

    @ViewBuilder private var teaser: some View {
        let name = outletName(story.outlet)
        if !story.summary.isEmpty { Text(story.summary).print(17, .soft).lineSpacing(5) }
        Button(action: read) {
            HStack(spacing: 10) {
                Text("Read at \(name)")
                Image(systemName: "arrow.up.right.square").accessibilityHidden(true)
            }
        }
        .buttonStyle(Filled(wide: true))
        Text("Opens on their own site, in a browser, with any adverts they show.").small()
        // Asked only once the story has been opened, as nobody can tell before that.
        let reported = home.choices.isReported(story.link)
        if reported || home.choices.wasOpened(story) {
            let words = reported ? "Story hidden. \(name) is marked in Sources." : "Did this story ask you to pay?"
            HStack(spacing: 8) {
                Text(words).print(15, .ink).leading().announced(words)
                Button(reported ? "Undo" : "It did") {
                    home.change { if reported { $0.undo(story.link) } else { $0.report(story, now: milliseconds()) } }
                }
                .buttonStyle(Worded())
            }
            .padding(.horizontal, 16).padding(.vertical, 6).background(Color.tint, in: .rect(cornerRadius: 6))
        }
    }
}

/// The words of a story whose licence allows showing them in full, with the credit it asks for.
private struct FullStory: View {
    let story: Story
    let licence: Licence
    let textSize: Int
    let original: () -> Void
    let terms: () -> Void

    var body: some View {
        let name = outletName(story.outlet)
        let minutes = max(story.body.split { $0 == " " || $0 == "\n" }.count / 230, 1)
        let on = story.time.map { " on \(day($0))" } ?? ""
        let size: CGFloat = [18, 21, 24][min(max(textSize, 0), 2)]
        Text("\(story.author.isEmpty ? "Written by \(name)" : story.author). Originally appeared on \(name)\(on). \(minutes) minute read.").print(14, .quiet)
        Button("See the original", action: original).buttonStyle(Worded())
        LazyVStack(alignment: .leading, spacing: 16) {
            ForEach(Array(story.body.split(separator: "\n").enumerated()), id: \.offset) { _, line in
                let text = String(line.drop { $0 == heading || $0 == bullet || $0 == quote })
                switch line.first {
                case heading: Text(text).headline(size + 4).padding(.top, 8).accessibilityAddTraits(.isHeader)
                case bullet:
                    HStack(alignment: .firstTextBaseline, spacing: 10) { Text("\u{2022}"); Text(text) }
                        .print(size, .ink, .regular, .serif).lineSpacing(size * 0.3).accessibilityElement(children: .combine)
                case quote: Text(text).italic().print(size, .soft, .regular, .serif).lineSpacing(size * 0.3).padding(.leading, 20)
                default: Text(text).print(size, .ink, .regular, .serif).lineSpacing(size * 0.3)
                }
            }
        }
        Rule()
        Text("Shown in full because \(name) licenses its words for reuse (\(licence.name)). Pictures, videos and links are left out here and are on the original page.").print(14, .quiet)
        Button("Read the licence", action: terms).buttonStyle(Worded())
    }
}

private func count(_ n: Int) -> String {
    let numbers = ["No", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve"]
    return "\(numbers.indices.contains(n) ? numbers[n] : String(n)) \(n == 1 ? "story" : "stories")"
}

struct SavedScreen: View {
    let home: Home
    let go: (Route) -> Void
    @Environment(\.now) private var now

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 20) {
                    Title("Saved")
                    morning
                }
                .edge().padding(.top, 24).padding(.bottom, 20)
                if home.shelf.saved.isEmpty {
                    Text("Nothing saved yet. Open a story and tap the bookmark at the top to keep it here.").words().edge()
                }
                ForEach(home.shelf.saved, id: \.link) { story in
                    Rule().edge()
                    Button { go(.story(story)) } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(story.title).headline(20)
                            Text(outletName(story.outlet) + (story.body.isEmpty ? ". Needs internet, opens on their site" : ". Ready to read offline")).small()
                        }
                        .multilineTextAlignment(.leading).leading().edge().padding(.vertical, 16)
                    }
                    .buttonStyle(Quietly())
                }
            }
            .padding(.bottom, 28)
        }
        .paperTop()
    }

    private func about(_ shelf: Shelf) -> String {
        if let e = shelf.edition { return "\(count(e.stories.count)), collected at \(clock(e.at, now)). When you reach the end, you are done." }
        return shelf.mornings
            ? "Twelve stories, collected after 07:00 over Wi-Fi, or when you next open the app after that."
            : "Twelve stories each morning, with an end. Switched off."
    }

    private var morning: some View {
        let shelf = home.shelf
        return VStack(alignment: .leading, spacing: 8) {
            Text("Morning edition").headline(24, .print).accessibilityAddTraits(.isHeader)
            Text(about(shelf)).words(.print)
            if shelf.edition != nil {
                Button("Start reading") { go(.edition) }.buttonStyle(Filled(fill: .print, text: .white)).padding(.top, 6)
            }
            Toggle(isOn: Binding(get: { shelf.mornings }, set: { on in
                home.changeShelf { $0.mornings = on }
                if on { MorningJob.plan() } else { MorningJob.cancel() }
            })) { Text("Make one every morning").print(15, .print, .semibold) }
                .tint(.leaf).frame(minHeight: 48)
        }
        .onYellow()
    }
}

private extension View {
    /// A yellow card, which looks the same by day and night.
    func onYellow() -> some View {
        padding(18).leading().background(Color.marker).rounded().environment(\.colorScheme, .light)
    }
}

struct EditionScreen: View {
    let home: Home
    let go: (Route) -> Void
    let close: () -> Void
    @Environment(\.now) private var now

    init(home: Home, go: @escaping (Route) -> Void, close: @escaping () -> Void) {
        self.home = home
        self.go = go
        self.close = close
        // Held, so the page does not change under the reader when the next one comes.
        _edition = State(initialValue: home.shelf.edition)
    }

    @State private var edition: Edition?

    var body: some View {
        let stories = edition?.stories ?? []
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 4) {
                    Title("Morning edition")
                    if let edition { Text("\(count(stories.count)), collected at \(clock(edition.at, now))").small() }
                }
                .edge().padding(.top, 8).padding(.bottom, 12)
                ForEach(Array(stories.enumerated()), id: \.element.link) { i, story in
                    if i > 0 { Rule().edge() }
                    Button { go(.story(story)) } label: { if i == 0 { Lead(story: story) } else { StoryRow(story: story) } }.buttonStyle(Quietly())
                }
                VStack(alignment: .leading, spacing: 8) {
                    Text("That's the morning edition").headline(24, .print).accessibilityAddTraits(.isHeader)
                    Text("You are done." + (home.shelf.mornings ? " The next one comes tomorrow." : "")).words(.print)
                    Button("Finish", action: close).buttonStyle(Filled(fill: .print, text: .white))
                }
                .onYellow().edge().padding(.vertical, 12)
            }
            .padding(.bottom, 28)
        }
        .background(Color.paper.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
    }
}
