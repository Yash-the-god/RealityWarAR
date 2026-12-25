package com.realitywar.ar.render

import android.opengl.GLES20
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Streams ARCore 16-bit millimeter depth map to an OpenGL ES 2.0 GL_LUMINANCE_ALPHA texture
 * with exact display-geometry UV corner mapping for real-world wall/furniture occlusion.
 * Gracefully disables occlusion if depth is unsupported or temporarily unavailable.
 */
class DepthOcclusionHelper {
    var depthTextureId: Int = -1
        private set
    var hasValidDepth: Boolean = false
        private set

    val uvCorners = FloatArray(8) // BL.xy, BR.xy, TL.xy, TR.xy

    private val ndcCorners: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }
    private val transformedCorners: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private var compactBuffer: ByteBuffer? = null
    private var frameThrottle = 0

    fun createOnGlThread() {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        depthTextureId = tex[0]

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        hasValidDepth = false
    }

    fun update(frame: Frame, enabled: Boolean, throttleDivider: Int = 1) {
        if (!enabled || depthTextureId <= 0) {
            hasValidDepth = false
            return
        }

        // Keep UV corner mapping synced with screen rotation
        ndcCorners.position(0)
        transformedCorners.position(0)
        frame.transformCoordinates2d(
            Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
            ndcCorners,
            Coordinates2d.TEXTURE_NORMALIZED,
            transformedCorners
        )
        transformedCorners.position(0)
        transformedCorners.get(uvCorners)

        frameThrottle++
        if (throttleDivider > 1 && (frameThrottle % throttleDivider) != 0) {
            return
        }

        var depthImage: android.media.Image? = null
        try {
            depthImage = frame.acquireDepthImage16Bits()
            val w = depthImage.width
            val h = depthImage.height
            val plane = depthImage.planes[0]
            val srcBuf = plane.buffer
            val rowStride = plane.rowStride
            val rowBytes = w * 2

            val uploadBuf: ByteBuffer = if (rowStride == rowBytes) {
                srcBuf.position(0)
                srcBuf
            } else {
                val needed = rowBytes * h
                var dst = compactBuffer
                if (dst == null || dst.capacity() < needed) {
                    dst = ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder())
                    compactBuffer = dst
                }
                dst.position(0)
                val tempRow = ByteArray(rowBytes)
                for (y in 0 until h) {
                    srcBuf.position(y * rowStride)
                    srcBuf.get(tempRow, 0, rowBytes)
                    dst.put(tempRow)
                }
                dst.position(0)
                dst
            }

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTextureId)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_LUMINANCE_ALPHA,
                w,
                h,
                0,
                GLES20.GL_LUMINANCE_ALPHA,
                GLES20.GL_UNSIGNED_BYTE,
                uploadBuf
            )
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            hasValidDepth = true
        } catch (_: NotYetAvailableException) {
            // Normal during first few ARCore frames
        } catch (_: Throwable) {
            hasValidDepth = false
        } finally {
            try { depthImage?.close() } catch (_: Throwable) { }
        }
    }
}
