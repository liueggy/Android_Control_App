package com.example.ui.components

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.cos
import kotlin.math.sin

internal object RobotPartIds {
    const val BASE_OPAQUE = 0
    const val LIFT_OPAQUE = 1
    const val GIMBAL_OPAQUE = 2
    const val WHEEL_DRIVE_LEFT = 3
    const val WHEEL_DRIVE_RIGHT = 4
    const val WHEEL_OMNI_LEFT = 5
    const val WHEEL_OMNI_RIGHT = 6
    const val BASE_TRANSLUCENT = 7
    const val FLOOR_GUIDE = 10
    const val LIFT_ARROW_UP = 11
    const val LIFT_ARROW_DOWN = 12
}

internal class RobotMeshChunk(
    val partId: Int,
    val pivotX: Float,
    val pivotY: Float,
    val pivotZ: Float,
    val vertexCount: Int,
    val indexCount: Int,
    val vertexBuffer: FloatBuffer,
    val indexBuffer: ShortBuffer
)

internal object RobotMeshAsset {
    private const val ASSET_PATH = "models/mapping_robot.bin"
    const val FLOATS_PER_VERTEX = 10 // pos(3) + normal(3) + rgba(4)
    const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4

    @Volatile
    private var cachedChunks: List<RobotMeshChunk>? = null

    fun load(context: Context): List<RobotMeshChunk> {
        cachedChunks?.let { return it }
        synchronized(this) {
            cachedChunks?.let { return it }
            val bytes = context.assets.open(ASSET_PATH).use { it.readBytes() }
            val parsed = parseBinary(bytes) + buildProceduralGuides()
            cachedChunks = parsed
            return parsed
        }
    }

    internal fun parseBinary(bytes: ByteArray): List<RobotMeshChunk> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(
            bytes.size >= 8 &&
                buf.get() == 'R'.code.toByte() &&
                buf.get() == '3'.code.toByte() &&
                buf.get() == 'D'.code.toByte() &&
                buf.get() == '1'.code.toByte()
        ) { "Invalid robot 3D mesh header" }

        val chunkCount = buf.int
        val out = ArrayList<RobotMeshChunk>(chunkCount + 3)

