package com.tungsten.fcl.ruzgar

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.tungsten.fcl.R
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class RuzgarAsset(
    val name: String,
    val url: String,
    val size: Long
)

data class RuzgarRelease(
    val versionName: String,
    val tag: String,
    val title: String,
    val notes: String,
    val publishedAt: Long,
    val dateText: String,
    val htmlUrl: String,
    val assets: List<RuzgarAsset>
)

data class RuzgarUpdateInfo(
    val release: RuzgarRelease,
    val asset: RuzgarAsset
) {
    val versionName: String get() = release.versionName
    val notes: String get() = release.notes
}

/**
 * RuzgarMC Android surum/guncelleme yoneticisi.
 *
 * - GitHub Releases uzerinden RuzgarMC-Android-*.apk varliklarini bulur.
 * - Surum karsilastirmasi yapar (v2.2.0 gibi etiketler).
 * - APK'yi uygulama cache dizinine indirir ve FileProvider ile kurulum ekranini acar.
 * - Tum geri cagrilar ana thread'de calisir.
 */
object RuzgarUpdateManager {
    const val REPO = "ruzgar-pixel/RuzgarLauncher"
    const val RELEASES_PAGE = "https://github.com/ruzgar-pixel/RuzgarLauncher/releases"
    const val WEBSITE_DOWNLOAD = "https://ruzgar-pixel.github.io/RuzgarLauncher/#indir"

    /** Ayni uygulama oturumunda acilis penceresinin hangi surum icin gosterildigi. */
    @Volatile
    private var popupShownFor: String? = null

    private const val RELEASES_API = "https://api.github.com/repos/ruzgar-pixel/RuzgarLauncher/releases?per_page=15"
    private const val PREFS = "ruzgar_update"
    private const val KEY_CACHE = "releases_cache"
    private const val KEY_FETCHED_AT = "releases_fetched_at"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    private const val APK_PREFIX = "RuzgarMC-Android-"

    private val TR_MONTHS = arrayOf(
        "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran",
        "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    interface ReleaseCallback {
        fun onSuccess(releases: List<RuzgarRelease>)
        fun onError(message: String)
    }

    @JvmStatic
    fun currentVersion(context: Context): String =
        runCatching { context.getString(R.string.app_version) }.getOrDefault("2.3.0")

    /**
     * Play Store surumu (com.ruzgar.mc) uygulama ici APK indirip kurmaz;
     * guncellemeler Google Play uzerinden dagitilir (Play politikasi geregi).
     */
    @JvmStatic
    fun isPlayBuild(context: Context): Boolean = context.packageName == "com.ruzgar.mc"

