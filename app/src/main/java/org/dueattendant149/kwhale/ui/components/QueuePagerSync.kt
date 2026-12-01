package org.dueattendant149.kwhale.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Shared Pager <-> Player queue synchronization without stale index captures,
 * double jumps, or fight-back during programmatic/user interruptions.
 */
@Composable
fun rememberSyncedQueuePagerState(
    queueSize: Int,
    activeIndex: Int,
    reducedMotion: Boolean,
    onSelectPage: (Int) -> Unit,
): PagerState {
    val safeCount = queueSize.coerceAtLeast(1)
    val safeActive = activeIndex.coerceIn(0, safeCount - 1)
    val pagerState = rememberPagerState(
        initialPage = safeActive,
        pageCount = { safeCount },
    )
    val latestActive by rememberUpdatedState(safeActive)
    val latestCount by rememberUpdatedState(safeCount)
    val latestOnSelect by rememberUpdatedState(onSelectPage)
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var pendingTarget by remember { mutableIntStateOf(-1) }

    // User swipe settle -> dispatch track change using live latestActive.
    LaunchedEffect(pagerState) {
        snapshotFlow {
            Triple(pagerState.isScrollInProgress, pagerState.currentPage, pagerState.settledPage)
        }
            .distinctUntilChanged()
            .collect { (scrolling, current, settled) ->
                if (scrolling && !isProgrammaticScroll) {
                    pendingTarget = -1
                } else if (!scrolling && !isProgrammaticScroll && current == settled) {
                    val target = settled.coerceIn(0, latestCount - 1)
                    if (pendingTarget != -1) {
                        if (target == pendingTarget) pendingTarget = -1
                    } else if (target != latestActive) {
                        pendingTarget = target
                        latestOnSelect(target)
                    }
                }
            }
    }

    // External track/queue change -> animate cleanly from live position (interruptible).
    LaunchedEffect(safeActive, safeCount) {
        if (safeActive == pendingTarget) {
            pendingTarget = -1
            return@LaunchedEffect
        }
        pendingTarget = -1
        if (pagerState.currentPage == safeActive && !pagerState.isScrollInProgress) {
            return@LaunchedEffect
        }
        isProgrammaticScroll = true
        try {
            if (reducedMotion || abs(safeActive - pagerState.currentPage) > 2) {
                pagerState.scrollToPage(safeActive)
            } else {
                pagerState.animateScrollToPage(
                    page = safeActive,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
        } finally {
            isProgrammaticScroll = false
        }
    }

    return pagerState
}

@Composable
fun queuePagerFlingBehavior(pagerState: PagerState): TargetedFlingBehavior =
    PagerDefaults.flingBehavior(
        state = pagerState,
        snapAnimationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
    )
