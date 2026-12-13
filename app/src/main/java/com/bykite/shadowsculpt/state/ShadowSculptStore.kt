package com.bykite.shadowsculpt.state

import android.content.Context
import android.util.Log
import com.bykite.shadowsculpt.shadowcore.BridgePolicy
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.CuratedLevel
import com.bykite.shadowsculpt.shadowcore.LiveAlignmentStatus
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.shadowcore.Rotation3
import com.bykite.shadowsculpt.shadowcore.RowCompatibility
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprint
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprintCodec
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.shadowcore.SoftShadowProjector
import com.bykite.shadowsculpt.shadowcore.SolvedSculpture
import com.bykite.shadowsculpt.shadowcore.StlExporter
import com.bykite.shadowsculpt.shadowcore.VisualHullSolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val TAG_SHADOW = "ShadowSculpt"

enum class AppMode(val labelZh: String) {
    PUZZLE("寻影解谜"),
    WORKSHOP("造物工坊")
}

enum class GalleryMaterialPreset(
    val labelZh: String,
    val subtitleZh: String,
    val baseRgbHex: Int,
    val roughness: Float,
    val metallic: Float
) {
    PLASTER("白石膏", "美术馆哑光石膏", 0xF2EDE4, 0.78f, 0.02f),
    GILDED_BRONZE("鎏金铜", "拉丝香槟古铜", 0xD9AD5B, 0.28f, 0.88f),
    CELADON_JADE("青瓷玉", "宋韵温润青瓷", 0x86C7BC, 0.24f, 0.12f),
    OBSIDIAN("黑曜石", "抛光玄墨石材", 0x262A34, 0.18f, 0.45f)
}

enum class WorkshopFaceTab(val labelZh: String) {
    FACE_B("B 面 · 青瓷"),
    FACE_C("C 面 · 月银地幕")
}

data class ShadowSculptUiState(
    val mode: AppMode = AppMode.PUZZLE,
    val currentLevelIndex: Int = 0,
    val unlockedLevelIds: Set<String> = emptySet(),
    val faceA: SilhouetteGrid,
    val faceB: SilhouetteGrid,
    val faceC: SilhouetteGrid?,
    val triAxisEnabled: Boolean = false,
    val carvingMode: CarvingMode = CarvingMode.SCULPTED,
    val materialPreset: GalleryMaterialPreset = GalleryMaterialPreset.PLASTER,
    val solved: SolvedSculpture,
    val sculptureRevision: Long = 1L,
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val sculptureScale: Float = 1.0f,
    val alignment: LiveAlignmentStatus,
    val lightAEnabled: Boolean = true,
    val lightBEnabled: Boolean = true,
    val lightCEnabled: Boolean = false,
    val autoTurntable: Boolean = false,
    val morphTargetYawDeg: Float? = null,
    val showTargetHints: Boolean = true,
    val workshopEraseMode: Boolean = false,
    val workshopBrushRadius: Int = 1,
    val rightFaceTab: WorkshopFaceTab = WorkshopFaceTab.FACE_B,
    val lastExportMessage: String? = null,
    val lastExportFilePath: String? = null
) {
    val currentLevel: CuratedLevel
        get() = PresetCatalog.levels[currentLevelIndex.coerceIn(0, PresetCatalog.levels.lastIndex)]

    val rotation: Rotation3
        get() = Rotation3.fromYawPitchRollDeg(yawDeg, pitchDeg, rollDeg)
}

/**
 * Shared reactive state store bridging all three spatial windows:
 * - Center Volumetric Stage (`shadow_stage`)
 * - Left Planar Canvas / Puzzle Deck (`shadow_left_panel`)
 * - Right Planar Workshop / Inspector Deck (`shadow_right_panel`)
 */
object ShadowSculptStore {

    private val _state: MutableStateFlow<ShadowSculptUiState> = MutableStateFlow(createInitialState())
    val state: StateFlow<ShadowSculptUiState> = _state.asStateFlow()

