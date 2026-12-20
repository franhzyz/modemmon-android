package ru.franh.modemmon.vm

import ru.franh.modemmon.util.L10n

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import ru.franh.modemmon.data.Actions
import ru.franh.modemmon.data.DemoSource
import ru.franh.modemmon.data.EngineSource
import ru.franh.modemmon.data.EngineSpeedTest
import ru.franh.modemmon.data.MedveModem
import ru.franh.modemmon.data.ModemApi
import ru.franh.modemmon.data.ModemSnapshot
import ru.franh.modemmon.data.Network
import ru.franh.modemmon.data.Prefs
import ru.franh.modemmon.data.Profiles
import ru.franh.modemmon.data.RouterProfile
import ru.franh.modemmon.data.Routes
import ru.franh.modemmon.data.Uplink
import ru.franh.modemmon.data.Settings
import ru.franh.modemmon.data.SystemInfo
import ru.franh.modemmon.data.Ubus
import ru.franh.modemmon.data.UciConfig
import ru.franh.modemmon.data.Wifi
import ru.franh.modemmon.data.Vpn
import ru.franh.modemmon.util.Metric

enum class Trend { UP, FLAT, DOWN }

/** Состояние канала управления (ubus). */
data class UbusState(
    val busy: Boolean = false,
    val message: String? = null,
    val ok: Boolean = false,
    val connected: Boolean = false
)

/** Состояние экрана «Модем»: список устройств, AT-консоль, диапазоны. */
data class ModemUiState(
    val devices: List<MedveModem.Device> = emptyList(),
    val selectedId: String? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val radio: MedveModem.RadioInfo? = null,
    val radioError: String? = null,
    /** Черновик выбранных диапазонов; null — редактирование не начато. */
    val bandsDraft: Set<String>? = null,
    val radioBusy: Boolean = false,
    val changeState: String? = null,
    val atOutput: List<String> = emptyList(),
    val atBusy: Boolean = false,
    val history: List<String> = emptyList()
) {
    val selected: MedveModem.Device?
        get() = devices.firstOrNull { it.id == selectedId }
}

/** Состояние SMS и USSD выбранного модема. */
data class SmsUiState(
    val messages: List<MedveModem.Sms> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val ussdState: String = "idle",
    val ussdReply: String? = null,
    val ussdBusy: Boolean = false,
    val sendResult: String? = null
)

/** Состояние сетевого экрана. */
data class NetUiState(
    val ifaces: List<Network.Iface> = emptyList(),
    val leases: List<Network.Lease> = emptyList(),
    val log: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val pingOut: String? = null,
    val pingBusy: Boolean = false,
    val uplink: Uplink.State? = null,
    /** Устройство → код ответа generate_204 (204 = интернет есть). */
    val probes: Map<String, String> = emptyMap(),
    val uplinkBusy: Boolean = false
)

/** Состояние системных экранов. */
data class SysUiState(
    val packages: List<Pair<String, String>> = emptyList(),
    val services: List<Triple<String, Boolean, Int>> = emptyList(),
    val leds: List<String> = emptyList(),
    val processes: List<String> = emptyList(),
    val cpu: String? = null,
    val cpuModel: String? = null,
    val cpuCores: List<Float> = emptyList(),
    val cpuMaxMhz: Float = 0f,
    val cpuGovernor: String? = null,
    val crontab: String? = null,
    val wifi: List<String> = emptyList(),
    val wifiClients: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val actionResult: String? = null,
    /** Вывод произвольной команды (маршруты, firewall, wg, каналы). */
    val execOut: String? = null,
    val execTitle: String? = null,
    /** Сводка для экрана «Обзор». */
    val overview: List<Pair<String, String>> = emptyList(),
    val ramPercent: Int? = null,
    val loadPercent: Int? = null,
    val cores: Int = 0,
    val uptimeText: String? = null,
    val ramText: String? = null,
    val routerTemp: Double? = null,
    val modemTemp: Double? = null
)

/** Состояние экрана UCI-конфига. */
data class ConfigUiState(
    val name: String? = null,
    val sections: List<UciConfig.Section> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val service: SystemInfo.ServiceStatus? = null
)

/** Состояние анализа каналов. */
data class ScanUiState(
    val aps: List<Wifi.Ap> = emptyList(),
    val device: String? = null,
    val loading: Boolean = false,
    val error: String? = null
)

