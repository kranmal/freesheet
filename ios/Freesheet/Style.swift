import SafariServices
import SwiftUI

/// A font of a set size that grows with the reader's text size.
private struct Scaled: ViewModifier {
    @ScaledMetric var size: CGFloat
    let font: (CGFloat) -> Font

    init(_ size: CGFloat, _ style: Font.TextStyle, _ font: @escaping (CGFloat) -> Font) {
        _size = ScaledMetric(wrappedValue: size, relativeTo: style)
        self.font = font
    }

    func body(content: Content) -> some View { content.font(font(size)) }
}

extension View {
    func headline(_ size: CGFloat, _ colour: Color = .ink) -> some View {
        modifier(Scaled(size, size > 24 ? .title : .title3) { .system(size: $0, weight: .bold).width(.condensed) }).foregroundStyle(colour)
    }

    func print(_ size: CGFloat, _ colour: Color, _ weight: Font.Weight = .regular, _ design: Font.Design = .default) -> some View {
        modifier(Scaled(size, size < 15 ? .footnote : .body) { .system(size: $0, weight: weight, design: design) }).foregroundStyle(colour)
    }

    func small(_ colour: Color = .quiet) -> some View { print(13, colour) }
    func words(_ colour: Color = .soft) -> some View { print(15, colour).lineSpacing(3) }
    func edge() -> some View { padding(.horizontal, 20) }
    func rounded() -> some View { clipShape(.rect(cornerRadius: 6)) }
    func leading() -> some View { frame(maxWidth: .infinity, alignment: .leading) }

    /// Read out by VoiceOver when it changes.
    func announced(_ text: String) -> some View {
        onChange(of: text) { AccessibilityNotification.Announcement(text).post() }
    }
}

struct Title: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).headline(38).accessibilityAddTraits(.isHeader) }
}

struct Heading: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).headline(22).accessibilityAddTraits(.isHeader) }
}

struct Rule: View {
    var body: some View { Rectangle().fill(Color.rule).frame(height: 1).accessibilityHidden(true) }
}

struct Badge: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).print(13, .print, .semibold).padding(.horizontal, 8).padding(.vertical, 4)
            .background(Color.marker, in: .rect(cornerRadius: 4))
    }
}

/// A row or card that is a button and looks like the page it is on.
struct Quietly: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.contentShape(.rect).opacity(configuration.isPressed ? 0.55 : 1)
    }
}

/// A filled button.
struct Filled: ButtonStyle {
    var fill = Color.leaf
    var text = Color.onLeaf
    var wide = false
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.print(wide ? 17 : 16, text, .semibold).padding(.horizontal, 20).padding(.vertical, 12)
            .frame(maxWidth: wide ? .infinity : nil, minHeight: wide ? 56 : 48)
            .background(fill, in: .capsule).contentShape(.capsule).opacity(configuration.isPressed ? 0.7 : 1)
    }
}

/// Words that can be tapped.
struct Worded: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.print(16, .leaf, .semibold).frame(minWidth: 44, minHeight: 48).contentShape(.rect).opacity(configuration.isPressed ? 0.55 : 1)
    }
}

/// Puts things side by side and starts a new line when one is full.
struct Flow: Layout {
    var gap: CGFloat = 8

    private func places(_ width: CGFloat, _ views: Subviews) -> (points: [CGPoint], sizes: [CGSize], whole: CGSize) {
        var points: [CGPoint] = [], sizes: [CGSize] = []
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for view in views {
            var size = view.sizeThatFits(.unspecified)
            if size.width > width { size = view.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
            if x > 0, x + size.width > width { x = 0; y += line + gap; line = 0 }
            points.append(CGPoint(x: x, y: y))
            sizes.append(size)
            x += size.width + gap
            line = max(line, size.height)
            widest = max(widest, x - gap)
        }
        return (points, sizes, CGSize(width: widest, height: y + line))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let whole = places(proposal.width ?? .infinity, subviews).whole
        // The whole width on offer, as placing in the exact width of the words can round into a new line.
        guard let width = proposal.width, width.isFinite else { return whole }
        return CGSize(width: max(width, 0), height: whole.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let (points, sizes, _) = places(bounds.width, subviews)
        for (i, view) in subviews.enumerated() {
            view.place(at: CGPoint(x: bounds.minX + points[i].x, y: bounds.minY + points[i].y), proposal: ProposedViewSize(sizes[i]))
        }
    }
}

// MARK: Times in words

private let british = Locale(identifier: "en_GB")

private func written(_ time: Int, _ pattern: String) -> String {
    let format = DateFormatter()
    format.locale = british
    format.dateFormat = pattern
    return format.string(from: date(time))
}

func ago(_ time: Int, _ now: Int) -> String {
    let minutes = max((now - time) / 60_000, 0)
    return if minutes < 1 { "just now" }
    else if minutes < 60 { "\(minutes) min ago" }
    else if minutes < 48 * 60 { "\(minutes / 60) h ago" }
    else { "\(minutes / 1440) days ago" }
}

func weekday(_ time: Int) -> String { written(time, "EEEE d MMMM") }
func day(_ time: Int) -> String { written(time, "d MMMM yyyy") }
func clock(_ time: Int, _ now: Int) -> String {
    written(time, Calendar.current.isDate(date(time), inSameDayAs: date(now)) ? "HH:mm" : "HH:mm 'on' d MMMM")
}

func byline(_ s: Story, _ now: Int) -> String { source(s) + (s.time.map { ", " + ago($0, now) } ?? "") }
func source(_ s: Story) -> String { outletName(s.outlet) + (isAiWritten(s.outlet) ? ", written by AI" : "") }

extension EnvironmentValues {
    /// The time the page was drawn, in milliseconds.
    @Entry var now = 0
}

// MARK: The outlet's own page

struct WebPage: Identifiable {
    let url: URL
    var id: URL { url }

    /// Nil unless it is a web address, as nothing else can be shown.
    init?(_ link: String) {
        guard let url = URL(string: link), ["http", "https"].contains(url.scheme?.lowercased()) else { return nil }
        self.url = url
    }
}

/// The page as the outlet made it, with its adverts and any request to pay.
struct Browser: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> SFSafariViewController {
        let browser = SFSafariViewController(url: url)
        browser.dismissButtonStyle = .close
        return browser
    }

    func updateUIViewController(_ browser: SFSafariViewController, context: Context) {}
}
