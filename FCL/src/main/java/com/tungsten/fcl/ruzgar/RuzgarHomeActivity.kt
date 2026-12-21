package com.tungsten.fcl.ruzgar

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.tungsten.fcl.R
import com.tungsten.fcl.activity.MainActivity
import com.tungsten.fcl.setting.Profiles
import com.tungsten.fclcore.download.LibraryAnalyzer
import com.tungsten.fcllibrary.component.FCLActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal const val MATCH_PARENT = -1
internal const val WRAP_CONTENT = -2

internal data class HeroInfo(
    val title: String,
    val subtitle: String,
    val chips: List<String>
)

internal data class TileSpec(
    val label: String,
    val iconRes: Int,
    val accent: Int,
    val page: String
)

internal data class PageEntry(
    val title: String,
    val caption: String,
    val page: String,
    val iconRes: Int,
    val accent: Int
)

internal data class SearchEntry(
    val title: String,
    val caption: String,
    val iconRes: Int,
    val accent: Int,
    val action: () -> Unit
)

internal data class NewsItem(
    val title: String,
    val desc: String,
    val dateText: String,
    val imageRes: Int,
    val accent: Int,
    val release: RuzgarRelease? = null
)

/**
 * RuzgarMC Android ana ekrani (portrait).
 *
 * PC arayuzundeki mor / neon gorunumu mobil ana ekrana tasir:
 * baslik + arama / bildirim / ayarlar, Onerilen hero karti, 3x2 hizli
 * erisim karolar ve Haberler bolumu. Karolar FCL'nin mevcut sayfalarini
 * (surumler, indirme, hesap/skin, ayarlar, dosyalar) MainActivity uzerinden acar.
 */
class RuzgarHomeActivity : FCLActivity() {

    companion object {
        const val EXTRA_OPEN_PAGE = "ruzgar_open_page"
        const val PAGE_VERSIONS = "versions"
        const val PAGE_MODS = "mods"
        const val PAGE_SKIN = "skin"
        const val PAGE_SETTINGS = "settings"
        const val PAGE_ACCOUNT = "account"
        const val PAGE_FILES = "files"
        const val PAGE_LAUNCH = "launch"
        const val PAGE_MANAGE = "manage"
        const val PAGE_SERVERS = "servers"

        private const val PREFS = "ruzgar_home"
        private const val KEY_DISMISSED_UPDATE = "dismissed_update"
    }

    private lateinit var scrollView: ScrollView
    internal lateinit var content: LinearLayout
    private lateinit var bannerContainer: FrameLayout
    private lateinit var heroCard: FrameLayout
    private lateinit var heroTitle: TextView
    private lateinit var heroSubtitle: TextView
    private lateinit var heroChipsRow: LinearLayout
    private lateinit var playButton: FrameLayout
    internal lateinit var newsContainer: LinearLayout
    private lateinit var bottomNav: LinearLayout
    private var bellDot: View? = null

    internal var releases: List<RuzgarRelease> = emptyList()
    internal var pendingUpdate: RuzgarUpdateInfo? = null

    private var pendingModpackPath: String? = null
    private var lastOpenAt = 0L
    private var contentTopBase = 0
    private var navBottomBase = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingModpackPath = intent?.getStringExtra("modpack_cache_path")
        buildUi()
        renderNews()
        renderBanner()
        updateBellDot()
        if (!pendingModpackPath.isNullOrBlank()) {
            content.post { openMain(PAGE_MODS) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) {
            refreshHeroAsync()
            loadReleases(false)
        }
    }

