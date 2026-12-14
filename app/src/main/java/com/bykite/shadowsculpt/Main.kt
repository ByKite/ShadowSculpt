package com.bykite.shadowsculpt

import android.util.Log
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import com.bykite.shadowsculpt.stage.ShadowGalleryStage
import com.bykite.shadowsculpt.state.TAG_SHADOW
import com.bykite.shadowsculpt.ui.LeftCanvasPanel
import com.bykite.shadowsculpt.ui.RightInspectorPanel
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.delay

const val WINDOW_STAGE_ID = "shadow_stage"
const val WINDOW_LEFT_PANEL_ID = "shadow_left_panel"
const val WINDOW_RIGHT_PANEL_ID = "shadow_right_panel"

/**
 * Shared Space 3-Window Gallery Entry Point for ShadowSculpt:
 * 1. Center `DefaultWindowContainer` (`shadow_stage`, Form.Volumetric): 3D light gallery stage + floating Toolbar
 * 2. Left `WindowContainer` (`shadow_left_panel`, Form.Planar): Puzzle deck / 13-level catalog / Face A painter
 * 3. Right `WindowContainer` (`shadow_right_panel`, Form.Planar): Curator controls / Face B-C painter / Geometry & STL Export
 */
fun mainApp(scope: SpatialAppScope) = with(scope) {
    DefaultWindowContainer {
        PicoTheme {
            val navigator = LocalSpatialNavigator.current

            val openCompanionPanels: () -> Unit = {
                try {
                    navigator.openWindowContainer(WINDOW_LEFT_PANEL_ID, WINDOW_LEFT_PANEL_ID, null)
                    navigator.openWindowContainer(WINDOW_RIGHT_PANEL_ID, WINDOW_RIGHT_PANEL_ID, null)
                    Log.e(TAG_SHADOW, "Opened companion planar windows: $WINDOW_LEFT_PANEL_ID, $WINDOW_RIGHT_PANEL_ID")
                } catch (t: Throwable) {
                    Log.e(TAG_SHADOW, "Failed opening companion panels: ${t.message}", t)
                }
            }

            LaunchedEffect(Unit) {
                delay(350L)
                openCompanionPanels()
            }

            ShadowGalleryStage(onReopenCompanionPanels = openCompanionPanels)
        }
    }

    WindowContainer(
        id = WINDOW_LEFT_PANEL_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(460.dp, 680.dp, 0.dp),
        enableMaterialBackground = false,
        placement = {
            val anchor = containers.firstOrNull { it.id == WINDOW_STAGE_ID } ?: containers.firstOrNull()
            if (anchor != null) Placement.left(anchor, 36.dp) else Placement.none()
        }
    ) {
        PicoTheme {
            LeftCanvasPanel()
        }
    }

    WindowContainer(
        id = WINDOW_RIGHT_PANEL_ID,
        form = Form.Planar,
        defaultSize = WindowContainerSize(460.dp, 680.dp, 0.dp),
        enableMaterialBackground = false,
        placement = {
            val anchor = containers.firstOrNull { it.id == WINDOW_STAGE_ID } ?: containers.firstOrNull()
            if (anchor != null) Placement.right(anchor, 36.dp) else Placement.none()
        }
    ) {
        PicoTheme {
            RightInspectorPanel()
        }
    }
}
