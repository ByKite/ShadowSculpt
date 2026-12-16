package com.bykite.shadowsculpt.shadowcore

import java.util.Locale

/**
 * Open, human-readable `.shadow.json` blueprint specification for ShadowSculpt.
 *
 * Allows exporting, sharing, and re-importing dual-face or tri-face visual-hull sculptures
 * with zero external JSON library dependencies.
 */
data class ShadowBlueprint(
    val schemaVersion: String = SCHEMA_VERSION,
    val id: String,
    val title: String,
    val subtitle: String,
    val gridSize: Int = SilhouetteGrid.DEFAULT_GRID_SIZE,
    val carvingMode: CarvingMode = CarvingMode.SCULPTED,
    val faceA: SilhouetteGrid,
    val faceB: SilhouetteGrid,
    val faceC: SilhouetteGrid? = null,
    val scrambleYawDeg: Float = 38f,
    val scramblePitchDeg: Float = 22f,
    val scrambleRollDeg: Float = 0f,
    val pose: RibbonPose = RibbonPose.RISE
) {
    val isTriAxis: Boolean get() = faceC != null

    companion object {
        const val SCHEMA_VERSION = "shadowsculpt.v1"
    }
}

object ShadowBlueprintCodec {

    fun encode(blueprint: ShadowBlueprint): String = buildString {
        append("{\n")
        append("  \"schemaVersion\": \"").append(escape(blueprint.schemaVersion)).append("\",\n")
        append("  \"id\": \"").append(escape(blueprint.id)).append("\",\n")
        append("  \"title\": \"").append(escape(blueprint.title)).append("\",\n")
        append("  \"subtitle\": \"").append(escape(blueprint.subtitle)).append("\",\n")
        append("  \"gridSize\": ").append(blueprint.gridSize).append(",\n")
        append("  \"carvingMode\": \"").append(blueprint.carvingMode.name).append("\",\n")
        if (blueprint.pose != RibbonPose.RISE) append("  \"pose\": \"").append(blueprint.pose.name).append("\",\n")
        append(String.format(Locale.US, "  \"scrambleYawDeg\": %.2f,\n", blueprint.scrambleYawDeg))
        append(String.format(Locale.US, "  \"scramblePitchDeg\": %.2f,\n", blueprint.scramblePitchDeg))
        append(String.format(Locale.US, "  \"scrambleRollDeg\": %.2f,\n", blueprint.scrambleRollDeg))
        appendStringArray("faceA", blueprint.faceA.toAsciiRows(), trailingComma = true)
        appendStringArray("faceB", blueprint.faceB.toAsciiRows(), trailingComma = blueprint.faceC != null)
        if (blueprint.faceC != null) {
            appendStringArray("faceC", blueprint.faceC.toAsciiRows(), trailingComma = false)
        }
        append("}\n")
    }

    fun decode(json: String): ShadowBlueprint {
        val schema = extractString(json, "schemaVersion") ?: ShadowBlueprint.SCHEMA_VERSION
        val id = extractString(json, "id") ?: throw IllegalArgumentException("Missing 'id' in blueprint JSON")
        val title = extractString(json, "title") ?: id
        val subtitle = extractString(json, "subtitle") ?: ""
        val gridSize = extractInt(json, "gridSize") ?: SilhouetteGrid.DEFAULT_GRID_SIZE
        val poseName = extractString(json, "pose")
        val modeName = extractString(json, "carvingMode") ?: CarvingMode.SCULPTED.name
        val carvingMode = CarvingMode.entries.firstOrNull { it.name == modeName } ?: CarvingMode.SCULPTED
        val yaw = extractFloat(json, "scrambleYawDeg") ?: 38f
        val pitch = extractFloat(json, "scramblePitchDeg") ?: 22f
        val roll = extractFloat(json, "scrambleRollDeg") ?: 0f

        val rowsA = extractStringArray(json, "faceA")
            ?: throw IllegalArgumentException("Missing 'faceA' array in blueprint JSON")
        val rowsB = extractStringArray(json, "faceB")
            ?: throw IllegalArgumentException("Missing 'faceB' array in blueprint JSON")
        val rowsC = extractStringArray(json, "faceC")

        return ShadowBlueprint(
            schemaVersion = schema,
            id = id,
            title = title,
            subtitle = subtitle,
            gridSize = gridSize,
            carvingMode = carvingMode,
            faceA = SilhouetteGrid.fromAscii(rowsA, gridSize),
            faceB = SilhouetteGrid.fromAscii(rowsB, gridSize),
            faceC = rowsC?.let { SilhouetteGrid.fromAscii(it, gridSize) },
            scrambleYawDeg = yaw,
            scramblePitchDeg = pitch,
            scrambleRollDeg = roll,
            pose = RibbonPose.entries.firstOrNull { it.name == poseName } ?: RibbonPose.RISE
        )
    }

    private fun StringBuilder.appendStringArray(key: String, rows: List<String>, trailingComma: Boolean) {
        append("  \"").append(key).append("\": [\n")
        rows.forEachIndexed { idx, row ->
            append("    \"").append(escape(row)).append("\"")
            if (idx < rows.lastIndex) append(',')
            append('\n')
        }
        append("  ]")
        if (trailingComma) append(',')
        append('\n')
    }

    private fun escape(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun unescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> append('\\')
                    '"' -> append('"')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> append(s[i + 1])
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }

    private fun extractString(json: String, key: String): String? {
        val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        val match = regex.find(json) ?: return null
        return unescape(match.groupValues[1])
    }

    private fun extractInt(json: String, key: String): Int? {
        val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(-?\\d+)")
        return regex.find(json)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun extractFloat(json: String, key: String): Float? {
        val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")
        return regex.find(json)?.groupValues?.get(1)?.toFloatOrNull()
    }

    private fun extractStringArray(json: String, key: String): List<String>? {
        val keyRegex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\\[")
        val keyMatch = keyRegex.find(json) ?: return null
        val startIdx = keyMatch.range.last + 1
        val endIdx = json.indexOf(']', startIdx)
        if (endIdx < 0) return null
        val block = json.substring(startIdx, endIdx)
        val itemRegex = Regex("\"((?:\\\\.|[^\"\\\\])*)\"")
        return itemRegex.findAll(block).map { unescape(it.groupValues[1]) }.toList()
    }
}
