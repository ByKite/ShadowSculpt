package com.bykite.shadowsculpt.stage

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bykite.shadowsculpt.shadowcore.ProjectionWall
import com.bykite.shadowsculpt.shadowcore.Rotation3
import com.bykite.shadowsculpt.shadowcore.SoftShadowProjector
import com.bykite.shadowsculpt.shadowcore.VoxelMesh
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.ShadowSculptUiState
import com.bykite.shadowsculpt.state.TAG_SHADOW
import com.bykite.shadowsculpt.ui.GalleryPalette
import com.bykite.shadowsculpt.ui.GalleryToolbarChip
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import kotlinx.coroutines.delay

private const val SHADOW_TEX_RES = 128
private const val SCULPTURE_BASE_SIZE_M = 0.35f
private const val WALL_CURTAIN_SIZE_M = 0.62f
private const val FLOOR_CURTAIN_SIZE_M = 0.46f

/**
 * Center `Form.Volumetric` Museum Light Gallery Stage.
 *
 * Features:
 * - 90-degree architectural gallery corner rotated +45° around Y so both Wall A (warm amber)
 *   and Wall B (cool celadon) face the viewer simultaneously, plus Floor Wall C (lunar silver)
 * - In-place `MeshResource.replaceWithMeshModel` sculpture updates (zero mesh leaks)
 * - Zero-allocation double-buffered `TextureResource` swaps with 1:1 physical projection scaling
 * - 4 switchable PBR museum materials + animated champagne-gold lock halo ring
 * - Spatial drag rotation + 2D pointer fallback + floating bottom spatial Toolbar
 */
@Composable
fun ShadowGalleryStage(
    onReopenCompanionPanels: () -> Unit
) {
    val state by ShadowSculptStore.state.collectAsState()
    val context = LocalContext.current
    val sceneHolder = remember { GallerySceneHolder() }

    // Smooth animation driver for 90-degree Magic Morph & gallery turntable
    LaunchedEffect(state.autoTurntable, state.morphTargetYawDeg) {
        if (!state.autoTurntable && state.morphTargetYawDeg == null) return@LaunchedEffect
        var lastNs = System.nanoTime()
        while (true) {
            delay(33L)
            val nowNs = System.nanoTime()
            val dtSec = ((nowNs - lastNs) / 1_000_000_000.0).toFloat().coerceIn(0.005f, 0.08f)
            lastNs = nowNs
            ShadowSculptStore.stepAnimationFrame(dtSec)
        }
    }

    // Trailing-edge debounce guarantees the final settled pose always gets a crisp shadow upload
    LaunchedEffect(
        state.sculptureRevision,
        state.yawDeg,
        state.pitchDeg,
        state.rollDeg,
        state.sculptureScale,
        state.lightAEnabled,
        state.lightBEnabled,
        state.lightCEnabled
    ) {
        delay(65L)
        sceneHolder.syncFromState(ShadowSculptStore.state.value, forceShadowUpload = true)
    }

    DisposableEffect(Unit) {
        onDispose {
            sceneHolder.releaseAll()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectSpatialDragGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any(),
                    onDrag = { dragValue ->
                        val amt = dragValue.dragAmount
                        ShadowSculptStore.rotateByDelta(
                            deltaYawDeg = amt.x * 260f,
                            deltaPitchDeg = -amt.y * 200f
                        )
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    ShadowSculptStore.rotateByDelta(
                        deltaYawDeg = dragAmount.x * 0.42f,
                        deltaPitchDeg = dragAmount.y * 0.34f
                    )
                }
            }
    ) {
        SpatialView(
            modifier = Modifier.fillMaxSize(),
            initial = { content, _ ->
                try {
                    sceneHolder.buildScene(content, ShadowSculptStore.state.value)
                    Log.e(TAG_SHADOW, "SpatialView initial gallery scene ready")
                } catch (t: Throwable) {
                    Log.e(TAG_SHADOW, "SpatialView initial scene error: ${t.message}", t)
                }
            },
            update = { _, _ ->
                sceneHolder.syncFromState(state)
            }
        )

        Toolbar {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GalleryToolbarChip(
                    label = if (state.mode == AppMode.PUZZLE) "寻影解谜" else "切至解谜",
                    selected = state.mode == AppMode.PUZZLE,
                    accent = GalleryPalette.ChampagneGold,
                    onClick = { ShadowSculptStore.setMode(AppMode.PUZZLE) }
                )
                GalleryToolbarChip(
                    label = if (state.mode == AppMode.WORKSHOP) "造物工坊" else "切至工坊",
                    selected = state.mode == AppMode.WORKSHOP,
                    accent = GalleryPalette.CeladonJade,
                    onClick = { ShadowSculptStore.setMode(AppMode.WORKSHOP) }
                )
                GalleryToolbarChip(
                    label = "转 90° 变影",
                    selected = false,
                    accent = GalleryPalette.ChampagneGold,
                    primaryFilled = true,
                    onClick = { ShadowSculptStore.triggerMagicMorph90() }
                )
                GalleryToolbarChip(
                    label = "对准 0°",
                    selected = state.alignment.isLocked,
                    accent = GalleryPalette.EmeraldValid,
                    onClick = { ShadowSculptStore.alignToIdentity() }
                )
                GalleryToolbarChip(
                    label = "打乱寻影",
                    selected = false,
                    accent = GalleryPalette.TerracottaAlert,
                    onClick = { ShadowSculptStore.scrambleCurrentLevel() }
                )
                GalleryToolbarChip(
                    label = if (state.autoTurntable) "停转" else "慢展自转",
                    selected = state.autoTurntable,
                    accent = GalleryPalette.LunarSilver,
                    onClick = { ShadowSculptStore.toggleAutoTurntable() }
                )
                GalleryToolbarChip(
                    label = state.materialPreset.labelZh,
                    selected = false,
                    accent = GalleryPalette.ChampagneGold,
                    onClick = {
                        val entries = GalleryMaterialPreset.entries
                        val next = entries[(state.materialPreset.ordinal + 1) % entries.size]
                        ShadowSculptStore.setMaterial(next)
                    }
                )
                GalleryToolbarChip(
                    label = "双侧画板",
                    selected = false,
                    accent = GalleryPalette.AlabasterText,
                    onClick = onReopenCompanionPanels
                )
            }
        }
    }
}

