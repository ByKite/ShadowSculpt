package com.bykite.shadowsculpt.state

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import com.bykite.shadowsculpt.shadowcore.BridgePolicy
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.Editions
import com.bykite.shadowsculpt.shadowcore.RibbonPose
import com.bykite.shadowsculpt.shadowcore.CuratedLevel
import com.bykite.shadowsculpt.shadowcore.GallerySoundCue
import com.bykite.shadowsculpt.shadowcore.GallerySoundSink
import com.bykite.shadowsculpt.shadowcore.GreedyMesher
import com.bykite.shadowsculpt.shadowcore.LiveAlignmentStatus
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.shadowcore.PolishedSurface
import com.bykite.shadowsculpt.shadowcore.PrintLight
import com.bykite.shadowsculpt.shadowcore.Rotation3
import com.bykite.shadowsculpt.shadowcore.RowCompatibility
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprint
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprintCodec
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.shadowcore.SoftShadowProjector
import com.bykite.shadowsculpt.shadowcore.SolvedSculpture
import com.bykite.shadowsculpt.shadowcore.StlExporter
import com.bykite.shadowsculpt.shadowcore.VisualHullSolver
import com.bykite.shadowsculpt.shadowcore.VoxelMesh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

const val TAG_SHADOW = "ShadowSculpt"
private const val MAX_UNDO_DEPTH = 24

enum class SurfaceFinish(val label: String) { FLOW("流线"), POLISHED("圆雕"), EXACT("原切面") }

enum class DuetStep { GOLD, JADE, REVEAL }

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
    PLASTER("白石膏", "美术馆哑光石膏", 0xF2EDE4, 0.76f, 0.02f),
    GILDED_BRONZE("鎏金铜", "拉丝香槟古铜", 0xD9AD5B, 0.30f, 0.68f),
    CELADON_JADE("青瓷玉", "宋韵温润青瓷", 0x86C7BC, 0.22f, 0.06f),
    OBSIDIAN("黑曜石", "抛光玄墨石材", 0x262A34, 0.16f, 0.34f)
}

enum class WorkshopFaceTab(val labelZh: String) {
    FACE_B("B 面 · 青瓷"),
    FACE_C("C 面 · 月银")
}

enum class StageTapTarget {
    SCULPTURE,
    WALL_A,
    WALL_B,
    WALL_C
}

data class MagicTourBeat(
    val stepIndex: Int,
    val totalSteps: Int,
    val durationMs: Long,
    val captionZh: String
)

data class WorkshopSnapshot(
    val faceA: SilhouetteGrid,
    val faceB: SilhouetteGrid,
    val faceC: SilhouetteGrid?,
    val triAxisEnabled: Boolean,
    val pose: RibbonPose = RibbonPose.RISE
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
    val displayMesh: VoxelMesh = solved.mesh,
    val duet: DuetStep? = null,
    val finish: SurfaceFinish = SurfaceFinish.FLOW,
    val printSizeMm: Int = 80,
    val lampDistanceCm: Int = 50,
    val proofOpen: Boolean = false,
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
    val showLightPaths: Boolean = false,
    val workshopEraseMode: Boolean = false,
    val workshopBrushRadius: Int = 1,
    val workshopMirrorX: Boolean = false,
    val rightFaceTab: WorkshopFaceTab = WorkshopFaceTab.FACE_B,
    val undoHistory: List<WorkshopSnapshot> = emptyList(),
    val redoHistory: List<WorkshopSnapshot> = emptyList(),
    val lastExportMessage: String? = null,
    val lastExportFilePath: String? = null,
    val magicTourActive: Boolean = false,
    val magicTourStep: Int = 0,
    val magicTourCaptionZh: String? = null,
    val hasSolvedScrambledOnce: Boolean = false,
    val onboardingDismissed: Boolean = false,
    val soundMuted: Boolean = false,
    val topologyDrawerExpanded: Boolean = false,
    val angularVelYawDegPerSec: Float = 0f,
    val angularVelPitchDegPerSec: Float = 0f
) {
    val sculptureOnly get() = !lightAEnabled && !lightBEnabled && !lightCEnabled
    val polished get() = finish != SurfaceFinish.EXACT
    val printMesh get() = if (polished) displayMesh else solved.mesh

    fun printBytes(id: String) = StlExporter.toBinaryStl(
        printMesh, printSizeMm.toFloat(), "ShadowSculpt | $id | ${printSizeMm}mm | polished=$polished | $finish"
    )

    fun mayEdit(face: Char) = when (duet) {
        null -> true
        DuetStep.GOLD -> face == 'A'
        DuetStep.JADE -> face == 'B'
        DuetStep.REVEAL -> false
    }

    // Change only B, including when A contains empty rows inside its vertical span.
    fun fitJade(): SilhouetteGrid? {
        val src = faceB.activeRowRange() ?: return null
        val dst = faceA.activeRowRange() ?: return null
        val rows = src.filter { faceB.hasRow(it) }
        val lookup = IntArray(faceA.size) { -1 }
        for (y in dst) if (faceA.hasRow(y)) {
            val wanted = src.first + (y-dst.first)*(src.last-src.first).toFloat() / (dst.last-dst.first).coerceAtLeast(1)
            lookup[y] = rows.minBy { abs(it-wanted) }
        }
        return SilhouetteGrid.fromFunction(faceA.size) { x, y -> faceB.get(x, lookup[y]) }
    }

    val canCompare get() = !pendingInk && !triAxisEnabled && !magicTourActive &&
        finish == SurfaceFinish.FLOW && carvingMode == CarvingMode.SCULPTED &&
        (duet == null || duet == DuetStep.REVEAL) && solved.compatibility.isCompatible &&
        !printMesh.isEmpty

    val canAdvanceDuet get() = !pendingInk && when (duet) {
        DuetStep.GOLD -> !faceA.isEmpty()
        DuetStep.JADE -> !faceB.isEmpty() && solved.compatibility.isCompatible && solved.metrics.isPrintableSingleBody
        else -> false
    }

    val currentLevel: CuratedLevel
        get() = PresetCatalog.levels[currentLevelIndex.coerceIn(0, PresetCatalog.levels.lastIndex)]

    val rotation: Rotation3
        get() = Rotation3.fromYawPitchRollDeg(yawDeg, pitchDeg, rollDeg)

    val pendingInk: Boolean
        get() = mode == AppMode.WORKSHOP && (faceA != solved.targetA || faceB != solved.targetB ||
            (if (triAxisEnabled) faceC else null) != solved.targetC)

    val canUndo: Boolean
        get() = undoHistory.isNotEmpty()

    val canRedo: Boolean
        get() = redoHistory.isNotEmpty()

    val hasActiveInertia: Boolean
        get() = abs(angularVelYawDegPerSec) > 1.5f || abs(angularVelPitchDegPerSec) > 1.5f
}

/**
 * Shared reactive state store bridging all three spatial windows:
 * - Center Volumetric Stage (`shadow_stage`)
 * - Left Planar Canvas / Puzzle Deck (`shadow_left_panel`)
 * - Right Planar Workshop / Inspector Deck (`shadow_right_panel`)
 */
object ShadowSculptStore {

    val magicTourBeats: List<MagicTourBeat> = listOf(
        MagicTourBeat(1, 5, 2500L, "导览 1/5 · 同一座白石膏雕塑，正交双光同现「飞鸟」与「跃鱼」"),
        MagicTourBeat(2, 5, 3000L, "导览 2/5 · 旋转 90° 实时变影：暖金幕飞鸟当场幻化跃鱼"),
        MagicTourBeat(3, 5, 3000L, "导览 3/5 · 拉丝鎏金铜：东方一体汉字双影「空 ↔ 间」"),
        MagicTourBeat(4, 5, 3300L, "导览 4/5 · 宋韵青瓷三束正交光：三字奇观「G · E · B」"),
        MagicTourBeat(5, 5, 3200L, "导览 5/5 · 造物工坊双画板实时重雕：闭水流形 0 缺陷 STL")
    )

    private val _state: MutableStateFlow<ShadowSculptUiState> = MutableStateFlow(createInitialState())
    val state: StateFlow<ShadowSculptUiState> = _state.asStateFlow()

