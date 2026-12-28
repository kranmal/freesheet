import SwiftUI

/// The colours of the page. Each has a light and a dark tone, and iOS picks.
extension Color {
    static let paper = tone(0xF1F4F3, 0x101615)
    static let card = tone(0xFFFFFF, 0x1B2422)
    static let ink = tone(0x14191A, 0xEDF2F0)
    static let soft = tone(0x38423F, 0xC3CDC9)
    static let quiet = tone(0x4C5759, 0x9DAAA5)
    static let rule = tone(0xC5CFCB, 0x2F3A37)
    static let tint = tone(0xDFE6E3, 0x24302C)
    static let leaf = tone(0x0B6B4F, 0x5CC79F)
    static let onLeaf = tone(0xFFFFFF, 0x0C1F18)
    static let marker = tone(0xFFD83D, 0xFFD83D)
    /// Print on the yellow marker, which is the same by day and night.
    static let print = tone(0x14191A, 0x14191A)

    private static func tone(_ light: UInt32, _ dark: UInt32) -> Color {
        Color(UIColor { colour(for: $0.userInterfaceStyle == .dark ? dark : light) })
    }

    private static func colour(for hex: UInt32) -> UIColor {
        UIColor(red: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1)
    }
}
