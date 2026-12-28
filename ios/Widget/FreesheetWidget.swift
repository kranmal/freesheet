import SwiftUI
import WidgetKit

struct TopEntry: TimelineEntry {
    let date: Date
    let top: TopStories?
}

struct TopProvider: TimelineProvider {
    func placeholder(in context: Context) -> TopEntry {
        let story = TopStories.Item(title: "The latest headline from a free outlet", outlet: "Freesheet", link: "")
        return TopEntry(date: .now, top: TopStories(stories: [story, story, story], checked: .now))
    }

    func getSnapshot(in context: Context, completion: @escaping (TopEntry) -> Void) {
        let top = TopStories.read()
        completion(context.isPreview && top == nil ? placeholder(in: context) : TopEntry(date: .now, top: top))
    }

    /// The app asks for a new one whenever the stories change.
    func getTimeline(in context: Context, completion: @escaping (Timeline<TopEntry>) -> Void) {
        completion(Timeline(entries: [TopEntry(date: .now, top: TopStories.read())], policy: .never))
    }
}

struct TopView: View {
    let entry: TopEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        let stories = entry.top?.stories ?? []
        Group {
            if stories.isEmpty {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Freesheet").font(.headline.width(.condensed)).foregroundStyle(Color.ink)
                    Text(entry.top == nil ? "Open the app to collect today's stories." : "No stories yet.").font(.footnote).foregroundStyle(Color.quiet)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            } else {
                // As many whole stories as there is room for.
                ViewThatFits(in: .vertical) {
                    if family != .systemSmall {
                        ForEach([3, 2], id: \.self) { page(Array(stories.prefix($0)), bar: true) }
                        // iOS writes the app's name under the widget, so a second story is worth more than the bar.
                        if stories.count > 1 { page(Array(stories.prefix(2)), bar: false) }
                    }
                    page(Array(stories.prefix(1)), bar: true)
                    page(Array(stories.prefix(1)), bar: false)
                    page(Array(stories.prefix(1)), bar: false, cut: true)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        }
        .containerBackground(Color.card, for: .widget)
        // A small widget is one button.
        .widgetURL(stories.first?.address)
    }

    private func page(_ stories: [TopStories.Item], bar: Bool, cut: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            if bar {
                HStack(alignment: .firstTextBaseline) {
                    Text("Freesheet").font(.headline.width(.condensed)).foregroundStyle(Color.leaf)
                    Spacer(minLength: 4)
                    if let checked = entry.top?.checked {
                        Text(time(checked, "EEE HH:mm")).font(.caption2).foregroundStyle(Color.quiet).accessibilityLabel("Checked \(time(checked, "EEEE HH:mm"))")
                    }
                }
                .lineLimit(1)
            }
            ForEach(Array(stories.enumerated()), id: \.offset) { i, story in
                if i > 0 { Rectangle().fill(Color.rule).frame(height: 1) }
                Link(destination: story.address ?? URL(string: "freesheet://today")!) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(story.title).font(.subheadline.bold().width(.condensed)).foregroundStyle(Color.ink)
                        Text(story.outlet).font(.caption).foregroundStyle(Color.quiet).lineLimit(1)
                    }
                    .fixedSize(horizontal: false, vertical: !cut)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }

    private func time(_ date: Date, _ pattern: String) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_GB")
        format.dateFormat = pattern
        return format.string(from: date)
    }
}

@main
struct FreesheetWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "TopStories", provider: TopProvider()) { TopView(entry: $0) }
            .configurationDisplayName("Top stories")
            .description("The first stories of Today.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
