package com.mapcontrol.launcher

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.mapcontrol.R
import com.mapcontrol.service.GlobalBackService
import com.mapcontrol.util.AppIconHelper
import com.mapcontrol.util.ProjectionTargetApps

/**
 * "Alt çubukla açılan uygulamalar" seçimi: başlatılabilir tüm uygulamalar ızgarada; dokununca seçilir/kalkar (vurgulu zemin ve
 * onay işareti). Seçim hemen kaydedilir; katman bir sonraki pencere değişiminde yeni seçime uyar ([EmbeddedBarOverlay]).
 */
internal object EmbeddedAppsSheet {
    private const val SHEET_WIDTH_DP = 1280
    private const val GRID_HEIGHT_DP = 400
    private const val COLUMNS = 7
    private const val CELL_DP = 140
    private const val ICON_DP = 64
    private const val CHECK_DP = 24

    private class Entry(val label: String, val packageName: String, val icon: Drawable?)

    fun show(activity: Activity, onClosed: () -> Unit = {}) {
        val io = LauncherIo.serial()
        val main = Handler(Looper.getMainLooper())
        io.runSafely {
            val own = activity.packageName
            val rows = ProjectionTargetApps.loadAllLaunchableRows(activity)
                .filter { it.packageName != own }
                .distinctBy { it.packageName }
            val entries = rows.map { r ->
                Entry(AppIdentity.label(activity, r.packageName, r.label), r.packageName, loadIcon(activity, r.packageName))
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            val serviceOn = GlobalBackService.isRegisteredInSystemAccessibilitySettings(activity)
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                showLauncherSheet(activity, R.string.launcher_embedded_apps, SHEET_WIDTH_DP) {
                    addView(text(activity, LauncherTheme.LABEL_SP, LauncherTheme.TEXT_SECONDARY, maxLines = 3).apply {
                        setText(if (serviceOn) R.string.launcher_embedded_apps_help else R.string.launcher_embedded_apps_needs_service)
                    }, sheetFullWidth())
                    addView(gap(activity, 12, vertical = true))
                    addView(grid(activity, entries), LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, activity.dp(GRID_HEIGHT_DP), 1f))
                }.apply { setOnDismissListener { onClosed() } }
            }
        }
    }

    private fun loadIcon(activity: Activity, packageName: String): Drawable? = try {
        val plate = if (LauncherTheme.night) LauncherTheme.CONTROL else 0
        AppIdentity.overrideIcon(activity, packageName, activity.dp(ICON_DP))
            ?: AppIconHelper.loadSized(activity, packageName, activity.dp(ICON_DP), plate)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun grid(activity: Activity, entries: List<Entry>): View = ScrollView(activity).apply {
        isVerticalScrollBarEnabled = false
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            entries.chunked(COLUMNS).forEach { chunk ->
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    chunk.forEach { e -> addView(cell(activity, e), LinearLayout.LayoutParams(0, activity.dp(CELL_DP), 1f)) }
                    repeat(COLUMNS - chunk.size) { addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f)) }
                })
            }
        })
    }

    private fun cell(activity: Activity, e: Entry): View {
        val check = ImageView(activity).apply {
            setImageResource(R.drawable.ic_mdi_check)
            imageTintList = android.content.res.ColorStateList.valueOf(LauncherTheme.ON_ACCENT)
            background = oval(LauncherTheme.ACCENT)
            val p = activity.dp(3)
            setPadding(p, p, p, p)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(android.widget.FrameLayout(activity).apply {
                addView(ImageView(activity).apply {
                    setImageDrawable(e.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, android.widget.FrameLayout.LayoutParams(activity.dp(ICON_DP), activity.dp(ICON_DP), Gravity.CENTER))
                addView(check, android.widget.FrameLayout.LayoutParams(activity.dp(CHECK_DP), activity.dp(CHECK_DP), Gravity.TOP or Gravity.END))
            }, LinearLayout.LayoutParams(activity.dp(ICON_DP + CHECK_DP / 2), activity.dp(ICON_DP + CHECK_DP / 2)))
            addView(gap(activity, 6, vertical = true))
            addView(text(activity, LauncherTheme.LABEL_SP).apply {
                text = e.label
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = activity.dp(8)
                marginEnd = activity.dp(8)
            })
            isClickable = true
            isFocusable = true
        }
        fun bind(selected: Boolean) {
            check.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            column.background = if (selected) rounded(activity, LauncherTheme.CONTROL, 16f, LauncherTheme.ACCENT) else null
            column.isSelected = selected
            column.contentDescription = e.label
        }
        bind(e.packageName in EmbeddedApps.load(activity))
        column.setOnClickListener {
            val next = EmbeddedApps.toggle(EmbeddedApps.load(activity), e.packageName)
            EmbeddedApps.save(activity, next)
            bind(e.packageName in next)
        }
        column.pressFeedback()
        return column
    }
}
