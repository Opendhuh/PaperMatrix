package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * 通用三层纵向阶梯物理堆叠引擎（用于首屏三张铜版纸卡片与右页三只牛皮纸档案袋）。
 *
 * 物理松弛感与交互规则：
 * - [orderedIds] 固定包含 3 个元素：index 0 = 最底层，index 1 = 中间层，index 2 = 最顶层展开态。
 * - 下层两张卡片自带克制的自然微倾角（[backTiltDeg] / [midTiltDeg]）与轻微水平错位
 *   （[backShiftX] / [midShiftX]），营造实体厚卡纸随手叠放的有机层次。
 * - 当任意卡片被抽至最顶层（`stackRank == 2`）时，经由弹簧阻尼动效平滑回正至 `0°`、偏移 `0dp`，
 *   保证阅读、点按与键盘输入的绝对工整。
 */
@Composable
fun <T : Any> SteppedThreeCardDeck(
    orderedIds: List<T>,
    onBringToFront: (T) -> Unit,
    onCycleDeck: (forward: Boolean) -> Unit,
    onDragSheenChanged: (Float) -> Unit = {},
    backTiltDeg: Float = -1.6f,
    midTiltDeg: Float = 1.2f,
    backShiftX: Dp = (-5).dp,
    midShiftX: Dp = 4.dp,
    modifier: Modifier = Modifier,
    cardContent: @Composable (
        id: T,
        stackRank: Int,
        isFront: Boolean,
        peekHeight: Dp,
        onPullToFront: () -> Unit
    ) -> Unit
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableHeight = maxHeight
        // 露边高度按可用空间自适应，确保两张底层卡片露边均拥有 ≥76dp 的可交互热区
        val peekHeight = (availableHeight * 0.148f).coerceIn(74.dp, 90.dp)
        val frontCardHeight = (availableHeight - peekHeight * 2).coerceAtLeast(240.dp)
        var dragAccumulator by remember { mutableFloatStateOf(0f) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(orderedIds) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dragAccumulator < -72f) {
                                onCycleDeck(true)
                            } else if (dragAccumulator > 72f) {
                                onCycleDeck(false)
                            }
                            dragAccumulator = 0f
                            onDragSheenChanged(0f)
                        },
                        onDragCancel = {
                            dragAccumulator = 0f
                            onDragSheenChanged(0f)
                        },
                        onVerticalDrag = { _, dragAmount ->
                            dragAccumulator += dragAmount
                            onDragSheenChanged((dragAccumulator / 240f).coerceIn(-1f, 1f))
                        }
                    )
                }
        ) {
            orderedIds.forEachIndexed { stackRank, id ->
                key(id) {
                    val isFront = stackRank == orderedIds.lastIndex

                    val targetTopOffset = when (stackRank) {
                        0 -> 2.dp
                        1 -> peekHeight + 1.dp
                        else -> peekHeight * 2
                    }
                    val targetSideInset = when (stackRank) {
                        0 -> 13.dp
                        1 -> 7.dp
                        else -> 0.dp
                    }
                    val targetRotation = when (stackRank) {
                        0 -> backTiltDeg
                        1 -> midTiltDeg
                        else -> 0f
                    }
                    val targetShiftX = when (stackRank) {
                        0 -> backShiftX
                        1 -> midShiftX
                        else -> 0.dp
                    }
                    val targetHeight = when (stackRank) {
                        0 -> frontCardHeight + peekHeight * 0.45f
                        1 -> frontCardHeight + peekHeight * 0.25f
                        else -> frontCardHeight
                    }

                    val springDp = spring<Dp>(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                    val springInsetDp = spring<Dp>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                    val springFloat = spring<Float>(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )

                    val animatedTop by animateDpAsState(targetTopOffset, springDp, label = "deck_top_$id")
                    val animatedSideInset by animateDpAsState(targetSideInset, springInsetDp, label = "deck_inset_$id")
                    val animatedShiftX by animateDpAsState(targetShiftX, springDp, label = "deck_shiftX_$id")
                    val animatedRotation by animateFloatAsState(targetRotation, springFloat, label = "deck_rot_$id")
                    val animatedZ by animateFloatAsState(
                        targetValue = stackRank.toFloat() * 2f + 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "deck_z_$id"
                    )

                    // 前卡随手指纵向拖拽轻微跟手，增强纸张抽出阻尼触感
                    val liveDragNudge = if (isFront) (dragAccumulator * 0.12f).coerceIn(-22f, 22f).dp else 0.dp

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(animatedZ)
                            .offset(y = animatedTop + liveDragNudge)
                            .padding(horizontal = animatedSideInset.coerceAtLeast(0.dp))
                            .height(targetHeight)
                            .graphicsLayer {
                                rotationZ = animatedRotation
                                translationX = animatedShiftX.toPx()
                                transformOrigin = TransformOrigin(0.5f, 0.32f)
                            }
                    ) {
                        cardContent(
                            id,
                            stackRank,
                            isFront,
                            peekHeight
                        ) { onBringToFront(id) }
                    }
                }
            }
        }
    }
}