    private fun createInitialState(): ShadowSculptUiState {
        val hero = PresetCatalog.levels.first()
        val bp = hero.blueprint
        val solved = VisualHullSolver.solve(
            faceA = bp.faceA,
            faceB = bp.faceB,
            faceC = bp.faceC,
            carvingMode = bp.carvingMode,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT
        )
        // Start hero exhibit aligned at 0 deg so opening frame showcases Bird + Fish immediately
        val alignment = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
        Log.e(
            TAG_SHADOW,
            "InitStore level=${bp.id} vox=${solved.metrics.voxelCount} tris=${solved.metrics.greedyTriangleCount} " +
                "red=${"%.1f".format(Locale.US, solved.metrics.meshReductionRatio * 100f)}% " +
                "solveMs=${"%.2f".format(Locale.US, solved.metrics.solveTimeMs + solved.metrics.meshTimeMs)}"
        )
        return ShadowSculptUiState(
            mode = AppMode.PUZZLE,
            currentLevelIndex = 0,
            unlockedLevelIds = setOf(bp.id),
            faceA = bp.faceA,
            faceB = bp.faceB,
            faceC = bp.faceC,
            triAxisEnabled = bp.isTriAxis,
            carvingMode = bp.carvingMode,
            materialPreset = GalleryMaterialPreset.PLASTER,
            solved = solved,
            sculptureRevision = 1L,
            yawDeg = 0f,
            pitchDeg = 0f,
            rollDeg = 0f,
            alignment = alignment,
            lightAEnabled = true,
            lightBEnabled = true,
            lightCEnabled = bp.isTriAxis
        )
    }

    fun setMode(mode: AppMode) {
        _state.update { cur ->
            if (cur.mode == mode) return@update cur
            Log.e(TAG_SHADOW, "Action setMode=$mode")
            cur.copy(
                mode = mode,
                autoTurntable = false,
                morphTargetYawDeg = null
            )
        }
    }

    fun selectLevel(index: Int, startScrambled: Boolean = false) {
        val safeIdx = index.coerceIn(0, PresetCatalog.levels.lastIndex)
        val level = PresetCatalog.levels[safeIdx]
        val bp = level.blueprint
        val solved = VisualHullSolver.solve(
            faceA = bp.faceA,
            faceB = bp.faceB,
            faceC = bp.faceC,
            carvingMode = bp.carvingMode,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT
        )
        val yaw = if (startScrambled) bp.scrambleYawDeg else 0f
        val pitch = if (startScrambled) bp.scramblePitchDeg else 0f
        val roll = if (startScrambled) bp.scrambleRollDeg else 0f
        val rot = Rotation3.fromYawPitchRollDeg(yaw, pitch, roll)
        val align = SoftShadowProjector.evaluateLiveAlignment(solved, rot)

        _state.update { cur ->
            val unlocked = if (align.isLocked) cur.unlockedLevelIds + bp.id else cur.unlockedLevelIds
            Log.e(
                TAG_SHADOW,
                "Action selectLevel idx=$safeIdx id=${bp.id} scrambled=$startScrambled " +
                    "vox=${solved.metrics.voxelCount} tris=${solved.metrics.greedyTriangleCount} " +
                    "match=${(align.combinedScore * 100).toInt()}%"
            )
            cur.copy(
                currentLevelIndex = safeIdx,
                unlockedLevelIds = unlocked,
                faceA = bp.faceA,
                faceB = bp.faceB,
                faceC = bp.faceC,
                triAxisEnabled = bp.isTriAxis,
                carvingMode = bp.carvingMode,
                solved = solved,
                sculptureRevision = cur.sculptureRevision + 1L,
                yawDeg = yaw,
                pitchDeg = pitch,
                rollDeg = roll,
                alignment = align,
                lightAEnabled = true,
                lightBEnabled = true,
                lightCEnabled = bp.isTriAxis,
                autoTurntable = false,
                morphTargetYawDeg = null,
                rightFaceTab = if (bp.isTriAxis) cur.rightFaceTab else WorkshopFaceTab.FACE_B,
                lastExportMessage = null
            )
        }
    }

    fun scrambleCurrentLevel() {
        _state.update { cur ->
            val bp = cur.currentLevel.blueprint
            val rot = Rotation3.fromYawPitchRollDeg(bp.scrambleYawDeg, bp.scramblePitchDeg, bp.scrambleRollDeg)
            val align = SoftShadowProjector.evaluateLiveAlignment(cur.solved, rot)
            Log.e(
                TAG_SHADOW,
                "Action scramble level=${bp.id} yaw=${bp.scrambleYawDeg} pitch=${bp.scramblePitchDeg} " +
                    "match=${(align.combinedScore * 100).toInt()}%"
            )
            cur.copy(
                mode = AppMode.PUZZLE,
                yawDeg = bp.scrambleYawDeg,
                pitchDeg = bp.scramblePitchDeg,
                rollDeg = bp.scrambleRollDeg,
                alignment = align,
                autoTurntable = false,
                morphTargetYawDeg = null
            )
        }
    }

