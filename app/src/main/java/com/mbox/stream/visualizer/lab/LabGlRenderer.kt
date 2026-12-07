package com.mbox.stream.visualizer.lab

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.util.Log
import com.mbox.stream.visualizer.AudioFeatures
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class LabGlRenderer : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "MBoxVis"
    }

    @Volatile var activeStyle = "hexagonal_grid"
    @Volatile var primaryColor = floatArrayOf(1f, 0.69f, 0f) // #FFB000
    @Volatile var secondaryColor = floatArrayOf(0.5f, 0.83f, 0.66f) // #7FD3A8
    @Volatile var features = AudioFeatures()
    @Volatile var albumArtBitmap: Bitmap? = null

    private var width = 1
    private var height = 1
    private var startTimeSec = System.currentTimeMillis() / 1000.0

    private var isGles3Supported = false

    // Program handles
    private class GlProgram(val programId: Int, val uRes: Int, val uTime: Int, val uBass: Int, val uMid: Int, val uTreble: Int, val uBeat: Int, val uLevel: Int, val uGlitch: Int, val uP: Int, val uS: Int, val uFFT: Int, val uTex: Int)

    private var hexProgram: GlProgram? = null
    private var flareProgram: GlProgram? = null
    private var auroraProgram: GlProgram? = null
    private var glitchProgram: GlProgram? = null
    private var grooveFeedbackProgram: GlProgram? = null
    private var grooveDisplayProgram: GlProgram? = null

    private var fftTextureId = 0
    private val fftBuffer = ByteBuffer.allocateDirect(256)

    // Glitch source texture
    private var glitchBitmap: Bitmap? = null
    private var glitchCanvas: Canvas? = null
    private var glitchTextureId = 0
    private val glitchPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Groovebleed Ping-Pong FBOs
    private val grooveFbo = IntArray(2)
    private val grooveTex = IntArray(2)
    private var grooveIndex = 0
    private var grooveDropX = 0f
    private var grooveDropY = 0f
    private var grooveDropZ = 0.05f
    private var grooveDropAlpha = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val version = GLES30.glGetString(GLES30.GL_VERSION) ?: ""
        Log.i(TAG, "GL Surface Created. Version: $version")

        if (!version.contains("OpenGL ES 3.") && !version.contains("OpenGL ES 3.1") && !version.contains("OpenGL ES 3.2")) {
            Log.e(TAG, "GLES 3.0 unsupported ($version): fallback to Canvas Plain Bars")
            isGles3Supported = false
            return
        }
        isGles3Supported = true

        try {
            hexProgram = createProgram(LabShaders.HEXAGONAL_GRID_FS)
            flareProgram = createProgram(LabShaders.ANAMORPHIC_FLARE_FS)
            auroraProgram = createProgram(LabShaders.AURORA_BOREALIS_FS)
            glitchProgram = createProgram(LabShaders.ANALOG_GLITCH_FS)
            grooveFeedbackProgram = createProgram(LabShaders.GROOVEBLEED_FEEDBACK_FS)
            grooveDisplayProgram = createProgram(LabShaders.GROOVEBLEED_DISPLAY_FS)

            // Setup FFT 256x1 R8 Texture
            val texs = IntArray(1)
            GLES30.glGenTextures(1, texs, 0)
            fftTextureId = texs[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fftTextureId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            // Glitch texture
            glitchBitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
            glitchCanvas = Canvas(glitchBitmap!!)
            GLES30.glGenTextures(1, texs, 0)
            glitchTextureId = texs[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glitchTextureId)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

            // Setup Groovebleed FBOs
            setupGrooveFbos(width / 2, height / 2)
        } catch (e: Exception) {
            Log.e(TAG, "GL initialization error: ${e.message}", e)
            isGles3Supported = false
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES30.glViewport(0, 0, width, height)
        if (isGles3Supported) {
            setupGrooveFbos(width / 2, height / 2)
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!isGles3Supported) return

        val nowSec = (System.currentTimeMillis() / 1000.0) - startTimeSec
        val feat = features

        // Upload FFT Texture
        fftBuffer.clear()
        for (i in 0..255) {
            val b = (feat.fft[i] * 255f).coerceIn(0f, 255f).toInt().toByte()
            fftBuffer.put(b)
        }
        fftBuffer.position(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fftTextureId)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, 256, 1, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, fftBuffer)

        when (activeStyle) {
            "hexagonal_grid" -> drawShaderStyle(hexProgram, nowSec, feat)
            "anamorphic_flare" -> drawShaderStyle(flareProgram, nowSec, feat)
            "aurora_borealis" -> drawShaderStyle(auroraProgram, nowSec, feat)
            "analog_glitch" -> {
                drawGlitchSource(nowSec, feat)
                drawShaderStyle(glitchProgram, nowSec, feat)
            }
            "groovebleed" -> drawGroovebleed(nowSec, feat)
            else -> drawShaderStyle(hexProgram, nowSec, feat)
        }
    }

    private var lastUploadedArtBitmap: Bitmap? = null
    private var hasLoggedGlitchTex = false

    private fun drawShaderStyle(prog: GlProgram?, nowSec: Double, feat: AudioFeatures) {
        if (prog == null) return
        GLES30.glUseProgram(prog.programId)
        bindCommonUniforms(prog, nowSec, feat)
        if (prog.uTex >= 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glitchTextureId)
            GLES30.glUniform1i(prog.uTex, 1)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun drawArtCenterCrop(art: Bitmap, canvas: Canvas, dstW: Float = 480f, dstH: Float = 270f) {
        val srcW = art.width.toFloat()
        val srcH = art.height.toFloat()
        val scale = maxOf(dstW / srcW, dstH / srcH)
        val cropW = dstW / scale
        val cropH = dstH / scale
        val srcX = (srcW - cropW) / 2f
        val srcY = (srcH - cropH) / 2f

        val srcRect = android.graphics.Rect(srcX.toInt(), srcY.toInt(), (srcX + cropW).toInt(), (srcY + cropH).toInt())
        val dstRect = android.graphics.RectF(0f, 0f, dstW, dstH)
        canvas.drawBitmap(art, srcRect, dstRect, null)
    }

    private fun drawGlitchSource(nowSec: Double, feat: AudioFeatures) {
        val canvas = glitchCanvas ?: return
        val bmp = glitchBitmap ?: return
        val art = albumArtBitmap

        val artChanged = art != lastUploadedArtBitmap
        if (artChanged || !hasLoggedGlitchTex) {
            lastUploadedArtBitmap = art

            if (art != null && !art.isRecycled) {
                drawArtCenterCrop(art, canvas)
            } else {
                canvas.drawColor(0xFF050608.toInt())
                val w = 480f
                val h = 270f
                for (i in 0 until 18) {
                    val y = ((i / 18f) * h + kotlin.math.sin(nowSec * 0.8 + i) * 6f).toFloat()
                    val hh = h / 18f * (0.6f + feat.mid)
                    glitchPaint.color = 0xFF7FD3A8.toInt()
                    glitchPaint.alpha = (0.3f * 255).toInt()
                    canvas.drawRect(-20f, y, w + 20f, y + hh, glitchPaint)
                }
            }

            // Draw spectrum bars at bottom
            for (i in 0 until 32) {
                val v = feat.fft[i * 8].coerceIn(0f, 1f)
                glitchPaint.color = 0xFFFFB000.toInt()
                glitchPaint.alpha = (0.85f * 255).toInt()
                val bh = v * 270f * 0.40f
                canvas.drawRect(i * 15f + 4f, 270f - bh, i * 15f + 12f, 270f, glitchPaint)
            }

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glitchTextureId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)

            val texW = if (art != null && !art.isRecycled) art.width else bmp.width
            val texH = if (art != null && !art.isRecycled) art.height else bmp.height
            val isOk = art != null && !art.isRecycled
            Log.i(TAG, "MBoxVis glitch tex=${texW}x${texH} ok=$isOk")
            hasLoggedGlitchTex = true
        } else {
            if (art != null && !art.isRecycled) {
                drawArtCenterCrop(art, canvas)
            }
            for (i in 0 until 32) {
                val v = feat.fft[i * 8].coerceIn(0f, 1f)
                glitchPaint.color = 0xFFFFB000.toInt()
                glitchPaint.alpha = (0.85f * 255).toInt()
                val bh = v * 270f * 0.40f
                canvas.drawRect(i * 15f + 4f, 270f - bh, i * 15f + 12f, 270f, glitchPaint)
            }
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glitchTextureId)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        }
    }

    private fun drawGroovebleed(nowSec: Double, feat: AudioFeatures) {
        val feed = grooveFeedbackProgram ?: return
        val disp = grooveDisplayProgram ?: return
        val prev = grooveIndex
        val next = 1 - grooveIndex

        if (feat.beat) {
            grooveDropX = (Math.random().toFloat() - 0.5f) * 0.6f
            grooveDropY = (Math.random().toFloat() - 0.5f) * 0.6f
            grooveDropZ = 0.035f + 0.06f * feat.bass
            grooveDropAlpha = 1.0f
        }

        // Pass 1: Feedback FBO
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, grooveFbo[next])
        GLES30.glViewport(0, 0, (width / 2).coerceAtLeast(1), (height / 2).coerceAtLeast(1))
        GLES30.glUseProgram(feed.programId)
        bindCommonUniforms(feed, nowSec, feat)

        val uDropLoc = GLES30.glGetUniformLocation(feed.programId, "uDrop")
        val uDropColLoc = GLES30.glGetUniformLocation(feed.programId, "uDropCol")
        val uPrevLoc = GLES30.glGetUniformLocation(feed.programId, "uPrev")

        GLES30.glUniform4f(uDropLoc, grooveDropX, grooveDropY, grooveDropZ, grooveDropAlpha)
        GLES30.glUniform3f(uDropColLoc, primaryColor[0], primaryColor[1], primaryColor[2])
        grooveDropAlpha *= 0.55f

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, grooveTex[prev])
        GLES30.glUniform1i(uPrevLoc, 1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // Pass 2: Display Screen
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(disp.programId)
        bindCommonUniforms(disp, nowSec, feat)

        val uTexLoc = GLES30.glGetUniformLocation(disp.programId, "uTex")
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, grooveTex[next])
        GLES30.glUniform1i(uTexLoc, 1)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        grooveIndex = next
    }

    private fun bindCommonUniforms(prog: GlProgram, nowSec: Double, feat: AudioFeatures) {
        if (prog.uRes >= 0) GLES30.glUniform2f(prog.uRes, width.toFloat(), height.toFloat())
        if (prog.uTime >= 0) GLES30.glUniform1f(prog.uTime, nowSec.toFloat())
        if (prog.uBass >= 0) GLES30.glUniform1f(prog.uBass, feat.bass)
        if (prog.uMid >= 0) GLES30.glUniform1f(prog.uMid, feat.mid)
        if (prog.uTreble >= 0) GLES30.glUniform1f(prog.uTreble, feat.treble)
        if (prog.uBeat >= 0) GLES30.glUniform1f(prog.uBeat, feat.pulse)
        if (prog.uLevel >= 0) GLES30.glUniform1f(prog.uLevel, feat.level)
        if (prog.uGlitch >= 0) GLES30.glUniform1f(prog.uGlitch, feat.glitch)
        if (prog.uP >= 0) GLES30.glUniform3f(prog.uP, primaryColor[0], primaryColor[1], primaryColor[2])
        if (prog.uS >= 0) GLES30.glUniform3f(prog.uS, secondaryColor[0], secondaryColor[1], secondaryColor[2])
        if (prog.uFFT >= 0) GLES30.glUniform1i(prog.uFFT, 0)
    }

    private fun setupGrooveFbos(w: Int, h: Int) {
        val gw = w.coerceAtLeast(1)
        val gh = h.coerceAtLeast(1)
        for (i in 0..1) {
            if (grooveTex[i] != 0) {
                GLES30.glDeleteTextures(1, grooveTex, i)
                GLES30.glDeleteFramebuffers(1, grooveFbo, i)
            }
            GLES30.glGenFramebuffers(1, grooveFbo, i)
            GLES30.glGenTextures(1, grooveTex, i)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, grooveTex[i])
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, gw, gh, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, grooveFbo[i])
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, grooveTex[i], 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun createProgram(fragmentShaderSrc: String): GlProgram {
        val vs = loadShader(GLES30.GL_VERTEX_SHADER, LabShaders.COMMON_VS)
        val fs = loadShader(GLES30.GL_FRAGMENT_SHADER, fragmentShaderSrc)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(p)
            GLES30.glDeleteProgram(p)
            throw RuntimeException("GL Program Link Failed: $log")
        }

        return GlProgram(
            programId = p,
            uRes = GLES30.glGetUniformLocation(p, "uRes"),
            uTime = GLES30.glGetUniformLocation(p, "uTime"),
            uBass = GLES30.glGetUniformLocation(p, "uBass"),
            uMid = GLES30.glGetUniformLocation(p, "uMid"),
            uTreble = GLES30.glGetUniformLocation(p, "uTreble"),
            uBeat = GLES30.glGetUniformLocation(p, "uBeat"),
            uLevel = GLES30.glGetUniformLocation(p, "uLevel"),
            uGlitch = GLES30.glGetUniformLocation(p, "uGlitch"),
            uP = GLES30.glGetUniformLocation(p, "uP"),
            uS = GLES30.glGetUniformLocation(p, "uS"),
            uFFT = GLES30.glGetUniformLocation(p, "uFFT"),
            uTex = GLES30.glGetUniformLocation(p, "uTex")
        )
    }

    private fun loadShader(type: Int, shaderCode: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, shaderCode)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw RuntimeException("Shader Compile Failed ($type): $log")
        }
        return shader
    }
}
