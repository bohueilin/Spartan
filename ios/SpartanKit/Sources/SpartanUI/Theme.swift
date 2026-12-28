import CoreText
import SpartanKit
import SwiftUI

extension Color {
    init(_ hex: UInt32) {
        self.init(.sRGB, red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

/// The colors of docs/DESIGN_SYSTEM.md. Teal is what you press and what is done. Orange is only ever
/// the one thing that needs you.
struct Palette: Equatable {
    let dark: Bool
    let primary, onPrimary, soft, onSoft: Color
    let page, card, ink, quiet, container, track, outline, hairline: Color
    let needsYou, onNeedsYou, notice, onNotice, sleep: Color

    static let light = Palette(
        dark: false, primary: Color(0x0B5D4E), onPrimary: .white, soft: Color(0xD3E8DF), onSoft: Color(0x0B2E28),
        page: .white, card: .white, ink: Color(0x12241F), quiet: Color(0x47574F), container: Color(0xEBF2EE), track: Color(0xE1EAE5),
        outline: Color(0x6E837A), hairline: Color(0xD3DFD9),
        needsYou: Color(0xC65210), onNeedsYou: .white, notice: Color(0xF7E7C8), onNotice: Color(0x2A1A00), sleep: Color(0x7A5A14)
    )
    static let night = Palette(
        dark: true, primary: Color(0x84D5C4), onPrimary: Color(0x00382F), soft: Color(0x1D3A34), onSoft: Color(0xBFEFE3),
        page: Color(0x0D2A2C), card: Color(0x17393A), ink: Color(0xEAF3EF), quiet: Color(0xB4CBC3), container: Color(0x17393A), track: Color(0x23494A),
        outline: Color(0x9FBDB4), hairline: Color(0x2F5355),
        needsYou: Color(0xF6A862), onNeedsYou: Color(0x2A1A00), notice: Color(0x3E2C08), onNotice: Color(0xFBDDA6), sleep: Color(0xF0B46A)
    )
    static let dark = Palette(
        dark: true, primary: Color(0x84D5C4), onPrimary: Color(0x00382F), soft: Color(0x1D3A34), onSoft: Color(0xBFEFE3),
        page: Color(0x0C1312), card: Color(0x151E1C), ink: Color(0xEAF1EF), quiet: Color(0xA3B6B0), container: Color(0x182220), track: Color(0x26332F),
        outline: Color(0x7F958E), hairline: Color(0x2C3B37),
        needsYou: Color(0xF6A862), onNeedsYou: Color(0x2A1A00), notice: Color(0x3E2C08), onNotice: Color(0xFBDDA6), sleep: Color(0xF0B46A)
    )
}

/// The field of color a tab opens on, and what is written on it.
struct Block: Equatable {
    let fill: Color
    let ink: Color
    /// Light words, so the clock above has to be light too.
    let lightInk: Bool

    init(_ fill: UInt32, _ ink: UInt32) {
        self.fill = Color(fill)
        self.ink = Color(ink)
        lightInk = ink != 0x12241F
    }

    static func today(_ block: TodayPage.Block, dark: Bool) -> Block {
        switch block {
        case .neutral: return dark ? Block(0x1C2B27, 0xEAF1EF) : Block(0xE4ECE9, 0x12241F)
        case .noScore: return dark ? Block(0x16302A, 0xFFFFFF) : Block(0xFFF3D6, 0x12241F)
        case .recovery(.green): return dark ? Block(0x0F3523, 0x5CE09D) : Block(0x0A6B4C, 0xFFFFFF)
        case .recovery(.yellow): return dark ? Block(0x2C2205, 0xF7C628) : Block(0xFFC72E, 0x12241F)
        case .recovery(.red): return dark ? Block(0x381510, 0xFF8E7A) : Block(0xB3321D, 0xFFFFFF)
        }
    }

    static func week(dark: Bool) -> Block { dark ? Block(0x16302A, 0xFFFFFF) : Block(0x0B5D4E, 0xFFFFFF) }
    static func insights(dark: Bool) -> Block { dark ? Block(0x1C2B27, 0xEAF1EF) : Block(0x12241F, 0xFFFFFF) }
}

// MARK: - Environment

private struct PaletteKey: EnvironmentKey { static let defaultValue = Palette.light }
private struct PageWidthKey: EnvironmentKey { static let defaultValue: CGFloat = 393 }

extension EnvironmentValues {
    var palette: Palette {
        get { self[PaletteKey.self] }
        set { self[PaletteKey.self] = newValue }
    }
    var pageWidth: CGFloat {
        get { self[PageWidthKey.self] }
        set { self[PageWidthKey.self] = newValue }
    }
}

/// The palette for the system's light or dark setting. Every page and sheet starts with it.
struct Themed: ViewModifier {
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        let palette = scheme == .dark ? Palette.dark : .light
        content.environment(\.palette, palette).tint(palette.primary).foregroundStyle(palette.ink)
    }
}

// MARK: - Type

/// Text sizes, set in the system font so the person's own text size, bold text and language all apply.
enum TypeStyle {
    case display, tonight, page, step, section, row, body, small, caption, button, label, mark

    var spec: (size: CGFloat, weight: Font.Weight) {
        switch self {
        case .display: return (48, .bold)
        case .tonight: return (30, .bold)
        case .page: return (26, .bold)
        case .step: return (22, .bold)
        case .section: return (20, .bold)
        case .row: return (17, .semibold)
        case .body: return (17, .regular)
        case .small: return (15, .regular)
        case .caption: return (13, .regular)
        case .button: return (17, .semibold)
        case .label: return (15, .semibold)
        case .mark: return (13, .semibold)
        }
    }
}

extension DynamicTypeSize {
    /// Large enough that things side by side go one under the other.
    var isLarge: Bool { self >= .xxxLarge }

    /// How much body text grows at this setting, as in the system's own type table.
    var scale: CGFloat {
        switch self {
        case .xSmall: return 14 / 17
        case .small: return 15 / 17
        case .medium: return 16 / 17
        case .large: return 1
        case .xLarge: return 19 / 17
        case .xxLarge: return 21 / 17
        case .xxxLarge: return 23 / 17
        case .accessibility1: return 28 / 17
        case .accessibility2: return 33 / 17
        case .accessibility3: return 40 / 17
        case .accessibility4: return 47 / 17
        case .accessibility5: return 53 / 17
        @unknown default: return 1
        }
    }
}

private struct Typed: ViewModifier {
    let style: TypeStyle
    @Environment(\.dynamicTypeSize) private var size

    func body(content: Content) -> some View {
        let (points, weight) = style.spec
        // Headings start large, so they grow less, as the system's own do.
        let scale = points >= 20 ? min(size.scale, 1 + (size.scale - 1) * 0.45) : size.scale
        content.font(.system(size: points * scale, weight: weight)).tracking(points >= 20 ? points * scale * -0.02 : 0)
    }
}

extension View {
    func type(_ style: TypeStyle) -> some View { modifier(Typed(style: style)) }
}

/// Archivo, wide and heavy: only Today's one answer and its score.
enum Archivo {
    private static let descriptor: CTFontDescriptor? = {
        guard let url = Bundle.module.url(forResource: "archivo_variable", withExtension: "ttf"),
              let first = (CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor])?.first else { return nil }
        let axes: [Int: Double] = [0x7767_6874: 800, 0x7764_7468: 110] // wght, wdth
        return CTFontDescriptorCreateCopyWithAttributes(first, [kCTFontVariationAttribute: axes] as CFDictionary)
    }()

    static func font(_ size: CGFloat) -> CTFont {
        descriptor.map { CTFontCreateWithFontDescriptor($0, size, nil) } ?? CTFontCreateUIFontForLanguage(.emphasizedSystem, size, nil)!
    }

    static func width(_ word: String, _ font: CTFont, tracking: CGFloat) -> CGFloat {
        let text = NSAttributedString(string: word, attributes: [.init(kCTFontAttributeName as String): font, .init(kCTKernAttributeName as String): tracking])
        return CGFloat(CTLineGetTypographicBounds(CTLineCreateWithAttributedString(text), nil, nil, nil))
    }
}

/// A tab's one answer, as large as its longest word allows: a word is never broken, however large the
/// text setting or narrow the phone.
struct LoudText: View {
    let text: String
    var size: CGFloat = 54
    var archivo = true
    @Environment(\.pageWidth) private var pageWidth
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let wanted = size * min(pageWidth / 360, 1) * min(max(typeSize.scale, 1), 1.3)
        let room = pageWidth - 2 * Gutter.page
        let widest = text.split(separator: " ").map { Archivo.width(String($0), font(wanted), tracking: wanted * -0.028) }.max() ?? 0
        let fitted = wanted * min(1, room / (widest + 1))
        Text(text)
            .font(Font(font(fitted)))
            .tracking(fitted * -0.028)
            .lineSpacing(fitted * (archivo ? -0.08 : 0))
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }

    private func font(_ size: CGFloat) -> CTFont {
        archivo ? Archivo.font(size) : CTFontCreateUIFontForLanguage(.emphasizedSystem, size, nil)!
    }
}

enum Gutter {
    static let page: CGFloat = 20
}
