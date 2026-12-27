package com.ayato.notes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ayato.notes.data.NoteGraph
import com.ayato.notes.data.NoteGraphEdge
import com.ayato.notes.data.NoteGraphNode
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val graphNodeWidth = 164.dp
private val graphNodeHeight = 78.dp
private const val MIN_GRAPH_ZOOM = 0.01f
private const val MAX_GRAPH_ZOOM = 4f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteGraphScreen(
    graphFlow: StateFlow<NoteGraph>,
    onBack: () -> Unit,
    onOpenNote: (Long) -> Unit
) {
    val graph by graphFlow.collectAsStateWithLifecycle()
    var isListMode by rememberSaveable { mutableStateOf(false) }
    var selectedNodeId by rememberSaveable { mutableStateOf<Long?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val nodePositions = remember { mutableStateMapOf<Long, Offset>() }
    var lastGraphIds by remember { mutableStateOf(emptyList<Long>()) }
    var lastCanvasSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val graphIds = graph.nodes.map(NoteGraphNode::id)
    val nodeWidthPx = with(density) { graphNodeWidth.toPx() }
    val nodeHeightPx = with(density) { graphNodeHeight.toPx() }

    fun fitAll() {
        if (graph.nodes.isEmpty() || canvasSize.width <= 0 || canvasSize.height <= 0) {
            zoom = 1f
            pan = Offset.Zero
            return
        }
        val bounds = graphBounds(nodePositions.values.toList(), nodeWidthPx, nodeHeightPx)
        val availableWidth = (canvasSize.width - with(density) { 40.dp.toPx() }).coerceAtLeast(1f)
        val availableHeight = (canvasSize.height - with(density) { 40.dp.toPx() }).coerceAtLeast(1f)
        zoom = min(availableWidth / bounds.width, availableHeight / bounds.height)
            .coerceIn(MIN_GRAPH_ZOOM, 2f)
        pan = Offset.Zero
    }

    fun resetView() {
        val defaults = defaultGraphPositions(graph.nodes.size, canvasSize, density)
        nodePositions.clear()
        graph.nodes.forEachIndexed { index, node ->
            defaults.getOrNull(index)?.let { nodePositions[node.id] = it }
        }
        zoom = 1f
        pan = Offset.Zero
    }

    LaunchedEffect(graphIds, canvasSize) {
        if (graphIds.isEmpty()) {
            nodePositions.clear()
            selectedNodeId = null
            lastGraphIds = emptyList()
            lastCanvasSize = canvasSize
        } else if (canvasSize.width > 0 && canvasSize.height > 0) {
            val idSet = graphIds.toSet()
            nodePositions.keys.toList().filterNot(idSet::contains).forEach(nodePositions::remove)
            val defaults = defaultGraphPositions(graph.nodes.size, canvasSize, density)
            graph.nodes.forEachIndexed { index, node ->
                if (node.id !in nodePositions) defaults.getOrNull(index)?.let { nodePositions[node.id] = it }
            }
            if (graphIds != lastGraphIds || canvasSize != lastCanvasSize) fitAll()
            lastGraphIds = graphIds
            lastCanvasSize = canvasSize
            if (selectedNodeId !in idSet) selectedNodeId = null
        }
    }

    BackHandler(onBack = onBack)
    val positions = nodePositions.toMap()
    val bounds = graphBounds(positions.values.toList(), nodeWidthPx, nodeHeightPx)
    val screenCenters = graph.nodes.mapNotNull { node ->
        positions[node.id]?.let { node.id to graphScreenPoint(it, bounds.center, canvasSize, pan, zoom) }
    }.toMap()
    val selectedNode = graph.nodes.firstOrNull { it.id == selectedNodeId }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "返回笔记列表" }
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                },
                title = { Text("笔记关系图", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "${graph.nodes.size} 个节点 · ${graph.edges.size} 条链接",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !isListMode,
                    onClick = { isListMode = false },
                    label = { Text("图视图") },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "切换到关系图画布" }
                )
                FilterChip(
                    selected = isListMode,
                    onClick = { isListMode = true },
                    label = { Text("列表视图") },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "切换到可访问的笔记与链接列表" }
                )
            }

            if (!isListMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = ::fitAll,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { contentDescription = "适配全部节点到画布" }
                    ) { Text("适配全部") }
                    TextButton(
                        onClick = ::resetView,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { contentDescription = "重置节点位置、缩放和平移" }
                    ) { Text("重置视图") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { zoom = (zoom / 1.25f).coerceIn(MIN_GRAPH_ZOOM, MAX_GRAPH_ZOOM) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "缩小关系图" }
                    ) { Text("−", style = MaterialTheme.typography.titleLarge) }
                    Text("${(zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    IconButton(
                        onClick = { zoom = (zoom * 1.25f).coerceIn(MIN_GRAPH_ZOOM, MAX_GRAPH_ZOOM) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "放大关系图" }
                    ) { Text("+", style = MaterialTheme.typography.titleLarge) }
                }
                Text(
                    "拖动节点可移动；拖动画布可平移，双指可缩放。箭头表示 A → B（由来源指向目标）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                if (graph.nodes.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) { Text("还没有可显示的笔记关系。") }
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .onSizeChanged { canvasSize = it }
                    ) {
                        val edgeColor = MaterialTheme.colorScheme.outline
                        val selectedEdgeColor = MaterialTheme.colorScheme.primary
                        Canvas(
                            modifier = Modifier.fillMaxSize().clipToBounds()
                                .semantics {
                                    contentDescription = "笔记关系图，共 ${graph.nodes.size} 个节点、${graph.edges.size} 条有向链接。箭头表示来源笔记指向目标笔记；可切换列表视图浏览全部内容。"
                                }
                                .pointerInput(Unit) {
                                    detectTransformGestures { centroid, panChange, zoomChange, _ ->
                                        val oldZoom = zoom
                                        val newZoom = (oldZoom * zoomChange).coerceIn(MIN_GRAPH_ZOOM, MAX_GRAPH_ZOOM)
                                        val center = Offset(size.width / 2f, size.height / 2f)
                                        val focal = centroid - center - pan
                                        pan = centroid - center - focal * (newZoom / oldZoom) + panChange
                                        zoom = newZoom
                                    }
                                }
                        ) {
                            drawGraphEdges(
                                graph = graph,
                                centers = screenCenters,
                                nodeWidth = nodeWidthPx * zoom,
                                nodeHeight = nodeHeightPx * zoom,
                                normalColor = edgeColor,
                                selectedColor = selectedEdgeColor,
                                selectedNodeId = selectedNodeId
                            )
                        }
                        val visibleHalfWidth = nodeWidthPx * zoom / 2f
                        val visibleHalfHeight = nodeHeightPx * zoom / 2f
                        graph.nodes.forEach { node ->
                            val center = screenCenters[node.id] ?: return@forEach
                            if (
                                center.x + visibleHalfWidth < 0f || center.x - visibleHalfWidth > canvasSize.width ||
                                center.y + visibleHalfHeight < 0f || center.y - visibleHalfHeight > canvasSize.height
                            ) return@forEach
                            GraphNodeChip(
                                node = node,
                                isSelected = node.id == selectedNodeId,
                                width = graphNodeWidth,
                                height = graphNodeHeight,
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (center.x - nodeWidthPx / 2f).roundToInt(),
                                            (center.y - nodeHeightPx / 2f).roundToInt()
                                        )
                                    }
                                    .size(graphNodeWidth, graphNodeHeight)
                                    .graphicsLayerScale(zoom)
                                    .graphNodeGesture(
                                        nodeId = node.id,
                                        onTap = { selectedNodeId = node.id },
                                        onDrag = { delta ->
                                            nodePositions[node.id] = (nodePositions[node.id] ?: positions[node.id] ?: Offset.Zero) + delta
                                        }
                                    )
                                    .zIndex(if (node.id == selectedNodeId) 1f else 0f)
                                    .semantics(mergeDescendants = true) {
                                        role = Role.Button
                                        contentDescription = buildString {
                                            append(node.title)
                                            if (node.isDeleted) append("，回收站中的笔记")
                                            if (node.isMissing) append("，目标笔记已永久删除")
                                            append(if (node.id == selectedNodeId) "，已选中；双击或执行选择操作以选中" else "，双击或执行选择操作以选中")
                                        }
                                        selected = node.id == selectedNodeId
                                        onClick(label = "选择 ${node.title}") {
                                            selectedNodeId = node.id
                                            true
                                        }
                                    }
                            )
                        }
                    }
                    selectedNode?.let { node ->
                        SelectedGraphNode(
                            node = node,
                            onOpen = { if (!node.isMissing && !node.isDeleted) onOpenNote(node.id) }
                        )
                    }
                }
            } else {
                Text(
                    "链接方向：A → B 表示 A 笔记中链接到 B。列表包含所有节点（包括无链接笔记）和每一条有向链接。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
                val nodeById = remember(graph.nodes) { graph.nodes.associateBy(NoteGraphNode::id) }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "graph-node-heading") {
                        Text("笔记节点", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp, start = 4.dp))
                    }
                    items(graph.nodes, key = { "node-${it.id}" }) { node ->
                        GraphListNode(node = node, onOpen = onOpenNote)
                    }
                    item(key = "graph-edge-heading") {
                        Text("有向链接", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                    }
                    if (graph.edges.isEmpty()) {
                        item(key = "graph-no-edges") {
                            Text("当前没有笔记链接。", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
                        }
                    } else {
                        items(graph.edges, key = { "edge-${it.sourceNoteId}-${it.targetNoteId}" }) { edge ->
                            GraphListEdge(edge = edge, nodeById = nodeById)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphNodeChip(
    node: NoteGraphNode,
    isSelected: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier
) {
    val background = when {
        node.isMissing -> MaterialTheme.colorScheme.errorContainer
        node.isDeleted -> MaterialTheme.colorScheme.surfaceVariant
        isSelected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val foreground = when {
        node.isMissing -> MaterialTheme.colorScheme.onErrorContainer
        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = background,
        border = androidx.compose.foundation.BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = if (isSelected) 5.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                node.title.ifBlank { "无标题" },
                style = MaterialTheme.typography.bodyMedium,
                color = foreground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val status = when {
                node.isMissing -> "目标已永久删除"
                node.isDeleted -> "回收站"
                else -> null
            }
            if (status != null) {
                Text(status, style = MaterialTheme.typography.labelSmall, color = foreground, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SelectedGraphNode(node: NoteGraphNode, onOpen: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(node.title.ifBlank { "无标题" }, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                when {
                    node.isMissing -> "这是已永久删除笔记留下的链接目标。"
                    node.isDeleted -> "这条笔记在回收站中。"
                    else -> "已选中；点击下方按钮打开笔记。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!node.isMissing && !node.isDeleted) {
                Button(
                    onClick = onOpen,
                    modifier = Modifier.align(Alignment.End).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) { Text("打开笔记") }
            }
        }
    }
}

@Composable
private fun GraphListNode(node: NoteGraphNode, onOpen: (Long) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(node.title.ifBlank { "无标题" }, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                when {
                    node.isMissing -> "已永久删除的链接目标"
                    node.isDeleted -> "回收站中的笔记"
                    else -> "笔记节点 · ID ${node.id}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!node.isMissing && !node.isDeleted) {
                TextButton(
                    onClick = { onOpen(node.id) },
                    modifier = Modifier.align(Alignment.End).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                ) { Text("打开笔记") }
            }
        }
    }
}

@Composable
private fun GraphListEdge(edge: NoteGraphEdge, nodeById: Map<Long, NoteGraphNode>) {
    val source = nodeById[edge.sourceNoteId]
    val target = nodeById[edge.targetNoteId]
    val sourceTitle = source?.title?.ifBlank { "无标题" } ?: "未知来源"
    val targetTitle = target?.title?.ifBlank { "无标题" } ?: "未知目标"
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp)
                .semantics {
                    contentDescription = "$sourceTitle，笔记 ID ${edge.sourceNoteId}，指向 $targetTitle，笔记 ID ${edge.targetNoteId}"
                }
        ) {
            Text("$sourceTitle → $targetTitle", style = MaterialTheme.typography.bodyLarge)
            Text(
                "来源 ID ${edge.sourceNoteId} · 目标 ID ${edge.targetNoteId}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun Modifier.graphNodeGesture(
    nodeId: Long,
    onTap: () -> Unit,
    onDrag: (Offset) -> Unit
): Modifier = pointerInput(nodeId) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val dragStart = awaitTouchSlopOrCancellation(down.id) { change, over ->
            change.consume()
            onDrag(over)
        }
        if (dragStart != null) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val delta = change.position - change.previousPosition
                if (delta != Offset.Zero) {
                    onDrag(delta)
                    change.consume()
                }
            }
        } else {
            val up = waitForUpOrCancellation()
            if (up != null) onTap()
        }
    }
}

private fun Modifier.graphicsLayerScale(scale: Float): Modifier = this.graphicsLayer {
    scaleX = scale
    scaleY = scale
}

private data class GraphBounds(val center: Offset, val width: Float, val height: Float)

private fun graphBounds(points: List<Offset>, nodeWidth: Float, nodeHeight: Float): GraphBounds {
    if (points.isEmpty()) return GraphBounds(Offset.Zero, nodeWidth.coerceAtLeast(1f), nodeHeight.coerceAtLeast(1f))
    val minX = points.minOf(Offset::x) - nodeWidth / 2f
    val maxX = points.maxOf(Offset::x) + nodeWidth / 2f
    val minY = points.minOf(Offset::y) - nodeHeight / 2f
    val maxY = points.maxOf(Offset::y) + nodeHeight / 2f
    return GraphBounds(
        center = Offset((minX + maxX) / 2f, (minY + maxY) / 2f),
        width = (maxX - minX).coerceAtLeast(1f),
        height = (maxY - minY).coerceAtLeast(1f)
    )
}

private fun graphScreenPoint(world: Offset, center: Offset, size: IntSize, pan: Offset, zoom: Float): Offset =
    Offset(
        (world.x - center.x) * zoom + size.width / 2f + pan.x,
        (world.y - center.y) * zoom + size.height / 2f + pan.y
    )

private fun defaultGraphPositions(count: Int, size: IntSize, density: Density): List<Offset> {
    if (count <= 0) return emptyList()
    val width = size.width.coerceAtLeast(1).toFloat()
    val height = size.height.coerceAtLeast(1).toFloat()
    val columns = ceil(sqrt(count * (width / height).toDouble())).toInt().coerceAtLeast(1)
    val rows = ceil(count.toDouble() / columns).toInt().coerceAtLeast(1)
    val spacingX = with(density) { 190.dp.toPx() }
    val spacingY = with(density) { 116.dp.toPx() }
    val graphWidth = (columns - 1) * spacingX
    val graphHeight = (rows - 1) * spacingY
    val originX = (width - graphWidth) / 2f
    val originY = (height - graphHeight) / 2f
    return List(count) { index ->
        Offset(originX + (index % columns) * spacingX, originY + (index / columns) * spacingY)
    }
}

private fun DrawScope.drawGraphEdges(
    graph: NoteGraph,
    centers: Map<Long, Offset>,
    nodeWidth: Float,
    nodeHeight: Float,
    normalColor: Color,
    selectedColor: Color,
    selectedNodeId: Long?
) {
    val strokeWidth = 1.6.dp.toPx()
    val halfWidth = nodeWidth / 2f
    val halfHeight = nodeHeight / 2f
    val arrowLength = 9.dp.toPx()
    val arrowHalfWidth = 4.dp.toPx()
    graph.edges.forEach { edge ->
        val source = centers[edge.sourceNoteId] ?: return@forEach
        val target = centers[edge.targetNoteId] ?: return@forEach
        val color = if (selectedNodeId == edge.sourceNoteId || selectedNodeId == edge.targetNoteId) selectedColor else normalColor
        if (edge.sourceNoteId == edge.targetNoteId) {
            drawSelfEdge(source, halfWidth, halfHeight, color, strokeWidth, arrowLength, arrowHalfWidth)
            return@forEach
        }
        val delta = target - source
        val distance = sqrt(delta.x * delta.x + delta.y * delta.y)
        if (distance <= 0.01f) return@forEach
        val direction = delta / distance
        val startInset = rectangleInset(direction, halfWidth, halfHeight)
        val endInset = rectangleInset(Offset(-direction.x, -direction.y), halfWidth, halfHeight)
        if (distance <= startInset + endInset + 2f) return@forEach
        val start = source + direction * startInset
        val end = target - direction * endInset
        val minX = min(start.x, end.x)
        val maxX = maxOf(start.x, end.x)
        val minY = min(start.y, end.y)
        val maxY = maxOf(start.y, end.y)
        if (maxX < 0f || minX > size.width || maxY < 0f || minY > size.height) return@forEach
        drawLine(color, start, end, strokeWidth = strokeWidth, cap = StrokeCap.Round)
        drawArrowHead(end, end - start, color, arrowLength, arrowHalfWidth)
    }
}

private fun DrawScope.drawSelfEdge(
    center: Offset,
    halfWidth: Float,
    halfHeight: Float,
    color: Color,
    strokeWidth: Float,
    arrowLength: Float,
    arrowHalfWidth: Float
) {
    val start = Offset(center.x + halfWidth * 0.52f, center.y - halfHeight * 0.68f)
    val controlOne = Offset(center.x + halfWidth * 0.72f, center.y - halfHeight * 2.2f)
    val controlTwo = Offset(center.x + halfWidth * 2.05f, center.y - halfHeight * 2.05f)
    val end = Offset(center.x + halfWidth * 1.0f, center.y - halfHeight * 0.68f)
    val path = Path().apply {
        moveTo(start.x, start.y)
        cubicTo(controlOne.x, controlOne.y, controlTwo.x, controlTwo.y, end.x, end.y)
    }
    drawPath(path, color = color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    drawArrowHead(end, end - controlTwo, color, arrowLength, arrowHalfWidth)
}

private fun DrawScope.drawArrowHead(
    tip: Offset,
    direction: Offset,
    color: Color,
    length: Float,
    halfWidth: Float
) {
    val magnitude = sqrt(direction.x * direction.x + direction.y * direction.y)
    if (magnitude <= 0.01f) return
    val unit = direction / magnitude
    val normal = Offset(-unit.y, unit.x)
    val base = tip - unit * length
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(base.x + normal.x * halfWidth, base.y + normal.y * halfWidth)
        lineTo(base.x - normal.x * halfWidth, base.y - normal.y * halfWidth)
        close()
    }
    drawPath(path, color)
}

private fun rectangleInset(direction: Offset, halfWidth: Float, halfHeight: Float): Float {
    val xInset = if (abs(direction.x) < 0.0001f) Float.POSITIVE_INFINITY else halfWidth / abs(direction.x)
    val yInset = if (abs(direction.y) < 0.0001f) Float.POSITIVE_INFINITY else halfHeight / abs(direction.y)
    return min(xInset, yInset)
}
