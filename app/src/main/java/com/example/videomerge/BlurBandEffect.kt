@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.videomerge

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

class BlurBandEffect(private val bandLow: Float, private val bandHigh: Float) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        BlurBandProgram(useHdr, bandLow, bandHigh)
}

class BlurBandProgram(
    useHdr: Boolean,
    private val bandLow: Float,
    private val bandHigh: Float
) : BaseGlShaderProgram(useHdr, 1) {

    private val program: GlProgram
    private var texelW = 1f / 1920f
    private var texelH = 1f / 1080f

    init {
        try {
            program = GlProgram(VERTEX, FRAGMENT)
            program.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texelW = 1f / inputWidth
        texelH = 1f / inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexel", floatArrayOf(texelW, texelH))
            program.setFloatsUniform("uBand", floatArrayOf(bandLow, bandHigh))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""
        private const val FRAGMENT = """
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uTexel;
uniform vec2 uBand;
varying vec2 vTexSamplingCoord;
void main() {
  vec4 c = texture2D(uTexSampler, vTexSamplingCoord);
  if (vTexSamplingCoord.y >= uBand.x && vTexSamplingCoord.y <= uBand.y) {
    vec4 sum = vec4(0.0);
    for (int i = -6; i <= 6; i++) {
      for (int j = -6; j <= 6; j++) {
        vec2 o = vec2(float(i), float(j)) * uTexel * 5.0;
        sum += texture2D(uTexSampler, clamp(vTexSamplingCoord + o, 0.0, 1.0));
      }
    }
    c = sum / 169.0;
  }
  gl_FragColor = c;
}
"""
    }
}