    fun alignToIdentity() {
        setAngles(0f, 0f, 0f, stopAnimations = true)
    }

    fun triggerMagicMorph90() {
        _state.update { cur ->
            val targetYaw = if (kotlin.math.abs(normalizeAngle(cur.yawDeg) - 90f) < 15f) 0f else 90f
            Log.e(TAG_SHADOW, "Action magicMorph90 fromYaw=${cur.yawDeg} toYaw=$targetYaw")
            cur.copy(
                autoTurntable = false,
                pitchDeg = 0f,
                rollDeg = 0f,
                morphTargetYawDeg = targetYaw
            )
        }
    }

    fun toggleAutoTurntable() {
        _state.update { cur ->
            val next = !cur.autoTurntable
            Log.e(TAG_SHADOW, "Action autoTurntable=$next")
            cur.copy(autoTurntable = next, morphTargetYawDeg = null)
        }
    }

    fun rotateByDelta(deltaYawDeg: Float, deltaPitchDeg: Float, deltaRollDeg: Float = 0f) {
        _state.update { cur ->
            val newYaw = normalizeAngle(cur.yawDeg + deltaYawDeg)
            val newPitch = (cur.pitchDeg + deltaPitchDeg).coerceIn(-89f, 89f)
            val newRoll = normalizeAngle(cur.rollDeg + deltaRollDeg)
            applyAnglesToState(cur, newYaw, newPitch, newRoll, stopAnimations = true)
        }
    }

    fun setAngles(yawDeg: Float, pitchDeg: Float, rollDeg: Float, stopAnimations: Boolean = true) {
        _state.update { cur ->
            applyAnglesToState(
                cur,
                normalizeAngle(yawDeg),
                pitchDeg.coerceIn(-89f, 89f),
                normalizeAngle(rollDeg),
                stopAnimations
            )
        }
    }

    fun stepAnimationFrame(dtSec: Float) {
        _state.update { cur ->
            val morphTarget = cur.morphTargetYawDeg
            if (morphTarget != null) {
                val diff = shortestAngleDelta(cur.yawDeg, morphTarget)
                val step = (diff * (dtSec * 6.5f).coerceIn(0.08f, 0.45f))
                if (kotlin.math.abs(diff) < 0.7f) {
                    applyAnglesToState(cur, morphTarget, 0f, 0f, stopAnimations = false)
                        .copy(morphTargetYawDeg = null)
                } else {
                    applyAnglesToState(cur, normalizeAngle(cur.yawDeg + step), cur.pitchDeg * 0.85f, cur.rollDeg * 0.85f, stopAnimations = false)
                }
            } else if (cur.autoTurntable) {
                val nextYaw = normalizeAngle(cur.yawDeg + dtSec * 28f)
                applyAnglesToState(cur, nextYaw, cur.pitchDeg, cur.rollDeg, stopAnimations = false)
            } else {
                cur
            }
        }
    }

    fun adjustScale(scaleFactor: Float) {
        _state.update { cur ->
            val next = (cur.sculptureScale * scaleFactor).coerceIn(0.65f, 1.45f)
            cur.copy(sculptureScale = next)
        }
    }

    fun setMaterial(preset: GalleryMaterialPreset) {
        _state.update { cur ->
            Log.e(TAG_SHADOW, "Action setMaterial=${preset.name}")
            cur.copy(materialPreset = preset)
        }
    }

    fun setCarvingMode(mode: CarvingMode) {
        _state.update { cur ->
            if (cur.carvingMode == mode) return@update cur
            rebuildSculpture(cur.copy(carvingMode = mode), reason = "carvingMode=$mode")
        }
    }

    fun setLights(a: Boolean? = null, b: Boolean? = null, c: Boolean? = null) {
        _state.update { cur ->
            val nextA = a ?: cur.lightAEnabled
            val nextB = b ?: cur.lightBEnabled
            val nextC = c ?: cur.lightCEnabled
            Log.e(TAG_SHADOW, "Action setLights A=$nextA B=$nextB C=$nextC")
            cur.copy(lightAEnabled = nextA, lightBEnabled = nextB, lightCEnabled = nextC)
        }
    }

    fun toggleTargetHints() {
        _state.update { cur -> cur.copy(showTargetHints = !cur.showTargetHints) }
    }

