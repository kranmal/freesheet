import CryptoKit
import ImageIO
import Network
import SwiftUI

/// Loads the pictures named in the feeds, a few at a time, and remembers recent ones.
actor Pictures {
    static let shared = Pictures()

    private static let recent: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.totalCostLimit = 48_000_000
        return cache
    }()

    private let folder = filesFolder.appending(path: "Pictures", directoryHint: .isDirectory)
    private let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.httpShouldSetCookies = false
        settings.httpCookieAcceptPolicy = .never
        settings.urlCache = URLCache(memoryCapacity: 0, diskCapacity: 40_000_000, directory: URL.cachesDirectory.appending(path: "Pictures"))
        settings.timeoutIntervalForRequest = 15
        settings.timeoutIntervalForResource = 40
        settings.httpAdditionalHeaders = ["User-Agent": agent]
        return URLSession(configuration: settings)
    }()
    private var loading: [NSString: Task<UIImage?, Never>] = [:]
    private var free = 6
    private var queue: [CheckedContinuation<Void, Never>] = []

    private init() { try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true) }

    private nonisolated func fileFor(_ url: String) -> URL {
        folder.appending(path: SHA256.hash(data: Data(url.utf8)).prefix(16).map { String(format: "%02x", $0) }.joined())
    }

    private func enter() async {
        if free > 0 { free -= 1 } else { await withCheckedContinuation { queue.append($0) } }
    }

    private func leave() {
        if queue.isEmpty { free += 1 } else { queue.removeFirst().resume() }
    }

    /// Keeps these pictures on the phone until they are no longer in `all`. Only those in `fetch` are downloaded now.
    func keepOnly(_ all: Set<String>, fetch: Set<String>) async {
        let names = Set(all.map { fileFor($0).lastPathComponent })
        for file in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where !names.contains(file.lastPathComponent) {
            try? FileManager.default.removeItem(at: file)
        }
        await withTaskGroup(of: Void.self) { group in
            for url in fetch where !FileManager.default.fileExists(atPath: fileFor(url).path) {
                group.addTask {
                    if let data = await self.fetch(url) { try? data.write(to: self.fileFor(url), options: .atomic) }
                }
            }
        }
    }

    private func fetch(_ url: String) async -> Data? {
        guard url.hasPrefix("https://"), let address = URL(string: url) else { return nil }
        await enter()
        defer { leave() }
        guard let (data, answer) = try? await session.data(from: address), (answer as? HTTPURLResponse)?.statusCode == 200,
              data.count <= 10_000_000 else { return nil }
        return data
    }

    nonisolated static func held(_ url: String, _ width: Int) -> UIImage? { recent.object(forKey: "\(width) \(url)" as NSString) }

    /// The picture, no more than about `width` pixels wide.
    func load(_ url: String, _ width: Int) async -> UIImage? {
        if let held = Self.held(url, width) { return held }
        let key = "\(width) \(url)" as NSString
        if let task = loading[key] { return await task.value }
        let task = Task { () -> UIImage? in
            var data = try? Data(contentsOf: fileFor(url))
            if data == nil { data = await fetch(url) }
            guard let data, let image = await Self.shrink(data, width) else { return nil }
            Self.recent.setObject(image, forKey: key, cost: Int(image.size.width * image.size.height * 4))
            return image
        }
        loading[key] = task
        let image = await task.value
        loading[key] = nil
        return image
    }

    private static func shrink(_ data: Data, _ width: Int) async -> UIImage? {
        await Task.detached {
            guard let source = CGImageSourceCreateWithData(data as CFData, nil),
                  let about = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
                  let w = about[kCGImagePropertyPixelWidth] as? Double, let h = about[kCGImagePropertyPixelHeight] as? Double, w > 0, h > 0 else { return nil }
            // The longest side is what can be asked for. Never larger than the picture is, and a tall strip has its limit.
            let longest = min(Double(width) * max(1, h / w), max(w, h), 4000)
            let options = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceShouldCacheImmediately: true,
                kCGImageSourceThumbnailMaxPixelSize: longest,
            ] as CFDictionary
            return CGImageSourceCreateThumbnailAtIndex(source, 0, options).map { UIImage(cgImage: $0) }
        }.value
    }
}

/// Tells whether the connection costs money, as mobile data does.
func isMetered() async -> Bool {
    let monitor = NWPathMonitor()
    let paths = AsyncStream<NWPath> { stream in
        monitor.pathUpdateHandler = { stream.yield($0); stream.finish() }
        monitor.start(queue: .global())
    }
    defer { monitor.cancel() }
    for await path in paths { return path.isExpensive || path.isConstrained }
    return true
}

/// A picture cropped to fill its space; a quiet tint shows until it arrives or if it cannot load.
struct FeedPicture: View {
    let url: String
    /// In pixels.
    let width: Int
    @State private var loaded: (url: String, image: UIImage)?

    var body: some View {
        let image = loaded?.url == url ? loaded?.image : Pictures.held(url, width)
        Color.tint
            .overlay { if let image { Image(uiImage: image).resizable().scaledToFill() } }
            .clipped()
            // Decorative: feeds rarely describe their pictures, and the headline beside it says what the story is.
            .accessibilityHidden(true)
            .task(id: url) {
                if let image = await Pictures.shared.load(url, width) { loaded = (url, image) }
            }
    }
}
