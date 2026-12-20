package com.tungsten.fcl.ruzgar

import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.core.view.updatePadding
import com.tungsten.fcl.R
import com.tungsten.fcl.setting.Profiles

/**
 * RuzgarMC Android ana ekraninin bildirim, haber listesi ve arama
 * pencereleri. Gorsel dil RuzgarUi ile ayni: koyu mor kartlar, neon
 * vurgular, yuvarlak koseler.
 */

internal fun RuzgarHomeActivity.showNotificationsDialog() {
    val dialog = newOverlayDialog(cancelable = true)
    val card = makeDialogCard()

    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val iconBox = FrameLayout(this).apply {
        background = RuzgarUi.rounded(RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x26), dpf(11f))
    }
    iconBox.addView(
        RuzgarUi.icon(this, R.drawable.ic_ruzgar_bell_24, RuzgarUi.NEON_CYAN),
        FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
    )
    header.addView(iconBox, LinearLayout.LayoutParams(dp(36), dp(36)))
    header.addView(
        RuzgarUi.text(this, "Bildirimler", 19f, RuzgarUi.TEXT_PRIMARY, true),
        LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) }
    )
    card.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val version = RuzgarUpdateManager.currentVersion(this)
    val update = pendingUpdate

    if (update != null) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = RuzgarUi.gradient(
                intArrayOf(Color.parseColor("#3A235E"), Color.parseColor("#241541")),
                dpf(16f),
                dp(1),
                Color.parseColor("#66A855F7")
            )
        }
        card.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(14)
        })
        box.addView(
            RuzgarUi.chipView(
                this,
                "YENİ SÜRÜM",
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x26),
                RuzgarUi.NEON_CYAN,
                9.5f
            ),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        )
        box.addView(
            RuzgarUi.text(this, "RuzgarMC v${update.versionName} hazır!", 15f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        )
        box.addView(
            RuzgarUi.text(
                this,
                update.notes.ifBlank { "Yeni sürümü indirip hemen kullanmaya başlayabilirsin." },
                12f,
                RuzgarUi.TEXT_MUTED
            ).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(dpf(1.5f), 1f)
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val details = RuzgarUi.pillButton(this, "Ayrıntılar", false).apply {
            setOnClickListener {
                dialog.dismiss()
                RuzgarUpdateManager.showUpdateDialog(this@showNotificationsDialog, update)
            }
        }
        row.addView(details, LinearLayout.LayoutParams(WRAP_CONTENT, dp(38)).apply {
            marginEnd = dp(8)
        })
        val install = RuzgarUi.pillButton(this, "İndir ve Kur", true).apply {
            setOnClickListener {
                dialog.dismiss()
                RuzgarUpdateManager.downloadAndInstall(this@showNotificationsDialog, update)
            }
        }
        row.addView(install, LinearLayout.LayoutParams(WRAP_CONTENT, dp(38)))
        box.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    } else {
        val okRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(RuzgarUi.NEON_GREEN, 0x1F),
                dpf(16f),
                dp(1),
                RuzgarUi.withAlpha(RuzgarUi.NEON_GREEN, 0x40)
            )
        }
        okRow.addView(
            View(this).apply { background = RuzgarUi.oval(RuzgarUi.NEON_GREEN) },
            LinearLayout.LayoutParams(dp(9), dp(9))
        )
        okRow.addView(
            RuzgarUi.text(this, "RuzgarMC v$version güncel görünüyor.", 12.5f, RuzgarUi.TEXT_SOFT),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) }
        )
        card.addView(okRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(14)
        })
    }

    card.addView(
        RuzgarUi.text(this, "Son haberler", 12f, RuzgarUi.TEXT_MUTED, true),
        LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(16) }
    )
    val newsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    card.addView(newsList, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        topMargin = dp(8)
    })
    val latest = releases.take(if (update != null) 2 else 3)
    if (latest.isEmpty()) {
        newsList.addView(
            RuzgarUi.text(
                this,
                "Haberler yükleniyor… İnternet bağlantını kontrol edebilirsin.",
                12f,
                RuzgarUi.TEXT_MUTED
            )
        )
    } else {
        latest.forEachIndexed { index, rel ->
            newsList.addView(
                buildMiniNewsRow(
                    rel.title,
                    listOf(rel.dateText, "v${rel.versionName}")
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                ) {
                    dialog.dismiss()
                    RuzgarUpdateManager.openUrl(this, rel.htmlUrl)
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = if (index == 0) 0 else dp(8)
                }
            )
        }
    }

    val buttons = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(0, dp(16), 0, 0)
    }
    val close = RuzgarUi.pillButton(this, "Kapat", false).apply {
        setOnClickListener { dialog.dismiss() }
    }
    buttons.addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
        marginEnd = dp(8)
    })
    val check = RuzgarUi.pillButton(this, "Kontrol Et", true).apply {
        setOnClickListener {
            dialog.dismiss()
            RuzgarUpdateManager.checkAndPrompt(this@showNotificationsDialog, true)
        }
    }
    buttons.addView(check, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
    card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    showCardDialog(dialog, card, cancelable = true)
}

