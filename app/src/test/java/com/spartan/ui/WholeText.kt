package com.spartan.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals

/** Every text and spoken description on screen, sheets and menus included, from the unmerged tree. */
internal fun ComposeContentTestRule.everythingSaid(): List<String> =
    onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

/**
 * Fails for any text that breaks inside a word or a unit such as mg/dL, is cut off, or runs past the
 * edge. Needs native graphics, so letters have a width.
 */
internal fun ComposeContentTestRule.assertEveryTextIsWhole() {
    val edge = onAllNodes(isRoot()).fetchSemanticsNodes().maxOf { it.boundsInRoot.right }
    val torn = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
        val layout = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()
        val text = layout.layoutInput.text.text
        val insideAWord = (0 until layout.lineCount - 1).map { layout.getLineEnd(it) }.any { !text[it - 1].isWhitespace() && text[it - 1] != '-' }
        text.takeIf { insideAWord || layout.didOverflowHeight || node.boundsInRoot.right > edge + 1f }
    }
    assertEquals(emptyList<String>(), torn)
}