        for (c in 0 until chunkCount) {
            val partId = buf.int
            val pivotX = buf.float
            val pivotY = buf.float
            val pivotZ = buf.float
            val vertCount = buf.int
            val indexCount = buf.int

            val vb = ByteBuffer.allocateDirect(vertCount * STRIDE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()

            for (v in 0 until vertCount) {
                val x = buf.short * 0.1f
                val y = buf.short * 0.1f
                val z = buf.short * 0.1f
                buf.get() // alignment pad
                val nx = buf.get() / 127f
                val ny = buf.get() / 127f
                val nz = buf.get() / 127f
                val r = (buf.get().toInt() and 0xFF) / 255f
                val g = (buf.get().toInt() and 0xFF) / 255f
                val b = (buf.get().toInt() and 0xFF) / 255f
                val a = (buf.get().toInt() and 0xFF) / 255f

                vb.put(x)
                vb.put(y)
                vb.put(z)
                vb.put(nx)
                vb.put(ny)
                vb.put(nz)
                vb.put(r)
                vb.put(g)
                vb.put(b)
                vb.put(a)
            }
            vb.position(0)

            val ib = ByteBuffer.allocateDirect(indexCount * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
            for (i in 0 until indexCount) {
                ib.put(buf.short)
            }
            ib.position(0)

            out.add(
                RobotMeshChunk(
                    partId = partId,
                    pivotX = pivotX,
                    pivotY = pivotY,
                    pivotZ = pivotZ,
                    vertexCount = vertCount,
                    indexCount = indexCount,
                    vertexBuffer = vb,
                    indexBuffer = ib
                )
            )
        }
        return out
    }

    /**
     * Procedural floor ring + forward (-X, black active drive wheels direction) marker
     * and open-loop 3D lift direction arrows alongside the lift column.
     */
    private fun buildProceduralGuides(): List<RobotMeshChunk> {
        val floorBuilder = MeshBuilder()
        // Subtle circular floor ring at Z = 0.5mm
        val segments = 48
        val innerR = 355f
        val outerR = 365f
        for (i in 0 until segments) {
            val a0 = (i.toDouble() / segments) * Math.PI * 2.0
            val a1 = ((i + 1).toDouble() / segments) * Math.PI * 2.0
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            floorBuilder.addQuad(
                x0 = innerR * c0, y0 = innerR * s0, z0 = 0.5f,
                x1 = outerR * c0, y1 = outerR * s0, z1 = 0.5f,
                x2 = outerR * c1, y2 = outerR * s1, z2 = 0.5f,
                x3 = innerR * c1, y3 = innerR * s1, z3 = 0.5f,
                nx = 0f, ny = 0f, nz = 1f,
                r = 0.45f, g = 0.53f, b = 0.62f, a = 0.35f
            )
        }
        // Forward direction chevron pointing toward -X (black active drive wheels = forward!)
        floorBuilder.addTriangle(
            x0 = -435f, y0 = 0f, z0 = 1.2f,
            x1 = -355f, y1 = -56f, z1 = 1.2f,
            x2 = -355f, y2 = 56f, z2 = 1.2f,
            nx = 0f, ny = 0f, nz = 1f,
            r = 0.08f, g = 0.68f, b = 0.76f, a = 0.85f
        )

        val upBuilder = MeshBuilder()
        addVerticalArrow(upBuilder, yOffset = 105f, upward = true, r = 0.08f, g = 0.72f, b = 0.65f)
        addVerticalArrow(upBuilder, yOffset = -105f, upward = true, r = 0.08f, g = 0.72f, b = 0.65f)

        val downBuilder = MeshBuilder()
        addVerticalArrow(downBuilder, yOffset = 105f, upward = false, r = 0.94f, g = 0.60f, b = 0.12f)
        addVerticalArrow(downBuilder, yOffset = -105f, upward = false, r = 0.94f, g = 0.60f, b = 0.12f)

        return listOf(
            floorBuilder.toChunk(RobotPartIds.FLOOR_GUIDE),
            upBuilder.toChunk(RobotPartIds.LIFT_ARROW_UP),
            downBuilder.toChunk(RobotPartIds.LIFT_ARROW_DOWN)
        )
    }

    private fun addVerticalArrow(
        builder: MeshBuilder,
        yOffset: Float,
        upward: Boolean,
        r: Float,
        g: Float,
        b: Float
    ) {
        val cx = 25f
        val zMid = 575f
        val tipZ = if (upward) zMid + 68f else zMid - 68f
        val headBaseZ = if (upward) zMid + 20f else zMid - 20f
        val tailZ = if (upward) zMid - 48f else zMid + 48f
        // Double-sided flat 3D ribbon arrow visible from both sides
        for (sign in intArrayOf(1, -1)) {
            val nx = 0f
            val ny = sign.toFloat()
            if (sign > 0) {
                builder.addTriangle(
                    cx, yOffset, tipZ,
                    cx - 32f, yOffset, headBaseZ,
                    cx + 32f, yOffset, headBaseZ,
                    nx, ny, 0f, r, g, b, 0.92f
                )
                builder.addQuad(
                    cx - 12f, yOffset, headBaseZ,
                    cx + 12f, yOffset, headBaseZ,
                    cx + 12f, yOffset, tailZ,
                    cx - 12f, yOffset, tailZ,
                    nx, ny, 0f, r, g, b, 0.92f
                )
            } else {
                builder.addTriangle(
                    cx, yOffset, tipZ,
                    cx + 32f, yOffset, headBaseZ,
                    cx - 32f, yOffset, headBaseZ,
                    nx, ny, 0f, r, g, b, 0.92f
                )
                builder.addQuad(
                    cx + 12f, yOffset, headBaseZ,
                    cx - 12f, yOffset, headBaseZ,
                    cx - 12f, yOffset, tailZ,
                    cx + 12f, yOffset, tailZ,
                    nx, ny, 0f, r, g, b, 0.92f
                )
            }
        }
    }

    private class MeshBuilder {
        private val floats = ArrayList<Float>()
        private val indices = ArrayList<Short>()

        private fun pushVertex(
            x: Float, y: Float, z: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, a: Float
        ): Short {
            val idx = (floats.size / FLOATS_PER_VERTEX).toShort()
            floats.add(x); floats.add(y); floats.add(z)
            floats.add(nx); floats.add(ny); floats.add(nz)
            floats.add(r); floats.add(g); floats.add(b); floats.add(a)
            return idx
        }

        fun addTriangle(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val i0 = pushVertex(x0, y0, z0, nx, ny, nz, r, g, b, a)
            val i1 = pushVertex(x1, y1, z1, nx, ny, nz, r, g, b, a)
            val i2 = pushVertex(x2, y2, z2, nx, ny, nz, r, g, b, a)
            indices.add(i0); indices.add(i1); indices.add(i2)
        }

        fun addQuad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            val i0 = pushVertex(x0, y0, z0, nx, ny, nz, r, g, b, a)
            val i1 = pushVertex(x1, y1, z1, nx, ny, nz, r, g, b, a)
            val i2 = pushVertex(x2, y2, z2, nx, ny, nz, r, g, b, a)
            val i3 = pushVertex(x3, y3, z3, nx, ny, nz, r, g, b, a)
            indices.add(i0); indices.add(i1); indices.add(i2)
            indices.add(i0); indices.add(i2); indices.add(i3)
        }

        fun toChunk(partId: Int): RobotMeshChunk {
            val vCount = floats.size / FLOATS_PER_VERTEX
            val vb = ByteBuffer.allocateDirect(floats.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            for (v in floats) vb.put(v)
            vb.position(0)

            val ib = ByteBuffer.allocateDirect(indices.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
            for (i in indices) ib.put(i)
            ib.position(0)

            return RobotMeshChunk(
                partId = partId,
                pivotX = 0f,
                pivotY = 0f,
                pivotZ = 0f,
                vertexCount = vCount,
                indexCount = indices.size,
                vertexBuffer = vb,
                indexBuffer = ib
            )
        }
    }
}
