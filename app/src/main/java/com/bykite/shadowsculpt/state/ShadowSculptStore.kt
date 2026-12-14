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
import kotlin.math.abs
import kotlin.math.sqrt

const val TAG_SHADOW = "ShadowSculpt"
private const val MAX_UNDO_DEPTH = 24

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

data class WorkshopSnapshot(
    val faceA: SilhouetteGrid,
    val faceB: SilhouetteGrid,
    val faceC: SilhouetteGrid?,
    val triAxisEnabled: Boolean
)

data class ShadowSculptUiState(
    val mode: AppMode = AppMode.PUZZLE,
    val currentLevelIndex: Int = 0,
    val unlockedLevelIds: Set<String> = emptySet(),
    val puzzleChallengeMode: Boolean = false,
    val justUnlockedLevelTitle: String? = null,
    val faceA: SilhouetteGrid,
    val faceB: SilhouetteGrid,
    val faceC: SilhouetteGrid?,
    val triAxisEnabled: Boolean = false,
    val workshopDirty: Boolean = false,
    val workshopDraft: WorkshopSnapshot? = null,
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
    val undoHistory: List<WorkshopSnapshot> = emptyList(),
    val redoHistory: List<WorkshopSnapshot> = emptyList(),
    val lastExportMessage: String? = null,
    val lastExportFilePath: String? = null
) {
    val currentLevel: CuratedLevel
        get() = PresetCatalog.levels[currentLevelIndex.coerceIn(0, PresetCatalog.levels.lastIndex)]

    val rotation: Rotation3
        get() = Rotation3.fromYawPitchRollDeg(yawDeg, pitchDeg, rollDeg)

    val canUndo: Boolean
        get() = undoHistory.isNotEmpty()

    val canRedo: Boolean
        get() = redoHistory.isNotEmpty()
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

    @Volatile
    private var storage: ShadowSculptStorage? = null

    @Volatile
    private var strokeActive: Boolean = false

    @Volatile
    private var strokeCheckpointPushed: Boolean = false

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
        safeLog(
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

    /**
     * Attaches persistent storage and restores previously saved gallery progress / custom workshop blueprint.
     * On fresh launch (empty storage), preserves the default Hero Exhibit opening state.
     */
    fun attachStorage(newStorage: ShadowSculptStorage, restoreIfPresent: Boolean = true) {
        storage = newStorage
        if (!restoreIfPresent) return
        val restored = ShadowSculptPersistenceCodec.load(newStorage) ?: return

        val safeIdx = restored.currentLevelIndex.coerceIn(0, PresetCatalog.levels.lastIndex)
        val level = PresetCatalog.levels[safeIdx]
        val levelBp = level.blueprint

        val restoredDraft = restored.customWorkshopBlueprint?.let { bp ->
            WorkshopSnapshot(bp.faceA, bp.faceB, bp.faceC, bp.isTriAxis)
        }
        val useCustom = restored.mode == AppMode.WORKSHOP && restoredDraft != null
        val faceA = if (useCustom) restoredDraft!!.faceA else levelBp.faceA
        val faceB = if (useCustom) restoredDraft!!.faceB else levelBp.faceB
        val faceC = if (useCustom) restoredDraft!!.faceC else levelBp.faceC
        val triAxis = faceC != null
        val carving = restored.carvingMode

        val solved = VisualHullSolver.solve(
            faceA = faceA,
            faceB = faceB,
            faceC = faceC,
            carvingMode = carving,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT
        )
        val alignment = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
        val unlocked = restored.unlockedLevelIds + PresetCatalog.levels.first().blueprint.id

        _state.update { cur ->
            cur.copy(
                mode = restored.mode,
                currentLevelIndex = safeIdx,
                unlockedLevelIds = unlocked,
                puzzleChallengeMode = restored.puzzleChallengeMode,
                justUnlockedLevelTitle = null,
                faceA = faceA,
                faceB = faceB,
                faceC = faceC,
                triAxisEnabled = triAxis,
                workshopDirty = restoredDraft != null,
                workshopDraft = restoredDraft,
                carvingMode = carving,
                materialPreset = restored.materialPreset,
                solved = solved,
                sculptureRevision = cur.sculptureRevision + 1L,
                yawDeg = 0f,
                pitchDeg = 0f,
                rollDeg = 0f,
                alignment = alignment,
                lightAEnabled = true,
                lightBEnabled = true,
                lightCEnabled = triAxis,
                autoTurntable = false,
                morphTargetYawDeg = null,
                undoHistory = emptyList(),
                redoHistory = emptyList()
            )
        }
        safeLog(
            "RestoredStore mode=${restored.mode} level=${levelBp.id} unlocked=${unlocked.size} " +
                "mat=${restored.materialPreset.name} carve=${carving.name} customWorkshop=$useCustom"
        )
    }

    fun resetAllProgress() {
        storage?.clear()
        strokeActive = false
        strokeCheckpointPushed = false
        val fresh = createInitialState().copy(sculptureRevision = _state.value.sculptureRevision + 1L)
        _state.value = fresh
        safeLog("Action resetAllProgress completed")
    }

    private fun persistState(st: ShadowSculptUiState) {
        val target = storage ?: return
        val activeDraft = if (st.mode == AppMode.WORKSHOP && st.workshopDirty) {
            WorkshopSnapshot(st.faceA, st.faceB, if (st.triAxisEnabled) st.faceC else null, st.triAxisEnabled)
        } else {
            st.workshopDraft
        }
        val customBp = activeDraft?.let { draft ->
            ShadowBlueprint(
                id = "workshop_autosave",
                title = "自定义视错觉雕塑",
                subtitle = "ShadowSculpt 自动保存",
                gridSize = draft.faceA.size,
                carvingMode = st.carvingMode,
                faceA = draft.faceA,
                faceB = draft.faceB,
                faceC = if (draft.triAxisEnabled) draft.faceC else null
            )
        }
        ShadowSculptPersistenceCodec.save(
            target,
            PersistedGallerySnapshot(
                mode = st.mode,
                currentLevelIndex = st.currentLevelIndex,
                unlockedLevelIds = st.unlockedLevelIds,
                materialPreset = st.materialPreset,
                carvingMode = st.carvingMode,
                puzzleChallengeMode = st.puzzleChallengeMode,
                customWorkshopBlueprint = customBp
            )
        )
    }

    fun setMode(mode: AppMode) {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.mode == mode) return@update cur
            safeLog("Action setMode=$mode")
            val next = if (mode == AppMode.PUZZLE) {
                // Save independent workshop draft before restoring the active curated puzzle exhibit
                val savedDraft = if (cur.workshopDirty) {
                    WorkshopSnapshot(cur.faceA, cur.faceB, if (cur.triAxisEnabled) cur.faceC else null, cur.triAxisEnabled)
                } else {
                    cur.workshopDraft
                }
                val bp = cur.currentLevel.blueprint
                val restoredPuzzle = cur.copy(
                    mode = AppMode.PUZZLE,
                    workshopDraft = savedDraft,
                    faceA = bp.faceA,
                    faceB = bp.faceB,
                    faceC = bp.faceC,
                    triAxisEnabled = bp.isTriAxis,
                    lightCEnabled = bp.isTriAxis,
                    autoTurntable = false,
                    morphTargetYawDeg = null,
                    justUnlockedLevelTitle = null
                )
                rebuildSculpture(restoredPuzzle, reason = "mode->PUZZLE")
            } else {
                // Entering WORKSHOP: restore saved draft if present, otherwise seed from active exhibit
                val draft = cur.workshopDraft
                if (draft != null) {
                    val restoredWorkshop = cur.copy(
                        mode = AppMode.WORKSHOP,
                        faceA = draft.faceA,
                        faceB = draft.faceB,
                        faceC = draft.faceC,
                        triAxisEnabled = draft.triAxisEnabled,
                        lightCEnabled = draft.triAxisEnabled,
                        workshopDirty = true,
                        autoTurntable = false,
                        morphTargetYawDeg = null,
                        justUnlockedLevelTitle = null,
                        rightFaceTab = if (draft.triAxisEnabled) cur.rightFaceTab else WorkshopFaceTab.FACE_B
                    )
                    rebuildSculpture(restoredWorkshop, reason = "mode->WORKSHOP(draft)")
                } else {
                    cur.copy(
                        mode = AppMode.WORKSHOP,
                        autoTurntable = false,
                        morphTargetYawDeg = null,
                        justUnlockedLevelTitle = null
                    )
                }
            }
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun setPuzzleChallengeMode(enabled: Boolean) {
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.puzzleChallengeMode == enabled) return@update cur
            safeLog("Action puzzleChallengeMode=$enabled")
            val next = cur.copy(puzzleChallengeMode = enabled)
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun selectNextLevel() {
        val cur = _state.value
        val nextIdx = (cur.currentLevelIndex + 1) % PresetCatalog.levels.size
        selectLevel(nextIdx, startScrambled = cur.puzzleChallengeMode)
    }

    fun selectLevel(index: Int, startScrambled: Boolean = false) {
        strokeActive = false
        strokeCheckpointPushed = false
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

        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val unlocked = if (!startScrambled && align.isLocked) cur.unlockedLevelIds + bp.id else cur.unlockedLevelIds
            safeLog(
                "Action selectLevel idx=$safeIdx id=${bp.id} scrambled=$startScrambled " +
                    "vox=${solved.metrics.voxelCount} tris=${solved.metrics.greedyTriangleCount} " +
                    "match=${(align.combinedScore * 100).toInt()}%"
            )
            val next = cur.copy(
                currentLevelIndex = safeIdx,
                unlockedLevelIds = unlocked,
                justUnlockedLevelTitle = null,
                faceA = bp.faceA,
                faceB = bp.faceB,
                faceC = bp.faceC,
                triAxisEnabled = bp.isTriAxis,
                workshopDirty = if (cur.mode == AppMode.WORKSHOP) false else cur.workshopDirty,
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
                undoHistory = if (cur.mode == AppMode.WORKSHOP) emptyList() else cur.undoHistory,
                redoHistory = if (cur.mode == AppMode.WORKSHOP) emptyList() else cur.redoHistory,
                lastExportMessage = null
            )
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun scrambleCurrentLevel() {
        _state.update { cur ->
            val bp = cur.currentLevel.blueprint
            val rot = Rotation3.fromYawPitchRollDeg(bp.scrambleYawDeg, bp.scramblePitchDeg, bp.scrambleRollDeg)
            val align = SoftShadowProjector.evaluateLiveAlignment(cur.solved, rot)
            safeLog(
                "Action scramble level=${bp.id} yaw=${bp.scrambleYawDeg} pitch=${bp.scramblePitchDeg} " +
                    "match=${(align.combinedScore * 100).toInt()}%"
            )
            cur.copy(
                mode = AppMode.PUZZLE,
                justUnlockedLevelTitle = null,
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
            val targetYaw = if (abs(normalizeAngle(cur.yawDeg) - 90f) < 15f) 0f else 90f
            safeLog("Action magicMorph90 fromYaw=${cur.yawDeg} toYaw=$targetYaw")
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
            safeLog("Action autoTurntable=$next")
            cur.copy(autoTurntable = next, morphTargetYawDeg = null)
        }
    }

    fun rotateByDelta(deltaYawDeg: Float, deltaPitchDeg: Float, deltaRollDeg: Float = 0f) {
        var shouldPersist: ShadowSculptUiState? = null
        _state.update { cur ->
            var newYaw = normalizeAngle(cur.yawDeg + deltaYawDeg)
            var newPitch = (cur.pitchDeg + deltaPitchDeg).coerceIn(-89f, 89f)
            var newRoll = normalizeAngle(cur.rollDeg + deltaRollDeg)

            // Directional magnetic soft-snap: only snaps when approaching 0° or 90°, never sticks when pulling away
            if (cur.mode == AppMode.PUZZLE) {
                val prevDist0 = angleDist(cur.yawDeg, cur.pitchDeg, cur.rollDeg, 0f, 0f, 0f)
                val nextDist0 = angleDist(newYaw, newPitch, newRoll, 0f, 0f, 0f)
                val prevDist90 = angleDist(cur.yawDeg, cur.pitchDeg, cur.rollDeg, 90f, 0f, 0f)
                val nextDist90 = angleDist(newYaw, newPitch, newRoll, 90f, 0f, 0f)
                when {
                    nextDist0 < prevDist0 && nextDist0 <= 5.0f -> {
                        newYaw = 0f; newPitch = 0f; newRoll = 0f
                    }
                    !cur.triAxisEnabled && nextDist90 < prevDist90 && nextDist90 <= 4.5f -> {
                        newYaw = 90f; newPitch = 0f; newRoll = 0f
                    }
                }
            }

            val next = applyAnglesToState(cur, newYaw, newPitch, newRoll, stopAnimations = true)
            if (next.unlockedLevelIds.size != cur.unlockedLevelIds.size) {
                shouldPersist = next
            }
            next
        }
        shouldPersist?.let(::persistState)
    }

    fun setAngles(yawDeg: Float, pitchDeg: Float, rollDeg: Float, stopAnimations: Boolean = true) {
        var shouldPersist: ShadowSculptUiState? = null
        _state.update { cur ->
            val next = applyAnglesToState(
                cur,
                normalizeAngle(yawDeg),
                pitchDeg.coerceIn(-89f, 89f),
                normalizeAngle(rollDeg),
                stopAnimations
            )
            if (next.unlockedLevelIds.size != cur.unlockedLevelIds.size) {
                shouldPersist = next
            }
            next
        }
        shouldPersist?.let(::persistState)
    }

    fun stepAnimationFrame(dtSec: Float) {
        var shouldPersist: ShadowSculptUiState? = null
        _state.update { cur ->
            val morphTarget = cur.morphTargetYawDeg
            val next = if (morphTarget != null) {
                val diff = shortestAngleDelta(cur.yawDeg, morphTarget)
                val step = (diff * (dtSec * 6.5f).coerceIn(0.08f, 0.45f))
                if (abs(diff) < 0.7f) {
                    applyAnglesToState(cur, morphTarget, 0f, 0f, stopAnimations = false)
                        .copy(morphTargetYawDeg = null)
                } else {
                    applyAnglesToState(
                        cur,
                        normalizeAngle(cur.yawDeg + step),
                        cur.pitchDeg * 0.85f,
                        cur.rollDeg * 0.85f,
                        stopAnimations = false
                    )
                }
            } else if (cur.autoTurntable) {
                val nextYaw = normalizeAngle(cur.yawDeg + dtSec * 28f)
                applyAnglesToState(cur, nextYaw, cur.pitchDeg, cur.rollDeg, stopAnimations = false)
            } else {
                cur
            }
            if (next.unlockedLevelIds.size != cur.unlockedLevelIds.size) {
                shouldPersist = next
            }
            next
        }
        shouldPersist?.let(::persistState)
    }

    fun adjustScale(scaleFactor: Float) {
        _state.update { cur ->
            val next = (cur.sculptureScale * scaleFactor).coerceIn(0.65f, 1.45f)
            cur.copy(sculptureScale = next)
        }
    }

    fun setMaterial(preset: GalleryMaterialPreset) {
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            safeLog("Action setMaterial=${preset.name}")
            val next = cur.copy(materialPreset = preset)
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun setCarvingMode(mode: CarvingMode) {
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.carvingMode == mode) return@update cur
            val next = rebuildSculpture(cur.copy(carvingMode = mode), reason = "carvingMode=$mode")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun setLights(a: Boolean? = null, b: Boolean? = null, c: Boolean? = null) {
        _state.update { cur ->
            val nextA = a ?: cur.lightAEnabled
            val nextB = b ?: cur.lightBEnabled
            val nextC = c ?: cur.lightCEnabled
            safeLog("Action setLights A=$nextA B=$nextB C=$nextC")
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

    fun beginWorkshopStroke() {
        strokeActive = true
        strokeCheckpointPushed = false
    }

    fun endWorkshopStroke() {
        val wasPushed = strokeCheckpointPushed
        strokeActive = false
        strokeCheckpointPushed = false
        if (wasPushed) {
            persistState(_state.value)
        }
    }

    fun undoWorkshop() {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.undoHistory.isEmpty()) return@update cur
            val previous = cur.undoHistory.last()
            val newUndo = cur.undoHistory.dropLast(1)
            val newRedo = (cur.redoHistory + cur.toWorkshopSnapshot()).takeLast(MAX_UNDO_DEPTH)
            val updated = cur.copy(
                faceA = previous.faceA,
                faceB = previous.faceB,
                faceC = previous.faceC,
                triAxisEnabled = previous.triAxisEnabled,
                lightCEnabled = previous.triAxisEnabled,
                workshopDirty = true,
                undoHistory = newUndo,
                redoHistory = newRedo
            )
            val next = rebuildSculpture(updated, reason = "undoWorkshop")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun redoWorkshop() {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.redoHistory.isEmpty()) return@update cur
            val restored = cur.redoHistory.last()
            val newRedo = cur.redoHistory.dropLast(1)
            val newUndo = (cur.undoHistory + cur.toWorkshopSnapshot()).takeLast(MAX_UNDO_DEPTH)
            val updated = cur.copy(
                faceA = restored.faceA,
                faceB = restored.faceB,
                faceC = restored.faceC,
                triAxisEnabled = restored.triAxisEnabled,
                lightCEnabled = restored.triAxisEnabled,
                workshopDirty = true,
                undoHistory = newUndo,
                redoHistory = newRedo
            )
            val next = rebuildSculpture(updated, reason = "redoWorkshop")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun toggleTriAxisWorkshop(enabled: Boolean) {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.triAxisEnabled == enabled) return@update cur
            val nextC = if (enabled) {
                cur.faceC ?: PresetCatalog.byId("geb_trinity").blueprint.faceC
            } else null
            val updated = pushUndo(cur).copy(
                triAxisEnabled = enabled,
                faceC = nextC,
                lightCEnabled = enabled,
                workshopDirty = true,
                rightFaceTab = if (enabled) cur.rightFaceTab else WorkshopFaceTab.FACE_B
            )
            val next = rebuildSculpture(updated, reason = "triAxis=$enabled")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun paintCell(face: Char, col: Int, rowTopDown: Int) {
        var persistImmediately: ShadowSculptUiState? = null
        _state.update { cur ->
            val filled = !cur.workshopEraseMode
            val radius = cur.workshopBrushRadius
            val newA = if (face == 'A') cur.faceA.withBrush(col, rowTopDown, radius, filled) else cur.faceA
            val newB = if (face == 'B') cur.faceB.withBrush(col, rowTopDown, radius, filled) else cur.faceB
            val newC = if (face == 'C') (cur.faceC ?: SilhouetteGrid.empty(24)).withBrush(col, rowTopDown, radius, filled) else cur.faceC

            if (newA == cur.faceA && newB == cur.faceB && newC == cur.faceC) {
                return@update cur
            }

            val withUndo = if (!strokeActive || !strokeCheckpointPushed) {
                if (strokeActive) strokeCheckpointPushed = true
                pushUndo(cur)
            } else {
                cur
            }
            val updated = when (face) {
                'A' -> withUndo.copy(faceA = newA, workshopDirty = true)
                'B' -> withUndo.copy(faceB = newB, workshopDirty = true)
                'C' -> withUndo.copy(
                    triAxisEnabled = true,
                    lightCEnabled = true,
                    faceC = newC,
                    workshopDirty = true
                )
                else -> withUndo
            }
            val next = rebuildSculpture(updated, reason = "paint($face,$col,$rowTopDown)")
            if (!strokeActive) {
                persistImmediately = next
            }
            next
        }
        persistImmediately?.let(::persistState)
    }

    fun applyStamp(face: Char, grid: SilhouetteGrid, label: String) {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val base = pushUndo(cur)
            val updated = when (face) {
                'A' -> base.copy(faceA = grid, workshopDirty = true)
                'B' -> base.copy(faceB = grid, workshopDirty = true)
                'C' -> base.copy(triAxisEnabled = true, lightCEnabled = true, faceC = grid, workshopDirty = true)
                else -> base
            }
            val next = rebuildSculpture(updated, reason = "stamp($face,$label)")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun flipFaceHorizontal(face: Char) {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val base = pushUndo(cur)
            val updated = when (face) {
                'A' -> base.copy(faceA = cur.faceA.flippedHorizontal(), workshopDirty = true)
                'B' -> base.copy(faceB = cur.faceB.flippedHorizontal(), workshopDirty = true)
                'C' -> base.copy(faceC = cur.faceC?.flippedHorizontal(), workshopDirty = true)
                else -> base
            }
            val next = rebuildSculpture(updated, reason = "flip($face)")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun clearFace(face: Char) {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val empty = SilhouetteGrid.empty(24)
            val base = pushUndo(cur)
            val updated = when (face) {
                'A' -> base.copy(faceA = empty, workshopDirty = true)
                'B' -> base.copy(faceB = empty, workshopDirty = true)
                'C' -> base.copy(faceC = empty, workshopDirty = true)
                else -> base
            }
            val next = rebuildSculpture(updated, reason = "clear($face)")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun autoAlignWorkshopEnvelopes() {
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val aligned = RowCompatibility.autoAlignEnvelopes(cur.faceA, cur.faceB, cur.faceC)
            val updated = pushUndo(cur).copy(
                faceA = aligned.faceA,
                faceB = aligned.faceB,
                faceC = aligned.faceC,
                workshopDirty = true
            )
            val next = rebuildSculpture(updated, reason = "autoAlignEnvelopes")
            persisted = next
            next
        }
        persisted?.let(::persistState)
    }

    fun exportBinaryStl(context: Context): String {
        val cur = _state.value
        if (cur.solved.mesh.isEmpty) {
            val msg = "无法导出 STL：当前雕塑为空，请先绘制或套用模板"
            safeLog("ExportSTL valid=false tris=0 bytes=0 reason=empty_mesh")
            _state.update { it.copy(lastExportMessage = msg) }
            return msg
        }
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

        val msg = if (validation.isValid && validation.isWatertightManifold) {
            "已导出闭水流形 STL (${validation.triangleCount}△ · 0缺陷 · ${bytes.size / 1024} KB)"
        } else {
            "导出校验异常: ${validation.reason}"
        }
        safeLog(
            "ExportSTL valid=${validation.isValid} manifold=${validation.isWatertightManifold} " +
                "openEdges=${validation.openBoundaryEdgeCount} nonManifoldEdges=${validation.nonManifoldEdgeCount} " +
                "volMm3=${"%.1f".format(Locale.US, validation.signedVolumeMm3)} " +
                "tris=${validation.triangleCount} bytes=${bytes.size} path=${file.absolutePath}"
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
        safeLog("ExportJSON ok=$ok bytes=${json.length} path=${file.absolutePath}")
        _state.update { it.copy(lastExportMessage = msg, lastExportFilePath = file.absolutePath) }
        return msg
    }

    /**
     * Loads the most recently exported `.shadow.json` file back into Workshop mode,
     * verifying full bidirectional blueprint persistence on device.
     */
    fun importLatestBlueprintJson(context: Context): String {
        val dir = File(context.getExternalFilesDir("exports") ?: context.filesDir, "blueprints")
        val latest = dir.listFiles { f -> f.isFile && f.name.endsWith(".shadow.json") }
            ?.maxByOrNull { it.lastModified() }
        if (latest == null) {
            val msg = "尚未发现已导出的 .shadow.json 蓝图"
            _state.update { it.copy(lastExportMessage = msg) }
            return msg
        }
        return runCatching {
            val raw = latest.readText(Charsets.UTF_8)
            importBlueprintJsonString(raw, latest.name)
        }.getOrElse { t ->
            val msg = "蓝图读取失败: ${t.message}"
            safeLog("ImportJSON failed path=${latest.absolutePath} err=${t.message}")
            _state.update { it.copy(lastExportMessage = msg) }
            msg
        }
    }

    fun importBlueprintJsonString(rawJson: String, sourceLabel: String = "blueprint.shadow.json"): String {
        val bp = ShadowBlueprintCodec.decode(rawJson)
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val updated = pushUndo(cur).copy(
                mode = AppMode.WORKSHOP,
                faceA = bp.faceA,
                faceB = bp.faceB,
                faceC = bp.faceC,
                triAxisEnabled = bp.isTriAxis,
                lightCEnabled = bp.isTriAxis,
                carvingMode = bp.carvingMode,
                workshopDirty = true,
                yawDeg = 0f,
                pitchDeg = 0f,
                rollDeg = 0f,
                autoTurntable = false,
                morphTargetYawDeg = null
            )
            val rebuilt = rebuildSculpture(updated, reason = "importBlueprint($sourceLabel)")
            val msg = "已载入蓝图 $sourceLabel (${rebuilt.solved.metrics.voxelCount} 体素 · 单连通)"
            val finalState = rebuilt.copy(lastExportMessage = msg)
            persisted = finalState
            finalState
        }
        persisted?.let(::persistState)
        val finalMsg = _state.value.lastExportMessage ?: "已载入蓝图 $sourceLabel"
        safeLog("ImportJSON ok=true source=$sourceLabel vox=${_state.value.solved.metrics.voxelCount}")
        return finalMsg
    }

    private fun ShadowSculptUiState.toWorkshopSnapshot(): WorkshopSnapshot =
        WorkshopSnapshot(faceA, faceB, faceC, triAxisEnabled)

    private fun pushUndo(cur: ShadowSculptUiState): ShadowSculptUiState =
        cur.copy(
            undoHistory = (cur.undoHistory + cur.toWorkshopSnapshot()).takeLast(MAX_UNDO_DEPTH),
            redoHistory = emptyList()
        )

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
        safeLog(
            "Rebuild reason=$reason vox=${solved.metrics.voxelCount} comp=${solved.metrics.componentCount} " +
                "tris=${solved.metrics.greedyTriangleCount} red=${"%.1f".format(Locale.US, solved.metrics.meshReductionRatio * 100f)}% " +
                "ms=${"%.2f".format(Locale.US, solved.metrics.solveTimeMs + solved.metrics.meshTimeMs)}"
        )
        val syncedDraft = if (cur.mode == AppMode.WORKSHOP && cur.workshopDirty) {
            WorkshopSnapshot(cur.faceA, cur.faceB, if (cur.triAxisEnabled) cur.faceC else null, cur.triAxisEnabled)
        } else {
            cur.workshopDraft
        }
        return cur.copy(
            solved = solved,
            sculptureRevision = cur.sculptureRevision + 1L,
            alignment = align,
            workshopDraft = syncedDraft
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
        val wasLocked = cur.alignment.isLocked
        val newlyUnlocked = cur.mode == AppMode.PUZZLE && align.isLocked && levelId !in cur.unlockedLevelIds
        val justSolvedTransition = cur.mode == AppMode.PUZZLE && align.isLocked && !wasLocked

        val unlocked = if (newlyUnlocked) {
            safeLog("LevelUnlocked id=$levelId score=${(align.combinedScore * 100).toInt()}%")
            cur.unlockedLevelIds + levelId
        } else {
            cur.unlockedLevelIds
        }
        val celebrationTitle = when {
            justSolvedTransition -> cur.currentLevel.blueprint.title
            !align.isLocked -> null
            else -> cur.justUnlockedLevelTitle
        }
        return cur.copy(
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            rollDeg = rollDeg,
            alignment = align,
            unlockedLevelIds = unlocked,
            justUnlockedLevelTitle = celebrationTitle,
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

    private fun angleDist(y1: Float, p1: Float, r1: Float, y2: Float, p2: Float, r2: Float): Float {
        val dy = shortestAngleDelta(y1, y2)
        val dp = p2 - p1
        val dr = shortestAngleDelta(r1, r2)
        return sqrt(dy * dy + dp * dp + dr * dr)
    }

    private fun safeLog(msg: String) {
        runCatching { Log.e(TAG_SHADOW, msg) }
    }
}
