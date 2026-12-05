package com.fengkao.timetable.data.campus

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 校内步行路网自动构图与 Dijkstra 最短路径引擎（纯 Kotlin 离线运行）：
 * 1. 自动从校内道路折线构建连通图，并处理十字交叉口与 T 字路口自动吸附（容差 10 米）
 * 2. 若目标是宿舍楼（如 9 栋），自动优先吸附到对应的共用一层大门入口（9栋、10栋入口）
 * 3. 返回沿真实校园道路拐弯的路径点列表与精确步行米数
 */
class CampusRoadRouter(
    private val mapData: CampusMapData,
) {
    private data class Edge(val to: Int, val weight: Double)
    private data class Segment(val a: MapPoint, val b: MapPoint)

    private val nodes: List<MapPoint>
    private val adjacency: List<List<Edge>>
    private val edgesAsSegments: List<Triple<Int, Int, Segment>>

    init {
        val rawSegments = mutableListOf<Segment>()
        val campusRoads = mapData.roads.filter { it.roadLevel != "outer" }
        for (road in campusRoads) {
            val pts = road.localPoints
            for (i in 0 until pts.lastIndex) {
                val a = pts[i]
                val b = pts[i + 1]
                if (hypot(b.x - a.x, b.y - a.y) > 0.5f) {
                    rawSegments.add(Segment(a, b))
                }
            }
        }

        // 第 1 步：收集所有端点、线段交叉点以及 T 字路口投影点，把每条路段在交叉处切开
        val allEndpoints = rawSegments.flatMap { listOf(it.a, it.b) }
        val splitSegments = mutableListOf<Segment>()

        for (i in rawSegments.indices) {
            val seg = rawSegments[i]
            val splits = mutableListOf(0f, 1f)

            // 1a. 与其它线段的真实几何交叉点
            for (j in rawSegments.indices) {
                if (i == j) continue
                val t = segmentIntersectionT(seg.a, seg.b, rawSegments[j].a, rawSegments[j].b)
                if (t != null && t > 0.02f && t < 0.98f) {
                    splits.add(t)
                }
            }

            // 1b. T 字路口吸附：任意道路端点距本线段 <= 10.5m 时，在投影处切分连通
            for (pt in allEndpoints) {
                val (t, dist) = projectOntoSegment(pt, seg.a, seg.b)
                if (dist <= 10.5f && t > 0.03f && t < 0.97f) {
                    splits.add(t)
                }
            }

            splits.sort()
            val dedup = mutableListOf<Float>()
            for (t in splits) {
                if (dedup.isEmpty() || abs(t - dedup.last()) > 0.015f) {
                    dedup.add(t)
                }
            }
            for (k in 0 until dedup.lastIndex) {
                val p1 = lerpPoint(seg.a, seg.b, dedup[k])
                val p2 = lerpPoint(seg.a, seg.b, dedup[k + 1])
                if (hypot(p2.x - p1.x, p2.y - p1.y) > 0.5f) {
                    splitSegments.add(Segment(p1, p2))
                }
            }
        }

        // 第 2 步：将距离 <= 10.5m 的路口端点聚类合并为共享路网节点
        val builtNodes = mutableListOf<MapPoint>()
        val snapRadius = 10.5f

        fun internNode(pt: MapPoint): Int {
            var bestIdx = -1
            var bestDist = snapRadius
            for (idx in builtNodes.indices) {
                val d = hypot(builtNodes[idx].x - pt.x, builtNodes[idx].y - pt.y)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = idx
                }
            }
            if (bestIdx >= 0) return bestIdx
            builtNodes.add(pt)
            return builtNodes.lastIndex
        }

        val adj = mutableListOf<MutableList<Edge>>()
        val segList = mutableListOf<Triple<Int, Int, Segment>>()
        val seenPairs = HashSet<Long>()

        for (seg in splitSegments) {
            val u = internNode(seg.a)
            val v = internNode(seg.b)
            while (adj.size < builtNodes.size) adj.add(mutableListOf())
            if (u == v) continue
            val pairKey = if (u < v) (u.toLong() shl 32) or v.toLong() else (v.toLong() shl 32) or u.toLong()
            if (!seenPairs.add(pairKey)) continue
            val w = hypot(builtNodes[v].x - builtNodes[u].x, builtNodes[v].y - builtNodes[u].y).toDouble()
            adj[u].add(Edge(v, w))
            adj[v].add(Edge(u, w))
            segList.add(Triple(u, v, Segment(builtNodes[u], builtNodes[v])))
        }

        nodes = builtNodes
        adjacency = adj
        edgesAsSegments = segList
    }

    /** 计算从用户当前平面位置到目标校园建筑的沿路最短步行路径。 */
    fun findRoute(start: MapPoint, target: CampusFeature): CampusRouteResult {
        val destPoint = resolvePreferredDestinationPoint(target)
        val directDist = hypot(destPoint.x - start.x, destPoint.y - start.y).toDouble()

        if (nodes.isEmpty() || edgesAsSegments.isEmpty() || directDist < 38.0) {
            return CampusRouteResult(
                waypoints = listOf(start, destPoint),
                totalMeters = directDist,
                alongRoad = false,
            )
        }

        val startAttach = findNearestRoadAttachment(start)
        val endAttach = findNearestRoadAttachment(destPoint)
        if (startAttach == null || endAttach == null) {
            return CampusRouteResult(listOf(start, destPoint), directDist, alongRoad = false)
        }

        // 若起终点都贴在同一条路段上且沿路更短，直接沿该段走
        if ((startAttach.u == endAttach.u && startAttach.v == endAttach.v) ||
            (startAttach.u == endAttach.v && startAttach.v == endAttach.u)
        ) {
            val pts = simplifyPath(listOf(start, startAttach.projected, endAttach.projected, destPoint))
            return CampusRouteResult(pts, pathLength(pts), alongRoad = true)
        }

        val n = nodes.size
        val startNode = n
        val endNode = n + 1
        val totalNodes = n + 2

        val dist = DoubleArray(totalNodes) { Double.POSITIVE_INFINITY }
        val prev = IntArray(totalNodes) { -1 }
        dist[startNode] = 0.0

        val pq = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
        pq.add(startNode to 0.0)

        fun neighborsOf(u: Int): List<Edge> = when (u) {
            startNode -> listOf(
                Edge(startAttach.u, startAttach.distToU),
                Edge(startAttach.v, startAttach.distToV),
            )
            endNode -> emptyList()
            else -> {
                val base = adjacency[u]
                when (u) {
                    endAttach.u -> base + Edge(endNode, endAttach.distToU)
                    endAttach.v -> base + Edge(endNode, endAttach.distToV)
                    else -> base
                }
            }
        }

        while (pq.isNotEmpty()) {
            val (u, d) = pq.poll() ?: break
            if (d > dist[u]) continue
            if (u == endNode) break
            for (edge in neighborsOf(u)) {
                val nd = d + edge.weight
                if (nd < dist[edge.to]) {
                    dist[edge.to] = nd
                    prev[edge.to] = u
                    pq.add(edge.to to nd)
                }
            }
        }

        if (!dist[endNode].isFinite()) {
            return CampusRouteResult(listOf(start, destPoint), directDist, alongRoad = false)
        }

        val roadChain = mutableListOf<MapPoint>()
        var cur = prev[endNode]
        while (cur != -1 && cur != startNode) {
            roadChain.add(nodes[cur])
            cur = prev[cur]
        }
        roadChain.reverse()

        val full = buildList {
            add(start)
            add(startAttach.projected)
            addAll(roadChain)
            add(endAttach.projected)
            add(destPoint)
        }
        val clean = simplifyPath(full)
        val totalMeters = pathLength(clean)

        // 若路网存在未连通的小孤岛导致异常绕远（> 直线 3.2 倍且超出 260m），退化为直线保底
        if (totalMeters > directDist * 3.2 && totalMeters - directDist > 260.0) {
            return CampusRouteResult(listOf(start, destPoint), directDist, alongRoad = false)
        }

        return CampusRouteResult(
            waypoints = clean,
            totalMeters = totalMeters,
            alongRoad = true,
        )
    }

    /** 宿舍楼优先导到共用一层入口（如 9栋 -> 9栋、10栋入口），让新生直达真实大门。 */
    private fun resolvePreferredDestinationPoint(target: CampusFeature): MapPoint {
        if (target.category == CampusCategory.Dorm && target.subType != "dorm_entrance") {
            val num = Regex("""\d+""").find(target.id)?.value
            if (num != null) {
                val entrance = mapData.features.firstOrNull { f ->
                    f.subType == "dorm_entrance" &&
                        f.id.removePrefix("dorm_entrance_").split("_").contains(num)
                }
                if (entrance != null) return entrance.centerLocal
            }
        }
        return target.centerLocal
    }

    private data class RoadAttachment(
        val u: Int,
        val v: Int,
        val projected: MapPoint,
        val distToU: Double,
        val distToV: Double,
    )

    private fun findNearestRoadAttachment(point: MapPoint): RoadAttachment? {
        var bestDist = Float.MAX_VALUE
        var best: RoadAttachment? = null
        for ((u, v, seg) in edgesAsSegments) {
            val (t, d) = projectOntoSegment(point, seg.a, seg.b)
            if (d < bestDist) {
                bestDist = d
                val proj = lerpPoint(seg.a, seg.b, t)
                best = RoadAttachment(
                    u = u,
                    v = v,
                    projected = proj,
                    distToU = hypot(proj.x - seg.a.x, proj.y - seg.a.y).toDouble(),
                    distToV = hypot(proj.x - seg.b.x, proj.y - seg.b.y).toDouble(),
                )
            }
        }
        return best
    }

    private fun simplifyPath(points: List<MapPoint>): List<MapPoint> {
        if (points.size <= 2) return points
        val out = mutableListOf(points.first())
        for (i in 1 until points.size) {
            if (hypot(points[i].x - out.last().x, points[i].y - out.last().y) > 2.2f) {
                out.add(points[i])
            }
        }
        if (out.size == 1) out.add(points.last())
        return out
    }

    private fun pathLength(points: List<MapPoint>): Double {
        var sum = 0.0
        for (i in 0 until points.lastIndex) {
            sum += hypot(points[i + 1].x - points[i].x, points[i + 1].y - points[i].y).toDouble()
        }
        return sum
    }

    private fun projectOntoSegment(p: MapPoint, a: MapPoint, b: MapPoint): Pair<Float, Float> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 1e-6f) return 0f to hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        val px = a.x + t * dx
        val py = a.y + t * dy
        return t to hypot(p.x - px, p.y - py)
    }

    private fun lerpPoint(a: MapPoint, b: MapPoint, t: Float): MapPoint =
        MapPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    private fun segmentIntersectionT(p: MapPoint, p2: MapPoint, q: MapPoint, q2: MapPoint): Float? {
        val rx = p2.x - p.x
        val ry = p2.y - p.y
        val sx = q2.x - q.x
        val sy = q2.y - q.y
        val denom = rx * sy - ry * sx
        if (abs(denom) < 1e-5f) return null
        val qpx = q.x - p.x
        val qpy = q.y - p.y
        val t = (qpx * sy - qpy * sx) / denom
        val u = (qpx * ry - qpy * rx) / denom
        return if (t in 0f..1f && u in 0f..1f) t else null
    }
}
