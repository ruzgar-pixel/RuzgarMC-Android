package com.tungsten.fcl.ruzgar

import android.app.Dialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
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
import com.tungsten.fcllibrary.component.FCLActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * RuzgarMC Android "Sunucular" ekrani (portrait).
 *
 * - Kayitli sunucular (ad, adres, port, not) telefonda saklanir.
 * - Her sunucu icin Minecraft Server List Ping ile canli veri okunur:
 *   MOTD, surum, oyuncu sayisi, ping ve varsa sunucu ikonu.
 * - Sunucuya "Katil" secili surumu baslatir ve surumun otomatik katilma
 *   adresini (VersionSetting.serverIp) bu sunucu yapar.
 * - Telefon bir istemci baslaticisidir; Paper/Fabric sunucusu barindirma ve
 *   sunucu tarafi mod/eklenti/veri paketi kurulumu PC surumunde yapilir.
 */
class RuzgarServersActivity : FCLActivity() {

    companion object {
        private const val AUTO_REFRESH_MS = 25_000L
    }

    private lateinit var content: LinearLayout
    private lateinit var serversList: LinearLayout
    private lateinit var sectionTitle: TextView
    private lateinit var versionTitle: TextView
    private lateinit var versionSubtitle: TextView

    private val servers = ArrayList<SavedServer>()
    private val statuses = HashMap<String, ServerPingResult>()
    private val pinging = HashSet<String>()

    private var contentSideBase = 0
    private var contentTopBase = 0
    private var contentBottomBase = 0

    private val handler = Handler(Looper.getMainLooper())
    private val autoRefresh = object : Runnable {
        override fun run() {
            pingAll()
            handler.postDelayed(this, AUTO_REFRESH_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        servers.addAll(RuzgarServersStore.load(this))
        buildUi()
        renderServers()
    }

    override fun onResume() {
        super.onResume()
        if (::versionTitle.isInitialized) updateVersionCard()
        pingAll()
        handler.removeCallbacks(autoRefresh)
        handler.postDelayed(autoRefresh, AUTO_REFRESH_MS)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(autoRefresh)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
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
        root.addView(
            glowView(RuzgarUi.withAlpha(RuzgarUi.NEON_PURPLE, 0x36), dp(300)),
            FrameLayout.LayoutParams(dp(300), dp(300), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(-120)
                marginEnd = dp(-110)
            }
        )
        root.addView(
            glowView(RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x20), dp(240)),
            FrameLayout.LayoutParams(dp(240), dp(240), Gravity.BOTTOM or Gravity.START).apply {
                bottomMargin = dp(20)
                marginStart = dp(-110)
            }
        )

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        root.addView(scroll, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        contentSideBase = dp(18)
        contentTopBase = dp(14)
        contentBottomBase = dp(26)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(contentSideBase, contentTopBase, contentSideBase, contentBottomBase)
        }
        scroll.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        content.addView(buildHeader(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content.addView(
            buildVersionCard(),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) }
        )

        val secRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sectionTitle = RuzgarUi.text(this, "Kayıtlı Sunucular", 15.5f, RuzgarUi.TEXT_PRIMARY, true)
        secRow.addView(sectionTitle, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val addBtn = RuzgarUi.pillButton(this, "Ekle", true).apply {
            minWidth = dp(66)
            setPadding(dp(14), 0, dp(14), 0)
            contentDescription = "Sunucu ekle"
            setOnClickListener { showEditDialog(null) }
        }
        secRow.addView(addBtn, LinearLayout.LayoutParams(WRAP_CONTENT, dp(36)))
        content.addView(
            secRow,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) }
        )

        serversList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(
            serversList,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )

        content.addView(
            buildInfoCard(),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            content.updatePadding(
                left = contentSideBase + maxOf(cutout.left, bars.left),
                top = contentTopBase + maxOf(cutout.top, bars.top),
                right = contentSideBase + maxOf(cutout.right, bars.right),
                bottom = contentBottomBase + maxOf(cutout.bottom, bars.bottom)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
        setContentView(root)
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = RuzgarUi.iconButton(
            this, R.drawable.ic_baseline_arrow_back_24, 23, RuzgarUi.TEXT_SOFT
        ) { finish() }
        back.contentDescription = "Geri"
        row.addView(back, LinearLayout.LayoutParams(dp(40), dp(40)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(RuzgarUi.text(this, "Sunucular", 21f, RuzgarUi.TEXT_PRIMARY, true))
        col.addView(
            RuzgarUi.text(this, "Canlı durum, oyuncu sayısı ve ping", 11.5f, RuzgarUi.TEXT_MUTED),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) }
        )
        row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(6) })

        val refresh = RuzgarUi.iconButton(
            this, R.drawable.ic_baseline_refresh_24, 22, RuzgarUi.TEXT_SOFT
        ) { pingAll() }
        refresh.contentDescription = "Yenile"
        row.addView(refresh, LinearLayout.LayoutParams(dp(40), dp(40)))
        return row
    }