    @Volatile
    private var storage: ShadowSculptStorage? = null

    @Volatile
    private var soundSink: GallerySoundSink = GallerySoundSink.NO_OP

    @Volatile
    private var strokeActive: Boolean = false

    @Volatile
    private var previewWorkerActive = false

    @Volatile
    private var strokeCheckpointPushed: Boolean = false

    @Volatile
    private var strokeStartedCompatible: Boolean = true

    @Volatile
    private var proximityBand: Int = 0

    @Volatile
    private var tourSavedDraft: WorkshopSnapshot? = null

    @Volatile
    private var tourSavedDirty: Boolean = false

    private fun buildDisplayMesh(solved: SolvedSculpture, finish: SurfaceFinish): VoxelMesh =
        if (solved.volume.isEmpty()) VoxelMesh.empty()
        else if (finish != SurfaceFinish.EXACT) PolishedSurface.build(solved, finish == SurfaceFinish.FLOW)
        else GreedyMesher.buildMesh(solved.volume, conformal = true, bakeAo = true)

    private fun emitSound(cue: GallerySoundCue, muted: Boolean = _state.value.soundMuted) {
        if (!muted) {
            runCatching { soundSink.play(cue) }
        }
    }

    fun attachSoundSink(sink: GallerySoundSink) {
        soundSink = sink
    }