    @JvmStatic
    fun getReleases(context: Context, force: Boolean, callback: ReleaseCallback) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cachedRaw = prefs.getString(KEY_CACHE, null)
        val fetchedAt = prefs.getLong(KEY_FETCHED_AT, 0L)
        val now = System.currentTimeMillis()
        if (!force && cachedRaw != null && now >= fetchedAt && now - fetchedAt < CACHE_TTL_MS) {
            callback.onSuccess(parseReleases(cachedRaw))
            return
        }
        executor.execute {
            try {
                val raw = fetchReleasesRaw()
                val releases = parseReleases(raw)
                prefs.edit()
                    .putString(KEY_CACHE, raw)
                    .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                    .apply()
                mainHandler.post { callback.onSuccess(releases) }
            } catch (e: Exception) {
                if (!force && cachedRaw != null) {
                    val cached = parseReleases(cachedRaw)
                    mainHandler.post { callback.onSuccess(cached) }
                } else {
                    mainHandler.post { callback.onError(e.message ?: "Bağlantı hatası") }
                }
            }
        }
    }

    @JvmStatic
    fun selectUpdate(context: Context, releases: List<RuzgarRelease>): RuzgarUpdateInfo? {
        if (isPlayBuild(context)) return null
        val local = parseVersion(currentVersion(context)) ?: return null
        for (release in releases) {
            val remote = parseVersion(release.versionName) ?: continue
            if (!isNewer(remote, local)) continue
            if (release.assets.isEmpty()) continue
            val asset = pickAsset(release.assets) ?: continue
            return RuzgarUpdateInfo(release, asset)
        }
        return null
    }

    private fun fetchReleasesRaw(): String {
        val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "RuzgarMC-Android")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val message = when (code) {
                    403, 429 -> "GitHub istek sınırı aşıldı, biraz sonra tekrar dene"
                    else -> "Sunucu hatası (HTTP $code)"
                }
                throw IOException(message)
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseReleases(raw: String): List<RuzgarRelease> {
        val result = ArrayList<RuzgarRelease>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("draft", false)) continue
                val tag = o.optString("tag_name", "").trim()
                val version = versionFromTag(tag) ?: continue
                val assets = ArrayList<RuzgarAsset>()
                val arrAssets = o.optJSONArray("assets")
                if (arrAssets != null) {
                    for (j in 0 until arrAssets.length()) {
                        val a = arrAssets.optJSONObject(j) ?: continue
                        val name = a.optString("name", "")
                        val url = a.optString("browser_download_url", "")
                        if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                            assets.add(RuzgarAsset(name, url, a.optLong("size", 0L)))
                        }
                    }
                }
                val published = parseIsoDate(o.optString("published_at", ""))
                val release = RuzgarRelease(
                    versionName = version,
                    tag = tag,
                    title = o.optString("name", "").ifBlank { "RuzgarMC $version" },
                    notes = cleanNotes(o.optString("body", "")),
                    publishedAt = published,
                    dateText = formatTrDate(published),
                    htmlUrl = o.optString("html_url", "").ifBlank { RELEASES_PAGE },
                    assets = assets
                )
                result.add(release)
            }
        } catch (_: Exception) {
            // Bozuk onbellek / yanit: bos liste don.
        }
        return result
    }

    private fun versionFromTag(tag: String): String? {
        val m = Regex("(\\d+(?:\\.\\d+){1,3})").find(tag) ?: return null
        return m.groupValues[1]
    }

    private fun parseVersion(value: String): List<Int>? {
        val m = Regex("(\\d+(?:\\.\\d+){0,3})").find(value.trim()) ?: return null
        return m.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
    }

    private fun isNewer(remote: List<Int>, local: List<Int>): Boolean {
        val count = maxOf(remote.size, local.size)
        for (i in 0 until count) {
            val r = remote.getOrElse(i) { 0 }
            val l = local.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun deviceAbiKeys(): List<String> {
        val keys = ArrayList<String>()
        @Suppress("DEPRECATION")
        val abis: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Build.SUPPORTED_ABIS ?: emptyArray()
        } else {
            arrayOf(Build.CPU_ABI, Build.CPU_ABI2)
        }
        for (abi in abis) {
            when (abi.lowercase(Locale.ROOT)) {
                "arm64-v8a" -> keys.add("arm64")
                "armeabi-v7a", "armeabi" -> keys.add("arm")
                "x86_64" -> keys.add("x86_64")
                "x86" -> keys.add("x86")
            }
        }
        return keys.distinct()
    }

    private fun pickAsset(assets: List<RuzgarAsset>): RuzgarAsset? {
        if (assets.isEmpty()) return null
        for (key in deviceAbiKeys()) {
            assets.firstOrNull { it.name.endsWith("-$key.apk", ignoreCase = true) }?.let { return it }
        }
        return assets.firstOrNull {
            it.name.endsWith("-all.apk", ignoreCase = true) ||
                it.name.endsWith("-universal.apk", ignoreCase = true) ||
                it.name.contains("universal", ignoreCase = true)
        } ?: assets.firstOrNull()
    }

    private fun parseIsoDate(value: String): Long {
        if (value.isBlank()) return 0L
        return try {
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
            fmt.parse(value)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun formatTrDate(timestamp: Long): String {
        if (timestamp <= 0L) return ""
        val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
        return "${cal.get(Calendar.DAY_OF_MONTH)} ${TR_MONTHS[cal.get(Calendar.MONTH)]} ${cal.get(Calendar.YEAR)}"
    }

    private fun cleanNotes(body: String): String {
        val sb = StringBuilder()
        for (line in body.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("```") || trimmed.startsWith("---")) continue
            val cleaned = trimmed
                .replace("**", "")
                .replace("__", "")
                .replace("`", "")
                .replace(Regex("^[\\-*•>]+\\s*"), "")
                .trim()
            if (cleaned.isEmpty()) continue
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(cleaned)
            if (sb.length > 170) break
        }
        val text = sb.toString()
        return if (text.length > 140) text.substring(0, 137).trimEnd() + "…" else text
    }

    @JvmStatic
    fun checkAndPrompt(context: Context, manual: Boolean) {
        if (isPlayBuild(context)) {
            if (manual) {
                showMessageDialog(
                    context,
                    "Güncellemeler",
                    "RuzgarMC güncellemeleri Google Play üzerinden gelir. Play Store uygulamasından güncelleyebilirsin."
                )
            }
            return
        }
        if (manual) {
            Toast.makeText(context, "Güncellemeler kontrol ediliyor…", Toast.LENGTH_SHORT).show()
        }
        getReleases(context, manual, object : ReleaseCallback {
            override fun onSuccess(releases: List<RuzgarRelease>) {
                if (!isAlive(context)) return
                val update = selectUpdate(context, releases)
                if (update != null) {
                    showUpdateDialog(context, update)
                } else if (manual) {
                    showMessageDialog(
                        context,
                        "Güncel sürüm",
                        "En son sürümü kullanıyorsun (v${currentVersion(context)})."
                    )
                }
            }

            override fun onError(message: String) {
                if (!isAlive(context)) return
                if (manual) {
                    showMessageDialog(
                        context,
                        "Güncelleme kontrol edilemedi",
                        "Sunucuya ulaşılamadı: $message\n\nİnternet bağlantını kontrol edip tekrar dene."
                    )
                }
            }
        })
    }

    @JvmStatic
    fun openReleases(context: Context) {
        openUrl(context, RELEASES_PAGE)
    }

    /**
     * En son GitHub sürümünün notlarını gösterir (Ayarlar > Sürüm notları).
     * Ağ çağrısı arka planda yapılır, sonuç ana thread'de gösterilir.
     */
    @JvmStatic
    fun showLatestChangelog(context: Context) {
        if (!isAlive(context)) return
        Toast.makeText(context, "Sürüm notları yükleniyor…", Toast.LENGTH_SHORT).show()
        getReleases(context, true, object : ReleaseCallback {
            override fun onSuccess(releases: List<RuzgarRelease>) {
                if (!isAlive(context)) return
                val latest = releases.firstOrNull()
                if (latest == null) {
                    showMessageDialog(
                        context,
                        "Sürüm notları",
                        "Henüz yayınlanmış bir sürüm notu bulunamadı."
                    )
                    return
                }
                val body = buildString {
                    append("RuzgarMC v").append(latest.versionName)
                    if (latest.dateText.isNotBlank()) append(" • ").append(latest.dateText)
                    append("\n\n")
                    append(latest.notes.ifBlank { "Bu sürüm için ayrıntılı not girilmemiş." })
                }
                showMessageDialog(context, "Sürüm notları", body, "Sürümü Aç") {
                    openUrl(context, latest.htmlUrl)
                }
            }

            override fun onError(message: String) {
                if (!isAlive(context)) return
                showMessageDialog(
                    context,
                    "Sürüm notları alınamadı",
                    "Sunucuya ulaşılamadı: $message\n\nİnternet bağlantını kontrol edip tekrar dene."
                )
            }
        })
    }

    @JvmStatic
    fun openUrl(context: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Bağlantı açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    @JvmStatic
    fun showMessageDialog(
        context: Context,
        title: String,
        message: String,
        positive: String = "Tamam",
        onPositive: (() -> Unit)? = null
    ) {
        if (!isAlive(context)) return
        val dialog = newOverlayDialog(context, true)
        val card = dialogCard(context)
        card.addView(RuzgarUi.text(context, title, 18f, RuzgarUi.TEXT_PRIMARY, true))
        val msg = RuzgarUi.text(context, message, 13.5f, RuzgarUi.TEXT_SOFT).apply {
            setLineSpacing(RuzgarUi.dpf(context, 2f), 1f)
        }
        card.addView(
            msg,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 10) }
        )
        addDialogButtons(card, context, null, null, positive) {
            dialog.dismiss()
            onPositive?.invoke()
        }
        attachCard(dialog, context, card, true)
    }

    /**
     * Ana ekran acildiginda yeni surum varsa bir kez acilis penceresini gosterir
     * ("Guncelle" / "Websitesine git ve yukle" / "Sonra"). Ayni oturumda tekrar acilmaz;
     * uygulama yeniden baslatilinca yeni surum hala duruyorsa yeniden gosterilir.
     */
    @JvmStatic
    fun maybeShowStartupPopup(context: Context, update: RuzgarUpdateInfo) {
        if (isPlayBuild(context)) return
        if (popupShownFor == update.versionName) return
        if (!isAlive(context)) return
        popupShownFor = update.versionName
        showUpdateDialog(context, update)
    }

    @JvmStatic
    fun showUpdateDialog(context: Context, update: RuzgarUpdateInfo) {
        if (!isAlive(context)) return
        if (isPlayBuild(context)) {
            showMessageDialog(
                context,
                "Güncellemeler",
                "RuzgarMC güncellemeleri Google Play üzerinden gelir. Play Store uygulamasından güncelleyebilirsin."
            )
            return
        }
        val dialog = newOverlayDialog(context, true)
        val card = dialogCard(context)
        card.addView(RuzgarUi.chipView(context, "YENİ SÜRÜM", RuzgarUi.withAlpha(RuzgarUi.NEON_CYAN, 0x33), RuzgarUi.NEON_CYAN, 10f))
        card.addView(
            RuzgarUi.text(context, "RuzgarMC'nin yeni sürümü geldi!", 20f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 10) }
        )
        val sizeTxt = if (update.asset.size > 0L) "  •  " + formatSize(update.asset.size) else ""
        card.addView(
            RuzgarUi.text(
                context,
                "v${currentVersion(context)} → v${update.versionName}$sizeTxt",
                12.5f,
                RuzgarUi.NEON_CYAN,
                true
            ),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 5) }
        )
        val notes = update.notes.ifBlank {
            "Yeni sürüm hazır. Tek dokunuşla indirip kurabilir ya da websitesine gidip kurulum dosyasını elle indirebilirsin."
        }
        val notesView = RuzgarUi.text(context, notes, 13f, RuzgarUi.TEXT_SOFT).apply {
            setLineSpacing(RuzgarUi.dpf(context, 2f), 1f)
            setPadding(
                RuzgarUi.dp(context, 12),
                RuzgarUi.dp(context, 10),
                RuzgarUi.dp(context, 12),
                RuzgarUi.dp(context, 10)
            )
            background = RuzgarUi.rounded(Color.parseColor("#14FFFFFF"), RuzgarUi.dpf(context, 14f))
        }
        card.addView(
            notesView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 12) }
        )
        card.addView(
            RuzgarUi.text(
                context,
                "Yeni sürüm hazır. Güncelleme sırasında örneklerin, modların, dünyaların ve ayarların korunur.",
                11.5f,
                RuzgarUi.TEXT_MUTED
            ).apply { setLineSpacing(RuzgarUi.dpf(context, 1.8f), 1f) },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 10) }
        )

        val btnCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, RuzgarUi.dp(context, 14), 0, 0)
        }
        val updateBtn = RuzgarUi.pillButton(context, "Güncelle", true).apply {
            setOnClickListener {
                dialog.dismiss()
                downloadAndInstall(context, update)
            }
        }
        btnCol.addView(
            updateBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                RuzgarUi.dp(context, 44)
            )
        )
        val webBtn = RuzgarUi.pillButton(context, "Websitesine git ve yükle", false).apply {
            setOnClickListener {
                dialog.dismiss()
                openUrl(context, WEBSITE_DOWNLOAD)
            }
        }
        btnCol.addView(
            webBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                RuzgarUi.dp(context, 42)
            ).apply { topMargin = RuzgarUi.dp(context, 8) }
        )
        val laterBtn = RuzgarUi.pillButton(context, "Sonra", false).apply {
            setOnClickListener { dialog.dismiss() }
        }
        btnCol.addView(
            laterBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                RuzgarUi.dp(context, 42)
            ).apply { topMargin = RuzgarUi.dp(context, 8) }
        )
        card.addView(
            btnCol,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        attachCard(dialog, context, card, true)
    }

    @JvmStatic
    fun downloadAndInstall(context: Context, update: RuzgarUpdateInfo) {
        if (isPlayBuild(context)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            showInstallPermissionDialog(context, update)
            return
        }
        startDownload(context, update)
    }

    private fun showInstallPermissionDialog(context: Context, update: RuzgarUpdateInfo) {
        if (!isAlive(context)) return
        val dialog = newOverlayDialog(context, true)
        val card = dialogCard(context)
        card.addView(RuzgarUi.chipView(context, "İZİN GEREKLİ", RuzgarUi.withAlpha(RuzgarUi.NEON_AMBER, 0x33), RuzgarUi.NEON_AMBER, 10f))
        card.addView(
            RuzgarUi.text(context, "Kurulum izni gerekli", 18f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 10) }
        )
        val msg = RuzgarUi.text(
            context,
            "RuzgarMC'nin kendi güncellemesini kurabilmesi için bu kaynaktan uygulama yüklemeye izin ver.\n\nAyarlar açıldığında 'Bu kaynaktan izin ver' seçeneğini aç, sonra geri dön ve Güncelle'ye tekrar dokun.",
            13f,
            RuzgarUi.TEXT_SOFT
        ).apply { setLineSpacing(RuzgarUi.dpf(context, 2f), 1f) }
        card.addView(
            msg,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 8) }
        )
        addDialogButtons(card, context, "Vazgeç", { dialog.dismiss() }, "Ayarları Aç") {
            dialog.dismiss()
            openInstallPermissionSettings(context)
        }
        attachCard(dialog, context, card, true)
    }

    private fun openInstallPermissionSettings(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)
            )
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName)
                )
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "Ayarlar açılamadı", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun statCell(context: Context, label: String, value: TextView): LinearLayout {
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                RuzgarUi.dp(context, 10),
                RuzgarUi.dp(context, 8),
                RuzgarUi.dp(context, 10),
                RuzgarUi.dp(context, 8)
            )
            background = RuzgarUi.rounded(
                Color.parseColor("#12FFFFFF"),
                RuzgarUi.dpf(context, 12f),
                RuzgarUi.dp(context, 1),
                Color.parseColor("#1FFFFFFF")
            )
        }
        cell.addView(RuzgarUi.text(context, label, 10f, RuzgarUi.TEXT_FAINT, true))
        cell.addView(
            value,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 3) }
        )
        return cell
    }

    private fun startDownload(context: Context, update: RuzgarUpdateInfo) {
        if (!isAlive(context)) return
        val appContext = context.applicationContext
        val dialog = newOverlayDialog(context, false)
        val card = dialogCard(context)
        card.addView(RuzgarUi.text(context, "Güncelleme indiriliyor", 18f, RuzgarUi.TEXT_PRIMARY, true))
        val subtitle = RuzgarUi.text(
            context,
            "RuzgarMC v${update.versionName} • ${update.asset.name}",
            11.5f,
            RuzgarUi.TEXT_MUTED
        ).apply { maxLines = 1 }
        card.addView(
            subtitle,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 4) }
        )
        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            this.progress = 0
            progressTintList = ColorStateList.valueOf(RuzgarUi.NEON_CYAN)
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"))
        }
        card.addView(
            progress,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                RuzgarUi.dp(context, 10)
            ).apply { topMargin = RuzgarUi.dp(context, 16) }
        )
        val status = RuzgarUi.text(context, "Bağlanılıyor…", 12f, RuzgarUi.TEXT_MUTED)
        card.addView(
            status,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 8) }
        )

        // Hiz / gecen sure / kalan sure / indirilen miktar
        val speedValue = RuzgarUi.text(context, "—", 13f, RuzgarUi.TEXT_PRIMARY, true).apply { maxLines = 1 }
        val elapsedValue = RuzgarUi.text(context, "00:00", 13f, RuzgarUi.TEXT_PRIMARY, true).apply { maxLines = 1 }
        val etaValue = RuzgarUi.text(context, "Hesaplanıyor…", 13f, RuzgarUi.TEXT_PRIMARY, true).apply { maxLines = 1 }
        val doneValue = RuzgarUi.text(context, "—", 13f, RuzgarUi.TEXT_PRIMARY, true).apply { maxLines = 1 }
        val statRow1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        statRow1.addView(
            statCell(context, "HIZ", speedValue),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        statRow1.addView(
            statCell(context, "GEÇEN SÜRE", elapsedValue),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = RuzgarUi.dp(context, 8)
            }
        )
        val statRow2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        statRow2.addView(
            statCell(context, "KALAN SÜRE", etaValue),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        statRow2.addView(
            statCell(context, "İNDİRİLEN", doneValue),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = RuzgarUi.dp(context, 8)
            }
        )
        val stats = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        stats.addView(statRow1, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        stats.addView(
            statRow2,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 8) }
        )
        card.addView(
            stats,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 12) }
        )

        val cancelFlag = AtomicBoolean(false)
        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, RuzgarUi.dp(context, 14), 0, 0)
        }
        val cancelButton = RuzgarUi.pillButton(context, "İptal", false)
        buttonRow.addView(
            cancelButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                RuzgarUi.dp(context, 42)
            )
        )
        card.addView(
            buttonRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        attachCard(dialog, context, card, false)

        val startedAt = System.currentTimeMillis()
        val lastDone = AtomicLong(0L)
        val lastTotal = AtomicLong(if (update.asset.size > 0L) update.asset.size else 0L)
        val lastSpeed = AtomicLong(0L)
        val finished = AtomicBoolean(false)

        fun refreshStats() {
            val now = System.currentTimeMillis()
            val elapsedMs = (now - startedAt).coerceAtLeast(0L)
            elapsedValue.text = formatClock(elapsedMs)
            val done = lastDone.get()
            val total = lastTotal.get()
            val speed = lastSpeed.get()
            speedValue.text = when {
                speed > 0L -> formatSpeed(speed)
                done > 0L -> "Ölçülüyor…"
                else -> "—"
            }
            etaValue.text = when {
                total > 0L && done >= total -> "Bitti"
                speed > 0L && total > done -> "~" + formatDuration(((total - done) / speed.toDouble()).toLong())
                else -> "Hesaplanıyor…"
            }
            doneValue.text = if (total > 0L) {
                formatSize(done) + " / " + formatSize(total)
            } else {
                formatSize(done)
            }
        }

        val ticker = object : Runnable {
            override fun run() {
                if (!dialog.isShowing || finished.get()) return
                refreshStats()
                mainHandler.postDelayed(this, 500L)
            }
        }
        mainHandler.postDelayed(ticker, 500L)
        dialog.setOnDismissListener {
            mainHandler.removeCallbacks(ticker)
        }
        cancelButton.setOnClickListener {
            cancelFlag.set(true)
            finished.set(true)
            mainHandler.removeCallbacks(ticker)
            dialog.dismiss()
            runCatching {
                File(appContext.cacheDir, "ruzgar_update").listFiles()?.forEach { it.delete() }
            }
        }
        Thread {
            try {
                val apk = downloadApk(appContext, update, cancelFlag) { percent, done, total ->
                    val elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    lastDone.set(done)
                    if (total > 0L) lastTotal.set(total)
                    if (elapsedMs >= 400L) {
                        lastSpeed.set((done * 1000.0 / elapsedMs).toLong())
                    }
                    mainHandler.post {
                        if (!dialog.isShowing) return@post
                        if (percent >= 0) progress.progress = percent.coerceIn(0, 100)
                        status.text = if (percent >= 0) "İndiriliyor…  %$percent" else "Bağlanılıyor…"
                        refreshStats()
                    }
                }
                if (cancelFlag.get()) return@Thread
                finished.set(true)
                mainHandler.post {
                    mainHandler.removeCallbacks(ticker)
                    if (dialog.isShowing) dialog.dismiss()
                    showReadyToInstallDialog(context, update, apk)
                }
            } catch (e: Exception) {
                if (cancelFlag.get()) return@Thread
                finished.set(true)
                mainHandler.post {
                    mainHandler.removeCallbacks(ticker)
                    if (dialog.isShowing) dialog.dismiss()
                    showMessageDialog(
                        context,
                        "İndirme başarısız",
                        (e.message ?: "Bilinmeyen hata") +
                            "\n\nİnternet bağlantını kontrol edip tekrar dene ya da sürümler sayfasından indir."
                    )
                }
            }
        }.start()
    }

    private fun showReadyToInstallDialog(context: Context, update: RuzgarUpdateInfo, apk: File) {
        if (!isAlive(context)) return
        val dialog = newOverlayDialog(context, true)
        val card = dialogCard(context)
        card.addView(RuzgarUi.chipView(context, "HAZIR", RuzgarUi.withAlpha(RuzgarUi.NEON_GREEN, 0x33), RuzgarUi.NEON_GREEN, 10f))
        card.addView(
            RuzgarUi.text(context, "İndirme tamamlandı", 18f, RuzgarUi.TEXT_PRIMARY, true),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 10) }
        )
        val msg = RuzgarUi.text(
            context,
            "RuzgarMC v${update.versionName} kuruluma hazır. Açılan kurulum ekranında 'Yükle'ye dokun; kurulum bitince uygulama yeniden başlar.",
            13f,
            RuzgarUi.TEXT_SOFT
        ).apply { setLineSpacing(RuzgarUi.dpf(context, 2f), 1f) }
        card.addView(
            msg,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = RuzgarUi.dp(context, 8) }
        )
        addDialogButtons(card, context, "Kapat", { dialog.dismiss() }, "Kur") {
            dialog.dismiss()
            installApk(context, apk)
        }
        attachCard(dialog, context, card, true)
        installApk(context, apk)
    }

    private fun installApk(context: Context, apk: File) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".provider",
                apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Kurulum başlatılamadı: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun downloadApk(
        context: Context,
        update: RuzgarUpdateInfo,
        cancelFlag: AtomicBoolean,
        onProgress: (Int, Long, Long) -> Unit
    ): File {
        val dir = File(context.cacheDir, "ruzgar_update")
        if (dir.exists()) {
            dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        } else {
            dir.mkdirs()
        }
        val rawName = update.asset.name.ifBlank { APK_PREFIX + update.versionName + ".apk" }
        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, safeName)
        val part = File(dir, "$safeName.part")
        val conn = (URL(update.asset.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "RuzgarMC-Android")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("İndirme sunucusu hata döndürdü (HTTP $code)")
            val total = if (conn.contentLengthLong > 0L) conn.contentLengthLong else update.asset.size
            var done = 0L
            var lastPercent = -2
            var lastEmit = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelFlag.get()) throw IOException("İptal edildi")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        done += read
                        val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else -1
                        val now = System.currentTimeMillis()
                        if (pct != lastPercent || now - lastEmit > 250L) {
                            lastPercent = pct
                            lastEmit = now
                            onProgress(pct, done, total)
                        }
                    }
                    out.flush()
                }
            }
            if (done <= 0L) throw IOException("Boş dosya indirildi")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            return target
        } finally {
            conn.disconnect()
            if (part.exists()) part.delete()
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.forLanguageTag("tr-TR"), "%.0f KB", kb)
        return String.format(Locale.forLanguageTag("tr-TR"), "%.1f MB", kb / 1024.0)
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "—"
        val tr = Locale.forLanguageTag("tr-TR")
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(tr, "%.0f KB/sn", kb)
        return String.format(tr, "%.1f MB/sn", kb / 1024.0)
    }

    private fun formatClock(elapsedMs: Long): String {
        val total = (elapsedMs / 1000L).coerceAtLeast(0L)
        val m = total / 60L
        val s = total % 60L
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    private fun formatDuration(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0L)
        if (s < 60L) return "$s sn"
        val m = s / 60L
        val r = s % 60L
        if (m < 60L) return "$m dk " + String.format(Locale.US, "%02d", r) + " sn"
        val h = m / 60L
        val mm = m % 60L
        return "$h sa " + String.format(Locale.US, "%02d", mm) + " dk"
    }

    private fun isAlive(context: Context): Boolean =
        context !is Activity || (!context.isFinishing && !context.isDestroyed)

    private fun newOverlayDialog(context: Context, cancelable: Boolean): Dialog =
        Dialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(cancelable)
            setCanceledOnTouchOutside(cancelable)
        }

    private fun dialogCard(context: Context): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                RuzgarUi.dp(context, 20),
                RuzgarUi.dp(context, 18),
                RuzgarUi.dp(context, 20),
                RuzgarUi.dp(context, 16)
            )
            background = RuzgarUi.gradient(
                intArrayOf(Color.parseColor("#231640"), Color.parseColor("#170E2C")),
                RuzgarUi.dpf(context, 24f),
                RuzgarUi.dp(context, 1),
                Color.parseColor("#66A855F7"),
                GradientDrawable.Orientation.TL_BR
            )
            elevation = RuzgarUi.dpf(context, 14f)
        }

    private fun addDialogButtons(
        card: LinearLayout,
        context: Context,
        negative: String?,
        onNegative: (() -> Unit)?,
        positive: String,
        onPositive: () -> Unit
    ) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, RuzgarUi.dp(context, 16), 0, 0)
        }
        if (negative != null) {
            val neg = RuzgarUi.pillButton(context, negative, false)
            neg.setOnClickListener { onNegative?.invoke() }
            row.addView(
                neg,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    RuzgarUi.dp(context, 42)
                ).apply { marginEnd = RuzgarUi.dp(context, 8) }
            )
        }
        val pos = RuzgarUi.pillButton(context, positive, true)
        pos.setOnClickListener { onPositive() }
        row.addView(
            pos,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                RuzgarUi.dp(context, 42)
            )
        )
        card.addView(
            row,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun attachCard(dialog: Dialog, context: Context, card: View, cancelable: Boolean) {
        val root = FrameLayout(context).apply {
            setPadding(
                RuzgarUi.dp(context, 24),
                RuzgarUi.dp(context, 24),
                RuzgarUi.dp(context, 24),
                RuzgarUi.dp(context, 24)
            )
            setOnClickListener { if (cancelable) dialog.dismiss() }
        }
        card.setOnClickListener { }
        root.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        dialog.setContentView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        try {
            dialog.show()
        } catch (_: Exception) {
            return
        }
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.72f)
        }
    }
}
