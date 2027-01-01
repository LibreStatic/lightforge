package com.librestatic.lightforge.feature.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.librestatic.lightforge.core.designsystem.lightforgeColorScheme
import com.librestatic.lightforge.core.preferences.AppearanceSettings

/**
 * Shared RemoteViews for the On this day and Person widgets. Photo state: full-bleed photo with a
 * caption bar (surface / onSurface), or without the bar when there is no caption. Empty state: app icon plus short text on surface / onSurface.
 */
internal object MemoryWidgetRenderer {
    fun render(
        context: Context,
        bitmap: Bitmap?,
        caption: String?,
        emptyText: String,
        contentDescription: String?,
        appearance: AppearanceSettings,
    ): RemoteViews {
        val systemDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val colors = lightforgeColorScheme(
            context = context,
            palette = appearance.palette,
            darkTheme = appearance.isDark(systemDark),
            pureBlack = appearance.isPureBlack(systemDark),
            dynamicColor = true,
        )
        val showPhoto = bitmap != null
        return RemoteViews(context.packageName, R.layout.widget_memory).apply {
            setInt(R.id.widget_background, "setColorFilter", colors.surface.toArgb())
            setInt(R.id.widget_caption, "setBackgroundColor", colors.surface.toArgb())
            setTextColor(R.id.widget_caption_text, colors.onSurface.toArgb())
            setTextColor(R.id.widget_empty_text, colors.onSurface.toArgb())
            setImageViewResource(R.id.widget_empty_icon, context.applicationInfo.icon)
            setTextViewText(R.id.widget_empty_text, emptyText)
            setTextViewText(R.id.widget_caption_text, caption.orEmpty())
            setImageViewBitmap(R.id.widget_image, bitmap)
            setContentDescription(R.id.widget_image, contentDescription)
            setViewVisibility(R.id.widget_image, if (showPhoto) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_caption, if (showPhoto && caption != null) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_empty, if (showPhoto) View.GONE else View.VISIBLE)
        }
    }
}
