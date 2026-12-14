package com.bykite.shadowsculpt.state

import android.content.Context
import android.util.Log
import com.bykite.shadowsculpt.shadowcore.CarvingMode
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprint
import com.bykite.shadowsculpt.shadowcore.ShadowBlueprintCodec

/**
 * Minimal key-value storage abstraction so gallery persistence is 100% JVM unit-testable
 * without Robolectric or Android runtime mocks.
 */
interface ShadowSculptStorage {
    fun readString(key: String): String?
    fun writeString(key: String, value: String?)
    fun clear()
}

/**
 * In-memory implementation for deterministic JVM tests.
 */
class InMemoryShadowStorage : ShadowSculptStorage {
    private val map = LinkedHashMap<String, String>()

    override fun readString(key: String): String? = map[key]

    override fun writeString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }

    override fun clear() {
        map.clear()
    }
}

/**
 * Android SharedPreferences storage for cold-restart recovery on PICO OS 6.
 */
class SharedPrefsShadowStorage(context: Context) : ShadowSculptStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readString(key: String): String? = runCatching {
        prefs.getString(key, null)
    }.getOrNull()

    override fun writeString(key: String, value: String?) {
        runCatching {
            val editor = prefs.edit()
            if (value == null) editor.remove(key) else editor.putString(key, value)
            editor.apply()
        }.onFailure { t ->
            Log.e(TAG_SHADOW, "SharedPrefs write failed for key=$key: ${t.message}")
        }
    }

    override fun clear() {
        runCatching {
            prefs.edit().clear().apply()
        }.onFailure { t ->
            Log.e(TAG_SHADOW, "SharedPrefs clear failed: ${t.message}")
        }
    }

    companion object {
        private const val PREFS_NAME = "shadowsculpt_gallery_v1"
    }
}

data class PersistedGallerySnapshot(
    val mode: AppMode,
    val currentLevelIndex: Int,
    val unlockedLevelIds: Set<String>,
    val materialPreset: GalleryMaterialPreset,
    val carvingMode: CarvingMode,
    val puzzleChallengeMode: Boolean,
    val customWorkshopBlueprint: ShadowBlueprint?,
    val soundMuted: Boolean = false,
    val hasSolvedScrambledOnce: Boolean = false
)

object ShadowSculptPersistenceCodec {
    private const val KEY_VERSION = "schema_ver"
    private const val KEY_MODE = "app_mode"
    private const val KEY_LEVEL_INDEX = "level_index"
    private const val KEY_UNLOCKED_IDS = "unlocked_ids"
    private const val KEY_MATERIAL = "material_preset"
    private const val KEY_CARVING = "carving_mode"
    private const val KEY_CHALLENGE = "puzzle_challenge_mode"
    private const val KEY_WORKSHOP_BP = "workshop_blueprint_json"
    private const val KEY_SOUND_MUTED = "sound_muted"
    private const val KEY_SOLVED_SCRAMBLED = "solved_scrambled_once"

    fun save(storage: ShadowSculptStorage, snapshot: PersistedGallerySnapshot) {
        storage.writeString(KEY_VERSION, "1")
        storage.writeString(KEY_MODE, snapshot.mode.name)
        storage.writeString(KEY_LEVEL_INDEX, snapshot.currentLevelIndex.toString())
        storage.writeString(KEY_UNLOCKED_IDS, snapshot.unlockedLevelIds.sorted().joinToString(","))
        storage.writeString(KEY_MATERIAL, snapshot.materialPreset.name)
        storage.writeString(KEY_CARVING, snapshot.carvingMode.name)
        storage.writeString(KEY_CHALLENGE, snapshot.puzzleChallengeMode.toString())
        val bpJson = snapshot.customWorkshopBlueprint?.let { runCatching { ShadowBlueprintCodec.encode(it) }.getOrNull() }
        storage.writeString(KEY_WORKSHOP_BP, bpJson)
        storage.writeString(KEY_SOUND_MUTED, snapshot.soundMuted.toString())
        storage.writeString(KEY_SOLVED_SCRAMBLED, snapshot.hasSolvedScrambledOnce.toString())
    }

    fun load(storage: ShadowSculptStorage): PersistedGallerySnapshot? {
        if (storage.readString(KEY_VERSION) == null) return null
        val mode = storage.readString(KEY_MODE)
            ?.let { raw -> AppMode.entries.firstOrNull { it.name == raw } }
            ?: AppMode.PUZZLE
        val levelIdx = storage.readString(KEY_LEVEL_INDEX)?.toIntOrNull() ?: 0
        val unlocked = storage.readString(KEY_UNLOCKED_IDS)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        val material = storage.readString(KEY_MATERIAL)
            ?.let { raw -> GalleryMaterialPreset.entries.firstOrNull { it.name == raw } }
            ?: GalleryMaterialPreset.PLASTER
        val carving = storage.readString(KEY_CARVING)
            ?.let { raw -> CarvingMode.entries.firstOrNull { it.name == raw } }
            ?: CarvingMode.SCULPTED
        val challenge = storage.readString(KEY_CHALLENGE)?.toBooleanStrictOrNull() ?: false
        val workshopBp = storage.readString(KEY_WORKSHOP_BP)?.let { raw ->
            runCatching { ShadowBlueprintCodec.decode(raw) }.getOrNull()
        }
        val soundMuted = storage.readString(KEY_SOUND_MUTED)?.toBooleanStrictOrNull() ?: false
        val solvedScrambled = storage.readString(KEY_SOLVED_SCRAMBLED)?.toBooleanStrictOrNull() ?: false
        return PersistedGallerySnapshot(
            mode = mode,
            currentLevelIndex = levelIdx,
            unlockedLevelIds = unlocked,
            materialPreset = material,
            carvingMode = carving,
            puzzleChallengeMode = challenge,
            customWorkshopBlueprint = workshopBp,
            soundMuted = soundMuted,
            hasSolvedScrambledOnce = solvedScrambled
        )
    }
}