    // ---------------------------------------------------------------------
    // Genel gorunum
    // ---------------------------------------------------------------------

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            background = RuzgarUi.gradient(
                intArrayOf(RuzgarUi.BG_TOP, RuzgarUi.BG_MID, RuzgarUi.BG_BOTTOM),
                0f,
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
            )
        }

        // Dekoratif isik lekeleri
        root.addView(
            glowView(RuzgarUi.withAlpha(RuzgarUi.NEON_PURPLE, 0x3A), dp(320)),
            FrameLayout.LayoutParams(dp(320), dp(320), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(-130)
                marginEnd = dp(-110)
            }
        )
        root.addView(
            glowView(RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x22), dp(260)),
            FrameLayout.LayoutParams(dp(260), dp(260), Gravity.BOTTOM or Gravity.START).apply {
                bottomMargin = dp(40)
                marginStart = dp(-120)
            }
        )

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        scrollView = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        column.addView(scrollView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(24))
        }
        scrollView.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        content.addView(buildHeader(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        bannerContainer = FrameLayout(this)
        content.addView(bannerContainer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        buildHero()
        content.addView(heroCard, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(16)
        })

        content.addView(buildQuickGrid(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(16)
        })

        content.addView(buildNewsHeader(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(22)
        })

        newsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(newsContainer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        content.addView(buildFooter(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(18)
        })

        bottomNav = buildBottomNav()
        column.addView(bottomNav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        setContentView(root)
        installInsets(root)
    }

    private fun installInsets(root: View) {
        contentTopBase = dp(14)
        navBottomBase = dp(8)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val top = maxOf(cutout.top, bars.top)
            val bottom = maxOf(cutout.bottom, bars.bottom)
            content.updatePadding(top = contentTopBase + top)
            bottomNav.updatePadding(bottom = navBottomBase + bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    // ---------------------------------------------------------------------
    // Baslik (header)
    // ---------------------------------------------------------------------

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logo = TextView(this).apply {
            text = "R"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            includeFontPadding = false
            gravity = Gravity.CENTER
            background = RuzgarUi.gradient(
                intArrayOf(
                    Color.parseColor("#D8B4FE"),
                    Color.parseColor("#9333EA"),
                    Color.parseColor("#5B21B6")
                ),
                dpf(14f),
                dp(1),
                Color.parseColor("#66FFFFFF")
            )
            elevation = dpf(8f)
        }
        row.addView(logo, LinearLayout.LayoutParams(dp(46), dp(46)))

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(6), 0)
        }
        titleCol.addView(RuzgarUi.text(this, "RuzgarMC", 21f, RuzgarUi.TEXT_PRIMARY, true))
        titleCol.addView(
            RuzgarUi.text(this, "Minecraft'ın en iyi hali!", 11.5f, RuzgarUi.TEXT_MUTED),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) }
        )
        row.addView(titleCol, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        val searchBtn = RuzgarUi.iconButton(
            this,
            R.drawable.ic_baseline_search_24,
            23,
            RuzgarUi.TEXT_SOFT
        ) { showSearchDialog() }
        row.addView(searchBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        val bell = RuzgarUi.iconButton(
            this,
            R.drawable.ic_ruzgar_bell_24,
            23,
            RuzgarUi.TEXT_SOFT
        ) { showNotificationsDialog() }
        bellDot = View(this).apply {
            background = RuzgarUi.oval(RuzgarUi.NEON_RED)
            visibility = View.GONE
        }
        bell.addView(
            bellDot,
            FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(7)
                marginEnd = dp(7)
            }
        )
        row.addView(bell, LinearLayout.LayoutParams(dp(40), dp(40)))

        val gearBtn = RuzgarUi.iconButton(
            this,
            R.drawable.ic_baseline_settings_24,
            23,
            RuzgarUi.TEXT_SOFT
        ) { openPage(PAGE_SETTINGS) }
        row.addView(gearBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        return row
    }

    // ---------------------------------------------------------------------
    // Onerilen (hero) karti
    // ---------------------------------------------------------------------

    private fun buildHero() {
        heroCard = FrameLayout(this).apply {
            background = RuzgarUi.gradient(
                intArrayOf(
                    Color.parseColor("#4A1D96"),
                    Color.parseColor("#6D28D9"),
                    Color.parseColor("#3B1D7A")
                ),
                dpf(26f),
                dp(1),
                Color.parseColor("#5CC4B5FD")
            )
            clipToOutline = true
            elevation = dpf(10f)
        }

        heroCard.addView(
            View(this).apply { background = RuzgarUi.oval(Color.parseColor("#14FFFFFF")) },
            FrameLayout.LayoutParams(dp(170), dp(170), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(-58)
                marginEnd = dp(-44)
            }
        )
        heroCard.addView(
            View(this).apply {
                background = RuzgarUi.rounded(
                    Color.TRANSPARENT,
                    dpf(43f),
                    dp(2),
                    Color.parseColor("#5522D3EE")
                )
            },
            FrameLayout.LayoutParams(dp(86), dp(86), Gravity.BOTTOM or Gravity.END).apply {
                bottomMargin = dp(46)
                marginEnd = dp(-22)
            }
        )
        heroCard.addView(
            glowView(RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x38), dp(150)),
            FrameLayout.LayoutParams(dp(150), dp(150), Gravity.BOTTOM or Gravity.END).apply {
                bottomMargin = dp(-40)
                marginEnd = dp(-20)
            }
        )

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(16), dp(16))
        }
        heroCard.addView(body, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        body.addView(
            RuzgarUi.chipView(
                this,
                "Önerilen",
                Color.parseColor("#33FBBF24"),
                Color.parseColor("#FDE68A"),
                10f
            ),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        )

        heroTitle = RuzgarUi.text(this, "Fabric 1.21.11", 23f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        body.addView(heroTitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(11)
        })

        heroSubtitle = RuzgarUi.text(
            this,
            "En popüler mod yükleyici, şimdi RuzgarMC'de!",
            12.5f,
            Color.parseColor("#E9DDFF")
        ).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(dpf(2f), 1f)
        }
        body.addView(heroSubtitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(4)
        })

        val chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroChipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipsRow.addView(heroChipsRow, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        applyHero(null)

        val arrow = FrameLayout(this).apply {
            background = RuzgarUi.ripple(
                RuzgarUi.rounded(
                    Color.parseColor("#2EFFFFFF"),
                    dpf(21f),
                    dp(1),
                    Color.parseColor("#55FFFFFF")
                ),
                Color.parseColor("#55FFFFFF")
            )
            isClickable = true
            isFocusable = true
            contentDescription = "Seçili sürümü yönet"
            setOnClickListener { openPage(PAGE_MANAGE) }
        }
        arrow.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_arrow_forward_24, Color.WHITE),
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        )
        chipsRow.addView(arrow, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            marginStart = dp(8)
        })
        body.addView(chipsRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(14)
        })

        playButton = FrameLayout(this).apply {
            background = RuzgarUi.ripple(
                RuzgarUi.gradient(
                    intArrayOf(
                        Color.parseColor("#7C3AED"),
                        Color.parseColor("#A855F7"),
                        Color.parseColor("#C084FC")
                    ),
                    dpf(26f),
                    dp(1),
                    Color.parseColor("#66FFFFFF"),
                    GradientDrawable.Orientation.LEFT_RIGHT
                ),
                Color.parseColor("#55FFFFFF")
            )
            isClickable = true
            isFocusable = true
            contentDescription = "Oyna"
            elevation = dpf(6f)
            setOnClickListener { onPlayClicked() }
        }
        val playRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        playRow.addView(
            RuzgarUi.icon(this, R.drawable.ic_start, Color.WHITE),
            LinearLayout.LayoutParams(dp(16), dp(16))
        )
        playRow.addView(
            RuzgarUi.text(this, "Oyna", 16f, Color.WHITE, true),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(9) }
        )
        playButton.addView(playRow, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        body.addView(playButton, LinearLayout.LayoutParams(MATCH_PARENT, dp(52)).apply {
            topMargin = dp(16)
        })
    }

    internal fun applyHero(info: HeroInfo?) {
        if (!::heroTitle.isInitialized || !::heroChipsRow.isInitialized) return
        val data = info ?: HeroInfo(
            "Fabric 1.21.11",
            "En popüler mod yükleyici, şimdi RuzgarMC'de!",
            listOf("Fabric", "1.21.11", "Stabil")
        )
        heroTitle.text = data.title
        heroSubtitle.text = data.subtitle
        heroChipsRow.removeAllViews()
        val chipTextColors = intArrayOf(
            Color.parseColor("#A5F3FC"),
            Color.parseColor("#E9D5FF"),
            Color.parseColor("#86EFAC"),
            Color.parseColor("#FDE68A")
        )
        data.chips.forEachIndexed { index, label ->
            val chip = RuzgarUi.chipView(
                this,
                label,
                Color.parseColor("#3D000000"),
                chipTextColors[index % chipTextColors.size],
                10.5f
            )
            heroChipsRow.addView(
                chip,
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    marginEnd = dp(7)
                }
            )
        }
    }

    // ---------------------------------------------------------------------
    // Hizli erisim karolari (3 x 2)
    // ---------------------------------------------------------------------

    private fun buildQuickGrid(): View {
        val rows = listOf(
            listOf(
                TileSpec("Sürümler", R.drawable.ic_ruzgar_layers_24, RuzgarUi.NEON_CYAN, PAGE_VERSIONS),
                TileSpec("Modlar", R.drawable.ic_outline_extension_24, Color.parseColor("#C084FC"), PAGE_MODS),
                TileSpec("Skinler", R.drawable.ic_baseline_hanger_24, RuzgarUi.NEON_PINK, PAGE_SKIN)
            ),
            listOf(
                TileSpec("Ayarlar", R.drawable.ic_baseline_settings_24, RuzgarUi.NEON_GREEN, PAGE_SETTINGS),
                TileSpec("Hesap", R.drawable.ic_baseline_account_circle_24, RuzgarUi.NEON_BLUE, PAGE_ACCOUNT),
                TileSpec("Dosyalar", R.drawable.ic_baseline_folder_24, RuzgarUi.NEON_AMBER, PAGE_FILES)
            )
        )
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rows.forEachIndexed { rowIndex, tiles ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            tiles.forEachIndexed { colIndex, tile ->
                row.addView(
                    buildTile(tile),
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                        marginEnd = if (colIndex < tiles.lastIndex) dp(10) else 0
                    }
                )
            }
            grid.addView(
                row,
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = if (rowIndex == 0) 0 else dp(10)
                }
            )
        }
        grid.addView(
            buildServersTile(),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )
        return grid
    }

    private fun buildServersTile(): View {
        val accent = RuzgarUi.NEON_CYAN
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = RuzgarUi.ripple(
                RuzgarUi.gradient(
                    intArrayOf(Color.parseColor("#1F2A4D"), Color.parseColor("#171230")),
                    dpf(20f),
                    dp(1),
                    RuzgarUi.withAlpha(accent, 0x4D)
                ),
                Color.parseColor("#33FFFFFF")
            )
            isClickable = true
            isFocusable = true
            contentDescription = "Sunucular"
            setOnClickListener { openPage(PAGE_SERVERS) }
        }
        val iconBox = FrameLayout(this).apply {
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(accent, 0x2E),
                dpf(13f),
                dp(1),
                RuzgarUi.withAlpha(accent, 0x47)
            )
        }
        iconBox.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_server_24, accent),
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        )
        card.addView(iconBox, LinearLayout.LayoutParams(dp(42), dp(42)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(RuzgarUi.text(this, "Sunucular", 14f, RuzgarUi.TEXT_PRIMARY, true))
        col.addView(
            RuzgarUi.text(this, "Kayıtlı sunucular, canlı durum ve tek dokunuşla katıl", 11f, RuzgarUi.TEXT_MUTED).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) }
        )
        card.addView(
            col,
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                marginStart = dp(11)
                marginEnd = dp(8)
            }
        )
        card.addView(
            RuzgarUi.chipView(
                this,
                "YENİ",
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x26),
                RuzgarUi.NEON_CYAN,
                9f
            ),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        )
        card.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_arrow_right_24, RuzgarUi.TEXT_FAINT),
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(6) }
        )
        return card
    }

    private fun buildTile(tile: TileSpec): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(14), dp(8), dp(13))
            background = RuzgarUi.ripple(
                cardBackground("#241A3F", "#18102C", 20f),
                Color.parseColor("#33FFFFFF")
            )
            isClickable = true
            isFocusable = true
            contentDescription = tile.label
            setOnClickListener { openPage(tile.page) }
        }
        val iconBox = FrameLayout(this).apply {
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(tile.accent, 0x2E),
                dpf(13f),
                dp(1),
                RuzgarUi.withAlpha(tile.accent, 0x47)
            )
        }
        iconBox.addView(
            RuzgarUi.icon(this, tile.iconRes, tile.accent),
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        )
        card.addView(iconBox, LinearLayout.LayoutParams(dp(42), dp(42)))
        card.addView(
            RuzgarUi.text(this, tile.label, 12f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(9) }
        )
        return card
    }

    // ---------------------------------------------------------------------
    // Haberler
    // ---------------------------------------------------------------------

    private fun buildNewsHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val megaBox = FrameLayout(this).apply {
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x24),
                dpf(10f)
            )
        }
        megaBox.addView(
            RuzgarUi.icon(this, R.drawable.ic_ruzgar_megaphone_24, RuzgarUi.NEON_CYAN),
            FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        )
        row.addView(megaBox, LinearLayout.LayoutParams(dp(32), dp(32)))
        row.addView(
            RuzgarUi.text(this, "Haberler", 16.5f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(10) }
        )
        val seeAll = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = RuzgarUi.ripple(
                RuzgarUi.rounded(Color.TRANSPARENT, dpf(18f)),
                Color.parseColor("#33FFFFFF")
            )
            setPadding(dp(8), dp(6), dp(4), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener { showReleasesListDialog() }
        }
        seeAll.addView(RuzgarUi.text(this, "Tümünü Gör", 12f, RuzgarUi.NEON_CYAN, true))
        seeAll.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_arrow_right_24, RuzgarUi.NEON_CYAN),
            LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(2) }
        )
        row.addView(seeAll, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        return row
    }

    internal fun renderNews() {
        if (!::newsContainer.isInitialized) return
        newsContainer.removeAllViews()
        val items = ArrayList<NewsItem>()
        items.add(
            NewsItem(
                title = "RuzgarMC 2.0 Yayında!",
                desc = "Daha hızlı, daha güçlü, daha modern arayüz!",
                dateText = "19 Aralık 2026",
                imageRes = R.drawable.img_grass,
                accent = RuzgarUi.NEON_CYAN
            )
        )
        releases.filter { it.versionName != "2.0.0" }.take(3).forEach { rel ->
            items.add(
                NewsItem(
                    title = rel.title,
                    desc = rel.notes.ifBlank { "RuzgarMC v${rel.versionName} yayında!" },
                    dateText = rel.dateText,
                    imageRes = R.drawable.img_craft_table,
                    accent = RuzgarUi.NEON_PURPLE,
                    release = rel
                )
            )
        }
        items.take(4).forEachIndexed { index, item ->
            newsContainer.addView(
                buildNewsCard(item),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = if (index == 0) 0 else dp(10)
                }
            )
        }
    }

    private fun buildNewsCard(item: NewsItem): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(12), dp(10))
            background = RuzgarUi.ripple(
                cardBackground("#231840", "#18102C", 20f),
                Color.parseColor("#33FFFFFF")
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val release = item.release
                if (release == null) {
                    RuzgarUpdateManager.showMessageDialog(
                        this@RuzgarHomeActivity,
                        item.title,
                        item.desc + "\n\n" + item.dateText +
                            "\n\nRuzgarMC 2.0; yenilenen mor-neon arayüzü, hızlı sürüm yönetimi ve modern Android deneyimiyle yayında. Tüm sürümleri GitHub sürümler sayfasından inceleyebilirsin.",
                        "Tamam"
                    )
                } else {
                    val notes = release.notes.ifBlank { "RuzgarMC v${release.versionName} yayında!" }
                    val body = if (release.dateText.isNotBlank()) release.dateText + "\n\n" + notes else notes
                    RuzgarUpdateManager.showMessageDialog(
                        this@RuzgarHomeActivity,
                        release.title,
                        body,
                        "Sürüm Sayfası"
                    ) {
                        RuzgarUpdateManager.openUrl(this@RuzgarHomeActivity, release.htmlUrl)
                    }
                }
            }
        }

        val thumb = FrameLayout(this).apply {
            background = RuzgarUi.rounded(Color.parseColor("#1B1233"), dpf(14f))
            clipToOutline = true
        }
        val img = ImageView(this).apply {
            setImageResource(item.imageRes)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        thumb.addView(img, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        thumb.addView(
            View(this).apply {
                background = RuzgarUi.gradient(
                    intArrayOf(Color.parseColor("#66A855F7"), Color.parseColor("#22000000")),
                    0f,
                    orientation = GradientDrawable.Orientation.BR_TL
                )
            },
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        )
        thumb.addView(
            View(this).apply { background = RuzgarUi.oval(item.accent) },
            FrameLayout.LayoutParams(dp(7), dp(7), Gravity.BOTTOM or Gravity.START).apply {
                marginStart = dp(8)
                bottomMargin = dp(8)
            }
        )
        card.addView(thumb, LinearLayout.LayoutParams(dp(92), dp(76)))

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
        }
        textCol.addView(
            RuzgarUi.text(this, item.title, 14f, RuzgarUi.TEXT_PRIMARY, true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        textCol.addView(
            RuzgarUi.text(this, item.desc, 11.5f, RuzgarUi.TEXT_MUTED).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(dpf(1.5f), 1f)
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        )
        textCol.addView(
            RuzgarUi.text(this, item.dateText, 10.5f, RuzgarUi.TEXT_FAINT).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
        )
        card.addView(textCol, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        card.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_arrow_right_24, RuzgarUi.TEXT_FAINT),
            LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(2) }
        )
        return card
    }

    private fun buildFooter(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val version = RuzgarUpdateManager.currentVersion(this)
        col.addView(
            RuzgarUi.text(this, "RuzgarMC v$version • ruzgar-pixel", 10.5f, RuzgarUi.TEXT_FAINT),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        )
        val github = RuzgarUi.text(this, "Sürümleri GitHub'da gör", 11f, RuzgarUi.NEON_CYAN, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = RuzgarUi.ripple(
                RuzgarUi.rounded(Color.TRANSPARENT, dpf(14f)),
                Color.parseColor("#33FFFFFF")
            )
            setOnClickListener { RuzgarUpdateManager.openReleases(this@RuzgarHomeActivity) }
        }
        col.addView(github, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        return col
    }

    // ---------------------------------------------------------------------
    // Alt gezinme cubugu
    // ---------------------------------------------------------------------

    private fun buildBottomNav(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#1F1538"), Color.parseColor("#0D0819"))
            ).apply {
                val r = dpf(24f)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(dp(1), Color.parseColor("#26FFFFFF"))
            }
            elevation = dpf(12f)
        }
        addNavItem(bar, "Ana Sayfa", R.drawable.ic_baseline_home_24, null, true)
        addNavItem(bar, "Sürümler", R.drawable.ic_ruzgar_layers_24, PAGE_VERSIONS, false)
        addNavItem(bar, "Modlar", R.drawable.ic_outline_extension_24, PAGE_MODS, false)
        addNavItem(bar, "Profil", R.drawable.ic_baseline_account_circle_24, PAGE_ACCOUNT, false)
        return bar
    }

    private fun addNavItem(
        bar: LinearLayout,
        label: String,
        iconRes: Int,
        page: String?,
        active: Boolean
    ) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(2))
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener {
                if (page == null) {
                    scrollView.smoothScrollTo(0, 0)
                } else {
                    openPage(page)
                }
            }
        }
        val iconWrap = FrameLayout(this).apply {
            background = if (active) {
                RuzgarUi.gradient(
                    intArrayOf(
                        RuzgarUi.withAlpha(RuzgarUi.NEON_PURPLE, 0x40),
                        RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x26)
                    ),
                    dpf(16f)
                )
            } else {
                null
            }
        }
        iconWrap.addView(
            RuzgarUi.icon(this, iconRes, if (active) Color.WHITE else RuzgarUi.TEXT_FAINT),
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
        )
        item.addView(iconWrap, LinearLayout.LayoutParams(dp(58), dp(30)))
        item.addView(
            RuzgarUi.text(
                this,
                label,
                10.5f,
                if (active) Color.WHITE else RuzgarUi.TEXT_FAINT,
                active
            ),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        )
        bar.addView(item, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }

    // ---------------------------------------------------------------------
    // Eylemler / gezinme
    // ---------------------------------------------------------------------

    private fun onPlayClicked() {
        val selected = runCatching { Profiles.getSelectedVersion() }.getOrNull()
        if (selected.isNullOrBlank()) {
            Toast.makeText(this, "Önce bir sürüm indir veya seç", Toast.LENGTH_SHORT).show()
            openMain(PAGE_VERSIONS)
        } else {
            openMain(PAGE_LAUNCH)
        }
    }

    internal fun openPage(page: String) {
        when (page) {
            PAGE_MANAGE -> {
                val selected = runCatching { Profiles.getSelectedVersion() }.getOrNull()
                if (selected.isNullOrBlank()) openMain(PAGE_VERSIONS) else openMain(PAGE_MANAGE)
            }
            PAGE_SERVERS -> startActivity(Intent(this, RuzgarServersActivity::class.java))
            else -> openMain(page)
        }
    }

    private fun openMain(page: String) {
        val now = System.currentTimeMillis()
        if (now - lastOpenAt < 600L) return
        lastOpenAt = now
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_OPEN_PAGE, page)
            val modpack = pendingModpackPath
            if (!modpack.isNullOrBlank()) {
                putExtra("modpack_cache_path", modpack)
                pendingModpackPath = null
            }
        }
        startActivity(intent)
    }

    // ---------------------------------------------------------------------
    // Secili surum / hero bilgisi
    // ---------------------------------------------------------------------

    internal fun refreshHero() {
        refreshHeroAsync()
    }

    private fun refreshHeroAsync() {
        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching { resolveHeroInfo() }.getOrNull()
            }
            if (isFinishing || isDestroyed) return@launch
            applyHero(info)
        }
    }

    private fun resolveHeroInfo(): HeroInfo? {
        val profile = Profiles.getSelectedProfile()
        val id = Profiles.getSelectedVersion() ?: return null
        val repository = profile.repository
        if (!repository.isLoaded) return null
        val game = repository.getGameVersion(id).orElse(null) ?: return null
        val version = repository.getResolvedPreservingPatchesVersion(id)
        val analyzer = LibraryAnalyzer.analyze(version, game)
        val loaders = listOf(
            Triple(
                LibraryAnalyzer.LibraryType.FABRIC,
                "Fabric",
                "En popüler mod yükleyici, şimdi RuzgarMC'de!"
            ),
            Triple(
                LibraryAnalyzer.LibraryType.NEO_FORGE,
                "NeoForge",
                "Modern Forge deneyimi, güçlü mod desteğiyle!"
            ),
            Triple(
                LibraryAnalyzer.LibraryType.FORGE,
                "Forge",
                "Klasik modların vazgeçilmez yükleyicisi!"
            ),
            Triple(
                LibraryAnalyzer.LibraryType.QUILT,
                "Quilt",
                "Hafif, esnek ve yenilikçi mod yükleyici!"
            ),
            Triple(
                LibraryAnalyzer.LibraryType.LEGACY_FABRIC,
                "Legacy Fabric",
                "Eski sürümlerde Fabric gücü!"
            )
        )
        val loader = loaders.firstOrNull { (type, _, _) -> analyzer.has(type) }
        val loaderName = loader?.second ?: "Vanilla"
        val subtitle = loader?.third ?: "Saf Minecraft deneyimi, modsuz ve orijinal!"
        return HeroInfo(
            title = "$loaderName $game",
            subtitle = subtitle,
            chips = listOf(loaderName, game, "Stabil")
        )
    }

    // ---------------------------------------------------------------------
    // Guncelleme / haber verisi
    // ---------------------------------------------------------------------

    private fun loadReleases(force: Boolean) {
        RuzgarUpdateManager.getReleases(this, force, object : RuzgarUpdateManager.ReleaseCallback {
            override fun onSuccess(releases: List<RuzgarRelease>) {
                if (isFinishing || isDestroyed) return
                this@RuzgarHomeActivity.releases = releases
                val update = RuzgarUpdateManager.selectUpdate(this@RuzgarHomeActivity, releases)
                pendingUpdate = update
                updateBellDot()
                renderBanner()
                renderNews()
                if (update != null) {
                    RuzgarUpdateManager.maybeShowStartupPopup(this@RuzgarHomeActivity, update)
                }
            }

            override fun onError(message: String) {
                if (isFinishing || isDestroyed) return
                renderBanner()
                renderNews()
            }
        })
    }

    private fun updateBellDot() {
        bellDot?.visibility = if (pendingUpdate != null) View.VISIBLE else View.GONE
    }

    internal fun renderBanner() {
        if (!::bannerContainer.isInitialized) return
        bannerContainer.removeAllViews()
        val update = pendingUpdate ?: return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (prefs.getString(KEY_DISMISSED_UPDATE, null) == update.versionName) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = RuzgarUi.gradient(
                intArrayOf(Color.parseColor("#2B1A52"), Color.parseColor("#1E1238")),
                dpf(20f),
                dp(1),
                Color.parseColor("#66A855F7")
            )
            elevation = dpf(6f)
            isClickable = true
            setOnClickListener {
                RuzgarUpdateManager.showUpdateDialog(this@RuzgarHomeActivity, update)
            }
        }
        card.addView(
            RuzgarUi.chipView(
                this,
                "YENİ SÜRÜM",
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x26),
                RuzgarUi.NEON_CYAN,
                9.5f
            ),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        )
        card.addView(
            RuzgarUi.text(
                this,
                "RuzgarMC v${update.versionName} yayında!",
                15.5f,
                RuzgarUi.TEXT_PRIMARY,
                true
            ),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
        )
        card.addView(
            RuzgarUi.text(
                this,
                "Yeni sürüm hazır — tek dokunuşla indir ve kur.",
                12f,
                RuzgarUi.TEXT_MUTED
            ),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(3) }
        )

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val later = RuzgarUi.pillButton(this, "Sonra", false).apply {
            setOnClickListener {
                prefs.edit().putString(KEY_DISMISSED_UPDATE, update.versionName).apply()
                renderBanner()
            }
        }
        btnRow.addView(later, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)).apply {
            marginEnd = dp(8)
        })
        val install = RuzgarUi.pillButton(this, "Güncelle", true).apply {
            setOnClickListener {
                RuzgarUpdateManager.downloadAndInstall(this@RuzgarHomeActivity, update)
            }
        }
        btnRow.addView(install, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
        card.addView(btnRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        bannerContainer.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(14)
        })
    }

    // ---------------------------------------------------------------------
    // Kucuk yardimcilar
    // ---------------------------------------------------------------------

    internal fun dp(value: Number): Int = RuzgarUi.dp(this, value)

    internal fun dpf(value: Number): Float = RuzgarUi.dpf(this, value)

    internal fun cardBackground(
        topHex: String,
        bottomHex: String,
        radiusDp: Float,
        strokeColor: Int = Color.parseColor("#33FFFFFF"),
        strokeDp: Float = 1f
    ): GradientDrawable = RuzgarUi.gradient(
        intArrayOf(Color.parseColor(topHex), Color.parseColor(bottomHex)),
        dpf(radiusDp),
        if (strokeDp > 0f) dp(strokeDp) else 0,
        strokeColor,
        GradientDrawable.Orientation.TL_BR
    )

    private fun glowView(color: Int, size: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = size / 2f
            colors = intArrayOf(color, Color.TRANSPARENT)
        }
    }

    internal fun newOverlayDialog(cancelable: Boolean): Dialog =
        Dialog(this, android.R.style.Theme_Translucent_NoTitleBar).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(cancelable)
            setCanceledOnTouchOutside(cancelable)
        }

    internal fun makeDialogCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(16))
        background = RuzgarUi.gradient(
            intArrayOf(Color.parseColor("#241741"), Color.parseColor("#170E2C")),
            dpf(24f),
            dp(1),
            Color.parseColor("#66A855F7"),
            GradientDrawable.Orientation.TL_BR
        )
        elevation = dpf(14f)
    }

    internal fun showCardDialog(
        dialog: Dialog,
        card: View,
        cancelable: Boolean,
        alignTop: Boolean = false
    ) {
        val root = FrameLayout(this).apply {
            setPadding(dp(22), if (alignTop) dp(28) else dp(22), dp(22), dp(22))
            setOnClickListener { if (cancelable) dialog.dismiss() }
        }
        card.setOnClickListener { }
        root.addView(
            card,
            FrameLayout.LayoutParams(
                MATCH_PARENT,
                WRAP_CONTENT,
                if (alignTop) Gravity.TOP else Gravity.CENTER
            )
        )
        dialog.setContentView(
            root,
            android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        )
        try {
            dialog.show()
        } catch (_: Exception) {
            return
        }
        dialog.window?.apply {
            setLayout(MATCH_PARENT, MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.74f)
        }
    }
}
