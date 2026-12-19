package ru.franh.modemmon.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Единая точка исходящих запросов к роутеру: привязка к Wi-Fi и правила канала.
 *
 * - Открытый HTTP — только в локальную сеть: пароль и токен иначе идут открытым
 *   текстом через чужую сеть. Для интернета — только https.
 * - HTTPS — сертификат роутера закрепляется при первом входе ([TlsPins]) и сверяется дальше.
 * - «Только через Wi-Fi»: когда на телефоне включён VPN (Tailscale), обычный запрос
 *   уходит в туннель и до 192.168.2.1 не доходит. С флагом берём именно Wi-Fi-сеть.
 */
object RouterNet {

    @Volatile
    private var wifiOnly: Boolean = false

    @Volatile
    private var appContext: Context? = null

    /** Вызывается один раз при старте приложения. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun setWifiOnly(enabled: Boolean) {
        wifiOnly = enabled
    }

    fun open(url: URL): HttpURLConnection {
        if (!isLan(url)) {
            throw IOException(NOT_LAN)
        }
        val conn = raw(url)
        if (conn is HttpsURLConnection) TlsPins.apply(appContext, conn)
        return conn
    }

    private fun raw(url: URL): HttpURLConnection {
        val ctx = appContext
        if (!wifiOnly || ctx == null) return url.openConnection() as HttpURLConnection
        val wifi = wifi(ctx)
            ?: throw IOException("Wi-Fi не подключён — выключите «Только через Wi-Fi роутера»")
        return wifi.openConnection(url) as HttpURLConnection
    }

    private fun wifi(context: Context): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net) ?: return@firstOrNull false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }
    }

    /** https — куда угодно; http — только локальная сеть (адрес или локальное имя). */
    fun isLan(url: URL): Boolean {
        val p = url.protocol.lowercase()
        if (p == "https") return true
        if (p != "http") return false
        return isLanHost(url.host)
    }

    fun isLanHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase() ?: return false
        if (h.isEmpty()) return false
        if (h.contains(':')) {
            // Буквальный IPv6-адрес (двоеточие — не имя, поиска в DNS не будет)
            val a = runCatching { InetAddress.getByName(h) }.getOrNull() ?: return false
            val b = a.address
            val ula = b.isNotEmpty() && (b[0].toInt() and 0xFE) == 0xFC
            return a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || ula
        }
        val m = V4.matchEntire(h)
        if (m != null) {
            val o = m.groupValues.drop(1).map { it.toInt() }
            if (o.any { it > 255 }) return false
            val (a, b) = o[0] to o[1]
            return a == 10 || a == 127 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254) ||
                (a == 100 && b in 64..127) // CGNAT: Tailscale и другие VPN до роутера
        }
        // Имя без точки (openwrt, router) — локальное; с точкой — только домашние суффиксы
        return !h.contains('.') || LOCAL_SUFFIXES.any { h.endsWith(it) }
    }

    const val NOT_LAN =
        "По HTTP пароль можно отправлять только в локальную сеть. Для доступа через интернет используйте https://"

    private val V4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    private val LOCAL_SUFFIXES = listOf(
        ".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain", ".ts.net"
    )
}

/**
 * Закрепление сертификата роутера (TOFU): при первом входе по https отпечаток
 * сертификата запоминается, дальше соединение принимается только с ним.
 * Сертификат роутера обычно самоподписанный — имя в нём не сверяем, только отпечаток.
 * Изменение отпечатка = роутер перепрошит либо это уже другой компьютер: соединение не открывается.
 */
object TlsPins {

    private const val FILE = "modemmon_pins"

    fun fingerprint(context: Context, host: String, port: Int): String? =
        prefs(context).getString(key(host, port), null)

    fun apply(context: Context?, conn: HttpsURLConnection) {
        val ctx = context ?: return
        val k = key(conn.url.host, conn.url.port)
        val pinned = prefs(ctx).getString(k, null)
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                throw CertificateException("client auth is not used")
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val fp = sha256(chain.firstOrNull()?.encoded ?: throw CertificateException("no certificate"))
                when (pinned) {
                    null -> prefs(ctx).edit().putString(k, fp).apply() // первое подключение: закрепляем
                    fp -> Unit
                    else -> throw CertificateException("Сертификат роутера изменился")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, arrayOf<TrustManager>(tm), null)
        conn.sslSocketFactory = ssl.socketFactory
        conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
    }

    /** Снять все закрепления (роутер перепрошит, сертификат выпущен заново). */
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun key(host: String, port: Int) =
        host.lowercase() + ":" + if (port <= 0) 443 else port

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun sha256(der: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(der)
            .joinToString("") { "%02X".format(it) }
}
