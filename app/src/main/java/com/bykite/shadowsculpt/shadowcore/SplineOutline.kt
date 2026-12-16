package com.bykite.shadowsculpt.shadowcore

/** Closed uniform cubic B-splines, expressed as Bézier spans in drawing coordinates (Y up). */
class SplineOutline(grid: SilhouetteGrid) {
    data class Point(val x: Float, val y: Float) {
        operator fun plus(q: Point) = Point(x+q.x, y+q.y)
        operator fun times(k: Float) = Point(x*k, y*k)
    }
    data class Span(val start: Point, val c1: Point, val c2: Point, val end: Point) {
        fun middle() = (start + (c1+c2)*3f + end)*0.125f
    }

    val loops: List<List<Span>>
    private val side = 2*grid.size + 1
    private val anchors = arrayOfNulls<Point>(side*side)
    fun at(u: Int, v: Int): Point? = anchors[v*side+u]

    init {
        val n = grid.size + 1
        val edges = IntArray(n*n)
        val offset = intArrayOf(1, n, -1, -n)
        // Walk with ink on the left. At a diagonal contact turn left instead of
        // crossing to a different component. Hole boundaries wind clockwise.
        for (y in 0 until grid.size) for (x in 0 until grid.size) {
            if (!grid.get(x,y)) continue
            val k = y*n + x
            if (!grid.get(x,y-1)) edges[k] = edges[k] or 1
            if (!grid.get(x+1,y)) edges[k+1] = edges[k+1] or 2
            if (!grid.get(x,y+1)) edges[k+n+1] = edges[k+n+1] or 4
            if (!grid.get(x-1,y)) edges[k+n] = edges[k+n] or 8
        }
        val outgoing = edges.copyOf()
        val paths = mutableListOf<List<Span>>()
        for (first in edges.indices) while (edges[first] != 0) {
            val chain = mutableListOf<Point>()
            var vertex = first
            val initial = edges[first].countTrailingZeroBits()
            var dir = initial
            do {
                chain.add(Point((vertex%n).toFloat(), (vertex/n).toFloat()))
                edges[vertex] = edges[vertex] xor (1 shl dir)
                vertex += offset[dir]
                val left = (dir+1)%4
                dir = when {
                    outgoing[vertex] and (1 shl left) != 0 -> left
                    outgoing[vertex] and (1 shl dir) != 0 -> dir
                    else -> (dir+3)%4
                }
            } while (vertex != first || dir != initial)

            val count = chain.size
            // Binomial prefilter suppresses stair steps. Keep very short loops open.
            fun filter(source: List<Point>, passes: Int): List<Point> {
                var points = source
                repeat(passes) {
                    points = List(count) { i ->
                        (points[(i+count-1)%count] + points[i]*2f + points[(i+1)%count])*0.25f
                    }
                }
                return points
            }
            // A second, broader filter estimates low-frequency shrinkage at narrow tips.
            val fine = filter(chain, if (count > 10) 5 else 0)
            val coarse = filter(fine, if (count > 10) 13 else 1)
            val control = List(count) { i -> fine[i]*1.63f + coarse[i]*-0.63f }
            val knots = List(count) { i ->
                (control[(i+count-1)%count] + control[i]*4f + control[(i+1)%count])*(1f/6f)
            }
            fun anchor(x: Float, y: Float, p: Point) {
                val k = y.toInt()*side + x.toInt()
                anchors[k] = anchors[k]?.let { (it+p)*0.5f } ?: p
            }
            paths += List(count) { i ->
                val j = (i+1)%count
                val a = control[i]; val b = control[j]
                val span = Span(knots[i], (a*2f+b)*(1f/3f), (a+b*2f)*(1f/3f), knots[j])
                val p = chain[i]; val q = chain[j]
                anchor(2*p.x, 2*p.y, span.start)
                anchor(p.x+q.x, p.y+q.y, span.middle())
                span
            }
        }
        loops = paths
    }
}
