package com.bykite.shadowsculpt.shadowcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class ShadowCoreTest {

    @Test
    fun t01_silhouetteGridAsciiRoundTripAndScreenMapping() {
        val src = PresetCatalog.byId("bird_fish").blueprint.faceA
        val ascii = src.toAsciiRows()
        assertEquals(24, ascii.size)
        assertTrue(ascii.all { it.length == 24 })

        val parsed = SilhouetteGrid.fromAscii(ascii, 24)
        assertEquals(src, parsed)
        assertEquals(1.0f, src.iouWith(parsed), 1e-5f)

        // Screen pixel row 0 corresponds to top (v = 23)
        val edited = SilhouetteGrid.empty(24).withScreenPixel(col = 5, rowTopDown = 0, filled = true)
        assertTrue(edited.get(5, 23))
        assertTrue(edited.getScreenPixel(5, 0))
        assertFalse(edited.get(5, 0))

        // Brush fills circular neighborhood cleanly
        val brushed = SilhouetteGrid.empty(24).withBrush(col = 12, rowTopDown = 12, radius = 2, filled = true)
        assertTrue(brushed.filledCount() >= 13)
    }

    @Test
    fun t02_rowCompatibilityDetectsExactMismatchedRows() {
        val faceA = SilhouetteGrid.fromFunction(24) { x, y -> x in 8..15 && y in 4..18 }
        val faceB = SilhouetteGrid.fromFunction(24) { z, y -> z in 8..15 && y in 6..20 }

        val report = RowCompatibility.check(faceA, faceB)
        assertFalse(report.isCompatible)
        assertEquals(listOf(4, 5), report.aOnlyRows)
        assertEquals(listOf(19, 20), report.bOnlyRows)
        assertEquals(16, report.missingPixelsA) // 2 rows * 8 cols
        assertEquals(16, report.missingPixelsB) // 2 rows * 8 cols
        assertEquals(0, report.missingPixelsC)
    }

    @Test
    fun t03_autoAlignEnvelopesGuaranteesTwoFaceCompatibility() {
        val cases = listOf(
            // Offset vertical ranges
            SilhouetteGrid.fromFunction(24) { x, y -> x in 6..14 && y in 2..10 } to
                SilhouetteGrid.fromFunction(24) { z, y -> z in 8..18 && y in 12..21 },
            // One silhouette with interior horizontal gap
            SilhouetteGrid.fromFunction(24) { x, y -> x in 8..14 && (y in 4..8 || y in 13..18) } to
                SilhouetteGrid.fromFunction(24) { z, y -> z in 7..16 && y in 5..19 },
            // Thin vs tall silhouettes
            SilhouetteGrid.fromFunction(24) { x, y -> x in 10..13 && y in 10..12 } to
                SilhouetteGrid.fromFunction(24) { z, y -> z in 5..18 && y in 3..20 }
        )

        for ((a, b) in cases) {
            val aligned = RowCompatibility.autoAlignEnvelopes(a, b)
            assertTrue(
                "Aligned pair must be 100% compatible, report=${aligned.reportAfterAlign}",
                aligned.reportAfterAlign.isCompatible
            )
            val solved = VisualHullSolver.solve(aligned.faceA, aligned.faceB, carvingMode = CarvingMode.SCULPTED)
            assertEquals(1.0f, solved.metrics.exactMatchRatioA, 1e-5f)
            assertEquals(1.0f, solved.metrics.exactMatchRatioB, 1e-5f)
        }
    }

    @Test
    fun t04_autoAlignThreeFaceEnvelopesProducesValidSolid() {
        val a = SilhouetteGrid.fromFunction(24) { x, y -> x in 4..14 && y in 4..14 }
        val b = SilhouetteGrid.fromFunction(24) { z, y -> z in 8..18 && y in 6..18 }
        val c = SilhouetteGrid.fromFunction(24) { x, z -> x in 6..16 && z in 4..14 }

        val aligned = RowCompatibility.autoAlignEnvelopes(a, b, c)
        assertTrue(aligned.reportAfterAlign.isCompatible)
        val solved = VisualHullSolver.solve(aligned.faceA, aligned.faceB, aligned.faceC)
        assertEquals(1.0f, solved.metrics.exactMatchRatioA, 1e-5f)
        assertEquals(1.0f, solved.metrics.exactMatchRatioB, 1e-5f)
        assertEquals(1.0f, solved.metrics.exactMatchRatioC!!, 1e-5f)
    }

    @Test
    fun t05_allTwelveCuratedLevelsAre100PercentRowCompatible() {
        assertEquals(12, PresetCatalog.levels.size)
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            val compat = RowCompatibility.check(bp.faceA, bp.faceB, bp.faceC)
            assertTrue(
                "Level ${bp.id} (${bp.title}) failed row compatibility: $compat",
                compat.isCompatible
            )
            assertTrue("Level ${bp.id} faceA empty", bp.faceA.filledCount() > 20)
            assertTrue("Level ${bp.id} faceB empty", bp.faceB.filledCount() > 20)
        }
    }

    @Test
    fun t06_allTwelveLevelsExactProjectionFidelityAndSingleComponent() {
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            for (mode in listOf(CarvingMode.SCULPTED, CarvingMode.MINIMAL_ILLUSION)) {
                val solved = VisualHullSolver.solve(
                    faceA = bp.faceA,
                    faceB = bp.faceB,
                    faceC = bp.faceC,
                    carvingMode = mode,
                    bridgePolicy = BridgePolicy.STRICT_SHADOW_ONLY
                )
                assertEquals(
                    "Level ${bp.id} ($mode) Face A must be 100% exact",
                    1.0f,
                    solved.metrics.exactMatchRatioA,
                    1e-5f
                )
                assertEquals(
                    "Level ${bp.id} ($mode) Face B must be 100% exact",
                    1.0f,
                    solved.metrics.exactMatchRatioB,
                    1e-5f
                )
                if (bp.faceC != null) {
                    assertEquals(
                        "Level ${bp.id} ($mode) Face C must be 100% exact",
                        1.0f,
                        solved.metrics.exactMatchRatioC!!,
                        1e-5f
                    )
                }
                assertEquals(
                    "Level ${bp.id} ($mode) must be 100% single-body printable without shadow distortion",
                    1,
                    solved.metrics.componentCount
                )
                assertEquals(0, solved.metrics.externalBridgeVoxelCount)
            }
        }
    }

    @Test
    fun t07_minimalIllusionCarvingRemovesSignificantRedundantVoxels() {
        for (id in listOf("bird_fish", "heart_bolt", "kong_jian")) {
            val bp = PresetCatalog.byId(id).blueprint
            val minimal = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.MINIMAL_ILLUSION)
            assertTrue(
                "Expected minimal carving ratio > 40% on $id, got ${minimal.metrics.carvedRatio}",
                minimal.metrics.carvedRatio > 0.40f
            )
            assertEquals(1.0f, minimal.metrics.exactMatchRatioA, 1e-5f)
            assertEquals(1.0f, minimal.metrics.exactMatchRatioB, 1e-5f)
            assertEquals(1, minimal.metrics.componentCount)
        }
    }

    @Test
    fun t08_carvingModesProduceMonotonicVoxelCountWithIdenticalShadows() {
        val bp = PresetCatalog.byId("bird_fish").blueprint
        val full = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.FULL_HULL)
        val sculpted = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.SCULPTED)
        val minimal = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.MINIMAL_ILLUSION)

        assertTrue(full.metrics.voxelCount > sculpted.metrics.voxelCount)
        assertTrue(sculpted.metrics.voxelCount >= minimal.metrics.voxelCount)
        assertEquals(full.volume.projectA(), sculpted.volume.projectA())
        assertEquals(full.volume.projectB(), sculpted.volume.projectB())
        assertEquals(full.volume.projectA(), minimal.volume.projectA())
        assertEquals(full.volume.projectB(), minimal.volume.projectB())
    }

    @Test
    fun t09_mst26BridgingConnectsTwoDisjointIslandsIntoSinglePrintableBody() {
        // Two completely separate islands in both A and B (gap in Y from 7..14)
        val faceA = SilhouetteGrid.fromFunction(24) { x, y ->
            (x in 4..7 && y in 3..6) || (x in 16..19 && y in 15..18)
        }
        val faceB = SilhouetteGrid.fromFunction(24) { z, y ->
            (z in 4..7 && y in 3..6) || (z in 16..19 && y in 15..18)
        }

        val strict = VisualHullSolver.solve(
            faceA, faceB,
            carvingMode = CarvingMode.FULL_HULL,
            bridgePolicy = BridgePolicy.STRICT_SHADOW_ONLY
        )
        assertEquals(2, strict.metrics.componentCount)

        val bridged = VisualHullSolver.solve(
            faceA, faceB,
            carvingMode = CarvingMode.SCULPTED,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT
        )
        assertEquals(1, bridged.metrics.componentCount)
        assertTrue(bridged.metrics.isPrintableSingleBody)
        assertTrue(bridged.metrics.externalBridgeVoxelCount > 0)
    }

    @Test
    fun t10_mst26BridgingConnectsFourDisjointIslandsIntoOneComponent() {
        val faceA = SilhouetteGrid.fromFunction(24) { x, y ->
            (x in 2..4 && y in 2..4) ||
                (x in 18..20 && y in 2..4) ||
                (x in 2..4 && y in 18..20) ||
                (x in 18..20 && y in 18..20)
        }
        val faceB = SilhouetteGrid.fromFunction(24) { z, y ->
            (z in 2..4 && y in 2..4) ||
                (z in 18..20 && y in 18..20)
        }

        val bridged = VisualHullSolver.solve(
            faceA, faceB,
            carvingMode = CarvingMode.FULL_HULL,
            bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT
        )
        assertEquals(1, bridged.metrics.componentCount)
        assertTrue(bridged.metrics.externalBridgeVoxelCount >= 10)
    }

    @Test
    fun t11_greedyMesherSingleVoxelProducesExact12Triangles() {
        val vol = VoxelVolume(8)
        vol.set(3, 4, 5, true)
        val mesh = GreedyMesher.buildMesh(vol, extent = 1.0f)

        assertEquals(12, mesh.triangleCount)
        assertEquals(24, mesh.vertexCount)
        assertEquals(36, mesh.indices.size)
        val step = 1.0f / 8f
        assertEquals(3 * step - 0.5f, mesh.minBounds[0], 1e-5f)
        assertEquals(4 * step - 0.5f, mesh.maxBounds[0], 1e-5f)
    }

    @Test
    fun t12_greedyMesherSolidCubeCompresses99Percent() {
        val vol = VoxelVolume(12)
        for (y in 1..10) for (z in 1..10) for (x in 1..10) vol.set(x, y, z, true)
        val naiveTris = vol.countExposedFaces() * 2
        val mesh = GreedyMesher.buildMesh(vol)

        assertEquals(1200, naiveTris)
        assertEquals(12, mesh.triangleCount)
        val reduction = 1f - mesh.triangleCount.toFloat() / naiveTris.toFloat()
        assertEquals(0.99f, reduction, 1e-4f)
    }

    @Test
    fun t13_greedyMesherCuratedLevelsCompressionAndFiniteCoords() {
        var totalNaive = 0L
        var totalGreedy = 0L
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            val fullSolved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, CarvingMode.FULL_HULL)
            assertTrue(
                "FULL_HULL mesh reduction on ${bp.id} should be >= 70%, got ${fullSolved.metrics.meshReductionRatio}",
                fullSolved.metrics.meshReductionRatio >= 0.70f
            )

            val defaultSolved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, bp.carvingMode)
            totalNaive += defaultSolved.metrics.naiveTriangleCount
            totalGreedy += defaultSolved.metrics.greedyTriangleCount

            val mesh = defaultSolved.mesh
            assertFalse(mesh.isEmpty)
            for (p in mesh.positions) assertTrue("Non-finite position", p.isFinite())
            for (n in mesh.normals) assertTrue("Non-finite normal", n.isFinite())
            for (uv in mesh.uvs) assertTrue("Non-finite uv", uv.isFinite())
            for (idx in mesh.indices) assertTrue(idx in 0 until mesh.vertexCount)
        }
        val avgReduction = 1f - totalGreedy.toFloat() / totalNaive.toFloat()
        assertTrue("Average greedy reduction across 12 curated levels should be >= 65%, got $avgReduction", avgReduction >= 0.65f)
    }

    @Test
    fun t14_greedyMesherOutwardCcwWindingMatchesVertexNormalsOnEveryTriangle() {
        for (id in listOf("bird_fish", "kong_jian", "geb_trinity")) {
            val bp = PresetCatalog.byId(id).blueprint
            val mesh = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, bp.carvingMode).mesh

            for (t in 0 until mesh.triangleCount) {
                val i0 = mesh.indices[t * 3]
                val i1 = mesh.indices[t * 3 + 1]
                val i2 = mesh.indices[t * 3 + 2]

                val ax = mesh.positions[i0 * 3]; val ay = mesh.positions[i0 * 3 + 1]; val az = mesh.positions[i0 * 3 + 2]
                val bx = mesh.positions[i1 * 3]; val by = mesh.positions[i1 * 3 + 1]; val bz = mesh.positions[i1 * 3 + 2]
                val cx = mesh.positions[i2 * 3]; val cy = mesh.positions[i2 * 3 + 1]; val cz = mesh.positions[i2 * 3 + 2]

                val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
                val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az

                // Geometric CCW normal = e1 x e2
                val gx = e1y * e2z - e1z * e2y
                val gy = e1z * e2x - e1x * e2z
                val gz = e1x * e2y - e1y * e2x
                val gLen = sqrt(gx * gx + gy * gy + gz * gz)
                assertTrue("Degenerate triangle $t in $id", gLen > 1e-7f)

                val nx = mesh.normals[i0 * 3]; val ny = mesh.normals[i0 * 3 + 1]; val nz = mesh.normals[i0 * 3 + 2]
                val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                assertEquals("Unit normal expected", 1.0f, nLen, 1e-4f)

                val dot = (gx * nx + gy * ny + gz * nz) / gLen
                assertTrue("Inverted triangle winding at tri $t in $id: dot=$dot", dot > 0.99f)
            }
        }
    }

    @Test
    fun t15_greedyMesherEmptyVolumeReturnsCleanEmptyMesh() {
        val mesh = GreedyMesher.buildMesh(VoxelVolume(24))
        assertTrue(mesh.isEmpty)
        assertEquals(0, mesh.vertexCount)
        assertEquals(0, mesh.triangleCount)
    }

    @Test
    fun t16_rotation3IdentityAnd90DegreeYawExact() {
        val q0 = Rotation3.IDENTITY
        val q90 = Rotation3.fromYawPitchRollDeg(90f, 0f, 0f)
        assertEquals(90f, q0.angularDistanceDeg(q90), 1e-3f)

        val m = q90.toMatrix3x3()
        // Rotating (1, 0, 0) by +90 deg around +Y gives (0, 0, -1)
        assertEquals(0f, m[0], 1e-4f)
        assertEquals(0f, m[3], 1e-4f)
        assertEquals(-1f, m[6], 1e-4f)
        // Rotating (0, 0, 1) by +90 deg around +Y gives (+1, 0, 0)
        assertEquals(1f, m[2], 1e-4f)
        assertEquals(0f, m[5], 1e-4f)
        assertEquals(0f, m[8], 1e-4f)
    }

    @Test
    fun t17_softShadowProjectorDiscreteGridMatchesVolumeAtIdentity() {
        val bp = PresetCatalog.byId("geb_trinity").blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, CarvingMode.SCULPTED)

        val pA = SoftShadowProjector.projectDiscreteGrid(24, solved.surfaceVoxels, Rotation3.IDENTITY, ProjectionWall.WALL_A_AMBER)
        val pB = SoftShadowProjector.projectDiscreteGrid(24, solved.surfaceVoxels, Rotation3.IDENTITY, ProjectionWall.WALL_B_CELADON)
        val pC = SoftShadowProjector.projectDiscreteGrid(24, solved.surfaceVoxels, Rotation3.IDENTITY, ProjectionWall.WALL_C_LUNAR)

        assertEquals(1.0f, pA.iouWith(bp.faceA), 1e-5f)
        assertEquals(1.0f, pB.iouWith(bp.faceB), 1e-5f)
        assertEquals(1.0f, pC.iouWith(bp.faceC!!), 1e-5f)
    }

    @Test
    fun t18_90DegreeYawRotationMorphsBirdIntoFishOnWallA() {
        val bp = PresetCatalog.byId("bird_fish").blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.SCULPTED)

        val at0 = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
        assertEquals(1.0f, at0.wallAMatchA, 1e-5f)
        assertEquals(1.0f, at0.wallBMatchB, 1e-5f)
        assertTrue(at0.isLocked)

        val at90 = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.fromYawPitchRollDeg(90f, 0f, 0f))
        assertEquals("At yaw=+90°, Wall A must morph cleanly into Fish (Target B)", 1.0f, at90.wallAMatchSwappedB, 1e-4f)
        assertTrue(at90.isSwapped90Locked)
    }

    @Test
    fun t19_allLevelsDropAlignmentAtScrambledOrientationAndLockAtIdentity() {
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, bp.carvingMode)

            val scrambledRot = Rotation3.fromYawPitchRollDeg(bp.scrambleYawDeg, bp.scramblePitchDeg, bp.scrambleRollDeg)
            val scrambledStatus = SoftShadowProjector.evaluateLiveAlignment(solved, scrambledRot)
            assertFalse(
                "Level ${bp.id} must NOT be locked at its scramble angle (score=${scrambledStatus.combinedScore})",
                scrambledStatus.isLocked
            )

            val identityStatus = SoftShadowProjector.evaluateLiveAlignment(solved, Rotation3.IDENTITY)
            assertTrue("Level ${bp.id} must lock at identity", identityStatus.isLocked)
            assertEquals(1.0f, identityStatus.combinedScore, 1e-5f)
        }
    }

    @Test
    fun t20_softShadowProjectorProducesPenumbraAndLockHalo() {
        val bp = PresetCatalog.byId("bird_fish").blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.SCULPTED)

        val bufNormal = SoftShadowProjector.renderWallShadow(
            gridSize = 24,
            surfaceVoxels = solved.surfaceVoxels,
            rotation = Rotation3.IDENTITY,
            wall = ProjectionWall.WALL_A_AMBER,
            resolution = 128,
            blurPasses = 2,
            lockedHalo = false
        )
        assertEquals(128 * 128, bufNormal.argbPixels.size)
        assertTrue("Shadow coverage should be realistic (5%-65%)", bufNormal.shadowCoverageRatio in 0.05f..0.65f)

        val bufLocked = SoftShadowProjector.renderWallShadow(
            gridSize = 24,
            surfaceVoxels = solved.surfaceVoxels,
            rotation = Rotation3.IDENTITY,
            wall = ProjectionWall.WALL_A_AMBER,
            resolution = 128,
            blurPasses = 2,
            lockedHalo = true
        )
        // Corner/border pixel becomes noticeably brighter golden when lockedHalo = true
        val normalBorderLum = luminance(bufNormal.argbPixels[1 * 128 + 64])
        val lockedBorderLum = luminance(bufLocked.argbPixels[1 * 128 + 64])
        assertTrue("Golden lock halo should brighten border: $lockedBorderLum vs $normalBorderLum", lockedBorderLum > normalBorderLum + 40)

        // Turning off spotlight yields uniform dark wall with 0 shadow coverage
        val bufOff = SoftShadowProjector.renderWallShadow(
            gridSize = 24,
            surfaceVoxels = solved.surfaceVoxels,
            rotation = Rotation3.IDENTITY,
            wall = ProjectionWall.WALL_B_CELADON,
            resolution = 64,
            lightEnabled = false
        )
        assertEquals(0f, bufOff.shadowCoverageRatio, 1e-5f)
    }

    @Test
    fun t21_binaryStlExporterProducesValidSlicerReadyFile() {
        val bp = PresetCatalog.byId("bird_fish").blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.SCULPTED)
        val stlBytes = StlExporter.toBinaryStl(solved.mesh, physicalSizeMm = 80f)

        val validation = StlExporter.validateBinaryStl(stlBytes)
        assertTrue(validation.reason, validation.isValid)
        assertEquals(solved.mesh.triangleCount, validation.triangleCount)
        assertEquals(84 + 50 * solved.mesh.triangleCount, stlBytes.size)

        // Binary STL header must not start with "solid"
        val headerPrefix = String(stlBytes, 0, 5, Charsets.US_ASCII)
        assertFalse(headerPrefix.equals("solid", ignoreCase = true))

        // Verify minimum Z sits flush at 0.0 mm on build plate
        val bb = ByteBuffer.wrap(stlBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(84)
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (t in 0 until validation.triangleCount) {
            bb.position(bb.position() + 12) // skip normal
            repeat(3) {
                bb.float // x
                bb.float // y
                val z = bb.float
                if (z < minZ) minZ = z
                if (z > maxZ) maxZ = z
            }
            bb.short // attr
        }
        assertEquals(0.0f, minZ, 1e-3f)
        assertTrue("Sculpture height should be > 40 mm, got $maxZ", maxZ > 40f)
    }

    @Test
    fun t22_asciiStlExporterFormatsValidFacetCount() {
        val bp = PresetCatalog.byId("heart_bolt").blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, carvingMode = CarvingMode.SCULPTED)
        val ascii = StlExporter.toAsciiStl(solved.mesh, physicalSizeMm = 75f, solidName = "heart_bolt")

        assertTrue(ascii.startsWith("solid heart_bolt\n"))
        assertTrue(ascii.trimEnd().endsWith("endsolid heart_bolt"))
        assertFalse(ascii.contains("NaN"))
        assertFalse(ascii.contains("Infinity"))
        val facetCount = Regex("facet normal ").findAll(ascii).count()
        assertEquals(solved.mesh.triangleCount, facetCount)
    }

    @Test
    fun t23_shadowBlueprintCodecRoundTripDualAndTriAxis() {
        for (id in listOf("bird_fish", "kong_jian", "geb_trinity")) {
            val original = PresetCatalog.byId(id).blueprint
            val json = ShadowBlueprintCodec.encode(original)
            val decoded = ShadowBlueprintCodec.decode(json)

            assertEquals(original.schemaVersion, decoded.schemaVersion)
            assertEquals(original.id, decoded.id)
            assertEquals(original.title, decoded.title)
            assertEquals(original.subtitle, decoded.subtitle)
            assertEquals(original.gridSize, decoded.gridSize)
            assertEquals(original.carvingMode, decoded.carvingMode)
            assertEquals(original.faceA, decoded.faceA)
            assertEquals(original.faceB, decoded.faceB)
            assertEquals(original.faceC, decoded.faceC)
            assertEquals(original.scrambleYawDeg, decoded.scrambleYawDeg, 0.05f)
            assertEquals(original.scramblePitchDeg, decoded.scramblePitchDeg, 0.05f)
            assertEquals(original.scrambleRollDeg, decoded.scrambleRollDeg, 0.05f)
        }
    }

    @Test
    fun t24_threeFaceGebTrinityExactOrthogonalShadows() {
        val level = PresetCatalog.byId("geb_trinity")
        val bp = level.blueprint
        assertNotNull(bp.faceC)

        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, CarvingMode.SCULPTED)
        assertEquals(1.0f, solved.metrics.exactMatchRatioA, 1e-5f)
        assertEquals(1.0f, solved.metrics.exactMatchRatioB, 1e-5f)
        assertEquals(1.0f, solved.metrics.exactMatchRatioC!!, 1e-5f)
        assertEquals(1, solved.metrics.componentCount)
        assertTrue("Tri-axis surprise index should be substantial", solved.metrics.surpriseIndex >= 40)
    }

    @Test
    fun t25_randomizedStressTest50PairsPreserveSingleBodyAndValidStl() {
        val rng = Random(20261214)
        repeat(50) { seedIdx ->
            val a = randomBlobGrid(rng)
            val b = randomBlobGrid(rng)
            val mode = CarvingMode.entries[seedIdx % CarvingMode.entries.size]

            val solved = VisualHullSolver.solve(
                faceA = a,
                faceB = b,
                carvingMode = mode,
                bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
                autoAlignIfIncompatible = true
            )
            assertTrue("Seed $seedIdx must produce non-empty volume", solved.metrics.voxelCount > 0)
            assertEquals("Seed $seedIdx must be single connected", 1, solved.metrics.componentCount)
            assertFalse("Seed $seedIdx mesh must be non-empty", solved.mesh.isEmpty)

            val stl = StlExporter.toBinaryStl(solved.mesh)
            assertTrue("Seed $seedIdx STL invalid", StlExporter.validateBinaryStl(stl).isValid)
        }
    }

    @Test
    fun t26_performanceBenchmarkWithin15MsBudget() {
        // Warm up JIT
        repeat(3) {
            for (level in PresetCatalog.levels) {
                val bp = level.blueprint
                val s = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, bp.carvingMode)
                SoftShadowProjector.renderWallShadow(24, s.surfaceVoxels, Rotation3.IDENTITY, ProjectionWall.WALL_A_AMBER, 128)
            }
        }

        val sb = StringBuilder("\n=== SHADOWCORE 24^3 BENCHMARK ===\n")
        sb.append("id                  | vox  | carved | comp | naiveT | greedyT | red%  | solveMs | meshMs | proj128Ms\n")
        var sumTotalMs = 0.0
        var sumReduction = 0.0

        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, bp.carvingMode)
            val projStart = System.nanoTime()
            SoftShadowProjector.renderWallShadow(24, solved.surfaceVoxels, Rotation3.IDENTITY, ProjectionWall.WALL_A_AMBER, 128)
            val projMs = (System.nanoTime() - projStart) / 1_000_000.0

            val m = solved.metrics
            val totalMs = m.solveTimeMs + m.meshTimeMs
            sumTotalMs += totalMs
            sumReduction += m.meshReductionRatio
            sb.append(
                String.format(
                    Locale.US,
                    "%-19s | %4d | %5.1f%% | %4d | %6d | %7d | %4.1f%% | %7.2f | %6.2f | %9.2f\n",
                    bp.id,
                    m.voxelCount,
                    m.carvedRatio * 100f,
                    m.componentCount,
                    m.naiveTriangleCount,
                    m.greedyTriangleCount,
                    m.meshReductionRatio * 100f,
                    m.solveTimeMs,
                    m.meshTimeMs,
                    projMs
                )
            )
        }
        val avgTotalMs = sumTotalMs / PresetCatalog.levels.size
        val avgRed = (sumReduction / PresetCatalog.levels.size) * 100.0
        sb.append(String.format(Locale.US, "AVERAGE: solve+mesh = %.2f ms, greedy reduction = %.1f%%\n", avgTotalMs, avgRed))
        println(sb.toString())

        assertTrue("Average solve+mesh time should be < 15.0 ms, got $avgTotalMs ms", avgTotalMs < 15.0)
    }

    @Test
    fun t43_all12LevelsWatertight2ManifoldStlZeroDefects() {
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            for (mode in CarvingMode.entries) {
                val solved = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, mode)
                val m = solved.metrics
                assertEquals("${bp.id} ($mode) must be 1 strict 6-connected component", 1, m.componentCount)
                assertEquals("${bp.id} ($mode) must have 0 non-manifold pinch edges", 0, m.nonManifoldEdgeCount)
                assertEquals("${bp.id} ($mode) must have 0 non-manifold pinch vertices", 0, m.nonManifoldVertexCount)
                assertTrue("${bp.id} ($mode) metrics.isWatertightManifold must be true", m.isWatertightManifold)
                assertEquals("${bp.id} ($mode) Face A exact 100%", 1.0f, m.exactMatchRatioA, 1e-5f)
                assertEquals("${bp.id} ($mode) Face B exact 100%", 1.0f, m.exactMatchRatioB, 1e-5f)
                m.exactMatchRatioC?.let { assertEquals("${bp.id} ($mode) Face C exact 100%", 1.0f, it, 1e-5f) }

                val stl = StlExporter.toBinaryStl(solved.mesh, physicalSizeMm = 80f)
                val check = StlExporter.validateBinaryStl(stl)
                assertTrue("${bp.id} ($mode) STL failed manifold check: ${check.reason}", check.isValid && check.isWatertightManifold)
                assertEquals(0, check.openBoundaryEdgeCount)
                assertEquals(0, check.nonManifoldEdgeCount)
                assertEquals(0, check.degenerateTriangleCount)
                assertTrue("Positive enclosed volume expected for ${bp.id}", check.signedVolumeMm3 > 1000.0)
            }
        }
    }

    @Test
    fun t44_stlValidatorRejectsOpenMeshAndNonManifoldPinchEdge() {
        // 1. Single open triangle (not watertight) must fail
        val openMesh = VoxelMesh(
            positions = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f),
            normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
            uvs = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f),
            indices = intArrayOf(0, 1, 2),
            minBounds = floatArrayOf(0f, 0f, 0f),
            maxBounds = floatArrayOf(1f, 1f, 0f)
        )
        val openCheck = StlExporter.validateBinaryStl(StlExporter.toBinaryStl(openMesh))
        assertFalse("Open mesh must fail watertight check", openCheck.isValid)
        assertEquals(3, openCheck.openBoundaryEdgeCount)

        // 2. Deliberate diagonal 2-voxel checkerboard sharing a non-manifold edge must be caught!
        val pinchVol = VoxelVolume(6)
        pinchVol.set(2, 2, 2, true)
        pinchVol.set(3, 3, 2, true)
        assertEquals(1, pinchVol.countNonManifoldEdges())
        val pinchMesh = GreedyMesher.buildMesh(pinchVol, conformal = true)
        val pinchCheck = StlExporter.validateBinaryStl(StlExporter.toBinaryStl(pinchMesh))
        assertFalse("Diagonal checkerboard pinch mesh must fail manifold validation", pinchCheck.isValid)
        assertEquals(1, pinchCheck.nonManifoldEdgeCount)
    }

    @Test
    fun t46_all361TemplatePairsAnd3DAntipodalVertexPinchesRepairToStrict2Manifold() {
        // 1. Exact regression from 30-min soak: stamp(A=间) + stamp(B=烈阳) across all 3 carving modes
        val jian = PresetCatalog.workshopStamps.first { it.id == "jian" }.grid
        val sun = PresetCatalog.workshopStamps.first { it.id == "sun" }.grid
        for (mode in CarvingMode.entries) {
            val solved = VisualHullSolver.solve(jian, sun, null, mode, autoAlignIfIncompatible = false)
            val m = solved.metrics
            assertEquals("间×烈阳 ($mode) comp6", 1, m.componentCount)
            assertEquals("间×烈阳 ($mode) nmE", 0, m.nonManifoldEdgeCount)
            assertEquals("间×烈阳 ($mode) nmV", 0, m.nonManifoldVertexCount)
            assertTrue("间×烈阳 ($mode) manifold", m.isWatertightManifold)
            val stlCheck = StlExporter.validateBinaryStl(StlExporter.toBinaryStl(solved.mesh))
            assertTrue("间×烈阳 ($mode) STL invalid: ${stlCheck.reason}", stlCheck.isValid && stlCheck.isWatertightManifold)
        }

        // 2. Exhaustive matrix: all 19x19 = 361 workshop stamp pairs x 3 carving modes = 1,083 sculptures
        val stamps = PresetCatalog.workshopStamps
        var checked = 0
        var stlValidated = 0
        for (i in stamps.indices) {
            for (j in stamps.indices) {
                for (mode in CarvingMode.entries) {
                    val solved = VisualHullSolver.solve(
                        faceA = stamps[i].grid,
                        faceB = stamps[j].grid,
                        faceC = null,
                        carvingMode = mode,
                        bridgePolicy = BridgePolicy.PRINTABLE_SINGLE_COMPONENT,
                        autoAlignIfIncompatible = false
                    )
                    if (solved.metrics.voxelCount == 0) continue
                    val m = solved.metrics
                    val label = "${stamps[i].id}x${stamps[j].id}($mode)"
                    assertEquals("$label comp6", 1, m.componentCount)
                    assertEquals("$label nmE", 0, m.nonManifoldEdgeCount)
                    assertEquals("$label nmV", 0, m.nonManifoldVertexCount)
                    assertTrue("$label isWatertightManifold", m.isWatertightManifold)
                    if (checked % 19 == 0) {
                        val stlCheck = StlExporter.validateBinaryStl(StlExporter.toBinaryStl(solved.mesh))
                        assertTrue("$label STL invalid: ${stlCheck.reason}", stlCheck.isValid && stlCheck.isWatertightManifold)
                        stlValidated++
                    }
                    checked++
                }
            }
        }
        assertTrue("Expected >1000 non-empty stamp pair combinations checked, got $checked", checked > 1000)
        assertTrue("Expected >=50 STL half-edge checks across stamp matrix, got $stlValidated", stlValidated >= 50)
    }

    private fun randomBlobGrid(rng: Random): SilhouetteGrid {
        val bits = BooleanArray(24 * 24)
        val cx = rng.nextInt(8, 16)
        val cy = rng.nextInt(8, 16)
        val rx = rng.nextInt(3, 8)
        val ry = rng.nextInt(3, 8)
        for (y in 2..21) {
            for (x in 2..21) {
                val dx = (x - cx).toFloat() / rx
                val dy = (y - cy).toFloat() / ry
                if (dx * dx + dy * dy <= 1.0f) {
                    bits[y * 24 + x] = true
                }
            }
        }
        // Add a second overlapping blob for irregular contour
        val cx2 = (cx + rng.nextInt(-5, 6)).coerceIn(5, 18)
        val cy2 = (cy + rng.nextInt(-5, 6)).coerceIn(5, 18)
        for (y in (cy2 - 3)..(cy2 + 3)) {
            for (x in (cx2 - 3)..(cx2 + 3)) {
                if (x in 2..21 && y in 2..21) bits[y * 24 + x] = true
            }
        }
        return SilhouetteGrid(24, bits)
    }

    private fun luminance(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }
}