/** Состояние экрана туннелей. */
data class VpnUiState(
    val kind: String = "",
    val instances: List<Vpn.Instance> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

/** Состояние экрана маршрутов. */
data class RoutesUiState(
    val routes: List<Routes.Route> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

/** Состояние экрана резервных копий. */
data class BackupUiState(
    val files: List<Pair<String, Long>> = emptyList(),
    val loading: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

/** Радиомодуль: параметры точки и её клиенты. */
data class WifiRadio(
    val device: String,
    val info: Wifi.RadioInfo?,
    val clients: List<Wifi.Client>
)

/** Состояние экрана Wireless. */
data class WifiUiState(
    val radios: List<WifiRadio> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

/** Одна строка терминала: команда, вывод, ошибка или служебная пометка. */
data class TermLine(
    val text: String,
    val isInput: Boolean = false,
    val isError: Boolean = false,
    val isMeta: Boolean = false
)

/** Состояние фронтендного терминала. */
data class TermUiState(
    val lines: List<TermLine> = emptyList(),
    val busy: Boolean = false,
    val cwd: String = "/",
    /** Команда запущена на роутере и пишет вывод; доступна кнопка «Стоп». */
    val streaming: Boolean = false,
    /** PID фонового процесса на роутере (для «Стоп»). */
    val pid: Int = 0
)

/** Состояние встроенного редактора файлов роутера. */
data class FileEditUiState(
    val open: Boolean = false,
    val path: String = "",
    val content: String = "",
    val original: String = "",
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val aclDenied: Boolean = false
) {
    val dirty: Boolean get() = content != original
}

/** Настройка меню (как в RouteriCh): скрытые разделы + нижняя панель. */
data class MenuUiState(
    val hidden: Set<String> = emptySet(),
    val bottom: List<String> = DEFAULT_BOTTOM
) {
    companion object {
        /** Нижняя панель по умолчанию: 4 слота. */
        val DEFAULT_BOTTOM = listOf("app", "overview", "clients", "system")
    }
}

/** Цель Wake-on-LAN. */
data class WolTarget(val name: String, val mac: String)

/** Состояние Wake-on-LAN. */
data class WolUiState(
    val targets: List<WolTarget> = emptyList(),
    val iface: String = "br-lan",
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

data class UiState(
    val settings: Settings = Settings(),
    val snap: ModemSnapshot? = null,
    val history: Map<Metric, List<Float>> = emptyMap(),
    val peaks: Map<Metric, Double> = emptyMap(),
    val trend: Trend = Trend.FLAT,
    val updatedAt: Long = 0L,
    val polling: Boolean = true,
    val testResult: String? = null,
    val profiles: List<RouterProfile> = emptyList(),
    val activeProfileId: String? = null,
    val ubus: UbusState = UbusState(),
    val modem: ModemUiState = ModemUiState(),
    val sms: SmsUiState = SmsUiState(),
    val net: NetUiState = NetUiState(),
    val sys: SysUiState = SysUiState(),
    val cfg: ConfigUiState = ConfigUiState(),
    val scan: ScanUiState = ScanUiState(),
    val vpn: VpnUiState = VpnUiState(),
    val routes: RoutesUiState = RoutesUiState(),
    val backup: BackupUiState = BackupUiState(),
    val wifi2: WifiUiState = WifiUiState(),
    val term: TermUiState = TermUiState(),
    val fileEdit: FileEditUiState = FileEditUiState(),
    val wol: WolUiState = WolUiState(),
    val menu: MenuUiState = MenuUiState(),
    /** Права текущего входа в роутер. */
    val access: Access = Access()
)

/**
 * Права текущего входа. Основной вход — `medvemodem-app` (его создаёт карточка LuCI
 * «Приложение на телефоне»): только модем, без shell и файлов. Режим администратора
 * (root) включается пользователем явно и даёт всё остальное.
 */
data class Access(
    val user: String = "",
    /** Вход с полными правами (root): терминал, сеть, файлы, службы. */
    val admin: Boolean = false,
    /**
     * Этому входу rpcd разрешает запускать команды. У root это право даёт группа
     * modemmon-admin из пакета modem-telemetry; без пакета разделы администратора без данных.
     */
    val shell: Boolean = false,
    /** Вход разрешает AT-консоль (галочка «Разрешить AT-команды» в LuCI либо администратор). */
    val atAllowed: Boolean = false,
    /** Вход читает данные модема (группа medvemodem-app либо администратор). */
    val modemData: Boolean = false,
    /** Пароль входа сохранён в профиле — шифром Android Keystore. */
    val savedPassword: Boolean = false,
    /** Адрес открыт по http://: пароль идёт по сети открытым текстом. */
    val plainHttp: Boolean = false
) {
    val engine: Boolean get() = admin || modemData
}

/** Версия формата кода LuCI «Приложение на телефоне»; другая не принимается молча. */
const val APP_CODE_VERSION = 1

/** mmterm приходит только пакетом OpenWrt (modem-telemetry): приложение ничего не кладёт и не удаляет на роутере. */
const val MMTERM = "/usr/libexec/modemmon/mmterm"

/** Сеанс mmterm на роутере: вывод, pid, текущая папка; команда для запуска — cmd.in. */
const val MMTERM_DIR = "/tmp/.mmterm"

/**
 * Запуск команды терминала без mmterm: скрипт уже лежит в /tmp/.mm_cmd (его пишет rpcd,
 * см. SystemInfo.writeFileB64 — утилиты base64 на роутере может не быть). Команда выполняется
 * в фоне с выводом в /tmp/.mm_term_out, PID — в /tmp/.mm_pid; вызов печатает __PID=<число>.
 * Задача стартует внутри под-оболочки: запущенная напрямую, она держит каналы rpcd, и вызов
 * виснет до таймаута (30 с).
 */
internal fun termFallbackRunner(): String =
    "rm -f /tmp/.mm_term_out /tmp/.mm_pid; " +
        "( /bin/sh /tmp/.mm_cmd > /tmp/.mm_term_out 2>&1 < /dev/null & echo \$! > /tmp/.mm_pid ) ; " +
        "echo __PID=\$(cat /tmp/.mm_pid 2>/dev/null)"

/** Права входа из ответа login: администратор (полный доступ), AT-консоль и данные модема. */
fun accessOf(user: String, acls: JSONObject?): Access {
    val admin = Ubus.grantsAll(acls) || (acls == null && user == "root")
    val groups = acls?.optJSONObject("access-group")
    val methods = acls?.optJSONObject("ubus")?.optJSONArray("medvemodem")
        ?.let { a -> (0 until a.length()).map { a.optString(it) } }
        .orEmpty()
    return Access(
        user = user,
        admin = admin,
        // старый rpcd не возвращает acls — считаем, что root там может всё
        shell = if (acls == null) user == "root" else Ubus.allowsExec(acls, "/bin/sh"),
        atAllowed = admin || groups?.has(Ubus.GROUP_AT) == true || "at_command" in methods,
        modemData = admin || groups?.has(Ubus.GROUP_APP) == true || "device" in methods
    )
}

/** Частые команды для чипов терминала. */
val TERM_PRESETS = listOf(
    "ubus call medvemodem uplink",
    "logread | tail -n 50",
    "ip route show default",
    "ifup mm0",
    "apk info medvemodem",
    "uci show medvemodem",
    "df -h",
    "free",
    "uptime",
    "ps w",
    "curl --interface wwan0 http://connectivitycheck.gstatic.com/generate_204 -w '%{http_code}'",
    "cat /sys/class/thermal/thermal_zone*/temp"
)

class ModemViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)

    init {
        ru.franh.modemmon.data.RouterNet.init(app)
        ru.franh.modemmon.util.L10n.lang = prefs.load().lang
    }
    private val profilesRepo = Profiles(app)

    // Хранилища фич, которые грузятся в init — объявлены до init-блока.
    private val wolPrefs = app.getSharedPreferences("modemmon_wol", Context.MODE_PRIVATE)
    private val menuPrefs = app.getSharedPreferences("modemmon_menu", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        UiState(
            settings = prefs.load(),
            profiles = profilesRepo.list(),
            activeProfileId = profilesRepo.activeId()
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Токен ubus: только в памяти процесса, на диск не пишется. */
    private var ubusToken: String? = null

    /** Логин и пароль текущего входа: только в памяти процесса (для тихого повторного входа). */
    private var currentUser: String? = null
    private var currentPass: String? = null

    /** Номер попытки входа: применяется результат только последней, поздний ответ прежней ничего не меняет. */
    private var loginSeq = 0

    /** В этой сессии уже был успешный вызов: отказ значит «сессия умерла», а не «нет прав». */
    private var sessionGood = false

    /** Методы, в которых этому входу отказано: повторного входа из-за них не делаем. */
    private val deniedCalls = mutableSetOf<String>()
    private var reloginBusy = false
    private var pollTick = 0
    private var speedKey: String? = null

    private val buffers = mutableMapOf<Metric, ArrayDeque<Float>>()
    private val maxPoints = 120
    private var job: Job? = null

    init {
        startPolling()
        loadWol()
        loadMenu()
        // Прежние версии держали пароль открытым текстом в настройках: переносим в Keystore.
        val start = _state.value.settings
        profilesRepo.migrateLegacy(start.baseUrl)?.let {
            _state.value = _state.value.copy(
                profiles = profilesRepo.list(),
                activeProfileId = profilesRepo.activeId()
            )
        }
        // Пароль профиля сохранён (шифром Keystore) — входим сразу, без ручного ввода.
        activeProfile(start.baseUrl)?.takeIf { it.hasPassword }?.let { p ->
            p.password()?.let { pass ->
                login(start.baseUrl, p.user, pass, remember = false, silent = true)
            }
        }
    }

    fun startPolling() {
        job?.cancel()
        job = viewModelScope.launch {
            while (isActive) {
                val s = _state.value.settings
                if (_state.value.polling) poll(s)
                delay(s.intervalMs.coerceIn(500, 30_000).toLong())
            }
        }
    }

    private suspend fun poll(settings: Settings) {
        val snap = withContext(Dispatchers.IO) { fetch(settings) }
        push(snap)
    }

    /**
     * Снимок модема — из движка MedveModem по входу приложения (device / cells /
     * signal_history): без CGI и без root. Без входа остаётся закрытый токеном CGI;
     * анонимно данные модема с роутера не читаются.
     */
    private fun fetch(settings: Settings): ModemSnapshot {
        if (settings.demo) return DemoSource.next()
        val base = settings.baseUrl
        val token = ubusToken
        val id = _state.value.modem.selectedId
        if (token != null) {
            if (id == null) return ModemSnapshot.offline(needModemText())
            pollTick++
            var r = EngineSource.snapshot(
                base, token, id,
                withCells = true,
                withHistory = pollTick % 10 == 0
            )
            if (r.denied && sessionGood && reloginSync()) {
                r = EngineSource.snapshot(
                    base, ubusToken ?: token, id, withCells = true, withHistory = true
                )
            }
            return r.snap
        }
        val tok = activeProfile(base)?.token()
        return if (tok != null) ModemApi.fetch(settings.fullUrl, token = tok)
        else ModemSnapshot.offline(needLoginText())
    }

    private fun push(snap: ModemSnapshot) {
        val cur = _state.value
        val values = metricsOf(snap)
        values.forEach { (metric, v) ->
            if (v != null) {
                val buf = buffers.getOrPut(metric) { ArrayDeque() }
                buf.addLast(v.toFloat())
                while (buf.size > maxPoints) buf.removeFirst()
            }
        }
        val peaks = cur.peaks.toMutableMap()
        values.forEach { (metric, v) ->
            if (v != null) {
                val prev = peaks[metric]
                if (prev == null || v > prev) peaks[metric] = v
            }
        }
        val metric = Metric.byKey(cur.settings.metric)
        val trend = computeTrend(metric, cur.settings.metric)
        _state.value = cur.copy(
            snap = snap,
            history = buffers.mapValues { it.value.toList() },
            peaks = peaks,
            trend = trend,
            updatedAt = System.currentTimeMillis()
        )
    }

    /** Значение выбранной метрики с учётом 5G: для NR берём NR-метрики, если есть. */
    fun valueOf(snap: ModemSnapshot?, metric: Metric): Double? {
        if (snap == null) return null
        val nr = snap.nr
        val lte = snap.lte
        return when (metric) {
            Metric.SINR -> nr.sinr ?: lte.sinr
            Metric.RSRP -> nr.rsrp ?: lte.rsrp
            Metric.RSRQ -> nr.rsrq ?: lte.rsrq
            Metric.RSSI -> lte.rssi ?: nr.rssi
        }
    }

    private fun metricsOf(snap: ModemSnapshot): Map<Metric, Double?> = mapOf(
        Metric.SINR to (snap.nr.sinr ?: snap.lte.sinr),
        Metric.RSRP to (snap.nr.rsrp ?: snap.lte.rsrp),
        Metric.RSRQ to (snap.nr.rsrq ?: snap.lte.rsrq),
        Metric.RSSI to (snap.lte.rssi ?: snap.nr.rssi)
    )

    private fun computeTrend(metric: Metric, key: String): Trend {
        val buf = buffers[metric] ?: return Trend.FLAT
        if (buf.size < 6) return Trend.FLAT
        val list = buf.toList()
        val recent = list.takeLast(2).average()
        val before = list.dropLast(2).takeLast(3).average()
        val diff = recent - before
        val hysteresis = when (metric) {
            Metric.SINR -> 1.0
            Metric.RSRP -> 1.5
            Metric.RSRQ -> 0.6
            Metric.RSSI -> 1.5
        }
        return when {
            diff > hysteresis -> Trend.UP
            diff < -hysteresis -> Trend.DOWN
            else -> Trend.FLAT
        }
    }

    fun updateSettings(new: Settings) {
        val old = _state.value.settings
        val restart = new.intervalMs != old.intervalMs ||
            new.demo != old.demo ||
            new.baseUrl != old.baseUrl ||
            new.path != old.path
        prefs.save(new)
        ru.franh.modemmon.util.L10n.lang = new.lang
        _state.value = _state.value.copy(settings = new)
        if (restart) {
            if (new.demo != old.demo) resetPeaks()
            startPolling()
        }
    }

    fun resetPeaks() {
        buffers.clear()
        _state.value = _state.value.copy(
            history = emptyMap(),
            peaks = emptyMap(),
            trend = Trend.FLAT
        )
    }

    fun togglePolling() {
        _state.value = _state.value.copy(polling = !_state.value.polling)
    }

    fun test(url: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(testResult = L10n.s("Проверяю…", "Checking…"))
            val snap = withContext(Dispatchers.IO) {
                ModemApi.fetch(url, token = activeProfile(_state.value.settings.baseUrl)?.token())
            }
            val msg = if (snap.online) {
                "OK · ${snap.rat.ifBlank { "?" }} · ${snap.operator.ifBlank { "?" }}" +
                    if (snap.nr.sinr != null) " · NR SINR ${snap.nr.sinr}" else ""
            } else {
                "Ошибка: ${snap.error ?: L10n.s("нет данных", "no data")}"
            }
            _state.value = _state.value.copy(testResult = msg)
        }
    }

    fun clearTest() {
        _state.value = _state.value.copy(testResult = null)
    }

    // ---------- Профили роутеров ----------

    fun saveProfile(profile: RouterProfile) {
        profilesRepo.upsert(profile)
        _state.value = _state.value.copy(profiles = profilesRepo.list())
    }

    fun deleteProfile(id: String) {
        profilesRepo.remove(id)
        _state.value = _state.value.copy(
            profiles = profilesRepo.list(),
            activeProfileId = profilesRepo.activeId()
        )
    }

    private fun needLoginText() = L10n.s(
        "Нет входа в роутер. Откройте в LuCI: MedveModem → Настройки → Уведомления → «Приложение на телефоне» → «Включить доступ» и перенесите код в приложение.",
        "Not logged in to the router. In LuCI open MedveModem → Settings → Notifications → “Phone app” → enable access and bring the code into the app."
    )

    private fun needLoginShort() =
        L10n.s("Нет входа в роутер — войдите в разделе «Подключение»", "Not logged in to the router — sign in under “Connection”")

    private fun needModemText() =
        L10n.s("Модемы не найдены: MedveModem не запущен либо модем не воткнут", "No modems found: MedveModem is not running or the modem is not plugged in")

    /** Профиль активного роутера: по id, иначе по адресу. */
    fun activeProfile(baseUrl: String): RouterProfile? {
        val list = profilesRepo.list()
        profilesRepo.activeId()?.let { id -> list.firstOrNull { it.id == id } }?.let { return it }
        return list.firstOrNull { sameBase(it.baseUrl, baseUrl) }
    }

    private fun sameBase(a: String, b: String): Boolean =
        a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

    private fun isPlainHttp(base: String): Boolean = !base.trim().startsWith("https://", ignoreCase = true)

    /** Делает профиль активным: адрес подставляется в настройки, опрос перезапускается. */
    fun selectProfile(id: String) {
        val profile = profilesRepo.list().firstOrNull { it.id == id } ?: return
        profilesRepo.setActive(id)
        _state.value = _state.value.copy(activeProfileId = id)
        updateSettings(_state.value.settings.copy(baseUrl = profile.baseUrl))
        logoutInternal()
        profile.password()?.let { pass ->
            login(profile.baseUrl, profile.user, pass, remember = false, silent = true)
        }
    }

    // ---------- Вход в роутер (rpcd) ----------

    /**
     * Код из LuCI («Приложение на телефоне») — одна строка JSON:
     * {"medvemodem":1,"url":"http://192.168.1.1","user":"medvemodem-app","password":"…"}.
     * Возвращают (адрес, логин, пароль) либо текст отказа.
     */
    fun parseAppCode(raw: String): Triple<String, String, String>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            return null
        }
        val ver = o.opt("medvemodem")
        if (ver !is Number) return null
        if (ver.toInt() != APP_CODE_VERSION) {
            lastCodeError = L10n.s(
                "Код создан другой версией MedveModem (формат ${ver.toInt()}, ожидался $APP_CODE_VERSION). Обновите приложение или MedveModem на роутере.",
                "The code was made by another MedveModem version (format ${ver.toInt()}, expected $APP_CODE_VERSION). Update the app or MedveModem on the router."
            )
            return null
        }
        val url = (o.opt("url") as? String)?.trim().orEmpty()
        val user = (o.opt("user") as? String)?.trim().orEmpty()
        val pass = (o.opt("password") as? String) ?: ""
        if (url.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            lastCodeError = L10n.s(
                "В коде не хватает адреса, логина или пароля — перенесите код из LuCI целиком.",
                "The code lacks the address, login or password — copy the whole code from LuCI."
            )
            return null
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            lastCodeError = L10n.s("Адрес в коде должен начинаться с http:// или https://", "The address in the code must start with http:// or https://")
            return null
        }
        lastCodeError = null
        return Triple(url.trimEnd('/'), user, pass)
    }

    /** Почему последний код не принят; null — код в порядке. */
    var lastCodeError: String? = null
        private set

    /**
     * Вход в rpcd.
     * [admin] — пользователь подтвердил режим администратора (полные права роутера).
     * [remember] — хранить пароль в профиле роутера шифром Android Keystore.
     * Сам пароль в состоянии интерфейса не лежит — только в памяти процесса.
     */
    fun login(
        baseUrl: String,
        user: String,
        password: String,
        remember: Boolean,
        silent: Boolean = false,
        admin: Boolean = false
    ) {
        val base = baseUrl.trim().trimEnd('/')
        val seq = ++loginSeq
        viewModelScope.launch {
            if (!silent) {
                _state.value = _state.value.copy(ubus = UbusState(busy = true, message = L10n.s("Подключаюсь…", "Connecting…")))
            }
            val reply = withContext(Dispatchers.IO) { Ubus.login(base, user, password) }
            // Пока шёл запрос, начался другой вход (например, автоматический вход по сохранённому профилю
            // закончился отказом уже после входа по QR): поздний ответ прежней попытки новую сессию не трогает.
            if (seq != loginSeq) return@launch
            val token = reply.data?.optString("token").orEmpty()
            if (!reply.ok || token.isBlank()) {
                ubusToken = null
                currentPass = null
                currentUser = null
                sessionGood = false
                _state.value = _state.value.copy(
                    ubus = UbusState(
                        busy = false, ok = false, connected = false,
                        message = reply.error ?: L10n.s("rpcd не вернул токен сессии", "rpcd returned no session")
                    ),
                    access = Access(user = user, plainHttp = isPlainHttp(base))
                )
                return@launch
            }
            if (remember) rememberPassword(base, user, password, admin)
            openSession(token, base, user, password, reply.data?.optJSONObject("acls"))
        }
    }

    private fun openSession(token: String, base: String, user: String, password: String, acls: JSONObject?) {
        ubusToken = token
        currentUser = user
        currentPass = password
        sessionGood = false
        deniedCalls.clear()
        EngineSource.reset()
        termScriptMode = null
        val access = accessOf(user, acls).copy(
            savedPassword = activeProfile(base)?.hasPassword == true,
            plainHttp = isPlainHttp(base)
        )
        _state.value = _state.value.copy(
            ubus = UbusState(
                busy = false, ok = true, connected = true,
                message = L10n.s("Подключено", "Connected") + " · " +
                    if (access.admin) L10n.s("администратор", "administrator")
                    else L10n.s("только модем", "modem only")
            ),
            access = access,
            sms = SmsUiState()
        )
        if (access.modemData) loadDevices() else clearModem(EngineSource.NO_MODEM_ACCESS)
        // Файлы прежних версий (ACL modemmon, /usr/bin/mmterm) приложение больше не трогает:
        // их убирает скрипт установки пакета modem-telemetry — штатно, вместе с заменой.
    }

    private fun rememberPassword(base: String, user: String, password: String, admin: Boolean) {
        val existing = profilesRepo.list().firstOrNull { sameBase(it.baseUrl, base) }
        val p = (existing ?: RouterProfile(
            id = java.util.UUID.randomUUID().toString(),
            name = base.removePrefix("https://").removePrefix("http://"),
            baseUrl = base
        ))
            .copy(user = user, admin = admin || existing?.isAdmin == true)
            .withPassword(password)
        profilesRepo.upsert(p)
        if (profilesRepo.activeId() == null) profilesRepo.setActive(p.id)
        _state.value = _state.value.copy(
            profiles = profilesRepo.list(),
            activeProfileId = profilesRepo.activeId(),
            access = _state.value.access.copy(savedPassword = true)
        )
    }

    /** Пароль больше не хранить: шифр удаляется из профиля, текущая сессия живёт дальше. */
    fun forgetPassword() {
        val base = _state.value.settings.baseUrl
        val p = activeProfile(base) ?: return
        if (!p.hasPassword) return
        profilesRepo.upsert(p.withPassword(null))
        _state.value = _state.value.copy(
            profiles = profilesRepo.list(),
            access = _state.value.access.copy(savedPassword = false)
        )
    }

    fun ubusLogout() {
        val token = ubusToken
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            if (token != null) withContext(Dispatchers.IO) {
                // закрываем сессию и на роутере, а не только у себя
                runCatching {
                    Ubus.call(base, token, "session", "destroy", JSONObject().put("ubus_rpc_session", token))
                }
            }
            logoutInternal()
        }
    }

    private fun logoutInternal() {
        setAimActive(false)
        ubusToken = null
        currentUser = null
        currentPass = null
        sessionGood = false
        speedKey = null
        deniedCalls.clear()
        EngineSource.reset()
        termScriptMode = null
        _state.value = _state.value.copy(
            ubus = UbusState(),
            access = Access(plainHttp = isPlainHttp(_state.value.settings.baseUrl)),
            modem = ModemUiState(),
            sms = SmsUiState()
        )
    }

    /**
     * Вызов ubus с текущим токеном; используется экранами управления.
     * Сессия могла умереть (rpcd перезапускали, простой дольше 300 с) — тогда тихо
     * входим заново и повторяем один раз. «Нет прав» rpcd отвечает так же, поэтому
     * после одного повтора метод запоминается как недоступный этому входу.
     */
    fun ubusCall(
        obj: String,
        method: String,
        args: org.json.JSONObject? = null,
        onResult: (Ubus.Reply) -> Unit
    ) {
        if (ubusToken == null) {
            onResult(Ubus.Reply(null, needLoginShort(), 6, denied = true))
            return
        }
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            var reply = callOnce(base, obj, method, args)
            val key = "$obj.$method"
            if (reply.denied) {
                var retried = false
                if (sessionGood && key !in deniedCalls) {
                    retried = withContext(Dispatchers.IO) { reloginSync() }
                    if (retried) reply = callOnce(base, obj, method, args)
                }
                if (!reply.ok) deniedCalls += key
            }
            onResult(reply)
        }
    }

    private suspend fun callOnce(base: String, obj: String, method: String, args: org.json.JSONObject?): Ubus.Reply {
        val token = ubusToken
            ?: return Ubus.Reply(null, needLoginShort(), 6, denied = true)
        val r = withContext(Dispatchers.IO) { Ubus.call(base, token, obj, method, args) }
        if (r.ok) sessionGood = true
        return r
    }

    /** Повторный вход реквизитами из памяти. Вызывать из фонового потока. */
    private fun reloginSync(): Boolean {
        val pass = currentPass ?: return false
        val user = currentUser ?: return false
        if (reloginBusy) return false
        reloginBusy = true
        sessionGood = false
        try {
            val reply = Ubus.login(_state.value.settings.baseUrl, user, pass)
            val token = reply.data?.optString("token").orEmpty()
            if (!reply.ok || token.isBlank()) return false
            ubusToken = token
            return true
        } finally {
            reloginBusy = false
        }
    }

    private fun clearModem(error: String?) {
        _state.value = _state.value.copy(
            modem = ModemUiState(devices = emptyList(), selectedId = null, error = error)
        )
    }

    // ---------- Каналы: кто ведёт трафик, кто в резерве, кто отключён ----------

    /** Один канал интернета: модем движка (deviceId) или кабельный интерфейс (iface). */
    data class Channel(
        val metric: Int,
        val dev: String,
        val title: String,
        val carrying: Boolean,
        /** Отключён («Отключить» здесь или в LuCI): автозапуск выключен, движок его не трогает. */
        val paused: Boolean = false,
        /** С модемом можно действовать: воткнут и не приостановлен владельцем. */
        val actionable: Boolean = true,
        val deviceId: String? = null,
        val iface: String? = null,
        /** Модема нет в порту (вынут, отвалился по USB): движок помнит канал, сетевого устройства нет. */
        val absent: Boolean = false,
        /** Роль канала от движка (carrying, backup_ready, no_internet, checking, down…) — для подписи на плашке. */
        val role: String = ""
    )

    /**
     * Роли канала, через который идёт трафик, — как в самом движке (LuCI): обычный, «только белый список»
     * и подключённый, но без интернета. Остальные роли — резерв и его проверки.
     */
    private val carryingRoles = setOf("carrying", "limited", "limited_tunnel", "no_internet")

    /** Строковое поле, если оно есть: пустое и JSON null («null» строкой у optString) — это «нет значения». */
    private fun org.json.JSONObject.text(key: String): String? =
        optString(key).takeIf { it.isNotBlank() && it != "null" }

    /** Каналы из движка (medvemodem uplink): модемы и кабельные, с ролью и метрикой. */
    fun loadChannels(onDone: (List<Channel>, String?) -> Unit) {
        ubusCall("medvemodem", "uplink", org.json.JSONObject()) { reply ->
            if (!reply.ok) return@ubusCall onDone(emptyList(), reply.error)
            val d = reply.data ?: return@ubusCall onDone(emptyList(), L10n.s("Пустой ответ", "Empty answer"))
            val out = mutableListOf<Channel>()
            val paths = d.optJSONArray("paths") ?: JSONArray()
            for (i in 0 until paths.length()) {
                val p = paths.optJSONObject(i) ?: continue
                val id = p.text("device_id")
                // Сетевого устройства нет — модем вынут или отвалился по USB: канал остаётся в списке
                // (движок его знает), только без действий — иначе пользователь не увидит, что с модемом случилось
                val netdev = p.text("device")
                if (netdev == null && id == null) continue
                val devModem = _state.value.modem.devices.firstOrNull { it.id == id }
                val absent = netdev == null
                val role = p.text("role").orEmpty()
                out += Channel(
                    metric = p.optInt("metric", 0),
                    dev = netdev ?: id.orEmpty(),
                    title = devModem?.title?.takeIf { it.isNotBlank() }
                        ?: netdev?.let { ru.franh.modemmon.ui.devLabel(it) }
                        ?: p.text("name") ?: id.orEmpty(),
                    carrying = role in carryingRoles,
                    paused = devModem?.paused ?: false,
                    actionable = !absent && (devModem?.actionable ?: true),
                    deviceId = id,
                    absent = absent,
                    role = role
                )
            }
            val wired = d.optJSONArray("wired") ?: JSONArray()
            for (i in 0 until wired.length()) {
                val w = wired.optJSONObject(i) ?: continue
                val dev = w.text("device") ?: w.text("interface")
                if (dev == null) continue
                val role = w.text("role").orEmpty()
                out += Channel(
                    metric = w.optInt("metric", 0),
                    dev = dev,
                    title = ru.franh.modemmon.ui.devLabel(dev),
                    carrying = role in carryingRoles,
                    paused = role == "down",
                    iface = w.text("interface"),
                    role = role
                )
            }
            onDone(out.sortedBy { it.metric }, null)
        }
    }

    /**
     * Отключить или подключить один канал — как «Отключить / Подключить» в LuCI.
     * Модемы — connect {id, up} движка: опускается или поднимается только интерфейс этого
     * модема; отключённый движок больше не трогает, так что это не смена приоритета с резервом.
     * Кабельные — network.interface up/down (режим администратора). Метрики не меняются.
     */
    fun setChannel(target: Channel, up: Boolean, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) { setChannelIo(target, up) }
            onDone(err)
        }
    }

    private fun setChannelIo(target: Channel, up: Boolean): String? {
        val token = ubusToken ?: return needLoginShort()
        val base = _state.value.settings.baseUrl
        target.deviceId?.let { return MedveModem.connect(base, token, it, up) }
        if (!_state.value.access.admin) {
            return L10n.s(
                "Кабельный канал можно отключить или подключить только в режиме администратора",
                "A wired channel can be turned off or on in administrator mode only"
            )
        }
        val iface = target.iface ?: return L10n.s("У канала нет интерфейса", "The channel has no interface")
        return Actions.ifaceUpDown(base, token, iface, up)
    }

    /** Каналы, которые «Вести через этот» отключит: включённые и выше по приоритету, чем выбранный. */
    fun channelsToOff(target: Channel, all: List<Channel>): List<Channel> =
        all.filter { it.dev != target.dev && it.metric < target.metric && !it.paused && !it.absent }

    /**
     * Переключение в один тап — «Вести через этот»: подключает выбранный канал (если выключен),
     * затем отключает каналы с более высоким приоритетом — только их интерфейсы. Модемы — через
     * движок (connect), кабельные — network.interface up/down (режим администратора).
     * Это не смена приоритета с резервом: отключённые каналы не включатся сами, поэтому
     * действие идёт только после подтверждения. Метрики и сеть не трогаются.
     */
    fun switchChannel(target: Channel, all: List<Channel>, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) { switchChannelIo(target, all) }
            onDone(err)
        }
    }

    private fun switchChannelIo(target: Channel, all: List<Channel>): String? {
        val token = ubusToken ?: return needLoginShort()
        val base = _state.value.settings.baseUrl
        val toOff = channelsToOff(target, all)
        // кабельный канал и трогается, и поднимается только администратором — проверяем до того, что-либо менять
        val wired = toOff.firstOrNull { it.deviceId == null }
            ?: target.takeIf { it.deviceId == null && it.paused }
        if (wired != null && !_state.value.access.admin) {
            return L10n.s(
                "Канал «${wired.title}» кабельный: отключить или подключить его можно только в режиме администратора",
                "Channel “${wired.title}” is wired: it can be turned off or on in administrator mode only"
            )
        }
        if (!target.carrying) {
            val id = target.deviceId
            if (id != null) {
                MedveModem.connect(base, token, id, true)?.let { return it }
            } else if (target.paused) {
                val iface = target.iface ?: return L10n.s("У канала нет интерфейса", "The channel has no interface")
                Actions.ifaceUpDown(base, token, iface, true)?.let { return it }
            }
        }
        for (ch in toOff) {
            if (ch.deviceId != null) {
                MedveModem.connect(base, token, ch.deviceId, false)?.let { return it }
            } else {
                val iface = ch.iface ?: continue
                Actions.ifaceUpDown(base, token, iface, false)?.let { return it }
            }
        }
        return null
    }

    // ---------- Экран «Модем» ----------

    /** Обновляет список модемов и, если ничего не выбрано, берёт первый рабочий. */
    fun loadDevices() {
        val token = ubusToken ?: run {
            _state.value = _state.value.copy(
                modem = _state.value.modem.copy(error = L10n.s("Нет сессии — войдите в ubus", "No session — log in to ubus"))
            )
            return
        }
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(modem = _state.value.modem.copy(loading = true, error = null))
            val (list, err) = withContext(Dispatchers.IO) { MedveModem.devices(base, token) }
            val cur = _state.value.modem
            val keep = cur.selectedId?.takeIf { id -> list.any { it.id == id } }
            // По умолчанию берём рабочий модем с AT-портом: у HiLink его нет.
            val next = keep
                ?: list.firstOrNull { it.ok && it.ttyPorts.isNotEmpty() }?.id
                ?: list.firstOrNull { it.ok }?.id
                ?: list.firstOrNull()?.id
            _state.value = _state.value.copy(
                modem = cur.copy(devices = list, loading = false, error = err, selectedId = next)
            )
            if (next != null && next != cur.selectedId) loadRadio()
        }
    }

    fun selectDevice(id: String) {
        _state.value = _state.value.copy(
            modem = _state.value.modem.copy(
                selectedId = id, radio = null, radioError = null, atOutput = emptyList()
            )
        )
        loadRadio()
    }

    private fun loadRadio() {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            val (radio, err) = withContext(Dispatchers.IO) { MedveModem.radio(base, token, id) }
            val cur = _state.value.modem
            if (cur.selectedId != id) return@launch
            _state.value = _state.value.copy(
                modem = cur.copy(radio = radio, radioError = err)
            )
        }
    }

    /** Отправляет AT-команду выбранному модему. */
    fun sendAt(command: String) {
        val cmd = command.trim()
        if (cmd.isEmpty()) return
        val token = ubusToken ?: run {
            _state.value = _state.value.copy(
                modem = _state.value.modem.copy(atOutput = listOf(L10n.s("Нет сессии — войдите в ubus", "No session — log in to ubus")))
            )
            return
        }
        val id = _state.value.modem.selectedId ?: run {
            _state.value = _state.value.copy(
                modem = _state.value.modem.copy(atOutput = listOf(L10n.s("Сначала выберите модем", "Select a modem first")))
            )
            return
        }
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            val cur = _state.value.modem
            _state.value = _state.value.copy(modem = cur.copy(atBusy = true))
            val (reply, err) = withContext(Dispatchers.IO) {
                MedveModem.atCommand(base, token, id, cmd)
            }
            val lines = buildList {
                add("> $cmd")
                if (err != null) {
                    add(L10n.s("Ошибка: $err", "Error: $err"))
                } else if (reply != null) {
                    addAll(reply.lines)
                    add("[${reply.final.ifBlank { if (reply.ok) "OK" else "FAIL" }}] · ${reply.elapsedMs} мс · ${reply.port}")
                }
            }
            val m = _state.value.modem
            _state.value = _state.value.copy(
                modem = m.copy(
                    atBusy = false,
                    atOutput = m.atOutput + lines,
                    history = (listOf(cmd) + m.history).distinct().take(15)
                )
            )
        }
    }

    fun clearAtOutput() {
        _state.value = _state.value.copy(modem = _state.value.modem.copy(atOutput = emptyList()))
    }

    // ---------- SMS и USSD ----------

    fun loadSms() {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(sms = _state.value.sms.copy(loading = true, error = null))
            val (list, err) = withContext(Dispatchers.IO) { MedveModem.smsList(base, token, id) }
            _state.value = _state.value.copy(
                sms = _state.value.sms.copy(messages = list, loading = false, error = err)
            )
        }
    }

    fun sendSms(number: String, text: String) {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(sms = _state.value.sms.copy(sendResult = L10n.s("Отправляю…", "Sending…")))
            val err = withContext(Dispatchers.IO) {
                MedveModem.smsSend(base, token, id, number.trim(), text)
            }
            _state.value = _state.value.copy(
                sms = _state.value.sms.copy(sendResult = err ?: L10n.s("Отправлено", "Sent"))
            )
            if (err == null) loadSms()
        }
    }

    fun deleteSms(smsId: Int) {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) { MedveModem.smsDelete(base, token, id, smsId) }
            if (err == null) {
                val left = _state.value.sms.messages.filterNot { it.id == smsId }
                _state.value = _state.value.copy(sms = _state.value.sms.copy(messages = left))
            } else {
                _state.value = _state.value.copy(sms = _state.value.sms.copy(error = err))
            }
        }
    }

    fun sendUssd(code: String) {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                sms = _state.value.sms.copy(ussdBusy = true, ussdReply = null, error = null)
            )
            val (res, err) = withContext(Dispatchers.IO) { MedveModem.ussdStart(base, token, id, code.trim()) }
            _state.value = _state.value.copy(
                sms = _state.value.sms.copy(
                    ussdBusy = false,
                    ussdState = res?.state ?: "error",
                    ussdReply = res?.reply,
                    error = err
                )
            )
        }
    }

    fun refreshUssd() {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            val (res, err) = withContext(Dispatchers.IO) { MedveModem.ussdStatus(base, token, id) }
            _state.value = _state.value.copy(
                sms = _state.value.sms.copy(
                    ussdState = res?.state ?: _state.value.sms.ussdState,
                    ussdReply = res?.reply ?: _state.value.sms.ussdReply,
                    error = err
                )
            )
        }
    }

    // ---------- Диапазоны ----------

    fun startBandsEdit() {
        val r = _state.value.modem.radio ?: return
        _state.value = _state.value.copy(
            modem = _state.value.modem.copy(bandsDraft = r.bands.toSet())
        )
    }

    fun cancelBandsEdit() {
        _state.value = _state.value.copy(modem = _state.value.modem.copy(bandsDraft = null))
    }

    fun toggleBand(band: String) {
        val cur = _state.value.modem.bandsDraft ?: return
        val next = if (band in cur) cur - band else cur + band
        _state.value = _state.value.copy(modem = _state.value.modem.copy(bandsDraft = next))
    }

    /** Массово включить набор диапазонов (например, всю группу LTE). */
    fun toggleBandOn(bands: List<String>) {
        val cur = _state.value.modem.bandsDraft ?: return
        _state.value = _state.value.copy(modem = _state.value.modem.copy(bandsDraft = cur + bands))
    }

    /** Массово снять набор диапазонов. */
    fun toggleBandOff(bands: List<String>) {
        val cur = _state.value.modem.bandsDraft ?: return
        _state.value = _state.value.copy(modem = _state.value.modem.copy(bandsDraft = cur - bands.toSet()))
    }

    /** Применяет черновик. Движок сам откатит настройки, если сеть не вернётся. */
    fun applyBands() {
        val token = ubusToken ?: return
        val m = _state.value.modem
        val id = m.selectedId ?: return
        val draft = m.bandsDraft ?: return
        if (draft.isEmpty()) {
            _state.value = _state.value.copy(
                modem = m.copy(radioError = "Нельзя снять все диапазоны — модем останется без сети")
            )
            return
        }
        val modes = m.radio?.modes ?: emptyList()
        val preferred = m.radio?.preferred
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                modem = _state.value.modem.copy(radioBusy = true, radioError = null, changeState = "applying")
            )
            val (res, err) = withContext(Dispatchers.IO) {
                MedveModem.setRadio(base, token, id, modes, preferred, draft.toList())
            }
            _state.value = _state.value.copy(
                modem = _state.value.modem.copy(
                    radioBusy = false,
                    radio = res ?: _state.value.modem.radio,
                    bandsDraft = if (err == null) null else _state.value.modem.bandsDraft,
                    radioError = err,
                    changeState = res?.change ?: if (err != null) null else "applying"
                )
            )
            if (err == null) watchRadioChange(id, base, token)
        }
    }

    /** Опрашивает состояние применения, пока оно не станет окончательным. */
    private suspend fun watchRadioChange(id: String, base: String, token: String) {
        val terminal = setOf("kept", "rolled_back", "failed", "applied")
        repeat(20) {
            delay(3000)
            val (res, _) = withContext(Dispatchers.IO) { MedveModem.radio(base, token, id) }
            val cur = _state.value.modem
            if (cur.selectedId != id) return
            val st = res?.change
            _state.value = _state.value.copy(
                modem = cur.copy(radio = res ?: cur.radio, changeState = st)
            )
            if (st != null && st in terminal) return
        }
    }

    fun confirmBands(action: String) {
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(modem = _state.value.modem.copy(radioBusy = true))
            val err = withContext(Dispatchers.IO) { MedveModem.confirmRadio(base, token, id, action) }
            val (res, _) = withContext(Dispatchers.IO) { MedveModem.radio(base, token, id) }
            _state.value = _state.value.copy(
                modem = _state.value.modem.copy(
                    radioBusy = false,
                    radio = res ?: _state.value.modem.radio,
                    changeState = res?.change,
                    radioError = err
                )
            )
        }
    }

    // ---------- Сеть, клиенты, журнал ----------

    fun loadNetwork() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(net = _state.value.net.copy(loading = true, error = null))
            val (ifaces, err1) = withContext(Dispatchers.IO) { Network.interfaces(base, token) }
            val (leases, err2) = withContext(Dispatchers.IO) { Network.leases(base, token) }
            _state.value = _state.value.copy(
                net = _state.value.net.copy(
                    ifaces = ifaces,
                    leases = leases,
                    loading = false,
                    error = err1 ?: err2
                )
            )
        }
    }

    fun loadLog() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            val (lines, err) = withContext(Dispatchers.IO) { Network.log(base, token, 120) }
            _state.value = _state.value.copy(
                net = _state.value.net.copy(log = lines, error = err ?: _state.value.net.error)
            )
        }
    }

    fun runPing(target: String, iface: String?) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                net = _state.value.net.copy(pingBusy = true, pingOut = L10n.s("Проверяю…", "Checking…"))
            )
            val (out, err) = withContext(Dispatchers.IO) { Network.ping(base, token, target, iface) }
            _state.value = _state.value.copy(
                net = _state.value.net.copy(pingBusy = false, pingOut = out ?: L10n.s("Ошибка: $err", "Error: $err"))
            )
        }
    }

    // ---------- Системные экраны ----------

    private fun sysLoad(block: suspend (String, String) -> Unit) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(sys = _state.value.sys.copy(loading = true, error = null))
            block(base, token)
            _state.value = _state.value.copy(sys = _state.value.sys.copy(loading = false))
        }
    }

    fun loadPackages() = sysLoad { base, token ->
        val (list, err) = withContext(Dispatchers.IO) { SystemInfo.packages(base, token) }
        _state.value = _state.value.copy(sys = _state.value.sys.copy(packages = list, error = err))
    }

    fun loadServices() = sysLoad { base, token ->
        val (list, err) = withContext(Dispatchers.IO) { SystemInfo.services(base, token) }
        _state.value = _state.value.copy(sys = _state.value.sys.copy(services = list, error = err))
    }

    fun loadLeds() = sysLoad { base, token ->
        val (list, err) = withContext(Dispatchers.IO) { SystemInfo.leds(base, token) }
        _state.value = _state.value.copy(sys = _state.value.sys.copy(leds = list, error = err))
    }

    fun loadProcesses() = sysLoad { base, token ->
        val (list, err) = withContext(Dispatchers.IO) { SystemInfo.processes(base, token) }
        _state.value = _state.value.copy(sys = _state.value.sys.copy(processes = list, error = err))
    }

    fun loadCpu() = sysLoad { base, token ->
        val (text, err) = withContext(Dispatchers.IO) { SystemInfo.readFile(base, token, "/proc/cpuinfo") }
        val model = text?.lines()
            ?.firstOrNull { it.startsWith("CPU part") || it.startsWith("model name") || it.startsWith("Processor") }
            ?.substringAfter(":")?.trim()
        val (freq, freqErr) = withContext(Dispatchers.IO) { SystemInfo.cpuFreq(base, token) }
        _state.value = _state.value.copy(
            sys = _state.value.sys.copy(
                cpu = text,
                cpuModel = model,
                cpuCores = freq?.coresMhz ?: emptyList(),
                cpuMaxMhz = freq?.maxMhz ?: 0f,
                cpuGovernor = freq?.governor,
                error = err ?: freqErr
            )
        )
    }

    fun loadCrontab() = sysLoad { base, token ->
        val (text, err) = withContext(Dispatchers.IO) {
            SystemInfo.readFile(base, token, "/etc/crontabs/root")
        }
        _state.value = _state.value.copy(
            sys = _state.value.sys.copy(crontab = text ?: "Файл пуст или недоступен", error = err)
        )
    }

    /** Сохраняет crontab и перезапускает cron. */
    fun saveCrontab(text: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(actionResult = L10n.s("Сохраняю…", "Saving…"), loading = true)
            )
            val err = withContext(Dispatchers.IO) {
                SystemInfo.writeFile(base, token, "/etc/crontabs/root", text)
            }
            if (err == null) {
                withContext(Dispatchers.IO) {
                    SystemInfo.exec(base, token, "/etc/init.d/cron", listOf("restart"))
                }
            }
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(
                    crontab = text,
                    loading = false,
                    actionResult = err?.let { "Ошибка: $it" } ?: "Сохранено, cron перезапущен"
                )
            )
        }
    }

    fun loadWifi() = sysLoad { base, token ->
        val (devs, err) = withContext(Dispatchers.IO) { SystemInfo.wifiDevices(base, token) }
        val clients = if (devs.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
            devs.flatMap { d -> SystemInfo.wifiClients(base, token, d).first }
        }
        _state.value = _state.value.copy(
            sys = _state.value.sys.copy(wifi = devs, wifiClients = clients, error = err)
        )
    }

    /** Перезагрузка. Вызывать только после подтверждения в диалоге. */
    fun rebootRouter() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(actionResult = "Отправляю команду…")
            )
            val err = withContext(Dispatchers.IO) { SystemInfo.reboot(base, token) }
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(
                    actionResult = err ?: "Роутер перезагружается — связь пропадёт на минуту"
                )
            )
        }
    }

    /** Состояние и управление службой (forkop, travelmate и т.п.). */
    fun loadServiceStatus(service: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            val (st, _) = withContext(Dispatchers.IO) {
                SystemInfo.serviceStatus(base, token, service)
            }
            _state.value = _state.value.copy(
                cfg = _state.value.cfg.copy(service = st)
            )
        }
    }

    fun serviceControl(service: String, action: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                cfg = _state.value.cfg.copy(message = "Выполняю…")
            )
            val err = withContext(Dispatchers.IO) {
                Actions.serviceAction(base, token, service, action)
            }
            _state.value = _state.value.copy(
                cfg = _state.value.cfg.copy(
                    message = err?.let { "Ошибка: $it" } ?: "Готово: $action"
                )
            )
            loadServiceStatus(service)
        }
    }

    // ---------- Uplink и автопереключение ----------

    /**
     * Проверяет состояние каналов и реальную доступность интернета через каждый.
     * Нужно, чтобы показать «основной канал без интернета, переключение выключено».
     */
    fun checkUplink() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(net = _state.value.net.copy(uplinkBusy = true))
            val (st, _) = withContext(Dispatchers.IO) { Uplink.status(base, token) }
            val probes = withContext(Dispatchers.IO) {
                st?.paths.orEmpty().associate { p ->
                    p.device to (Uplink.probe(base, token, p.device).first ?: "000")
                }
            }
            _state.value = _state.value.copy(
                net = _state.value.net.copy(uplink = st, probes = probes, uplinkBusy = false)
            )
        }
    }

    fun setFailover(on: Boolean) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                net = _state.value.net.copy(uplinkBusy = true, error = null)
            )
            val err = withContext(Dispatchers.IO) { Uplink.setFailover(base, token, on) }
            _state.value = _state.value.copy(
                net = _state.value.net.copy(
                    error = err?.let { "Не удалось переключить: $it" }
                )
            )
            checkUplink()
        }
    }

    // ---------- Wireless ----------

    fun loadWifi2() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                wifi2 = _state.value.wifi2.copy(loading = true, error = null)
            )
            val (devs, err) = withContext(Dispatchers.IO) { Wifi.devices(base, token) }
            val radios = withContext(Dispatchers.IO) {
                devs.map { dev ->
                    val (info, _) = Wifi.info(base, token, dev)
                    WifiRadio(dev, info, Wifi.assoc(base, token, dev))
                }
            }
            _state.value = _state.value.copy(
                wifi2 = WifiUiState(radios = radios, loading = false, error = err)
            )
        }
    }

    // ---------- Маршруты ----------

    fun loadRoutes() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                routes = _state.value.routes.copy(loading = true, error = null)
            )
            val (list, err) = withContext(Dispatchers.IO) { Routes.list(base, token) }
            _state.value = _state.value.copy(
                routes = RoutesUiState(routes = list, loading = false, error = err)
            )
        }
    }

    // ---------- Резервные копии ----------

    fun loadBackups() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                backup = _state.value.backup.copy(loading = true, error = null)
            )
            val (list, err) = withContext(Dispatchers.IO) { SystemInfo.backups(base, token) }
            _state.value = _state.value.copy(
                backup = _state.value.backup.copy(files = list, loading = false, error = err)
            )
        }
    }

    fun createBackup() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
            .format(java.util.Date())
        val name = "backup-$stamp.tar.gz"
        viewModelScope.launch {
            _state.value = _state.value.copy(
                backup = _state.value.backup.copy(loading = true, message = "Создаю архив…")
            )
            val err = withContext(Dispatchers.IO) { SystemInfo.createBackup(base, token, name) }
            val (list, _) = withContext(Dispatchers.IO) { SystemInfo.backups(base, token) }
            _state.value = _state.value.copy(
                backup = _state.value.backup.copy(
                    files = list,
                    loading = false,
                    message = err?.let { "Ошибка: $it" } ?: "Архив создан: $name",
                    error = null
                )
            )
        }
    }

    // ---------- Туннели ----------

    fun loadVpn(kind: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                vpn = VpnUiState(kind = kind, loading = true)
            )
            val (list, err) = withContext(Dispatchers.IO) { Vpn.instances(base, token, kind) }
            _state.value = _state.value.copy(
                vpn = VpnUiState(kind = kind, instances = list, loading = false, error = err)
            )
        }
    }

    // ---------- Анализ каналов ----------

    fun runScan() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                scan = _state.value.scan.copy(loading = true, error = null)
            )
            val (devs, devErr) = withContext(Dispatchers.IO) { Wifi.devices(base, token) }
            val dev = devs.firstOrNull()
            if (dev == null) {
                _state.value = _state.value.copy(
                    scan = ScanUiState(loading = false, error = devErr ?: "Нет беспроводного устройства")
                )
                return@launch
            }
            val (aps, err) = withContext(Dispatchers.IO) { Wifi.scan(base, token, dev) }
            _state.value = _state.value.copy(
                scan = ScanUiState(aps = aps, device = dev, loading = false, error = err)
            )
        }
    }

    // ---------- UCI-конфиги ----------

    fun loadConfig(name: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                cfg = ConfigUiState(name = name, loading = true)
            )
            val (sections, err) = withContext(Dispatchers.IO) { UciConfig.get(base, token, name) }
            _state.value = _state.value.copy(
                cfg = ConfigUiState(name = name, sections = sections, loading = false, error = err)
            )
        }
    }

    fun saveOption(
        config: String,
        section: String,
        option: String,
        value: String,
        isList: Boolean = false
    ) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(cfg = _state.value.cfg.copy(message = L10n.s("Сохраняю…", "Saving…")))
            val err = withContext(Dispatchers.IO) {
                UciConfig.set(base, token, config, section, option, value, isList)
            }
            if (err == null) {
                loadConfig(config)
                _state.value = _state.value.copy(cfg = _state.value.cfg.copy(message = "Сохранено"))
            } else {
                _state.value = _state.value.copy(cfg = _state.value.cfg.copy(message = L10n.s("Ошибка: $err", "Error: $err")))
            }
        }
    }

    /** Выполнить команду и показать вывод (маршруты, firewall, wg, каналы). */
    fun runExec(title: String, command: String, params: List<String>) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(execTitle = title, execOut = null, error = null)
            )
            val (out, err) = withContext(Dispatchers.IO) {
                SystemInfo.exec(base, token, command, params)
            }
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(
                    execOut = out?.ifBlank { "Пусто" } ?: L10n.s("Ошибка: $err", "Error: $err"),
                    error = null
                )
            )
        }
    }

    // ---------------- Терминал ----------------

    private val termHistory = mutableListOf<String>()
    private var termHistoryIdx = -1
    private var termStreamJob: Job? = null
    private var termStreamSeen = 0
    private var termStreamMisses = 0
    private var termStartLines = 0
    /** null = ещё не проверяли; true = на роутере есть mmterm из пакета. */
    private var termScriptMode: Boolean? = null
    /** Незавершённая строка вывода (полл может отрезать строку посередине). */
    private var termStreamTail: String? = null

    private val termPrefs by lazy {
        getApplication<Application>().getSharedPreferences("modemmon_term", Context.MODE_PRIVATE)
    }

    private fun termHistoryLoad() {
        if (termHistory.isNotEmpty()) return
        val arr = JSONArray(termPrefs.getString("history", "[]") ?: "[]")
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) termHistory.add(s)
        }
        termHistoryIdx = termHistory.size
    }

    private fun termHistorySave() {
        val arr = JSONArray()
        termHistory.takeLast(50).forEach { arr.put(it) }
        termPrefs.edit().putString("history", arr.toString()).apply()
    }

    /** История для чипов в UI (свежие сверху). */
    fun termHistoryList(): List<String> {
        termHistoryLoad()
        return termHistory.asReversed().toList()
    }

    /** Подсказки по префиксу: история + частые команды. */
    fun termSuggestions(prefix: String): List<String> {
        termHistoryLoad()
        val p = prefix.trim()
        if (p.isEmpty()) return emptyList()
        return (termHistory.asReversed() + TERM_PRESETS)
            .distinct()
            .filter { it.startsWith(p, ignoreCase = true) && !it.equals(p, ignoreCase = true) }
            .take(3)
    }

    /** Опасные команды: требуют подтверждения в UI. */
    fun isDangerous(cmd: String): Boolean = dangerousRegex.containsMatchIn(cmd)

    /**
     * Выполнить команду терминала. Команда уезжает на роутер в base64 (кавычки и $ не ломают
     * обёртку), запускается в фоне, вывод пишется в /tmp/.mm_term_out и поллится. В конце
     * скрипт пишет __DONE=<код выхода>. «Стоп» убивает процесс и его детей через /proc.
     */
    fun runTerm(input: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        val cmd = input.trim()
        if (cmd.isEmpty() || _state.value.term.busy) return

        // Интерактивные редакторы через канал без TTY не работают — открываем встроенный
        val edMatch = Regex("^(?:nano|vi|vim|edit)\\s+(\\S+)", RegexOption.IGNORE_CASE).find(cmd)
        if (edMatch != null) {
            val p = edMatch.groupValues[1]
            pushLines(
                listOf(
                    TermLine(cmd, isInput = true),
                    TermLine(
                        "nano/vi — интерактивные, через этот канал не работают. " +
                            "Открыл встроенный редактор: $p",
                        isMeta = true
                    )
                )
            )
            openFileEdit(p)
            return
        }
        val tuiMatch = Regex("^(?:less|more|htop)\\b", RegexOption.IGNORE_CASE).find(cmd)
        if (tuiMatch != null) {
            pushLines(
                listOf(
                    TermLine(cmd, isInput = true),
                    TermLine(
                        "Интерактивная команда зависнет без TTY. " +
                            "Используй cat / | tail — или top (его можно остановить «Стоп»).",
                        isMeta = true
                    )
                )
            )
            return
        }

        termHistoryLoad()
        if (termHistory.isEmpty() || termHistory.last() != cmd) termHistory.add(cmd)
        while (termHistory.size > 50) termHistory.removeAt(0)
        termHistoryIdx = termHistory.size
        termHistorySave()

        val cwd = _state.value.term.cwd
        val displayCmd = cmd

        viewModelScope.launch {
            termStartLines = _state.value.term.lines.size + 1
            _state.value = _state.value.copy(
                term = _state.value.term.copy(
                    lines = _state.value.term.lines + TermLine(displayCmd, isInput = true),
                    busy = true
                )
            )
            termStreamTail = null
            val useScript = ensureTermBackend(base, token)
            val start: SystemInfo.ExecResult
            val pid: Int
            if (useScript) {
                // Основной путь: mmterm из пакета modem-telemetry ведёт сессию на роутере.
                // Команда передаётся файлом (rpcd сам декодирует base64 — утилиты base64
                // на роутере может не быть), папку сеанса создаёт check в ensureTermBackend.
                // android.util.Base64 (NO_WRAP) — та же кодировка, что java.util.Base64, но есть и на Android 7 (minSdk 24)
                val b64 = Base64.encodeToString(cmd.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val writeErr = withContext(Dispatchers.IO) {
                    SystemInfo.writeFileB64(base, token, "$MMTERM_DIR/cmd.in", b64)
                }
                start = if (writeErr != null) {
                    SystemInfo.ExecResult(null, null, null, writeErr)
                } else withContext(Dispatchers.IO) {
                    SystemInfo.execFull(base, token, MMTERM, listOf("start", "$MMTERM_DIR/cmd.in"), 15_000)
                }
                pid = start.stdout?.lineSequence()
                    ?.firstOrNull { it.startsWith("started ") }
                    ?.removePrefix("started ")?.trim()?.toIntOrNull() ?: 0
            } else {
                // Fallback без скрипта: команда уезжает на роутер в base64 (rpcd сам декодирует
                // в /tmp/.mm_cmd), запускается в фоне, вывод пишется в /tmp/.mm_term_out
                val script = cmd + "\necho __DONE=\$?\n"
                val b64 = Base64.encodeToString(script.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                val writeErr = withContext(Dispatchers.IO) {
                    SystemInfo.writeFileB64(base, token, "/tmp/.mm_cmd", b64)
                }
                start = if (writeErr != null) {
                    SystemInfo.ExecResult(null, null, null, writeErr)
                } else withContext(Dispatchers.IO) {
                    SystemInfo.execFull(base, token, "/bin/sh", listOf("-c", termFallbackRunner()), 15_000)
                }
                pid = start.stdout?.lineSequence()
                    ?.firstOrNull { it.startsWith("__PID=") }
                    ?.removePrefix("__PID=")?.trim()?.toIntOrNull() ?: 0
            }

            if (!start.ok || pid == 0) {
                val msg = start.error ?: start.stderr?.takeIf { it.isNotBlank() } ?: L10n.s("нет ответа", "no response")
                pushLines(listOf(TermLine("Ошибка запуска: $msg", isError = true)))
                hintAcl(start.error ?: start.stderr)
                _state.value = _state.value.copy(term = _state.value.term.copy(busy = false))
                return@launch
            }

            termStreamSeen = 0
            termStreamMisses = 0
            _state.value = _state.value.copy(
                term = _state.value.term.copy(pid = pid, streaming = true)
            )
            termStreamJob = viewModelScope.launch {
                if (useScript) pollLoopScript(base, token)
                else pollLoopFallback(base, token, cwd, cmd)
            }
        }
    }

    /**
     * Скриптовый бэкенд терминала — mmterm v2 из пакета OpenWrt (modem-telemetry).
     * Приложение больше не кладёт файлы на роутер само: нет пакета — работаем
     * в упрощённом режиме (команда уходит файлом через /bin/sh, без памяти cd).
     */
    private suspend fun ensureTermBackend(base: String, token: String): Boolean {
        termScriptMode?.let { return it }
        val chk = withContext(Dispatchers.IO) {
            SystemInfo.execFull(base, token, MMTERM, listOf("check"), 6_000)
        }
        val ok = chk.ok && chk.stdout?.contains("ok v2") == true
        termScriptMode = ok
        if (!ok) {
            pushLines(
                listOf(
                    TermLine(
                        L10n.s(
                            "mmterm не установлен — терминал в упрощённом режиме (без памяти cd). Пакет modem-telemetry для OpenWrt ставит его штатно.",
                            "mmterm is not installed — the terminal runs in a simple mode (no cd memory). The modem-telemetry package for OpenWrt installs it properly."
                        ),
                        isMeta = true
                    )
                )
            )
        }
        return ok
    }

    /** Поллинг через mmterm: скрип сам отдаёт только новые байты, состояние и настоящий cwd. */
    private suspend fun pollLoopScript(base: String, token: String) {
        while (coroutineContext.isActive) {
            delay(1200)
            val r = withContext(Dispatchers.IO) {
                SystemInfo.execFull(base, token, MMTERM, listOf("poll"), 8_000)
            }
            if (!r.ok || r.stdout == null) {
                termStreamMisses++
                if (termStreamMisses >= 3) {
                    pushLines(
                        listOf(TermLine("Связь с роутером потеряна: ${r.error ?: L10n.s("нет ответа", "no response")}", isError = true))
                    )
                    finishTerm(_state.value.term.cwd, null, interrupted = true)
                    return
                }
                continue
            }
            termStreamMisses = 0
            val text = stripAnsi(r.stdout)
            val idx = text.lastIndexOf("\n__MMTERM ")
            if (idx < 0) continue
            val chunk = text.substring(0, idx)
            if (chunk.isNotEmpty()) appendChunk(chunk)
            val parts = text.substring(idx + 1).trim().split(Regex("\\s+"))
            val cwdInMeta = parts.lastOrNull { it.startsWith("cwd=") }?.removePrefix("cwd=")
            if (!cwdInMeta.isNullOrBlank() && cwdInMeta != _state.value.term.cwd) {
                _state.value = _state.value.copy(term = _state.value.term.copy(cwd = cwdInMeta))
            }
            if (parts.getOrNull(1) == "done") {
                finishTerm(cwdInMeta ?: _state.value.term.cwd, parts.getOrNull(2)?.toIntOrNull())
                return
            }
        }
    }

    /** Поллинг без скрипта: читаем весь файл и режем по смещению на клиенте. */
    private suspend fun pollLoopFallback(base: String, token: String, cwd: String, cmd: String) {
        var newCwd = cwd
        val cd = Regex("^cd(?:\\s+(.*))?$").find(cmd)
        if (cd != null) newCwd = resolveCwd(cwd, cd.groupValues[1].trim())

        while (coroutineContext.isActive) {
            delay(1200)
            val (data, err) = withContext(Dispatchers.IO) {
                SystemInfo.readFile(base, token, "/tmp/.mm_term_out")
            }
            if (data == null) {
                termStreamMisses++
                if (termStreamMisses >= 3) {
                    pushLines(
                        listOf(TermLine("Связь с роутером потеряна: ${err ?: L10n.s("нет ответа", "no response")}", isError = true))
                    )
                    finishTerm(newCwd, null, interrupted = true)
                    return
                }
                continue
            }
            termStreamMisses = 0
            val text = stripAnsi(data)
            if (text.length < termStreamSeen) termStreamSeen = 0
            if (text.length > termStreamSeen) {
                appendChunk(text.substring(termStreamSeen))
                termStreamSeen = text.length
            }
            if (text.contains("__DONE=")) {
                val code = Regex("__DONE=(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
                // временные файлы этой команды не остаются на роутере
                withContext(Dispatchers.IO) {
                    SystemInfo.execFull(
                        base, token, "/bin/sh",
                        listOf("-c", "rm -f /tmp/.mm_term_out /tmp/.mm_cmd /tmp/.mm_pid; true"), 8_000
                    )
                }
                finishTerm(newCwd, code)
                return
            }
        }
    }

    private fun finishTerm(newCwd: String, code: Int?, interrupted: Boolean = false) {
        termStreamJob?.cancel()
        termStreamJob = null
        // добиваем незавершённую строку вывода
        termStreamTail?.takeIf { it.isNotBlank() }?.let { tail ->
            pushLines(listOf(TermLine(tail.trimEnd('\r'))))
            termStreamTail = null
        }
        val extra = mutableListOf<TermLine>()
        val produced = _state.value.term.lines.size > termStartLines
        if (!produced && !interrupted && code != null && code == 0) {
            extra.add(TermLine("(пусто)", isMeta = true))
        }
        if (interrupted) extra.add(TermLine("(связь потеряна)", isMeta = true))
        if (code != null && code != 0) {
            extra.add(TermLine("[код выхода: $code]", isMeta = true, isError = true))
        }
        _state.value = _state.value.copy(
            term = _state.value.term.copy(
                busy = false, streaming = false, pid = 0, cwd = newCwd,
                lines = _state.value.term.lines + extra
            )
        )
    }

    /** «Стоп»: убить процесс команды и его детей, почистить временные файлы. */
    fun stopTerm() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        val pid = _state.value.term.pid
        val useScript = termScriptMode == true
        viewModelScope.launch {
            if (useScript) {
                withContext(Dispatchers.IO) {
                    SystemInfo.execFull(base, token, MMTERM, listOf("stop"), 10_000)
                }
            } else if (pid > 0) {
                withContext(Dispatchers.IO) {
                    SystemInfo.execFull(
                        base, token, "/bin/sh",
                        listOf(
                            "-c",
                            "for d in /proc/[0-9]*; do " +
                                "pp=\$(awk '{print \$4}' \$d/stat 2>/dev/null); " +
                                "[ \"\$pp\" = \"$pid\" ] && kill \${d#/proc/} 2>/dev/null; done; " +
                                "kill $pid 2>/dev/null; " +
                                "rm -f /tmp/.mm_term_out /tmp/.mm_cmd /tmp/.mm_pid; true"
                        ),
                        10_000
                    )
                }
            }
            termStreamJob?.cancel()
            termStreamJob = null
            termStreamTail?.takeIf { it.isNotBlank() }?.let { tail ->
                pushLines(listOf(TermLine(tail.trimEnd('\r'))))
                termStreamTail = null
            }
            _state.value = _state.value.copy(
                term = _state.value.term.copy(
                    busy = false, streaming = false, pid = 0,
                    lines = _state.value.term.lines + TermLine("(прервано)", isMeta = true)
                )
            )
        }
    }

    /** Очистить экран терминала. */
    fun clearTerm() {
        _state.value = _state.value.copy(term = _state.value.term.copy(lines = emptyList()))
    }

    /** Следующая/предыдущая команда из истории. */
    fun termHistoryUp(): String? {
        termHistoryLoad()
        if (termHistory.isEmpty() || termHistoryIdx <= 0) return null
        termHistoryIdx--
        return termHistory[termHistoryIdx]
    }

    fun termHistoryDown(): String? {
        termHistoryLoad()
        if (termHistory.isEmpty() || termHistoryIdx >= termHistory.size - 1) return null
        termHistoryIdx++
        return termHistory[termHistoryIdx]
    }

    // ---------------- Настройка меню ----------------

    /** Загрузить скрытые разделы и раскладку нижней панели. */
    fun loadMenu() {
        val hidden = menuPrefs.getStringSet("hidden", emptySet()) ?: emptySet()
        val bottom = try {
            val arr = JSONArray(menuPrefs.getString("bottom", "") ?: "")
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }.ifEmpty { MenuUiState.DEFAULT_BOTTOM }
        _state.value = _state.value.copy(menu = MenuUiState(hidden = hidden, bottom = bottom))
    }

    /** Скрыть/показать раздел бокового меню (как «отключённый экран» в RouteriCh). */
    fun toggleMenuSection(id: String) {
        val cur = _state.value.menu
        val hidden = if (cur.hidden.contains(id)) cur.hidden - id else cur.hidden + id
        menuPrefs.edit().putStringSet("hidden", hidden).apply()
        _state.value = _state.value.copy(menu = cur.copy(hidden = hidden))
    }

    /** Назначить экран в слот нижней панели (0..3). */
    fun setBottomSlot(slot: Int, id: String) {
        val cur = _state.value.menu
        val list = cur.bottom.toMutableList()
        while (list.size <= slot) list.add("")
        list[slot] = id
        val arr = JSONArray().apply { list.forEach { put(it) } }
        menuPrefs.edit().putString("bottom", arr.toString()).apply()
        _state.value = _state.value.copy(menu = cur.copy(bottom = list))
    }

    /** Применить настройку меню (вызывается кнопкой «Сохранить»). */
    fun applyMenu(hidden: Set<String>, bottom: List<String>) {
        val clean = bottom.map { it.trim() }.filter { it.isNotBlank() }.take(4)
        menuPrefs.edit()
            .putStringSet("hidden", hidden)
            .putString("bottom", JSONArray().apply { clean.forEach { put(it) } }.toString())
            .apply()
        _state.value = _state.value.copy(menu = MenuUiState(hidden = hidden, bottom = clean))
    }

    /** Показать все разделы снова и вернуть нижнюю панель к умолчанию. */
    fun resetMenu() {
        menuPrefs.edit().clear().apply()
        _state.value = _state.value.copy(menu = MenuUiState())
    }

    // ---------------- Wake-on-LAN ----------------

    /** Загрузить сохранённые цели и интерфейс. */
    fun loadWol() {
        val arr = JSONArray(wolPrefs.getString("targets", "[]") ?: "[]")
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val mac = o.optString("mac").trim()
            if (mac.isBlank()) return@mapNotNull null
            WolTarget(o.optString("name").ifBlank { mac }, mac)
        }
        _state.value = _state.value.copy(
            wol = _state.value.wol.copy(
                targets = list,
                iface = wolPrefs.getString("iface", "br-lan") ?: "br-lan"
            )
        )
    }

    /** Интерфейс, в который шлётся броадкаст. */
    fun setWolIface(iface: String) {
        val v = iface.trim().ifBlank { "br-lan" }
        wolPrefs.edit().putString("iface", v).apply()
        _state.value = _state.value.copy(wol = _state.value.wol.copy(iface = v))
    }

    fun addWolTarget(name: String, mac: String) {
        val m = normalizeMac(mac)
        if (m == null) {
            _state.value = _state.value.copy(
                wol = _state.value.wol.copy(error = "MAC должен быть вида AA:BB:CC:DD:EE:FF")
            )
            return
        }
        val n = name.trim().ifBlank { m }
        val list = _state.value.wol.targets.filterNot { it.mac == m } + WolTarget(n, m)
        saveWolTargets(list)
        _state.value = _state.value.copy(wol = _state.value.wol.copy(targets = list, error = null))
    }

    fun removeWolTarget(mac: String) {
        val list = _state.value.wol.targets.filterNot { it.mac == mac }
        saveWolTargets(list)
        _state.value = _state.value.copy(wol = _state.value.wol.copy(targets = list))
    }

    private fun saveWolTargets(list: List<WolTarget>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("name", it.name).put("mac", it.mac)) }
        wolPrefs.edit().putString("targets", arr.toString()).apply()
    }

    /** Отправить magic packet через роутер (etherwake). Если его нет — тихо ставим из репозитория. */
    fun sendWol(mac: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        val m = normalizeMac(mac) ?: return
        val iface = _state.value.wol.iface
        viewModelScope.launch {
            _state.value = _state.value.copy(
                wol = _state.value.wol.copy(busy = true, error = null, message = null)
            )
            val have = withContext(Dispatchers.IO) {
                SystemInfo.execFull(
                    base, token, "/bin/sh",
                    listOf("-c", "command -v /usr/bin/etherwake >/dev/null && echo yes || echo no"),
                    6_000
                )
            }
            if (have.stdout?.contains("yes") != true) {
                withContext(Dispatchers.IO) {
                    SystemInfo.execFull(
                        base, token, "/bin/sh",
                        listOf("-c", "apk add etherwake >/dev/null 2>&1; echo done"),
                        90_000
                    )
                }
            }
            val send = withContext(Dispatchers.IO) {
                SystemInfo.execFull(base, token, "/usr/bin/etherwake", listOf("-i", iface, m), 10_000)
            }
            if (send.ok) {
                _state.value = _state.value.copy(
                    wol = _state.value.wol.copy(
                        busy = false,
                        message = "Magic packet отправлен: $m через $iface"
                    )
                )
            } else {
                _state.value = _state.value.copy(
                    wol = _state.value.wol.copy(
                        busy = false,
                        error = "Не удалось: ${send.error ?: L10n.s("нет ответа", "no response")}"
                    )
                )
            }
        }
    }

    /** Привести MAC к виду AA:BB:CC:DD:EE:FF; null — если формат неверный. */
    private fun normalizeMac(s: String): String? {
        val cleaned = s.trim().replace('-', ':').replace(" ", "").uppercase()
        val re = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
        return if (re.matches(cleaned)) cleaned else null
    }

    // ---------------- Редактор файлов ----------------

    /** Открыть файл роутера во встроенном редакторе. Пустой путь — открыть редактор без файла. */
    fun openFileEdit(path: String) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        val p = path.trim()
        if (p.isEmpty()) {
            _state.value = _state.value.copy(fileEdit = FileEditUiState(open = true))
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(
                fileEdit = FileEditUiState(open = true, path = p, loading = true)
            )
            val (data, err) = withContext(Dispatchers.IO) {
                SystemInfo.readFile(base, token, p)
            }
            if (data == null) {
                _state.value = _state.value.copy(
                    fileEdit = _state.value.fileEdit.copy(
                        loading = false,
                        error = "Не удалось прочитать: ${err ?: L10n.s("нет ответа", "no response")}"
                    )
                )
                return@launch
            }
            _state.value = _state.value.copy(
                fileEdit = _state.value.fileEdit.copy(
                    loading = false, error = null, content = data, original = data
                )
            )
        }
    }

    /** Правка содержимого из UI. */
    fun editFileContent(value: String) {
        _state.value = _state.value.copy(fileEdit = _state.value.fileEdit.copy(content = value))
    }

    /** Закрыть редактор без сохранения. */
    fun closeFileEdit() {
        _state.value = _state.value.copy(fileEdit = FileEditUiState())
    }

    /** Сохранить: сначала бэкап <path>.bak, затем запись через file write. */
    fun saveFileEdit() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        val fe = _state.value.fileEdit
        if (!fe.open || fe.saving || fe.loading || fe.path.isBlank()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(
                fileEdit = fe.copy(saving = true, error = null, message = null)
            )
            val bak = withContext(Dispatchers.IO) {
                SystemInfo.execFull(
                    base, token, "/bin/cp", listOf("-p", fe.path, fe.path + ".bak"), 10_000
                )
            }
            val writeErr = withContext(Dispatchers.IO) {
                SystemInfo.writeFile(base, token, fe.path, fe.content)
            }
            if (writeErr == null) {
                val note = buildString {
                    append("сохранено: ${fe.path} (${fe.content.length} символов)")
                    if (bak.ok) append(", бэкап: ${fe.path}.bak")
                }
                _state.value = _state.value.copy(
                    fileEdit = _state.value.fileEdit.copy(
                        saving = false, message = note, aclDenied = false,
                        content = fe.content, original = fe.content
                    ),
                    term = _state.value.term.copy(
                        lines = _state.value.term.lines + TermLine("[редактор] $note", isMeta = true)
                    )
                )
            } else {
                val denied = isNoRights(writeErr)
                _state.value = _state.value.copy(
                    fileEdit = _state.value.fileEdit.copy(
                        saving = false,
                        error = if (denied) {
                            L10n.s(
                                "Нет прав на запись у этого входа: файлы роутера доступны только в режиме администратора.",
                                "This login has no write access: router files are available in administrator mode only."
                            )
                        } else "Ошибка записи: $writeErr",
                        aclDenied = denied
                    )
                )
            }
        }
    }

    // --- служебное для терминала ---

    private fun pushLines(new: List<TermLine>) {
        val cur = _state.value.term
        var lines = cur.lines + new
        if (lines.size > 800) lines = lines.takeLast(800)
        _state.value = _state.value.copy(term = cur.copy(lines = lines))
    }

    private fun appendChunk(chunk: String) {
        var data = chunk
        // доклеиваем хвост предыдущего полла (строка могла быть отрезана посередине)
        termStreamTail?.let { data = it + data; termStreamTail = null }
        if (!data.endsWith("\n")) {
            val nl = data.lastIndexOf('\n')
            if (nl >= 0) {
                termStreamTail = data.substring(nl + 1)
                data = data.substring(0, nl + 1)
            } else {
                termStreamTail = data
                return
            }
        }
        val lines = data.split('\n')
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() && !it.contains("__DONE=") }
        if (lines.isNotEmpty()) pushLines(lines.map { TermLine(it) })
    }

    /** Ответ rpcd «нет прав» (входу не разрешено такое действие). */
    private fun isNoRights(e: String?): Boolean {
        val t = e ?: return false
        return t.contains("Нет прав", true) || t.contains("Доступ запрещ", true) ||
            t.contains("Access denied", true) || t.contains("Permission denied", true)
    }

    private fun hintAcl(err: String?) {
        if (!isNoRights(err)) return
        pushLines(
            listOf(
                TermLine(
                    L10n.s(
                        "Нет прав: терминал работает только под root в режиме администратора. Вход medvemodem-app даёт лишь AT-команды модема (раздел «AT-команды»).",
                        "No rights: the terminal works under root in administrator mode only. The medvemodem-app login gives only the modem's AT commands (“AT commands” section)."
                    ),
                    isMeta = true
                )
            )
        )
    }

    /** cd: поддержаны cd, cd ~, cd .., cd /abs, cd rel. */
    private fun resolveCwd(current: String, arg: String): String {
        if (arg.isEmpty() || arg == "~") return "/root"
        if (arg == "-") return current
        var target = arg
        if (!target.startsWith("/")) target = current.trimEnd('/') + "/" + target
        val parts = mutableListOf<String>()
        target.split('/').forEach { p ->
            when (p) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(p)
            }
        }
        return "/" + parts.joinToString("/")
    }

    private val ansiRegex = Regex(
        "\u001B\\[[0-9;]*[A-Za-z]|\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)"
    )

    private fun stripAnsi(s: String): String = s.replace(ansiRegex, "").replace('\r', ' ')

    private val dangerousRegex = Regex(
        "(?:^|[;&|\\s])(?:network\\s+reload|reboot|sysupgrade|firstboot|mkfs|dd\\s+if=|mtd\\s+write|rm\\s+-rf\\s+/(?:\\s|\$))",
        RegexOption.IGNORE_CASE
    )

    /** Сводка: модель, прошивка, uptime, память, нагрузка, температуры. */
    fun loadOverview() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        // Модем для опроса температуры: выбранный или первый с AT-портом
        val devId = _state.value.modem.selectedId
            ?: _state.value.modem.devices.firstOrNull { it.ok && it.ttyPorts.isNotEmpty() }?.id
        viewModelScope.launch {
            _state.value = _state.value.copy(sys = _state.value.sys.copy(loading = true, error = null))
            val rows = withContext(Dispatchers.IO) {
                val out = mutableListOf<Pair<String, String>>()
                val (board, err) = SystemInfo.board(base, token)
                if (board != null) {
                    // model — объект {id, name}, а не строка
                    val modelName = board.optJSONObject("model")?.optString("name")
                        ?.ifBlank { null }
                        ?: board.optString("model").takeIf { it.isNotBlank() && !it.startsWith("{") }
                    modelName?.let { out.add(L10n.s("Модель", "Model") to it) }

                    // hostname есть не в каждой версии getBoardJSON — берём из ядра
                    val hostname = board.optString("hostname").takeIf { it.isNotBlank() }
                        ?: SystemInfo.readFile(base, token, "/proc/sys/kernel/hostname").first?.trim()
                    hostname?.takeIf { it.isNotBlank() && it != "(none)" }
                        ?.let { out.add(L10n.s("Имя", "Name") to it) }
                } else if (err != null) {
                    out.add(L10n.s("Ошибка", "Error") to err)
                }

                // Прошивка и ядро — отдельными файлами
                SystemInfo.readFile(base, token, "/etc/openwrt_release").first
                    ?.lines()
                    ?.firstOrNull { it.startsWith("DISTRIB_DESCRIPTION") }
                    ?.substringAfter("=")
                    ?.trim()?.trim('\'', '"')
                    ?.takeIf { it.isNotBlank() }
                    ?.let { out.add(L10n.s("Прошивка", "Firmware") to it) }

                SystemInfo.readFile(base, token, "/proc/sys/kernel/osrelease").first
                    ?.trim()?.takeIf { it.isNotBlank() }
                    ?.let { out.add("Ядро" to it) }

                var uptimeText: String? = null
                val uptime = SystemInfo.readFile(base, token, "/proc/uptime").first
                uptime?.split(" ")?.firstOrNull()?.toDoubleOrNull()?.let { sec ->
                    val d = sec.toLong() / 86400
                    val h = (sec.toLong() % 86400) / 3600
                    val m = (sec.toLong() % 3600) / 60
                    uptimeText = L10n.s("${d}д ${h}ч ${m}м", "${d}d ${h}h ${m}m")
                }

                var ramText: String? = null
                var ramPct: Int? = null
                val mem = SystemInfo.readFile(base, token, "/proc/meminfo").first
                if (mem != null) {
                    val total = mem.lines().firstOrNull { it.startsWith("MemTotal") }
                        ?.filter { it.isDigit() }?.toLongOrNull()
                    val avail = mem.lines().firstOrNull { it.startsWith("MemAvailable") }
                        ?.filter { it.isDigit() }?.toLongOrNull()
                    if (total != null && avail != null && total > 0) {
                        ramPct = (((total - avail) * 100) / total).toInt()
                        ramText = "${(total - avail) / 1024} из ${total / 1024} МБ"
                    }
                }

                var loadPct: Int? = null
                val cores = SystemInfo.readFile(base, token, "/proc/cpuinfo").first
                    ?.lines()?.count { it.startsWith("processor") } ?: 0
                SystemInfo.readFile(base, token, "/proc/loadavg").first
                    ?.split(" ")?.firstOrNull()?.toFloatOrNull()?.let { l1 ->
                        if (cores > 0) {
                            loadPct = ((l1 / cores) * 100).toInt().coerceIn(0, 100)
                            out.add("Load average" to "$l1 / $cores ядер")
                        } else {
                            out.add("Load average" to l1.toString())
                        }
                    }

                // Температура роутера: берём cpu-thermal, иначе самую горячую зону
                val zones = SystemInfo.thermals(base, token).first
                val routerTemp = zones["cpu-thermal"] ?: zones.values.maxOrNull()

                // Температура модема: сначала из снимка движка (cells → heat), иначе AT-команда по
                // модели (FM350/MTK: GTSENRDTEMP=1 — тысячные °C; Qualcomm: AT^TEMP?). AT — только
                // входу, которому оно разрешено (у medvemodem-app это галочка в LuCI)
                var modemTemp: Double? = _state.value.snap?.device?.temp
                    ?.replace(Regex("[^0-9.-]"), "")?.toDoubleOrNull()
                if (devId != null && modemTemp == null && _state.value.access.atAllowed) {
                    val placeholders = listOf(32767.0, -32767.0, -32768.0, 65535.0, -127.0, -28479.0)
                    val numRe = Regex("-?\\d+(?:\\.\\d+)?")
                    fun tempOf(ls: List<String>): Double? {
                        var best: Double? = null
                        for (line in ls) {
                            val body = line.substringAfter(":")
                            for (part in body.split(",")) {
                                var v = numRe.find(part)?.value?.toDoubleOrNull() ?: continue
                                if (v == 0.0 || v in placeholders) continue
                                if (v >= 1000 || v <= -1000) v /= 1000
                                if (v >= -40 && v <= 125 && (best == null || v > (best ?: 0.0))) best = v
                            }
                        }
                        return best
                    }
                    val gt = MedveModem.atCommand(base, token, devId, "AT+GTSENRDTEMP=1", 3000).first
                    modemTemp = tempOf(gt?.lines.orEmpty())
                    if (modemTemp == null) {
                        val qcom = MedveModem.atCommand(base, token, devId, "AT^TEMP?", 3000).first
                        modemTemp = tempOf(qcom?.lines.orEmpty())
                    }
                }
                OverviewData(out, ramPct, loadPct, cores, uptimeText, ramText, routerTemp, modemTemp)
            }
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(
                    overview = rows.rows,
                    ramPercent = rows.ramPercent,
                    loadPercent = rows.loadPercent,
                    cores = rows.cores,
                    uptimeText = rows.uptimeText,
                    ramText = rows.ramText,
                    routerTemp = rows.routerTemp,
                    modemTemp = rows.modemTemp,
                    loading = false
                )
            )
        }
    }

    private data class OverviewData(
        val rows: List<Pair<String, String>>,
        val ramPercent: Int?,
        val loadPercent: Int?,
        val cores: Int,
        val uptimeText: String?,
        val ramText: String?,
        val routerTemp: Double? = null,
        val modemTemp: Double? = null
    )

    /**
     * Сохранить набор опций интерфейса (форма «Изменить»). Сеть не перезапускается:
     * как в LuCI, изменения вступают отдельным «Применить изменения сети»
     * (network reload перезапускает всю сеть и Wi-Fi, на части плат Wi-Fi после него виснет).
     */
    fun saveIface(iface: String, values: Map<String, Any>) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(cfg = _state.value.cfg.copy(message = L10n.s("Сохраняю…", "Saving…")))
            val err = withContext(Dispatchers.IO) {
                UciConfig.setMany(base, token, "network", iface, values)
            }
            _state.value = _state.value.copy(
                cfg = _state.value.cfg.copy(
                    message = err?.let { "Ошибка: $it" }
                        ?: L10n.s("Сохранено. Вступит в силу после «Применить изменения сети»", "Saved. Takes effect after “Apply network changes”")
                )
            )
            loadNetwork()
        }
    }

    /** Применить изменения сети (после правки /etc/config/network). */
    fun applyNetwork() {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(cfg = _state.value.cfg.copy(message = L10n.s("Применяю…", "Applying…")))
            val reply = withContext(Dispatchers.IO) {
                Ubus.call(base, token, "network", "reload", org.json.JSONObject(), 40_000)
            }
            _state.value = _state.value.copy(
                cfg = _state.value.cfg.copy(
                    message = if (reply.ok) "Сеть применена" else "Ошибка: ${reply.error}"
                )
            )
            loadNetwork()
        }
    }

    // ---------- Управление ----------

    private fun action(label: String, block: suspend (String, String) -> String?) {
        val token = ubusToken ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch {
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(actionResult = "$label…", loading = true)
            )
            val err = block(base, token)
            _state.value = _state.value.copy(
                sys = _state.value.sys.copy(
                    actionResult = err?.let { "Ошибка: $it" } ?: "$label — готово",
                    loading = false
                )
            )
        }
    }

    fun serviceAction(name: String, act: String) = action("$name: $act") { base, token ->
        Actions.serviceAction(base, token, name, act).also { if (it == null) loadServices() }
    }

    fun ifaceToggle(name: String, up: Boolean) = action(if (up) "$name поднять" else "$name опустить") { base, token ->
        Actions.ifaceUpDown(base, token, name, up).also { if (it == null) loadNetwork() }
    }

    fun renewIface(name: String) = action("$name: перезапуск") { base, token ->
        Network.renew(base, token, name).also { if (it == null) loadNetwork() }
    }

    fun packageAction(name: String, install: Boolean) =
        action(if (install) "Установка $name" else "Удаление $name") { base, token ->
            val (out, err) = Actions.apk(
                base, token,
                if (install) listOf("add", name) else listOf("del", name)
            )
            if (err == null) loadPackages()
            err ?: (if (out.isNullOrBlank()) null else null)
        }

    // ---------- Быстрый опрос движка (юстировка антенны) ----------

    private var aimJob: Job? = null
    private var aimActive = false
    private var aimHeld = false

    /**
     * Аренда быстрого опроса (aim): пока открыт экран монитора, движок читает антенны,
     * агрегацию и RSRP/SINR этого модема раз в 3 с. Продлевается каждые 20 с; без
     * продления гаснет сама через 30 с — закрытое приложение ничего не оставляет включённым.
     */
    fun setAimActive(active: Boolean) {
        if (aimActive == active) return
        aimActive = active
        aimJob?.cancel()
        aimJob = null
        if (!active) {
            stopAim()
            return
        }
        aimJob = viewModelScope.launch {
            while (isActive) {
                val token = ubusToken ?: break
                val id = _state.value.modem.selectedId ?: break
                val base = _state.value.settings.baseUrl
                val r = withContext(Dispatchers.IO) {
                    MedveModem.aim(base, token, id, if (aimHeld) "poll" else "start")
                }
                if (!isActive) break
                val refused = r.data?.has("refused") == true
                when {
                    r.ok && !refused -> aimHeld = true
                    r.denied -> {
                        // входу не разрешён либо сессия умерла — не переспрашиваем
                        aimHeld = false
                        break
                    }
                    else -> {
                        // движок отказал (модем приостановлен, восстановление, нет сессии) — не просим снова;
                        // сбой сети/таймаут — повторим
                        aimHeld = false
                        if (refused) break
                    }
                }
                delay(MedveModem.AIM_TTL_S * 1000L * 2 / 3)
            }
            aimHeld = false
        }
    }

    private fun stopAim() {
        if (!aimHeld) return
        aimHeld = false
        val token = ubusToken ?: return
        val id = _state.value.modem.selectedId ?: return
        val base = _state.value.settings.baseUrl
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { MedveModem.aim(base, token, id, "stop") }
        }
    }

    // ---------- Тест скорости (силами движка: bg speedtest) ----------

    /** Запуск фонового замера на роутере (тот же канал движка, что в LuCI). onResult — ошибка или null. */
    fun speedStart(netdev: String, onResult: (String?) -> Unit) {
        val key = "app-speed-" + (System.currentTimeMillis() / 1000)
        val req = JSONObject()
            .put("command", EngineSource.BG)
            .put("params", JSONArray().put("speedtest").put(key).put(netdev))
        ubusCall("file", "exec", req) { reply ->
            val out = reply.data?.optString("stdout").orEmpty()
            val err = reply.error
                ?: if (out.contains("started")) null
                else out.trim().ifBlank {
                    L10n.s("Роутер не запустил замер", "The router did not start the test")
                }
            if (err == null) speedKey = key
            onResult(err)
        }
    }

    /** Опрос замера: (ещё идёт, результат). Ошибка — в outcome.error. */
    fun speedPoll(onResult: (Boolean, EngineSpeedTest.Outcome?) -> Unit) {
        val key = speedKey ?: return onResult(false, null)
        val req = JSONObject()
            .put("command", EngineSource.BG)
            .put("params", JSONArray().put("get").put(key))
        ubusCall("file", "exec", req) { reply ->
            if (!reply.ok) {
                speedKey = null
                return@ubusCall onResult(false, EngineSpeedTest.Outcome(error = reply.error))
            }
            val out = reply.data?.optString("stdout").orEmpty()
            val outcome = EngineSpeedTest.parse(out)
            if (outcome == null && !out.startsWith("running")) {
                speedKey = null
                return@ubusCall onResult(
                    false,
                    EngineSpeedTest.Outcome(error = L10n.s("Замер не завершился", "The test did not finish"))
                )
            }
            if (outcome != null) speedKey = null
            onResult(outcome == null, outcome)
        }
    }

    /**
     * Токен закрытого CGI телеметрии: берётся с роутера (и создаётся, если его ещё нет —
     * тогда CGI перестаёт быть открытым для всей сети) и хранится в профиле шифром Keystore.
     * Запасной источник данных без входа; сам CGI отвечает только с этим токеном.
     */
    fun syncTelemetryToken(onDone: (String?) -> Unit) {
        val script =
            "[ -n \"\$(uci -q get modem-telemetry.main.token)\" ] || { " +
                "uci set modem-telemetry.main.token=\$(tr -dc a-f0-9 </dev/urandom 2>/dev/null | head -c 32); " +
                "uci commit modem-telemetry; }; uci -q get modem-telemetry.main.token"
        ubusCall(
            "file", "exec",
            JSONObject().put("command", "/bin/sh").put("params", JSONArray().put("-c").put(script))
        ) { reply ->
            val tok = reply.data?.optString("stdout")?.trim().orEmpty()
            if (!reply.ok || tok.isEmpty()) {
                return@ubusCall onDone(reply.error ?: L10n.s("Токен телеметрии получить не удалось", "Could not get the telemetry token"))
            }
            val p = activeProfile(_state.value.settings.baseUrl)
            if (p != null) {
                profilesRepo.upsert(p.withToken(tok))
                _state.value = _state.value.copy(profiles = profilesRepo.list())
            }
            onDone(null)
        }
    }

    override fun onCleared() {
        job?.cancel()
        super.onCleared()
    }
}
