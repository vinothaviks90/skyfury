package ca.skyfury.game.gl

import android.opengl.Matrix
import ca.skyfury.game.sim.Rgb
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Interleaved vertex data: position(3) + normal(3) + color(3), triangle soup. */
class MeshData(val data: FloatArray) {
    val vertexCount: Int get() = data.size / 9
    val strideBytes: Int get() = 9 * 4
}

/**
 * Builds flat-shaded low-poly meshes from primitives — the game's whole 3D
 * asset pipeline. Models are original procedural designs (no external art):
 * stylized aircraft and alien machines assembled from boxes, cones, spheres
 * and cylinders with hand-picked palettes, echoing the hand-drawn concept
 * style in chunky 3D form.
 */
class MeshBuilder {
    private val out = ArrayList<Float>(4096)
    private var m = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val stack = ArrayDeque<FloatArray>()

    fun push() { stack.addLast(m.clone()) }
    fun pop() { if (stack.isNotEmpty()) m = stack.removeLast() }
    fun translate(x: Float, y: Float, z: Float) { Matrix.translateM(m, 0, x, y, z) }
    fun rotate(deg: Float, x: Float, y: Float, z: Float) { Matrix.rotateM(m, 0, deg, x, y, z) }
    fun scale(x: Float, y: Float, z: Float) { Matrix.scaleM(m, 0, x, y, z) }

    private fun tp(x: Float, y: Float, z: Float): FloatArray {
        val v = floatArrayOf(x, y, z, 1f)
        val r = FloatArray(4)
        Matrix.multiplyMV(r, 0, m, 0, v, 0)
        return r
    }

    private fun tri(a: FloatArray, b: FloatArray, c: FloatArray, col: Rgb) {
        val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
        val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        nx /= len; ny /= len; nz /= len
        for (p in arrayOf(a, b, c)) {
            out.add(p[0]); out.add(p[1]); out.add(p[2])
            out.add(nx); out.add(ny); out.add(nz)
            out.add(col.r); out.add(col.g); out.add(col.b)
        }
    }

    private fun quad(a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, col: Rgb) {
        tri(a, b, c, col); tri(a, c, d, col)
    }

    /** Axis-aligned box of the given size, centered on the local origin. */
    fun box(w: Float, h: Float, d: Float, col: Rgb) {
        val x = w / 2; val y = h / 2; val z = d / 2
        val p = arrayOf(
            tp(-x, -y, -z), tp(x, -y, -z), tp(x, y, -z), tp(-x, y, -z),
            tp(-x, -y, z), tp(x, -y, z), tp(x, y, z), tp(-x, y, z)
        )
        quad(p[3], p[2], p[1], p[0], col) // back (-z)
        quad(p[4], p[5], p[6], p[7], col) // front (+z)
        quad(p[7], p[6], p[2], p[3], col) // top
        quad(p[0], p[1], p[5], p[4], col) // bottom
        quad(p[1], p[2], p[6], p[5], col) // right
        quad(p[0], p[4], p[7], p[3], col) // left
    }

    /** Sphere (low-poly, flat shaded). */
    fun sphere(r: Float, col: Rgb, latSeg: Int = 7, lonSeg: Int = 10) {
        var prevRing: Array<FloatArray>? = null
        var prevPhi = -Math.PI.toFloat() / 2f
        for (i in 1..latSeg) {
            val phi = -Math.PI.toFloat() / 2f + Math.PI.toFloat() * i / latSeg
            val ring = Array(lonSeg) { j ->
                val theta = 2f * Math.PI.toFloat() * j / lonSeg
                tp(r * cos(phi) * cos(theta), r * sin(phi), r * cos(phi) * sin(theta))
            }
            val prev = prevRing
            if (prev != null) {
                for (j in 0 until lonSeg) {
                    val j2 = (j + 1) % lonSeg
                    quad(prev[j2], prev[j], ring[j], ring[j2], col)
                }
            } else {
                val bottom = tp(0f, -r, 0f)
                for (j in 0 until lonSeg) {
                    val j2 = (j + 1) % lonSeg
                    tri(bottom, ring[j], ring[j2], col)
                }
            }
            prevRing = ring
            prevPhi = phi
        }
        val top = tp(0f, r, 0f)
        val last = prevRing!!
        for (j in 0 until lonSeg) {
            val j2 = (j + 1) % lonSeg
            tri(top, last[j2], last[j], col)
        }
    }

    /** Cone along +Y: base circle at y=0, apex at y=h. */
    fun cone(r: Float, h: Float, col: Rgb, seg: Int = 9) {
        val apex = tp(0f, h, 0f)
        val center = tp(0f, 0f, 0f)
        for (j in 0 until seg) {
            val a1 = 2f * Math.PI.toFloat() * j / seg
            val a2 = 2f * Math.PI.toFloat() * (j + 1) / seg
            val p1 = tp(r * cos(a1), 0f, r * sin(a1))
            val p2 = tp(r * cos(a2), 0f, r * sin(a2))
            tri(p2, p1, apex, col)
            tri(center, p1, p2, col)
        }
    }

    /** Cylinder along Y from y=0 to y=h. */
    fun cylinder(rTop: Float, rBottom: Float, h: Float, col: Rgb, seg: Int = 10) {
        val topC = tp(0f, h, 0f)
        val botC = tp(0f, 0f, 0f)
        for (j in 0 until seg) {
            val a1 = 2f * Math.PI.toFloat() * j / seg
            val a2 = 2f * Math.PI.toFloat() * (j + 1) / seg
            val b1 = tp(rBottom * cos(a1), 0f, rBottom * sin(a1))
            val b2 = tp(rBottom * cos(a2), 0f, rBottom * sin(a2))
            val t1 = tp(rTop * cos(a1), h, rTop * sin(a1))
            val t2 = tp(rTop * cos(a2), h, rTop * sin(a2))
            quad(b2, b1, t1, t2, col)
            tri(topC, t2, t1, col)
            tri(botC, b1, b2, col)
        }
    }

    /** Flat quad in the XY plane facing +Z. */
    fun planeQuad(w: Float, h: Float, col: Rgb) {
        val a = tp(-w / 2, -h / 2, 0f); val b = tp(w / 2, -h / 2, 0f)
        val c = tp(w / 2, h / 2, 0f); val d = tp(-w / 2, h / 2, 0f)
        quad(a, b, c, d, col)
    }

    fun build(): MeshData {
        val arr = FloatArray(out.size)
        for (i in out.indices) arr[i] = out[i]
        return MeshData(arr)
    }
}
