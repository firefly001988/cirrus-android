package dev.cirrus.port.ui

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class FluentScrollBarTest {
    private data class Item(
        override val index: Int,
        override val offset: Int,
        override val size: Int,
    ) : LazyListItemInfo {
        override val key: Any get() = index
    }

    private class Info(
        override val visibleItemsInfo: List<Item>,
        override val totalItemsCount: Int = 20,
        override val beforeContentPadding: Int = 56,
        override val afterContentPadding: Int = 24,
        override val mainAxisItemSpacing: Int = 6,
    ) : LazyListLayoutInfo {
        override val viewportStartOffset = -beforeContentPadding
        override val viewportEndOffset = 300 - beforeContentPadding
    }

    @Test fun paddingAndInterItemGapsAreIncludedExactlyOnce() {
        fun info(first: Int, offset: Int) = Info(List(5) { Item(first + it, offset + it * 54, 48) })
        val start = info(0, 0).indicatorMetrics(false, true)!!
        val middle = info(7, -49).indicatorMetrics(true, true)!!
        val end = info(15, -44).indicatorMetrics(true, false)!!
        for (value in listOf(start, middle, end)) {
            assertEquals(300f, value.viewport, .001f)
            assertEquals(854f, value.range, .001f)
            assertEquals(300f / 1154f, value.visibleRatio, .001f)
        }
        assertEquals(0f, start.fraction, .001f)
        assertEquals(.5f, middle.fraction, .001f)
        assertEquals(1f, end.fraction, .001f)
    }

    @Test fun detailHeaderDoesNotMoveTheThumbOrEnterTheStride() {
        val anchor = ScrollAnchor(1, 36, 92)
        fun detail(offset: Int, leading: Boolean = true): ScrollMetrics? {
            val items = buildList {
                if (leading) add(Item(0, offset - 308, 308))
                repeat(5) { add(Item(it + 1, offset + it * 60, 60)) }
            }
            return Info(items, 21, 0, 84, 0).indicatorMetrics(true, true, anchor)
        }
        assertNull(detail(37))
        val start = detail(36)!!
        assertEquals(0f, start.fraction, .0001f)
        assertEquals(60f, start.stride, .0001f)
        assertEquals(208f, start.viewport, .0001f)
        assertEquals(1020f, start.range, .0001f)
        val before = detail(1)!!
        val after = detail(-1, leading = false)!!
        assertEquals(before.visibleRatio, after.visibleRatio, .0001f)
        assertEquals(2f / 1020f, after.fraction - before.fraction, .0001f)
        val bottom = Info(listOf(Item(20, 156, 60)), 21, 0, 84, 0)
        assertEquals(1f, bottom.indicatorMetrics(true, false, anchor)!!.fraction, .0001f)
    }

    @Test fun discoveryCarouselAndInsetAreExcludedFromTheLogicalList() {
        val anchor = ScrollAnchor(1, 0, 92)
        fun page(first: Int, y: Int) = Info(List(3) { Item(first + it, y + it * 100, 84) },
            totalItemsCount = 13, beforeContentPadding = 104, afterContentPadding = 92, mainAxisItemSpacing = 16)
        assertNull(page(1, 1).indicatorMetrics(true, true, anchor))
        val top = page(1, 0).indicatorMetrics(true, true, anchor)!!
        assertEquals(0f, top.fraction, .0001f)
        assertEquals(1080f, top.range, .0001f)
        assertEquals(0.5f, page(6, -40).indicatorMetrics(true, true, anchor)!!.fraction, .0001f)
        assertNull(Info(listOf(Item(0, -210, 400)), 1).indicatorMetrics(true, true, anchor))
    }

    @Test fun titleOnlyAndShortPagesRespectTheActualCollapsePoint() {
        val anchor = ScrollAnchor(0, -76, 92)
        val before = Info(listOf(Item(0, -75, 620)), 1, 116, 92, 0)
        assertNull(before.indicatorMetrics(true, true, anchor))
        val after = Info(listOf(Item(0, -76, 620)), 1, 116, 92, 0)
        val metrics = after.indicatorMetrics(true, true, anchor)!!
        assertEquals(0f, metrics.fraction, .0001f)
        assertEquals(452f, metrics.range, .0001f)
        assertNull(Info(listOf(Item(0, -42, 134)), 1, 116, 92, 0)
            .indicatorMetrics(true, false, anchor))
    }

    @Test fun measuredVariableRowsAndOversizedSingleItemRemainScrollable() {
        val list = Info(listOf(Item(0, -45, 70), Item(1, 33, 132)), 2, 100, 80, 8)
        val middle = list.indicatorMetrics(true, true)!!
        assertEquals(90f, middle.range, .001f)
        assertEquals(.5f, middle.fraction, .001f)
        val single = Info(listOf(Item(0, -300, 900)), 1, 0, 0)
        assertEquals(.5f, single.indicatorMetrics(true, true)!!.fraction, .001f)
        assertNull(single.indicatorMetrics(false, false))
        assertNull(Info(emptyList()).indicatorMetrics(false, true))
    }

    @Test fun shortHorizontalAndReversedTracksKeepTheThumbInside() {
        assertNull(scrollRail(23f, 1f, .5f, false))
        for (length in listOf(24f, 42f, 64f, 200f, 600f)) {
            for (ratio in listOf(.0003f, .4f, .9999f)) {
                val rail = scrollRail(length, 1f, ratio, false)!!
                val mirrored = scrollRail(length, 1f, ratio, true)!!
                assertTrue(rail.travel > 0f)
                assertTrue(rail.thumbSize >= minOf(15f, rail.length / 2f))
                assertTrue(rail.position(0f) >= 0f)
                assertTrue(rail.position(1f) + rail.thumbSize <= length)
                for (i in 0..10) {
                    val f = i / 10f
                    assertEquals(rail.position(f), mirrored.position(1 - f), .001f)
                    assertEquals(f, rail.move(0f, rail.travel * f), .001f)
                    assertEquals(f, mirrored.move(0f, -rail.travel * f), .001f)
                }
                assertEquals(1f, rail.move(.5f, length), 0f)
                assertEquals(0f, mirrored.move(.5f, length), 0f)
            }
        }
    }

    @Test fun miniPlayerOnlyShortensTheRailsItCovers() {
        val list = Rect(988f, 100f, 1000f, 700f)
        val shelf = Rect(30f, 580f, 960f, 592f)
        val player = Rect(120f, 580f, 995f, 640f)
        assertEquals(476f, unobstructedLength(list, player, horizontal = false, gap = 4f), .001f)
        assertEquals(0f, unobstructedLength(shelf, player, horizontal = true, gap = 4f), .001f)
        assertEquals(600f, unobstructedLength(list, Rect.Zero, horizontal = false, gap = 4f), .001f)
        assertEquals(600f, unobstructedLength(list, player.copy(right = 984f), false, 4f), .001f)
    }
}
