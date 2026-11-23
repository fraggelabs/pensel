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
import androidx.ink.brush.behavior.BinaryOpNode
import androidx.ink.brush.behavior.NoiseNode
import androidx.ink.brush.behavior.ProgressDomain
import androidx.ink.brush.behavior.SourceNode
import androidx.ink.brush.behavior.TargetNode
import app.pensel.core.model.ArtColor
import app.pensel.core.model.BrushKind
import app.pensel.core.model.BrushSettings
import kotlin.random.Random

/**
 * Maps the app's brush model onto Ink brushes. Stock families for pen/fineliner/marker; custom textured families
 * for pencil and sketch (Ink 1.1 programmatic brush API – plan decision B2, spike B).
 */
object BrushCatalog {
    const val PencilGrain = "pensel:pencil-grain"
    const val CharcoalGrain = "pensel:charcoal-grain"

    private val pressurePen by lazy { StockBrushes.pressurePen() }
    private val marker by lazy { StockBrushes.marker() }
    private val highlighter by lazy { StockBrushes.highlighter() }

    private val pencil by lazy {
        val tip = BrushTip.Builder()
            .setCornerRounding(1f)
            .addBehavior(target(TargetNode.Target.SIZE_MULTIPLIER, 0.55f, 1.15f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
            .addBehavior(target(TargetNode.Target.OPACITY_MULTIPLIER, 0.35f, 1f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 0.9f))
            // Laying the pen down widens the lead like a real pencil.
            .addBehavior(target(TargetNode.Target.WIDTH_MULTIPLIER, 1f, 2.4f, SourceNode.Source.TILT_IN_RADIANS, 0.2f, 1.2f))
            .build()
        BrushFamily.builder().setCoat(BrushCoat(tip, texturedPaint(PencilGrain, size = 3f))).setDeveloperComment("pensel:pencil").build()
    }

    private val sketch by lazy {
        val tip = BrushTip.Builder()
            .setCornerRounding(0.6f)
            .setScaleY(0.75f)
            .addBehavior(target(TargetNode.Target.OPACITY_MULTIPLIER, 0.25f, 1f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
            .addBehavior(target(TargetNode.Target.SIZE_MULTIPLIER, 0.7f, 1.1f, SourceNode.Source.NORMALIZED_PRESSURE, 0f, 1f))
            // A little wobble along the stroke so it reads hand-made rather than vector-perfect.
            .addBehavior(BrushBehavior(TargetNode(TargetNode.Target.POSITION_OFFSET_LATERAL_IN_MULTIPLES_OF_BRUSH_SIZE, -0.08f, 0.08f, NoiseNode(7, ProgressDomain.DISTANCE_IN_MULTIPLES_OF_BRUSH_SIZE, 3f))))
            .addBehavior(BrushBehavior(TargetNode(TargetNode.Target.WIDTH_MULTIPLIER, 0.85f, 1.15f, NoiseNode(11, ProgressDomain.DISTANCE_IN_MULTIPLES_OF_BRUSH_SIZE, 1.5f))))
            .build()
        BrushFamily.builder().setCoat(BrushCoat(tip, texturedPaint(CharcoalGrain, size = 2f))).setDeveloperComment("pensel:sketch").build()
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

    @Suppress("unused")
    private fun product(a: SourceNode, b: SourceNode) = BinaryOpNode(BinaryOpNode.BinaryOp.PRODUCT, a, b)

    fun family(kind: BrushKind): BrushFamily = when (kind) {
        BrushKind.InkPen -> pressurePen
        BrushKind.Fineliner -> marker
        BrushKind.Marker -> highlighter
        BrushKind.Pencil -> pencil
        BrushKind.Sketch -> sketch
    }

    /**
     * World units are dp at 100 % zoom. The tip size is the slider value in dp *on screen* at the zoom the stroke is
     * drawn (so it is [BrushSettings.size] / zoom in world units), and the mesh tolerance is a fraction of a pixel.
     */
    fun brush(kind: BrushKind, settings: BrushSettings, color: ArtColor, zoom: Float, density: Float): Brush {
        val alpha = (settings.opacity.coerceIn(0f, 1f) * 255).toInt()
        val argb = (color.argb and 0x00FFFFFF) or (alpha shl 24)
        val sizeWorld = settings.size / zoom
        val worldPerPx = 1f / (zoom * density)
        val epsilon = 0.25f * worldPerPx * (1f + settings.smoothing * 2f)
        return Brush.createWithColorIntArgb(family(kind), argb, sizeWorld, epsilon)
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
