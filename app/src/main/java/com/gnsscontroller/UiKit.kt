package com.gnsscontroller

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** App-wide text sizes in sp, based on the Material 3 type scale. Change sizes here only. */
internal object TextSizes {
    /** App name on the home screen header. */
    const val HOME_TITLE = 24f
    const val PAGE_TITLE = 22f
    const val SHEET_TITLE = 20f
    const val CARD_TITLE = 17f
    const val LIST_ITEM = 16f
    const val BODY = 15f
    const val BUTTON = 15f
    const val CAPTION = 13f
    const val LABEL = 13f
    const val TAB_FLAG = 18f
}

/** Small programmatic view factory that keeps MainActivity free of styling details. */
internal class UiKit(private val context: Context) {
    enum class Tone { OK, WARN, INFO, DANGER }
    enum class ButtonKind { FILLED, TONAL, DANGER }

    private val density = context.resources.displayMetrics.density

    fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    /** Theme ripple drawable for pressed feedback on custom clickable views. */
    fun ripple(borderless: Boolean = false): android.graphics.drawable.Drawable? {
        val value = TypedValue()
        val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless
            else android.R.attr.selectableItemBackground
        context.theme.resolveAttribute(attr, value, true)
        return context.getDrawable(value.resourceId)
    }

    fun color(@ColorRes id: Int): Int = context.getColor(id)