    fun setWorkshopTool(eraseMode: Boolean? = null, brushRadius: Int? = null) {
        _state.update { cur ->
            cur.copy(
                workshopEraseMode = eraseMode ?: cur.workshopEraseMode,
                workshopBrushRadius = (brushRadius ?: cur.workshopBrushRadius).coerceIn(0, 2)
            )
        }
    }

    fun setRightFaceTab(tab: WorkshopFaceTab) {
        _state.update { cur -> cur.copy(rightFaceTab = tab) }
    }

    fun toggleTriAxisWorkshop(enabled: Boolean) {
        _state.update { cur ->
            val nextC = if (enabled) {
                cur.faceC ?: PresetCatalog.byId("geb_trinity").blueprint.faceC
            } else null
            val next = cur.copy(
                triAxisEnabled = enabled,
                faceC = nextC,
                lightCEnabled = enabled,
                rightFaceTab = if (enabled) cur.rightFaceTab else WorkshopFaceTab.FACE_B
            )
            rebuildSculpture(next, reason = "triAxis=$enabled")
        }
    }

    fun paintCell(face: Char, col: Int, rowTopDown: Int) {
        _state.update { cur ->
            val filled = !cur.workshopEraseMode
            val radius = cur.workshopBrushRadius
            val updated = when (face) {
                'A' -> cur.copy(faceA = cur.faceA.withBrush(col, rowTopDown, radius, filled))
                'B' -> cur.copy(faceB = cur.faceB.withBrush(col, rowTopDown, radius, filled))
                'C' -> {
                    val baseC = cur.faceC ?: SilhouetteGrid.empty(24)
                    cur.copy(
                        triAxisEnabled = true,
                        lightCEnabled = true,
                        faceC = baseC.withBrush(col, rowTopDown, radius, filled)
                    )
                }
                else -> cur
            }
            rebuildSculpture(updated, reason = "paint($face,$col,$rowTopDown)")
        }
    }

    fun applyStamp(face: Char, grid: SilhouetteGrid, label: String) {
        _state.update { cur ->
            val updated = when (face) {
                'A' -> cur.copy(faceA = grid)
                'B' -> cur.copy(faceB = grid)
                'C' -> cur.copy(triAxisEnabled = true, lightCEnabled = true, faceC = grid)
                else -> cur
            }
            rebuildSculpture(updated, reason = "stamp($face,$label)")
        }
    }

    fun flipFaceHorizontal(face: Char) {
        _state.update { cur ->
            val updated = when (face) {
                'A' -> cur.copy(faceA = cur.faceA.flippedHorizontal())
                'B' -> cur.copy(faceB = cur.faceB.flippedHorizontal())
                'C' -> cur.copy(faceC = cur.faceC?.flippedHorizontal())
                else -> cur
            }
            rebuildSculpture(updated, reason = "flip($face)")
        }
    }

    fun clearFace(face: Char) {
        _state.update { cur ->
            val empty = SilhouetteGrid.empty(24)
            val updated = when (face) {
                'A' -> cur.copy(faceA = empty)
                'B' -> cur.copy(faceB = empty)
                'C' -> cur.copy(faceC = empty)
                else -> cur
            }
            rebuildSculpture(updated, reason = "clear($face)")
        }
    }

    fun autoAlignWorkshopEnvelopes() {
        _state.update { cur ->
            val aligned = RowCompatibility.autoAlignEnvelopes(cur.faceA, cur.faceB, cur.faceC)
            val updated = cur.copy(
                faceA = aligned.faceA,
                faceB = aligned.faceB,
                faceC = aligned.faceC
            )
            rebuildSculpture(updated, reason = "autoAlignEnvelopes")
        }
    }

    fun exportBinaryStl(context: Context): String {
        val cur = _state.value
        val dir = File(context.getExternalFilesDir("exports") ?: context.filesDir, "stl").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseId = if (cur.mode == AppMode.PUZZLE) cur.currentLevel.blueprint.id else "workshop_custom"
        val file = File(dir, "shadowsculpt_${baseId}_$stamp.stl")

        val bytes = StlExporter.toBinaryStl(
            mesh = cur.solved.mesh,
            physicalSizeMm = 80f,
            headerLabel = "ShadowSculpt | $baseId | 80mm"
        )
        val validation = StlExporter.validateBinaryStl(bytes)
        file.writeBytes(bytes)

        val msg = if (validation.isValid) {
            "已导出 STL (${validation.triangleCount}△ · ${bytes.size / 1024} KB)"
        } else {
            "导出校验异常: ${validation.reason}"
        }
        Log.e(
            TAG_SHADOW,
            "ExportSTL valid=${validation.isValid} tris=${validation.triangleCount} bytes=${bytes.size} path=${file.absolutePath}"
        )
        _state.update { it.copy(lastExportMessage = msg, lastExportFilePath = file.absolutePath) }
        return msg
    }

