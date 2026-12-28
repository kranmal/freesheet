import Compression
import Foundation

let agent = "Freesheet/0.12 (personal feed reader; iOS)"

struct TooLarge: Error {}

private let feedSession: URLSession = {
    // Nothing is kept but the stories: no cookies, no cache.
    let settings = URLSessionConfiguration.ephemeral
    settings.httpShouldSetCookies = false
    settings.httpCookieAcceptPolicy = .never
    settings.urlCache = nil
    settings.timeoutIntervalForRequest = 15
    settings.timeoutIntervalForResource = 40
    settings.httpAdditionalHeaders = ["User-Agent": agent]
    return URLSession(configuration: settings)
}()

/// Downloads to a file first, so an answer of any size cannot fill the memory.
func download(_ request: URLRequest, with session: URLSession, limit: Int) async throws -> (Data, HTTPURLResponse) {
    let (file, answer) = try await session.download(for: request)
    defer { try? FileManager.default.removeItem(at: file) }
    guard let answer = answer as? HTTPURLResponse else { throw URLError(.badServerResponse) }
    let size = try file.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
    if size > limit { throw TooLarge() }
    return (try Data(contentsOf: file), answer)
}

func fetchFeed(_ outlet: Outlet, _ health: Health) async -> Reply {
    guard let address = URL(string: outlet.feed) else { return .failed("The feed has moved or closed", noNetwork: false) }
    var request = URLRequest(url: address)
    request.setValue("application/rss+xml, application/atom+xml, application/xml, text/xml, */*;q=0.5", forHTTPHeaderField: "Accept")
    if let etag = health.etag { request.setValue(etag, forHTTPHeaderField: "If-None-Match") }
    if let modified = health.modified { request.setValue(modified, forHTTPHeaderField: "If-Modified-Since") }
    do {
        var (data, answer) = try await download(request, with: feedSession, limit: 8_000_000)
        switch answer.statusCode {
        case 304:
            return .unchanged
        case 200:
            // Some servers zip the feed without saying so.
            if data.starts(with: [0x1f, 0x8b]) { data = try unzip(data, limit: 16_000_000) }
            let stories = try FeedParser.parse(data, outlet)
            if stories.isEmpty { return .failed("The feed had no stories in it", noNetwork: false) }
            return .fresh(stories, etag: answer.value(forHTTPHeaderField: "ETag"), modified: answer.value(forHTTPHeaderField: "Last-Modified"))
        case 403, 429:
            return .failed("The outlet refused the request (\(answer.statusCode))", noNetwork: false)
        case 404, 410:
            return .failed("The feed has moved or closed (\(answer.statusCode))", noNetwork: false)
        default:
            return .failed("The outlet's server had a problem (\(answer.statusCode))", noNetwork: false)
        }
    } catch let error as URLError {
        return failure(error.code)
    } catch is FeedParser.NotAFeed {
        return .failed("The feed could not be read", noNetwork: false)
    } catch {
        return .failed("The outlet sent something that is not a feed", noNetwork: false)
    }
}

func failure(_ code: URLError.Code) -> Reply {
    switch code {
    case .timedOut: .failed("The outlet took too long to answer", noNetwork: false)
    case .cannotFindHost, .dnsLookupFailed: .failed("Could not find the outlet's address", noNetwork: true)
    case .cannotConnectToHost: .failed("Could not connect to the outlet", noNetwork: true)
    case .notConnectedToInternet, .dataNotAllowed, .internationalRoamingOff, .callIsActive: .failed("There was no connection", noNetwork: true)
    case .networkConnectionLost, .cancelled: .failed("The connection was interrupted", noNetwork: true)
    default: .failed("The outlet's server had a problem", noNetwork: false)
    }
}

/// Opens a gzip file, whose packed part is plain deflate after a header of varying length.
func unzip(_ data: Data, limit: Int) throws -> Data {
    let bytes = [UInt8](data)
    guard bytes.count > 18, bytes[0] == 0x1f, bytes[1] == 0x8b, bytes[2] == 8 else { throw FeedParser.NotAFeed() }
    let flags = bytes[3]
    var start = 10
    if flags & 4 != 0 { start += 2 + Int(bytes[10]) + Int(bytes[11]) << 8 }
    // The file's name, then a comment, each ending in a zero.
    for flag: UInt8 in [8, 16] where flags & flag != 0 {
        while start < bytes.count && bytes[start] != 0 { start += 1 }
        start += 1
    }
    if flags & 2 != 0 { start += 2 }
    guard start < bytes.count - 8 else { throw FeedParser.NotAFeed() }
    var result = Data()
    let filter = try OutputFilter(.decompress, using: .zlib) { part in
        result.append(part ?? Data())
        if result.count > limit { throw TooLarge() }
    }
    try filter.write(bytes[start..<(bytes.count - 8)])
    try filter.finalize()
    return result
}
