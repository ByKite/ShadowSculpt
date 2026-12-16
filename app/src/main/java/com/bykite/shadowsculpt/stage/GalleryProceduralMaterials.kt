package com.bykite.shadowsculpt.stage

import android.graphics.Bitmap
import android.graphics.Color
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin procedural museum PBR material, micro-relief normal, AO LUT, marble plinth,
 * and volumetric spotlight beam texture bank for [ShadowGalleryStage].
 *
 * All generated GPU textures and materials are tracked and marked `.toGlobal()` so the stage
 * releases them cleanly on disposal with zero native leaks.
 */
internal class GalleryProceduralMaterials(
    private val registerGlobal: (Resource) -> Unit
) {
    private val texSize = 128

    val repeatSampler: MaterialTextureSampler = MaterialTextureSampler().apply {
        sWrapMode = SamplerWrapMode.REPEAT
        tWrapMode = SamplerWrapMode.REPEAT
        magFilter = SamplerMagFilter.LINEAR
        minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
    }

    val clampLinearSampler: MaterialTextureSampler = MaterialTextureSampler().apply {
        sWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        tWrapMode = SamplerWrapMode.CLAMP_TO_EDGE
        magFilter = SamplerMagFilter.LINEAR
        minFilter = SamplerMinFilter.LINEAR
    }

    val sculptureMaterials: Map<GalleryMaterialPreset, PhysicallyBasedMaterial>
    val plinthMarbleMaterial: PhysicallyBasedMaterial
    val beamAmberMaterial: UnlitMaterial
    val beamCeladonMaterial: UnlitMaterial
    val beamLunarMaterial: UnlitMaterial

    init {
        val aoLutTex = createTexture(generateAoLutBitmap(), srgb = false, mipmaps = false)
        val aoParam = MaterialTextureParameter(aoLutTex, clampLinearSampler, 1)

        sculptureMaterials = GalleryMaterialPreset.entries.associateWith { preset ->
            buildSculptureMaterial(preset, aoParam)
        }

        val marbleTex = createTexture(generatePlinthMarbleBitmap(), srgb = true, mipmaps = true)
        plinthMarbleMaterial = track(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(1.0f, 0.99f, 0.97f, 1.0f))
                setBaseColorTextureParameter(MaterialTextureParameter(marbleTex, repeatSampler, 0))
                setRoughness(0.30f)
                setMetallic(0.18f)
                setCullingMode(MaterialCullingMode.BACK)
            }
        )

        beamAmberMaterial = buildBeamMaterial(0xFFD98E, baseOpacity = 0.24f)
        beamCeladonMaterial = buildBeamMaterial(0x6CEAE0, baseOpacity = 0.22f)
        beamLunarMaterial = buildBeamMaterial(0xA8C2FF, baseOpacity = 0.20f)
    }

    private fun <T : Resource> track(res: T): T {
        res.toGlobal()
        registerGlobal(res)
        return res
    }

    private fun createTexture(bitmap: Bitmap, srgb: Boolean, mipmaps: Boolean): TextureResource {
        val option = TextureCreateOption().apply {
            colorSpace = if (srgb) TextureColorSpace.SRGB else TextureColorSpace.RAW
            mipmapMode = if (mipmaps) TextureMipmapMode.GENERATE_ALL else TextureMipmapMode.NONE
        }
        val tex = track(TextureResource.create(bitmap, option))
        bitmap.recycle()
        return tex
    }

    private fun buildSculptureMaterial(
        preset: GalleryMaterialPreset,
        aoParam: MaterialTextureParameter
    ): PhysicallyBasedMaterial {
        val (albedoBmp, heightField, roughBmp) = generateMaterialMaps(preset)
        val normalBmp = heightFieldToNormalBitmap(heightField, texSize, strength = when (preset) {
            GalleryMaterialPreset.PLASTER -> 1.55f
            GalleryMaterialPreset.GILDED_BRONZE -> 1.85f
            GalleryMaterialPreset.CELADON_JADE -> 1.35f
            GalleryMaterialPreset.OBSIDIAN -> 1.45f
        })
        val albedoTex = createTexture(albedoBmp, srgb = true, mipmaps = true)
        val normalTex = createTexture(normalBmp, srgb = false, mipmaps = true)
        val roughTex = createTexture(roughBmp, srgb = false, mipmaps = true)

        val albedoParam = MaterialTextureParameter(albedoTex, repeatSampler, 0)
        val normalParam = MaterialTextureParameter(normalTex, repeatSampler, 0)
        val roughParam = MaterialTextureParameter(roughTex, repeatSampler, 0)

        return track(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4(1.0f, 1.0f, 1.0f, 1.0f))
                setBaseColorTextureParameter(albedoParam)
                setNormalTextureParameter(normalParam)
                setRoughnessTextureParameter(roughParam)
                setAmbientOcclusionTextureParameter(aoParam)
                setAmbientOcclusion(1.0f)
                setCullingMode(MaterialCullingMode.BACK)

                when (preset) {
                    GalleryMaterialPreset.PLASTER -> {
                        setRoughness(0.56f)
                        setMetallic(0.02f)
                        setNormalScale(0.60f)
                        setEmissiveColor(Color4(0.022f, 0.024f, 0.032f, 1.0f))
                    }
                    GalleryMaterialPreset.GILDED_BRONZE -> {
                        setRoughness(0.30f)
                        setMetallic(0.68f)
                        setNormalScale(0.55f)
                        setEmissiveColor(Color4(0.068f, 0.048f, 0.015f, 1.0f))
                    }
                    GalleryMaterialPreset.CELADON_JADE -> {
                        setRoughness(0.22f)
                        setMetallic(0.06f)
                        setNormalScale(0.36f)
                        setEmissiveColor(Color4(0.058f, 0.145f, 0.132f, 1.0f))
                        setEmissiveTextureParameter(albedoParam)
                    }
                    GalleryMaterialPreset.OBSIDIAN -> {
                        setRoughness(0.11f)
                        setMetallic(0.48f)
                        setNormalScale(0.42f)
                        setEmissiveColor(Color4(0.020f, 0.026f, 0.042f, 1.0f))
                    }
                }
            }
        )
    }

    private fun buildBeamMaterial(rgbHex: Int, baseOpacity: Float): UnlitMaterial {
        val beamTex = createTexture(generateLightBeamBitmap(rgbHex), srgb = true, mipmaps = false)
        return track(
            UnlitMaterial.create(BlendingMode.ADD).apply {
                setBaseColor(Color4(1.0f, 1.0f, 1.0f, 1.0f))
                setBaseColorTextureParameter(MaterialTextureParameter(beamTex, clampLinearSampler, 0))
                setOpacity(baseOpacity)
                setDepthWrite(false)
                setDepthTest(true)
                setCullingMode(MaterialCullingMode.NONE)
                setApplyToneMapping(false)
            }
        )
    }

    private fun generateMaterialMaps(preset: GalleryMaterialPreset): Triple<Bitmap, FloatArray, Bitmap> {
        val n = texSize
        val albedoPixels = IntArray(n * n)
        val roughPixels = IntArray(n * n)
        val heightField = FloatArray(n * n)

        // Precompute periodic Voronoi seeds for Celadon ice-crackle glaze (16 cells, toroidal wrap)
        val cellCount = 16
        val seedX = FloatArray(cellCount)
        val seedY = FloatArray(cellCount)
        var rng = 0x1A2B3C4D
        for (i in 0 until cellCount) {
            rng = rng * 1664525 + 1013904223
            seedX[i] = ((rng ushr 8) and 0xFFFF) / 65536f
            rng = rng * 1664525 + 1013904223
            seedY[i] = ((rng ushr 8) and 0xFFFF) / 65536f
        }

        for (y in 0 until n) {
            val v = y.toFloat() / n
            for (x in 0 until n) {
                val u = x.toFloat() / n
                val idx = y * n + x
                val fbmLo = periodicFbm(u, v, freq = 4, seed = 17)
                val fbmMid = periodicFbm(u, v, freq = 10, seed = 53)
                val fbmHi = periodicFbm(u, v, freq = 24, seed = 109)

                var r: Float
                var g: Float
                var b: Float
                var rough: Float
                var h: Float

                when (preset) {
                    GalleryMaterialPreset.PLASTER -> {
                        // Warm Carrara alabaster gypsum with subtle travertine veining & fine pores
                        val vein = abs(sin((u * 2f + v * 1f + fbmLo * 0.45f) * PI.toFloat()))
                        val pore = if (fbmHi < 0.24f) (0.24f - fbmHi) * 2.2f else 0f
                        val tone = (0.94f + (fbmLo - 0.5f) * 0.07f + (fbmMid - 0.5f) * 0.05f - vein * 0.035f - pore * 0.12f)
                            .coerceIn(0.80f, 1.0f)
                        r = 252f * tone
                        g = 246f * tone
                        b = 234f * tone
                        rough = (0.72f + (fbmHi - 0.5f) * 0.18f + pore * 0.22f).coerceIn(0.58f, 0.92f)
                        h = 0.55f + (fbmMid - 0.5f) * 0.26f + (fbmHi - 0.5f) * 0.14f - pore * 0.35f
                    }
                    GalleryMaterialPreset.GILDED_BRONZE -> {
                        // Anisotropic horizontal brushed museum bronze with warm champagne highlight & antique patina
                        val streak = periodicFbm(u * 0.5f, v * 4f, freq = 8, seed = 211)
                        val fineBrush = periodicFbm(u, v * 6f, freq = 16, seed = 313)
                        val patina = ((0.38f - fbmLo) * 1.6f).coerceIn(0f, 1f)
                        val sheen = (0.86f + (streak - 0.5f) * 0.22f + (fineBrush - 0.5f) * 0.12f).coerceIn(0.68f, 1.04f)
                        r = (232f * sheen * (1f - patina * 0.24f) + 128f * patina * 0.24f).coerceIn(0f, 255f)
                        g = (191f * sheen * (1f - patina * 0.28f) + 96f * patina * 0.28f).coerceIn(0f, 255f)
                        b = (112f * sheen * (1f - patina * 0.26f) + 52f * patina * 0.26f).coerceIn(0f, 255f)
                        rough = (0.24f + (1f - streak) * 0.16f + patina * 0.18f).coerceIn(0.16f, 0.52f)
                        h = 0.5f + (fineBrush - 0.5f) * 0.32f + (streak - 0.5f) * 0.20f
                    }
                    GalleryMaterialPreset.CELADON_JADE -> {
                        // Song-dynasty Longquan / Ge-ware celadon with translucent clouding + gold-iron crackle
                        var d1 = 9f
                        var d2 = 9f
                        for (c in 0 until cellCount) {
                            var dx = abs(u - seedX[c])
                            var dy = abs(v - seedY[c])
                            if (dx > 0.5f) dx = 1f - dx
                            if (dy > 0.5f) dy = 1f - dy
                            val d = sqrt(dx * dx + dy * dy)
                            if (d < d1) {
                                d2 = d1; d1 = d
                            } else if (d < d2) {
                                d2 = d
                            }
                        }
                        val edgeDist = d2 - d1
                        val crackle = (1f - (edgeDist / 0.015f).coerceIn(0f, 1f))
                        val cloud = 0.86f + (fbmLo - 0.5f) * 0.20f + (fbmMid - 0.5f) * 0.08f
                        r = (128f * cloud * (1f - crackle * 0.28f) + 178f * crackle * 0.28f).coerceIn(0f, 255f)
                        g = (204f * cloud * (1f - crackle * 0.38f) + 150f * crackle * 0.38f).coerceIn(0f, 255f)
                        b = (194f * cloud * (1f - crackle * 0.45f) + 112f * crackle * 0.45f).coerceIn(0f, 255f)
                        rough = (0.18f + (fbmMid - 0.5f) * 0.08f + crackle * 0.24f).coerceIn(0.14f, 0.44f)
                        h = 0.55f + (fbmLo - 0.5f) * 0.14f - crackle * 0.32f
                    }
                    GalleryMaterialPreset.OBSIDIAN -> {
                        // Polished volcanic ink-slate with subtle conchoidal sheen & champagne mineral flecks
                        val ripple = sin((u * 3f + v * 2f + fbmLo * 0.7f) * 2f * PI.toFloat()) * 0.5f + 0.5f
                        val fleck = if (fbmHi > 0.79f) ((fbmHi - 0.79f) / 0.21f).coerceIn(0f, 1f) else 0f
                        val baseTone = 0.85f + ripple * 0.22f + (fbmMid - 0.5f) * 0.14f
                        r = (40f * baseTone + fleck * 155f).coerceIn(0f, 255f)
                        g = (46f * baseTone + fleck * 126f).coerceIn(0f, 255f)
                        b = (60f * baseTone + fleck * 76f).coerceIn(0f, 255f)
                        rough = (0.12f + (1f - ripple) * 0.09f + fleck * 0.15f).coerceIn(0.09f, 0.34f)
                        h = 0.5f + ripple * 0.18f + (fbmMid - 0.5f) * 0.14f + fleck * 0.12f
                    }
                }

                albedoPixels[idx] = Color.rgb(r.toInt(), g.toInt(), b.toInt())
                val rv = (rough * 255f).toInt().coerceIn(0, 255)
                roughPixels[idx] = Color.rgb(rv, rv, rv)
                heightField[idx] = h
            }
        }

        val albedoBmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).apply {
            setPixels(albedoPixels, 0, n, 0, 0, n, n)
        }
        val roughBmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).apply {
            setPixels(roughPixels, 0, n, 0, 0, n, n)
        }
        return Triple(albedoBmp, heightField, roughBmp)
    }

    private fun generatePlinthMarbleBitmap(): Bitmap {
        val n = texSize
        val pixels = IntArray(n * n)
        for (y in 0 until n) {
            val v = y.toFloat() / n
            for (x in 0 until n) {
                val u = x.toFloat() / n
                val fbm = periodicFbm(u, v, freq = 4, seed = 701)
                val fbm2 = periodicFbm(u, v, freq = 10, seed = 733)
                val wave = abs(sin((u * 2f + v * 3f + fbm * 1.15f) * PI.toFloat()))
                val goldVein = ((0.065f - wave) / 0.065f).coerceIn(0f, 1f)
                val base = 24f + (fbm2 - 0.5f) * 10f
                val r = (base + goldVein * 142f).toInt().coerceIn(0, 255)
                val g = (base * 0.96f + goldVein * 112f).toInt().coerceIn(0, 255)
                val b = (base * 1.14f + goldVein * 62f).toInt().coerceIn(0, 255)
                pixels[y * n + x] = Color.rgb(r, g, b)
            }
        }
        return Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, n, 0, 0, n, n)
        }
    }

    private fun generateAoLutBitmap(): Bitmap {
        val w = 64
        val h = 4
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val vFactor = 0.90f + (y.toFloat() / (h - 1)) * 0.10f
            for (x in 0 until w) {
                val u = x.toFloat() / (w - 1)
                val lum = ((0.22f + u * 0.78f) * vFactor * 255f).toInt().coerceIn(0, 255)
                pixels[y * w + x] = Color.rgb(lum, lum, lum)
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun generateLightBeamBitmap(rgbHex: Int): Bitmap {
        val w = 128
        val h = 128
        val pixels = IntArray(w * h)
        val r = (rgbHex ushr 16) and 0xFF
        val g = (rgbHex ushr 8) and 0xFF
        val b = rgbHex and 0xFF
        for (y in 0 until h) {
            // v=0 at bottom of Bitmap (near spotlight lens), v=1 at top (wall end)
            val along = 1f - y.toFloat() / (h - 1)
            val axialFade = (1f - along).let { it * it } * 0.72f + 0.22f * (1f - along)
            val lensSoftIn = (along / 0.06f).coerceIn(0f, 1f)
            for (x in 0 until w) {
                val u = x.toFloat() / (w - 1)
                val radialWave = 0.82f + 0.18f * sin(u * 6f * PI.toFloat())
                val a = (axialFade * lensSoftIn * radialWave * 0.62f * 255f).toInt().coerceIn(0, 255)
                pixels[y * w + x] = Color.argb(a, r, g, b)
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun heightFieldToNormalBitmap(heights: FloatArray, n: Int, strength: Float): Bitmap {
        val pixels = IntArray(n * n)
        for (y in 0 until n) {
            val ym = (y - 1 + n) % n
            val yp = (y + 1) % n
            for (x in 0 until n) {
                val xm = (x - 1 + n) % n
                val xp = (x + 1) % n
                val dx = (heights[y * n + xp] - heights[y * n + xm]) * strength
                val dy = (heights[yp * n + x] - heights[ym * n + x]) * strength
                val invLen = 1f / sqrt(dx * dx + dy * dy + 1f)
                val nx = ((-dx * invLen) * 0.5f + 0.5f) * 255f
                val ny = ((-dy * invLen) * 0.5f + 0.5f) * 255f
                val nz = ((invLen) * 0.5f + 0.5f) * 255f
                pixels[y * n + x] = Color.rgb(
                    nx.toInt().coerceIn(0, 255),
                    ny.toInt().coerceIn(0, 255),
                    nz.toInt().coerceIn(0, 255)
                )
            }
        }
        return Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, n, 0, 0, n, n)
        }
    }

    private fun periodicFbm(u: Float, v: Float, freq: Int, seed: Int): Float {
        var total = 0f
        var amp = 0.55f
        var f = freq
        var norm = 0f
        repeat(3) { oct ->
            total += periodicValueNoise(u, v, f, seed + oct * 97) * amp
            norm += amp
            amp *= 0.5f
            f *= 2
        }
        return total / norm
    }

    private fun periodicValueNoise(u: Float, v: Float, period: Int, seed: Int): Float {
        val x = u * period
        val y = v * period
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)

        val ix0 = ((x0 % period) + period) % period
        val iy0 = ((y0 % period) + period) % period
        val ix1 = (ix0 + 1) % period
        val iy1 = (iy0 + 1) % period

        val v00 = hash01(ix0, iy0, seed)
        val v10 = hash01(ix1, iy0, seed)
        val v01 = hash01(ix0, iy1, seed)
        val v11 = hash01(ix1, iy1, seed)
        val top = v00 + (v10 - v00) * sx
        val bot = v01 + (v11 - v01) * sx
        return top + (bot - top) * sy
    }

    private fun hash01(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFF) / 32767f
    }
}
