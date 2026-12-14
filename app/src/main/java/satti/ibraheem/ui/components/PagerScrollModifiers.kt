package satti.ibraheem.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/**
 * Applies [horizontalScroll] while consuming leftover horizontal scroll/fling deltas once the
 * row actually overflows ([ScrollState.maxValue] > 0), preventing edge drags from bubbling up
 * into a parent HorizontalPager and accidentally switching tabs.
 */
@Composable
fun Modifier.horizontalScrollWithPagerGuard(scrollState: ScrollState): Modifier {
    val connection = remember(scrollState) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = if (scrollState.maxValue > 0) Offset(available.x, 0f) else Offset.Zero

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity
            ): Velocity = if (scrollState.maxValue > 0) Velocity(available.x, 0f) else Velocity.Zero
        }
    }
    return this
        .nestedScroll(connection)
        .horizontalScroll(scrollState)
}

/**
 * Consumes leftover horizontal scroll/fling deltas for swipeable overlays (such as
 * SwipeToDismissBox) inside a parent HorizontalPager so swipes don't accidentally change tabs.
 */
@Composable
fun Modifier.horizontalSwipePagerGuard(): Modifier {
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = Offset(available.x, 0f)

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity
            ): Velocity = Velocity(available.x, 0f)
        }
    }
    return this.nestedScroll(connection)
}
