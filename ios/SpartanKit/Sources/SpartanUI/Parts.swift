import SpartanKit
import SwiftUI

/// The one filled button a page has. Orange when the person has something to do before Spartan can go on.
struct FilledButton: ButtonStyle {
    var needsYou = false
    @Environment(\.palette) private var colors
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.button)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 20).padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 52)
            .foregroundStyle(needsYou ? colors.onNeedsYou : colors.onPrimary)
            .background(needsYou ? colors.needsYou : colors.primary, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .opacity(enabled ? configuration.isPressed ? 0.75 : 1 : 0.4)
    }
}

/// A second choice, tinted instead of filled.
struct SoftButton: ButtonStyle {
    @Environment(\.palette) private var colors
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.label)
            .padding(.horizontal, 18).padding(.vertical, 8)
            .frame(minHeight: 44)
            .foregroundStyle(colors.onSoft)
            .background(colors.soft, in: Capsule())
            .opacity(enabled ? configuration.isPressed ? 0.7 : 1 : 0.4)
    }
}

/// Words that can be pressed, with room for a finger around them.
struct TextButton: ButtonStyle {
    var underlined = false
    var color: Color?
    @Environment(\.palette) private var colors

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .type(.label)
            .underline(underlined)
            .foregroundStyle(color ?? colors.primary)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
            .opacity(configuration.isPressed ? 0.5 : 1)
    }
}

/// A button that looks like its content and dims while pressed.
struct PlainPress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.contentShape(Rectangle()).opacity(configuration.isPressed ? 0.6 : 1)
    }
}

struct Card<Content: View>: View {
    var outlined = false
    @ViewBuilder let content: Content
    @Environment(\.palette) private var colors

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 22, style: .continuous)
        VStack(alignment: .leading, spacing: 6) { content }
            .padding(20)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(outlined ? colors.card : colors.container, in: shape)
            .overlay { if outlined { shape.strokeBorder(colors.dark ? colors.outline : colors.ink, lineWidth: 2) } }
    }
}

struct SectionTitle: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text).type(.section).padding(.top, 28).padding(.bottom, 8).frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }
}

/// A row that leads somewhere, with an optional value at its end.
struct LinkRow: View {
    let title: String
    var line: String?
    var value: String?
    @Environment(\.palette) private var colors
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        HStack(spacing: 12) {
            let words = VStack(alignment: .leading, spacing: 2) {
                Text(title).type(.row).foregroundStyle(colors.ink)
                if let line = line { Text(line).type(.small).foregroundStyle(colors.quiet) }
            }
            if size.isLarge {
                VStack(alignment: .leading, spacing: 2) {
                    words
                    if let value = value { Text(value).type(.row).foregroundStyle(colors.ink) }
                }
                Spacer(minLength: 0)
            } else {
                words
                Spacer(minLength: 8)
                if let value = value { Text(value).type(.row).foregroundStyle(colors.ink) }
            }
            Chevron()
        }
        .multilineTextAlignment(.leading)
        .padding(.vertical, 12)
        .frame(minHeight: 56)
        .contentShape(Rectangle())
    }
}

struct Chevron: View {
    @Environment(\.palette) private var colors

    var body: some View {
        Image(systemName: "chevron.forward").font(.system(size: 13, weight: .semibold)).foregroundStyle(colors.outline).accessibilityHidden(true)
    }
}

/// Rows with a hairline between them.
struct Rows<Item: Identifiable, Content: View>: View {
    let items: [Item]
    @ViewBuilder let row: (Item) -> Content
    @Environment(\.palette) private var colors

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                if index > 0 { colors.hairline.frame(height: 1) }
                row(item)
            }
        }
    }
}

/// Says that these are not the person's own readings, and leads to where theirs come from.
struct SampleLabel: View {
    let action: () -> Void
    @Environment(\.palette) private var colors

    var body: some View {
        Button("Sample data", action: action)
            .buttonStyle(TextButton())
            .padding(.horizontal, 14)
            .background(Capsule().fill(colors.card).padding(.vertical, 6))
    }
}

/// When files last came in and the newest day they hold: always both, and never merged.
struct ImportDates: View {
    let info: ImportInfo
    let action: () -> Void
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout = size.isLarge ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(alignment: .top, spacing: 12))
        Button(action: action) {
            layout {
                fact("Last import", Words.date(info.importedDay, "EEEMMMd"))
                fact("Newest reading", newest)
            }
            .padding(.horizontal, 14).padding(.vertical, 10)
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(lineWidth: 2))
        }
        .buttonStyle(PlainPress())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Last import: \(info.importedWords). Newest reading: \(newest).")
        .accessibilityHint("Open WHOOP data")
        .accessibilityAddTraits(.isButton)
    }

    private var newest: String { Words.date(info.lastDay, "EEEMMMd") }

    private func fact(_ name: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).type(.caption)
            Text(value).type(.row)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .multilineTextAlignment(.leading)
    }
}

extension ImportInfo {
    private var importedAt: Date { Date(timeIntervalSince1970: Double(importedAtMillis) / 1000) }
    var importedDay: Int { localEpochDay(importedAt) }
    /// "Sat, Dec 26, 9:14 AM".
    var importedWords: String { "\(Words.date(importedDay, "EEEMMMd")), \(importedAt.formatted(date: .omitted, time: .shortened))" }
}

/// A note that is worth stopping at, without alarm.
struct Notice: View {
    let text: String
    @Environment(\.palette) private var colors

    var body: some View {
        Text(text).type(.small).foregroundStyle(colors.onNotice)
            .padding(14).frame(maxWidth: .infinity, alignment: .leading)
            .background(colors.notice, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

/// A page that comes up from below: its name, a way out, and its buttons always in reach.
struct SheetPage<Content: View, Actions: View>: View {
    let title: String
    @ViewBuilder let content: Content
    @ViewBuilder let actions: Actions
    @Environment(\.dismiss) private var dismiss

    var body: some View { SheetBody(title: title, close: { dismiss() }, content: content, actions: actions).modifier(Themed()) }
}

private struct SheetBody<Content: View, Actions: View>: View {
    let title: String
    let close: () -> Void
    let content: Content
    let actions: Actions
    @Environment(\.palette) private var colors

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .top) {
                    Text(title).type(.page).padding(.top, 6).accessibilityAddTraits(.isHeader)
                    Spacer(minLength: 12)
                    Button(action: close) {
                        Image(systemName: "xmark").font(.system(size: 14, weight: .bold)).foregroundStyle(colors.quiet)
                            .frame(width: 30, height: 30).background(colors.track, in: Circle()).frame(width: 44, height: 44)
                    }
                    .buttonStyle(PlainPress())
                    .accessibilityLabel("Close")
                }
                .padding(.bottom, 8)
                content
            }
            .padding(.horizontal, Gutter.page).padding(.top, 20).padding(.bottom, 24)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 4) { actions }.padding(.horizontal, Gutter.page).padding(.vertical, 10).frame(maxWidth: .infinity).background(colors.page)
        }
        .background(colors.page.ignoresSafeArea())
    }
}

extension SheetPage where Actions == EmptyView {
    init(title: String, @ViewBuilder content: () -> Content) {
        self.init(title: title, content: content) { EmptyView() }
    }
}
