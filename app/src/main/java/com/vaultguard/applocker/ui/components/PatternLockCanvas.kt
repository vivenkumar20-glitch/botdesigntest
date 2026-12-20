package com.vaultguard.applocker.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Smooth 3x3 Jetpack Compose Canvas pattern lock supporting automatic midpoint snapping,
 * haptic feedback, error shake, and optional invisible-line stealth mode.
 */
@Composable
fun PatternLockCanvas(
    invisibleLine: Boolean,
    errorPulse: Int,
    enabled: Boolean = true,
    onPatternComplete: (List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val selectedNodes = remember { mutableStateListOf<Int>() }
    var fingerPosition by remember { mutableStateOf<Offset?>(null) }
    var showErrorColor by remember { mutableStateOf(false) }
    val shakeOffset = remember { Animatable(0f) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val dotInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val haloColor = if (showErrorColor) errorColor.copy(alpha = 0.22f) else primaryColor.copy(alpha = 0.18f)
    val activeColor = if (showErrorColor) errorColor else primaryColor

    LaunchedEffect(errorPulse) {
        if (errorPulse > 0) {
            showErrorColor = true
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            listOf(-18f, 18f, -12f, 12f, 0f).forEach { target ->
                shakeOffset.animateTo(target, tween(45))
            }
            showErrorColor = false
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .padding(16.dp)
            .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput

                fun nodeCenter(index: Int): Offset {
                    val col = index % 3
                    val row = index / 3
                    val stepX = size.width / 3f
                    val stepY = size.height / 3f
                    return Offset(stepX * (col + 0.5f), stepY * (row + 0.5f))
                }

                fun hitNode(pos: Offset): Int? {
                    val hitRadius = minOf(size.width, size.height) / 7.2f
                    for (idx in 0..8) {
                        val c = nodeCenter(idx)
                        if (hypot(pos.x - c.x, pos.y - c.y) <= hitRadius) {
                            return idx
                        }
                    }
                    return null
                }

                fun addNodeWithMidpoint(node: Int) {
                    val last = selectedNodes.lastOrNull()
                    if (last != null) {
                        val mid = midpointBetween(last, node)
                        if (mid != null && mid !in selectedNodes) {
                            selectedNodes.add(mid)
                        }
                    }
                    if (node !in selectedNodes) {
                        selectedNodes.add(node)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }

                detectDragGestures(
                    onDragStart = { start ->
                        selectedNodes.clear()
                        showErrorColor = false
                        fingerPosition = start
                        hitNode(start)?.let { addNodeWithMidpoint(it) }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        fingerPosition = pos
                        hitNode(pos)?.let { addNodeWithMidpoint(it) }
                    },
                    onDragEnd = {
                        fingerPosition = null
                        val result = selectedNodes.toList()
                        selectedNodes.clear()
                        if (result.isNotEmpty()) {
                            onPatternComplete(result)
                        }
                    },
                    onDragCancel = {
                        fingerPosition = null
                        selectedNodes.clear()
                    }
                )
            }
    ) {
        val stepX = size.width / 3f
        val stepY = size.height / 3f
        val centers = List(9) { idx ->
            Offset(stepX * (idx % 3 + 0.5f), stepY * (idx / 3 + 0.5f))
        }
        val dotRadius = minOf(size.width, size.height) / 30f
        val haloRadius = dotRadius * 2.9f
        val lineStroke = dotRadius * 0.72f

        // Draw connecting lines unless stealth invisible-line mode is enabled.
        if (!invisibleLine && selectedNodes.isNotEmpty()) {
            for (i in 0 until selectedNodes.lastIndex) {
                drawLine(
                    color = activeColor.copy(alpha = 0.85f),
                    start = centers[selectedNodes[i]],
                    end = centers[selectedNodes[i + 1]],
                    strokeWidth = lineStroke,
                    cap = StrokeCap.Round
                )
            }
            val currentPointer = fingerPosition
            if (currentPointer != null) {
                drawLine(
                    color = activeColor.copy(alpha = 0.45f),
                    start = centers[selectedNodes.last()],
                    end = currentPointer,
                    strokeWidth = lineStroke * 0.85f,
                    cap = StrokeCap.Round
                )
            }
        }

        // Draw 9 grid nodes.
        centers.forEachIndexed { idx, center ->
            val selected = !invisibleLine && idx in selectedNodes
            if (selected) {
                drawCircle(
                    color = haloColor,
                    radius = haloRadius,
                    center = center
                )
            }
            drawCircle(
                color = if (selected) activeColor else dotInactiveColor,
                radius = if (selected) dotRadius * 1.25f else dotRadius,
                center = center
            )
            if (selected) {
                drawCircle(
                    color = activeColor,
                    radius = haloRadius * 0.92f,
                    center = center,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2.dp.toPx(),
                        join = StrokeJoin.Round
                    )
                )
            }
        }
    }
}

private fun midpointBetween(a: Int, b: Int): Int? {
    val rowA = a / 3
    val colA = a % 3
    val rowB = b / 3
    val colB = b % 3
    val dRow = kotlin.math.abs(rowA - rowB)
    val dCol = kotlin.math.abs(colA - colB)
    return if ((dRow == 2 && dCol == 0) || (dRow == 0 && dCol == 2) || (dRow == 2 && dCol == 2)) {
        ((rowA + rowB) / 2) * 3 + ((colA + colB) / 2)
    } else {
        null
    }
}