    fun rounded(@ColorRes fill: Int, radiusDp: Int, @ColorRes stroke: Int? = null,
        strokeDp: Float = 1f, dashed: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(color(fill))
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != null) {
                val width = (strokeDp * density + 0.5f).toInt()
                if (dashed) setStroke(width, color(stroke), dp(4).toFloat(), dp(3).toFloat())
                else setStroke(width, color(stroke))
            }
        }

    fun text(value: CharSequence, sizeSp: Float = TextSizes.BODY, @ColorRes colorRes: Int = R.color.gc_text,
        bold: Boolean = false): TextView = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color(colorRes))
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

    fun muted(value: CharSequence, sizeSp: Float = TextSizes.BODY): TextView =
        text(value, sizeSp, R.color.gc_text_muted)

    fun row(gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
    }

    fun column(): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun icon(@DrawableRes res: Int, @ColorRes tint: Int, sizeDp: Int = 20): ImageView =
        ImageView(context).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(color(tint))
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

    fun iconButton(@DrawableRes res: Int, description: String, @ColorRes tint: Int = R.color.gc_text,
        sizeDp: Int = 48, action: () -> Unit): MaterialButton =
        MaterialButton(context, null, R.attr.gcIconButtonStyle).apply {
            setIconResource(res)
            iconTint = ColorStateList.valueOf(color(tint))
            iconSize = dp(22)
            contentDescription = description
            tooltipText = description
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minHeight = 0
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            setOnClickListener { action() }
        }

    /** Icon button with a small status dot drawn over its top-right corner. */
    fun iconButtonWithDot(@DrawableRes res: Int, description: String, sizeDp: Int = 44,
        action: () -> Unit): Pair<View, View> {
        val frame = FrameLayout(context)
        frame.addView(iconButton(res, description, sizeDp = sizeDp, action = action),
            FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)))
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(R.color.gc_dot))
            }
            visibility = View.GONE
        }
        frame.addView(dot, FrameLayout.LayoutParams(dp(9), dp(9)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(sizeDp / 5)
            marginEnd = dp(sizeDp / 5)
        })
        return frame to dot
    }

    fun button(kind: ButtonKind, label: String, @DrawableRes iconRes: Int? = null,
        action: () -> Unit): MaterialButton {
        val styleAttr = when (kind) {
            ButtonKind.FILLED -> com.google.android.material.R.attr.materialButtonStyle
            ButtonKind.TONAL -> R.attr.gcTonalButtonStyle
            ButtonKind.DANGER -> R.attr.gcDangerButtonStyle
        }
        return MaterialButton(context, null, styleAttr).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TextSizes.BUTTON)
            // 48dp visible height: drop the transparent insets so the whole pill is the touch area.
            insetTop = 0
            insetBottom = 0
            minHeight = dp(48)
            if (iconRes != null) {
                setIconResource(iconRes)
                iconSize = dp(18)
                iconPadding = dp(6)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            }
            setOnClickListener { action() }
        }
    }

    /** Adds buttons side by side with equal widths. */
    fun buttonRow(parent: ViewGroup, vararg buttons: View, topMarginDp: Int = 8): LinearLayout {
        val row = row()
        buttons.forEachIndexed { index, button ->
            row.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (index > 0) marginStart = dp(8) })
        }
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(topMarginDp) })
        return row
    }

    fun fullWidth(parent: ViewGroup, view: View, topMarginDp: Int = 8) {
        parent.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(topMarginDp) })
    }

    fun pill(value: String = "", tone: Tone = Tone.INFO): TextView = text(value, TextSizes.LABEL, bold = true).apply {
        setPadding(dp(9), dp(3), dp(9), dp(3))
        setPill(this, tone, value)
    }

    fun setPill(view: TextView, tone: Tone, value: String) {
        val (bg, fg) = when (tone) {
            Tone.OK -> R.color.gc_ok_bg to R.color.gc_ok_fg
            Tone.WARN -> R.color.gc_warn_bg to R.color.gc_warn_fg
            Tone.INFO -> R.color.gc_primary_container to R.color.gc_on_primary_container
            Tone.DANGER -> R.color.gc_blocked_bg to R.color.gc_blocked_fg
        }
        view.text = value
        view.background = rounded(bg, 10)
        view.setTextColor(color(fg))
    }

    /** Rounded icon box used in card headers. */
    fun iconBox(@DrawableRes res: Int, sizeDp: Int = 30): View = FrameLayout(context).apply {
        background = rounded(R.color.gc_primary_container, 9)
        addView(icon(res, R.color.gc_primary, 18), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /** Card with an icon header; returns the body layout to add content to. */
    fun card(parent: LinearLayout, @DrawableRes iconRes: Int, title: String,
        vararg trailing: View): LinearLayout {
        val body = column().apply { setPadding(dp(14), dp(12), dp(14), dp(14)) }
        val header = row()
        header.addView(iconBox(iconRes))
        header.addView(text(title, TextSizes.CARD_TITLE, bold = true), LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        trailing.forEach { view ->
            header.addView(view, (view.layoutParams as? LinearLayout.LayoutParams
                ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)).apply { marginStart = dp(4) })
        }
        body.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        parent.addView(surfaceCard(body), cardParams())
        return body
    }

    fun surfaceCard(content: View, @ColorRes fill: Int = R.color.gc_surface,
        @ColorRes stroke: Int = R.color.gc_outline): MaterialCardView = MaterialCardView(context).apply {
        radius = dp(18).toFloat()
        cardElevation = 0f
        setCardBackgroundColor(color(fill))
        strokeColor = color(stroke)
        strokeWidth = dp(1)
        addView(content)
    }

    fun cardParams(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = dp(12)
    }

    /** Status tile: muted label above a pill. Returns the tile and its pill. */
    fun statusTile(label: String): Pair<View, TextView> {
        val pill = pill("—")
        val tile = column().apply {
            background = rounded(R.color.gc_surface_variant, 12)
            setPadding(dp(10), dp(8), dp(10), dp(10))
            addView(muted(label, TextSizes.CAPTION).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        }
        return tile to pill
    }

    fun codeBlock(value: String): TextView = text(value, TextSizes.LABEL, R.color.gc_code_fg).apply {
        typeface = Typeface.MONOSPACE
        background = rounded(R.color.gc_code_bg, 10)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextIsSelectable(true)
    }

    /** Circular badge that shows a flag emoji (or any short text). */
    fun flagBadge(flag: String, sizeDp: Int = 34): TextView = TextView(context).apply {
        text = flag
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeDp * 0.5f)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color(R.color.gc_surface_variant))
        }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun divider(): View = View(context).apply {
        setBackgroundColor(color(R.color.gc_outline))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }
}
