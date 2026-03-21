package com.tecopeco.pedidoruta.ui

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Aplica padding automático para respetar:
 * - status bar (top)
 * - barra de navegación / gestos (bottom)
 * - teclado (IME) (bottom)
 *
 * Úsalo en el contenedor "raíz" de la pantalla (ideal: FrameLayout root).
 */
fun View.applyEdgeToEdgePadding() {
    // Padding original definido en XML (se respeta)
    val initialLeft = paddingLeft
    val initialTop = paddingTop
    val initialRight = paddingRight
    val initialBottom = paddingBottom

    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        // Top: status bar
        val status = insets.getInsets(WindowInsetsCompat.Type.statusBars())

        // Bottom: navegación/gestos o teclado (el mayor)
        val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val bottom = maxOf(nav.bottom, ime.bottom)

        v.setPadding(
            initialLeft,                 // no tocamos laterales
            initialTop + status.top,
            initialRight,                // no tocamos laterales
            initialBottom + bottom
        )

        // Normalmente NO consumir para que otros elementos puedan usar insets si lo necesitan.
        insets
        // Si vieras doble padding en hijos, prueba esto:
        // WindowInsetsCompat.CONSUMED
    }

    requestApplyInsetsWhenAttached()
}

private fun View.requestApplyInsetsWhenAttached() {
    if (isAttachedToWindow) {
        requestApplyInsets()
    } else {
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                v.requestApplyInsets()
            }
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
    }
}
