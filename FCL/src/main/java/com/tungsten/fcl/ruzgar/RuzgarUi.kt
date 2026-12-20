package com.tungsten.fcl.ruzgar

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/**
 * RuzgarMC Android ana ekraninin mor / neon gorsel dili icin ortak renk ve
 * gorunum yardimcilari. Tum arayuz kod ile olusturulur (XML layout yok).
 */
object RuzgarUi {
    val BG_TOP: Int = Color.parseColor("#120A24")
    val BG_MID: Int = Color.parseColor("#1B1030")
    val BG_BOTTOM: Int = Color.parseColor("#0C0718")
    val BG_DEEP: Int = Color.parseColor("#0C0718")
    val CARD_TOP: Int = Color.parseColor("#221740")
    val CARD_BOTTOM: Int = Color.parseColor("#19102E")
    val TEXT_PRIMARY: Int = Color.parseColor("#F5F3FF")
    val TEXT_MUTED: Int = Color.parseColor("#BBAEE0")
    val TEXT_FAINT: Int = Color.parseColor("#9186B5")
    val TEXT_SOFT: Int = Color.parseColor("#D8CFF2")
    val NEON_PURPLE: Int = Color.parseColor("#A855F7")
    val NEON_CYAN: Int = Color.parseColor("#22D3EE")
    val NEON_PINK: Int = Color.parseColor("#F472B6")
    val NEON_GREEN: Int = Color.parseColor("#34D399")
    val NEON_AMBER: Int = Color.parseColor("#FBBF24")
    val NEON_BLUE: Int = Color.parseColor("#60A5FA")
    val NEON_RED: Int = Color.parseColor("#F43F5E")

    fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    fun dp(context: Context, value: Number): Int =
        (value.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

    fun dpf(context: Context, value: Number): Float =
        value.toFloat() * context.resources.displayMetrics.density

    fun oval(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    fun rounded(color: Int, radiusPx: Float, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(color)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }

    fun gradient(
        colors: IntArray,
        radiusPx: Float,
        strokePx: Int = 0,
        strokeColor: Int = 0,
        orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR
    ): GradientDrawable = GradientDrawable(orientation, colors).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

    fun ripple(content: Drawable, rippleColor: Int = Color.parseColor("#55FFFFFF")): Drawable =
        RippleDrawable(ColorStateList.valueOf(rippleColor), content, null)

    fun text(context: Context, value: CharSequence, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            includeFontPadding = false
            typeface = if (bold) {
                Typeface.create("sans-serif", Typeface.BOLD)
            } else {
                Typeface.create("sans-serif", Typeface.NORMAL)
            }
        }

    fun chipView(context: Context, value: CharSequence, bgColor: Int, textColor: Int, sizeSp: Float): TextView =
        TextView(context).apply {
            text = value
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(dp(context, 11), dp(context, 5), dp(context, 11), dp(context, 5))
            background = rounded(bgColor, dpf(context, 100f))
        }

    fun icon(context: Context, res: Int, tint: Int): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        }

    fun iconButton(
        context: Context,
        res: Int,
        iconDp: Int,
        tint: Int,
        rippleColor: Int = Color.parseColor("#40FFFFFF"),
        onClick: () -> Unit
    ): FrameLayout = FrameLayout(context).apply {
        background = ripple(oval(Color.TRANSPARENT), rippleColor)
        setOnClickListener { onClick() }
        isClickable = true
        isFocusable = true
        addView(
            icon(context, res, tint),
            FrameLayout.LayoutParams(dp(context, iconDp), dp(context, iconDp), Gravity.CENTER)
        )
    }

    fun pillButton(context: Context, label: String, primary: Boolean): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            includeFontPadding = false
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            minWidth = dp(context, 92)
            setPadding(dp(context, 18), 0, dp(context, 18), 0)
            background = if (primary) {
                ripple(
                    gradient(
                        intArrayOf(Color.parseColor("#7C3AED"), Color.parseColor("#C084FC")),
                        dpf(context, 22f),
                        dp(context, 1),
                        Color.parseColor("#66FFFFFF"),
                        GradientDrawable.Orientation.LEFT_RIGHT
                    ),
                    Color.parseColor("#55FFFFFF")
                )
            } else {
                ripple(
                    rounded(
                        Color.parseColor("#1FFFFFFF"),
                        dpf(context, 22f),
                        dp(context, 1),
                        Color.parseColor("#40FFFFFF")
                    ),
                    Color.parseColor("#40FFFFFF")
                )
            }
        }
}
