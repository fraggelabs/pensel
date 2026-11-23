@file:OptIn(ExperimentalInkCustomBrushApi::class)

package app.pensel.core.engine

import android.graphics.Bitmap
import android.graphics.Color
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushCoat
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.StockBrushes
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.brush.behavior.NoiseNode
import androidx.ink.brush.behavior.ProgressDomain
import androidx.ink.brush.behavior.SourceNode
import androidx.ink.brush.behavior.TargetNode
import app.pensel.core.model.BrushSpec
import app.pensel.core.model.BrushKind
import app.pensel.core.model.supportsPressure
import kotlin.random.Random

/**
 * Maps the app's brush model onto Ink brushes. Stock families for pen/fineliner/marker; custom textured families
 * for pencil and sketch (Ink 1.1 programmatic brush API – plan decision B2, spike B).
 */
object BrushCatalog {
    const val PencilGrain = "pensel:pencil-grain"
    const val CharcoalGrain = "pensel:charcoal-grain"

    /** Smoothing is quantised so that a slider drag reuses a handful of families instead of building one per value. */
    private const val SmoothingSteps = 10
    private val families = HashMap<Int, BrushFamily>()

    /**
     * The Ink family for a brush. Pressure behaviours are left out when [pressure] is false, and [smoothing] (0..1)
     * becomes the width of Ink's sliding-window input model – the real smoothing of the pen path.
     */
    fun family(kind: BrushKind, pressure: Boolean = true, smoothing: Float = 0.3f): BrushFamily {
        val step = (smoothing.coerceIn(0f, 1f) * SmoothingSteps + 0.5f).toInt()
        val key = (kind.ordinal * 2 + if (pressure && kind.supportsPressure) 1 else 0) * (SmoothingSteps + 1) + step
        return synchronized(families) {
            families.getOrPut(key) {
                base(kind, pressure && kind.supportsPressure).toBuilder()
                    .setInputModel(BrushFamily.InputModel.SlidingWindowModel(windowMillis(step), UpsamplingHz))
                    .build()
            }
        }
    }

    /** 4 ms (crisp, follows every wobble) … 64 ms (calm, slightly trailing). */
    private fun windowMillis(step: Int): Long = 4L + step * 6L
    private const val UpsamplingHz = 180

    private fun base(kind: BrushKind, pressure: Boolean): BrushFamily = when (kind) {
        BrushKind.InkPen -> inkPen(pressure)
        BrushKind.Fineliner -> StockBrushes.marker()
        BrushKind.Marker -> StockBrushes.highlighter()
        BrushKind.Pencil -> pencil(pressure)
        BrushKind.Sketch -> sketch(pressure)
    }

