package com.bykite.shadowsculpt

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.util.Log
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.PresetCatalog
import com.bykite.shadowsculpt.state.AppMode
import com.bykite.shadowsculpt.state.GalleryMaterialPreset
import com.bykite.shadowsculpt.state.ShadowSculptStore
import com.bykite.shadowsculpt.state.TAG_SHADOW
import com.pico.spatial.ui.foundation.dsl.launch
import java.util.Locale

class ShadowSculptApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.e(TAG_SHADOW, "ShadowSculptApplication onCreate: booting PICO Spatial app")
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
                        "angles" -> {
                            val yaw = intent.getFloatExtra("yaw", 0f)
                            val pitch = intent.getFloatExtra("pitch", 0f)
                            val roll = intent.getFloatExtra("roll", 0f)
                            ShadowSculptStore.setAngles(yaw, pitch, roll)
                        }
                        "morph90" -> ShadowSculptStore.triggerMagicMorph90()
                        "align" -> ShadowSculptStore.alignToIdentity()
                        "scramble" -> ShadowSculptStore.scrambleCurrentLevel()
                        "turntable" -> ShadowSculptStore.toggleAutoTurntable()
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
                        "stamp" -> {
                            val face = (intent.getStringExtra("face") ?: "A").uppercase(Locale.US).firstOrNull() ?: 'A'
                            val stampId = intent.getStringExtra("id") ?: "heart"
                            PresetCatalog.workshopStamps.firstOrNull { it.id == stampId }
                                ?.let { ShadowSculptStore.applyStamp(face, it.grid, it.label) }
                        }
                        "export_stl" -> ShadowSculptStore.exportBinaryStl(context)
                        "export_json" -> ShadowSculptStore.exportBlueprintJson(context)
                        "status" -> Unit
                    }
                    val st = ShadowSculptStore.state.value
                    val m = st.solved.metrics
                    Log.e(
                        TAG_SHADOW,
                        "PROBE_STATE cmd=$cmd mode=${st.mode.name} level=${st.currentLevel.blueprint.id} " +
                            "yaw=${"%.1f".format(Locale.US, st.yawDeg)} pitch=${"%.1f".format(Locale.US, st.pitchDeg)} " +
                            "mat=${st.materialPreset.name} carve=${st.carvingMode.name} " +
                            "matchA=${(st.alignment.wallAMatchA * 100).toInt()}% " +
                            "matchB=${(st.alignment.wallBMatchB * 100).toInt()}% " +
                            "swap90=${(st.alignment.wallAMatchSwappedB * 100).toInt()}% " +
                            "locked=${st.alignment.isLocked} vox=${m.voxelCount} comp=${m.componentCount} " +
                            "tris=${m.greedyTriangleCount} red=${"%.1f".format(Locale.US, m.meshReductionRatio * 100f)}%"
                    )
                }
            },
            filter,
            RECEIVER_EXPORTED
        )
    }

    companion object {
        const val ACTION_DEBUG_PROBE = "com.bykite.shadowsculpt.DEBUG_PROBE"
    }
}
