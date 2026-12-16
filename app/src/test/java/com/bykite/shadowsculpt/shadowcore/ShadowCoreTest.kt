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
    fun t05_allThirteenCuratedLevelsAre100PercentRowCompatible() {
        assertEquals(13, PresetCatalog.levels.size)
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
    fun t06_allThirteenLevelsExactProjectionFidelityAndSingleComponent() {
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
        assertTrue("Average greedy reduction across 13 curated levels should be >= 65%, got $avgReduction", avgReduction >= 0.65f)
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
    fun t43_all13LevelsWatertight2ManifoldStlZeroDefects() {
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
        assertEquals(19, stamps.size)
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
                    val stlCheck = StlExporter.validateBinaryStl(StlExporter.toBinaryStl(solved.mesh))
                    assertTrue("$label STL invalid: ${stlCheck.reason}", stlCheck.isValid && stlCheck.isWatertightManifold)
                    assertEquals(label, 1, stlCheck.shellCount)
                    stlValidated++
                    checked++
                }
            }
        }
        assertTrue("Expected >1000 non-empty stamp pair combinations checked, got $checked", checked > 1000)
        assertEquals(checked, stlValidated)
        println("Matrix STL checks: $stlValidated")
    }

    private fun validate(mesh: VoxelMesh): StlValidationResult {
        val result = StlExporter.validateBinaryStl(StlExporter.toBinaryStl(mesh))
        assertTrue(result.reason, result.isValid && result.isWatertightManifold)
        assertEquals(0, result.invertedNormalCount)
        assertEquals(0f, result.minZMm, 0f)
        return result
    }

    @Test fun t47_bakedMeshPreservesGeometryAndTangentFrames() {
        for (level in PresetCatalog.levels) {
            val bp = level.blueprint
            val s = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC)
            assertTrue(s.mesh.uv1.isEmpty() && s.mesh.tangents.isEmpty() && s.mesh.colorBytes.isEmpty())
            val mesh = GreedyMesher.buildMesh(s.volume, true, true)
            val checked = validate(mesh)
            assertEquals(1, checked.shellCount)
            assertEquals(validate(s.mesh).signedVolumeMm3, checked.signedVolumeMm3, 0.01)
            assertEquals(mesh.vertexCount * 2, mesh.uv1.size)
            assertEquals(mesh.vertexCount * 4, mesh.tangents.size)
            assertEquals(mesh.vertexCount * 4, mesh.colorBytes.size)
            assertTrue(mesh.normals.any { abs(it) in 0.15f..0.19f })
            for (i in 0 until mesh.vertexCount) {
                val ao = mesh.uv1[2 * i]
                assertTrue(ao in 0.46f..1f)
                assertEquals(ao, (mesh.colorBytes[4 * i].toInt() and 255) / 255f, 0.002f)
                assertEquals(255, mesh.colorBytes[4 * i + 3].toInt() and 255)
                assertEquals(mesh.positions[3 * i + 1] + 0.5f, mesh.uv1[2 * i + 1], 1e-6f)
                var dot = 0f
                var normal = 0f
                var tangent = 0f
                for (k in 0..2) {
                    val a = mesh.normals[3 * i + k]
                    val b = mesh.tangents[4 * i + k]
                    dot += a * b
                    normal += a * a
                    tangent += b * b
                }
                assertEquals(0f, dot, 1e-5f)
                assertEquals(1f, normal, 1e-5f)
                assertEquals(1f, tangent, 1e-5f)
                assertEquals(1f, abs(mesh.tangents[4 * i + 3]), 0f)
            }
        }
    }

    @Test fun t48_conformalSplitVerticesInterpolateAoOnTerrace() {
        val volume = VoxelVolume(12)
        for (x in 1..10) for (z in 1..10) {
            volume.set(x, 1, z, true)
            if (x in 4..7 && z in 5..8) volume.set(x, 2, z, true)
        }
        val mesh = GreedyMesher.buildMesh(volume, bakeAo = true)
        validate(mesh)
        val top = mutableMapOf<Pair<Float, Float>, Float>()
        var seams = 0
        for (i in 0 until mesh.vertexCount) {
            if (mesh.normals[3 * i + 1] < 0.9f || mesh.positions[3 * i + 1] > -0.3f) continue
            val point = mesh.positions[3 * i] to mesh.positions[3 * i + 2]
            val previous = top.put(point, mesh.uv1[2 * i])
            if (previous != null) {
                assertEquals(previous, mesh.uv1[2 * i], 1e-6f)
                seams++
            }
        }
        assertTrue(seams > 8)
        assertTrue(top.values.min() < 0.9f && top.values.max() == 1f)
        val unsplit = GreedyMesher.buildMesh(volume, conformal = false, bakeAo = true)
        assertTrue(mesh.vertexCount > unsplit.vertexCount)
        for (i in 0 until unsplit.vertexCount step 4) {
            if (unsplit.normals[3 * i + 1] < 0.9f || unsplit.positions[3 * i + 1] > -0.3f) continue
            val x0 = unsplit.positions[3 * i]; val z0 = unsplit.positions[3 * i + 2]
            val x1 = unsplit.positions[3 * i + 6]; val z1 = unsplit.positions[3 * i + 8]
            for ((p, ao) in top) {
                if (p.first !in x0..x1 || p.second !in z0..z1) continue
                val u = (p.second - z0) / (z1 - z0); val v = (p.first - x0) / (x1 - x0)
                val a = unsplit.uv1
                val expected = (1 - v) * ((1 - u) * a[i * 2] + u * a[i * 2 + 2]) +
                    v * ((1 - u) * a[i * 2 + 6] + u * a[i * 2 + 4])
                assertEquals(expected, ao, 1e-5f)
            }
        }
    }

    @Test fun t49_exteriorPeelingHasNoEnclosedShells() {
        val rng = Random(478)
        repeat(10) { run ->
            fun blob(): SilhouetteGrid {
                if (run == 0) return SilhouetteGrid.filled(16)
                val span = IntArray(16) { rng.nextInt(4, 9) }
                return SilhouetteGrid.fromFunction(16) { x, y -> x in 8 - span[y] until 8 + span[y] }
            }
            val a = blob(); val b = blob()
            for (mode in CarvingMode.entries) {
                val s = VisualHullSolver.solve(a, b, carvingMode = mode)
                assertEquals(a, s.volume.projectA()); assertEquals(b, s.volume.projectB())
                val check = validate(s.mesh)
                assertEquals(1, check.shellCount)
                if (run == 0 && mode == CarvingMode.FULL_HULL) assertEquals(2, check.eulerCharacteristic)
                if (mode == CarvingMode.SCULPTED) assertTrue(s.metrics.carvedRatio in 0.55f..0.60f)
            }
        }
    }

    @Test fun t50_minimalPrioritizesUnsupportedSpans() {
        var before = 0
        var after = 0
        for (level in PresetCatalog.levels) {
            val b = level.blueprint
            fun solve(mode: CarvingMode) = VisualHullSolver.solve(b.faceA, b.faceB, b.faceC, mode)
            val full = solve(CarvingMode.FULL_HULL).metrics.overhangVoxelCount
            val minimal = solve(CarvingMode.MINIMAL_ILLUSION).metrics.overhangVoxelCount
            assertTrue(b.id, minimal <= full)
            before += full; after += minimal
        }
        assertTrue("overhangs $before -> $after", after < before)
        println("Overhangs: $before -> $after")
    }

    @Test fun t51_lutAndReusableAlignmentAgreeWithIndependentProjections() {
        val bp = PresetCatalog.byId("geb_monogram").blueprint
        val s = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC)
        val scratch = AlignmentScratch(24)
        val matrix = scratch.matrix
        for (wall in ProjectionWall.entries) {
            val lut = WallSpotlightLut.get(wall, 96)
            assertTrue(lut === WallSpotlightLut.get(wall, 96))
            assertEquals(47, lut.borderDistance[48 * 96 + 48])
            for (shift in 0..16 step 8) {
                val expected = (wall.spotlightCenterRgb shr shift) and 255
                val actual = (lut.backgroundRgb[48 * 96 + 48] shr shift) and 255
                assertEquals(expected.toFloat(), actual.toFloat(), 7f)
            }
        }
        for (yaw in -90..90 step 15) {
            val r = Rotation3.fromYawPitchRollDeg(yaw.toFloat(), 12f, 0f)
            val status = SoftShadowProjector.evaluateLiveAlignment(s, r, scratch = scratch)
            fun projection(w: ProjectionWall) = SoftShadowProjector.projectDiscreteGrid(24, s.surfaceVoxels, r, w)
            assertEquals(projection(ProjectionWall.WALL_A_AMBER), scratch.gridA)
            assertEquals(projection(ProjectionWall.WALL_B_CELADON), scratch.gridB)
            assertEquals(projection(ProjectionWall.WALL_C_LUNAR), scratch.gridC)
            assertTrue(matrix === scratch.matrix)
            assertEquals(scratch.gridA.iouWith(bp.faceA), status.wallAMatchA, 0f)
        }
    }

    @Test fun t52_fractionalSplatGhostAndLockedSilhouetteRim() {
        val n = 256
        val occ = FloatArray(n * n)
        val target = SilhouetteGrid.fromFunction { x, y -> x in 4..15 && y in 6..15 }
        val voxels = intArrayOf(VoxelVolume.packCoord(12, 12, 9))
        fun render(blur: Int, ghost: Boolean = false, lock: Boolean = false, rim: Boolean = false,
                   graded: Boolean = false) = SoftShadowProjector.renderWallShadow(
            24, voxels, Rotation3.IDENTITY, ProjectionWall.WALL_A_AMBER, n, blur, lockedHalo = lock,
            reusableOcc = occ, subpixelAa = true, depthGradedPenumbra = graded,
            targetGhostOutline = if (ghost) target.extractOutline() else null,
            targetGhostFill = if (ghost) target else null, lockRimGlow = rim).argbPixels
        render(0)
        val length = n / (24 * 2f * SoftShadowProjector.CURTAIN_HALF_EXTENT)
        assertEquals(length * length, occ.sum(), 0.001f)
        assertTrue(occ.any { it > 0f && it < 1f })
        val pair = voxels + VoxelVolume.packCoord(13, 12, 9) + VoxelVolume.packCoord(12, 12, 10)
        SoftShadowProjector.renderWallShadow(24, pair, Rotation3.IDENTITY, ProjectionWall.WALL_A_AMBER,
            n, 0, reusableOcc = occ, subpixelAa = true)
        assertEquals(2f * length * length, occ.sum(), 0.002f)
        val normal = render(2)
        val ghost = render(2, ghost = true)
        assertTrue(normal.indices.count { normal[it] != ghost[it] } > 1000)
        assertFalse(normal.contentEquals(render(2, graded = true)))
        val locked = render(2, lock = true)
        assertTrue(locked.contentEquals(render(2, ghost = true, lock = true)))
        val rim = render(2, lock = true, rim = true)
        assertTrue(locked.indices.count { luminance(rim[it]) > luminance(locked[it]) + 20 } > 5)
    }

    @Test fun t53_dirtyTrackerStaggersAndSettlesEachWallOnce() {
        val tracker = WallDirtyTracker()
        val signature = longArrayOf(4, 4, 4)
        val hash = LongArray(3) { WallDirtyTracker.occupancyHash(SilhouetteGrid.empty()) }
        fun frame(interactive: Boolean): Int {
            val mask = tracker.dirtyMask(signature, hash, interactive)
            for (w in ProjectionWall.entries) {
                val i = w.ordinal
                if (mask and (1 shl i) != 0) tracker.markRendered(w, signature[i], hash[i], interactive)
            }
            return mask
        }
        assertEquals(listOf(1, 2, 4, 0), List(4) { frame(true) })
        assertEquals(7, frame(false)); assertEquals(0, frame(false))
        signature[1]++
        assertEquals(2, frame(true)); assertEquals(2, frame(false))
        hash[0] = WallDirtyTracker.occupancyHash(SilhouetteGrid.empty().withPixel(1, 1, true))
        assertEquals(1, frame(false)); assertEquals(0, frame(false))
    }

    @Test fun t54_monogramProjectsThreeLettersWithoutBridges() {
        val level = PresetCatalog.levels[12]
        val bp = level.blueprint
        assertEquals("geb_monogram", bp.id)
        assertEquals("三字奇观：G · E · B", bp.title)
        assertEquals(0f, bp.scrambleRollDeg, 0f)
        for (mode in CarvingMode.entries) {
            val s = VisualHullSolver.solve(bp.faceA, bp.faceB, bp.faceC, mode, BridgePolicy.STRICT_SHADOW_ONLY)
            assertEquals(bp.faceA, s.volume.projectA()); assertEquals(bp.faceB, s.volume.projectB())
            assertEquals(bp.faceC, s.volume.projectC())
            assertEquals(0, s.metrics.externalBridgeVoxelCount)
            assertTrue(s.metrics.isPrintableSingleBody)
            println("GEB $mode: ${s.metrics.surpriseIndex}")
            assertTrue("$mode surprise=${s.metrics.surpriseIndex}", s.metrics.surpriseIndex >= 60)
            assertEquals(1, validate(s.mesh).shellCount)
        }
    }

    @Test fun t55_heroContrastAndPolishedRows() {
        val hero = PresetCatalog.byId("bird_fish").blueprint
        assertTrue(hero.faceA.iouWith(hero.faceB) < 0.5f)
        for (id in listOf("bird_fish", "kong_jian", "crescent_sun", "cat_owl", "crown_castle")) {
            val b = PresetCatalog.byId(id).blueprint
            for (grid in listOf(b.faceA, b.faceB)) {
                assertEquals(3..20, grid.activeRowRange())
                assertTrue((3..20).all { grid.hasRow(it) })
            }
        }
    }

    @Test fun t56_gridToolsRespectScreenAndWorldCoordinates() {
        val empty = SilhouetteGrid.empty(12)
        val line = empty.withBrushLine(1, 1, 4, 9, 0, true, mirrorX = true)
        assertEquals(18, line.filledCount()); assertEquals(line, line.flippedHorizontal())
        assertTrue(line.getScreenPixel(1, 1) && line.getScreenPixel(7, 9))
        assertTrue(line.withBrushLine(1, 1, 4, 9, 0, false, true).isEmpty())
        val dot = empty.withPixel(1, 2, true)
        assertEquals(10, empty.withBrushMirrored(1, 9, 1, true, true).filledCount())
        assertTrue(dot.shifted(2, 3).get(3, 5)); assertTrue(dot.shifted(-2, 0).isEmpty())
        assertTrue(dot.centered().get(5, 5)); assertTrue(dot.rotated90CW().get(2, 10))
        assertEquals(line, line.rotated90CW().rotated90CW().rotated90CW().rotated90CW())
        assertEquals(5, dot.dilated4().filledCount()); assertEquals(dot, dot.dilated4().eroded4())
        assertEquals(4, dot.dilated4().extractOutline().filledCount())
        assertTrue(dot.centered().morphSmooth().isEmpty())
        assertEquals(dot.iouWith(line.flippedHorizontal()), dot.iouWithFlippedHorizontal(line), 0f)
    }

    @Test fun t57_bridgePreviewReportsOnlyActualSpill() {
        val target = SilhouetteGrid.empty(12).withPixel(2, 2, true).withPixel(8, 8, true)
        val solved = VisualHullSolver.solve(target, target, target)
        val diff = solved.bridgePreviewDiff!!
        fun extra(grid: SilhouetteGrid) = SilhouetteGrid.fromFunction(12) { u, v -> grid.get(u, v) && !target.get(u, v) }
        assertEquals(extra(solved.volume.projectA()), diff.extraShadowA)
        assertEquals(extra(solved.volume.projectB()), diff.extraShadowB)
        assertEquals(extra(solved.volume.projectC()), diff.extraShadowC)
        assertTrue(diff.totalExtraPixels > 0)
        assertEquals(diff.extraShadowA.filledCount() + diff.extraShadowB.filledCount() + diff.extraShadowC!!.filledCount(), diff.totalExtraPixels)
    }

    @Test fun t58_validatorCountsShellsAndWrongNormals() {
        val volume = VoxelVolume(8)
        volume.set(1, 1, 1, true); volume.set(5, 5, 5, true)
        val mesh = GreedyMesher.buildMesh(volume)
        val result = validate(mesh)
        assertEquals(2, result.shellCount); assertEquals(4, result.eulerCharacteristic)
        val bytes = StlExporter.toBinaryStl(mesh)
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 84..92 step 4) data.putFloat(i, -data.getFloat(i))
        val broken = StlExporter.validateBinaryStl(bytes)
        assertFalse(broken.isValid); assertEquals(1, broken.invertedNormalCount)
    }

    @Test fun t59_interactiveFrameJvmBudget() {
        val bp = PresetCatalog.byId("bird_fish").blueprint
        val solved = VisualHullSolver.solve(bp.faceA, bp.faceB)
        val scratch = AlignmentScratch()
        val argb = IntArray(96 * 96); val occ = FloatArray(argb.size); val tmp = FloatArray(argb.size)
        fun frame(i: Int) {
            val r = Rotation3.fromYawPitchRollDeg(i.toFloat(), 11f, 0f)
            SoftShadowProjector.evaluateLiveAlignment(solved, r, scratch = scratch)
            val image = SoftShadowProjector.renderWallShadow(24, solved.surfaceVoxels, r, ProjectionWall.WALL_A_AMBER,
                96, reusableArgb = argb, reusableOcc = occ, reusableBlurTmp = tmp)
            assertTrue(image.argbPixels === argb)
        }
        repeat(24, ::frame)
        val start = System.nanoTime()
        repeat(120, ::frame)
        val ms = (System.nanoTime() - start) / 120e6
        println("Interactive JVM frame: $ms ms")
        assertTrue("$ms ms per frame", ms < 8.0)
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

    @Test
    fun ribbonFollowsTheDrawingAndShiftsWeightBelowTheWaist() {
        fun sample(dx: Int, dy: Int): VoxelVolume {
            val ink = SilhouetteGrid.fromFunction(24) { x,y -> x-dx in 3..18 && y-dy in 2..19 }
            val v = VisualHullSolver.solve(ink, ink, followRibbon = true).volume
            assertEquals(ink, v.projectA())
            assertEquals(ink, v.projectB())
            return v
        }
        val v = sample(0,0)
        val shifted = sample(2,3)
        val area = IntArray(18)
        val tilt = FloatArray(18)
        val sx = FloatArray(18)
        val sz = FloatArray(18)
        var moment = 0f
        for (y in 2..19) for (z in 3..18) for (x in 3..18) {
            assertEquals(v.get(x,y,z), shifted.get(x+2,y+3,z+2))
            if (!v.get(x,y,z)) continue
            area[y-2]++
            moment += y-10.5f
            sx[y-2] += x-10.5f
            sz[y-2] += z-10.5f
            tilt[y-2] += (x-10.5f)*(x-10.5f) - (z-10.5f)*(z-10.5f)
        }
        // Compare centred second moments so a lateral translation cannot fake a twist.
        for (i in area.indices) tilt[i] -= (sx[i]*sx[i]-sz[i]*sz[i])/area[i]
        println("sections=${area.toList()} tilt=${tilt.toList()} offset=${moment/v.voxelCount()}")
        assertTrue(moment/v.voxelCount() < -0.3f)
        assertTrue(area[10] < minOf(area[6], area[13]))
        assertTrue(tilt[3]*tilt[14] < 0f)
        assertTrue(area.min() < area.max()*0.75f)
    }

    @Test
    fun ribbonKeepsAnOpenArchAndAsymmetricSecondShadow() {
        val arch = SilhouetteGrid.fromFunction(24) { x,y ->
            val r2 = (x-11)*(x-11)+(y-11)*(y-11)
            y in 3..20 && if (y <= 11) abs(x-11) in 5..9 else r2 in 25..81
        }
        val leaf = SilhouetteGrid.fromFunction(24) { x,y ->
            val h = (y-11.5f)/9
            y in 3..20 && abs(x-11.5f-3*h) <= 8*(1-h*h)+1
        }
        val solved = VisualHullSolver.solve(arch, leaf, followRibbon = true)
        val mesh = PolishedSurface.build(solved, flow = true)
        val a = PrintLight.measure(mesh, arch, false, 80, 200)
        val b = PrintLight.measure(mesh, leaf, true, 80, 200)
        assertEquals(0, a.mask[a.side/2*a.side+a.side/2].toInt())
        assertTrue("arch=${a.iou} leaf=${b.iou}", minOf(a.iou,b.iou) > 0.92f)
        val bytes = StlExporter.toBinaryStl(mesh)
        assertTrue(StlExporter.validateBinaryStl(bytes).canExport)
    }
}