    private fun inkPen(pressure: Boolean): BrushFamily {
        val tip = BrushTip.Builder().setCornerRounding(1f)
        if (pressure) {
            tip.addBehavior(target(TargetNode.Target.SIZE_MULTIPLIER, 0.3f, 1.2f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
        }
        // Tapers the very start a little, like ink meeting paper.
        tip.addBehavior(target(TargetNode.Target.SIZE_MULTIPLIER, 0.6f, 1f, SourceNode.Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, 0f, 1.5f))
        return BrushFamily.builder().setCoat(BrushCoat(tip.build(), BrushPaint())).setDeveloperComment("pensel:ink-pen").build()
    }

    private fun pencil(pressure: Boolean): BrushFamily {
        val tip = BrushTip.Builder().setCornerRounding(1f)
        if (pressure) {
            tip.addBehavior(target(TargetNode.Target.SIZE_MULTIPLIER, 0.55f, 1.15f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
            tip.addBehavior(target(TargetNode.Target.OPACITY_MULTIPLIER, 0.35f, 1f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 0.9f))
        }
        // Laying the pen down widens the lead like a real pencil.
        tip.addBehavior(target(TargetNode.Target.WIDTH_MULTIPLIER, 1f, 2.4f, SourceNode.Source.TILT_IN_RADIANS, 0.2f, 1.2f))
        return BrushFamily.builder().setCoat(BrushCoat(tip.build(), texturedPaint(PencilGrain, size = 3f))).setDeveloperComment("pensel:pencil").build()
    }

    private fun sketch(pressure: Boolean): BrushFamily {
        val tip = BrushTip.Builder().setCornerRounding(0.6f).setScaleY(0.75f)
        if (pressure) {
            tip.addBehavior(target(TargetNode.Target.OPACITY_MULTIPLIER, 0.25f, 1f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
            tip.addBehavior(target(TargetNode.Target.SIZE_MULTIPLIER, 0.7f, 1.1f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
        }
        // A little wobble along the stroke so it reads hand-made rather than vector-perfect.
        tip.addBehavior(BrushBehavior(TargetNode(TargetNode.Target.POSITION_OFFSET_LATERAL_IN_MULTIPLES_OF_BRUSH_SIZE, -0.08f, 0.08f, NoiseNode(7, ProgressDomain.DISTANCE_IN_MULTIPLES_OF_BRUSH_SIZE, 3f))))
        tip.addBehavior(BrushBehavior(TargetNode(TargetNode.Target.WIDTH_MULTIPLIER, 0.85f, 1.15f, NoiseNode(11, ProgressDomain.DISTANCE_IN_MULTIPLES_OF_BRUSH_SIZE, 1.5f))))
        return BrushFamily.builder().setCoat(BrushCoat(tip.build(), texturedPaint(CharcoalGrain, size = 2f))).setDeveloperComment("pensel:sketch").build()
    }

    private fun texturedPaint(textureId: String, size: Float) = BrushPaint(
        listOf(
            BrushPaint.TilingTexture.builder()
                .setClientTextureId(textureId)
                .setSizeX(size)
                .setSizeY(size)
                .setSizeUnit(BrushPaint.TextureLayer.SizeUnit.BRUSH_SIZE)
                .setOrigin(BrushPaint.TilingTexture.Origin.STROKE_SPACE_ORIGIN)
                .setWrapX(BrushPaint.TextureLayer.Wrap.REPEAT)
                .setWrapY(BrushPaint.TextureLayer.Wrap.REPEAT)
                .setBlendMode(BrushPaint.TextureLayer.BlendMode.MODULATE)
                .build(),
        ),
    )

    private fun target(
        target: TargetNode.Target, min: Float, max: Float,
        source: SourceNode.Source, from: Float, to: Float,
    ) = BrushBehavior(TargetNode(target, min, max, SourceNode(source, from, to)))

    /**
     * The Ink brush for [spec]. World units are dp at 100 % zoom; the mesh tolerance is a fraction of a screen pixel
     * at the zoom the stroke is drawn ([zoom]), so a stroke drawn zoomed in keeps its detail.
     */
    fun brush(spec: BrushSpec, zoom: Float, density: Float): Brush {
        val worldPerPx = 1f / (zoom * density)
        return Brush.createWithColorIntArgb(family(spec.kind, spec.pressureEnabled, spec.smoothing), spec.argb, spec.size, 0.25f * worldPerPx)
    }
}

/** Procedural, seamless grayscale grain textures (no third-party assets). White RGB, grain in alpha. */
class PenselTextures : TextureBitmapStore {
    private val cache = HashMap<String, Bitmap>()

    override fun get(clientTextureId: String): Bitmap? = synchronized(cache) {
        cache.getOrPut(clientTextureId) {
            when (clientTextureId) {
                BrushCatalog.PencilGrain -> grain(size = 128, seed = 3, contrast = 0.55f, blur = 1)
                BrushCatalog.CharcoalGrain -> grain(size = 128, seed = 9, contrast = 0.8f, blur = 2)
                else -> return null
            }
        }
    }

    private fun grain(size: Int, seed: Int, contrast: Float, blur: Int): Bitmap {
        val rnd = Random(seed)
        val v = FloatArray(size * size) { rnd.nextFloat() }
        // Box blur with wrap-around keeps the tile seamless.
        val tmp = FloatArray(size * size)
        repeat(blur) {
            for (y in 0 until size) for (x in 0 until size) {
                var s = 0f
                for (dy in -1..1) for (dx in -1..1) s += v[((y + dy + size) % size) * size + (x + dx + size) % size]
                tmp[y * size + x] = s / 9f
            }
            tmp.copyInto(v)
        }
        var lo = 1f; var hi = 0f
        for (f in v) { if (f < lo) lo = f; if (f > hi) hi = f }
        val pixels = IntArray(size * size) { i ->
            val n = (v[i] - lo) / (hi - lo)
            val a = (1f - contrast + contrast * n).coerceIn(0f, 1f)
            Color.argb((a * 255).toInt(), 255, 255, 255)
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