    private fun createInitialState(): ShadowSculptUiState {
        val hero = PresetCatalog.levels.first()
        val bp = hero.blueprint
        val solved = VisualHullSolver.solve(
            faceA = bp.faceA,
            faceB = bp.faceB,
            faceC = bp.faceC,
            carvingMode = bp.carvingMode,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
            followRibbon = true
        )
        val displayMesh = buildDisplayMesh(solved, SurfaceFinish.FLOW)
        val alignment = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
        safeLog(
            "InitStore level=${bp.id} vox=${solved.metrics.voxelCount} tris=${solved.metrics.greedyTriangleCount} " +
                "aoTris=${displayMesh.triangleCount} red=${"%.1f".format(Locale.US, solved.metrics.meshReductionRatio * 100f)}% " +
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
            displayMesh = displayMesh,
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

    private fun savedPose(bp: ShadowBlueprint): RibbonPose {
        val value = storage?.readString("pose_${bp.id}")
        return RibbonPose.entries.find { it.name == value } ?: bp.pose
    }

    fun attachStorage(newStorage: ShadowSculptStorage, restoreIfPresent: Boolean = true) {
        storage = newStorage
        if (!restoreIfPresent) return
        val restored = ShadowSculptPersistenceCodec.load(newStorage) ?: return

        val safeIdx = restored.currentLevelIndex.coerceIn(0, PresetCatalog.levels.lastIndex)
        val level = PresetCatalog.levels[safeIdx]
        val levelBp = level.blueprint

        val restoredDraft = restored.customWorkshopBlueprint?.let { bp ->
            WorkshopSnapshot(bp.faceA, bp.faceB, bp.faceC, bp.isTriAxis, bp.pose)
        }
        val useCustom = restored.mode == AppMode.WORKSHOP && restoredDraft != null
        val faceA = if (useCustom) restoredDraft!!.faceA else levelBp.faceA
        val faceB = if (useCustom) restoredDraft!!.faceB else levelBp.faceB
        val faceC = if (useCustom) restoredDraft!!.faceC else levelBp.faceC
        val triAxis = faceC != null
        val carving = restored.carvingMode

        val savedFinish = newStorage.readString("surface_finish")
        val finish = SurfaceFinish.entries.find { it.name == savedFinish }
            ?: if (newStorage.readString("polished") == "false") SurfaceFinish.EXACT else SurfaceFinish.FLOW
        val solved = VisualHullSolver.solve(
            faceA = faceA,
            faceB = faceB,
            faceC = faceC,
            carvingMode = carving,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
            followRibbon = finish == SurfaceFinish.FLOW,
            pose = if (useCustom) restoredDraft!!.pose else savedPose(levelBp)
        )
        val displayMesh = buildDisplayMesh(solved, finish)
        val alignment = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
        val unlocked = restored.unlockedLevelIds + PresetCatalog.levels.first().blueprint.id
        proximityBand = 0

        _state.update { cur ->
            cur.copy(
                mode = restored.mode,
                duet = null, proofOpen = false, finish = finish,
                printSizeMm = newStorage.readString("print_mm")?.toIntOrNull()?.takeIf { it in PrintLight.sizes } ?: 80,
                lampDistanceCm = newStorage.readString("lamp_cm")?.toIntOrNull()?.takeIf { it in PrintLight.distances } ?: 50,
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
                displayMesh = displayMesh,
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
                redoHistory = emptyList(),
                soundMuted = restored.soundMuted,
                hasSolvedScrambledOnce = restored.hasSolvedScrambledOnce,
                magicTourActive = false,
                magicTourStep = 0,
                magicTourCaptionZh = null,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
        }
        if (newStorage.readString("duet_active") == "true") startDuet()
        safeLog(
            "RestoredStore mode=${restored.mode} level=${levelBp.id} unlocked=${unlocked.size} " +
                "mat=${restored.materialPreset.name} carve=${carving.name} customWorkshop=$useCustom"
        )
    }

    fun resetAllProgress() {
        storage?.clear()
        strokeActive = false
        strokeCheckpointPushed = false
        proximityBand = 0
        tourSavedDraft = null
        tourSavedDirty = false
        val fresh = createInitialState().copy(sculptureRevision = _state.value.sculptureRevision + 1L)
        _state.value = fresh
        safeLog("Action resetAllProgress completed")
    }

    private fun persistState(st: ShadowSculptUiState) {
        if (st.magicTourActive) return
        val target = storage ?: return
        target.writeString("print_mm", st.printSizeMm.toString())
        target.writeString("lamp_cm", st.lampDistanceCm.toString())
        target.writeString("surface_finish", st.finish.name)
        if (st.duet != null) {
            val draft = ShadowBlueprint(id = st.duet.name, title = "双人双影", subtitle = "金影 · 青影",
                faceA = st.faceA, faceB = st.faceB, carvingMode = st.carvingMode, pose = st.solved.pose)
            target.writeString("duet_draft", ShadowBlueprintCodec.encode(draft))
        }
        target.writeString("duet_active", (st.duet != null).toString())
        val activeDraft = if (st.duet == null && st.mode == AppMode.WORKSHOP && st.workshopDirty) {
            st.toWorkshopSnapshot()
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
                faceC = if (draft.triAxisEnabled) draft.faceC else null,
                pose = draft.pose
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
                customWorkshopBlueprint = customBp,
                soundMuted = st.soundMuted,
                hasSolvedScrambledOnce = st.hasSolvedScrambledOnce
            )
        )
    }

    // -------------------------------------------------------------------------
    // 15-Second 5-Beat Magic Showcase Tour
    // -------------------------------------------------------------------------

    fun toggleMagicTour() {
        if (_state.value.magicTourActive) {
            cancelMagicTour(reason = "toggle_stop", completed = false)
        } else {
            startMagicTour()
        }
    }

    fun startMagicTour() {
        if (_state.value.duet != null) exitDuet()
        strokeActive = false
        strokeCheckpointPushed = false
        val cur = _state.value
        tourSavedDraft = if (cur.mode == AppMode.WORKSHOP && cur.workshopDirty) {
            cur.toWorkshopSnapshot()
        } else {
            cur.workshopDraft
        }
        tourSavedDirty = cur.workshopDirty
        _state.update {
            it.copy(
                magicTourActive = true, proofOpen = false,
                magicTourStep = 0,
                magicTourCaptionZh = magicTourBeats.first().captionZh,
                autoTurntable = false,
                morphTargetYawDeg = null,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
        }
        safeLog("TourStarted beats=${magicTourBeats.size}")
        applyMagicTourBeat(1)
    }

    fun applyMagicTourBeat(stepIndex: Int) {
        val cur = _state.value
        if (!cur.magicTourActive) return
        val beat = magicTourBeats.firstOrNull { it.stepIndex == stepIndex } ?: return
        safeLog("TourBeat step=$stepIndex/${beat.totalSteps}")

        when (stepIndex) {
            1 -> {
                // Hero 0° Bird <-> Fish in Museum Plaster
                applyTourExhibit(
                    levelIndex = 0,
                    material = GalleryMaterialPreset.PLASTER,
                    carving = CarvingMode.SCULPTED,
                    caption = beat.captionZh,
                    step = 1
                )
            }
            2 -> {
                // Smooth 90° Magic Swap Morph
                _state.update {
                    it.copy(
                        magicTourStep = 2,
                        magicTourCaptionZh = beat.captionZh,
                        autoTurntable = false,
                        pitchDeg = 0f,
                        rollDeg = 0f,
                        morphTargetYawDeg = 90f,
                        angularVelYawDegPerSec = 0f,
                        angularVelPitchDegPerSec = 0f
                    )
                }
                emitSound(GallerySoundCue.MORPH_SWOOSH)
            }
            3 -> {
                // Calligraphy 空 <-> 间 in Brushed Gilded Bronze
                applyTourExhibit(
                    levelIndex = 1,
                    material = GalleryMaterialPreset.GILDED_BRONZE,
                    carving = CarvingMode.SCULPTED,
                    caption = beat.captionZh,
                    step = 3
                )
                emitSound(GallerySoundCue.UI_SOFT_TICK)
            }
            4 -> {
                // Tri-axis showstopper G · E · B (Level #13, index 12) in Celadon Jade
                val gebIdx = PresetCatalog.levels.indexOfFirst { it.blueprint.id == "geb_monogram" }
                    .takeIf { it >= 0 } ?: PresetCatalog.levels.lastIndex
                applyTourExhibit(
                    levelIndex = gebIdx,
                    material = GalleryMaterialPreset.CELADON_JADE,
                    carving = CarvingMode.SCULPTED,
                    caption = beat.captionZh,
                    step = 4,
                    enableTurntable = true
                )
                emitSound(GallerySoundCue.SHADOW_LOCK_CHORD)
            }
            5 -> {
                // Live Workshop Preview (Heart <-> Bolt) without touching user's saved workshopDraft
                val heart = PresetCatalog.workshopStamps.firstOrNull { it.id == "heart" }?.grid
                    ?: PresetCatalog.levels[2].blueprint.faceA
                val bolt = PresetCatalog.workshopStamps.firstOrNull { it.id == "bolt" }?.grid
                    ?: PresetCatalog.levels[2].blueprint.faceB
                val solved = VisualHullSolver.solve(
                    faceA = heart,
                    faceB = bolt,
                    faceC = null,
                    carvingMode = CarvingMode.SCULPTED,
                    bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
                    followRibbon = _state.value.finish == SurfaceFinish.FLOW
                )
                val displayMesh = buildDisplayMesh(solved, _state.value.finish)
                val align = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
                _state.update {
                    it.copy(
                        mode = AppMode.WORKSHOP,
                        magicTourStep = 5,
                        magicTourCaptionZh = beat.captionZh,
                        faceA = heart,
                        faceB = bolt,
                        faceC = null,
                        triAxisEnabled = false,
                        lightAEnabled = true,
                        lightBEnabled = true,
                        lightCEnabled = false,
                        carvingMode = CarvingMode.SCULPTED,
                        materialPreset = GalleryMaterialPreset.GILDED_BRONZE,
                        solved = solved,
                        displayMesh = displayMesh,
                        sculptureRevision = it.sculptureRevision + 1L,
                        yawDeg = 0f,
                        pitchDeg = 0f,
                        rollDeg = 0f,
                        alignment = align,
                        autoTurntable = false,
                        morphTargetYawDeg = null,
                        rightFaceTab = WorkshopFaceTab.FACE_B,
                        workshopDraft = tourSavedDraft,
                        workshopDirty = tourSavedDirty
                    )
                }
                emitSound(GallerySoundCue.CHISEL_TAP)
            }
        }
    }

    private fun applyTourExhibit(
        levelIndex: Int,
        material: GalleryMaterialPreset,
        carving: CarvingMode,
        caption: String,
        step: Int,
        enableTurntable: Boolean = false
    ) {
        val safeIdx = levelIndex.coerceIn(0, PresetCatalog.levels.lastIndex)
        val bp = PresetCatalog.levels[safeIdx].blueprint
        val solved = VisualHullSolver.solve(
            faceA = bp.faceA,
            faceB = bp.faceB,
            faceC = bp.faceC,
            carvingMode = carving,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
            followRibbon = _state.value.finish == SurfaceFinish.FLOW
        )
        val displayMesh = buildDisplayMesh(solved, _state.value.finish)
        val align = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
        _state.update {
            it.copy(
                mode = AppMode.PUZZLE,
                currentLevelIndex = safeIdx,
                magicTourStep = step,
                magicTourCaptionZh = caption,
                faceA = bp.faceA,
                faceB = bp.faceB,
                faceC = bp.faceC,
                triAxisEnabled = bp.isTriAxis,
                carvingMode = carving,
                materialPreset = material,
                solved = solved,
                displayMesh = displayMesh,
                sculptureRevision = it.sculptureRevision + 1L,
                yawDeg = 0f,
                pitchDeg = 0f,
                rollDeg = 0f,
                alignment = align,
                lightAEnabled = true,
                lightBEnabled = true,
                lightCEnabled = bp.isTriAxis,
                autoTurntable = enableTurntable,
                morphTargetYawDeg = null,
                justUnlockedLevelTitle = null,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
        }
    }

    fun cancelMagicTour(
        reason: String = "user_input",
        completed: Boolean = false,
        preserveWorkshopEdit: Boolean = false
    ) {
        val cur = _state.value
        if (!cur.magicTourActive) return
        val savedDraft = tourSavedDraft
        val savedDirty = tourSavedDirty
        tourSavedDraft = null
        tourSavedDirty = false

        safeLog("TourStopped reason=$reason completed=$completed")

        if (completed) {
            // Return cleanly to Hero Exhibit 0° in Plaster, keeping user's workshopDraft intact
            val heroBp = PresetCatalog.levels.first().blueprint
            val solved = VisualHullSolver.solve(
                faceA = heroBp.faceA,
                faceB = heroBp.faceB,
                faceC = heroBp.faceC,
                carvingMode = heroBp.carvingMode,
                bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
                followRibbon = _state.value.finish == SurfaceFinish.FLOW
            )
            val displayMesh = buildDisplayMesh(solved, _state.value.finish)
            val align = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
            _state.update {
                it.copy(
                    mode = AppMode.PUZZLE,
                    currentLevelIndex = 0,
                    magicTourActive = false,
                    magicTourStep = 0,
                    magicTourCaptionZh = null,
                    faceA = heroBp.faceA,
                    faceB = heroBp.faceB,
                    faceC = heroBp.faceC,
                    triAxisEnabled = heroBp.isTriAxis,
                    carvingMode = heroBp.carvingMode,
                    materialPreset = GalleryMaterialPreset.PLASTER,
                    solved = solved,
                    displayMesh = displayMesh,
                    sculptureRevision = it.sculptureRevision + 1L,
                    yawDeg = 0f,
                    pitchDeg = 0f,
                    rollDeg = 0f,
                    alignment = align,
                    lightAEnabled = true,
                    lightBEnabled = true,
                    lightCEnabled = heroBp.isTriAxis,
                    autoTurntable = false,
                    morphTargetYawDeg = null,
                    workshopDraft = savedDraft,
                    workshopDirty = savedDirty
                )
            }
        } else {
            _state.update {
                it.copy(
                    magicTourActive = false,
                    magicTourStep = 0,
                    magicTourCaptionZh = null,
                    autoTurntable = false,
                    workshopDraft = if (preserveWorkshopEdit) it.workshopDraft else savedDraft,
                    workshopDirty = if (preserveWorkshopEdit) it.workshopDirty else savedDirty
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Core Modes, Levels, Gestures & Inertia
    // -------------------------------------------------------------------------

    fun setMode(mode: AppMode) {
        if (_state.value.duet != null) exitDuet()
        cancelMagicTour(reason = "set_mode")
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.mode == mode) return@update cur
            safeLog("Action setMode=$mode")
            val next = if (mode == AppMode.PUZZLE) {
                val savedDraft = if (cur.workshopDirty) {
                    cur.toWorkshopSnapshot()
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
                    angularVelYawDegPerSec = 0f,
                    angularVelPitchDegPerSec = 0f,
                    justUnlockedLevelTitle = null
                )
                rebuildSculpture(restoredPuzzle, reason = "mode->PUZZLE", pose = savedPose(bp))
            } else {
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
                        angularVelYawDegPerSec = 0f,
                        angularVelPitchDegPerSec = 0f,
                        justUnlockedLevelTitle = null,
                        rightFaceTab = if (draft.triAxisEnabled) cur.rightFaceTab else WorkshopFaceTab.FACE_B
                    )
                    rebuildSculpture(restoredWorkshop, reason = "mode->WORKSHOP(draft)", pose = draft.pose)
                } else {
                    cur.copy(
                        mode = AppMode.WORKSHOP,
                        autoTurntable = false,
                        morphTargetYawDeg = null,
                        angularVelYawDegPerSec = 0f,
                        angularVelPitchDegPerSec = 0f,
                        justUnlockedLevelTitle = null
                    )
                }
            }
            val oriented = if (mode == AppMode.WORKSHOP) {
                next.copy(yawDeg = 0f, pitchDeg = 0f, rollDeg = 0f,
                    alignment = SoftShadowProjector.evaluateLiveAlignment(next.solved, Rotation3.IDENTITY))
            } else next
            oriented.copy(proofOpen = false).also { persisted = it }
        }
        persisted?.let(::persistState)
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun setPuzzleChallengeMode(enabled: Boolean) {
        cancelMagicTour(reason = "challenge_mode")
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.puzzleChallengeMode == enabled) return@update cur
            safeLog("Action puzzleChallengeMode=$enabled")
            val next = cur.copy(puzzleChallengeMode = enabled)
            persisted = next
            next
        }
        persisted?.let(::persistState)
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun selectNextLevel() {
        val cur = _state.value
        val nextIdx = (cur.currentLevelIndex + 1) % PresetCatalog.levels.size
        selectLevel(nextIdx, startScrambled = cur.puzzleChallengeMode)
    }

    fun selectLevel(index: Int, startScrambled: Boolean = false) {
        if (_state.value.duet != null) exitDuet()
        cancelMagicTour(reason = "select_level")
        strokeActive = false
        strokeCheckpointPushed = false
        proximityBand = 0
        val safeIdx = index.coerceIn(0, PresetCatalog.levels.lastIndex)
        val level = PresetCatalog.levels[safeIdx]
        val bp = level.blueprint
        val solved = VisualHullSolver.solve(
            faceA = bp.faceA,
            faceB = bp.faceB,
            faceC = bp.faceC,
            carvingMode = bp.carvingMode,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
            followRibbon = _state.value.finish == SurfaceFinish.FLOW, pose = savedPose(bp)
        )
        val displayMesh = buildDisplayMesh(solved, _state.value.finish)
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
                displayMesh = displayMesh,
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
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f,
                rightFaceTab = if (bp.isTriAxis) cur.rightFaceTab else WorkshopFaceTab.FACE_B,
                undoHistory = if (cur.mode == AppMode.WORKSHOP) emptyList() else cur.undoHistory,
                redoHistory = if (cur.mode == AppMode.WORKSHOP) emptyList() else cur.redoHistory,
                lastExportMessage = null
            )
            persisted = next
            next
        }
        persisted?.let(::persistState)
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun scrambleCurrentLevel() {
        if (_state.value.duet != null) exitDuet()
        cancelMagicTour(reason = "scramble")
        proximityBand = 0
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
                morphTargetYawDeg = null,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
        }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun alignToIdentity() {
        cancelMagicTour(reason = "align")
        setAngles(0f, 0f, 0f, stopAnimations = true)
    }

    fun triggerMagicMorph90() {
        cancelMagicTour(reason = "morph90")
        _state.update { cur ->
            val targetYaw = if (abs(normalizeAngle(cur.yawDeg) - 90f) < 15f) 0f else 90f
            safeLog("Action magicMorph90 fromYaw=${cur.yawDeg} toYaw=$targetYaw")
            cur.copy(
                autoTurntable = false,
                pitchDeg = 0f,
                rollDeg = 0f,
                morphTargetYawDeg = targetYaw,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
        }
        emitSound(GallerySoundCue.MORPH_SWOOSH)
    }

    fun toggleAutoTurntable() {
        cancelMagicTour(reason = "turntable")
        _state.update { cur ->
            val next = !cur.autoTurntable
            safeLog("Action autoTurntable=$next")
            cur.copy(
                autoTurntable = next,
                morphTargetYawDeg = null,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
        }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun clearInertia() {
        _state.update { cur ->
            if (!cur.hasActiveInertia) cur
            else cur.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f)
        }
    }

    private var grabbedOffTarget = false

    fun beginGrab() {
        val alignment = state.value.alignment
        grabbedOffTarget = !alignment.isLocked && !alignment.isSwapped90Locked
        _state.update { it.copy(autoTurntable = false, morphTargetYawDeg = null,
            angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f) }
    }

    fun onDragReleased(velYawDegPerSec: Float, velPitchDegPerSec: Float, idleMs: Long = 0L) {
        val st = state.value
        val arriving = grabbedOffTarget && st.mode == AppMode.PUZZLE
        grabbedOffTarget = false
        // A few late pointer samples can carry a successful approach just past the target.
        if (arriving) {
            for (target in listOf(0f, 90f)) {
                if (target == 90f && st.triAxisEnabled) continue
                if (angleDist(st.yawDeg, st.pitchDeg, st.rollDeg, target, 0f, 0f) <= 7f) {
                    setAngles(target, 0f, 0f)
                    return
                }
            }
        }
        // Let a deliberate hold brake the last flick before releasing.
        val gain = ((120L - idleMs) / 80f).coerceIn(0f, 1f)
        val safeYaw = if (velYawDegPerSec.isFinite()) velYawDegPerSec * gain else 0f
        val safePitch = if (velPitchDegPerSec.isFinite()) velPitchDegPerSec * gain else 0f
        val speed = hypot(safeYaw, safePitch)

        _state.update { cur ->
            if (cur.mode == AppMode.PUZZLE && (cur.alignment.isLocked || cur.alignment.isSwapped90Locked)) {
                return@update cur.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f)
            }
            if (cur.mode == AppMode.PUZZLE) {
                val dist0 = angleDist(cur.yawDeg, cur.pitchDeg, cur.rollDeg, 0f, 0f, 0f)
                val dist90 = angleDist(cur.yawDeg, cur.pitchDeg, cur.rollDeg, 90f, 0f, 0f)
                when {
                    dist0 <= 8.5f && speed < 35f -> {
                        return@update cur.copy(
                            morphTargetYawDeg = 0f,
                            angularVelYawDegPerSec = 0f,
                            angularVelPitchDegPerSec = 0f
                        )
                    }
                    !cur.triAxisEnabled && dist90 <= 7.5f && speed < 35f -> {
                        return@update cur.copy(
                            morphTargetYawDeg = 90f,
                            angularVelYawDegPerSec = 0f,
                            angularVelPitchDegPerSec = 0f
                        )
                    }
                }
            }
            if (speed >= 18f) {
                cur.copy(
                    angularVelYawDegPerSec = safeYaw.coerceIn(-220f, 220f),
                    angularVelPitchDegPerSec = safePitch.coerceIn(-160f, 160f)
                )
            } else {
                cur.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f)
            }
        }
    }

    fun onStageEntityTapped(target: StageTapTarget) {
        cancelMagicTour(reason = "spatial_tap_${target.name}")
        clearInertia()
        when (target) {
            StageTapTarget.SCULPTURE -> triggerMagicMorph90()
            StageTapTarget.WALL_A -> setLights(a = !_state.value.lightAEnabled)
            StageTapTarget.WALL_B -> setLights(b = !_state.value.lightBEnabled)
            StageTapTarget.WALL_C -> {
                val cur = _state.value
                if (cur.triAxisEnabled || cur.lightCEnabled) {
                    setLights(c = !cur.lightCEnabled)
                }
            }
        }
    }

    fun dismissOnboarding() {
        _state.update { it.copy(onboardingDismissed = true) }
    }

    fun rotateByDelta(
        deltaYawDeg: Float,
        deltaPitchDeg: Float,
        deltaRollDeg: Float = 0f,
        fromInertia: Boolean = false
    ) {
        if (!fromInertia) {
            cancelMagicTour(reason = "rotate")
        }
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

            val next = applyAnglesToState(
                cur,
                newYaw,
                newPitch,
                newRoll,
                stopAnimations = !fromInertia
            ).let { updated ->
                if (fromInertia && (updated.alignment.isLocked || updated.alignment.isSwapped90Locked)) {
                    updated.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f)
                } else if (!fromInertia) {
                    updated.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f)
                } else {
                    updated
                }
            }
            if (next.unlockedLevelIds.size != cur.unlockedLevelIds.size ||
                next.hasSolvedScrambledOnce != cur.hasSolvedScrambledOnce
            ) {
                shouldPersist = next
            }
            next
        }
        shouldPersist?.let(::persistState)
    }

