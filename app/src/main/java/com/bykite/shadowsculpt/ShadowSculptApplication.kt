package com.bykite.shadowsculpt

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.Process
import android.util.Log
import com.bykite.shadowsculpt.audio.ShadowSoundEngine
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.SharedPrefsShadowStorage
import com.bykite.shadowsculpt.state.TAG_SHADOW
import com.pico.spatial.ui.foundation.dsl.launch
import java.util.Locale

class ShadowSculptApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.e(TAG_SHADOW, "ShadowSculptApplication onCreate: booting PICO Spatial app pid=${Process.myPid()}")
        ShadowSculptStore.attachStorage(SharedPrefsShadowStorage(this), restoreIfPresent = true)
        ShadowSoundEngine.muted = ShadowSculptStore.state.value.soundMuted
        ShadowSculptStore.attachSoundSink(ShadowSoundEngine)
        registerDebugProbeIfDebuggable()
        launch(::mainApp)
    }

    private fun registerDebugProbeIfDebuggable() {
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebuggable) return

        val filter = IntentFilter(ACTION_DEBUG_PROBE)
        registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val cmd = intent.getStringExtra("cmd") ?: "status"
                    when (cmd) {
                        "mode" -> {
                            val modeName = intent.getStringExtra("value") ?: "PUZZLE"
                            AppMode.entries.firstOrNull { it.name.equals(modeName, true) }
                                ?.let { ShadowSculptStore.setMode(it) }
                        }
                        "level" -> {
                            val idx = intent.getIntExtra("idx", 0)
                            val scrambled = intent.getBooleanExtra("scrambled", false)
                            ShadowSculptStore.selectLevel(idx, scrambled)
                        }
                        "next_level" -> ShadowSculptStore.selectNextLevel()
                        "challenge_mode" -> {
                            val enabled = intent.getBooleanExtra("enabled", true)
                            ShadowSculptStore.setPuzzleChallengeMode(enabled)
                        }
                        "angles" -> {
                            val yaw = intent.getFloatExtra("yaw", 0f)
                            val pitch = intent.getFloatExtra("pitch", 0f)
                            val roll = intent.getFloatExtra("roll", 0f)
                            ShadowSculptStore.setAngles(yaw, pitch, roll)
                        }
                        "rotate_delta" -> {
                            val dy = intent.getFloatExtra("dyaw", 0f)
                            val dp = intent.getFloatExtra("dpitch", 0f)
                            val dr = intent.getFloatExtra("droll", 0f)
                            ShadowSculptStore.rotateByDelta(dy, dp, dr)
                        }
                        "drag_solve" -> {
                            val steps = intent.getIntExtra("steps", 12).coerceIn(4, 30)
                            repeat(steps) { idx ->
                                val cur = ShadowSculptStore.state.value
                                if (!cur.alignment.isLocked) {
                                    val rem = (steps - idx).coerceAtLeast(1)
                                    ShadowSculptStore.rotateByDelta(
                                        deltaYawDeg = -cur.yawDeg / rem,
                                        deltaPitchDeg = -cur.pitchDeg / rem
                                    )
                                }
                            }
                        }
                        "morph90" -> ShadowSculptStore.triggerMagicMorph90()
                        "align" -> ShadowSculptStore.alignToIdentity()
                        "scramble" -> ShadowSculptStore.scrambleCurrentLevel()
                        "turntable" -> ShadowSculptStore.toggleAutoTurntable()
                        "tour" -> ShadowSculptStore.toggleMagicTour()
                        "mute" -> {
                            val muted = intent.getBooleanExtra("muted", !ShadowSculptStore.state.value.soundMuted)
                            ShadowSculptStore.toggleSoundMuted(muted)
                            ShadowSoundEngine.muted = ShadowSculptStore.state.value.soundMuted
                        }
                        "material" -> {
                            val mat = intent.getStringExtra("value") ?: "PLASTER"
                            GalleryMaterialPreset.entries.firstOrNull { it.name.equals(mat, true) }
                                ?.let { ShadowSculptStore.setMaterial(it) }
                        }
                        "carving" -> {
                            val c = intent.getStringExtra("value") ?: "SCULPTED"
                            CarvingMode.entries.firstOrNull { it.name.equals(c, true) }
                                ?.let { ShadowSculptStore.setCarvingMode(it) }
                        }
                        "lights" -> {
                            val a = if (intent.hasExtra("a")) intent.getBooleanExtra("a", true) else null
                            val b = if (intent.hasExtra("b")) intent.getBooleanExtra("b", true) else null
                            val c = if (intent.hasExtra("c")) intent.getBooleanExtra("c", false) else null
                            ShadowSculptStore.setLights(a, b, c)
                        }
                        "tri_axis" -> {
                            val enabled = intent.getBooleanExtra("enabled", true)
                            ShadowSculptStore.toggleTriAxisWorkshop(enabled)
                        }
                        "stamp" -> {
                            val face = (intent.getStringExtra("face") ?: "A").uppercase(Locale.US).firstOrNull() ?: 'A'
                            val stampId = intent.getStringExtra("id") ?: "heart"
                            PresetCatalog.workshopStamps.firstOrNull { it.id == stampId }
                                ?.let { ShadowSculptStore.applyStamp(face, it.grid, it.label) }
                        }
                        "paint" -> {
                            val face = (intent.getStringExtra("face") ?: "A").uppercase(Locale.US).firstOrNull() ?: 'A'
                            val col = intent.getIntExtra("col", 12)
                            val row = intent.getIntExtra("row", 0)
                            ShadowSculptStore.setWorkshopTool(eraseMode = false, brushRadius = 0)
                            ShadowSculptStore.paintCell(face, col, row)
                        }
                        "undo" -> ShadowSculptStore.undoWorkshop()
                        "redo" -> ShadowSculptStore.redoWorkshop()
                        "auto_align" -> ShadowSculptStore.autoAlignWorkshopEnvelopes()
                        "export_stl" -> ShadowSculptStore.exportBinaryStl(context)
                        "export_json" -> ShadowSculptStore.exportBlueprintJson(context)
                        "import_json" -> ShadowSculptStore.importLatestBlueprintJson(context)
                        "reset_progress" -> ShadowSculptStore.resetAllProgress()
                        "heartbeat", "status" -> Unit
                    }
                    val st = ShadowSculptStore.state.value
                    val m = st.solved.metrics
                    val rt = Runtime.getRuntime()
                    val heapMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
                    Log.e(
                        TAG_SHADOW,
                        "PROBE_STATE cmd=$cmd pid=${Process.myPid()} heapMb=${"%.1f".format(Locale.US, heapMb)} " +
                            "mode=${st.mode.name} level=${st.currentLevel.blueprint.id} unlocked=${st.unlockedLevelIds.size} " +
                            "rev=${st.sculptureRevision} yaw=${"%.1f".format(Locale.US, st.yawDeg)} pitch=${"%.1f".format(Locale.US, st.pitchDeg)} " +
                            "morph=${st.morphTargetYawDeg?.let { "%.0f".format(Locale.US, it) } ?: "none"} " +
                            "tour=${st.magicTourActive} step=${st.magicTourStep} muted=${st.soundMuted} " +
                            "mat=${st.materialPreset.name} carve=${st.carvingMode.name} " +
                            "canUndo=${st.canUndo} canRedo=${st.canRedo} " +
                            "matchA=${(st.alignment.wallAMatchA * 100).toInt()}% " +
                            "matchB=${(st.alignment.wallBMatchB * 100).toInt()}% " +
                            "swap90=${(st.alignment.wallAMatchSwappedB * 100).toInt()}% " +
                            "locked=${st.alignment.isLocked} vox=${m.voxelCount} comp=${m.componentCount} " +
                            "nmE=${m.nonManifoldEdgeCount} nmV=${m.nonManifoldVertexCount} manifold=${m.isWatertightManifold} " +
                            "tris=${m.greedyTriangleCount} red=${"%.1f".format(Locale.US, m.meshReductionRatio * 100f)}%"
                    )
                }
            },
            filter,
            "android.permission.DUMP",
            null,
            RECEIVER_EXPORTED
        )
    }

    companion object {
        const val ACTION_DEBUG_PROBE = "com.bykite.shadowsculpt.DEBUG_PROBE"
    }
}
