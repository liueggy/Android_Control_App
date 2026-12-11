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
    const val LIFT_SHAFT_OPAQUE = 8
    const val FLOOR_SHADOW = 9
    const val FLOOR_GUIDE = 10
    const val FLOOR_GRID = 18
    const val LIFT_ARROW_UP = 11
    const val LIFT_ARROW_DOWN = 12
    const val GIMBAL_COMPASS_RING = 13
    const val GIMBAL_HEADING_NEEDLE = 14
    const val GIMBAL_TARGET_MARKER = 15
    const val WHEEL_MARKER_DRIVE_LEFT = 16
    const val WHEEL_MARKER_DRIVE_RIGHT = 17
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
        val out = ArrayList<RobotMeshChunk>(chunkCount + 8)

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

                vb.put(x); vb.put(y); vb.put(z)
                vb.put(nx); vb.put(ny); vb.put(nz)
                vb.put(r); vb.put(g); vb.put(b); vb.put(a)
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
     * Studio ground shadow, circular floor dial + forward (-X) arrow, wheel spoke phase markers,
     * 3D gimbal degree ring + heading/target needles, and open-loop lift arrows.
     */
    private fun buildProceduralGuides(): List<RobotMeshChunk> {
        // 1. Soft radial ground contact shadow under the 600x550mm chassis
        val shadowBuilder = MeshBuilder()
        val shadowSegs = 40
        val innerRx = 260f
        val innerRy = 240f
        val outerRx = 390f
        val outerRy = 360f
        for (i in 0 until shadowSegs) {
            val a0 = (i.toDouble() / shadowSegs) * Math.PI * 2.0
            val a1 = ((i + 1).toDouble() / shadowSegs) * Math.PI * 2.0
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            // Core shadow disc
            shadowBuilder.addTriangleWithColors(
                0f, 0f, 0.2f, 0.04f, 0.07f, 0.09f, 0.34f,
                innerRx * c0, innerRy * s0, 0.2f, 0.04f, 0.07f, 0.09f, 0.24f,
                innerRx * c1, innerRy * s1, 0.2f, 0.04f, 0.07f, 0.09f, 0.24f,
                0f, 0f, 1f
            )
            // Feathered penumbra falloff
            shadowBuilder.addQuadWithAlphas(
                innerRx * c0, innerRy * s0, 0.2f, 0.24f,
                outerRx * c0, outerRy * s0, 0.2f, 0.0f,
                outerRx * c1, outerRy * s1, 0.2f, 0.0f,
                innerRx * c1, innerRy * s1, 0.2f, 0.24f,
                0f, 0f, 1f,
                0.04f, 0.07f, 0.09f
            )
        }

        // 2. Floor perimeter ring & forward (-X) arrow
        val floorBuilder = MeshBuilder()
        val segments = 56
        val innerR = 376f
        val outerR = 385f
        for (i in 0 until segments) {
            val a0 = (i.toDouble() / segments) * Math.PI * 2.0
            val a1 = ((i + 1).toDouble() / segments) * Math.PI * 2.0
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            floorBuilder.addQuad(
                x0 = innerR * c0, y0 = innerR * s0, z0 = 0.6f,
                x1 = outerR * c0, y1 = outerR * s0, z1 = 0.6f,
                x2 = outerR * c1, y2 = outerR * s1, z2 = 0.6f,
                x3 = innerR * c1, y3 = innerR * s1, z3 = 0.6f,
                nx = 0f, ny = 0f, nz = 1f,
                r = 0.32f, g = 0.48f, b = 0.54f, a = 0.42f
            )
        }
        // Forward direction double-chevron pointing toward -X (black active drive wheels = forward)
        floorBuilder.addTriangle(
            x0 = -465f, y0 = 0f, z0 = 1.3f,
            x1 = -392f, y1 = -58f, z1 = 1.3f,
            x2 = -392f, y2 = 58f, z2 = 1.3f,
            nx = 0f, ny = 0f, nz = 1f,
            r = 0.06f, g = 0.72f, b = 0.80f, a = 0.90f
        )

        // 3. Stationary Gimbal Degree Scale Ring around Damiao motor axis (25, 0, Z=776)
        val compassBuilder = MeshBuilder()
        val gx = 25f
        val gy = 0f
        val gz = 776f
        val ringRIn = 76f
        val ringROut = 82f
        val ringSegs = 48
        for (i in 0 until ringSegs) {
            val a0 = (i.toDouble() / ringSegs) * Math.PI * 2.0
            val a1 = ((i + 1).toDouble() / ringSegs) * Math.PI * 2.0
            val c0 = cos(a0).toFloat()
            val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat()
            val s1 = sin(a1).toFloat()
            compassBuilder.addDoubleSidedQuad(
                gx + ringRIn * c0, gy + ringRIn * s0, gz,
                gx + ringROut * c0, gy + ringROut * s0, gz,
                gx + ringROut * c1, gy + ringROut * s1, gz,
                gx + ringRIn * c1, gy + ringRIn * s1, gz,
                0.38f, 0.56f, 0.62f, 0.55f
            )
        }
        // Cardinal & 45-deg tick marks around gimbal ring (-X = 0 deg home!)
        for (deg in intArrayOf(0, 45, -45, 90, -90, 135, -135, 180)) {
            val worldRad = Math.PI + Math.toRadians(deg.toDouble())
            val dx = cos(worldRad).toFloat()
            val dy = sin(worldRad).toFloat()
            val px = -dy
            val py = dx
            val isHome = deg == 0
            val halfW = if (isHome) 5.5f else 3.0f
            val rStart = if (isHome) 72f else 75f
            val rEnd = if (isHome) 102f else 92f
            compassBuilder.addDoubleSidedQuad(
                gx + dx * rStart - px * halfW, gy + dy * rStart - py * halfW, gz + 0.5f,
                gx + dx * rEnd - px * halfW, gy + dy * rEnd - py * halfW, gz + 0.5f,
                gx + dx * rEnd + px * halfW, gy + dy * rEnd + py * halfW, gz + 0.5f,
                gx + dx * rStart + px * halfW, gy + dy * rStart + py * halfW, gz + 0.5f,
                r = if (isHome) 0.08f else 0.50f,
                g = if (isHome) 0.80f else 0.62f,
                b = if (isHome) 0.72f else 0.68f,
                a = if (isHome) 0.95f else 0.70f
            )
        }

        // 4. Rotating Gimbal Heading Pointer Needle (rotates with GIMBAL_OPAQUE around (25, 0, 778))
        val needleBuilder = MeshBuilder()
        needleBuilder.addDoubleSidedTriangle(
            gx - 118f, gy, gz + 2.0f,
            gx - 68f, gy - 14f, gz + 2.0f,
            gx - 68f, gy + 14f, gz + 2.0f,
            r = 0.12f, g = 0.78f, b = 0.94f, a = 0.96f
        )

        // 5. Gimbal Target Angle Marker (amber chevron shown when moving toward a target angle)
        val targetBuilder = MeshBuilder()
        targetBuilder.addDoubleSidedTriangle(
            gx - 98f, gy, gz + 3.0f,
            gx - 124f, gy - 13f, gz + 3.0f,
            gx - 124f, gy + 13f, gz + 3.0f,
            r = 0.98f, g = 0.68f, b = 0.10f, a = 0.96f
        )

        // 6. High-contrast wheel hub rotation index bars on left (-Y) and right (+Y) drive wheels
        val leftWheelMark = MeshBuilder()
        leftWheelMark.addDoubleSidedQuad(
            -175f, -302.5f, 85f,
            -138f, -302.5f, 85f,
            -138f, -302.5f, 92f,
            -175f, -302.5f, 92f,
            r = 0.20f, g = 0.80f, b = 0.90f, a = 0.92f
        )
        val rightWheelMark = MeshBuilder()
        rightWheelMark.addDoubleSidedQuad(
            -175f, 302.5f, 85f,
            -138f, 302.5f, 85f,
            -138f, 302.5f, 92f,
            -175f, 302.5f, 92f,
            r = 0.20f, g = 0.80f, b = 0.90f, a = 0.92f
        )

        // 7. Lift open-loop directional arrows
        val upBuilder = MeshBuilder()
        addVerticalArrow(upBuilder, yOffset = 105f, upward = true, r = 0.08f, g = 0.78f, b = 0.68f)
        addVerticalArrow(upBuilder, yOffset = -105f, upward = true, r = 0.08f, g = 0.78f, b = 0.68f)

        val downBuilder = MeshBuilder()
        addVerticalArrow(downBuilder, yOffset = 105f, upward = false, r = 0.96f, g = 0.62f, b = 0.12f)
        addVerticalArrow(downBuilder, yOffset = -105f, upward = false, r = 0.96f, g = 0.62f, b = 0.12f)

        val gridBuilder = MeshBuilder()
        val extent = 4600f
        for (i in -23..23) {
            val p = i * GROUND_GRID_SPACING_MM
            val halfWidth = 2f
            gridBuilder.addDoubleSidedQuad(
                p - halfWidth, -extent, 0f, p + halfWidth, -extent, 0f,
                p + halfWidth, extent, 0f, p - halfWidth, extent, 0f,
                r = 0.25f, g = 0.43f, b = 0.50f, a = 0.32f
            )
            gridBuilder.addDoubleSidedQuad(
                -extent, p - halfWidth, 0f, extent, p - halfWidth, 0f,
                extent, p + halfWidth, 0f, -extent, p + halfWidth, 0f,
                r = 0.25f, g = 0.43f, b = 0.50f, a = 0.32f
            )
        }

        // 8. Telescopic inner lift shaft (unit Z in [0, 1], scaled dynamically in Pass 1)
        val liftShaftBuilder = MeshBuilder()
        addTelescopicLiftShaft(liftShaftBuilder, cx = 25f, cy = 0f, halfSize = 19f)

        return listOf(
            liftShaftBuilder.toChunk(RobotPartIds.LIFT_SHAFT_OPAQUE, 25f, 0f, 0f),
            gridBuilder.toChunk(RobotPartIds.FLOOR_GRID),
            shadowBuilder.toChunk(RobotPartIds.FLOOR_SHADOW),
            floorBuilder.toChunk(RobotPartIds.FLOOR_GUIDE),
            compassBuilder.toChunk(RobotPartIds.GIMBAL_COMPASS_RING),
            needleBuilder.toChunk(RobotPartIds.GIMBAL_HEADING_NEEDLE, 25f, 0f, 778f),
            targetBuilder.toChunk(RobotPartIds.GIMBAL_TARGET_MARKER, 25f, 0f, 778f),
            leftWheelMark.toChunk(RobotPartIds.WHEEL_MARKER_DRIVE_LEFT, -175f, -275f, 85f),
            rightWheelMark.toChunk(RobotPartIds.WHEEL_MARKER_DRIVE_RIGHT, -175f, 275f, 85f),
            upBuilder.toChunk(RobotPartIds.LIFT_ARROW_UP),
            downBuilder.toChunk(RobotPartIds.LIFT_ARROW_DOWN)
        )
    }

    private fun addTelescopicLiftShaft(
        builder: MeshBuilder,
        cx: Float,
        cy: Float,
        halfSize: Float
    ) {
        val x0 = cx - halfSize
        val x1 = cx + halfSize
        val y0 = cy - halfSize
        val y1 = cy + halfSize
        val z0 = 0f
        val z1 = 1f
        // Brushed anodized aluminum shaft body
        val mr = 0.74f
        val mg = 0.77f
        val mb = 0.80f
        // +X face
        builder.addQuad(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, 1f, 0f, 0f, mr, mg, mb, 1f)
        // -X face
        builder.addQuad(x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1f, 0f, 0f, mr, mg, mb, 1f)
        // +Y face
        builder.addQuad(x1, y1, z0, x0, y1, z0, x0, y1, z1, x1, y1, z1, 0f, 1f, 0f, mr, mg, mb, 1f)
        // -Y face
        builder.addQuad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, mr, mg, mb, 1f)
        // +Z top cap & -Z bottom cap
        builder.addQuad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, mr, mg, mb, 1f)
        builder.addQuad(x0, y1, z0, x1, y1, z0, x1, y0, z0, x0, y0, z0, 0f, 0f, -1f, mr, mg, mb, 1f)

        // Dark vertical T-slot groove strips along all 4 faces to match real aluminum profile
        val gw = 4.5f
        val eps = 0.35f
        val gr = 0.24f
        val gg = 0.27f
        val gb = 0.30f
        builder.addQuad(
            x1 + eps, cy - gw, z0, x1 + eps, cy + gw, z0,
            x1 + eps, cy + gw, z1, x1 + eps, cy - gw, z1,
            1f, 0f, 0f, gr, gg, gb, 1f
        )
        builder.addQuad(
            x0 - eps, cy + gw, z0, x0 - eps, cy - gw, z0,
            x0 - eps, cy - gw, z1, x0 - eps, cy + gw, z1,
            -1f, 0f, 0f, gr, gg, gb, 1f
        )
        builder.addQuad(
            cx + gw, y1 + eps, z0, cx - gw, y1 + eps, z0,
            cx - gw, y1 + eps, z1, cx + gw, y1 + eps, z1,
            0f, 1f, 0f, gr, gg, gb, 1f
        )
        builder.addQuad(
            cx - gw, y0 - eps, z0, cx + gw, y0 - eps, z0,
            cx + gw, y0 - eps, z1, cx - gw, y0 - eps, z1,
            0f, -1f, 0f, gr, gg, gb, 1f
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
        for (sign in intArrayOf(1, -1)) {
            val ny = sign.toFloat()
            if (sign > 0) {
                builder.addTriangle(
                    cx, yOffset, tipZ,
                    cx - 32f, yOffset, headBaseZ,
                    cx + 32f, yOffset, headBaseZ,
                    0f, ny, 0f, r, g, b, 0.92f
                )
                builder.addQuad(
                    cx - 12f, yOffset, headBaseZ,
                    cx + 12f, yOffset, headBaseZ,
                    cx + 12f, yOffset, tailZ,
                    cx - 12f, yOffset, tailZ,
                    0f, ny, 0f, r, g, b, 0.92f
                )
            } else {
                builder.addTriangle(
                    cx, yOffset, tipZ,
                    cx + 32f, yOffset, headBaseZ,
                    cx - 32f, yOffset, headBaseZ,
                    0f, ny, 0f, r, g, b, 0.92f
                )
                builder.addQuad(
                    cx + 12f, yOffset, headBaseZ,
                    cx - 12f, yOffset, headBaseZ,
                    cx - 12f, yOffset, tailZ,
                    cx + 12f, yOffset, tailZ,
                    0f, ny, 0f, r, g, b, 0.92f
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

        fun addDoubleSidedTriangle(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            addTriangle(x0, y0, z0, x1, y1, z1, x2, y2, z2, 0f, 0f, 1f, r, g, b, a)
            addTriangle(x0, y0, z0, x2, y2, z2, x1, y1, z1, 0f, 0f, -1f, r, g, b, a)
        }

        fun addTriangleWithColors(
            x0: Float, y0: Float, z0: Float, r0: Float, g0: Float, b0: Float, a0: Float,
            x1: Float, y1: Float, z1: Float, r1: Float, g1: Float, b1: Float, a1: Float,
            x2: Float, y2: Float, z2: Float, r2: Float, g2: Float, b2: Float, a2: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            val i0 = pushVertex(x0, y0, z0, nx, ny, nz, r0, g0, b0, a0)
            val i1 = pushVertex(x1, y1, z1, nx, ny, nz, r1, g1, b1, a1)
            val i2 = pushVertex(x2, y2, z2, nx, ny, nz, r2, g2, b2, a2)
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

        fun addDoubleSidedQuad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            r: Float, g: Float, b: Float, a: Float
        ) {
            addQuad(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, 0f, 0f, 1f, r, g, b, a)
            addQuad(x0, y0, z0, x3, y3, z3, x2, y2, z2, x1, y1, z1, 0f, 0f, -1f, r, g, b, a)
        }

        fun addQuadWithAlphas(
            x0: Float, y0: Float, z0: Float, a0: Float,
            x1: Float, y1: Float, z1: Float, a1: Float,
            x2: Float, y2: Float, z2: Float, a2: Float,
            x3: Float, y3: Float, z3: Float, a3: Float,
            nx: Float, ny: Float, nz: Float,
            r: Float, g: Float, b: Float
        ) {
            val i0 = pushVertex(x0, y0, z0, nx, ny, nz, r, g, b, a0)
            val i1 = pushVertex(x1, y1, z1, nx, ny, nz, r, g, b, a1)
            val i2 = pushVertex(x2, y2, z2, nx, ny, nz, r, g, b, a2)
            val i3 = pushVertex(x3, y3, z3, nx, ny, nz, r, g, b, a3)
            indices.add(i0); indices.add(i1); indices.add(i2)
            indices.add(i0); indices.add(i2); indices.add(i3)
        }

        fun toChunk(
            partId: Int,
            pivotX: Float = 0f,
            pivotY: Float = 0f,
            pivotZ: Float = 0f
        ): RobotMeshChunk {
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
                pivotX = pivotX,
                pivotY = pivotY,
                pivotZ = pivotZ,
                vertexCount = vCount,
                indexCount = indices.size,
                vertexBuffer = vb,
                indexBuffer = ib
            )
        }
    }
}