    fun exportBlueprintJson(context: Context): String {
        val cur = _state.value
        val dir = File(context.getExternalFilesDir("exports") ?: context.filesDir, "blueprints").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseId = if (cur.mode == AppMode.PUZZLE) cur.currentLevel.blueprint.id else "workshop_custom"
        val file = File(dir, "${baseId}_$stamp.shadow.json")

        val blueprint = ShadowBlueprint(
            id = baseId,
            title = if (cur.mode == AppMode.PUZZLE) cur.currentLevel.blueprint.title else "自定义视错觉雕塑",
            subtitle = "由 ShadowSculpt 造物工坊导出",
            gridSize = cur.faceA.size,
            carvingMode = cur.carvingMode,
            faceA = cur.faceA,
            faceB = cur.faceB,
            faceC = if (cur.triAxisEnabled) cur.faceC else null
        )
        val json = ShadowBlueprintCodec.encode(blueprint)
        file.writeText(json, Charsets.UTF_8)

        // Immediate round-trip sanity check
        val decoded = ShadowBlueprintCodec.decode(file.readText(Charsets.UTF_8))
        val ok = decoded.faceA == blueprint.faceA && decoded.faceB == blueprint.faceB
        val msg = "已导出蓝图 ${file.name} (${json.length} B · 校验${if (ok) "通过" else "异常"})"
        Log.e(TAG_SHADOW, "ExportJSON ok=$ok bytes=${json.length} path=${file.absolutePath}")
        _state.update { it.copy(lastExportMessage = msg, lastExportFilePath = file.absolutePath) }
        return msg
    }

    private fun rebuildSculpture(cur: ShadowSculptUiState, reason: String): ShadowSculptUiState {
        val solved = VisualHullSolver.solve(
            faceA = cur.faceA,
            faceB = cur.faceB,
            faceC = if (cur.triAxisEnabled) cur.faceC else null,
            carvingMode = cur.carvingMode,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT
        )
        val rot = Rotation3.fromYawPitchRollDeg(cur.yawDeg, cur.pitchDeg, cur.rollDeg)
        val align = SoftShadowProjector.evaluateLiveAlignment(solved, rot)
        Log.e(
            TAG_SHADOW,
            "Rebuild reason=$reason vox=${solved.metrics.voxelCount} comp=${solved.metrics.componentCount} " +
                "tris=${solved.metrics.greedyTriangleCount} red=${"%.1f".format(Locale.US, solved.metrics.meshReductionRatio * 100f)}% " +
                "ms=${"%.2f".format(Locale.US, solved.metrics.solveTimeMs + solved.metrics.meshTimeMs)}"
        )
        return cur.copy(
            solved = solved,
            sculptureRevision = cur.sculptureRevision + 1L,
            alignment = align
        )
    }

    private fun applyAnglesToState(
        cur: ShadowSculptUiState,
        yawDeg: Float,
        pitchDeg: Float,
        rollDeg: Float,
        stopAnimations: Boolean
    ): ShadowSculptUiState {
        val rot = Rotation3.fromYawPitchRollDeg(yawDeg, pitchDeg, rollDeg)
        val align = SoftShadowProjector.evaluateLiveAlignment(cur.solved, rot)
        val levelId = cur.currentLevel.blueprint.id
        val unlocked = if (cur.mode == AppMode.PUZZLE && align.isLocked && levelId !in cur.unlockedLevelIds) {
            Log.e(TAG_SHADOW, "LevelUnlocked id=$levelId score=${(align.combinedScore * 100).toInt()}%")
            cur.unlockedLevelIds + levelId
        } else {
            cur.unlockedLevelIds
        }
        return cur.copy(
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            rollDeg = rollDeg,
            alignment = align,
            unlockedLevelIds = unlocked,
            autoTurntable = if (stopAnimations) false else cur.autoTurntable,
            morphTargetYawDeg = if (stopAnimations) null else cur.morphTargetYawDeg
        )
    }

    private fun normalizeAngle(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a <= -180f) a += 360f
        return a
    }

    private fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
        var d = (toDeg - fromDeg) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}