/**
 * Holds persistent ECS entities, tracked global meshes, PBR materials, and zero-allocation
 * double-buffered shadow wall channels to guarantee zero native GPU leaks.
 */
private class GallerySceneHolder {
    private var initialized = false
    private val ownedResources = mutableListOf<Resource>()

    private var sculpturePivot: Entity? = null
    private var sculptureEntity: ModelEntity? = null
    private var sculptureMeshRes: MeshResource? = null
    private var sculptureMaterials: Map<GalleryMaterialPreset, PhysicallyBasedMaterial> = emptyMap()

    private var lockRingMat: PhysicallyBasedMaterial? = null
    private var lampCGroup: Entity? = null
    private var wallCEntity: ModelEntity? = null

    private var wallAMat: UnlitMaterial? = null
    private var wallBMat: UnlitMaterial? = null
    private var wallCMat: UnlitMaterial? = null

    private val wallABuffer = WallTextureChannel(ProjectionWall.WALL_A_AMBER)
    private val wallBBuffer = WallTextureChannel(ProjectionWall.WALL_B_CELADON)
    private val wallCBuffer = WallTextureChannel(ProjectionWall.WALL_C_LUNAR)

    private var lastMeshRevision = -1L
    private var lastMaterial: GalleryMaterialPreset? = null
    private var lastLockRingState: Boolean? = null
    private var lastShadowSignature: String = ""
    private var lastShadowUploadMs: Long = 0L

    private fun <T : Resource> trackGlobal(res: T): T {
        res.toGlobal()
        ownedResources.add(res)
        return res
    }

