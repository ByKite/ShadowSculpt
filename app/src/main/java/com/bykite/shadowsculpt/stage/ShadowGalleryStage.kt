package com.bykite.shadowsculpt.stage

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bykite.shadowsculpt.audio.ShadowSoundEngine
import com.bykite.shadowsculpt.shadowcore.ProjectionWall
import com.bykite.shadowsculpt.shadowcore.Rotation3
import com.bykite.shadowsculpt.shadowcore.SilhouetteGrid
import com.bykite.shadowsculpt.shadowcore.SoftShadowProjector
import com.bykite.shadowsculpt.shadowcore.VoxelMesh
import com.bykite.shadowsculpt.shadowcore.WallDirtyTracker
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.DuetStep
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.bykite.shadowsculpt.state.StageTapTarget
import com.bykite.shadowsculpt.state.TAG_SHADOW
import com.bykite.shadowsculpt.ui.GalleryPalette
import com.bykite.shadowsculpt.ui.GalleryToolbarChip
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EnvironmentLightingSettingsComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.design.windows.ToolbarDefaults
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val SHADOW_RES_FAST = 96
private const val SHADOW_RES_HQ = 256
private const val SCULPTURE_BASE_SIZE_M = 0.40f
private const val WALL_CURTAIN_SIZE_M = 0.828f
private const val WALL_FRAME_SIZE_M = 0.84f
private const val WALL_DIST_M = WALL_FRAME_SIZE_M / 2f
private const val CENTER_Y = 0.095f
private const val FLOOR_CURTAIN_SIZE_M = 0.48f
private const val GALLERY_PLAQUE_ID = "shadow_gallery_plaque"

/**
 * Center `Form.Volumetric` Museum Light Gallery Stage (v2.0).
 *
 * Features:
 * - Zero-gap 90° architectural corner with IBL + warm-key / cool-fill / back-rim 3-point lighting
 * - Procedural 256x256 PBR museum finishes (Plaster, Brushed Gilded Bronze, Celadon Ice-Crackle, Obsidian)
 *   + Nero Marquina marble plinth + baked voxel AO + micro-chamfer normals
 * - Semi-transparent volumetric spotlight cones synced to Lights A/B/C and lock celebration
 * - Dual-tier adaptive soft-penumbra shadows: 96x96 LUT interactive stagger -> 256x256 sub-pixel AA
 *   with depth-graded penumbra, 3D target-silhouette ghost contour, and lock rim glow
 * - Full Spatial Gesture Triad (Drag + Pinch Scale + Entity Tap) + inertia + magnetic settle
 * - Floating top `AttachmentPanel` curator plaque + dark obsidian two-row `Toolbar`
 */
