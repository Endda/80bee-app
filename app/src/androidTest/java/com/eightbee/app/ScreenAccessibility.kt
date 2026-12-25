package com.eightbee.app

import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue

/** Runs [assertAccessible] on every part of a scrolling screen, moving down about half a screen at a time. */
fun ComposeContentTestRule.assertAccessibleToBottom() {
    // The outermost one: a log inside the screen can scroll too.
    val scroller = onAllNodes(
        hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    ).onFirst()
    while (true) {
        assertAccessible()
        val node = scroller.fetchSemanticsNode()
        val range = node.config[SemanticsProperties.VerticalScrollAxisRange]
        if (range.value() >= range.maxValue()) return
        scroller.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, node.size.height * 0.6f) }
    }
}

/**
 * Checks what's on screen now: a heading, a name and 48dp target for everything clickable, and no text cut off or
 * split mid-word. Android 14+ also runs Google's Accessibility Test Framework, which older versions don't support.
 */
fun ComposeContentTestRule.assertAccessible() {
    waitForIdle()
    val minimum = with(density) { 48.dp.roundToPx() }
    val problems = buildList {
        if (onAllNodes(isHeading()).fetchSemanticsNodes().isEmpty()) add("no heading on screen")
        onAllNodes(clickable).fetchSemanticsNodes().forEach { node ->
            if (node.label().isBlank()) add("no name: $node")
            val touch = node.touchBoundsInRoot
            val isVisible = !touch.isEmpty // Empty when a sideways-scrolling row has moved it out of sight.
            if (isVisible && node.isAwayFromEdges(minimum) && (touch.height < minimum - 1 || touch.width < minimum - 1)) {
                add("target under 48dp: '${node.label()}' is ${touch.width}x${touch.height} px, needs $minimum")
            }
        }
        onAllNodes(hasTextLayout, useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
            node.textLayout()?.let { layout ->
                val text = layout.layoutInput.text.text
                if (layout.isCutOff()) add("text cut off: '$text' (${layout.size}, needs ${layout.multiParagraph.height} high)")
                layout.splitWord()?.let { add("word split across lines: '$it' in '$text'") }
            }
        }
    }
    assertTrue(problems.joinToString("\n"), problems.isEmpty())

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        enableAccessibilityChecks()
        // An open dialog is a root of its own.
        val roots = onAllNodes(isRoot())
        repeat(roots.fetchSemanticsNodes().size) { roots[it].tryPerformAccessibilityChecks() }
    }
}

private val clickable = SemanticsMatcher("is clickable") { SemanticsActions.OnClick in it.config }
private val hasTextLayout = SemanticsMatcher("has text") { SemanticsActions.GetTextLayoutResult in it.config }

/** False when a [minimum]-sized target could be clipped by the scrolling area; it's measured after the next scroll. */
private fun SemanticsNode.isAwayFromEdges(minimum: Int): Boolean {
    val scroller = generateSequence(parent) { it.parent }
        .firstOrNull { SemanticsProperties.VerticalScrollAxisRange in it.config } ?: return true
    val area = scroller.boundsInRoot
    val center = positionInRoot.y + size.height / 2f
    val half = maxOf(size.height, minimum) / 2f
    return center - half >= area.top && center + half <= area.bottom
}

private fun SemanticsNode.label(): String = listOfNotNull(
    config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(),
    config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
).joinToString(" ")

private fun SemanticsNode.textLayout(): TextLayoutResult? {
    val results = mutableListOf<TextLayoutResult>()
    config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
    return results.firstOrNull()
}

/**
 * Like `hasVisualOverflow`, which also reports a single line that fits, because of how it rounds the width.
 * The line edges are imprecise in centered text and the line width counts trailing spaces, so both have to be too wide.
 */
private fun TextLayoutResult.isCutOff(): Boolean =
    multiParagraph.didExceedMaxLines || multiParagraph.height > size.height + 1 ||
        (0 until lineCount).any { minOf(getLineRight(it) - getLineLeft(it), multiParagraph.getLineWidth(it)) > size.width + 1 }

/**
 * The first word broken in the middle by a line end, or null. A part of a package name may break once [LONG_NAME_PART]
 * letters of it are on the line: the phone's own apps have parts too long for any line of large text.
 */
private fun TextLayoutResult.splitWord(): String? {
    val text = layoutInput.text.text
    return (0 until lineCount - 1).map { getLineEnd(it) }
        .filter { end -> end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter() }
        .firstNotNullOfOrNull { end ->
            val start = text.substring(0, end).takeLastWhile(Char::isLetter)
            val isInName = text.getOrNull(end - start.length - 1) == '\u200B' // from wrapLongNames
            if (isInName && start.length >= LONG_NAME_PART) null else start + "|" + text.substring(end).takeWhile(Char::isLetter)
        }
}

private const val LONG_NAME_PART = 14