    fun buildScene(content: com.pico.spatial.core.container.SpatialViewContent, initialState: ShadowSculptUiState) {
        if (initialized) return

        val stageRoot = Entity().apply {
            setName("shadow_stage_root")
            components.set(
                TransformComponent(
                    Vector3(0f, -0.04f, -0.02f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        content.addEntity(stageRoot)

        // Gallery lighting rig
        val keyLight = Entity().apply {
            setName("gallery_key_light")
            val qKey = Rotation3.fromYawPitchRollDeg(-28f, -34f, 0f)
            components.set(
                TransformComponent(
                    Vector3(-0.6f, 0.8f, 0.7f),
                    Quat(qKey.x, qKey.y, qKey.z, qKey.w),
                    Vector3.ONE
                )
            )
            components.set(DirectionalLightComponent(Color4(1.0f, 0.95f, 0.88f, 1.0f), 2.8f, false))
        }
        stageRoot.addChild(keyLight)

        val fillLight = Entity().apply {
            setName("gallery_fill_light")
            components.set(
                TransformComponent(
                    Vector3(0.65f, 0.35f, 0.55f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
            components.set(PointLightComponent(Color4(0.76f, 0.95f, 0.93f, 1.0f), 1.9f, 4.5f))
        }
        stageRoot.addChild(fillLight)

        val rimLight = Entity().apply {
            setName("gallery_rim_light")
            components.set(
                TransformComponent(
                    Vector3(-0.55f, 0.40f, 0.55f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
            components.set(PointLightComponent(Color4(1.0f, 0.86f, 0.68f, 1.0f), 1.6f, 4.5f))
        }
        stageRoot.addChild(rimLight)

        // 90-degree Gallery Corner rotated +45° around Y so both walls face viewer evenly
        val cornerRot = Rotation3.fromYawPitchRollDeg(45f, 0f, 0f)
        val cornerGroup = Entity().apply {
            setName("gallery_corner_90")
            components.set(
                TransformComponent(
                    Vector3(0f, 0f, 0f),
                    Quat(cornerRot.x, cornerRot.y, cornerRot.z, cornerRot.w),
                    Vector3.ONE
                )
            )
        }
        stageRoot.addChild(cornerGroup)

        val obsidianFrameMat = createPbrMaterial(0x18171C, roughness = 0.42f, metallic = 0.25f)
        val brushedBrassMat = createPbrMaterial(0xB8914E, roughness = 0.30f, metallic = 0.85f)
        val plinthMat = createPbrMaterial(0x161519, roughness = 0.36f, metallic = 0.30f)
        val ringMat = createPbrMaterial(0x9E7D44, roughness = 0.28f, metallic = 0.88f)
        lockRingMat = ringMat

        val wallDist = 0.36f
        val centerY = 0.08f

        // Wall A (Back-Left in viewer space, at local Z = -wallDist, facing +Z)
        val curtainQuadMesh = trackGlobal(createCurtainQuadMesh(WALL_CURTAIN_SIZE_M, WALL_CURTAIN_SIZE_M, flipV = false))
        val wallAMaterial = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(Color4.WHITE)
                setCullingMode(MaterialCullingMode.NONE)
                setApplyToneMapping(false)
            }
        )
        wallAMat = wallAMaterial

        val wallAEntity = ModelEntity(curtainQuadMesh, wallAMaterial).apply {
            setName("curtain_wall_a")
            components.set(
                TransformComponent(
                    Vector3(0f, centerY, -wallDist),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(wallAEntity)

        val wallFrameMesh = trackGlobal(
            MeshResource.createBox(Vector3(WALL_CURTAIN_SIZE_M + 0.045f, WALL_CURTAIN_SIZE_M + 0.045f, 0.022f), 0.006f)
        )
        val wallAFrame = ModelEntity(wallFrameMesh, obsidianFrameMat).apply {
            setName("frame_wall_a")
            components.set(
                TransformComponent(
                    Vector3(0f, centerY, -wallDist - 0.015f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(wallAFrame)

        // Wall B (Back-Right in viewer space, at local X = +wallDist, facing -X via Ry(-90°))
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

        val wallBEntity = ModelEntity(curtainQuadMesh, wallBMaterial).apply {
            setName("curtain_wall_b")
            components.set(
                TransformComponent(
                    Vector3(wallDist, centerY, 0f),
                    qWallB,
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(wallBEntity)

        val wallBFrame = ModelEntity(wallFrameMesh, obsidianFrameMat).apply {
            setName("frame_wall_b")
            components.set(
                TransformComponent(
                    Vector3(wallDist + 0.015f, centerY, 0f),
                    qWallB,
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(wallBFrame)

        // Architectural Corner Seam Column joining Wall A and Wall B
        val seamMesh = trackGlobal(MeshResource.createBox(Vector3(0.036f, WALL_CURTAIN_SIZE_M + 0.06f, 0.036f), 0.005f))
        val seamColumn = ModelEntity(seamMesh, brushedBrassMat).apply {
            setName("gallery_corner_seam")
            components.set(
                TransformComponent(
                    Vector3(wallDist + 0.004f, centerY, -wallDist - 0.004f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(seamColumn)

        // Museum Obsidian Plinth + Champagne Gold Lock Ring + Floor Wall C Light Disc
        val plinthY = -0.245f
        val plinthMesh = trackGlobal(MeshResource.createCylinder(0.036f, 0.34f))
        val plinthEntity = ModelEntity(plinthMesh, plinthMat).apply {
            setName("gallery_plinth")
            components.set(
                TransformComponent(
                    Vector3(0f, plinthY, 0f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(plinthEntity)

        // PICO createTorus(outerRingRadius, innerRingRadius): 2nd arg is inner HOLE radius (not tube radius)
        val lockRingMesh = trackGlobal(MeshResource.createTorus(0.352f, 0.336f))
        val lockRingEntity = ModelEntity(lockRingMesh, ringMat).apply {
            setName("gallery_lock_ring")
            components.set(
                TransformComponent(
                    Vector3(0f, plinthY + 0.016f, 0f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(lockRingEntity)

        // Floor Wall C (facing +Y via Rx(-90°), UV-V flipped so +Z aligns directly beneath +Z voxels)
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
        val floorEntity = ModelEntity(floorQuadMesh, wallCMaterial).apply {
            setName("curtain_wall_c")
            components.set(
                TransformComponent(
                    Vector3(0f, plinthY + 0.020f, 0f),
                    Quat(rotWallC.x, rotWallC.y, rotWallC.z, rotWallC.w),
                    Vector3.ONE
                )
            )
        }
        cornerGroup.addChild(floorEntity)
        wallCEntity = floorEntity

        // Low-profile architectural gallery spotlights mounted at the plinth perimeter so Walls A & B stay 100% unobstructed
        val lampBodyMesh = trackGlobal(MeshResource.createCone(0.044f, 0.017f))
        val lensMesh = trackGlobal(MeshResource.createSphere(0.011f))
        val amberLensMat = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color4FromHex(0xFFE0A3))
            }
        )
        val celadonLensMat = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color4FromHex(0x98F0E6))
            }
        )
        val lunarLensMat = trackGlobal(
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color4FromHex(0xCBD8FA))
            }
        )

        val lampARot = Rotation3.fromAxisAngleDeg(1f, 0f, 0f, 104f)
        addSpotlightFixture(
            parent = cornerGroup,
            name = "spotlight_a",
            pos = Vector3(0f, plinthY + 0.036f, 0.39f),
            rot = lampARot,
            bodyMesh = lampBodyMesh,
            bodyMat = brushedBrassMat,
            lensMesh = lensMesh,
            lensMat = amberLensMat
        )

        val lampBRot = Rotation3.fromAxisAngleDeg(0f, 0f, 1f, 104f)
        addSpotlightFixture(
            parent = cornerGroup,
            name = "spotlight_b",
            pos = Vector3(-0.39f, plinthY + 0.036f, 0f),
            rot = lampBRot,
            bodyMesh = lampBodyMesh,
            bodyMat = brushedBrassMat,
            lensMesh = lensMesh,
            lensMat = celadonLensMat
        )

        lampCGroup = addSpotlightFixture(
            parent = cornerGroup,
            name = "spotlight_c",
            pos = Vector3(0f, centerY + 0.355f, 0f),
            rot = Rotation3.IDENTITY,
            bodyMesh = lampBodyMesh,
            bodyMat = brushedBrassMat,
            lensMesh = lensMesh,
            lensMat = lunarLensMat
        )

        // Pre-create all 4 museum PBR materials
        sculptureMaterials = GalleryMaterialPreset.entries.associateWith { preset ->
            createPbrMaterial(
                rgbHex = preset.baseRgbHex,
                roughness = preset.roughness,
                metallic = preset.metallic
            )
        }

        val pivot = Entity().apply {
            setName("sculpture_pivot")
            components.set(
                TransformComponent(
                    Vector3(0f, centerY, 0f),
                    Quat.identity(),
                    Vector3(SCULPTURE_BASE_SIZE_M, SCULPTURE_BASE_SIZE_M, SCULPTURE_BASE_SIZE_M)
                )
            )
        }
        cornerGroup.addChild(pivot)
        sculpturePivot = pivot

        val initialMesh = initialState.solved.mesh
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

        val colliderShape = trackGlobal(ShapeResource.createSphere(0.55f))
        val colliderPhysMat = trackGlobal(PhysicsMaterialResource())
        val initMat = sculptureMaterials.getValue(initialState.materialPreset)
        val heroEntity = ModelEntity(meshRes, initMat).apply {
            setName("hero_sculpture")
            enabled = !initialMesh.isEmpty
            components.set(InteractableComponent())
            components.set(CollisionComponent(listOf(colliderShape), colliderPhysMat))
        }
        pivot.addChild(heroEntity)
        sculptureEntity = heroEntity

        initialized = true
        lastMeshRevision = if (!initialMesh.isEmpty) initialState.sculptureRevision else -1L
        lastMaterial = initialState.materialPreset

        syncFromState(initialState, forceShadowUpload = true)
    }

    fun syncFromState(state: ShadowSculptUiState, forceShadowUpload: Boolean = false) {
        if (!initialized) return

        // 1. Update sculpture orientation & scale
        val rot = state.rotation
        val sculptureWorldSize = SCULPTURE_BASE_SIZE_M * state.sculptureScale
        sculpturePivot?.components?.get(TransformComponent::class.java)?.apply {
            setQuaternion(Quat(rot.x, rot.y, rot.z, rot.w))
            setScaleVector(Vector3(sculptureWorldSize, sculptureWorldSize, sculptureWorldSize))
        }

        // 2. Update sculpture mesh in-place ONLY when geometry changed; hide entity if cleared empty
        if (state.sculptureRevision != lastMeshRevision) {
            val mesh = state.solved.mesh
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

        // 3. Swap material preset when changed
        if (state.materialPreset != lastMaterial) {
            val mat = sculptureMaterials[state.materialPreset]
            if (mat != null) {
                sculptureEntity?.components?.get(ModelComponent::class.java)?.materials?.set(0, mat)
                lastMaterial = state.materialPreset
            }
        }

        // 4. Update golden Lock Ring glow & Lamp C / Floor C visibility
        val isLockedGlow = state.alignment.isLocked || state.alignment.isSwapped90Locked
        if (isLockedGlow != lastLockRingState) {
            lockRingMat?.setEmissiveColor(
                if (isLockedGlow) {
                    Color4(0.48f, 0.35f, 0.12f, 1.0f)
                } else {
                    Color4(0.05f, 0.04f, 0.02f, 1.0f)
                }
            )
            lastLockRingState = isLockedGlow
        }
        lampCGroup?.enabled = state.lightCEnabled
        wallCEntity?.enabled = state.lightCEnabled || state.triAxisEnabled

        // 5. Render & upload real-time soft-penumbra shadow curtains with exact 1:1 physical scale
        val sig = buildString {
            append(state.sculptureRevision).append('|')
            append((state.yawDeg * 4f).toInt()).append(',')
            append((state.pitchDeg * 4f).toInt()).append(',')
            append((state.rollDeg * 4f).toInt()).append('|')
            append((state.sculptureScale * 100f).toInt()).append('|')
            append(state.lightAEnabled).append(state.lightBEnabled).append(state.lightCEnabled).append('|')
            append(isLockedGlow)
        }
        val nowMs = System.currentTimeMillis()
        if (forceShadowUpload || (sig != lastShadowSignature && (nowMs - lastShadowUploadMs >= 32L))) {
            lastShadowSignature = sig
            lastShadowUploadMs = nowMs

            val surface = state.solved.surfaceVoxels
            val gridN = state.solved.volume.size
            val wallALocked = state.alignment.wallAMatchA >= 0.90f || state.alignment.isSwapped90Locked
            val wallBLocked = state.alignment.wallBMatchB >= 0.90f || state.alignment.isSwapped90Locked
            val wallCLocked = (state.alignment.wallCMatchC ?: 0f) >= 0.90f

            // Exact 1:1 physical ratio: curtain half-width in normalized unit-sculpture coordinates
            val wallHalfExtent = (WALL_CURTAIN_SIZE_M * 0.5f) / sculptureWorldSize
            val floorHalfExtent = (FLOOR_CURTAIN_SIZE_M * 0.5f) / sculptureWorldSize

            var totalRenderNs = 0L
            var totalUploadNs = 0L
            var wallCount = 0

            wallAMat?.let { mat ->
                val (rNs, uNs) = wallABuffer.renderAndApply(
                    targetMaterial = mat,
                    gridSize = gridN,
                    surfaceVoxels = surface,
                    rotation = rot,
                    curtainHalfExtent = wallHalfExtent,
                    lockedHalo = wallALocked,
                    lightEnabled = state.lightAEnabled
                )
                totalRenderNs += rNs; totalUploadNs += uNs; wallCount++
            }
            wallBMat?.let { mat ->
                val (rNs, uNs) = wallBBuffer.renderAndApply(
                    targetMaterial = mat,
                    gridSize = gridN,
                    surfaceVoxels = surface,
                    rotation = rot,
                    curtainHalfExtent = wallHalfExtent,
                    lockedHalo = wallBLocked,
                    lightEnabled = state.lightBEnabled
                )
                totalRenderNs += rNs; totalUploadNs += uNs; wallCount++
            }
            if (state.lightCEnabled || state.triAxisEnabled) {
                wallCMat?.let { mat ->
                    val (rNs, uNs) = wallCBuffer.renderAndApply(
                        targetMaterial = mat,
                        gridSize = gridN,
                        surfaceVoxels = surface,
                        rotation = rot,
                        curtainHalfExtent = floorHalfExtent,
                        lockedHalo = wallCLocked,
                        lightEnabled = state.lightCEnabled
                    )
                    totalRenderNs += rNs; totalUploadNs += uNs; wallCount++
                }
            }
            if (forceShadowUpload && wallCount > 0) {
                val rMs = totalRenderNs / 1_000_000.0
                val uMs = totalUploadNs / 1_000_000.0
                Log.e(
                    TAG_SHADOW,
                    String.format(
                        java.util.Locale.US,
                        "ShadowUpload walls=%d renderMs=%.2f uploadMs=%.2f totalMs=%.2f",
                        wallCount,
                        rMs,
                        uMs,
                        rMs + uMs
                    )
                )
            }
        }
    }

    fun releaseAll() {
        wallABuffer.releaseAll()
        wallBBuffer.releaseAll()
        wallCBuffer.releaseAll()
        ownedResources.forEach { res -> runCatching { res.close() } }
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
        val group = Entity().apply {
            setName(name)
            components.set(
                TransformComponent(
                    pos,
                    Quat(rot.x, rot.y, rot.z, rot.w),
                    Vector3.ONE
                )
            )
        }
        val body = ModelEntity(bodyMesh, bodyMat)
        val lens = ModelEntity(lensMesh, lensMat).apply {
            components.set(
                TransformComponent(
                    Vector3(0f, -0.018f, 0f),
                    Quat.identity(),
                    Vector3.ONE
                )
            )
        }
        group.addChild(body)
        group.addChild(lens)
        parent.addChild(group)
        return group
    }

    private fun createPbrMaterial(rgbHex: Int, roughness: Float, metallic: Float): PhysicallyBasedMaterial =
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
        // PICO TextureResource.create(Bitmap) uses bottom-left UV origin (v=0 bottom, v=1 top)
        val vBottom = if (flipV) 1f else 0f
        val vTop = if (flipV) 0f else 1f
        val uvs = listOf(
            Vector2(0f, vBottom),
            Vector2(1f, vBottom),
            Vector2(1f, vTop),
            Vector2(0f, vTop)
        )
        val indices = listOf(0, 1, 2, 0, 2, 3)
        val model = MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            uv0 = uvs
        )
        val bounds = BoundingBox(Vector3(0f, 0f, 0f), Vector3(hw, hh, 0.01f))
        return MeshResource.createWithMeshModel(model, bounds, "curtain_quad_${width}x${height}")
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
        val indices = ArrayList<Int>(mesh.indices.size)
        for (idx in mesh.indices) indices.add(idx)
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            uv0 = uvs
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

/**
 * Zero-allocation reusable pixel/float buffers + double-buffered deferred-close [TextureResource]
 * per shadow wall for leak-free 30 Hz live shadow updates.
 */
private class WallTextureChannel(
    private val wall: ProjectionWall,
    private val resolution: Int = SHADOW_TEX_RES
) {
    private val totalPixels = resolution * resolution
    private val pixelBuffer = IntArray(totalPixels)
    private val occBuffer = FloatArray(totalPixels)
    private val blurTmpBuffer = FloatArray(totalPixels)
    private val bitmap: Bitmap = Bitmap.createBitmap(resolution, resolution, Bitmap.Config.ARGB_8888)
    private val texOption = TextureCreateOption().apply {
        colorSpace = TextureColorSpace.SRGB
        mipmapMode = TextureMipmapMode.NONE
    }

    private var activeTexture: TextureResource? = null
    private var retiringTexture: TextureResource? = null

    fun renderAndApply(
        targetMaterial: UnlitMaterial,
        gridSize: Int,
        surfaceVoxels: IntArray,
        rotation: Rotation3,
        curtainHalfExtent: Float,
        lockedHalo: Boolean,
        lightEnabled: Boolean
    ): Pair<Long, Long> {
        val t0 = System.nanoTime()
        SoftShadowProjector.renderWallShadow(
            gridSize = gridSize,
            surfaceVoxels = surfaceVoxels,
            rotation = rotation,
            wall = wall,
            resolution = resolution,
            blurPasses = 2,
            lockedHalo = lockedHalo,
            lightEnabled = lightEnabled,
            curtainHalfExtent = curtainHalfExtent,
            reusableArgb = pixelBuffer,
            reusableOcc = occBuffer,
            reusableBlurTmp = blurTmpBuffer
        )
        val t1 = System.nanoTime()
        bitmap.setPixels(pixelBuffer, 0, resolution, 0, 0, resolution, resolution)
        var newTex: TextureResource? = null
        try {
            newTex = TextureResource.create(bitmap, texOption)
            targetMaterial.setBaseColorTexture(newTex)
            retiringTexture?.close()
            retiringTexture = activeTexture
            activeTexture = newTex
        } catch (t: Throwable) {
            runCatching { newTex?.close() }
            Log.e(TAG_SHADOW, "WallTextureChannel(${wall.name}) update failed: ${t.message}", t)
        }
        val t2 = System.nanoTime()
        return (t1 - t0) to (t2 - t1)
    }

    fun releaseAll() {
        runCatching { retiringTexture?.close() }
        runCatching { activeTexture?.close() }
        retiringTexture = null
        activeTexture = null
    }
}
