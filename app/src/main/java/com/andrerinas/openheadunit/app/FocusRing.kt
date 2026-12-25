package com.andrerinas.openheadunit.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.inspector.WindowInspector
import android.widget.AbsListView
import android.widget.AbsSeekBar
import androidx.annotation.RequiresApi
import com.andrerinas.openheadunit.R

/**
 * Drivxfnx: a ring around the button the car's knob or a keyboard is on, on every screen and dialog. Without it only
 * the ripple's tint shows the place, 1.2:1 or less. One line is black and one is white, so one of them stands out on
 * any colour. A finger never sees the ring.
 */
object FocusRing {

    /** From now on, draws the ring in the window [root] belongs to, and in dialogs over it (Android 10 and later). */
    fun watch(root: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR2 || root.getTag(R.id.focus_ring) != null) return
        val ring = Ring(root.resources.displayMetrics.density)
        root.setTag(R.id.focus_ring, ring)
        root.viewTreeObserver.addOnPreDrawListener { ring.moveTo(target(root)); true }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        root.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (!focused) WindowInspector.getGlobalWindowViews().forEach(::watch)
        }
    }

    /**
     * For a [page] that takes the focus so that no text field does: every button lies inside it, so arrow keys would
     * never find a way out. They go to [first] instead.
     */
    fun startAt(page: View, first: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) first.isFocusedByDefault = true
        page.setOnKeyListener { _, key, event ->
            event.action == KeyEvent.ACTION_DOWN && key in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && first.requestFocus()
        }
    }

    /** The button with the focus, or the chosen row of a list with the focus. */
    private fun target(root: View): View? {
        if (root.isInTouchMode) return null
        val focused = root.findFocus() ?: return null
        val row = (focused as? AbsListView)?.selectedView
        val view = row ?: focused
        // The layer that takes the touches for the phone's picture has the focus while the phone is shown.
        val page = view.width > root.width / 2 && view.height > root.height / 2
        return view.takeIf { !page && (row != null || it.isClickable || it is AbsSeekBar) && !hasOwnRing(it) }
    }

    /** The home screens draw rings that fit their buttons. */
    private fun hasOwnRing(view: View): Boolean {
        val front = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) view.foreground else null
        return front is StateListDrawable || (front is LayerDrawable && front !is RippleDrawable)
    }

    @RequiresApi(Build.VERSION_CODES.JELLY_BEAN_MR2)
    private class Ring(density: Float) : Drawable() {
        private val line = 3 * density
        private val plainRadius = 8 * density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = line }
        private var view: View? = null

        fun moveTo(target: View?) {
            if (target !== view) view?.overlay?.remove(this)
            target?.run { this@Ring.setBounds(scrollX, scrollY, scrollX + width, scrollY + height) }
            if (target !== view) target?.overlay?.add(this)
            view = target
        }

        /** Follows the shape of the button's background, if it has one. */
        override fun draw(canvas: Canvas) {
            val view = view ?: return
            val place = Rect(0, 0, view.width, view.height)
            var radius = plainRadius
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && view.background != null) {
                val outline = Outline().also { view.outlineProvider?.getOutline(view, it) }
                if (outline.getRect(place)) radius = outline.radius
            }
            place.offset(view.scrollX, view.scrollY)
            for (i in 0..1) {
                val inset = line * (i + 0.5f)
                val round = maxOf(radius - inset, 0f)
                paint.color = if (i == 0) Color.BLACK else Color.WHITE
                canvas.drawRoundRect(RectF(place).apply { inset(inset, inset) }, round, round, paint)
            }
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
