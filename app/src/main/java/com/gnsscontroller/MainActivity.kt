package com.gnsscontroller

import android.Manifest
import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.gnsscontroller.UiKit.ButtonKind
import com.gnsscontroller.UiKit.Tone
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.SimpleDateFormat
import java.util.Date
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {
    private companion object {
        const val CATALOG_PICK_REQUEST = 1002
        const val CATALOG_PREFS = "dual_frequency_catalog"
        const val CATALOG_SELECTED_KEY = "selected_file"
        const val BLOCKLIST_KEY = "gnss_satellite_blocklist"
        const val DUAL_PREFS = "dual_frequency"
        const val DUAL_OWNED_KEY = "dual_frequency_owned"
        const val DUAL_SOURCE_KEY = "dual_frequency_source"
        const val FULL_TRACKING_KEY = "enable_gnss_raw_meas_full_tracking"
        const val DEVELOPER_OPTIONS_KEY = "development_settings_enabled"
        const val TAG = "GnssController"
        val CONSTELLATIONS = linkedMapOf(
            1 to "GPS", 2 to "SBAS", 3 to "GLONASS", 4 to "QZSS",
            5 to "BeiDou", 6 to "Galileo", 7 to "NavIC / IRNSS"
        )
        val SHORT_NAMES = mapOf(1 to "GPS", 2 to "SBAS", 3 to "GLO", 4 to "QZSS",
            5 to "BDS", 6 to "GAL", 7 to "NavIC")
        /** Constellations shown in the UI. SBAS stays always on and is not shown. */
        val shownConstellations = ConstellationSelection.displayOrder.filter { (id, _, _) -> id != 2 }
    }

    private lateinit var ui: UiKit
    private lateinit var swipeScreens: SwipeScreens
    private var backCallback: Any? = null

    // Home: setup warning and settings badge
    private lateinit var setupWarningCard: View
    private lateinit var setupWarningText: TextView
    private lateinit var settingsDot: View

    // Settings: device status
    private lateinit var statusSummaryPill: TextView
    private lateinit var trackingPill: TextView
    private lateinit var developerPill: TextView
    private lateinit var permissionPill: TextView
    private lateinit var permissionHelp: View

    // Force dual-frequency and satellite file
    private lateinit var friendlyDualButton: Button
    private lateinit var friendlyDualPill: TextView
    private lateinit var friendlyDualStatus: TextView
    private lateinit var friendlyCatalogUpdateButton: Button
    private lateinit var friendlyCatalogDownloadButton: Button

    // Change history (Advanced page)
    private lateinit var changeHistorySummary: TextView
    private lateinit var changeHistoryViewButton: Button
    private lateinit var changeHistoryShareButton: Button
    private lateinit var changeHistoryClearButton: Button

    // Advanced page scroll target for "Open device status"
    private lateinit var settingsScroll: ScrollView
    private lateinit var settingsStatusCard: View
    private lateinit var friendlyCatalogName: TextView
    private lateinit var friendlyCatalogStatus: TextView
    private var dualSelection: DualFrequencyCatalog.Selection? = null

    // Constellations (home)
    private lateinit var friendlySelectionStatus: TextView
    private lateinit var friendlyApplyButton: Button
    private lateinit var friendlyResetButton: Button
    private val friendlySwitches = linkedMapOf<Int, MaterialSwitch>()
    private var friendlyLoading = false
    private var friendlyDirty = false
    private var friendlyBaseRaw: String? = null
    private var friendlyLoadedValid = false

    // Satellites (settings)
    private var loadedEntries: List<GnssBlocklist.Entry>? = null
    private var manualBaseValue: String? = null
    private val manualPending = linkedMapOf<GnssBlocklist.Entry, Boolean>()
    private var manualConstellation = 1
    private val manualTabs = linkedMapOf<Int, LinearLayout>()
    private lateinit var satelliteGrid: GridLayout
    private lateinit var satelliteMessage: TextView
    private lateinit var manualPendingPill: TextView
    private lateinit var manualPendingStatus: TextView
    private lateinit var manualApplyButton: Button
    private lateinit var diagnostics: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = UiKit(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
        swipeScreens = SwipeScreens(this).apply {
            setBackgroundColor(ui.color(R.color.gc_bg))
            swipeEnabled = false
            addPage(buildFriendlyPage())
            addPage(buildSettingsPage())
            onPageChanged = { page ->
                if (page == 0) refreshFriendlyPage()
                updateBackHandling(page)
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(swipeScreens) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(swipeScreens)
        refreshStatus()
        reloadConfiguration()
        refreshFriendlyPage(forceSelection = true)
    }

    // ---------------------------------------------------------------- layout helpers

    private fun pageContent(): LinearLayout = ui.column().apply {
        setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(16))
    }

    private fun page(content: LinearLayout): ScrollView = ScrollView(this).apply {
        isFillViewport = true
        addView(content)
    }

    private fun wrap(topMarginDp: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = ui.dp(topMarginDp)
    }

    private fun matchWidth(topMarginDp: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = ui.dp(topMarginDp)
    }

    private fun weighted(startMarginDp: Int = 0) = LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = ui.dp(startMarginDp) }

    private fun topBar(content: LinearLayout, leading: View, title: String, subtitle: String,
        vararg actions: View, titleSize: Float = TextSizes.PAGE_TITLE, titleGapDp: Int = 12,
        subtitleLines: Int = 1) {
        val bar = ui.row().apply { setPadding(0, ui.dp(10), 0, ui.dp(12)) }
        bar.addView(leading)
        val titles = ui.column().apply {
            addView(ui.text(title, titleSize, bold = true))
            addView(ui.muted(subtitle, TextSizes.BODY).apply {
                maxLines = subtitleLines
                ellipsize = TextUtils.TruncateAt.END
            }, wrap(2))
        }
        bar.addView(titles, weighted(titleGapDp))
        actions.forEach { bar.addView(it) }
        content.addView(bar, matchWidth())
    }

    private fun logoView(sizeDp: Int): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.gnss_controller_logo_small)
        contentDescription = "${getString(R.string.app_name)} logo"
        layoutParams = LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp))
    }

    private fun showSheet(build: (LinearLayout, BottomSheetDialog) -> Unit) {
        val dialog = BottomSheetDialog(this)
        val body = ui.column().apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(20)) }
        build(body, dialog)
        ui.fullWidth(body, ui.button(ButtonKind.TONAL, "Close") { dialog.dismiss() }, 16)
        dialog.setContentView(ScrollView(this).apply { addView(body) })
        dialog.show()
    }

    private fun copyText(label: String, value: String) {
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(label, value))
        // Android 13+ shows its own clipboard confirmation.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "$label copied", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- home page

    private fun buildFriendlyPage(): ScrollView {
        val content = pageContent()
        // Header: 64dp logo, title block and a 72dp icon column (ⓘ above, tune below) on one center line.
        val (advancedButton, dot) = ui.iconButtonWithDot(R.drawable.ic_gc_tune, "Advanced", sizeDp = 44) {
            swipeScreens.showPage(1)
        }
        settingsDot = dot
        val headerActions = ui.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ui.iconButton(R.drawable.ic_gc_info, "About", sizeDp = 44) { showAboutSheet() })
            addView(advancedButton)
        }
        topBar(content, logoView(64), getString(R.string.app_name), "Constellation and satellite control",
            headerActions, titleSize = TextSizes.HOME_TITLE, titleGapDp = 14, subtitleLines = 2)

        // Shown only while one of the device checks is not OK.
        val warning = ui.column().apply { setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(14)) }
        val warningHead = ui.row()
        warningHead.addView(ui.icon(R.drawable.ic_gc_warning, R.color.gc_warn_fg, 20))
        warningHead.addView(ui.text("Setup incomplete", TextSizes.LIST_ITEM, R.color.gc_warn_fg, bold = true), weighted(8))
        warning.addView(warningHead)
        setupWarningText = ui.text("", TextSizes.BODY, R.color.gc_warn_fg)
        warning.addView(setupWarningText, wrap(4))
        warning.addView(ui.button(ButtonKind.TONAL, "Open device status") { openDeviceStatus() }.apply {
            backgroundTintList = android.content.res.ColorStateList.valueOf(ui.color(R.color.gc_warn_button_bg))
            setTextColor(ui.color(R.color.gc_warn_fg))
        }, wrap(8))
        setupWarningCard = ui.surfaceCard(warning, R.color.gc_warn_card_bg, R.color.gc_warn_card_stroke)
            .apply { visibility = View.GONE }
        content.addView(setupWarningCard, ui.cardParams())

        val constellationCard = ui.card(content, R.drawable.ic_gc_public, "Constellations",
            infoButton("Constellation selection details") { showConstellationInfoSheet() })
        shownConstellations.forEachIndexed { index, (id, flag, name) ->
            val alwaysOn = ConstellationSelection.alwaysOn(id)
            if (index > 0) constellationCard.addView(ui.divider())
            val row = ui.row().apply { setPadding(0, ui.dp(8), 0, ui.dp(8)) }
            row.addView(ui.flagBadge(flag))
            val labels = ui.column()
            labels.addView(ui.text(name, TextSizes.LIST_ITEM))
            if (alwaysOn) {
                val lock = ui.row()
                lock.addView(ui.icon(R.drawable.ic_gc_lock, R.color.gc_text_muted, 12))
                lock.addView(ui.muted("Always on", TextSizes.CAPTION), weighted(4))
                labels.addView(lock)
            }
            row.addView(labels, weighted(12))
            val toggle = MaterialSwitch(this).apply {
                isChecked = true
                isEnabled = !alwaysOn
                contentDescription = name
                setOnCheckedChangeListener { _, _ ->
                    if (!friendlyLoading) {
                        friendlyDirty = true
                        friendlySelectionStatus.text = "Changes ready to apply."
                    }
                }
            }
            row.addView(toggle)
            if (!alwaysOn) {
                // The whole row toggles the switch, like Android's own settings lists.
                row.foreground = ui.ripple()
                row.isClickable = true
                row.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
            }
            constellationCard.addView(row, matchWidth())
            friendlySwitches[id] = toggle
        }
        friendlySelectionStatus = ui.muted("Reading current GNSS settings…", TextSizes.BODY)
        friendlyResetButton = ui.button(ButtonKind.DANGER, "Reset all", R.drawable.ic_gc_restore) {
            confirmFriendlyReset()
        }
        friendlyApplyButton = ui.button(ButtonKind.FILLED, "Apply", R.drawable.ic_gc_check) {
            applyFriendlySelection()
        }
        ui.buttonRow(constellationCard, friendlyResetButton, friendlyApplyButton)
        // Status text sits below the buttons so the buttons don't move when the text changes length.
        constellationCard.addView(friendlySelectionStatus, wrap(8))

        friendlyDualPill = ui.pill("Off")
        val details = ui.iconButton(R.drawable.ic_gc_info, "Dual-frequency details", R.color.gc_primary) {
            showDualDetails()
        }
        val dualCard = ui.card(content, R.drawable.ic_gc_wave, "Force dual-frequency", friendlyDualPill, details)
        friendlyDualButton = ui.button(ButtonKind.FILLED, "Apply dual-frequency", R.drawable.ic_gc_bolt) {
            applyDualFrequency()
        }
        ui.fullWidth(dualCard, friendlyDualButton, 4)
        val previousSource = getSharedPreferences(DUAL_PREFS, MODE_PRIVATE)
            .getString(DUAL_SOURCE_KEY, null)
        friendlyDualStatus = ui.muted(previousSource?.let { "Dual-frequency active · $it" }
            ?: "No dual-frequency selection applied.", TextSizes.BODY)
        dualCard.addView(friendlyDualStatus, wrap(6))
        refreshDualButton()

        return page(content)
    }

    // ---------------------------------------------------------------- settings page

    private fun buildSettingsPage(): ScrollView {
        val content = pageContent()
        topBar(content, ui.iconButton(R.drawable.ic_gc_arrow_back, "Back") { swipeScreens.showPage(0) },
            "Advanced", "Satellites, data file and device")

        // Device status
        statusSummaryPill = ui.pill("—")
        val refresh = ui.iconButton(R.drawable.ic_gc_refresh, "Refresh status") {
            refreshStatus()
            refreshFriendlyPage()
        }
        val statusCard = ui.card(content, R.drawable.ic_gc_phone, "Device status", statusSummaryPill,
            infoButton("Device status details") { showDeviceStatusInfoSheet() }, refresh)
        val tiles = ui.row(Gravity.TOP)
        listOf("Full tracking", "Developer", "Permission").forEachIndexed { index, label ->
            val (tile, pill) = ui.statusTile(label)
            tiles.addView(tile, weighted(if (index > 0) 6 else 0))
            when (index) {
                0 -> trackingPill = pill
                1 -> developerPill = pill
                else -> permissionPill = pill
            }
        }
        statusCard.addView(tiles, matchWidth(4))
        statusCard.addView(ui.muted("Full tracking shows the Android setting, not a hardware measurement.", TextSizes.CAPTION),
            wrap(8))
        val adbCommand = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
        permissionHelp = ui.column().apply {
            addView(ui.muted("Turn on Developer options and USB debugging, connect this phone to a " +
                "computer and run:", TextSizes.BODY))
            val codeRow = ui.row()
            codeRow.addView(ui.codeBlock(adbCommand), weighted())
            codeRow.addView(ui.iconButton(R.drawable.ic_gc_copy, "Copy command") {
                copyText("Command", adbCommand)
            })
            addView(codeRow, matchWidth(6))
            addView(ui.muted("Then tap refresh. Repeat after reinstalling the app.", TextSizes.CAPTION), wrap(6))
            visibility = View.GONE
        }
        statusCard.addView(permissionHelp, matchWidth(10))

        // Satellite file used by Force dual-frequency
        val fileCard = ui.card(content, R.drawable.ic_gc_file, "Satellite file",
            infoButton("Satellite file details") { showSatelliteFileInfoSheet() })
        val fileRow = ui.row().apply {
            background = ui.rounded(R.color.gc_surface_variant, 10)
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
        }
        fileRow.addView(ui.icon(R.drawable.ic_gc_check_circle, R.color.gc_ok_fg, 18))
        friendlyCatalogName = ui.text("", TextSizes.BODY, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        fileRow.addView(friendlyCatalogName, weighted(8))
        fileCard.addView(fileRow, matchWidth(4))
        friendlyCatalogStatus = ui.muted("", TextSizes.CAPTION).apply { visibility = View.GONE }
        friendlyCatalogUpdateButton = ui.button(ButtonKind.TONAL, "Select .batx", R.drawable.ic_gc_upload) {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(picker, CATALOG_PICK_REQUEST)
        }
        friendlyCatalogDownloadButton = ui.button(ButtonKind.TONAL, "Download IGS", R.drawable.ic_gc_download) {
            downloadLatestAntex()
        }
        // Half-width buttons: slightly tighter side padding so both labels fit on one line.
        listOf(friendlyCatalogUpdateButton, friendlyCatalogDownloadButton).forEach {
            it.setPaddingRelative(ui.dp(12), it.paddingTop, ui.dp(14), it.paddingBottom)
        }
        ui.buttonRow(fileCard, friendlyCatalogUpdateButton, friendlyCatalogDownloadButton)
        // Status sits below the buttons so they don't move while download progress updates.
        fileCard.addView(friendlyCatalogStatus, wrap(8))
        val initialCatalog = runCatching { DualFrequencyCatalog.ensureBundled(this) }
        friendlyCatalogName.text = selectedCatalogName()
        initialCatalog.exceptionOrNull()?.let { setCatalogMessage("Cannot prepare satellite file: ${it.message}") }

        // Satellites: per-satellite enable / disable
        manualPendingPill = ui.pill("", Tone.WARN).apply { visibility = View.INVISIBLE }
        val reload = ui.iconButton(R.drawable.ic_gc_refresh, "Reload blocklist") {
            reloadConfiguration()
        }
        val satelliteInfo = ui.iconButton(R.drawable.ic_gc_info, "Satellite blocking details", R.color.gc_primary) {
            showSatelliteInfoSheet()
        }
        val satCard = ui.card(content, R.drawable.ic_gc_satellite, "Satellites", manualPendingPill,
            satelliteInfo, reload)
        val tabs = ui.row()
        shownConstellations.forEachIndexed { index, (id, flag, name) ->
            val tab = ui.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, ui.dp(6), 0, ui.dp(5))
                isClickable = true
                foreground = ui.ripple()
                isFocusable = true
                contentDescription = name
                setOnClickListener {
                    manualConstellation = id
                    updateManualView()
                }
                addView(ui.text(flag, TextSizes.TAB_FLAG).apply { gravity = Gravity.CENTER })
                addView(ui.text(SHORT_NAMES.getValue(id), TextSizes.CAPTION, R.color.gc_text_muted).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                })
            }
            tabs.addView(tab, weighted(if (index > 0) 3 else 0))
            manualTabs[id] = tab
        }
        satCard.addView(tabs, matchWidth(2))
        satelliteMessage = ui.muted("", TextSizes.BODY).apply {
            gravity = Gravity.CENTER
            background = ui.rounded(R.color.gc_surface_variant, 10)
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(14))
            visibility = View.GONE
        }
        satCard.addView(satelliteMessage, matchWidth(10))
        satelliteGrid = GridLayout(this).apply { columnCount = 8 }
        satCard.addView(satelliteGrid, matchWidth(8))
        val legend = ui.row()
        fun legendItem(label: String, fill: Int?, stroke: Int?, dashed: Boolean) {
            legend.addView(View(this).apply {
                background = ui.rounded(fill ?: R.color.gc_surface, 3, stroke, 1.5f, dashed)
            }, LinearLayout.LayoutParams(ui.dp(11), ui.dp(11)).apply {
                if (legend.childCount > 0) marginStart = ui.dp(12)
            })
            legend.addView(ui.muted(label, TextSizes.CAPTION), wrap().apply { marginStart = ui.dp(5) })
        }
        legendItem("Enabled", R.color.gc_cell_bg, R.color.gc_switch_locked, false)
        legendItem("Blocked", R.color.gc_blocked_bg, null, false)
        legendItem("Pending", null, R.color.gc_pending, true)
        satCard.addView(legend, wrap(10))
        manualPendingStatus = ui.muted("", TextSizes.CAPTION)
        satCard.addView(manualPendingStatus, wrap(8))
        diagnostics = ui.muted("", TextSizes.CAPTION).apply { setTextIsSelectable(true) }
        satCard.addView(diagnostics, wrap(2))
        val cancel = ui.button(ButtonKind.TONAL, "Cancel") {
            manualPending.clear()
            updateManualView()
            diagnostics.text = "Satellite changes discarded. No settings written."
        }
        manualApplyButton = ui.button(ButtonKind.FILLED, "Apply", R.drawable.ic_gc_check) { requestManualApply() }
        ui.buttonRow(satCard, cancel, manualApplyButton, topMarginDp = 10)

        // Change history: the CSV log of every verified blocklist write
        changeHistoryClearButton = ui.iconButton(R.drawable.ic_gc_delete, "Clear change history",
            R.color.gc_danger) { confirmClearChangeHistory() }
        val historyCard = ui.card(content, R.drawable.ic_gc_history, "Change history",
            infoButton("Change history details") { showChangeHistoryInfoSheet() }, changeHistoryClearButton)
        changeHistorySummary = ui.muted("", TextSizes.BODY)
        historyCard.addView(changeHistorySummary, wrap(2))
        changeHistoryViewButton = ui.button(ButtonKind.TONAL, "View", R.drawable.ic_gc_list) { showChangeHistorySheet() }
        changeHistoryShareButton = ui.button(ButtonKind.TONAL, "Share .csv", R.drawable.ic_gc_share) { shareChangeLog() }
        ui.buttonRow(historyCard, changeHistoryViewButton, changeHistoryShareButton, topMarginDp = 10)
        refreshChangeHistory()

        // About: one row, "About GNSS Controller"; tapping it opens the same About sheet as the home
        // screen's ⓘ (version, author, links, license, citation).
        val aboutRow = ui.row().apply {
            setPadding(ui.dp(14), ui.dp(12), ui.dp(12), ui.dp(12))
            foreground = ui.ripple()
            isClickable = true
            isFocusable = true
            setOnClickListener { showAboutSheet() }
            addView(logoView(40))
            addView(ui.text("About ${getString(R.string.app_name)}", TextSizes.CARD_TITLE, bold = true),
                weighted(12))
            addView(ui.icon(R.drawable.ic_gc_arrow_back, R.color.gc_text_muted, 20).apply { rotation = 180f })
        }
        val aboutCard = ui.surfaceCard(aboutRow)
        content.addView(aboutCard, ui.cardParams())

        // Page order: main tool first, then data file, device checks, history and About.
        // Cards are built above in the order their fields are needed, then arranged here.
        settingsStatusCard = statusCard.parent as View
        listOf(satCard.parent as View, fileCard.parent as View, settingsStatusCard,
            historyCard.parent as View, aboutCard).forEach { card ->
            content.removeView(card)
            content.addView(card)
        }

        return page(content).also { settingsScroll = it }
    }

    /** Opens the Advanced page scrolled to the Device status card. */
    private fun openDeviceStatus() {
        swipeScreens.showPage(1)
        settingsScroll.post { settingsScroll.smoothScrollTo(0, (settingsStatusCard.top - ui.dp(8)).coerceAtLeast(0)) }
    }

    private fun setCatalogButtonsEnabled(enabled: Boolean) {
        friendlyCatalogUpdateButton.isEnabled = enabled
        friendlyCatalogDownloadButton.isEnabled = enabled
    }

    /** Selects a newly imported or downloaded satellite file, like a manual Select .batx. */
    private fun useCatalog(selection: DualFrequencyCatalog.Selection, message: String) {
        val saved = getSharedPreferences(CATALOG_PREFS, MODE_PRIVATE).edit()
            .putString(CATALOG_SELECTED_KEY, selection.fileName).commit()
        if (!saved) {
            setCatalogMessage("File saved, but selection could not be stored. Try again.")
            return
        }
        dualSelection = selection
        friendlyCatalogName.text = selection.fileName
        setCatalogMessage(message)
        friendlyDualStatus.text = if (dualFrequencyActive())
            "Satellite file updated. Undo the active Force selection, then apply the new file."
        else "Satellite file updated. Press Force Dual-Frequency to apply it."
    }

    /** Downloads the latest IGS ANTEX file and converts it to formatted_igs20_<week>.batx. */
    private fun downloadLatestAntex() {
        setCatalogButtonsEnabled(false)
        friendlyDualButton.isEnabled = false
        setCatalogMessage("Connecting to files.igs.org…")
        Thread {
            val outcome = runCatching {
                IgsAntexDownloader.downloadLatest(applicationContext) { done, total ->
                    val mb = { bytes: Long -> String.format(Locale.US, "%.1f", bytes / 1_048_576.0) }
                    val progress = if (total > 0) "${mb(done)} / ${mb(total)} MB" else "${mb(done)} MB"
                    runOnUiThread {
                        if (!isDestroyed && !isFinishing) {
                            setCatalogMessage(if (total > 0 && done >= total)
                                "Downloaded $progress. Converting…" else "Downloading igs20.atx.gz… $progress")
                        }
                    }
                }
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                setCatalogButtonsEnabled(true)
                friendlyDualButton.isEnabled = true
                outcome.onSuccess {
                    val week = it.gpsWeek?.let { w -> "GPS week $w" } ?: "latest file"
                    useCatalog(it.selection, "Downloaded $week from IGS. Saved ${it.atxFileName}.")
                }.onFailure {
                    setCatalogMessage("Download failed: ${it.message ?: it.javaClass.simpleName}")
                    Log.e(TAG, "IGS ANTEX download failed", it)
                }
            }
        }.start()
    }

    private fun setCatalogMessage(message: String) {
        friendlyCatalogStatus.text = message
        friendlyCatalogStatus.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
    }

    // ---------------------------------------------------------------- about

    private fun appVersion(): String = runCatching {
        val info = if (Build.VERSION.SDK_INT >= 33)
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        else @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0)
        info.versionName
    }.getOrNull() ?: "?"

    private fun buildAboutContent(parent: LinearLayout, centered: Boolean) {
        val version = appVersion()
        val name = ui.text(getString(R.string.app_name), if (centered) TextSizes.SHEET_TITLE else TextSizes.CARD_TITLE, bold = true)
        val meta = ui.muted("Version $version · Open source", TextSizes.BODY)
        if (centered) {
            val head = ui.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
            head.addView(logoView(64))
            head.addView(name, wrap(8))
            head.addView(meta, wrap(2))
            parent.addView(head, matchWidth(4).apply { bottomMargin = ui.dp(10) })
        } else {
            val head = ui.row()
            head.addView(logoView(44))
            head.addView(ui.column().apply { addView(name); addView(meta) }, weighted(12))
            parent.addView(head, matchWidth().apply { bottomMargin = ui.dp(8) })
        }
        val email = getString(R.string.about_email)
        val github = getString(R.string.about_github_url)
        aboutRow(parent, R.drawable.ic_gc_person, getString(R.string.about_author),
            subtitle = getString(R.string.about_affiliation))
        aboutRow(parent, R.drawable.ic_gc_mail, email, R.drawable.ic_gc_open) {
            openOrCopy(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")), "Email address", email)
        }
        aboutRow(parent, R.drawable.ic_gc_code, github.removePrefix("https://"), R.drawable.ic_gc_open) {
            openOrCopy(Intent(Intent.ACTION_VIEW, Uri.parse(github)), "GitHub link", github)
        }
        aboutRow(parent, R.drawable.ic_gc_file, "License", trailingText = getString(R.string.about_license))
        aboutRow(parent, R.drawable.ic_gc_quote, "Cite this app", R.drawable.ic_gc_copy) {
            copyText("Citation", getString(R.string.about_citation, version))
        }
    }

    private fun aboutRow(parent: LinearLayout, @DrawableRes iconRes: Int, label: String,
        @DrawableRes trailingIcon: Int? = null, trailingText: String? = null, subtitle: String? = null,
        action: (() -> Unit)? = null) {
        parent.addView(ui.divider())
        val row = ui.row().apply {
            minimumHeight = ui.dp(48)
            setPadding(ui.dp(2), ui.dp(10), ui.dp(2), ui.dp(10))
            if (action != null) {
                val ripple = TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                setBackgroundResource(ripple.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        }
        row.addView(ui.icon(iconRes, R.color.gc_primary, 20))
        val labels = ui.column()
        labels.addView(ui.text(label, TextSizes.LIST_ITEM).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        subtitle?.let { labels.addView(ui.muted(it, TextSizes.CAPTION), wrap(2)) }
        row.addView(labels, weighted(14))
        trailingText?.let { row.addView(ui.muted(it, TextSizes.BODY)) }
        trailingIcon?.let {
            row.addView(ui.icon(it, R.color.gc_text_muted, 18), LinearLayout.LayoutParams(ui.dp(18), ui.dp(18))
                .apply { marginStart = ui.dp(8) })
        }
        parent.addView(row, matchWidth())
    }

    private fun openOrCopy(intent: Intent, label: String, value: String) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            copyText(label, value)
        }
    }

    private fun showAboutSheet() = showSheet { body, _ -> buildAboutContent(body, centered = true) }

    // ---------------------------------------------------------------- navigation

    private fun updateBackHandling(page: Int) {
        if (Build.VERSION.SDK_INT >= 33) BackHandler.update(this, page == 1)
    }

    @RequiresApi(33)
    private object BackHandler {
        fun update(activity: MainActivity, onSettings: Boolean) {
            val callback = activity.backCallback as? OnBackInvokedCallback
                ?: OnBackInvokedCallback { activity.swipeScreens.showPage(0) }.also { activity.backCallback = it }
            val dispatcher = activity.onBackInvokedDispatcher
            if (onSettings) dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            else dispatcher.unregisterOnBackInvokedCallback(callback)
        }
    }

    @Deprecated("Back navigation for Android 12L and lower")
    override fun onBackPressed() {
        if (::swipeScreens.isInitialized && swipeScreens.page == 1) swipeScreens.showPage(0)
        else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---------------------------------------------------------------- device status

    private fun refreshDeviceStatus() {
        fun setting(key: String) = runCatching { Settings.Global.getString(contentResolver, key) }.getOrNull()
        val tracking = setting(FULL_TRACKING_KEY)
        val developer = setting(DEVELOPER_OPTIONS_KEY)
        val canWrite = hasWritePermission()
        fun showOnOff(pill: TextView, value: String?) = when (value) {
            "1" -> ui.setPill(pill, Tone.OK, "On")
            "0" -> ui.setPill(pill, Tone.WARN, "Off")
            else -> ui.setPill(pill, Tone.WARN, "Unknown")
        }
        showOnOff(trackingPill, tracking)
        showOnOff(developerPill, developer)
        ui.setPill(permissionPill, if (canWrite) Tone.OK else Tone.WARN, if (canWrite) "Granted" else "Missing")
        val issues = buildList {
            if (tracking != "1") add(if (tracking == "0") "Force full GNSS measurements is off."
                else "Force full GNSS measurements isn't configured.")
            if (developer != "1") add("Developer options are off.")
            if (!canWrite) add("WRITE_SECURE_SETTINGS isn't granted, so changes can't be applied.")
        }
        val allOk = issues.isEmpty()
        ui.setPill(statusSummaryPill, if (allOk) Tone.OK else Tone.WARN, if (allOk) "All OK" else "Action needed")
        permissionHelp.visibility = if (canWrite) View.GONE else View.VISIBLE
        setupWarningText.text = issues.joinToString("\n")
        setupWarningCard.visibility = if (allOk) View.GONE else View.VISIBLE
        settingsDot.visibility = if (allOk) View.GONE else View.VISIBLE
    }

    private fun refreshStatus() {
        refreshDeviceStatus()
        if (::manualApplyButton.isInitialized) updateManualView()
        refreshChangeHistory()
    }

    // ---------------------------------------------------------------- force dual-frequency

    private fun applyDualFrequency() {
        if (!hasWritePermission()) {
            friendlyDualStatus.text = "WRITE_SECURE_SETTINGS is required to apply this selection."
            return
        }
        if (!friendlyDualButton.isEnabled) return
        val previousStatus = friendlyDualStatus.text.toString()
        friendlyDualButton.isEnabled = false
        setCatalogButtonsEnabled(false)
        if (dualFrequencyActive()) {
            showDualConfirmation(null, previousStatus)
            return
        }
        friendlyDualStatus.text = "Checking the selected satellite file…"
        val selectedName = selectedCatalogName()
        val cached = dualSelection?.takeIf { it.fileName == selectedName }
        Thread {
            val outcome = runCatching { cached ?: DualFrequencyCatalog.read(applicationContext, selectedName) }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                outcome.onSuccess { selection ->
                    dualSelection = selection
                    showDualConfirmation(selection, previousStatus)
                }.onFailure {
                    friendlyDualButton.isEnabled = true
                    setCatalogButtonsEnabled(true)
                    friendlyDualStatus.text = "Could not load selected formatted_ file: ${it.message}"
                    Log.e(TAG, "Dual-frequency catalog read failed", it)
                }
            }
        }.start()
    }

    /** Read-only: shows what Force dual-frequency blocks for the selected satellite file. */
    private fun showDualDetails() {
        val selectedName = selectedCatalogName()
        val cached = dualSelection?.takeIf { it.fileName == selectedName }
        if (cached != null) {
            showDualDetailsSheet(cached)
            return
        }
        Thread {
            val outcome = runCatching { DualFrequencyCatalog.read(applicationContext, selectedName) }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                outcome.onSuccess { selection ->
                    dualSelection = selection
                    showDualDetailsSheet(selection)
                }.onFailure {
                    friendlyDualStatus.text = "Could not load selected formatted_ file: ${it.message}"
                    Log.e(TAG, "Dual-frequency catalog read failed", it)
                }
            }
        }.start()
    }

    private fun showDualDetailsSheet(selection: DualFrequencyCatalog.Selection) = showSheet { body, _ ->
        body.addView(ui.text("What dual-frequency blocks", TextSizes.SHEET_TITLE, bold = true), wrap(4))
        body.addView(ui.muted("Based on ${selection.fileName}. Other GNSS blocks stay in place, " +
            "and the GNSS receiver isn't reset.", TextSizes.BODY), wrap(4))
        fun detail(label: String, value: View) {
            body.addView(ui.divider(), matchWidth(if (body.childCount == 2) 12 else 0))
            val row = ui.row(Gravity.TOP).apply { setPadding(0, ui.dp(10), 0, ui.dp(10)) }
            row.addView(ui.text(label, TextSizes.LIST_ITEM), weighted())
            row.addView(value, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = ui.dp(12)
            })
            body.addView(row, matchWidth())
        }
        fun prns(values: List<String>) = ui.muted(values.joinToString().ifEmpty { "None" }, TextSizes.BODY).apply {
            gravity = Gravity.END
        }
        detail("GLONASS, QZSS, NavIC", ui.row(Gravity.END).apply { addView(ui.pill("Whole system", Tone.WARN)) })
        detail("GPS Block IIR-A", prns(selection.gpsIirAPrns))
        detail("GPS Block IIR-B", prns(selection.gpsIirBPrns))
        detail("GPS Block IIR-M", prns(selection.gpsIirMPrns))
        detail("BeiDou-2, BeiDou-3 GEO", prns(selection.bdsPrns))
    }

    /** Bottom sheet with a title and headed paragraphs; used by every card's ⓘ button. */
    private fun showInfoSheet(title: String, vararg items: Pair<String, String>) = showSheet { body, _ ->
        body.addView(ui.text(title, TextSizes.SHEET_TITLE, bold = true), wrap(4))
        items.forEach { (heading, text) ->
            body.addView(ui.divider(), matchWidth(12))
            body.addView(ui.text(heading, TextSizes.LIST_ITEM, bold = true), wrap(10))
            body.addView(ui.muted(text, TextSizes.BODY), wrap(2))
        }
    }

    private fun infoButton(description: String, action: () -> Unit) =
        ui.iconButton(R.drawable.ic_gc_info, description, R.color.gc_primary, action = action)

    private fun showConstellationInfoSheet() = showInfoSheet("About constellation selection",
        "What the switches do" to "Each switch turns a whole constellation on or off by writing Android's " +
            "gnss_satellite_blocklist setting. The app reads the setting back to verify it and records the " +
            "change in the change log.",
        "GPS and SBAS" to "GPS is always on and can't be switched off here. SBAS isn't listed; it always " +
            "stays on. Some firmwares may not allow disabling them, and GPS matters for emergency location.",
        "Single satellites" to "Satellites blocked one by one in Advanced, or by Force dual-frequency, stay " +
            "blocked when you apply these switches.",
        "Why fewer systems can help" to "On some phones, tracking fewer constellations leaves more tracking " +
            "capacity for the rest. On a Galaxy S24 (Exynos) this raised dual-frequency availability. This is " +
            "an observation, not an Android guarantee.",
        "Reset all" to "Re-enables every constellation and satellite and clears Force dual-frequency.")

    private fun showDeviceStatusInfoSheet() = showInfoSheet("About device status",
        "Full tracking" to "Shows Developer options › Force full GNSS measurements " +
            "(enable_gnss_raw_meas_full_tracking). When it's on, the chipset stops duty cycling and reports all " +
            "non-blocklisted satellites. This is the Android setting, not a hardware measurement.",
        "Developer options" to "Needed for full tracking and for USB debugging.",
        "Permission" to "Writing the blocklist needs WRITE_SECURE_SETTINGS. Grant it once from a computer with " +
            "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS, and again after " +
            "reinstalling.",
        "Installation" to "The app is test-only and is installed with adb install -t. Android lets only " +
            "test-only or system apps read the blocklist setting.")

    private fun showSatelliteFileInfoSheet() = showInfoSheet("About the satellite file",
        "What it is" to "A formatted_*.batx file listing which satellite (SVN and block type) holds each GPS and " +
            "BeiDou PRN over time, taken from the satellite part of the IGS ANTEX file (igs20.atx). " +
            "The bundled file is ${DualFrequencyCatalog.BUNDLED_NAME}.",
        "What it's used for" to "Force dual-frequency uses it to find the GPS Block IIR-A, IIR-B and IIR-M " +
            "satellites and the BeiDou-2 and BeiDou-3 GEO satellites that are currently active.",
        "Keeping it current" to "Satellites are launched and retired over time. Download IGS fetches the latest " +
            "igs20.atx.gz from files.igs.org (about 8 MB) and converts it to formatted_igs20_<GPS week>.batx; " +
            "the downloaded .atx.gz is kept next to it. Select .batx imports a file you made yourself; its name " +
            "must start with formatted_. Files are kept in ${ControllerFiles.displayPath(this)}.",
        "Applying a new file" to "If Force dual-frequency is active, undo it and apply it again to use the new file.")

    // ---------------------------------------------------------------- change history

    private val historyTimeFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale.US).withZone(ZoneId.systemDefault())

    private fun sourceLabel(source: String): String = when (source) {
        "constellation_selection" -> "Constellations applied"
        "manual_satellite" -> "Satellite changes"
        "force_dual_frequency_on" -> "Dual-frequency on"
        "force_dual_frequency_off" -> "Dual-frequency off"
        "reset" -> "Reset all"
        "advanced_apply" -> "Advanced apply"
        else -> source
    }

    /** "GPS 2, 5 · GLONASS (all)" */
    private fun describeEntries(entries: List<GnssBlocklist.Entry>): String {
        val names = ConstellationSelection.displayOrder.associate { (id, _, name) -> id to name }
        return entries.groupBy { it.constellation }.toSortedMap().entries.joinToString(" · ") { (id, list) ->
            val name = names[id] ?: "System $id"
            if (list.any { it.svid == 0 }) "$name (all)"
            else "$name " + list.map { it.svid }.sorted().joinToString(", ")
        }
    }

    private fun refreshChangeHistory() {
        if (!::changeHistorySummary.isInitialized) return
        val changes = runCatching { GnssBlocklistChangeLog.read(this) }
            .onFailure { Log.w(TAG, "Cannot read change log", it) }.getOrDefault(emptyList())
        val last = changes.lastOrNull()
        changeHistorySummary.text = if (last == null) "No blocklist changes recorded yet."
        else "${changes.size} change${if (changes.size == 1) "" else "s"} recorded. Last: " +
            (last.time?.let(historyTimeFormat::format) ?: "unknown time") + " · ${sourceLabel(last.source)}."
        changeHistoryViewButton.isEnabled = changes.isNotEmpty()
        changeHistoryShareButton.isEnabled = changes.isNotEmpty()
        changeHistoryClearButton.isEnabled = changes.isNotEmpty()
        changeHistoryClearButton.alpha = if (changes.isNotEmpty()) 1f else 0.38f
    }

    private fun confirmClearChangeHistory() {
        val count = runCatching { GnssBlocklistChangeLog.read(this).size }.getOrDefault(0)
        MaterialAlertDialogBuilder(this)
            .setTitle("Clear change history?")
            .setMessage("This permanently deletes ${GnssBlocklistChangeLog.FILE_NAME} with all $count recorded " +
                "change${if (count == 1) "" else "s"}. It can't be undone. Share the file first if you need " +
                "it for your recordings.\n\nThe GNSS blocklist itself is not changed.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                runCatching { GnssBlocklistChangeLog.clear(this) }
                    .onSuccess {
                        Toast.makeText(this, "Change history cleared.", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure {
                        Log.e(TAG, "Change history could not be cleared", it)
                        Toast.makeText(this, "Could not clear: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                refreshChangeHistory()
            }
            .show()
    }

    private fun showChangeHistorySheet() {
        val changes = runCatching { GnssBlocklistChangeLog.read(this) }.getOrDefault(emptyList())
        val shown = changes.takeLast(30).asReversed()
        showSheet { body, _ ->
            body.addView(ui.text("Change history", TextSizes.SHEET_TITLE, bold = true), wrap(4))
            body.addView(ui.muted(if (changes.size > shown.size)
                "The latest ${shown.size} of ${changes.size} changes, newest first. Share the .csv for the full history."
                else "${changes.size} change${if (changes.size == 1) "" else "s"}, newest first.",
                TextSizes.BODY), wrap(4))
            shown.forEach { change ->
                body.addView(ui.divider(), matchWidth(12))
                body.addView(ui.text(sourceLabel(change.source), TextSizes.LIST_ITEM, bold = true), wrap(10))
                body.addView(ui.muted(change.time?.let(historyTimeFormat::format) ?: "Unknown time",
                    TextSizes.CAPTION), wrap(2))
                val lines = buildList {
                    if (change.added.isNotEmpty()) add("Blocked: ${describeEntries(change.added)}")
                    if (change.removed.isNotEmpty()) add("Unblocked: ${describeEntries(change.removed)}")
                    if (isEmpty()) add("No entries changed.")
                }
                body.addView(ui.text(lines.joinToString("\n"), TextSizes.BODY), wrap(4))
            }
        }
    }

    /** Sends the CSV through Android's share sheet (email, Drive, etc.). */
    private fun shareChangeLog() {
        val file = GnssBlocklistChangeLog.file(this)
        if (!file.isFile) {
            refreshChangeHistory()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "GNSS Controller blocklist change history")
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(send, "Share change history"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app available to share the file.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showChangeHistoryInfoSheet() = showInfoSheet("About the change history",
        "What is recorded" to "Every blocklist change made by this app and verified by reading the setting " +
            "back: the time (UTC), what made the change, the previous and new blocklist, and the entries " +
            "that were blocked and unblocked.",
        "Where it is" to "${GnssBlocklistChangeLog.FILE_NAME} in ${ControllerFiles.displayPath(this)}. " +
            "Share .csv sends a copy; you can also copy it over USB.",
        "For your measurements" to "Keep the file with your recordings. It shows which satellites were " +
            "blocked at any moment, so each data set can be matched to its configuration.",
        "Not recorded" to "Changes made outside this app, for example with adb or another tool, and " +
            "writes that could not be verified.",
        "Clearing" to "The trash icon permanently deletes the file after you confirm; the next change " +
            "starts a new one. The blocklist itself is not changed.")

    private fun showSatelliteInfoSheet() = showInfoSheet("How satellite blocking works",
        "How it works" to "Tap satellites to stage a block or unblock, then tap Apply and confirm. " +
            "The app writes Android's gnss_satellite_blocklist setting, reads it back to verify it, " +
            "and records the change in the change log.",
        "GPS" to "GPS stays on at the constellation level. Blocking individual GPS satellites can " +
            "weaken or stop positioning, some firmwares may ignore it, and GPS matters for emergency location.",
        "Disabled systems" to "A constellation that is turned off on the home screen can't be edited here. " +
            "Turn it on there first.",
        "SBAS" to "SBAS is always on and can't be edited.",
        "Restore" to "Reset all on the home screen re-enables every constellation and satellite.")

    private fun dualFrequencyActive(): Boolean =
        getSharedPreferences(DUAL_PREFS, MODE_PRIVATE).contains(DUAL_SOURCE_KEY)

    private fun gpsDualFrequencySummary(selection: DualFrequencyCatalog.Selection): String =
        listOf(
            "GPS Block IIR-A: ${selection.gpsIirAPrns.joinToString().ifEmpty { "none" }}",
            "GPS Block IIR-B: ${selection.gpsIirBPrns.joinToString().ifEmpty { "none" }}",
            "GPS Block IIR-M: ${selection.gpsIirMPrns.joinToString().ifEmpty { "none" }}"
        ).joinToString("\n")

    private fun refreshDualButton() {
        val active = dualFrequencyActive()
        friendlyDualButton.text = if (active) "Undo dual-frequency" else "Apply dual-frequency"
        ui.setPill(friendlyDualPill, if (active) Tone.OK else Tone.INFO, if (active) "Active" else "Off")
    }

    private fun showDualConfirmation(selection: DualFrequencyCatalog.Selection?, previousStatus: String) {
        val undo = selection == null
        var confirmed = false
        val message = if (undo) {
            "Remove only the blocks added by Force Dual-Frequency? Constellation and manual blocks will stay in place. The GNSS receiver will not be reset."
        } else {
            "Use ${selection.fileName}?\n\nBlock GLONASS, QZSS and NavIC.\n" +
                "${gpsDualFrequencySummary(selection)}\n" +
                "BeiDou-2 and BeiDou-3 GEO: ${selection.bdsPrns.joinToString()}\n\n" +
                "Other GNSS blocks will stay in place. The GNSS receiver will not be reset."
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (undo) "Undo Force Dual-Frequency?" else "Apply Force Dual-Frequency?")
            .setMessage(message)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (undo) "Undo" else "Apply") { _, _ ->
                confirmed = true
                if (dualFrequencyActive() != undo) {
                    friendlyDualStatus.text = "GNSS settings changed. Review the current state and try again."
                    refreshDualButton()
                    return@setPositiveButton
                }
                runCatching { writeDualFrequencyBlocklist(selection) }.onSuccess {
                    reloadConfiguration(keepDiagnostics = true, keepManualPending = true)
                    refreshStatus()
                    if (friendlyDirty) friendlyBaseRaw =
                        Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
                    refreshFriendlyPage()
                    refreshDualButton()
                    friendlyDualStatus.text = if (undo)
                        "Force Dual-Frequency undone. Other GNSS blocks remain in place."
                    else "Applied ${selection!!.fileName}\n" +
                        "GLONASS, QZSS, NavIC blocked\n" +
                        "${gpsDualFrequencySummary(selection)}\n" +
                        "BeiDou-2 and BeiDou-3 GEO: ${selection.bdsPrns.joinToString()}"
                }.onFailure {
                    friendlyDualStatus.text = "Could not update dual-frequency setting: ${it.message}"
                    Log.e(TAG, "Dual-frequency blocklist update failed", it)
                }
            }
            .setOnDismissListener {
                if (!confirmed) friendlyDualStatus.text = previousStatus
                friendlyDualButton.isEnabled = true
                setCatalogButtonsEnabled(true)
            }
            .show()
    }

    private fun selectedCatalogName(): String {
        val prefs = getSharedPreferences(CATALOG_PREFS, MODE_PRIVATE)
        val selected = prefs.getString(CATALOG_SELECTED_KEY, null)
            ?: return DualFrequencyCatalog.BUNDLED_NAME
        val available = runCatching {
            java.io.File(ControllerFiles.directory(this), selected).isFile
        }.getOrDefault(false)
        if (available) return selected
        prefs.edit().remove(CATALOG_SELECTED_KEY).apply()
        dualSelection = null
        return DualFrequencyCatalog.BUNDLED_NAME
    }

    @Deprecated("Activity result callback for Android document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != CATALOG_PICK_REQUEST || resultCode != RESULT_OK) return
        val uri = data?.data ?: run {
            setCatalogMessage("No file was selected.")
            return
        }
        val displayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
        if (displayName.isNullOrBlank()) {
            setCatalogMessage("The selected file has no readable name.")
            return
        }
        setCatalogButtonsEnabled(false)
        friendlyDualButton.isEnabled = false
        setCatalogMessage("Copying and checking $displayName…")
        Thread {
            val outcome = runCatching {
                val source = contentResolver.openInputStream(uri)
                    ?: error("Cannot open the selected file.")
                DualFrequencyCatalog.importFile(applicationContext, displayName, source)
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                setCatalogButtonsEnabled(true)
                friendlyDualButton.isEnabled = true
                outcome.onSuccess { selection -> useCatalog(selection, "") }.onFailure {
                    setCatalogMessage("File update failed: ${it.message}")
                    Log.e(TAG, "Satellite file update failed", it)
                }
            }
        }.start()
    }

    private fun writeDualFrequencyBlocklist(selection: DualFrequencyCatalog.Selection?) {
        val prefs = getSharedPreferences(DUAL_PREFS, MODE_PRIVATE)
        val previousOwned = GnssBlocklist.parse(prefs.getString(DUAL_OWNED_KEY, ""))
            ?: error("Saved dual-frequency state is invalid. Reset the GNSS blocklist to clear it.")
        val beforeRaw = Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
        val current = GnssBlocklist.parse(beforeRaw)
            ?: error("Current GNSS blocklist format is invalid. Reset it before applying.")
        val plan = ManagedBlocklist.updateDual(current, previousOwned.toSet(), selection?.blocked ?: emptySet())
        val changed = !GnssBlocklist.sameEntries(current, plan.entries)
        val afterRaw = GnssBlocklist.serialize(plan.entries)
        if (changed) {
            check(Settings.Global.putString(contentResolver, BLOCKLIST_KEY,
                afterRaw)) { "Android rejected the blocklist update." }
            val readBack = GnssBlocklist.parse(Settings.Global.getString(contentResolver, BLOCKLIST_KEY))
            check(readBack != null && GnssBlocklist.sameEntries(readBack, plan.entries)) {
                "The updated GNSS blocklist could not be verified."
            }
        }
        val editor = prefs.edit().putString(DUAL_OWNED_KEY, GnssBlocklist.serialize(plan.dualOwned.toList()))
        if (selection == null) editor.remove(DUAL_SOURCE_KEY)
        else editor.putString(DUAL_SOURCE_KEY, selection.fileName)
        check(editor.commit()) {
            "Blocklist updated, but dual-frequency state could not be saved."
        }
        if (changed) GnssBlocklistChangeLog.append(this,
            if (selection == null) "force_dual_frequency_off" else "force_dual_frequency_on",
            beforeRaw, afterRaw)
    }

    // ---------------------------------------------------------------- constellations

    private fun refreshFriendlyPage(forceSelection: Boolean = false) {
        refreshDeviceStatus()
        val canWrite = hasWritePermission()
        if (!friendlyDirty || forceSelection) {
            val read = runCatching { Settings.Global.getString(contentResolver, BLOCKLIST_KEY) }
            val entries = if (read.isSuccess) GnssBlocklist.parse(read.getOrNull()) else null
            if (entries == null) {
                friendlyLoadedValid = false
                friendlySelectionStatus.text = if (read.isFailure)
                    "Cannot read the GNSS blocklist." else "Blocklist format is invalid. Use Reset to clear it."
                friendlySwitches.values.forEach { it.isEnabled = false }
                friendlyResetButton.isEnabled = canWrite && read.isSuccess
            } else {
                friendlyBaseRaw = read.getOrNull()
                friendlyLoadedValid = true
                friendlyLoading = true
                friendlySwitches.forEach { (id, toggle) ->
                    toggle.isChecked = ConstellationSelection.enabled(entries, id)
                    toggle.isEnabled = !ConstellationSelection.alwaysOn(id)
                }
                friendlyLoading = false
                friendlyDirty = false
                friendlySelectionStatus.text = if (GnssBlocklist.Entry(1, 0) in entries)
                    "GPS is currently blocked. Apply Selection will enable it."
                else "Current constellation settings loaded."
                friendlyResetButton.isEnabled = canWrite
            }
        }
        friendlyApplyButton.isEnabled = canWrite && friendlyLoadedValid
        if (friendlyDirty) friendlyResetButton.isEnabled = canWrite
    }

    private fun applyFriendlySelection() = applyFriendlySelectionLocked()

    private fun applyFriendlySelectionLocked() {
        if (!hasWritePermission() || !friendlyLoadedValid) {
            refreshFriendlyPage()
            friendlySelectionStatus.text = "WRITE_SECURE_SETTINGS is required to apply this selection."
            return
        }
        val latest = runCatching { Settings.Global.getString(contentResolver, BLOCKLIST_KEY) }
            .getOrElse {
                friendlySelectionStatus.text = "Cannot read the current GNSS blocklist: ${it.message}"
                return
            }
        if (latest != friendlyBaseRaw) {
            friendlyDirty = false
            refreshFriendlyPage(forceSelection = true)
            friendlySelectionStatus.text = "GNSS settings changed elsewhere. Review the refreshed switches and apply again."
            return
        }
        val current = GnssBlocklist.parse(latest)
        if (current == null) {
            friendlyLoadedValid = false
            friendlySelectionStatus.text = "Blocklist format is invalid. Use Reset to clear it."
            friendlyApplyButton.isEnabled = false
            return
        }
        val selected = (3..7).associateWith { friendlySwitches.getValue(it).isChecked }
        val proposed = ConstellationSelection.apply(current, selected)
        if (GnssBlocklist.sameEntries(current, proposed)) {
            friendlyDirty = false
            friendlySelectionStatus.text = "This selection is already active."
            return
        }
        val verified = runCatching {
            val wrote = Settings.Global.putString(contentResolver, BLOCKLIST_KEY,
                GnssBlocklist.serialize(proposed))
            val readBack = GnssBlocklist.parse(Settings.Global.getString(contentResolver, BLOCKLIST_KEY))
            wrote && readBack != null && GnssBlocklist.sameEntries(readBack, proposed)
        }.onFailure { Log.e(TAG, "Friendly constellation apply failed", it) }.getOrDefault(false)
        if (verified) {
            val logError = logVerifiedBlocklistWrite("constellation_selection", latest,
                GnssBlocklist.serialize(proposed))
            friendlyDirty = false
            reloadConfiguration(keepDiagnostics = true, keepManualPending = true)
            refreshStatus()
            refreshFriendlyPage(forceSelection = true)
            friendlySelectionStatus.text = "Constellation selection applied. GPS and SBAS remain enabled." +
                (logError?.let { " Change log could not be saved: $it" } ?: "")
        } else {
            friendlySelectionStatus.text = "Could not verify the new GNSS settings. Refresh and try again."
        }
    }

    private fun confirmFriendlyReset() {
        if (!hasWritePermission()) {
            friendlySelectionStatus.text = "WRITE_SECURE_SETTINGS is required to reset the blocklist."
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Reset GNSS blocklist?")
            .setMessage("This enables every constellation and clears all satellite-specific blocks. The GNSS receiver will not be reset.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ -> resetFriendlyBlocklist() }
            .show()
    }

    private fun resetFriendlyBlocklist() {
        var beforeRaw: String? = null
        var logError: String? = null
        val verified = runCatching {
            beforeRaw = Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
            val wrote = Settings.Global.putString(contentResolver, BLOCKLIST_KEY, "")
            val readBack = Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
            val valid = wrote && readBack.isNullOrBlank() && GnssBlocklist.parse(readBack)?.isEmpty() == true
            if (valid) logError = logVerifiedBlocklistWrite("reset", beforeRaw, "")
            valid
        }.onFailure { Log.e(TAG, "GNSS blocklist reset failed", it) }.getOrDefault(false)
        if (verified) {
            friendlyDirty = false
            val dualCleared = getSharedPreferences(DUAL_PREFS, MODE_PRIVATE).edit()
                .remove(DUAL_OWNED_KEY).remove(DUAL_SOURCE_KEY).commit()
            reloadConfiguration(keepDiagnostics = true)
            refreshStatus()
            refreshFriendlyPage(forceSelection = true)
            friendlySelectionStatus.text = if (dualCleared)
                "GNSS blocklist reset. All constellations and satellites are enabled."
            else "GNSS blocklist reset, but dual-frequency state could not be cleared."
            if (logError != null) friendlySelectionStatus.append(" Change log could not be saved: $logError")
            if (dualCleared) friendlyDualStatus.text = "No dual-frequency selection applied."
            if (dualCleared) refreshDualButton()
        } else {
            friendlySelectionStatus.text = "Could not verify the reset. Refresh status before trying again."
        }
    }

    private fun logVerifiedBlocklistWrite(source: String, before: String?, after: String?): String? =
        runCatching { GnssBlocklistChangeLog.append(this, source, before, after) }
            .also { refreshChangeHistory() }
            .exceptionOrNull()?.let {
                Log.e(TAG, "GNSS blocklist changed but history could not be saved", it)
                it.message ?: it.javaClass.simpleName
            }

    private fun hasWritePermission(): Boolean =
        checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    // ---------------------------------------------------------------- satellites

    private fun reloadConfiguration(keepDiagnostics: Boolean = false, keepManualPending: Boolean = false) {
        val read = runCatching { Settings.Global.getString(contentResolver, BLOCKLIST_KEY) }
            .onFailure { Log.w(TAG, "Cannot read $BLOCKLIST_KEY", it) }
        val raw = read.getOrNull()
        loadedEntries = if (read.isSuccess) GnssBlocklist.parse(raw) else null
        if (::satelliteGrid.isInitialized) {
            manualBaseValue = raw
            if (!keepManualPending) manualPending.clear()
            updateManualView()
        }
        if (!keepDiagnostics) {
            diagnostics.text = if (read.isFailure)
                "Android denied access to the GNSS blocklist setting. Satellite controls are unavailable on this device."
            else if (loadedEntries == null)
                "Invalid stored blocklist. Use Reset all on the home screen to clear it."
            else "Blocklist loaded at ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}. No settings changed."
        }
    }

    private fun displayValue(value: String?): String = when {
        value == null -> "(not set; no constellations blocked)"
        value.isEmpty() -> "(empty; no constellations blocked)"
        else -> value
    }

    private fun selectedManualConstellation(): Int = manualConstellation

    private fun updateManualView() {
        val entries = if (loadedEntries == null) null else GnssBlocklist.parse(manualBaseValue)
        val selected = selectedManualConstellation()
        val disabled = entries?.contains(GnssBlocklist.Entry(selected, 0)) == true
        manualTabs.forEach { (id, tab) ->
            val active = id == selected
            tab.isSelected = active
            tab.background = if (active)
                ui.rounded(R.color.gc_primary_container, 10, R.color.gc_switch_locked) else null
            (tab.getChildAt(1) as TextView).setTextColor(
                ui.color(if (active) R.color.gc_on_primary_container else R.color.gc_text_muted))
        }

        val message = when {
            entries == null -> "The GNSS blocklist is unavailable, so satellites can't be edited."
            disabled -> "${CONSTELLATIONS[selected]} is disabled on the home screen. " +
                "Enable it there to manage single satellites."
            else -> null
        }
        satelliteMessage.text = message.orEmpty()
        satelliteMessage.visibility = if (message == null) View.GONE else View.VISIBLE
        satelliteGrid.removeAllViews()
        satelliteGrid.visibility = if (message == null) View.VISIBLE else View.GONE
        if (message == null && entries != null) fillSatelliteGrid(selected, entries)

        val proposedEntries = entries?.let { GnssBlocklist.applyManual(it, manualPending) }
        val count = manualPending.size
        ui.setPill(manualPendingPill, Tone.WARN, "$count pending")
        manualPendingPill.visibility = if (count > 0) View.VISIBLE else View.INVISIBLE
        manualPendingStatus.text = when {
            entries == null -> ""
            manualPending.isEmpty() -> "Tap a satellite to stage a block or unblock."
            proposedEntries == null -> "A staged satellite belongs to a disabled constellation. Cancel to clear it."
            else -> "Staged: ${manualPending.entries.joinToString { (entry, block) ->
                "${if (block) "block" else "unblock"} ${CONSTELLATIONS[entry.constellation]} ${entry.svid}" }}"
        }
        manualApplyButton.isEnabled = proposedEntries != null && manualPending.isNotEmpty() && hasWritePermission()
    }

    /** One cell per SVID that Android accepts for the constellation (GnssBlocklist.validSatellite). */
    private fun fillSatelliteGrid(constellation: Int, entries: List<GnssBlocklist.Entry>) {
        var previous: Int? = null
        (1..255).filter { GnssBlocklist.validSatellite(constellation, it) }.forEach { svid ->
            val last = previous
            if (last != null && svid != last + 1) {
                satelliteGrid.addView(ui.divider(), GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(0, 8, 1f)).apply {
                    width = 0
                    height = ui.dp(1)
                    setMargins(ui.dp(2), ui.dp(6), ui.dp(2), ui.dp(6))
                })
            }
            previous = svid
            val entry = GnssBlocklist.Entry(constellation, svid)
            val base = entry in entries
            val pending = manualPending[entry]
            val blocked = pending ?: base
            val cell = ui.text(svid.toString(), TextSizes.LABEL,
                if (blocked) R.color.gc_blocked_fg else R.color.gc_cell_fg).apply {
                gravity = Gravity.CENTER
                typeface = Typeface.MONOSPACE
                foreground = ui.ripple()
                background = ui.rounded(if (blocked) R.color.gc_blocked_bg else R.color.gc_cell_bg, 8,
                    if (pending != null) R.color.gc_pending else null, 1.5f, dashed = true)
                if (blocked) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                contentDescription = "${CONSTELLATIONS[constellation]} $svid, " +
                    (if (blocked) "blocked" else "enabled") + (if (pending != null) ", pending" else "")
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val target = !blocked
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (target == base) manualPending.remove(entry) else manualPending[entry] = target
                    updateManualView()
                }
            }
            satelliteGrid.addView(cell, GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0
                height = ui.dp(40)
                setMargins(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2))
            })
        }
    }

    private fun requestManualApply() {
        val latest = Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
        if (latest != manualBaseValue) {
            reloadConfiguration(keepDiagnostics = true, keepManualPending = true)
            diagnostics.text = "Blocklist changed externally. The proposal was refreshed; review it and press Apply again."
            return
        }
        val current = GnssBlocklist.parse(latest)
        if (current == null || manualPending.isEmpty()) {
            diagnostics.text = "No valid manual satellite changes are staged."
            return
        }
        if (!hasWritePermission()) {
            diagnostics.text = "WRITE_SECURE_SETTINGS is required to apply manual changes."
            refreshStatus()
            return
        }
        val proposedEntries = GnssBlocklist.applyManual(current, manualPending)
        if (proposedEntries == null) {
            diagnostics.text = "A selected constellation is disabled. No settings written."
            updateManualView()
            return
        }
        if (GnssBlocklist.sameEntries(current, proposedEntries)) {
            diagnostics.text = "No changes necessary. Android settings were not written."
            return
        }
        val proposed = GnssBlocklist.serialize(proposedEntries)
        val blocks = manualPending.filterValues { it }.keys
        val unblocks = manualPending.filterValues { !it }.keys
        val disabled = current.filter { it.svid == 0 }.mapNotNull { CONSTELLATIONS[it.constellation] }
        fun names(entries: Collection<GnssBlocklist.Entry>) =
            if (entries.isEmpty()) "None" else entries.joinToString { "${CONSTELLATIONS[it.constellation]} ${it.svid}" }
        val gpsWarning = if (blocks.none { it.constellation == 1 }) "" else {
            val gpsSvids = (1..32).filter { GnssBlocklist.validSatellite(1, it) }
            val gpsBlocked = gpsSvids.count { GnssBlocklist.Entry(1, it) in proposedEntries }
            if (gpsBlocked == gpsSvids.size)
                "Warning: all GPS satellites will be blocked. Positioning and emergency location may stop working.\n\n"
            else "Warning: $gpsBlocked GPS satellite(s) will be blocked. Positioning may degrade; " +
                "Reset all restores them.\n\n"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirm Manual Satellite Changes")
            .setMessage(gpsWarning + "Block: ${names(blocks)}\nUnblock: ${names(unblocks)}\n\n" +
                "Constellations remaining disabled: ${if (disabled.isEmpty()) "None" else disabled.joinToString()}\n\n" +
                "Current complete blocklist:\n${displayValue(latest)}\n\n" +
                "Proposed complete blocklist:\n${displayValue(proposed)}\n\nApply these manual changes?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Confirm") { _, _ -> applyManualConfirmed(latest, proposed, current, proposedEntries) }
            .show()
    }

    private fun applyManualConfirmed(
        expectedRaw: String?, proposed: String,
        previousEntries: List<GnssBlocklist.Entry>, proposedEntries: List<GnssBlocklist.Entry>
    ) = applyManualConfirmedLocked(expectedRaw, proposed, previousEntries, proposedEntries)

    private fun applyManualConfirmedLocked(
        expectedRaw: String?, proposed: String,
        previousEntries: List<GnssBlocklist.Entry>, proposedEntries: List<GnssBlocklist.Entry>
    ) {
        val now = timestamp()
        try {
            val latest = Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
            if (latest != expectedRaw) {
                Log.w(TAG, "timestamp=$now manualConfirmed=true stale previous=$expectedRaw latest=$latest")
                reloadConfiguration(keepDiagnostics = true, keepManualPending = true)
                diagnostics.text = "Blocklist changed externally. Review the refreshed proposal before applying. No write made."
                return
            }
            if (!hasWritePermission()) {
                diagnostics.text = "WRITE_SECURE_SETTINGS is no longer granted. No write made."
                refreshStatus()
                return
            }
            Log.i(TAG, "timestamp=$now manualConfirmed=true previous=$latest proposed=$proposed")
            val success = Settings.Global.putString(contentResolver, BLOCKLIST_KEY, proposed)
            val readBack = Settings.Global.getString(contentResolver, BLOCKLIST_KEY)
            val readEntries = GnssBlocklist.parse(readBack)
            val disabledPreserved = previousEntries.filter { it.svid == 0 }.all { readEntries?.contains(it) == true }
            val verified = success && readBack == proposed && disabledPreserved &&
                readEntries != null && GnssBlocklist.sameEntries(readEntries, proposedEntries)
            Log.i(TAG, "timestamp=$now manualWriteResult=$success readBack=$readBack disabledPreserved=$disabledPreserved verified=$verified")
            val logError = if (verified) logVerifiedBlocklistWrite("manual_satellite", latest, readBack)
                else null
            diagnostics.text = if (verified)
                "Satellite changes stored and verified at $now. Hardware behavior is not confirmed."
            else "Write or readback verification failed at $now. Stored value: ${displayValue(readBack)}"
            if (logError != null) diagnostics.append("\nChange log could not be saved: $logError")
            if (verified) reloadConfiguration(keepDiagnostics = true, keepManualPending = false)
        } catch (e: SecurityException) {
            Log.e(TAG, "timestamp=$now manualConfirmed=true permission denied", e)
            diagnostics.text = "Permission denied at $now. No verified manual change."
            refreshStatus()
        } catch (e: RuntimeException) {
            Log.e(TAG, "timestamp=$now manualConfirmed=true settings error", e)
            diagnostics.text = "Settings error at $now: ${e.message ?: e.javaClass.simpleName}. No verified manual change."
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())
}