internal fun RuzgarHomeActivity.showReleasesListDialog() {
    val dialog = newOverlayDialog(cancelable = true)
    val card = makeDialogCard()
    card.addView(
        RuzgarUi.text(this, "Haberler ve Sürümler", 19f, RuzgarUi.TEXT_PRIMARY, true)
    )
    card.addView(
        RuzgarUi.text(
            this,
            "RuzgarMC duyuruları, sürüm notları ve indirme sayfaları",
            12f,
            RuzgarUi.TEXT_MUTED
        ),
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
    )
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    card.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        topMargin = dp(14)
    })
    if (releases.isEmpty()) {
        list.addView(
            RuzgarUi.text(
                this,
                "Sürümler yükleniyor… İnternet bağlantını kontrol edip tekrar dene.",
                12.5f,
                RuzgarUi.TEXT_MUTED
            ).apply { setLineSpacing(dpf(2f), 1f) }
        )
    } else {
        releases.take(6).forEachIndexed { index, rel ->
            list.addView(
                buildMiniNewsRow(
                    rel.title,
                    listOf(rel.dateText, "v${rel.versionName}")
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                ) {
                    dialog.dismiss()
                    RuzgarUpdateManager.openUrl(this, rel.htmlUrl)
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = if (index == 0) 0 else dp(8)
                }
            )
        }
    }
    val buttons = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(0, dp(16), 0, 0)
    }
    val github = RuzgarUi.pillButton(this, "GitHub'da Aç", false).apply {
        setOnClickListener { RuzgarUpdateManager.openReleases(this@showReleasesListDialog) }
    }
    buttons.addView(github, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
        marginEnd = dp(8)
    })
    val close = RuzgarUi.pillButton(this, "Kapat", true).apply {
        setOnClickListener { dialog.dismiss() }
    }
    buttons.addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
    card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    showCardDialog(dialog, card, cancelable = true)
}

internal fun RuzgarHomeActivity.buildMiniNewsRow(
    title: String,
    caption: String,
    onClick: () -> Unit
): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = RuzgarUi.ripple(
            RuzgarUi.rounded(Color.parseColor("#14FFFFFF"), dpf(14f)),
            Color.parseColor("#33FFFFFF")
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    col.addView(
        RuzgarUi.text(this, title, 13f, RuzgarUi.TEXT_PRIMARY, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    )
    col.addView(
        RuzgarUi.text(this, caption, 11f, RuzgarUi.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) }
    )
    row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    row.addView(
        RuzgarUi.icon(this, R.drawable.ic_baseline_arrow_right_24, RuzgarUi.TEXT_FAINT),
        LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(6) }
    )
    return row
}

