import SwiftUI

/// A tab: a block of color with the answer, and its rows below. Pulled past an end, each edge keeps its
/// own color.
struct TabPage<Content: View>: View {
    let block: Block
    /// What the page ends in, when that is not its own color.
    var below: Color?
    @ViewBuilder let content: Content
    @Environment(\.palette) private var colors

    var body: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) { content }
                    .frame(width: geo.size.width)
                    .frame(minHeight: geo.size.height, alignment: .top)
                    .background(colors.page)
            }
            .background(VStack(spacing: 0) { block.fill; below ?? colors.page }.ignoresSafeArea())
            .environment(\.pageWidth, geo.size.width)
        }
    }
}

/// A page opened from a tab.
struct DetailPage<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content
    @Environment(\.palette) private var colors

    var body: some View {
        GeometryReader { geo in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) { content }
                    .padding(.horizontal, Gutter.page).padding(.top, 8).padding(.bottom, 40)
                    .frame(width: geo.size.width, alignment: .leading)
            }
            .environment(\.pageWidth, geo.size.width)
        }
        .background(colors.page.ignoresSafeArea())
        .pageBar(title)
    }
}