    fun setAngles(yawDeg: Float, pitchDeg: Float, rollDeg: Float, stopAnimations: Boolean = true) {
        if (stopAnimations) cancelMagicTour(reason = "set_angles")
        var shouldPersist: ShadowSculptUiState? = null
        _state.update { cur ->
            val next = applyAnglesToState(
                cur,
                normalizeAngle(yawDeg),
                pitchDeg.coerceIn(-89f, 89f),
                normalizeAngle(rollDeg),
                stopAnimations
            ).let {
                if (stopAnimations) it.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f) else it
            }
            if (next.unlockedLevelIds.size != cur.unlockedLevelIds.size ||
                next.hasSolvedScrambledOnce != cur.hasSolvedScrambledOnce
            ) {
                shouldPersist = next
            }
            next
        }
        shouldPersist?.let(::persistState)
    }

    fun stepAnimationFrame(dtSec: Float) {
        val safeDt = dtSec.coerceIn(0.001f, 0.12f)
        var shouldPersist: ShadowSculptUiState? = null
        _state.update { cur ->
            val morphTarget = cur.morphTargetYawDeg
            val next = if (morphTarget != null) {
                val diff = shortestAngleDelta(cur.yawDeg, morphTarget)
                val step = (diff * (safeDt * 6.5f).coerceIn(0.08f, 0.45f))
                if (abs(diff) < 0.7f && abs(cur.pitchDeg) < 0.8f) {
                    applyAnglesToState(cur, morphTarget, 0f, 0f, stopAnimations = false)
                        .copy(morphTargetYawDeg = null)
                } else {
                    applyAnglesToState(
                        cur,
                        normalizeAngle(cur.yawDeg + step),
                        cur.pitchDeg * 0.82f,
                        cur.rollDeg * 0.82f,
                        stopAnimations = false
                    )
                }
            } else if (cur.autoTurntable) {
                val nextYaw = normalizeAngle(cur.yawDeg + safeDt * 28f)
                applyAnglesToState(cur, nextYaw, cur.pitchDeg, cur.rollDeg, stopAnimations = false)
            } else if (cur.hasActiveInertia) {
                val decay = exp(-6.5f * safeDt)
                val nextVelY = cur.angularVelYawDegPerSec * decay
                val nextVelP = cur.angularVelPitchDegPerSec * decay
                val dy = cur.angularVelYawDegPerSec * safeDt
                val dp = cur.angularVelPitchDegPerSec * safeDt
                var newYaw = normalizeAngle(cur.yawDeg + dy)
                var newPitch = (cur.pitchDeg + dp).coerceIn(-89f, 89f)
                var newRoll = cur.rollDeg
                var snapped = false
                if (cur.mode == AppMode.PUZZLE) {
                    val d0 = angleDist(newYaw, newPitch, newRoll, 0f, 0f, 0f)
                    val d90 = angleDist(newYaw, newPitch, newRoll, 90f, 0f, 0f)
                    when {
                        d0 <= 5.0f -> { newYaw = 0f; newPitch = 0f; newRoll = 0f; snapped = true }
                        !cur.triAxisEnabled && d90 <= 4.5f -> { newYaw = 90f; newPitch = 0f; newRoll = 0f; snapped = true }
                    }
                }
                val applied = applyAnglesToState(cur, newYaw, newPitch, newRoll, stopAnimations = false)
                if (snapped || applied.alignment.isLocked || applied.alignment.isSwapped90Locked ||
                    (abs(nextVelY) <= 1.5f && abs(nextVelP) <= 1.5f)
                ) {
                    applied.copy(angularVelYawDegPerSec = 0f, angularVelPitchDegPerSec = 0f)
                } else {
                    applied.copy(angularVelYawDegPerSec = nextVelY, angularVelPitchDegPerSec = nextVelP)
                }
            } else {
                cur
            }
            if (next.unlockedLevelIds.size != cur.unlockedLevelIds.size ||
                next.hasSolvedScrambledOnce != cur.hasSolvedScrambledOnce
            ) {
                shouldPersist = next
            }
            next
        }
        shouldPersist?.let(::persistState)
    }

    fun adjustScale(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        cancelMagicTour(reason = "scale")
        _state.update { cur ->
            val next = (cur.sculptureScale * scaleFactor).coerceIn(0.65f, 1.50f)
            cur.copy(sculptureScale = next)
        }
    }

    fun setMaterial(preset: GalleryMaterialPreset) {
        cancelMagicTour(reason = "material")
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            safeLog("Action setMaterial=${preset.name}")
            val next = cur.copy(materialPreset = preset)
            persisted = next
            next
        }
        persisted?.let(::persistState)
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    /** Install an already fitted pair atomically. Rotation can continue during comparison. */
    fun applyEdition(snapshot: ShadowSculptUiState, choice: Editions.Choice): Boolean {
        val model = choice.solved
        while (true) {
            val st = _state.value
            if (!st.canCompare || strokeActive || st.solved !== snapshot.solved ||
                st.mode != snapshot.mode || st.duet != snapshot.duet ||
                st.printSizeMm != snapshot.printSizeMm || st.lampDistanceCm != snapshot.lampDistanceCm ||
                st.faceA != model.targetA || st.faceB != model.targetB || model.targetC != null) return false
            if (model.pose == st.solved.pose) return true
            val workshop = st.mode == AppMode.WORKSHOP && st.duet == null
            val base = if (workshop) pushUndo(st) else st
            val next = base.copy(solved = model, displayMesh = choice.mesh,
                sculptureRevision = st.sculptureRevision+1,
                alignment = SoftShadowProjector.evaluateLiveAlignment(model, st.rotation),
                workshopDirty = workshop || st.workshopDirty,
                workshopDraft = if (workshop) st.toWorkshopSnapshot().copy(pose = model.pose) else st.workshopDraft,
                lastExportMessage = null, lastExportFilePath = null)
            if (!_state.compareAndSet(st, next)) continue
            if (st.mode == AppMode.PUZZLE) storage?.writeString("pose_${st.currentLevel.blueprint.id}", model.pose.name)
            persistState(next)
            safeLog("Edition applied pose=${model.pose} A=${choice.iouA} B=${choice.iouB}")
            return true
        }
    }

    fun setSurface(finish: SurfaceFinish) {
        _state.update { st ->
            if (st.finish == finish || st.pendingInk) st
            else rebuildSculpture(st.copy(finish = finish), "surface=$finish")
        }
        persistState(_state.value)
    }

    fun setPrintSettings(mm: Int, cm: Int) {
        require(mm in PrintLight.sizes && cm in PrintLight.distances)
        _state.update { it.copy(printSizeMm = mm, lampDistanceCm = cm, lastExportMessage = null) }
        persistState(_state.value)
    }

    fun showProof(open: Boolean) {
        if (open) {
            cancelMagicTour(reason = "proof")
            clearInertia()
            _state.update { it.copy(proofOpen = true, showLightPaths = false, lightAEnabled = true, lightBEnabled = true,
                autoTurntable = false, morphTargetYawDeg = null) }
        } else _state.update { it.copy(proofOpen = false) }
    }

    fun startDuet(fresh: Boolean = false) {
        if (_state.value.duet != null && !fresh) return
        if (_state.value.duet == null) setMode(AppMode.WORKSHOP)
        val bp = if (fresh) null else storage?.readString("duet_draft")?.let {
            runCatching { ShadowBlueprintCodec.decode(it) }.getOrNull()
        }
        val step = DuetStep.entries.firstOrNull { it.name == bp?.id } ?: DuetStep.GOLD
        val st = _state.value.copy(
            faceA = bp?.faceA ?: SilhouetteGrid.empty(), faceB = bp?.faceB ?: SilhouetteGrid.empty(),
            faceC = null, triAxisEnabled = false, lightCEnabled = false,
            lightAEnabled = true, lightBEnabled = true, workshopDirty = true,
            rightFaceTab = WorkshopFaceTab.FACE_B, showLightPaths = false
        )
        changeTurn(rebuildSculpture(st.copy(duet = step), "duet", bp?.pose ?: RibbonPose.RISE), step)
    }

    private fun changeTurn(st: ShadowSculptUiState, step: DuetStep?) {
        strokeActive = false
        strokeCheckpointPushed = false
        val next = st.copy(duet = step, proofOpen = step == DuetStep.REVEAL,
            showLightPaths = false, lightAEnabled = true, lightBEnabled = true,
            workshopEraseMode = false, workshopMirrorX = false, lastExportMessage = null,
            undoHistory = emptyList(), redoHistory = emptyList())
        _state.value = next
        alignToIdentity()
        persistState(_state.value)
        safeLog("Duet step=$step gold=${st.faceA.filledCount()} jade=${st.faceB.filledCount()}")
    }

    fun advanceDuet() {
        val st = _state.value
        if (!st.canAdvanceDuet || strokeActive) return
        changeTurn(st, if (st.duet == DuetStep.GOLD) DuetStep.JADE else DuetStep.REVEAL)
    }

    fun previousTurn() {
        val st = _state.value
        if (st.duet == DuetStep.REVEAL) changeTurn(st, DuetStep.JADE)
        else if (st.duet == DuetStep.JADE) changeTurn(st, DuetStep.GOLD)
    }

    fun exitDuet() {
        val st = _state.value
        if (st.duet == null) return
        val solo = st.workshopDraft
        val bp = st.currentLevel.blueprint
        val c = if (solo != null) solo.faceC else bp.faceC
        val restored = st.copy(duet = null, faceA = solo?.faceA ?: bp.faceA,
            faceB = solo?.faceB ?: bp.faceB, faceC = c, triAxisEnabled = c != null,
            lightCEnabled = c != null, workshopDirty = solo != null)
        changeTurn(rebuildSculpture(restored, "duetExit", solo?.pose ?: savedPose(bp)), null)
    }

    fun setCarvingMode(mode: CarvingMode) {
        cancelMagicTour(reason = "carving")
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            if (cur.carvingMode == mode) return@update cur
            val next = rebuildSculpture(cur.copy(carvingMode = mode), reason = "carvingMode=$mode")
            persisted = next
            next
        }
        persisted?.let(::persistState)
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun toggleSculptureOnly() {
        cancelMagicTour(reason = "sculpture_only")
        val st = _state.value
        setLights(st.sculptureOnly, st.sculptureOnly, st.sculptureOnly && st.triAxisEnabled)
    }

    fun setLights(a: Boolean? = null, b: Boolean? = null, c: Boolean? = null) {
        _state.update { cur ->
            val nextA = a ?: cur.lightAEnabled
            val nextB = b ?: cur.lightBEnabled
            val nextC = c ?: cur.lightCEnabled
            safeLog("Action setLights A=$nextA B=$nextB C=$nextC")
            cur.copy(lightAEnabled = nextA, lightBEnabled = nextB, lightCEnabled = nextC,
                showLightPaths = cur.showLightPaths && (nextA || nextB))
        }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun toggleLightPaths() {
        _state.update { it.copy(showLightPaths = !it.sculptureOnly && !it.proofOpen && !it.showLightPaths) }
    }

    fun toggleTargetHints() {
        _state.update { cur -> cur.copy(showTargetHints = !cur.showTargetHints) }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun toggleTopologyDrawer(expanded: Boolean? = null) {
        _state.update { cur ->
            cur.copy(topologyDrawerExpanded = expanded ?: !cur.topologyDrawerExpanded)
        }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun toggleSoundMuted(muted: Boolean? = null) {
        var persisted: ShadowSculptUiState? = null
        var unmutedNow = false
        _state.update { cur ->
            val nextMuted = muted ?: !cur.soundMuted
            unmutedNow = !nextMuted && cur.soundMuted
            val next = cur.copy(soundMuted = nextMuted)
            persisted = next
            next
        }
        persisted?.let {
            persistState(it)
            safeLog("Action soundMuted=${it.soundMuted}")
        }
        if (unmutedNow) emitSound(GallerySoundCue.UI_SOFT_TICK, muted = false)
    }

    // -------------------------------------------------------------------------
    // Workshop Tools, Symmetry, Bresenham Stroke, Nudge & Conflict Resolution
    // -------------------------------------------------------------------------

    fun setWorkshopTool(eraseMode: Boolean? = null, brushRadius: Int? = null) {
        _state.update { cur ->
            cur.copy(
                workshopEraseMode = eraseMode ?: cur.workshopEraseMode,
                workshopBrushRadius = (brushRadius ?: cur.workshopBrushRadius).coerceIn(0, 2)
            )
        }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun toggleWorkshopMirrorX() {
        _state.update { cur -> cur.copy(workshopMirrorX = !cur.workshopMirrorX) }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    fun setRightFaceTab(tab: WorkshopFaceTab) {
        _state.update { cur -> cur.copy(rightFaceTab = tab) }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
    }

    // StateFlow coalesces intermediate ink while the worker solves a complete snapshot.
    suspend fun previewWorkshopStrokes() {
        previewWorkerActive = true
        try {
            state.collect { snapshot ->
                if (!snapshot.pendingInk) return@collect
                val preview = withContext(Dispatchers.Default) {
                    rebuildSculpture(snapshot, reason = "strokePreview")
                }
                if (_state.compareAndSet(snapshot, preview) && !strokeActive &&
                    strokeStartedCompatible && !preview.solved.compatibility.isCompatible) {
                    emitSound(GallerySoundCue.CONFLICT_WOOD_PULSE)
                }
            }
        } finally {
            previewWorkerActive = false
        }
    }

    fun beginWorkshopStroke() {
        cancelMagicTour(reason = "workshop_stroke", preserveWorkshopEdit = true)
        strokeActive = true
        strokeCheckpointPushed = false
        strokeStartedCompatible = _state.value.solved.compatibility.isCompatible
    }

    fun endWorkshopStroke() {
        val wasPushed = strokeCheckpointPushed
        val startedOk = strokeStartedCompatible
        strokeActive = false
        strokeCheckpointPushed = false
        if (wasPushed) {
            // Keep the live canvas responsive. Non-spatial callers have no preview collector.
            if (!previewWorkerActive) {
                _state.update { if (it.pendingInk) rebuildSculpture(it, reason = "strokeEnd") else it }
            }
            val st = _state.value
            persistState(st)
            if (!st.pendingInk && startedOk && !st.solved.compatibility.isCompatible) {
                emitSound(GallerySoundCue.CONFLICT_WOOD_PULSE)
            }
        }
    }

    fun undoWorkshop() {
        cancelMagicTour(reason = "undo", preserveWorkshopEdit = true)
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
            val next = rebuildSculpture(updated, reason = "undoWorkshop", pose = previous.pose)
            persisted = next
            next
        }
        persisted?.let {
            persistState(it)
            emitSound(GallerySoundCue.UI_SOFT_TICK)
        }
    }

    fun redoWorkshop() {
        cancelMagicTour(reason = "redo", preserveWorkshopEdit = true)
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
            val next = rebuildSculpture(updated, reason = "redoWorkshop", pose = restored.pose)
            persisted = next
            next
        }
        persisted?.let {
            persistState(it)
            emitSound(GallerySoundCue.UI_SOFT_TICK)
        }
    }

    fun toggleTriAxisWorkshop(enabled: Boolean) {
        if (_state.value.duet != null) return
        cancelMagicTour(reason = "tri_axis", preserveWorkshopEdit = true)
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
        persisted?.let {
            persistState(it)
            emitSound(GallerySoundCue.UI_SOFT_TICK)
        }
    }

    fun paintCell(face: Char, col: Int, rowTopDown: Int) {
        paintStrokeSegment(face, col, rowTopDown, col, rowTopDown)
    }

    fun paintStrokeSegment(face: Char, fromCol: Int, fromRowTopDown: Int, toCol: Int, toRowTopDown: Int) {
        if (!_state.value.mayEdit(face)) return
        cancelMagicTour(reason = "paint", preserveWorkshopEdit = true)
        var persistImmediately: ShadowSculptUiState? = null
        var changed = false
        var wasCompatible = true
        var nowCompatible = true
        var isErase = false

        _state.update { cur ->
            wasCompatible = cur.solved.compatibility.isCompatible
            isErase = cur.workshopEraseMode
            val filled = !cur.workshopEraseMode
            val radius = cur.workshopBrushRadius
            val mirror = cur.workshopMirrorX

            val newA = if (face == 'A') {
                cur.faceA.withBrushLine(fromCol, fromRowTopDown, toCol, toRowTopDown, radius, filled, mirror)
            } else cur.faceA
            val newB = if (face == 'B') {
                cur.faceB.withBrushLine(fromCol, fromRowTopDown, toCol, toRowTopDown, radius, filled, mirror)
            } else cur.faceB
            val newC = if (face == 'C') {
                (cur.faceC ?: SilhouetteGrid.empty(24))
                    .withBrushLine(fromCol, fromRowTopDown, toCol, toRowTopDown, radius, filled, mirror)
            } else cur.faceC

            if (newA == cur.faceA && newB == cur.faceB && newC == cur.faceC) {
                return@update cur
            }
            changed = true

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
            if (strokeActive) {
                safeLog("paint($face,$toCol,$toRowTopDown)")
                return@update updated.copy(lastExportMessage = null)
            }
            val next = rebuildSculpture(updated, reason = "paint($face,$toCol,$toRowTopDown)")
            nowCompatible = next.solved.compatibility.isCompatible
            if (!strokeActive) {
                persistImmediately = next
            }
            next
        }
        persistImmediately?.let(::persistState)
        if (changed) {
            emitSound(if (isErase) GallerySoundCue.ERASE_BRUSH else GallerySoundCue.CHISEL_TAP)
            if (!strokeActive && wasCompatible && !nowCompatible) {
                emitSound(GallerySoundCue.CONFLICT_WOOD_PULSE)
            }
        }
    }

    fun applyStamp(face: Char, grid: SilhouetteGrid, label: String) {
        if (!_state.value.mayEdit(face)) return
        cancelMagicTour(reason = "stamp", preserveWorkshopEdit = true)
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        var wasCompat = true
        _state.update { cur ->
            wasCompat = cur.solved.compatibility.isCompatible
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
        persisted?.let {
            persistState(it)
            emitSound(GallerySoundCue.CHISEL_TAP)
            if (wasCompat && !it.solved.compatibility.isCompatible) {
                emitSound(GallerySoundCue.CONFLICT_WOOD_PULSE)
            }
        }
    }

    fun nudgeFace(face: Char, dCol: Int, dRowTopDown: Int) {
        transformFace(face, "nudge($face,$dCol,$dRowTopDown)") { it.shifted(dCol, -dRowTopDown) }
    }

    fun centerFace(face: Char) {
        transformFace(face, "center($face)") { it.centered() }
    }

    fun fillFace(face: Char) = transformFace(face, "fill($face)") { it.fillEnclosed() }

    fun smoothFace(face: Char) {
        transformFace(face, "smooth($face)") { it.morphSmooth() }
    }

    fun rotateFace90(face: Char) {
        transformFace(face, "rotate90($face)") { it.rotated90CW() }
    }

    fun flipFaceHorizontal(face: Char) {
        transformFace(face, "flip($face)") { it.flippedHorizontal() }
    }

    private fun transformFace(face: Char, reason: String, op: (SilhouetteGrid) -> SilhouetteGrid) {
        if (!_state.value.mayEdit(face)) return
        cancelMagicTour(reason = reason, preserveWorkshopEdit = true)
        strokeActive = false
        strokeCheckpointPushed = false
        var persisted: ShadowSculptUiState? = null
        _state.update { cur ->
            val newA = if (face == 'A') op(cur.faceA) else cur.faceA
            val newB = if (face == 'B') op(cur.faceB) else cur.faceB
            val newC = if (face == 'C') cur.faceC?.let(op) else cur.faceC
            if (newA == cur.faceA && newB == cur.faceB && newC == cur.faceC) return@update cur

            val base = pushUndo(cur)
            val updated = when (face) {
                'A' -> base.copy(faceA = newA, workshopDirty = true)
                'B' -> base.copy(faceB = newB, workshopDirty = true)
                'C' -> base.copy(faceC = newC, workshopDirty = true)
                else -> base
            }
            val next = rebuildSculpture(updated, reason = reason)
            persisted = next
            next
        }
        persisted?.let {
            persistState(it)
            emitSound(GallerySoundCue.UI_SOFT_TICK)
        }
    }

    fun clearFace(face: Char) {
        if (!_state.value.mayEdit(face)) return
        cancelMagicTour(reason = "clear", preserveWorkshopEdit = true)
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
        persisted?.let {
            persistState(it)
            emitSound(GallerySoundCue.ERASE_BRUSH)
        }
    }

    fun autoAlignWorkshopEnvelopes() {
        val st = _state.value
        if (st.duet != null) {
            if (st.duet == DuetStep.JADE) {
                val fitted = st.fitJade() ?: return
                applyStamp('B', fitted, "fitJade")
            }
            return
        }
        cancelMagicTour(reason = "auto_align", preserveWorkshopEdit = true)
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
        persisted?.let {
            persistState(it)
            if (it.solved.compatibility.isCompatible) {
                emitSound(GallerySoundCue.AUTO_ALIGN_RESOLVE)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Export / Import (STL uses the surface and scale shown in the print proof)
    // -------------------------------------------------------------------------

    private fun writeDownload(context: Context, name: String, mime: String, bytes: ByteArray): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/ShadowSculpt")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("下载目录不可用")
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return "Download/ShadowSculpt/$name"
    }

    fun exportDuetCard(context: Context, st: ShadowSculptUiState) {
        if (st.duet != DuetStep.REVEAL) return
        val name = "duet_${DuetCard.number(st)}_${System.currentTimeMillis()}.svg"
        val path = runCatching {
            writeDownload(context, name, "image/svg+xml", DuetCard.svg(st).toByteArray())
        }.getOrNull()
        _state.update {
            if (it.printMesh !== st.printMesh) it else it.copy(lastExportFilePath = path,
                lastExportMessage = if (path != null) "已保存双影纪念卡\n$path" else "未导出纪念卡，请检查存储空间")
        }
        safeLog("DuetCard saved=${path != null} path=$path")
    }

    fun exportBinaryStl(context: Context, cur: ShadowSculptUiState = _state.value, downloads: Boolean = false): String {
        fun fail(reason: String): String {
            val msg = "未导出 STL · $reason"
            safeLog("ExportSTL valid=false reason=$reason")
            _state.update { it.copy(lastExportMessage = msg, lastExportFilePath = null) }
            return msg
        }
        if (cur.duet != null && cur.duet != DuetStep.REVEAL) return fail("请先完成双人接力")
        if (cur.pendingInk) return fail("请等笔画生成后再试")
        if (cur.solved.mesh.isEmpty) return fail("请先在两面画出有重叠高度的轮廓")
        if (!cur.solved.metrics.isPrintableSingleBody) return fail("请检查悬空碎片或相接的尖角")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val baseId = if (cur.mode == AppMode.PUZZLE) cur.currentLevel.blueprint.id else "workshop_custom"
        val printId = if (cur.duet == null) baseId else "duet_${DuetCard.number(cur)}"
        val pose = if (cur.finish == SurfaceFinish.FLOW && cur.carvingMode == CarvingMode.SCULPTED &&
            !cur.triAxisEnabled) "_${cur.solved.pose.name.lowercase(Locale.US)}" else ""
        val name = "shadowsculpt_$printId${pose}_${cur.printSizeMm}mm_$stamp.stl"
        val bytes = cur.printBytes(printId)
        val validation = StlExporter.validateBinaryStl(bytes)
        if (!validation.canExport) return fail("网格未通过单壳闭水校验")
        val path = try {
            if (downloads) {
                writeDownload(context, name, "model/stl", bytes)
            } else {
                val dir = File(context.getExternalFilesDir("exports") ?: context.filesDir, "stl").apply { mkdirs() }
                File(dir, name).apply { writeBytes(bytes) }.absolutePath
            }
        } catch (e: Exception) {
            return fail("写入失败，请检查存储空间和目录权限")
        }
        val msg = "已导出单壳闭水 STL · ${bytes.size / 1024} KB\n$path"
        safeLog(
            "ExportSTL valid=${validation.isValid} manifold=${validation.isWatertightManifold} " +
                "shells=${validation.shellCount} openEdges=${validation.openBoundaryEdgeCount} " +
                "nonManifoldEdges=${validation.nonManifoldEdgeCount} " +
                "volMm3=${"%.1f".format(Locale.US, validation.signedVolumeMm3)} " +
                "tris=${validation.triangleCount} bytes=${bytes.size} path=$path"
        )
        _state.update { it.copy(lastExportMessage = msg, lastExportFilePath = path) }
        emitSound(GallerySoundCue.AUTO_ALIGN_RESOLVE)
        return msg
    }

    fun exportBlueprintJson(context: Context): String {
        val cur = _state.value
        val dir = File(context.getExternalFilesDir("exports") ?: context.filesDir, "blueprints").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseId = if (cur.duet != null) "duet" else if (cur.mode == AppMode.PUZZLE) cur.currentLevel.blueprint.id else "workshop_custom"
        val file = File(dir, "${baseId}_$stamp.shadow.json")

        val blueprint = ShadowBlueprint(
            id = baseId,
            title = if (cur.duet != null) "双人双影纪念品" else if (cur.mode == AppMode.PUZZLE) cur.currentLevel.blueprint.title else "自定义视错觉雕塑",
            subtitle = "由 ShadowSculpt 造物工坊导出",
            gridSize = cur.faceA.size,
            carvingMode = cur.carvingMode,
            pose = cur.solved.pose,
            faceA = cur.faceA,
            faceB = cur.faceB,
            faceC = if (cur.triAxisEnabled) cur.faceC else null
        )
        val json = ShadowBlueprintCodec.encode(blueprint)
        file.writeText(json, Charsets.UTF_8)

        val decoded = ShadowBlueprintCodec.decode(file.readText(Charsets.UTF_8))
        val ok = decoded.faceA == blueprint.faceA && decoded.faceB == blueprint.faceB && decoded.pose == blueprint.pose
        val msg = "已导出蓝图 ${file.name} (${json.length} B · 校验${if (ok) "通过" else "异常"})"
        safeLog("ExportJSON ok=$ok bytes=${json.length} path=${file.absolutePath}")
        _state.update { it.copy(lastExportMessage = msg, lastExportFilePath = file.absolutePath) }
        emitSound(GallerySoundCue.UI_SOFT_TICK)
        return msg
    }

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
        if (_state.value.duet != null) return "请先退出双人创作"
        cancelMagicTour(reason = "import_json")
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
                morphTargetYawDeg = null,
                angularVelYawDegPerSec = 0f,
                angularVelPitchDegPerSec = 0f
            )
            val rebuilt = rebuildSculpture(updated, reason = "importBlueprint($sourceLabel)", pose = bp.pose)
            val msg = "已载入蓝图 $sourceLabel (${rebuilt.solved.metrics.voxelCount} 体素 · 单连通)"
            val finalState = rebuilt.copy(lastExportMessage = msg)
            persisted = finalState
            finalState
        }
        persisted?.let(::persistState)
        val finalMsg = _state.value.lastExportMessage ?: "已载入蓝图 $sourceLabel"
        safeLog("ImportJSON ok=true source=$sourceLabel vox=${_state.value.solved.metrics.voxelCount}")
        emitSound(GallerySoundCue.AUTO_ALIGN_RESOLVE)
        return finalMsg
    }

    private fun ShadowSculptUiState.toWorkshopSnapshot(): WorkshopSnapshot =
        WorkshopSnapshot(faceA, faceB, if (triAxisEnabled) faceC else null, triAxisEnabled, solved.pose)

    private fun pushUndo(cur: ShadowSculptUiState): ShadowSculptUiState =
        cur.copy(
            undoHistory = (cur.undoHistory + cur.toWorkshopSnapshot()).takeLast(MAX_UNDO_DEPTH),
            redoHistory = emptyList()
        )

    private fun rebuildSculpture(cur: ShadowSculptUiState, reason: String, pose: RibbonPose = cur.solved.pose): ShadowSculptUiState {
        val t0 = System.nanoTime()
        val solved = VisualHullSolver.solve(
            faceA = cur.faceA,
            faceB = cur.faceB,
            faceC = if (cur.triAxisEnabled) cur.faceC else null,
            carvingMode = cur.carvingMode,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
            followRibbon = cur.finish == SurfaceFinish.FLOW, pose = pose
        )
        val displayMesh = buildDisplayMesh(solved, cur.finish)
        val totalMs = (System.nanoTime() - t0) / 1_000_000.0
        val rot = Rotation3.fromYawPitchRollDeg(cur.yawDeg, cur.pitchDeg, cur.rollDeg)
        val align = SoftShadowProjector.evaluateLiveAlignment(solved, rot)
        safeLog(
            "Rebuild reason=$reason vox=${solved.metrics.voxelCount} comp=${solved.metrics.componentCount} " +
                "tris=${solved.metrics.greedyTriangleCount} aoTris=${displayMesh.triangleCount} " +
                "red=${"%.1f".format(Locale.US, solved.metrics.meshReductionRatio * 100f)}% " +
                "ms=${"%.2f".format(Locale.US, totalMs)}"
        )
        val syncedDraft = if (cur.duet == null && cur.mode == AppMode.WORKSHOP && cur.workshopDirty) {
            cur.toWorkshopSnapshot().copy(pose = pose)
        } else {
            cur.workshopDraft
        }
        return cur.copy(
            solved = solved,
            displayMesh = displayMesh,
            sculptureRevision = cur.sculptureRevision + 1L,
            alignment = align,
            lastExportMessage = null,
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
        val wasSwapped = cur.alignment.isSwapped90Locked
        val newlyUnlocked = cur.mode == AppMode.PUZZLE && align.isLocked && levelId !in cur.unlockedLevelIds
        val justSolvedTransition = cur.mode == AppMode.PUZZLE && align.isLocked && !wasLocked
        val justSwappedTransition = align.isSwapped90Locked && !wasSwapped

        // Acoustic feedback with hysteresis (zero chatter)
        if (justSolvedTransition || justSwappedTransition) {
            proximityBand = 2
            emitSound(GallerySoundCue.SHADOW_LOCK_CHORD, cur.soundMuted)
        } else if (cur.mode == AppMode.PUZZLE && !align.isLocked && !align.isSwapped90Locked) {
            val score = max(align.combinedScore, align.wallAMatchSwappedB)
            if (proximityBand < 2 && score >= 0.85f) {
                proximityBand = 2
                emitSound(GallerySoundCue.PROXIMITY_NEAR_85, cur.soundMuted)
            } else if (proximityBand < 1 && score >= 0.70f) {
                proximityBand = 1
                emitSound(GallerySoundCue.PROXIMITY_WARM_70, cur.soundMuted)
            } else if (proximityBand >= 2 && score < 0.80f) {
                proximityBand = 1
            } else if (proximityBand >= 1 && score < 0.65f) {
                proximityBand = 0
            }
        }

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
            hasSolvedScrambledOnce = cur.hasSolvedScrambledOnce || justSolvedTransition,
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
