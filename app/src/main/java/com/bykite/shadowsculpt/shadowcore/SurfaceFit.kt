package com.bykite.shadowsculpt.shadowcore

import kotlin.math.roundToInt

/** Fair the control net and register its silhouette edges to the curves of each drawing.
 * All coordinates stay in object space. XY and ZY share height, XZ constrains the third view.
 */
internal object SurfaceFit {
    fun solve(solved: SolvedSculpture, original: FloatArray, quads: IntArray, split: Int,
              degree: IntArray, constrained: Boolean = true): FloatArray {
        val n = solved.volume.size
        val p = original.copyOf()
        val target = FloatArray(p.size)
        val weight = FloatArray(p.size)
        val narrow = BooleanArray(p.size)
        val floor = degree.indices.minOf { original[it*3+1] }

        fun gridCoord(i: Int) = ((original[i]+0.5f)*n*2).roundToInt()
        fun register(grid: SilhouetteGrid, u: Int, v: Int) {
            val outline = SplineOutline(grid)
            for (i in p.indices step 3) {
                val x = gridCoord(i+u)
                val y = gridCoord(i+v)
                val point = outline.at(x, y) ?: continue
                // Across narrow strokes (one or two cells) the two boundaries must not converge.
                for (a in (x+1)/2-1..x/2) for (b in (y+1)/2-1..y/2) {
                    if (!grid.get(a,b)) continue
                    for (sign in -1..1 step 2) {
                        if (!grid.get(a-sign,b) && (!grid.get(a+sign,b) || !grid.get(a+2*sign,b))) narrow[i+u] = true
                        if (!grid.get(a,b-sign) && (!grid.get(a,b+sign) || !grid.get(a,b+2*sign))) narrow[i+v] = true
                    }
                }
                target[i+u] += point.x/n - 0.5f
                target[i+v] += point.y/n - 0.5f
                weight[i+u]++
                weight[i+v]++
            }
        }
        if (constrained) {
            register(solved.targetA, 0, 1)
            register(solved.targetB, 2, 1)
            solved.targetC?.let { register(it, 0, 2) }
        }

        // Damped bi-Laplacian fairing distributes silhouette corrections into the interior.
        // The weak positional term protects isolated one-cell bridges invisible to both cameras.
        val delta = FloatArray(p.size)
        val adjacent = FloatArray(p.size)
        fun average(src: FloatArray, dst: FloatArray) {
            dst.fill(0f)
            for (k in quads.indices) {
                val a = 3*quads[k]
                val b = 3*quads[if (k%4 == 3) k-3 else k+1]
                for (d in 0..2) dst[a+d] += src[b+d]
            }
            for (i in dst.indices) dst[i] /= degree[i/3].toFloat()
        }
        val limit = 0.95f/n
        repeat(if (split == 2) 23 else 8) {
            average(p, delta)
            for (i in p.indices) delta[i] -= p[i]
            average(delta, adjacent)
            for (i in p.indices) {
                if (i%3 == 1 && original[i] == floor) continue
                val fair = 0.52f*delta[i] - 0.19f*adjacent[i]
                val fit = 0.155f*(target[i]-weight[i]*p[i])
                val retain = (if (narrow[i]) 0.14f else 0.004f)*(original[i]-p[i])
                p[i] = (p[i]+fair+fit+retain).coerceIn(original[i]-limit, original[i]+limit)
            }
        }

        // Offset for the inward bias of averaging, using slow-varying displacements
        // rather than the original high-frequency corners.
        for (i in p.indices) delta[i] = p[i] - original[i]
        repeat(if (split == 2) 12 else 5) {
            average(delta, adjacent)
            for (i in p.indices) delta[i] = (delta[i]+adjacent[i])*0.5f
        }
        // On the half-cell net the offset is already low-pass filtered over twelve passes.
        // Restore that smooth component in full, keeping the coarser grid conservative.
        val restore = if (constrained && split == 2) 1f else 0.73f
        for (i in p.indices) {
            if (i%3 != 1 || original[i] != floor) p[i] -= restore*delta[i]
        }
        // Ease the transition from the boundary anchors to free surfaces. Cancel first-order
        // shrinkage so that this pass suppresses ripples without receding at every tip.
        repeat(if (split == 2) 6 else 2) {
            average(p, delta)
            for (i in p.indices) delta[i] -= p[i]
            average(delta, adjacent)
            for (i in p.indices) {
                if (i%3 == 1 && original[i] == floor) continue
                p[i] += 0.46f*delta[i] - 0.423f*adjacent[i]
            }
        }
        // Sample the Catmull-Clark limit at each shared vertex, including extraordinary
        // valences. Evaluate from an immutable pass so seams never depend on face order.
        val limitPoints = FloatArray(p.size)
        for (k in quads.indices) {
            val a = 3*quads[k]
            val b = 3*quads[if (k%4 == 3) k-3 else k+1]
            val c = 3*quads[k xor 2]
            for (d in 0..2) limitPoints[a+d] += 4f*p[b+d] + p[c+d]
        }
        for (i in p.indices) {
            val valence = degree[i/3].toFloat()
            limitPoints[i] = if (i%3 == 1 && original[i] == floor) floor else
                (limitPoints[i] + valence*valence*p[i]) / (valence*(valence+5f))
        }
        if (constrained) {
            // Match the exposed silhouette, not every vertex down the same ray.
            // Combine the two vertical corrections before moving the shared surface.
            delta.fill(0f)
            weight.fill(0f)
            fun envelope(grid: SilhouetteGrid, u: Int, v: Int) {
                val side = 2*n+1
                val count = IntArray(side*side)
                val extreme = FloatArray(side*side*2) { Float.NEGATIVE_INFINITY }
                for (pass in 0..1) for (i in p.indices step 3) {
                    val x = gridCoord(i+u)
                    val y = gridCoord(i+v)
                    val ray = x+side*y
                    if (pass == 0) count[ray]++
                    var dx = 0
                    var dy = 0
                    for (a in (x+1)/2-1..x/2) for (b in (y+1)/2-1..y/2) {
                        if (!grid.get(a,b)) continue
                        dx += x-2*a-1
                        dy += y-2*b-1
                    }
                    for (axis in 0..1) {
                        val direction = (if (axis == 0) dx else dy).coerceIn(-1,1)
                        if (direction == 0) continue
                        val j = i + if (axis == 0) u else v
                        val k = 2*ray+axis
                        val shift = (limitPoints[j]-original[j])*direction
                        if (pass == 0) extreme[k] = maxOf(extreme[k], shift)
                        // A wider band on narrow strokes keeps the two sides from pinching.
                        else if (shift > extreme[k]-(if (narrow[j]) 0.23f else 0.035f)/n) {
                            // On deep rays the same step would otherwise emboss an entire flank.
                            val gain = minOf(1f, (3*split+1f)/count[ray])
                            delta[j] -= gain*direction*extreme[k].coerceIn(-0.34f/n,0.34f/n)
                            weight[j]++
                        }
                    }
                }
            }
            envelope(solved.targetA,0,1)
            envelope(solved.targetB,2,1)
            solved.targetC?.let { envelope(it,0,2) }
            for (i in delta.indices) delta[i] /= maxOf(1f,weight[i])
            // Diffuse the bounded correction before applying it, avoiding a hard grid ridge.
            repeat(5) {
                average(delta,adjacent)
                for (i in delta.indices) delta[i] = 0.50f*(delta[i]+adjacent[i])
            }
            for (i in limitPoints.indices) {
                if (i%3 == 1 && original[i] == floor) continue
                limitPoints[i] += 1.60f*delta[i]
            }
            // Spread sharp bends over adjoining faces without shrinking the whole silhouette.
            repeat(4) {
                average(limitPoints, delta)
                for (i in p.indices step 3) {
                    var d2 = 0f
                    for (j in i..i+2) {
                        delta[j] -= limitPoints[j]
                        d2 += delta[j]*delta[j]
                    }
                    val t = (d2*n*n*split*split*12f - 0.055f).coerceIn(0f,0.36f)
                    for (j in i..i+2) delta[j] *= t
                }
                average(delta, adjacent)
                for (i in p.indices) {
                    if (i%3 == 1 && original[i] == floor) continue
                    limitPoints[i] += delta[i] - 0.94f*adjacent[i]
                }
            }
        }
        return limitPoints
    }
}