    private fun buildVersionCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = cardBackground(
                "#2A1B4D",
                "#1A1030",
                20f,
                RuzgarUi.withAlpha(RuzgarUi.NEON_PURPLE, 0x66)
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val box = FrameLayout(this).apply {
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x24),
                dpf(13f)
            )
        }
        box.addView(
            RuzgarUi.icon(this, R.drawable.ic_ruzgar_layers_24, RuzgarUi.NEON_CYAN),
            FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER)
        )
        row.addView(box, LinearLayout.LayoutParams(dp(42), dp(42)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(RuzgarUi.text(this, "KATILIM SÜRÜMÜ", 9.5f, RuzgarUi.TEXT_FAINT, true))
        versionTitle = RuzgarUi.text(this, "Sürüm seçilmedi", 14.5f, RuzgarUi.TEXT_PRIMARY, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(
            versionTitle,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(3) }
        )
        versionSubtitle = RuzgarUi.text(this, "", 11f, RuzgarUi.TEXT_MUTED).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(
            versionSubtitle,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) }
        )
        row.addView(
            col,
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                marginStart = dp(11)
                marginEnd = dp(8)
            }
        )

        val change = RuzgarUi.pillButton(this, "Değiştir", false).apply {
            minWidth = dp(60)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { openMain(RuzgarHomeActivity.PAGE_VERSIONS) }
        }
        row.addView(change, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)))
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        card.addView(
            RuzgarUi.text(
                this,
                "Katıl'a bastığında seçili sürüm başlatılır; bu sunucu sürümün otomatik katılma adresi olarak kaydedilir.",
                11f,
                RuzgarUi.TEXT_MUTED
            ).apply { setLineSpacing(dpf(1.5f), 1f) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
        )
        return card
    }

    private fun updateVersionCard() {
        if (!::versionTitle.isInitialized) return
        val profile = runCatching { Profiles.getSelectedProfile() }.getOrNull()
        val id = runCatching { Profiles.getSelectedVersion() }.getOrNull()
        if (profile == null || id.isNullOrBlank()) {
            versionTitle.text = "Sürüm seçilmedi"
            versionSubtitle.text = "Katılmak için Sürümler'den bir sürüm seç"
            return
        }
        val gameVersion = runCatching {
            val repo = profile.repository
            if (repo.isLoaded) repo.getGameVersion(id).orElse("") ?: "" else ""
        }.getOrDefault("")
        versionTitle.text = id
        versionSubtitle.text = if (gameVersion.isNotBlank()) {
            "Minecraft $gameVersion • oyun açılınca sunucuya bağlanır"
        } else {
            "Oyun açılınca sunucuya bağlanır"
        }
    }

    private fun buildInfoCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(12))
            background = RuzgarUi.gradient(
                intArrayOf(Color.parseColor("#1F1638"), Color.parseColor("#140D28")),
                dpf(20f),
                dp(1),
                Color.parseColor("#2EFFFFFF")
            )
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_server_24, RuzgarUi.NEON_CYAN),
            LinearLayout.LayoutParams(dp(18), dp(18))
        )
        head.addView(
            RuzgarUi.text(this, "Sunucu verileri ve mobil sınırlar", 13.5f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) }
        )
        card.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val lines = listOf(
            "Canlı sorgu Minecraft Server List Ping ile yapılır: MOTD, sürüm, oyuncu sayısı ve ping doğrudan sunucudan okunur.",
            "Sunucu tarafına mod, eklenti veya veri paketi kurmak bu ekrandan yapılamaz. RuzgarMC Android bir istemci başlatıcısıdır; telefonda Paper/Fabric sunucusu barındırılamaz. Bu içerikleri PC'deki RuzgarMC sunucularında kurabilirsin.",
            "Her sunucu kartındaki Mod Ekle düğmesiyle o sunucu için istemci modu listesi tutabilir, mod dosyalarını Modlar sayfasından indirebilirsin."
        )
        lines.forEach { line ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(7), 0, 0)
            }
            row.addView(
                View(this).apply { background = RuzgarUi.oval(RuzgarUi.NEON_PURPLE) },
                LinearLayout.LayoutParams(dp(6), dp(6)).apply { topMargin = dp(5) }
            )
            row.addView(
                RuzgarUi.text(this, line, 11.5f, RuzgarUi.TEXT_MUTED).apply {
                    setLineSpacing(dpf(1.8f), 1f)
                },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) }
            )
            card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val modsBtn = RuzgarUi.pillButton(this, "Modları indir (Modlar sayfası)", false).apply {
            setOnClickListener { openMain(RuzgarHomeActivity.PAGE_MODS) }
        }
        card.addView(
            modsBtn,
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(38)).apply { topMargin = dp(10) }
        )
        return card
    }

    // ---------------------------------------------------------------------
    // Sunucu listesi
    // ---------------------------------------------------------------------

    private fun saveServers() {
        RuzgarServersStore.save(this, servers)
    }

    private fun renderServers() {
        if (!::serversList.isInitialized) return
        serversList.removeAllViews()
        sectionTitle.text = if (servers.isEmpty()) {
            "Kayıtlı Sunucular"
        } else {
            "Kayıtlı Sunucular (${servers.size})"
        }
        if (servers.isEmpty()) {
            serversList.addView(
                buildEmptyState(),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            )
            return
        }
        servers.forEachIndexed { index, srv ->
            serversList.addView(
                buildServerCard(srv),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = if (index == 0) 0 else dp(10)
                }
            )
        }
    }

    private fun buildEmptyState(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(22), dp(18), dp(20))
            background = cardBackground("#221740", "#17102B", 22f)
        }
        val box = FrameLayout(this).apply {
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x22),
                dpf(18f),
                dp(1),
                RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x44)
            )
        }
        box.addView(
            RuzgarUi.icon(this, R.drawable.ic_baseline_earth_24, RuzgarUi.NEON_CYAN),
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)
        )
        card.addView(box, LinearLayout.LayoutParams(dp(58), dp(58)))
        card.addView(
            RuzgarUi.text(this, "Henüz sunucu eklemedin", 15f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12) }
        )
        card.addView(
            RuzgarUi.text(
                this,
                "Sunucu adresini ekle; RuzgarMC bağlanmadan önce MOTD, sürüm, oyuncu sayısı ve ping bilgisini canlı göstersin.",
                12f,
                RuzgarUi.TEXT_MUTED
            ).apply {
                gravity = Gravity.CENTER
                setLineSpacing(dpf(2f), 1f)
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
        )
        val add = RuzgarUi.pillButton(this, "Sunucu Ekle", true).apply {
            setOnClickListener { showEditDialog(null) }
        }
        card.addView(
            add,
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply { topMargin = dp(14) }
        )
        return card
    }

    private fun buildServerCard(srv: SavedServer): View {
        val status = statuses[srv.id]
        val isPinging = pinging.contains(srv.id)
        val accent = when {
            status == null -> RuzgarUi.NEON_PURPLE
            status.online -> RuzgarUi.NEON_GREEN
            else -> RuzgarUi.NEON_RED
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(10))
            background = RuzgarUi.ripple(
                cardBackground("#241A41", "#18102C", 22f),
                Color.parseColor("#22FFFFFF")
            )
            isClickable = true
            isFocusable = true
            contentDescription = srv.name
            setOnClickListener { showDetailsDialog(srv) }
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val iconWrap = FrameLayout(this).apply {
            background = RuzgarUi.rounded(
                RuzgarUi.withAlpha(accent, 0x24),
                dpf(14f),
                dp(1),
                RuzgarUi.withAlpha(accent, 0x45)
            )
            clipToOutline = true
        }
        val faviconBytes = status?.faviconPng
        val bitmap = if (faviconBytes != null) {
            runCatching { BitmapFactory.decodeByteArray(faviconBytes, 0, faviconBytes.size) }.getOrNull()
        } else {
            null
        }
        if (bitmap != null) {
            iconWrap.addView(
                ImageView(this).apply {
                    setImageBitmap(bitmap)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                },
                FrameLayout.LayoutParams(dp(48), dp(48))
            )
        } else {
            iconWrap.addView(
                RuzgarUi.icon(this, R.drawable.ic_baseline_server_24, accent),
                FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            )
        }
        top.addView(iconWrap, LinearLayout.LayoutParams(dp(48), dp(48)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            RuzgarUi.text(this, srv.name, 15f, RuzgarUi.TEXT_PRIMARY, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        )
        col.addView(
            RuzgarUi.text(this, srv.address, 11.5f, RuzgarUi.TEXT_MUTED).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) }
        )

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dotColor = when {
            status == null -> if (isPinging) RuzgarUi.NEON_AMBER else RuzgarUi.TEXT_FAINT
            status.online -> RuzgarUi.NEON_GREEN
            else -> RuzgarUi.NEON_RED
        }
        statusRow.addView(
            View(this).apply { background = RuzgarUi.oval(dotColor) },
            LinearLayout.LayoutParams(dp(8), dp(8))
        )
        val statusText = when {
            status == null && isPinging -> "Taranıyor…"
            status == null -> "Durum bekleniyor"
            status.online -> "Çevrimiçi"
            else -> "Yanıt vermiyor" + if (status.error.isNotBlank()) " • ${status.error}" else ""
        }
        statusRow.addView(
            RuzgarUi.text(this, statusText, 11.5f, dotColor, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(6) }
        )
        col.addView(
            statusRow,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
        )

        top.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(11) })
        card.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        if (status != null && status.online) {
            card.addView(
                RuzgarUi.text(this, status.motd, 12f, RuzgarUi.TEXT_SOFT).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(dpf(1.5f), 1f)
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
            )
            val metaParts = ArrayList<String>()
            if (status.versionName.isNotBlank()) metaParts.add(status.versionName)
            if (status.playersOnline >= 0 && status.playersMax >= 0) {
                metaParts.add("${status.playersOnline}/${status.playersMax} oyuncu")
            }
            if (status.pingMs >= 0) metaParts.add("${status.pingMs} ms")
            if (metaParts.isNotEmpty()) {
                card.addView(
                    RuzgarUi.text(this, metaParts.joinToString("  •  "), 11.5f, RuzgarUi.NEON_CYAN)
                        .apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        },
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(5) }
                )
            }
        }
        if (srv.note.isNotBlank()) {
            card.addView(
                RuzgarUi.text(this, srv.note, 11f, RuzgarUi.TEXT_FAINT).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(5) }
            )
        }
        if (srv.mods.isNotEmpty()) {
            card.addView(
                RuzgarUi.text(
                    this,
                    "İstemci modları (${srv.mods.size}): " + srv.mods.joinToString(", "),
                    11f,
                    RuzgarUi.NEON_CYAN
                ).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(5) }
            )
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val join = RuzgarUi.pillButton(this, "Katıl", true).apply {
            setOnClickListener { showJoinDialog(srv) }
        }
        actions.addView(join, LinearLayout.LayoutParams(0, dp(38), 1f))
        val addMod = RuzgarUi.pillButton(this, "Mod Ekle", false).apply {
            minWidth = 0
            setPadding(dp(11), 0, dp(11), 0)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setOnClickListener { showServerModsDialog(srv) }
        }
        addMod.contentDescription = "Mod Ekle"
        actions.addView(
            addMod,
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(38)).apply { marginStart = dp(6) }
        )
        val edit = RuzgarUi.iconButton(
            this, R.drawable.ic_baseline_edit_24, 18, RuzgarUi.TEXT_SOFT
        ) { showEditDialog(srv) }
        edit.contentDescription = "Düzenle"
        actions.addView(
            edit,
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(6) }
        )
        val del = RuzgarUi.iconButton(
            this, R.drawable.ic_baseline_delete_24, 18, RuzgarUi.NEON_RED
        ) { showDeleteDialog(srv) }
        del.contentDescription = "Sil"
        actions.addView(del, LinearLayout.LayoutParams(dp(40), dp(40)))
        card.addView(
            actions,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )
        return card
    }

    // ---------------------------------------------------------------------
    // Canli ping
    // ---------------------------------------------------------------------

    private fun pingAll() {
        if (servers.isEmpty()) return
        servers.forEach { srv ->
            if (srv.id !in pinging) pingServer(srv.id)
        }
    }

    private fun pingServer(id: String) {
        val srv = servers.firstOrNull { it.id == id } ?: return
        if (!pinging.add(id)) return
        renderServers()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                RuzgarServerPing.ping(srv.host, srv.port)
            }
            pinging.remove(id)
            if (isFinishing || isDestroyed) return@launch
            if (servers.none { it.id == id }) return@launch
            statuses[id] = result
            renderServers()
        }
    }

    // ---------------------------------------------------------------------
    // Ekleme / duzenleme / silme
    // ---------------------------------------------------------------------

    private fun inputField(hint: String, initial: String, type: Int): EditText = EditText(this).apply {
        this.hint = hint
        setHintTextColor(RuzgarUi.TEXT_FAINT)
        setTextColor(RuzgarUi.TEXT_PRIMARY)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        isSingleLine = true
        inputType = type
        includeFontPadding = false
        setText(initial)
        background = RuzgarUi.rounded(
            Color.parseColor("#1AFFFFFF"),
            dpf(14f),
            dp(1),
            Color.parseColor("#40A855F7")
        )
        setPadding(dp(13), dp(11), dp(13), dp(11))
    }

    private fun showEditDialog(existing: SavedServer?) {
        val dialog = newOverlayDialog(true)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val card = makeDialogCard()

        card.addView(
            RuzgarUi.text(
                this,
                if (existing == null) "Sunucu Ekle" else "Sunucuyu Düzenle",
                19f,
                RuzgarUi.TEXT_PRIMARY,
                true
            )
        )
        card.addView(
            RuzgarUi.text(
                this,
                "Adres yazımı: sunucu.com veya sunucu.com:25566 (varsayılan port 25565)",
                11.5f,
                RuzgarUi.TEXT_MUTED
            ),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        )

        val nameInput = inputField(
            "Sunucu adı (boşsa adres kullanılır)",
            existing?.name ?: "",
            InputType.TYPE_CLASS_TEXT
        )
        nameInput.imeOptions = EditorInfo.IME_ACTION_NEXT
        card.addView(
            nameInput,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) }
        )

        val initialAddress = existing?.let { if (it.port == 25565) it.host else "${it.host}:${it.port}" } ?: ""
        val addrInput = inputField(
            "Sunucu adresi (örn. play.sunucu.com)",
            initialAddress,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        )
        addrInput.imeOptions = EditorInfo.IME_ACTION_NEXT
        card.addView(
            addrInput,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
        )

        val noteInput = inputField("Not (isteğe bağlı)", existing?.note ?: "", InputType.TYPE_CLASS_TEXT)
        noteInput.imeOptions = EditorInfo.IME_ACTION_DONE
        card.addView(
            noteInput,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
        )

        val errorView = RuzgarUi.text(this, "", 11.5f, RuzgarUi.NEON_RED).apply {
            visibility = View.GONE
        }
        card.addView(
            errorView,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        )

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        val cancel = RuzgarUi.pillButton(this, "İptal", false).apply {
            setOnClickListener { dialog.dismiss() }
        }
        buttons.addView(cancel, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
            marginEnd = dp(8)
        })
        val save = RuzgarUi.pillButton(this, "Kaydet", true).apply {
            setOnClickListener {
                val parsed = ServerAddress.parse(addrInput.text?.toString() ?: "")
                if (parsed == null) {
                    errorView.text = "Geçersiz adres. Örnek: play.sunucu.com veya sunucu.com:25566"
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                val name = (nameInput.text?.toString() ?: "").trim().ifBlank { parsed.host }.take(40)
                val note = (noteInput.text?.toString() ?: "").trim().take(80)
                if (existing == null) {
                    val srv = SavedServer(UUID.randomUUID().toString(), name, parsed.host, parsed.port, note)
                    servers.add(srv)
                    saveServers()
                    dialog.dismiss()
                    renderServers()
                    pingServer(srv.id)
                } else {
                    val updated = existing.copy(name = name, host = parsed.host, port = parsed.port, note = note)
                    val index = servers.indexOfFirst { it.id == existing.id }
                    if (index >= 0) servers[index] = updated else servers.add(updated)
                    statuses.remove(existing.id)
                    saveServers()
                    dialog.dismiss()
                    renderServers()
                    pingServer(existing.id)
                }
            }
        }
        buttons.addView(save, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
        card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        showCardDialog(dialog, card, cancelable = true)
        addrInput.requestFocus()
    }

    private fun showDeleteDialog(srv: SavedServer) {
        val dialog = newOverlayDialog(true)
        val card = makeDialogCard()
        card.addView(RuzgarUi.text(this, "Sunucuyu Sil", 19f, RuzgarUi.TEXT_PRIMARY, true))
        card.addView(
            RuzgarUi.text(
                this,
                "${srv.name} (${srv.address}) kayıtlı sunuculardan kaldırılacak. Telefondaki oyun dosyaları etkilenmez.",
                12.5f,
                RuzgarUi.TEXT_MUTED
            ).apply { setLineSpacing(dpf(1.8f), 1f) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        )
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val cancel = RuzgarUi.pillButton(this, "İptal", false).apply {
            setOnClickListener { dialog.dismiss() }
        }
        buttons.addView(cancel, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
            marginEnd = dp(8)
        })
        val remove = dangerPill("Sil").apply {
            setOnClickListener {
                servers.removeAll { it.id == srv.id }
                statuses.remove(srv.id)
                pinging.remove(srv.id)
                saveServers()
                dialog.dismiss()
                renderServers()
                Toast.makeText(this@RuzgarServersActivity, "${srv.name} kaldırıldı", Toast.LENGTH_SHORT).show()
            }
        }
        buttons.addView(remove, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
        card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        showCardDialog(dialog, card, cancelable = true)
    }

    // ---------------------------------------------------------------------
    // Ayrintilar ve katilma
    // ---------------------------------------------------------------------

    private fun showDetailsDialog(srv: SavedServer) {
        val dialog = newOverlayDialog(true)
        val card = makeDialogCard()
        val status = statuses[srv.id]
        val isPinging = pinging.contains(srv.id)

        card.addView(RuzgarUi.text(this, srv.name, 19f, RuzgarUi.TEXT_PRIMARY, true))
        card.addView(
            RuzgarUi.text(this, srv.address, 12.5f, RuzgarUi.NEON_CYAN),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(3) }
        )

        val rows = ArrayList<Pair<String, String>>()
        rows.add(
            "Durum" to when {
                status == null && isPinging -> "Taranıyor…"
                status == null -> "Henüz taranmadı"
                status.online -> "Çevrimiçi"
                else -> "Yanıt vermiyor" + if (status.error.isNotBlank()) " (${status.error})" else ""
            }
        )
        if (status != null && status.online) {
            rows.add("MOTD" to status.motd.ifBlank { "-" })
            rows.add(
                "Sürüm" to (
                    status.versionName.ifBlank { "-" } +
                        if (status.protocol >= 0) " (protokol ${status.protocol})" else ""
                    )
            )
            rows.add(
                "Oyuncular" to if (status.playersOnline >= 0 && status.playersMax >= 0) {
                    "${status.playersOnline}/${status.playersMax}"
                } else {
                    "-"
                }
            )
            rows.add("Ping" to if (status.pingMs >= 0) "${status.pingMs} ms" else "-")
        }
        rows.add("Adres" to srv.host)
        rows.add("Port" to srv.port.toString())
        if (srv.note.isNotBlank()) rows.add("Not" to srv.note)
        rows.add(
            "İstemci modları" to if (srv.mods.isEmpty()) {
                "Henüz eklenmedi"
            } else {
                srv.mods.joinToString(", ")
            }
        )

        val table = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rows.forEach { (key, value) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), dp(9), dp(11), dp(9))
                background = RuzgarUi.rounded(Color.parseColor("#14FFFFFF"), dpf(12f))
            }
            row.addView(RuzgarUi.text(this, key.uppercase(), 9.5f, RuzgarUi.TEXT_FAINT, true))
            row.addView(
                RuzgarUi.text(this, value, 12.5f, RuzgarUi.TEXT_SOFT).apply {
                    setLineSpacing(dpf(1.6f), 1f)
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(3) }
            )
            table.addView(
                row,
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(7) }
            )
        }
        card.addView(
            table,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )

        card.addView(
            RuzgarUi.text(
                this,
                "Sunucu verileri Minecraft Server List Ping ile canlı okunur. Sunucu tarafı mod/eklenti kurulumu PC'deki RuzgarMC ile yapılır; bu telefonda Mod Ekle yalnızca bu sunucu için istemci modu listesi tutar.",
                11f,
                RuzgarUi.TEXT_MUTED
            ).apply { setLineSpacing(dpf(1.6f), 1f) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )

        val modsBtn = RuzgarUi.pillButton(
            this,
            if (srv.mods.isEmpty()) "Mod Ekle" else "Modları düzenle (${srv.mods.size})",
            false
        ).apply {
            setOnClickListener {
                dialog.dismiss()
                showServerModsDialog(srv)
            }
        }
        card.addView(
            modsBtn,
            LinearLayout.LayoutParams(MATCH_PARENT, dp(40)).apply { topMargin = dp(12) }
        )

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val close = RuzgarUi.pillButton(this, "Kapat", false).apply {
            minWidth = dp(70)
            setPadding(dp(13), 0, dp(13), 0)
            setOnClickListener { dialog.dismiss() }
        }
        buttons.addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
            marginEnd = dp(8)
        })
        val edit = RuzgarUi.pillButton(this, "Düzenle", false).apply {
            minWidth = dp(70)
            setPadding(dp(13), 0, dp(13), 0)
            setOnClickListener {
                dialog.dismiss()
                showEditDialog(srv)
            }
        }
        buttons.addView(edit, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
            marginEnd = dp(8)
        })
        val join = RuzgarUi.pillButton(this, "Katıl", true).apply {
            minWidth = dp(70)
            setPadding(dp(13), 0, dp(13), 0)
            setOnClickListener {
                dialog.dismiss()
                showJoinDialog(srv)
            }
        }
        buttons.addView(join, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
        card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        showCardDialog(dialog, card, cancelable = true, alignTop = true)
    }

    /**
     * Sunucuya "Mod Ekle": Android telefonda sunucu barindirilamaz ve sunucu tarafi mod kurulamaz.
     * Bu ekran o sunucuya katilirken kullanilacak istemci modlarinin listesini tutar;
     * mod dosyalari Modlar sayfasindan indirilir.
     */
    private fun showServerModsDialog(srv: SavedServer) {
        val dialog = newOverlayDialog(true)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val card = makeDialogCard()
        card.addView(
            RuzgarUi.chipView(
                this,
                "MOD EKLE",
                RuzgarUi.withAlpha(RuzgarUi.NEON_PURPLE, 0x33),
                RuzgarUi.NEON_PURPLE,
                10f
            )
        )
        card.addView(
            RuzgarUi.text(this, srv.name, 19f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )
        card.addView(
            RuzgarUi.text(this, srv.address, 12.5f, RuzgarUi.NEON_CYAN),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(3) }
        )
        val info = RuzgarUi.text(
            this,
            "Android telefonda sunucu barındırılamaz; sunucu tarafı modlar (Fabric modları, Paper eklentileri) sunucu sahibi tarafından PC'deki RuzgarMC → Sunucular → Mod Ekle ile kurulur.\n\nBuraya eklediklerin bu sunucuya katılırken telefonunda çalışacak istemci modlarıdır. Mod dosyalarını Modlar sayfasından indirip seçili sürüme kurarsın; Fabric sunucusunda aynı modlar sunucuda da yoksa bağlanamayabilirsin.",
            12f,
            RuzgarUi.TEXT_SOFT
        ).apply {
            setLineSpacing(dpf(1.8f), 1f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = RuzgarUi.rounded(Color.parseColor("#14FFFFFF"), dpf(14f))
        }
        card.addView(
            info,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) }
        )

        if (srv.mods.isNotEmpty()) {
            val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            srv.mods.forEach { mod ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(11), dp(7), dp(4), dp(7))
                    background = RuzgarUi.rounded(Color.parseColor("#14FFFFFF"), dpf(12f))
                }
                row.addView(
                    View(this).apply { background = RuzgarUi.oval(RuzgarUi.NEON_CYAN) },
                    LinearLayout.LayoutParams(dp(6), dp(6))
                )
                row.addView(
                    RuzgarUi.text(this, mod, 12.5f, RuzgarUi.TEXT_SOFT).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) }
                )
                val remove = RuzgarUi.iconButton(
                    this, R.drawable.ic_baseline_delete_24, 16, RuzgarUi.NEON_RED
                ) {
                    val updated = updateServerMods(srv, srv.mods.filter { it != mod })
                    dialog.dismiss()
                    showServerModsDialog(updated)
                }
                remove.contentDescription = "Modu kaldır"
                row.addView(remove, LinearLayout.LayoutParams(dp(34), dp(34)))
                list.addView(
                    row,
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
                )
            }
            card.addView(
                list,
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
            )
        } else {
            card.addView(
                RuzgarUi.text(this, "Henüz bu sunucu için mod eklenmedi.", 11.5f, RuzgarUi.TEXT_FAINT),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
            )
        }

        val modInput = inputField("Mod adı (örn. Sodium, Fabric API)", "", InputType.TYPE_CLASS_TEXT)
        modInput.imeOptions = EditorInfo.IME_ACTION_DONE
        card.addView(
            modInput,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )
        val errorView = RuzgarUi.text(this, "", 11.5f, RuzgarUi.NEON_RED).apply {
            visibility = View.GONE
        }
        card.addView(
            errorView,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
        )

        fun addMod() {
            val name = (modInput.text?.toString() ?: "").trim().replace(Regex("\\s+"), " ").take(40)
            if (name.isEmpty()) {
                errorView.text = "Mod adını yaz (örn. Sodium)."
                errorView.visibility = View.VISIBLE
                return
            }
            if (srv.mods.any { it.equals(name, ignoreCase = true) }) {
                errorView.text = "Bu mod zaten listede."
                errorView.visibility = View.VISIBLE
                return
            }
            if (srv.mods.size >= 20) {
                errorView.text = "En fazla 20 mod ekleyebilirsin."
                errorView.visibility = View.VISIBLE
                return
            }
            val updated = updateServerMods(srv, srv.mods + name)
            dialog.dismiss()
            showServerModsDialog(updated)
        }
        modInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addMod()
                true
            } else {
                false
            }
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val close = RuzgarUi.pillButton(this, "Kapat", false).apply {
            setOnClickListener { dialog.dismiss() }
        }
        buttons.addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
            marginEnd = dp(8)
        })
        val add = RuzgarUi.pillButton(this, "Ekle", true).apply {
            setOnClickListener { addMod() }
        }
        buttons.addView(add, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
        card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val goMods = RuzgarUi.pillButton(this, "Modları indir (Modlar sayfası)", false).apply {
            setOnClickListener {
                dialog.dismiss()
                openMain(RuzgarHomeActivity.PAGE_MODS)
            }
        }
        card.addView(
            goMods,
            LinearLayout.LayoutParams(MATCH_PARENT, dp(40)).apply { topMargin = dp(8) }
        )

        showCardDialog(dialog, card, cancelable = true, alignTop = true)
    }

    /** Sunucunun istemci mod listesini gunceller, kaydeder ve listeyi yeniden cizer. */
    private fun updateServerMods(srv: SavedServer, mods: List<String>): SavedServer {
        val updated = srv.copy(mods = mods)
        val index = servers.indexOfFirst { it.id == srv.id }
        if (index >= 0) servers[index] = updated else servers.add(updated)
        saveServers()
        renderServers()
        return updated
    }

    private fun showJoinDialog(srv: SavedServer) {
        val dialog = newOverlayDialog(true)
        val card = makeDialogCard()

        card.addView(RuzgarUi.text(this, "Sunucuya Katıl", 19f, RuzgarUi.TEXT_PRIMARY, true))
        card.addView(
            RuzgarUi.text(this, "${srv.name} • ${srv.address}", 12.5f, RuzgarUi.NEON_CYAN),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        )

        val profile = runCatching { Profiles.getSelectedProfile() }.getOrNull()
        val versionId = runCatching { Profiles.getSelectedVersion() }.getOrNull()
        val gameVersion = runCatching {
            val repo = profile?.repository
            if (profile != null && repo != null && repo.isLoaded && !versionId.isNullOrBlank()) {
                repo.getGameVersion(versionId).orElse("") ?: ""
            } else {
                ""
            }
        }.getOrDefault("")

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = RuzgarUi.rounded(
                Color.parseColor("#1AFFFFFF"),
                dpf(14f),
                dp(1),
                Color.parseColor("#40A855F7")
            )
        }
        box.addView(RuzgarUi.text(this, "KATILIM SÜRÜMÜ", 9.5f, RuzgarUi.TEXT_FAINT, true))
        val versionText = if (versionId.isNullOrBlank()) {
            "Sürüm seçilmedi"
        } else {
            versionId + (if (gameVersion.isNotBlank()) " • Minecraft $gameVersion" else "")
        }
        box.addView(
            RuzgarUi.text(this, versionText, 14f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        )
        card.addView(
            box,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) }
        )

        val status = statuses[srv.id]
        if (status != null && !status.online) {
            val warn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(11), dp(9), dp(11), dp(9))
                background = RuzgarUi.rounded(
                    RuzgarUi.withAlpha(RuzgarUi.NEON_AMBER, 0x1F),
                    dpf(14f),
                    dp(1),
                    RuzgarUi.withAlpha(RuzgarUi.NEON_AMBER, 0x55)
                )
            }
            warn.addView(
                RuzgarUi.icon(this, R.drawable.ic_baseline_wifi_24, RuzgarUi.NEON_AMBER),
                LinearLayout.LayoutParams(dp(17), dp(17))
            )
            warn.addView(
                RuzgarUi.text(
                    this,
                    "Sunucu şu an yanıt vermiyor. Yine de oyunu başlatıp bağlanmayı deneyebilirsin.",
                    11.5f,
                    RuzgarUi.NEON_AMBER
                ).apply { setLineSpacing(dpf(1.5f), 1f) },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) }
            )
            card.addView(
                warn,
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(9) }
            )
        }

        card.addView(
            RuzgarUi.text(
                this,
                "Katıl'a bastığında seçili sürüm başlatılır ve bu sunucu adresi sürümün otomatik katılma adresi (Sunucu IP) olarak kaydedilir. Sonraki başlatmalarda da bu sunucuya bağlanılır; kaldırmak için sürüm ayarlarındaki Sunucu IP alanını temizleyebilirsin.",
                11.5f,
                RuzgarUi.TEXT_MUTED
            ).apply { setLineSpacing(dpf(1.7f), 1f) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
        )

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(15), 0, 0)
        }
        val cancel = RuzgarUi.pillButton(this, "İptal", false).apply {
            setOnClickListener { dialog.dismiss() }
        }
        buttons.addView(cancel, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)).apply {
            marginEnd = dp(8)
        })
        val join = RuzgarUi.pillButton(
            this,
            if (versionId.isNullOrBlank()) "Sürüm Seç" else "Katıl",
            true
        ).apply {
            setOnClickListener {
                dialog.dismiss()
                if (versionId.isNullOrBlank()) {
                    Toast.makeText(
                        this@RuzgarServersActivity,
                        "Önce Sürümler'den bir sürüm seç",
                        Toast.LENGTH_SHORT
                    ).show()
                    openMain(RuzgarHomeActivity.PAGE_VERSIONS)
                } else {
                    joinServer(srv, versionId)
                }
            }
        }
        buttons.addView(join, LinearLayout.LayoutParams(WRAP_CONTENT, dp(42)))
        card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        showCardDialog(dialog, card, cancelable = true)
    }

    private fun joinServer(srv: SavedServer, versionId: String) {
        val profile = runCatching { Profiles.getSelectedProfile() }.getOrNull()
        if (profile == null) {
            Toast.makeText(this, "Profil bulunamadı", Toast.LENGTH_SHORT).show()
            return
        }
        if (!profile.repository.isLoaded) {
            Toast.makeText(this, "Sürümler hâlâ yükleniyor, birazdan tekrar dene", Toast.LENGTH_SHORT).show()
            return
        }
        val ok = runCatching {
            profile.getVersionSetting(versionId).serverIp = srv.address
            true
        }.getOrDefault(false)
        if (!ok) {
            Toast.makeText(this, "Sunucu adresi kaydedilemedi", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(
            this,
            "${srv.name} otomatik katılma sunucusu olarak ayarlandı. Oyun başlatılıyor…",
            Toast.LENGTH_LONG
        ).show()
        openMain(RuzgarHomeActivity.PAGE_LAUNCH)
    }

    private fun openMain(page: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(RuzgarHomeActivity.EXTRA_OPEN_PAGE, page)
        }
        startActivity(intent)
    }

    // ---------------------------------------------------------------------
    // Kucuk yardimcilar
    // ---------------------------------------------------------------------

    private fun dp(value: Number): Int = RuzgarUi.dp(this, value)

    private fun dpf(value: Number): Float = RuzgarUi.dpf(this, value)

    private fun cardBackground(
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

    private fun dangerPill(label: String): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        includeFontPadding = false
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minWidth = dp(92)
        setPadding(dp(18), 0, dp(18), 0)
        background = RuzgarUi.ripple(
            RuzgarUi.gradient(
                intArrayOf(Color.parseColor("#BE123C"), Color.parseColor("#F43F5E")),
                dpf(22f),
                dp(1),
                Color.parseColor("#66FFFFFF"),
                GradientDrawable.Orientation.LEFT_RIGHT
            ),
            Color.parseColor("#55FFFFFF")
        )
    }

    private fun newOverlayDialog(cancelable: Boolean): Dialog =
        Dialog(this, android.R.style.Theme_Translucent_NoTitleBar).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(cancelable)
            setCanceledOnTouchOutside(cancelable)
        }

    private fun makeDialogCard(): LinearLayout = LinearLayout(this).apply {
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

    private fun showCardDialog(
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
