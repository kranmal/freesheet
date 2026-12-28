import Foundation

/// The first three stories of Today, which the app leaves in a shared folder for the widget.
struct TopStories: Codable, Equatable {
    struct Item: Codable, Equatable {
        var title: String
        var outlet: String
        var link: String

        /// Opens the story in the app.
        var address: URL? {
            var parts = URLComponents()
            parts.scheme = "freesheet"
            parts.host = "story"
            parts.queryItems = [URLQueryItem(name: "link", value: link)]
            return parts.url
        }
    }

    var stories: [Item] = []
    var checked: Date?

    private static var file: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.io.github.kranmal.freesheet")?.appending(path: "top.json")
    }

    static func read() -> TopStories? {
        file.flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(TopStories.self, from: $0) }
    }

    func write() {
        guard let file = Self.file, let data = try? JSONEncoder().encode(self) else { return }
        // The widget may be drawn while the phone is locked.
        try? data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// The link inside a `freesheet://story` address.
    static func link(in address: URL) -> String? {
        guard address.scheme == "freesheet", address.host() == "story" else { return nil }
        return URLComponents(url: address, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "link" }?.value
    }
}
