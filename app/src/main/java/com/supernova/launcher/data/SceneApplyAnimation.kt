package com.supernova.launcher.data

import kotlinx.serialization.Serializable

// How a scene change moves from the old home to the new one. AUTO keeps the
// old page-effect-derived behavior; the rest are explicit, with CUSTOM using
// the scene's carried CustomTransition spec.
@Serializable
enum class SceneApplyAnimation {
    AUTO,
    FADE,
    FLIP_HORIZONTAL,
    FLIP_VERTICAL,
    ZOOM_FADE,
    CUBE,
    ACCORDION,
    CUSTOM
}