internal fun RuzgarHomeActivity.showSearchDialog() {
    val dialog = newOverlayDialog(cancelable = true)
    dialog.window?.setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    )
    val card = makeDialogCard()
    card.addView(RuzgarUi.text(this, "Ara", 19f, RuzgarUi.TEXT_PRIMARY, true))
    card.addView(
        RuzgarUi.text(this, "Sürüm, sayfa veya haber ara", 12f, RuzgarUi.TEXT_MUTED),
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
    )

    val input = EditText(this).apply {
        hint = "Aramaya başla…"
        setHintTextColor(RuzgarUi.TEXT_FAINT)
        setTextColor(RuzgarUi.TEXT_PRIMARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        includeFontPadding = false
        background = RuzgarUi.rounded(
            Color.parseColor("#1AFFFFFF"),
            dpf(14f),
            dp(1),
            Color.parseColor("#40A855F7")
        )
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    card.addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        topMargin = dp(14)
    })

    val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val scroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(results, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    val maxHeight = (resources.displayMetrics.heightPixels * 0.26f).toInt().coerceAtLeast(dp(140))
    card.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, maxHeight).apply {
        topMargin = dp(10)
    })

    val installedVersions = installedVersionIds()
    val allPages = searchPages()

    fun rebuild(query: String) {
        results.removeAllViews()
        val q = query.trim()
        var shown = 0
        fun section(title: String) {
            results.addView(
                RuzgarUi.text(this, title, 10.5f, RuzgarUi.TEXT_FAINT, true).apply {
                    letterSpacing = 0.1f
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = if (shown == 0) dp(2) else dp(12)
                    bottomMargin = dp(2)
                }
            )
        }
        fun row(entry: SearchEntry) {
            results.addView(
                buildResultRow(entry.title, entry.caption, entry.iconRes, entry.accent) {
                    dialog.dismiss()
                    entry.action()
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
            )
            shown++
        }

        val matchedPages = allPages.filter {
            q.isEmpty() || it.title.contains(q, true) || it.caption.contains(q, true)
        }
        if (matchedPages.isNotEmpty()) {
            section("SAYFALAR")
            matchedPages.forEach { page ->
                row(SearchEntry(page.title, page.caption, page.iconRes, page.accent) {
                    openPage(page.page)
                })
            }
        }

        val matchedVersions = installedVersions.filter { q.isEmpty() || it.contains(q, true) }
        if (matchedVersions.isNotEmpty()) {
            section("KURULU SÜRÜMLER")
            matchedVersions.take(8).forEach { versionId ->
                row(
                    SearchEntry(
                        versionId,
                        "Seç ve Oyna ile başlat",
                        R.drawable.ic_ruzgar_layers_24,
                        RuzgarUi.NEON_GREEN
                    ) { selectVersion(versionId) }
                )
            }
        }

        val matchedNews = releases.filter {
            q.isEmpty() || it.title.contains(q, true) || it.notes.contains(q, true)
        }.take(4)
        if (matchedNews.isNotEmpty()) {
            section("HABERLER")
            matchedNews.forEach { rel ->
                row(
                    SearchEntry(
                        rel.title,
                        rel.dateText.ifBlank { "RuzgarMC v${rel.versionName}" },
                        R.drawable.ic_ruzgar_megaphone_24,
                        RuzgarUi.NEON_PURPLE
                    ) { RuzgarUpdateManager.openUrl(this, rel.htmlUrl) }
                )
            }
        }

        if (shown == 0) {
            results.addView(
                RuzgarUi.text(
                    this,
                    "Sonuç bulunamadı. Farklı bir kelime dene.",
                    12.5f,
                    RuzgarUi.TEXT_MUTED
                ),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = dp(14)
                }
            )
        }
    }

    input.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) {
            rebuild(s?.toString() ?: "")
        }
    })
    rebuild("")

    val closeRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(0, dp(10), 0, 0)
    }
    val close = RuzgarUi.pillButton(this, "Kapat", false).apply {
        setOnClickListener { dialog.dismiss() }
    }
    closeRow.addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
    card.addView(closeRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    showCardDialog(dialog, card, cancelable = true, alignTop = true)
    input.requestFocus()
}

