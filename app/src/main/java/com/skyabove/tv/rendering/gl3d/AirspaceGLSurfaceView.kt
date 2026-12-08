package com.skyabove.tv.rendering.gl3d

import android.content.Context
import android.opengl.GLSurfaceView

class AirspaceGLSurfaceView(
    context: Context,
    val airspaceRenderer: Airspace3DRenderer
) : GLSurfaceView(context) {
    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(airspaceRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }
}