@Composable
fun ShadowGalleryStage(
    panelsOpen: Boolean,
    showPanels: (Boolean) -> Unit
) {
    val state by ShadowSculptStore.state.collectAsState()
    val context = LocalContext.current
    val sceneHolder = remember { GallerySceneHolder() }

    var more by remember { mutableStateOf(false) }
    var restorePanels by remember { mutableStateOf(false) }
    var isScaling by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var lastGestureEndMs by remember { mutableLongStateOf(0L) }
    var lastTapDispatchMs by remember { mutableLongStateOf(0L) }
    var dragVelYaw by remember { mutableFloatStateOf(0f) }
    var dragVelPitch by remember { mutableFloatStateOf(0f) }
    var lastDragEventNs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(state.mode) {
        if (state.mode == AppMode.WORKSHOP && !state.magicTourActive && !panelsOpen) showPanels(true)
    }

    // Keep ShadowSoundEngine mute flag synced with store state
    LaunchedEffect(state.soundMuted) {
        ShadowSoundEngine.muted = state.soundMuted
    }

    // 5-beat 15-second interruptible Magic Showcase Tour driver
    LaunchedEffect(state.magicTourActive) {
        if (!state.magicTourActive) return@LaunchedEffect
        val beats = ShadowSculptStore.magicTourBeats
        for (idx in beats.indices) {
            if (!ShadowSculptStore.state.value.magicTourActive) return@LaunchedEffect
            if (idx > 0) {
                ShadowSculptStore.applyMagicTourBeat(beats[idx].stepIndex)
            }
            delay(beats[idx].durationMs)
        }
        if (ShadowSculptStore.state.value.magicTourActive) {
            ShadowSculptStore.cancelMagicTour(reason = "completed", completed = true)
        }
    }

    // Smooth animation driver for 90° Magic Morph, gallery turntable, and damped rotational inertia
    val animActive = state.autoTurntable || state.morphTargetYawDeg != null || state.hasActiveInertia
    LaunchedEffect(animActive) {
        if (!animActive) return@LaunchedEffect
        var lastNs = System.nanoTime()
        while (true) {
            val nowNs = withFrameNanos { it }
            val dtSec = ((nowNs - lastNs) / 1_000_000_000.0).toFloat().coerceIn(0.005f, 0.08f)
            lastNs = nowNs
            ShadowSculptStore.stepAnimationFrame(dtSec)
        }
    }

    // Trailing-edge settle promotes walls cleanly to 256x256 anti-aliased HQ shadows (deduplicated by WallDirtyTracker)
    val isMoving = isDragging || isScaling || animActive
    LaunchedEffect(
        isMoving,
        state.sculptureRevision,
        state.yawDeg,
        state.pitchDeg,
        state.rollDeg,
        state.sculptureScale,
        state.lightAEnabled,
        state.lightBEnabled,
        state.lightCEnabled,
        state.showTargetHints,
        state.proofOpen,
        state.printSizeMm,
        state.lampDistanceCm,
        state.mode
    ) {
        if (isMoving) return@LaunchedEffect
        delay(110L)
        sceneHolder.syncFromState(ShadowSculptStore.state.value, interactive = false)
    }

    LaunchedEffect(Unit) { ShadowSculptStore.previewWorkshopStrokes() }
    LaunchedEffect(sceneHolder) { sceneHolder.processShadows() }

    DisposableEffect(Unit) {
        onDispose {
            sceneHolder.releaseAll()
            ShadowSoundEngine.release()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                // 1. Native Spatial Drag (Controller Ray / Eye-Hand)
                .pointerInput(Unit) {
                    detectSpatialDragGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onDragStart = { _, startVal ->
                            if (isScaling) return@detectSpatialDragGesture
                            isDragging = true
                            dragVelYaw = 0f
                            dragVelPitch = 0f
                            lastDragEventNs = System.nanoTime()
                            ShadowSculptStore.cancelMagicTour(reason = "spatial_drag")
                            ShadowSculptStore.beginGrab()
                            Log.e(
                                TAG_SHADOW,
                                "INPUT_EVENT src=spatial_drag phase=start entity=${startVal.targetEntity?.getName() ?: "any"}"
                            )
                        },
                        onDrag = { dragValue ->
                            if (isScaling) return@detectSpatialDragGesture
                            val nowNs = System.nanoTime()
                            val dt = ((nowNs - lastDragEventNs) / 1e9f).coerceIn(0.008f, 0.1f)
                            lastDragEventNs = nowNs
                            val dy = dragValue.dragAmount.x * 260f
                            val dp = -dragValue.dragAmount.y * 200f
                            dragVelYaw = dragVelYaw * 0.45f + (dy / dt) * 0.55f
                            dragVelPitch = dragVelPitch * 0.45f + (dp / dt) * 0.55f
                            ShadowSculptStore.rotateByDelta(deltaYawDeg = dy, deltaPitchDeg = dp)
                        },
                        onDragEnd = {
                            isDragging = false
                            lastGestureEndMs = SystemClock.uptimeMillis()
                            if (!isScaling) ShadowSculptStore.onDragReleased(
                                dragVelYaw, dragVelPitch, (System.nanoTime() - lastDragEventNs) / 1_000_000L
                            )
                            val st = ShadowSculptStore.state.value
                            Log.e(
                                TAG_SHADOW,
                                String.format(
                                    Locale.US,
                                    "INPUT_EVENT src=spatial_drag phase=end yaw=%.1f pitch=%.1f locked=%s swap90=%s",
                                    st.yawDeg, st.pitchDeg, st.alignment.isLocked, st.alignment.isSwapped90Locked
                                )
                            )
                        },
                        onDragCancel = {
                            isDragging = false
                            lastGestureEndMs = SystemClock.uptimeMillis()
                            ShadowSculptStore.clearInertia()
                        }
                    )
                }
                // 2. Native Spatial Pinch Scale (0.65x..1.50x)
                .pointerInput(Unit) {
                    detectSpatialScaleGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onScaleStart = {
                            isScaling = true
                            isDragging = false
                            ShadowSculptStore.cancelMagicTour(reason = "spatial_scale")
                            ShadowSculptStore.beginGrab()
                            Log.e(TAG_SHADOW, "INPUT_EVENT src=spatial_scale phase=start")
                        },
                        onScale = { scaleValue ->
                            ShadowSculptStore.adjustScale(scaleValue.scaleValue)
                        },
                        onScaleEnd = {
                            isScaling = false
                            lastGestureEndMs = SystemClock.uptimeMillis()
                            Log.e(
                                TAG_SHADOW,
                                String.format(
                                    Locale.US,
                                    "INPUT_EVENT src=spatial_scale phase=end scale=%.2f",
                                    ShadowSculptStore.state.value.sculptureScale
                                )
                            )
                        }
                    )
                }
                // 3. Native Spatial Tap (Sculpture -> 90° Morph, Walls -> Spotlight Toggle)
                .pointerInput(Unit) {
                    detectSpatialTapGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any()
                    ) { tapValue ->
                        val nowMs = SystemClock.uptimeMillis()
                        if (isScaling || isDragging || nowMs - lastGestureEndMs < 180L || nowMs - lastTapDispatchMs < 260L) {
                            return@detectSpatialTapGesture
                        }
                        lastTapDispatchMs = nowMs
                        val hitName = tapValue.targetEntity?.getName() ?: "hero_sculpture"
                        val target = when (hitName) {
                            "curtain_wall_a" -> StageTapTarget.WALL_A
                            "curtain_wall_b" -> StageTapTarget.WALL_B
                            "curtain_wall_c" -> StageTapTarget.WALL_C
                            else -> StageTapTarget.SCULPTURE
                        }
                        Log.e(TAG_SHADOW, "INPUT_EVENT src=spatial_tap target=${target.name} entity=$hitName")
                        ShadowSculptStore.onStageEntityTapped(target)
                    }
                }
                // 4. 2D Pointer Tap Fallback (controller ray / emulator click when SpatialTap doesn't hit collider)
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val nowMs = SystemClock.uptimeMillis()
                        if (isScaling || isDragging || nowMs - lastGestureEndMs < 180L || nowMs - lastTapDispatchMs < 260L) {
                            return@detectTapGestures
                        }
                        lastTapDispatchMs = nowMs
                        val nx = if (size.width > 0) pos.x / size.width else 0.5f
                        val ny = if (size.height > 0) pos.y / size.height else 0.5f
                        val target = when {
                            ShadowSculptStore.state.value.sculptureOnly || (ny in 0.25f..0.72f && nx in 0.36f..0.64f) -> StageTapTarget.SCULPTURE
                            ny in 0.22f..0.68f && nx < 0.36f -> StageTapTarget.WALL_A
                            ny in 0.22f..0.68f && nx > 0.64f -> StageTapTarget.WALL_B
                            else -> StageTapTarget.SCULPTURE
                        }
                        Log.e(TAG_SHADOW, "INPUT_EVENT src=pointer_tap target=${target.name}")
                        ShadowSculptStore.onStageEntityTapped(target)
                    }
                }
                // 5. 2D Pointer Drag Fallback (emulator controller / eye_hand / mouse drag)
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            if (isScaling) return@detectDragGestures
                            isDragging = true
                            dragVelYaw = 0f
                            dragVelPitch = 0f
                            lastDragEventNs = System.nanoTime()
                            ShadowSculptStore.cancelMagicTour(reason = "pointer_drag")
                            ShadowSculptStore.beginGrab()
                            Log.e(TAG_SHADOW, "INPUT_EVENT src=pointer_drag phase=start")
                        },
                        onDragEnd = {
                            isDragging = false
                            lastGestureEndMs = SystemClock.uptimeMillis()
                            if (!isScaling) ShadowSculptStore.onDragReleased(
                                dragVelYaw, dragVelPitch, (System.nanoTime() - lastDragEventNs) / 1_000_000L
                            )
                            val st = ShadowSculptStore.state.value
                            Log.e(
                                TAG_SHADOW,
                                String.format(
                                    Locale.US,
                                    "INPUT_EVENT src=pointer_drag phase=end yaw=%.1f pitch=%.1f locked=%s swap90=%s",
                                    st.yawDeg, st.pitchDeg, st.alignment.isLocked, st.alignment.isSwapped90Locked
                                )
                            )
                        },
                        onDragCancel = {
                            isDragging = false
                            lastGestureEndMs = SystemClock.uptimeMillis()
                            ShadowSculptStore.clearInertia()
                        }
                    ) { change, dragAmount ->
                        if (isScaling) return@detectDragGestures
                        change.consume()
                        val nowNs = System.nanoTime()
                        val dt = ((nowNs - lastDragEventNs) / 1e9f).coerceIn(0.008f, 0.1f)
                        lastDragEventNs = nowNs
                        // Default PICO 6.3 ray sweep (about 660 x 420 px) should undo the 42° / 20° scramble.
                        val dy = dragAmount.x * 0.064f
                        val dp = -dragAmount.y * 0.048f
                        dragVelYaw = dragVelYaw * 0.45f + (dy / dt) * 0.55f
                        dragVelPitch = dragVelPitch * 0.45f + (dp / dt) * 0.55f
                        ShadowSculptStore.rotateByDelta(deltaYawDeg = dy, deltaPitchDeg = dp)
                    }
                },
            initial = { content, attachments ->
                try {
                    sceneHolder.buildScene(content, attachments.entity(GALLERY_PLAQUE_ID), ShadowSculptStore.state.value)
                    Log.e(TAG_SHADOW, "SpatialView v2.0 museum gallery stage ready")
                } catch (t: Throwable) {
                    Log.e(TAG_SHADOW, "SpatialView initial scene error: ${t.message}", t)
                }
            },
            update = { _, _ ->
                sceneHolder.syncFromState(state, interactive = isMoving || (state.mode == AppMode.WORKSHOP && !state.proofOpen))
            },
            attachments = {
                AttachmentPanel(id = GALLERY_PLAQUE_ID) {
                    GalleryStagePlaque(state)
                }
            }
        )

        // Obsidian 2-Row Museum Floating Toolbar
        Toolbar(
            contentConfiguration = ToolbarDefaults.contentConfiguration(
                enableMaterial = false,
                backgroundColor = Color(0xF0151319),
                cornerSize = 18.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = "选展品",
                        selected = state.mode == AppMode.PUZZLE,
                        accent = GalleryPalette.ChampagneGold,
                        semanticId = "toolbar_mode_puzzle",
                        onClick = { ShadowSculptStore.setMode(AppMode.PUZZLE); showPanels(true) }
                    )
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = "亲手创作",
                        selected = state.mode == AppMode.WORKSHOP && state.duet == null,
                        accent = GalleryPalette.CeladonJade,
                        semanticId = "toolbar_mode_workshop",
                        onClick = {
                            if (state.mode == AppMode.WORKSHOP) {
                                ShadowSculptStore.exitDuet()
                                ShadowSculptStore.showProof(false)
                                if (!panelsOpen) showPanels(true)
                            } else ShadowSculptStore.setMode(AppMode.WORKSHOP)
                        }
                    )
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = "双人双影",
                        selected = state.duet != null,
                        accent = GalleryPalette.ChampagneGold,
                        semanticId = "toolbar_duet",
                        onClick = {
                            ShadowSculptStore.startDuet()
                            if (state.mode == AppMode.WORKSHOP && !panelsOpen) showPanels(true)
                        }
                    )
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = if (state.magicTourActive) "停导览 ${state.magicTourStep}/5" else "15秒导览",
                        selected = state.magicTourActive,
                        accent = GalleryPalette.ChampagneGold,
                        primaryFilled = !state.magicTourActive,
                        semanticId = "toolbar_tour_15s",
                        onClick = { ShadowSculptStore.toggleMagicTour() }
                    )
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = "转 90° 变影",
                        selected = state.alignment.isSwapped90Locked,
                        accent = GalleryPalette.ChampagneGold,
                        semanticId = "toolbar_morph_90",
                        onClick = { ShadowSculptStore.triggerMagicMorph90() }
                    )
                    GalleryToolbarChip(
                        label = if (state.sculptureOnly) "恢复投影" else "只看雕塑",
                        selected = state.sculptureOnly,
                        semanticId = "toolbar_sculpture_only",
                        onClick = {
                            val hide = !state.sculptureOnly
                            ShadowSculptStore.toggleSculptureOnly()
                            if (hide) {
                                restorePanels = panelsOpen
                                if (panelsOpen) showPanels(false)
                            } else {
                                if (restorePanels && !panelsOpen) showPanels(true)
                                restorePanels = false
                            }
                            more = false
                        }
                    )
                    if (panelsOpen) GalleryToolbarChip(
                        label = "收起双窗",
                        selected = false,
                        semanticId = "toolbar_panels",
                        onClick = { showPanels(false); more = false }
                    )
                    GalleryToolbarChip(
                        label = if (more) "收起" else if (state.sculptureOnly) "材质与旋转" else "更多",
                        selected = more,
                        semanticId = "toolbar_more",
                        onClick = { more = !more }
                    )
                }
                if (more) Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = if (state.showLightPaths) "隐藏光路" else "看光路",
                        enabled = !state.proofOpen,
                        selected = state.showLightPaths,
                        semanticId = "toolbar_light_paths",
                        onClick = { ShadowSculptStore.toggleLightPaths() }
                    )
                    GalleryToolbarChip(
                        label = "对准 0°",
                        selected = state.alignment.isLocked,
                        accent = GalleryPalette.EmeraldValid,
                        semanticId = "toolbar_align_0",
                        onClick = { ShadowSculptStore.alignToIdentity() }
                    )
                    if (!state.sculptureOnly) GalleryToolbarChip(
                        label = "打乱寻影",
                        selected = false,
                        accent = GalleryPalette.TerracottaAlert,
                        semanticId = "toolbar_scramble",
                        onClick = { ShadowSculptStore.scrambleCurrentLevel() }
                    )
                    GalleryToolbarChip(
                        label = if (state.autoTurntable) "停转" else "慢展自转",
                        selected = state.autoTurntable,
                        accent = GalleryPalette.LunarSilver,
                        semanticId = "toolbar_turntable",
                        onClick = { ShadowSculptStore.toggleAutoTurntable() }
                    )
                    GalleryToolbarChip(
                        label = "材质: ${state.materialPreset.labelZh}",
                        selected = false,
                        accent = GalleryPalette.ChampagneGold,
                        semanticId = "toolbar_material",
                        onClick = {
                            val entries = GalleryMaterialPreset.entries
                            val next = entries[(state.materialPreset.ordinal + 1) % entries.size]
                            ShadowSculptStore.setMaterial(next)
                        }
                    )
                    GalleryToolbarChip(
                        label = if (state.soundMuted) "声景静音" else "声景开",
                        selected = !state.soundMuted,
                        accent = GalleryPalette.CeladonJade,
                        semanticId = "toolbar_sound",
                        onClick = {
                            ShadowSculptStore.toggleSoundMuted()
                            ShadowSoundEngine.muted = ShadowSculptStore.state.value.soundMuted
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun GalleryStagePlaque(state: ShadowSculptUiState) {
    val borderColor = when {
        state.magicTourActive -> GalleryPalette.ChampagneGold
        state.alignment.isLocked || state.alignment.isSwapped90Locked -> GalleryPalette.ChampagneGold
        else -> GalleryPalette.HairlineBorder
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEB151319))
            .border(1.2.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            state.magicTourActive -> {
                Text(
                    text = "✦ ${state.magicTourCaptionZh ?: "光影魔术导览中"}",
                    color = GalleryPalette.ChampagneGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(GalleryPalette.GalleryCardElevated)
                        .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(10.dp))
                        .semantics { contentDescription = "tour_skip" }
                        .clickable { ShadowSculptStore.cancelMagicTour(reason = "skip_button") }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(text = "跳过", color = GalleryPalette.AlabasterText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            state.proofOpen -> {
                Text("双幕试光   /   灯距 ${state.lampDistanceCm} cm   ·   设计边长 ${state.printSizeMm} mm",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = GalleryPalette.ChampagneGold)
            }

            state.showLightPaths && !state.solved.mesh.isEmpty -> {
                Text(
                    text = "拖转雕塑，追踪同一点在两面墙上的位置",
                    color = GalleryPalette.AlabasterText,
                    fontSize = 14.sp
                )
            }

            state.mode == AppMode.WORKSHOP -> {
                val m = state.solved.metrics
                val statusLabel = when {
                    state.pendingInk -> "正在雕琢…"
                    state.duet == DuetStep.GOLD -> "第一位 · 在左窗画出金影，再交给搭档"
                    state.duet == DuetStep.JADE -> "第二位 · 在左窗画青影，右窗核对高度"
                    state.duet == DuetStep.REVEAL -> "双人双影   /   轻点换影，右窗试光"
                    state.faceA.isEmpty() -> "在左窗画出第一道轮廓"
                    state.faceB.isEmpty() -> "在右窗画出第二道轮廓"
                    !state.solved.compatibility.isCompatible -> "两面轮廓有冲突 · 点「一键对齐包络」"
                    !m.isPrintableSingleBody -> "检查轮廓中的孤点与尖角"
                    m.externalBridgeVoxelCount > 0 -> "已连接分离的部分 · 核对画板上的补影"
                    else -> "双窗作画 · 拖动观察 · 右窗导出 STL"
                }
                Text(
                    text = statusLabel,
                    color = if (state.solved.compatibility.isCompatible) GalleryPalette.CeladonJade else GalleryPalette.TerracottaAlert,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            state.alignment.isSwapped90Locked -> {
                Text(
                    text = "${state.currentLevel.blueprint.title}     /     影子已换位",
                    color = GalleryPalette.ChampagneGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            state.alignment.isLocked -> {
                val idxStr = String.format(Locale.US, "%02d", state.currentLevelIndex + 1)
                Text(
                    text = "$idxStr   ${state.currentLevel.blueprint.title}     /     轻点变影，按住拖转",
                    color = GalleryPalette.ChampagneGold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            !state.hasSolvedScrambledOnce && !state.onboardingDismissed -> {
                val yawDiff = (-state.yawDeg).roundToInt()
                val pitchDiff = (-state.pitchDeg).roundToInt()
                val dirHint = buildString {
                    if (abs(yawDiff) >= 4) append(if (yawDiff > 0) "→ 右拖 ${yawDiff}°" else "← 左拖 ${-yawDiff}°")
                    if (abs(pitchDiff) >= 4) {
                        if (isNotEmpty()) append(" · ")
                        append(if (pitchDiff > 0) "↑ 上抬 ${pitchDiff}°" else "↓ 下压 ${-pitchDiff}°")
                    }
                    if (isEmpty()) append("微调即可磁吸锁定")
                }
                val pct = (state.alignment.combinedScore * 100f).toInt()
                Text(
                    text = "寻影指引：$dirHint（贴合 $pct% · 对准光幕细丝轮廓）",
                    color = if (pct >= 80) GalleryPalette.ChampagneGold else GalleryPalette.AlabasterText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            else -> {
                val aPct = (state.alignment.wallAMatchA * 100f).toInt()
                val bPct = (state.alignment.wallBMatchB * 100f).toInt()
                val cSuffix = state.alignment.wallCMatchC?.let { " · C ${(it * 100f).toInt()}%" } ?: ""
                Text(
                    text = "${state.currentLevel.blueprint.title} · 贴合 A $aPct% · B $bPct%$cSuffix",
                    color = GalleryPalette.AlabasterText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Holds persistent ECS entities, procedural PBR materials, volumetric light beams, and
 * dual-tier zero-allocation double-buffered shadow curtains with per-wall dirty tracking.
 */
private class GallerySceneHolder {
    private var initialized = false
    private val ownedResources = mutableListOf<Resource>()
    private val ownedEntities = mutableListOf<Entity>()
    private var plaqueEntity: Entity? = null

    private lateinit var materialBank: GalleryProceduralMaterials

    private var sculpturePivot: Entity? = null
    private var sculptureEntity: ModelEntity? = null
    private var sculptureMeshRes: MeshResource? = null

    private var lockRingMat: PhysicallyBasedMaterial? = null
    private lateinit var projectionRig: Entity
    private var lampCGroup: Entity? = null
    private var lampCArmEntity: ModelEntity? = null
    private var wallCEntity: ModelEntity? = null
    private var beamAEntity: ModelEntity? = null
    private var beamBEntity: ModelEntity? = null
    private var beamCEntity: ModelEntity? = null

    private lateinit var pathA: ModelEntity
    private lateinit var pathB: ModelEntity
    private lateinit var markerA: ModelEntity
    private lateinit var markerB: ModelEntity
    private lateinit var origin: ModelEntity

    private var wallAMat: UnlitMaterial? = null
    private var wallBMat: UnlitMaterial? = null
    private var wallCMat: UnlitMaterial? = null

    private val sharedScratch = SharedShadowScratch(SHADOW_RES_HQ)
    private val wallABuffer = DualTierWallChannel(ProjectionWall.WALL_A_AMBER, sharedScratch)
    private val wallBBuffer = DualTierWallChannel(ProjectionWall.WALL_B_CELADON, sharedScratch)
    private val wallCBuffer = DualTierWallChannel(ProjectionWall.WALL_C_LUNAR, sharedScratch)
    private val dirtyTracker = WallDirtyTracker()
    private val shadowFrames = Channel<Pair<ShadowSculptUiState, Boolean>>(Channel.CONFLATED)

    private var cachedOutlineRev = -1L
    private var outlineA: SilhouetteGrid? = null
    private var outlineB: SilhouetteGrid? = null
    private var outlineC: SilhouetteGrid? = null

    private var lastMeshRevision = -1L
    private var lastMaterial: GalleryMaterialPreset? = null
    private var lastLockRingState: Boolean? = null
    private var lastFastUploadMs = 0L

    private fun <T : Resource> trackGlobal(res: T): T {
        res.toGlobal()
        ownedResources.add(res)
        return res
    }

    private fun <T : Entity> trackEntity(entity: T): T {
        ownedEntities.add(entity)
        return entity
    }

    fun buildScene(
        content: com.pico.spatial.core.container.SpatialViewContent,
        plaque: Entity?,
        initialState: ShadowSculptUiState
    ) {
        if (initialized) return

        materialBank = GalleryProceduralMaterials { ownedResources.add(it) }

        // 1. IBL environment lighting so brushed bronze / celadon / obsidian catch rich reflections
        val envLight = trackEntity(
            Entity().apply {
                setName("gallery_env_light")
                components.set(EnvironmentLightingSettingsComponent(0.86f))
            }
        )
        content.addEntity(envLight)

        // 2. Floating top curatorial plaque (AttachmentPanel)
        if (plaque != null) {
            plaque.components.get(TransformComponent::class.java)?.apply {
                setPosition(Vector3(0f, 0.462f, 0.19f))
                setScaleVector(Vector3(1.55f, 1.55f, 1.55f))
            }
            content.addEntity(plaque)
            plaqueEntity = plaque
        }

        val stageRoot = trackEntity(
            Entity().apply {
                setName("shadow_stage_root")
                components.set(
                    TransformComponent(
                        Vector3(0f, -0.055f, 0.10f),
                        Quat.identity(),
                        Vector3.ONE
                    )
                )
            }
        )
        content.addEntity(stageRoot)

        // 3. True Studio 3-Point Rig: Warm Front-Left Key + Cool Right Grazing Fill + True Back-Top Rim (-Z)
        val keyLight = trackEntity(
            Entity().apply {
                setName("gallery_key_light")
                components.set(
                    TransformComponent(
                        Vector3(-0.6f, 0.85f, 0.7f),
                        EulerAngles(-42f, -34f, 0f),
                        Vector3.ONE
                    )
                )
                components.set(DirectionalLightComponent(Color4(1.0f, 0.82f, 0.58f, 1.0f), 3.65f, false))
            }
        )
        stageRoot.addChild(keyLight)

        val fillLight = trackEntity(
            Entity().apply {
                setName("gallery_fill_light")
                components.set(
                    TransformComponent(
                        Vector3(0.75f, 0.32f, 0.25f),
                        EulerAngles(-16f, 62f, 0f),
                        Vector3.ONE
                    )
                )
                components.set(DirectionalLightComponent(Color4(0.24f, 0.80f, 1.0f, 1.0f), 1.85f, false))
            }
        )
        stageRoot.addChild(fillLight)

        val rimLight = trackEntity(
            Entity().apply {
                setName("gallery_rim_light")
                components.set(
                    TransformComponent(
                        Vector3(0f, 0.56f, -0.44f),
                        Quat.identity(),
                        Vector3.ONE
                    )
                )
                components.set(PointLightComponent(Color4(1.0f, 0.76f, 0.42f, 1.0f), 3.4f, 2.8f))
            }
        )
        stageRoot.addChild(rimLight)

        // 4. Zero-Gap 90° Gallery Corner rotated +45° around Y
        val cornerRot = Rotation3.fromYawPitchRollDeg(45f, 0f, 0f)
        val cornerGroup = trackEntity(
            Entity().apply {
                setName("gallery_corner_90")
                components.set(
                    TransformComponent(
                        Vector3(0f, 0f, 0f),
                        Quat(cornerRot.x, cornerRot.y, cornerRot.z, cornerRot.w),
                        Vector3.ONE
                    )
                )
            }
        )
        stageRoot.addChild(cornerGroup)
        projectionRig = trackEntity(Entity().apply {
            setName("projection_rig")
            components.set(TransformComponent(Vector3.ZERO, Quat.identity(), Vector3.ONE))
        })
        cornerGroup.addChild(projectionRig)

        val obsidianFrameMat = createSimplePbrMaterial(0x16151A, roughness = 0.40f, metallic = 0.24f)
        val brushedBrassMat = createSimplePbrMaterial(0xC29A52, roughness = 0.28f, metallic = 0.68f)
        val ringMat = createSimplePbrMaterial(0xB8914A, roughness = 0.24f, metallic = 0.72f)
        lockRingMat = ringMat

        val plinthY = -0.315f
        val colliderPhysMat = trackGlobal(PhysicsMaterialResource())
        val wallColliderShape = trackGlobal(ShapeResource.createBox(Vector3(WALL_CURTAIN_SIZE_M, WALL_CURTAIN_SIZE_M, 0.024f)))
        val floorColliderShape = trackGlobal(ShapeResource.createBox(Vector3(FLOOR_CURTAIN_SIZE_M, FLOOR_CURTAIN_SIZE_M, 0.024f)))

        // Wall A (Back-Left in viewer space, at local Z = -WALL_DIST_M, facing +Z)
        val curtainQuadMesh = trackGlobal(createCurtainQuadMesh(WALL_CURTAIN_SIZE_M, WALL_CURTAIN_SIZE_M, flipV = false))
        val wallAMaterial = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4.WHITE)
                setCullingMode(MaterialCullingMode.NONE)
                setApplyToneMapping(false)
            }
        )
        wallAMat = wallAMaterial

        val wallAEntity = trackEntity(
            ModelEntity(curtainQuadMesh, wallAMaterial).apply {
                setName("curtain_wall_a")
                components.set(TransformComponent(Vector3(0f, CENTER_Y, -WALL_DIST_M), Quat.identity(), Vector3.ONE))
                components.set(InteractableComponent())
                components.set(CollisionComponent(listOf(wallColliderShape), colliderPhysMat))
            }
        )
        projectionRig.addChild(wallAEntity)

        // Frames meet at the corner seam.
        val wallFrameMesh = trackGlobal(
            MeshResource.createBox(Vector3(WALL_FRAME_SIZE_M, WALL_FRAME_SIZE_M, 0.024f), 0.006f)
        )
        val wallAFrame = trackEntity(
            ModelEntity(wallFrameMesh, obsidianFrameMat).apply {
                setName("frame_wall_a")
                components.set(TransformComponent(Vector3(0f, CENTER_Y, -WALL_DIST_M - 0.015f), Quat.identity(), Vector3.ONE))
            }
        )
        projectionRig.addChild(wallAFrame)

        // Wall B (Back-Right in viewer space, at local X = +WALL_DIST_M, facing -X via Ry(-90°))
        val wallBMaterial = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4.WHITE)
                setCullingMode(MaterialCullingMode.NONE)
                setApplyToneMapping(false)
            }
        )
        wallBMat = wallBMaterial
        val rotWallB = Rotation3.fromYawPitchRollDeg(-90f, 0f, 0f)
        val qWallB = Quat(rotWallB.x, rotWallB.y, rotWallB.z, rotWallB.w)

        val wallBEntity = trackEntity(
            ModelEntity(curtainQuadMesh, wallBMaterial).apply {
                setName("curtain_wall_b")
                components.set(TransformComponent(Vector3(WALL_DIST_M, CENTER_Y, 0f), qWallB, Vector3.ONE))
                components.set(InteractableComponent())
                components.set(CollisionComponent(listOf(wallColliderShape), colliderPhysMat))
            }
        )
        projectionRig.addChild(wallBEntity)

        val wallBFrame = trackEntity(
            ModelEntity(wallFrameMesh, obsidianFrameMat).apply {
                setName("frame_wall_b")
                components.set(TransformComponent(Vector3(WALL_DIST_M + 0.015f, CENTER_Y, 0f), qWallB, Vector3.ONE))
            }
        )
        projectionRig.addChild(wallBFrame)

        // Recessed Obsidian Architectural Corner Joint (zero bright metallic center seam)
        val seamMesh = trackGlobal(MeshResource.createBox(Vector3(0.036f, WALL_FRAME_SIZE_M + 0.008f, 0.036f), 0.004f))
        val seamColumn = trackEntity(
            ModelEntity(seamMesh, obsidianFrameMat).apply {
                setName("gallery_corner_seam")
                components.set(
                    TransformComponent(
                        Vector3(WALL_DIST_M + 0.014f, CENTER_Y, -WALL_DIST_M - 0.014f),
                        Quat.identity(),
                        Vector3.ONE
                    )
                )
            }
        )
        projectionRig.addChild(seamColumn)

        // 5. Nero Marquina Marble Plinth + Golden Lock Ring + Cardinal 0°/90° Brass Markers
        val plinthMesh = trackGlobal(MeshResource.createCylinder(0.040f, 0.365f))
        val plinthEntity = trackEntity(
            ModelEntity(plinthMesh, materialBank.plinthMarbleMaterial).apply {
                setName("gallery_plinth")
                components.set(TransformComponent(Vector3(0f, plinthY, 0f), Quat.identity(), Vector3.ONE))
            }
        )
        cornerGroup.addChild(plinthEntity)

        // PICO createTorus(outerRingRadius, innerHoleRadius)
        val lockRingMesh = trackGlobal(MeshResource.createTorus(0.371f, 0.363f))
        val lockRingEntity = trackEntity(
            ModelEntity(lockRingMesh, ringMat).apply {
                setName("gallery_lock_ring")
                components.set(TransformComponent(Vector3(0f, plinthY + 0.018f, 0f), Quat.identity(), Vector3.ONE))
            }
        )
        cornerGroup.addChild(lockRingEntity)

        // Cardinal compass brass studs around plinth rim
        val studMesh = trackGlobal(MeshResource.createSphere(0.009f))
        val cardinalPts = listOf(
            Vector3(0f, plinthY + 0.024f, 0.352f),
            Vector3(0.352f, plinthY + 0.024f, 0f),
            Vector3(0f, plinthY + 0.024f, -0.352f),
            Vector3(-0.352f, plinthY + 0.024f, 0f)
        )
        cardinalPts.forEachIndexed { i, pt ->
            cornerGroup.addChild(
                trackEntity(
                    ModelEntity(studMesh, brushedBrassMat).apply {
                        setName("plinth_cardinal_$i")
                        components.set(TransformComponent(pt, Quat.identity(), Vector3.ONE))
                    }
                )
            )
        }

        // Floor Wall C (facing +Y via Rx(-90°))
        val floorQuadMesh = trackGlobal(createCurtainQuadMesh(FLOOR_CURTAIN_SIZE_M, FLOOR_CURTAIN_SIZE_M, flipV = true))
        val wallCMaterial = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4.WHITE)
                setCullingMode(MaterialCullingMode.NONE)
                setApplyToneMapping(false)
            }
        )
        wallCMat = wallCMaterial
        val rotWallC = Rotation3.fromAxisAngleDeg(1f, 0f, 0f, -90f)
        val floorEntity = trackEntity(
            ModelEntity(floorQuadMesh, wallCMaterial).apply {
                setName("curtain_wall_c")
                components.set(
                    TransformComponent(
                        Vector3(0f, plinthY + 0.023f, 0f),
                        Quat(rotWallC.x, rotWallC.y, rotWallC.z, rotWallC.w),
                        Vector3.ONE
                    )
                )
                components.set(InteractableComponent())
                components.set(CollisionComponent(listOf(floorColliderShape), colliderPhysMat))
            }
        )
        projectionRig.addChild(floorEntity)
        wallCEntity = floorEntity

        // 6. Architectural Mounted Spotlights + Stanchions + Cantilevered Arm for Overhead Lamp C
        val lampBodyMesh = trackGlobal(MeshResource.createCone(0.048f, 0.020f))
        val lensMesh = trackGlobal(MeshResource.createSphere(0.013f))
        val stanchionMesh = trackGlobal(MeshResource.createCylinder(0.042f, 0.008f))
        val amberLensMat = trackGlobal(UnlitMaterial.create(BlendingMode.OPAQUE).apply { setBaseColor(color4FromHex(0xFFE5AD)) })
        val celadonLensMat = trackGlobal(UnlitMaterial.create(BlendingMode.OPAQUE).apply { setBaseColor(color4FromHex(0x9EF5EC)) })
        val lunarLensMat = trackGlobal(UnlitMaterial.create(BlendingMode.OPAQUE).apply { setBaseColor(color4FromHex(0xD2DFFC)) })

        val line = trackGlobal(MeshResource.createBox(Vector3.ONE, 0f))
        val dot = trackGlobal(MeshResource.createSphere(0.009f))
        fun guide(mesh: MeshResource, material: UnlitMaterial) =
            trackEntity(ModelEntity(mesh, material).apply {
                components.set(TransformComponent(Vector3.ZERO, Quat.identity(), Vector3.ONE))
                enabled = false
            }).also { projectionRig.addChild(it) }
        pathA = guide(line, amberLensMat)
        pathB = guide(line, celadonLensMat)
        markerA = guide(dot, amberLensMat)
        markerB = guide(dot, celadonLensMat)
        origin = guide(dot, lunarLensMat)

        val lampAPos = Vector3(0f, plinthY + 0.046f, 0.405f)
        val lampBPos = Vector3(-0.405f, plinthY + 0.046f, 0f)
        val lampCPos = Vector3(0f, CENTER_Y + 0.375f, 0f)

        addSpotlightFixture(
            parent = projectionRig, name = "spotlight_a", pos = lampAPos,
            rot = Rotation3.fromAxisAngleDeg(1f, 0f, 0f, 108f),
            bodyMesh = lampBodyMesh, bodyMat = brushedBrassMat, lensMesh = lensMesh, lensMat = amberLensMat
        )
        projectionRig.addChild(
            trackEntity(
                ModelEntity(stanchionMesh, brushedBrassMat).apply {
                    setName("stanchion_a")
                    components.set(TransformComponent(Vector3(0f, plinthY + 0.020f, 0.405f), Quat.identity(), Vector3.ONE))
                }
            )
        )

        addSpotlightFixture(
            parent = projectionRig, name = "spotlight_b", pos = lampBPos,
            rot = Rotation3.fromAxisAngleDeg(0f, 0f, 1f, 108f),
            bodyMesh = lampBodyMesh, bodyMat = brushedBrassMat, lensMesh = lensMesh, lensMat = celadonLensMat
        )
        projectionRig.addChild(
            trackEntity(
                ModelEntity(stanchionMesh, brushedBrassMat).apply {
                    setName("stanchion_b")
                    components.set(TransformComponent(Vector3(-0.405f, plinthY + 0.020f, 0f), Quat.identity(), Vector3.ONE))
                }
            )
        )

        lampCGroup = addSpotlightFixture(
            parent = projectionRig, name = "spotlight_c", pos = lampCPos,
            rot = Rotation3.IDENTITY,
            bodyMesh = lampBodyMesh, bodyMat = brushedBrassMat, lensMesh = lensMesh, lensMat = lunarLensMat
        )

        // Cantilevered brushed-brass overhead arm anchoring Lamp C to the corner seam column
        val armLen = sqrt(WALL_DIST_M * WALL_DIST_M * 2f)
        val armMesh = trackGlobal(MeshResource.createBox(Vector3(0.014f, 0.014f, armLen + 0.02f), 0.003f))
        val armRot = Rotation3.fromYawPitchRollDeg(-45f, 0f, 0f)
        lampCArmEntity = trackEntity(
            ModelEntity(armMesh, brushedBrassMat).apply {
                setName("spotlight_c_arm")
                components.set(
                    TransformComponent(
                        Vector3(WALL_DIST_M * 0.5f, CENTER_Y + 0.392f, -WALL_DIST_M * 0.5f),
                        Quat(armRot.x, armRot.y, armRot.z, armRot.w),
                        Vector3.ONE
                    )
                )
            }
        ).also { projectionRig.addChild(it) }

        // 7. Semi-Transparent Volumetric Spotlight Cones (directed accurately from lamp lens -> wall center)
        val beamAMesh = trackGlobal(
            createBeamFrustumBetween(
                start = Vector3(0f, plinthY + 0.055f, 0.385f),
                end = Vector3(0f, CENTER_Y, -WALL_DIST_M + 0.02f),
                rNear = 0.018f,
                rFar = 0.255f
            )
        )
        beamAEntity = trackEntity(
            ModelEntity(beamAMesh, materialBank.beamAmberMaterial).apply { setName("beam_wall_a") }
        ).also { projectionRig.addChild(it) }

        val beamBMesh = trackGlobal(
            createBeamFrustumBetween(
                start = Vector3(-0.385f, plinthY + 0.055f, 0f),
                end = Vector3(WALL_DIST_M - 0.02f, CENTER_Y, 0f),
                rNear = 0.018f,
                rFar = 0.255f
            )
        )
        beamBEntity = trackEntity(
            ModelEntity(beamBMesh, materialBank.beamCeladonMaterial).apply { setName("beam_wall_b") }
        ).also { projectionRig.addChild(it) }

        val beamCMesh = trackGlobal(
            createBeamFrustumBetween(
                start = Vector3(0f, CENTER_Y + 0.352f, 0f),
                end = Vector3(0f, plinthY + 0.032f, 0f),
                rNear = 0.018f,
                rFar = 0.215f
            )
        )
        beamCEntity = trackEntity(
            ModelEntity(beamCMesh, materialBank.beamLunarMaterial).apply { setName("beam_wall_c") }
        ).also { projectionRig.addChild(it) }

        // 8. Hero Sculpture with AO-baked Conformal Display Mesh + Procedural PBR Material
        val pivot = trackEntity(
            Entity().apply {
                setName("sculpture_pivot")
                components.set(
                    TransformComponent(
                        Vector3(0f, CENTER_Y, 0f),
                        Quat.identity(),
                        Vector3(SCULPTURE_BASE_SIZE_M, SCULPTURE_BASE_SIZE_M, SCULPTURE_BASE_SIZE_M)
                    )
                )
            }
        )
        cornerGroup.addChild(pivot)
        sculpturePivot = pivot

        val initialMesh = initialState.displayMesh
        val meshRes = if (!initialMesh.isEmpty) {
            trackGlobal(
                MeshResource.createWithMeshModel(
                    toSpatialMeshModel(initialMesh),
                    toSpatialBoundingBox(initialMesh),
                    "shadow_sculpture_mesh"
                )
            )
        } else {
            trackGlobal(MeshResource.createBox(Vector3(0.01f, 0.01f, 0.01f), 0f))
        }
        sculptureMeshRes = meshRes

        val heroColliderShape = trackGlobal(ShapeResource.createSphere(0.62f))
        val initMat = materialBank.sculptureMaterials.getValue(initialState.materialPreset)
        val heroEntity = trackEntity(
            ModelEntity(meshRes, initMat).apply {
                setName("hero_sculpture")
                enabled = !initialMesh.isEmpty
                components.set(InteractableComponent())
                components.set(CollisionComponent(listOf(heroColliderShape), colliderPhysMat))
            }
        )
        pivot.addChild(heroEntity)
        sculptureEntity = heroEntity

        initialized = true
        lastMeshRevision = if (!initialMesh.isEmpty) initialState.sculptureRevision else -1L
        lastMaterial = initialState.materialPreset
        dirtyTracker.invalidate()

        syncFromState(initialState, interactive = false)
    }

    fun syncFromState(state: ShadowSculptUiState, interactive: Boolean) {
        if (!initialized) return

        // 1. Update sculpture orientation & scale
        val rot = state.rotation
        val sculptureWorldSize = SCULPTURE_BASE_SIZE_M * state.sculptureScale
        sculpturePivot?.components?.get(TransformComponent::class.java)?.apply {
            setQuaternion(Quat(rot.x, rot.y, rot.z, rot.w))
            setScaleVector(Vector3(sculptureWorldSize, sculptureWorldSize, sculptureWorldSize))
        }

        // 2. Update AO-baked display mesh in-place ONLY when geometry changed
        if (state.sculptureRevision != lastMeshRevision) {
            val mesh = state.displayMesh
            if (mesh.isEmpty) {
                sculptureEntity?.enabled = false
                lastMeshRevision = state.sculptureRevision
            } else {
                try {
                    val replaced = sculptureMeshRes?.replaceWithMeshModel(
                        toSpatialMeshModel(mesh),
                        toSpatialBoundingBox(mesh)
                    ) ?: false
                    if (replaced) {
                        sculptureEntity?.enabled = true
                        lastMeshRevision = state.sculptureRevision
                    } else {
                        Log.e(TAG_SHADOW, "replaceWithMeshModel returned false for rev=${state.sculptureRevision}")
                    }
                } catch (t: Throwable) {
                    Log.e(TAG_SHADOW, "Mesh update failed: ${t.message}", t)
                }
            }
        }

        // 3. Swap procedural PBR material preset when changed
        if (state.materialPreset != lastMaterial) {
            val mat = materialBank.sculptureMaterials[state.materialPreset]
            if (mat != null) {
                sculptureEntity?.components?.get(ModelComponent::class.java)?.materials?.set(0, mat)
                lastMaterial = state.materialPreset
            }
        }

        // 4. Update golden Lock Ring glow, volumetric beams & Lamp C / Floor C visibility
        projectionRig.enabled = !state.sculptureOnly
        plaqueEntity?.enabled = !state.sculptureOnly
        val isLockedGlow = !state.sculptureOnly && (state.alignment.isLocked || state.alignment.isSwapped90Locked)
        if (isLockedGlow != lastLockRingState) {
            lockRingMat?.setEmissiveColor(
                if (isLockedGlow) Color4(0.34f, 0.19f, 0.056f, 1.0f) else Color4(0.05f, 0.04f, 0.02f, 1.0f)
            )
            materialBank.beamAmberMaterial.setOpacity(if (isLockedGlow) 0.62f else 0.44f)
            materialBank.beamCeladonMaterial.setOpacity(if (isLockedGlow) 0.58f else 0.42f)
            materialBank.beamLunarMaterial.setOpacity(if (isLockedGlow) 0.56f else 0.40f)
            lastLockRingState = isLockedGlow
        }
        val showFloorC = state.lightCEnabled || state.triAxisEnabled
        lampCGroup?.enabled = state.lightCEnabled
        lampCArmEntity?.enabled = state.lightCEnabled
        wallCEntity?.enabled = showFloorC
        beamAEntity?.enabled = state.lightAEnabled
        beamBEntity?.enabled = state.lightBEnabled
        beamCEntity?.enabled = state.lightCEnabled

        if (state.showLightPaths || origin.selfEnabled) {
            val p = if (state.showLightPaths) state.solved.tracePoint(rot) else null
            val x = (p?.get(0) ?: 0f) * sculptureWorldSize
            val y = (p?.get(1) ?: 0f) * sculptureWorldSize
            val z = (p?.get(2) ?: 0f) * sculptureWorldSize
            val extent = WALL_CURTAIN_SIZE_M / 2f
            val visible = p != null && abs(y) < extent
            val a = visible && state.lightAEnabled && abs(x) < extent && z > -WALL_DIST_M
            val b = visible && state.lightBEnabled && abs(z) < extent && x < WALL_DIST_M
            origin.enabled = a || b
            pathA.enabled = a
            markerA.enabled = a
            pathB.enabled = b
            markerB.enabled = b
            val h = CENTER_Y + y
            fun ModelEntity.place(at: Vector3, scale: Vector3 = Vector3.ONE) {
                components.get(TransformComponent::class.java)?.apply {
                    setPosition(at)
                    setScaleVector(scale)
                }
            }
            val radius = sculptureWorldSize / state.solved.volume.size * 0.65f / 0.009f
            origin.place(Vector3(x, h, z), Vector3(radius, radius, radius))
            if (a) {
                pathA.place(Vector3(x, h, (z - WALL_DIST_M) / 2), Vector3(0.003f, 0.003f, WALL_DIST_M + z))
                markerA.place(Vector3(x, h, -WALL_DIST_M + 0.003f))
            }
            if (b) {
                pathB.place(Vector3((x + WALL_DIST_M) / 2, h, z), Vector3(WALL_DIST_M - x, 0.003f, 0.003f))
                markerB.place(Vector3(WALL_DIST_M - 0.003f, h, z))
            }
        }
        if (!state.sculptureOnly) shadowFrames.trySend(state to interactive)
    }

    // Keep pose changes immediate. Only one worker owns the shared projection buffers.
    suspend fun processShadows() {
        for ((state, interactive) in shadowFrames) {
            if (initialized) updateShadows(state, interactive)
        }
    }

    private suspend fun updateShadows(state: ShadowSculptUiState, interactive: Boolean) {
        val rot = state.rotation
        val sculptureWorldSize = SCULPTURE_BASE_SIZE_M * state.sculptureScale
        val isLockedGlow = state.alignment.isLocked || state.alignment.isSwapped90Locked
        val showFloorC = state.lightCEnabled || state.triAxisEnabled

        // 5. Cache target silhouette outlines once per sculptureRevision for 3D Puzzle Ghost Overlay
        if (cachedOutlineRev != state.sculptureRevision) {
            cachedOutlineRev = state.sculptureRevision
            outlineA = state.faceA.extractOutline()
            outlineB = state.faceB.extractOutline()
            outlineC = state.faceC?.extractOutline()
        }

        // 6. Dual-tier adaptive shadow rendering & upload via per-wall WallDirtyTracker
        val nowMs = SystemClock.uptimeMillis()
        if (interactive && nowMs - lastFastUploadMs < 24L) return

        val showGhost = !state.proofOpen && state.mode == AppMode.PUZZLE && state.showTargetHints && !isLockedGlow
        val wallALocked = state.alignment.wallAMatchA >= 0.90f || state.alignment.isSwapped90Locked
        val wallBLocked = state.alignment.wallBMatchB >= 0.90f || state.alignment.isSwapped90Locked
        val wallCLocked = (state.alignment.wallCMatchC ?: 0f) >= 0.90f

        val yawQ = (state.yawDeg * 4f).roundToInt().toLong() and 0xFFFFL
        val pitchQ = (state.pitchDeg * 4f).roundToInt().toLong() and 0xFFFFL
        val rollQ = (state.rollDeg * 4f).roundToInt().toLong() and 0xFFFFL
        val scaleQ = (state.sculptureScale * 100f).roundToInt().toLong() and 0xFFFL
        val poseKey = (yawQ shl 43) or (pitchQ shl 27) or (rollQ shl 11) or (scaleQ shl 3)

        val sigA = poseKey xor (if (state.lightAEnabled) 1L else 0L) xor (if (wallALocked) 2L else 0L) xor (if (showGhost) 4L else 0L)
        val sigB = poseKey xor (if (state.lightBEnabled) 1L else 0L) xor (if (wallBLocked) 2L else 0L) xor (if (showGhost) 4L else 0L)
        val sigC = poseKey xor (if (state.lightCEnabled) 1L else 0L) xor (if (wallCLocked) 2L else 0L) xor (if (showGhost) 4L else 0L)
        val sigs = longArrayOf(sigA, sigB, sigC)
        val convergence = if (state.proofOpen) state.printSizeMm / (10f * state.lampDistanceCm) else 0f
        val occHashes = LongArray(3) { (state.sculptureRevision shl 32) or convergence.toRawBits().toLong() }
        val activeMask = if (showFloorC) 7 else 3

        val dirtyMask = dirtyTracker.dirtyMask(sigs, occHashes, interactive = interactive, activeMask = activeMask)
        if (dirtyMask == 0) return

        if (interactive) lastFastUploadMs = nowMs

        val surface = state.solved.surfaceVoxels
        val gridN = state.solved.volume.size
        val wallHalfExtent = (WALL_CURTAIN_SIZE_M * 0.5f) / sculptureWorldSize
        val floorHalfExtent = (FLOOR_CURTAIN_SIZE_M * 0.5f) / sculptureWorldSize

        var totalRenderNs = 0L
        var totalUploadNs = 0L
        var wallCount = 0

        if ((dirtyMask and 1) != 0) {
            wallAMat?.let { mat ->
                val (rNs, uNs) = wallABuffer.renderAndApply(
                    targetMaterial = mat,
                    sampler = materialBank.clampLinearSampler,
                    gridSize = gridN,
                    surfaceVoxels = surface,
                    surfaceMesh = if (state.proofOpen || (!interactive && state.polished)) state.printMesh else null,
                    convergence = convergence,
                    rotation = rot,
                    curtainHalfExtent = wallHalfExtent,
                    lockedHalo = wallALocked,
                    lightEnabled = state.lightAEnabled,
                    interactive = interactive,
                    targetGhostOutline = if (showGhost) outlineA else null,
                    targetGhostFill = if (!interactive && showGhost) state.faceA else null
                ) ?: return@let
                dirtyTracker.markRendered(ProjectionWall.WALL_A_AMBER, sigA, occHashes[0], interactive)
                totalRenderNs += rNs; totalUploadNs += uNs; wallCount++
            }
        }
        if ((dirtyMask and 2) != 0) {
            wallBMat?.let { mat ->
                val (rNs, uNs) = wallBBuffer.renderAndApply(
                    targetMaterial = mat,
                    sampler = materialBank.clampLinearSampler,
                    gridSize = gridN,
                    surfaceVoxels = surface,
                    surfaceMesh = if (state.proofOpen || (!interactive && state.polished)) state.printMesh else null,
                    convergence = convergence,
                    rotation = rot,
                    curtainHalfExtent = wallHalfExtent,
                    lockedHalo = wallBLocked,
                    lightEnabled = state.lightBEnabled,
                    interactive = interactive,
                    targetGhostOutline = if (showGhost) outlineB else null,
                    targetGhostFill = if (!interactive && showGhost) state.faceB else null
                ) ?: return@let
                dirtyTracker.markRendered(ProjectionWall.WALL_B_CELADON, sigB, occHashes[1], interactive)
                totalRenderNs += rNs; totalUploadNs += uNs; wallCount++
            }
        }
        if ((dirtyMask and 4) != 0 && showFloorC) {
            wallCMat?.let { mat ->
                val (rNs, uNs) = wallCBuffer.renderAndApply(
                    targetMaterial = mat,
                    sampler = materialBank.clampLinearSampler,
                    gridSize = gridN,
                    surfaceVoxels = surface,
                    surfaceMesh = if (!interactive && state.polished) state.displayMesh else null,
                    convergence = 0f,
                    rotation = rot,
                    curtainHalfExtent = floorHalfExtent,
                    lockedHalo = wallCLocked,
                    lightEnabled = state.lightCEnabled,
                    interactive = interactive,
                    targetGhostOutline = if (showGhost) outlineC else null,
                    targetGhostFill = if (!interactive && showGhost) state.faceC else null
                ) ?: return@let
                dirtyTracker.markRendered(ProjectionWall.WALL_C_LUNAR, sigC, occHashes[2], interactive)
                totalRenderNs += rNs; totalUploadNs += uNs; wallCount++
            }
        }

        if (wallCount > 0) {
            val rMs = totalRenderNs / 1_000_000.0
            val uMs = totalUploadNs / 1_000_000.0
            val tier = if (interactive) "FAST_96" else "HQ_256"
            Log.e(
                TAG_SHADOW,
                String.format(
                    Locale.US,
                    "ShadowUpload tier=%s walls=%d renderMs=%.2f uploadMs=%.2f totalMs=%.2f",
                    tier, wallCount, rMs, uMs, rMs + uMs
                )
            )
        }
    }

    fun releaseAll() {
        shadowFrames.close()
        runCatching { plaqueEntity?.removeFromParent() }
        plaqueEntity = null
        ownedEntities.asReversed().forEach { entity -> runCatching { entity.removeFromParent() } }
        ownedEntities.clear()
        wallABuffer.releaseAll()
        wallBBuffer.releaseAll()
        wallCBuffer.releaseAll()
        ownedResources.asReversed().forEach { res ->
            runCatching { if (res.valid) res.close() }
        }
        ownedResources.clear()
        initialized = false
    }

    private fun addSpotlightFixture(
        parent: Entity,
        name: String,
        pos: Vector3,
        rot: Rotation3,
        bodyMesh: MeshResource,
        bodyMat: PhysicallyBasedMaterial,
        lensMesh: MeshResource,
        lensMat: UnlitMaterial
    ): Entity {
        val group = trackEntity(
            Entity().apply {
                setName(name)
                components.set(TransformComponent(pos, Quat(rot.x, rot.y, rot.z, rot.w), Vector3.ONE))
            }
        )
        val body = trackEntity(ModelEntity(bodyMesh, bodyMat))
        val lens = trackEntity(
            ModelEntity(lensMesh, lensMat).apply {
                components.set(TransformComponent(Vector3(0f, -0.020f, 0f), Quat.identity(), Vector3.ONE))
            }
        )
        group.addChild(body)
        group.addChild(lens)
        parent.addChild(group)
        return group
    }

    private fun createSimplePbrMaterial(rgbHex: Int, roughness: Float, metallic: Float): PhysicallyBasedMaterial =
        trackGlobal(
            PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color4FromHex(rgbHex))
                setRoughness(roughness)
                setMetallic(metallic)
                setCullingMode(MaterialCullingMode.BACK)
            }
        )

    private fun color4FromHex(rgbHex: Int): Color4 = Color4(
        ((rgbHex ushr 16) and 0xFF) / 255f,
        ((rgbHex ushr 8) and 0xFF) / 255f,
        (rgbHex and 0xFF) / 255f,
        1.0f
    )

    private fun createCurtainQuadMesh(width: Float, height: Float, flipV: Boolean = false): MeshResource {
        val hw = width * 0.5f
        val hh = height * 0.5f
        val positions = listOf(
            Vector3(-hw, -hh, 0f),
            Vector3(hw, -hh, 0f),
            Vector3(hw, hh, 0f),
            Vector3(-hw, hh, 0f)
        )
        val normals = List(4) { Vector3(0f, 0f, 1f) }
        val vBottom = if (flipV) 1f else 0f
        val vTop = if (flipV) 0f else 1f
        val uvs = listOf(
            Vector2(0f, vBottom),
            Vector2(1f, vBottom),
            Vector2(1f, vTop),
            Vector2(0f, vTop)
        )
        val model = MeshModel(
            positions = positions,
            triangleIndices = listOf(0, 1, 2, 0, 2, 3),
            normals = normals,
            uv0 = uvs
        )
        return MeshResource.createWithMeshModel(model, BoundingBox(Vector3.ZERO, Vector3(hw, hh, 0.01f)), "curtain_quad_${width}")
    }

    /**
     * Builds an open-ended tapered spotlight cone directly between world-space [start] and [end],
     * eliminating Euler angle orientation bugs. UV v=0 is at [start] (lens), v=1 is at [end] (wall).
     */
    private fun createBeamFrustumBetween(
        start: Vector3,
        end: Vector3,
        rNear: Float,
        rFar: Float,
        segments: Int = 24
    ): MeshResource {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val dz = end.z - start.z
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        val ax = dx / len; val ay = dy / len; val az = dz / len

        // Orthonormal basis (u, v) perpendicular to beam axis
        val refX = if (abs(ay) < 0.9f) 0f else 1f
        val refY = if (abs(ay) < 0.9f) 1f else 0f
        val refZ = 0f
        var ux = refY * az - refZ * ay
        var uy = refZ * ax - refX * az
        var uz = refX * ay - refY * ax
        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
        ux /= uLen; uy /= uLen; uz /= uLen
        val vx = ay * uz - az * uy
        val vy = az * ux - ax * uz
        val vz = ax * uy - ay * ux

        val positions = ArrayList<Vector3>((segments + 1) * 2)
        val normals = ArrayList<Vector3>((segments + 1) * 2)
        val uvs = ArrayList<Vector2>((segments + 1) * 2)
        val indices = ArrayList<Int>(segments * 6)

        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY

        fun recordBounds(p: Vector3) {
            if (p.x < minX) minX = p.x; if (p.y < minY) minY = p.y; if (p.z < minZ) minZ = p.z
            if (p.x > maxX) maxX = p.x; if (p.y > maxY) maxY = p.y; if (p.z > maxZ) maxZ = p.z
        }

        for (i in 0..segments) {
            val uFrac = i.toFloat() / segments
            val theta = uFrac * 2f * PI.toFloat()
            val c = cos(theta)
            val s = sin(theta)
            val nx = ux * c + vx * s
            val ny = uy * c + vy * s
            val nz = uz * c + vz * s
            val pNear = Vector3(start.x + nx * rNear, start.y + ny * rNear, start.z + nz * rNear)
            val pFar = Vector3(end.x + nx * rFar, end.y + ny * rFar, end.z + nz * rFar)
            recordBounds(pNear); recordBounds(pFar)
            positions.add(pNear); positions.add(pFar)
            normals.add(Vector3(nx, ny, nz)); normals.add(Vector3(nx, ny, nz))
            uvs.add(Vector2(uFrac, 0f)); uvs.add(Vector2(uFrac, 1f))
        }
        for (i in 0 until segments) {
            val b = i * 2
            indices.add(b); indices.add(b + 1); indices.add(b + 3)
            indices.add(b); indices.add(b + 3); indices.add(b + 2)
        }
        val cx = (minX + maxX) * 0.5f; val cy = (minY + maxY) * 0.5f; val cz = (minZ + maxZ) * 0.5f
        val hx = ((maxX - minX) * 0.5f).coerceAtLeast(0.05f)
        val hy = ((maxY - minY) * 0.5f).coerceAtLeast(0.05f)
        val hz = ((maxZ - minZ) * 0.5f).coerceAtLeast(0.05f)
        return MeshResource.createWithMeshModel(
            MeshModel(positions = positions, triangleIndices = indices, normals = normals, uv0 = uvs),
            BoundingBox(Vector3(cx, cy, cz), Vector3(hx, hy, hz)),
            "light_beam_frustum"
        )
    }

    private fun toSpatialMeshModel(mesh: VoxelMesh): MeshModel {
        val vCount = mesh.vertexCount
        val positions = ArrayList<Vector3>(vCount)
        val normals = ArrayList<Vector3>(vCount)
        val uvs = ArrayList<Vector2>(vCount)
        for (i in 0 until vCount) {
            positions.add(Vector3(mesh.positions[i * 3], mesh.positions[i * 3 + 1], mesh.positions[i * 3 + 2]))
            normals.add(Vector3(mesh.normals[i * 3], mesh.normals[i * 3 + 1], mesh.normals[i * 3 + 2]))
            uvs.add(Vector2(mesh.uvs[i * 2], mesh.uvs[i * 2 + 1]))
        }
        val uv1List = if (mesh.uv1.size == vCount * 2) {
            ArrayList<Vector2>(vCount).apply {
                for (i in 0 until vCount) add(Vector2(mesh.uv1[i * 2], mesh.uv1[i * 2 + 1]))
            }
        } else null

        val tangentList = if (mesh.tangents.size == vCount * 4) {
            ArrayList<Vector4>(vCount).apply {
                for (i in 0 until vCount) {
                    add(
                        Vector4(
                            mesh.tangents[i * 4],
                            mesh.tangents[i * 4 + 1],
                            mesh.tangents[i * 4 + 2],
                            mesh.tangents[i * 4 + 3]
                        )
                    )
                }
            }
        } else null

        val colorList = if (mesh.colorBytes.size == vCount * 4) {
            ArrayList<Color4>(vCount).apply {
                for (i in 0 until vCount) {
                    val r = ((mesh.colorBytes[i * 4].toInt() and 0xFF) / 255f).coerceIn(0f, 1f)
                    val g = ((mesh.colorBytes[i * 4 + 1].toInt() and 0xFF) / 255f).coerceIn(0f, 1f)
                    val b = ((mesh.colorBytes[i * 4 + 2].toInt() and 0xFF) / 255f).coerceIn(0f, 1f)
                    val a = ((mesh.colorBytes[i * 4 + 3].toInt() and 0xFF) / 255f).coerceIn(0f, 1f)
                    add(Color4(r, g, b, a))
                }
            }
        } else null

        val indices = ArrayList<Int>(mesh.indices.size)
        for (idx in mesh.indices) indices.add(idx)

        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            tangents = tangentList,
            uv0 = uvs,
            uv1 = uv1List,
            colors = colorList
        )
    }

    private fun toSpatialBoundingBox(mesh: VoxelMesh): BoundingBox {
        if (mesh.isEmpty) return BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.5f))
        val cx = (mesh.minBounds[0] + mesh.maxBounds[0]) * 0.5f
        val cy = (mesh.minBounds[1] + mesh.maxBounds[1]) * 0.5f
        val cz = (mesh.minBounds[2] + mesh.maxBounds[2]) * 0.5f
        val hx = ((mesh.maxBounds[0] - mesh.minBounds[0]) * 0.5f).coerceAtLeast(0.05f)
        val hy = ((mesh.maxBounds[1] - mesh.minBounds[1]) * 0.5f).coerceAtLeast(0.05f)
        val hz = ((mesh.maxBounds[2] - mesh.minBounds[2]) * 0.5f).coerceAtLeast(0.05f)
        return BoundingBox(Vector3(cx, cy, cz), Vector3(hx, hy, hz))
    }
}

private class SharedShadowScratch(maxRes: Int) {
    val fastPixels = IntArray(SHADOW_RES_FAST * SHADOW_RES_FAST)
    val fastOcc = FloatArray(SHADOW_RES_FAST * SHADOW_RES_FAST)
    val fastBlur = FloatArray(SHADOW_RES_FAST * SHADOW_RES_FAST)

    val hqPixels = IntArray(maxRes * maxRes)
    val hqOcc = FloatArray(maxRes * maxRes)
    val hqBlur = FloatArray(maxRes * maxRes)
}

/**
 * Dual-tier (`96x96` fast interactive / `256x256` settled HQ AA) reusable Bitmap +
 * double-buffered deferred-close [TextureResource] per shadow wall.
 */
private class DualTierWallChannel(
    private val wall: ProjectionWall,
    private val scratch: SharedShadowScratch
) {
    private val fastBitmap = Bitmap.createBitmap(SHADOW_RES_FAST, SHADOW_RES_FAST, Bitmap.Config.ARGB_8888)
    private val hqBitmap = Bitmap.createBitmap(SHADOW_RES_HQ, SHADOW_RES_HQ, Bitmap.Config.ARGB_8888)
    private val texOption = TextureCreateOption().apply {
        colorSpace = TextureColorSpace.SRGB
        mipmapMode = TextureMipmapMode.NONE
    }

    private var activeTexture: TextureResource? = null
    private var retiringTexture: TextureResource? = null

    suspend fun renderAndApply(
        targetMaterial: UnlitMaterial,
        sampler: MaterialTextureSampler,
        gridSize: Int,
        surfaceVoxels: IntArray,
        surfaceMesh: VoxelMesh?,
        convergence: Float,
        rotation: Rotation3,
        curtainHalfExtent: Float,
        lockedHalo: Boolean,
        lightEnabled: Boolean,
        interactive: Boolean,
        targetGhostOutline: SilhouetteGrid?,
        targetGhostFill: SilhouetteGrid?
    ): Pair<Long, Long>? {
        val res = if (interactive) SHADOW_RES_FAST else SHADOW_RES_HQ
        val pxBuf = if (interactive) scratch.fastPixels else scratch.hqPixels
        val occBuf = if (interactive) scratch.fastOcc else scratch.hqOcc
        val blurBuf = if (interactive) scratch.fastBlur else scratch.hqBlur
        val bmp = if (interactive) fastBitmap else hqBitmap

        val t0 = System.nanoTime()
        var t1 = t0
        var pending: TextureResource? = null
        try {
            withContext(Dispatchers.Default) {
                SoftShadowProjector.renderWallShadow(
                    gridSize = gridSize,
                    surfaceVoxels = surfaceVoxels,
                    rotation = rotation,
                    wall = wall,
                    resolution = res,
                    blurPasses = if (interactive) 1 else 2,
                    lockedHalo = lockedHalo,
                    lightEnabled = lightEnabled,
                    curtainHalfExtent = curtainHalfExtent,
                    reusableArgb = pxBuf,
                    reusableOcc = occBuf,
                    reusableBlurTmp = blurBuf,
                    subpixelAa = !interactive,
                    depthGradedPenumbra = !interactive && surfaceMesh == null,
                    surfaceMesh = surfaceMesh,
                    convergence = convergence,
                    targetGhostOutline = targetGhostOutline,
                    targetGhostFill = targetGhostFill,
                    lockRimGlow = !interactive && lockedHalo
                )
                t1 = System.nanoTime()
                bmp.setPixels(pxBuf, 0, res, 0, 0, res, res)
                pending = TextureResource.create(bmp, texOption)
            }
            val texture = checkNotNull(pending)
            targetMaterial.setBaseColorTextureParameter(MaterialTextureParameter(texture, sampler, 0))
            retiringTexture?.let { old -> if (old.valid) runCatching { old.close() } }
            retiringTexture = activeTexture
            activeTexture = texture
            pending = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG_SHADOW, "DualTierWallChannel(${wall.name}, $res) update failed: ${e.message}", e)
            return null
        } finally {
            pending?.let { runCatching { it.close() } }
        }
        val t2 = System.nanoTime()
        return (t1 - t0) to (t2 - t1)
    }

    fun releaseAll() {
        retiringTexture?.let { if (it.valid) runCatching { it.close() } }
        activeTexture?.let { if (it.valid) runCatching { it.close() } }
        retiringTexture = null
        activeTexture = null
        // The last cancelled texture upload may still be reading its bitmap. Let GC release it.
    }
}