internal fun RuzgarHomeActivity.buildResultRow(
    title: String,
    caption: String,
    iconRes: Int,
    accent: Int,
    onClick: () -> Unit
): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(9), dp(10), dp(9))
        background = RuzgarUi.ripple(
            RuzgarUi.rounded(Color.parseColor("#14FFFFFF"), dpf(14f)),
            Color.parseColor("#33FFFFFF")
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }
    val iconBox = FrameLayout(this).apply {
        background = RuzgarUi.rounded(RuzgarUi.withAlpha(accent, 0x26), dpf(10f))
    }
    iconBox.addView(
        RuzgarUi.icon(this, iconRes, accent),
        FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
    )
    row.addView(iconBox, LinearLayout.LayoutParams(dp(34), dp(34)))
    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), 0, 0, 0)
    }
    col.addView(
        RuzgarUi.text(this, title, 13.5f, RuzgarUi.TEXT_PRIMARY, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    )
    col.addView(
        RuzgarUi.text(this, caption, 11f, RuzgarUi.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) }
    )
    row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    row.addView(
        RuzgarUi.icon(this, R.drawable.ic_baseline_arrow_right_24, RuzgarUi.TEXT_FAINT),
        LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(6) }
    )
    return row
}

internal fun RuzgarHomeActivity.installedVersionIds(): List<String> = runCatching {
    val repo = Profiles.getSelectedProfile().repository
    if (!repo.isLoaded) emptyList()
    else repo.versions.map { it.id }.distinct().sortedByDescending { it }
}.getOrDefault(emptyList())

internal fun RuzgarHomeActivity.searchPages(): List<PageEntry> = listOf(
    PageEntry(
        "Sürümler",
        "Kurulu sürümleri gör ve yönet",
        RuzgarHomeActivity.PAGE_VERSIONS,
        R.drawable.ic_ruzgar_layers_24,
        RuzgarUi.NEON_CYAN
    ),
    PageEntry(
        "Modlar",
        "Mod, mod paketi, kaynak paketi ve shader indir",
        RuzgarHomeActivity.PAGE_MODS,
        R.drawable.ic_outline_extension_24,
        Color.parseColor("#C084FC")
    ),
    PageEntry(
        "Skinler",
        "Karakter skinini değiştir",
        RuzgarHomeActivity.PAGE_SKIN,
        R.drawable.ic_baseline_hanger_24,
        RuzgarUi.NEON_PINK
    ),
    PageEntry(
        "Ayarlar",
        "Başlatıcı ve oyun ayarlarını düzenle",
        RuzgarHomeActivity.PAGE_SETTINGS,
        R.drawable.ic_baseline_settings_24,
        RuzgarUi.NEON_GREEN
    ),
    PageEntry(
        "Hesap",
        "Hesapları yönet",
        RuzgarHomeActivity.PAGE_ACCOUNT,
        R.drawable.ic_baseline_account_circle_24,
        RuzgarUi.NEON_BLUE
    ),
    PageEntry(
        "Dosyalar",
        "Oyun dosyalarına göz at",
        RuzgarHomeActivity.PAGE_FILES,
        R.drawable.ic_baseline_folder_24,
        RuzgarUi.NEON_AMBER
    ),
    PageEntry(
        "Sunucular",
        "Kayıtlı sunucular, canlı durum ve sunucuya katıl",
        RuzgarHomeActivity.PAGE_SERVERS,
        R.drawable.ic_baseline_server_24,
        RuzgarUi.NEON_CYAN
    ),
    PageEntry(
        "Oyna",
        "Seçili sürümü başlat",
        RuzgarHomeActivity.PAGE_LAUNCH,
        R.drawable.ic_start,
        Color.parseColor("#C084FC")
    )
)

internal fun RuzgarHomeActivity.selectVersion(versionId: String) {
    val ok = runCatching {
        val profile = Profiles.getSelectedProfile()
        if (profile.repository.hasVersion(versionId)) {
            profile.selectedVersion = versionId
            true
        } else {
            false
        }
    }.getOrDefault(false)
    if (ok) {
        Toast.makeText(this, "Sürüm seçildi: $versionId", Toast.LENGTH_SHORT).show()
        refreshHero()
    } else {
        Toast.makeText(this, "Sürüm seçilemedi", Toast.LENGTH_SHORT).show()
    }
}
